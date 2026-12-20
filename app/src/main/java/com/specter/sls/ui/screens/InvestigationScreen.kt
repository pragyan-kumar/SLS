package com.specter.sls.ui.screens

import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FlashOff
import androidx.compose.material.icons.outlined.FlashOn
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.specter.sls.camera.CameraPipelineController
import com.specter.sls.domain.model.InvestigationMode
import com.specter.sls.domain.model.VisualFilter
import com.specter.sls.ui.components.SlsOverlayCanvas
import com.specter.sls.ui.state.InvestigationUiState
import com.specter.sls.ui.state.InvestigationViewModel
import com.specter.sls.ui.theme.SpecterColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InvestigationScreen(
    uiState: InvestigationUiState,
    viewModel: InvestigationViewModel,
    onOpenSessions: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var showTuningSheet by remember { mutableStateOf(false) }

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    val cameraController = remember {
        CameraPipelineController(
            context = context,
            onAnalysisResult = { res, bmp -> viewModel.onAnalysisFrame(res, bmp) },
            onFigureEvents = { acq, lost -> viewModel.onFigureTrackingEvents(acq, lost) }
        )
    }

    LaunchedEffect(Unit) {
        val diag = cameraController.initializeEngines()
        viewModel.updateDiagnostics(diag)
        cameraController.startCamera(lifecycleOwner, previewView)
    }

    LaunchedEffect(uiState.settings) {
        cameraController.updateSettings(uiState.settings)
    }

    DisposableEffect(Unit) {
        onDispose {
            cameraController.release()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SpecterColors.ObsidianBg)
    ) {
        // Live CameraX Preview
        AndroidView(
            factory = { previewView },
            modifier = Modifier.fillMaxSize()
        )

        // Real-time SLS / Environment / Depth / Thermal Overlay Canvas
        SlsOverlayCanvas(
            analysis = uiState.analysis,
            mode = uiState.mode,
            filter = uiState.filter,
            settings = uiState.settings,
            modifier = Modifier.fillMaxSize()
        )

        // Minimal Full-Screen HUD corner exit pill
        if (uiState.isFullScreen) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TelemetryPill(
                    text = if (uiState.isRecording) "● REC ${uiState.sessionTimerLabel}" else uiState.sessionTimerLabel,
                    accent = if (uiState.isRecording) SpecterColors.InfraredCrimson else SpecterColors.PhosphorGreen
                )
                IconButton(
                    onClick = viewModel::toggleFullScreen,
                    modifier = Modifier
                        .size(40.dp)
                        .background(SpecterColors.PanelTranslucent, CircleShape)
                        .border(1.dp, SpecterColors.HairlineBorder, CircleShape)
                ) {
                    Icon(
                        Icons.Outlined.FullscreenExit,
                        contentDescription = "Exit full screen",
                        tint = SpecterColors.PhosphorGreen
                    )
                }
            }
        }

        // Standard Professional Telemetry HUD
        AnimatedVisibility(
            visible = !uiState.isFullScreen,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            TopTelemetryBar(
                uiState = uiState,
                onToggleTorch = {
                    val on = cameraController.toggleTorch()
                    viewModel.setTorchState(on)
                },
                onSwitchLens = { cameraController.switchLens(lifecycleOwner, previewView) },
                onToggleFullScreen = viewModel::toggleFullScreen
            )
        }

        // Transient status confirmation banner (Screenshot / Recording / Session Saved)
        AnimatedVisibility(
            visible = uiState.statusBanner != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 112.dp)
        ) {
            uiState.statusBanner?.let { msg ->
                Surface(
                    color = SpecterColors.PanelTranslucent,
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(1.dp, SpecterColors.PhosphorGreen.copy(alpha = 0.7f))
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.labelMedium,
                        color = SpecterColors.PhosphorCore,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                    )
                }
            }
        }

        // Bottom Controls & Mode Selector Strip
        AnimatedVisibility(
            visible = !uiState.isFullScreen,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            BottomControlConsole(
                uiState = uiState,
                onSelectMode = viewModel::selectMode,
                onCaptureScreenshot = viewModel::captureScreenshot,
                onToggleRecord = viewModel::toggleVideoRecording,
                onOpenTuning = { showTuningSheet = true },
                onOpenSessions = onOpenSessions,
                onOpenSettings = onOpenSettings
            )
        }
    }

    if (showTuningSheet) {
        ModalBottomSheet(
            onDismissRequest = { showTuningSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = SpecterColors.PanelDark,
            contentColor = SpecterColors.TextPrimary
        ) {
            FilterAndTuningSheet(
                uiState = uiState,
                onSelectFilter = viewModel::selectFilter,
                onUpdateSettings = viewModel::updateSettings
            )
        }
    }
}

@Composable
private fun TopTelemetryBar(
    uiState: InvestigationUiState,
    onToggleTorch: () -> Unit,
    onSwitchLens: () -> Unit,
    onToggleFullScreen: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SpecterColors.PanelTranslucent)
            .border(width = 0.5.dp, color = SpecterColors.HairlineBorder)
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(
                            if (uiState.isRecording) SpecterColors.InfraredCrimson
                            else SpecterColors.PhosphorGreen
                        )
                )
                Text(
                    text = if (uiState.isRecording) "REC ${uiState.sessionTimerLabel}" else "SLS ${uiState.sessionTimerLabel}",
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    color = if (uiState.isRecording) SpecterColors.InfraredCrimson else SpecterColors.PhosphorCore
                )
                Text(
                    text = uiState.currentTimestampLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = SpecterColors.TextSecondary
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onToggleTorch, modifier = Modifier.size(34.dp)) {
                    Icon(
                        if (uiState.isTorchOn) Icons.Outlined.FlashOn else Icons.Outlined.FlashOff,
                        contentDescription = "Toggle assist light",
                        tint = if (uiState.isTorchOn) SpecterColors.AlertAmber else SpecterColors.TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(onClick = onSwitchLens, modifier = Modifier.size(34.dp)) {
                    Icon(
                        Icons.Outlined.Cameraswitch,
                        contentDescription = "Switch camera",
                        tint = SpecterColors.TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(onClick = onToggleFullScreen, modifier = Modifier.size(34.dp)) {
                    Icon(
                        Icons.Outlined.Fullscreen,
                        contentDescription = "Full-screen investigation mode",
                        tint = SpecterColors.PhosphorGreen,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        if (uiState.settings.showTelemetryHud) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TelemetryPill(
                    text = "CONF ${(uiState.analysis.peakConfidence * 100).toInt()}%",
                    accent = if (uiState.analysis.peakConfidence >= 0.5f) SpecterColors.PhosphorGreen else SpecterColors.TextSecondary
                )
                TelemetryPill(
                    text = "FIG ${uiState.analysis.figures.size}",
                    accent = if (uiState.analysis.figures.isNotEmpty()) SpecterColors.PhosphorGreen else SpecterColors.TextSecondary
                )
                TelemetryPill(
                    text = "${uiState.analysis.analysisFps.toInt()} FPS",
                    accent = SpecterColors.FallbackCyan
                )
                TelemetryPill(
                    text = "MOT ${uiState.analysis.motionActivityPercent.toInt()}%",
                    accent = if (uiState.analysis.motionActivityPercent > 15f) SpecterColors.AlertAmber else SpecterColors.TextSecondary
                )
                TelemetryPill(
                    text = uiState.diagnostics.depthStatus.badgeLabel,
                    accent = if (uiState.diagnostics.depthStatus.name == "ARCORE_SUPPORTED") SpecterColors.PhosphorGreen else SpecterColors.AlertAmber
                )
                if (uiState.filter.isSimulated) {
                    TelemetryPill(text = "${uiState.filter.shortLabel}: SIMULATED", accent = SpecterColors.AlertAmber)
                }
                if (uiState.analysis.isLowLight) {
                    TelemetryPill(text = "LOW-LIGHT BOOST", accent = SpecterColors.PhosphorGreen)
                }
            }
        }
    }
}

@Composable
private fun TelemetryPill(text: String, accent: Color) {
    Surface(
        color = Color(0x990D151D),
        shape = RoundedCornerShape(4.dp),
        border = BorderStroke(0.8.dp, accent.copy(alpha = 0.55f))
    ) {
        Text(
            text = text,
            fontFamily = FontFamily.Monospace,
            fontSize = 9.5.sp,
            letterSpacing = 0.6.sp,
            color = accent,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun BottomControlConsole(
    uiState: InvestigationUiState,
    onSelectMode: (InvestigationMode) -> Unit,
    onCaptureScreenshot: () -> Unit,
    onToggleRecord: () -> Unit,
    onOpenTuning: () -> Unit,
    onOpenSessions: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SpecterColors.PanelTranslucent)
            .border(width = 0.5.dp, color = SpecterColors.HairlineBorder)
            .navigationBarsPadding()
            .padding(top = 10.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Horizontal Investigation Mode Selector
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            InvestigationMode.entries.forEach { mode ->
                val selected = (mode == uiState.mode)
                Surface(
                    color = if (selected) SpecterColors.PhosphorGreen.copy(alpha = 0.18f) else SpecterColors.PanelElevated.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(
                        width = if (selected) 1.2.dp else 0.7.dp,
                        color = if (selected) SpecterColors.PhosphorGreen else SpecterColors.HairlineBorder
                    ),
                    modifier = Modifier.clickable { onSelectMode(mode) }
                ) {
                    Text(
                        text = mode.shortLabel,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) SpecterColors.PhosphorGreen else SpecterColors.TextSecondary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }
            }
        }

        // Action Bar: Log | Filter/Tune | Record | Snapshot | Settings
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            ConsoleIconButton(Icons.Outlined.Description, "LOGS", onOpenSessions)
            ConsoleIconButton(Icons.Outlined.Tune, uiState.filter.shortLabel, onOpenTuning)

            // Primary Record Button
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(
                        if (uiState.isRecording) SpecterColors.InfraredCrimson.copy(alpha = 0.25f)
                        else SpecterColors.PanelElevated
                    )
                    .border(
                        width = 2.5.dp,
                        color = if (uiState.isRecording) SpecterColors.InfraredCrimson else SpecterColors.PhosphorGreen,
                        shape = CircleShape
                    )
                    .clickable(onClick = onToggleRecord),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (uiState.isRecording) Icons.Rounded.Stop else Icons.Rounded.FiberManualRecord,
                    contentDescription = if (uiState.isRecording) "Stop recording" else "Record video with overlays",
                    tint = if (uiState.isRecording) SpecterColors.InfraredCrimson else SpecterColors.InfraredCrimson.copy(alpha = 0.9f),
                    modifier = Modifier.size(34.dp)
                )
            }

            ConsoleIconButton(Icons.Outlined.CameraAlt, "SNAP", onCaptureScreenshot)
            ConsoleIconButton(Icons.Outlined.Settings, "SYS", onOpenSettings)
        }

        // Subtle technical grounding notice
        Text(
            text = "CV INTERPRETATION ONLY — NOT VERIFIED PARANORMAL EVIDENCE",
            fontFamily = FontFamily.Monospace,
            fontSize = 8.5.sp,
            letterSpacing = 0.8.sp,
            color = SpecterColors.TextMuted,
            modifier = Modifier.align(Alignment.CenterHorizontally)
        )
    }
}

@Composable
private fun ConsoleIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Icon(icon, contentDescription = label, tint = SpecterColors.TextPrimary, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            fontFamily = FontFamily.Monospace,
            fontSize = 9.sp,
            color = SpecterColors.TextSecondary
        )
    }
}

@Composable
private fun FilterAndTuningSheet(
    uiState: InvestigationUiState,
    onSelectFilter: (VisualFilter) -> Unit,
    onUpdateSettings: ((com.specter.sls.domain.model.InvestigationSettings) -> com.specter.sls.domain.model.InvestigationSettings) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "OPTICAL FILTER & OVERLAY TUNING",
            style = MaterialTheme.typography.titleMedium,
            color = SpecterColors.PhosphorGreen
        )

        // Visual filter chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            VisualFilter.entries.forEach { f ->
                val active = (f == uiState.filter)
                Surface(
                    color = if (active) SpecterColors.PhosphorGreen.copy(alpha = 0.2f) else SpecterColors.PanelElevated,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, if (active) SpecterColors.PhosphorGreen else SpecterColors.HairlineBorder),
                    modifier = Modifier.clickable { onSelectFilter(f) }
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Text(
                            text = f.displayName,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (active) SpecterColors.PhosphorGreen else SpecterColors.TextPrimary
                        )
                        if (f.isSimulated) {
                            Text(
                                text = "SIMULATED",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 8.5.sp,
                                color = SpecterColors.AlertAmber
                            )
                        }
                    }
                }
            }
        }

        // Overlay Transparency Slider
        LabeledSlider(
            label = "OVERLAY TRANSPARENCY",
            valueLabel = "${(uiState.settings.overlayAlpha * 100).toInt()}%",
            value = uiState.settings.overlayAlpha,
            onValueChange = { v -> onUpdateSettings { it.copy(overlayAlpha = v) } }
        )

        // Detection Sensitivity Slider
        LabeledSlider(
            label = "DETECTION SENSITIVITY",
            valueLabel = "${(uiState.settings.detectionSensitivity * 100).toInt()}%",
            value = uiState.settings.detectionSensitivity,
            onValueChange = { v -> onUpdateSettings { it.copy(detectionSensitivity = v) } }
        )

        // Toggles
        CompactToggleRow(
            label = "One-Euro Skeleton Smoothing",
            checked = uiState.settings.skeletonSmoothingEnabled,
            onCheckedChange = { c -> onUpdateSettings { it.copy(skeletonSmoothingEnabled = c) } }
        )
        CompactToggleRow(
            label = "Low-Light Exposure Boost",
            checked = uiState.settings.lowLightBoostEnabled,
            onCheckedChange = { c -> onUpdateSettings { it.copy(lowLightBoostEnabled = c) } }
        )
        CompactToggleRow(
            label = "Velocity Vectors",
            checked = uiState.settings.showVelocityVectors,
            onCheckedChange = { c -> onUpdateSettings { it.copy(showVelocityVectors = c) } }
        )
        CompactToggleRow(
            label = "Viewfinder Grid Reticle",
            checked = uiState.settings.showGridReticle,
            onCheckedChange = { c -> onUpdateSettings { it.copy(showGridReticle = c) } }
        )
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    valueLabel: String,
    value: Float,
    onValueChange: (Float) -> Unit
) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = SpecterColors.TextSecondary)
            Text(valueLabel, style = MaterialTheme.typography.labelMedium, color = SpecterColors.PhosphorGreen)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = 0.1f..1f,
            colors = SliderDefaults.colors(
                thumbColor = SpecterColors.PhosphorGreen,
                activeTrackColor = SpecterColors.PhosphorGreen,
                inactiveTrackColor = SpecterColors.HairlineBorder
            )
        )
    }
}

@Composable
private fun CompactToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = SpecterColors.TextPrimary)
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = SpecterColors.ObsidianBg,
                checkedTrackColor = SpecterColors.PhosphorGreen
            )
        )
    }
}
