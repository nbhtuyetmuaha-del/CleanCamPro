package com.cleancam.pro

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cleancam.pro.model.CapturedMediaItem
import com.cleancam.pro.ui.CameraScreen
import com.cleancam.pro.ui.CameraViewModel
import com.cleancam.pro.ui.ColorGradingSheet
import com.cleancam.pro.ui.HardwareProbeScreen
import com.cleancam.pro.ui.QuickPreviewDialog
import com.cleancam.pro.ui.SettingsSheet
import com.cleancam.pro.ui.VideoSettingsSheet
import com.cleancam.pro.ui.theme.CleanCamTheme

class MainActivity : ComponentActivity() {

    private val viewModel: CameraViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContent {
            CleanCamTheme {
                val state by viewModel.uiState.collectAsStateWithLifecycle()
                val probeReport by viewModel.probeReport.collectAsStateWithLifecycle()

                var showSettings by remember { mutableStateOf(false) }
                var showColorSheet by remember { mutableStateOf(false) }
                var showVideoSettings by remember { mutableStateOf(false) }
                var showProbeScreen by remember { mutableStateOf(false) }
                var previewItem by remember { mutableStateOf<CapturedMediaItem?>(null) }

                val permissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestMultiplePermissions()
                ) { result ->
                    val camOk = result[Manifest.permission.CAMERA] == true
                    viewModel.onPermissionsChanged(camOk)
                }

                val lutPickerLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.OpenDocument()
                ) { uri ->
                    if (uri != null) {
                        runCatching {
                            contentResolver.takePersistableUriPermission(
                                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                            )
                        }
                        val name = uri.lastPathSegment?.substringAfterLast('/') ?: "Custom.cube"
                        viewModel.loadCubeLutFromUri(uri, name)
                    }
                }

                LaunchedEffect(Unit) {
                    val camGranted = ContextCompat.checkSelfPermission(
                        this@MainActivity, Manifest.permission.CAMERA
                    ) == PackageManager.PERMISSION_GRANTED
                    val audioGranted = ContextCompat.checkSelfPermission(
                        this@MainActivity, Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                    if (camGranted && audioGranted) {
                        viewModel.onPermissionsChanged(true)
                    } else {
                        permissionLauncher.launch(
                            arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
                        )
                    }
                }

                LaunchedEffect(state.autoBoostScreenBrightness) {
                    val lp = window.attributes
                    lp.screenBrightness = if (state.autoBoostScreenBrightness) 0.92f
                    else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    window.attributes = lp
                }

                if (!state.permissionGranted) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("Hcam cần quyền Camera & Micro để hoạt động.", color = Color.White)
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(onClick = {
                            permissionLauncher.launch(
                                arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
                            )
                        }) {
                            Text("Cấp quyền")
                        }
                    }
                } else if (showProbeScreen) {
                    HardwareProbeScreen(
                        report = probeReport,
                        jsonText = viewModel.getProbeJsonText(),
                        onBack = { showProbeScreen = false },
                        onRefresh = { viewModel.runHardwareProbe() },
                        onExportJson = { viewModel.exportProbeJson() }
                    )
                } else {
                    Box(modifier = Modifier.fillMaxSize()) {
                        CameraScreen(
                            state = state,
                            glRenderer = viewModel.glRenderer,
                            onSelectMode = viewModel::selectMode,
                            onSelectLens = viewModel::selectLens,
                            onContinuousZoomChange = viewModel::setContinuousZoomRatio,
                            onToggleFrontBack = viewModel::toggleFrontBack,
                            onCycleFlash = viewModel::cycleFlashMode,
                            onCycleAspectRatio = viewModel::cycleAspectRatio,
                            onCycleTimer = viewModel::cycleTimerOption,
                            onToggleGrid = { viewModel.setShowGrid(!state.showGrid) },
                            onToggleVideoResolution = viewModel::toggleVideoResolution,
                            onToggleVideoFps = viewModel::toggleVideoFps,
                            onSelectPhysicalAperture = viewModel::selectPhysicalAperture,
                            onSelectBokehStrength = viewModel::setBokehStrength,
                            onSelectFilterPreset = viewModel::selectFilterPreset,
                            onToggleAeWbLock = viewModel::toggleAeWbLock,
                            onToggleGoogleHdrPlus = { viewModel.setGoogleHdrPlusEnabled(!state.googleHdrPlusEnabled) },
                            onTapToFocus = viewModel::onTapToFocus,
                            onLongPressFocusLock = viewModel::onLongPressFocusLock,
                            onEvChange = viewModel::setEvIndex,
                            onUpdateColorParams = viewModel::updateColorParams,
                            onKelvinChange = viewModel::setKelvin,
                            onShutter = viewModel::onShutterClicked,
                            onToggleVideoPauseResume = viewModel::toggleVideoPauseResume,
                            onOpenColorSheet = { showColorSheet = true },
                            onOpenVideoSettings = { showVideoSettings = true },
                            onOpenSettings = { showSettings = true },
                            onOpenPreview = { previewItem = it },
                            onDismissBanner = viewModel::dismissBanner
                        )

                        if (showColorSheet) {
                            ColorGradingSheet(
                                params = state.colorParams,
                                onUpdate = viewModel::updateColorParams,
                                onPickCubeLut = { lutPickerLauncher.launch(arrayOf("*/*")) },
                                onClearCubeLut = viewModel::clearCubeLut,
                                onDismiss = { showColorSheet = false }
                            )
                        }

                        if (showVideoSettings) {
                            VideoSettingsSheet(
                                state = state,
                                onSelectVideoQuality = viewModel::setVideoQuality,
                                onSetStabilization = viewModel::setVideoStabilization,
                                onSelectCodec = viewModel::setVideoCodec,
                                onSelectBitrate = viewModel::setVideoBitrate,
                                onSetTorch = viewModel::setTorchEnabled,
                                onSetAudioEnabled = viewModel::setVideoAudioEnabled,
                                onDismiss = { showVideoSettings = false }
                            )
                        }

                        if (showSettings) {
                            SettingsSheet(
                                state = state,
                                onDismiss = { showSettings = false },
                                onWideApertureChange = viewModel::setWideApertureLock,
                                onAutoBoostBrightnessChange = viewModel::setAutoBoostBrightness,
                                onShowGridChange = viewModel::setShowGrid,
                                onShowLevelerChange = viewModel::setShowLeveler,
                                onSaveRawDngChange = viewModel::setSaveRawDng,
                                onSaveOriginalWithBokehChange = viewModel::setSaveOriginalWithBokeh,
                                onGoogleHdrPlusChange = viewModel::setGoogleHdrPlusEnabled,
                                onOpenHardwareProbe = { showProbeScreen = true }
                            )
                        }

                        previewItem?.let { item ->
                            QuickPreviewDialog(
                                initialItem = item,
                                onReapplyBokeh = viewModel::reapplyBokehInPreview,
                                onDismiss = { previewItem = null },
                                onDelete = viewModel::deleteCapturedItem
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.onResume()
    }

    override fun onPause() {
        viewModel.onPause()
        super.onPause()
    }
}
