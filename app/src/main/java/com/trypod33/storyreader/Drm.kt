package com.trypod33.storyreader

// Port of the edge-tts 7.3.1 DRM token (Sec-MS-GEC v2), verified byte-for-byte
// against the Python reference on fixed timestamps.
object Drm {
    const val TRUSTED_CLIENT_TOKEN = "6A5AA1D4EAFF4E9FB37E23D68491D6F4"
    private const val WIN_EPOCH = 11644473600L
    private const val M = 0xFFFFFFFFL

    private val SCHEDULE = longArrayOf(
        3945054110L, 358115615L, 2696978146L, 217723578L, 2787307148L, 3520959633L,
        3235718560L, 4192668342L, 4039316851L, 1884868174L, 1904797190L, 15051571L,
        3529027680L, 1920361828L
    )
    private val K = longArrayOf(
        1116352408L, 1899447441L, 3049323471L, 3921009573L, 961987163L, 1508970993L,
        2453635748L, 2870763221L, 3624381080L, 310598401L, 607225278L, 1426881987L,
        1925078388L, 2162078206L, 2614888103L, 3248222580L, 3835390401L, 4022224774L,
        264347078L, 604807628L, 770255983L, 1249150122L, 1555081692L, 1996064986L,
        2554220882L, 2821834349L, 2952996808L, 3210313671L, 3336571891L, 3584528711L,
        113926993L, 338241895L, 666307205L, 773529912L, 1294757372L, 1396182291L,
        1695183700L, 1986661051L, 2177026350L, 2456956037L, 2730485921L, 2820302411L,
        3259730800L, 3345764771L, 3516065817L, 3600352804L, 4094571909L, 275423344L,
        430227734L, 506948616L, 659060556L, 883997877L, 958139571L, 1322822218L,
        1537002063L, 1747873779L, 1955562222L, 2024104815L, 2227730452L, 2361852424L,
        2428436474L, 2756734187L, 3204031479L, 3329325298L
    )
    private const val K_ADJ = 0xC9DC06A7L
    private val SIGMA0_ADJ = 0x059C0B80L
    private val SIGMA1_ADJ = 0x000B92C0L
    private val H0 = longArrayOf(
        1779033703L, 3144134277L, 1013904242L, 2773480762L,
        1359893119L, 2600822924L, 528734635L, 1541459225L
    )
    private val STATE0 = longArrayOf(
        4255104674L, 2435071207L, 3192492180L, 3442351626L,
        1811967817L, 79508907L, 4272990180L, 66059218L
    )
    private val COEFFS = arrayOf(
        0xE82E91B1L to 0xB32700D0L, 0x44DE24C6L to 0x88DFF51DL, 0x3BEB65BCL to 0x29514038L,
        0xC89C5933L to 0xB328CBDFL, 0x8D1EC211L to 0xD405B4D5L, 0x314EF5D5L to 0x26E55F3CL,
        0xE92491B1L to 0x607801C6L, 0xF0A5B9D5L to 0x82B2C1FBL, 0x06064CF3L to 0xFA51A3DAL,
        0xDA79FA60L to 0x207CC464L, 0xBED20560L to 0x3C3C74F3L, 0x89F9C9F8L to 0xD2D14B61L,
        0x35FA38C6L to 0xBB04A2C1L, 0xCB49E3C6L to 0xC5626167L
    )
    private const val CS64_FACTOR = 0x82893933L
    private const val CS64_ADJ0 = 0xF2F90B1AL
    private const val CS64_ADJ1 = 0x0B1A0000L

    private fun rol16(v: Long): Long {
        val x = v and M
        return ((x shl 16) or (x ushr 16)) and M
    }

    private fun sigma0(v: Long): Long {
        val x = v and M
        return (((x ushr 7) xor (x shl 25) xor (x ushr 18) xor (x shl 14) xor (x ushr 3)) and M)
    }

    private fun sigma1(v: Long): Long {
        val x = v and M
        return (((x ushr 17) xor (x shl 15) xor (x ushr 19) xor (x shl 13) xor (x ushr 10)) and M)
    }

    private fun expand(w: LongArray, first: Int) {
        for (i in first until 64) {
            val x = w[i - 2]
            val y = w[i - 15]
            val s1 = (((x ushr 17) xor (x shl 15) xor (x ushr 19) xor (x shl 13) xor (x ushr 10)) and M)
            val s0 = (((y ushr 7) xor (y shl 25) xor (y ushr 18) xor (y shl 14) xor (y ushr 3)) and M)
            w[i] = (s1 + w[i - 7] + s0 + w[i - 16]) and M
        }
    }

    private fun rounds(state: LongArray, w: LongArray, firstRound: Int): LongArray {
        var a = state[0]; var b = state[1]; var c = state[2]; var d = state[3]
        var e = state[4]; var f = state[5]; var g = state[6]; var h = state[7]
        val consts = if (firstRound == 14) {
            val block = K.copyOf()
            block[14] = K_ADJ
            block
        } else K
        for (i in firstRound until 64) {
            val s1 = (((e ushr 6) or (e shl 26)) xor ((e ushr 11) or (e shl 21)) xor ((e ushr 25) or (e shl 7))) and M
            val t1 = (h + s1 + (g xor (e and (f xor g))) + consts[i] + w[i]) and M
            val s0 = (((a ushr 2) or (a shl 30)) xor ((a ushr 13) or (a shl 19)) xor ((a ushr 22) or (a shl 10))) and M
            val t2 = (s0 + ((a and b) or (c and (a or b)))) and M
            val na = (t1 + t2) and M
            h = g; g = f; f = e; e = (d + t1) and M
            d = c; c = b; b = a; a = na
        }
        return longArrayOf(a, b, c, d, e, f, g, h)
    }

    private fun sha256Init(data7: ByteArray): LongArray {
        val words = LongArray(64)
        words[14] = ((data7[0].toLong() and 0xFF) shl 16) or ((data7[1].toLong() and 0xFF) shl 8) or (data7[2].toLong() and 0xFF)
        words[15] = ((data7[3].toLong() and 0xFF) shl 24) or ((data7[4].toLong() and 0xFF) shl 16) or
            ((data7[5].toLong() and 0xFF) shl 8) or (data7[6].toLong() and 0xFF)
        for (index in 16 until 30) {
            var value = SCHEDULE[index - 16]
            if (index - 2 >= 14) {
                value += if (index == 16) (sigma1(words[index - 2]) xor SIGMA1_ADJ) else sigma1(words[index - 2])
            }
            if (index - 7 >= 14) value += words[index - 7]
            if (index - 15 >= 14) {
                value += if (index == 29) (sigma0(words[index - 15]) xor SIGMA0_ADJ) else sigma0(words[index - 15])
            }
            words[index] = value and M
        }
        words[30] = (sigma1(words[28]) + words[23] + sigma0(words[15]) + words[14] + K_ADJ - K[14]) and M
        expand(words, 31)
        val working = rounds(STATE0, words, 14)
        val out = LongArray(8)
        for (i in 0 until 8) out[i] = (H0[i] + working[i]) and M
        return out
    }

    fun sha256Digest(data: ByteArray): ByteArray {
        val length = 57 + data.size
        val pad0 = ((55 - length) % 64 + 64) % 64
        val padded = ByteArray(data.size - 7 + 1 + pad0 + 8)
        data.copyInto(padded, 0, 7, data.size)
        padded[data.size - 7] = 0x80.toByte()
        val bl = length.toLong() * 8
        for (i in 0 until 8) padded[padded.size - 8 + i] = ((bl ushr (8 * (7 - i))) and 0xFF).toByte()
        var st = sha256Init(data.copyOfRange(0, 7))
        var off = 0
        while (off < padded.size) {
            val w = LongArray(64)
            for (j in 0 until 16) {
                var v = 0L
                for (k in 0 until 4) v = (v shl 8) or (padded[off + j * 4 + k].toLong() and 0xFF)
                w[j] = v
            }
            expand(w, 16)
            val wk = rounds(st, w, 0)
            for (j in 0 until 8) st[j] = (st[j] + wk[j]) and M
            off += 64
        }
        val out = ByteArray(32)
        for (j in 0 until 8) for (k in 0 until 4) {
            out[j * 4 + k] = ((st[j] ushr (8 * (3 - k))) and 0xFF).toByte()
        }
        return out
    }

    private fun wordsLe4Even(data: ByteArray): LongArray {
        val paddedLen = data.size + ((4 - data.size % 4) % 4)
        val padded = ByteArray(paddedLen)
        data.copyInto(padded, 0, 0, data.size)
        val n = paddedLen / 4
        val words = LongArray(n + (n % 2))
        for (i in 0 until n) {
            var v = 0L
            for (k in 0 until 4) v = v or ((padded[i * 4 + k].toLong() and 0xFF) shl (8 * k))
            words[i] = v
        }
        return words
    }

    private fun cs64Digest(data: ByteArray, digest: ByteArray): Pair<Long, Long> {
        var keyA = ((digest[0].toLong() and 0xFF)) or ((digest[1].toLong() and 0xFF) shl 8) or
            ((digest[2].toLong() and 0xFF) shl 16) or ((digest[3].toLong() and 0xFF) shl 24)
        var keyB = ((digest[4].toLong() and 0xFF)) or ((digest[5].toLong() and 0xFF) shl 8) or
            ((digest[6].toLong() and 0xFF) shl 16) or ((digest[7].toLong() and 0xFF) shl 24)
        keyA = (keyA or 1L) and M
        keyB = (keyB or 1L) and M
        val fa = (keyA * CS64_FACTOR) and M
        val fb = (keyB * CS64_FACTOR) and M
        val termList = ArrayList<Long>(COEFFS.size + 64)
        val offList = ArrayList<Long>(COEFFS.size + 64)
        for ((i, p) in COEFFS.withIndex()) {
            termList.add((p.first * (if (i % 2 == 0) fa else fb)) and M)
            offList.add(p.second)
        }
        for ((i, wd) in wordsLe4Even(byteArrayOf(0) + data).withIndex()) {
            var term = wd * (if (i % 2 == 0) keyA else keyB)
            var off = rol16(wd) * (if (i % 2 == 0) 0xEF0569FBL else 0xC31713DBL)
            if (i == 0) {
                term += CS64_ADJ0 * fa
                off += CS64_ADJ1
            }
            termList.add(term and M)
            offList.add(off and M)
        }
        var swapAcc = 0L
        var swapLast = 0L
        var state = 0L
        var acc = 0L
        var i = 0
        while (i < termList.size) {
            val x = termList[i]
            val y = termList[i + 1]
            var tt = rol16((offList[i] + x) and M)
            var q = (tt * 0x76F50F34L) and M
            swapAcc += (rol16(q) * 0xC3EFEA97L + q) and M
            tt = rol16((offList[i + 1] + y) and M)
            q = (tt * 0x1881CE3CL) and M
            swapLast = (rol16(q) * 0x35BD1EC9L + q) and M
            swapAcc = (swapAcc + swapLast) and M
            state = (state * keyA + x) and M
            state = (rol16(state) * 0xCF98B111L) and M
            state = (rol16(state) * 0x87085B9FL) and M
            state = (rol16(state) * 0x12CEB96DL) and M
            state = (rol16(state) * 0x257E1D83L) and M
            acc = (acc + state) and M
            tt = (state * keyB + y) and M
            tt = (rol16(tt) * 0xA27416F5L) and M
            tt = (rol16(tt) * 0xD38396FFL) and M
            state = (rol16((rol16(tt) * 0x7C932B89L) and M) * 0xBFA49F69L) and M
            acc = (acc + state) and M
            i += 2
        }
        val r1 = (swapLast xor state) and M
        val r2 = (swapAcc xor acc) and M
        return Pair(r1, r2)
    }

    fun tokenV2(unixSeconds: Long): String {
        var t = unixSeconds + WIN_EPOCH
        t -= t % 300
        val data = (t.toString() + "0000000" + TRUSTED_CLIENT_TOKEN).toByteArray(Charsets.US_ASCII)
        val digest = sha256Digest(data)
        val pair = cs64Digest(data, digest)
        return u32HexLE(pair.first) + u32HexLE(pair.second) + "-" + hexBE(digest)
    }

    fun secMsGecV2(): String = tokenV2(System.currentTimeMillis() / 1000)

    private fun u32HexLE(v: Long): String {
        val sb = StringBuilder(8)
        for (k in 0 until 4) sb.append(String.format("%02X", (v ushr (8 * k)) and 0xFF))
        return sb.toString()
    }

    private fun hexBE(b: ByteArray): String {
        val sb = StringBuilder(b.size * 2)
        for (x in b) sb.append(String.format("%02X", x))
        return sb.toString()
    }
}
