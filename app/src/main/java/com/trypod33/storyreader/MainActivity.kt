package com.trypod33.storyreader

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.provider.OpenableColumns
import android.speech.tts.TextToSpeech
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.EditText
import android.widget.Toast
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var root: LinearLayout
    private lateinit var titleView: TextView
    private lateinit var reader: HighlightView
    private lateinit var scroller: ScrollView
    private lateinit var status: TextView
    private lateinit var voiceLabel: TextView
    private lateinit var speedLabel: TextView
    private lateinit var moonIcon: IconView
    private val icons = ArrayList<IconView>()
    private lateinit var spinner: Spinner
    private val voiceNames = ArrayList<String>()   // payload per spinner row
    private val labels = ArrayList<String>()
    private var probe: TextToSpeech? = null
    private var lastLine = -1
    private var lastVersion = -1L
    private var paneText = ""
    private var paneBook = ""
    private var paneStart = 0
    private var paneEnd = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        initPdfbox()
        val d = resources.displayMetrics.density
        val pad = (20 * d).toInt()
        root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(pad, pad, pad, pad)

        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.setPadding(0, 0, 0, (10 * d).toInt())
        titleView = TextView(this)
        titleView.text = "Story Reader"
        titleView.textSize = 26f
        titleView.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        moonIcon = IconView(this, "moon")
        moonIcon.layoutParams = LinearLayout.LayoutParams((40 * d).toInt(), (40 * d).toInt())
        moonIcon.setOnClickListener {
            val now = !Prefs.dark(this)
            Prefs.setDark(this, now)
            applyTheme()
        }
        head.addView(titleView)
        val pasteIcon = IconView(this, "paste")
        pasteIcon.layoutParams = LinearLayout.LayoutParams((40 * d).toInt(), (40 * d).toInt())
        pasteIcon.setOnClickListener { pasteIn() }
        icons.add(pasteIcon)
        head.addView(pasteIcon)
        val copyIcon = IconView(this, "copy")
        copyIcon.layoutParams = LinearLayout.LayoutParams((40 * d).toInt(), (40 * d).toInt())
        copyIcon.setOnClickListener { copyOut() }
        icons.add(copyIcon)
        head.addView(copyIcon)
        head.addView(moonIcon)

        fun iconBtn(name: String, click: () -> Unit): IconView {
            val v = IconView(this, name)
            val ip = LinearLayout.LayoutParams((44 * d).toInt(), (44 * d).toInt())
            ip.setMargins(0, 0, (8 * d).toInt(), 0)
            v.layoutParams = ip
            v.setOnClickListener { click() }
            icons.add(v)
            return v
        }
        val toolbar = LinearLayout(this)
        toolbar.orientation = LinearLayout.HORIZONTAL
        toolbar.setPadding(0, 0, 0, (10 * d).toInt())
        toolbar.addView(iconBtn("folder") { pickBook() })
        toolbar.addView(iconBtn("restart") {
            val rp = Prefs.lastPath(this)
            val rn = Prefs.lastName(this) ?: ""
            if (rp != null) {
                Prefs.setPos(this, rn, 0)
                Prefs.setPosMs(this, rn, 0)
                launch(rp, rn, 0)
            }
        })
        toolbar.addView(iconBtn("back") { sendAction(StoryService.ACTION_SEEK_BACK) })
        toolbar.addView(iconBtn("play") { sendAction(StoryService.ACTION_PLAY) })
        toolbar.addView(iconBtn("pause") { sendAction(StoryService.ACTION_PAUSE) })
        toolbar.addView(iconBtn("fwd") { sendAction(StoryService.ACTION_SEEK_FWD) })
        toolbar.addView(iconBtn("stop") { sendAction(StoryService.ACTION_STOP) })

        // Portrait phones are narrower than the seven fixed-width buttons, so the
        // last one (stop) used to run off the right edge. Shrink the buttons to fit
        // whatever width the row actually gets, and re-fit on rotation.
        val transport = (0 until toolbar.childCount).map { toolbar.getChildAt(it) as IconView }
        fun fitToolbar() {
            val avail = toolbar.width
            if (avail <= 0) return
            val roomy = avail >= (7 * 52 * d).toInt()
            val m = ((if (roomy) 8 else 2) * d).toInt()
            val per = ((avail - 7 * m) / 7f).toInt().coerceAtMost((44 * d).toInt())
            var changed = false
            for (b in transport) {
                val lp = b.layoutParams as LinearLayout.LayoutParams
                if (lp.width != per || lp.rightMargin != m) {
                    lp.width = per
                    lp.rightMargin = m
                    changed = true
                }
            }
            if (changed) toolbar.requestLayout()
        }
        toolbar.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> fitToolbar() }

        // reading pane
        scroller = ScrollView(this)
        scroller.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        reader = HighlightView(this)
        reader.textSize = 17f
        reader.setLineSpacing(0f, 1.3f)
        reader.setPadding((14 * d).toInt(), (12 * d).toInt(), (14 * d).toInt(), (16 * d).toInt())
        scroller.addView(reader)

        status = TextView(this)
        status.textSize = 14f
        status.setPadding(0, (10 * d).toInt(), 0, (10 * d).toInt())

        voiceLabel = TextView(this)
        voiceLabel.textSize = 14f
        voiceLabel.text = "Voice"
        voiceLabel.setPadding(0, (14 * d).toInt(), 0, (4 * d).toInt())

        spinner = Spinner(this)

        speedLabel = TextView(this)
        speedLabel.textSize = 14f
        speedLabel.setPadding(0, (14 * d).toInt(), 0, (4 * d).toInt())
        val speed = SeekBar(this)
        speed.max = 150
        val sp0 = Prefs.speed(this)
        speed.progress = ((sp0 - 0.5f) / 1.5f * 150f).toInt()
        speedLabel.text = "Speed ${String.format("%.1f", sp0)}x"
        speed.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, v: Int, fromUser: Boolean) {
                val f = 0.5f + v / 150f * 1.5f
                Prefs.setSpeed(this@MainActivity, f)
                speedLabel.text = "Speed ${String.format("%.1f", f)}x"
                StoryService.speedChanged()
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        root.addView(head)
        root.addView(toolbar)
        root.addView(scroller)
        root.addView(status)
        root.addView(voiceLabel)
        root.addView(spinner)
        root.addView(speedLabel)
        root.addView(speed)
        setContentView(root)
        applyTheme()

        buildVoiceList()
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                if (pos >= voiceNames.size) return
                val v = voiceNames[pos]
                val (newKind, newName) = if (v == "::default") {
                    "default" to null as String?
                } else if (v.startsWith("N:")) {
                    "neural" to v.substring(2)
                } else {
                    "device" to v
                }
                if (Prefs.voiceKind(this@MainActivity) == newKind && Prefs.voiceName(this@MainActivity) == newName) return
                Prefs.setVoiceKind(this@MainActivity, newKind)
                Prefs.setVoiceName(this@MainActivity, newName)
                status.text = "Voice changed. Tap Play to hear it from the current paragraph."
                StoryService.voiceChanged()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        val h = Handler(mainLooper)
        val tick = object : Runnable {
            override fun run() {
                refresh()
                h.postDelayed(this, 500)
            }
        }
        h.post(tick)

        Live.listener = Runnable { render() }
        render()

        val p = Prefs.lastPath(this)
        if (Live.book.isEmpty() && p != null && File(p).exists()) {
            val n = Prefs.lastName(this) ?: ""
            launch(p, n, Prefs.pos(this, n), autoplay = false)
            status.text = "Reopened ${n}. Tap Play."
        }
    }

    private fun initPdfbox() {
        try {
            com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(applicationContext)
        } catch (_: Throwable) {
            try {
                val cls = Class.forName("com.tom_roush.pdfbox.android.PDFBoxResourceLoader")
                cls.getDeclaredMethod("init", android.content.Context::class.java).invoke(null, applicationContext)
            } catch (_: Throwable) {}
        }
    }

    private fun render() {
        if (lastVersion == Live.version) return
        lastVersion = Live.version
        status.text = Live.state
        if (Live.book.isNotEmpty() && (paneBook != Live.book || paneText.isEmpty() ||
            Live.chunkOffset < paneStart || Live.chunkOffset > paneEnd - 3000)) {
            paneBook = Live.book
            buildPane()
        }
        var target = -1
        if (Live.wordStart in 0 until Live.chunkText.length && Live.wordEnd <= Live.chunkText.length) {
            val a2 = paneStart + Live.chunkOffset + Live.wordStart
            val b2 = paneStart + Live.chunkOffset + Live.wordEnd
            if (a2 >= 0 && b2 <= paneText.length) {
                reader.setHighlight(a2, b2, if (Prefs.dark(this)) 0xFF7A5C00.toInt() else 0xFFFFF176.toInt())
                target = a2
            } else reader.setHighlight(-1, -1, 0)
        } else reader.setHighlight(-1, -1, 0)
        reader.post {
            val l = reader.layout ?: return@post
            if (target < 0) return@post
            val off = target.coerceIn(0, l.text.length)
            val line = l.getLineForOffset(off)
            if (line != lastLine) {
                lastLine = line
                // Clamp to the scrollable range: past the end of the text the
                // wanted position exceeds the max scroll, and an unclamped
                // smooth scroll overshoots the bottom edge and springs back
                // (the end-of-text bounce).
                val max = (reader.height - scroller.height).coerceAtLeast(0)
                val y = (l.getLineTop(line) - scroller.height / 3).coerceIn(0, max)
                if (Math.abs(y - scroller.scrollY) > 2) scroller.smoothScrollTo(0, y)
            }
        }
    }

    // The whole book lives in the pane; only the highlight moves as it reads.
    private fun buildPane() {
        val full = Live.fullText
        if (full.isEmpty()) { paneText = ""; paneStart = 0; paneEnd = 0; reader.text = ""; return }
        var start = 0
        var end = full.length
        if (full.length > 800_000) {
            val offs = Live.chunkOffsets
            var cur = 0
            for (i in offs.indices) if (offs[i] <= Live.chunkOffset) cur = i
            val w0 = (cur - 1).coerceAtLeast(0)
            val w1 = (cur + 3).coerceAtMost(offs.size - 1)
            start = offs[w0]
            end = if (w1 + 1 < offs.size) offs[w1 + 1] else full.length
        }
        paneStart = start
        paneEnd = end
        paneText = full.substring(start, end)
        reader.text = paneText
        lastLine = -1
        reader.post {
            val l = reader.layout ?: return@post
            val off = (paneStart + Live.chunkOffset).coerceIn(0, l.text.length)
            val line = l.getLineForOffset(off)
            lastLine = line
            val y = l.getLineTop(line)
            scroller.scrollTo(0, (y - scroller.height / 3).coerceAtLeast(0))
        }
    }

    private fun refresh() {
        if (Live.version != lastVersion) render()
        if (status.text.toString() != Live.state) status.text = Live.state
    }

    private fun applyTheme() {
        val dark = Prefs.dark(this)
        val bg = if (dark) Color.parseColor("#121212") else Color.parseColor("#FAFAFA")
        val fg = if (dark) Color.parseColor("#E4E4E4") else Color.parseColor("#1A1A1A")
        val pane = if (dark) Color.parseColor("#1E1E1E") else Color.parseColor("#FFFFFF")
        val sub = if (dark) Color.parseColor("#9E9E9E") else Color.parseColor("#555555")
        root.setBackgroundColor(bg)
        scroller.setBackgroundColor(pane)
        titleView.setTextColor(fg)
        status.setTextColor(sub)
        voiceLabel.setTextColor(fg)
        speedLabel.setTextColor(fg)
        reader.setTextColor(fg)
        val btnBg = if (dark) Color.parseColor("#2A2A2A") else Color.parseColor("#FFFFFF")
        val btnBorder = if (dark) Color.parseColor("#5A5A5A") else Color.parseColor("#BEBEBE")
        val accent = if (dark) Color.parseColor("#6FDD6F") else Color.parseColor("#1F9D1F")
        for (v in icons) v.setColors(btnBg, btnBorder, fg, accent)
        moonIcon.setColors(bg, Color.TRANSPARENT, fg, fg)
    }

    private fun buildVoiceList() {
        labels.clear()
        voiceNames.clear()
        labels.add("Device voice (basic)")
        voiceNames.add("::default")
        for (v in EdgeTts.VOICES) { labels.add(v.second); voiceNames.add("N:${v.first}") }
        spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, labels)
        selectCurrent()
        probe = TextToSpeech(this) { st ->
            if (st == TextToSpeech.SUCCESS) {
                val names = probe?.voices?.map { it.name }?.sorted() ?: emptyList()
                probe?.shutdown()
                probe = null
                runOnUiThread {
                    labels.addAll(1, names.map { "Device: $it" })
                    voiceNames.addAll(1, names)
                    spinner.adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, labels)
                    selectCurrent()
                }
            }
        }
    }

    private fun selectCurrent() {
        val kind = Prefs.voiceKind(this)
        val name = Prefs.voiceName(this)
        var pos = 0
        for (i in voiceNames.indices) {
            val v = voiceNames[i]
            if (kind == "default" && v == "::default") { pos = i; break }
            if (kind == "device" && v == name) { pos = i; break }
            if (kind == "neural" && v == "N:$name") { pos = i; break }
        }
        if (spinner.selectedItemPosition != pos) spinner.setSelection(pos, false)
    }

    private fun launch(path: String, name: String, chunk: Int, autoplay: Boolean = true) {
        Prefs.setLast(this, path, name)
        val i = Intent(this, StoryService::class.java)
            .setAction(StoryService.ACTION_OPEN)
            .putExtra("path", path)
            .putExtra("name", name)
            .putExtra("chunk", chunk)
            .putExtra("autoplay", autoplay)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
    }

    private fun sendAction(action: String) {
        startService(Intent(this, StoryService::class.java).setAction(action))
    }

    // Paste text in: saved as a book and opened like any other.
    private fun pasteIn() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString() ?: ""
        val input = EditText(this)
        input.setText(clip)
        input.minLines = 4
        input.gravity = Gravity.TOP
        AlertDialog.Builder(this)
            .setTitle("Paste text")
            .setView(input)
            .setPositiveButton("Read it") { _, _ ->
                val t = input.text.toString().trim()
                if (t.isNotEmpty()) {
                    val name = "Pasted " + SimpleDateFormat("MMM d HH.mm", Locale.US).format(Date())
                    val f = File(filesDir, name + ".txt")
                    f.writeText(t)
                    launch(f.absolutePath, name, 0)
                    Toast.makeText(this, "Saved $name", Toast.LENGTH_SHORT).show()
                } else Toast.makeText(this, "Nothing to read yet", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // Copy out: the whole current book goes to the clipboard.
    private fun copyOut() {
        val t = Live.fullText
        if (t.isEmpty()) { Toast.makeText(this, "Nothing to copy yet", Toast.LENGTH_SHORT).show(); return }
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Story Reader", t))
        Toast.makeText(this, "Copied the whole book", Toast.LENGTH_SHORT).show()
    }

    private fun pickBook() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf(
                "text/plain", "application/pdf", "application/epub+zip", "text/html", "application/xml"))
        }
        startActivityForResult(intent, 42)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 42 && resultCode == RESULT_OK && data?.data != null) {
            val uri = data.data!!
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            var name = "book"
            contentResolver.query(uri, null, null, null, null)?.use { c ->
                val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (c.moveToFirst() && i >= 0) name = c.getString(i) ?: "book"
            }
            val text = Extract.extract(this, uri, name)
            val cacheFile = File(cacheDir, "open-${name.substringBeforeLast('.')}.txt")
            cacheFile.writeText(text)
            Prefs.setLast(this, cacheFile.absolutePath, name)
            val chunk = Prefs.pos(this, name)
            launch(cacheFile.absolutePath, name, chunk)
            status.text = "Opened $name"
        }
    }

    override fun onResume() {
        super.onResume()
        Live.listener = Runnable { render() }
        render()
    }

    override fun onPause() {
        Live.listener = null
        super.onPause()
    }

    override fun onDestroy() {
        Live.listener = null
        probe?.shutdown()
        probe = null
        super.onDestroy()
    }
}
