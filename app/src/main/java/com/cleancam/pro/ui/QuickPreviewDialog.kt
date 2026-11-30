package com.cleancam.pro.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cleancam.pro.model.BokehStrength
import com.cleancam.pro.model.CapturedMediaItem
import com.cleancam.pro.ui.theme.CleanBlack
import com.cleancam.pro.ui.theme.CleanSurface
import com.cleancam.pro.ui.theme.IosYellow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun QuickPreviewDialog(
    initialItem: CapturedMediaItem,
    onReapplyBokeh: suspend (CapturedMediaItem, BokehStrength) -> CapturedMediaItem?,
    onDismiss: () -> Unit,
    onDelete: (CapturedMediaItem) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var currentItem by remember(initialItem.uri) { mutableStateOf(initialItem) }
    var bitmap by remember(currentItem.uri) { mutableStateOf<Bitmap?>(null) }
    var isUpdatingBokeh by remember { mutableStateOf(false) }

    BackHandler(onBack = onDismiss)

    LaunchedEffect(currentItem.uri) {
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val src = ImageDecoder.createSource(context.contentResolver, currentItem.uri)
                ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                    val maxDim = 2048
                    val w = info.size.width
                    val h = info.size.height
                    if (w > maxDim || h > maxDim) {
                        val scale = maxDim.toFloat() / maxOf(w, h)
                        decoder.setTargetSize((w * scale).toInt(), (h * scale).toInt())
                    }
                }
            }.getOrNull()
        }
    }

    // Full-screen edge-to-edge overlay inside Activity window (prevents OEM Dialog bottom clipping)
    Surface(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) { detectTapGestures { } },
        color = CleanBlack
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onDismiss) {
                Icon(Icons.Default.Close, contentDescription = "Đóng", tint = Color.White)
            }
            Text(
                text = currentItem.displayName,
                color = Color.White,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
            )
            Row {
                IconButton(onClick = {
                    runCatching {
                        val intent = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(currentItem.uri, if (currentItem.isVideo) "video/*" else "image/*")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(intent)
                    }
                }) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "Mở ngoài", tint = Color.White)
                }
                IconButton(onClick = {
                    onDelete(currentItem)
                    onDismiss()
                }) {
                    Icon(Icons.Default.Delete, contentDescription = "Xóa", tint = Color(0xFFFF453A))
                }
            }
        }

        Box(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            bitmap?.let { bmp ->
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = currentItem.displayName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            } ?: Text("Đang tải...", color = Color.Gray)

            if (isUpdatingBokeh) {
                CircularProgressIndicator(color = IosYellow)
            }
        }

        // Re-edit Bokeh strength directly in Quick Preview when originalUri is saved
        if (currentItem.originalUri != null && !currentItem.isVideo) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(CleanSurface)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Chỉnh lại mức độ xóa phông (lưu bản mới)",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BokehStrength.entries.forEach { strength ->
                        val selected = currentItem.bokehStrength == strength
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (selected) IosYellow.copy(alpha = 0.22f)
                                    else Color.White.copy(alpha = 0.10f)
                                )
                                .border(
                                    1.2.dp,
                                    if (selected) IosYellow else Color.Transparent,
                                    RoundedCornerShape(10.dp)
                                )
                                .clickable(enabled = !isUpdatingBokeh) {
                                    isUpdatingBokeh = true
                                    scope.launch {
                                        val updated = onReapplyBokeh(currentItem, strength)
                                        if (updated != null) currentItem = updated
                                        isUpdatingBokeh = false
                                    }
                                }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (strength == BokehStrength.OFF) strength.label
                                else "${strength.label}\n${strength.fStopLabel}",
                                fontSize = 11.sp,
                                lineHeight = 14.sp,
                                textAlign = TextAlign.Center,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) IosYellow else Color.White
                            )
                        }
                    }
                }
            }
        }
    }
    }
}
