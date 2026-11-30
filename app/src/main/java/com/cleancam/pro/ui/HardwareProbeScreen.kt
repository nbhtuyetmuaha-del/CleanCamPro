package com.cleancam.pro.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.cleancam.pro.model.HardwareProbeReport
import com.cleancam.pro.model.ProbedCameraInfo
import com.cleancam.pro.ui.theme.CleanAccent
import com.cleancam.pro.ui.theme.CleanBlack
import com.cleancam.pro.ui.theme.CleanSurface
import com.cleancam.pro.ui.theme.CleanSurfaceElevated
import com.cleancam.pro.ui.theme.CleanTextSecondary
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HardwareProbeScreen(
    report: HardwareProbeReport?,
    jsonText: String,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onExportJson: () -> Unit
) {
    val context = LocalContext.current
    var showRawJson by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = CleanBlack,
        topBar = {
            TopAppBar(
                modifier = Modifier.statusBarsPadding(),
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = CleanSurface,
                    titleContentColor = Color.White
                ),
                title = {
                    Column {
                        Text("Chẩn đoán phần cứng Camera2", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        if (report != null) {
                            Text(
                                "${report.deviceManufacturer} ${report.deviceModel} · Android ${report.androidVersion} (API ${report.sdkInt})",
                                fontSize = 11.sp,
                                color = CleanTextSecondary
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại", tint = Color.White)
                    }
                },
                actions = {
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Default.Refresh, contentDescription = "Quét lại", tint = CleanAccent)
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onExportJson,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = CleanAccent, contentColor = Color.Black)
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.padding(end = 4.dp))
                    Text("Xuất JSON", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("CleanCam Probe JSON", jsonText))
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.padding(end = 4.dp))
                    Text("Copy", fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = { shareProbeJson(context, jsonText) },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.padding(end = 4.dp))
                    Text("Chia sẻ", fontSize = 12.sp)
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { showRawJson = false }) {
                    Text("Tổng quan (${report?.cameras?.size ?: 0})", fontSize = 12.sp)
                }
                OutlinedButton(onClick = { showRawJson = true }) {
                    Text("Raw JSON", fontSize = 12.sp)
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            if (showRawJson) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(CleanSurface, RoundedCornerShape(12.dp))
                        .padding(12.dp)
                ) {
                    item {
                        Text(
                            text = jsonText,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = Color(0xFFCBD5E1),
                            modifier = Modifier.horizontalScroll(rememberScrollState())
                        )
                    }
                }
            } else if (report != null) {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = CleanSurfaceElevated),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    "Ánh xạ ống kính tự động",
                                    fontWeight = FontWeight.Bold,
                                    color = CleanAccent,
                                    fontSize = 14.sp
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                report.resolvedLensMappings.forEach { (slot, m) ->
                                    val modeNote = if (m.isZoomFallback) "Zoom ${m.zoomRatio}x trên ID ${m.cameraId}" else "Native ID ${m.cameraId}"
                                    val apStr = m.apertures.joinToString(", ") { "f/$it" }
                                    Text(
                                        "${slot.label}: $modeNote · ${m.focalLengthMm}mm · [$apStr] · Still ${m.maxStillSize.width}x${m.maxStillSize.height} · ZSL=${m.supportsZsl} · OIS=${m.supportsOis}",
                                        fontSize = 12.sp,
                                        color = Color.White,
                                        modifier = Modifier.padding(vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }

                    items(report.cameras, key = { it.cameraId }) { cam ->
                        ProbedCameraCard(cam)
                    }
                }
            }
        }
    }
}

@Composable
private fun ProbedCameraCard(cam: ProbedCameraInfo) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CleanSurface),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "Camera ID \"${cam.cameraId}\" · ${cam.facing} · ${cam.hardwareLevel}",
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                color = if (cam.probeError != null) Color(0xFFF87171) else MaterialTheme.colorScheme.primary
            )
            if (cam.probeError != null) {
                Text("Lỗi truy cập (Restricted): ${cam.probeError}", fontSize = 12.sp, color = Color(0xFFFCA5A5))
                return@Column
            }
            Text(
                "Tiêu cự: ${cam.focalLengthsMm.joinToString { "${it}mm" }} · Khẩu độ: ${cam.apertures.joinToString { "f/$it" }}",
                fontSize = 12.sp,
                color = Color.White
            )
            Text(
                "Sensor: ${cam.sensorSizeMm} (${cam.pixelArraySize}) · Orientation: ${cam.sensorOrientation}° · Zoom: ${cam.zoomRange}",
                fontSize = 12.sp,
                color = CleanTextSecondary
            )
            Text(
                "AE Range: ${cam.aeCompensationRange} (step ${cam.aeCompensationStep}) · Physical IDs: ${cam.physicalCameraIds}",
                fontSize = 12.sp,
                color = CleanTextSecondary
            )
            Text(
                "Capabilities: ${cam.capabilities.joinToString()}",
                fontSize = 11.sp,
                color = Color(0xFFBAE6FD)
            )
            Text(
                "NR: ${cam.noiseReductionModes.joinToString()} · Edge: ${cam.edgeModes.joinToString()} · OIS: ${cam.oisModes.joinToString()}",
                fontSize = 11.sp,
                color = CleanTextSecondary
            )
            Text(
                "Request Keys (${cam.availableCaptureRequestKeys.size}) · Session Keys (${cam.availableSessionKeys.size})",
                fontSize = 11.sp,
                color = CleanTextSecondary
            )
        }
    }
}

private fun shareProbeJson(context: Context, jsonText: String) {
    runCatching {
        val file = File(context.cacheDir, "CleanCam_HardwareProbe.json")
        file.writeText(jsonText, Charsets.UTF_8)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/json"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Chia sẻ thông số Camera2"))
    }
}
