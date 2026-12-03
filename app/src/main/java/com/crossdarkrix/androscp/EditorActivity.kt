package com.crossdarkrix.androscp

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.webkit.WebView
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.Executors

/**
 * Code editor with document tabs: every opened file becomes a tab
 * (singleTask, so files opened from the browser join as new tabs).
 * The editing surface itself stays dark in every theme.
 */
class EditorActivity : Activity() {

    class Doc(
        val mode: String,
        val sessionIndex: Int,
        val path: String,
        val name: String
    ) {
        val lang: Lang = langFor(name)
        var text: String? = null
        var dirty = false
    }

    private val docs = mutableListOf<Doc>()
    private var active = 0
    private fun cur(): Doc = docs[active]

    private lateinit var tabStrip: LinearLayout
    private lateinit var titleTv: TextView
    private lateinit var previewBtn: android.widget.Button
    private lateinit var editor: EditText
    private lateinit var gutter: TextView
    private lateinit var statusTv: TextView
    private var suppress = false

    private val io = Executors.newSingleThreadExecutor()

    /** See BrowserActivity.ioExec: never let a task submitted during
     *  teardown crash the process. */
    private fun ioExec(task: () -> Unit) {
        try {
            io.execute { task() }
        } catch (e: java.util.concurrent.RejectedExecutionException) {
            Diag.log("io task dropped: executor shut down")
        }
    }
    private val handler = Handler(Looper.getMainLooper())
    private var highlightTask: Runnable? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.init(this)
        L.init(this)
        title = L.s("editor_title")
        buildUi()
        openFromIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openFromIntent(intent)
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.windowBackground(this@EditorActivity)
            setPadding(Ui.dp(this@EditorActivity, 10), Ui.dp(this@EditorActivity, 8),
                Ui.dp(this@EditorActivity, 10), Ui.dp(this@EditorActivity, 8))
        }
        Ui.applyInsets(root)

        tabStrip = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val tabScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(tabStrip)
        }
        root.addView(tabScroll)

        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, Ui.dp(this@EditorActivity, 6), 0, 0)
        }
        titleTv = TextView(this).apply {
            textSize = 13f
            setTextColor(Ui.TEXT_SUB)
        }
        head.addView(titleTv, LinearLayout.LayoutParams(0,
            LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        previewBtn = Ui.toolButton(this, L.s("preview")) { preview() }
        head.addView(previewBtn)
        val saveBtn = Ui.primaryButton(this, L.s("save")) { save() }
        head.addView(saveBtn)
        root.addView(head)

        gutter = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 13f
            setTextColor(Color.rgb(143, 163, 184))
            gravity = Gravity.END or Gravity.TOP
            setPadding(Ui.dp(this@EditorActivity, 6), Ui.dp(this@EditorActivity, 10),
                Ui.dp(this@EditorActivity, 8), Ui.dp(this@EditorActivity, 10))
            setLineSpacing(0f, 1.0f)
        }
        editor = EditText(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 13f
            setTextColor(Color.rgb(232, 238, 244))
            gravity = Gravity.TOP or Gravity.START
            setPadding(Ui.dp(this@EditorActivity, 4), Ui.dp(this@EditorActivity, 10),
                Ui.dp(this@EditorActivity, 10), Ui.dp(this@EditorActivity, 10))
            setLineSpacing(0f, 1.0f)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setHorizontallyScrolling(true)
            background = null
        }
        editor.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (suppress || docs.isEmpty()) return
                val d = cur()
                val wasDirty = d.dirty
                d.text = s?.toString() ?: ""
                d.dirty = true
                if (!wasDirty) renderTabs()
                updateGutter()
                scheduleHighlight()
            }
        })

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(gutter)
        row.addView(editor, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        val hScroll = HorizontalScrollView(this)
        hScroll.addView(row)
        val vScroll = ScrollView(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = Ui.dp(this@EditorActivity, Ui.current.radiusPanel).toFloat()
                setColor(Color.rgb(16, 22, 29))
                setStroke(Ui.dp(this@EditorActivity, 1), Ui.BORDER)
            }
        }
        vScroll.addView(hScroll)
        root.addView(vScroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply {
            topMargin = Ui.dp(this@EditorActivity, 8)
            bottomMargin = Ui.dp(this@EditorActivity, 6)
        })

        statusTv = TextView(this).apply {
            textSize = 12f
            setTextColor(Ui.TEXT_SUB)
            text = L.s("loading")
        }
        root.addView(statusTv)
        setContentView(root)
    }

    // ---- document tabs ---------------------------------------------------------

    private fun openFromIntent(intent: Intent) {
        val mode = intent.getStringExtra("mode") ?: "local"
        val path = intent.getStringExtra("path") ?: return
        val name = intent.getStringExtra("name") ?: path.substringAfterLast('/')
        val sessionIndex = intent.getIntExtra("sessionIndex", -1)
        val existing = docs.indexOfFirst {
            it.mode == mode && it.path == path && it.sessionIndex == sessionIndex
        }
        if (existing >= 0) {
            switchTo(existing)
        } else {
            docs.add(Doc(mode, sessionIndex, path, name))
            switchTo(docs.size - 1)
        }
    }

    private fun renderTabs() {
        tabStrip.removeAllViews()
        for ((i, d) in docs.withIndex()) {
            val chip = Ui.chip(this, (if (d.dirty) "● " else "") + d.name)
            if (i == active) chip.background = Ui.panel(this, active = true)
            chip.setOnClickListener { if (i != active) switchTo(i) }
            chip.setOnLongClickListener {
                closeDoc(i)
                true
            }
            tabStrip.addView(chip, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = Ui.dp(this@EditorActivity, 6)
            })
        }
    }

    private fun switchTo(i: Int) {
        active = i
        renderTabs()
        val d = cur()
        titleTv.text = "${d.name} (${d.lang.label})"
        previewBtn.visibility =
            if (d.lang == Lang.MARKDOWN || d.lang == Lang.HTML) {
                android.view.View.VISIBLE
            } else {
                android.view.View.GONE
            }
        if (d.text == null) {
            suppress = true
            editor.setText("")
            suppress = false
            statusTv.text = L.s("loading")
            loadDoc(d)
        } else {
            showDoc(d)
        }
    }

    private fun showDoc(d: Doc) {
        suppress = true
        editor.setText(d.text ?: "")
        suppress = false
        updateGutter()
        Highlighter.apply(editor.text, d.lang)
        editor.setSelection(0)
        statusTv.text = d.path
    }

    private fun closeDoc(i: Int, force: Boolean = false) {
        val d = docs[i]
        if (d.dirty && !force) {
            AlertDialog.Builder(this)
                .setTitle(L.s("unsaved_title"))
                .setMessage(L.closeMsg(d.name))
                .setPositiveButton(L.s("save_and_close")) { _, _ ->
                    if (i == active) save()
                    closeDoc(i, force = true)
                }
                .setNegativeButton(L.s("discard_and_close")) { _, _ -> closeDoc(i, force = true) }
                .setNeutralButton(L.s("cancel"), null)
                .show()
            return
        }
        docs.removeAt(i)
        if (docs.isEmpty()) {
            finish()
            return
        }
        if (active >= docs.size) active = docs.size - 1
        switchTo(active)
    }

    // ---- load / save -------------------------------------------------------------

    private fun loadDoc(d: Doc) {
        ioExec {
            try {
                val text: String
                if (d.mode == "local") {
                    text = String(File(d.path).readBytes(), Charsets.UTF_8)
                } else {
                    val all = SessionStore.load(this)
                    val s = all[d.sessionIndex]
                    val fs = createFs(s)
                    try {
                        val tmp = File.createTempFile("edit", ".tmp", cacheDir)
                        FileOutputStream(tmp).use { out -> fs.download(d.path, out) {} }
                        text = String(tmp.readBytes(), Charsets.UTF_8)
                        tmp.delete()
                    } finally {
                        fs.close()
                    }
                }
                d.text = text
                runOnUiThread {
                    if (docs.isNotEmpty() && cur() === d) showDoc(d)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    statusTv.text = "${L.s("load_error")}: ${e.message}"
                    Toast.makeText(this, "${L.s("load_error")}: ${e.message}",
                        Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun save() {
        if (docs.isEmpty()) return
        val d = cur()
        val text = editor.text.toString()
        val bytes = text.toByteArray(Charsets.UTF_8)
        d.text = text
        ioExec {
            try {
                if (d.mode == "local") {
                    File(d.path).writeBytes(bytes)
                } else {
                    val all = SessionStore.load(this)
                    val s = all[d.sessionIndex]
                    val fs = createFs(s)
                    try {
                        val tmp = File.createTempFile("edit", ".tmp", cacheDir)
                        tmp.writeBytes(bytes)
                        FileInputStream(tmp).use { inp ->
                            fs.upload(d.path, inp, bytes.size.toLong()) {}
                        }
                        tmp.delete()
                    } finally {
                        fs.close()
                    }
                }
                runOnUiThread {
                    d.dirty = false
                    renderTabs()
                    statusTv.text = "${L.s("saved")} (${bytes.size} ${L.s("bytes_word")})"
                    Toast.makeText(this, L.s("saved"), Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    statusTv.text = "${L.s("save_error")}: ${e.message}"
                    Toast.makeText(this, "${L.s("save_error")}: ${e.message}",
                        Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    // ---- editing helpers ---------------------------------------------------------

    private fun updateGutter() {
        val lines = editor.text.count { it == '\n' } + 1
        gutter.text = (1..lines).joinToString("\n")
    }

    private fun scheduleHighlight() {
        highlightTask?.let { handler.removeCallbacks(it) }
        val task = Runnable {
            if (!isFinishing && docs.isNotEmpty()) {
                val selStart = editor.selectionStart
                val selEnd = editor.selectionEnd
                Highlighter.apply(editor.text, cur().lang)
                if (selStart >= 0) {
                    editor.setSelection(
                        selStart.coerceAtMost(editor.text.length),
                        selEnd.coerceAtMost(editor.text.length))
                }
            }
        }
        highlightTask = task
        handler.postDelayed(task, 350)
    }

    private fun preview() {
        if (docs.isEmpty()) return
        val d = cur()
        val text = editor.text.toString()
        val html: String
        val base: String?
        if (d.lang == Lang.MARKDOWN) {
            html = Markdown.toHtml(text)
            base = null
        } else {
            html = text
            base = if (d.mode == "local") {
                "file://" + (File(d.path).parent ?: "/") + "/"
            } else {
                null
            }
        }
        val web = WebView(this)
        web.loadDataWithBaseURL(base, html, "text/html", "utf-8", null)
        AlertDialog.Builder(this)
            .setTitle("${L.s("preview")} - ${d.name}")
            .setView(web)
            .setPositiveButton(L.s("close"), null)
            .show()
    }

    override fun onBackPressed() {
        if (docs.isEmpty()) {
            super.onBackPressed()
            return
        }
        if (docs.size > 1 || cur().dirty) {
            closeDoc(active)
        } else {
            super.onBackPressed()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        io.shutdown()
    }
}
