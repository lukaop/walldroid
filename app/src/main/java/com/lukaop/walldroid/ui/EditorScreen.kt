package com.lukaop.walldroid.ui

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lukaop.walldroid.R
import com.lukaop.walldroid.editor.EditorUiState
import com.lukaop.walldroid.editor.OverlayMode
import com.lukaop.walldroid.editor.UiMessage
import com.lukaop.walldroid.geometry.CalibrationConfig
import com.lukaop.walldroid.geometry.FramingMode
import com.lukaop.walldroid.geometry.ScreenTarget
import com.lukaop.walldroid.geometry.WallpaperGeometry
import com.lukaop.walldroid.imaging.ApplyScope
import com.lukaop.walldroid.imaging.BackgroundStyle
import com.lukaop.walldroid.ui.canvas.PreviewOverlay
import com.lukaop.walldroid.ui.canvas.WallpaperCanvas
import com.lukaop.walldroid.ui.sheets.ApplySheet
import com.lukaop.walldroid.ui.sheets.BackgroundSheet
import com.lukaop.walldroid.ui.sheets.CalibrationSheet
import kotlinx.coroutines.launch

private enum class ActiveSheet {
    NONE,
    CALIBRATION,
    BACKGROUND,
    APPLY,
}

@Composable
fun EditorScreen(
    uiState: EditorUiState,
    externalSnackbarMessage: UiMessage?,
    onSelectTab: (ScreenTarget) -> Unit,
    onToggleLinked: () -> Unit,
    onCycleOverlayMode: () -> Unit,
    onPickWallpaper: () -> Unit,
    onSetFramingMode: (FramingMode) -> Unit,
    onTransformGesture: (zoomDelta: Float, panX: Float, panY: Float, focalX: Float?, focalY: Float?) -> Unit,
    onDoubleTapReset: () -> Unit,
    onSetBackgroundStyle: (BackgroundStyle, Boolean) -> Unit,
    onUpdateCalibration: ((CalibrationConfig) -> CalibrationConfig) -> Unit,
    onResetCalibration: () -> Unit,
    onImportOverlayScreenshot: (ScreenTarget) -> Unit,
    onRemoveOverlayScreenshot: (ScreenTarget) -> Unit,
    onSetOverlayOpacity: (ScreenTarget, Float) -> Unit,
    onApplyWallpaper: (ApplyScope) -> Unit,
    onSaveToGallery: () -> Unit,
    onConsumeSnackbar: () -> Unit,
    onConsumeExternalSnackbar: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val calibrationSnackbarHostState = remember { SnackbarHostState() }
    val snackbarScope = rememberCoroutineScope()

    var isHudVisible by remember { mutableStateOf(true) }
    var isGesturing by remember { mutableStateOf(false) }
    var showFramingRow by remember { mutableStateOf(false) }
    var activeSheet by remember { mutableStateOf(ActiveSheet.NONE) }
    var awaitingApplyResult by remember { mutableStateOf(false) }

    val displayedSlot = uiState.displayedSlot
    val hasDisplayedImage = displayedSlot.uriString != null
    val hasAnyImage = uiState.homeSlot.uriString != null || uiState.lockSlot.uriString != null
    val isFitMode = displayedSlot.mode != FramingMode.FILL_SCREEN

    LaunchedEffect(hasDisplayedImage) {
        if (hasDisplayedImage) {
            isHudVisible = true
        } else {
            showFramingRow = false
            isGesturing = false
        }
    }

    val activeMessage = uiState.snackbarMessage ?: externalSnackbarMessage
    val localizedActiveMessage = activeMessage?.let { stringResource(it.toStringRes()) }
    LaunchedEffect(uiState.snackbarMessage, externalSnackbarMessage) {
        val message = activeMessage ?: return@LaunchedEffect
        val localizedText = localizedActiveMessage ?: return@LaunchedEffect
        val isViewModelMessage = uiState.snackbarMessage == message
        val showInCalibrationSheet = activeSheet == ActiveSheet.CALIBRATION

        if (activeSheet == ActiveSheet.APPLY && awaitingApplyResult) {
            activeSheet = ActiveSheet.NONE
            awaitingApplyResult = false
        }

        if (isViewModelMessage) {
            onConsumeSnackbar()
        } else {
            onConsumeExternalSnackbar()
        }

        val targetHostState = if (showInCalibrationSheet) {
            calibrationSnackbarHostState
        } else {
            snackbarHostState
        }
        snackbarScope.launch {
            targetHostState.currentSnackbarData?.dismiss()
            targetHostState.showSnackbar(
                message = localizedText,
                duration = SnackbarDuration.Short,
            )
        }
    }

    val hudAlpha by animateFloatAsState(
        targetValue = if (isGesturing) 0.15f else 1f,
        animationSpec = tween(durationMillis = 150),
        label = "hudAlpha",
    )

    val isCalibrating = activeSheet == ActiveSheet.CALIBRATION
    val showHud = isHudVisible && !isCalibrating

    Box(modifier = modifier.fillMaxSize()) {
        // Layer 1: 1:1 interactive wallpaper canvas
        WallpaperCanvas(
            slot = displayedSlot,
            metrics = uiState.metrics,
            safeArea = uiState.effectiveSafeArea,
            onTransformGesture = onTransformGesture,
            onDoubleTap = onDoubleTapReset,
            onSingleTap = {
                if (hasDisplayedImage) {
                    isHudVisible = !isHudVisible
                    if (!isHudVisible) {
                        showFramingRow = false
                    }
                }
            },
            onGestureActiveChanged = { gesturing ->
                isGesturing = gesturing && hasDisplayedImage
                if (gesturing && hasDisplayedImage) {
                    showFramingRow = false
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        // Layer 2: Non-exported preview overlay (status bar, cutouts, dock/clock, screenshot)
        val effectiveOverlayMode = if (
            isCalibrating && uiState.overlayMode == OverlayMode.HIDDEN
        ) {
            if (uiState.activeScreenshotBitmap != null) {
                OverlayMode.SCREENSHOT
            } else {
                OverlayMode.SIMULATED
            }
        } else {
            uiState.overlayMode
        }
        val overlaySafeArea = if (isCalibrating) {
            WallpaperGeometry.computeSafeArea(
                metrics = uiState.metrics,
                calibration = uiState.calibration.config,
                target = uiState.activeTab,
            )
        } else {
            uiState.effectiveSafeArea
        }
        PreviewOverlay(
            metrics = uiState.metrics,
            calibration = uiState.calibration.config,
            activeTab = uiState.activeTab,
            overlayMode = effectiveOverlayMode,
            framingMode = displayedSlot.mode,
            safeArea = overlaySafeArea,
            screenshotBitmap = uiState.activeScreenshotBitmap,
            screenshotOpacity = uiState.activeScreenshotOpacity,
            isGesturing = isGesturing,
            isCalibrating = isCalibrating,
            modifier = Modifier.fillMaxSize(),
        )

        // Layer 3: Centered empty-state card when active slot has no image
        AnimatedVisibility(
            visible = !hasDisplayedImage && activeSheet != ActiveSheet.CALIBRATION,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 28.dp),
        ) {
            EmptyStateCard(
                isBusy = uiState.isBusy,
                onChooseImage = onPickWallpaper,
                onCalibrate = {
                    showFramingRow = false
                    activeSheet = ActiveSheet.CALIBRATION
                },
            )
        }

        // Layer 4: Floating HUD (top pill + contextual hint, bottom framing row + bottom pill)
        AnimatedVisibility(
            visible = showHud,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(150)),
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = hudAlpha },
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Top floating pill + contextual linked-lock hint
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(top = 8.dp, start = 12.dp, end = 12.dp),
                ) {
                    TopFloatingPill(
                        activeTab = uiState.activeTab,
                        isLinked = uiState.isLinked,
                        overlayMode = uiState.overlayMode,
                        isBusy = uiState.isBusy,
                        onSelectTab = onSelectTab,
                        onToggleLinked = onToggleLinked,
                        onCycleOverlayMode = onCycleOverlayMode,
                    )

                    AnimatedVisibility(
                        visible = uiState.showLinkedLockHint,
                        enter = fadeIn(tween(150)),
                        exit = fadeOut(tween(120)),
                    ) {
                        LinkedLockHintChip(
                            enabled = !uiState.isBusy,
                            onUnlink = onToggleLinked,
                        )
                    }
                }

                // Bottom floating framing selector + bottom action pill
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(bottom = 12.dp, start = 12.dp, end = 12.dp),
                ) {
                    AnimatedVisibility(
                        visible = showFramingRow && hasDisplayedImage,
                        enter = fadeIn(tween(150)) + slideInVertically(tween(150)) { it / 2 },
                        exit = fadeOut(tween(120)) + slideOutVertically(tween(120)) { it / 2 },
                    ) {
                        FramingModeRow(
                            selectedMode = displayedSlot.mode,
                            enabled = !uiState.isBusy,
                            onSelectMode = onSetFramingMode,
                        )
                    }

                    BottomFloatingPill(
                        hasDisplayedImage = hasDisplayedImage,
                        hasAnyImage = hasAnyImage,
                        isFitMode = isFitMode,
                        isFramingOpen = showFramingRow,
                        isBusy = uiState.isBusy,
                        onPickWallpaper = {
                            showFramingRow = false
                            onPickWallpaper()
                        },
                        onToggleFraming = { showFramingRow = !showFramingRow },
                        onOpenBackground = {
                            showFramingRow = false
                            activeSheet = ActiveSheet.BACKGROUND
                        },
                        onOpenCalibration = {
                            showFramingRow = false
                            activeSheet = ActiveSheet.CALIBRATION
                        },
                        onOpenApply = {
                            showFramingRow = false
                            awaitingApplyResult = false
                            activeSheet = ActiveSheet.APPLY
                        },
                    )
                }
            }
        }

        // Subtle busy pill when decoding photo or importing overlay screenshot
        AnimatedVisibility(
            visible = uiState.isBusy && activeSheet != ActiveSheet.APPLY,
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(120)),
            modifier = Modifier
                .align(Alignment.Center)
                .padding(16.dp),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f),
                shape = CircleShape,
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
                shadowElevation = 6.dp,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .padding(14.dp)
                        .size(28.dp),
                    strokeWidth = 3.dp,
                )
            }
        }

        // SnackbarHost floating cleanly above the bottom HUD pill
        val snackbarBottomOffset = when {
            !showHud -> 16.dp
            showFramingRow && hasDisplayedImage -> 144.dp
            else -> 88.dp
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, bottom = snackbarBottomOffset),
        ) { data ->
            Snackbar(
                snackbarData = data,
                containerColor = MaterialTheme.colorScheme.inverseSurface,
                contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                shape = RoundedCornerShape(14.dp),
            )
        }
    }

    when (activeSheet) {
        ActiveSheet.NONE -> Unit

        ActiveSheet.CALIBRATION -> {
            CalibrationSheet(
                metrics = uiState.metrics,
                calibration = uiState.calibration,
                activeTab = uiState.activeTab,
                isBusy = uiState.isBusy,
                onSelectTab = onSelectTab,
                onUpdateCalibration = onUpdateCalibration,
                onImportScreenshot = onImportOverlayScreenshot,
                onRemoveScreenshot = onRemoveOverlayScreenshot,
                onSetOverlayOpacity = onSetOverlayOpacity,
                onReset = onResetCalibration,
                onDismiss = {
                    calibrationSnackbarHostState.currentSnackbarData?.dismiss()
                    activeSheet = ActiveSheet.NONE
                },
                snackbarHostState = calibrationSnackbarHostState,
            )
        }

        ActiveSheet.BACKGROUND -> {
            BackgroundSheet(
                currentStyle = displayedSlot.background,
                isAutoSolidColor = displayedSlot.isAutoSolidColor,
                dominantColor = displayedSlot.dominantColor,
                framingMode = displayedSlot.mode,
                onSelectBackground = onSetBackgroundStyle,
                onDismiss = { activeSheet = ActiveSheet.NONE },
            )
        }

        ActiveSheet.APPLY -> {
            ApplySheet(
                activeTab = uiState.activeTab,
                isLinked = uiState.isLinked,
                isBusy = uiState.isBusy,
                onApply = { scope ->
                    awaitingApplyResult = true
                    onApplyWallpaper(scope)
                },
                onSaveToGallery = {
                    awaitingApplyResult = true
                    onSaveToGallery()
                },
                onDismiss = {
                    awaitingApplyResult = false
                    activeSheet = ActiveSheet.NONE
                },
            )
        }
    }
}

@Composable
private fun EmptyStateCard(
    isBusy: Boolean,
    onChooseImage: () -> Unit,
    onCalibrate: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.90f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
        shadowElevation = 8.dp,
        modifier = Modifier.widthIn(max = 320.dp),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 24.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Wallpaper,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(26.dp),
                )
            }
            Text(
                text = stringResource(R.string.empty_state_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
            Text(
                text = stringResource(R.string.empty_state_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Button(
                onClick = onChooseImage,
                enabled = !isBusy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Rounded.AddPhotoAlternate,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = stringResource(R.string.action_choose_image))
            }
            OutlinedButton(
                onClick = onCalibrate,
                enabled = !isBusy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = stringResource(R.string.action_calibrate))
            }
        }
    }
}

@Composable
private fun TopFloatingPill(
    activeTab: ScreenTarget,
    isLinked: Boolean,
    overlayMode: OverlayMode,
    isBusy: Boolean,
    onSelectTab: (ScreenTarget) -> Unit,
    onToggleLinked: () -> Unit,
    onCycleOverlayMode: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.88f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
        shadowElevation = 6.dp,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier
                .widthIn(max = 420.dp)
                .padding(horizontal = 6.dp, vertical = 4.dp),
        ) {
            TabPillChip(
                label = stringResource(R.string.tab_home),
                selected = activeTab == ScreenTarget.HOME,
                onClick = { onSelectTab(ScreenTarget.HOME) },
                modifier = Modifier.weight(1f, fill = false),
            )
            TabPillChip(
                label = stringResource(R.string.tab_lock),
                selected = activeTab == ScreenTarget.LOCK,
                onClick = { onSelectTab(ScreenTarget.LOCK) },
                modifier = Modifier.weight(1f, fill = false),
            )

            Box(
                modifier = Modifier
                    .padding(horizontal = 4.dp)
                    .width(1.dp)
                    .height(22.dp)
                    .background(Color.White.copy(alpha = 0.14f)),
            )

            IconButton(
                onClick = onToggleLinked,
                enabled = !isBusy,
                modifier = Modifier.size(40.dp),
            ) {
                Icon(
                    imageVector = if (isLinked) Icons.Rounded.Link else Icons.Rounded.LinkOff,
                    contentDescription = stringResource(
                        if (isLinked) R.string.cd_unlink_screens else R.string.cd_link_screens,
                    ),
                    tint = if (isLinked) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(20.dp),
                )
            }

            val overlayIcon = when (overlayMode) {
                OverlayMode.SIMULATED -> Icons.Rounded.Layers
                OverlayMode.SCREENSHOT -> Icons.Rounded.Image
                OverlayMode.HIDDEN -> Icons.Rounded.VisibilityOff
            }
            val overlayCd = when (overlayMode) {
                OverlayMode.SIMULATED -> R.string.cd_overlay_simulated
                OverlayMode.SCREENSHOT -> R.string.cd_overlay_screenshot
                OverlayMode.HIDDEN -> R.string.cd_overlay_hidden
            }
            val overlayTint = when (overlayMode) {
                OverlayMode.SIMULATED -> MaterialTheme.colorScheme.onSurface
                OverlayMode.SCREENSHOT -> MaterialTheme.colorScheme.primary
                OverlayMode.HIDDEN -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
            }

            IconButton(
                onClick = onCycleOverlayMode,
                modifier = Modifier.size(40.dp),
            ) {
                Icon(
                    imageVector = overlayIcon,
                    contentDescription = stringResource(overlayCd),
                    tint = overlayTint,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun TabPillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        Color.Transparent
    }
    val contentColor = if (selected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(containerColor)
            .semantics { this.selected = selected }
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = contentColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun LinkedLockHintChip(
    enabled: Boolean,
    onUnlink: () -> Unit,
) {
    Surface(
        onClick = onUnlink,
        enabled = enabled,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        shadowElevation = 4.dp,
        modifier = Modifier.widthIn(max = 380.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Text(
                text = stringResource(R.string.hint_linked_lock_safe_area),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                shape = RoundedCornerShape(50),
            ) {
                Text(
                    text = stringResource(R.string.action_unlink),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun FramingModeRow(
    selectedMode: FramingMode,
    enabled: Boolean,
    onSelectMode: (FramingMode) -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
        shadowElevation = 6.dp,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 6.dp, vertical = 4.dp),
        ) {
            FramingChip(
                label = stringResource(R.string.framing_fill_screen),
                selected = selectedMode == FramingMode.FILL_SCREEN,
                enabled = enabled,
                onClick = { onSelectMode(FramingMode.FILL_SCREEN) },
            )
            FramingChip(
                label = stringResource(R.string.framing_fit_screen),
                selected = selectedMode == FramingMode.FIT_SCREEN,
                enabled = enabled,
                onClick = { onSelectMode(FramingMode.FIT_SCREEN) },
            )
            FramingChip(
                label = stringResource(R.string.framing_fit_safe_area),
                selected = selectedMode == FramingMode.FIT_SAFE_AREA,
                enabled = enabled,
                onClick = { onSelectMode(FramingMode.FIT_SAFE_AREA) },
            )
        }
    }
}

@Composable
private fun FramingChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val bg = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
    val fg = if (selected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .semantics { this.selected = selected }
            .clickable(enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = fg,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun BottomFloatingPill(
    hasDisplayedImage: Boolean,
    hasAnyImage: Boolean,
    isFitMode: Boolean,
    isFramingOpen: Boolean,
    isBusy: Boolean,
    onPickWallpaper: () -> Unit,
    onToggleFraming: () -> Unit,
    onOpenBackground: () -> Unit,
    onOpenCalibration: () -> Unit,
    onOpenApply: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.90f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(28.dp),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
        shadowElevation = 8.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(PaddingValues(horizontal = 6.dp, vertical = 6.dp)),
        ) {
            BottomHudAction(
                icon = Icons.Rounded.AddPhotoAlternate,
                label = stringResource(R.string.action_photo),
                enabled = !isBusy,
                highlighted = false,
                onClick = onPickWallpaper,
                modifier = Modifier.weight(1f),
            )
            BottomHudAction(
                icon = Icons.Rounded.AspectRatio,
                label = stringResource(R.string.action_framing),
                enabled = hasDisplayedImage && !isBusy,
                highlighted = isFramingOpen || isFitMode,
                onClick = onToggleFraming,
                modifier = Modifier.weight(1f),
            )
            BottomHudAction(
                icon = Icons.Rounded.BlurOn,
                label = stringResource(R.string.action_background),
                enabled = hasDisplayedImage && !isBusy,
                highlighted = hasDisplayedImage && isFitMode,
                onClick = onOpenBackground,
                modifier = Modifier.weight(1f),
            )
            BottomHudAction(
                icon = Icons.Rounded.Tune,
                label = stringResource(R.string.action_calibrate),
                enabled = !isBusy,
                highlighted = false,
                onClick = onOpenCalibration,
                modifier = Modifier.weight(1f),
            )
            BottomHudAction(
                icon = Icons.Rounded.Check,
                label = stringResource(R.string.action_apply),
                enabled = hasAnyImage && !isBusy,
                highlighted = hasAnyImage,
                onClick = onOpenApply,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun BottomHudAction(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    highlighted: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val contentTint = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
        highlighted -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurface
    }
    val containerTint = if (enabled && highlighted) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
    } else {
        Color.Transparent
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(containerTint)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 8.dp)
            .alpha(if (enabled) 1f else 0.65f),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentTint,
            modifier = Modifier.size(21.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = contentTint,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@StringRes
private fun UiMessage.toStringRes(): Int = when (this) {
    UiMessage.IMAGE_LOAD_ERROR -> R.string.msg_image_load_error
    UiMessage.MISSING_IMAGE -> R.string.msg_missing_image
    UiMessage.MISSING_IMAGE_FOR_OTHER_SCREEN -> R.string.msg_missing_image_other_screen
    UiMessage.WALLPAPER_APPLIED_HOME -> R.string.msg_wallpaper_applied_home
    UiMessage.WALLPAPER_APPLIED_LOCK -> R.string.msg_wallpaper_applied_lock
    UiMessage.WALLPAPER_APPLIED_BOTH -> R.string.msg_wallpaper_applied_both
    UiMessage.WALLPAPER_APPLY_ERROR -> R.string.msg_wallpaper_apply_error
    UiMessage.SAVED_TO_GALLERY -> R.string.msg_saved_to_gallery
    UiMessage.SAVE_ERROR -> R.string.msg_save_error
    UiMessage.OVERLAY_IMPORT_ERROR -> R.string.msg_overlay_import_error
}
