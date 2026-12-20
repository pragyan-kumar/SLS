package com.specter.sls.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.SystemClock
import android.util.Log
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.specter.sls.cv.EnvironmentAnalyzer
import com.specter.sls.cv.MediaPipePoseEngine
import com.specter.sls.cv.MlKitObjectEngine
import com.specter.sls.cv.MultiFigureTracker
import com.specter.sls.cv.TfliteAnomalyEngine
import com.specter.sls.domain.model.AnalysisFrameResult
import com.specter.sls.domain.model.DeviceDiagnostics
import com.specter.sls.domain.model.InvestigationSettings
import com.specter.sls.domain.model.TrackedFigure
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

/**
 * Coordinates CameraX live preview, ImageAnalysis frame dispatch, low-light exposure control,
 * torch/IR-assist illumination, and the real-time CV engines.
 */
class CameraPipelineController(
    private val context: Context,
    private val onAnalysisResult: (AnalysisFrameResult, Bitmap?) -> Unit,
    private val onFigureEvents: (acquired: List<TrackedFigure>, lost: List<TrackedFigure>) -> Unit
) {
    private val analyzerExecutor = Executors.newSingleThreadExecutor()
    private val poseEngine = MediaPipePoseEngine(context)
    private val objectEngine = MlKitObjectEngine()
    private val tfliteEngine = TfliteAnomalyEngine(context)
    private val envAnalyzer = EnvironmentAnalyzer(width = 160, height = 120)
    private val figureTracker = MultiFigureTracker()

    private val currentSettings = AtomicReference(InvestigationSettings())
    private var cameraProvider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var lensFacing: Int = CameraSelector.LENS_FACING_BACK
    private var torchEnabled: Boolean = false

    private var frameCounter = 0
    private var fpsWindowStartMs = SystemClock.elapsedRealtime()
    private var lastFps = 0f

    var diagnostics = DeviceDiagnostics()
        private set

    fun initializeEngines(): DeviceDiagnostics {
        val poseStatus = poseEngine.initialize(maxPoses = 5)
        tfliteEngine.initialize()
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val hasThermal = sensorManager.getDefaultSensor(Sensor.TYPE_AMBIENT_TEMPERATURE) != null

        diagnostics = diagnostics.copy(
            poseStatus = poseStatus,
            gpuDelegateAvailable = poseEngine.gpuDelegateActive || tfliteEngine.gpuSupported,
            tfliteModelLoaded = tfliteEngine.isModelLoaded,
            hasHardwareThermalSensor = hasThermal
        )
        return diagnostics
    }

    fun updateSettings(settings: InvestigationSettings) {
        currentSettings.set(settings)
        applyLowLightExposure(settings.lowLightBoostEnabled)
    }

    fun startCamera(lifecycleOwner: LifecycleOwner, previewView: PreviewView) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                cameraProvider = future.get()
                bindUseCases(lifecycleOwner, previewView)
            } catch (t: Throwable) {
                Log.e(TAG, "CameraX bind failed: ${t.message}", t)
            }
        }, ContextCompat.getMainExecutor(context))
    }

    fun toggleTorch(): Boolean {
        val cam = camera ?: return false
        if (!cam.cameraInfo.hasFlashUnit()) return false
        torchEnabled = !torchEnabled
        cam.cameraControl.enableTorch(torchEnabled)
        return torchEnabled
    }

    fun switchLens(lifecycleOwner: LifecycleOwner, previewView: PreviewView) {
        lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
            CameraSelector.LENS_FACING_FRONT
        } else {
            CameraSelector.LENS_FACING_BACK
        }
        torchEnabled = false
        figureTracker.reset()
        envAnalyzer.reset()
        bindUseCases(lifecycleOwner, previewView)
    }

    private fun bindUseCases(lifecycleOwner: LifecycleOwner, previewView: PreviewView) {
        val provider = cameraProvider ?: return
        provider.unbindAll()

        val preview = Preview.Builder()
            .build()
            .also { it.surfaceProvider = previewView.surfaceProvider }

        val analysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .build()
            .also { it.setAnalyzer(analyzerExecutor, ::processImageProxy) }

        val selector = CameraSelector.Builder()
            .requireLensFacing(lensFacing)
            .build()

        camera = provider.bindToLifecycle(lifecycleOwner, selector, preview, analysis)

        camera?.cameraInfo?.let { info ->
            val range = info.exposureState.exposureCompensationRange
            diagnostics = diagnostics.copy(
                hasTorch = info.hasFlashUnit(),
                exposureRangeLabel = "${range.lower}..${range.upper} EV"
            )
            applyLowLightExposure(currentSettings.get().lowLightBoostEnabled)
        }
    }

    private fun applyLowLightExposure(boost: Boolean) {
        val cam = camera ?: return
        val state = cam.cameraInfo.exposureState
        if (!state.isExposureCompensationSupported) return
        val target = if (boost) {
            (state.exposureCompensationRange.upper / 2).coerceIn(
                state.exposureCompensationRange.lower,
                state.exposureCompensationRange.upper
            )
        } else 0
        cam.cameraControl.setExposureCompensationIndex(target)
    }

    private fun processImageProxy(imageProxy: ImageProxy) {
        val startMs = SystemClock.elapsedRealtime()
        try {
            val settings = currentSettings.get()
            val rawBitmap = imageProxy.toBitmap()
            val rotation = imageProxy.imageInfo.rotationDegrees
            val uprightBitmap = rotateAndMirrorIfNeeded(rawBitmap, rotation, lensFacing == CameraSelector.LENS_FACING_FRONT)
            if (uprightBitmap !== rawBitmap) rawBitmap.recycle()

            // Dispatch async AI detectors
            if (poseEngine.isUsingMediaPipe) {
                poseEngine.detectAsync(uprightBitmap)
            }
            if (frameCounter % 2 == 0) {
                objectEngine.processAsync(uprightBitmap)
            }

            // Fast synchronous environment analysis (Sobel edges, motion, contours, simulated thermal, fallback depth)
            val env = envAnalyzer.analyze(
                sourceBitmap = uprightBitmap,
                sensitivity = settings.detectionSensitivity,
                generateFallbackPoses = !poseEngine.isUsingMediaPipe,
                lowLightBoost = settings.lowLightBoostEnabled
            )

            // Select MediaPipe pose detections or CV silhouette-skeleton fallback
            val candidates = if (poseEngine.isUsingMediaPipe) {
                poseEngine.getLatestPoses()
            } else {
                env.fallbackPoses
            }

            val trackUpdate = figureTracker.update(
                candidates = candidates,
                timestampMs = System.currentTimeMillis(),
                smoothingEnabled = settings.skeletonSmoothingEnabled,
                autoReacquireWindowMs = settings.autoReacquireWindowMs,
                isLowLight = env.isLowLight
            )

            if (trackUpdate.newlyAcquired.isNotEmpty() || trackUpdate.lost.isNotEmpty()) {
                onFigureEvents(trackUpdate.newlyAcquired, trackUpdate.lost)
            }

            // Update FPS estimate
            frameCounter++
            val now = SystemClock.elapsedRealtime()
            val elapsed = now - fpsWindowStartMs
            if (elapsed >= 500L) {
                lastFps = (frameCounter * 1000f) / elapsed
                frameCounter = 0
                fpsWindowStartMs = now
            }

            val peakConf = trackUpdate.figures.maxOfOrNull { it.confidence }
                ?: env.contours.maxOfOrNull { it.humanLikenessScore }
                ?: 0f

            val result = AnalysisFrameResult(
                timestampMs = System.currentTimeMillis(),
                figures = trackUpdate.figures,
                objectOutlines = objectEngine.getLatestOutlines(),
                contours = env.contours,
                motionRegions = env.motionRegions,
                motionActivityPercent = env.motionActivityPercent,
                avgSceneLuminance = env.avgSceneLuminance,
                isLowLight = env.isLowLight,
                peakConfidence = peakConf,
                edgeOverlayPixels = env.edgePixels.copyOf(),
                motionOverlayPixels = env.motionPixels.copyOf(),
                thermalOverlayPixels = env.thermalPixels.copyOf(),
                depthOverlayPixels = env.fallbackDepthPixels.copyOf(),
                overlayWidth = envAnalyzer.width,
                overlayHeight = envAnalyzer.height,
                depthSourceIsArCore = diagnostics.depthStatus.name == "ARCORE_SUPPORTED",
                analysisFps = lastFps,
                analysisLatencyMs = (SystemClock.elapsedRealtime() - startMs)
            )

            onAnalysisResult(result, uprightBitmap)
        } catch (t: Throwable) {
            Log.w(TAG, "Frame analysis error: ${t.message}")
        } finally {
            imageProxy.close()
        }
    }

    private fun rotateAndMirrorIfNeeded(src: Bitmap, rotationDegrees: Int, mirror: Boolean): Bitmap {
        if (rotationDegrees == 0 && !mirror) return src
        val matrix = Matrix().apply {
            if (rotationDegrees != 0) postRotate(rotationDegrees.toFloat())
            if (mirror) postScale(-1f, 1f)
        }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
    }

    fun release() {
        runCatching { cameraProvider?.unbindAll() }
        poseEngine.close()
        objectEngine.close()
        tfliteEngine.close()
        analyzerExecutor.shutdown()
    }

    companion object {
        private const val TAG = "CameraPipelineController"
    }
}
