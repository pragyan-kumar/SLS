package com.specter.sls.camera

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import com.specter.sls.domain.model.AnalysisFrameResult
import com.specter.sls.domain.model.InvestigationMode
import com.specter.sls.domain.model.InvestigationSettings
import com.specter.sls.domain.model.PoseSkeletonTopology
import com.specter.sls.domain.model.TrackedFigure
import com.specter.sls.domain.model.VisualFilter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Shared high-contrast Android [Canvas] renderer used by BOTH the live screenshot exporter
 * and the real-time H.264 overlay video recorder so captured media matches the HUD exactly.
 */
object OverlayRenderer {

    private val timeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    fun colorMatrixFor(filter: VisualFilter): ColorMatrix = when (filter) {
        VisualFilter.STANDARD -> ColorMatrix()
        VisualFilter.NIGHT_VISION -> ColorMatrix(
            floatArrayOf(
                0.15f, 0.35f, 0.08f, 0f, 0f,
                0.45f, 1.35f, 0.35f, 0f, 16f,
                0.12f, 0.28f, 0.10f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        VisualFilter.GREEN_MONOCHROME -> ColorMatrix(
            floatArrayOf(
                0f, 0f, 0f, 0f, 0f,
                0.35f, 0.95f, 0.20f, 0f, 0f,
                0f, 0f, 0f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        VisualFilter.INFRARED -> ColorMatrix(
            floatArrayOf(
                0.95f, 0.70f, 0.25f, 0f, 10f,
                0.12f, 0.18f, 0.06f, 0f, 0f,
                0.14f, 0.12f, 0.12f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        VisualFilter.THERMAL_SIM -> ColorMatrix(
            floatArrayOf(
                0.2f, 0.2f, 0.2f, 0f, -20f,
                0.2f, 0.2f, 0.2f, 0f, -20f,
                0.2f, 0.2f, 0.2f, 0f, -20f,
                0f, 0f, 0f, 1f, 0f
            )
        )
    }

    fun renderCompositeFrame(
        targetCanvas: Canvas,
        width: Int,
        height: Int,
        cameraBitmap: Bitmap?,
        analysis: AnalysisFrameResult,
        mode: InvestigationMode,
        filter: VisualFilter,
        settings: InvestigationSettings,
        sessionTimerLabel: String,
        isRecording: Boolean
    ) {
        targetCanvas.drawColor(Color.rgb(7, 10, 13))

        // 1. Draw camera feed with selected optical filter
        if (cameraBitmap != null && !cameraBitmap.isRecycled) {
            val camPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
                colorFilter = ColorMatrixColorFilter(colorMatrixFor(filter))
            }
            val dst = RectF(0f, 0f, width.toFloat(), height.toFloat())
            targetCanvas.drawBitmap(cameraBitmap, null, dst, camPaint)
        }

        val alphaInt = (settings.overlayAlpha.coerceIn(0f, 1f) * 255).toInt()
        val overlayDst = Rect(0, 0, width, height)

        // 2. Pixel-map overlays (Thermal filter, Edge, Motion, Depth)
        if (filter == VisualFilter.THERMAL_SIM) {
            drawPixelLayer(targetCanvas, analysis.thermalOverlayPixels, analysis.overlayWidth, analysis.overlayHeight, overlayDst, (alphaInt * 0.9f).toInt())
        }

        when (mode) {
            InvestigationMode.EDGE_DETECTION ->
                drawPixelLayer(targetCanvas, analysis.edgeOverlayPixels, analysis.overlayWidth, analysis.overlayHeight, overlayDst, alphaInt)
            InvestigationMode.MOTION_TRACKING ->
                drawPixelLayer(targetCanvas, analysis.motionOverlayPixels, analysis.overlayWidth, analysis.overlayHeight, overlayDst, alphaInt)
            InvestigationMode.DEPTH_VISUALIZATION ->
                drawPixelLayer(targetCanvas, analysis.depthOverlayPixels, analysis.overlayWidth, analysis.overlayHeight, overlayDst, alphaInt)
            InvestigationMode.COMBINED -> {
                drawPixelLayer(targetCanvas, analysis.edgeOverlayPixels, analysis.overlayWidth, analysis.overlayHeight, overlayDst, (alphaInt * 0.48f).toInt())
                drawPixelLayer(targetCanvas, analysis.motionOverlayPixels, analysis.overlayWidth, analysis.overlayHeight, overlayDst, (alphaInt * 0.60f).toInt())
            }
            else -> Unit
        }

        // 3. Vector overlays: Contours, Object Outlines, Motion Boxes, SLS Figures
        val w = width.toFloat()
        val h = height.toFloat()

        if (mode == InvestigationMode.OUTLINE_DETECTION || mode == InvestigationMode.COMBINED) {
            drawObjectOutlines(targetCanvas, analysis, w, h, alphaInt)
        }
        if (mode == InvestigationMode.SHAPE_TRACE || mode == InvestigationMode.OUTLINE_DETECTION || mode == InvestigationMode.COMBINED) {
            drawContours(targetCanvas, analysis, w, h, alphaInt, filled = (mode == InvestigationMode.OUTLINE_DETECTION))
        }
        if (mode == InvestigationMode.MOTION_TRACKING || mode == InvestigationMode.COMBINED) {
            drawMotionBoxes(targetCanvas, analysis, w, h, alphaInt)
        }
        if (mode == InvestigationMode.SLS_SKELETON || mode == InvestigationMode.COMBINED) {
            for (fig in analysis.figures) {
                drawSlsFigure(targetCanvas, fig, w, h, alphaInt, settings.showVelocityVectors)
            }
        }

        // 4. Burned-in tactical reticle & timestamp footer for evidence capture
        drawHudWatermark(targetCanvas, w, h, mode, filter, analysis, sessionTimerLabel, isRecording)
    }

    private fun drawPixelLayer(
        canvas: Canvas,
        pixels: IntArray?,
        pw: Int,
        ph: Int,
        dst: Rect,
        alpha: Int
    ) {
        if (pixels == null || pw <= 0 || ph <= 0 || alpha <= 0) return
        val bmp = Bitmap.createBitmap(pixels, pw, ph, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { this.alpha = alpha }
        canvas.drawBitmap(bmp, null, dst, paint)
        bmp.recycle()
    }

    private fun drawSlsFigure(
        canvas: Canvas,
        fig: TrackedFigure,
        w: Float,
        h: Float,
        alpha: Int,
        showVelocity: Boolean
    ) {
        val baseColor = when {
            fig.isCoasting -> Color.rgb(255, 176, 32)
            fig.source == com.specter.sls.domain.model.FigureSource.MEDIAPIPE -> Color.rgb(42, 245, 152)
            else -> Color.rgb(92, 225, 255)
        }

        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = baseColor
            this.alpha = (alpha * 0.35f).toInt()
            strokeWidth = (w * 0.014f).coerceIn(8f, 18f)
            strokeCap = Paint.Cap.ROUND
            style = Paint.Style.STROKE
        }
        val bonePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = baseColor
            this.alpha = alpha
            strokeWidth = (w * 0.0055f).coerceIn(3f, 7f)
            strokeCap = Paint.Cap.ROUND
            style = Paint.Style.STROKE
            if (fig.isCoasting) {
                pathEffect = DashPathEffect(floatArrayOf(14f, 10f), 0f)
            }
        }
        val jointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(233, 255, 244)
            this.alpha = alpha
            style = Paint.Style.FILL
        }

        val byIdx = fig.joints.associateBy { it.index }

        // Bones
        for ((aIdx, bIdx) in PoseSkeletonTopology.SLS_BONES) {
            val a = byIdx[aIdx] ?: continue
            val b = byIdx[bIdx] ?: continue
            if (a.visibility < 0.2f || b.visibility < 0.2f) continue
            val ax = a.x * w
            val ay = a.y * h
            val bx = b.x * w
            val by = b.y * h
            canvas.drawLine(ax, ay, bx, by, glowPaint)
            canvas.drawLine(ax, ay, bx, by, bonePaint)
        }

        // Head circle
        val nose = byIdx[PoseSkeletonTopology.NOSE]
        if (nose != null && nose.visibility > 0.2f) {
            val radius = (fig.boundingBox.height() * h * 0.095f).coerceIn(14f, 44f)
            canvas.drawCircle(nose.x * w, nose.y * h, radius, glowPaint)
            canvas.drawCircle(nose.x * w, nose.y * h, radius, bonePaint)
        }

        // Joint nodes
        val jr = (w * 0.007f).coerceIn(4f, 9f)
        for (idx in PoseSkeletonTopology.KEY_JOINTS) {
            val j = byIdx[idx] ?: continue
            if (j.visibility < 0.2f) continue
            canvas.drawCircle(j.x * w, j.y * h, jr, jointPaint)
        }

        // Velocity vector
        if (showVelocity && !fig.isCoasting) {
            val cx = fig.boundingBox.centerX() * w
            val cy = fig.boundingBox.centerY() * h
            val vx = (fig.velocityX * w * 0.18f).coerceIn(-120f, 120f)
            val vy = (fig.velocityY * h * 0.18f).coerceIn(-120f, 120f)
            canvas.drawLine(cx, cy, cx + vx, cy + vy, bonePaint)
        }

        // Label tag
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = baseColor
            this.alpha = alpha
            textSize = (w * 0.022f).coerceIn(18f, 28f)
            typeface = Typeface.MONOSPACE
        }
        val tag = "${fig.label} ${(fig.confidence * 100).toInt()}%" + if (fig.isCoasting) " [HOLD]" else ""
        val lx = (fig.boundingBox.left * w).coerceIn(12f, w - 180f)
        val ly = (fig.boundingBox.top * h - 10f).coerceIn(28f, h - 12f)
        canvas.drawText(tag, lx, ly, labelPaint)
    }

    private fun drawContours(canvas: Canvas, analysis: AnalysisFrameResult, w: Float, h: Float, alpha: Int, filled: Boolean) {
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(42, 245, 152)
            this.alpha = alpha
            strokeWidth = 3f
            style = Paint.Style.STROKE
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(42, 245, 152)
            this.alpha = (alpha * 0.18f).toInt()
            style = Paint.Style.FILL
        }
        for (c in analysis.contours) {
            if (c.points.size < 3) continue
            val path = Path()
            path.moveTo(c.points[0].x * w, c.points[0].y * h)
            for (i in 1 until c.points.size) {
                path.lineTo(c.points[i].x * w, c.points[i].y * h)
            }
            path.close()
            if (filled) canvas.drawPath(path, fill)
            canvas.drawPath(path, stroke)
        }
    }

    private fun drawObjectOutlines(canvas: Canvas, analysis: AnalysisFrameResult, w: Float, h: Float, alpha: Int) {
        val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(100, 210, 255)
            this.alpha = alpha
            strokeWidth = 2.5f
            style = Paint.Style.STROKE
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(100, 210, 255)
            this.alpha = alpha
            textSize = (w * 0.019f).coerceIn(14f, 22f)
            typeface = Typeface.MONOSPACE
        }
        for (o in analysis.objectOutlines) {
            val r = RectF(o.boundingBox.left * w, o.boundingBox.top * h, o.boundingBox.right * w, o.boundingBox.bottom * h)
            canvas.drawRect(r, boxPaint)
            canvas.drawText("${o.label.uppercase()} ${(o.confidence * 100).toInt()}%", r.left + 6f, (r.top - 6f).coerceAtLeast(18f), textPaint)
        }
    }

    private fun drawMotionBoxes(canvas: Canvas, analysis: AnalysisFrameResult, w: Float, h: Float, alpha: Int) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(255, 176, 32)
            this.alpha = alpha
            strokeWidth = 2.5f
            style = Paint.Style.STROKE
            pathEffect = DashPathEffect(floatArrayOf(10f, 8f), 0f)
        }
        for (m in analysis.motionRegions) {
            canvas.drawRect(m.boundingBox.left * w, m.boundingBox.top * h, m.boundingBox.right * w, m.boundingBox.bottom * h, paint)
        }
    }

    private fun drawHudWatermark(
        canvas: Canvas,
        w: Float,
        h: Float,
        mode: InvestigationMode,
        filter: VisualFilter,
        analysis: AnalysisFrameResult,
        timer: String,
        isRecording: Boolean
    ) {
        val barPaint = Paint().apply {
            color = Color.argb(150, 7, 10, 13)
        }
        canvas.drawRect(0f, h - 54f, w, h, barPaint)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(218, 240, 228)
            textSize = (w * 0.020f).coerceIn(16f, 22f)
            typeface = Typeface.MONOSPACE
        }
        val ts = timeFormat.format(Date(analysis.timestampMs))
        val recTag = if (isRecording) "● REC  " else ""
        val simTag = if (filter.isSimulated) " [SIM]" else ""
        canvas.drawText(
            "${recTag}SPECTER SLS | ${mode.shortLabel} | ${filter.shortLabel}$simTag | $timer",
            18f,
            h - 20f,
            textPaint
        )
        val rightWidth = textPaint.measureText(ts)
        canvas.drawText(ts, (w - rightWidth - 18f).coerceAtLeast(18f), h - 20f, textPaint)
    }
}
