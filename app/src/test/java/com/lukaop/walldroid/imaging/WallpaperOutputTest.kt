package com.lukaop.walldroid.imaging

import android.app.WallpaperManager
import android.graphics.Bitmap
import androidx.exifinterface.media.ExifInterface
import com.lukaop.walldroid.geometry.DeviceMetrics
import com.lukaop.walldroid.geometry.FramingMode
import com.lukaop.walldroid.geometry.RectBounds
import com.lukaop.walldroid.geometry.ScreenTarget
import com.lukaop.walldroid.geometry.SizeF
import com.lukaop.walldroid.geometry.TransformState
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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

    @Test
    fun wallpaperRendererSwitchesOffCallerThreadAndGuardsInvalidMetrics() = runTest {
        val callerThreadName = Thread.currentThread().name
        var decodeThreadName: String? = null
        var capturedReqSize: Pair<Int, Int>? = null
        var decodeCalled = false

        val fakeCodec = object : ImageCodec {
            override suspend fun decodePreview(uriString: String, maxEdgePx: Int): Result<DecodedPreview> =
                error("Unused in test")

            override suspend fun decodeForRender(
                uriString: String,
                reqWidth: Int,
                reqHeight: Int,
            ): Result<Bitmap> {
                decodeCalled = true
                decodeThreadName = Thread.currentThread().name
                capturedReqSize = reqWidth to reqHeight
                return Result.failure(IOException("simulated decode failure"))
            }

            override fun createBlurredBitmap(blurBase: Bitmap, intensity: Float): Bitmap =
                error("Unused in test")

            override suspend fun saveOverlayScreenshot(
                target: ScreenTarget,
                uriString: String,
                maxEdgePx: Int,
            ): Result<String> = error("Unused in test")

            override fun loadOverlayBitmap(filePath: String): Bitmap? = null

            override fun deleteOverlayScreenshot(filePath: String) = Unit
        }

        val renderer = WallpaperRenderer(fakeCodec)
        val invalidMetrics = DeviceMetrics(0, 2400, 420, 2.625f, 96, 63)
        val invalidResult = renderer.render(
            RenderRequest(
                uriString = "content://test/1",
                sourceSize = SizeF(2000f, 1000f),
                metrics = invalidMetrics,
                safeArea = RectBounds(0f, 96f, 0f, 2000f),
                mode = FramingMode.FIT_SCREEN,
                transform = TransformState(),
                background = BackgroundStyle.Solid(0xFF000000.toInt()),
                blurBase = null,
            ),
        )
        assertTrue(invalidResult.isFailure)
        assertTrue(invalidResult.exceptionOrNull() is IllegalArgumentException)
        assertFalse(decodeCalled)

        val validMetrics = DeviceMetrics(1080, 2400, 420, 2.625f, 96, 63)
        val renderResult = renderer.render(
            RenderRequest(
                uriString = "content://test/2",
                sourceSize = SizeF(2000f, 1000f),
                metrics = validMetrics,
                safeArea = RectBounds(0f, 96f, 1080f, 2000f),
                mode = FramingMode.FIT_SCREEN,
                transform = TransformState(),
                background = BackgroundStyle.Solid(0xFF000000.toInt()),
                blurBase = null,
            ),
        )
        assertTrue(renderResult.isFailure)
        assertTrue(renderResult.exceptionOrNull() is IOException)
        assertTrue(decodeCalled)
        assertNotEquals(callerThreadName, decodeThreadName)
        assertEquals(1080 to 540, capturedReqSize)
    }
}
