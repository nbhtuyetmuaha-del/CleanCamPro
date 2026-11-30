package com.cleancam.pro.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cleancam.pro.model.ColorGradingParams
import com.cleancam.pro.model.ColorProfile
import com.cleancam.pro.ui.theme.CleanAccent
import com.cleancam.pro.ui.theme.CleanSurface
import com.cleancam.pro.ui.theme.CleanTextSecondary
import com.cleancam.pro.ui.theme.CleanWarmAmber
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ColorGradingSheet(
    params: ColorGradingParams,
    onUpdate: (ColorGradingParams) -> Unit,
    onPickCubeLut: () -> Unit,
    onClearCubeLut: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = CleanSurface,
        contentColor = Color.White
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Màu sắc & 3D LUT (.cube)", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                OutlinedButton(
                    onClick = {
                        onUpdate(
                            ColorGradingParams(
                                profile = ColorProfile.CLEAN_NATURAL,
                                exposureOffset = 0.0f,
                                shadowLift = 0.22f,
                                saturation = 0.94f,
                                redOrangeSaturation = 0.92f,
                                warmth = 0.0f,
                                lutIntensity = params.lutIntensity,
                                lutName = params.lutName
                            )
                        )
                    }
                ) {
                    Text("Mặc định Clean", fontSize = 11.sp)
                }
            }

            // Profile selector
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ColorProfile.entries.forEach { prof ->
                    val selected = params.profile == prof
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) CleanAccent.copy(alpha = 0.2f) else Color.White.copy(alpha = 0.08f))
                            .border(1.dp, if (selected) CleanAccent else Color.Transparent, RoundedCornerShape(10.dp))
                            .clickable {
                                val next = when (prof) {
                                    ColorProfile.CLEAN_NATURAL -> params.copy(
                                        profile = prof,
                                        shadowLift = 0.22f,
                                        saturation = 0.94f,
                                        redOrangeSaturation = 0.92f
                                    )
                                    ColorProfile.PORTRAIT_SKIN -> params.copy(
                                        profile = prof,
                                        shadowLift = 0.26f,
                                        saturation = 0.95f,
                                        redOrangeSaturation = 0.90f
                                    )
                                    ColorProfile.NEUTRAL_FLAT -> params.copy(
                                        profile = prof,
                                        shadowLift = 0.12f,
                                        saturation = 1.0f,
                                        redOrangeSaturation = 1.0f
                                    )
                                    ColorProfile.CUSTOM_LUT -> params.copy(profile = prof)
                                }
                                onUpdate(next)
                            }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            prof.label,
                            fontSize = 10.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            color = if (selected) CleanAccent else Color.White,
                            maxLines = 1
                        )
                    }
                }
            }

            ColorSliderRow(
                label = "Độ sáng (Exposure)",
                valueText = String.format("%+.2f EV", params.exposureOffset),
                value = params.exposureOffset,
                range = -1.0f..1.0f,
                onChange = { onUpdate(params.copy(exposureOffset = it)) }
            )

            ColorSliderRow(
                label = "Nâng vùng tối (Shadows)",
                valueText = "${(params.shadowLift * 100).roundToInt()}%",
                value = params.shadowLift,
                range = 0f..0.75f,
                onChange = { onUpdate(params.copy(shadowLift = it)) }
            )

            ColorSliderRow(
                label = "Bão hòa tổng (Saturation)",
                valueText = String.format("%.2f", params.saturation),
                value = params.saturation,
                range = 0.60f..1.25f,
                onChange = { onUpdate(params.copy(saturation = it)) }
            )

            ColorSliderRow(
                label = "HSL Đỏ/Cam (Da & Trắng)",
                valueText = String.format("%.2f", params.redOrangeSaturation),
                value = params.redOrangeSaturation,
                range = 0.60f..1.15f,
                onChange = { onUpdate(params.copy(redOrangeSaturation = it)) }
            )

            ColorSliderRow(
                label = "Nhiệt màu (Warmth)",
                valueText = String.format("%+.2f", params.warmth),
                value = params.warmth,
                range = -0.30f..0.30f,
                onChange = { onUpdate(params.copy(warmth = it)) }
            )

            HorizontalDivider(color = Color.White.copy(alpha = 0.1f))

            // 3D LUT (.cube) Loader
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("File 3D LUT (.cube)", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        params.lutName ?: "Chưa nạp file .cube từ bộ nhớ",
                        fontSize = 11.sp,
                        color = if (params.lutName != null) CleanWarmAmber else CleanTextSecondary
                    )
                }
                if (params.lutName != null) {
                    IconButton(onClick = onClearCubeLut) {
                        Icon(Icons.Default.Clear, contentDescription = "Gỡ LUT", tint = Color(0xFFF87171))
                    }
                }
                Button(
                    onClick = onPickCubeLut,
                    colors = ButtonDefaults.buttonColors(containerColor = CleanAccent, contentColor = Color.Black)
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.padding(end = 4.dp))
                    Text("Chọn .cube", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }

            if (params.lutName != null) {
                ColorSliderRow(
                    label = "Cường độ 3D LUT",
                    valueText = "${(params.lutIntensity * 100).roundToInt()}%",
                    value = params.lutIntensity,
                    range = 0f..1.0f,
                    onChange = { onUpdate(params.copy(lutIntensity = it)) }
                )
            }

            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}

@Composable
private fun ColorSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, fontSize = 12.sp, color = Color.White)
            Text(valueText, fontSize = 12.sp, color = CleanAccent, fontWeight = FontWeight.SemiBold)
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(thumbColor = CleanAccent, activeTrackColor = CleanAccent),
            modifier = Modifier.height(28.dp)
        )
    }
}
