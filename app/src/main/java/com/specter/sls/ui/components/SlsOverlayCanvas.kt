package com.specter.sls.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.specter.sls.domain.model.AnalysisFrameResult
import com.specter.sls.domain.model.FigureSource
import com.specter.sls.domain.model.InvestigationMode
import com.specter.sls.domain.model.InvestigationSettings
import com.specter.sls.domain.model.PoseSkeletonTopology
import com.specter.sls.domain.model.TrackedFigure
import com.specter.sls.domain.model.VisualFilter
import com.specter.sls.ui.theme.SpecterColors

/**
 * Hardware-accelerated Jetpack Compose HUD canvas that renders the active visualization layers
 * directly over the live CameraX viewfinder.
 */
@Composable
fun SlsOverlayCanvas(
    analysis: AnalysisFrameResult,
    mode: InvestigationMode,
    filter: VisualFilter,
    settings: InvestigationSettings,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.fillMaxSize()) {
        val alpha = settings.overlayAlpha.coerceIn(0f, 1f)

        // 1. Optical filter wash / subtle phosphor CRT scanlines
        when (filter) {
            VisualFilter.NIGHT_VISION -> {
                drawRect(Color(0x3819F578))
                drawScanlines(Color(0x18001A0C), stepPx = 6f)
            }
            VisualFilter.GREEN_MONOCHROME -> {
                drawRect(Color(0x450E3B22))
                drawScanlines(Color(0x1400140A), stepPx = 8f)
            }
            VisualFilter.INFRARED -> {
                drawRect(Color(0x40FF2236))
                drawScanlines(Color(0x161E0004), stepPx = 7f)
            }
            VisualFilter.THERMAL_SIM -> {
                drawPixelOverlay(analysis.thermalOverlayPixels, analysis.overlayWidth, analysis.overlayHeight, alpha * 0.88f)
            }
            VisualFilter.STANDARD -> Unit
        }

        // 2. Active pixel-map analysis overlays
        when (mode) {
            InvestigationMode.EDGE_DETECTION -> {
                drawPixelOverlay(analysis.edgeOverlayPixels, analysis.overlayWidth, analysis.overlayHeight, alpha)
            }
            InvestigationMode.MOTION_TRACKING -> {
                drawPixelOverlay(analysis.motionOverlayPixels, analysis.overlayWidth, analysis.overlayHeight, alpha)
            }
            InvestigationMode.DEPTH_VISUALIZATION -> {
                drawPixelOverlay(analysis.depthOverlayPixels, analysis.overlayWidth, analysis.overlayHeight, alpha)
            }
            InvestigationMode.COMBINED -> {
                drawPixelOverlay(analysis.edgeOverlayPixels, analysis.overlayWidth, analysis.overlayHeight, alpha * 0.45f)
                drawPixelOverlay(analysis.motionOverlayPixels, analysis.overlayWidth, analysis.overlayHeight, alpha * 0.58f)
            }
            else -> Unit
        }

        // 3. Tactical grid & corner viewfinder reticles
        if (settings.showGridReticle) {
            drawViewfinderReticle()
        }

        // 4. Object outlines (ML Kit)
        if (mode == InvestigationMode.OUTLINE_DETECTION || mode == InvestigationMode.COMBINED) {
            drawObjectOutlines(analysis, alpha)
        }

        // 5. Traced contours / silhouettes
        if (mode == InvestigationMode.SHAPE_TRACE || mode == InvestigationMode.OUTLINE_DETECTION || mode == InvestigationMode.COMBINED) {
            drawTracedContours(analysis, alpha, filled = (mode == InvestigationMode.OUTLINE_DETECTION))
        }

        // 6. Motion bounding regions
        if (mode == InvestigationMode.MOTION_TRACKING || mode == InvestigationMode.COMBINED) {
            drawMotionRegions(analysis, alpha)
        }

        // 7. SLS Skeletal Figures (MediaPipe or CV Silhouette Fallback)
        if (mode == InvestigationMode.SLS_SKELETON || mode == InvestigationMode.COMBINED) {
            for (fig in analysis.figures) {
                drawSlsSkeleton(fig, alpha, settings.showVelocityVectors)
            }
        }
    }
}

private fun DrawScope.drawPixelOverlay(
    pixels: IntArray?,
    pw: Int,
    ph: Int,
    alpha: Float
) {
    if (pixels == null || pw <= 0 || ph <= 0 || alpha <= 0.01f) return
    val bmp = Bitmap.createBitmap(pixels, pw, ph, Bitmap.Config.ARGB_8888)
    drawImage(
        image = bmp.asImageBitmap(),
        dstOffset = IntOffset.Zero,
        dstSize = IntSize(size.width.toInt(), size.height.toInt()),
        alpha = alpha
    )
    bmp.recycle()
}

private fun DrawScope.drawScanlines(color: Color, stepPx: Float) {
    var y = 0f
    while (y < size.height) {
        drawLine(color, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.5f)
        y += stepPx
    }
}

private fun DrawScope.drawViewfinderReticle() {
    val w = size.width
    val h = size.height
    val corner = (w * 0.075f).coerceIn(28f, 56f)
    val pad = 22f
    val color = SpecterColors.PhosphorGreen.copy(alpha = 0.55f)
    val stroke = 2.2f

    // Corner brackets
    // Top-left
    drawLine(color, Offset(pad, pad), Offset(pad + corner, pad), stroke)
    drawLine(color, Offset(pad, pad), Offset(pad, pad + corner), stroke)
    // Top-right
    drawLine(color, Offset(w - pad, pad), Offset(w - pad - corner, pad), stroke)
    drawLine(color, Offset(w - pad, pad), Offset(w - pad, pad + corner), stroke)
    // Bottom-left
    drawLine(color, Offset(pad, h - pad), Offset(pad + corner, h - pad), stroke)
    drawLine(color, Offset(pad, h - pad), Offset(pad, h - pad - corner), stroke)
    // Bottom-right
    drawLine(color, Offset(w - pad, h - pad), Offset(w - pad - corner, h - pad), stroke)
    drawLine(color, Offset(w - pad, h - pad), Offset(w - pad, h - pad - corner), stroke)

    // Subtle center crosshair
    val cx = w * 0.5f
    val cy = h * 0.5f
    val ch = 14f
    val chColor = SpecterColors.PhosphorGreen.copy(alpha = 0.30f)
    drawLine(chColor, Offset(cx - ch, cy), Offset(cx + ch, cy), 1.5f)
    drawLine(chColor, Offset(cx, cy - ch), Offset(cx, cy + ch), 1.5f)
    drawCircle(chColor, radius = 3.5f, center = Offset(cx, cy), style = Stroke(1.2f))
}

private fun DrawScope.drawSlsSkeleton(
    fig: TrackedFigure,
    alpha: Float,
    showVelocity: Boolean
) {
    val w = size.width
    val h = size.height
    val baseColor = when {
        fig.isCoasting -> SpecterColors.AlertAmber
        fig.source == FigureSource.MEDIAPIPE -> SpecterColors.PhosphorGreen
        else -> SpecterColors.FallbackCyan
    }
    val dashed = if (fig.isCoasting) PathEffect.dashPathEffect(floatArrayOf(12f, 9f), 0f) else null
    val byIdx = fig.joints.associateBy { it.index }

    // Glow pass + crisp core bone pass
    for ((aIdx, bIdx) in PoseSkeletonTopology.SLS_BONES) {
        val a = byIdx[aIdx] ?: continue
        val b = byIdx[bIdx] ?: continue
        if (a.visibility < 0.2f || b.visibility < 0.2f) continue
        val p1 = Offset(a.x * w, a.y * h)
        val p2 = Offset(b.x * w, b.y * h)
        drawLine(
            color = baseColor.copy(alpha = alpha * 0.28f),
            start = p1,
            end = p2,
            strokeWidth = 14f
        )
        drawLine(
            color = baseColor.copy(alpha = alpha),
            start = p1,
            end = p2,
            strokeWidth = 4.2f,
            pathEffect = dashed
        )
    }

    // Head ring
    val nose = byIdx[PoseSkeletonTopology.NOSE]
    if (nose != null && nose.visibility > 0.2f) {
        val headRadius = (fig.boundingBox.height() * h * 0.092f).coerceIn(14f, 40f)
        val headCenter = Offset(nose.x * w, nose.y * h)
        drawCircle(
            color = baseColor.copy(alpha = alpha * 0.24f),
            radius = headRadius + 4f,
            center = headCenter,
            style = Stroke(width = 8f)
        )
        drawCircle(
            color = baseColor.copy(alpha = alpha),
            radius = headRadius,
            center = headCenter,
            style = Stroke(width = 3.6f, pathEffect = dashed)
        )
    }

    // Bright phosphor joint nodes
    for (idx in PoseSkeletonTopology.KEY_JOINTS) {
        val j = byIdx[idx] ?: continue
        if (j.visibility < 0.2f) continue
        val pt = Offset(j.x * w, j.y * h)
        drawCircle(baseColor.copy(alpha = alpha * 0.35f), radius = 9.5f, center = pt)
        drawCircle(SpecterColors.PhosphorCore.copy(alpha = alpha), radius = 4.2f, center = pt)
    }

    // Velocity vector
    if (showVelocity && !fig.isCoasting) {
        val center = Offset(fig.boundingBox.centerX() * w, fig.boundingBox.centerY() * h)
        val end = Offset(
            (center.x + fig.velocityX * w * 0.16f).coerceIn(0f, w),
            (center.y + fig.velocityY * h * 0.16f).coerceIn(0f, h)
        )
        drawLine(SpecterColors.AlertAmber.copy(alpha = alpha), center, end, strokeWidth = 3f)
    }

    // Monospace ID + confidence tag
    val tag = "${fig.label} ${(fig.confidence * 100).toInt()}%" +
        if (fig.isCoasting) " HOLD" else if (fig.source == FigureSource.CV_SILHOUETTE) " CV" else ""
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.argb(
            (alpha * 255).toInt(),
            (baseColor.red * 255).toInt(),
            (baseColor.green * 255).toInt(),
            (baseColor.blue * 255).toInt()
        )
        textSize = 26f
        typeface = android.graphics.Typeface.MONOSPACE
        setShadowLayer(4f, 0f, 1f, android.graphics.Color.BLACK)
    }
    val lx = (fig.boundingBox.left * w).coerceIn(18f, (w - 220f).coerceAtLeast(18f))
    val ly = (fig.boundingBox.top * h - 10f).coerceIn(32f, h - 18f)
    drawContext.canvas.nativeCanvas.drawText(tag, lx, ly, paint)
}

private fun DrawScope.drawTracedContours(
    analysis: AnalysisFrameResult,
    alpha: Float,
    filled: Boolean
) {
    val w = size.width
    val h = size.height
    for (c in analysis.contours) {
        if (c.points.size < 3) continue
        val path = Path().apply {
            moveTo(c.points[0].x * w, c.points[0].y * h)
            for (i in 1 until c.points.size) {
                lineTo(c.points[i].x * w, c.points[i].y * h)
            }
            close()
        }
        val color = if (c.humanLikenessScore >= 0.48f) SpecterColors.PhosphorGreen else SpecterColors.FallbackCyan
        if (filled) {
            drawPath(path, color = color.copy(alpha = alpha * 0.16f))
        }
        drawPath(path, color = color.copy(alpha = alpha * 0.90f), style = Stroke(width = 2.6f))
        // Centroid crosshair
        val cx = c.centroid.x * w
        val cy = c.centroid.y * h
        drawLine(color.copy(alpha = alpha), Offset(cx - 8f, cy), Offset(cx + 8f, cy), 1.8f)
        drawLine(color.copy(alpha = alpha), Offset(cx, cy - 8f), Offset(cx, cy + 8f), 1.8f)
    }
}

private fun DrawScope.drawObjectOutlines(analysis: AnalysisFrameResult, alpha: Float) {
    val w = size.width
    val h = size.height
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.argb((alpha * 255).toInt(), 92, 225, 255)
        textSize = 22f
        typeface = android.graphics.Typeface.MONOSPACE
    }
    for (o in analysis.objectOutlines) {
        val left = o.boundingBox.left * w
        val top = o.boundingBox.top * h
        val right = o.boundingBox.right * w
        val bottom = o.boundingBox.bottom * h
        drawRoundRect(
            color = SpecterColors.FallbackCyan.copy(alpha = alpha * 0.85f),
            topLeft = Offset(left, top),
            size = Size((right - left).coerceAtLeast(1f), (bottom - top).coerceAtLeast(1f)),
            cornerRadius = CornerRadius(6f, 6f),
            style = Stroke(width = 2.2f)
        )
        drawContext.canvas.nativeCanvas.drawText(
            "${o.label.uppercase()} ${(o.confidence * 100).toInt()}%",
            left + 6f,
            (top - 6f).coerceAtLeast(24f),
            paint
        )
    }
}

private fun DrawScope.drawMotionRegions(analysis: AnalysisFrameResult, alpha: Float) {
    val w = size.width
    val h = size.height
    val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
    for (m in analysis.motionRegions) {
        val left = m.boundingBox.left * w
        val top = m.boundingBox.top * h
        val rw = (m.boundingBox.width() * w).coerceAtLeast(1f)
        val rh = (m.boundingBox.height() * h).coerceAtLeast(1f)
        drawRect(
            color = SpecterColors.AlertAmber.copy(alpha = alpha * 0.82f),
            topLeft = Offset(left, top),
            size = Size(rw, rh),
            style = Stroke(width = 2.2f, pathEffect = dash)
        )
    }
}
