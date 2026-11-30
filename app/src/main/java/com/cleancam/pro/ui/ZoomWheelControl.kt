package com.cleancam.pro.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cleancam.pro.model.LensSlot
import com.cleancam.pro.ui.theme.CleanBadgeBg
import com.cleancam.pro.ui.theme.IosYellow
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun ZoomWheelControl(
    availableLenses: List<LensSlot>,
    activeLens: LensSlot,
    currentZoom: Float,
    minZoom: Float,
    maxZoom: Float,
    enabled: Boolean,
    onSelectLens: (LensSlot) -> Unit,
    onContinuousZoomChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    var dialExpanded by remember { mutableStateOf(false) }
    var lastInteractionTick by remember { mutableStateOf(0L) }
    var isDragging by remember { mutableStateOf(false) }

    // Normalized logarithmic slider t in [0..1] for natural optical zoom feel
    val safeMin = minZoom.coerceAtLeast(0.5f)
    val safeMax = maxZoom.coerceAtLeast(3.0f)

    fun zoomToT(z: Float): Float {
        val clamped = z.coerceIn(safeMin, safeMax)
        return (ln(clamped / safeMin) / ln(safeMax / safeMin)).coerceIn(0f, 1f)
    }

    fun tToZoom(t: Float): Float {
        val clampedT = t.coerceIn(0f, 1f)
        return safeMin * (safeMax / safeMin).pow(clampedT)
    }

    var dragT by remember(currentZoom) { mutableFloatStateOf(zoomToT(currentZoom)) }
    var lastHapticStep by remember { mutableStateOf(-1) }

    // Auto-collapse after 1.8s of inactivity
    LaunchedEffect(dialExpanded, lastInteractionTick, isDragging) {
        if (dialExpanded && !isDragging) {
            delay(1800)
            dialExpanded = false
        }
    }

    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        AnimatedContent(
            targetState = dialExpanded,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "ZoomWheelTransition"
        ) { expanded ->
            if (!expanded) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(CleanBadgeBg)
                        .pointerInput(enabled) {
                            if (!enabled) return@pointerInput
                            detectHorizontalDragGestures(
                                onDragStart = {
                                    dialExpanded = true
                                    isDragging = true
                                    dragT = zoomToT(currentZoom)
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                },
                                onDragEnd = {
                                    isDragging = false
                                    lastInteractionTick = System.currentTimeMillis()
                                },
                                onDragCancel = {
                                    isDragging = false
                                    lastInteractionTick = System.currentTimeMillis()
                                },
                                onHorizontalDrag = { _, dragAmount ->
                                    dragT = (dragT - dragAmount / 520f).coerceIn(0f, 1f)
                                    val z = tToZoom(dragT)
                                    val step = (z * 10f).roundToInt()
                                    if (step != lastHapticStep) {
                                        lastHapticStep = step
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    onContinuousZoomChange(z)
                                    lastInteractionTick = System.currentTimeMillis()
                                }
                            )
                        }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    availableLenses.forEach { slot ->
                        val selected = activeLens == slot
                        val displayLabel = if (selected && abs(currentZoom - slot.targetZoomFallback) > 0.15f && slot != LensSlot.FRONT) {
                            String.format("%.1fx", currentZoom).replace(".0x", "x")
                        } else {
                            slot.label
                        }
                        Box(
                            modifier = Modifier
                                .size(if (selected) 36.dp else 32.dp)
                                .clip(CircleShape)
                                .background(if (selected) Color(0xFF262629) else Color.Transparent)
                                .border(
                                    width = if (selected) 1.2.dp else 0.dp,
                                    color = if (selected) IosYellow.copy(alpha = 0.7f) else Color.Transparent,
                                    shape = CircleShape
                                )
                                .pointerInput(slot, enabled) {
                                    detectTapGestures(
                                        onTap = {
                                            if (enabled) {
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onSelectLens(slot)
                                            }
                                        },
                                        onLongPress = {
                                            if (enabled) {
                                                dialExpanded = true
                                                dragT = zoomToT(currentZoom)
                                                lastInteractionTick = System.currentTimeMillis()
                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            }
                                        }
                                    )
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = displayLabel,
                                color = if (selected) IosYellow else Color.White,
                                fontSize = if (selected) 11.sp else 10.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1
                            )
                        }
                    }
                }
            } else {
                // iPhone Semi-Circular Arc Zoom Dial
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(Color(0xCC0C0C0E))
                        .pointerInput(enabled) {
                            if (!enabled) return@pointerInput
                            detectHorizontalDragGestures(
                                onDragStart = {
                                    isDragging = true
                                    dragT = zoomToT(currentZoom)
                                },
                                onDragEnd = {
                                    isDragging = false
                                    lastInteractionTick = System.currentTimeMillis()
                                },
                                onDragCancel = {
                                    isDragging = false
                                    lastInteractionTick = System.currentTimeMillis()
                                },
                                onHorizontalDrag = { _, dragAmount ->
                                    dragT = (dragT - dragAmount / 620f).coerceIn(0f, 1f)
                                    val z = tToZoom(dragT)
                                    val step = (z * 10f).roundToInt()
                                    if (step != lastHapticStep) {
                                        lastHapticStep = step
                                        val isMajor = listOf(5, 10, 20, 25, 30, 50).contains(step)
                                        haptics.performHapticFeedback(
                                            if (isMajor) HapticFeedbackType.LongPress else HapticFeedbackType.TextHandleMove
                                        )
                                    }
                                    onContinuousZoomChange(z)
                                    lastInteractionTick = System.currentTimeMillis()
                                }
                            )
                        }
                        .padding(top = 6.dp, bottom = 8.dp)
                ) {
                    Text(
                        text = String.format("%.1fx", currentZoom).replace(".0x", "x"),
                        color = IosYellow,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )

                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                    ) {
                        val centerX = size.width / 2f
                        val radius = size.width * 0.56f
                        val arcCenterY = radius + 8.dp.toPx()

                        // Subtle semi-circular arc guide
                        drawCircle(
                            color = Color.White.copy(alpha = 0.14f),
                            radius = radius,
                            center = Offset(centerX, arcCenterY),
                            style = Stroke(width = 1.5f)
                        )

                        // Draw ticks around currentZoom across [-38 deg .. +38 deg]
                        val curT = zoomToT(currentZoom)
                        val tickCount = 36
                        for (i in 0..tickCount) {
                            val tickT = i.toFloat() / tickCount.toFloat()
                            val deltaT = tickT - curT
                            val angleDeg = deltaT * 110f
                            if (abs(angleDeg) > 38f) continue

                            val rad = Math.toRadians((angleDeg - 90.0))
                            val cosA = cos(rad).toFloat()
                            val sinA = sin(rad).toFloat()

                            val isMajor = (i % 6 == 0)
                            val innerR = radius - (if (isMajor) 14.dp.toPx() else 8.dp.toPx())
                            val outerR = radius

                            drawLine(
                                color = if (isMajor) Color.White else Color.White.copy(alpha = 0.45f),
                                start = Offset(centerX + cosA * innerR, arcCenterY + sinA * innerR),
                                end = Offset(centerX + cosA * outerR, arcCenterY + sinA * outerR),
                                strokeWidth = if (isMajor) 2.5f else 1.5f
                            )
                        }

                        // Fixed yellow needle indicator at top center
                        drawLine(
                            color = IosYellow,
                            start = Offset(centerX, arcCenterY - radius - 4.dp.toPx()),
                            end = Offset(centerX, arcCenterY - radius + 18.dp.toPx()),
                            strokeWidth = 4f
                        )
                    }

                    // Quick landmark taps inside expanded dial
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        listOf(0.5f, 1.0f, 2.0f, 2.5f, 3.0f, 5.0f)
                            .filter { it in safeMin..safeMax }
                            .forEach { stop ->
                                val active = abs(currentZoom - stop) < 0.12f
                                Text(
                                    text = if (stop == 1.0f) "1x" else if (stop == 2.0f) "2x" else if (stop == 3.0f) "3x" else if (stop == 5.0f) "5x" else "${stop}x",
                                    color = if (active) IosYellow else Color.White.copy(alpha = 0.7f),
                                    fontSize = 11.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                    modifier = Modifier
                                        .clickable {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            onContinuousZoomChange(stop)
                                            lastInteractionTick = System.currentTimeMillis()
                                        }
                                        .padding(horizontal = 4.dp, vertical = 2.dp)
                                )
                            }
                    }
                }
            }
        }
    }
}
