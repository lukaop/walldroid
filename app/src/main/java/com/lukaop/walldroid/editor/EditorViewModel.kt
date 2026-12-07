package com.lukaop.walldroid.editor

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lukaop.walldroid.data.CalibrationStorage
import com.lukaop.walldroid.data.PersistedCalibration
import com.lukaop.walldroid.data.sanitizeOverlayOpacity
import com.lukaop.walldroid.geometry.CalibrationConfig
import com.lukaop.walldroid.geometry.DeviceMetrics
import com.lukaop.walldroid.geometry.FramingMode
import com.lukaop.walldroid.geometry.RectBounds
import com.lukaop.walldroid.geometry.ScreenTarget
import com.lukaop.walldroid.geometry.SizeF
import com.lukaop.walldroid.geometry.TransformState
import com.lukaop.walldroid.geometry.WallpaperGeometry
import com.lukaop.walldroid.imaging.ApplyScope
import com.lukaop.walldroid.imaging.BackgroundStyle
import com.lukaop.walldroid.imaging.ImageCodec
import com.lukaop.walldroid.imaging.RenderRequest
import com.lukaop.walldroid.imaging.WallpaperOutput
import com.lukaop.walldroid.imaging.blurRadiusForIntensity
import java.io.OutputStream
import java.util.Collections
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max

class EditorViewModel(
    private val calibrationStorage: CalibrationStorage,
    private val imageCodec: ImageCodec,
    private val wallpaperOutput: WallpaperOutput,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val _uiState: MutableStateFlow<EditorUiState>
    val uiState: StateFlow<EditorUiState>

    private val activeBusyOps = Collections.synchronizedSet(mutableSetOf<Long>())
    private val nextBusyOpId = AtomicLong(0L)

    private val homeLoadChannel = GenerationJob()
    private val lockLoadChannel = GenerationJob()
    private val homeBlurChannel = GenerationJob()
    private val lockBlurChannel = GenerationJob()
    private val homeOverlayChannel = GenerationJob()
    private val lockOverlayChannel = GenerationJob()

    private var outputJob: Job? = null

    init {
        val initialCalibration = calibrationStorage.load(DEFAULT_METRICS)
        _uiState = MutableStateFlow(
            EditorUiState(
                metrics = DEFAULT_METRICS,
                calibration = initialCalibration,
            ),
        )
        uiState = _uiState.asStateFlow()

        initialCalibration.homeScreenshotPath?.let { path ->
            loadPersistedOverlayBitmap(ScreenTarget.HOME, path)
        }
        initialCalibration.lockScreenshotPath?.let { path ->
            loadPersistedOverlayBitmap(ScreenTarget.LOCK, path)
        }
    }

    fun updateDeviceMetrics(metrics: DeviceMetrics) {
        if (metrics.widthPx <= 0 || metrics.heightPx <= 0) return
        val current = _uiState.value
        if (metrics == current.metrics) return

        val updatedCalibration = calibrationStorage.load(metrics)
        var homePathToLoad: String? = null
        var lockPathToLoad: String? = null

        _uiState.update { state ->
            if (metrics == state.metrics) return@update state
            val homePathChanged = updatedCalibration.homeScreenshotPath != state.calibration.homeScreenshotPath
            val lockPathChanged = updatedCalibration.lockScreenshotPath != state.calibration.lockScreenshotPath
            if (homePathChanged) {
                homePathToLoad = updatedCalibration.homeScreenshotPath
            }
            if (lockPathChanged) {
                lockPathToLoad = updatedCalibration.lockScreenshotPath
            }
            state.copy(
                metrics = metrics,
                calibration = updatedCalibration,
                homeSlot = state.homeSlot.clampedFor(metrics, updatedCalibration.config, ScreenTarget.HOME),
                lockSlot = if (state.isLinked) {
                    state.lockSlot
                } else {
                    state.lockSlot.clampedFor(metrics, updatedCalibration.config, ScreenTarget.LOCK)
                },
                homeScreenshotBitmap = if (homePathChanged) null else state.homeScreenshotBitmap,
                lockScreenshotBitmap = if (lockPathChanged) null else state.lockScreenshotBitmap,
            )
        }

        homePathToLoad?.let { loadPersistedOverlayBitmap(ScreenTarget.HOME, it) }
        lockPathToLoad?.let { loadPersistedOverlayBitmap(ScreenTarget.LOCK, it) }
    }

    fun handleExternalEntry(entry: ExternalEntry) {
        when (entry) {
            ExternalEntry.OpenEmpty -> Unit
            is ExternalEntry.LoadImage -> loadImage(
                uriString = entry.uriString,
                fromAttachData = entry.fromAttachData,
            )
        }
    }

    fun selectTab(target: ScreenTarget) {
        _uiState.update { state ->
            if (state.activeTab == target) state else state.copy(activeTab = target)
        }
    }

    fun toggleLinked() {
        val current = _uiState.value
        if (current.isLinked) {
            _uiState.update { state ->
                if (!state.isLinked) return@update state
                val clonedLockSlot = if (state.homeSlot.mode == FramingMode.FIT_SAFE_AREA) {
                    state.homeSlot.copy(transform = TransformState(1f, 0f, 0f))
                } else {
                    state.homeSlot
                }
                state.copy(
                    isLinked = false,
                    lockSlot = clonedLockSlot,
                )
            }
        } else {
            cancelSlotJobs(ScreenTarget.LOCK)
            if (current.activeTab == ScreenTarget.LOCK) {
                cancelSlotJobs(ScreenTarget.HOME)
            }
            var blurToRegenerate: BackgroundStyle.Blur? = null
            _uiState.update { state ->
                if (state.isLinked) return@update state
                val adopted = state.displayedSlot.clampedFor(
                    metrics = state.metrics,
                    calibration = state.calibration.config,
                    target = ScreenTarget.HOME,
                )
                val bg = adopted.background
                blurToRegenerate = if (
                    bg is BackgroundStyle.Blur &&
                    adopted.blurBaseBitmap != null &&
                    adopted.blurredBackgroundBitmap == null
                ) {
                    bg
                } else {
                    null
                }
                state.copy(
                    isLinked = true,
                    homeSlot = adopted,
                    lockSlot = EditorSlotState(),
                )
            }
            blurToRegenerate?.let { regenerateBlurForSlot(ScreenTarget.HOME, it) }
        }
    }

    fun cycleOverlayMode() {
        _uiState.update { state ->
            val next = when (state.overlayMode) {
                OverlayMode.SIMULATED -> OverlayMode.SCREENSHOT
                OverlayMode.SCREENSHOT -> OverlayMode.HIDDEN
                OverlayMode.HIDDEN -> OverlayMode.SIMULATED
            }
            state.copy(overlayMode = next)
        }
    }

    fun loadImage(uriString: String, fromAttachData: Boolean = false) {
        if (uriString.isBlank()) {
            _uiState.update { it.copy(snackbarMessage = UiMessage.IMAGE_LOAD_ERROR) }
            return
        }

        val stateSnapshot = _uiState.value
        val targetSlot = stateSnapshot.activeSlotTarget()
        val maxEdgePx = max(stateSnapshot.metrics.widthPx, stateSnapshot.metrics.heightPx)
            .coerceIn(MIN_PREVIEW_MAX_EDGE_PX, PREVIEW_MAX_EDGE_CAP_PX)

        val loadChannel = loadJobChannel(targetSlot)
        blurJobChannel(targetSlot).cancel()
        val generation = loadChannel.nextGeneration()

        val newJob = launchBusy {
            val decodeResult = runIoResult {
                imageCodec.decodePreview(uriString, maxEdgePx)
            }

            if (!loadChannel.isCurrent(generation)) {
                decodeResult.getOrNull()?.let { decoded ->
                    safeRecycle(decoded.blurBaseBitmap, exclude = decoded.bitmap)
                    safeRecycle(decoded.bitmap)
                }
                return@launchBusy
            }

            val decoded = decodeResult.getOrNull()
            if (decoded == null || decoded.sourceWidth <= 0 || decoded.sourceHeight <= 0) {
                decoded?.let {
                    safeRecycle(it.blurBaseBitmap, exclude = it.bitmap)
                    safeRecycle(it.bitmap)
                }
                _uiState.update { it.copy(snackbarMessage = UiMessage.IMAGE_LOAD_ERROR) }
                return@launchBusy
            }

            val currentBackground = _uiState.value.slotFor(targetSlot).background
            val blurredBitmap = when (currentBackground) {
                is BackgroundStyle.Blur -> decoded.blurBaseBitmap?.let { blurBase ->
                    runIoNullable {
                        imageCodec.createBlurredBitmap(blurBase, currentBackground.intensity)
                    }
                }
                is BackgroundStyle.Solid -> null
            }

            if (!loadChannel.isCurrent(generation)) {
                safeRecycle(blurredBitmap, exclude = decoded.blurBaseBitmap)
                safeRecycle(decoded.blurBaseBitmap, exclude = decoded.bitmap)
                safeRecycle(decoded.bitmap)
                return@launchBusy
            }

            var blurToRefresh: BackgroundStyle.Blur? = null
            var discardUnusedBlur = false

            _uiState.update { state ->
                val existingSlot = state.slotFor(targetSlot)
                val finalBackground = if (
                    existingSlot.background is BackgroundStyle.Solid && existingSlot.isAutoSolidColor
                ) {
                    BackgroundStyle.Solid(decoded.dominantColor)
                } else {
                    existingSlot.background
                }
                val blurMatchesFinal = finalBackground is BackgroundStyle.Blur &&
                    currentBackground is BackgroundStyle.Blur &&
                    blurRadiusForIntensity(finalBackground.intensity) ==
                    blurRadiusForIntensity(currentBackground.intensity)
                discardUnusedBlur = !blurMatchesFinal
                blurToRefresh = if (
                    finalBackground is BackgroundStyle.Blur &&
                    !blurMatchesFinal &&
                    decoded.blurBaseBitmap != null
                ) {
                    finalBackground
                } else {
                    null
                }
                val updatedSlot = EditorSlotState(
                    uriString = uriString,
                    previewBitmap = decoded.bitmap,
                    blurBaseBitmap = decoded.blurBaseBitmap,
                    blurredBackgroundBitmap = if (blurMatchesFinal) blurredBitmap else null,
                    sourceSize = SizeF(
                        width = decoded.sourceWidth.toFloat(),
                        height = decoded.sourceHeight.toFloat(),
                    ),
                    dominantColor = decoded.dominantColor,
                    mode = existingSlot.mode,
                    transform = TransformState(),
                    background = finalBackground,
                    isAutoSolidColor = finalBackground is BackgroundStyle.Solid && existingSlot.isAutoSolidColor,
                )
                state.withSlot(targetSlot, updatedSlot).copy(
                    launchedFromAttachData = state.launchedFromAttachData || fromAttachData,
                    attachResultReady = if (fromAttachData) false else state.attachResultReady,
                    snackbarMessage = null,
                )
            }

            if (discardUnusedBlur) {
                safeRecycle(blurredBitmap, exclude = decoded.blurBaseBitmap)
            }
            blurToRefresh?.let { regenerateBlurForSlot(targetSlot, it) }
        }

        loadChannel.replaceWith(newJob)
    }

    fun setFramingMode(mode: FramingMode) {
        _uiState.update { state ->
            val targetSlot = state.activeSlotTarget()
            val slot = state.slotFor(targetSlot)
            if (slot.mode == mode) {
                state
            } else {
                state.withSlot(
                    target = targetSlot,
                    slot = slot.copy(mode = mode, transform = TransformState()),
                )
            }
        }
    }

    fun onGestureTransform(
        zoomDelta: Float,
        panDeltaX: Float,
        panDeltaY: Float,
        focalX: Float? = null,
        focalY: Float? = null,
    ) {
        _uiState.update { state ->
            val targetSlot = state.activeSlotTarget()
            val slot = state.slotFor(targetSlot)
            val sourceSize = slot.sourceSize ?: return@update state
            val updatedTransform = WallpaperGeometry.applyGesture(
                current = slot.transform,
                zoomDelta = zoomDelta,
                panDeltaX = panDeltaX,
                panDeltaY = panDeltaY,
                source = sourceSize,
                metrics = state.metrics,
                safeArea = state.effectiveSafeArea,
                mode = slot.mode,
                focalX = focalX,
                focalY = focalY,
            )
            state.withSlot(targetSlot, slot.copy(transform = updatedTransform))
        }
    }

    fun onDoubleTapReset() {
        _uiState.update { state ->
            val targetSlot = state.activeSlotTarget()
            val slot = state.slotFor(targetSlot)
            state.withSlot(targetSlot, slot.copy(transform = TransformState()))
        }
    }

    fun setBackgroundStyle(style: BackgroundStyle, isAutoSolid: Boolean = false) {
        val normalizedStyle = when (style) {
            is BackgroundStyle.Blur -> BackgroundStyle.Blur(sanitizeBlurIntensity(style.intensity))
            is BackgroundStyle.Solid -> style
        }

        val stateSnapshot = _uiState.value
        val targetSlot = stateSnapshot.activeSlotTarget()
        val existingSlot = stateSnapshot.slotFor(targetSlot)

        if (normalizedStyle is BackgroundStyle.Solid) {
            cancelBlurJob(targetSlot)
            _uiState.update { state ->
                val slot = state.slotFor(targetSlot)
                val resolvedStyle = if (isAutoSolid) {
                    BackgroundStyle.Solid(slot.dominantColor)
                } else {
                    normalizedStyle
                }
                state.withSlot(
                    targetSlot,
                    slot.copy(
                        background = resolvedStyle,
                        isAutoSolidColor = isAutoSolid,
                        blurredBackgroundBitmap = null,
                    ),
                )
            }
            return
        }

        val blurStyle = normalizedStyle as BackgroundStyle.Blur
        val previousBlur = existingSlot.background as? BackgroundStyle.Blur
        val sameBlurRadius = previousBlur != null &&
            blurRadiusForIntensity(previousBlur.intensity) == blurRadiusForIntensity(blurStyle.intensity)
        val hasBlurReadyOrInFlight = existingSlot.blurredBackgroundBitmap != null ||
            blurJobChannel(targetSlot).isActive()
        val needsRegeneration = !sameBlurRadius || !hasBlurReadyOrInFlight

        _uiState.update { state ->
            val slot = state.slotFor(targetSlot)
            state.withSlot(
                targetSlot,
                slot.copy(
                    background = blurStyle,
                    isAutoSolidColor = false,
                ),
            )
        }

        if (!needsRegeneration) return
        regenerateBlurForSlot(targetSlot, blurStyle)
    }

    private fun regenerateBlurForSlot(targetSlot: ScreenTarget, blurStyle: BackgroundStyle.Blur) {
        val blurBase = _uiState.value.slotFor(targetSlot).blurBaseBitmap ?: return
        val channel = blurJobChannel(targetSlot)
        val generation = channel.nextGeneration()

        val newJob = viewModelScope.launch {
            val blurred = runIoNullable {
                imageCodec.createBlurredBitmap(blurBase, blurStyle.intensity)
            }
            if (!channel.isCurrent(generation)) {
                safeRecycle(blurred, exclude = blurBase)
                return@launch
            }
            var recycleUnused = false
            _uiState.update { state ->
                val slot = state.slotFor(targetSlot)
                if (slot.blurBaseBitmap !== blurBase || slot.background !is BackgroundStyle.Blur) {
                    recycleUnused = true
                    state
                } else {
                    recycleUnused = false
                    state.withSlot(targetSlot, slot.copy(blurredBackgroundBitmap = blurred))
                }
            }
            if (recycleUnused) {
                safeRecycle(blurred, exclude = blurBase)
            }
        }
        channel.replaceWith(newJob)
    }

    fun updateCalibration(transform: (CalibrationConfig) -> CalibrationConfig) {
        var persisted: PersistedCalibration? = null
        _uiState.update { state ->
            val updatedConfig = sanitizeCalibrationConfig(
                candidate = transform(state.calibration.config),
                fallback = state.calibration.config,
            )
            val updatedCalibration = state.calibration.copy(config = updatedConfig)
            persisted = updatedCalibration
            state.copy(
                calibration = updatedCalibration,
                homeSlot = state.homeSlot.clampedFor(state.metrics, updatedConfig, ScreenTarget.HOME),
                lockSlot = if (state.isLinked) {
                    state.lockSlot
                } else {
                    state.lockSlot.clampedFor(state.metrics, updatedConfig, ScreenTarget.LOCK)
                },
            )
        }
        persisted?.let { calibrationStorage.save(it) }
    }

    fun resetCalibration() {
        cancelOverlayJob(ScreenTarget.HOME)
        cancelOverlayJob(ScreenTarget.LOCK)

        val previous = _uiState.value
        val previousHomePath = previous.calibration.homeScreenshotPath
        val previousLockPath = previous.calibration.lockScreenshotPath
        val resetCalibration = calibrationStorage.reset(previous.metrics)

        _uiState.update { state ->
            state.copy(
                calibration = resetCalibration,
                homeScreenshotBitmap = null,
                lockScreenshotBitmap = null,
                overlayMode = if (state.overlayMode == OverlayMode.SCREENSHOT) {
                    OverlayMode.SIMULATED
                } else {
                    state.overlayMode
                },
                homeSlot = state.homeSlot.clampedFor(state.metrics, resetCalibration.config, ScreenTarget.HOME),
                lockSlot = if (state.isLinked) {
                    state.lockSlot
                } else {
                    state.lockSlot.clampedFor(state.metrics, resetCalibration.config, ScreenTarget.LOCK)
                },
            )
        }

        if (!previousHomePath.isNullOrBlank() || !previousLockPath.isNullOrBlank()) {
            viewModelScope.launch(ioDispatcher) {
                previousHomePath?.takeIf { it.isNotBlank() }?.let {
                    runCatching { imageCodec.deleteOverlayScreenshot(it) }
                }
                previousLockPath?.takeIf { it.isNotBlank() }?.let {
                    runCatching { imageCodec.deleteOverlayScreenshot(it) }
                }
            }
        }
    }

    fun importOverlayScreenshot(target: ScreenTarget, uriString: String) {
        if (uriString.isBlank()) {
            _uiState.update { it.copy(snackbarMessage = UiMessage.OVERLAY_IMPORT_ERROR) }
            return
        }

        val stateSnapshot = _uiState.value
        val maxEdgePx = max(stateSnapshot.metrics.widthPx, stateSnapshot.metrics.heightPx)
            .coerceIn(MIN_PREVIEW_MAX_EDGE_PX, OVERLAY_MAX_EDGE_CAP_PX)

        val overlayChannel = overlayJobChannel(target)
        val generation = overlayChannel.nextGeneration()

        val newJob = launchBusy {
            val saveResult = runIoResult {
                imageCodec.saveOverlayScreenshot(target, uriString, maxEdgePx)
            }

            if (!overlayChannel.isCurrent(generation)) {
                return@launchBusy
            }

            val savedPath = saveResult.getOrNull()?.takeIf { it.isNotBlank() }
            if (savedPath == null) {
                _uiState.update { it.copy(snackbarMessage = UiMessage.OVERLAY_IMPORT_ERROR) }
                return@launchBusy
            }

            val loadedBitmap = runIoNullable {
                imageCodec.loadOverlayBitmap(savedPath)
            }

            if (!overlayChannel.isCurrent(generation)) {
                safeRecycle(loadedBitmap)
                return@launchBusy
            }

            var previousPath: String? = null
            var persisted: PersistedCalibration? = null

            _uiState.update { state ->
                previousPath = when (target) {
                    ScreenTarget.HOME -> state.calibration.homeScreenshotPath
                    ScreenTarget.LOCK -> state.calibration.lockScreenshotPath
                }
                val updatedCalibration = when (target) {
                    ScreenTarget.HOME -> state.calibration.copy(homeScreenshotPath = savedPath)
                    ScreenTarget.LOCK -> state.calibration.copy(lockScreenshotPath = savedPath)
                }
                persisted = updatedCalibration
                when (target) {
                    ScreenTarget.HOME -> state.copy(
                        calibration = updatedCalibration,
                        homeScreenshotBitmap = loadedBitmap,
                        overlayMode = OverlayMode.SCREENSHOT,
                    )
                    ScreenTarget.LOCK -> state.copy(
                        calibration = updatedCalibration,
                        lockScreenshotBitmap = loadedBitmap,
                        overlayMode = OverlayMode.SCREENSHOT,
                    )
                }
            }

            persisted?.let { calibrationStorage.save(it) }

            val stalePath = previousPath
            if (!stalePath.isNullOrBlank() && stalePath != savedPath) {
                withContext(ioDispatcher) {
                    runCatching { imageCodec.deleteOverlayScreenshot(stalePath) }
                }
            }
        }

        overlayChannel.replaceWith(newJob)
    }

    fun removeOverlayScreenshot(target: ScreenTarget) {
        cancelOverlayJob(target)

        var previousPath: String? = null
        var persisted: PersistedCalibration? = null

        _uiState.update { state ->
            previousPath = when (target) {
                ScreenTarget.HOME -> state.calibration.homeScreenshotPath
                ScreenTarget.LOCK -> state.calibration.lockScreenshotPath
            }
            val updatedCalibration = when (target) {
                ScreenTarget.HOME -> state.calibration.copy(homeScreenshotPath = null)
                ScreenTarget.LOCK -> state.calibration.copy(lockScreenshotPath = null)
            }
            persisted = updatedCalibration
            val hasAnyScreenshot = updatedCalibration.homeScreenshotPath != null ||
                updatedCalibration.lockScreenshotPath != null
            val nextOverlayMode = if (state.overlayMode == OverlayMode.SCREENSHOT && !hasAnyScreenshot) {
                OverlayMode.SIMULATED
            } else {
                state.overlayMode
            }
            when (target) {
                ScreenTarget.HOME -> state.copy(
                    calibration = updatedCalibration,
                    homeScreenshotBitmap = null,
                    overlayMode = nextOverlayMode,
                )
                ScreenTarget.LOCK -> state.copy(
                    calibration = updatedCalibration,
                    lockScreenshotBitmap = null,
                    overlayMode = nextOverlayMode,
                )
            }
        }

        persisted?.let { calibrationStorage.save(it) }
        previousPath?.takeIf { it.isNotBlank() }?.let { path ->
            viewModelScope.launch(ioDispatcher) {
                runCatching { imageCodec.deleteOverlayScreenshot(path) }
            }
        }
    }

    fun setOverlayOpacity(target: ScreenTarget, opacity: Float) {
        val clamped = sanitizeOverlayOpacity(opacity)
        var persisted: PersistedCalibration? = null
        _uiState.update { state ->
            val updatedCalibration = when (target) {
                ScreenTarget.HOME -> state.calibration.copy(homeOverlayOpacity = clamped)
                ScreenTarget.LOCK -> state.calibration.copy(lockOverlayOpacity = clamped)
            }
            persisted = updatedCalibration
            state.copy(calibration = updatedCalibration)
        }
        persisted?.let { calibrationStorage.save(it) }
    }

    fun applyWallpaper(scope: ApplyScope) {
        if (outputJob?.isActive == true) return

        val state = _uiState.value
        val homeSafeArea = WallpaperGeometry.computeSafeArea(
            state.metrics,
            state.calibration.config,
            ScreenTarget.HOME,
        )
        val lockSafeArea = WallpaperGeometry.computeSafeArea(
            state.metrics,
            state.calibration.config,
            ScreenTarget.LOCK,
        )

        if (state.isLinked) {
            val request = buildRenderRequest(state.homeSlot, state.metrics, homeSafeArea)
            if (request == null) {
                _uiState.update { it.copy(snackbarMessage = UiMessage.MISSING_IMAGE) }
                return
            }
            outputJob = launchBusy {
                val result = runIoResult { wallpaperOutput.applySingle(request, scope) }
                handleApplyOutcome(result, scope)
            }
            return
        }

        when (scope) {
            ApplyScope.HOME -> {
                val homeRequest = buildRenderRequest(state.homeSlot, state.metrics, homeSafeArea)
                if (homeRequest == null) {
                    _uiState.update { it.copy(snackbarMessage = UiMessage.MISSING_IMAGE) }
                    return
                }
                outputJob = launchBusy {
                    val result = runIoResult { wallpaperOutput.applySingle(homeRequest, ApplyScope.HOME) }
                    handleApplyOutcome(result, ApplyScope.HOME)
                }
            }

            ApplyScope.LOCK -> {
                val lockRequest = buildRenderRequest(state.lockSlot, state.metrics, lockSafeArea)
                if (lockRequest == null) {
                    _uiState.update { it.copy(snackbarMessage = UiMessage.MISSING_IMAGE) }
                    return
                }
                outputJob = launchBusy {
                    val result = runIoResult { wallpaperOutput.applySingle(lockRequest, ApplyScope.LOCK) }
                    handleApplyOutcome(result, ApplyScope.LOCK)
                }
            }

            ApplyScope.BOTH -> {
                val homeRequest = buildRenderRequest(state.homeSlot, state.metrics, homeSafeArea)
                val lockRequest = buildRenderRequest(state.lockSlot, state.metrics, lockSafeArea)
                if (homeRequest == null && lockRequest == null) {
                    _uiState.update { it.copy(snackbarMessage = UiMessage.MISSING_IMAGE) }
                    return
                }
                if (homeRequest == null || lockRequest == null) {
                    _uiState.update { it.copy(snackbarMessage = UiMessage.MISSING_IMAGE_FOR_OTHER_SCREEN) }
                    return
                }
                outputJob = launchBusy {
                    val result = runIoResult { wallpaperOutput.applySeparate(homeRequest, lockRequest) }
                    handleApplyOutcome(result, ApplyScope.BOTH)
                }
            }
        }
    }

    fun saveActiveToMediaStore() {
        if (outputJob?.isActive == true) return

        val state = _uiState.value
        val request = buildRenderRequest(state.displayedSlot, state.metrics, state.effectiveSafeArea)
        if (request == null) {
            _uiState.update { it.copy(snackbarMessage = UiMessage.MISSING_IMAGE) }
            return
        }

        val target = state.activeTab
        outputJob = launchBusy {
            val result = runIoResult { wallpaperOutput.saveToMediaStore(request, target) }
            _uiState.update { current ->
                current.copy(
                    snackbarMessage = if (result.isSuccess) {
                        UiMessage.SAVED_TO_GALLERY
                    } else {
                        UiMessage.SAVE_ERROR
                    },
                )
            }
        }
    }

    fun saveActiveToStream(outputStream: OutputStream) {
        if (outputJob?.isActive == true) {
            runCatching { outputStream.close() }
            return
        }

        val state = _uiState.value
        val request = buildRenderRequest(state.displayedSlot, state.metrics, state.effectiveSafeArea)
        if (request == null) {
            runCatching { outputStream.close() }
            _uiState.update { it.copy(snackbarMessage = UiMessage.MISSING_IMAGE) }
            return
        }

        val job = launchBusy {
            val result = try {
                withContext(ioDispatcher) {
                    outputStream.use { stream ->
                        wallpaperOutput.writeToStream(request, stream)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Result.failure(t)
            } finally {
                runCatching { outputStream.close() }
            }

            _uiState.update { current ->
                current.copy(
                    snackbarMessage = if (result.isSuccess) {
                        UiMessage.SAVED_TO_GALLERY
                    } else {
                        UiMessage.SAVE_ERROR
                    },
                )
            }
        }
        job.invokeOnCompletion {
            runCatching { outputStream.close() }
        }
        outputJob = job
    }

    fun consumeSnackbar() {
        _uiState.update { state ->
            if (state.snackbarMessage == null) state else state.copy(snackbarMessage = null)
        }
    }

    fun consumeAttachResult() {
        _uiState.update { state ->
            if (!state.attachResultReady) state else state.copy(attachResultReady = false)
        }
    }

    private fun handleApplyOutcome(result: Result<Unit>, scope: ApplyScope) {
        _uiState.update { current ->
            if (result.isSuccess) {
                val successMessage = when (scope) {
                    ApplyScope.HOME -> UiMessage.WALLPAPER_APPLIED_HOME
                    ApplyScope.LOCK -> UiMessage.WALLPAPER_APPLIED_LOCK
                    ApplyScope.BOTH -> UiMessage.WALLPAPER_APPLIED_BOTH
                }
                current.copy(
                    snackbarMessage = successMessage,
                    attachResultReady = current.launchedFromAttachData || current.attachResultReady,
                )
            } else {
                current.copy(snackbarMessage = UiMessage.WALLPAPER_APPLY_ERROR)
            }
        }
    }

    private fun loadPersistedOverlayBitmap(target: ScreenTarget, path: String) {
        val overlayChannel = overlayJobChannel(target)
        val generation = overlayChannel.nextGeneration()
        val job = viewModelScope.launch {
            val bitmap = runIoNullable { imageCodec.loadOverlayBitmap(path) }
            if (!overlayChannel.isCurrent(generation)) {
                safeRecycle(bitmap)
                return@launch
            }
            var recycleUnused = false
            _uiState.update { state ->
                val currentPath = when (target) {
                    ScreenTarget.HOME -> state.calibration.homeScreenshotPath
                    ScreenTarget.LOCK -> state.calibration.lockScreenshotPath
                }
                if (currentPath != path) {
                    recycleUnused = true
                    state
                } else {
                    recycleUnused = false
                    when (target) {
                        ScreenTarget.HOME -> state.copy(homeScreenshotBitmap = bitmap)
                        ScreenTarget.LOCK -> state.copy(lockScreenshotBitmap = bitmap)
                    }
                }
            }
            if (recycleUnused) {
                safeRecycle(bitmap)
            }
        }
        overlayChannel.replaceWith(job)
    }

    private fun launchBusy(block: suspend CoroutineScope.() -> Unit): Job {
        val opId = nextBusyOpId.incrementAndGet()
        activeBusyOps.add(opId)
        syncBusyFlag()
        val job = viewModelScope.launch(block = block)
        job.invokeOnCompletion {
            activeBusyOps.remove(opId)
            syncBusyFlag()
        }
        return job
    }

    private fun syncBusyFlag() {
        val busy = activeBusyOps.isNotEmpty()
        _uiState.update { state ->
            if (state.isBusy == busy) state else state.copy(isBusy = busy)
        }
    }

    private suspend inline fun <T> runIoResult(
        crossinline block: suspend () -> Result<T>,
    ): Result<T> = try {
        withContext(ioDispatcher) { block() }
    } catch (e: CancellationException) {
        throw e
    } catch (t: Throwable) {
        Result.failure(t)
    }

    private suspend inline fun <T> runIoNullable(
        crossinline block: () -> T?,
    ): T? = try {
        withContext(ioDispatcher) { block() }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        null
    }

    private fun buildRenderRequest(
        slot: EditorSlotState,
        metrics: DeviceMetrics,
        safeArea: RectBounds,
    ): RenderRequest? {
        val uri = slot.uriString?.takeIf { it.isNotBlank() } ?: return null
        val sourceSize = slot.sourceSize ?: return null
        return RenderRequest(
            uriString = uri,
            sourceSize = sourceSize,
            metrics = metrics,
            safeArea = safeArea,
            mode = slot.mode,
            transform = slot.transform,
            background = slot.background,
            blurBase = slot.blurBaseBitmap,
        )
    }

    private fun EditorUiState.activeSlotTarget(): ScreenTarget =
        if (isLinked) ScreenTarget.HOME else activeTab

    private fun EditorUiState.slotFor(target: ScreenTarget): EditorSlotState = when (target) {
        ScreenTarget.HOME -> homeSlot
        ScreenTarget.LOCK -> lockSlot
    }

    private fun EditorUiState.withSlot(target: ScreenTarget, slot: EditorSlotState): EditorUiState =
        when (target) {
            ScreenTarget.HOME -> copy(homeSlot = slot)
            ScreenTarget.LOCK -> copy(lockSlot = slot)
        }

    private fun EditorSlotState.clampedFor(
        metrics: DeviceMetrics,
        calibration: CalibrationConfig,
        target: ScreenTarget,
    ): EditorSlotState {
        val source = sourceSize ?: return this
        val safeArea = WallpaperGeometry.computeSafeArea(metrics, calibration, target)
        val clamped = WallpaperGeometry.clampTransform(
            transform = transform,
            source = source,
            metrics = metrics,
            safeArea = safeArea,
            mode = mode,
        )
        return if (clamped == transform) this else copy(transform = clamped)
    }

    private fun cancelSlotJobs(target: ScreenTarget) {
        loadJobChannel(target).cancel()
        blurJobChannel(target).cancel()
    }

    private fun cancelBlurJob(target: ScreenTarget) {
        blurJobChannel(target).cancel()
    }

    private fun cancelOverlayJob(target: ScreenTarget) {
        overlayJobChannel(target).cancel()
    }

    private fun loadJobChannel(target: ScreenTarget): GenerationJob = when (target) {
        ScreenTarget.HOME -> homeLoadChannel
        ScreenTarget.LOCK -> lockLoadChannel
    }

    private fun blurJobChannel(target: ScreenTarget): GenerationJob = when (target) {
        ScreenTarget.HOME -> homeBlurChannel
        ScreenTarget.LOCK -> lockBlurChannel
    }

    private fun overlayJobChannel(target: ScreenTarget): GenerationJob = when (target) {
        ScreenTarget.HOME -> homeOverlayChannel
        ScreenTarget.LOCK -> lockOverlayChannel
    }

    private fun sanitizeBlurIntensity(intensity: Float): Float =
        if (intensity.isFinite()) {
            intensity.coerceIn(MIN_BLUR_INTENSITY, MAX_BLUR_INTENSITY)
        } else {
            DEFAULT_BLUR_INTENSITY
        }

    private fun sanitizeCalibrationConfig(
        candidate: CalibrationConfig,
        fallback: CalibrationConfig,
    ): CalibrationConfig = CalibrationConfig(
        dockHeightDp = sanitizeNonNegative(candidate.dockHeightDp, fallback.dockHeightDp),
        dockBottomMarginDp = sanitizeNonNegative(candidate.dockBottomMarginDp, fallback.dockBottomMarginDp),
        lockClockTopDp = sanitizeNonNegative(candidate.lockClockTopDp, fallback.lockClockTopDp),
        lockClockHeightDp = sanitizeNonNegative(candidate.lockClockHeightDp, fallback.lockClockHeightDp),
        lockBottomInsetDp = sanitizeNonNegative(candidate.lockBottomInsetDp, fallback.lockBottomInsetDp),
    )

    private fun sanitizeNonNegative(value: Float, fallback: Float): Float =
        if (value.isFinite()) value.coerceAtLeast(0f) else fallback

    private fun safeRecycle(bitmap: Bitmap?, exclude: Bitmap? = null) {
        if (bitmap == null || bitmap === exclude) return
        runCatching {
            if (!bitmap.isRecycled) {
                bitmap.recycle()
            }
        }
    }

    private class GenerationJob {
        private var job: Job? = null
        private var generation: Long = 0L

        fun nextGeneration(): Long = ++generation

        fun isCurrent(gen: Long): Boolean = generation == gen

        fun isActive(): Boolean = job?.isActive == true

        fun replaceWith(newJob: Job) {
            val previous = job
            job = newJob
            previous?.cancel()
        }

        fun cancel() {
            ++generation
            job?.cancel()
            job = null
        }
    }

    private companion object {
        val DEFAULT_METRICS = DeviceMetrics(
            widthPx = 1080,
            heightPx = 2400,
            densityDpi = 420,
            density = 2.625f,
            statusBarPx = 96,
            navBarPx = 63,
        )
        const val MIN_PREVIEW_MAX_EDGE_PX = 1080
        const val PREVIEW_MAX_EDGE_CAP_PX = 2560
        const val OVERLAY_MAX_EDGE_CAP_PX = 2400
        const val MIN_BLUR_INTENSITY = 0.1f
        const val MAX_BLUR_INTENSITY = 1.0f
        const val DEFAULT_BLUR_INTENSITY = 0.5f
    }
}
