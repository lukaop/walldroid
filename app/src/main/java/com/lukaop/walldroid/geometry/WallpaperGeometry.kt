package com.lukaop.walldroid.geometry

import kotlin.math.max
import kotlin.math.min

data class SizeF(
    val width: Float,
    val height: Float,
)

data class RectBounds(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
}

data class DeviceMetrics(
    val widthPx: Int,
    val heightPx: Int,
    val densityDpi: Int,
    val density: Float,
    val statusBarPx: Int,
    val navBarPx: Int,
    val cutoutRects: List<RectBounds> = emptyList(),
)

data class CalibrationConfig(
    val dockHeightDp: Float,
    val dockBottomMarginDp: Float,
    val lockClockTopDp: Float,
    val lockClockHeightDp: Float,
    val lockBottomInsetDp: Float,
) {
    companion object {
        fun defaultsFor(metrics: DeviceMetrics): CalibrationConfig {
            val safeDensity = safeDensity(metrics.density)
            val statusBarDp = metrics.statusBarPx / safeDensity
            val navBarDp = metrics.navBarPx / safeDensity
            return CalibrationConfig(
                dockHeightDp = 96f,
                dockBottomMarginDp = navBarDp + 16f,
                lockClockTopDp = statusBarDp + 56f,
                lockClockHeightDp = 120f,
                lockBottomInsetDp = navBarDp + 72f,
            )
        }
    }
}

enum class ScreenTarget {
    HOME,
    LOCK,
}

enum class FramingMode {
    FILL_SCREEN,
    FIT_SCREEN,
    FIT_SAFE_AREA,
}

data class TransformState(
    val scale: Float = 1f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
)

object WallpaperGeometry {
    private const val MIN_SAFE_HEIGHT_FRACTION = 0.2f
    private const val MIN_FILL_SCALE = 1f
    private const val MIN_FIT_SCALE = 0.5f
    private const val MAX_SCALE = 5f
    private const val MIN_VISIBLE_FRACTION = 0.25f
    private const val MIN_VISIBLE_PX = 64f

    fun computeSafeArea(
        metrics: DeviceMetrics,
        calibration: CalibrationConfig,
        target: ScreenTarget,
    ): RectBounds {
        if (metrics.widthPx <= 0 || metrics.heightPx <= 0) {
            return RectBounds(
                left = 0f,
                top = 0f,
                right = metrics.widthPx.coerceAtLeast(0).toFloat(),
                bottom = metrics.heightPx.coerceAtLeast(0).toFloat(),
            )
        }

        val width = metrics.widthPx.toFloat()
        val height = metrics.heightPx.toFloat()
        val density = safeDensity(metrics.density)

        val rawTop = when (target) {
            ScreenTarget.HOME -> metrics.statusBarPx.toFloat()
            ScreenTarget.LOCK -> (calibration.lockClockTopDp + calibration.lockClockHeightDp) * density
        }.let { if (it.isFinite()) it else 0f }

        val rawBottom = when (target) {
            ScreenTarget.HOME -> height - (calibration.dockBottomMarginDp + calibration.dockHeightDp) * density
            ScreenTarget.LOCK -> height - calibration.lockBottomInsetDp * density
        }.let { if (it.isFinite()) it else height }

        val minHeight = height * MIN_SAFE_HEIGHT_FRACTION
        val clampedTop = rawTop.coerceIn(0f, height)
        val clampedBottom = rawBottom.coerceIn(0f, height)

        if (clampedBottom - clampedTop >= minHeight) {
            return RectBounds(
                left = 0f,
                top = clampedTop,
                right = width,
                bottom = clampedBottom,
            )
        }

        val halfMin = minHeight / 2f
        val center = (rawTop / 2f + rawBottom / 2f).coerceIn(halfMin, height - halfMin)
        return RectBounds(
            left = 0f,
            top = center - halfMin,
            right = width,
            bottom = center + halfMin,
        )
    }

    fun computeBaseScale(
        source: SizeF,
        metrics: DeviceMetrics,
        safeArea: RectBounds,
        mode: FramingMode,
    ): Float {
        if (!hasValidDimensions(source, metrics)) {
            return 1f
        }

        val targetW = metrics.widthPx.toFloat()
        val targetH = metrics.heightPx.toFloat()
        val scale = when (mode) {
            FramingMode.FILL_SCREEN -> max(targetW / source.width, targetH / source.height)
            FramingMode.FIT_SCREEN -> min(targetW / source.width, targetH / source.height)
            FramingMode.FIT_SAFE_AREA -> {
                if (safeArea.width.isFinite() && safeArea.height.isFinite() &&
                    safeArea.width > 0f && safeArea.height > 0f
                ) {
                    min(safeArea.width / source.width, safeArea.height / source.height)
                } else {
                    min(targetW / source.width, targetH / source.height)
                }
            }
        }
        return if (scale.isFinite() && scale > 0f) scale else 1f
    }

    fun clampTransform(
        transform: TransformState,
        source: SizeF,
        metrics: DeviceMetrics,
        safeArea: RectBounds,
        mode: FramingMode,
    ): TransformState {
        val clampedScale = clampScale(transform.scale, mode)

        if (!hasValidDimensions(source, metrics)) {
            return TransformState(scale = clampedScale, offsetX = 0f, offsetY = 0f)
        }

        val rawOffsetX = if (transform.offsetX.isFinite()) transform.offsetX else 0f
        val rawOffsetY = if (transform.offsetY.isFinite()) transform.offsetY else 0f

        val baseScale = computeBaseScale(source, metrics, safeArea, mode)
        val drawnW = source.width * baseScale * clampedScale
        val drawnH = source.height * baseScale * clampedScale
        val targetW = metrics.widthPx.toFloat()
        val targetH = metrics.heightPx.toFloat()

        return when (mode) {
            FramingMode.FILL_SCREEN -> {
                val maxOffsetX = max(0f, (drawnW - targetW) / 2f)
                val maxOffsetY = max(0f, (drawnH - targetH) / 2f)
                TransformState(
                    scale = clampedScale,
                    offsetX = rawOffsetX.coerceIn(-maxOffsetX, maxOffsetX),
                    offsetY = rawOffsetY.coerceIn(-maxOffsetY, maxOffsetY),
                )
            }

            FramingMode.FIT_SCREEN, FramingMode.FIT_SAFE_AREA -> {
                val refRect = referenceRect(metrics, safeArea, mode)
                val minOverlapX = min(min(drawnW, targetW), max(drawnW * MIN_VISIBLE_FRACTION, MIN_VISIBLE_PX))
                val minOverlapY = min(min(drawnH, targetH), max(drawnH * MIN_VISIBLE_FRACTION, MIN_VISIBLE_PX))

                val minOffsetX = minOverlapX - drawnW / 2f - refRect.centerX
                val maxOffsetX = targetW - minOverlapX + drawnW / 2f - refRect.centerX
                val minOffsetY = minOverlapY - drawnH / 2f - refRect.centerY
                val maxOffsetY = targetH - minOverlapY + drawnH / 2f - refRect.centerY

                TransformState(
                    scale = clampedScale,
                    offsetX = safeCoerceIn(rawOffsetX, minOffsetX, maxOffsetX),
                    offsetY = safeCoerceIn(rawOffsetY, minOffsetY, maxOffsetY),
                )
            }
        }
    }

    fun applyGesture(
        current: TransformState,
        zoomDelta: Float,
        panDeltaX: Float,
        panDeltaY: Float,
        source: SizeF,
        metrics: DeviceMetrics,
        safeArea: RectBounds,
        mode: FramingMode,
        focalX: Float? = null,
        focalY: Float? = null,
    ): TransformState {
        val safeScale = clampScale(current.scale, mode)
        val safeOffsetX = if (current.offsetX.isFinite()) current.offsetX else 0f
        val safeOffsetY = if (current.offsetY.isFinite()) current.offsetY else 0f
        val safeZoom = if (zoomDelta.isFinite() && zoomDelta > 0f) zoomDelta else 1f
        val safePanX = if (panDeltaX.isFinite()) panDeltaX else 0f
        val safePanY = if (panDeltaY.isFinite()) panDeltaY else 0f

        val nextScale = clampScale(safeScale * safeZoom, mode)
        val effectiveZoom = nextScale / safeScale

        val refRect = referenceRect(metrics, safeArea, mode)
        val safeFocalX = focalX?.takeIf { it.isFinite() } ?: refRect.centerX
        val safeFocalY = focalY?.takeIf { it.isFinite() } ?: refRect.centerY
        val focalRelX = safeFocalX - refRect.centerX
        val focalRelY = safeFocalY - refRect.centerY

        val rawOffsetX = (safeOffsetX - focalRelX) * effectiveZoom + focalRelX + safePanX
        val rawOffsetY = (safeOffsetY - focalRelY) * effectiveZoom + focalRelY + safePanY

        return clampTransform(
            transform = TransformState(
                scale = nextScale,
                offsetX = rawOffsetX,
                offsetY = rawOffsetY,
            ),
            source = source,
            metrics = metrics,
            safeArea = safeArea,
            mode = mode,
        )
    }

    private fun clampScale(scale: Float, mode: FramingMode): Float {
        val minScale = when (mode) {
            FramingMode.FILL_SCREEN -> MIN_FILL_SCALE
            FramingMode.FIT_SCREEN, FramingMode.FIT_SAFE_AREA -> MIN_FIT_SCALE
        }
        val rawScale = if (scale.isFinite()) scale else 1f
        return rawScale.coerceIn(minScale, MAX_SCALE)
    }

    fun computeDrawRect(
        source: SizeF,
        metrics: DeviceMetrics,
        safeArea: RectBounds,
        mode: FramingMode,
        transform: TransformState,
    ): RectBounds {
        if (!hasValidDimensions(source, metrics)) {
            return RectBounds(0f, 0f, 0f, 0f)
        }

        val clamped = clampTransform(transform, source, metrics, safeArea, mode)
        val baseScale = computeBaseScale(source, metrics, safeArea, mode)
        val drawnW = source.width * baseScale * clamped.scale
        val drawnH = source.height * baseScale * clamped.scale
        val refRect = referenceRect(metrics, safeArea, mode)
        val centerX = refRect.centerX + clamped.offsetX
        val centerY = refRect.centerY + clamped.offsetY

        return RectBounds(
            left = centerX - drawnW / 2f,
            top = centerY - drawnH / 2f,
            right = centerX + drawnW / 2f,
            bottom = centerY + drawnH / 2f,
        )
    }

    private fun hasValidDimensions(source: SizeF, metrics: DeviceMetrics): Boolean =
        source.width.isFinite() &&
            source.height.isFinite() &&
            source.width > 0f &&
            source.height > 0f &&
            metrics.widthPx > 0 &&
            metrics.heightPx > 0

    private fun referenceRect(
        metrics: DeviceMetrics,
        safeArea: RectBounds,
        mode: FramingMode,
    ): RectBounds = when (mode) {
        FramingMode.FIT_SAFE_AREA -> {
            if (safeArea.left.isFinite() && safeArea.top.isFinite() &&
                safeArea.right.isFinite() && safeArea.bottom.isFinite()
            ) {
                safeArea
            } else {
                screenRect(metrics)
            }
        }

        FramingMode.FILL_SCREEN, FramingMode.FIT_SCREEN -> screenRect(metrics)
    }

    private fun screenRect(metrics: DeviceMetrics): RectBounds = RectBounds(
        left = 0f,
        top = 0f,
        right = metrics.widthPx.toFloat(),
        bottom = metrics.heightPx.toFloat(),
    )

    private fun safeCoerceIn(value: Float, minValue: Float, maxValue: Float): Float =
        if (minValue <= maxValue) {
            value.coerceIn(minValue, maxValue)
        } else {
            (minValue + maxValue) / 2f
        }
}

private fun safeDensity(density: Float): Float =
    if (density.isFinite()) density.coerceAtLeast(0.5f) else 1f
