package com.lukaop.walldroid.imaging

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.lukaop.walldroid.geometry.DeviceMetrics
import com.lukaop.walldroid.geometry.FramingMode
import com.lukaop.walldroid.geometry.RectBounds
import com.lukaop.walldroid.geometry.SizeF
import com.lukaop.walldroid.geometry.TransformState
import com.lukaop.walldroid.geometry.WallpaperGeometry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max

private const val FALLBACK_BLUR_BASE_MAX_EDGE = 200

data class RenderRequest(
    val uriString: String,
    val sourceSize: SizeF,
    val metrics: DeviceMetrics,
    val safeArea: RectBounds,
    val mode: FramingMode,
    val transform: TransformState,
    val background: BackgroundStyle,
    val blurBase: Bitmap?,
)

class WallpaperRenderer(
    private val codec: ImageCodec,
) {

    suspend fun render(request: RenderRequest): Result<Bitmap> = withContext(Dispatchers.Default) {
        val targetW = request.metrics.widthPx
        val targetH = request.metrics.heightPx
        if (targetW <= 0 || targetH <= 0) {
            return@withContext Result.failure(
                IllegalArgumentException("Invalid target dimensions: ${targetW}x${targetH}"),
            )
        }

        val drawRect = WallpaperGeometry.computeDrawRect(
            source = request.sourceSize,
            metrics = request.metrics,
            safeArea = request.safeArea,
            mode = request.mode,
            transform = request.transform,
        )
        val (reqWidth, reqHeight) = ExportNaming.computeDecodeTargetSize(drawRect, request.metrics)
        val sourceBitmap = codec.decodeForRender(request.uriString, reqWidth, reqHeight)
            .getOrElse { return@withContext Result.failure(it) }

        var output: Bitmap? = null
        var tempBlurBase: Bitmap? = null
        var blurredBitmap: Bitmap? = null
        var succeeded = false

        try {
            val canvasBitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
            output = canvasBitmap
            val canvas = Canvas(canvasBitmap)

            when (val background = request.background) {
                is BackgroundStyle.Solid -> {
                    canvas.drawColor(background.argbColor)
                }
                is BackgroundStyle.Blur -> {
                    val base = request.blurBase?.takeIf { !it.isRecycled } ?: run {
                        val (blurW, blurH) = PixelEffects.computeScaledDimensions(
                            srcWidth = sourceBitmap.width,
                            srcHeight = sourceBitmap.height,
                            maxEdge = FALLBACK_BLUR_BASE_MAX_EDGE,
                        )
                        val derived = Bitmap.createScaledBitmap(sourceBitmap, blurW, blurH, true)
                        if (derived !== sourceBitmap) {
                            tempBlurBase = derived
                        }
                        derived
                    }
                    blurredBitmap = codec.createBlurredBitmap(base, background.intensity)
                    drawBlurredBackground(canvas, targetW, targetH, blurredBitmap)
                }
            }

            if (drawRect.width > 0f && drawRect.height > 0f) {
                val destRect = RectF(drawRect.left, drawRect.top, drawRect.right, drawRect.bottom)
                val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                canvas.drawBitmap(sourceBitmap, null, destRect, imagePaint)
            }

            succeeded = true
            Result.success(canvasBitmap)
        } catch (e: OutOfMemoryError) {
            Result.failure(e)
        } catch (e: IllegalArgumentException) {
            Result.failure(e)
        } finally {
            blurredBitmap
                ?.takeIf { !it.isRecycled && it !== request.blurBase && it !== sourceBitmap }
                ?.recycle()
            tempBlurBase?.takeIf { !it.isRecycled && it !== sourceBitmap }?.recycle()
            if (!sourceBitmap.isRecycled) {
                sourceBitmap.recycle()
            }
            if (!succeeded) {
                output?.takeIf { !it.isRecycled }?.recycle()
            }
        }
    }

    private fun drawBlurredBackground(
        canvas: Canvas,
        targetW: Int,
        targetH: Int,
        blurred: Bitmap,
    ) {
        canvas.drawColor(Color.BLACK)
        if (blurred.width <= 0 || blurred.height <= 0) return
        val scale = max(
            targetW.toFloat() / blurred.width.toFloat(),
            targetH.toFloat() / blurred.height.toFloat(),
        )
        val drawnW = blurred.width * scale
        val drawnH = blurred.height * scale
        val left = (targetW - drawnW) / 2f
        val top = (targetH - drawnH) / 2f
        val destRect = RectF(left, top, left + drawnW, top + drawnH)
        val backgroundPaint = Paint(Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(blurred, null, destRect, backgroundPaint)
    }
}
