package com.crossdarkrix.androscp

import android.content.Context
import android.graphics.Color

/** A full colour/shape scheme. The whole UI reads these through Ui. */
data class ThemeDef(
    val id: String,
    val label: String,
    val desc: String,
    val bgTop: Int,
    val bgBottom: Int,
    val surface: Int,
    val surfaceBtn: Int,
    val border: Int,
    val accent: Int,
    val onAccent: Int,
    val text: Int,
    val textSub: Int,
    val selection: Int,
    val radiusPanel: Int,
    val radiusBtn: Int
)

object Themes {
    val FLAT = ThemeDef(
        "flat", "フラット", "ソリッドで統一感のあるデザイン（v0.3〜）",
        Color.rgb(13, 18, 24), Color.rgb(13, 18, 24),
        Color.rgb(22, 29, 38), Color.rgb(29, 38, 50), Color.rgb(38, 49, 63),
        Color.rgb(46, 204, 113), Color.rgb(6, 32, 20),
        Color.rgb(240, 244, 248), Color.rgb(170, 185, 200),
        Color.argb(120, 30, 120, 200), 14, 10)

    val GLASS = ThemeDef(
        "glass", "すりガラス風", "半透明パネル＋グラデーション（v0.2 風）",
        Color.rgb(23, 42, 58), Color.rgb(10, 17, 26),
        Color.argb(26, 255, 255, 255), Color.argb(30, 255, 255, 255),
        Color.argb(50, 255, 255, 255),
        Color.rgb(46, 204, 113), Color.rgb(6, 32, 20),
        Color.rgb(240, 244, 248), Color.rgb(170, 185, 200),
        Color.argb(140, 30, 120, 200), 18, 10)

    val MATERIAL = ThemeDef(
        "material", "マテリアル", "Material 風：濃いグレー＋紫アクセント、丸いボタン",
        Color.rgb(18, 18, 18), Color.rgb(18, 18, 18),
        Color.rgb(30, 30, 30), Color.rgb(48, 48, 48), Color.rgb(62, 62, 62),
        Color.rgb(187, 134, 252), Color.rgb(30, 10, 50),
        Color.rgb(245, 245, 245), Color.rgb(176, 176, 176),
        Color.argb(110, 187, 134, 252), 16, 24)

    val WINDOWS = ThemeDef(
        "windows", "Windows 風", "WinSCP/Explorer 風：青アクセント、角は小さめ",
        Color.rgb(32, 32, 32), Color.rgb(32, 32, 32),
        Color.rgb(43, 43, 43), Color.rgb(56, 56, 56), Color.rgb(74, 74, 74),
        Color.rgb(76, 194, 255), Color.rgb(4, 30, 46),
        Color.rgb(255, 255, 255), Color.rgb(205, 205, 205),
        Color.argb(150, 0, 95, 184), 6, 4)

    val MAC = ThemeDef(
        "mac", "Mac 風", "Finder 風：明るいグレー＋白パネル、青アクセント",
        Color.rgb(245, 245, 247), Color.rgb(245, 245, 247),
        Color.rgb(255, 255, 255), Color.rgb(233, 233, 238), Color.rgb(208, 208, 213),
        Color.rgb(0, 113, 227), Color.rgb(255, 255, 255),
        Color.rgb(29, 29, 31), Color.rgb(108, 108, 112),
        Color.argb(80, 0, 113, 227), 12, 8)

    val ALL = listOf(FLAT, GLASS, MATERIAL, WINDOWS, MAC)

    fun byId(id: String?): ThemeDef = ALL.firstOrNull { it.id == id } ?: FLAT
}

/** Persisted app settings (theme + thumbnail toggle). */
object ThemeStore {
    private const val PREFS = "androscp_settings"

    fun themeId(ctx: Context): String =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("theme", "flat") ?: "flat"

    fun setTheme(ctx: Context, id: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString("theme", id).apply()
    }

    fun thumbs(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean("thumbs", true)

    fun setThumbs(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean("thumbs", on).apply()
    }

    /** Dot-prefixed files/folders stay hidden unless turned on:
     *  hidden system folders (e.g. .Trash) have crashed even WinSCP,
     *  so they are not listed by default. */
    fun showHidden(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean("hidden", false)

    fun setShowHidden(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean("hidden", on).apply()
    }

    fun lang(ctx: Context): String =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("lang", "ja") ?: "ja"

    fun setLang(ctx: Context, value: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString("lang", value).apply()
    }
}
