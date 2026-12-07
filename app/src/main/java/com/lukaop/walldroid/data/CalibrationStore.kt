package com.lukaop.walldroid.data

import android.content.Context
import android.content.SharedPreferences
import com.lukaop.walldroid.geometry.CalibrationConfig
import com.lukaop.walldroid.geometry.DeviceMetrics

const val DEFAULT_OVERLAY_OPACITY = 0.45f
const val MIN_OVERLAY_OPACITY = 0f
const val MAX_OVERLAY_OPACITY = 0.8f

data class PersistedCalibration(
    val config: CalibrationConfig,
    val homeOverlayOpacity: Float = DEFAULT_OVERLAY_OPACITY,
    val lockOverlayOpacity: Float = DEFAULT_OVERLAY_OPACITY,
    val homeScreenshotPath: String? = null,
    val lockScreenshotPath: String? = null,
)

interface CalibrationStorage {
    fun load(metrics: DeviceMetrics): PersistedCalibration
    fun save(calibration: PersistedCalibration)
    fun reset(metrics: DeviceMetrics): PersistedCalibration
}

internal fun sanitizeOverlayOpacity(opacity: Float): Float =
    if (opacity.isFinite()) {
        opacity.coerceIn(MIN_OVERLAY_OPACITY, MAX_OVERLAY_OPACITY)
    } else {
        DEFAULT_OVERLAY_OPACITY
    }

class SharedPreferencesCalibrationStore(
    context: Context,
) : CalibrationStorage {

    private val prefs: SharedPreferences =
        (context.applicationContext ?: context).getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun load(metrics: DeviceMetrics): PersistedCalibration {
        val defaults = CalibrationConfig.defaultsFor(metrics)
        val config = CalibrationConfig(
            dockHeightDp = prefs.getFiniteNonNegativeFloat(KEY_DOCK_HEIGHT_DP, defaults.dockHeightDp),
            dockBottomMarginDp = prefs.getFiniteNonNegativeFloat(KEY_DOCK_BOTTOM_MARGIN_DP, defaults.dockBottomMarginDp),
            lockClockTopDp = prefs.getFiniteNonNegativeFloat(KEY_LOCK_CLOCK_TOP_DP, defaults.lockClockTopDp),
            lockClockHeightDp = prefs.getFiniteNonNegativeFloat(KEY_LOCK_CLOCK_HEIGHT_DP, defaults.lockClockHeightDp),
            lockBottomInsetDp = prefs.getFiniteNonNegativeFloat(KEY_LOCK_BOTTOM_INSET_DP, defaults.lockBottomInsetDp),
        )
        return PersistedCalibration(
            config = config,
            homeOverlayOpacity = sanitizeOverlayOpacity(
                prefs.getFloat(KEY_HOME_OVERLAY_OPACITY, DEFAULT_OVERLAY_OPACITY),
            ),
            lockOverlayOpacity = sanitizeOverlayOpacity(
                prefs.getFloat(KEY_LOCK_OVERLAY_OPACITY, DEFAULT_OVERLAY_OPACITY),
            ),
            homeScreenshotPath = prefs.getString(KEY_HOME_SCREENSHOT_PATH, null)?.takeIf { it.isNotBlank() },
            lockScreenshotPath = prefs.getString(KEY_LOCK_SCREENSHOT_PATH, null)?.takeIf { it.isNotBlank() },
        )
    }

    override fun save(calibration: PersistedCalibration) {
        val config = calibration.config
        prefs.edit().apply {
            if (config.dockHeightDp.isFinite()) {
                putFloat(KEY_DOCK_HEIGHT_DP, config.dockHeightDp.coerceAtLeast(0f))
            }
            if (config.dockBottomMarginDp.isFinite()) {
                putFloat(KEY_DOCK_BOTTOM_MARGIN_DP, config.dockBottomMarginDp.coerceAtLeast(0f))
            }
            if (config.lockClockTopDp.isFinite()) {
                putFloat(KEY_LOCK_CLOCK_TOP_DP, config.lockClockTopDp.coerceAtLeast(0f))
            }
            if (config.lockClockHeightDp.isFinite()) {
                putFloat(KEY_LOCK_CLOCK_HEIGHT_DP, config.lockClockHeightDp.coerceAtLeast(0f))
            }
            if (config.lockBottomInsetDp.isFinite()) {
                putFloat(KEY_LOCK_BOTTOM_INSET_DP, config.lockBottomInsetDp.coerceAtLeast(0f))
            }
            putFloat(KEY_HOME_OVERLAY_OPACITY, sanitizeOverlayOpacity(calibration.homeOverlayOpacity))
            putFloat(KEY_LOCK_OVERLAY_OPACITY, sanitizeOverlayOpacity(calibration.lockOverlayOpacity))

            val homePath = calibration.homeScreenshotPath?.takeIf { it.isNotBlank() }
            if (homePath != null) {
                putString(KEY_HOME_SCREENSHOT_PATH, homePath)
            } else {
                remove(KEY_HOME_SCREENSHOT_PATH)
            }

            val lockPath = calibration.lockScreenshotPath?.takeIf { it.isNotBlank() }
            if (lockPath != null) {
                putString(KEY_LOCK_SCREENSHOT_PATH, lockPath)
            } else {
                remove(KEY_LOCK_SCREENSHOT_PATH)
            }
        }.apply()
    }

    override fun reset(metrics: DeviceMetrics): PersistedCalibration {
        prefs.edit().clear().apply()
        return PersistedCalibration(CalibrationConfig.defaultsFor(metrics))
    }

    private fun SharedPreferences.getFiniteNonNegativeFloat(key: String, defaultValue: Float): Float {
        if (!contains(key)) return defaultValue
        val value = getFloat(key, defaultValue)
        return if (value.isFinite()) value.coerceAtLeast(0f) else defaultValue
    }

    private companion object {
        const val PREFS_NAME = "walldroid_calibration"
        const val KEY_DOCK_HEIGHT_DP = "dockHeightDp"
        const val KEY_DOCK_BOTTOM_MARGIN_DP = "dockBottomMarginDp"
        const val KEY_LOCK_CLOCK_TOP_DP = "lockClockTopDp"
        const val KEY_LOCK_CLOCK_HEIGHT_DP = "lockClockHeightDp"
        const val KEY_LOCK_BOTTOM_INSET_DP = "lockBottomInsetDp"
        const val KEY_HOME_OVERLAY_OPACITY = "homeOverlayOpacity"
        const val KEY_LOCK_OVERLAY_OPACITY = "lockOverlayOpacity"
        const val KEY_HOME_SCREENSHOT_PATH = "homeScreenshotPath"
        const val KEY_LOCK_SCREENSHOT_PATH = "lockScreenshotPath"
    }
}
