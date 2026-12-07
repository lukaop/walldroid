package com.lukaop.walldroid.editor

import android.graphics.Bitmap
import com.lukaop.walldroid.data.PersistedCalibration
import com.lukaop.walldroid.geometry.DeviceMetrics
import com.lukaop.walldroid.geometry.FramingMode
import com.lukaop.walldroid.geometry.RectBounds
import com.lukaop.walldroid.geometry.ScreenTarget
import com.lukaop.walldroid.geometry.SizeF
import com.lukaop.walldroid.geometry.TransformState
import com.lukaop.walldroid.geometry.WallpaperGeometry
import com.lukaop.walldroid.imaging.BackgroundStyle

enum class OverlayMode {
    SIMULATED,
    SCREENSHOT,
    HIDDEN,
}

sealed interface UiMessage {
    data object IMAGE_LOAD_ERROR : UiMessage
    data object MISSING_IMAGE : UiMessage
    data object MISSING_IMAGE_FOR_OTHER_SCREEN : UiMessage
    data object WALLPAPER_APPLIED_HOME : UiMessage
    data object WALLPAPER_APPLIED_LOCK : UiMessage
    data object WALLPAPER_APPLIED_BOTH : UiMessage
    data object WALLPAPER_APPLY_ERROR : UiMessage
    data object SAVED_TO_GALLERY : UiMessage
    data object SAVE_ERROR : UiMessage
    data object OVERLAY_IMPORT_ERROR : UiMessage
}

data class EditorSlotState(
    val uriString: String? = null,
    val previewBitmap: Bitmap? = null,
    val blurBaseBitmap: Bitmap? = null,
    val blurredBackgroundBitmap: Bitmap? = null,
    val sourceSize: SizeF? = null,
    val dominantColor: Int = 0xFF1A1A1E.toInt(),
    val mode: FramingMode = FramingMode.FILL_SCREEN,
    val transform: TransformState = TransformState(),
    val background: BackgroundStyle = BackgroundStyle.Blur(0.5f),
    val isAutoSolidColor: Boolean = false,
)

data class EditorUiState(
    val metrics: DeviceMetrics,
    val calibration: PersistedCalibration,
    val activeTab: ScreenTarget = ScreenTarget.HOME,
    val isLinked: Boolean = true,
    val overlayMode: OverlayMode = OverlayMode.SIMULATED,
    val homeSlot: EditorSlotState = EditorSlotState(),
    val lockSlot: EditorSlotState = EditorSlotState(),
    val homeScreenshotBitmap: Bitmap? = null,
    val lockScreenshotBitmap: Bitmap? = null,
    val isBusy: Boolean = false,
    val launchedFromAttachData: Boolean = false,
    val attachResultReady: Boolean = false,
    val snackbarMessage: UiMessage? = null,
) {
    val displayedSlot: EditorSlotState
        get() = if (isLinked || activeTab == ScreenTarget.HOME) homeSlot else lockSlot

    val effectiveSafeArea: RectBounds
        get() = WallpaperGeometry.computeSafeArea(
            metrics = metrics,
            calibration = calibration.config,
            target = if (isLinked) ScreenTarget.HOME else activeTab,
        )

    val showLinkedLockHint: Boolean
        get() = isLinked &&
            activeTab == ScreenTarget.LOCK &&
            displayedSlot.mode == FramingMode.FIT_SAFE_AREA &&
            displayedSlot.uriString != null

    val activeScreenshotBitmap: Bitmap?
        get() = when (activeTab) {
            ScreenTarget.HOME -> homeScreenshotBitmap
            ScreenTarget.LOCK -> lockScreenshotBitmap
        }

    val activeScreenshotOpacity: Float
        get() = when (activeTab) {
            ScreenTarget.HOME -> calibration.homeOverlayOpacity
            ScreenTarget.LOCK -> calibration.lockOverlayOpacity
        }
}
