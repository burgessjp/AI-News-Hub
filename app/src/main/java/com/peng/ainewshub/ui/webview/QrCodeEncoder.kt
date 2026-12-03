package com.peng.ainewshub.ui.webview

/**
 * 零依赖纯 Kotlin QR Code 编码器(ISO/IEC 18004 Model 2, Byte 模式, 纠错等级 M)。
 *
 * 仅用于分享卡片图绘制原文 URL 二维码:支持 Version 1..15(最高 412 字节 UTF-8,
 * 覆盖绝大多数文章链接);超长链接返回 null,由卡片渲染器优雅省略二维码区。
 */
internal class QrMatrix(val size: Int, private val modules: BooleanArray) {
    operator fun get(x: Int, y: Int): Boolean = modules[y * size + x]
}

internal object QrCodeEncoder {

    // EC Level M (格式位 00) 在 Version 1..15 下的 (总数据码字, 块数, 每块纠错码字)
    // 来源: ISO/IEC 18004 Table 9 (1-based index, index 0 占位)
    private val DATA_CODEWORDS_M = intArrayOf(
        0, 16, 28, 44, 64, 86, 108, 124, 154, 182, 216, 254, 290, 334, 365, 415
    )
    private val EC_PER_BLOCK_M = intArrayOf(
        0, 10, 16, 26, 18, 24, 16, 18, 22, 22, 26, 30, 22, 22, 24, 24
    )
    private val NUM_BLOCKS_M = intArrayOf(
        0, 1, 1, 1, 2, 2, 4, 4, 4, 5, 5, 5, 8, 9, 9, 10
    )

    // Alignment pattern 中心坐标表(Version 1..15)
    private val ALIGNMENT_POSITIONS = arrayOf(
        intArrayOf(),
        intArrayOf(),
        intArrayOf(6, 18),
        intArrayOf(6, 22),
        intArrayOf(6, 26),
        intArrayOf(6, 30),
        intArrayOf(6, 34),
        intArrayOf(6, 22, 38),
        intArrayOf(6, 24, 42),
        intArrayOf(6, 26, 46),
        intArrayOf(6, 28, 50),
        intArrayOf(6, 30, 54),
        intArrayOf(6, 32, 58),
        intArrayOf(6, 34, 62),
        intArrayOf(6, 26, 46, 66),
        intArrayOf(6, 26, 48, 70)
    )

    // GF(256) 对数/指数表, 本原多项式 x^8 + x^4 + x^3 + x^2 + 1 (0x11D)
    private val GF_EXP = IntArray(512)
    private val GF_LOG = IntArray(256)

    init {
        var v = 1
        for (i in 0 until 255) {
            GF_EXP[i] = v
            GF_LOG[v] = i
            v = v shl 1
            if (v and 0x100 != 0) v = v xor 0x11D
        }
        for (i in 255 until 512) {
            GF_EXP[i] = GF_EXP[i - 255]
        }
    }

    /** 将 [text] 编码为 QR 矩阵; 空串或超出 Version 15 容量返回 null。 */
    fun encode(text: String): QrMatrix? {
        if (text.isEmpty()) return null
        val bytes = text.toByteArray(Charsets.UTF_8)
        val version = chooseVersion(bytes.size) ?: return null
        val dataCodewords = encodeDataCodewords(bytes, version)
        val allCodewords = addErrorCorrectionAndInterleave(dataCodewords, version)
        return buildBestMatrix(allCodewords, version)
    }

    private fun chooseVersion(byteLen: Int): Int? {
        for (v in 1..15) {
            val countBits = if (v <= 9) 8 else 16
            val capacityBytes = (DATA_CODEWORDS_M[v] * 8 - 4 - countBits) / 8
            if (byteLen <= capacityBytes) return v
        }
        return null
    }

    private fun encodeDataCodewords(bytes: ByteArray, version: Int): ByteArray {
        val totalData = DATA_CODEWORDS_M[version]
        val bits = BitBuffer()
        // Byte mode indicator: 0100
        bits.append(0b0100, 4)
        val countBits = if (version <= 9) 8 else 16
        bits.append(bytes.size, countBits)
        for (b in bytes) {
            bits.append(b.toInt() and 0xFF, 8)
        }
        // Terminator (up to 4 zero bits)
        val capacityBits = totalData * 8
        val termLen = minOf(4, capacityBits - bits.size)
        bits.append(0, termLen)
        // Pad to byte boundary
        val rem = bits.size % 8
        if (rem != 0) bits.append(0, 8 - rem)
        // Pad bytes: 0xEC, 0x11 交替
        var padToggle = true
        while (bits.size < capacityBits) {
            bits.append(if (padToggle) 0xEC else 0x11, 8)
            padToggle = !padToggle
        }
        return bits.toByteArray()
    }

    private fun addErrorCorrectionAndInterleave(data: ByteArray, version: Int): ByteArray {
        val numBlocks = NUM_BLOCKS_M[version]
        val ecLen = EC_PER_BLOCK_M[version]
        val totalData = DATA_CODEWORDS_M[version]
        val shortBlockLen = totalData / numBlocks
        val numLongBlocks = totalData % numBlocks
        val numShortBlocks = numBlocks - numLongBlocks

        val genPoly = rsGeneratorPoly(ecLen)
        val dataBlocks = ArrayList<ByteArray>(numBlocks)
        val ecBlocks = ArrayList<ByteArray>(numBlocks)
        var offset = 0
        for (b in 0 until numBlocks) {
            val len = shortBlockLen + if (b >= numShortBlocks) 1 else 0
            val block = data.copyOfRange(offset, offset + len)
            offset += len
            dataBlocks += block
            ecBlocks += rsComputeRemainder(block, genPoly)
        }

        val out = ByteArray(totalData + numBlocks * ecLen)
        var idx = 0
        val maxDataLen = shortBlockLen + if (numLongBlocks > 0) 1 else 0
        for (i in 0 until maxDataLen) {
            for (b in 0 until numBlocks) {
                if (i < dataBlocks[b].size) out[idx++] = dataBlocks[b][i]
            }
        }
        for (i in 0 until ecLen) {
            for (b in 0 until numBlocks) {
                out[idx++] = ecBlocks[b][i]
            }
        }
        return out
    }

    private fun rsGeneratorPoly(degree: Int): IntArray {
        var poly = intArrayOf(1)
        for (i in 0 until degree) {
            val next = IntArray(poly.size + 1)
            val factor = GF_EXP[i]
            for (j in poly.indices) {
                next[j] = next[j] xor poly[j]
                next[j + 1] = next[j + 1] xor gfMul(poly[j], factor)
            }
            poly = next
        }
        return poly
    }

    private fun rsComputeRemainder(data: ByteArray, gen: IntArray): ByteArray {
        val ecLen = gen.size - 1
        val rem = IntArray(ecLen)
        for (b in data) {
            val factor = (b.toInt() and 0xFF) xor rem[0]
            System.arraycopy(rem, 1, rem, 0, ecLen - 1)
            rem[ecLen - 1] = 0
            if (factor != 0) {
                for (j in 0 until ecLen) {
                    rem[j] = rem[j] xor gfMul(gen[j + 1], factor)
                }
            }
        }
        return ByteArray(ecLen) { rem[it].toByte() }
    }

    private fun gfMul(a: Int, b: Int): Int {
        if (a == 0 || b == 0) return 0
        return GF_EXP[GF_LOG[a] + GF_LOG[b]]
    }

    private fun buildBestMatrix(codewords: ByteArray, version: Int): QrMatrix {
        val size = 21 + 4 * (version - 1)
        val baseModules = BooleanArray(size * size)
        val isFunction = BooleanArray(size * size)

        drawFunctionPatterns(size, version, baseModules, isFunction)
        drawCodewords(size, codewords, baseModules, isFunction)

        var bestPenalty = Int.MAX_VALUE
        var bestModules = baseModules
        for (mask in 0 until 8) {
            val candidate = baseModules.copyOf()
            applyMask(size, candidate, isFunction, mask)
            drawFormatBits(size, candidate, mask)
            val penalty = computePenalty(size, candidate)
            if (penalty < bestPenalty) {
                bestPenalty = penalty
                bestModules = candidate
            }
        }
        return QrMatrix(size, bestModules)
    }

    private fun drawFunctionPatterns(
        size: Int,
        version: Int,
        modules: BooleanArray,
        isFunction: BooleanArray
    ) {
        fun setFunc(x: Int, y: Int, dark: Boolean) {
            if (x in 0 until size && y in 0 until size) {
                modules[y * size + x] = dark
                isFunction[y * size + x] = true
            }
        }

        // Timing patterns
        for (i in 0 until size) {
            setFunc(6, i, i % 2 == 0)
            setFunc(i, 6, i % 2 == 0)
        }

        // 3 Finder patterns + 1px white separator
        fun drawFinder(cx: Int, cy: Int) {
            for (dy in -4..4) {
                for (dx in -4..4) {
                    val dist = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
                    val dark = dist != 2 && dist != 4
                    setFunc(cx + dx, cy + dy, dark)
                }
            }
        }
        drawFinder(3, 3)
        drawFinder(size - 4, 3)
        drawFinder(3, size - 4)

        // Alignment patterns
        val align = ALIGNMENT_POSITIONS[version]
        for (i in align.indices) {
            for (j in align.indices) {
                // 避开三个 Finder pattern 角落
                if ((i == 0 && j == 0) ||
                    (i == 0 && j == align.lastIndex) ||
                    (i == align.lastIndex && j == 0)
                ) continue
                val cx = align[i]
                val cy = align[j]
                for (dy in -2..2) {
                    for (dx in -2..2) {
                        val dist = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
                        setFunc(cx + dx, cy + dy, dist != 1)
                    }
                }
            }
        }

        // Format info 占位(后续按 mask 覆写)
        for (i in 0..8) {
            if (i != 6) {
                setFunc(8, i, false)
                setFunc(i, 8, false)
            }
        }
        for (i in 0..7) {
            setFunc(size - 1 - i, 8, false)
            setFunc(8, size - 1 - i, false)
        }
        // Dark module
        setFunc(8, size - 8, true)

        // Version info (Version >= 7)
        if (version >= 7) {
            var rem = version
            for (i in 0 until 12) {
                rem = (rem shl 1) xor ((rem ushr 11) * 0x1F25)
            }
            val bits = (version shl 12) or rem
            for (i in 0 until 18) {
                val dark = ((bits ushr i) and 1) != 0
                val a = size - 11 + i % 3
                val b = i / 3
                setFunc(a, b, dark)
                setFunc(b, a, dark)
            }
        }
    }

    private fun drawCodewords(
        size: Int,
        codewords: ByteArray,
        modules: BooleanArray,
        isFunction: BooleanArray
    ) {
        var bitIndex = 0
        val totalBits = codewords.size * 8
        var right = size - 1
        while (right >= 1) {
            if (right == 6) right = 5
            for (vert in 0 until size) {
                for (j in 0..1) {
                    val x = right - j
                    val upward = ((right + 1) and 2) == 0
                    val y = if (upward) size - 1 - vert else vert
                    if (!isFunction[y * size + x] && bitIndex < totalBits) {
                        val b = codewords[bitIndex ushr 3].toInt() and 0xFF
                        modules[y * size + x] = ((b ushr (7 - (bitIndex and 7))) and 1) != 0
                        bitIndex++
                    }
                }
            }
            right -= 2
        }
    }

    private fun applyMask(
        size: Int,
        modules: BooleanArray,
        isFunction: BooleanArray,
        mask: Int
    ) {
        for (y in 0 until size) {
            for (x in 0 until size) {
                if (isFunction[y * size + x]) continue
                val invert = when (mask) {
                    0 -> (x + y) % 2 == 0
                    1 -> y % 2 == 0
                    2 -> x % 3 == 0
                    3 -> (x + y) % 3 == 0
                    4 -> (x / 3 + y / 2) % 2 == 0
                    5 -> (x * y) % 2 + (x * y) % 3 == 0
                    6 -> ((x * y) % 2 + (x * y) % 3) % 2 == 0
                    7 -> ((x + y) % 2 + (x * y) % 3) % 2 == 0
                    else -> false
                }
                if (invert) modules[y * size + x] = !modules[y * size + x]
            }
        }
    }

    private fun drawFormatBits(size: Int, modules: BooleanArray, mask: Int) {
        // EC Level M 对应 2-bit 编码为 00
        val data = (0b00 shl 3) or mask
        var rem = data
        for (i in 0 until 10) {
            rem = (rem shl 1) xor ((rem ushr 9) * 0x537)
        }
        val bits = ((data shl 10) or rem) xor 0x5412

        // 第一份:左上角围绕 Finder
        for (i in 0..5) modules[i * size + 8] = ((bits ushr i) and 1) != 0
        modules[7 * size + 8] = ((bits ushr 6) and 1) != 0
        modules[8 * size + 8] = ((bits ushr 7) and 1) != 0
        modules[8 * size + 7] = ((bits ushr 8) and 1) != 0
        for (i in 9..14) modules[8 * size + (14 - i)] = ((bits ushr i) and 1) != 0

        // 第二份:右上 + 左下
        for (i in 0..7) modules[8 * size + (size - 1 - i)] = ((bits ushr i) and 1) != 0
        for (i in 8..14) modules[(size - 15 + i) * size + 8] = ((bits ushr i) and 1) != 0
    }

    private fun computePenalty(size: Int, modules: BooleanArray): Int {
        var penalty = 0
        // 规则 1: 同色连续 >= 5
        for (y in 0 until size) {
            var runColor = modules[y * size]
            var runLen = 1
            for (x in 1 until size) {
                val c = modules[y * size + x]
                if (c == runColor) {
                    runLen++
                } else {
                    if (runLen >= 5) penalty += 3 + (runLen - 5)
                    runColor = c
                    runLen = 1
                }
            }
            if (runLen >= 5) penalty += 3 + (runLen - 5)
        }
        for (x in 0 until size) {
            var runColor = modules[x]
            var runLen = 1
            for (y in 1 until size) {
                val c = modules[y * size + x]
                if (c == runColor) {
                    runLen++
                } else {
                    if (runLen >= 5) penalty += 3 + (runLen - 5)
                    runColor = c
                    runLen = 1
                }
            }
            if (runLen >= 5) penalty += 3 + (runLen - 5)
        }
        // 规则 2: 2x2 同色块
        for (y in 0 until size - 1) {
            for (x in 0 until size - 1) {
                val c = modules[y * size + x]
                if (c == modules[y * size + x + 1] &&
                    c == modules[(y + 1) * size + x] &&
                    c == modules[(y + 1) * size + x + 1]
                ) {
                    penalty += 3
                }
            }
        }
        // 规则 3: 1:1:3:1:1 类定位图形
        fun countFinderLike(get: (Int) -> Boolean): Int {
            var hits = 0
            for (i in 0..size - 11) {
                val p1 = get(i) && !get(i + 1) && get(i + 2) && get(i + 3) && get(i + 4) &&
                    !get(i + 5) && get(i + 6) && !get(i + 7) && !get(i + 8) && !get(i + 9) && !get(i + 10)
                val p2 = !get(i) && !get(i + 1) && !get(i + 2) && !get(i + 3) && get(i + 4) &&
                    !get(i + 5) && get(i + 6) && get(i + 7) && get(i + 8) && !get(i + 9) && get(i + 10)
                if (p1 || p2) hits++
            }
            return hits * 40
        }
        for (y in 0 until size) penalty += countFinderLike { x -> modules[y * size + x] }
        for (x in 0 until size) penalty += countFinderLike { y -> modules[y * size + x] }

        // 规则 4: 深色比例偏离 50%
        var darkCount = 0
        for (m in modules) if (m) darkCount++
        val total = size * size
        val k = kotlin.math.abs(darkCount * 20 - total * 10) / total
        penalty += k * 10
        return penalty
    }

    private class BitBuffer {
        private val bytes = ArrayList<Byte>()
        var size: Int = 0
            private set

        fun append(value: Int, bitCount: Int) {
            for (i in bitCount - 1 downTo 0) {
                val bit = (value ushr i) and 1
                val byteIdx = size ushr 3
                if (byteIdx == bytes.size) bytes.add(0)
                if (bit == 1) {
                    val shift = 7 - (size and 7)
                    bytes[byteIdx] = (bytes[byteIdx].toInt() or (1 shl shift)).toByte()
                }
                size++
            }
        }

        fun toByteArray(): ByteArray = ByteArray(bytes.size) { bytes[it] }
    }
}
