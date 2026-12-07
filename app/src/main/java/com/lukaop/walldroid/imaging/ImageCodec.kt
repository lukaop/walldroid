package com.lukaop.walldroid.imaging

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import com.lukaop.walldroid.geometry.ScreenTarget
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

private const val BLUR_BASE_MAX_EDGE = 200
private const val MIN_BLUR_INTENSITY = 0.1f
private const val MAX_BLUR_INTENSITY = 1.0f
private const val DEFAULT_BLUR_INTENSITY = 0.5f
private const val MIN_BLUR_RADIUS = 3
private const val MAX_BLUR_RADIUS = 24
private const val MAX_SAMPLE_SIZE = 1 shl 20
private const val OVERLAY_JPEG_QUALITY = 85
private const val OVERLAY_HOME_FILE = "overlay_home.jpg"
private const val OVERLAY_LOCK_FILE = "overlay_lock.jpg"

sealed interface BackgroundStyle {
    data class Blur(val intensity: Float = 0.5f) : BackgroundStyle
    data class Solid(val argbColor: Int) : BackgroundStyle
}

data class DecodedPreview(
    val bitmap: Bitmap?,
    val sourceWidth: Int,
    val sourceHeight: Int,
    val dominantColor: Int,
    val blurBaseBitmap: Bitmap?,
)

interface ImageCodec {
    suspend fun decodePreview(uriString: String, maxEdgePx: Int): Result<DecodedPreview>
    suspend fun decodeForRender(uriString: String, reqWidth: Int, reqHeight: Int): Result<Bitmap>
    fun createBlurredBitmap(blurBase: Bitmap, intensity: Float): Bitmap
    suspend fun saveOverlayScreenshot(target: ScreenTarget, uriString: String, maxEdgePx: Int): Result<String>
    fun loadOverlayBitmap(filePath: String): Bitmap?
    fun deleteOverlayScreenshot(filePath: String)
}

internal fun blurRadiusForIntensity(intensity: Float): Int {
    val clamped = if (intensity.isFinite()) {
        intensity.coerceIn(MIN_BLUR_INTENSITY, MAX_BLUR_INTENSITY)
    } else {
        DEFAULT_BLUR_INTENSITY
    }
    val fraction = (clamped - MIN_BLUR_INTENSITY) / (MAX_BLUR_INTENSITY - MIN_BLUR_INTENSITY)
    return (MIN_BLUR_RADIUS + fraction * (MAX_BLUR_RADIUS - MIN_BLUR_RADIUS))
        .roundToInt()
        .coerceIn(MIN_BLUR_RADIUS, MAX_BLUR_RADIUS)
}

internal fun computeUprightDimensions(
    rawWidth: Int,
    rawHeight: Int,
    exifOrientation: Int,
): Pair<Int, Int> {
    val swapsDimensions = when (exifOrientation) {
        ExifInterface.ORIENTATION_ROTATE_90,
        ExifInterface.ORIENTATION_ROTATE_270,
        ExifInterface.ORIENTATION_TRANSPOSE,
        ExifInterface.ORIENTATION_TRANSVERSE,
        -> true
        else -> false
    }
    return if (swapsDimensions) rawHeight to rawWidth else rawWidth to rawHeight
}

internal fun computeSafeSampleSize(
    srcWidth: Int,
    srcHeight: Int,
    reqWidth: Int,
    reqHeight: Int,
    maxEdgePx: Int = ExportNaming.MAX_DECODE_EDGE_PX,
): Int {
    if (srcWidth <= 0 || srcHeight <= 0) {
        return 1
    }
    var sampleSize = PixelEffects.computeInSampleSize(srcWidth, srcHeight, reqWidth, reqHeight)
    val longEdge = max(srcWidth, srcHeight)
    while (maxEdgePx > 0 && longEdge / sampleSize > maxEdgePx && sampleSize < MAX_SAMPLE_SIZE) {
        sampleSize *= 2
    }
    return sampleSize
}

class AndroidImageCodec(
    private val context: Context,
) : ImageCodec {

    override suspend fun decodePreview(uriString: String, maxEdgePx: Int): Result<DecodedPreview> =
        withContext(Dispatchers.IO) {
            runDecodeCatching {
                val uri = parseValidUri(uriString)
                val safeMaxEdge = maxEdgePx.coerceIn(1, ExportNaming.MAX_DECODE_EDGE_PX)
                val decoded = decodeCappedBitmap(uri, safeMaxEdge)
                val previewBitmap = decoded.bitmap
                var blurBaseBitmap: Bitmap? = null
                var succeeded = false
                try {
                    blurBaseBitmap = createBlurBaseBitmap(previewBitmap)
                    val pixels = IntArray(blurBaseBitmap.width * blurBaseBitmap.height)
                    blurBaseBitmap.getPixels(
                        pixels,
                        0,
                        blurBaseBitmap.width,
                        0,
                        0,
                        blurBaseBitmap.width,
                        blurBaseBitmap.height,
                    )
                    val dominantColor = PixelEffects.extractDominantColor(pixels)
                    succeeded = true
                    DecodedPreview(
                        bitmap = previewBitmap,
                        sourceWidth = decoded.sourceWidth,
                        sourceHeight = decoded.sourceHeight,
                        dominantColor = dominantColor,
                        blurBaseBitmap = blurBaseBitmap,
                    )
                } finally {
                    if (!succeeded) {
                        blurBaseBitmap?.takeIf { !it.isRecycled && it !== previewBitmap }?.recycle()
                        if (!previewBitmap.isRecycled) {
                            previewBitmap.recycle()
                        }
                    }
                }
            }
        }

    override suspend fun decodeForRender(
        uriString: String,
        reqWidth: Int,
        reqHeight: Int,
    ): Result<Bitmap> = withContext(Dispatchers.IO) {
        runDecodeCatching {
            val uri = parseValidUri(uriString)
            val safeReqW = reqWidth.coerceIn(1, ExportNaming.MAX_DECODE_EDGE_PX)
            val safeReqH = reqHeight.coerceIn(1, ExportNaming.MAX_DECODE_EDGE_PX)
            val metadata = readImageMetadata(uri)
            decodeUprightBitmap(
                uri = uri,
                metadata = metadata,
                targetSizeProvider = { _, _ -> safeReqW to safeReqH },
            ).bitmap
        }
    }

    override fun createBlurredBitmap(blurBase: Bitmap, intensity: Float): Bitmap {
        require(!blurBase.isRecycled) { "Blur base bitmap must not be recycled" }
        val width = blurBase.width.coerceAtLeast(1)
        val height = blurBase.height.coerceAtLeast(1)
        val radius = blurRadiusForIntensity(intensity)

        // Never recycle caller-owned blurBase; only recycle a temporary copy if config differs.
        val sourceForPixels: Bitmap
        val ownsCopy: Boolean
        if (blurBase.config == Bitmap.Config.ARGB_8888) {
            sourceForPixels = blurBase
            ownsCopy = false
        } else {
            sourceForPixels = blurBase.copy(Bitmap.Config.ARGB_8888, false)
                ?: throw OutOfMemoryError("Failed to copy blur base bitmap to ARGB_8888")
            ownsCopy = true
        }

        val pixels = IntArray(width * height)
        try {
            sourceForPixels.getPixels(pixels, 0, width, 0, 0, width, height)
        } finally {
            if (ownsCopy && !sourceForPixels.isRecycled) {
                sourceForPixels.recycle()
            }
        }

        val blurredPixels = PixelEffects.stackBlurArgb(pixels, width, height, radius)
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        output.setPixels(blurredPixels, 0, width, 0, 0, width, height)
        return output
    }

    override suspend fun saveOverlayScreenshot(
        target: ScreenTarget,
        uriString: String,
        maxEdgePx: Int,
    ): Result<String> = withContext(Dispatchers.IO) {
        runDecodeCatching {
            val uri = parseValidUri(uriString)
            val safeMaxEdge = maxEdgePx.coerceIn(1, ExportNaming.MAX_DECODE_EDGE_PX)
            val bitmap = decodeCappedBitmap(uri, safeMaxEdge).bitmap
            try {
                val fileName = when (target) {
                    ScreenTarget.HOME -> OVERLAY_HOME_FILE
                    ScreenTarget.LOCK -> OVERLAY_LOCK_FILE
                }
                val destFile = File(context.filesDir, fileName)
                val tempFile = File(context.filesDir, "$fileName.tmp")
                var committed = false
                try {
                    FileOutputStream(tempFile).use { out ->
                        if (!bitmap.compress(Bitmap.CompressFormat.JPEG, OVERLAY_JPEG_QUALITY, out)) {
                            throw IOException("Failed to compress overlay screenshot")
                        }
                        out.flush()
                    }
                    if (!tempFile.renameTo(destFile)) {
                        if (destFile.exists()) {
                            destFile.delete()
                        }
                        if (!tempFile.renameTo(destFile)) {
                            throw IOException("Failed to move overlay screenshot into place")
                        }
                    }
                    committed = true
                } finally {
                    if (!committed) {
                        tempFile.delete()
                    }
                }
                destFile.absolutePath
            } finally {
                if (!bitmap.isRecycled) {
                    bitmap.recycle()
                }
            }
        }
    }

    override fun loadOverlayBitmap(filePath: String): Bitmap? {
        if (filePath.isBlank()) return null
        val file = File(filePath)
        if (!file.exists() || !file.isFile) return null
        return try {
            val options = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeFile(file.absolutePath, options)
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }

    override fun deleteOverlayScreenshot(filePath: String) {
        if (filePath.isBlank()) return
        runCatching {
            val file = File(filePath)
            if (file.exists()) {
                file.delete()
            }
        }
    }

    private data class ImageMetadata(
        val uprightWidth: Int,
        val uprightHeight: Int,
        val exifOrientation: Int,
    )

    private data class DecodedBitmapInfo(
        val bitmap: Bitmap,
        val sourceWidth: Int,
        val sourceHeight: Int,
    )

    private fun decodeCappedBitmap(uri: Uri, maxEdgePx: Int): DecodedBitmapInfo {
        val metadata = readImageMetadata(uri)
        val decoded = decodeUprightBitmap(
            uri = uri,
            metadata = metadata,
            targetSizeProvider = { srcW, srcH ->
                PixelEffects.computeScaledDimensions(srcW, srcH, maxEdgePx)
            },
        )
        val rawBitmap = decoded.bitmap
        if (rawBitmap.width <= maxEdgePx && rawBitmap.height <= maxEdgePx) {
            return decoded
        }

        val (scaledW, scaledH) = PixelEffects.computeScaledDimensions(
            srcWidth = rawBitmap.width,
            srcHeight = rawBitmap.height,
            maxEdge = maxEdgePx,
        )
        val scaledBitmap = try {
            Bitmap.createScaledBitmap(rawBitmap, scaledW, scaledH, true)
        } catch (t: Throwable) {
            if (!rawBitmap.isRecycled) {
                rawBitmap.recycle()
            }
            throw t
        }
        if (scaledBitmap !== rawBitmap && !rawBitmap.isRecycled) {
            rawBitmap.recycle()
        }
        return DecodedBitmapInfo(
            bitmap = scaledBitmap,
            sourceWidth = decoded.sourceWidth,
            sourceHeight = decoded.sourceHeight,
        )
    }

    private fun readImageMetadata(uri: Uri): ImageMetadata {
        val resolver = context.contentResolver
        val boundsOptions = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOptions)
        } ?: throw IOException("Unable to open image stream for URI: $uri")

        val exifOrientation = try {
            resolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (_: IOException) {
            ExifInterface.ORIENTATION_NORMAL
        } catch (_: IllegalArgumentException) {
            ExifInterface.ORIENTATION_NORMAL
        }

        val rawW = boundsOptions.outWidth
        val rawH = boundsOptions.outHeight
        if (rawW <= 0 || rawH <= 0) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
                throw IOException("Unable to decode image bounds for URI: $uri")
            }
            return ImageMetadata(uprightWidth = 0, uprightHeight = 0, exifOrientation = exifOrientation)
        }

        val (uprightW, uprightH) = computeUprightDimensions(rawW, rawH, exifOrientation)
        return ImageMetadata(
            uprightWidth = uprightW,
            uprightHeight = uprightH,
            exifOrientation = exifOrientation,
        )
    }

    private fun decodeUprightBitmap(
        uri: Uri,
        metadata: ImageMetadata,
        targetSizeProvider: (srcWidth: Int, srcHeight: Int) -> Pair<Int, Int>,
    ): DecodedBitmapInfo {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            var resolvedWidth = metadata.uprightWidth
            var resolvedHeight = metadata.uprightHeight
            val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                val uprightW = info.size.width.takeIf { it > 0 } ?: metadata.uprightWidth
                val uprightH = info.size.height.takeIf { it > 0 } ?: metadata.uprightHeight
                resolvedWidth = uprightW
                resolvedHeight = uprightH
                val (reqW, reqH) = targetSizeProvider(uprightW, uprightH)
                val sampleSize = computeSafeSampleSize(uprightW, uprightH, reqW, reqH)
                decoder.setTargetSampleSize(sampleSize)
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
            val finalW = resolvedWidth.takeIf { it > 0 } ?: bitmap.width
            val finalH = resolvedHeight.takeIf { it > 0 } ?: bitmap.height
            return DecodedBitmapInfo(
                bitmap = bitmap,
                sourceWidth = finalW,
                sourceHeight = finalH,
            )
        }

        if (metadata.uprightWidth <= 0 || metadata.uprightHeight <= 0) {
            throw IOException("Invalid image dimensions for URI: $uri")
        }
        val (reqW, reqH) = targetSizeProvider(metadata.uprightWidth, metadata.uprightHeight)
        val sampleSize = computeSafeSampleSize(metadata.uprightWidth, metadata.uprightHeight, reqW, reqH)
        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOptions)
        } ?: throw IOException("Unable to decode bitmap for URI: $uri")

        val uprightBitmap = applyExifTransform(decoded, metadata.exifOrientation)
        return DecodedBitmapInfo(
            bitmap = uprightBitmap,
            sourceWidth = metadata.uprightWidth,
            sourceHeight = metadata.uprightHeight,
        )
    }

    private fun applyExifTransform(bitmap: Bitmap, exifOrientation: Int): Bitmap {
        val degrees = ExportNaming.exifOrientationToDegrees(exifOrientation)
        val matrix = Matrix()
        when (exifOrientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> {
                if (degrees == 0) return bitmap
                matrix.postRotate(degrees.toFloat())
            }
        }
        val transformed = try {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        } catch (t: Throwable) {
            if (!bitmap.isRecycled) {
                bitmap.recycle()
            }
            throw t
        }
        if (transformed !== bitmap && !bitmap.isRecycled) {
            bitmap.recycle()
        }
        return transformed
    }

    private fun createBlurBaseBitmap(source: Bitmap): Bitmap {
        val (blurW, blurH) = PixelEffects.computeScaledDimensions(
            srcWidth = source.width,
            srcHeight = source.height,
            maxEdge = BLUR_BASE_MAX_EDGE,
        )
        val scaled = if (source.width == blurW && source.height == blurH) {
            source.copy(Bitmap.Config.ARGB_8888, false)
                ?: throw OutOfMemoryError("Failed to copy blur base bitmap")
        } else {
            val candidate = Bitmap.createScaledBitmap(source, blurW, blurH, true)
            if (candidate === source) {
                source.copy(Bitmap.Config.ARGB_8888, false)
                    ?: throw OutOfMemoryError("Failed to copy blur base bitmap")
            } else {
                candidate
            }
        }
        if (scaled.config == Bitmap.Config.ARGB_8888) {
            return scaled
        }
        return try {
            scaled.copy(Bitmap.Config.ARGB_8888, false)
                ?: throw OutOfMemoryError("Failed to convert blur base bitmap to ARGB_8888")
        } finally {
            if (!scaled.isRecycled) {
                scaled.recycle()
            }
        }
    }

    private fun parseValidUri(uriString: String): Uri {
        if (uriString.isBlank()) {
            throw IllegalArgumentException("Image URI must not be blank")
        }
        val uri = Uri.parse(uriString)
        if (uri.scheme.isNullOrBlank()) {
            throw IllegalArgumentException("Image URI is missing a scheme: $uriString")
        }
        return uri
    }

    private inline fun <T> runDecodeCatching(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: SecurityException) {
        Result.failure(e)
    } catch (e: IOException) {
        Result.failure(e)
    } catch (e: OutOfMemoryError) {
        Result.failure(e)
    } catch (e: IllegalArgumentException) {
        Result.failure(e)
    }
}
