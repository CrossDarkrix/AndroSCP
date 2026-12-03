package com.crossdarkrix.androscp

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.Executors

/**
 * A dedicated SSH terminal tab: a scrolling output view with a command
 * line at the bottom and up/down command history. One connection,
 * kept open while the screen is alive.
 */
class TerminalActivity : Activity() {
    private lateinit var session: Session
    private var fs: RemoteFs? = null
    private var exec: SshExec? = null

    private lateinit var outTv: TextView
    private lateinit var scroll: ScrollView
    private lateinit var cmdEt: EditText
    private lateinit var statusTv: TextView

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
    private val history = mutableListOf<String>()
    private var histIdx = -1

    // Termux-style one-shot modifiers for the extra keys row.
    private var ctrlArmed = false
    private var altArmed = false
    private var transforming = false
    private var pendingTransform = false
    private var pendingPos = 0
    private lateinit var ctrlBtn: Button
    private lateinit var altBtn: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.init(this)
        L.init(this)
        val idx = intent.getIntExtra("sessionIndex", -1)
        val all = SessionStore.load(this)
        if (idx < 0 || idx >= all.size) {
            finish()
            return
        }
        session = all[idx]
        title = "${L.s("terminal_title")} - ${session.name}"
        buildUi()
        connect()
    }

    private fun buildUi() {
        // Termux style: true black background, monospace, green accents,
        // and an extra keys row above the command line.
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ColorDrawable(TERM_BG)
            setPadding(Ui.dp(this@TerminalActivity, 10), Ui.dp(this@TerminalActivity, 8),
                Ui.dp(this@TerminalActivity, 10), Ui.dp(this@TerminalActivity, 8))
        }
        Ui.applyInsets(root)

        statusTv = TextView(this).apply {
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextColor(TERM_DIM)
            text = L.s("connecting")
        }
        root.addView(statusTv)

        outTv = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 12.5f
            setTextColor(TERM_FG)
            setTextIsSelectable(true)
            setPadding(Ui.dp(this@TerminalActivity, 4), Ui.dp(this@TerminalActivity, 8),
                Ui.dp(this@TerminalActivity, 4), Ui.dp(this@TerminalActivity, 8))
        }
        scroll = ScrollView(this).apply {
            addView(outTv)
        }
        root.addView(scroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply {
            topMargin = Ui.dp(this@TerminalActivity, 4)
            bottomMargin = Ui.dp(this@TerminalActivity, 4)
        })

        // Extra keys row (Termux-like).
        val keysRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val keysScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(keysRow)
        }
        fun addKey(label: String, w: Int = 44, fn: () -> Unit): Button {
            val b = keyButton(label, fn)
            keysRow.addView(b, LinearLayout.LayoutParams(
                Ui.dp(this, w), Ui.dp(this, 36)).apply {
                marginEnd = Ui.dp(this@TerminalActivity, 4)
            })
            return b
        }
        addKey("ESC") { insertText("\u001B") }
        addKey("TAB") { insertText("\t") }
        ctrlBtn = addKey("CTRL", 52) { ctrlArmed = !ctrlArmed; refreshModButtons() }
        altBtn = addKey("ALT", 48) { altArmed = !altArmed; refreshModButtons() }
        addKey("▲") { historyStep(-1) }
        addKey("▼") { historyStep(1) }
        addKey("◀") { moveCursor(-1) }
        addKey("▶") { moveCursor(1) }
        addKey("/") { insertText("/") }
        addKey("|") { insertText("|") }
        addKey("~") { insertText("~") }
        addKey("-") { insertText("-") }
        addKey("_") { insertText("_") }
        addKey("=") { insertText("=") }
        root.addView(keysScroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = Ui.dp(this@TerminalActivity, 6)
        })

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val prompt = TextView(this).apply {
            text = "$"
            textSize = 14f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(TERM_GREEN)
            setPadding(0, Ui.dp(this@TerminalActivity, 10), Ui.dp(this@TerminalActivity, 6), 0)
        }
        row.addView(prompt)
        cmdEt = EditText(this).apply {
            hint = L.s("cmd_hint")
            setSingleLine(true)
            typeface = Typeface.MONOSPACE
            textSize = 13f
            setTextColor(TERM_FG)
            setHintTextColor(TERM_DIM)
            background = ColorDrawable(TERM_INPUT_BG)
            setPadding(Ui.dp(this@TerminalActivity, 8), Ui.dp(this@TerminalActivity, 8),
                Ui.dp(this@TerminalActivity, 8), Ui.dp(this@TerminalActivity, 8))
            imeOptions = EditorInfo.IME_ACTION_SEND
        }
        cmdEt.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                runFromInput()
                true
            } else {
                false
            }
        }
        cmdEt.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (!transforming && count == 1 && (ctrlArmed || altArmed)) {
                    pendingTransform = true
                    pendingPos = start
                }
            }
            override fun afterTextChanged(e: Editable?) {
                if (transforming || !pendingTransform || e == null) return
                pendingTransform = false
                transforming = true
                var pos = pendingPos
                if (altArmed && pos < e.length) {
                    e.insert(pos, "\u001B")
                    pos++
                }
                if (ctrlArmed && pos < e.length) {
                    val ch = e[pos]
                    val ctrl: Char? = when {
                        ch in 'a'..'z' -> (ch.code - 'a'.code + 1).toChar()
                        ch in 'A'..'Z' -> (ch.code - 'A'.code + 1).toChar()
                        ch == '@' || ch == ' ' -> 0.toChar()
                        ch == '[' -> 27.toChar()
                        ch == '\\' -> 28.toChar()
                        ch == ']' -> 29.toChar()
                        ch == '^' -> 30.toChar()
                        ch == '_' -> 31.toChar()
                        else -> null
                    }
                    if (ctrl != null) e.replace(pos, pos + 1, ctrl.toString())
                }
                transforming = false
                ctrlArmed = false
                altArmed = false
                refreshModButtons()
            }
        })
        row.addView(cmdEt, LinearLayout.LayoutParams(0,
            LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val runBtn = Ui.primaryButton(this, L.s("run")) { runFromInput() }
        row.addView(runBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            marginStart = Ui.dp(this@TerminalActivity, 6)
        })
        root.addView(row)
        setContentView(root)
    }

    private fun keyButton(label: String, fn: () -> Unit): Button = Button(this).apply {
        text = label
        textSize = 11f
        typeface = Typeface.MONOSPACE
        setTextColor(TERM_FG)
        isAllCaps = false
        minWidth = 0
        minimumWidth = 0
        minHeight = 0
        minimumHeight = 0
        setPadding(Ui.dp(this@TerminalActivity, 4), Ui.dp(this@TerminalActivity, 4),
            Ui.dp(this@TerminalActivity, 4), Ui.dp(this@TerminalActivity, 4))
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = Ui.dp(this@TerminalActivity, 6).toFloat()
            setColor(TERM_KEY)
        }
        setOnClickListener { fn() }
    }

    private fun refreshModButtons() {
        for ((btn, armed) in listOf(ctrlBtn to ctrlArmed, altBtn to altArmed)) {
            btn.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = Ui.dp(this@TerminalActivity, 6).toFloat()
                setColor(if (armed) TERM_KEY_ARMED else TERM_KEY)
            }
            btn.setTextColor(if (armed) TERM_GREEN else TERM_FG)
        }
    }

    private fun insertText(t: String) {
        val e = cmdEt.text ?: return
        val pos = cmdEt.selectionStart.coerceIn(0, e.length)
        e.insert(pos, t)
        cmdEt.requestFocus()
    }

    private fun moveCursor(d: Int) {
        val len = cmdEt.text?.length ?: 0
        val pos = (cmdEt.selectionStart + d).coerceIn(0, len)
        cmdEt.setSelection(pos)
        cmdEt.requestFocus()
    }

    private fun connect() {
        ioExec {
            try {
                val f = createFs(session)
                fs = f
                exec = f as? SshExec
                runOnUiThread {
                    statusTv.text =
                        "${L.s("connected")}: ${session.user}@${session.host}:${session.port}"
                    append("${L.s("terminal_title")}: ${session.name}\n")
                }
            } catch (e: Exception) {
                runOnUiThread {
                    statusTv.text = "${L.s("conn_error")}: ${e.message}"
                    append("${L.s("conn_error")}: ${e.message}\n")
                }
            }
        }
    }

    private fun append(text: String) {
        outTv.append(text)
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    /** Command echo, Termux-style: the "$ cmd" line in green. */
    private fun appendCmd(cmd: String) {
        val sb = SpannableStringBuilder()
        sb.append("$ $cmd")
        sb.setSpan(ForegroundColorSpan(TERM_GREEN), 0, sb.length,
            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.append("\n")
        outTv.append(sb)
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun runFromInput() {
        val cmd = cmdEt.text.toString()
        if (cmd.isBlank()) return
        cmdEt.setText("")
        if (history.lastOrNull() != cmd) history.add(cmd)
        histIdx = history.size
        runCommand(cmd)
    }

    private fun runCommand(cmd: String) {
        val ex = exec
        if (ex == null) {
            appendCmd(cmd)
            append("${L.s("term_not_connected")}\n")
            return
        }
        appendCmd(cmd)
        ioExec {
            val result = try {
                ex.exec(cmd)
            } catch (e: Exception) {
                "${L.s("error_word")}: ${e.message}"
            }
            runOnUiThread {
                append(if (result.endsWith("\n") || result.isEmpty()) result else "$result\n")
            }
        }
    }

    private fun historyStep(dir: Int) {
        if (history.isEmpty()) return
        histIdx = (histIdx + dir).coerceIn(0, history.size)
        val text = if (histIdx < history.size) history[histIdx] else ""
        cmdEt.setText(text)
        cmdEt.setSelection(cmdEt.text.length)
    }

    override fun onDestroy() {
        super.onDestroy()
        val f = fs
        ioExec {
            try {
                f?.close()
            } catch (e: Exception) {
            }
        }
        io.shutdown()
    }

    companion object {
        private val TERM_BG = Color.BLACK
        private val TERM_FG = Color.rgb(224, 224, 224)
        private val TERM_GREEN = Color.rgb(72, 199, 116)
        private val TERM_DIM = Color.rgb(150, 150, 150)
        private val TERM_KEY = Color.rgb(26, 26, 26)
        private val TERM_KEY_ARMED = Color.rgb(16, 68, 40)
        private val TERM_INPUT_BG = Color.rgb(18, 18, 18)
    }
}
