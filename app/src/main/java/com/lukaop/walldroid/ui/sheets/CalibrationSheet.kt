package com.lukaop.walldroid.ui.sheets

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lukaop.walldroid.R
import com.lukaop.walldroid.data.MAX_OVERLAY_OPACITY
import com.lukaop.walldroid.data.MIN_OVERLAY_OPACITY
import com.lukaop.walldroid.data.PersistedCalibration
import com.lukaop.walldroid.geometry.CalibrationConfig
import com.lukaop.walldroid.geometry.DeviceMetrics
import com.lukaop.walldroid.geometry.ScreenTarget
import kotlin.math.roundToInt

private val CALIBRATION_SCRIM_COLOR = Color.Black.copy(alpha = 0.25f)
private const val SHEET_RESTING_ALPHA = 0.92f
private const val SHEET_DRAGGING_ALPHA = 0.08f
private const val NON_ACTIVE_ROW_DRAGGING_ALPHA = 0.10f

private enum class CalibrationSliderId {
    DOCK_HEIGHT,
    DOCK_BOTTOM_MARGIN,
    LOCK_CLOCK_TOP,
    LOCK_CLOCK_HEIGHT,
    LOCK_BOTTOM_INSET,
    OVERLAY_OPACITY,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalibrationSheet(
    metrics: DeviceMetrics,
    calibration: PersistedCalibration,
    activeTab: ScreenTarget,
    isBusy: Boolean,
    onSelectTab: (ScreenTarget) -> Unit,
    onUpdateCalibration: ((CalibrationConfig) -> CalibrationConfig) -> Unit,
    onImportScreenshot: (ScreenTarget) -> Unit,
    onRemoveScreenshot: (ScreenTarget) -> Unit,
    onSetOverlayOpacity: (ScreenTarget, Float) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    val safeDensity = if (metrics.density.isFinite()) metrics.density.coerceAtLeast(0.5f) else 1f
    val statusDp = (metrics.statusBarPx / safeDensity).roundToInt()
    val navDp = (metrics.navBarPx / safeDensity).roundToInt()

    var activeDraggingSlider by remember { mutableStateOf<CalibrationSliderId?>(null) }
    val activeHasScreenshot = when (activeTab) {
        ScreenTarget.HOME -> calibration.homeScreenshotPath != null
        ScreenTarget.LOCK -> calibration.lockScreenshotPath != null
    }
    LaunchedEffect(activeTab, isBusy) {
        activeDraggingSlider = null
    }
    LaunchedEffect(activeHasScreenshot) {
        if (!activeHasScreenshot && activeDraggingSlider == CalibrationSliderId.OVERLAY_OPACITY) {
            activeDraggingSlider = null
        }
    }

    val isDraggingSlider = activeDraggingSlider != null
    val containerAlpha by animateFloatAsState(
        targetValue = if (isDraggingSlider) SHEET_DRAGGING_ALPHA else SHEET_RESTING_ALPHA,
        animationSpec = tween(durationMillis = 150),
        label = "calibrationContainerAlpha",
    )
    val scrimColor by animateColorAsState(
        targetValue = if (isDraggingSlider) Color.Transparent else CALIBRATION_SCRIM_COLOR,
        animationSpec = tween(durationMillis = 150),
        label = "calibrationScrimColor",
    )
    val nonActiveAlpha by animateFloatAsState(
        targetValue = if (isDraggingSlider) NON_ACTIVE_ROW_DRAGGING_ALPHA else 1f,
        animationSpec = tween(durationMillis = 150),
        label = "calibrationNonActiveAlpha",
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        scrimColor = scrimColor,
        containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = containerAlpha),
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = {
            BottomSheetDefaults.DragHandle(
                modifier = Modifier.graphicsLayer { alpha = nonActiveAlpha },
            )
        },
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer { alpha = nonActiveAlpha },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.sheet_calibration_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    TextButton(
                        onClick = onReset,
                        enabled = !isBusy,
                        contentPadding = ButtonDefaults.TextButtonContentPadding,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RestartAlt,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = stringResource(R.string.calibration_reset_defaults))
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer { alpha = nonActiveAlpha },
                ) {
                    Text(
                        text = stringResource(
                            R.string.calibration_device_summary,
                            metrics.widthPx,
                            metrics.heightPx,
                            metrics.densityDpi,
                            statusDp,
                            navDp,
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    )
                }

                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer { alpha = nonActiveAlpha },
                ) {
                    SegmentedButton(
                        selected = activeTab == ScreenTarget.HOME,
                        onClick = { onSelectTab(ScreenTarget.HOME) },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    ) {
                        Text(
                            text = stringResource(R.string.tab_home),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    SegmentedButton(
                        selected = activeTab == ScreenTarget.LOCK,
                        onClick = { onSelectTab(ScreenTarget.LOCK) },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    ) {
                        Text(
                            text = stringResource(R.string.calibration_tab_lock),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                when (activeTab) {
                    ScreenTarget.HOME -> {
                        HomeCalibrationSection(
                            calibration = calibration,
                            isBusy = isBusy,
                            activeDraggingSlider = activeDraggingSlider,
                            nonActiveAlpha = nonActiveAlpha,
                            onSliderDragStart = { activeDraggingSlider = it },
                            onSliderDragFinish = { activeDraggingSlider = null },
                            onUpdateCalibration = onUpdateCalibration,
                            onImportScreenshot = { onImportScreenshot(ScreenTarget.HOME) },
                            onRemoveScreenshot = { onRemoveScreenshot(ScreenTarget.HOME) },
                            onSetOverlayOpacity = { opacity ->
                                onSetOverlayOpacity(ScreenTarget.HOME, opacity)
                            },
                        )
                    }

                    ScreenTarget.LOCK -> {
                        LockCalibrationSection(
                            calibration = calibration,
                            isBusy = isBusy,
                            activeDraggingSlider = activeDraggingSlider,
                            nonActiveAlpha = nonActiveAlpha,
                            onSliderDragStart = { activeDraggingSlider = it },
                            onSliderDragFinish = { activeDraggingSlider = null },
                            onUpdateCalibration = onUpdateCalibration,
                            onImportScreenshot = { onImportScreenshot(ScreenTarget.LOCK) },
                            onRemoveScreenshot = { onRemoveScreenshot(ScreenTarget.LOCK) },
                            onSetOverlayOpacity = { opacity ->
                                onSetOverlayOpacity(ScreenTarget.LOCK, opacity)
                            },
                        )
                    }
                }
            }

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = MaterialTheme.colorScheme.inverseSurface,
                    contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                    shape = RoundedCornerShape(14.dp),
                )
            }
        }
    }
}

private fun rowAlphaForSlider(
    sliderId: CalibrationSliderId,
    activeDraggingSlider: CalibrationSliderId?,
    nonActiveAlpha: Float,
): Float = if (activeDraggingSlider == null || activeDraggingSlider == sliderId) 1f else nonActiveAlpha

@Composable
private fun HomeCalibrationSection(
    calibration: PersistedCalibration,
    isBusy: Boolean,
    activeDraggingSlider: CalibrationSliderId?,
    nonActiveAlpha: Float,
    onSliderDragStart: (CalibrationSliderId) -> Unit,
    onSliderDragFinish: () -> Unit,
    onUpdateCalibration: ((CalibrationConfig) -> CalibrationConfig) -> Unit,
    onImportScreenshot: () -> Unit,
    onRemoveScreenshot: () -> Unit,
    onSetOverlayOpacity: (Float) -> Unit,
) {
    val config = calibration.config
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DpCalibrationSlider(
            label = stringResource(R.string.calibration_dock_height),
            valueDp = config.dockHeightDp,
            valueRange = 40f..180f,
            rowAlpha = rowAlphaForSlider(
                sliderId = CalibrationSliderId.DOCK_HEIGHT,
                activeDraggingSlider = activeDraggingSlider,
                nonActiveAlpha = nonActiveAlpha,
            ),
            onDragStart = { onSliderDragStart(CalibrationSliderId.DOCK_HEIGHT) },
            onDragFinish = onSliderDragFinish,
            onValueChange = { newValue ->
                if (newValue != config.dockHeightDp) {
                    onUpdateCalibration { current -> current.copy(dockHeightDp = newValue) }
                }
            },
        )
        DpCalibrationSlider(
            label = stringResource(R.string.calibration_dock_bottom_margin),
            valueDp = config.dockBottomMarginDp,
            valueRange = 0f..140f,
            rowAlpha = rowAlphaForSlider(
                sliderId = CalibrationSliderId.DOCK_BOTTOM_MARGIN,
                activeDraggingSlider = activeDraggingSlider,
                nonActiveAlpha = nonActiveAlpha,
            ),
            onDragStart = { onSliderDragStart(CalibrationSliderId.DOCK_BOTTOM_MARGIN) },
            onDragFinish = onSliderDragFinish,
            onValueChange = { newValue ->
                if (newValue != config.dockBottomMarginDp) {
                    onUpdateCalibration { current -> current.copy(dockBottomMarginDp = newValue) }
                }
            },
        )

        HorizontalDivider(
            modifier = Modifier
                .padding(vertical = 4.dp)
                .graphicsLayer { alpha = nonActiveAlpha },
            color = MaterialTheme.colorScheme.outlineVariant,
        )

        ScreenshotOverlayControls(
            hasScreenshot = calibration.homeScreenshotPath != null,
            opacity = calibration.homeOverlayOpacity,
            isBusy = isBusy,
            nonActiveAlpha = nonActiveAlpha,
            opacityRowAlpha = rowAlphaForSlider(
                sliderId = CalibrationSliderId.OVERLAY_OPACITY,
                activeDraggingSlider = activeDraggingSlider,
                nonActiveAlpha = nonActiveAlpha,
            ),
            onOpacityDragStart = { onSliderDragStart(CalibrationSliderId.OVERLAY_OPACITY) },
            onOpacityDragFinish = onSliderDragFinish,
            onImportScreenshot = onImportScreenshot,
            onRemoveScreenshot = onRemoveScreenshot,
            onSetOverlayOpacity = onSetOverlayOpacity,
        )
    }
}

@Composable
private fun LockCalibrationSection(
    calibration: PersistedCalibration,
    isBusy: Boolean,
    activeDraggingSlider: CalibrationSliderId?,
    nonActiveAlpha: Float,
    onSliderDragStart: (CalibrationSliderId) -> Unit,
    onSliderDragFinish: () -> Unit,
    onUpdateCalibration: ((CalibrationConfig) -> CalibrationConfig) -> Unit,
    onImportScreenshot: () -> Unit,
    onRemoveScreenshot: () -> Unit,
    onSetOverlayOpacity: (Float) -> Unit,
) {
    val config = calibration.config
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DpCalibrationSlider(
            label = stringResource(R.string.calibration_lock_clock_top),
            valueDp = config.lockClockTopDp,
            valueRange = 24f..260f,
            rowAlpha = rowAlphaForSlider(
                sliderId = CalibrationSliderId.LOCK_CLOCK_TOP,
                activeDraggingSlider = activeDraggingSlider,
                nonActiveAlpha = nonActiveAlpha,
            ),
            onDragStart = { onSliderDragStart(CalibrationSliderId.LOCK_CLOCK_TOP) },
            onDragFinish = onSliderDragFinish,
            onValueChange = { newValue ->
                if (newValue != config.lockClockTopDp) {
                    onUpdateCalibration { current -> current.copy(lockClockTopDp = newValue) }
                }
            },
        )
        DpCalibrationSlider(
            label = stringResource(R.string.calibration_lock_clock_height),
            valueDp = config.lockClockHeightDp,
            valueRange = 60f..240f,
            rowAlpha = rowAlphaForSlider(
                sliderId = CalibrationSliderId.LOCK_CLOCK_HEIGHT,
                activeDraggingSlider = activeDraggingSlider,
                nonActiveAlpha = nonActiveAlpha,
            ),
            onDragStart = { onSliderDragStart(CalibrationSliderId.LOCK_CLOCK_HEIGHT) },
            onDragFinish = onSliderDragFinish,
            onValueChange = { newValue ->
                if (newValue != config.lockClockHeightDp) {
                    onUpdateCalibration { current -> current.copy(lockClockHeightDp = newValue) }
                }
            },
        )
        DpCalibrationSlider(
            label = stringResource(R.string.calibration_lock_bottom_inset),
            valueDp = config.lockBottomInsetDp,
            valueRange = 24f..180f,
            rowAlpha = rowAlphaForSlider(
                sliderId = CalibrationSliderId.LOCK_BOTTOM_INSET,
                activeDraggingSlider = activeDraggingSlider,
                nonActiveAlpha = nonActiveAlpha,
            ),
            onDragStart = { onSliderDragStart(CalibrationSliderId.LOCK_BOTTOM_INSET) },
            onDragFinish = onSliderDragFinish,
            onValueChange = { newValue ->
                if (newValue != config.lockBottomInsetDp) {
                    onUpdateCalibration { current -> current.copy(lockBottomInsetDp = newValue) }
                }
            },
        )

        HorizontalDivider(
            modifier = Modifier
                .padding(vertical = 4.dp)
                .graphicsLayer { alpha = nonActiveAlpha },
            color = MaterialTheme.colorScheme.outlineVariant,
        )

        ScreenshotOverlayControls(
            hasScreenshot = calibration.lockScreenshotPath != null,
            opacity = calibration.lockOverlayOpacity,
            isBusy = isBusy,
            nonActiveAlpha = nonActiveAlpha,
            opacityRowAlpha = rowAlphaForSlider(
                sliderId = CalibrationSliderId.OVERLAY_OPACITY,
                activeDraggingSlider = activeDraggingSlider,
                nonActiveAlpha = nonActiveAlpha,
            ),
            onOpacityDragStart = { onSliderDragStart(CalibrationSliderId.OVERLAY_OPACITY) },
            onOpacityDragFinish = onSliderDragFinish,
            onImportScreenshot = onImportScreenshot,
            onRemoveScreenshot = onRemoveScreenshot,
            onSetOverlayOpacity = onSetOverlayOpacity,
        )
    }
}

@Composable
private fun DpCalibrationSlider(
    label: String,
    valueDp: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    rowAlpha: Float,
    onDragStart: () -> Unit,
    onDragFinish: () -> Unit,
    onValueChange: (Float) -> Unit,
) {
    val clamped = if (valueDp.isFinite()) {
        valueDp.coerceIn(valueRange.start, valueRange.endInclusive)
    } else {
        valueRange.start
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = rowAlpha },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(R.string.calibration_dp_value, clamped.roundToInt()),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Slider(
            value = clamped,
            onValueChange = { raw ->
                onDragStart()
                if (raw.isFinite()) {
                    val snapped = raw.roundToInt().toFloat()
                    if (snapped != clamped) {
                        onValueChange(snapped)
                    }
                }
            },
            onValueChangeFinished = onDragFinish,
            valueRange = valueRange,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun ScreenshotOverlayControls(
    hasScreenshot: Boolean,
    opacity: Float,
    isBusy: Boolean,
    nonActiveAlpha: Float,
    opacityRowAlpha: Float,
    onOpacityDragStart: () -> Unit,
    onOpacityDragFinish: () -> Unit,
    onImportScreenshot: () -> Unit,
    onRemoveScreenshot: () -> Unit,
    onSetOverlayOpacity: (Float) -> Unit,
) {
    val clampedOpacity = if (opacity.isFinite()) {
        opacity.coerceIn(MIN_OVERLAY_OPACITY, MAX_OVERLAY_OPACITY)
    } else {
        0.45f
    }
    val currentPercent = (clampedOpacity * 100f).roundToInt()

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { alpha = nonActiveAlpha },
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.calibration_screenshot_section),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalButton(
                    onClick = onImportScreenshot,
                    enabled = !isBusy,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AddPhotoAlternate,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(
                            if (hasScreenshot) {
                                R.string.calibration_replace_screenshot
                            } else {
                                R.string.calibration_import_screenshot
                            },
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (hasScreenshot) {
                    OutlinedButton(
                        onClick = onRemoveScreenshot,
                        enabled = !isBusy,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.calibration_remove_screenshot),
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(2.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { alpha = opacityRowAlpha },
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.calibration_overlay_opacity),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (hasScreenshot) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                    },
                )
                Text(
                    text = stringResource(
                        R.string.calibration_percent_value,
                        currentPercent,
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (hasScreenshot) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                    },
                )
            }
            Slider(
                value = clampedOpacity,
                onValueChange = { raw ->
                    onOpacityDragStart()
                    if (raw.isFinite()) {
                        val snappedPercent = (raw * 100f).roundToInt()
                        if (snappedPercent != currentPercent) {
                            onSetOverlayOpacity(snappedPercent / 100f)
                        }
                    }
                },
                onValueChangeFinished = onOpacityDragFinish,
                valueRange = MIN_OVERLAY_OPACITY..MAX_OVERLAY_OPACITY,
                enabled = hasScreenshot && !isBusy,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
