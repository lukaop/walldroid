package com.lukaop.walldroid.editor

import android.graphics.Bitmap
import com.lukaop.walldroid.data.CalibrationStorage
import com.lukaop.walldroid.data.PersistedCalibration
import com.lukaop.walldroid.geometry.CalibrationConfig
import com.lukaop.walldroid.geometry.DeviceMetrics
import com.lukaop.walldroid.geometry.FramingMode
import com.lukaop.walldroid.geometry.ScreenTarget
import com.lukaop.walldroid.geometry.TransformState
import com.lukaop.walldroid.geometry.WallpaperGeometry
import com.lukaop.walldroid.imaging.ApplyScope
import com.lukaop.walldroid.imaging.BackgroundStyle
import com.lukaop.walldroid.imaging.DecodedPreview
import com.lukaop.walldroid.imaging.ImageCodec
import com.lukaop.walldroid.imaging.RenderRequest
import com.lukaop.walldroid.imaging.WallpaperOutput
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EditorViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val testMetrics = DeviceMetrics(
        widthPx = 1080,
        heightPx = 2400,
        densityDpi = 420,
        density = 2.625f,
        statusBarPx = 96,
        navBarPx = 63,
    )

    private lateinit var storage: FakeCalibrationStorage
    private lateinit var codec: FakeImageCodec
    private lateinit var output: FakeWallpaperOutput
    private lateinit var viewModel: EditorViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        storage = FakeCalibrationStorage()
        codec = FakeImageCodec()
        output = FakeWallpaperOutput()
        viewModel = EditorViewModel(
            calibrationStorage = storage,
            imageCodec = codec,
            wallpaperOutput = output,
            ioDispatcher = testDispatcher,
        )
        viewModel.updateDeviceMetrics(testMetrics)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun linkedFitSafeAreaAlwaysUsesHomeSafeAreaForLockPreviewAndApply() = runTest(testDispatcher) {
        val homeSafeArea = WallpaperGeometry.computeSafeArea(
            testMetrics,
            viewModel.uiState.value.calibration.config,
            ScreenTarget.HOME,
        )
        val lockSafeArea = WallpaperGeometry.computeSafeArea(
            testMetrics,
            viewModel.uiState.value.calibration.config,
            ScreenTarget.LOCK,
        )
        assertNotEquals(homeSafeArea, lockSafeArea)

        viewModel.loadImage("uri://shared")
        advanceUntilIdle()
        viewModel.setFramingMode(FramingMode.FIT_SAFE_AREA)
        viewModel.selectTab(ScreenTarget.LOCK)

        val state = viewModel.uiState.value
        assertTrue(state.isLinked)
        assertEquals(ScreenTarget.LOCK, state.activeTab)
        assertEquals(homeSafeArea, state.effectiveSafeArea)
        assertTrue(state.showLinkedLockHint)

        viewModel.applyWallpaper(ApplyScope.LOCK)
        advanceUntilIdle()
        viewModel.applyWallpaper(ApplyScope.BOTH)
        advanceUntilIdle()

        assertEquals(2, output.appliedRequests.size)
        assertEquals(ApplyScope.LOCK, output.appliedRequests[0].second)
        assertEquals(homeSafeArea, output.appliedRequests[0].first.safeArea)
        assertEquals(ApplyScope.BOTH, output.appliedRequests[1].second)
        assertEquals(homeSafeArea, output.appliedRequests[1].first.safeArea)
    }

    @Test
    fun unlinkInFitSafeAreaRefitsLockToLockSafeAreaWhileKeepingHome() = runTest(testDispatcher) {
        viewModel.loadImage("uri://landscape")
        advanceUntilIdle()
        viewModel.setFramingMode(FramingMode.FIT_SAFE_AREA)
        viewModel.onGestureTransform(zoomDelta = 1.6f, panDeltaX = 45f, panDeltaY = -30f)

        val homeTransformBeforeUnlink = viewModel.uiState.value.homeSlot.transform
        assertNotEquals(TransformState(), homeTransformBeforeUnlink)

        viewModel.toggleLinked()

        val afterUnlink = viewModel.uiState.value
        assertFalse(afterUnlink.isLinked)
        assertEquals(homeTransformBeforeUnlink, afterUnlink.homeSlot.transform)
        assertEquals(TransformState(1f, 0f, 0f), afterUnlink.lockSlot.transform)
        assertEquals("uri://landscape", afterUnlink.lockSlot.uriString)
        assertEquals(FramingMode.FIT_SAFE_AREA, afterUnlink.lockSlot.mode)

        viewModel.selectTab(ScreenTarget.LOCK)
        val lockSafeArea = WallpaperGeometry.computeSafeArea(
            testMetrics,
            viewModel.uiState.value.calibration.config,
            ScreenTarget.LOCK,
        )
        assertEquals(lockSafeArea, viewModel.uiState.value.effectiveSafeArea)
        assertEquals(TransformState(1f, 0f, 0f), viewModel.uiState.value.displayedSlot.transform)
        assertFalse(viewModel.uiState.value.showLinkedLockHint)
    }

    @Test
    fun unlinkInFillScreenPreservesVisualCropAndRelinkCopiesActiveTab() = runTest(testDispatcher) {
        viewModel.loadImage("uri://home-fill")
        advanceUntilIdle()
        viewModel.onGestureTransform(zoomDelta = 2.0f, panDeltaX = 80f, panDeltaY = -60f)

        val expectedTransform = viewModel.uiState.value.homeSlot.transform
        assertNotEquals(TransformState(), expectedTransform)

        viewModel.toggleLinked()
        assertFalse(viewModel.uiState.value.isLinked)
        assertEquals(expectedTransform, viewModel.uiState.value.lockSlot.transform)

        viewModel.selectTab(ScreenTarget.LOCK)
        viewModel.loadImage("uri://lock-second")
        advanceUntilIdle()
        viewModel.onGestureTransform(zoomDelta = 1.5f, panDeltaX = -40f, panDeltaY = 25f)
        val lockTransform = viewModel.uiState.value.lockSlot.transform

        viewModel.toggleLinked()

        val relinked = viewModel.uiState.value
        assertTrue(relinked.isLinked)
        assertEquals("uri://lock-second", relinked.homeSlot.uriString)
        assertEquals(lockTransform, relinked.homeSlot.transform)
        assertEquals("uri://lock-second", relinked.displayedSlot.uriString)
    }

    @Test
    fun externalImageInIndependentModeReplacesOnlyActiveTab() = runTest(testDispatcher) {
        viewModel.loadImage("uri://home")
        advanceUntilIdle()

        viewModel.toggleLinked()
        viewModel.selectTab(ScreenTarget.LOCK)
        viewModel.loadImage("uri://lock")
        advanceUntilIdle()

        assertEquals("uri://home", viewModel.uiState.value.homeSlot.uriString)
        assertEquals("uri://lock", viewModel.uiState.value.lockSlot.uriString)

        viewModel.handleExternalEntry(
            ExternalEntry.LoadImage(uriString = "uri://new", fromAttachData = true),
        )
        advanceUntilIdle()

        val afterExternal = viewModel.uiState.value
        assertEquals("uri://home", afterExternal.homeSlot.uriString)
        assertEquals("uri://new", afterExternal.lockSlot.uriString)
        assertTrue(afterExternal.launchedFromAttachData)
        assertFalse(afterExternal.attachResultReady)

        viewModel.applyWallpaper(ApplyScope.LOCK)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.attachResultReady)
        viewModel.consumeAttachResult()
        assertFalse(viewModel.uiState.value.attachResultReady)
    }

    @Test
    fun revokedUriSecurityExceptionPreservesExistingStateAndSetsErrorMessage() = runTest(testDispatcher) {
        viewModel.loadImage("uri://valid")
        advanceUntilIdle()
        viewModel.onGestureTransform(zoomDelta = 1.8f, panDeltaX = 30f, panDeltaY = 20f)
        val priorSlot = viewModel.uiState.value.homeSlot

        codec.previewResults["uri://revoked"] = Result.failure(SecurityException("Permission revoked"))
        viewModel.loadImage("uri://revoked")
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals("uri://valid", state.homeSlot.uriString)
        assertEquals(priorSlot.transform, state.homeSlot.transform)
        assertEquals(UiMessage.IMAGE_LOAD_ERROR, state.snackbarMessage)
        assertFalse(state.isBusy)

        viewModel.consumeSnackbar()
        assertNull(viewModel.uiState.value.snackbarMessage)
    }

    @Test
    fun calibrationUpdatesAndResetPersistThroughStorage() = runTest(testDispatcher) {
        viewModel.importOverlayScreenshot(ScreenTarget.HOME, "uri://home-shot")
        advanceUntilIdle()
        assertEquals("/fake/overlay_home_1.jpg", storage.saved?.homeScreenshotPath)

        viewModel.updateCalibration { it.copy(dockHeightDp = 120f) }

        assertEquals(120f, viewModel.uiState.value.calibration.config.dockHeightDp, 0.001f)
        assertEquals(120f, storage.saved?.config?.dockHeightDp ?: -1f, 0.001f)

        viewModel.resetCalibration()
        advanceUntilIdle()

        val expectedDefaults = CalibrationConfig.defaultsFor(testMetrics)
        assertEquals(expectedDefaults, viewModel.uiState.value.calibration.config)
        assertNull(viewModel.uiState.value.calibration.homeScreenshotPath)
        assertNull(viewModel.uiState.value.calibration.lockScreenshotPath)
        assertEquals(1, storage.resetCalls)
        assertTrue(codec.deletedOverlayPaths.contains("/fake/overlay_home_1.jpg"))
    }

    @Test
    fun applyBothInIndependentModeRequiresBothImagesAndUsesApplySeparate() = runTest(testDispatcher) {
        viewModel.toggleLinked()
        viewModel.loadImage("uri://home-only")
        advanceUntilIdle()

        viewModel.applyWallpaper(ApplyScope.BOTH)
        advanceUntilIdle()

        assertEquals(UiMessage.MISSING_IMAGE_FOR_OTHER_SCREEN, viewModel.uiState.value.snackbarMessage)
        assertTrue(output.appliedSeparateCalls.isEmpty())

        viewModel.selectTab(ScreenTarget.LOCK)
        viewModel.loadImage("uri://lock-also")
        advanceUntilIdle()

        viewModel.applyWallpaper(ApplyScope.BOTH)
        advanceUntilIdle()

        assertEquals(1, output.appliedSeparateCalls.size)
        val (homeReq, lockReq) = output.appliedSeparateCalls.single()
        assertEquals("uri://home-only", homeReq.uriString)
        assertEquals("uri://lock-also", lockReq.uriString)
        assertEquals(
            WallpaperGeometry.computeSafeArea(testMetrics, viewModel.uiState.value.calibration.config, ScreenTarget.HOME),
            homeReq.safeArea,
        )
        assertEquals(
            WallpaperGeometry.computeSafeArea(testMetrics, viewModel.uiState.value.calibration.config, ScreenTarget.LOCK),
            lockReq.safeArea,
        )
        assertEquals(UiMessage.WALLPAPER_APPLIED_BOTH, viewModel.uiState.value.snackbarMessage)
    }

    @Test
    fun saveActiveToStreamAlwaysClosesStreamOnMissingImageFailureAndSuccess() = runTest(testDispatcher) {
        val emptyStream = CloseTrackingOutputStream()
        viewModel.saveActiveToStream(emptyStream)
        advanceUntilIdle()
        assertTrue(emptyStream.closed)
        assertEquals(UiMessage.MISSING_IMAGE, viewModel.uiState.value.snackbarMessage)

        viewModel.loadImage("uri://export")
        advanceUntilIdle()

        output.nextWriteResult = Result.failure(IOException("disk full"))
        val failingStream = CloseTrackingOutputStream()
        viewModel.saveActiveToStream(failingStream)
        advanceUntilIdle()
        assertTrue(failingStream.closed)
        assertEquals(UiMessage.SAVE_ERROR, viewModel.uiState.value.snackbarMessage)

        output.nextWriteResult = Result.success(Unit)
        val successStream = CloseTrackingOutputStream()
        viewModel.saveActiveToStream(successStream)
        advanceUntilIdle()
        assertTrue(successStream.closed)
        assertEquals(UiMessage.SAVED_TO_GALLERY, viewModel.uiState.value.snackbarMessage)
    }

    @Test
    fun overlayScreenshotReplacementOpacityClampingAndRemovalWorkCorrectly() = runTest(testDispatcher) {
        viewModel.setOverlayOpacity(ScreenTarget.HOME, 1.5f)
        viewModel.setOverlayOpacity(ScreenTarget.LOCK, -0.3f)
        assertEquals(0.8f, viewModel.uiState.value.calibration.homeOverlayOpacity, 0.001f)
        assertEquals(0.0f, viewModel.uiState.value.calibration.lockOverlayOpacity, 0.001f)

        viewModel.importOverlayScreenshot(ScreenTarget.HOME, "uri://shot1")
        advanceUntilIdle()
        assertEquals(OverlayMode.SCREENSHOT, viewModel.uiState.value.overlayMode)
        assertEquals("/fake/overlay_home_1.jpg", viewModel.uiState.value.calibration.homeScreenshotPath)

        // Replacing with a new path deletes the old path
        viewModel.importOverlayScreenshot(ScreenTarget.HOME, "uri://shot2")
        advanceUntilIdle()
        assertEquals("/fake/overlay_home_2.jpg", viewModel.uiState.value.calibration.homeScreenshotPath)
        assertEquals(listOf("/fake/overlay_home_1.jpg"), codec.deletedOverlayPaths)

        // Overwriting in place with identical path must NOT delete the newly written file
        codec.reuseLastOverlayPath = true
        viewModel.importOverlayScreenshot(ScreenTarget.HOME, "uri://shot3")
        advanceUntilIdle()
        assertEquals("/fake/overlay_home_2.jpg", viewModel.uiState.value.calibration.homeScreenshotPath)
        assertEquals(listOf("/fake/overlay_home_1.jpg"), codec.deletedOverlayPaths)

        viewModel.removeOverlayScreenshot(ScreenTarget.HOME)
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.calibration.homeScreenshotPath)
        assertEquals(listOf("/fake/overlay_home_1.jpg", "/fake/overlay_home_2.jpg"), codec.deletedOverlayPaths)
    }

    @Test
    fun rapidImageLoadsKeepLatestResultAndNeverStickBusy() = runTest(testDispatcher) {
        val slowDeferred = CompletableDeferred<Result<DecodedPreview>>()
        codec.deferredPreviews["uri://slow"] = slowDeferred

        viewModel.loadImage("uri://slow")
        assertTrue(viewModel.uiState.value.isBusy)

        viewModel.loadImage("uri://fast")
        advanceUntilIdle()

        slowDeferred.complete(
            Result.success(
                DecodedPreview(
                    bitmap = null,
                    sourceWidth = 800,
                    sourceHeight = 600,
                    dominantColor = 0xFF112233.toInt(),
                    blurBaseBitmap = null,
                ),
            ),
        )
        advanceUntilIdle()

        assertEquals("uri://fast", viewModel.uiState.value.homeSlot.uriString)
        assertFalse(viewModel.uiState.value.isBusy)
    }

    @Test
    fun backgroundStyleOverlayCycleDoubleTapAndMediaStoreSaveBehaveCorrectly() = runTest(testDispatcher) {
        assertEquals(OverlayMode.SIMULATED, viewModel.uiState.value.overlayMode)
        viewModel.cycleOverlayMode()
        assertEquals(OverlayMode.SCREENSHOT, viewModel.uiState.value.overlayMode)
        viewModel.cycleOverlayMode()
        assertEquals(OverlayMode.HIDDEN, viewModel.uiState.value.overlayMode)
        viewModel.cycleOverlayMode()
        assertEquals(OverlayMode.SIMULATED, viewModel.uiState.value.overlayMode)

        viewModel.loadImage("uri://photo")
        advanceUntilIdle()
        viewModel.setFramingMode(FramingMode.FIT_SAFE_AREA)
        viewModel.onGestureTransform(zoomDelta = 2.0f, panDeltaX = 50f, panDeltaY = 40f)
        viewModel.onDoubleTapReset()
        assertEquals(TransformState(), viewModel.uiState.value.homeSlot.transform)

        viewModel.setBackgroundStyle(BackgroundStyle.Blur(2.5f))
        advanceUntilIdle()
        assertEquals(BackgroundStyle.Blur(1.0f), viewModel.uiState.value.homeSlot.background)

        viewModel.setBackgroundStyle(BackgroundStyle.Solid(0xFF000000.toInt()))
        assertEquals(BackgroundStyle.Solid(0xFF000000.toInt()), viewModel.uiState.value.homeSlot.background)

        viewModel.selectTab(ScreenTarget.LOCK)
        viewModel.saveActiveToMediaStore()
        advanceUntilIdle()

        val homeSafeArea = WallpaperGeometry.computeSafeArea(
            testMetrics,
            viewModel.uiState.value.calibration.config,
            ScreenTarget.HOME,
        )
        assertEquals(1, output.savedTargets.size)
        assertEquals(ScreenTarget.LOCK, output.savedTargets.single().second)
        assertEquals(homeSafeArea, output.savedTargets.single().first.safeArea)
        assertEquals(UiMessage.SAVED_TO_GALLERY, viewModel.uiState.value.snackbarMessage)
    }

    @Test
    fun saveActiveToStreamClosesStreamWhenCancelledMidWrite() = runTest(testDispatcher) {
        viewModel.loadImage("uri://export-cancel")
        advanceUntilIdle()

        val writeDeferred = CompletableDeferred<Result<Unit>>()
        output.deferredWriteResult = writeDeferred

        val stream = CloseTrackingOutputStream()
        viewModel.saveActiveToStream(stream)
        assertTrue(viewModel.uiState.value.isBusy)

        writeDeferred.cancel()
        advanceUntilIdle()

        assertTrue(stream.closed)
        assertFalse(viewModel.uiState.value.isBusy)
    }

    @Test
    fun applyFailureKeepsAttachResultFalseAndReportsApplyError() = runTest(testDispatcher) {
        viewModel.handleExternalEntry(ExternalEntry.OpenEmpty)
        assertNull(viewModel.uiState.value.homeSlot.uriString)

        viewModel.handleExternalEntry(ExternalEntry.LoadImage("uri://attach", fromAttachData = true))
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.launchedFromAttachData)

        output.nextApplyResult = Result.failure(SecurityException("Wallpaper change disabled"))
        viewModel.applyWallpaper(ApplyScope.HOME)
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.attachResultReady)
        assertEquals(UiMessage.WALLPAPER_APPLY_ERROR, viewModel.uiState.value.snackbarMessage)
    }

    @Test
    fun updateDeviceMetricsUpdatesDefaultsAndLinkedLockTabLoadsIntoSharedSlot() = runTest(testDispatcher) {
        val largerMetrics = DeviceMetrics(
            widthPx = 1440,
            heightPx = 3120,
            densityDpi = 560,
            density = 3.5f,
            statusBarPx = 140,
            navBarPx = 84,
        )
        viewModel.updateDeviceMetrics(largerMetrics)

        assertEquals(largerMetrics, viewModel.uiState.value.metrics)
        assertEquals(
            CalibrationConfig.defaultsFor(largerMetrics),
            viewModel.uiState.value.calibration.config,
        )

        // While linked on LOCK tab, loading an image still updates the shared homeSlot
        viewModel.selectTab(ScreenTarget.LOCK)
        viewModel.loadImage("uri://linked-from-lock")
        advanceUntilIdle()

        assertEquals("uri://linked-from-lock", viewModel.uiState.value.homeSlot.uriString)
        assertEquals("uri://linked-from-lock", viewModel.uiState.value.displayedSlot.uriString)
        assertNull(viewModel.uiState.value.lockSlot.uriString)
    }

    @Test
    fun solidAutoRefreshesDominantColorOnNewPhotoWhileManualSolidPersists() = runTest(testDispatcher) {
        val photoAColor = 0xFFAA2233.toInt()
        val photoBColor = 0xFF44BB66.toInt()
        val photoCColor = 0xFF99CC11.toInt()
        val manualBlack = 0xFF000000.toInt()

        codec.previewResults["uri://photo-a"] = Result.success(
            DecodedPreview(
                bitmap = null,
                sourceWidth = 2000,
                sourceHeight = 1500,
                dominantColor = photoAColor,
                blurBaseBitmap = null,
            ),
        )
        codec.previewResults["uri://photo-b"] = Result.success(
            DecodedPreview(
                bitmap = null,
                sourceWidth = 2000,
                sourceHeight = 1500,
                dominantColor = photoBColor,
                blurBaseBitmap = null,
            ),
        )
        codec.previewResults["uri://photo-c"] = Result.success(
            DecodedPreview(
                bitmap = null,
                sourceWidth = 2000,
                sourceHeight = 1500,
                dominantColor = photoCColor,
                blurBaseBitmap = null,
            ),
        )

        viewModel.loadImage("uri://photo-a")
        advanceUntilIdle()
        viewModel.setBackgroundStyle(BackgroundStyle.Solid(photoAColor), isAutoSolid = true)

        assertEquals(BackgroundStyle.Solid(photoAColor), viewModel.uiState.value.homeSlot.background)
        assertTrue(viewModel.uiState.value.homeSlot.isAutoSolidColor)

        // Loading Photo B while Solid Auto is active refreshes to Photo B's dominant color
        viewModel.loadImage("uri://photo-b")
        advanceUntilIdle()
        assertEquals(photoBColor, viewModel.uiState.value.homeSlot.dominantColor)
        assertEquals(BackgroundStyle.Solid(photoBColor), viewModel.uiState.value.homeSlot.background)
        assertTrue(viewModel.uiState.value.homeSlot.isAutoSolidColor)

        // Selecting a manual solid color disables auto-refresh on subsequent loads
        viewModel.setBackgroundStyle(BackgroundStyle.Solid(manualBlack))
        assertEquals(BackgroundStyle.Solid(manualBlack), viewModel.uiState.value.homeSlot.background)
        assertFalse(viewModel.uiState.value.homeSlot.isAutoSolidColor)

        viewModel.loadImage("uri://photo-c")
        advanceUntilIdle()
        assertEquals(photoCColor, viewModel.uiState.value.homeSlot.dominantColor)
        assertEquals(BackgroundStyle.Solid(manualBlack), viewModel.uiState.value.homeSlot.background)
        assertFalse(viewModel.uiState.value.homeSlot.isAutoSolidColor)
    }

    @Test
    fun onGestureTransformForwardsFocalPointToGeometry() = runTest(testDispatcher) {
        viewModel.loadImage("uri://focal-test")
        advanceUntilIdle()
        viewModel.setFramingMode(FramingMode.FIT_SCREEN)
        viewModel.onGestureTransform(zoomDelta = 2.0f, panDeltaX = 0f, panDeltaY = 0f, focalX = 240f, focalY = 620f)

        val expected = WallpaperGeometry.applyGesture(
            current = TransformState(),
            zoomDelta = 2.0f,
            panDeltaX = 0f,
            panDeltaY = 0f,
            source = viewModel.uiState.value.homeSlot.sourceSize!!,
            metrics = testMetrics,
            safeArea = viewModel.uiState.value.effectiveSafeArea,
            mode = FramingMode.FIT_SCREEN,
            focalX = 240f,
            focalY = 620f,
        )
        assertEquals(expected, viewModel.uiState.value.homeSlot.transform)
    }

    private class CloseTrackingOutputStream : OutputStream() {
        private val delegate = ByteArrayOutputStream()
        var closed: Boolean = false
            private set

        override fun write(b: Int) {
            delegate.write(b)
        }

        override fun close() {
            closed = true
            delegate.close()
        }
    }

    private class FakeCalibrationStorage : CalibrationStorage {
        var saved: PersistedCalibration? = null
        var saveCalls: Int = 0
        var resetCalls: Int = 0

        override fun load(metrics: DeviceMetrics): PersistedCalibration =
            saved ?: PersistedCalibration(CalibrationConfig.defaultsFor(metrics))

        override fun save(calibration: PersistedCalibration) {
            saved = calibration
            saveCalls++
        }

        override fun reset(metrics: DeviceMetrics): PersistedCalibration {
            saved = null
            resetCalls++
            return PersistedCalibration(CalibrationConfig.defaultsFor(metrics))
        }
    }

    private class FakeImageCodec : ImageCodec {
        val previewResults = mutableMapOf<String, Result<DecodedPreview>>()
        val deferredPreviews = mutableMapOf<String, CompletableDeferred<Result<DecodedPreview>>>()
        val deletedOverlayPaths = mutableListOf<String>()
        var reuseLastOverlayPath: Boolean = false
        private var overlayCounter = 0
        private var lastHomePath: String? = null
        private var lastLockPath: String? = null

        override suspend fun decodePreview(uriString: String, maxEdgePx: Int): Result<DecodedPreview> {
            deferredPreviews[uriString]?.let { return it.await() }
            return previewResults[uriString] ?: Result.success(
                DecodedPreview(
                    bitmap = null,
                    sourceWidth = 2000,
                    sourceHeight = 1500,
                    dominantColor = 0xFF334455.toInt(),
                    blurBaseBitmap = null,
                ),
            )
        }

        override suspend fun decodeForRender(uriString: String, reqWidth: Int, reqHeight: Int): Result<Bitmap> =
            Result.failure(UnsupportedOperationException("Not used in ViewModel tests"))

        override fun createBlurredBitmap(blurBase: Bitmap, intensity: Float): Bitmap = blurBase

        override suspend fun saveOverlayScreenshot(
            target: ScreenTarget,
            uriString: String,
            maxEdgePx: Int,
        ): Result<String> {
            val path = if (reuseLastOverlayPath) {
                when (target) {
                    ScreenTarget.HOME -> lastHomePath
                    ScreenTarget.LOCK -> lastLockPath
                } ?: "/fake/overlay_${target.name.lowercase()}_${++overlayCounter}.jpg"
            } else {
                "/fake/overlay_${target.name.lowercase()}_${++overlayCounter}.jpg"
            }
            when (target) {
                ScreenTarget.HOME -> lastHomePath = path
                ScreenTarget.LOCK -> lastLockPath = path
            }
            return Result.success(path)
        }

        override fun loadOverlayBitmap(filePath: String): Bitmap? = null

        override fun deleteOverlayScreenshot(filePath: String) {
            deletedOverlayPaths.add(filePath)
        }
    }

    private class FakeWallpaperOutput : WallpaperOutput {
        val appliedRequests = mutableListOf<Pair<RenderRequest, ApplyScope>>()
        val appliedSeparateCalls = mutableListOf<Pair<RenderRequest, RenderRequest>>()
        val savedTargets = mutableListOf<Pair<RenderRequest, ScreenTarget>>()
        val writtenRequests = mutableListOf<RenderRequest>()

        var nextApplyResult: Result<Unit> = Result.success(Unit)
        var nextSaveResult: Result<String> = Result.success("Walldroid_test.png")
        var nextWriteResult: Result<Unit> = Result.success(Unit)
        var deferredWriteResult: CompletableDeferred<Result<Unit>>? = null

        override suspend fun applySingle(request: RenderRequest, scope: ApplyScope): Result<Unit> {
            appliedRequests.add(request to scope)
            return nextApplyResult
        }

        override suspend fun applySeparate(
            homeRequest: RenderRequest,
            lockRequest: RenderRequest,
        ): Result<Unit> {
            appliedSeparateCalls.add(homeRequest to lockRequest)
            return nextApplyResult
        }

        override suspend fun saveToMediaStore(
            request: RenderRequest,
            target: ScreenTarget,
        ): Result<String> {
            savedTargets.add(request to target)
            return nextSaveResult
        }

        override suspend fun writeToStream(
            request: RenderRequest,
            outputStream: OutputStream,
        ): Result<Unit> {
            writtenRequests.add(request)
            deferredWriteResult?.let { return it.await() }
            return nextWriteResult
        }
    }
}
