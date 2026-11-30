package com.cleancam.pro.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cleancam.pro.model.CameraUiState
import com.cleancam.pro.model.FlashMode
import com.cleancam.pro.model.VideoBitrateQuality
import com.cleancam.pro.model.VideoCodecOption
import com.cleancam.pro.model.VideoQuality
import com.cleancam.pro.ui.theme.CleanSurface
import com.cleancam.pro.ui.theme.CleanTextSecondary
import com.cleancam.pro.ui.theme.IosYellow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoSettingsSheet(
    state: CameraUiState,
    onSelectVideoQuality: (VideoQuality) -> Unit,
    onSetStabilization: (Boolean) -> Unit,
    onSelectCodec: (VideoCodecOption) -> Unit,
    onSelectBitrate: (VideoBitrateQuality) -> Unit,
    onSetTorch: (Boolean) -> Unit,
    onSetAudioEnabled: (Boolean) -> Unit,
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Cài đặt Video", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)

            Text("Độ phân giải & Tốc độ khung hình", fontSize = 12.sp, color = CleanTextSecondary)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                VideoQuality.entries.chunked(2).forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowItems.forEach { quality ->
                            val supported = state.supportedVideoQualities.contains(quality)
                            val selected = state.videoQuality == quality
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        when {
                                            selected -> IosYellow.copy(alpha = 0.22f)
                                            supported -> Color.White.copy(alpha = 0.08f)
                                            else -> Color.White.copy(alpha = 0.03f)
                                        }
                                    )
                                    .border(
                                        1.dp,
                                        if (selected) IosYellow else Color.Transparent,
                                        RoundedCornerShape(10.dp)
                                    )
                                    .clickable(enabled = supported && !state.isRecording) {
                                        onSelectVideoQuality(quality)
                                    }
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (supported) quality.label else "${quality.label} (N/A)",
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                    color = when {
                                        selected -> IosYellow
                                        supported -> Color.White
                                        else -> Color.Gray
                                    }
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.1f))

            Text("Định dạng mã hóa (Codec)", fontSize = 12.sp, color = CleanTextSecondary)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VideoCodecOption.entries.forEach { codec ->
                    val selected = state.videoCodec == codec
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) IosYellow.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f))
                            .border(1.dp, if (selected) IosYellow else Color.Transparent, RoundedCornerShape(10.dp))
                            .clickable(enabled = !state.isRecording) { onSelectCodec(codec) }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            codec.label,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            color = if (selected) IosYellow else Color.White
                        )
                    }
                }
            }

            Text("Chất lượng Bitrate", fontSize = 12.sp, color = CleanTextSecondary)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VideoBitrateQuality.entries.forEach { br ->
                    val selected = state.videoBitrateQuality == br
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) IosYellow.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f))
                            .border(1.dp, if (selected) IosYellow else Color.Transparent, RoundedCornerShape(10.dp))
                            .clickable(enabled = !state.isRecording) { onSelectBitrate(br) }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            br.label,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            color = if (selected) IosYellow else Color.White
                        )
                    }
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.1f))

            VideoSwitchRow(
                title = "Chống rung Video (OIS + EIS)",
                subtitle = "Ổn định hình ảnh quang học & điện tử khi quay",
                checked = state.videoStabilizationEnabled,
                onCheckedChange = onSetStabilization
            )

            VideoSwitchRow(
                title = "Đèn Flash (Torch) khi quay",
                subtitle = "Bật sáng liên tục để trợ sáng quay sản phẩm",
                checked = state.flashMode == FlashMode.TORCH,
                onCheckedChange = onSetTorch
            )

            VideoSwitchRow(
                title = "Thu âm Micro (AAC 48kHz)",
                subtitle = "Tắt nếu chỉ muốn quay video không tiếng",
                checked = state.videoAudioEnabled,
                enabled = !state.isRecording,
                onCheckedChange = onSetAudioEnabled
            )
        }
    }
}

@Composable
private fun VideoSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Color.White)
            Text(subtitle, fontSize = 11.sp, color = CleanTextSecondary)
        }
        Switch(checked = checked, enabled = enabled, onCheckedChange = onCheckedChange)
    }
}
