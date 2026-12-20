package com.specter.sls.ui.screens

import android.content.Intent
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.specter.sls.data.session.SessionRepository
import com.specter.sls.domain.model.InvestigationSession
import com.specter.sls.ui.state.InvestigationUiState
import com.specter.sls.ui.state.InvestigationViewModel
import com.specter.sls.ui.theme.SpecterColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SessionsScreen(
    uiState: InvestigationUiState,
    viewModel: InvestigationViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var noteDraft by remember { mutableStateOf("") }
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    fun shareReport(session: InvestigationSession) {
        val text = viewModel.sessionRepository.formatSessionReport(session)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "SPECTER SLS Log: ${session.title}")
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(intent, "Export Investigation Log"))
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SpecterColors.ObsidianBg)
            .statusBarsPadding()
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(SpecterColors.PanelDark)
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = SpecterColors.TextPrimary)
                }
                Text("INVESTIGATION LOGS", style = MaterialTheme.typography.titleMedium, color = SpecterColors.PhosphorGreen)
            }
            Row {
                IconButton(onClick = viewModel::saveCurrentSessionNow) {
                    Icon(Icons.Outlined.Save, contentDescription = "Save session", tint = SpecterColors.PhosphorGreen)
                }
                IconButton(onClick = { viewModel.startNewSession() }) {
                    Icon(Icons.Outlined.Add, contentDescription = "New session", tint = SpecterColors.TextPrimary)
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { Spacer(Modifier.height(4.dp)) }

            // Active Session Card
            uiState.activeSession?.let { active ->
                item {
                    Surface(
                        color = SpecterColors.PanelDark,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, SpecterColors.PhosphorGreen.copy(alpha = 0.6f))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("ACTIVE • ${active.title}", style = MaterialTheme.typography.titleMedium, color = SpecterColors.PhosphorGreen)
                                IconButton(onClick = { shareReport(active) }) {
                                    Icon(Icons.Outlined.Share, contentDescription = "Export log", tint = SpecterColors.FallbackCyan)
                                }
                            }
                            Text(
                                text = "DURATION ${uiState.sessionTimerLabel}  •  PEAK ${(active.peakConfidence * 100).toInt()}%  •  FIG ${active.totalFiguresDetected}",
                                style = MaterialTheme.typography.labelMedium
                            )
                            Text(
                                text = "SNAP ${active.screenshotsCount}  •  VID ${active.videosCount}  •  EVENTS ${active.events.size}",
                                style = MaterialTheme.typography.labelSmall
                            )

                            OutlinedTextField(
                                value = noteDraft,
                                onValueChange = { noteDraft = it },
                                placeholder = { Text("Add timestamped field note...", color = SpecterColors.TextMuted) },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = SpecterColors.PhosphorGreen,
                                    unfocusedBorderColor = SpecterColors.HairlineBorder,
                                    focusedTextColor = SpecterColors.TextPrimary,
                                    unfocusedTextColor = SpecterColors.TextPrimary
                                )
                            )
                            Button(
                                onClick = {
                                    viewModel.addFieldNote(noteDraft)
                                    noteDraft = ""
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = SpecterColors.PhosphorGreen),
                                modifier = Modifier.align(Alignment.End)
                            ) {
                                Text("LOG NOTE", color = SpecterColors.ObsidianBg, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                // Recent Event Timeline
                item {
                    Text(
                        "RECENT EVENTS (${active.events.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = SpecterColors.TextSecondary,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }

                items(active.events.asReversed().take(25), key = { it.id }) { ev ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(SpecterColors.PanelDark, RoundedCornerShape(6.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = timeFmt.format(Date(ev.timestampMs)),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            color = SpecterColors.TextMuted
                        )
                        Text(
                            text = ev.type.tag,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = SpecterColors.PhosphorGreen
                        )
                        Text(
                            text = ev.message,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Archived Sessions
            if (uiState.savedSessions.isNotEmpty()) {
                item {
                    Text(
                        "SAVED SESSIONS (${uiState.savedSessions.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = SpecterColors.TextSecondary,
                        modifier = Modifier.padding(top = 10.dp)
                    )
                }
                items(uiState.savedSessions, key = { it.id }) { s ->
                    Surface(
                        color = SpecterColors.PanelDark,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(0.8.dp, SpecterColors.HairlineBorder)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(s.title, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "${SessionRepository.formatDuration(s.durationMs)} • PEAK ${(s.peakConfidence * 100).toInt()}% • ${s.events.size} events",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            Row {
                                IconButton(onClick = { shareReport(s) }) {
                                    Icon(Icons.Outlined.Share, contentDescription = "Share", tint = SpecterColors.FallbackCyan)
                                }
                                IconButton(onClick = { viewModel.deleteSession(s.id) }) {
                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete", tint = SpecterColors.InfraredCrimson)
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}
