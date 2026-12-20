package com.specter.sls.cv

import android.content.Context
import android.util.Log
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.gpu.CompatibilityList
import org.tensorflow.lite.gpu.GpuDelegate
import java.io.FileInputStream
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel

/**
 * TensorFlow Lite runtime hook for optional custom `.tflite` anomaly/silhouette enhancement models.
 * Automatically checks GPU delegate compatibility and safely disables itself if no custom model
 * file is bundled in `app/src/main/assets/`.
 */
class TfliteAnomalyEngine(private val context: Context) {

    private var interpreter: Interpreter? = null
    private var gpuDelegate: GpuDelegate? = null

    var isModelLoaded: Boolean = false
        private set

    var gpuSupported: Boolean = false
        private set

    fun initialize(assetModelName: String = "specter_silhouette.tflite") {
        gpuSupported = runCatching { CompatibilityList().isDelegateSupportedOnThisDevice }
            .getOrDefault(false)

        val assets = runCatching { context.assets.list("")?.toSet() }.getOrNull() ?: emptySet()
        if (assetModelName !in assets) {
            isModelLoaded = false
            return
        }

        try {
            val options = Interpreter.Options().apply {
                if (gpuSupported) {
                    gpuDelegate = GpuDelegate()
                    addDelegate(gpuDelegate)
                } else {
                    setNumThreads(2)
                }
            }
            interpreter = Interpreter(loadModelFile(assetModelName), options)
            isModelLoaded = true
            Log.i(TAG, "Loaded TFLite model: $assetModelName (GPU=$gpuSupported)")
        } catch (t: Throwable) {
            Log.w(TAG, "TFLite model load failed: ${t.message}")
            isModelLoaded = false
        }
    }

    private fun loadModelFile(assetName: String): MappedByteBuffer {
        val afd = context.assets.openFd(assetName)
        FileInputStream(afd.fileDescriptor).use { input ->
            return input.channel.map(
                FileChannel.MapMode.READ_ONLY,
                afd.startOffset,
                afd.declaredLength
            )
        }
    }

    fun close() {
        runCatching { interpreter?.close() }
        runCatching { gpuDelegate?.close() }
        interpreter = null
        gpuDelegate = null
    }

    companion object {
        private const val TAG = "TfliteAnomalyEngine"
    }
}
