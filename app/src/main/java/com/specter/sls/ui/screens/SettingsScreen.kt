package com.specter.sls.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.specter.sls.R
import com.specter.sls.ui.state.InvestigationUiState
import com.specter.sls.ui.state.InvestigationViewModel
import com.specter.sls.ui.theme.SpecterColors

@Composable
fun SettingsScreen(
    uiState: InvestigationUiState,
    viewModel: InvestigationViewModel,
    onBack: () -> Unit
) {
    val diag = uiState.diagnostics

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SpecterColors.ObsidianBg)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(SpecterColors.PanelDark)
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = SpecterColors.TextPrimary)
            }
            Text("SYSTEM & DIAGNOSTICS", style = MaterialTheme.typography.titleMedium, color = SpecterColors.PhosphorGreen)
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Hardware Diagnostics Card
            SectionCard(title = "SENSOR & AI CAPABILITIES") {
                DiagRow("Pose Engine", diag.poseStatus.detail, SpecterColors.PhosphorGreen)
                DiagRow("Depth API", diag.depthStatus.detail,
                    if (diag.depthStatus.name == "ARCORE_SUPPORTED") SpecterColors.PhosphorGreen else SpecterColors.AlertAmber
                )
                DiagRow(
                    "GPU Acceleration",
                    if (diag.gpuDelegateAvailable) "Available & Active" else "CPU Fallback",
                    if (diag.gpuDelegateAvailable) SpecterColors.PhosphorGreen else SpecterColors.TextSecondary
                )
                DiagRow(
                    "Thermal Hardware",
                    if (diag.hasHardwareThermalSensor) "Ambient sensor present" else "Not present — using simulated heat-map",
                    SpecterColors.AlertAmber
                )
                DiagRow(
                    "TFLite Custom Model",
                    if (diag.tfliteModelLoaded) "Loaded" else "Optional asset absent",
                    SpecterColors.TextSecondary
                )
                DiagRow("Exposure Range", diag.exposureRangeLabel, SpecterColors.FallbackCyan)
                DiagRow("Assist Torch", if (diag.hasTorch) "Supported" else "Unavailable", SpecterColors.TextSecondary)
            }

            // Tracking Configuration Card
            SectionCard(title = "TRACKING & HUD PREFERENCES") {
                SettingToggle(
                    "Show Telemetry Strip",
                    uiState.settings.showTelemetryHud
                ) { c -> viewModel.updateSettings { it.copy(showTelemetryHud = c) } }

                SettingToggle(
                    "Haptic Lock Feedback",
                    uiState.settings.hapticsEnabled
                ) { c -> viewModel.updateSettings { it.copy(hapticsEnabled = c) } }

                SettingToggle(
                    "One-Euro Joint Smoothing",
                    uiState.settings.skeletonSmoothingEnabled
                ) { c -> viewModel.updateSettings { it.copy(skeletonSmoothingEnabled = c) } }

                SettingToggle(
                    "Low-Light Exposure Boost",
                    uiState.settings.lowLightBoostEnabled
                ) { c -> viewModel.updateSettings { it.copy(lowLightBoostEnabled = c) } }

                Column {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Auto-Reacquire Hold Window", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "${uiState.settings.autoReacquireWindowMs} ms",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = SpecterColors.PhosphorGreen
                        )
                    }
                    Slider(
                        value = uiState.settings.autoReacquireWindowMs.toFloat(),
                        onValueChange = { v -> viewModel.updateSettings { it.copy(autoReacquireWindowMs = v.toLong()) } },
                        valueRange = 400f..3000f,
                        colors = SliderDefaults.colors(
                            thumbColor = SpecterColors.PhosphorGreen,
                            activeTrackColor = SpecterColors.PhosphorGreen,
                            inactiveTrackColor = SpecterColors.HairlineBorder
                        )
                    )
                }
            }

            // Grounded Scientific Disclaimer
            SectionCard(title = "TECHNICAL DISCLAIMER", borderColor = SpecterColors.AlertAmber.copy(alpha = 0.5f)) {
                Text(
                    text = stringResource(R.string.disclaimer_full),
                    style = MaterialTheme.typography.bodyMedium,
                    color = SpecterColors.TextSecondary
                )
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    borderColor: Color = SpecterColors.HairlineBorder,
    content: @Composable () -> Unit
) {
    Surface(
        color = SpecterColors.PanelDark,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(0.9.dp, borderColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = SpecterColors.PhosphorGreen)
            content()
        }
    }
}

@Composable
private fun DiagRow(label: String, value: String, valueColor: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = SpecterColors.TextMuted)
        Text(value, fontFamily = FontFamily.Monospace, fontSize = 11.5.sp, color = valueColor)
    }
}

@Composable
private fun SettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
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
