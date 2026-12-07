package com.lukaop.walldroid

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.IntentCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.layout.WindowMetricsCalculator
import com.lukaop.walldroid.data.SharedPreferencesCalibrationStore
import com.lukaop.walldroid.editor.EditorViewModel
import com.lukaop.walldroid.editor.IntentParser
import com.lukaop.walldroid.editor.UiMessage
import com.lukaop.walldroid.geometry.DeviceMetrics
import com.lukaop.walldroid.geometry.RectBounds
import com.lukaop.walldroid.geometry.ScreenTarget
import com.lukaop.walldroid.imaging.AndroidImageCodec
import com.lukaop.walldroid.imaging.AndroidWallpaperOutput
import com.lukaop.walldroid.imaging.ExportNaming
import com.lukaop.walldroid.imaging.WallpaperRenderer
import com.lukaop.walldroid.ui.EditorScreen
import com.lukaop.walldroid.ui.theme.WalldroidTheme

class MainActivity : ComponentActivity() {

    private val viewModel: EditorViewModel by viewModels {
        EditorViewModelFactory(applicationContext)
    }

    private val externalSnackbarMessage = mutableStateOf<UiMessage?>(null)

    private val pickWallpaperLauncher: ActivityResultLauncher<PickVisualMediaRequest> =
        registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            uri?.let { viewModel.loadImage(it.toString()) }
        }

    private val pickHomeScreenshotLauncher: ActivityResultLauncher<PickVisualMediaRequest> =
        registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            uri?.let { viewModel.importOverlayScreenshot(ScreenTarget.HOME, it.toString()) }
        }

    private val pickLockScreenshotLauncher: ActivityResultLauncher<PickVisualMediaRequest> =
        registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            uri?.let { viewModel.importOverlayScreenshot(ScreenTarget.LOCK, it.toString()) }
        }

    private val createDocumentLauncher: ActivityResultLauncher<String> =
        registerForActivityResult(ActivityResultContracts.CreateDocument(PNG_MIME_TYPE)) { uri ->
            if (uri == null) return@registerForActivityResult
            val outputStream = try {
                contentResolver.openOutputStream(uri)
            } catch (_: Exception) {
                null
            }
            if (outputStream == null) {
                externalSnackbarMessage.value = UiMessage.SAVE_ERROR
            } else {
                viewModel.saveActiveToStream(outputStream)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        configureDisplayCutoutMode()
        installDeviceMetricsListener()

        if (savedInstanceState == null) {
            handleIncomingIntent(intent)
        }

        setContent {
            WalldroidTheme {
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                val localMessage by externalSnackbarMessage

                LaunchedEffect(uiState.attachResultReady) {
                    if (uiState.attachResultReady) {
                        setResult(Activity.RESULT_OK)
                        viewModel.consumeAttachResult()
                    }
                }

                EditorScreen(
                    uiState = uiState,
                    externalSnackbarMessage = localMessage,
                    onSelectTab = viewModel::selectTab,
                    onToggleLinked = viewModel::toggleLinked,
                    onCycleOverlayMode = viewModel::cycleOverlayMode,
                    onPickWallpaper = {
                        launchImagePicker(
                            launcher = pickWallpaperLauncher,
                            errorFallback = UiMessage.IMAGE_LOAD_ERROR,
                        )
                    },
                    onSetFramingMode = viewModel::setFramingMode,
                    onTransformGesture = viewModel::onGestureTransform,
                    onDoubleTapReset = viewModel::onDoubleTapReset,
                    onSetBackgroundStyle = viewModel::setBackgroundStyle,
                    onUpdateCalibration = viewModel::updateCalibration,
                    onResetCalibration = viewModel::resetCalibration,
                    onImportOverlayScreenshot = { target ->
                        val launcher = when (target) {
                            ScreenTarget.HOME -> pickHomeScreenshotLauncher
                            ScreenTarget.LOCK -> pickLockScreenshotLauncher
                        }
                        launchImagePicker(
                            launcher = launcher,
                            errorFallback = UiMessage.OVERLAY_IMPORT_ERROR,
                        )
                    },
                    onRemoveOverlayScreenshot = viewModel::removeOverlayScreenshot,
                    onSetOverlayOpacity = viewModel::setOverlayOpacity,
                    onApplyWallpaper = viewModel::applyWallpaper,
                    onSaveToGallery = ::handleSaveToGallery,
                    onConsumeSnackbar = viewModel::consumeSnackbar,
                    onConsumeExternalSnackbar = { externalSnackbarMessage.value = null },
                )
            }
        }

        ViewCompat.requestApplyInsets(window.decorView)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun configureDisplayCutoutMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    private fun installDeviceMetricsListener() {
        ViewCompat.setOnApplyWindowInsetsListener(window.decorView) { view, insets ->
            updateDeviceMetricsFromInsets(insets)
            ViewCompat.onApplyWindowInsets(view, insets)
        }
        ViewCompat.getRootWindowInsets(window.decorView)?.let(::updateDeviceMetricsFromInsets)
    }

    private fun updateDeviceMetricsFromInsets(insets: WindowInsetsCompat) {
        val maxBounds = WindowMetricsCalculator.getOrCreate()
            .computeMaximumWindowMetrics(this)
            .bounds
        val displayMetrics = resources.displayMetrics
        val widthPx = maxBounds.width().takeIf { it > 0 } ?: displayMetrics.widthPixels
        val heightPx = maxBounds.height().takeIf { it > 0 } ?: displayMetrics.heightPixels

        val statusBarPx = maxOf(
            insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.statusBars()).top,
            insets.getInsets(WindowInsetsCompat.Type.statusBars()).top,
        )
        val navBarPx = maxOf(
            insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars()).bottom,
            insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom,
        )
        val cutoutRects = insets.displayCutout
            ?.boundingRects
            .orEmpty()
            .map { rect ->
                RectBounds(
                    left = rect.left.toFloat(),
                    top = rect.top.toFloat(),
                    right = rect.right.toFloat(),
                    bottom = rect.bottom.toFloat(),
                )
            }

        viewModel.updateDeviceMetrics(
            DeviceMetrics(
                widthPx = widthPx,
                heightPx = heightPx,
                densityDpi = displayMetrics.densityDpi,
                density = displayMetrics.density,
                statusBarPx = statusBarPx,
                navBarPx = navBarPx,
                cutoutRects = cutoutRects,
            ),
        )
    }

    private fun handleIncomingIntent(incomingIntent: Intent?) {
        if (incomingIntent == null) return
        val streamUri = IntentCompat.getParcelableExtra(
            incomingIntent,
            Intent.EXTRA_STREAM,
            Uri::class.java,
        )
        val entry = IntentParser.parse(
            action = incomingIntent.action,
            type = incomingIntent.type,
            dataUri = incomingIntent.data?.toString(),
            streamUri = streamUri?.toString(),
        )
        viewModel.handleExternalEntry(entry)
    }

    private fun launchImagePicker(
        launcher: ActivityResultLauncher<PickVisualMediaRequest>,
        errorFallback: UiMessage,
    ) {
        try {
            launcher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
            )
        } catch (_: ActivityNotFoundException) {
            externalSnackbarMessage.value = errorFallback
        }
    }

    private fun handleSaveToGallery() {
        val state = viewModel.uiState.value
        if (state.isBusy) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            viewModel.saveActiveToMediaStore()
        } else {
            if (state.displayedSlot.uriString.isNullOrBlank()) {
                externalSnackbarMessage.value = UiMessage.MISSING_IMAGE
                return
            }
            val suggestedFileName = ExportNaming.buildExportFileName(
                target = state.activeTab,
                epochMillis = System.currentTimeMillis(),
            )
            try {
                createDocumentLauncher.launch(suggestedFileName)
            } catch (_: ActivityNotFoundException) {
                externalSnackbarMessage.value = UiMessage.SAVE_ERROR
            }
        }
    }

    private class EditorViewModelFactory(
        private val appContext: Context,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(EditorViewModel::class.java)) {
                "Unsupported ViewModel class: ${modelClass.name}"
            }
            val calibrationStore = SharedPreferencesCalibrationStore(appContext)
            val imageCodec = AndroidImageCodec(appContext)
            val renderer = WallpaperRenderer(imageCodec)
            val wallpaperOutput = AndroidWallpaperOutput(appContext, imageCodec, renderer)
            return EditorViewModel(
                calibrationStorage = calibrationStore,
                imageCodec = imageCodec,
                wallpaperOutput = wallpaperOutput,
            ) as T
        }
    }

    private companion object {
        const val PNG_MIME_TYPE = "image/png"
    }
}
