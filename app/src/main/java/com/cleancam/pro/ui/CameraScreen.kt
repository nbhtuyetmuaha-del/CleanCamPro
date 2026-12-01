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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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

private val GlassPillFill = Color(0x471E1E22)
private val GlassPillBorder = Color(0x33FFFFFF)
private val GlassCardBg = Color(0xE6222226)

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
    onToggleGoogleHdrPlus: () -> Unit,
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
    var showControlCard by remember { mutableStateOf(false) }
    var showEvSlider by remember { mutableStateOf(false) }
    var showFilterStrip by remember { mutableStateOf(false) }
    var showApertureMenu by remember { mutableStateOf(false) }
    var showKelvinBar by remember { mutableStateOf(false) }
    var verticalEvDragAccum by remember { mutableFloatStateOf(0f) }

    val isVideo = state.mode == CameraMode.VIDEO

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

    val lensApertures = state.currentLensMapping?.apertures ?: emptyList()
    val activePhysicalAperture = state.selectedPhysicalAperture?.takeIf { ap ->
        lensApertures.any { abs(it - ap) < 0.05f }
    } ?: lensApertures.minOrNull()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CleanBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // VIEWFINDER + RAISED ERGONOMIC ACTION BAR
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(CleanBlack)
            ) {
                val stageW = maxWidth
                val stageH = maxHeight

                val topHeaderH = if (isVideo) 0.dp else 44.dp
                // Reserve space for the raised action bar ([Ảnh] [Chụp] [Menu + Lật cam])
                val bottomActionReserve = if (isVideo) 0.dp else 94.dp
                val availPreviewH = (stageH - topHeaderH - bottomActionReserve).coerceAtLeast(240.dp)
                val viewAspect = if (isVideo) {
                    9f / 16f
                } else {
                    state.aspectRatio.widthRatio.toFloat() / state.aspectRatio.heightRatio.toFloat()
                }

                val fitW: androidx.compose.ui.unit.Dp
                val fitH: androidx.compose.ui.unit.Dp
                if (isVideo) {
                    fitW = stageW
                    fitH = stageH
                } else {
                    fitW = min(stageW.value, availPreviewH.value * viewAspect).dp
                    fitH = (fitW.value / viewAspect).dp
                }

                // Non-video Top Header
                if (!isVideo) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(topHeaderH)
                            .padding(horizontal = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(GlassPillFill)
                                .border(0.8.dp, GlassPillBorder, CircleShape)
                                .clickable { onOpenSettings() }
                                .padding(horizontal = 12.dp, vertical = 5.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("Cài đặt", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val flashIcon = when (state.flashMode) {
                                FlashMode.OFF -> Icons.Default.FlashOff
                                FlashMode.AUTO -> Icons.Default.FlashAuto
                                FlashMode.ON -> Icons.Default.FlashOn
                                FlashMode.TORCH -> Icons.Default.Highlight
                            }
                            Icon(
                                imageVector = flashIcon,
                                contentDescription = "Đèn Flash",
                                tint = if (state.flashMode == FlashMode.OFF) Color.White.copy(alpha = 0.75f) else IosYellow,
                                modifier = Modifier
                                    .size(20.dp)
                                    .clickable { onCycleFlash() }
                            )

                            if (state.colorParams.filterPreset != ColorFilterPreset.ORIGINAL) {
                                Icon(
                                    imageVector = Icons.Default.FilterVintage,
                                    contentDescription = "Bộ lọc",
                                    tint = IosYellow,
                                    modifier = Modifier
                                        .size(19.dp)
                                        .clickable { showFilterStrip = !showFilterStrip }
                                )
                            }

                            if (state.aeLocked || state.awbLocked) {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = "Khóa AE/WB",
                                    tint = IosYellow,
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clickable { onToggleAeWbLock() }
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (state.googleHdrPlusEnabled) IosYellow.copy(alpha = 0.22f) else GlassPillFill)
                                    .border(
                                        width = 0.8.dp,
                                        color = if (state.googleHdrPlusEnabled) IosYellow else GlassPillBorder,
                                        shape = CircleShape
                                    )
                                    .clickable {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onToggleGoogleHdrPlus()
                                    }
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = "HDR+",
                                    color = if (state.googleHdrPlusEnabled) IosYellow else Color.White.copy(alpha = 0.72f),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        if (state.timerOption != TimerOption.OFF) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(IosYellow.copy(alpha = 0.2f))
                                    .border(0.8.dp, IosYellow, CircleShape)
                                    .clickable { onCycleTimer() }
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text(state.timerOption.label, color = IosYellow, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        } else {
                            Icon(
                                imageVector = Icons.Default.Tune,
                                contentDescription = "Màu sắc & LUT",
                                tint = Color.White.copy(alpha = 0.85f),
                                modifier = Modifier
                                    .size(20.dp)
                                    .clickable { onOpenColorSheet() }
                            )
                        }
                    }
                }

                // PREVIEW SURFACE CONTAINER
                Box(
                    modifier = Modifier
                        .padding(top = topHeaderH)
                        .width(fitW)
                        .height(fitH)
                        .align(if (isVideo) Alignment.Center else Alignment.TopCenter)
                        .clip(RoundedCornerShape(if (isVideo) 18.dp else 4.dp))
                        .background(Color.Black)
                        .pointerInput(state.mode, state.evIndex, state.evMin, state.evMax) {
                            detectTapGestures(
                                onTap = { offset ->
                                    showApertureMenu = false
                                    showControlCard = false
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

                    // Grid 3x3 + Horizon Leveler + Focus Reticle
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        if (state.showGrid) {
                            val gridColor = Color.White.copy(alpha = 0.20f)
                            drawLine(gridColor, Offset(size.width / 3f, 0f), Offset(size.width / 3f, size.height), 1.2f)
                            drawLine(gridColor, Offset(2f * size.width / 3f, 0f), Offset(2f * size.width / 3f, size.height), 1.2f)
                            drawLine(gridColor, Offset(0f, size.height / 3f), Offset(size.width, size.height / 3f), 1.2f)
                            drawLine(gridColor, Offset(0f, 2f * size.height / 3f), Offset(size.width, 2f * size.height / 3f), 1.2f)
                        }

                        if (state.showLeveler) {
                            val cx = size.width / 2f
                            val cy = size.height / 2f
                            val rad = Math.toRadians((-state.horizonRollDeg).toDouble())
                            val halfLen = 46.dp.toPx()
                            val dx = (cos(rad) * halfLen).toFloat()
                            val dy = (sin(rad) * halfLen).toFloat()
                            val isLevel = abs(state.horizonRollDeg) < 1.5f
                            val levelColor = if (isLevel) IosYellow else Color.White.copy(alpha = 0.55f)
                            drawLine(levelColor, Offset(cx - dx, cy - dy), Offset(cx + dx, cy + dy), strokeWidth = 2.4f)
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

                    // VIDEO MODE FLOATING TOP OVERLAY
                    if (isVideo) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.TopCenter)
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color.Black.copy(alpha = 0.45f), Color.Transparent)
                                    )
                                )
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterStart)
                                    .clip(CircleShape)
                                    .background(GlassPillFill)
                                    .border(0.8.dp, GlassPillBorder, CircleShape)
                                    .clickable { onOpenVideoSettings() }
                                    .padding(horizontal = 11.dp, vertical = 5.dp)
                            ) {
                                Text("Cài đặt", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                            }

                            if (state.isRecording) {
                                val mins = state.recordingDurationSec / 60
                                val secs = state.recordingDurationSec % 60
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(if (state.isRecordingPaused) IosYellow else Color(0xFFFF3B30))
                                        .padding(horizontal = 12.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = String.format("%02d:%02d", mins, secs),
                                        color = if (state.isRecordingPaused) Color.Black else Color.White,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            } else {
                                Row(
                                    modifier = Modifier.align(Alignment.Center),
                                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val flashIcon = when (state.flashMode) {
                                        FlashMode.OFF -> Icons.Default.FlashOff
                                        FlashMode.AUTO -> Icons.Default.FlashAuto
                                        FlashMode.ON -> Icons.Default.FlashOn
                                        FlashMode.TORCH -> Icons.Default.Highlight
                                    }
                                    Icon(
                                        imageVector = flashIcon,
                                        contentDescription = "Đèn Flash",
                                        tint = if (state.flashMode == FlashMode.OFF) Color.White else IosYellow,
                                        modifier = Modifier
                                            .size(21.dp)
                                            .clickable { onCycleFlash() }
                                    )

                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { onToggleVideoResolution() }
                                            .padding(horizontal = 4.dp)
                                    ) {
                                        Text(
                                            text = state.videoQuality.resBadge,
                                            color = if (state.videoQuality.width >= 3840) IosYellow else Color.White,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                            lineHeight = 14.sp
                                        )
                                        Text(
                                            text = state.videoQuality.fpsBadge,
                                            color = if (state.videoQuality.fps >= 60) IosYellow else Color.White.copy(alpha = 0.9f),
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            lineHeight = 11.sp,
                                            modifier = Modifier.clickable { onToggleVideoFps() }
                                        )
                                    }
                                }
                            }

                            Icon(
                                imageVector = if (state.awbLocked) Icons.Default.Lock else Icons.Default.LockOpen,
                                contentDescription = "Khóa WB/AE",
                                tint = if (state.awbLocked) IosYellow else Color.White.copy(alpha = 0.85f),
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .size(20.dp)
                                    .clickable { onToggleAeWbLock() }
                            )
                        }
                    }

                    // Countdown Timer Overlay
                    if (state.countdownRemainingSec > 0) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text = "${state.countdownRemainingSec}",
                                color = IosYellow,
                                fontSize = 72.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    // Portrait Mode: Dual Sliders placed ABOVE zoom + bottom-left aperture (zero overlap!)
                    val previewBottomGuard = if (isVideo) 150.dp else 60.dp
                    if (state.mode == CameraMode.PORTRAIT && !showFilterStrip && !showEvSlider && !showControlCard) {
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = previewBottomGuard, start = 14.dp, end = 14.dp)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.Black.copy(alpha = 0.45f))
                                .padding(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Sáng", color = Color.White, fontSize = 10.sp, modifier = Modifier.width(46.dp))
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
                                Text("Shadow", color = Color.White, fontSize = 10.sp, modifier = Modifier.width(46.dp))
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

                    // Kelvin bar (Photo mode)
                    if (state.mode == CameraMode.PHOTO && showKelvinBar) {
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = previewBottomGuard, start = 12.dp, end = 12.dp)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.Black.copy(alpha = 0.65f))
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (state.kelvinManualEnabled) "${state.kelvinValue}K" else "AWB Tự động",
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

                    // EV Slider
                    androidx.compose.animation.AnimatedVisibility(
                        visible = showEvSlider,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = previewBottomGuard, start = 14.dp, end = 14.dp)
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
                            .padding(bottom = previewBottomGuard, start = 8.dp, end = 8.dp)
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

                    // FLOATING ZOOM WHEEL AT BOTTOM-CENTER OF PREVIEW
                    ZoomWheelControl(
                        availableLenses = state.availableLenses,
                        activeLens = state.activeLens,
                        currentZoom = state.continuousZoomRatio,
                        minZoom = state.minHardwareZoom,
                        maxZoom = state.maxHardwareZoom,
                        enabled = !state.isRecording && state.activeLens != LensSlot.FRONT,
                        onSelectLens = onSelectLens,
                        onContinuousZoomChange = onContinuousZoomChange,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = if (isVideo) 108.dp else 10.dp)
                    )

                    // BOTTOM-LEFT PREVIEW APERTURE SELECTOR (Fixed cleanly in original bottom-left corner!)
                    val apertureCornerBottom = if (isVideo) 108.dp else 10.dp
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = 10.dp, bottom = apertureCornerBottom),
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
                                    .background(GlassCardBg)
                                    .border(0.8.dp, GlassPillBorder, RoundedCornerShape(14.dp))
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

                        val isBokehMode = (state.mode == CameraMode.PRODUCT || state.mode == CameraMode.PORTRAIT) &&
                            state.bokehStrength != BokehStrength.OFF
                        val pillLabel = buildString {
                            activePhysicalAperture?.let { append("f/$it") } ?: append("f/--")
                            if (isBokehMode) {
                                append(" · ${state.bokehStrength.fStopLabel}")
                            }
                        }
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (showApertureMenu) IosYellow.copy(alpha = 0.25f) else GlassPillFill)
                                .border(
                                    width = 0.9.dp,
                                    color = if (showApertureMenu || isBokehMode) IosYellow.copy(alpha = 0.85f) else GlassPillBorder,
                                    shape = CircleShape
                                )
                                .clickable {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    showApertureMenu = !showApertureMenu
                                }
                                .padding(horizontal = 9.dp, vertical = 6.dp),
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

                    // VIDEO MODE FLOATING ERGONOMIC ACTION BAR: [Ảnh / Pause] [Quay] [Menu + Lật cam]
                    if (isVideo) {
                        ErgonomicActionRow(
                            isVideoMode = true,
                            isRecording = state.isRecording,
                            isRecordingPaused = state.isRecordingPaused,
                            isProcessing = false,
                            lastCaptured = state.lastCaptured,
                            controlCardOpen = showControlCard,
                            onOpenPreview = { state.lastCaptured?.let(onOpenPreview) },
                            onTogglePauseResume = onToggleVideoPauseResume,
                            onShutter = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onShutter()
                            },
                            onToggleControlCard = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                showControlCard = !showControlCard
                            },
                            onToggleFrontBack = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onToggleFrontBack()
                            },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 16.dp)
                        )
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

                // NON-VIDEO RAISED ERGONOMIC ACTION BAR: [Xem ảnh] [Chụp] [Menu + Lật cam]
                if (!isVideo) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(bottomActionReserve),
                        contentAlignment = Alignment.Center
                    ) {
                        ErgonomicActionRow(
                            isVideoMode = false,
                            isRecording = false,
                            isRecordingPaused = false,
                            isProcessing = state.processingCount > 0,
                            lastCaptured = state.lastCaptured,
                            controlCardOpen = showControlCard,
                            onOpenPreview = { state.lastCaptured?.let(onOpenPreview) },
                            onTogglePauseResume = {},
                            onShutter = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                if (state.timerOption == TimerOption.OFF) {
                                    shutterFlash = true
                                }
                                onShutter()
                            },
                            onToggleControlCard = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                showControlCard = !showControlCard
                            },
                            onToggleFrontBack = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onToggleFrontBack()
                            }
                        )
                    }
                }

                // Floating status toast
                state.statusBanner?.let { msg ->
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = if (isVideo) 58.dp else 50.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xCC141416))
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text(msg, color = Color.White, fontSize = 12.sp)
                    }
                }
            }

            // RAISED BOTTOM MODE PILL BAR (Centered cleanly with comfortable bottom margin)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(CleanBlack)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .padding(bottom = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(28.dp))
                        .background(Color(0x28FFFFFF))
                        .border(0.8.dp, GlassPillBorder, RoundedCornerShape(28.dp))
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 5.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CameraMode.entries.forEach { mode ->
                        val selected = state.mode == mode
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(22.dp))
                                .background(if (selected) Color(0x38FFFFFF) else Color.Transparent)
                                .border(
                                    width = if (selected) 0.7.dp else 0.dp,
                                    color = if (selected) Color(0x4DFFFFFF) else Color.Transparent,
                                    shape = RoundedCornerShape(22.dp)
                                )
                                .clickable {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelectMode(mode)
                                }
                                .padding(horizontal = 14.dp, vertical = 7.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = mode.label.uppercase(),
                                color = if (selected) IosYellow else Color.White.copy(alpha = 0.78f),
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                                fontSize = 11.sp,
                                letterSpacing = 0.3.sp,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        // VIETNAMESE LIQUID-GLASS 6-DOT CONTROL CARD
        androidx.compose.animation.AnimatedVisibility(
            visible = showControlCard,
            enter = slideInVertically { it / 2 } + fadeIn(),
            exit = slideOutVertically { it / 2 } + fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 14.dp, vertical = 14.dp)
        ) {
            LiquidGlassControlCard(
                state = state,
                showEvSlider = showEvSlider,
                showFilterStrip = showFilterStrip,
                showKelvinBar = showKelvinBar,
                onDismiss = { showControlCard = false },
                onCycleFlash = onCycleFlash,
                onCycleAspectRatio = onCycleAspectRatio,
                onCycleTimer = onCycleTimer,
                onToggleEv = {
                    showControlCard = false
                    showEvSlider = !showEvSlider
                },
                onToggleFilter = {
                    showControlCard = false
                    showFilterStrip = !showFilterStrip
                },
                onToggleGrid = onToggleGrid,
                onToggleAeWbLock = onToggleAeWbLock,
                onToggleGoogleHdrPlus = onToggleGoogleHdrPlus,
                onToggleKelvin = {
                    showControlCard = false
                    showKelvinBar = !showKelvinBar
                },
                onOpenSettings = {
                    showControlCard = false
                    onOpenSettings()
                },
                onOpenVideoSettings = {
                    showControlCard = false
                    onOpenVideoSettings()
                }
            )
        }
    }
}

@Composable
private fun ErgonomicActionRow(
    isVideoMode: Boolean,
    isRecording: Boolean,
    isRecordingPaused: Boolean,
    isProcessing: Boolean,
    lastCaptured: CapturedMediaItem?,
    controlCardOpen: Boolean,
    onOpenPreview: () -> Unit,
    onTogglePauseResume: () -> Unit,
    onShutter: () -> Unit,
    onToggleControlCard: () -> Unit,
    onToggleFrontBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        // Left: Gallery Thumbnail (or Pause/Resume while recording)
        Box(modifier = Modifier.align(Alignment.CenterStart)) {
            if (isRecording) {
                IconButton(
                    onClick = onTogglePauseResume,
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(GlassPillFill)
                        .border(0.8.dp, GlassPillBorder, CircleShape)
                ) {
                    Icon(
                        if (isRecordingPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                        contentDescription = "Tạm dừng / Tiếp tục",
                        tint = Color.White
                    )
                }
            } else {
                ThumbnailCircleButton(
                    item = lastCaptured,
                    onClick = onOpenPreview
                )
            }
        }

        // Center: iOS Shutter Button
        IosShutterButton(
            isVideoMode = isVideoMode,
            isRecording = isRecording,
            isProcessing = isProcessing,
            onClick = onShutter
        )

        // Right: 6-dot Control Menu + Flip Camera (raised for easy one-hand reach)
        Row(
            modifier = Modifier.align(Alignment.CenterEnd),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(if (controlCardOpen) IosYellow.copy(alpha = 0.25f) else GlassPillFill)
                    .border(
                        width = 0.8.dp,
                        color = if (controlCardOpen) IosYellow else GlassPillBorder,
                        shape = CircleShape
                    )
                    .clickable(onClick = onToggleControlCard),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Apps,
                    contentDescription = "Bảng điều khiển",
                    tint = if (controlCardOpen) IosYellow else Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }

            IconButton(
                onClick = onToggleFrontBack,
                enabled = !isRecording,
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(GlassPillFill)
                    .border(0.8.dp, GlassPillBorder, CircleShape)
            ) {
                Icon(Icons.Default.Cameraswitch, contentDescription = "Đảo camera", tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun LiquidGlassControlCard(
    state: CameraUiState,
    showEvSlider: Boolean,
    showFilterStrip: Boolean,
    showKelvinBar: Boolean,
    onDismiss: () -> Unit,
    onCycleFlash: () -> Unit,
    onCycleAspectRatio: () -> Unit,
    onCycleTimer: () -> Unit,
    onToggleEv: () -> Unit,
    onToggleFilter: () -> Unit,
    onToggleGrid: () -> Unit,
    onToggleAeWbLock: () -> Unit,
    onToggleGoogleHdrPlus: () -> Unit,
    onToggleKelvin: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenVideoSettings: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(GlassCardBg)
            .border(1.dp, Color(0x38FFFFFF), RoundedCornerShape(28.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .width(36.dp)
                .height(4.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.35f))
                .clickable { onDismiss() }
        )

        if (state.mode == CameraMode.VIDEO) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                GlassGridTile(
                    icon = if (state.flashMode == FlashMode.OFF) Icons.Default.FlashOff else Icons.Default.Highlight,
                    label = "ĐÈN FLASH",
                    active = state.flashMode != FlashMode.OFF,
                    onClick = onCycleFlash
                )
                GlassGridTile(
                    icon = Icons.Default.Exposure,
                    label = if (state.evIndex == 0) "ĐỘ SÁNG" else String.format("%+.1f EV", state.evIndex * state.evStep),
                    active = showEvSlider || state.evIndex != 0,
                    onClick = onToggleEv
                )
                GlassGridTile(
                    icon = null,
                    badgeText = "${state.videoQuality.resBadge}\n${state.videoQuality.fpsBadge}",
                    label = "ĐỊNH DẠNG",
                    active = state.videoQuality.width >= 3840 || state.videoQuality.fps >= 60,
                    onClick = onOpenVideoSettings
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    GlassGridTile(
                        icon = when (state.flashMode) {
                            FlashMode.OFF -> Icons.Default.FlashOff
                            FlashMode.AUTO -> Icons.Default.FlashAuto
                            FlashMode.ON -> Icons.Default.FlashOn
                            FlashMode.TORCH -> Icons.Default.Highlight
                        },
                        label = "ĐÈN FLASH",
                        active = state.flashMode != FlashMode.OFF,
                        onClick = onCycleFlash
                    )
                    GlassGridTile(
                        icon = Icons.Default.AspectRatio,
                        badgeText = state.aspectRatio.label,
                        label = "TỈ LỆ",
                        active = state.aspectRatio.name != "RATIO_4_3",
                        onClick = onCycleAspectRatio
                    )
                    GlassGridTile(
                        icon = Icons.Default.Timer,
                        label = if (state.timerOption == TimerOption.OFF) "HẸN GIỜ" else state.timerOption.label,
                        active = state.timerOption != TimerOption.OFF,
                        onClick = onCycleTimer
                    )
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    GlassGridTile(
                        icon = Icons.Default.Exposure,
                        label = if (state.evIndex == 0) "ĐỘ SÁNG" else String.format("%+.1f EV", state.evIndex * state.evStep),
                        active = showEvSlider || state.evIndex != 0,
                        onClick = onToggleEv
                    )
                    GlassGridTile(
                        icon = Icons.Default.FilterVintage,
                        label = "BỘ LỌC",
                        active = showFilterStrip || state.colorParams.filterPreset != ColorFilterPreset.ORIGINAL,
                        onClick = onToggleFilter
                    )
                    GlassGridTile(
                        icon = Icons.Default.GridOn,
                        label = "LƯỚI 3x3",
                        active = state.showGrid,
                        onClick = onToggleGrid
                    )
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    GlassGridTile(
                        icon = if (state.aeLocked && state.awbLocked) Icons.Default.Lock else Icons.Default.LockOpen,
                        label = "KHÓA SÁNG",
                        active = state.aeLocked && state.awbLocked,
                        onClick = onToggleAeWbLock
                    )
                    GlassGridTile(
                        icon = Icons.Default.WbSunny,
                        label = if (state.kelvinManualEnabled) "${state.kelvinValue}K" else "NHIỆT MÀU",
                        active = showKelvinBar || state.kelvinManualEnabled,
                        onClick = onToggleKelvin
                    )
                    GlassGridTile(
                        icon = Icons.Default.Settings,
                        label = "CÀI ĐẶT",
                        active = false,
                        onClick = onOpenSettings
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            if (state.googleHdrPlusEnabled) IosYellow.copy(alpha = 0.18f)
                            else Color(0x1CFFFFFF)
                        )
                        .border(
                            width = 0.9.dp,
                            color = if (state.googleHdrPlusEnabled) IosYellow else GlassPillBorder,
                            shape = RoundedCornerShape(16.dp)
                        )
                        .clickable { onToggleGoogleHdrPlus() }
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "GOOGLE HDR+ (PIXEL ĐA KHUNG)",
                                color = if (state.googleHdrPlusEnabled) IosYellow else Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Chụp 4 khung khử rung & kéo chi tiết vùng sáng/tối",
                                color = Color.White.copy(alpha = 0.65f),
                                fontSize = 10.sp
                            )
                        }
                        Text(
                            text = if (state.googleHdrPlusEnabled) "BẬT" else "TẮT",
                            color = if (state.googleHdrPlusEnabled) IosYellow else Color.White.copy(alpha = 0.72f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GlassGridTile(
    icon: ImageVector?,
    badgeText: String? = null,
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(88.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(if (active) IosYellow.copy(alpha = 0.22f) else Color(0xFF141416))
                .border(
                    width = if (active) 1.dp else 0.5.dp,
                    color = if (active) IosYellow else Color.White.copy(alpha = 0.14f),
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            if (badgeText != null) {
                Text(
                    text = badgeText,
                    color = if (active) IosYellow else Color.White,
                    fontSize = 12.sp,
                    lineHeight = 13.sp,
                    textAlign = TextAlign.Center,
                    fontWeight = FontWeight.Bold
                )
            } else if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = if (active) IosYellow else Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = label,
            color = if (active) IosYellow else Color.White.copy(alpha = 0.85f),
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.3.sp,
            maxLines = 1
        )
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
            .size(72.dp)
            .scale(scale)
            .border(3.dp, Color.White, CircleShape)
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
private fun ThumbnailCircleButton(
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
            .size(46.dp)
            .clip(CircleShape)
            .background(Color(0xFF222226))
            .border(1.dp, GlassPillBorder, CircleShape)
            .clickable(enabled = item != null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        thumb?.let {
            Image(
                bitmap = it.asImageBitmap(),
                contentDescription = "Xem ảnh gần nhất",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
