package com.specter.sls.cv

import android.graphics.Bitmap
import android.graphics.RectF
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.ObjectDetector
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import com.specter.sls.domain.model.TrackedOutline
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Real-time ML Kit Object Detection & Tracking engine in STREAM_MODE.
 * Produces normalized bounding outlines and persistent tracking IDs for physical forms & anomalies.
 */
class MlKitObjectEngine {

    private val detector: ObjectDetector = ObjectDetection.getClient(
        ObjectDetectorOptions.Builder()
            .setDetectorMode(ObjectDetectorOptions.STREAM_MODE)
            .enableMultipleObjects()
            .enableClassification()
            .build()
    )

    private val busy = AtomicBoolean(false)
    private val latestOutlines = AtomicReference<List<TrackedOutline>>(emptyList())

    fun processAsync(bitmap: Bitmap) {
        if (!busy.compareAndSet(false, true)) return
        val w = bitmap.width.toFloat().coerceAtLeast(1f)
        val h = bitmap.height.toFloat().coerceAtLeast(1f)
        val image = InputImage.fromBitmap(bitmap, 0)
        detector.process(image)
            .addOnSuccessListener { objects ->
                val outlines = objects.map { obj ->
                    val b = obj.boundingBox
                    val topLabel = obj.labels.maxByOrNull { it.confidence }
                    TrackedOutline(
                        trackingId = obj.trackingId,
                        label = topLabel?.text ?: "FORM",
                        boundingBox = RectF(
                            (b.left / w).coerceIn(0f, 1f),
                            (b.top / h).coerceIn(0f, 1f),
                            (b.right / w).coerceIn(0f, 1f),
                            (b.bottom / h).coerceIn(0f, 1f)
                        ),
                        confidence = (topLabel?.confidence ?: 0.55f).coerceIn(0f, 1f)
                    )
                }
                latestOutlines.set(outlines)
            }
            .addOnCompleteListener {
                busy.set(false)
            }
    }

    fun getLatestOutlines(): List<TrackedOutline> = latestOutlines.get()

    fun close() {
        runCatching { detector.close() }
    }
}
