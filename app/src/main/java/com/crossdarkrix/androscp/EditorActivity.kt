package com.crossdarkrix.androscp

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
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
        /** Line ending of the file as loaded ("\n", "\r\n" or "\r"). The
         *  editor works on LF-normalized text (see loadDoc); the original
         *  ending is restored on save so files are never silently
         *  converted. */
        var eol: String = "\n"
    }

    private val docs = mutableListOf<Doc>()
    private var active = 0
    private fun cur(): Doc = docs[active]

    private lateinit var tabStrip: LinearLayout
    private lateinit var titleTv: TextView
    private lateinit var previewBtn: android.widget.Button
    private lateinit var editor: EditText
    private lateinit var gutter: GutterView
    private lateinit var statusTv: TextView
    private var suppress = false
    private var gutterDigits = 0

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

        // The gutter is a custom view that draws its numbers at the
        // baselines of the editor's OWN text layout (see GutterView at
        // the bottom of this file). A gutter that typesets the numbers
        // as its own text assumes a uniform line height, but highlight
        // spans include metric-affecting ones (StyleSpan BOLD), which
        // make the lines containing them taller than the base font
        // metrics — the numbers drifted further and further from the
        // code and ran out partway, while the line counts agreed.
        // GutterView's paint matches the old gutter's look (monospace
        // 13sp, rgb(143,163,184), right-aligned).
        gutter = GutterView(this).apply {
            setPadding(Ui.dp(this@EditorActivity, 6), 0,
                Ui.dp(this@EditorActivity, 8), 0)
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
        gutter.editor = editor
        // Highlight spans and resizes rebuild the editor's layout
        // without going through updateGutter(); keep the gutter in
        // step so it redraws against the fresh line positions.
        editor.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            gutter.invalidate()
        }

        // The gutter stays fixed at the left and the editor scrolls
        // long lines internally (setHorizontallyScrolling(true) above):
        // the row goes DIRECTLY into the vertical scroll view. (Before,
        // the whole row — gutter included — sat inside a
        // HorizontalScrollView: the gutter scrolled away sideways, and
        // inside a horizontal scroll container the editor's effective
        // width could wobble, letting the text layout wrap long lines
        // and render MORE visual lines than the file has — the gutter
        // numbers drifted and ran out partway. With the editor a direct
        // child of the row at WRAP_CONTENT width, it lays out at its
        // own text width and wrapping cannot happen structurally.)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            // The gutter positions its numbers arithmetically from the
            // editor's layout; baseline alignment between the two
            // children would only add an offset of its own.
            isBaselineAligned = false
        }
        row.addView(gutter, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.MATCH_PARENT))
        row.addView(editor, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        val vScroll = ScrollView(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = Ui.dp(this@EditorActivity, Ui.current.radiusPanel).toFloat()
                setColor(Color.rgb(16, 22, 29))
                setStroke(Ui.dp(this@EditorActivity, 1), Ui.BORDER)
            }
        }
        vScroll.addView(row, android.widget.FrameLayout.LayoutParams(
            android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
            android.widget.FrameLayout.LayoutParams.WRAP_CONTENT))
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
        // The spans just applied can change line heights (bold); the
        // gutter must redraw against the rebuilt layout.
        gutter.invalidate()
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
                val raw: String
                if (d.mode == "local") {
                    raw = String(File(d.path).readBytes(), Charsets.UTF_8)
                } else {
                    val all = SessionStore.load(this)
                    val s = all[d.sessionIndex]
                    val fs = createFs(s)
                    try {
                        val tmp = File.createTempFile("edit", ".tmp", cacheDir)
                        FileOutputStream(tmp).use { out -> fs.download(d.path, out) {} }
                        raw = String(tmp.readBytes(), Charsets.UTF_8)
                        tmp.delete()
                    } finally {
                        fs.close()
                    }
                }
                // Normalize line endings to "\n" for the editor.
                // Android's text layout breaks lines on '\r' as well as
                // '\n', so a CRLF file renders MORE visual lines in the
                // EditText than the '\n'-counting gutter produces — the
                // numbers ran out partway and drifted from the file's
                // real lines. With LF-only text the counts always agree.
                // The original ending is remembered and restored on
                // save (both the local write and the remote upload).
                d.eol = when {
                    raw.contains("\r\n") -> "\r\n"
                    raw.contains('\r') -> "\r"
                    else -> "\n"
                }
                d.text = raw.replace("\r\n", "\n").replace('\r', '\n')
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
        // Restore the file's original line ending (see loadDoc). Both
        // the local write and the remote upload below use these bytes,
        // so this one conversion covers both save paths.
        val outText = when (d.eol) {
            "\r\n" -> text.replace("\n", "\r\n")
            "\r" -> text.replace('\n', '\r')
            else -> text
        }
        val bytes = outText.toByteArray(Charsets.UTF_8)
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
        gutter.lineCount = lines
        // Size the gutter to the widest line number so the digits keep
        // clear of the panel's rounded edge however long the file gets
        // (the same digit-based calculation as AndroEditor's editor).
        val digits = lines.toString().length
        if (digits != gutterDigits && gutter.layoutParams != null) {
            gutterDigits = digits
            val lp = gutter.layoutParams as LinearLayout.LayoutParams
            lp.width = (gutter.textWidth(lines.toString()) +
                gutter.paddingLeft + gutter.paddingRight +
                Ui.dp(this, 2)).toInt()
            gutter.layoutParams = lp
        }
        gutter.invalidate()
    }

    private fun scheduleHighlight() {
        highlightTask?.let { handler.removeCallbacks(it) }
        val task = Runnable {
            if (!isFinishing && docs.isNotEmpty()) {
                val selStart = editor.selectionStart
                val selEnd = editor.selectionEnd
                Highlighter.apply(editor.text, cur().lang)
                // Fresh spans can change line heights; redraw the
                // gutter against the rebuilt layout.
                gutter.invalidate()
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

/**
 * Line-number gutter that draws from the editor's own text Layout:
 * each number is placed at the exact baseline the EditText computed
 * for that line. This is necessary because highlight spans include
 * metric-affecting ones (StyleSpan BOLD): a line containing bold text
 * is laid out TALLER than the base font metrics (measured on device:
 * ~65 px against the base 53 px), so a gutter that typesets the
 * numbers as its own text with a uniform line height drifts further
 * and further away from the code and runs out early — while the line
 * COUNTS agree perfectly (TextView.getLineHeight() reports the base
 * paint's height on both sides), which is why count/height
 * diagnostics could not see the bug. Drawing at the layout's
 * baselines makes drift impossible by construction.
 *
 * The view is as tall as the editor (MATCH_PARENT in the row) and
 * shares the row's top with it, and the vertical ScrollView moves
 * both together, so no scroll synchronisation is needed: a line's
 * baseline in gutter coordinates is the editor's paddingTop plus the
 * layout's baseline for that line.
 */
class GutterView(context: android.content.Context) : View(context) {

    /** The editor whose layout supplies the line positions. */
    var editor: EditText? = null

    /** Lines in the current document; drawing stops at the smaller
     *  of this and the editor layout's line count. */
    var lineCount: Int = 0

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE
        textSize = 13f * context.resources.displayMetrics.scaledDensity
        color = Color.rgb(143, 163, 184)
        textAlign = Paint.Align.RIGHT
    }

    /** Width of [s] in this gutter's paint (used by the digit-based
     *  gutter width calculation in updateGutter). */
    fun textWidth(s: String): Float = paint.measureText(s)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val ed = editor ?: return
        val layout = ed.layout ?: return
        val n = minOf(lineCount, layout.lineCount)
        if (n <= 0) return
        val x = (width - paddingRight).toFloat()
        val top = ed.paddingTop
        for (i in 0 until n) {
            canvas.drawText((i + 1).toString(), x,
                (top + layout.getLineBaseline(i)).toFloat(), paint)
        }
    }
}
