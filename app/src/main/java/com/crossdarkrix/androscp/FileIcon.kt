package com.crossdarkrix.androscp

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Explorer-style file icons drawn at runtime:
 * folder shape for directories, a dark "{}" badge for scripts/code,
 * and document pages with the extension (or MD) printed in the middle.
 */
object FileIcon {
    private const val SIZE = 108
    private val cache = HashMap<String, Bitmap>()

    private val CODE_EXT = setOf(
        "kt", "kts", "java", "c", "h", "cpp", "cc", "cxx", "hpp", "go", "rs",
        "swift")
    private val SCRIPT_EXT = setOf(
        "py", "js", "ts", "sh", "bash", "zsh", "rb", "pl", "php",
        "json", "jsonc", "json5")
    private val MARKUP_EXT = setOf("html", "htm", "xml", "xhtml")
    private val IMAGE_EXT = setOf(
        "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "svg")
    private val VIDEO_EXT = setOf("mp4", "mkv", "avi", "mov", "webm")
    private val AUDIO_EXT = setOf("mp3", "wav", "flac", "ogg", "m4a", "aac")
    private val ARCHIVE_EXT = setOf("zip", "tar", "gz", "7z", "rar", "xz", "bz2")
    private val TEXT_EXT = setOf("txt", "log", "text", "csv", "tsv")

    /** Extensions with a dedicated drawn icon; anything else (or no
     *  extension at all) falls back to the user's unknown-file artwork. */
    private val KNOWN_EXT = CODE_EXT + SCRIPT_EXT + MARKUP_EXT + IMAGE_EXT +
        VIDEO_EXT + AUDIO_EXT + ARCHIVE_EXT + TEXT_EXT +
        setOf("md", "markdown", "pdf", "apk")

    fun get(ctx: Context, name: String, isDir: Boolean): Bitmap {
        val ext = name.substringAfterLast('.', "").lowercase()
        val key = when {
            isDir -> "folder"
            ext in IMAGE_EXT -> "userimg"
            ext in VIDEO_EXT -> "uservideo"
            ext in AUDIO_EXT -> "useraudio"
            ext in ARCHIVE_EXT -> "userarchive"
            ext == "pdf" -> "userpdf"
            ext == "apk" -> "userapk"
            ext in TEXT_EXT -> "usertext"
            ext in SCRIPT_EXT -> "userscript"
            ext in CODE_EXT -> "usercode"
            ext in MARKUP_EXT -> "usercode"
            ext == "md" || ext == "markdown" -> "usermd"
            ext !in KNOWN_EXT -> "userfile"
            else -> "ext:$ext"
        }
        return cache.getOrPut(key) {
            // All file-type artwork is the user's own; the drawn icons
            // below survive only as a decode-failure fallback.
            val res = when (key) {
                "userimg" -> R.drawable.user_image_icon
                "uservideo" -> R.drawable.user_video_icon
                "useraudio" -> R.drawable.user_audio_icon
                "userarchive" -> R.drawable.user_archive_icon
                "userpdf" -> R.drawable.user_pdf_icon
                "userapk" -> R.drawable.user_apk_icon
                "usertext" -> R.drawable.user_text_icon
                "userscript" -> R.drawable.user_script_icon
                "usercode" -> R.drawable.user_code_icon
                "usermd" -> R.drawable.user_md_icon
                "userfile" -> R.drawable.user_unknown_icon
                else -> 0
            }
            if (res != 0) {
                BitmapFactory.decodeResource(ctx.resources, res) ?: draw(key, ext)
            } else {
                draw(key, ext)
            }
        }
    }

    private fun draw(key: String, ext: String): Bitmap {
        val bmp = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        when {
            key == "folder" -> drawFolder(c, p)
            key == "code" -> drawPage(c, p, dark = true, label = "{}", labelColor = Color.rgb(74, 222, 128), labelSize = 40f)
            key == "markup" -> drawPage(c, p, dark = true, label = "</>", labelColor = Color.rgb(156, 220, 254), labelSize = 30f)
            key.startsWith("md:") -> drawPage(c, p, dark = false, label = "MD", labelColor = Color.rgb(30, 111, 184), labelSize = 38f)
            key == "plain" -> drawPage(c, p, dark = false, label = "", labelColor = Color.GRAY, labelSize = 30f)
            else -> {
                val color = when (ext) {
                    in IMAGE_EXT -> Color.rgb(0, 137, 123)
                    in VIDEO_EXT -> Color.rgb(106, 27, 154)
                    in AUDIO_EXT -> Color.rgb(194, 24, 91)
                    in ARCHIVE_EXT -> Color.rgb(109, 76, 65)
                    "pdf" -> Color.rgb(198, 40, 40)
                    "apk" -> Color.rgb(104, 159, 56)
                    else -> Color.rgb(69, 90, 100)
                }
                val label = ext.uppercase().take(4)
                drawPage(c, p, dark = false, label = label, labelColor = color, labelSize = 30f)
            }
        }
        return bmp
    }

    private fun drawFolder(c: Canvas, p: Paint) {
        // back panel with tab
        p.color = Color.rgb(217, 164, 65)
        val back = Path().apply {
            moveTo(10f, 30f)
            lineTo(42f, 30f)
            lineTo(52f, 42f)
            lineTo(98f, 42f)
            lineTo(98f, 88f)
            lineTo(10f, 88f)
            close()
        }
        c.drawPath(back, p)
        // front panel
        p.color = Color.rgb(242, 193, 78)
        c.drawRoundRect(RectF(6f, 48f, 102f, 94f), 8f, 8f, p)
        p.color = Color.rgb(255, 213, 110)
        c.drawRoundRect(RectF(6f, 48f, 102f, 60f), 8f, 8f, p)
    }

    private fun drawPage(c: Canvas, p: Paint, dark: Boolean, label: String, labelColor: Int, labelSize: Float) {
        p.color = if (dark) Color.rgb(31, 42, 55) else Color.rgb(237, 242, 247)
        c.drawRoundRect(RectF(28f, 8f, 84f, 100f), 9f, 9f, p)
        // dog-ear fold
        p.color = if (dark) Color.rgb(55, 71, 90) else Color.rgb(207, 216, 226)
        val fold = Path().apply {
            moveTo(62f, 8f)
            lineTo(84f, 30f)
            lineTo(62f, 30f)
            close()
        }
        c.drawPath(fold, p)
        if (label.isNotEmpty()) {
            p.color = labelColor
            p.typeface = android.graphics.Typeface.create(
                android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD)
            p.textAlign = Paint.Align.CENTER
            var size = labelSize
            p.textSize = size
            val w = p.measureText(label)
            val maxW = 50f
            if (w > maxW) {
                size *= maxW / w
                p.textSize = size
            }
            c.drawText(label, 56f, 66f, p)
        }
    }
}

/** One file row: type icon (or photo thumbnail) + two-line text. */
class FileRow(ctx: Context) : LinearLayout(ctx) {
    private val iconView = ImageView(ctx)
    private val textView = TextView(ctx)

    /** The icon slot; Thumbs tags and fills it for image files. */
    val thumbView: ImageView get() = iconView

    init {
        orientation = HORIZONTAL
        gravity = android.view.Gravity.CENTER_VERTICAL
        val pad = Ui.dp(ctx, 8)
        setPadding(pad, Ui.dp(ctx, 6), pad, Ui.dp(ctx, 6))
        val iconSize = Ui.dp(ctx, 40)
        iconView.layoutParams = LayoutParams(iconSize, iconSize).apply {
            marginEnd = Ui.dp(ctx, 10)
        }
        textView.textSize = 13.5f
        textView.setTextColor(Ui.TEXT)
        addView(iconView)
        addView(textView)
    }

    fun bind(icon: Bitmap, title: String, detail: String, selected: Boolean) {
        iconView.tag = null
        iconView.setImageBitmap(icon)
        textView.text = "$title\n$detail"
        setBackgroundColor(if (selected) Ui.SELECTION else Color.TRANSPARENT)
    }
}

/** One row of the tree view: twisty + icon + name, indented by depth. */
class TreeRow(ctx: Context) : LinearLayout(ctx) {
    private val twisty = TextView(ctx)
    private val iconView = ImageView(ctx)
    private val textView = TextView(ctx)

    val thumbView: ImageView get() = iconView

    init {
        orientation = HORIZONTAL
        gravity = android.view.Gravity.CENTER_VERTICAL
        setPadding(Ui.dp(ctx, 4), Ui.dp(ctx, 5), Ui.dp(ctx, 8), Ui.dp(ctx, 5))
        twisty.layoutParams = LayoutParams(Ui.dp(ctx, 20), LayoutParams.WRAP_CONTENT)
        twisty.textSize = 11f
        twisty.setTextColor(Ui.TEXT_SUB)
        twisty.gravity = android.view.Gravity.CENTER
        val iconSize = Ui.dp(ctx, 34)
        iconView.layoutParams = LayoutParams(iconSize, iconSize).apply {
            marginEnd = Ui.dp(ctx, 8)
        }
        textView.textSize = 13f
        textView.setTextColor(Ui.TEXT)
        addView(twisty)
        addView(iconView)
        addView(textView)
    }

    fun bind(
        twistyText: String,
        icon: Bitmap,
        title: String,
        detail: String,
        selected: Boolean,
        depth: Int,
        ctx: Context
    ) {
        iconView.tag = null
        twisty.text = twistyText
        iconView.setImageBitmap(icon)
        textView.text = if (detail.isEmpty()) title else "$title\n$detail"
        setPadding(Ui.dp(ctx, 4 + depth * 16), Ui.dp(ctx, 5),
            Ui.dp(ctx, 8), Ui.dp(ctx, 5))
        setBackgroundColor(if (selected) Ui.SELECTION else Color.TRANSPARENT)
    }
}
