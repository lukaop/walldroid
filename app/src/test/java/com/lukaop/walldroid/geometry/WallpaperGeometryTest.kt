package com.lukaop.walldroid.geometry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperGeometryTest {
    private val metrics = DeviceMetrics(
        widthPx = 1080,
        heightPx = 2400,
        densityDpi = 420,
        density = 2.625f,
        statusBarPx = 96,
        navBarPx = 63,
    )
    private val defaults = CalibrationConfig.defaultsFor(metrics)

    @Test
    fun defaultsMatchSpecValuesInDp() {
        assertEquals(96f, defaults.dockHeightDp, 0.01f)
        assertEquals(24f + 16f, defaults.dockBottomMarginDp, 0.1f)
        assertEquals((96f / 2.625f) + 56f, defaults.lockClockTopDp, 0.1f)
        assertEquals(120f, defaults.lockClockHeightDp, 0.01f)
        assertEquals(24f + 72f, defaults.lockBottomInsetDp, 0.1f)
    }

    @Test
    fun computeSafeAreaUsesStatusAndDockForHomeAndClockAndShortcutsForLock() {
        val homeSafe = WallpaperGeometry.computeSafeArea(metrics, defaults, ScreenTarget.HOME)
        assertEquals(0f, homeSafe.left, 0.01f)
        assertEquals(96f, homeSafe.top, 0.01f)
        assertEquals(1080f, homeSafe.right, 0.01f)
        assertEquals(2400f - (defaults.dockBottomMarginDp + defaults.dockHeightDp) * metrics.density, homeSafe.bottom, 0.5f)

        val lockSafe = WallpaperGeometry.computeSafeArea(metrics, defaults, ScreenTarget.LOCK)
        assertEquals((defaults.lockClockTopDp + defaults.lockClockHeightDp) * metrics.density, lockSafe.top, 0.5f)
        assertEquals(2400f - defaults.lockBottomInsetDp * metrics.density, lockSafe.bottom, 0.5f)
    }

    @Test
    fun computeSafeAreaClampsInvertedOrExtremeCalibrationToAtLeast20PercentHeight() {
        val extreme = CalibrationConfig(
            dockHeightDp = 600f,
            dockBottomMarginDp = 600f,
            lockClockTopDp = 700f,
            lockClockHeightDp = 400f,
            lockBottomInsetDp = 500f,
        )
        for (target in ScreenTarget.entries) {
            val rect = WallpaperGeometry.computeSafeArea(metrics, extreme, target)
            assertTrue("Safe area height must be >= 20% screen height", rect.height >= metrics.heightPx * 0.2f - 0.5f)
            assertTrue("top must stay within screen", rect.top >= 0f && rect.bottom <= metrics.heightPx.toFloat())
        }
    }

    @Test
    fun fillScreenCoversFullCanvasAndClampsPanToImageEdges() {
        val src = SizeF(4000f, 3000f)
        val safe = WallpaperGeometry.computeSafeArea(metrics, defaults, ScreenTarget.HOME)
        val baseRect = WallpaperGeometry.computeDrawRect(src, metrics, safe, FramingMode.FILL_SCREEN, TransformState())
        assertEquals(2400f, baseRect.height, 0.5f)
        assertEquals(3200f, baseRect.width, 0.5f)
        assertEquals(-1060f, baseRect.left, 0.5f)

        val clamped = WallpaperGeometry.applyGesture(
            current = TransformState(scale = 1f, offsetX = 0f, offsetY = 0f),
            zoomDelta = 0.5f, // below 1f must clamp to 1f
            panDeltaX = 5000f,
            panDeltaY = -5000f,
            source = src,
            metrics = metrics,
            safeArea = safe,
            mode = FramingMode.FILL_SCREEN,
        )
        assertEquals(1f, clamped.scale, 0.001f)
        val drawRect = WallpaperGeometry.computeDrawRect(src, metrics, safe, FramingMode.FILL_SCREEN, clamped)
        assertTrue(drawRect.left <= 0.01f && drawRect.right >= 1079.99f)
        assertTrue(drawRect.top <= 0.01f && drawRect.bottom >= 2399.99f)
    }

    @Test
    fun fitSafeAreaCentersLandscapeImageInsideSafeRect() {
        val src = SizeF(2000f, 1000f)
        val safe = WallpaperGeometry.computeSafeArea(metrics, defaults, ScreenTarget.HOME)
        val drawRect = WallpaperGeometry.computeDrawRect(src, metrics, safe, FramingMode.FIT_SAFE_AREA, TransformState())
        assertEquals(1080f, drawRect.width, 0.5f)
        assertEquals(540f, drawRect.height, 0.5f)
        assertEquals(safe.centerY, drawRect.centerY, 0.5f)
        assertTrue(drawRect.top >= safe.top && drawRect.bottom <= safe.bottom)
    }

    @Test
    fun extremePanoramaTinyAndZeroSourceDimensionsNeverProduceNaN() {
        val safe = WallpaperGeometry.computeSafeArea(metrics, defaults, ScreenTarget.HOME)
        for (src in listOf(SizeF(6000f, 800f), SizeF(64f, 64f), SizeF(0f, 0f))) {
            for (mode in FramingMode.entries) {
                val rect = WallpaperGeometry.computeDrawRect(src, metrics, safe, mode, TransformState(scale = 2f, offsetX = 9999f, offsetY = -9999f))
                assertTrue(rect.left.isFinite() && rect.top.isFinite() && rect.right.isFinite() && rect.bottom.isFinite())
            }
        }
    }

    @Test
    fun fitScreenCentersImageAndClampsScaleWithinHalfToFive() {
        val src = SizeF(2000f, 1000f)
        val safe = WallpaperGeometry.computeSafeArea(metrics, defaults, ScreenTarget.HOME)
        val baseRect = WallpaperGeometry.computeDrawRect(src, metrics, safe, FramingMode.FIT_SCREEN, TransformState())
        assertEquals(1080f, baseRect.width, 0.5f)
        assertEquals(540f, baseRect.height, 0.5f)
        assertEquals(1200f, baseRect.centerY, 0.5f)

        val tooSmall = WallpaperGeometry.clampTransform(TransformState(scale = 0.1f), src, metrics, safe, FramingMode.FIT_SCREEN)
        assertEquals(0.5f, tooSmall.scale, 0.001f)

        val tooLarge = WallpaperGeometry.clampTransform(TransformState(scale = 9f), src, metrics, safe, FramingMode.FIT_SCREEN)
        assertEquals(5f, tooLarge.scale, 0.001f)
    }

    @Test
    fun fitModesPreventLosingImageOffScreenWhenPannedToExtremes() {
        val src = SizeF(2000f, 1000f)
        val safe = WallpaperGeometry.computeSafeArea(metrics, defaults, ScreenTarget.HOME)
        for (mode in listOf(FramingMode.FIT_SCREEN, FramingMode.FIT_SAFE_AREA)) {
            val panned = WallpaperGeometry.applyGesture(
                current = TransformState(scale = 1f),
                zoomDelta = 1f,
                panDeltaX = 10_000f,
                panDeltaY = -10_000f,
                source = src,
                metrics = metrics,
                safeArea = safe,
                mode = mode,
            )
            val rect = WallpaperGeometry.computeDrawRect(src, metrics, safe, mode, panned)
            val overlapX = minOf(rect.right, metrics.widthPx.toFloat()) - maxOf(rect.left, 0f)
            val overlapY = minOf(rect.bottom, metrics.heightPx.toFloat()) - maxOf(rect.top, 0f)
            assertTrue("Expected >= 25% horizontal overlap in $mode, got $overlapX", overlapX >= rect.width * 0.25f - 0.5f)
            assertTrue("Expected >= 25% vertical overlap in $mode, got $overlapY", overlapY >= rect.height * 0.25f - 0.5f)
        }
    }

    @Test
    fun pinchZoomAtOffCenterFocalPointKeepsImagePointFixedWhenCenteredAndPanned() {
        val src = SizeF(2000f, 1500f)
        val safe = WallpaperGeometry.computeSafeArea(metrics, defaults, ScreenTarget.HOME)

        for (mode in FramingMode.entries) {
            // 1) Already zoomed and panned, pinching at an off-center point with zero pan
            val pannedStart = TransformState(scale = 2.0f, offsetX = 120f, offsetY = -180f)
            val focalX = 240f
            val focalY = 620f
            val rectBeforePanned = WallpaperGeometry.computeDrawRect(src, metrics, safe, mode, pannedStart)
            val uBeforePanned = (focalX - rectBeforePanned.left) / rectBeforePanned.width
            val vBeforePanned = (focalY - rectBeforePanned.top) / rectBeforePanned.height

            val zoomedFromPanned = WallpaperGeometry.applyGesture(
                current = pannedStart,
                zoomDelta = 1.5f,
                panDeltaX = 0f,
                panDeltaY = 0f,
                source = src,
                metrics = metrics,
                safeArea = safe,
                mode = mode,
                focalX = focalX,
                focalY = focalY,
            )
            val rectAfterPanned = WallpaperGeometry.computeDrawRect(src, metrics, safe, mode, zoomedFromPanned)
            val uAfterPanned = (focalX - rectAfterPanned.left) / rectAfterPanned.width
            val vAfterPanned = (focalY - rectAfterPanned.top) / rectAfterPanned.height

            assertEquals(3.0f, zoomedFromPanned.scale, 0.001f)
            assertEquals("Horizontal image anchor drifted in $mode (panned)", uBeforePanned, uAfterPanned, 0.001f)
            assertEquals("Vertical image anchor drifted in $mode (panned)", vBeforePanned, vAfterPanned, 0.001f)

            // 2) Starting centered, pinching off-center with simultaneous pan
            val centeredStart = TransformState(scale = 1.0f, offsetX = 0f, offsetY = 0f)
            val pinchX = 820f
            val pinchY = 1750f
            val panX = 35f
            val panY = -50f
            val rectBeforeCentered = WallpaperGeometry.computeDrawRect(src, metrics, safe, mode, centeredStart)
            val uBeforeCentered = (pinchX - rectBeforeCentered.left) / rectBeforeCentered.width
            val vBeforeCentered = (pinchY - rectBeforeCentered.top) / rectBeforeCentered.height

            val zoomedFromCentered = WallpaperGeometry.applyGesture(
                current = centeredStart,
                zoomDelta = 2.0f,
                panDeltaX = panX,
                panDeltaY = panY,
                source = src,
                metrics = metrics,
                safeArea = safe,
                mode = mode,
                focalX = pinchX,
                focalY = pinchY,
            )
            val rectAfterCentered = WallpaperGeometry.computeDrawRect(src, metrics, safe, mode, zoomedFromCentered)
            val uAfterCentered = (pinchX + panX - rectAfterCentered.left) / rectAfterCentered.width
            val vAfterCentered = (pinchY + panY - rectAfterCentered.top) / rectAfterCentered.height

            assertEquals(2.0f, zoomedFromCentered.scale, 0.001f)
            assertEquals("Horizontal image anchor drifted in $mode (centered)", uBeforeCentered, uAfterCentered, 0.001f)
            assertEquals("Vertical image anchor drifted in $mode (centered)", vBeforeCentered, vAfterCentered, 0.001f)
        }
    }

    @Test
    fun pinchZoomHittingMaxAndMinScaleClampsDoesNotDriftOffset() {
        val src = SizeF(4000f, 3000f)
        val safe = WallpaperGeometry.computeSafeArea(metrics, defaults, ScreenTarget.HOME)

        // Already at max scale 5f: further zoom-in off-center must not shift offsets
        val atMax = TransformState(scale = 5.0f, offsetX = 250f, offsetY = -300f)
        val afterMaxPinch = WallpaperGeometry.applyGesture(
            current = atMax,
            zoomDelta = 1.8f,
            panDeltaX = 0f,
            panDeltaY = 0f,
            source = src,
            metrics = metrics,
            safeArea = safe,
            mode = FramingMode.FILL_SCREEN,
            focalX = 150f,
            focalY = 400f,
        )
        assertEquals(5.0f, afterMaxPinch.scale, 0.001f)
        assertEquals(250f, afterMaxPinch.offsetX, 0.001f)
        assertEquals(-300f, afterMaxPinch.offsetY, 0.001f)

        // Crossing into max scale 5f (4f * 2f -> clamped 5f): effectiveZoom = 1.25f preserves focal point
        val nearMax = TransformState(scale = 4.0f, offsetX = 100f, offsetY = -120f)
        val focalX = 260f
        val focalY = 700f
        val rectBefore = WallpaperGeometry.computeDrawRect(src, metrics, safe, FramingMode.FILL_SCREEN, nearMax)
        val uBefore = (focalX - rectBefore.left) / rectBefore.width
        val vBefore = (focalY - rectBefore.top) / rectBefore.height

        val clampedToMax = WallpaperGeometry.applyGesture(
            current = nearMax,
            zoomDelta = 2.0f,
            panDeltaX = 0f,
            panDeltaY = 0f,
            source = src,
            metrics = metrics,
            safeArea = safe,
            mode = FramingMode.FILL_SCREEN,
            focalX = focalX,
            focalY = focalY,
        )
        val rectAfter = WallpaperGeometry.computeDrawRect(src, metrics, safe, FramingMode.FILL_SCREEN, clampedToMax)
        val uAfter = (focalX - rectAfter.left) / rectAfter.width
        val vAfter = (focalY - rectAfter.top) / rectAfter.height

        assertEquals(5.0f, clampedToMax.scale, 0.001f)
        assertEquals(uBefore, uAfter, 0.001f)
        assertEquals(vBefore, vAfter, 0.001f)

        // Already at min scale 1f in FILL_SCREEN: zooming out off-center must not shift offsets
        val atMin = TransformState(scale = 1.0f, offsetX = 200f, offsetY = 0f)
        val afterMinPinch = WallpaperGeometry.applyGesture(
            current = atMin,
            zoomDelta = 0.6f,
            panDeltaX = 0f,
            panDeltaY = 0f,
            source = src,
            metrics = metrics,
            safeArea = safe,
            mode = FramingMode.FILL_SCREEN,
            focalX = 100f,
            focalY = 300f,
        )
        assertEquals(1.0f, afterMinPinch.scale, 0.001f)
        assertEquals(200f, afterMinPinch.offsetX, 0.001f)
        assertEquals(0f, afterMinPinch.offsetY, 0.001f)
    }
}
