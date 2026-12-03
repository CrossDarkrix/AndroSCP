package com.crossdarkrix.androscp

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Full-screen diagnostic log viewer. Opened automatically after an
 *  abnormal exit, or any time from the settings screen. */
class DiagActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.init(this)
        L.init(this)
        val auto = intent.getBooleanExtra("auto", false)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.windowBackground(this@DiagActivity)
            setPadding(Ui.dp(this@DiagActivity, 12), Ui.dp(this@DiagActivity, 10),
                Ui.dp(this@DiagActivity, 12), Ui.dp(this@DiagActivity, 10))
        }
        Ui.applyInsets(root)

        val title = TextView(this).apply {
            text = L.s("diag_title")
            textSize = 17f
            setTextColor(Ui.TEXT)
        }
        root.addView(title)

        if (auto) {
            val note = TextView(this).apply {
                text = L.s("diag_abnormal")
                textSize = 13f
                setTextColor(Ui.ACCENT)
                setPadding(0, Ui.dp(this@DiagActivity, 6), 0, 0)
            }
            root.addView(note)
        }

        val logText = Diag.readLog()
        val body = TextView(this).apply {
            text = logText.ifBlank { "(empty)" }
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(Ui.TEXT)
            setTextIsSelectable(true)
            setPadding(0, Ui.dp(this@DiagActivity, 8), 0, 0)
        }
        val scroll = ScrollView(this)
        scroll.addView(body)
        root.addView(scroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        // Jump to the newest lines.
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val copyBtn = Ui.toolButton(this, L.s("diag_copy")) {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("AndroSCP diag", logText))
            Toast.makeText(this, L.s("diag_copied"), Toast.LENGTH_SHORT).show()
        }
        row.addView(copyBtn, LinearLayout.LayoutParams(0,
            LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val closeBtn = Ui.toolButton(this, L.s("close")) { finish() }
        val lp = LinearLayout.LayoutParams(0,
            LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        lp.leftMargin = Ui.dp(this, 8)
        row.addView(closeBtn, lp)
        root.addView(row)

        setContentView(root)
    }
}
