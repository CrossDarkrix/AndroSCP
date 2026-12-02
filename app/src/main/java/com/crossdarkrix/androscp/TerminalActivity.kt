package com.crossdarkrix.androscp

import android.app.Activity
import android.graphics.Typeface
import android.os.Bundle
import android.view.inputmethod.EditorInfo
import android.widget.EditText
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
    private val history = mutableListOf<String>()
    private var histIdx = -1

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
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.windowBackground(this@TerminalActivity)
            setPadding(Ui.dp(this@TerminalActivity, 10), Ui.dp(this@TerminalActivity, 8),
                Ui.dp(this@TerminalActivity, 10), Ui.dp(this@TerminalActivity, 8))
        }
        Ui.applyInsets(root)

        statusTv = TextView(this).apply {
            textSize = 12.5f
            setTextColor(Ui.TEXT_SUB)
            text = L.s("connecting")
        }
        root.addView(statusTv)

        outTv = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 12.5f
            setTextColor(Ui.TEXT)
            setTextIsSelectable(true)
            setPadding(Ui.dp(this@TerminalActivity, 8), Ui.dp(this@TerminalActivity, 8),
                Ui.dp(this@TerminalActivity, 8), Ui.dp(this@TerminalActivity, 8))
        }
        scroll = ScrollView(this).apply {
            background = Ui.panel(this@TerminalActivity)
            addView(outTv)
        }
        root.addView(scroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply {
            topMargin = Ui.dp(this@TerminalActivity, 6)
            bottomMargin = Ui.dp(this@TerminalActivity, 6)
        })

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        cmdEt = EditText(this).apply {
            hint = L.s("cmd_hint")
            setSingleLine(true)
            typeface = Typeface.MONOSPACE
            textSize = 13f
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
        row.addView(cmdEt, LinearLayout.LayoutParams(0,
            LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val upBtn = Ui.toolButton(this, "▲") { historyStep(-1) }
        row.addView(upBtn, LinearLayout.LayoutParams(
            Ui.dp(this, 40), Ui.dp(this, 44)).apply {
            marginStart = Ui.dp(this@TerminalActivity, 4)
        })
        val downBtn = Ui.toolButton(this, "▼") { historyStep(1) }
        row.addView(downBtn, LinearLayout.LayoutParams(
            Ui.dp(this, 40), Ui.dp(this, 44)).apply {
            marginStart = Ui.dp(this@TerminalActivity, 4)
        })
        val runBtn = Ui.primaryButton(this, L.s("run")) { runFromInput() }
        row.addView(runBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            marginStart = Ui.dp(this@TerminalActivity, 4)
        })
        root.addView(row)
        setContentView(root)
    }

    private fun connect() {
        io.execute {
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
            append("$ $cmd\n${L.s("term_not_connected")}\n")
            return
        }
        append("$ $cmd\n")
        io.execute {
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
        io.execute {
            try {
                f?.close()
            } catch (e: Exception) {
            }
        }
        io.shutdown()
    }
}
