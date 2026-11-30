package com.chguard.lochat.android.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PorterDuff
import android.media.MediaMetadataRetriever
import android.os.Build
import com.airbnb.lottie.LottieCompositionFactory
import com.airbnb.lottie.LottieDrawable
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.zip.GZIPInputStream
import kotlin.math.roundToInt

/**
 * Output of transcoding an animated Telegram `.tgs` (Lottie) or `.webm` (VP9) sticker into a
 * universally compatible GIF89a (`image/gif`) + static PNG thumbnail (`image/png`).
 */
data class TranscodedStickerResult(
    val gifBytes: ByteArray,
    val thumbnailPngBytes: ByteArray,
    val width: Int,
    val height: Int,
)

/**
 * Transcodes `.tgs` (Lottie JSON) and `.webm` (VP9 video) animated stickers into compact
 * transparent animated GIFs (`image/gif`) so LoChat iOS, Web, Desktop, and Android render them
 * inline inside `m.sticker` instead of showing a "Download file" fallback.
 */
object AnimatedStickerTranscoder {
    const val TARGET_SIZE = 256

    fun isAnimatedFormatNeedingGifTranscode(
        mimeType: String,
        localFilePath: String? = null,
    ): Boolean {
        val lowerMime = mimeType.lowercase(Locale.US).trim()
        val lowerPath = localFilePath?.lowercase(Locale.US)?.trim().orEmpty()
        return lowerMime.startsWith("video/") || lowerPath.endsWith(".webm")
    }

    fun transcodeLottieJsonToGif(
        rawBytes: ByteArray,
        maxDimension: Int = TARGET_SIZE,
    ): TranscodedStickerResult? {
        if (rawBytes.isEmpty()) return null
        val jsonBytes = if (rawBytes.size >= 2 && rawBytes[0] == 0x1F.toByte() && rawBytes[1] == 0x8B.toByte()) {
            runCatching {
                GZIPInputStream(ByteArrayInputStream(rawBytes)).use { it.readBytes() }
            }.getOrNull() ?: return null
        } else {
            rawBytes
        }

        val jsonText = String(jsonBytes, Charsets.UTF_8).trim()
        if (!jsonText.startsWith("{")) return null

        val composition = runCatching {
            LottieCompositionFactory.fromJsonStringSync(jsonText, null).value
        }.getOrNull() ?: return null

        val bounds = composition.bounds
        val srcW = bounds.width().coerceAtLeast(1)
        val srcH = bounds.height().coerceAtLeast(1)
        val (targetW, targetH) = computeAspectSize(srcW, srcH, maxDimension)

        val durationMs = composition.duration.toLong().coerceIn(400L, 4000L)
        val isStatic = composition.endFrame <= composition.startFrame
        val frameCount = if (isStatic) {
            1
        } else {
            ((durationMs / 1000.0) * 15.0).roundToInt().coerceIn(8, 36)
        }
        val delayCs = (durationMs.toDouble() / frameCount / 10.0).roundToInt().coerceIn(5, 20)

        val drawable = LottieDrawable().apply {
            setComposition(composition)
            setBounds(0, 0, targetW, targetH)
        }

        val bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val frames = ArrayList<GifFrame>(frameCount)
        var thumbPngBytes: ByteArray? = null

        try {
            val pixelCount = targetW * targetH
            for (i in 0 until frameCount) {
                val progress = if (frameCount <= 1) 0f else i.toFloat() / frameCount.toFloat()
                drawable.progress = progress
                canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                drawable.draw(canvas)

                if (i == 0) {
                    val pngOut = ByteArrayOutputStream()
                    bitmap.compress(Bitmap.CompressFormat.PNG, 90, pngOut)
                    thumbPngBytes = pngOut.toByteArray()
                }

                val pixels = IntArray(pixelCount)
                bitmap.getPixels(pixels, 0, targetW, 0, 0, targetW, targetH)
                frames.add(GifFrame(targetW, targetH, pixels, delayCs))
            }
        } finally {
            bitmap.recycle()
        }

        if (frames.isEmpty() || thumbPngBytes == null) return null
        val gifBytes = AnimatedGifEncoder.encode(targetW, targetH, frames, loopCount = 0)
        return TranscodedStickerResult(
            gifBytes = gifBytes,
            thumbnailPngBytes = thumbPngBytes!!,
            width = targetW,
            height = targetH,
        )
    }

    fun transcodeWebmToGif(
        webmFile: File,
        maxDimension: Int = TARGET_SIZE,
    ): TranscodedStickerResult? {
        if (!webmFile.isFile || webmFile.length() <= 0L) return null
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(webmFile.absolutePath)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?.takeIf { it > 0L }
                ?.coerceIn(500L, 3500L)
                ?: 2500L

            val srcW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull()
                ?.takeIf { it > 0 }
                ?: 512
            val srcH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull()
                ?.takeIf { it > 0 }
                ?: 512
            val (targetW, targetH) = computeAspectSize(srcW, srcH, maxDimension)

            val frameCount = ((durationMs / 1000.0) * 12.0).roundToInt().coerceIn(6, 30)
            val delayCs = (durationMs.toDouble() / frameCount / 10.0).roundToInt().coerceIn(6, 20)

            val frames = ArrayList<GifFrame>(frameCount)
            var thumbPngBytes: ByteArray? = null
            val pixelCount = targetW * targetH

            for (i in 0 until frameCount) {
                val timeUs = (durationMs * 1000L * i) / frameCount
                val rawBmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    retriever.getScaledFrameAtTime(
                        timeUs,
                        MediaMetadataRetriever.OPTION_CLOSEST,
                        targetW,
                        targetH,
                    )
                } else {
                    retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)?.let { full ->
                        if (full.width == targetW && full.height == targetH) {
                            full
                        } else {
                            val scaled = Bitmap.createScaledBitmap(full, targetW, targetH, true)
                            if (scaled !== full) full.recycle()
                            scaled
                        }
                    }
                } ?: continue

                val argbBmp = if (rawBmp.config == Bitmap.Config.ARGB_8888) {
                    rawBmp
                } else {
                    val copy = rawBmp.copy(Bitmap.Config.ARGB_8888, false)
                    rawBmp.recycle()
                    copy
                }

                try {
                    val w = argbBmp.width.coerceAtLeast(1)
                    val h = argbBmp.height.coerceAtLeast(1)
                    val workingBmp = if (w == targetW && h == targetH) {
                        argbBmp
                    } else {
                        Bitmap.createScaledBitmap(argbBmp, targetW, targetH, true)
                    }
                    try {
                        if (thumbPngBytes == null) {
                            val pngOut = ByteArrayOutputStream()
                            workingBmp.compress(Bitmap.CompressFormat.PNG, 90, pngOut)
                            thumbPngBytes = pngOut.toByteArray()
                        }
                        val pixels = IntArray(pixelCount)
                        workingBmp.getPixels(pixels, 0, targetW, 0, 0, targetW, targetH)
                        frames.add(GifFrame(targetW, targetH, pixels, delayCs))
                    } finally {
                        if (workingBmp !== argbBmp) {
                            workingBmp.recycle()
                        }
                    }
                } finally {
                    argbBmp.recycle()
                }
            }

            if (frames.isEmpty() || thumbPngBytes == null) return null
            val gifBytes = AnimatedGifEncoder.encode(targetW, targetH, frames, loopCount = 0)
            TranscodedStickerResult(
                gifBytes = gifBytes,
                thumbnailPngBytes = thumbPngBytes!!,
                width = targetW,
                height = targetH,
            )
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun computeAspectSize(srcW: Int, srcH: Int, maxDim: Int): Pair<Int, Int> {
        val clampedMax = maxDim.coerceAtLeast(64)
        return if (srcW >= srcH) {
            val w = clampedMax
            val h = ((srcH.toDouble() / srcW.toDouble()) * clampedMax).roundToInt().coerceIn(64, clampedMax)
            w to h
        } else {
            val h = clampedMax
            val w = ((srcW.toDouble() / srcH.toDouble()) * clampedMax).roundToInt().coerceIn(64, clampedMax)
            w to h
        }
    }
}
