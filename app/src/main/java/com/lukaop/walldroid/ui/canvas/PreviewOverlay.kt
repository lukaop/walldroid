package com.lukaop.walldroid.ui.canvas

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.lukaop.walldroid.editor.OverlayMode
import com.lukaop.walldroid.geometry.CalibrationConfig
import com.lukaop.walldroid.geometry.DeviceMetrics
import com.lukaop.walldroid.geometry.FramingMode
import com.lukaop.walldroid.geometry.RectBounds
import com.lukaop.walldroid.geometry.ScreenTarget
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val DEFAULT_FALLBACK_OPACITY = 0.45f
private const val MIN_SCREENSHOT_OPACITY = 0f
private const val MAX_SCREENSHOT_OPACITY = 0.8f
private const val SIMULATED_STATUS_TIME = "9:41"
private const val SIMULATED_LOCK_TIME = "09:41"
private const val SIMULATED_LOCK_DATE = "Dom., 6 de dez."

@Composable
fun PreviewOverlay(
    metrics: DeviceMetrics,
    calibration: CalibrationConfig,
    activeTab: ScreenTarget,
    overlayMode: OverlayMode,
    framingMode: FramingMode,
    safeArea: RectBounds,
    screenshotBitmap: Bitmap?,
    screenshotOpacity: Float,
    isGesturing: Boolean,
    isCalibrating: Boolean,
    modifier: Modifier = Modifier,
) {
    if (overlayMode == OverlayMode.HIDDEN) return

    val safeScreenshotBitmap = screenshotBitmap?.takeIf { !it.isRecycled }
    val screenshotImage = remember(safeScreenshotBitmap) {
        safeScreenshotBitmap?.asImageBitmap()
    }
    val textMeasurer = rememberTextMeasurer(cacheSize = 8)

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds(),
    ) {
        if (metrics.widthPx <= 0 || metrics.heightPx <= 0 || size.width <= 0f || size.height <= 0f) {
            return@Canvas
        }

        val targetW = metrics.widthPx.toFloat()
        val targetH = metrics.heightPx.toFloat()
        val scaleX = size.width / targetW
        val scaleY = size.height / targetH
        val safeDensity = if (metrics.density.isFinite()) metrics.density.coerceAtLeast(0.5f) else 1f

        val activeScreenshotImage =
            if (safeScreenshotBitmap != null && !safeScreenshotBitmap.isRecycled) {
                screenshotImage
            } else {
                null
            }

        if (overlayMode == OverlayMode.SCREENSHOT && activeScreenshotImage != null) {
            val clampedAlpha = if (screenshotOpacity.isFinite()) {
                screenshotOpacity.coerceIn(MIN_SCREENSHOT_OPACITY, MAX_SCREENSHOT_OPACITY)
            } else {
                DEFAULT_FALLBACK_OPACITY
            }
            if (clampedAlpha > 0f) {
                drawScaledImage(
                    image = activeScreenshotImage,
                    destLeft = 0f,
                    destTop = 0f,
                    destWidth = size.width,
                    destHeight = size.height,
                    filterQuality = FilterQuality.Medium,
                    alpha = clampedAlpha,
                )
            }

            if (isCalibrating) {
                drawCalibrationGuidesForScreenshot(
                    activeTab = activeTab,
                    targetW = targetW,
                    targetH = targetH,
                    safeDensity = safeDensity,
                    calibration = calibration,
                    scaleX = scaleX,
                    scaleY = scaleY,
                )
            }

            if (isCalibrating || framingMode == FramingMode.FIT_SAFE_AREA) {
                drawSafeAreaOutline(
                    safeArea = safeArea,
                    scaleX = scaleX,
                    scaleY = scaleY,
                    emphasized = isCalibrating,
                )
            }
        } else {
            // OverlayMode.SIMULATED (or fallback when SCREENSHOT mode has no imported screenshot)
            drawStatusBarAndCutouts(
                metrics = metrics,
                safeDensity = safeDensity,
                scaleX = scaleX,
                scaleY = scaleY,
                textMeasurer = textMeasurer,
            )

            when (activeTab) {
                ScreenTarget.HOME -> {
                    drawHomeDock(
                        targetW = targetW,
                        targetH = targetH,
                        safeDensity = safeDensity,
                        calibration = calibration,
                        scaleX = scaleX,
                        scaleY = scaleY,
                        isCalibrating = isCalibrating,
                    )
                }

                ScreenTarget.LOCK -> {
                    drawLockClockAndShortcuts(
                        metrics = metrics,
                        targetH = targetH,
                        safeDensity = safeDensity,
                        calibration = calibration,
                        scaleX = scaleX,
                        scaleY = scaleY,
                        textMeasurer = textMeasurer,
                        isCalibrating = isCalibrating,
                    )
                }
            }

            drawNavigationBarHandle(
                metrics = metrics,
                targetH = targetH,
                safeDensity = safeDensity,
                scaleX = scaleX,
                scaleY = scaleY,
            )

            if (framingMode == FramingMode.FIT_SAFE_AREA || isGesturing || isCalibrating) {
                drawSafeAreaOutline(
                    safeArea = safeArea,
                    scaleX = scaleX,
                    scaleY = scaleY,
                    emphasized = isCalibrating,
                )
            }
        }
    }
}

private fun DrawScope.drawStatusBarAndCutouts(
    metrics: DeviceMetrics,
    safeDensity: Float,
    scaleX: Float,
    scaleY: Float,
    textMeasurer: TextMeasurer,
) {
    val statusBarHeight = metrics.statusBarPx.coerceIn(0, metrics.heightPx).toFloat() * scaleY
    if (statusBarHeight > 0f) {
        drawRect(
            color = Color.Black.copy(alpha = 0.24f),
            topLeft = Offset.Zero,
            size = Size(size.width, statusBarHeight),
        )
        drawLine(
            color = Color.White.copy(alpha = 0.14f),
            start = Offset(0f, statusBarHeight),
            end = Offset(size.width, statusBarHeight),
            strokeWidth = 1.dp.toPx(),
        )

        val marginX = 16f * safeDensity * scaleX
        var leftEdge = marginX
        var rightEdge = size.width - marginX
        for (cutout in metrics.cutoutRects) {
            if (!isValidRect(cutout)) continue
            val cLeft = cutout.left * scaleX
            val cTop = cutout.top * scaleY
            val cRight = cutout.right * scaleX
            if (cTop < statusBarHeight) {
                if (cLeft < size.width * 0.28f && cRight < size.width * 0.45f) {
                    leftEdge = max(leftEdge, cRight + 8f * safeDensity * scaleX)
                } else if (cRight > size.width * 0.72f && cLeft > size.width * 0.55f) {
                    rightEdge = min(rightEdge, cLeft - 8f * safeDensity * scaleX)
                }
            }
        }

        // Left simulated time ("9:41")
        val timeFontPx = (statusBarHeight * 0.46f).coerceIn(8f * safeDensity * scaleY, 15f * safeDensity * scaleY)
        val timeStyle = TextStyle(
            color = Color.White.copy(alpha = 0.86f),
            fontSize = timeFontPx.roundToInt().coerceAtLeast(1).toFloat().toSp(),
            fontWeight = FontWeight.SemiBold,
            shadow = Shadow(
                color = Color.Black.copy(alpha = 0.45f),
                offset = Offset(0f, 1f),
                blurRadius = 3f,
            ),
        )
        val timeLayout = textMeasurer.measure(
            text = SIMULATED_STATUS_TIME,
            style = timeStyle,
            maxLines = 1,
        )
        if (leftEdge + timeLayout.size.width < rightEdge) {
            drawText(
                textLayoutResult = timeLayout,
                topLeft = Offset(
                    x = leftEdge,
                    y = ((statusBarHeight - timeLayout.size.height) / 2f).coerceAtLeast(0f),
                ),
            )
        }

        // Right simulated signal bars + battery glyph
        val glyphHeight = (statusBarHeight * 0.36f).coerceIn(6f * safeDensity * scaleY, 12f * safeDensity * scaleY)
        val centerY = statusBarHeight / 2f
        val glyphColor = Color.White.copy(alpha = 0.84f)
        val strokePx = max(1f, 1.1f * safeDensity * min(scaleX, scaleY))

        val capW = 2f * safeDensity * scaleX
        val capH = glyphHeight * 0.48f
        val batteryW = glyphHeight * 1.9f
        val batteryRight = rightEdge - capW - 1f * safeDensity * scaleX
        val batteryLeft = batteryRight - batteryW
        val batteryTop = centerY - glyphHeight / 2f

        if (batteryLeft > leftEdge + timeLayout.size.width + 12f * safeDensity * scaleX) {
            // Battery outline
            drawRoundRect(
                color = glyphColor,
                topLeft = Offset(batteryLeft, batteryTop),
                size = Size(batteryW, glyphHeight),
                cornerRadius = CornerRadius(glyphHeight * 0.25f, glyphHeight * 0.25f),
                style = Stroke(width = strokePx),
            )
            // Battery fill (~78%)
            val inset = strokePx * 1.35f
            val fillW = ((batteryW - inset * 2f) * 0.78f).coerceAtLeast(0f)
            val fillH = (glyphHeight - inset * 2f).coerceAtLeast(0f)
            if (fillW > 0f && fillH > 0f) {
                drawRoundRect(
                    color = glyphColor,
                    topLeft = Offset(batteryLeft + inset, batteryTop + inset),
                    size = Size(fillW, fillH),
                    cornerRadius = CornerRadius(glyphHeight * 0.12f, glyphHeight * 0.12f),
                )
            }
            // Battery positive terminal cap
            drawRoundRect(
                color = glyphColor,
                topLeft = Offset(batteryRight + 1f * safeDensity * scaleX, centerY - capH / 2f),
                size = Size(capW, capH),
                cornerRadius = CornerRadius(capW / 2f, capW / 2f),
            )

            // 4 ascending cellular signal bars to the left of battery
            val barCount = 4
            val barW = 2.2f * safeDensity * scaleX
            val barGap = 1.8f * safeDensity * scaleX
            val signalWidth = barCount * barW + (barCount - 1) * barGap
            val signalRight = batteryLeft - 7f * safeDensity * scaleX
            val signalLeft = signalRight - signalWidth
            val signalBottom = centerY + glyphHeight / 2f

            if (signalLeft > leftEdge + timeLayout.size.width + 8f * safeDensity * scaleX) {
                for (i in 0 until barCount) {
                    val fraction = 0.34f + 0.22f * i
                    val barH = glyphHeight * fraction
                    val barX = signalLeft + i * (barW + barGap)
                    drawRoundRect(
                        color = glyphColor.copy(alpha = if (i < 3) 0.86f else 0.45f),
                        topLeft = Offset(barX, signalBottom - barH),
                        size = Size(barW, barH),
                        cornerRadius = CornerRadius(barW / 2f, barW / 2f),
                    )
                }
            }
        }
    }

    // Display cutout outlines (punch-hole camera / notch)
    val cutoutStroke = 1.25.dp.toPx()
    for (cutout in metrics.cutoutRects) {
        if (!isValidRect(cutout)) continue
        val left = cutout.left * scaleX
        val top = cutout.top * scaleY
        val width = cutout.width * scaleX
        val height = cutout.height * scaleY
        if (width <= 0f || height <= 0f) continue
        val radius = min(width, height) / 2f
        drawRoundRect(
            color = Color.Black.copy(alpha = 0.36f),
            topLeft = Offset(left, top),
            size = Size(width, height),
            cornerRadius = CornerRadius(radius, radius),
        )
        drawRoundRect(
            color = Color.White.copy(alpha = 0.45f),
            topLeft = Offset(left, top),
            size = Size(width, height),
            cornerRadius = CornerRadius(radius, radius),
            style = Stroke(width = cutoutStroke),
        )
    }
}

private fun DrawScope.drawHomeDock(
    targetW: Float,
    targetH: Float,
    safeDensity: Float,
    calibration: CalibrationConfig,
    scaleX: Float,
    scaleY: Float,
    isCalibrating: Boolean,
) {
    val dockHeightPx = calibration.dockHeightDp.finiteNonNegative() * safeDensity
    val dockBottomMarginPx = calibration.dockBottomMarginDp.finiteNonNegative() * safeDensity
    val dockBottomTarget = (targetH - dockBottomMarginPx).coerceIn(0f, targetH)
    val dockTopTarget = (dockBottomTarget - dockHeightPx).coerceIn(0f, dockBottomTarget)
    val dockH = (dockBottomTarget - dockTopTarget) * scaleY
    if (dockH <= 2f) return

    val horizontalInset = 14f * safeDensity * scaleX
    val dockLeft = horizontalInset.coerceIn(0f, size.width * 0.25f)
    val dockW = (size.width - dockLeft * 2f).coerceAtLeast(0f)
    if (dockW <= 4f) return

    val dockTop = dockTopTarget * scaleY
    val pillRadius = min(28f * safeDensity * min(scaleX, scaleY), dockH / 2f)

    drawRoundRect(
        color = Color(0xFF0E1015).copy(alpha = if (isCalibrating) 0.50f else 0.38f),
        topLeft = Offset(dockLeft, dockTop),
        size = Size(dockW, dockH),
        cornerRadius = CornerRadius(pillRadius, pillRadius),
    )
    drawRoundRect(
        color = Color.White.copy(alpha = if (isCalibrating) 0.52f else 0.24f),
        topLeft = Offset(dockLeft, dockTop),
        size = Size(dockW, dockH),
        cornerRadius = CornerRadius(pillRadius, pillRadius),
        style = Stroke(width = (if (isCalibrating) 1.5.dp else 1.dp).toPx()),
    )

    // 4-5 crisp rounded-square dock icon slots centered inside the calibrated dock pill
    val iconCount = if (targetW / safeDensity < 340f) 4 else 5
    val innerPadX = 14f * safeDensity * scaleX
    val innerPadY = min(12f * safeDensity * scaleY, dockH * 0.2f)
    val usableW = (dockW - innerPadX * 2f).coerceAtLeast(0f)
    val usableH = (dockH - innerPadY * 2f).coerceAtLeast(0f)
    val slotPitch = usableW / iconCount
    val iconSize = min(usableH, slotPitch * 0.72f).coerceAtMost(54f * safeDensity * min(scaleX, scaleY))

    if (iconSize >= 8f) {
        val iconRadius = iconSize * 0.28f
        val iconTop = dockTop + (dockH - iconSize) / 2f
        val iconBorderWidth = 1.dp.toPx()
        for (i in 0 until iconCount) {
            val slotCenterX = dockLeft + innerPadX + slotPitch * (i + 0.5f)
            val iconLeft = slotCenterX - iconSize / 2f
            drawRoundRect(
                color = Color.White.copy(alpha = 0.16f),
                topLeft = Offset(iconLeft, iconTop),
                size = Size(iconSize, iconSize),
                cornerRadius = CornerRadius(iconRadius, iconRadius),
            )
            drawRoundRect(
                color = Color.White.copy(alpha = 0.30f),
                topLeft = Offset(iconLeft, iconTop),
                size = Size(iconSize, iconSize),
                cornerRadius = CornerRadius(iconRadius, iconRadius),
                style = Stroke(width = iconBorderWidth),
            )
        }
    }
}

private fun DrawScope.drawLockClockAndShortcuts(
    metrics: DeviceMetrics,
    targetH: Float,
    safeDensity: Float,
    calibration: CalibrationConfig,
    scaleX: Float,
    scaleY: Float,
    textMeasurer: TextMeasurer,
    isCalibrating: Boolean,
) {
    val clockTopPx = calibration.lockClockTopDp.finiteNonNegative() * safeDensity
    val clockHeightPx = calibration.lockClockHeightDp.finiteNonNegative() * safeDensity
    val clockTopTarget = clockTopPx.coerceIn(0f, targetH)
    val clockBottomTarget = (clockTopPx + clockHeightPx).coerceIn(clockTopTarget, targetH)

    val clockTop = clockTopTarget * scaleY
    val clockBottom = clockBottomTarget * scaleY
    val clockH = clockBottom - clockTop

    if (clockH > 4f) {
        val blockInsetX = 28f * safeDensity * scaleX
        val blockW = (size.width - blockInsetX * 2f).coerceAtLeast(0f)
        if (blockW > 8f) {
            val blockRadius = min(20f * safeDensity * min(scaleX, scaleY), clockH / 2f)
            if (isCalibrating) {
                drawRoundRect(
                    color = Color(0xFF0E1015).copy(alpha = 0.28f),
                    topLeft = Offset(blockInsetX, clockTop),
                    size = Size(blockW, clockH),
                    cornerRadius = CornerRadius(blockRadius, blockRadius),
                )
            }
            drawRoundRect(
                color = Color.White.copy(alpha = if (isCalibrating) 0.48f else 0.14f),
                topLeft = Offset(blockInsetX, clockTop),
                size = Size(blockW, clockH),
                cornerRadius = CornerRadius(blockRadius, blockRadius),
                style = Stroke(width = (if (isCalibrating) 1.4.dp else 0.75.dp).toPx()),
            )
        }

        clipRect(left = 0f, top = clockTop, right = size.width, bottom = clockBottom) {
            val textShadow = Shadow(
                color = Color.Black.copy(alpha = 0.50f),
                offset = Offset(0f, 2f * scaleY),
                blurRadius = 8f * min(scaleX, scaleY),
            )
            val timeFontPx = (clockH * 0.50f).coerceIn(
                14f * safeDensity * scaleY,
                84f * safeDensity * scaleY,
            )
            val dateFontPx = (clockH * 0.14f).coerceIn(
                9f * safeDensity * scaleY,
                18f * safeDensity * scaleY,
            )

            val timeStyle = TextStyle(
                color = Color.White.copy(alpha = 0.90f),
                fontSize = timeFontPx.roundToInt().coerceAtLeast(1).toFloat().toSp(),
                fontWeight = FontWeight.Light,
                shadow = textShadow,
            )
            val dateStyle = TextStyle(
                color = Color.White.copy(alpha = 0.80f),
                fontSize = dateFontPx.roundToInt().coerceAtLeast(1).toFloat().toSp(),
                fontWeight = FontWeight.Normal,
                shadow = textShadow,
            )

            val timeLayout = textMeasurer.measure(
                text = SIMULATED_LOCK_TIME,
                style = timeStyle,
                maxLines = 1,
            )
            val dateLayout = textMeasurer.measure(
                text = SIMULATED_LOCK_DATE,
                style = dateStyle,
                maxLines = 1,
            )

            val gap = clockH * 0.04f
            val showDate = timeLayout.size.height + gap + dateLayout.size.height <= clockH * 0.96f
            val totalTextHeight = if (showDate) {
                timeLayout.size.height + gap + dateLayout.size.height
            } else {
                timeLayout.size.height.toFloat()
            }
            val startY = clockTop + (clockH - totalTextHeight) / 2f

            drawText(
                textLayoutResult = timeLayout,
                topLeft = Offset(
                    x = (size.width - timeLayout.size.width) / 2f,
                    y = startY,
                ),
            )
            if (showDate) {
                drawText(
                    textLayoutResult = dateLayout,
                    topLeft = Offset(
                        x = (size.width - dateLayout.size.width) / 2f,
                        y = startY + timeLayout.size.height + gap,
                    ),
                )
            }
        }
    }

    // Two subtle circular lockscreen shortcut indicators positioned above navBarPx
    val navBarTarget = metrics.navBarPx.coerceIn(0, metrics.heightPx).toFloat()
    val lockBottomInsetTarget = calibration.lockBottomInsetDp.finiteNonNegative() * safeDensity
    val shortcutBottomLimit = (targetH - navBarTarget).coerceIn(0f, targetH)
    val shortcutBandTop = (targetH - lockBottomInsetTarget).coerceIn(0f, shortcutBottomLimit)
    val bandHeightTarget = shortcutBottomLimit - shortcutBandTop

    val minScale = min(scaleX, scaleY)
    val maxDiameter = 44f * safeDensity * minScale
    val minDiameter = 22f * safeDensity * minScale
    val rawDiameter = if (bandHeightTarget > 0f) {
        min(maxDiameter, max(minDiameter, bandHeightTarget * scaleY * 0.65f))
    } else {
        36f * safeDensity * minScale
    }
    val diameter = min(rawDiameter, min(size.width * 0.35f, size.height))
    val radius = diameter / 2f
    if (radius <= 2f) return

    val marginX = 28f * safeDensity * scaleX
    val maxCenterY = (size.height - radius).coerceAtLeast(radius)
    val centerY = if (bandHeightTarget * scaleY >= diameter) {
        ((shortcutBandTop + bandHeightTarget / 2f) * scaleY).coerceIn(radius, maxCenterY)
    } else {
        (shortcutBottomLimit * scaleY - radius - 10f * safeDensity * scaleY).coerceIn(radius, maxCenterY)
    }

    val leftCenterX = (marginX + radius).coerceAtMost(size.width * 0.35f)
    val rightCenterX = (size.width - marginX - radius).coerceAtLeast(size.width * 0.65f)
    val circleFill = Color(0xFF0E1015).copy(alpha = 0.42f)
    val circleBorder = Color.White.copy(alpha = if (isCalibrating) 0.50f else 0.32f)
    val glyphColor = Color.White.copy(alpha = 0.72f)
    val strokeW = 1.2.dp.toPx()

    // Left shortcut circle (minimal torch/utility icon)
    drawCircle(color = circleFill, radius = radius, center = Offset(leftCenterX, centerY))
    drawCircle(color = circleBorder, radius = radius, center = Offset(leftCenterX, centerY), style = Stroke(strokeW))
    val torchW = radius * 0.36f
    val torchH = radius * 0.82f
    drawRoundRect(
        color = glyphColor,
        topLeft = Offset(leftCenterX - torchW / 2f, centerY - torchH / 2f + radius * 0.08f),
        size = Size(torchW, torchH * 0.78f),
        cornerRadius = CornerRadius(torchW * 0.35f, torchW * 0.35f),
        style = Stroke(width = strokeW),
    )
    drawLine(
        color = glyphColor,
        start = Offset(leftCenterX - torchW * 0.68f, centerY - torchH / 2f),
        end = Offset(leftCenterX + torchW * 0.68f, centerY - torchH / 2f),
        strokeWidth = strokeW,
    )

    // Right shortcut circle (minimal camera icon)
    drawCircle(color = circleFill, radius = radius, center = Offset(rightCenterX, centerY))
    drawCircle(color = circleBorder, radius = radius, center = Offset(rightCenterX, centerY), style = Stroke(strokeW))
    val camW = radius * 0.86f
    val camH = radius * 0.62f
    drawRoundRect(
        color = glyphColor,
        topLeft = Offset(rightCenterX - camW / 2f, centerY - camH / 2f + radius * 0.04f),
        size = Size(camW, camH),
        cornerRadius = CornerRadius(camH * 0.24f, camH * 0.24f),
        style = Stroke(width = strokeW),
    )
    drawCircle(
        color = glyphColor,
        radius = camH * 0.26f,
        center = Offset(rightCenterX, centerY + radius * 0.04f),
        style = Stroke(width = strokeW),
    )
}

private fun DrawScope.drawCalibrationGuidesForScreenshot(
    activeTab: ScreenTarget,
    targetW: Float,
    targetH: Float,
    safeDensity: Float,
    calibration: CalibrationConfig,
    scaleX: Float,
    scaleY: Float,
) {
    val guideColor = Color(0xFF9CC2FF).copy(alpha = 0.78f)
    val guideStroke = Stroke(
        width = 1.4.dp.toPx(),
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())),
    )

    when (activeTab) {
        ScreenTarget.HOME -> {
            val dockHeightPx = calibration.dockHeightDp.finiteNonNegative() * safeDensity
            val dockBottomMarginPx = calibration.dockBottomMarginDp.finiteNonNegative() * safeDensity
            val dockBottom = (targetH - dockBottomMarginPx).coerceIn(0f, targetH) * scaleY
            val dockTop = (targetH - dockBottomMarginPx - dockHeightPx).coerceIn(0f, targetH) * scaleY
            val dockH = dockBottom - dockTop
            if (dockH > 2f) {
                val inset = 12f * safeDensity * scaleX
                val width = (targetW * scaleX - inset * 2f).coerceAtLeast(0f)
                val radius = min(24f * safeDensity * min(scaleX, scaleY), dockH / 2f)
                drawRoundRect(
                    color = guideColor,
                    topLeft = Offset(inset, dockTop),
                    size = Size(width, dockH),
                    cornerRadius = CornerRadius(radius, radius),
                    style = guideStroke,
                )
            }
        }

        ScreenTarget.LOCK -> {
            val clockTopDp = calibration.lockClockTopDp.finiteNonNegative()
            val clockHeightDp = calibration.lockClockHeightDp.finiteNonNegative()
            val clockTop = (clockTopDp * safeDensity).coerceIn(0f, targetH) * scaleY
            val clockBottom = ((clockTopDp + clockHeightDp) * safeDensity).coerceIn(0f, targetH) * scaleY
            val clockH = clockBottom - clockTop
            if (clockH > 2f) {
                val inset = 24f * safeDensity * scaleX
                val width = (targetW * scaleX - inset * 2f).coerceAtLeast(0f)
                val radius = min(18f * safeDensity * min(scaleX, scaleY), clockH / 2f)
                drawRoundRect(
                    color = guideColor,
                    topLeft = Offset(inset, clockTop),
                    size = Size(width, clockH),
                    cornerRadius = CornerRadius(radius, radius),
                    style = guideStroke,
                )
            }
        }
    }
}

private fun DrawScope.drawNavigationBarHandle(
    metrics: DeviceMetrics,
    targetH: Float,
    safeDensity: Float,
    scaleX: Float,
    scaleY: Float,
) {
    val navBarTarget = metrics.navBarPx.coerceIn(0, metrics.heightPx).toFloat()
    val navBarHeight = navBarTarget * scaleY
    if (navBarHeight <= 0f) return

    val navTop = (targetH - navBarTarget) * scaleY
    drawRect(
        color = Color.Black.copy(alpha = 0.14f),
        topLeft = Offset(0f, navTop),
        size = Size(size.width, navBarHeight),
    )

    val handleW = min(size.width * 0.32f, 108f * safeDensity * scaleX)
    val handleH = min(navBarHeight * 0.28f, 4f * safeDensity * scaleY).coerceAtLeast(2f)
    val handleLeft = (size.width - handleW) / 2f
    val handleTop = (navTop + (navBarHeight - handleH) / 2f).coerceIn(0f, (size.height - handleH).coerceAtLeast(0f))

    drawRoundRect(
        color = Color.White.copy(alpha = 0.42f),
        topLeft = Offset(handleLeft, handleTop),
        size = Size(handleW, handleH),
        cornerRadius = CornerRadius(handleH / 2f, handleH / 2f),
    )
}

private fun DrawScope.drawSafeAreaOutline(
    safeArea: RectBounds,
    scaleX: Float,
    scaleY: Float,
    emphasized: Boolean,
) {
    if (!isValidRect(safeArea)) return

    val strokeWidth = (if (emphasized) 1.8.dp else 1.3.dp).toPx()
    val backingStrokeWidth = strokeWidth + 1.dp.toPx()
    val halfStroke = backingStrokeWidth / 2f
    if (size.width <= backingStrokeWidth || size.height <= backingStrokeWidth) return

    val left = (safeArea.left * scaleX + halfStroke).coerceIn(halfStroke, size.width - halfStroke)
    val top = (safeArea.top * scaleY + halfStroke).coerceIn(halfStroke, size.height - halfStroke)
    val right = (safeArea.right * scaleX - halfStroke).coerceIn(left, size.width - halfStroke)
    val bottom = (safeArea.bottom * scaleY - halfStroke).coerceIn(top, size.height - halfStroke)
    val width = right - left
    val height = bottom - top
    if (width <= 1f || height <= 1f) return

    val dashEffect = PathEffect.dashPathEffect(
        intervals = floatArrayOf(10.dp.toPx(), 7.dp.toPx()),
        phase = 0f,
    )

    // Subtle dark backing stroke keeps the dashed outline legible over bright wallpapers
    drawRect(
        color = Color.Black.copy(alpha = if (emphasized) 0.42f else 0.28f),
        topLeft = Offset(left, top),
        size = Size(width, height),
        style = Stroke(width = backingStrokeWidth, pathEffect = dashEffect),
    )
    drawRect(
        color = Color.White.copy(alpha = if (emphasized) 0.88f else 0.62f),
        topLeft = Offset(left, top),
        size = Size(width, height),
        style = Stroke(width = strokeWidth, pathEffect = dashEffect),
    )
}

private fun Float.finiteNonNegative(): Float =
    if (isFinite()) coerceAtLeast(0f) else 0f

private fun isValidRect(rect: RectBounds): Boolean =
    rect.left.isFinite() &&
        rect.top.isFinite() &&
        rect.right.isFinite() &&
        rect.bottom.isFinite() &&
        rect.width > 0f &&
        rect.height > 0f
