package com.lukaop.walldroid.imaging

import kotlin.math.max
import kotlin.math.roundToInt

object PixelEffects {
    private const val MIN_BLUR_RADIUS = 1
    private const val MAX_BLUR_RADIUS = 40
    private const val BLUR_PASSES = 2
    private const val OPAQUE_ALPHA = 0xFF shl 24
    private const val DEFAULT_DOMINANT_COLOR = 0xFF1A1A1E.toInt()
    private const val COLOR_BUCKETS = 16 * 16 * 16

    fun stackBlurArgb(pixels: IntArray, width: Int, height: Int, radius: Int): IntArray {
        if (
            pixels.isEmpty() ||
            width <= 0 ||
            height <= 0 ||
            pixels.size.toLong() < width.toLong() * height.toLong() ||
            radius <= 0
        ) {
            return pixels.copyOf()
        }

        val r = radius.coerceIn(MIN_BLUR_RADIUS, MAX_BLUR_RADIUS)
        val div = 2 * r + 1
        val halfDiv = div / 2
        val current = pixels.copyOf()
        val temp = IntArray(width * height)
        val maxX = width - 1
        val maxY = height - 1

        repeat(BLUR_PASSES) {
            for (y in 0 until height) {
                val rowOffset = y * width
                var rSum = 0
                var gSum = 0
                var bSum = 0
                for (k in -r..r) {
                    val p = current[rowOffset + k.coerceIn(0, maxX)]
                    rSum += (p ushr 16) and 0xFF
                    gSum += (p ushr 8) and 0xFF
                    bSum += p and 0xFF
                }
                for (x in 0 until width) {
                    temp[rowOffset + x] = OPAQUE_ALPHA or
                        (((rSum + halfDiv) / div) shl 16) or
                        (((gSum + halfDiv) / div) shl 8) or
                        ((bSum + halfDiv) / div)
                    if (x < maxX) {
                        val pOut = current[rowOffset + (x - r).coerceIn(0, maxX)]
                        val pIn = current[rowOffset + (x + r + 1).coerceIn(0, maxX)]
                        rSum += ((pIn ushr 16) and 0xFF) - ((pOut ushr 16) and 0xFF)
                        gSum += ((pIn ushr 8) and 0xFF) - ((pOut ushr 8) and 0xFF)
                        bSum += (pIn and 0xFF) - (pOut and 0xFF)
                    }
                }
            }

            for (x in 0 until width) {
                var rSum = 0
                var gSum = 0
                var bSum = 0
                for (k in -r..r) {
                    val p = temp[k.coerceIn(0, maxY) * width + x]
                    rSum += (p ushr 16) and 0xFF
                    gSum += (p ushr 8) and 0xFF
                    bSum += p and 0xFF
                }
                for (y in 0 until height) {
                    current[y * width + x] = OPAQUE_ALPHA or
                        (((rSum + halfDiv) / div) shl 16) or
                        (((gSum + halfDiv) / div) shl 8) or
                        ((bSum + halfDiv) / div)
                    if (y < maxY) {
                        val pOut = temp[(y - r).coerceIn(0, maxY) * width + x]
                        val pIn = temp[(y + r + 1).coerceIn(0, maxY) * width + x]
                        rSum += ((pIn ushr 16) and 0xFF) - ((pOut ushr 16) and 0xFF)
                        gSum += ((pIn ushr 8) and 0xFF) - ((pOut ushr 8) and 0xFF)
                        bSum += (pIn and 0xFF) - (pOut and 0xFF)
                    }
                }
            }
        }

        return current
    }

    fun extractDominantColor(pixels: IntArray): Int {
        if (pixels.isEmpty()) {
            return DEFAULT_DOMINANT_COLOR
        }

        val counts = IntArray(COLOR_BUCKETS)
        val rSums = LongArray(COLOR_BUCKETS)
        val gSums = LongArray(COLOR_BUCKETS)
        val bSums = LongArray(COLOR_BUCKETS)

        for (pixel in pixels) {
            val r = (pixel ushr 16) and 0xFF
            val g = (pixel ushr 8) and 0xFF
            val b = pixel and 0xFF
            val bucket = ((r ushr 4) shl 8) or ((g ushr 4) shl 4) or (b ushr 4)
            counts[bucket]++
            rSums[bucket] += r.toLong()
            gSums[bucket] += g.toLong()
            bSums[bucket] += b.toLong()
        }

        var bestBucket = 0
        var bestCount = 0
        var bestIsExtreme = true
        for (bucket in 0 until COLOR_BUCKETS) {
            val count = counts[bucket]
            if (count == 0) continue
            val isExtreme = isNearBlackOrWhite(bucket)
            if (count > bestCount || (count == bestCount && bestIsExtreme && !isExtreme)) {
                bestBucket = bucket
                bestCount = count
                bestIsExtreme = isExtreme
            }
        }

        val countLong = bestCount.toLong()
        val halfCount = countLong / 2L
        val r = ((rSums[bestBucket] + halfCount) / countLong).toInt()
        val g = ((gSums[bestBucket] + halfCount) / countLong).toInt()
        val b = ((bSums[bestBucket] + halfCount) / countLong).toInt()
        return OPAQUE_ALPHA or (r shl 16) or (g shl 8) or b
    }

    fun computeInSampleSize(srcWidth: Int, srcHeight: Int, reqWidth: Int, reqHeight: Int): Int {
        if (srcWidth <= 0 || srcHeight <= 0 || reqWidth <= 0 || reqHeight <= 0) {
            return 1
        }
        var inSampleSize = 1
        if (srcHeight > reqHeight || srcWidth > reqWidth) {
            val halfHeight = srcHeight / 2
            val halfWidth = srcWidth / 2
            while (halfHeight / inSampleSize >= reqHeight && halfWidth / inSampleSize >= reqWidth) {
                inSampleSize *= 2
            }
        }
        return inSampleSize
    }

    fun computeScaledDimensions(srcWidth: Int, srcHeight: Int, maxEdge: Int): Pair<Int, Int> {
        if (srcWidth <= 0 || srcHeight <= 0 || maxEdge <= 0) {
            return 1 to 1
        }
        val longEdge = max(srcWidth, srcHeight)
        if (longEdge <= maxEdge) {
            return srcWidth to srcHeight
        }
        return if (srcWidth >= srcHeight) {
            val scaledHeight = (srcHeight.toDouble() * maxEdge / srcWidth).roundToInt().coerceIn(1, maxEdge)
            maxEdge to scaledHeight
        } else {
            val scaledWidth = (srcWidth.toDouble() * maxEdge / srcHeight).roundToInt().coerceIn(1, maxEdge)
            scaledWidth to maxEdge
        }
    }

    private fun isNearBlackOrWhite(bucket: Int): Boolean {
        val rb = (bucket ushr 8) and 0xF
        val gb = (bucket ushr 4) and 0xF
        val bb = bucket and 0xF
        return (rb <= 1 && gb <= 1 && bb <= 1) || (rb >= 14 && gb >= 14 && bb >= 14)
    }
}
