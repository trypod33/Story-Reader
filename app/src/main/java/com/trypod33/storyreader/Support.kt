package com.trypod33.storyreader

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.util.zip.ZipFile

object Prefs {
    fun sp(c: Context): SharedPreferences = c.getSharedPreferences("storyreader", Context.MODE_PRIVATE)
    fun speed(c: Context): Float = sp(c).getFloat("speed", 1.0f)
    fun setSpeed(c: Context, v: Float) { sp(c).edit().putFloat("speed", v).apply() }
    fun lastPath(c: Context): String? = sp(c).getString("lastPath", null)
    fun lastName(c: Context): String? = sp(c).getString("lastName", null)
    fun setLast(c: Context, path: String, name: String) {
        sp(c).edit().putString("lastPath", path).putString("lastName", name).apply()
    }
    fun pos(c: Context, book: String): Int = sp(c).getInt("pos:$book", 0)
    fun setPos(c: Context, book: String, i: Int) { sp(c).edit().putInt("pos:$book", i).apply() }
    fun voiceName(c: Context): String? = sp(c).getString("voiceName", null)
    fun setVoiceName(c: Context, v: String?) { sp(c).edit().putString("voiceName", v).apply() }
    fun voiceKind(c: Context): String = sp(c).getString("voiceKind", "default") ?: "default"
    fun setVoiceKind(c: Context, v: String) { sp(c).edit().putString("voiceKind", v).apply() }
    fun dark(c: Context): Boolean = sp(c).getBoolean("dark", false)
    fun setDark(c: Context, v: Boolean) { sp(c).edit().putBoolean("dark", v).apply() }
    fun posMs(c: Context, book: String): Long = sp(c).getLong("posMs:$book", 0L)
    fun setPosMs(c: Context, book: String, ms: Long) { sp(c).edit().putLong("posMs:$book", ms).apply() }
}

object Live {
    @JvmStatic var book = ""
    @JvmStatic var state = "Idle"
    @JvmStatic var chunkIndex = -1
    @JvmStatic var chunkText = ""
    @JvmStatic var fullText = ""
    @JvmStatic var chunkOffsets = IntArray(0)
    @JvmStatic var chunkOffset = 0
    @JvmStatic var wordStart = -1
    @JvmStatic var wordEnd = -1
    @JvmStatic var version = 0L
    @Volatile @JvmStatic var listener: Runnable? = null
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())

    @JvmStatic fun post() {
        version++
        handler.post { listener?.run() }
    }
}

object Extract {

    fun extract(c: Context, uri: Uri, name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "pdf" -> pdf(c, uri)
            "epub" -> epub(c, uri)
            "html", "htm", "xhtml", "fb2" -> stripHtml(c.contentResolver.openInputStream(uri)!!.readBytes().decodeToString())
            else -> c.contentResolver.openInputStream(uri)!!.readBytes().decodeToString()
        }
    }

    fun pdf(c: Context, uri: Uri): String {
        val doc = com.tom_roush.pdfbox.pdmodel.PDDocument.load(c.contentResolver.openInputStream(uri)!!)
        try {
            val s = com.tom_roush.pdfbox.text.PDFTextStripper()
            s.sortByPosition = true
            return s.getText(doc)
        } finally {
            doc.close()
        }
    }

    fun epub(c: Context, uri: Uri): String {
        val f = File(c.cacheDir, "epub-${System.currentTimeMillis()}.zip")
        c.contentResolver.openInputStream(uri)!!.use { i -> f.outputStream().use { i.copyTo(it) } }
        var result = ""
        try {
            ZipFile(f).use { z ->
                val containerEntry = z.getEntry("META-INF/container.xml")
                var opfPath: String? = null
                if (containerEntry != null) {
                    val container = z.getInputStream(containerEntry).readBytes().decodeToString()
                    opfPath = Regex("full-path=\"([^\"]+)\"").find(container)?.groupValues?.get(1)
                }
                var hrefs = ArrayList<String>()
                val manifest = HashMap<String, String>()
                if (opfPath != null && z.getEntry(opfPath) != null) {
                    val opf = z.getInputStream(z.getEntry(opfPath)).readBytes().decodeToString()
                    val base = opfPath.substringBeforeLast('/', "")
                    val p = org.xmlpull.v1.XmlPullParserFactory.newInstance().newPullParser()
                    p.setInput(java.io.StringReader(opf))
                    var evt = p.eventType
                    while (evt != XmlPullParser.END_DOCUMENT) {
                        if (evt == XmlPullParser.START_TAG) {
                            when (p.name) {
                                "item" -> {
                                    val id = p.getAttributeValue(null, "id")
                                    val href = p.getAttributeValue(null, "href")
                                    if (id != null && href != null) manifest[id] = href
                                }
                                "itemref" -> {
                                    val idref = p.getAttributeValue(null, "idref")
                                    if (idref != null && manifest.containsKey(idref)) hrefs.add(manifest[idref]!!)
                                }
                            }
                        }
                        evt = p.next()
                    }
                    hrefs = ArrayList(hrefs.map { h -> if (base.isEmpty()) h else "$base/$h" })
                }
                if (hrefs.isEmpty()) {
                    hrefs = ArrayList(z.entries().toList()
                        .filter { !it.isDirectory && Regex("(?i)\\.(x?html?)$").containsMatchIn(it.name) }
                        .map { it.name }.sorted())
                }
                val sb = StringBuilder()
                for (h in hrefs) {
                    val en = z.getEntry(h) ?: continue
                    sb.append(stripHtml(z.getInputStream(en).readBytes().decodeToString())).append("\n\n")
                }
                result = sb.toString().trim()
            }
        } finally {
            f.delete()
        }
        return result
    }

    fun stripHtml(s: String): String {
        var t = s
            .replace(Regex("(?is)<(script|style)[^>]*>.*?</\\1>"), " ")
            .replace(Regex("(?i)</p>|</h[1-6]>|<br\\s*/?>|</li>|</div>"), "\n")
            .replace(Regex("(?s)<[^>]*>"), " ")
        val map = mapOf(
            "&amp;" to "&", "&lt;" to "<", "&gt;" to ">", "&quot;" to "\"",
            "&apos;" to "'", "&#39;" to "'", "&nbsp;" to " ", "&mdash;" to "-",
            "&ndash;" to "-", "&hellip;" to "...", "&ldquo;" to "\"", "&rdquo;" to "\"",
            "&lsquo;" to "'", "&rsquo;" to "'"
        )
        for ((k, v) in map) t = t.replace(k, v)
        t = t.replace(Regex("&#(\\d+);")) { m ->
            val n = m.groupValues[1].toIntOrNull() ?: 0
            if (n in 32..65535) n.toChar().toString() else ""
        }
        return t.replace(Regex("[ \\t]+"), " ")
            .replace(Regex(" *\\n *"), "\n")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    }

    fun chunkify(text: String, target: Int = 1200, max: Int = 3000): List<String> {
        val paras = text.split(Regex("\n\\s*\n"))
            .map { it.replace(Regex("\\s+"), " ").trim() }
            .filter { it.isNotEmpty() }
        val out = ArrayList<String>()
        var cur = StringBuilder()
        fun flush() { if (cur.isNotEmpty()) { out.add(cur.toString().trim()); cur = StringBuilder() } }
        for (p in paras) {
            if (p.length > max) {
                val sents = p.split(Regex("(?<=[.!?;:]) "))
                for (s in sents) {
                    if (cur.length + s.length > target && cur.isNotEmpty()) flush()
                    if (s.length > max) {
                        var i = 0
                        while (i < s.length) {
                            val j = minOf(i + max, s.length)
                            out.add(s.substring(i, j)); i = j
                        }
                    } else cur.append(if (cur.isEmpty()) "" else " ").append(s)
                }
            } else if (cur.length + p.length > max) {
                flush(); cur.append(p)
            } else cur.append(if (cur.isEmpty()) "" else "\n\n").append(p)
        }
        flush()
        return out
    }
}
