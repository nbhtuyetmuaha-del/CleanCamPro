package com.cleancam.pro.ui

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.ThumbnailUtils
import android.os.Build
import android.util.Size as AndroidSize
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.FlashAuto
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Highlight
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.cleancam.pro.gl.GlCameraRenderer
import com.cleancam.pro.model.BokehStrength
import com.cleancam.pro.model.CameraMode
import com.cleancam.pro.model.CameraUiState
import com.cleancam.pro.model.CapturedMediaItem
import com.cleancam.pro.model.ColorGradingParams
import com.cleancam.pro.model.ColorProfile
import com.cleancam.pro.model.FlashMode
import com.cleancam.pro.model.LensSlot
import com.cleancam.pro.ui.theme.CleanAccent
import com.cleancam.pro.ui.theme.CleanBlack
import com.cleancam.pro.ui.theme.CleanWarmAmber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun CameraScreen(
    state: CameraUiState,
    glRenderer: GlCameraRenderer,
    onSelectMode: (CameraMode) -> Unit,
    onSelectLens: (LensSlot) -> Unit,
    onToggleFrontBack: () -> Unit,
    onCycleFlash: () -> Unit,
    onCycleAspectRatio: () -> Unit,
    onCycleVideoQuality: () -> Unit,
    onSelectBokehStrength: (BokehStrength) -> Unit,
    onToggleAeWbLock: () -> Unit,
    onTapToFocus: (Float, Float) -> Unit,
    onLongPressFocusLock: (Float, Float) -> Unit,
    onEvChange: (Int) -> Unit,
    onUpdateColorParams: (ColorGradingParams) -> Unit,
    onKelvinChange: (Boolean, Int) -> Unit,
    onShutter: () -> Unit,
    onToggleVideoPauseResume: () -> Unit,
    onOpenColorSheet: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPreview: (CapturedMediaItem) -> Unit,
    onDismissBanner: () -> Unit
) {
    var shutterFlash by remember { mutableStateOf(false) }
    var showKelvinBar by remember { mutableStateOf(false) }
    var showBokehBar by remember { mutableStateOf(false) }

    LaunchedEffect(state.statusBanner) {
        if (state.statusBanner != null) {
            delay(2500)
            onDismissBanner()
        }
    }

    LaunchedEffect(shutterFlash) {
        if (shutterFlash) {
            delay(90)
            shutterFlash = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CleanBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // TOP BAR
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onCycleFlash, modifier = Modifier.size(36.dp)) {
                val icon = when (state.flashMode) {
                    FlashMode.OFF -> Icons.Default.FlashOff
                    FlashMode.AUTO -> Icons.Default.FlashAuto
                    FlashMode.ON -> Icons.Default.FlashOn
                    FlashMode.TORCH -> Icons.Default.Highlight
                }
                Icon(
                    icon,
                    contentDescription = "Flash",
                    tint = if (state.flashMode == FlashMode.OFF) Color.White else CleanWarmAmber
                )
            }

            TopPill(
                text = if (state.colorParams.profile == ColorProfile.CUSTOM_LUT && state.colorParams.lutName != null) {
                    "LUT: ${state.colorParams.lutName.take(10)}"
                } else {
                    state.colorParams.profile.label
                },
                active = true,
                onClick = onOpenColorSheet
            )

            if (state.mode == CameraMode.PRODUCT || state.mode == CameraMode.PORTRAIT) {
                TopPill(
                    text = "Mờ: ${state.bokehStrength.fStopLabel}",
                    active = state.bokehStrength != BokehStrength.OFF,
                    activeColor = CleanAccent,
                    onClick = { showBokehBar = !showBokehBar }
                )
            } else if (state.mode == CameraMode.PHOTO) {
                TopPill(
                    text = if (state.kelvinManualEnabled) "${state.kelvinValue}K" else "AWB",
                    active = state.kelvinManualEnabled,
                    activeColor = CleanWarmAmber,
                    onClick = { showKelvinBar = !showKelvinBar }
                )
            }

            TopPill(
                text = if (state.aeLocked && state.awbLocked) "WB/AE" else "WB/AE",
                active = state.aeLocked && state.awbLocked,
                activeColor = CleanWarmAmber,
                icon = if (state.aeLocked && state.awbLocked) Icons.Default.Lock else Icons.Default.LockOpen,
                onClick = onToggleAeWbLock
            )

            if (state.mode == CameraMode.VIDEO) {
                TopPill(
                    text = state.videoQuality.label,
                    active = true,
                    activeColor = Color(0xFFEF4444),
                    onClick = onCycleVideoQuality
                )
            } else {
                TopPill(
                    text = state.aspectRatio.label,
                    active = false,
                    onClick = onCycleAspectRatio
                )
            }

            IconButton(onClick = onOpenSettings, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.Settings, contentDescription = "Cài đặt", tint = Color.White)
            }
        }

        // VIEWFINDER STAGE
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            val viewAspect = if (state.mode == CameraMode.VIDEO) {
                9f / 16f
            } else {
                state.aspectRatio.widthRatio.toFloat() / state.aspectRatio.heightRatio.toFloat()
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(viewAspect)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black)
                    .pointerInput(state.mode) {
                        detectTapGestures(
                            onTap = { offset ->
                                val nx = (offset.x / size.width).coerceIn(0f, 1f)
                                val ny = (offset.y / size.height).coerceIn(0f, 1f)
                                onTapToFocus(nx, ny)
                            },
                            onLongPress = { offset ->
                                val nx = (offset.x / size.width).coerceIn(0f, 1f)
                                val ny = (offset.y / size.height).coerceIn(0f, 1f)
                                onLongPressFocusLock(nx, ny)
                            }
                        )
                    }
            ) {
                AndroidView(
                    factory = { ctx ->
                        SurfaceView(ctx).apply {
                            holder.addCallback(object : SurfaceHolder.Callback {
                                override fun surfaceCreated(holder: SurfaceHolder) {
                                    glRenderer.attachPreviewSurface(holder.surface, width, height)
                                }

                                override fun surfaceChanged(
                                    holder: SurfaceHolder,
                                    format: Int,
                                    w: Int,
                                    h: Int
                                ) {
                                    glRenderer.resizePreview(w, h)
                                }

                                override fun surfaceDestroyed(holder: SurfaceHolder) {
                                    glRenderer.detachPreviewSurface()
                                }
                            })
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )

                // Grid + Leveler + Focus Box
                Canvas(modifier = Modifier.fillMaxSize()) {
                    if (state.showGrid) {
                        val gridColor = Color.White.copy(alpha = 0.22f)
                        drawLine(gridColor, Offset(size.width / 3f, 0f), Offset(size.width / 3f, size.height), 1.5f)
                        drawLine(gridColor, Offset(2f * size.width / 3f, 0f), Offset(2f * size.width / 3f, size.height), 1.5f)
                        drawLine(gridColor, Offset(0f, size.height / 3f), Offset(size.width, size.height / 3f), 1.5f)
                        drawLine(gridColor, Offset(0f, 2f * size.height / 3f), Offset(size.width, 2f * size.height / 3f), 1.5f)
                    }

                    if (state.showLeveler) {
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val rad = Math.toRadians((-state.horizonRollDeg).toDouble())
                        val halfLen = 52.dp.toPx()
                        val dx = (cos(rad) * halfLen).toFloat()
                        val dy = (sin(rad) * halfLen).toFloat()
                        val isLevel = abs(state.horizonRollDeg) < 1.5f
                        val levelColor = if (isLevel) CleanAccent else Color.White.copy(alpha = 0.65f)
                        drawLine(levelColor, Offset(cx - dx, cy - dy), Offset(cx + dx, cy + dy), strokeWidth = 3f)
                    }

                    state.focusPointNormalized?.let { (nx, ny) ->
                        val fx = nx * size.width
                        val fy = ny * size.height
                        val boxSize = 54.dp.toPx()
                        drawRect(
                            color = CleanWarmAmber,
                            topLeft = Offset(fx - boxSize / 2f, fy - boxSize / 2f),
                            size = androidx.compose.ui.geometry.Size(boxSize, boxSize),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3f)
                        )
                    }
                }

                // Lens info badge + Recording timer
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .background(Color.Black.copy(alpha = 0.48f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val apText = if (state.wideApertureLock && state.currentLensMapping?.apertures?.isNotEmpty() == true) {
                        "f/${state.currentLensMapping.apertures.min()}"
                    } else {
                        state.currentLensMapping?.apertures?.firstOrNull()?.let { "f/$it" } ?: ""
                    }
                    Text(
                        "${state.activeLens.label} $apText · ${if (state.currentLensMapping?.supportsZsl == true) "ZSL" else "FAST"}",
                        color = Color.White.copy(alpha = 0.9f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                    if (state.isRecording) {
                        val mins = state.recordingDurationSec / 60
                        val secs = state.recordingDurationSec % 60
                        Text(
                            text = if (state.isRecordingPaused) "PAUSE ${String.format("%02d:%02d", mins, secs)}"
                            else "● REC ${String.format("%02d:%02d", mins, secs)}",
                            color = if (state.isRecordingPaused) CleanWarmAmber else Color(0xFFEF4444),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // Product/Portrait: 1-tap Bokeh Strength Selector Bar (Tắt / f/2.8 / f/2.0 / f/1.4)
                if ((state.mode == CameraMode.PRODUCT || state.mode == CameraMode.PORTRAIT) && showBokehBar) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 42.dp)
                            .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(16.dp))
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        BokehStrength.entries.forEach { strength ->
                            val selected = state.bokehStrength == strength
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) CleanAccent else Color.White.copy(alpha = 0.12f))
                                    .clickable {
                                        onSelectBokehStrength(strength)
                                        showBokehBar = false
                                    }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    "${strength.label} ${if (strength != BokehStrength.OFF) strength.fStopLabel else ""}".trim(),
                                    color = if (selected) Color.Black else Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                // Portrait Mode: Dual Sliders (Exposure + Shadows) directly on viewfinder
                if (state.mode == CameraMode.PORTRAIT) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(Color.Black.copy(alpha = 0.45f))
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Sáng", color = Color.White, fontSize = 11.sp, modifier = Modifier.width(56.dp))
                            Slider(
                                value = state.colorParams.exposureOffset,
                                onValueChange = { onUpdateColorParams(state.colorParams.copy(exposureOffset = it)) },
                                valueRange = -1.0f..1.0f,
                                colors = SliderDefaults.colors(thumbColor = CleanWarmAmber, activeTrackColor = CleanWarmAmber),
                                modifier = Modifier.weight(1f).height(24.dp)
                            )
                            Text(
                                String.format("%+.1f", state.colorParams.exposureOffset),
                                color = CleanWarmAmber,
                                fontSize = 11.sp,
                                modifier = Modifier.width(38.dp)
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Shadow", color = Color.White, fontSize = 11.sp, modifier = Modifier.width(56.dp))
                            Slider(
                                value = state.colorParams.shadowLift,
                                onValueChange = { onUpdateColorParams(state.colorParams.copy(shadowLift = it)) },
                                valueRange = 0f..0.75f,
                                colors = SliderDefaults.colors(thumbColor = CleanAccent, activeTrackColor = CleanAccent),
                                modifier = Modifier.weight(1f).height(24.dp)
                            )
                            Text(
                                "${(state.colorParams.shadowLift * 100).roundToInt()}%",
                                color = CleanAccent,
                                fontSize = 11.sp,
                                modifier = Modifier.width(38.dp)
                            )
                        }
                    }
                }

                // Photo Mode: Optional Kelvin White Balance Bar
                if (state.mode == CameraMode.PHOTO && showKelvinBar) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(Color.Black.copy(alpha = 0.55f))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (state.kelvinManualEnabled) "${state.kelvinValue}K" else "AWB Auto",
                            color = CleanWarmAmber,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clickable { onKelvinChange(!state.kelvinManualEnabled, state.kelvinValue) }
                                .padding(end = 8.dp)
                        )
                        Slider(
                            value = state.kelvinValue.toFloat(),
                            onValueChange = { onKelvinChange(true, it.toInt()) },
                            valueRange = 2800f..7500f,
                            colors = SliderDefaults.colors(thumbColor = CleanWarmAmber, activeTrackColor = CleanWarmAmber),
                            modifier = Modifier.weight(1f).height(24.dp)
                        )
                    }
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = shutterFlash,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.fillMaxSize()
                ) {
                    Box(modifier = Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.35f)))
                }
            }

            state.statusBanner?.let { msg ->
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 12.dp)
                        .background(Color(0xDD1E293B), RoundedCornerShape(16.dp))
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Text(msg, color = Color.White, fontSize = 12.sp)
                }
            }
        }

        // EV QUICK SLIDER
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "EV ${String.format("%+.1f", state.evIndex * state.evStep)}",
                color = if (state.evIndex == 0) Color.Gray else CleanWarmAmber,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.width(56.dp)
            )
            Slider(
                value = state.evIndex.toFloat(),
                onValueChange = { onEvChange(it.toInt()) },
                valueRange = state.evMin.toFloat()..state.evMax.toFloat(),
                colors = SliderDefaults.colors(
                    thumbColor = CleanWarmAmber,
                    activeTrackColor = CleanWarmAmber
                ),
                modifier = Modifier.weight(1f).height(26.dp)
            )
        }

        // LENS SWITCHER ROW (0.5x | 1x | 3x)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            state.availableLenses.forEach { slot ->
                val selected = state.activeLens == slot
                Box(
                    modifier = Modifier
                        .padding(horizontal = 6.dp)
                        .clip(CircleShape)
                        .background(if (selected) Color.White else Color.White.copy(alpha = 0.12f))
                        .clickable { onSelectLens(slot) }
                        .padding(horizontal = 14.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = slot.label,
                        color = if (selected) Color.Black else Color.White,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }

        // 4-MODE SELECTOR ROW
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            CameraMode.entries.forEach { mode ->
                val selected = state.mode == mode
                Text(
                    text = mode.label,
                    color = if (selected) CleanAccent else Color.White.copy(alpha = 0.65f),
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onSelectMode(mode) }
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }

        // BOTTOM SHUTTER BAR
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 28.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (state.isRecording) {
                IconButton(
                    onClick = onToggleVideoPauseResume,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.16f))
                ) {
                    Icon(
                        if (state.isRecordingPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                        contentDescription = "Tạm dừng / Tiếp tục",
                        tint = Color.White
                    )
                }
            } else {
                ThumbnailButton(
                    item = state.lastCaptured,
                    onClick = { state.lastCaptured?.let(onOpenPreview) }
                )
            }

            // Main Shutter / Video Record Button
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .border(3.5.dp, Color.White, CircleShape)
                    .padding(6.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            state.isRecording -> Color(0xFFEF4444)
                            state.mode == CameraMode.VIDEO -> Color(0xFFEF4444)
                            else -> Color.White
                        }
                    )
                    .clickable {
                        if (state.mode != CameraMode.VIDEO) shutterFlash = true
                        onShutter()
                    },
                contentAlignment = Alignment.Center
            ) {
                when {
                    state.isRecording -> Icon(Icons.Default.Stop, contentDescription = "Dừng quay", tint = Color.White)
                    state.processingCount > 0 -> CircularProgressIndicator(
                        color = CleanAccent,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }

            IconButton(
                onClick = onToggleFrontBack,
                enabled = !state.isRecording,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.14f))
            ) {
                Icon(Icons.Default.Cameraswitch, contentDescription = "Đảo camera", tint = Color.White)
            }
        }
    }
}

@Composable
private fun TopPill(
    text: String,
    active: Boolean,
    activeColor: Color = CleanAccent,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (active) activeColor.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.1f))
            .border(
                width = 1.dp,
                color = if (active) activeColor else Color.Transparent,
                shape = RoundedCornerShape(14.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = if (active) activeColor else Color.White, modifier = Modifier.size(12.dp))
        }
        Text(
            text = text,
            color = if (active) activeColor else Color.White,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
private fun ThumbnailButton(
    item: CapturedMediaItem?,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    var thumb by remember(item?.uri) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(item?.uri) {
        thumb = if (item == null) null else withContext(Dispatchers.IO) {
            runCatching {
                if (item.isVideo) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        context.contentResolver.loadThumbnail(item.uri, AndroidSize(160, 160), null)
                    } else null
                } else {
                    val src = ImageDecoder.createSource(context.contentResolver, item.uri)
                    ImageDecoder.decodeBitmap(src) { decoder, _, _ ->
                        decoder.setTargetSize(160, 160)
                    }
                }
            }.getOrNull()
        }
    }

    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = 0.12f))
            .border(1.5.dp, Color.White.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
            .clickable(enabled = item != null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (thumb != null) {
            Image(
                bitmap = thumb!!.asImageBitmap(),
                contentDescription = "Media gần nhất",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else if (item?.isVideo == true) {
            Icon(Icons.Default.Videocam, contentDescription = null, tint = Color.White)
        }
    }
}
