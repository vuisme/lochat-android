package com.chguard.lochat.android.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageFormat
import android.graphics.PorterDuff
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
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
 * Transcodes video stickers (`.webm` VP9) into compact transparent animated GIFs (`image/gif`)
 * so LoChat iOS, Web, Desktop, and Android render them inline inside `m.sticker`.
 * Uses sequential `MediaExtractor` + `MediaCodec` YUV_420_888 decoding as primary path (avoids
 * keyframe-0 snapping on short VP9 `.webm` clips) and falls back to `MediaMetadataRetriever`.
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

    internal fun hasDistinctFrames(frames: List<GifFrame>): Boolean {
        if (frames.size < 2) return false
        val first = frames.first().argbPixels
        val len = first.size
        if (len == 0) return false
        val step = (len / 256).coerceAtLeast(1)
        for (idx in 1 until frames.size) {
            val cur = frames[idx].argbPixels
            if (cur.size != len) return true
            var p = 0
            while (p < len) {
                if (cur[p] != first[p]) return true
                p += step
            }
        }
        return false
    }

    /**
     * Strips outer black matte background from decoded VP9 video frames when Android's YUV
     * decoder discards the VP9 alpha track onto a solid black backdrop. Only clears pixels
     * flood-filled from the outer border when at least 3 of 4 outer corners are near-black.
     */
    internal fun stripBorderConnectedBlackMatte(pixels: IntArray, width: Int, height: Int) {
        if (width <= 2 || height <= 2 || pixels.size < width * height) return

        fun isNearBlack(argb: Int): Boolean {
            val r = (argb ushr 16) and 0xFF
            val g = (argb ushr 8) and 0xFF
            val b = argb and 0xFF
            return r <= 14 && g <= 14 && b <= 14
        }

        val corners = intArrayOf(
            pixels[0],
            pixels[width - 1],
            pixels[(height - 1) * width],
            pixels[(height - 1) * width + (width - 1)],
        )
        var blackCorners = 0
        for (c in corners) {
            if (isNearBlack(c)) blackCorners++
        }
        if (blackCorners < 3) return

        val total = width * height
        val visited = BooleanArray(total)
        val queue = IntArray(total)
        var head = 0
        var tail = 0

        fun enqueueIfBlack(idx: Int) {
            if (!visited[idx] && isNearBlack(pixels[idx])) {
                visited[idx] = true
                queue[tail++] = idx
            }
        }

        for (x in 0 until width) {
            enqueueIfBlack(x)
            enqueueIfBlack((height - 1) * width + x)
        }
        for (y in 1 until (height - 1)) {
            enqueueIfBlack(y * width)
            enqueueIfBlack(y * width + (width - 1))
        }

        while (head < tail) {
            val idx = queue[head++]
            pixels[idx] = pixels[idx] and 0x00FFFFFF
            val x = idx % width
            val y = idx / width
            if (x > 0) enqueueIfBlack(idx - 1)
            if (x + 1 < width) enqueueIfBlack(idx + 1)
            if (y > 0) enqueueIfBlack(idx - width)
            if (y + 1 < height) enqueueIfBlack(idx + width)
        }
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

        val codecDecoded = decodeWebmFramesWithMediaCodec(webmFile, maxDimension)
        if (codecDecoded != null && codecDecoded.frames.size >= 2) {
            return encodeDecodedFrames(
                width = codecDecoded.width,
                height = codecDecoded.height,
                frames = codecDecoded.frames,
            )
        }

        val retrieverDecoded = decodeWebmFramesWithRetriever(webmFile, maxDimension)
        if (retrieverDecoded != null && retrieverDecoded.frames.isNotEmpty()) {
            return encodeDecodedFrames(
                width = retrieverDecoded.width,
                height = retrieverDecoded.height,
                frames = retrieverDecoded.frames,
            )
        }

        if (codecDecoded != null && codecDecoded.frames.isNotEmpty()) {
            return encodeDecodedFrames(
                width = codecDecoded.width,
                height = codecDecoded.height,
                frames = codecDecoded.frames,
            )
        }

        return null
    }

    private data class DecodedFrameBatch(
        val width: Int,
        val height: Int,
        val frames: List<GifFrame>,
    )

    private fun encodeDecodedFrames(
        width: Int,
        height: Int,
        frames: List<GifFrame>,
    ): TranscodedStickerResult? {
        if (frames.isEmpty()) return null
        val gifBytes = AnimatedGifEncoder.encode(width, height, frames, loopCount = 0)
        val firstBmp = Bitmap.createBitmap(frames[0].argbPixels, width, height, Bitmap.Config.ARGB_8888)
        val thumbPng = ByteArrayOutputStream()
        try {
            firstBmp.compress(Bitmap.CompressFormat.PNG, 90, thumbPng)
        } finally {
            firstBmp.recycle()
        }
        return TranscodedStickerResult(
            gifBytes = gifBytes,
            thumbnailPngBytes = thumbPng.toByteArray(),
            width = width,
            height = height,
        )
    }

    private fun decodeWebmFramesWithMediaCodec(
        webmFile: File,
        maxDimension: Int,
    ): DecodedFrameBatch? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        return try {
            extractor.setDataSource(webmFile.absolutePath)
            var videoTrackIdx = -1
            var trackFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/")) {
                    videoTrackIdx = i
                    trackFormat = fmt
                    break
                }
            }
            if (videoTrackIdx < 0 || trackFormat == null) return null

            val mime = trackFormat.getString(MediaFormat.KEY_MIME) ?: return null
            extractor.selectTrack(videoTrackIdx)

            val srcW = if (trackFormat.containsKey(MediaFormat.KEY_WIDTH)) trackFormat.getInteger(MediaFormat.KEY_WIDTH).coerceAtLeast(1) else 512
            val srcH = if (trackFormat.containsKey(MediaFormat.KEY_HEIGHT)) trackFormat.getInteger(MediaFormat.KEY_HEIGHT).coerceAtLeast(1) else 512
            val (targetW, targetH) = computeAspectSize(srcW, srcH, maxDimension)

            val durationUs = if (trackFormat.containsKey(MediaFormat.KEY_DURATION)) {
                trackFormat.getLong(MediaFormat.KEY_DURATION).coerceIn(400_000L, 4_000_000L)
            } else {
                2_500_000L
            }
            val maxFrames = 28
            val minIntervalUs = (durationUs / maxFrames).coerceAtLeast(75_000L)

            trackFormat.setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible,
            )

            codec = MediaCodec.createDecoderByType(mime).apply {
                configure(trackFormat, null, null, 0)
                start()
            }

            val bufferInfo = MediaCodec.BufferInfo()
            val capturedPixels = ArrayList<IntArray>(maxFrames)
            val capturedPtsUs = ArrayList<Long>(maxFrames)
            var inputDone = false
            var outputDone = false
            var lastSampledPtsUs = Long.MIN_VALUE
            var iterations = 0
            val startWallMs = System.currentTimeMillis()

            while (!outputDone && iterations < 2000 && (System.currentTimeMillis() - startWallMs) < 8_000L) {
                iterations++
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        val sampleSize = if (inBuf != null) extractor.readSampleData(inBuf, 0) else -1
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val ptsUs = extractor.sampleTime.coerceAtLeast(0L)
                            codec.queueInputBuffer(inIdx, 0, sampleSize, ptsUs, 0)
                            extractor.advance()
                            if (ptsUs > 4_500_000L) {
                                // Stop ingesting overly long videos past 4.5s
                                inputDone = false
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                when {
                    outIdx >= 0 -> {
                        val isEos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        val ptsUs = bufferInfo.presentationTimeUs
                        val shouldSample = !isEos &&
                            bufferInfo.size > 0 &&
                            capturedPixels.size < maxFrames &&
                            (lastSampledPtsUs == Long.MIN_VALUE || (ptsUs - lastSampledPtsUs) >= minIntervalUs)

                        if (shouldSample) {
                            val img = runCatching { codec.getOutputImage(outIdx) }.getOrNull()
                            if (img != null) {
                                try {
                                    if (img.format == ImageFormat.YUV_420_888 && img.planes.size >= 3) {
                                        val argb = yuvImageToScaledArgb(img, targetW, targetH)
                                        stripBorderConnectedBlackMatte(argb, targetW, targetH)
                                        capturedPixels.add(argb)
                                        capturedPtsUs.add(ptsUs)
                                        lastSampledPtsUs = ptsUs
                                    }
                                } finally {
                                    img.close()
                                }
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if (isEos || capturedPixels.size >= maxFrames) {
                            outputDone = true
                        }
                    }
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER && inputDone && iterations > 60 -> {
                        outputDone = true
                    }
                }
            }

            if (capturedPixels.isEmpty()) return null
            val delayCs = if (capturedPtsUs.size >= 2) {
                val spanUs = (capturedPtsUs.last() - capturedPtsUs.first()).coerceAtLeast(100_000L)
                (spanUs.toDouble() / (capturedPtsUs.size - 1) / 10_000.0).roundToInt().coerceIn(6, 20)
            } else {
                10
            }
            val gifFrames = capturedPixels.map { px ->
                GifFrame(targetW, targetH, px, delayCs)
            }
            DecodedFrameBatch(targetW, targetH, gifFrames)
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun yuvImageToScaledArgb(
        image: Image,
        targetW: Int,
        targetH: Int,
    ): IntArray {
        val crop = image.cropRect
        val srcW = crop.width().coerceAtLeast(1)
        val srcH = crop.height().coerceAtLeast(1)
        val planes = image.planes
        val yBuf = planes[0].buffer
        val uBuf = planes[1].buffer
        val vBuf = planes[2].buffer
        val yRowStride = planes[0].rowStride
        val yPixStride = planes[0].pixelStride
        val uRowStride = planes[1].rowStride
        val uPixStride = planes[1].pixelStride
        val vRowStride = planes[2].rowStride
        val vPixStride = planes[2].pixelStride

        val yLimit = yBuf.limit()
        val uLimit = uBuf.limit()
        val vLimit = vBuf.limit()

        val out = IntArray(targetW * targetH)
        var dstIdx = 0
        for (dy in 0 until targetH) {
            val sy = (crop.top + (dy * srcH) / targetH).coerceIn(0, (crop.bottom - 1).coerceAtLeast(0))
            val cy = sy ushr 1
            val yRowBase = sy * yRowStride
            val uRowBase = cy * uRowStride
            val vRowBase = cy * vRowStride
            for (dx in 0 until targetW) {
                val sx = (crop.left + (dx * srcW) / targetW).coerceIn(0, (crop.right - 1).coerceAtLeast(0))
                val cx = sx ushr 1
                val yOffset = (yRowBase + sx * yPixStride).coerceIn(0, yLimit - 1)
                val uOffset = (uRowBase + cx * uPixStride).coerceIn(0, uLimit - 1)
                val vOffset = (vRowBase + cx * vPixStride).coerceIn(0, vLimit - 1)

                val yVal = yBuf.get(yOffset).toInt() and 0xFF
                val uVal = (uBuf.get(uOffset).toInt() and 0xFF) - 128
                val vVal = (vBuf.get(vOffset).toInt() and 0xFF) - 128

                val c = (yVal - 16).coerceAtLeast(0)
                val r = ((298 * c + 409 * vVal + 128) shr 8).coerceIn(0, 255)
                val g = ((298 * c - 100 * uVal - 208 * vVal + 128) shr 8).coerceIn(0, 255)
                val b = ((298 * c + 516 * uVal + 128) shr 8).coerceIn(0, 255)
                out[dstIdx++] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return out
    }

    private fun decodeWebmFramesWithRetriever(
        webmFile: File,
        maxDimension: Int,
    ): DecodedFrameBatch? {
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

            val totalFramesMeta = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toIntOrNull() ?: 0
            } else {
                0
            }

            val frameCount = ((durationMs / 1000.0) * 12.0).roundToInt().coerceIn(6, 28)
            val delayCs = (durationMs.toDouble() / frameCount / 10.0).roundToInt().coerceIn(6, 20)
            val frames = ArrayList<GifFrame>(frameCount)
            val pixelCount = targetW * targetH

            for (i in 0 until frameCount) {
                val rawBmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && totalFramesMeta >= 2) {
                    val frameIdx = ((i.toDouble() / frameCount) * totalFramesMeta)
                        .roundToInt()
                        .coerceIn(0, totalFramesMeta - 1)
                    retriever.getFrameAtIndex(frameIdx)
                } else {
                    val timeUs = (durationMs * 1000L * i) / frameCount
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                        retriever.getScaledFrameAtTime(
                            timeUs,
                            MediaMetadataRetriever.OPTION_CLOSEST,
                            targetW,
                            targetH,
                        )
                    } else {
                        retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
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
                    val workingBmp = if (argbBmp.width == targetW && argbBmp.height == targetH) {
                        argbBmp
                    } else {
                        Bitmap.createScaledBitmap(argbBmp, targetW, targetH, true)
                    }
                    try {
                        val pixels = IntArray(pixelCount)
                        workingBmp.getPixels(pixels, 0, targetW, 0, 0, targetW, targetH)
                        stripBorderConnectedBlackMatte(pixels, targetW, targetH)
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

            if (frames.isEmpty()) null else DecodedFrameBatch(targetW, targetH, frames)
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
