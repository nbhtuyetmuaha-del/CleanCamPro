package com.cleancam.pro.ui

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.os.Build
import android.util.Size as AndroidSize
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Camera
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Exposure
import androidx.compose.material.icons.filled.FilterVintage
import androidx.compose.material.icons.filled.FlashAuto
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Highlight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.cleancam.pro.gl.GlCameraRenderer
import com.cleancam.pro.model.BokehStrength
import com.cleancam.pro.model.CameraMode
import com.cleancam.pro.model.CameraUiState
import com.cleancam.pro.model.CapturedMediaItem
import com.cleancam.pro.model.ColorFilterPreset
import com.cleancam.pro.model.ColorGradingParams
import com.cleancam.pro.model.FlashMode
import com.cleancam.pro.model.LensSlot
import com.cleancam.pro.model.TimerOption
import com.cleancam.pro.ui.theme.CleanBadgeBg
import com.cleancam.pro.ui.theme.CleanBlack
import com.cleancam.pro.ui.theme.IosYellow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun CameraScreen(
    state: CameraUiState,
    glRenderer: GlCameraRenderer,
    onSelectMode: (CameraMode) -> Unit,
    onSelectLens: (LensSlot) -> Unit,
    onContinuousZoomChange: (Float) -> Unit,
    onToggleFrontBack: () -> Unit,
    onCycleFlash: () -> Unit,
    onCycleAspectRatio: () -> Unit,
    onCycleTimer: () -> Unit,
    onToggleGrid: () -> Unit,
    onToggleVideoResolution: () -> Unit,
    onToggleVideoFps: () -> Unit,
    onSelectPhysicalAperture: (Float) -> Unit,
    onSelectBokehStrength: (BokehStrength) -> Unit,
    onSelectFilterPreset: (ColorFilterPreset) -> Unit,
    onToggleAeWbLock: () -> Unit,
    onTapToFocus: (Float, Float) -> Unit,
    onLongPressFocusLock: (Float, Float) -> Unit,
    onEvChange: (Int) -> Unit,
    onUpdateColorParams: (ColorGradingParams) -> Unit,
    onKelvinChange: (Boolean, Int) -> Unit,
    onShutter: () -> Unit,
    onToggleVideoPauseResume: () -> Unit,
    onOpenColorSheet: () -> Unit,
    onOpenVideoSettings: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPreview: (CapturedMediaItem) -> Unit,
    onDismissBanner: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    var shutterFlash by remember { mutableStateOf(false) }
    var showChevronDrawer by remember { mutableStateOf(false) }
    var showEvSlider by remember { mutableStateOf(false) }
    var showFilterStrip by remember { mutableStateOf(false) }
    var showApertureMenu by remember { mutableStateOf(false) }
    var showKelvinBar by remember { mutableStateOf(false) }
    var verticalEvDragAccum by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(state.statusBanner) {
        if (state.statusBanner != null) {
            delay(2200)
            onDismissBanner()
        }
    }

    LaunchedEffect(shutterFlash) {
        if (shutterFlash) {
            delay(85)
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
        // 1. iPHONE-STYLE TOP BAR
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .background(CleanBlack)
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(CleanBadgeBg)
                        .clickable { onCycleFlash() },
                    contentAlignment = Alignment.Center
                ) {
                    val icon = when (state.flashMode) {
                        FlashMode.OFF -> Icons.Default.FlashOff
                        FlashMode.AUTO -> Icons.Default.FlashAuto
                        FlashMode.ON -> Icons.Default.FlashOn
                        FlashMode.TORCH -> Icons.Default.Highlight
                    }
                    Icon(
                        icon,
                        contentDescription = "Flash",
                        tint = if (state.flashMode == FlashMode.OFF) Color.White else IosYellow,
                        modifier = Modifier.size(18.dp)
                    )
                }

                if (state.isRecording) {
                    val mins = state.recordingDurationSec / 60
                    val secs = state.recordingDurationSec % 60
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (state.isRecordingPaused) IosYellow else Color(0xFFEF4444))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = String.format("%02d:%02d", mins, secs),
                            color = if (state.isRecordingPaused) Color.Black else Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                } else if (state.colorParams.filterPreset != ColorFilterPreset.ORIGINAL) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(CleanBadgeBg)
                            .clickable { showFilterStrip = !showFilterStrip }
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            state.colorParams.filterPreset.label,
                            color = IosYellow,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            // Center Chevron ^ drawer toggle
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(if (showChevronDrawer) IosYellow.copy(alpha = 0.22f) else CleanBadgeBg)
                    .clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        showChevronDrawer = !showChevronDrawer
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (showChevronDrawer) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowUp,
                    contentDescription = "Mở ngăn điều khiển",
                    tint = if (showChevronDrawer) IosYellow else Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }

            // Right: Video quick HD/4K + 30/60 OR Settings
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (state.mode == CameraMode.VIDEO) {
                    TopBadgePill(
                        text = state.videoQuality.resBadge,
                        active = state.videoQuality.width >= 3840,
                        onClick = onToggleVideoResolution
                    )
                    TopBadgePill(
                        text = state.videoQuality.fpsBadge,
                        active = state.videoQuality.fps >= 60,
                        onClick = onToggleVideoFps
                    )
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(CleanBadgeBg)
                            .clickable { onOpenVideoSettings() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Tune, contentDescription = "Cài đặt Video", tint = Color.White, modifier = Modifier.size(17.dp))
                    }
                } else {
                    if (state.timerOption != TimerOption.OFF) {
                        TopBadgePill(
                            text = state.timerOption.label,
                            active = true,
                            onClick = onCycleTimer
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(CleanBadgeBg)
                            .clickable { onOpenSettings() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Settings, contentDescription = "Cài đặt", tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }

        // 2. VIEWFINDER + FLUSH ZOOM/MODE + CENTERED SHUTTER ZONE
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(CleanBlack)
        ) {
            val viewAspect = if (state.mode == CameraMode.VIDEO) {
                9f / 16f
            } else {
                state.aspectRatio.widthRatio.toFloat() / state.aspectRatio.heightRatio.toFloat()
            }

            // Reserve space for Zoom + Modes + Shutter Row so preview never crowds controls
            val minControlDeckHeight = 166.dp
            val maxPreviewH = (maxHeight - minControlDeckHeight).coerceAtLeast(220.dp)
            val fitW = min(maxWidth.value, maxPreviewH.value * viewAspect).dp
            val fitH = (fitW.value / viewAspect).dp

            val hasBottomPreviewOverlay = showFilterStrip || showEvSlider ||
                (state.mode == CameraMode.PORTRAIT) ||
                (state.mode == CameraMode.PHOTO && showKelvinBar)
            val apertureBottomOffset by animateDpAsState(
                targetValue = if (hasBottomPreviewOverlay) 96.dp else 10.dp,
                label = "ApertureOffset"
            )

            val lensApertures = state.currentLensMapping?.apertures ?: emptyList()
            val activePhysicalAperture = state.selectedPhysicalAperture?.takeIf { ap ->
                lensApertures.any { abs(it - ap) < 0.05f }
            } ?: lensApertures.minOrNull()

            Column(modifier = Modifier.fillMaxSize()) {
                // PREVIEW FRAME
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .width(fitW)
                            .height(fitH)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.Black)
                            .pointerInput(state.mode, state.evIndex, state.evMin, state.evMax) {
                                detectTapGestures(
                                    onTap = { offset ->
                                        showApertureMenu = false
                                        val nx = (offset.x / size.width).coerceIn(0f, 1f)
                                        val ny = (offset.y / size.height).coerceIn(0f, 1f)
                                        onTapToFocus(nx, ny)
                                    },
                                    onLongPress = { offset ->
                                        showApertureMenu = false
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        val nx = (offset.x / size.width).coerceIn(0f, 1f)
                                        val ny = (offset.y / size.height).coerceIn(0f, 1f)
                                        onLongPressFocusLock(nx, ny)
                                    }
                                )
                            }
                            .pointerInput(state.evIndex, state.evMin, state.evMax) {
                                detectVerticalDragGestures(
                                    onDragStart = { verticalEvDragAccum = 0f },
                                    onVerticalDrag = { _, dragAmount ->
                                        verticalEvDragAccum += dragAmount
                                        if (state.focusPointNormalized != null) {
                                            if (abs(verticalEvDragAccum) > 22f) {
                                                val deltaSteps = (-verticalEvDragAccum / 22f).roundToInt()
                                                verticalEvDragAccum = 0f
                                                if (deltaSteps != 0) {
                                                    showEvSlider = true
                                                    onEvChange(state.evIndex + deltaSteps)
                                                }
                                            }
                                        } else if (dragAmount < -35f) {
                                            showFilterStrip = true
                                        } else if (dragAmount > 35f) {
                                            showFilterStrip = false
                                        }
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

                        // Grid 3x3 + Horizon Leveler + iPhone Focus Reticle & Sun EV indicator
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            if (state.showGrid) {
                                val gridColor = Color.White.copy(alpha = 0.22f)
                                drawLine(gridColor, Offset(size.width / 3f, 0f), Offset(size.width / 3f, size.height), 1.3f)
                                drawLine(gridColor, Offset(2f * size.width / 3f, 0f), Offset(2f * size.width / 3f, size.height), 1.3f)
                                drawLine(gridColor, Offset(0f, size.height / 3f), Offset(size.width, size.height / 3f), 1.3f)
                                drawLine(gridColor, Offset(0f, 2f * size.height / 3f), Offset(size.width, 2f * size.height / 3f), 1.3f)
                            }

                            if (state.showLeveler) {
                                val cx = size.width / 2f
                                val cy = size.height / 2f
                                val rad = Math.toRadians((-state.horizonRollDeg).toDouble())
                                val halfLen = 48.dp.toPx()
                                val dx = (cos(rad) * halfLen).toFloat()
                                val dy = (sin(rad) * halfLen).toFloat()
                                val isLevel = abs(state.horizonRollDeg) < 1.5f
                                val levelColor = if (isLevel) IosYellow else Color.White.copy(alpha = 0.6f)
                                drawLine(levelColor, Offset(cx - dx, cy - dy), Offset(cx + dx, cy + dy), strokeWidth = 2.6f)
                            }

                            state.focusPointNormalized?.let { (nx, ny) ->
                                val fx = nx * size.width
                                val fy = ny * size.height
                                val boxSize = 54.dp.toPx()
                                drawRect(
                                    color = IosYellow,
                                    topLeft = Offset(fx - boxSize / 2f, fy - boxSize / 2f),
                                    size = androidx.compose.ui.geometry.Size(boxSize, boxSize),
                                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.8f)
                                )
                                val barX = if (fx + boxSize * 0.85f < size.width - 16.dp.toPx()) fx + boxSize * 0.72f else fx - boxSize * 0.72f
                                val barHalfH = 32.dp.toPx()
                                drawLine(
                                    color = IosYellow.copy(alpha = 0.55f),
                                    start = Offset(barX, fy - barHalfH),
                                    end = Offset(barX, fy + barHalfH),
                                    strokeWidth = 2f
                                )
                                val evSpan = (state.evMax - state.evMin).coerceAtLeast(1)
                                val evNorm = (state.evIndex - state.evMin).toFloat() / evSpan.toFloat()
                                val sunY = (fy + barHalfH) - evNorm * (barHalfH * 2f)
                                drawCircle(color = IosYellow, radius = 5.dp.toPx(), center = Offset(barX, sunY))
                            }
                        }

                        // Countdown Timer Overlay
                        if (state.countdownRemainingSec > 0) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "${state.countdownRemainingSec}",
                                    color = IosYellow,
                                    fontSize = 72.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        // Portrait Mode: Dual Sliders (Exposure + Shadows)
                        if (state.mode == CameraMode.PORTRAIT && !showFilterStrip && !showEvSlider) {
                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .background(Color.Black.copy(alpha = 0.45f))
                                    .padding(horizontal = 14.dp, vertical = 4.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("Sáng", color = Color.White, fontSize = 10.sp, modifier = Modifier.width(48.dp))
                                    Slider(
                                        value = state.colorParams.exposureOffset,
                                        onValueChange = { onUpdateColorParams(state.colorParams.copy(exposureOffset = it)) },
                                        valueRange = -1.0f..1.0f,
                                        colors = SliderDefaults.colors(thumbColor = IosYellow, activeTrackColor = IosYellow),
                                        modifier = Modifier.weight(1f).height(22.dp)
                                    )
                                    Text(String.format("%+.1f", state.colorParams.exposureOffset), color = IosYellow, fontSize = 10.sp, modifier = Modifier.width(34.dp))
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("Shadow", color = Color.White, fontSize = 10.sp, modifier = Modifier.width(48.dp))
                                    Slider(
                                        value = state.colorParams.shadowLift,
                                        onValueChange = { onUpdateColorParams(state.colorParams.copy(shadowLift = it)) },
                                        valueRange = 0f..0.75f,
                                        colors = SliderDefaults.colors(thumbColor = IosYellow, activeTrackColor = IosYellow),
                                        modifier = Modifier.weight(1f).height(22.dp)
                                    )
                                    Text("${(state.colorParams.shadowLift * 100).roundToInt()}%", color = IosYellow, fontSize = 10.sp, modifier = Modifier.width(34.dp))
                                }
                            }
                        }

                        // Optional Kelvin White Balance Bar (Photo mode)
                        if (state.mode == CameraMode.PHOTO && showKelvinBar) {
                            Row(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .background(Color.Black.copy(alpha = 0.6f))
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (state.kelvinManualEnabled) "${state.kelvinValue}K" else "AWB Auto",
                                    color = IosYellow,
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
                                    colors = SliderDefaults.colors(thumbColor = IosYellow, activeTrackColor = IosYellow),
                                    modifier = Modifier.weight(1f).height(24.dp)
                                )
                            }
                        }

                        // EV Slider (Hidden by default)
                        androidx.compose.animation.AnimatedVisibility(
                            visible = showEvSlider,
                            enter = fadeIn(),
                            exit = fadeOut(),
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color.Black.copy(alpha = 0.72f))
                                    .padding(horizontal = 12.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "EV ${String.format("%+.1f", state.evIndex * state.evStep)}",
                                    color = IosYellow,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.width(56.dp)
                                )
                                Slider(
                                    value = state.evIndex.toFloat(),
                                    onValueChange = { onEvChange(it.toInt()) },
                                    valueRange = state.evMin.toFloat()..state.evMax.toFloat(),
                                    colors = SliderDefaults.colors(thumbColor = IosYellow, activeTrackColor = IosYellow),
                                    modifier = Modifier.weight(1f).height(26.dp)
                                )
                                Text(
                                    "Đóng",
                                    color = Color.White.copy(alpha = 0.7f),
                                    fontSize = 10.sp,
                                    modifier = Modifier
                                        .clickable { showEvSlider = false }
                                        .padding(start = 6.dp)
                                )
                            }
                        }

                        // Leica & iPhone Filter Strip
                        androidx.compose.animation.AnimatedVisibility(
                            visible = showFilterStrip,
                            enter = slideInVertically { it / 2 } + fadeIn(),
                            exit = slideOutVertically { it / 2 } + fadeOut(),
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            FilterStripBar(
                                selectedFilter = state.colorParams.filterPreset,
                                onSelectFilter = onSelectFilterPreset,
                                onOpenFullColorSheet = {
                                    showFilterStrip = false
                                    onOpenColorSheet()
                                }
                            )
                        }

                        // BOTTOM-LEFT PREVIEW APERTURE SELECTOR (Physical f/1.4..f/2.0 + Bokeh f-stops)
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(start = 10.dp, bottom = apertureBottomOffset),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            androidx.compose.animation.AnimatedVisibility(
                                visible = showApertureMenu,
                                enter = fadeIn() + slideInVertically { it / 3 },
                                exit = fadeOut() + slideOutVertically { it / 3 }
                            ) {
                                Column(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(Color(0xDD141416))
                                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (lensApertures.isNotEmpty()) {
                                        Text(
                                            text = if (lensApertures.size > 1) "Khẩu độ ống kính" else "Khẩu độ cố định",
                                            color = Color.White.copy(alpha = 0.7f),
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            lensApertures.forEach { ap ->
                                                val selected = activePhysicalAperture != null && abs(activePhysicalAperture - ap) < 0.05f
                                                Box(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(9.dp))
                                                        .background(if (selected) IosYellow else Color.White.copy(alpha = 0.12f))
                                                        .clickable(enabled = lensApertures.size > 1) {
                                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                            onSelectPhysicalAperture(ap)
                                                            if (state.mode != CameraMode.PRODUCT && state.mode != CameraMode.PORTRAIT) {
                                                                showApertureMenu = false
                                                            }
                                                        }
                                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                                ) {
                                                    Text(
                                                        "f/$ap",
                                                        color = if (selected) Color.Black else Color.White,
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    if (state.mode == CameraMode.PRODUCT || state.mode == CameraMode.PORTRAIT) {
                                        Text(
                                            text = "Xóa phông (Bokeh)",
                                            color = Color.White.copy(alpha = 0.7f),
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            BokehStrength.entries.forEach { strength ->
                                                val selected = state.bokehStrength == strength
                                                Box(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(9.dp))
                                                        .background(if (selected) IosYellow else Color.White.copy(alpha = 0.12f))
                                                        .clickable {
                                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                            onSelectBokehStrength(strength)
                                                            showApertureMenu = false
                                                        }
                                                        .padding(horizontal = 9.dp, vertical = 5.dp)
                                                ) {
                                                    Text(
                                                        text = if (strength == BokehStrength.OFF) "Tắt" else strength.fStopLabel,
                                                        color = if (selected) Color.Black else Color.White,
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // Bottom-left trigger pill inside preview
                            val isBokehMode = (state.mode == CameraMode.PRODUCT || state.mode == CameraMode.PORTRAIT) &&
                                state.bokehStrength != BokehStrength.OFF
                            val pillLabel = buildString {
                                activePhysicalAperture?.let { append("f/$it") } ?: append("f/--")
                                if (isBokehMode) {
                                    append(" · Mờ ${state.bokehStrength.fStopLabel}")
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (showApertureMenu) IosYellow.copy(alpha = 0.25f) else CleanBadgeBg)
                                    .border(
                                        width = 1.dp,
                                        color = if (showApertureMenu || isBokehMode) IosYellow.copy(alpha = 0.8f) else Color.White.copy(alpha = 0.18f),
                                        shape = RoundedCornerShape(14.dp)
                                    )
                                    .clickable {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        showApertureMenu = !showApertureMenu
                                    }
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    Icons.Default.Camera,
                                    contentDescription = "Khẩu độ",
                                    tint = if (showApertureMenu || isBokehMode) IosYellow else Color.White,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = pillLabel,
                                    color = if (showApertureMenu || isBokehMode) IosYellow else Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        // iPhone Chevron Advanced Control Drawer
                        androidx.compose.animation.AnimatedVisibility(
                            visible = showChevronDrawer,
                            enter = slideInVertically { -it / 2 } + fadeIn(),
                            exit = slideOutVertically { -it / 2 } + fadeOut(),
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(Color.Black.copy(alpha = 0.78f))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ChevronControlItem(
                                    icon = Icons.Default.Exposure,
                                    label = if (state.evIndex == 0) "EV" else String.format("%+.1f", state.evIndex * state.evStep),
                                    active = showEvSlider || state.evIndex != 0,
                                    onClick = { showEvSlider = !showEvSlider }
                                )
                                ChevronControlItem(
                                    icon = Icons.Default.FilterVintage,
                                    label = "Bộ lọc",
                                    active = showFilterStrip || state.colorParams.filterPreset != ColorFilterPreset.ORIGINAL,
                                    onClick = { showFilterStrip = !showFilterStrip }
                                )
                                if (state.mode != CameraMode.VIDEO) {
                                    ChevronControlItem(
                                        icon = Icons.Default.AspectRatio,
                                        label = state.aspectRatio.label,
                                        active = state.aspectRatio.name != "RATIO_4_3",
                                        onClick = onCycleAspectRatio
                                    )
                                    ChevronControlItem(
                                        icon = Icons.Default.Timer,
                                        label = state.timerOption.label,
                                        active = state.timerOption != TimerOption.OFF,
                                        onClick = onCycleTimer
                                    )
                                }
                                ChevronControlItem(
                                    icon = Icons.Default.GridOn,
                                    label = "Lưới",
                                    active = state.showGrid,
                                    onClick = onToggleGrid
                                )
                                ChevronControlItem(
                                    icon = if (state.aeLocked && state.awbLocked) Icons.Default.Lock else Icons.Default.LockOpen,
                                    label = "AE/WB",
                                    active = state.aeLocked && state.awbLocked,
                                    onClick = onToggleAeWbLock
                                )
                                if (state.mode == CameraMode.PHOTO) {
                                    ChevronControlItem(
                                        icon = Icons.Default.WbSunny,
                                        label = if (state.kelvinManualEnabled) "${state.kelvinValue}K" else "AWB",
                                        active = state.kelvinManualEnabled,
                                        onClick = { showKelvinBar = !showKelvinBar }
                                    )
                                }
                            }
                        }

                        // Shutter flash animation
                        androidx.compose.animation.AnimatedVisibility(
                            visible = shutterFlash,
                            enter = fadeIn(),
                            exit = fadeOut(),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            Box(modifier = Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.35f)))
                        }
                    }

                    // Floating status pill
                    state.statusBanner?.let { msg ->
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 12.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color(0xCC141416))
                                .padding(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Text(msg, color = Color.White, fontSize = 12.sp)
                        }
                    }
                }

                // ZOOM & MODE ROW FLUSH AGAINST PREVIEW BOTTOM EDGE
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(CleanBlack)
                        .padding(top = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ZoomWheelControl(
                        availableLenses = state.availableLenses,
                        activeLens = state.activeLens,
                        currentZoom = state.continuousZoomRatio,
                        minZoom = state.minHardwareZoom,
                        maxZoom = state.maxHardwareZoom,
                        enabled = !state.isRecording && state.activeLens != LensSlot.FRONT,
                        onSelectLens = onSelectLens,
                        onContinuousZoomChange = onContinuousZoomChange
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        CameraMode.entries.forEach { mode ->
                            val selected = state.mode == mode
                            Text(
                                text = mode.label.uppercase(),
                                color = if (selected) IosYellow else Color.White.copy(alpha = 0.62f),
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 12.sp,
                                letterSpacing = 0.4.sp,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onSelectMode(mode) }
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                // SHUTTER + THUMBNAIL + FLIP CENTERED IN REMAINING BOTTOM SPACE
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(CleanBlack)
                        .padding(bottom = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 32.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (state.isRecording) {
                            IconButton(
                                onClick = onToggleVideoPauseResume,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF1C1C1E))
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

                        IosShutterButton(
                            isVideoMode = state.mode == CameraMode.VIDEO,
                            isRecording = state.isRecording,
                            isProcessing = state.processingCount > 0,
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                if (state.mode != CameraMode.VIDEO && state.timerOption == TimerOption.OFF) {
                                    shutterFlash = true
                                }
                                onShutter()
                            }
                        )

                        IconButton(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onToggleFrontBack()
                            },
                            enabled = !state.isRecording,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF1C1C1E))
                        ) {
                            Icon(Icons.Default.Cameraswitch, contentDescription = "Đảo camera", tint = Color.White, modifier = Modifier.size(22.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IosShutterButton(
    isVideoMode: Boolean,
    isRecording: Boolean,
    isProcessing: Boolean,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.88f else 1.0f, label = "ShutterScale")
    val innerCorner by animateDpAsState(if (isRecording) 8.dp else 32.dp, label = "ShutterCorner")
    val innerSize by animateDpAsState(if (isRecording) 28.dp else 58.dp, label = "ShutterInnerSize")

    Box(
        modifier = Modifier
            .size(74.dp)
            .scale(scale)
            .border(3.5.dp, Color.White, CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(innerSize)
                .clip(RoundedCornerShape(innerCorner))
                .background(if (isVideoMode) Color(0xFFFF3B30) else Color.White),
            contentAlignment = Alignment.Center
        ) {
            if (isProcessing && !isVideoMode) {
                CircularProgressIndicator(
                    color = IosYellow,
                    strokeWidth = 2.5.dp,
                    modifier = Modifier.size(28.dp)
                )
            }
        }
    }
}

@Composable
private fun ChevronControlItem(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(if (active) IosYellow.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.1f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                icon,
                contentDescription = label,
                tint = if (active) IosYellow else Color.White,
                modifier = Modifier.size(16.dp)
            )
        }
        Text(
            text = label,
            color = if (active) IosYellow else Color.White.copy(alpha = 0.8f),
            fontSize = 9.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1,
            modifier = Modifier.padding(top = 2.dp)
        )
    }
}

@Composable
private fun TopBadgePill(
    text: String,
    active: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) IosYellow.copy(alpha = 0.22f) else CleanBadgeBg)
            .border(
                width = 1.dp,
                color = if (active) IosYellow else Color.White.copy(alpha = 0.2f),
                shape = RoundedCornerShape(10.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (active) IosYellow else Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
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
            .background(Color(0xFF1C1C1E))
            .border(1.2.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
            .clickable(enabled = item != null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        thumb?.let {
            Image(
                bitmap = it.asImageBitmap(),
                contentDescription = "Thư viện nhanh",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
