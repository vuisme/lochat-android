package com.chguard.lochat.android.data

import java.io.ByteArrayOutputStream

/**
 * Single RGBA frame for [AnimatedGifEncoder].
 */
data class GifFrame(
    val width: Int,
    val height: Int,
    val argbPixels: IntArray,
    val delayCentiseconds: Int,
)

/**
 * Pure-Kotlin GIF89a animated encoder supporting alpha transparency, Median-Cut 255-color
 * quantization (with palette index 255 reserved for transparency), Netscape 2.0 infinite looping,
 * and standard variable-width 9..12-bit LZW compression.
 */
object AnimatedGifEncoder {
    private const val TRANSPARENT_INDEX = 255
    private const val MAX_OPAQUE_COLORS = 255
    private const val TABLE_SIZE = 5003
    private const val MAX_LZW_CODE = 4096

    fun encode(
        width: Int,
        height: Int,
        frames: List<GifFrame>,
        loopCount: Int = 0,
    ): ByteArray {
        require(width in 1..65535) { "Invalid GIF width: $width" }
        require(height in 1..65535) { "Invalid GIF height: $height" }
        require(frames.isNotEmpty()) { "Animated GIF requires at least one frame." }
        val expectedPixels = width * height
        for (f in frames) {
            require(f.width == width && f.height == height && f.argbPixels.size >= expectedPixels) {
                "Frame dimensions mismatch: expected ${width}x${height}, got ${f.width}x${f.height}"
            }
        }

        val paletteRgb = buildGlobalPalette(frames)
        val colorLut = IntArray(32768) { -1 }
        val out = ByteArrayOutputStream(expectedPixels * frames.size / 3 + 2048)

        // 1. GIF89a Header
        out.write("GIF89a".toByteArray(Charsets.US_ASCII))

        // 2. Logical Screen Descriptor (Global Color Table present, 8-bit color depth, 256 colors)
        writeShortLe(out, width)
        writeShortLe(out, height)
        out.write(0xF7) // GCT flag=1, Color res=7 (8-bit), Sort=0, Size=7 (2^(7+1)=256 entries)
        out.write(TRANSPARENT_INDEX) // Background color index = transparent
        out.write(0x00) // Pixel aspect ratio = 0

        // 3. Global Color Table (256 RGB triplets = 768 bytes)
        for (i in 0 until 256) {
            val rgb = paletteRgb[i]
            out.write((rgb ushr 16) and 0xFF)
            out.write((rgb ushr 8) and 0xFF)
            out.write(rgb and 0xFF)
        }

        // 4. Netscape 2.0 Application Extension (infinite loop when loopCount == 0)
        out.write(0x21)
        out.write(0xFF)
        out.write(0x0B)
        out.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
        out.write(0x03)
        out.write(0x01)
        writeShortLe(out, loopCount.coerceIn(0, 65535))
        out.write(0x00)

        // 5. Image Frames
        val indexedPixels = ByteArray(expectedPixels)
        val lzwScratch = LzwEncoder(out)

        for (frame in frames) {
            val pixels = frame.argbPixels
            for (i in 0 until expectedPixels) {
                val argb = pixels[i]
                val alpha = (argb ushr 24) and 0xFF
                if (alpha < 128) {
                    indexedPixels[i] = TRANSPARENT_INDEX.toByte()
                } else {
                    val key = (((argb ushr 19) and 0x1F) shl 10) or
                        (((argb ushr 11) and 0x1F) shl 5) or
                        ((argb ushr 3) and 0x1F)
                    var idx = colorLut[key]
                    if (idx < 0) {
                        val r = ((key ushr 10) and 0x1F) shl 3 or 0x04
                        val g = ((key ushr 5) and 0x1F) shl 3 or 0x04
                        val b = (key and 0x1F) shl 3 or 0x04
                        idx = findNearestPaletteIndex(r, g, b, paletteRgb)
                        colorLut[key] = idx
                    }
                    indexedPixels[i] = idx.toByte()
                }
            }

            // Graphic Control Extension: disposal=2 (restore to background), userInput=0, transparent=1 -> 0x09
            out.write(0x21)
            out.write(0xF9)
            out.write(0x04)
            out.write(0x09)
            writeShortLe(out, frame.delayCentiseconds.coerceIn(2, 65535))
            out.write(TRANSPARENT_INDEX)
            out.write(0x00)

            // Image Descriptor
            out.write(0x2C)
            writeShortLe(out, 0)
            writeShortLe(out, 0)
            writeShortLe(out, width)
            writeShortLe(out, height)
            out.write(0x00) // No local color table, not interlaced

            // LZW Compressed Image Data
            lzwScratch.encode(indexedPixels, expectedPixels)
        }

        // 6. GIF Trailer
        out.write(0x3B)
        return out.toByteArray()
    }

    private fun buildGlobalPalette(frames: List<GifFrame>): IntArray {
        val colorBuckets = LinkedHashMap<Int, Int>(4096)
        val totalSamplesTarget = 32768
        val totalPixelsAllFrames = frames.sumOf { (it.width * it.height).toLong() }.coerceAtLeast(1L)
        val stride = (totalPixelsAllFrames / totalSamplesTarget).toInt().coerceAtLeast(1)

        var stepOffset = 0
        for (frame in frames) {
            val len = frame.width * frame.height
            val px = frame.argbPixels
            var i = stepOffset % stride
            while (i < len) {
                val argb = px[i]
                if (((argb ushr 24) and 0xFF) >= 128) {
                    // Quantize slightly to 6-bit per channel (24->18 bit) during sampling to bound unique count
                    // while preserving exact centroids during averaging.
                    val rgb = argb and 0x00FFFFFF
                    colorBuckets[rgb] = (colorBuckets[rgb] ?: 0) + 1
                }
                i += stride
            }
            stepOffset = (stepOffset + len) % stride
        }

        val palette = IntArray(256)
        if (colorBuckets.isEmpty()) {
            return palette
        }

        if (colorBuckets.size <= MAX_OPAQUE_COLORS) {
            var idx = 0
            for (rgb in colorBuckets.keys) {
                palette[idx++] = rgb
            }
            return palette
        }

        // Median-Cut quantization up to 255 weighted RGB samples
        val entries = colorBuckets.entries.map { ColorEntry(it.key, it.value) }.toMutableList()
        val initialBox = ColorBox(entries, 0, entries.size)
        val boxes = ArrayList<ColorBox>(MAX_OPAQUE_COLORS)
        boxes.add(initialBox)

        while (boxes.size < MAX_OPAQUE_COLORS) {
            var bestIdx = -1
            var bestScore = 0
            for (i in boxes.indices) {
                val box = boxes[i]
                if (box.count > 1) {
                    val span = box.maxSpan
                    if (span > bestScore) {
                        bestScore = span
                        bestIdx = i
                    }
                }
            }
            if (bestIdx < 0 || bestScore <= 0) break

            val boxToSplit = boxes.removeAt(bestIdx)
            val split = splitBox(boxToSplit)
            if (split != null) {
                boxes.add(split.first)
                boxes.add(split.second)
            } else {
                boxes.add(boxToSplit)
                break
            }
        }

        for ((idx, box) in boxes.take(MAX_OPAQUE_COLORS).withIndex()) {
            palette[idx] = box.averageRgb()
        }
        return palette
    }

    private fun findNearestPaletteIndex(r: Int, g: Int, b: Int, palette: IntArray): Int {
        var bestIdx = 0
        var bestDist = Int.MAX_VALUE
        for (i in 0 until MAX_OPAQUE_COLORS) {
            val rgb = palette[i]
            val dr = r - ((rgb ushr 16) and 0xFF)
            val dg = g - ((rgb ushr 8) and 0xFF)
            val db = b - (rgb and 0xFF)
            val dist = dr * dr + dg * dg + db * db
            if (dist < bestDist) {
                bestDist = dist
                bestIdx = i
                if (dist == 0) break
            }
        }
        return bestIdx
    }

    private class ColorEntry(val rgb: Int, val weight: Int) {
        val r: Int get() = (rgb ushr 16) and 0xFF
        val g: Int get() = (rgb ushr 8) and 0xFF
        val b: Int get() = rgb and 0xFF
    }

    private class ColorBox(
        val entries: MutableList<ColorEntry>,
        val start: Int,
        val end: Int,
    ) {
        val count: Int = end - start
        val rMin: Int
        val rMax: Int
        val gMin: Int
        val gMax: Int
        val bMin: Int
        val bMax: Int

        init {
            var minR = 255
            var maxR = 0
            var minG = 255
            var maxG = 0
            var minB = 255
            var maxB = 0
            for (i in start until end) {
                val e = entries[i]
                if (e.r < minR) minR = e.r
                if (e.r > maxR) maxR = e.r
                if (e.g < minG) minG = e.g
                if (e.g > maxG) maxG = e.g
                if (e.b < minB) minB = e.b
                if (e.b > maxB) maxB = e.b
            }
            rMin = minR
            rMax = maxR
            gMin = minG
            gMax = maxG
            bMin = minB
            bMax = maxB
        }

        val rSpan: Int get() = rMax - rMin
        val gSpan: Int get() = gMax - gMin
        val bSpan: Int get() = bMax - bMin
        val maxSpan: Int get() = maxOf(rSpan, gSpan, bSpan)

        fun averageRgb(): Int {
            var sumR = 0L
            var sumG = 0L
            var sumB = 0L
            var totalW = 0L
            for (i in start until end) {
                val e = entries[i]
                val w = e.weight.toLong()
                sumR += e.r * w
                sumG += e.g * w
                sumB += e.b * w
                totalW += w
            }
            if (totalW <= 0L) return 0
            val r = (sumR / totalW).toInt().coerceIn(0, 255)
            val g = (sumG / totalW).toInt().coerceIn(0, 255)
            val b = (sumB / totalW).toInt().coerceIn(0, 255)
            return (r shl 16) or (g shl 8) or b
        }
    }

    private fun splitBox(box: ColorBox): Pair<ColorBox, ColorBox>? {
        if (box.count < 2) return null
        val channel = when {
            box.rSpan >= box.gSpan && box.rSpan >= box.bSpan -> 0
            box.gSpan >= box.bSpan -> 1
            else -> 2
        }
        val sub = box.entries.subList(box.start, box.end)
        sub.sortWith { a, b ->
            when (channel) {
                0 -> a.r.compareTo(b.r)
                1 -> a.g.compareTo(b.g)
                else -> a.b.compareTo(b.b)
            }
        }
        var totalWeight = 0L
        for (i in box.start until box.end) {
            totalWeight += box.entries[i].weight
        }
        val half = totalWeight / 2L
        var acc = 0L
        var splitIdx = box.start + 1
        for (i in box.start until (box.end - 1)) {
            acc += box.entries[i].weight
            if (acc >= half) {
                splitIdx = i + 1
                break
            }
        }
        if (splitIdx <= box.start || splitIdx >= box.end) {
            splitIdx = box.start + box.count / 2
        }
        return ColorBox(box.entries, box.start, splitIdx) to ColorBox(box.entries, splitIdx, box.end)
    }

    private fun writeShortLe(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
    }

    /**
     * Stateful zero-allocation GIF LZW encoder (8-bit pixels -> 9..12-bit variable codes).
     */
    private class LzwEncoder(private val out: ByteArrayOutputStream) {
        private val hashKeys = IntArray(TABLE_SIZE)
        private val hashCodes = IntArray(TABLE_SIZE)
        private val subBlock = ByteArray(256)

        private var subBlockLen = 0
        private var bitAccum = 0
        private var bitCount = 0

        fun encode(pixels: ByteArray, length: Int) {
            val minCodeSize = 8
            val clearCode = 1 shl minCodeSize // 256
            val eoiCode = clearCode + 1 // 257

            out.write(minCodeSize)
            subBlockLen = 0
            bitAccum = 0
            bitCount = 0

            var codeBits = minCodeSize + 1 // 9
            var maxCodeForBits = (1 shl codeBits) - 1 // 511
            var nextCode = eoiCode + 1 // 258
            hashKeys.fill(-1)

            writeBits(clearCode, codeBits)

            var prefix = pixels[0].toInt() and 0xFF
            for (i in 1 until length) {
                val c = pixels[i].toInt() and 0xFF
                val fcode = (c shl 12) or prefix
                var hIdx = ((c shl 4) xor prefix) % TABLE_SIZE
                var found = false

                while (hashKeys[hIdx] != -1) {
                    if (hashKeys[hIdx] == fcode) {
                        prefix = hashCodes[hIdx]
                        found = true
                        break
                    }
                    hIdx--
                    if (hIdx < 0) hIdx += TABLE_SIZE
                }

                if (!found) {
                    writeBits(prefix, codeBits)
                    prefix = c
                    if (nextCode < MAX_LZW_CODE) {
                        hashKeys[hIdx] = fcode
                        hashCodes[hIdx] = nextCode
                        if (nextCode > maxCodeForBits && codeBits < 12) {
                            codeBits++
                            maxCodeForBits = (1 shl codeBits) - 1
                        }
                        nextCode++
                    } else {
                        writeBits(clearCode, codeBits)
                        hashKeys.fill(-1)
                        nextCode = eoiCode + 1
                        codeBits = minCodeSize + 1
                        maxCodeForBits = (1 shl codeBits) - 1
                    }
                }
            }

            writeBits(prefix, codeBits)
            if (nextCode > maxCodeForBits && codeBits < 12) {
                codeBits++
            }
            writeBits(eoiCode, codeBits)
            flushBits()
            flushSubBlock()
            out.write(0x00) // Image data block terminator
        }

        private fun writeBits(code: Int, bits: Int) {
            bitAccum = bitAccum or (code shl bitCount)
            bitCount += bits
            while (bitCount >= 8) {
                emitSubBlockByte((bitAccum and 0xFF).toByte())
                bitAccum = bitAccum ushr 8
                bitCount -= 8
            }
        }

        private fun flushBits() {
            if (bitCount > 0) {
                emitSubBlockByte((bitAccum and 0xFF).toByte())
                bitAccum = 0
                bitCount = 0
            }
        }

        private fun emitSubBlockByte(b: Byte) {
            subBlock[subBlockLen++] = b
            if (subBlockLen == 255) {
                flushSubBlock()
            }
        }

        private fun flushSubBlock() {
            if (subBlockLen > 0) {
                out.write(subBlockLen)
                out.write(subBlock, 0, subBlockLen)
                subBlockLen = 0
            }
        }
    }
}
