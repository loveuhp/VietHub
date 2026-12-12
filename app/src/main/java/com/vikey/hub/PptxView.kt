package com.vikey.hub

import android.util.Base64
import org.xmlpull.v1.XmlPullParser
import java.util.zip.ZipFile

/**
 * Xem nhanh PowerPoint (.pptx) dựng lại bố cục từng slide: khung chữ đặt đúng vị trí / cỡ, chữ đậm nghiêng màu, hình ảnh,
 * bảng, màu nền và viền. Có biểu đồ cột / đường / tròn và SmartArt; không có hiệu ứng hay phông chữ riêng của tệp.
 */
object PptxView {
    private class N(val name: String, val a: Map<String, String>) {
        val k = ArrayList<N>(); val text = StringBuilder()
        fun c(n: String) = k.firstOrNull { it.name == n }
        fun all(n: String) = k.filter { it.name == n }
        fun d(vararg path: String): N? { var x: N? = this; for (s in path) x = x?.c(s); return x }
    }
    private class Rel(val type: String, val target: String)
    private class Tf(val tx: Double, val ty: Double, val sx: Double, val sy: Double)

    private fun dom(z: ZipFile, path: String): N? {
        val p = OfficeHtml.parser(z, path) ?: return null
        val root = N("#root", emptyMap()); val st = ArrayList<N>(); st.add(root)
        while (p.next() != XmlPullParser.END_DOCUMENT) when (p.eventType) {
            XmlPullParser.START_TAG -> {
                val at = HashMap<String, String>()
                for (i in 0 until p.attributeCount) { val full = p.getAttributeName(i); val v = p.getAttributeValue(i); at[full] = v; at.putIfAbsent(full.substringAfterLast(':'), v) }
                val n = N(OfficeHtml.ln(p), at); st.last().k.add(n); st.add(n)
            }
            XmlPullParser.END_TAG -> if (st.size > 1) st.removeAt(st.size - 1)
            XmlPullParser.TEXT -> st.last().text.append(p.text)
        }
        return root.k.firstOrNull()
    }

    private fun rels(z: ZipFile, part: String): Map<String, Rel> {
        val dir = part.substringBeforeLast('/'); val name = part.substringAfterLast('/')
        val m = HashMap<String, Rel>()
        val p = OfficeHtml.parser(z, "$dir/_rels/$name.rels") ?: return m
        while (p.next() != XmlPullParser.END_DOCUMENT) if (p.eventType == XmlPullParser.START_TAG && OfficeHtml.ln(p) == "Relationship") {
            val id = OfficeHtml.at(p, "Id") ?: continue
            if (OfficeHtml.at(p, "TargetMode") == "External") continue
            m[id] = Rel(OfficeHtml.at(p, "Type").orEmpty(), OfficeHtml.resolve(dir, OfficeHtml.at(p, "Target") ?: continue))
        }
        return m
    }

    private fun rid(n: N?) = n?.a?.get("r:embed") ?: n?.a?.get("embed")

    fun render(z: ZipFile): String {
        val pres = dom(z, "ppt/presentation.xml") ?: throw IllegalStateException("thiếu presentation.xml")
        val cx = pres.d("sldSz")?.a?.get("cx")?.toDoubleOrNull() ?: 12192000.0
        val cy = pres.d("sldSz")?.a?.get("cy")?.toDoubleOrNull() ?: 6858000.0
        val k = 960.0 / cx                       // 1 EMU -> px (slide rộng 960px)
        val pt = k * 12700                       // 1 pt -> px
        val prel = rels(z, "ppt/presentation.xml")
        var slides = pres.d("sldIdLst")?.all("sldId")?.mapNotNull { prel[it.a["r:id"] ?: ""]?.target }.orEmpty()
        if (slides.isEmpty()) slides = z.entries().asSequence().map { it.name }.filter { Regex("ppt/slides/slide\\d+\\.xml").matches(it) }.sortedBy { it.filter { c -> c.isDigit() }.toInt() }.toList()

        // màu theme
        val theme = HashMap<String, String>()
        dom(z, "ppt/theme/theme1.xml")?.d("themeElements", "clrScheme")?.k?.forEach { e ->
            val c = e.k.firstOrNull() ?: return@forEach
            (c.a["lastClr"] ?: c.a["val"])?.let { theme[e.name] = it }
        }
        fun scheme(n: String) = when (n) { "tx1" -> "dk1"; "bg1" -> "lt1"; "tx2" -> "dk2"; "bg2" -> "lt2"; else -> n }
        fun clr(c: N?): String? {
            if (c == null) return null
            var hex: String? = when (c.name) {
                "srgbClr" -> c.a["val"]?.let { "#$it" }
                "schemeClr" -> theme[scheme(c.a["val"].orEmpty())]?.let { "#$it" } ?: if (c.a["val"] == "bg1") "#FFFFFF" else "#000000"
                "sysClr" -> c.a["lastClr"]?.let { "#$it" } ?: "#000000"
                "prstClr" -> if (c.a["val"] == "white") "#FFFFFF" else "#000000"
                else -> null
            }
            if (hex == null || hex.length != 7) return null
            val mod = c.c("lumMod")?.a?.get("val")?.toDoubleOrNull()?.div(100000.0); val off = c.c("lumOff")?.a?.get("val")?.toDoubleOrNull()?.div(100000.0)
            if (off != null && off > 0) hex = XlsxView.tintHex(hex, off) else if (mod != null && mod != 1.0) hex = XlsxView.tintHex(hex, mod - 1)
            return hex
        }
        fun fillOf(sp: N?): String? {
            sp ?: return null
            sp.c("solidFill")?.let { return clr(it.k.firstOrNull()) }
            sp.c("gradFill")?.d("gsLst")?.k?.firstOrNull()?.let { return clr(it.k.firstOrNull()) }
            return null
        }

        // kiểu chữ mặc định của bản cái
        class PhStyle(val sz: Double?, val algn: String?, val anchor: String?)
        fun lvl1(n: N?): N? = n?.d("lstStyle", "lvl1pPr") ?: n?.c("lvl1pPr")
        fun styleSz(st: N?) = lvl1(st)?.d("defRPr")?.a?.get("sz")?.toDoubleOrNull()?.div(100)

        val out = StringBuilder()
        val css = "<style>.sl{position:relative;width:960px;overflow:hidden;background:#fff;border:1px solid #c8c8cc;margin:0 0 14px;font-family:Calibri,'Segoe UI',Roboto,Arial,sans-serif;color:#000}.sl .b{position:absolute;box-sizing:border-box;overflow:hidden;line-height:1.2}.sl table{border-collapse:collapse;table-layout:fixed}.sl td{border:1px solid #9a9aa0;padding:2px 5px;vertical-align:top;overflow:hidden}.sn{font-size:12px;color:#888;margin:0 0 4px}</style>"
        for ((si, path) in slides.withIndex()) {
            if (si >= 100) { out.append("<p class=\"note\">… chỉ hiện 100 slide đầu.</p>"); break }
            val root = dom(z, path) ?: continue
            val srel = rels(z, path)
            val layoutPath = srel.values.firstOrNull { it.type.endsWith("/slideLayout") }?.target
            val layout = layoutPath?.let { dom(z, it) }
            val lrel = layoutPath?.let { rels(z, it) }.orEmpty()
            val masterPath = lrel.values.firstOrNull { it.type.endsWith("/slideMaster") }?.target
            val master = masterPath?.let { dom(z, it) }
            val mrel = masterPath?.let { rels(z, it) }.orEmpty()
            val titleSt = master?.d("txStyles", "titleStyle"); val bodySt = master?.d("txStyles", "bodyStyle")

            fun spTree(r: N?) = r?.d("cSld", "spTree")
            fun flat(n: N?): List<N> = n?.k?.flatMap { if (it.name == "AlternateContent") flat(it.c("Choice")) else listOf(it) }.orEmpty()
            fun findPh(tree: N?, ph: N): N? {
                for (s in flat(tree)) {
                    val p2 = s.d("nvSpPr", "nvPr", "ph") ?: continue
                    val sameIdx = ph.a["idx"] != null && ph.a["idx"] == p2.a["idx"]
                    val sameType = ph.a["type"] != null && ph.a["type"] == p2.a["type"]
                    if (sameIdx || (ph.a["idx"] == null && sameType) || (sameType && p2.a["idx"] == null)) return s
                }
                return null
            }
            fun bgCss(r: N?, rl: Map<String, Rel>): String? {
                val bp = r?.d("cSld", "bg", "bgPr") ?: return null
                fillOf(bp)?.let { return "background:$it;" }
                val id = rid(bp.c("blipFill")?.c("blip"))
                val t = rl[id ?: ""]?.target?.let { z.getEntry(it) }
                if (t != null && t.size < 6_000_000) return "background:url(data:image/" + t.name.substringAfterLast('.').lowercase().replace("jpg", "jpeg") + ";base64," + Base64.encodeToString(z.getInputStream(t).readBytes(), Base64.NO_WRAP) + ") center/100% 100%;"
                return null
            }
            val bg = bgCss(root, srel) ?: bgCss(layout, lrel) ?: bgCss(master, mrel) ?: "background:#fff;"

            fun runHtml(r: N, defSz: Double, defColor: String?, scale: Double, lst: N?): String {
                val rp = r.c("rPr")
                val szv = rp?.a?.get("sz")?.toDoubleOrNull()?.div(100) ?: lst?.d("defRPr")?.a?.get("sz")?.toDoubleOrNull()?.div(100) ?: defSz
                val sb = StringBuilder("font-size:").append("%.1f".format(java.util.Locale.US, szv * scale * pt)).append("px;")
                if (rp?.a?.get("b") == "1" || (rp == null && lst?.d("defRPr")?.a?.get("b") == "1")) sb.append("font-weight:700;")
                if (rp?.a?.get("i") == "1") sb.append("font-style:italic;")
                if (rp?.a?.get("u")?.let { it != "none" } == true) sb.append("text-decoration:underline;")
                (fillOf(rp) ?: fillOf(lst?.c("defRPr")) ?: defColor)?.let { sb.append("color:").append(it).append(";") }
                val t = r.d("t")?.text?.toString().orEmpty()
                return "<span style=\"$sb\">" + OfficeHtml.esc(t) + "</span>"
            }
            fun paras(tx: N?, defSz: Double, defColor: String?, scale: Double, algnDef: String?, bulletDefault: Boolean): String {
                val sb = StringBuilder()
                for (p in tx?.all("p").orEmpty()) {
                    val pp = p.c("pPr"); val lvl = (pp?.a?.get("lvl")?.toIntOrNull() ?: 0) + 1
                    val lst = tx?.d("lstStyle", "lvl${lvl}pPr")
                    val algn = pp?.a?.get("algn") ?: lst?.a?.get("algn") ?: algnDef ?: "l"
                    val st = StringBuilder("text-align:").append(when (algn) { "ctr" -> "center"; "r" -> "right"; "just" -> "justify"; else -> "left" }).append(";")
                    val marL = pp?.a?.get("marL")?.toDoubleOrNull() ?: lst?.a?.get("marL")?.toDoubleOrNull() ?: 0.0
                    if (marL > 0) st.append("padding-left:").append((marL * k).toInt()).append("px;")
                    pp?.d("lnSpc", "spcPct")?.a?.get("val")?.toDoubleOrNull()?.let { st.append("line-height:").append((it / 100000.0 * 1.2).toString().take(5)).append(";") }
                    pp?.d("spcBef", "spcPts")?.a?.get("val")?.toDoubleOrNull()?.let { st.append("margin-top:").append((it / 100 * scale * pt).toInt()).append("px;") }
                    val bu = pp?.c("buChar")?.a?.get("char")
                    var inner = ""
                    if (bu != null) inner += "<span>" + OfficeHtml.esc(bu) + "&nbsp;</span>" else if (pp?.c("buAutoNum") != null) inner += "<span>•&nbsp;</span>"
                    var any = false
                    for (e in p.k) when (e.name) {
                        "r" -> { inner += runHtml(e, defSz, defColor, scale, lst); any = true }
                        "fld" -> { inner += runHtml(e, defSz, defColor, scale, lst); any = true }
                        "br" -> inner += "<br>"
                    }
                    if (!any && bu == null) {
                        val esz = p.d("endParaRPr")?.a?.get("sz")?.toDoubleOrNull()?.div(100) ?: defSz
                        inner = "<span style=\"font-size:" + (esz * scale * pt).toInt() + "px\">&nbsp;</span>"
                    }
                    sb.append("<div style=\"").append(st).append("\">").append(inner).append("</div>")
                }
                return sb.toString()
            }
            fun boxStyle(x: Double, y: Double, w: Double, h: Double, tf: Tf, rot: String?): String {
                val l = (tf.tx + x * tf.sx) * k; val t = (tf.ty + y * tf.sy) * k
                val sb = StringBuilder("left:%.1fpx;top:%.1fpx;width:%.1fpx;height:%.1fpx;".format(java.util.Locale.US, l, t, w * tf.sx * k, h * tf.sy * k))
                rot?.toDoubleOrNull()?.let { if (it != 0.0) sb.append("transform:rotate(").append(it / 60000).append("deg);") }
                return sb.toString()
            }
            fun xfrmOf(x: N?): N? = x?.c("xfrm") ?: x?.c("xfrm")
            fun deep(n: N?, name: String): N? {
                if (n == null || n.name == name) return n
                for (c in n.k) deep(c, name)?.let { return it }
                return null
            }
            /** Biểu đồ cột / thanh / đường / tròn dựng bằng SVG từ số liệu lưu sẵn trong tệp. Loại khác trả về null. */
            fun chartSvg(c: N, w: Double, h: Double): String? {
                val chart = c.c("chart") ?: return null
                val groups = chart.c("plotArea")?.k?.filter { it.name in setOf("barChart", "bar3DChart", "lineChart", "line3DChart", "areaChart", "pieChart", "pie3DChart", "doughnutChart") }.orEmpty()
                if (groups.isEmpty()) return null
                fun pts(n: N?): Map<Int, String> {
                    val cache = deep(n, "strCache") ?: deep(n, "numCache") ?: deep(n, "strLit") ?: deep(n, "numLit") ?: deep(n, "lvl")
                    return cache?.all("pt").orEmpty().associate { (it.a["idx"]?.toIntOrNull() ?: 0) to (it.c("v")?.text?.toString() ?: "") }
                }
                class Ser(val kind: String, val hor: Boolean, val stacked: Boolean, val name: String, val cat: Map<Int, String>, val v: Map<Int, String>, val color: String)
                val pal = (1..6).map { "#" + (theme["accent$it"] ?: "4472C4") }
                val sers = ArrayList<Ser>()
                for (g in groups) for (se in g.all("ser")) sers.add(Ser(g.name, g.c("barDir")?.a?.get("val") == "bar", g.c("grouping")?.a?.get("val")?.contains("tacked") == true,
                    pts(se.c("tx"))[0] ?: "", pts(se.c("cat")), pts(se.c("val")), fillOf(se.c("spPr")) ?: fillOf(se.d("spPr", "ln")) ?: pal[sers.size % 6]))
                val count = sers.maxOfOrNull { (it.v.keys.maxOrNull() ?: -1) + 1 } ?: 0
                if (count <= 0 || count > 200) return null
                fun num(se: Ser, i: Int) = se.v[i]?.toDoubleOrNull() ?: 0.0
                fun show(d: Double) = if (d == Math.rint(d)) d.toLong().toString() else "%.2f".format(java.util.Locale.US, d)
                val g = StringBuilder()
                fun tx(x: Double, y: Double, t: String, anchor: String = "middle") { g.append("<text x=\"$x\" y=\"$y\" font-size=\"11\" fill=\"#333\" text-anchor=\"$anchor\">" + OfficeHtml.esc(t) + "</text>") }
                fun rect(x: Double, y: Double, rw: Double, rh: Double, color: String) { g.append("<rect x=\"$x\" y=\"$y\" width=\"$rw\" height=\"$rh\" fill=\"$color\"/>") }
                tx(w / 2, 13.0, chart.c("title")?.let { title -> val t = StringBuilder(); fun walk(n: N) { if (n.name == "t") t.append(n.text); n.k.forEach { walk(it) } }; walk(title); t.toString() } ?: "")
                val first = sers.firstOrNull() ?: return null
                val legend: List<Pair<String, String>>
                if (first.kind.startsWith("pie") || first.kind == "doughnutChart") {
                    val sum = (0 until count).sumOf { num(first, it) }.takeIf { it > 0 } ?: return null
                    val cx0 = w / 2; val cy0 = h / 2; val r = minOf(w, h) * 0.34
                    var a = -Math.PI / 2
                    for (i in 0 until count) {
                        val e = a + minOf(num(first, i) / sum, 0.9999) * 2 * Math.PI
                        g.append("<path fill=\"" + pal[i % 6] + "\" d=\"M$cx0 $cy0 L${cx0 + r * Math.cos(a)} ${cy0 + r * Math.sin(a)} A$r $r 0 ${if (e - a > Math.PI) 1 else 0} 1 ${cx0 + r * Math.cos(e)} ${cy0 + r * Math.sin(e)} Z\"/>")
                        tx(cx0 + r * 1.2 * Math.cos((a + e) / 2), cy0 + r * 1.2 * Math.sin((a + e) / 2), show(num(first, i)))
                        a = e
                    }
                    legend = (0 until count).map { (first.cat[it] ?: "") to pal[it % 6] }
                } else {
                    val bars = sers.filter { it.kind.startsWith("bar") }
                    val stacked = bars.firstOrNull()?.stacked == true
                    val totals = if (stacked) (0 until count).map { i -> bars.sumOf { maxOf(0.0, num(it, i)) } } else emptyList()
                    val all = sers.flatMap { se -> (0 until count).map { num(se, it) } } + totals
                    val max = maxOf(all.maxOrNull() ?: 0.0, 0.0); val min = minOf(all.minOrNull() ?: 0.0, 0.0)
                    val range = (max - min).takeIf { it > 0 } ?: 1.0
                    val hor = first.hor; val left = if (hor) 90.0 else 10.0; val top = 28.0
                    val pw = w - left - 30; val ph = h - top - 40
                    val slot = (if (hor) ph else pw) / count
                    val bw = slot * 0.7 / (if (stacked) 1 else maxOf(1, bars.size))
                    val base = DoubleArray(count)
                    for (se in sers) {
                        val bi = bars.indexOf(se); val line = StringBuilder()
                        for (i in 0 until count) {
                            val v = num(se, i)
                            if (bi >= 0) {
                                val from = if (stacked) base[i] else 0.0
                                val lo = (minOf(from, from + v) - min) / range; val len = Math.abs(v) / range
                                val off = i * slot + slot * 0.15 + (if (stacked) 0.0 else bi * bw)
                                if (hor) rect(left + lo * pw, top + off, len * pw, bw, se.color) else rect(left + off, top + ph * (1 - lo - len), bw, len * ph, se.color)
                                if (v != 0.0) {
                                    if (hor) tx(left + (lo + len) * pw + 3, top + off + bw / 2 + 4, show(v), "start")
                                    else tx(left + off + bw / 2, top + ph * (1 - lo - len) - 3, show(v))
                                }
                                if (stacked) base[i] += v
                            } else {
                                val x = left + (i + 0.5) * pw / count; val y = top + ph * (1 - (v - min) / range)
                                line.append("$x,$y "); tx(x, y - 5, show(v))
                            }
                        }
                        if (line.isNotEmpty()) g.append("<polyline fill=\"none\" stroke=\"" + se.color + "\" stroke-width=\"2\" points=\"$line\"/>")
                    }
                    for (i in 0 until count) {
                        val label = first.cat[i] ?: ""
                        if (hor) tx(left - 4, top + (i + 0.5) * slot + 4, label, "end") else tx(left + (i + 0.5) * slot, top + ph + 14, label)
                    }
                    legend = sers.map { it.name to it.color }
                }
                var lx = 8.0
                for ((name, color) in legend) { rect(lx, h - 13, 9.0, 9.0, color); tx(lx + 13, h - 5, name, "start"); lx += 28 + name.length * 6 }
                return "<svg width=\"100%\" height=\"100%\" viewBox=\"0 0 $w $h\">$g</svg>"
            }
            var cur: Map<String, Rel> = srel   // bảng liên kết của phần đang vẽ: bản cái, bố cục hoặc slide
            fun draw(nodes: List<N>, tf: Tf, sb: StringBuilder) {
                for (n in nodes) when (n.name) {
                    "grpSp" -> {
                        val gx = n.d("grpSpPr", "xfrm")
                        var ntf = tf
                        if (gx != null) {
                            val ox = gx.d("off")?.a?.get("x")?.toDoubleOrNull() ?: 0.0; val oy = gx.d("off")?.a?.get("y")?.toDoubleOrNull() ?: 0.0
                            val ex = gx.d("ext")?.a?.get("cx")?.toDoubleOrNull() ?: 1.0; val ey = gx.d("ext")?.a?.get("cy")?.toDoubleOrNull() ?: 1.0
                            val cox = gx.d("chOff")?.a?.get("x")?.toDoubleOrNull() ?: 0.0; val coy = gx.d("chOff")?.a?.get("y")?.toDoubleOrNull() ?: 0.0
                            val cex = gx.d("chExt")?.a?.get("cx")?.toDoubleOrNull() ?: ex; val cey = gx.d("chExt")?.a?.get("cy")?.toDoubleOrNull() ?: ey
                            val sx = tf.sx * (if (cex != 0.0) ex / cex else 1.0); val sy = tf.sy * (if (cey != 0.0) ey / cey else 1.0)
                            ntf = Tf(tf.tx + ox * tf.sx - cox * sx, tf.ty + oy * tf.sy - coy * sy, sx, sy)
                        }
                        draw(flat(n), ntf, sb)
                    }
                    "sp", "cxnSp" -> {
                        val ph = n.d("nvSpPr", "nvPr", "ph")
                        val lph = ph?.let { findPh(spTree(layout), it) }; val mph = ph?.let { findPh(spTree(master), it) }
                        val spPr = n.c("spPr")
                        val xf = spPr?.c("xfrm") ?: lph?.c("spPr")?.c("xfrm") ?: mph?.c("spPr")?.c("xfrm") ?: continue
                        val x = xf.d("off")?.a?.get("x")?.toDoubleOrNull() ?: 0.0; val y = xf.d("off")?.a?.get("y")?.toDoubleOrNull() ?: 0.0
                        val w = xf.d("ext")?.a?.get("cx")?.toDoubleOrNull() ?: 0.0; val h = xf.d("ext")?.a?.get("cy")?.toDoubleOrNull() ?: 0.0
                        val st = StringBuilder(boxStyle(x, y, w, h, tf, xf.a["rot"]))
                        fillOf(spPr)?.let { st.append("background:").append(it).append(";") }
                        val ln = spPr?.c("ln")
                        if (ln != null && ln.c("noFill") == null) {
                            val lc = fillOf(ln) ?: (if (n.name == "cxnSp") "#444444" else null)
                            if (lc != null) { val lw = ((ln.a["w"]?.toDoubleOrNull() ?: 12700.0) * k).coerceAtLeast(1.0)
                                if (n.name == "cxnSp") { if (h * tf.sy * k < 6) st.append("border-top:%.1fpx solid %s;height:0;".format(java.util.Locale.US, lw, lc)) else st.append("border-left:%.1fpx solid %s;width:0;".format(java.util.Locale.US, lw, lc)) }
                                else st.append("border:%.1fpx solid %s;".format(java.util.Locale.US, lw, lc)) }
                        }
                        when (spPr?.d("prstGeom")?.a?.get("prst")) { "ellipse" -> st.append("border-radius:50%;"); "roundRect" -> st.append("border-radius:14px;"); "homePlate" -> st.append("clip-path:polygon(0 0,88% 0,100% 50%,88% 100%,0 100%);"); "chevron" -> st.append("clip-path:polygon(0 0,75% 0,100% 50%,75% 100%,0 100%,25% 50%);")
                            "triangle" -> st.append("clip-path:polygon(50% 0,100% 100%,0 100%);"); "rightArrow" -> st.append("clip-path:polygon(0 25%,65% 25%,65% 0,100% 50%,65% 100%,65% 75%,0 75%);") }
                        val tx = n.c("txBody")
                        var inner = ""
                        if (tx != null) {
                            val bp = tx.c("bodyPr")
                            val phType = ph?.a?.get("type")
                            val isTitle = phType == "title" || phType == "ctrTitle"
                            val base = if (ph == null) null else if (isTitle) titleSt else bodySt
                            val lsz = lvl1(lph?.c("txBody"))?.d("defRPr")?.a?.get("sz")?.toDoubleOrNull()?.div(100) ?: lvl1(mph?.c("txBody"))?.d("defRPr")?.a?.get("sz")?.toDoubleOrNull()?.div(100)
                            val defSz = lvl1(tx)?.d("defRPr")?.a?.get("sz")?.toDoubleOrNull()?.div(100) ?: lsz ?: styleSz(base) ?: 18.0
                            val scale = (bp?.d("normAutofit")?.a?.get("fontScale")?.toDoubleOrNull() ?: 100000.0) / 100000.0
                            val algnDef = lvl1(lph?.c("txBody"))?.a?.get("algn") ?: lvl1(mph?.c("txBody"))?.a?.get("algn") ?: lvl1(base)?.a?.get("algn")
                            val anchor = bp?.a?.get("anchor") ?: lph?.d("txBody", "bodyPr")?.a?.get("anchor") ?: mph?.d("txBody", "bodyPr")?.a?.get("anchor") ?: "t"
                            val defColor = fillOf(n.c("style")?.c("fontRef")) ?: clr(n.d("style", "fontRef")?.k?.firstOrNull()) ?: clr(base?.d("lvl1pPr", "defRPr", "solidFill")?.k?.firstOrNull())
                            val l = (bp?.a?.get("lIns")?.toDoubleOrNull() ?: 91440.0) * k; val r = (bp?.a?.get("rIns")?.toDoubleOrNull() ?: 91440.0) * k
                            val t = (bp?.a?.get("tIns")?.toDoubleOrNull() ?: 45720.0) * k; val b = (bp?.a?.get("bIns")?.toDoubleOrNull() ?: 45720.0) * k
                            st.append("display:flex;flex-direction:column;justify-content:").append(when (anchor) { "ctr" -> "center"; "b" -> "flex-end"; else -> "flex-start" })
                                .append(";padding:%.1fpx %.1fpx %.1fpx %.1fpx;".format(java.util.Locale.US, t, r, b, l))
                            if (bp?.a?.get("wrap") == "none") st.append("white-space:nowrap;")
                            inner = paras(tx, defSz, defColor, scale, algnDef, ph != null && !isTitle)
                        }
                        sb.append("<div class=\"b\" style=\"").append(st).append("\">").append(inner).append("</div>")
                    }
                    "pic" -> {
                        val xf = n.d("spPr", "xfrm") ?: continue
                        val x = xf.d("off")?.a?.get("x")?.toDoubleOrNull() ?: 0.0; val y = xf.d("off")?.a?.get("y")?.toDoubleOrNull() ?: 0.0
                        val w = xf.d("ext")?.a?.get("cx")?.toDoubleOrNull() ?: 0.0; val h = xf.d("ext")?.a?.get("cy")?.toDoubleOrNull() ?: 0.0
                        val e = cur[rid(n.d("blipFill", "blip")) ?: ""]?.target?.let { z.getEntry(it) }
                        val ext = e?.name?.substringAfterLast('.')?.lowercase().orEmpty()
                        sb.append("<div class=\"b\" style=\"").append(boxStyle(x, y, w, h, tf, xf.a["rot"])).append("\">")
                        val emf = if (ext == "emf" && e != null && e.size < 8_000_000) Emf.png(z.getInputStream(e).readBytes()) else null
                        if (emf != null) sb.append("<img style=\"width:100%;height:100%\" src=\"data:image/png;base64," + Base64.encodeToString(emf, Base64.NO_WRAP) + "\">")
                        else if (e != null && e.size < 8_000_000 && ext in setOf("png", "jpg", "jpeg", "gif", "bmp", "webp")) {
                            val sr = n.d("blipFill", "srcRect")
                            val cl = (sr?.a?.get("l")?.toDoubleOrNull() ?: 0.0) / 100000; val ct = (sr?.a?.get("t")?.toDoubleOrNull() ?: 0.0) / 100000
                            val cr = (sr?.a?.get("r")?.toDoubleOrNull() ?: 0.0) / 100000; val cb = (sr?.a?.get("b")?.toDoubleOrNull() ?: 0.0) / 100000
                            val fw = (1 - cl - cr).coerceAtLeast(0.05); val fh = (1 - ct - cb).coerceAtLeast(0.05)
                            sb.append("<img style=\"position:absolute;left:%.2f%%;top:%.2f%%;width:%.2f%%;height:%.2f%%\" src=\"data:image/%s;base64,".format(java.util.Locale.US, -cl / fw * 100, -ct / fh * 100, 100 / fw, 100 / fh, if (ext == "jpg") "jpeg" else ext))
                                .append(Base64.encodeToString(z.getInputStream(e).readBytes(), Base64.NO_WRAP)).append("\">")
                        } else sb.append("<div style=\"width:100%;height:100%;background:#eee;color:#999;font-size:12px;display:flex;align-items:center;justify-content:center\">(hình)</div>")
                        sb.append("</div>")
                    }
                    "graphicFrame" -> {
                        val xf = n.c("xfrm") ?: continue
                        val x = xf.d("off")?.a?.get("x")?.toDoubleOrNull() ?: 0.0; val y = xf.d("off")?.a?.get("y")?.toDoubleOrNull() ?: 0.0
                        val w = xf.d("ext")?.a?.get("cx")?.toDoubleOrNull() ?: 0.0; val h = xf.d("ext")?.a?.get("cy")?.toDoubleOrNull() ?: 0.0
                        val tbl = n.d("graphic", "graphicData", "tbl")
                        val dataPath = cur[deep(n, "relIds")?.a?.get("r:dm") ?: ""]?.target
                        if (dataPath != null) {
                            val tree = dom(z, dataPath.replace("diagrams/data", "diagrams/drawing"))?.c("spTree")
                            if (tree != null) { draw(flat(tree), Tf(tf.tx + x * tf.sx, tf.ty + y * tf.sy, tf.sx, tf.sy), sb); continue }
                        }
                        sb.append("<div class=\"b\" style=\"").append(boxStyle(x, y, w, h, tf, null)).append("overflow:visible\">")
                        if (tbl != null) {
                            val cols = tbl.d("tblGrid")?.all("gridCol").orEmpty().map { (it.a["w"]?.toDoubleOrNull() ?: 914400.0) * tf.sx * k }
                            sb.append("<table style=\"width:").append(cols.sum().toInt()).append("px\"><colgroup>")
                            cols.forEach { sb.append("<col style=\"width:").append(it.toInt()).append("px\">") }
                            sb.append("</colgroup>")
                            for (tr in tbl.all("tr")) {
                                sb.append("<tr style=\"height:").append(((tr.a["h"]?.toDoubleOrNull() ?: 370840.0) * tf.sy * k).toInt()).append("px\">")
                                for (tc in tr.all("tc")) {
                                    if (tc.a["hMerge"] == "1" || tc.a["vMerge"] == "1") continue
                                    val bgc = fillOf(tc.c("tcPr"))
                                    sb.append("<td").append(if ((tc.a["gridSpan"]?.toIntOrNull() ?: 1) > 1) " colspan=\"" + tc.a["gridSpan"] + "\"" else "")
                                        .append(if ((tc.a["rowSpan"]?.toIntOrNull() ?: 1) > 1) " rowspan=\"" + tc.a["rowSpan"] + "\"" else "")
                                        .append(if (bgc != null) " style=\"background:$bgc\"" else "").append(">")
                                        .append(paras(tc.c("txBody"), 18.0, null, 1.0, null, false)).append("</td>")
                                }
                                sb.append("</tr>")
                            }
                            sb.append("</table>")
                        } else {
                            val chartPath = cur[deep(n, "chart")?.a?.get("r:id") ?: ""]?.target
                            val svg = chartPath?.let { dom(z, it) }?.let { chartSvg(it, maxOf(120.0, w * tf.sx * k), maxOf(80.0, h * tf.sy * k)) }
                            // đối tượng nhúng (Excel, Visio...): dùng ảnh đại diện lưu kèm
                            val e = cur[rid(deep(n, "blip")) ?: ""]?.target?.let { z.getEntry(it) }
                            val ext = e?.name?.substringAfterLast('.')?.lowercase().orEmpty()
                            val emf = if (svg == null && ext == "emf" && e != null && e.size < 8_000_000) Emf.png(z.getInputStream(e).readBytes()) else null
                            if (svg != null) sb.append(svg)
                            else if (emf != null) sb.append("<img style=\"width:100%;height:100%\" src=\"data:image/png;base64," + Base64.encodeToString(emf, Base64.NO_WRAP) + "\">")
                            else if (e != null && e.size < 8_000_000 && ext in setOf("png", "jpg", "jpeg", "gif", "bmp", "webp"))
                                sb.append("<img style=\"width:100%;height:100%\" src=\"data:image/" + ext.replace("jpg", "jpeg") + ";base64," + Base64.encodeToString(z.getInputStream(e).readBytes(), Base64.NO_WRAP) + "\">")
                            else {
                                val what = if (ext == "emf" || ext == "wmf") "hình " + ext.uppercase() else if (chartPath != null) "loại biểu đồ này" else "đối tượng này"
                                sb.append("<div style=\"width:100%;height:100%;background:#f3f3f5;border:1px dashed #bbb;color:#999;font-size:13px;display:flex;align-items:center;justify-content:center\">(" + what + " không xem nhanh được, hãy bấm Mở)</div>")
                            }
                        }
                        sb.append("</div>")
                    }
                }
            }
            val body = StringBuilder()
            // logo, dải tiêu đề, khung trang trí nằm ở bản cái và bố cục: vẽ trước, bỏ các ô giữ chỗ
            fun deco(tree: N?) = flat(tree).filter { s -> s.k.none { it.d("nvPr", "ph") != null } }
            if (root.a["showMasterSp"] != "0") {
                if (layout?.a?.get("showMasterSp") != "0") { cur = mrel; draw(deco(spTree(master)), Tf(0.0, 0.0, 1.0, 1.0), body) }
                cur = lrel; draw(deco(spTree(layout)), Tf(0.0, 0.0, 1.0, 1.0), body)
            }
            cur = srel
            draw(flat(spTree(root)), Tf(0.0, 0.0, 1.0, 1.0), body)
            out.append("<div class=\"sn\">Slide ").append(si + 1).append("</div><div class=\"sl\" style=\"height:").append((cy * k).toInt()).append("px;").append(bg).append("\">").append(body).append("</div>")
            if (out.length > 40_000_000) { out.append("<p class=\"note\">… tệp lớn, chỉ hiện phần đầu.</p>"); break }
        }
        if (slides.isEmpty()) out.append("<p>(Không có slide)</p>")
        out.append("<p class=\"note\">Bản xem nhanh: dựng lại vị trí chữ, hình và bảng; không có hiệu ứng hay phông chữ riêng.</p>")
        return css + out.toString()
    }
}
