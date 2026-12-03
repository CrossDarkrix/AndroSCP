package com.crossdarkrix.androscp

import android.app.Activity
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** App settings: theme, language and the thumbnail toggle. Opened from the ⓘ button. */
class SettingsActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.init(this)
        L.init(this)
        title = L.s("settings_title")
        buildUi()
    }

    private fun sectionHeader(text: String, topPadding: Int): TextView =
        TextView(this).apply {
            this.text = text
            textSize = 15f
            setTextColor(Ui.ACCENT)
            setPadding(0, Ui.dp(this@SettingsActivity, topPadding), 0,
                Ui.dp(this@SettingsActivity, 8))
        }

    private fun optionRow(
        titleText: String,
        descText: String,
        selected: Boolean,
        onClick: () -> Unit
    ): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.panel(this@SettingsActivity, active = selected)
            setPadding(Ui.dp(this@SettingsActivity, 12), Ui.dp(this@SettingsActivity, 10),
                Ui.dp(this@SettingsActivity, 12), Ui.dp(this@SettingsActivity, 10))
        }
        row.addView(TextView(this).apply {
            text = (if (selected) "● " else "○ ") + titleText
            textSize = 14.5f
            setTextColor(Ui.TEXT)
        })
        if (descText.isNotEmpty()) {
            row.addView(TextView(this).apply {
                text = descText
                textSize = 12f
                setTextColor(Ui.TEXT_SUB)
            })
        }
        row.setOnClickListener { onClick() }
        return row
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.windowBackground(this@SettingsActivity)
            setPadding(Ui.dp(this@SettingsActivity, 16), Ui.dp(this@SettingsActivity, 12),
                Ui.dp(this@SettingsActivity, 16), Ui.dp(this@SettingsActivity, 12))
        }

        root.addView(sectionHeader(L.s("theme"), 0))
        val currentTheme = ThemeStore.themeId(this)
        for (theme in Themes.ALL) {
            val selected = theme.id == currentTheme
            root.addView(
                optionRow(theme.label, L.themeDesc(theme.id), selected) {
                    if (!selected) {
                        ThemeStore.setTheme(this, theme.id)
                        Ui.init(this)
                        Ui.themeVersion++
                        recreate()
                    }
                },
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = Ui.dp(this@SettingsActivity, 8)
                })
        }

        root.addView(sectionHeader(L.s("language"), 10))
        val currentLang = ThemeStore.lang(this)
        for ((code, label) in listOf("ja" to "日本語", "en" to "English")) {
            val selected = code == currentLang
            root.addView(
                optionRow(label, "", selected) {
                    if (!selected) {
                        ThemeStore.setLang(this, code)
                        L.init(this)
                        L.version++
                        recreate()
                    }
                },
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = Ui.dp(this@SettingsActivity, 8)
                })
        }

        root.addView(sectionHeader(L.s("display"), 10))
        val thumbsOn = ThemeStore.thumbs(this)
        val thumbRow = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.panel(this@SettingsActivity)
            setPadding(Ui.dp(this@SettingsActivity, 12), Ui.dp(this@SettingsActivity, 10),
                Ui.dp(this@SettingsActivity, 12), Ui.dp(this@SettingsActivity, 10))
        }
        thumbRow.addView(TextView(this).apply {
            text = "${L.s("thumbs_label")}: " + if (thumbsOn) "ON" else "OFF"
            textSize = 14.5f
            setTextColor(Ui.TEXT)
        })
        thumbRow.addView(TextView(this).apply {
            text = L.s("thumbs_desc")
            textSize = 12f
            setTextColor(Ui.TEXT_SUB)
        })
        thumbRow.setOnClickListener {
            ThemeStore.setThumbs(this, !thumbsOn)
            Thumbs.enabled = !thumbsOn
            recreate()
        }
        root.addView(thumbRow)

        val hiddenOn = ThemeStore.showHidden(this)
        val hiddenRow = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.panel(this@SettingsActivity)
            setPadding(Ui.dp(this@SettingsActivity, 12), Ui.dp(this@SettingsActivity, 10),
                Ui.dp(this@SettingsActivity, 12), Ui.dp(this@SettingsActivity, 10))
        }
        hiddenRow.addView(TextView(this).apply {
            text = "${L.s("hidden_label")}: " + if (hiddenOn) "ON" else "OFF"
            textSize = 14.5f
            setTextColor(Ui.TEXT)
        })
        hiddenRow.addView(TextView(this).apply {
            text = L.s("hidden_desc")
            textSize = 12f
            setTextColor(Ui.TEXT_SUB)
        })
        hiddenRow.setOnClickListener {
            ThemeStore.setShowHidden(this, !hiddenOn)
            recreate()
        }
        root.addView(hiddenRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(this@SettingsActivity, 8)
        })

        val diagBtn = Ui.toolButton(this, L.s("diag_view")) {
            startActivity(android.content.Intent(this, DiagActivity::class.java))
        }
        root.addView(diagBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(this@SettingsActivity, 14)
        })

        root.addView(TextView(this).apply {
            text = "AndroSCP v0.7.7"
            textSize = 11f
            setTextColor(Ui.TEXT_SUB)
            setPadding(0, Ui.dp(this@SettingsActivity, 16), 0, 0)
        })
        // The column is taller than short screens, so it lives inside a
        // ScrollView; window insets land on the scroll container.
        val scroll = ScrollView(this).apply {
            background = Ui.windowBackground(this@SettingsActivity)
            addView(root, android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT))
        }
        Ui.applyInsets(scroll)
        setContentView(scroll)
    }
}
