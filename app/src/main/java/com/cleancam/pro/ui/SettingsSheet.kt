package com.cleancam.pro.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cleancam.pro.model.CameraUiState
import com.cleancam.pro.ui.theme.CleanAccent
import com.cleancam.pro.ui.theme.CleanSurface
import com.cleancam.pro.ui.theme.CleanTextSecondary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    state: CameraUiState,
    onDismiss: () -> Unit,
    onWideApertureChange: (Boolean) -> Unit,
    onAutoBoostBrightnessChange: (Boolean) -> Unit,
    onShowGridChange: (Boolean) -> Unit,
    onShowLevelerChange: (Boolean) -> Unit,
    onSaveRawDngChange: (Boolean) -> Unit,
    onSaveOriginalWithBokehChange: (Boolean) -> Unit,
    onGoogleHdrPlusChange: (Boolean) -> Unit,
    onOpenHardwareProbe: () -> Unit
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
            Text("Cài đặt Hcam", fontSize = 18.sp, fontWeight = FontWeight.Bold)

            SettingSwitchRow(
                title = "Khóa khẩu độ vật lý lớn nhất (f/1.4)",
                subtitle = if (state.currentLensMapping?.supportsManualAperture == true)
                    "Đang hỗ trợ trên ống kính hiện tại (${state.currentLensMapping.apertures.joinToString { "f/$it" }})"
                else "Tự động mở nếu ống kính hỗ trợ thay đổi khẩu độ",
                checked = state.wideApertureLock,
                onCheckedChange = onWideApertureChange
            )

            SettingSwitchRow(
                title = "Auto-Boost độ sáng màn hình",
                subtitle = "Tăng độ sáng khung ngắm khi mở app để canh sáng chuẩn",
                checked = state.autoBoostScreenBrightness,
                onCheckedChange = onAutoBoostBrightnessChange
            )

            SettingSwitchRow(
                title = "Lưới bố cục 3x3",
                subtitle = "Căn thẳng khung máy khi chụp sản phẩm",
                checked = state.showGrid,
                onCheckedChange = onShowGridChange
            )

            SettingSwitchRow(
                title = "Thước cân bằng nghiêng (Horizon)",
                subtitle = "Hiển thị đường chân trời cân bằng góc nghiêng",
                checked = state.showLeveler,
                onCheckedChange = onShowLevelerChange
            )

            SettingSwitchRow(
                title = "Lưu thêm ảnh gốc RAW (DNG)",
                subtitle = "Chụp song song JPEG + DNG (nếu ống kính hỗ trợ RAW)",
                checked = state.saveRawDng,
                onCheckedChange = onSaveRawDngChange
            )

            SettingSwitchRow(
                title = "Lưu kèm ảnh gốc khi Xóa phông",
                subtitle = "Giữ cả ảnh gốc không xóa phông để chỉnh lại độ mờ sau",
                checked = state.saveOriginalWithBokeh,
                onCheckedChange = onSaveOriginalWithBokehChange
            )

            SettingSwitchRow(
                title = "Google HDR+ (Pixel đa khung)",
                subtitle = "Chụp 4 khung liên tiếp, khử bóng ma & cân bằng vùng sáng/tối kiểu Pixel",
                checked = state.googleHdrPlusEnabled,
                onCheckedChange = onGoogleHdrPlusChange
            )

            HorizontalDivider(color = Color.White.copy(alpha = 0.1f))
            Spacer(modifier = Modifier.height(2.dp))

            Button(
                onClick = {
                    onDismiss()
                    onOpenHardwareProbe()
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = CleanAccent, contentColor = Color.Black)
            ) {
                Icon(Icons.Default.Build, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                Text("Chẩn đoán phần cứng (Hardware Probe)", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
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
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
