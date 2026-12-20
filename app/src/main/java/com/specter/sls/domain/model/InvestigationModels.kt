package com.specter.sls.domain.model

import android.graphics.PointF
import android.graphics.RectF

/**
 * Primary visualization modes exposed in the investigation HUD.
 */
enum class InvestigationMode(
    val shortLabel: String,
    val displayName: String,
    val description: String
) {
    SLS_SKELETON(
        shortLabel = "SLS",
        displayName = "SLS Skeleton Mode",
        description = "Multi-figure smoothed stick-figure tracking with joint telemetry"
    ),
    OUTLINE_DETECTION(
        shortLabel = "OUTLINE",
        displayName = "Outline Detection Mode",
        description = "Human-like silhouettes, body contours, and tracked object outlines"
    ),
    SHAPE_TRACE(
        shortLabel = "TRACE",
        displayName = "Shape Trace Mode",
        description = "Polygonal contour tracing with centroid crosshairs and form metrics"
    ),
    EDGE_DETECTION(
        shortLabel = "EDGES",
        displayName = "Edge Detection Mode",
        description = "Real-time Sobel structural edge map of the environment"
    ),
    MOTION_TRACKING(
        shortLabel = "MOTION",
        displayName = "Motion Tracking Mode",
        description = "Adaptive frame-difference motion regions with decay trails"
    ),
    DEPTH_VISUALIZATION(
        shortLabel = "DEPTH",
        displayName = "Depth Visualization Mode",
        description = "ARCore Depth API map (graceful monocular fallback if unsupported)"
    ),
    COMBINED(
        shortLabel = "COMBINED",
        displayName = "Combined Investigation Mode",
        description = "Layered SLS skeletons, outlines, motion heat, and structural edges"
    )
}

/**
 * Color/optical presentation filters applied on top of the live camera feed.
 */
enum class VisualFilter(
    val shortLabel: String,
    val displayName: String,
    val isSimulated: Boolean = false
) {
    STANDARD("STD", "Standard Optical", false),
    NIGHT_VISION("NV", "Night Vision", false),
    GREEN_MONOCHROME("GRN", "Green Monochrome", false),
    INFRARED("IR", "Infrared Style", true),
    THERMAL_SIM("THM", "Simulated Thermal", true)
}

/**
 * Runtime status of hardware & AI subsystems shown in HUD and Diagnostics.
 */
enum class DepthCapabilityStatus(val badgeLabel: String, val detail: String) {
    CHECKING("DEPTH: CHK", "Checking ARCore depth capability..."),
    ARCORE_SUPPORTED("DEPTH: ARCORE", "ARCore Depth API active on this device"),
    FALLBACK_MONOCULAR("DEPTH: FALLBACK", "No hardware depth — using luminance depth approximation")
}

enum class PoseEngineStatus(val badgeLabel: String, val detail: String) {
    INITIALIZING("POSE: INIT", "Initializing pose engine..."),
    MEDIAPIPE_GPU("POSE: MP-GPU", "MediaPipe Pose Landmarker (GPU delegate)"),
    MEDIAPIPE_CPU("POSE: MP-CPU", "MediaPipe Pose Landmarker (CPU fallback)"),
    CONTOUR_FALLBACK("POSE: CV-FALLBACK", "Model bundle absent — running CV silhouette-skeleton estimator")
}

/**
 * Normalized 2D/3D pose landmark in [0f, 1f] viewport space.
 */
data class NormalizedJoint(
    val index: Int,
    val x: Float,
    val y: Float,
    val z: Float = 0f,
    val visibility: Float = 1f
)

/**
 * Tracked human-like skeletal figure with persistent ID and coasting state for automatic reacquisition.
 */
data class TrackedFigure(
    val id: Int,
    val joints: List<NormalizedJoint>,
    val boundingBox: RectF,
    val confidence: Float,
    val isCoasting: Boolean,
    val coastingFrames: Int,
    val lastSeenMs: Long,
    val velocityX: Float = 0f,
    val velocityY: Float = 0f,
    val source: FigureSource = FigureSource.MEDIAPIPE
) {
    val label: String get() = "FIG-${id.toString().padStart(2, '0')}"
}

enum class FigureSource {
    MEDIAPIPE,
    CV_SILHOUETTE
}

/**
 * Detected object/form outline from ML Kit Object Detection & Tracking.
 */
data class TrackedOutline(
    val trackingId: Int?,
    val label: String,
    val boundingBox: RectF,
    val confidence: Float
)

/**
 * Traced polygonal contour extracted from environmental luminance/motion analysis.
 */
data class TracedContour(
    val id: Int,
    val points: List<PointF>,
    val boundingBox: RectF,
    val centroid: PointF,
    val areaRatio: Float,
    val humanLikenessScore: Float,
    val isMoving: Boolean
)

/**
 * Motion region detected via adaptive frame differencing.
 */
data class MotionRegion(
    val boundingBox: RectF,
    val intensity: Float,
    val centroid: PointF
)

/**
 * Combined per-frame analysis snapshot produced by the CV pipeline and consumed by the Compose HUD
 * and the offscreen overlay video recorder.
 */
data class AnalysisFrameResult(
    val timestampMs: Long = System.currentTimeMillis(),
    val figures: List<TrackedFigure> = emptyList(),
    val objectOutlines: List<TrackedOutline> = emptyList(),
    val contours: List<TracedContour> = emptyList(),
    val motionRegions: List<MotionRegion> = emptyList(),
    val motionActivityPercent: Float = 0f,
    val avgSceneLuminance: Float = 0f,
    val isLowLight: Boolean = false,
    val peakConfidence: Float = 0f,
    val edgeOverlayPixels: IntArray? = null,
    val motionOverlayPixels: IntArray? = null,
    val thermalOverlayPixels: IntArray? = null,
    val depthOverlayPixels: IntArray? = null,
    val overlayWidth: Int = 0,
    val overlayHeight: Int = 0,
    val depthSourceIsArCore: Boolean = false,
    val analysisFps: Float = 0f,
    val analysisLatencyMs: Long = 0L
)

/**
 * User-configurable investigation settings.
 */
data class InvestigationSettings(
    val overlayAlpha: Float = 0.85f,
    val detectionSensitivity: Float = 0.55f,
    val skeletonSmoothingEnabled: Boolean = true,
    val showVelocityVectors: Boolean = false,
    val showGridReticle: Boolean = true,
    val showTelemetryHud: Boolean = true,
    val lowLightBoostEnabled: Boolean = true,
    val hapticsEnabled: Boolean = true,
    val autoReacquireWindowMs: Long = 1400L,
    val targetFps: Int = 30
)

/**
 * Structured event types recorded during an investigation session.
 */
enum class LogEventType(val tag: String) {
    SESSION_START("START"),
    SESSION_END("END"),
    FIGURE_ACQUIRED("LOCK+"),
    FIGURE_LOST("LOST-"),
    MOTION_SPIKE("MOTN!"),
    MODE_CHANGE("MODE"),
    FILTER_CHANGE("FLTR"),
    SCREENSHOT("SNAP"),
    VIDEO_START("REC+"),
    VIDEO_STOP("REC-"),
    USER_NOTE("NOTE")
}

data class InvestigationEvent(
    val id: String,
    val timestampMs: Long,
    val type: LogEventType,
    val message: String,
    val confidence: Float? = null,
    val modeName: String? = null,
    val mediaUri: String? = null
)

data class InvestigationSession(
    val id: String,
    val title: String,
    val location: String = "Unspecified Site",
    val startTimeMs: Long,
    val endTimeMs: Long? = null,
    val peakConfidence: Float = 0f,
    val totalFiguresDetected: Int = 0,
    val screenshotsCount: Int = 0,
    val videosCount: Int = 0,
    val notes: String = "",
    val depthSupported: Boolean = false,
    val events: List<InvestigationEvent> = emptyList()
) {
    val durationMs: Long get() = (endTimeMs ?: System.currentTimeMillis()) - startTimeMs
}

/**
 * Live hardware diagnostic summary shown in Settings/Diagnostics.
 */
data class DeviceDiagnostics(
    val hasBackCamera: Boolean = true,
    val hasTorch: Boolean = false,
    val hasHardwareThermalSensor: Boolean = false,
    val depthStatus: DepthCapabilityStatus = DepthCapabilityStatus.CHECKING,
    val poseStatus: PoseEngineStatus = PoseEngineStatus.INITIALIZING,
    val gpuDelegateAvailable: Boolean = false,
    val tfliteModelLoaded: Boolean = false,
    val exposureRangeLabel: String = "N/A"
)
