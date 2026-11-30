package com.cleancam.pro.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cleancam.pro.model.BokehStrength
import com.cleancam.pro.model.CapturedMediaItem
import com.cleancam.pro.ui.theme.CleanAccent
import com.cleancam.pro.ui.theme.CleanSurface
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

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Đóng", tint = Color.White)
                }
                Text(currentItem.displayName, color = Color.White, fontSize = 12.sp)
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
                        Icon(Icons.Default.Delete, contentDescription = "Xóa", tint = Color(0xFFF87171))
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
                    CircularProgressIndicator(color = CleanAccent)
                }
            }

            // Re-edit Bokeh strength directly in Quick Preview when originalUri is saved
            if (currentItem.originalUri != null && !currentItem.isVideo) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(CleanSurface)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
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
                                        if (selected) CleanAccent.copy(alpha = 0.25f)
                                        else Color.White.copy(alpha = 0.1f)
                                    )
                                    .border(
                                        1.dp,
                                        if (selected) CleanAccent else Color.Transparent,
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
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "${strength.label} ${if (strength != BokehStrength.OFF) strength.fStopLabel else ""}".trim(),
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (selected) CleanAccent else Color.White
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
