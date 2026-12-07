package com.lukaop.walldroid.imaging

import android.app.WallpaperManager
import androidx.exifinterface.media.ExifInterface
import com.lukaop.walldroid.geometry.DeviceMetrics
import com.lukaop.walldroid.geometry.RectBounds
import com.lukaop.walldroid.geometry.ScreenTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperOutputTest {

    @Test
    fun buildExportFileNameIncludesTargetAndPngExtension() {
        val homeName = ExportNaming.buildExportFileName(ScreenTarget.HOME, epochMillis = 1_765_060_800_000L)
        val lockName = ExportNaming.buildExportFileName(ScreenTarget.LOCK, epochMillis = 1_765_060_800_000L)
        assertTrue(homeName.startsWith("Walldroid_home_") && homeName.endsWith(".png"))
        assertTrue(lockName.startsWith("Walldroid_lock_") && lockName.endsWith(".png"))
    }

    @Test
    fun wallpaperFlagsMapApplyScopesExactly() {
        assertEquals(WallpaperManager.FLAG_SYSTEM, ExportNaming.wallpaperFlagsFor(ApplyScope.HOME))
        assertEquals(WallpaperManager.FLAG_LOCK, ExportNaming.wallpaperFlagsFor(ApplyScope.LOCK))
        assertEquals(
            WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK,
            ExportNaming.wallpaperFlagsFor(ApplyScope.BOTH),
        )
    }

    @Test
    fun exifOrientationMapsToClockwiseDegrees() {
        assertEquals(0, ExportNaming.exifOrientationToDegrees(ExifInterface.ORIENTATION_NORMAL))
        assertEquals(90, ExportNaming.exifOrientationToDegrees(ExifInterface.ORIENTATION_ROTATE_90))
        assertEquals(180, ExportNaming.exifOrientationToDegrees(ExifInterface.ORIENTATION_ROTATE_180))
        assertEquals(270, ExportNaming.exifOrientationToDegrees(ExifInterface.ORIENTATION_ROTATE_270))
    }

    @Test
    fun computeDecodeTargetSizeCapsMemoryWhilePreservingZoomDetail() {
        val metrics = DeviceMetrics(1080, 2400, 420, 2.625f, 96, 63)
        val zoomed = ExportNaming.computeDecodeTargetSize(RectBounds(-1000f, -1000f, 3000f, 5000f), metrics)
        assertTrue(zoomed.first in 1080..4096 && zoomed.second in 2400..4096)
        val fitted = ExportNaming.computeDecodeTargetSize(RectBounds(0f, 500f, 1080f, 1100f), metrics)
        assertEquals(1080 to 600, fitted)
    }

    @Test
    fun buildExportFileNameFormatsUtcTimestampDeterministically() {
        // 1_765_060_800_000L ms == 2025-12-06T22:40:00Z
        assertEquals(
            "Walldroid_home_20251206_224000.png",
            ExportNaming.buildExportFileName(ScreenTarget.HOME, epochMillis = 1_765_060_800_000L),
        )
        assertEquals(
            "Walldroid_lock_20251206_224000.png",
            ExportNaming.buildExportFileName(ScreenTarget.LOCK, epochMillis = 1_765_060_800_000L),
        )
    }

    @Test
    fun exifOrientationDefaultsToZeroForUndefinedOrFlippedValues() {
        assertEquals(0, ExportNaming.exifOrientationToDegrees(ExifInterface.ORIENTATION_UNDEFINED))
        assertEquals(0, ExportNaming.exifOrientationToDegrees(ExifInterface.ORIENTATION_FLIP_HORIZONTAL))
        assertEquals(0, ExportNaming.exifOrientationToDegrees(ExifInterface.ORIENTATION_FLIP_VERTICAL))
        assertEquals(0, ExportNaming.exifOrientationToDegrees(-1))
    }

    @Test
    fun computeDecodeTargetSizeHandlesDegenerateAndExtremeRectsSafely() {
        val metrics = DeviceMetrics(1080, 2400, 420, 2.625f, 96, 63)
        assertEquals(2731 to 4096, ExportNaming.computeDecodeTargetSize(RectBounds(-1000f, -1000f, 3000f, 5000f), metrics))
        assertEquals(1080 to 2400, ExportNaming.computeDecodeTargetSize(RectBounds(0f, 0f, 0f, 0f), metrics))
        assertEquals(1080 to 2400, ExportNaming.computeDecodeTargetSize(RectBounds(Float.NaN, 0f, 100f, 100f), metrics))
        assertEquals(4096 to 2048, ExportNaming.computeDecodeTargetSize(RectBounds(0f, 0f, 20_000f, 10_000f), metrics))
    }

    @Test
    fun codecPureHelpersHandleBlurRadiusExifSwapAndSafeSampleSize() {
        assertEquals(3, blurRadiusForIntensity(0.1f))
        assertEquals(3, blurRadiusForIntensity(0.0f))
        assertEquals(12, blurRadiusForIntensity(0.5f))
        assertEquals(24, blurRadiusForIntensity(1.0f))
        assertEquals(24, blurRadiusForIntensity(2.5f))
        assertEquals(12, blurRadiusForIntensity(Float.NaN))

        assertEquals(4000 to 3000, computeUprightDimensions(4000, 3000, ExifInterface.ORIENTATION_NORMAL))
        assertEquals(4000 to 3000, computeUprightDimensions(4000, 3000, ExifInterface.ORIENTATION_ROTATE_180))
        assertEquals(3000 to 4000, computeUprightDimensions(4000, 3000, ExifInterface.ORIENTATION_ROTATE_90))
        assertEquals(3000 to 4000, computeUprightDimensions(4000, 3000, ExifInterface.ORIENTATION_ROTATE_270))
        assertEquals(3000 to 4000, computeUprightDimensions(4000, 3000, ExifInterface.ORIENTATION_TRANSPOSE))
        assertEquals(3000 to 4000, computeUprightDimensions(4000, 3000, ExifInterface.ORIENTATION_TRANSVERSE))

        assertEquals(1, computeSafeSampleSize(4000, 3000, 4000, 3000))
        assertEquals(2, computeSafeSampleSize(8000, 6000, 4096, 3072))
        assertEquals(4, computeSafeSampleSize(12000, 9000, 4096, 3072))
        assertEquals(1, computeSafeSampleSize(0, 0, 1080, 2400))
    }
}
