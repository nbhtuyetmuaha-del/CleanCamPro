package com.cleancam.pro.gl

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.view.Surface
import com.cleancam.pro.data.MediaSaver
import com.cleancam.pro.model.VideoBitrateQuality
import com.cleancam.pro.model.VideoCodecOption
import com.cleancam.pro.model.VideoQuality
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

class GlVideoRecorder(
    private val context: Context,
    private val mediaSaver: MediaSaver,
    private val onError: (String) -> Unit
) {
    private var videoEncoder: MediaCodec? = null
    private var audioEncoder: MediaCodec? = null
    private var audioRecord: AudioRecord? = null
    private var muxer: MediaMuxer? = null
    private var pfd: ParcelFileDescriptor? = null
    private var outputUri: Uri? = null
    private var outputName: String = ""

    var inputSurface: Surface? = null
        private set
    var videoWidth: Int = 1080
        private set
    var videoHeight: Int = 1920
        private set

    private var recordAudioEnabled = true
    private var videoTrackIndex = -1
    private var audioTrackIndex = -1
    private val muxerStarted = AtomicBoolean(false)
    private val isRecording = AtomicBoolean(false)
    private val isPaused = AtomicBoolean(false)

    private var recordingStartNs = 0L
    private var pauseStartNs = 0L
    private var totalPausedNs = 0L

    private var videoDrainThread: Thread? = null
    private var audioThread: Thread? = null
    private val muxerLock = ReentrantLock()
    private val muxerCondition = muxerLock.newCondition()

    @SuppressLint("MissingPermission")
    fun start(
        quality: VideoQuality,
        codecOption: VideoCodecOption = VideoCodecOption.H264,
        bitrateQuality: VideoBitrateQuality = VideoBitrateQuality.HIGH,
        audioEnabled: Boolean = true
    ): Surface? {
        if (isRecording.get()) return inputSurface

        recordAudioEnabled = audioEnabled
        videoWidth = quality.height
        videoHeight = quality.width
        val fps = quality.fps
        val baseBitrate = when (quality) {
            VideoQuality.FHD_30 -> 18_000_000
            VideoQuality.FHD_60 -> 26_000_000
            VideoQuality.UHD_30 -> 42_000_000
            VideoQuality.UHD_60 -> 58_000_000
        }
        val bitrate = (baseBitrate * bitrateQuality.multiplier).toInt()

        val created = mediaSaver.createVideoOutputFile() ?: run {
            onError("Không thể tạo file video trong DCIM/CleanCam")
            return null
        }
        outputUri = created.first
        outputName = created.second

        return try {
            pfd = context.contentResolver.openFileDescriptor(created.first, "rw")
            val fd = pfd?.fileDescriptor ?: error("Không mở được FileDescriptor")
            muxer = MediaMuxer(fd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val mime = selectVideoMime(videoWidth, videoHeight, fps, codecOption)
            val vFormat = MediaFormat.createVideoFormat(mime, videoWidth, videoHeight).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }

            videoEncoder = MediaCodec.createEncoderByType(mime).apply {
                configure(vFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                inputSurface = createInputSurface()
                start()
            }

            if (audioEnabled) {
                val sampleRate = 48_000
                val channelCount = 2
                val aFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channelCount).apply {
                    setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                    setInteger(MediaFormat.KEY_BIT_RATE, 192_000)
                    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
                }
                audioEncoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
                    configure(aFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                    start()
                }

                val minBuf = AudioRecord.getMinBufferSize(
                    sampleRate, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(8192)
                audioRecord = AudioRecord(
                    MediaRecorder.AudioSource.CAMCORDER,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_STEREO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2
                )
            }

            videoTrackIndex = -1
            audioTrackIndex = -1
            muxerStarted.set(false)
            isPaused.set(false)
            totalPausedNs = 0L
            recordingStartNs = System.nanoTime()
            isRecording.set(true)

            videoDrainThread = Thread({ drainVideoLoop() }, "CleanCamVideoDrain").apply { start() }
            if (audioEnabled) {
                audioThread = Thread({ audioLoop() }, "CleanCamAudioEnc").apply { start() }
            }

            inputSurface
        } catch (t: Throwable) {
            onError("Lỗi khởi tạo quay video: ${t.message}")
            cleanupInternal(finalize = false)
            null
        }
    }

    fun pause() {
        if (isRecording.get() && isPaused.compareAndSet(false, true)) {
            pauseStartNs = System.nanoTime()
        }
    }

    fun resume() {
        if (isRecording.get() && isPaused.compareAndSet(true, false)) {
            totalPausedNs += (System.nanoTime() - pauseStartNs)
        }
    }

    fun isCurrentlyPaused(): Boolean = isPaused.get()

    fun computeAdjustedPtsNs(rawSystemNs: Long): Long {
        val pausedOffset = if (isPaused.get()) {
            totalPausedNs + (rawSystemNs - pauseStartNs)
        } else {
            totalPausedNs
        }
        return (rawSystemNs - recordingStartNs - pausedOffset).coerceAtLeast(0L)
    }

    fun stop(): Pair<Uri, String>? {
        if (!isRecording.getAndSet(false)) return null
        if (isPaused.get()) {
            totalPausedNs += (System.nanoTime() - pauseStartNs)
            isPaused.set(false)
        }
        runCatching { videoEncoder?.signalEndOfInputStream() }
        runCatching { videoDrainThread?.join(2500) }
        runCatching { audioThread?.join(2500) }

        val uri = outputUri
        val name = outputName
        cleanupInternal(finalize = true)
        return if (uri != null) uri to name else null
    }

    private fun drainVideoLoop() {
        val codec = videoEncoder ?: return
        val bufferInfo = MediaCodec.BufferInfo()
        try {
            while (true) {
                val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        muxerLock.withLock {
                            if (videoTrackIndex == -1) {
                                videoTrackIndex = muxer?.addTrack(codec.outputFormat) ?: -1
                                tryStartMuxerLocked()
                            }
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0 &&
                            (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                        ) {
                            waitForMuxerStarted()
                            if (muxerStarted.get()) {
                                outBuf.position(bufferInfo.offset)
                                outBuf.limit(bufferInfo.offset + bufferInfo.size)
                                muxerLock.withLock {
                                    muxer?.writeSampleData(videoTrackIndex, outBuf, bufferInfo)
                                }
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                    }
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun audioLoop() {
        val codec = audioEncoder ?: return
        val recorder = audioRecord ?: return
        val bufferInfo = MediaCodec.BufferInfo()
        val readBuf = ByteArray(4096)

        try {
            recorder.startRecording()
            while (isRecording.get()) {
                if (isPaused.get()) {
                    Thread.sleep(20)
                    drainAudioOutput(codec, bufferInfo, endOfStream = false)
                    continue
                }
                val read = recorder.read(readBuf, 0, readBuf.size)
                if (read > 0) {
                    val inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val inBuf: ByteBuffer? = codec.getInputBuffer(inIdx)
                        inBuf?.clear()
                        inBuf?.put(readBuf, 0, read)
                        val ptsUs = computeAdjustedPtsNs(System.nanoTime()) / 1000L
                        codec.queueInputBuffer(inIdx, 0, read, ptsUs, 0)
                    }
                }
                drainAudioOutput(codec, bufferInfo, endOfStream = false)
            }

            val eosIdx = codec.dequeueInputBuffer(10_000)
            if (eosIdx >= 0) {
                val ptsUs = computeAdjustedPtsNs(System.nanoTime()) / 1000L
                codec.queueInputBuffer(eosIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            }
            drainAudioOutput(codec, bufferInfo, endOfStream = true)
        } catch (_: Throwable) {
        } finally {
            runCatching { recorder.stop() }
        }
    }

    private fun drainAudioOutput(
        codec: MediaCodec,
        bufferInfo: MediaCodec.BufferInfo,
        endOfStream: Boolean
    ) {
        while (true) {
            val outIdx = codec.dequeueOutputBuffer(bufferInfo, if (endOfStream) 10_000 else 0)
            when {
                outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    muxerLock.withLock {
                        if (audioTrackIndex == -1) {
                            audioTrackIndex = muxer?.addTrack(codec.outputFormat) ?: -1
                            tryStartMuxerLocked()
                        }
                    }
                }
                outIdx >= 0 -> {
                    val outBuf = codec.getOutputBuffer(outIdx)
                    if (outBuf != null && bufferInfo.size > 0 &&
                        (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                    ) {
                        if (muxerStarted.get()) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            muxerLock.withLock {
                                muxer?.writeSampleData(audioTrackIndex, outBuf, bufferInfo)
                            }
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return
                }
                else -> return
            }
        }
    }

    private fun tryStartMuxerLocked() {
        val ready = if (recordAudioEnabled) (videoTrackIndex >= 0 && audioTrackIndex >= 0) else (videoTrackIndex >= 0)
        if (!muxerStarted.get() && ready) {
            muxer?.start()
            muxerStarted.set(true)
            muxerCondition.signalAll()
        }
    }

    private fun waitForMuxerStarted() {
        if (muxerStarted.get()) return
        muxerLock.withLock {
            val deadlineNs = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(1500L)
            while (!muxerStarted.get() && System.nanoTime() < deadlineNs) {
                runCatching { muxerCondition.await(100, TimeUnit.MILLISECONDS) }
            }
        }
    }

    private fun selectVideoMime(w: Int, h: Int, fps: Int, preferred: VideoCodecOption): String {
        val preferredMime = if (preferred == VideoCodecOption.HEVC) {
            MediaFormat.MIMETYPE_VIDEO_HEVC
        } else {
            MediaFormat.MIMETYPE_VIDEO_AVC
        }
        val fallbackMime = if (preferredMime == MediaFormat.MIMETYPE_VIDEO_HEVC) {
            MediaFormat.MIMETYPE_VIDEO_AVC
        } else {
            MediaFormat.MIMETYPE_VIDEO_HEVC
        }

        val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        for (info in list.codecInfos) {
            if (!info.isEncoder) continue
            if (info.supportedTypes.any { it.equals(preferredMime, true) }) {
                val caps = info.getCapabilitiesForType(preferredMime).videoCapabilities
                if (caps != null && caps.areSizeAndRateSupported(w, h, fps.toDouble())) {
                    return preferredMime
                }
            }
        }
        return fallbackMime
    }

    private fun cleanupInternal(finalize: Boolean) {
        isRecording.set(false)
        runCatching { videoEncoder?.stop() }
        runCatching { videoEncoder?.release() }
        videoEncoder = null

        runCatching { audioEncoder?.stop() }
        runCatching { audioEncoder?.release() }
        audioEncoder = null

        runCatching { audioRecord?.release() }
        audioRecord = null

        inputSurface?.release()
        inputSurface = null

        muxerLock.withLock {
            if (muxerStarted.get()) {
                runCatching { muxer?.stop() }
            }
            runCatching { muxer?.release() }
            muxer = null
            muxerStarted.set(false)
        }

        runCatching { pfd?.close() }
        pfd = null

        val uri = outputUri
        outputUri = null
        if (uri != null) {
            if (finalize) mediaSaver.finalizeVideo(uri) else mediaSaver.deleteMediaUri(uri)
        }
    }
}
