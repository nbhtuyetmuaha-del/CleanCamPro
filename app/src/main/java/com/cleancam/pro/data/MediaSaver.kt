package com.cleancam.pro.data

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class CaptureMetadata(
    val focalLengthMm: Float? = null,
    val aperture: Float? = null,
    val exposureTimeNs: Long? = null,
    val iso: Int? = null,
    val modeLabel: String = "CleanCam",
    val lensLabel: String = "1x"
)

class MediaSaver(private val context: Context) {

    private val fileDateFormat = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US)
    private val exifDateFormat = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US)

    fun saveBitmapAsJpeg(
        bitmap: Bitmap,
        metadata: CaptureMetadata,
        suffix: String = ""
    ): Pair<Uri, String>? {
        val now = Date()
        val name = "CLEANCAM_${fileDateFormat.format(now)}$suffix.jpg"
        val relativePath = "${Environment.DIRECTORY_DCIM}/CleanCam"

        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, relativePath)
            put(MediaStore.Images.Media.DATE_TAKEN, now.time)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }

        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: return null

        return try {
            val jpegBytes = ByteArrayOutputStream().use { baos ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 96, baos)
                baos.toByteArray()
            }

            // Write JPEG bytes to a temp file briefly so ExifInterface can write clean metadata
            val tempFile = File(context.cacheDir, "exif_$name")
            tempFile.writeBytes(jpegBytes)
            writeExif(tempFile, now, metadata)

            resolver.openOutputStream(uri)?.use { out ->
                tempFile.inputStream().use { input ->
                    input.copyTo(out)
                }
            }
            tempFile.delete()

            val publish = ContentValues().apply {
                put(MediaStore.Images.Media.IS_PENDING, 0)
            }
            resolver.update(uri, publish, null, null)
            uri to name
        } catch (t: Throwable) {
            resolver.delete(uri, null, null)
            null
        }
    }

    fun saveRawDng(dngBytes: ByteArray): Pair<Uri, String>? {
        val now = Date()
        val name = "CLEANCAM_${fileDateFormat.format(now)}.dng"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/x-adobe-dng")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_DCIM}/CleanCam")
            put(MediaStore.Images.Media.DATE_TAKEN, now.time)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        return try {
            resolver.openOutputStream(uri)?.use { it.write(dngBytes) }
            resolver.update(uri, ContentValues().apply {
                put(MediaStore.Images.Media.IS_PENDING, 0)
            }, null, null)
            uri to name
        } catch (_: Throwable) {
            resolver.delete(uri, null, null)
            null
        }
    }

    fun saveProbeJsonToDownloads(jsonText: String): Pair<Uri, String>? {
        val name = "CleanCam_HardwareProbe_${fileDateFormat.format(Date())}.json"
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "application/json")
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/CleanCam")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
        return try {
            resolver.openOutputStream(uri)?.use { out ->
                out.write(jsonText.toByteArray(Charsets.UTF_8))
            }
            resolver.update(uri, ContentValues().apply {
                put(MediaStore.Downloads.IS_PENDING, 0)
            }, null, null)
            uri to name
        } catch (t: Throwable) {
            resolver.delete(uri, null, null)
            null
        }
    }

    fun createVideoOutputFile(suffix: String = ""): Pair<Uri, String>? {
        val now = Date()
        val name = "CLEANCAM_VID_${fileDateFormat.format(now)}$suffix.mp4"
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_DCIM}/CleanCam")
            put(MediaStore.Video.Media.DATE_TAKEN, now.time)
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: return null
        return uri to name
    }

    fun finalizeVideo(uri: Uri) {
        context.contentResolver.update(
            uri,
            ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) },
            null,
            null
        )
    }

    fun deleteMediaUri(uri: Uri) {
        runCatching { context.contentResolver.delete(uri, null, null) }
    }

    private fun writeExif(file: File, date: Date, metadata: CaptureMetadata) {
        runCatching {
            val exif = ExifInterface(file.absolutePath)
            val dateStr = exifDateFormat.format(date)
            exif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
            exif.setAttribute(ExifInterface.TAG_MAKE, Build.MANUFACTURER)
            exif.setAttribute(ExifInterface.TAG_MODEL, Build.MODEL)
            exif.setAttribute(ExifInterface.TAG_SOFTWARE, "CleanCam Pro (${metadata.modeLabel} · ${metadata.lensLabel})")
            exif.setAttribute(ExifInterface.TAG_DATETIME, dateStr)
            exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, dateStr)
            exif.setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, dateStr)

            metadata.focalLengthMm?.let { fl ->
                exif.setAttribute(ExifInterface.TAG_FOCAL_LENGTH, "${(fl * 100).toInt()}/100")
            }
            metadata.aperture?.let { ap ->
                exif.setAttribute(ExifInterface.TAG_F_NUMBER, String.format(Locale.US, "%.2f", ap))
            }
            metadata.exposureTimeNs?.let { ns ->
                if (ns > 0) {
                    val sec = ns / 1_000_000_000.0
                    exif.setAttribute(ExifInterface.TAG_EXPOSURE_TIME, String.format(Locale.US, "%.6f", sec))
                }
            }
            metadata.iso?.let { iso ->
                exif.setAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, iso.toString())
            }
            exif.saveAttributes()
        }
    }
}
