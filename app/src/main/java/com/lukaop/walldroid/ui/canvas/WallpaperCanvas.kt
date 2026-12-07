package com.lukaop.walldroid.ui.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.lukaop.walldroid.editor.EditorSlotState
import com.lukaop.walldroid.geometry.DeviceMetrics
import com.lukaop.walldroid.geometry.RectBounds
import com.lukaop.walldroid.geometry.WallpaperGeometry
import com.lukaop.walldroid.imaging.BackgroundStyle
import kotlin.math.abs
import kotlin.math.max

private val EMPTY_CANVAS_BACKGROUND = Color(0xFF0B0D12)

@Composable
fun WallpaperCanvas(
    slot: EditorSlotState,
    metrics: DeviceMetrics,
    safeArea: RectBounds,
    onTransformGesture: (zoomDelta: Float, panX: Float, panY: Float, focalX: Float?, focalY: Float?) -> Unit,
    onDoubleTap: () -> Unit,
    onSingleTap: () -> Unit,
    onGestureActiveChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentMetrics by rememberUpdatedState(metrics)
    val currentOnTransformGesture by rememberUpdatedState(onTransformGesture)
    val currentOnDoubleTap by rememberUpdatedState(onDoubleTap)
    val currentOnSingleTap by rememberUpdatedState(onSingleTap)
    val currentOnGestureActiveChanged by rememberUpdatedState(onGestureActiveChanged)

    val safePreviewBitmap = slot.previewBitmap?.takeIf { !it.isRecycled }
    val previewImage = remember(safePreviewBitmap) {
        safePreviewBitmap?.asImageBitmap()
    }

    val safeBlurredBitmap = slot.blurredBackgroundBitmap?.takeIf { !it.isRecycled }
    val blurredImage = remember(safeBlurredBitmap) {
        safeBlurredBitmap?.asImageBitmap()
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .pointerInput(Unit) {
                awaitEachGesture {
                    var zoom = 1f
                    var pan = Offset.Zero
                    var pastTouchSlop = false
                    var gestureActive = false
                    val touchSlop = viewConfiguration.touchSlop

                    try {
                        awaitFirstDown(requireUnconsumed = false)
                        do {
                            val event = awaitPointerEvent()
                            val canceled = event.changes.any { it.isConsumed }
                            if (!canceled) {
                                val pressedCount = event.changes.count { it.pressed }
                                val rawZoom = event.calculateZoom()
                                val validZoom = if (rawZoom.isFinite() && rawZoom > 0f) rawZoom else 1f
                                val rawPan = event.calculatePan()
                                val validPanX = if (rawPan.x.isFinite()) rawPan.x else 0f
                                val validPanY = if (rawPan.y.isFinite()) rawPan.y else 0f

                                if (!pastTouchSlop) {
                                    zoom *= validZoom
                                    pan += Offset(validPanX, validPanY)

                                    val centroidSize = event.calculateCentroidSize(useCurrent = false)
                                    val zoomMotion = abs(1f - zoom) * centroidSize
                                    val panMotion = pan.getDistance()

                                    if (pressedCount >= 2 || zoomMotion > touchSlop || panMotion > touchSlop) {
                                        pastTouchSlop = true
                                    }
                                }

                                if (pastTouchSlop) {
                                    if (!gestureActive) {
                                        gestureActive = true
                                        currentOnGestureActiveChanged(true)
                                    }

                                    if (validZoom != 1f || validPanX != 0f || validPanY != 0f) {
                                        val latestMetrics = currentMetrics
                                        if (
                                            latestMetrics.widthPx > 0 &&
                                            latestMetrics.heightPx > 0 &&
                                            size.width > 0 &&
                                            size.height > 0
                                        ) {
                                            val scaleX = size.width.toFloat() / latestMetrics.widthPx.toFloat()
                                            val scaleY = size.height.toFloat() / latestMetrics.heightPx.toFloat()
                                            if (scaleX > 0f && scaleY > 0f) {
                                                val centroid = if (validZoom != 1f) {
                                                    val prev = event.calculateCentroid(useCurrent = false)
                                                    if (prev.isSpecified) prev else event.calculateCentroid(useCurrent = true)
                                                } else {
                                                    Offset.Unspecified
                                                }
                                                val focalX = if (centroid.isSpecified && centroid.x.isFinite()) {
                                                    centroid.x / scaleX
                                                } else {
                                                    null
                                                }
                                                val focalY = if (centroid.isSpecified && centroid.y.isFinite()) {
                                                    centroid.y / scaleY
                                                } else {
                                                    null
                                                }
                                                currentOnTransformGesture(
                                                    validZoom,
                                                    validPanX / scaleX,
                                                    validPanY / scaleY,
                                                    focalX,
                                                    focalY,
                                                )
                                            }
                                        }
                                    }

                                    event.changes.forEach { change ->
                                        if (change.pressed || change.positionChanged()) {
                                            change.consume()
                                        }
                                    }
                                }
                            }
                        } while (!canceled && event.changes.any { it.pressed })
                    } finally {
                        if (gestureActive) {
                            gestureActive = false
                            currentOnGestureActiveChanged(false)
                        }
                    }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { currentOnSingleTap() },
                    onDoubleTap = { currentOnDoubleTap() },
                )
            },
    ) {
        if (metrics.widthPx <= 0 || metrics.heightPx <= 0 || size.width <= 0f || size.height <= 0f) {
            return@Canvas
        }

        val targetW = metrics.widthPx.toFloat()
        val targetH = metrics.heightPx.toFloat()
        val scaleX = size.width / targetW
        val scaleY = size.height / targetH

        // Layer 1: Background (Solid color or cover-scaled blurred bitmap matching WallpaperRenderer)
        when (val background = slot.background) {
            is BackgroundStyle.Solid -> {
                drawRect(color = Color(background.argbColor), size = size)
            }
            is BackgroundStyle.Blur -> {
                val backdrop = if (slot.uriString != null) Color.Black else EMPTY_CANVAS_BACKGROUND
                drawRect(color = backdrop, size = size)

                if (safeBlurredBitmap != null && !safeBlurredBitmap.isRecycled && blurredImage != null) {
                    val blurW = blurredImage.width
                    val blurH = blurredImage.height
                    if (blurW > 0 && blurH > 0) {
                        val coverScale = max(
                            targetW / blurW.toFloat(),
                            targetH / blurH.toFloat(),
                        )
                        val drawnW = blurW * coverScale
                        val drawnH = blurH * coverScale
                        val left = (targetW - drawnW) / 2f
                        val top = (targetH - drawnH) / 2f
                        drawScaledImage(
                            image = blurredImage,
                            destLeft = left * scaleX,
                            destTop = top * scaleY,
                            destWidth = drawnW * scaleX,
                            destHeight = drawnH * scaleY,
                            filterQuality = FilterQuality.Low,
                        )
                    }
                }
            }
        }

        // Layer 2: Wallpaper foreground image mapped 1:1 with WallpaperGeometry.computeDrawRect
        val sourceSize = slot.sourceSize
        if (sourceSize != null && safePreviewBitmap != null && !safePreviewBitmap.isRecycled && previewImage != null) {
            val drawRect = WallpaperGeometry.computeDrawRect(
                source = sourceSize,
                metrics = metrics,
                safeArea = safeArea,
                mode = slot.mode,
                transform = slot.transform,
            )
            if (drawRect.width > 0f && drawRect.height > 0f) {
                drawScaledImage(
                    image = previewImage,
                    destLeft = drawRect.left * scaleX,
                    destTop = drawRect.top * scaleY,
                    destWidth = drawRect.width * scaleX,
                    destHeight = drawRect.height * scaleY,
                    filterQuality = FilterQuality.Medium,
                )
            }
        }
    }
}

internal fun DrawScope.drawScaledImage(
    image: ImageBitmap,
    destLeft: Float,
    destTop: Float,
    destWidth: Float,
    destHeight: Float,
    filterQuality: FilterQuality,
    alpha: Float = 1f,
) {
    val srcWidth = image.width
    val srcHeight = image.height
    if (srcWidth <= 0 || srcHeight <= 0) return
    if (!destLeft.isFinite() || !destTop.isFinite() || !destWidth.isFinite() || !destHeight.isFinite()) return
    if (destWidth <= 0f || destHeight <= 0f) return

    withTransform({
        translate(left = destLeft, top = destTop)
        scale(
            scaleX = destWidth / srcWidth.toFloat(),
            scaleY = destHeight / srcHeight.toFloat(),
            pivot = Offset.Zero,
        )
    }) {
        drawImage(
            image = image,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(srcWidth, srcHeight),
            dstOffset = IntOffset.Zero,
            dstSize = IntSize(srcWidth, srcHeight),
            alpha = alpha,
            filterQuality = filterQuality,
        )
    }
}
