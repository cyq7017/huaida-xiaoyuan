package cn.hygxy.campus

import android.graphics.Bitmap
import android.graphics.Color

/**
 * 轻量级纯本地 QR Code (Version 1-9, ECC Level L, Byte Mode) 编码器。
 * 无需任何第三方依赖，离线瞬时将支付链接编码为高清黑白二维码 Bitmap。
 */
object QrBitmapHelper {
    // Version 1..9, ECC Level L: [totalCodewords, dataCodewords, ecPerBlock, numBlocks]
    private val VER_L = arrayOf(
        intArrayOf(0, 0, 0, 0),
        intArrayOf(26, 19, 7, 1),     // V1: 21x21, max 17B
        intArrayOf(44, 34, 10, 1),    // V2: 25x25, max 32B
        intArrayOf(70, 55, 15, 1),    // V3: 29x29, max 53B
        intArrayOf(100, 80, 20, 1),   // V4: 33x33, max 78B
        intArrayOf(134, 108, 26, 1),  // V5: 37x37, max 106B
        intArrayOf(172, 136, 18, 2),  // V6: 41x41, max 134B (2 blocks of 68 data + 18 ec)
        intArrayOf(196, 156, 20, 2),  // V7: 45x45, max 154B
        intArrayOf(242, 194, 24, 2),  // V8: 49x49, max 192B
        intArrayOf(292, 232, 30, 2)   // V9: 53x53, max 230B
    )

    private val ALIGN_POS = arrayOf(
        intArrayOf(),
        intArrayOf(),
        intArrayOf(6, 18),
        intArrayOf(6, 22),
        intArrayOf(6, 26),
        intArrayOf(6, 30),
        intArrayOf(6, 34),
        intArrayOf(6, 22, 38),
        intArrayOf(6, 24, 42),
        intArrayOf(6, 26, 46)
    )

    // Precomputed BCH(15,5) format string for ECC L (01) + Mask 0 (000) = 01000 -> masked with 101010000010010
    // 01000 -> BCH = 010001110110111 ^ 101010000010010 = 111011111000100 (0x77C4)
    private const val FORMAT_L_MASK0 = 0x77C4

    fun generateBitmap(content: String, sizePx: Int = 640): Bitmap? {
        val bytes = content.toByteArray(Charsets.UTF_8)
        var ver = -1
        for (v in 1..9) {
            // Byte mode overhead: 4-bit mode + 8-bit length + 4-bit terminator ~= 2 bytes
            if (bytes.size + 2 <= VER_L[v][1]) {
                ver = v
                break
            }
        }
        if (ver < 0) return null

        val spec = VER_L[ver]
        val totalCw = spec[0]
        val dataCw = spec[1]
        val ecPerBlk = spec[2]
        val numBlks = spec[3]

        val bits = ArrayList<Int>(dataCw * 8)
        fun pushBits(value: Int, count: Int) {
            for (i in count - 1 downTo 0) bits.add((value shr i) and 1)
        }

        // Mode 0100 (Byte), Char count (8 bits for V1..V9)
        pushBits(0b0100, 4)
        pushBits(bytes.size, 8)
        for (b in bytes) pushBits(b.toInt() and 0xFF, 8)
        // Terminator up to 4 zero bits
        val maxBits = dataCw * 8
        for (i in 0 until minOf(4, maxBits - bits.size)) bits.add(0)
        while (bits.size % 8 != 0) bits.add(0)
        var padIdx = 0
        while (bits.size < maxBits) {
            pushBits(if (padIdx % 2 == 0) 0xEC else 0x11, 8)
            padIdx++
        }

        val dataBytes = IntArray(dataCw) { i ->
            var v = 0
            for (b in 0 until 8) v = (v shl 1) or bits[i * 8 + b]
            v
        }

        // Split blocks & compute RS EC
        val shortBlkLen = dataCw / numBlks
        val longBlks = dataCw % numBlks
        val dataBlocks = Array(numBlks) { i ->
            val len = shortBlkLen + if (i >= numBlks - longBlks) 1 else 0
            IntArray(len)
        }
        var offset = 0
        for (i in 0 until numBlks) {
            val len = dataBlocks[i].size
            for (j in 0 until len) dataBlocks[i][j] = dataBytes[offset++]
        }
        val ecBlocks = Array(numBlks) { i -> computeRs(dataBlocks[i], ecPerBlk) }

        val interleaved = ArrayList<Int>(totalCw)
        val maxDataLen = dataBlocks.maxOf { it.size }
        for (j in 0 until maxDataLen) {
            for (i in 0 until numBlks) if (j < dataBlocks[i].size) interleaved.add(dataBlocks[i][j])
        }
        for (j in 0 until ecPerBlk) {
            for (i in 0 until numBlks) interleaved.add(ecBlocks[i][j])
        }

        val dim = ver * 4 + 17
        val mod = Array(dim) { IntArray(dim) { -1 } } // -1 unset, 0 white, 1 black
        val fixed = Array(dim) { BooleanArray(dim) }

        fun setFunc(r: Int, c: Int, black: Boolean) {
            if (r in 0 until dim && c in 0 until dim) {
                mod[r][c] = if (black) 1 else 0
                fixed[r][c] = true
            }
        }

        fun drawFinder(tr: Int, tc: Int) {
            for (r in -1..7) {
                for (c in -1..7) {
                    val rr = tr + r; val cc = tc + c
                    if (rr !in 0 until dim || cc !in 0 until dim) continue
                    val black = (r in 0..6 && c in 0..6) && (r == 0 || r == 6 || c == 0 || c == 6 || (r in 2..4 && c in 2..4))
                    setFunc(rr, cc, black)
                }
            }
        }
        drawFinder(0, 0)
        drawFinder(0, dim - 7)
        drawFinder(dim - 7, 0)

        val ap = ALIGN_POS[ver]
        for (r in ap) {
            for (c in ap) {
                if (fixed[r][c]) continue
                for (dr in -2..2) for (dc in -2..2) {
                    val black = kotlin.math.max(kotlin.math.abs(dr), kotlin.math.abs(dc)) != 1
                    setFunc(r + dr, c + dc, black)
                }
            }
        }

        for (i in 8 until dim - 8) {
            val b = (i % 2 == 0)
            if (!fixed[6][i]) setFunc(6, i, b)
            if (!fixed[i][6]) setFunc(i, 6, b)
        }
        // Dark module
        setFunc(4 * ver + 9, 8, true)

        // Reserve format info cells
        for (i in 0..8) {
            if (!fixed[8][i]) fixed[8][i] = true
            if (!fixed[i][8]) fixed[i][8] = true
        }
        for (i in dim - 8 until dim) {
            fixed[8][i] = true
            fixed[i][8] = true
        }

        // Write format info (mask 0, ECC L)
        for (i in 0 until 15) {
            val b = ((FORMAT_L_MASK0 shr i) and 1) == 1
            if (i < 6) setFunc(i, 8, b)
            else if (i < 8) setFunc(i + 1, 8, b)
            else setFunc(dim - 15 + i, 8, b)

            if (i < 8) setFunc(8, dim - 1 - i, b)
            else if (i == 8) setFunc(8, 7, b)
            else setFunc(8, 14 - i, b)
        }

        // Place data bits in zig-zag order + apply mask 0 ((r + c) % 2 == 0)
        val allBits = ArrayList<Int>(interleaved.size * 8 + 7)
        for (cw in interleaved) {
            for (k in 7 downTo 0) allBits.add((cw shr k) and 1)
        }
        var bitIdx = 0
        var dirUp = true
        var col = dim - 1
        while (col > 0) {
            if (col == 6) col--
            for (step in 0 until dim) {
                val row = if (dirUp) dim - 1 - step else step
                for (dc in 0..1) {
                    val c = col - dc
                    if (!fixed[row][c]) {
                        val rawBit = if (bitIdx < allBits.size) allBits[bitIdx++] else 0
                        val masked = rawBit xor (if ((row + c) % 2 == 0) 1 else 0)
                        mod[row][c] = masked
                    }
                }
            }
            dirUp = !dirUp
            col -= 2
        }

        // Render with 4-module quiet zone
        val quiet = 4
        val full = dim + quiet * 2
        val scale = maxOf(4, sizePx / full)
        val outDim = full * scale
        val bmp = Bitmap.createBitmap(outDim, outDim, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(outDim * outDim) { Color.WHITE }
        for (r in 0 until dim) {
            for (c in 0 until dim) {
                if (mod[r][c] == 1) {
                    val py0 = (r + quiet) * scale
                    val px0 = (c + quiet) * scale
                    for (dy in 0 until scale) {
                        val base = (py0 + dy) * outDim + px0
                        for (dx in 0 until scale) pixels[base + dx] = Color.BLACK
                    }
                }
            }
        }
        bmp.setPixels(pixels, 0, outDim, 0, 0, outDim, outDim)
        return bmp
    }

    private fun computeRs(data: IntArray, ecLen: Int): IntArray {
        val gfExp = IntArray(512)
        val gfLog = IntArray(256)
        var x = 1
        for (i in 0 until 255) {
            gfExp[i] = x
            gfLog[x] = i
            x = x shl 1
            if (x and 0x100 != 0) x = x xor 0x11D
        }
        for (i in 255 until 512) gfExp[i] = gfExp[i - 255]

        fun gfMul(a: Int, b: Int): Int = if (a == 0 || b == 0) 0 else gfExp[gfLog[a] + gfLog[b]]

        var gen = intArrayOf(1)
        for (i in 0 until ecLen) {
            val next = IntArray(gen.size + 1)
            val root = gfExp[i]
            for (j in gen.indices) {
                next[j] = next[j] xor gen[j]
                next[j + 1] = next[j + 1] xor gfMul(gen[j], root)
            }
            gen = next
        }

        val rem = IntArray(ecLen)
        for (d in data) {
            val factor = d xor rem[0]
            for (i in 0 until ecLen - 1) rem[i] = rem[i + 1]
            rem[ecLen - 1] = 0
            for (i in 0 until ecLen) rem[i] = rem[i] xor gfMul(gen[i + 1], factor)
        }
        return rem
    }
}
