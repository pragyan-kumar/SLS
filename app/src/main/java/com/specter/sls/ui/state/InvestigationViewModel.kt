package com.specter.sls.ui.state

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.specter.sls.camera.ArCoreDepthHelper
import com.specter.sls.camera.MediaCaptureManager
import com.specter.sls.data.session.SessionRepository
import com.specter.sls.domain.model.AnalysisFrameResult
import com.specter.sls.domain.model.DepthCapabilityStatus
import com.specter.sls.domain.model.DeviceDiagnostics
import com.specter.sls.domain.model.InvestigationEvent
import com.specter.sls.domain.model.InvestigationMode
import com.specter.sls.domain.model.InvestigationSession
import com.specter.sls.domain.model.InvestigationSettings
import com.specter.sls.domain.model.LogEventType
import com.specter.sls.domain.model.TrackedFigure
import com.specter.sls.domain.model.VisualFilter
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

data class InvestigationUiState(
    val mode: InvestigationMode = InvestigationMode.SLS_SKELETON,
    val filter: VisualFilter = VisualFilter.NIGHT_VISION,
    val settings: InvestigationSettings = InvestigationSettings(),
    val analysis: AnalysisFrameResult = AnalysisFrameResult(),
    val diagnostics: DeviceDiagnostics = DeviceDiagnostics(),
    val isFullScreen: Boolean = false,
    val isRecording: Boolean = false,
    val isTorchOn: Boolean = false,
    val sessionTimerLabel: String = "00:00:00",
    val currentTimestampLabel: String = "",
    val activeSession: InvestigationSession? = null,
    val savedSessions: List<InvestigationSession> = emptyList(),
    val statusBanner: String? = null
)

class InvestigationViewModel(application: Application) : AndroidViewModel(application) {

    private val context: Context = application.applicationContext
    val sessionRepository = SessionRepository(context)
    private val depthHelper = ArCoreDepthHelper(context)
    val mediaCapture = MediaCaptureManager(context)

    private val _uiState = MutableStateFlow(InvestigationUiState())
    val uiState: StateFlow<InvestigationUiState> = _uiState.asStateFlow()

    private val latestCameraBitmap = AtomicReference<Bitmap?>(null)
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)
    private val sessionTitleFormat = SimpleDateFormat("MMM dd • HH:mm", Locale.US)

    private var lastMotionLogMs = 0L

    init {
        startNewSession()
        loadSavedSessions()
        probeDepthCapability()
        startClockTicker()
    }

    private fun startClockTicker() {
        viewModelScope.launch {
            while (true) {
                val now = System.currentTimeMillis()
                val start = _uiState.value.activeSession?.startTimeMs ?: now
                _uiState.update {
                    it.copy(
                        sessionTimerLabel = SessionRepository.formatDuration(now - start),
                        currentTimestampLabel = timeFormat.format(Date(now))
                    )
                }
                delay(1000L)
            }
        }
    }

    private fun probeDepthCapability() {
        viewModelScope.launch {
            val depthStatus = depthHelper.probeAvailability()
            _uiState.update { state ->
                state.copy(
                    diagnostics = state.diagnostics.copy(depthStatus = depthStatus),
                    activeSession = state.activeSession?.copy(
                        depthSupported = (depthStatus == DepthCapabilityStatus.ARCORE_SUPPORTED)
                    )
                )
            }
        }
    }

    fun updateDiagnostics(diag: DeviceDiagnostics) {
        _uiState.update {
            it.copy(
                diagnostics = diag.copy(
                    depthStatus = it.diagnostics.depthStatus
                )
            )
        }
    }

    fun onAnalysisFrame(result: AnalysisFrameResult, cameraBitmap: Bitmap?) {
        val prev = latestCameraBitmap.getAndSet(cameraBitmap)
        if (prev != null && prev !== cameraBitmap && !prev.isRecycled) {
            prev.recycle()
        }

        // Feed live video recorder if active
        if (_uiState.value.isRecording) {
            val snap = _uiState.value
            mediaCapture.submitRecordingFrame(
                cameraBitmap = cameraBitmap,
                analysis = result,
                mode = snap.mode,
                filter = snap.filter,
                settings = snap.settings,
                sessionTimerLabel = snap.sessionTimerLabel
            )
        }

        // Throttle motion spike events
        val now = System.currentTimeMillis()
        if (result.motionActivityPercent >= 18f && now - lastMotionLogMs > 6000L) {
            lastMotionLogMs = now
            logEvent(
                type = LogEventType.MOTION_SPIKE,
                message = "High motion region activity (${result.motionActivityPercent.toInt()}%)",
                confidence = (result.motionActivityPercent / 100f).coerceIn(0f, 1f)
            )
        }

        _uiState.update { state ->
            val peak = maxOf(state.activeSession?.peakConfidence ?: 0f, result.peakConfidence)
            state.copy(
                analysis = result,
                activeSession = state.activeSession?.copy(peakConfidence = peak)
            )
        }
    }

    fun onFigureTrackingEvents(acquired: List<TrackedFigure>, lost: List<TrackedFigure>) {
        if (acquired.isNotEmpty()) {
            triggerHaptic(durationMs = 28L)
            acquired.forEach { fig ->
                logEvent(
                    type = LogEventType.FIGURE_ACQUIRED,
                    message = "Tracking ${fig.label} (${fig.source.name})",
                    confidence = fig.confidence
                )
            }
            _uiState.update { state ->
                val cur = state.activeSession ?: return@update state
                state.copy(activeSession = cur.copy(totalFiguresDetected = cur.totalFiguresDetected + acquired.size))
            }
        }
        lost.forEach { fig ->
            logEvent(
                type = LogEventType.FIGURE_LOST,
                message = "Lost track on ${fig.label}",
                confidence = fig.confidence
            )
        }
    }

    fun selectMode(mode: InvestigationMode) {
        if (_uiState.value.mode == mode) return
        triggerHaptic(18L)
        _uiState.update { it.copy(mode = mode) }
        logEvent(LogEventType.MODE_CHANGE, "Switched to ${mode.displayName}")
    }

    fun selectFilter(filter: VisualFilter) {
        if (_uiState.value.filter == filter) return
        triggerHaptic(18L)
        _uiState.update { it.copy(filter = filter) }
        logEvent(LogEventType.FILTER_CHANGE, "Filter set to ${filter.displayName}")
    }

    fun toggleFullScreen() {
        _uiState.update { it.copy(isFullScreen = !it.isFullScreen) }
    }

    fun setTorchState(on: Boolean) {
        _uiState.update { it.copy(isTorchOn = on) }
    }

    fun updateSettings(transform: (InvestigationSettings) -> InvestigationSettings) {
        _uiState.update { it.copy(settings = transform(it.settings)) }
    }

    fun captureScreenshot() {
        val snap = _uiState.value
        val bmpCopy = latestCameraBitmap.get()?.let {
            if (!it.isRecycled) it.copy(it.config ?: Bitmap.Config.ARGB_8888, false) else null
        }
        viewModelScope.launch {
            triggerHaptic(35L)
            val uri = mediaCapture.captureScreenshot(
                cameraBitmap = bmpCopy,
                analysis = snap.analysis,
                mode = snap.mode,
                filter = snap.filter,
                settings = snap.settings,
                sessionTimerLabel = snap.sessionTimerLabel
            )
            bmpCopy?.recycle()
            if (uri != null) {
                logEvent(
                    type = LogEventType.SCREENSHOT,
                    message = "Captured composite snapshot",
                    confidence = snap.analysis.peakConfidence,
                    mediaUri = uri.toString()
                )
                _uiState.update { s ->
                    s.copy(
                        activeSession = s.activeSession?.copy(
                            screenshotsCount = (s.activeSession.screenshotsCount + 1)
                        ),
                        statusBanner = "SNAPSHOT SAVED • Pictures/SpecterSLS"
                    )
                }
            } else {
                _uiState.update { it.copy(statusBanner = "SNAPSHOT FAILED") }
            }
            clearBannerLater()
        }
    }

    fun toggleVideoRecording() {
        if (_uiState.value.isRecording) {
            viewModelScope.launch {
                val uri = mediaCapture.stopRecording()
                _uiState.update { it.copy(isRecording = false) }
                if (uri != null) {
                    logEvent(
                        type = LogEventType.VIDEO_STOP,
                        message = "Saved overlay video recording",
                        mediaUri = uri.toString()
                    )
                    _uiState.update { s ->
                        s.copy(
                            activeSession = s.activeSession?.copy(
                                videosCount = s.activeSession.videosCount + 1
                            ),
                            statusBanner = "VIDEO SAVED • Movies/SpecterSLS"
                        )
                    }
                } else {
                    _uiState.update { it.copy(statusBanner = "VIDEO RECORDING STOPPED") }
                }
                clearBannerLater()
            }
        } else {
            val started = mediaCapture.startRecording(width = 720, height = 1280)
            if (started) {
                triggerHaptic(40L)
                _uiState.update {
                    it.copy(
                        isRecording = true,
                        statusBanner = "RECORDING OVERLAY VIDEO..."
                    )
                }
                logEvent(LogEventType.VIDEO_START, "Started H.264 overlay video recording")
            } else {
                _uiState.update { it.copy(statusBanner = "UNABLE TO START ENCODER") }
            }
            clearBannerLater()
        }
    }

    fun startNewSession(title: String? = null, location: String = "Field Investigation") {
        val current = _uiState.value.activeSession
        if (current != null && current.events.size > 1) {
            val closed = current.copy(endTimeMs = System.currentTimeMillis())
            viewModelScope.launch {
                sessionRepository.saveSession(closed)
                loadSavedSessions()
            }
        }
        val now = System.currentTimeMillis()
        val session = InvestigationSession(
            id = "SLS_${now}_${UUID.randomUUID().toString().take(6)}",
            title = title ?: "Session ${sessionTitleFormat.format(Date(now))}",
            location = location,
            startTimeMs = now,
            depthSupported = _uiState.value.diagnostics.depthStatus == DepthCapabilityStatus.ARCORE_SUPPORTED,
            events = listOf(
                InvestigationEvent(
                    id = UUID.randomUUID().toString(),
                    timestampMs = now,
                    type = LogEventType.SESSION_START,
                    message = "Investigation session initialized"
                )
            )
        )
        _uiState.update { it.copy(activeSession = session) }
    }

    fun saveCurrentSessionNow() {
        val current = _uiState.value.activeSession ?: return
        viewModelScope.launch {
            sessionRepository.saveSession(current)
            loadSavedSessions()
            _uiState.update { it.copy(statusBanner = "SESSION LOG SAVED") }
            clearBannerLater()
        }
    }

    fun addFieldNote(note: String) {
        if (note.isBlank()) return
        logEvent(LogEventType.USER_NOTE, note.trim())
        _uiState.update { state ->
            val cur = state.activeSession ?: return@update state
            val merged = if (cur.notes.isBlank()) note.trim() else "${cur.notes}\n${note.trim()}"
            state.copy(activeSession = cur.copy(notes = merged))
        }
        saveCurrentSessionNow()
    }

    fun deleteSession(sessionId: String) {
        viewModelScope.launch {
            sessionRepository.deleteSession(sessionId)
            loadSavedSessions()
        }
    }

    private fun logEvent(
        type: LogEventType,
        message: String,
        confidence: Float? = null,
        mediaUri: String? = null
    ) {
        val ev = InvestigationEvent(
            id = UUID.randomUUID().toString(),
            timestampMs = System.currentTimeMillis(),
            type = type,
            message = message,
            confidence = confidence,
            modeName = _uiState.value.mode.shortLabel,
            mediaUri = mediaUri
        )
        _uiState.update { state ->
            val cur = state.activeSession ?: return@update state
            val updatedEvents = (cur.events + ev).takeLast(250)
            state.copy(activeSession = cur.copy(events = updatedEvents))
        }
    }

    private fun loadSavedSessions() {
        viewModelScope.launch {
            val loaded = sessionRepository.loadAllSessions()
            _uiState.update { it.copy(savedSessions = loaded) }
        }
    }

    private fun clearBannerLater() {
        viewModelScope.launch {
            delay(2600L)
            _uiState.update { it.copy(statusBanner = null) }
        }
    }

    private fun triggerHaptic(durationMs: Long) {
        if (!_uiState.value.settings.hapticsEnabled) return
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            vibrator.vibrate(VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    override fun onCleared() {
        super.onCleared()
        val cur = _uiState.value.activeSession
        if (cur != null) {
            kotlinx.coroutines.runBlocking {
                if (_uiState.value.isRecording) mediaCapture.stopRecording()
                sessionRepository.saveSession(cur.copy(endTimeMs = System.currentTimeMillis()))
            }
        }
    }
}
