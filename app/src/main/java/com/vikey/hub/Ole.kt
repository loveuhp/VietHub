package com.vikey.hub

/** Đọc tệp Office cũ (.doc / .xls / .ppt) — chuẩn OLE2 "Compound File": gồm nhiều luồng dữ liệu đặt tên trong một tệp. */
class Ole(private val d: ByteArray) {
    class Entry(val name: String, val type: Int, val start: Int, val size: Long)

    private fun u16(o: Int) = (d[o].toInt() and 0xFF) or ((d[o + 1].toInt() and 0xFF) shl 8)
    private fun i32(o: Int) = u16(o) or (u16(o + 2) shl 16)

    private val ss: Int
    private val mss: Int
    private val cutoff: Int
    private val fat: IntArray
    private var miniFat = IntArray(0)
    private var mini = ByteArray(0)
    val entries = ArrayList<Entry>()

    init {
        require(d.size > 512 && i32(0) == 0xE011CFD0.toInt() && i32(4) == 0xE11AB1A1.toInt()) { "không phải tệp Office cũ" }
        ss = 1 shl u16(0x1E); mss = 1 shl u16(0x20)
        require(ss in 512..4096 && mss in 32..512) { "tệp hỏng" }
        val dirStart = i32(0x30); cutoff = i32(0x38)
        val mfStart = i32(0x3C); var dif = i32(0x44); val nDif = i32(0x48)
        val fatSecs = ArrayList<Int>()
        for (i in 0 until 109) { val s = i32(0x4C + i * 4); if (s >= 0) fatSecs.add(s) }
        var guard = 0
        while (dif >= 0 && guard++ <= nDif + 1) {
            val off = (dif + 1) * ss
            for (i in 0 until ss / 4 - 1) { val s = i32(off + i * 4); if (s >= 0) fatSecs.add(s) }
            dif = i32(off + ss - 4)
        }
        val per = ss / 4
        fat = IntArray(fatSecs.size * per)
        for ((k, s) in fatSecs.withIndex()) {
            val off = (s + 1) * ss
            if (off + ss > d.size) continue
            for (j in 0 until per) fat[k * per + j] = i32(off + j * 4)
        }
        val dir = chain(dirStart)
        var o = 0
        while (o + 128 <= dir.size) {
            val nl = ((dir[o + 0x40].toInt() and 0xFF) or ((dir[o + 0x41].toInt() and 0xFF) shl 8)).coerceIn(0, 64)
            val name = String(dir, o, maxOf(0, nl - 2), Charsets.UTF_16LE)
            val type = dir[o + 0x42].toInt()
            fun di(x: Int) = (dir[x].toInt() and 0xFF) or ((dir[x + 1].toInt() and 0xFF) shl 8) or ((dir[x + 2].toInt() and 0xFF) shl 16) or ((dir[x + 3].toInt() and 0xFF) shl 24)
            entries.add(Entry(name, type, di(o + 0x74), di(o + 0x78).toLong() and 0xFFFFFFFFL))
            o += 128
        }
        val root = entries.firstOrNull { it.type == 5 }
        if (root != null) mini = chain(root.start).let { if (it.size > root.size) it.copyOf(root.size.toInt()) else it }
        if (mfStart >= 0) {
            val mf = chain(mfStart)
            miniFat = IntArray(mf.size / 4) { (mf[it * 4].toInt() and 0xFF) or ((mf[it * 4 + 1].toInt() and 0xFF) shl 8) or ((mf[it * 4 + 2].toInt() and 0xFF) shl 16) or ((mf[it * 4 + 3].toInt() and 0xFF) shl 24) }
        }
    }

    private fun chain(start: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        var s = start; var n = 0
        while (s >= 0 && s < fat.size && n++ <= fat.size) {
            val o = (s + 1) * ss
            if (o >= d.size) break
            out.write(d, o, minOf(ss, d.size - o))
            s = fat[s]
        }
        return out.toByteArray()
    }

    fun has(name: String) = entries.any { it.type == 2 && it.name == name }

    fun stream(name: String): ByteArray? {
        val e = entries.firstOrNull { it.type == 2 && it.name == name } ?: return null
        if (e.size < cutoff) {
            val out = java.io.ByteArrayOutputStream()
            var s = e.start; var n = 0
            while (s >= 0 && s < miniFat.size && n++ <= miniFat.size && out.size() < e.size) {
                val o = s * mss
                if (o >= mini.size) break
                out.write(mini, o, minOf(mss, mini.size - o))
                s = miniFat[s]
            }
            val b = out.toByteArray()
            return if (b.size > e.size) b.copyOf(e.size.toInt()) else b
        }
        val b = chain(e.start)
        return if (b.size > e.size) b.copyOf(e.size.toInt()) else b
    }
}
