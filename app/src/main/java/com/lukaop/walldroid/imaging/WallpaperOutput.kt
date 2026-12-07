package com.lukaop.walldroid.imaging

import android.app.WallpaperManager
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import com.lukaop.walldroid.geometry.DeviceMetrics
import com.lukaop.walldroid.geometry.RectBounds
import com.lukaop.walldroid.geometry.ScreenTarget
import java.io.IOException
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

enum class ApplyScope {
    HOME,
    LOCK,
    BOTH,
}

interface WallpaperOutput {
    suspend fun applySingle(request: RenderRequest, scope: ApplyScope): Result<Unit>
    suspend fun applySeparate(homeRequest: RenderRequest, lockRequest: RenderRequest): Result<Unit>
    suspend fun saveToMediaStore(request: RenderRequest, target: ScreenTarget): Result<String>
    suspend fun writeToStream(request: RenderRequest, outputStream: OutputStream): Result<Unit>
}

object ExportNaming {
    internal const val MAX_DECODE_EDGE_PX = 4096
    private const val EXPORT_TIMESTAMP_PATTERN = "yyyyMMdd_HHmmss"

    fun buildExportFileName(target: ScreenTarget, epochMillis: Long): String {
        val targetSegment = when (target) {
            ScreenTarget.HOME -> "home"
            ScreenTarget.LOCK -> "lock"
        }
        val formatter = SimpleDateFormat(EXPORT_TIMESTAMP_PATTERN, Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val timestamp = formatter.format(Date(epochMillis))
        return "Walldroid_${targetSegment}_${timestamp}.png"
    }

    fun wallpaperFlagsFor(scope: ApplyScope): Int = when (scope) {
        ApplyScope.HOME -> WallpaperManager.FLAG_SYSTEM
        ApplyScope.LOCK -> WallpaperManager.FLAG_LOCK
        ApplyScope.BOTH -> WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK
    }

    fun exifOrientationToDegrees(exifOrientation: Int): Int = when (exifOrientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90
        ExifInterface.ORIENTATION_ROTATE_180 -> 180
        ExifInterface.ORIENTATION_ROTATE_270 -> 270
        else -> 0
    }

    fun computeDecodeTargetSize(drawRect: RectBounds, metrics: DeviceMetrics): Pair<Int, Int> {
        val rawWidth = drawRect.width
        val rawHeight = drawRect.height
        val (targetWidth, targetHeight) = if (
            rawWidth.isFinite() && rawHeight.isFinite() && rawWidth > 0f && rawHeight > 0f
        ) {
            rawWidth.coerceAtMost(Int.MAX_VALUE.toFloat()).roundToInt().coerceAtLeast(1) to
                rawHeight.coerceAtMost(Int.MAX_VALUE.toFloat()).roundToInt().coerceAtLeast(1)
        } else {
            metrics.widthPx.coerceAtLeast(1) to metrics.heightPx.coerceAtLeast(1)
        }
        return PixelEffects.computeScaledDimensions(
            srcWidth = targetWidth,
            srcHeight = targetHeight,
            maxEdge = MAX_DECODE_EDGE_PX,
        )
    }
}

class AndroidWallpaperOutput(
    private val context: Context,
    @Suppress("unused") private val codec: ImageCodec,
    private val renderer: WallpaperRenderer,
) : WallpaperOutput {

    override suspend fun applySingle(request: RenderRequest, scope: ApplyScope): Result<Unit> =
        withContext(Dispatchers.IO) {
            val bitmap = renderer.render(request).getOrElse { return@withContext Result.failure(it) }
            try {
                val wallpaperManager = WallpaperManager.getInstance(context)
                if (!wallpaperManager.isSetWallpaperAllowed) {
                    return@withContext Result.failure(
                        SecurityException("Setting wallpaper is not allowed on this device"),
                    )
                }
                if (request.metrics.widthPx > 0 && request.metrics.heightPx > 0) {
                    // Best-effort hint: keep runCatching because some OEM wallpaper services reject dimension hints.
                    runCatching {
                        wallpaperManager.suggestDesiredDimensions(
                            request.metrics.widthPx,
                            request.metrics.heightPx,
                        )
                    }
                }
                val flags = ExportNaming.wallpaperFlagsFor(scope)
                val appliedId = wallpaperManager.setBitmap(bitmap, null, true, flags)
                if (appliedId == 0) {
                    Result.failure(IOException("WallpaperManager failed to apply wallpaper"))
                } else {
                    Result.success(Unit)
                }
            } catch (e: IOException) {
                Result.failure(e)
            } catch (e: SecurityException) {
                Result.failure(e)
            } catch (e: IllegalArgumentException) {
                Result.failure(e)
            } catch (e: OutOfMemoryError) {
                Result.failure(e)
            } finally {
                if (!bitmap.isRecycled) {
                    bitmap.recycle()
                }
            }
        }

    override suspend fun applySeparate(
        homeRequest: RenderRequest,
        lockRequest: RenderRequest,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val homeResult = applySingle(homeRequest, ApplyScope.HOME)
        if (homeResult.isFailure) {
            return@withContext homeResult
        }
        applySingle(lockRequest, ApplyScope.LOCK)
    }

    override suspend fun saveToMediaStore(
        request: RenderRequest,
        target: ScreenTarget,
    ): Result<String> = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return@withContext Result.failure(
                UnsupportedOperationException("Use writeToStream with CreateDocument on API 26-28"),
            )
        }
        val bitmap = renderer.render(request).getOrElse { return@withContext Result.failure(it) }
        val fileName = ExportNaming.buildExportFileName(target, System.currentTimeMillis())
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, PNG_MIME_TYPE)
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$WALLDROID_DIR")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }

        var insertedUri: Uri? = null
        var published = false
        try {
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@withContext Result.failure(IOException("Failed to create MediaStore entry"))
            insertedUri = uri
            val stream = resolver.openOutputStream(uri)
                ?: throw IOException("Failed to open MediaStore output stream")
            stream.use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, out)) {
                    throw IOException("Failed to encode wallpaper PNG")
                }
                out.flush()
            }
            val publishValues = ContentValues().apply {
                put(MediaStore.Images.Media.IS_PENDING, 0)
            }
            resolver.update(uri, publishValues, null, null)
            published = true
            Result.success(fileName)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            Result.failure(e)
        } catch (e: SecurityException) {
            Result.failure(e)
        } catch (e: IllegalArgumentException) {
            Result.failure(e)
        } catch (e: IllegalStateException) {
            Result.failure(e)
        } catch (e: OutOfMemoryError) {
            Result.failure(e)
        } finally {
            if (!published) {
                insertedUri?.let { uri ->
                    runCatching { resolver.delete(uri, null, null) }
                }
            }
            if (!bitmap.isRecycled) {
                bitmap.recycle()
            }
        }
    }

    override suspend fun writeToStream(
        request: RenderRequest,
        outputStream: OutputStream,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            outputStream.use { out ->
                val bitmap = renderer.render(request).getOrElse { return@use Result.failure(it) }
                try {
                    if (!bitmap.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, out)) {
                        Result.failure(IOException("Failed to encode wallpaper PNG"))
                    } else {
                        out.flush()
                        Result.success(Unit)
                    }
                } finally {
                    if (!bitmap.isRecycled) {
                        bitmap.recycle()
                    }
                }
            }
        } catch (e: IOException) {
            Result.failure(e)
        } catch (e: SecurityException) {
            Result.failure(e)
        } catch (e: IllegalArgumentException) {
            Result.failure(e)
        } catch (e: OutOfMemoryError) {
            Result.failure(e)
        }
    }

    private companion object {
        const val PNG_MIME_TYPE = "image/png"
        const val PNG_QUALITY = 100
        const val WALLDROID_DIR = "Walldroid"
    }
}
