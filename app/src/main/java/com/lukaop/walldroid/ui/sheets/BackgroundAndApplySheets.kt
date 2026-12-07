package com.lukaop.walldroid.ui.sheets

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lukaop.walldroid.R
import com.lukaop.walldroid.geometry.FramingMode
import com.lukaop.walldroid.geometry.ScreenTarget
import com.lukaop.walldroid.imaging.ApplyScope
import com.lukaop.walldroid.imaging.BackgroundStyle
import kotlin.math.roundToInt

private const val MIN_BLUR_INTENSITY = 0.1f
private const val MAX_BLUR_INTENSITY = 1.0f
private const val DEFAULT_BLUR_INTENSITY = 0.5f
private val LIGHT_PREVIEW_SCRIM = Color.Black.copy(alpha = 0.25f)

private data class ColorPreset(
    val argb: Int,
    @param:StringRes val contentDescriptionRes: Int,
)

private val SOLID_PRESETS = listOf(
    ColorPreset(0xFF000000.toInt(), R.string.cd_color_black),
    ColorPreset(0xFF18181B.toInt(), R.string.cd_color_zinc_900),
    ColorPreset(0xFF27272A.toInt(), R.string.cd_color_zinc_800),
    ColorPreset(0xFFFFFFFF.toInt(), R.string.cd_color_white),
    ColorPreset(0xFF0F172A.toInt(), R.string.cd_color_slate_900),
    ColorPreset(0xFF1E293B.toInt(), R.string.cd_color_slate_800),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackgroundSheet(
    currentStyle: BackgroundStyle,
    isAutoSolidColor: Boolean,
    dominantColor: Int,
    framingMode: FramingMode,
    onSelectBackground: (BackgroundStyle, Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var lastBlurIntensity by remember {
        mutableFloatStateOf(
            (currentStyle as? BackgroundStyle.Blur)?.intensity ?: DEFAULT_BLUR_INTENSITY,
        )
    }
    var lastSolidColor by remember(dominantColor) {
        mutableIntStateOf(
            (currentStyle as? BackgroundStyle.Solid)?.argbColor ?: dominantColor,
        )
    }
    var preferAutoSwatch by remember(dominantColor) {
        mutableStateOf(
            if (currentStyle is BackgroundStyle.Solid) {
                isAutoSolidColor
            } else {
                true
            },
        )
    }

    LaunchedEffect(currentStyle, isAutoSolidColor) {
        when (currentStyle) {
            is BackgroundStyle.Blur -> lastBlurIntensity = currentStyle.intensity
            is BackgroundStyle.Solid -> {
                lastSolidColor = currentStyle.argbColor
                preferAutoSwatch = isAutoSolidColor
            }
        }
    }

    val isBlurSelected = currentStyle is BackgroundStyle.Blur

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        scrimColor = LIGHT_PREVIEW_SCRIM,
        containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.sheet_background_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                if (framingMode == FramingMode.FILL_SCREEN) {
                    Text(
                        text = stringResource(R.string.background_fill_mode_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = isBlurSelected,
                    onClick = {
                        onSelectBackground(BackgroundStyle.Blur(lastBlurIntensity), false)
                    },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                ) {
                    Text(
                        text = stringResource(R.string.background_mode_blur),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                SegmentedButton(
                    selected = !isBlurSelected,
                    onClick = {
                        val solidColor = if (preferAutoSwatch) dominantColor else lastSolidColor
                        onSelectBackground(BackgroundStyle.Solid(solidColor), preferAutoSwatch)
                    },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                ) {
                    Text(
                        text = stringResource(R.string.background_mode_solid),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (currentStyle is BackgroundStyle.Blur) {
                val clampedIntensity = if (currentStyle.intensity.isFinite()) {
                    currentStyle.intensity.coerceIn(MIN_BLUR_INTENSITY, MAX_BLUR_INTENSITY)
                } else {
                    DEFAULT_BLUR_INTENSITY
                }
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.background_blur_intensity),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(
                                R.string.calibration_percent_value,
                                (clampedIntensity * 100f).roundToInt(),
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Slider(
                        value = clampedIntensity,
                        onValueChange = { intensity ->
                            lastBlurIntensity = intensity
                            onSelectBackground(BackgroundStyle.Blur(intensity), false)
                        },
                        valueRange = MIN_BLUR_INTENSITY..MAX_BLUR_INTENSITY,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else {
                val activeColor = (currentStyle as? BackgroundStyle.Solid)?.argbColor ?: dominantColor
                val autoSelected = isAutoSolidColor ||
                    (activeColor == dominantColor && SOLID_PRESETS.none { it.argb == activeColor })

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    ColorSwatchItem(
                        argbColor = dominantColor,
                        isSelected = autoSelected,
                        contentDescription = stringResource(R.string.cd_color_auto),
                        label = stringResource(R.string.background_color_auto),
                        onClick = {
                            preferAutoSwatch = true
                            lastSolidColor = dominantColor
                            onSelectBackground(BackgroundStyle.Solid(dominantColor), true)
                        },
                    )

                    SOLID_PRESETS.forEach { preset ->
                        val isPresetSelected = activeColor == preset.argb && !autoSelected
                        ColorSwatchItem(
                            argbColor = preset.argb,
                            isSelected = isPresetSelected,
                            contentDescription = stringResource(preset.contentDescriptionRes),
                            label = null,
                            onClick = {
                                preferAutoSwatch = false
                                lastSolidColor = preset.argb
                                onSelectBackground(BackgroundStyle.Solid(preset.argb), false)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ColorSwatchItem(
    argbColor: Int,
    isSelected: Boolean,
    contentDescription: String,
    label: String?,
    onClick: () -> Unit,
) {
    val swatchColor = Color(argbColor)
    val checkColor = if (swatchColor.luminance() > 0.55f) Color.Black else Color.White
    val ringColor = if (isSelected) {
        MaterialTheme.colorScheme.primary
    } else {
        Color.White.copy(alpha = 0.24f)
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .border(
                    width = if (isSelected) 2.5.dp else 1.dp,
                    color = ringColor,
                    shape = CircleShape,
                )
                .padding(3.dp)
                .clip(CircleShape)
                .background(swatchColor)
                .semantics {
                    this.contentDescription = contentDescription
                    this.selected = isSelected
                }
                .clickable(role = Role.RadioButton, onClick = onClick),
        ) {
            if (isSelected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = checkColor,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        if (label != null) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (isSelected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApplySheet(
    activeTab: ScreenTarget,
    isLinked: Boolean,
    isBusy: Boolean,
    onApply: (ApplyScope) -> Unit,
    onSaveToGallery: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.sheet_apply_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                if (isBusy) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                        Text(
                            text = stringResource(R.string.apply_busy_status),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            if (isBusy) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp)),
                )
            }

            Spacer(modifier = Modifier.height(2.dp))

            ApplyActionRow(
                icon = Icons.Rounded.Home,
                title = stringResource(R.string.apply_home),
                subtitle = stringResource(R.string.apply_home_subtitle),
                enabled = !isBusy,
                onClick = { onApply(ApplyScope.HOME) },
            )
            ApplyActionRow(
                icon = Icons.Rounded.Lock,
                title = stringResource(R.string.apply_lock),
                subtitle = stringResource(R.string.apply_lock_subtitle),
                enabled = !isBusy,
                onClick = { onApply(ApplyScope.LOCK) },
            )
            ApplyActionRow(
                icon = Icons.Rounded.Devices,
                title = stringResource(R.string.apply_both),
                subtitle = stringResource(
                    if (isLinked) {
                        R.string.apply_both_subtitle_linked
                    } else {
                        R.string.apply_both_subtitle_unlinked
                    },
                ),
                enabled = !isBusy,
                onClick = { onApply(ApplyScope.BOTH) },
            )

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 4.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )

            ApplyActionRow(
                icon = Icons.Rounded.Download,
                title = stringResource(R.string.apply_save_gallery),
                subtitle = stringResource(
                    when (activeTab) {
                        ScreenTarget.HOME -> R.string.apply_save_gallery_subtitle_home
                        ScreenTarget.LOCK -> R.string.apply_save_gallery_subtitle_lock
                    },
                ),
                enabled = !isBusy,
                onClick = onSaveToGallery,
            )
        }
    }
}

@Composable
private fun ApplyActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.55f),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
