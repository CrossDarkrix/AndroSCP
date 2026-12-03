package com.crossdarkrix.androscp

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.ImageButton
import android.widget.TextView

/**
 * Shared styling. Every colour and corner radius comes from the active
 * ThemeDef (see Theme.kt); activities call Ui.init() in onCreate and
 * recreate() when Ui.themeVersion changes.
 */
object Ui {
    var current: ThemeDef = Themes.FLAT
    var themeVersion = 0

    val ACCENT: Int get() = current.accent
    val TEXT: Int get() = current.text
    val TEXT_SUB: Int get() = current.textSub
    val SELECTION: Int get() = current.selection
    val SURFACE: Int get() = current.surface
    val SURFACE_BTN: Int get() = current.surfaceBtn
    val BORDER: Int get() = current.border

    fun init(ctx: Context) {
        current = Themes.byId(ThemeStore.themeId(ctx))
    }

    fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()

    /** Edge-to-edge fix: pad the root view by the system bars. */
    fun applyInsets(root: View) {
        root.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val sb = insets.getInsets(WindowInsets.Type.systemBars())
                v.setPadding(sb.left, sb.top, sb.right, sb.bottom)
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(
                    insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            insets
        }
        root.requestApplyInsets()
    }

    fun windowBackground(ctx: Context): GradientDrawable {
        // NOTE: inside Drawable.apply blocks, unqualified `current` resolves to
        // Drawable.getCurrent() — always go through a local or this@Ui there.
        val th = current
        return if (th.bgTop != th.bgBottom) {
            GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(th.bgTop, th.bgBottom))
        } else {
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(th.bgTop)
            }
        }
    }

    fun panel(ctx: Context, active: Boolean = false): GradientDrawable {
        val th = current
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(ctx, th.radiusPanel).toFloat()
            setColor(th.surface)
            setStroke(dp(ctx, 1), if (active) th.accent else th.border)
        }
    }

    fun chip(ctx: Context, text: String): TextView = TextView(ctx).apply {
        val th = current
        this.text = text
        textSize = 12.5f
        setTextColor(th.text)
        setPadding(dp(ctx, 10), dp(ctx, 5), dp(ctx, 10), dp(ctx, 5))
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(ctx, th.radiusBtn).toFloat()
            setColor(th.surfaceBtn)
        }
    }

    /** The one button style used across the whole app. */
    fun toolButton(ctx: Context, label: String, tip: String? = null, fn: () -> Unit): Button =
        Button(ctx).apply {
            text = label
            textSize = 12f
            setTextColor(current.text)
            isAllCaps = false
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            setPadding(dp(ctx, 4), dp(ctx, 10), dp(ctx, 4), dp(ctx, 10))
            if (tip != null) {
                tooltipText = tip
                contentDescription = tip
            }
            val th = current
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(ctx, th.radiusBtn).toFloat()
                setColor(th.surfaceBtn)
            }
            setOnClickListener { fn() }
        }

    /** Icon-only button in the same style; the hint shows on long-press. */
    fun iconButton(ctx: Context, icon: String, tip: String, fn: () -> Unit): ImageButton =
        ImageButton(ctx).apply {
            setImageBitmap(Icons.get(ctx, icon, current.text))
            tooltipText = tip
            contentDescription = tip
            setPadding(dp(ctx, 9), dp(ctx, 7), dp(ctx, 9), dp(ctx, 7))
            val th = current
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(ctx, th.radiusBtn).toFloat()
                setColor(th.surfaceBtn)
            }
            setOnClickListener { fn() }
        }

    fun primaryButton(ctx: Context, label: String, fn: () -> Unit): Button =
        Button(ctx).apply {
            text = label
            textSize = 12.5f
            setTextColor(current.onAccent)
            isAllCaps = false
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            setPadding(dp(ctx, 12), dp(ctx, 10), dp(ctx, 12), dp(ctx, 10))
            val th = current
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(ctx, th.radiusBtn).toFloat()
                setColor(th.accent)
            }
            setOnClickListener { fn() }
        }

    @Suppress("unused")
    private val unused = Color.TRANSPARENT
}
