package com.crossdarkrix.androscp

import android.graphics.Color
import android.graphics.Typeface
import android.text.Editable
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan

enum class Lang(val label: String) {
    PYTHON("Python"), CPP("C/C++"), KOTLIN("Kotlin"), JAVA("Java"),
    BASH("Bash"), MARKDOWN("Markdown"), HTML("HTML/XML"), PLAIN("テキスト")
}

fun langFor(name: String): Lang =
    when (name.substringAfterLast('.', "").lowercase()) {
        "py" -> Lang.PYTHON
        "cpp", "cc", "cxx", "c", "h", "hpp", "hh", "hxx" -> Lang.CPP
        "kt", "kts" -> Lang.KOTLIN
        "java" -> Lang.JAVA
        "sh", "bash", "zsh" -> Lang.BASH
        "md", "markdown" -> Lang.MARKDOWN
        "html", "htm", "xml", "xhtml" -> Lang.HTML
        else -> Lang.PLAIN
    }

/** Small regex-based syntax highlighter (VS Code Dark+ inspired palette). */
object Highlighter {
    private val KEYWORD = Color.rgb(197, 134, 192)
    private val TYPE = Color.rgb(78, 201, 176)
    private val STRING = Color.rgb(206, 145, 120)
    private val COMMENT = Color.rgb(106, 153, 85)
    private val NUMBER = Color.rgb(181, 206, 168)
    private val TAG = Color.rgb(86, 156, 214)
    private val ATTR = Color.rgb(156, 220, 254)
    private val HEAD = Color.rgb(220, 220, 170)

    private const val MAX_HIGHLIGHT = 300_000

    private val PY_KW = listOf(
        "False", "None", "True", "and", "as", "assert", "async", "await",
        "break", "class", "continue", "def", "del", "elif", "else", "except",
        "finally", "for", "from", "global", "if", "import", "in", "is",
        "lambda", "nonlocal", "not", "or", "pass", "raise", "return", "try",
        "while", "with", "yield", "print", "self")
    private val CPP_KW = listOf(
        "auto", "bool", "break", "case", "catch", "char", "class", "const",
        "constexpr", "continue", "default", "delete", "do", "double", "else",
        "enum", "explicit", "extern", "false", "float", "for", "friend",
        "goto", "if", "inline", "int", "long", "mutable", "namespace", "new",
        "noexcept", "nullptr", "operator", "private", "protected", "public",
        "register", "return", "short", "signed", "sizeof", "static",
        "static_cast", "struct", "switch", "template", "this", "throw",
        "true", "try", "typedef", "typename", "union", "unsigned", "using",
        "virtual", "void", "volatile", "while", "override", "final",
        "uint8_t", "uint16_t", "uint32_t", "uint64_t", "size_t", "std")
    private val KT_KW = listOf(
        "as", "break", "class", "continue", "do", "else", "false", "for",
        "fun", "if", "in", "interface", "is", "null", "object", "package",
        "return", "super", "this", "throw", "true", "try", "typealias",
        "typeof", "val", "var", "when", "while", "data", "sealed", "inner",
        "lateinit", "by", "out", "vararg", "suspend", "inline", "private",
        "protected", "public", "internal", "open", "final", "abstract",
        "override", "companion", "init", "import")
    private val JAVA_KW = listOf(
        "abstract", "assert", "boolean", "break", "byte", "case", "catch",
        "char", "class", "const", "continue", "default", "do", "double",
        "else", "enum", "extends", "final", "finally", "float", "for",
        "goto", "if", "implements", "import", "instanceof", "int",
        "interface", "long", "native", "new", "package", "private",
        "protected", "public", "return", "short", "static", "strictfp",
        "super", "switch", "synchronized", "this", "throw", "throws",
        "transient", "try", "void", "volatile", "while", "true", "false",
        "null", "var", "record", "sealed", "permits")
    private val BASH_KW = listOf(
        "if", "then", "else", "elif", "fi", "for", "while", "until", "do",
        "done", "case", "esac", "function", "in", "select", "time", "echo",
        "cd", "export", "local", "readonly", "return", "shift", "source",
        "set", "unset", "exit", "break", "continue", "declare", "let",
        "eval", "exec", "test")

    private fun kwRegex(words: List<String>): Regex =
        Regex("\\b(" + words.joinToString("|") + ")\\b")

    private val STRING_RE = Regex("\"(?:\\\\.|[^\"\\\\\\n])*\"|'(?:\\\\.|[^'\\\\\\n])*'")
    private val NUMBER_RE = Regex("\\b\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?\\b")
    private val LINE_COMMENT_C = Regex("//[^\\n]*")
    private val BLOCK_COMMENT = Regex("/\\*[\\s\\S]*?\\*/")
    private val HASH_COMMENT = Regex("#[^\\n]*")

    fun apply(editable: Editable, lang: Lang) {
        val old = editable.getSpans(0, editable.length, ForegroundColorSpan::class.java)
        for (s in old) editable.removeSpan(s)
        val oldStyles = editable.getSpans(0, editable.length, StyleSpan::class.java)
        for (s in oldStyles) editable.removeSpan(s)
        if (lang == Lang.PLAIN || editable.length > MAX_HIGHLIGHT) return
        val text = editable.toString()

        fun paint(re: Regex, color: Int) {
            for (m in re.findAll(text)) {
                editable.setSpan(
                    ForegroundColorSpan(color), m.range.first,
                    m.range.last + 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }

        when (lang) {
            Lang.PYTHON -> {
                paint(kwRegex(PY_KW), KEYWORD)
                paint(NUMBER_RE, NUMBER)
                paint(STRING_RE, STRING)
                paint(HASH_COMMENT, COMMENT)
            }
            Lang.CPP, Lang.JAVA, Lang.KOTLIN -> {
                paint(
                    kwRegex(
                        when (lang) {
                            Lang.CPP -> CPP_KW
                            Lang.JAVA -> JAVA_KW
                            else -> KT_KW
                        }), KEYWORD)
                if (lang == Lang.CPP) paint(Regex("(?m)^\\s*#\\s*\\w+[^\\n]*"), TYPE)
                paint(NUMBER_RE, NUMBER)
                paint(STRING_RE, STRING)
                paint(LINE_COMMENT_C, COMMENT)
                paint(BLOCK_COMMENT, COMMENT)
            }
            Lang.BASH -> {
                paint(kwRegex(BASH_KW), KEYWORD)
                paint(Regex("\\$\\{?\\w+\\}?"), ATTR)
                paint(NUMBER_RE, NUMBER)
                paint(STRING_RE, STRING)
                paint(HASH_COMMENT, COMMENT)
            }
            Lang.HTML -> {
                paint(Regex("<!--[\\s\\S]*?-->"), COMMENT)
                paint(STRING_RE, STRING)
                paint(Regex("\\b[a-zA-Z-]+(?=\\s*=)"), ATTR)
                paint(Regex("</?[A-Za-z][A-Za-z0-9-]*"), TAG)
                paint(Regex("[<>]"), TAG)
            }
            Lang.MARKDOWN -> {
                paint(Regex("(?m)^#{1,6}[^\\n]*"), HEAD)
                paint(Regex("`[^`\\n]+`"), STRING)
                paint(Regex("\\[[^\\]\\n]*\\]\\([^)\\n]+\\)"), ATTR)
                for (m in Regex("\\*\\*[^*\\n]+\\*\\*").findAll(text)) {
                    editable.setSpan(
                        StyleSpan(Typeface.BOLD), m.range.first, m.range.last + 1,
                        android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    editable.setSpan(
                        ForegroundColorSpan(HEAD), m.range.first, m.range.last + 1,
                        android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
            Lang.PLAIN -> {}
        }
    }
}

/** Minimal Markdown -> HTML for the preview (headings, lists, code, bold/italic, links). */
object Markdown {
    fun toHtml(md: String): String {
        val sb = StringBuilder()
        sb.append(
            "<html><head><meta charset=\"utf-8\">" +
                "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">" +
                "<style>body{background:#0e1622;color:#e8eef4;font-family:sans-serif;" +
                "padding:16px;line-height:1.6}code{background:#1d2c3f;padding:2px 5px;" +
                "border-radius:4px}pre{background:#1d2c3f;padding:12px;border-radius:8px;" +
                "overflow-x:auto}a{color:#6ec1ff}h1,h2,h3{color:#9fe8bb}</style>" +
                "</head><body>")
        var inCode = false
        var inList = false
        fun closeList() {
            if (inList) {
                sb.append("</ul>")
                inList = false
            }
        }
        for (raw in md.lines()) {
            val line = raw.trimEnd()
            if (line.startsWith("```")) {
                if (inCode) sb.append("</code></pre>") else sb.append("<pre><code>")
                inCode = !inCode
                continue
            }
            if (inCode) {
                sb.append(escape(line)).append("\n")
                continue
            }
            val t = line.trim()
            when {
                t.isEmpty() -> closeList()
                t.startsWith("### ") -> {
                    closeList(); sb.append("<h3>").append(inline(t.drop(4))).append("</h3>")
                }
                t.startsWith("## ") -> {
                    closeList(); sb.append("<h2>").append(inline(t.drop(3))).append("</h2>")
                }
                t.startsWith("# ") -> {
                    closeList(); sb.append("<h1>").append(inline(t.drop(2))).append("</h1>")
                }
                t.startsWith("- ") || t.startsWith("* ") -> {
                    if (!inList) {
                        sb.append("<ul>"); inList = true
                    }
                    sb.append("<li>").append(inline(t.drop(2))).append("</li>")
                }
                t.startsWith("---") || t.startsWith("***") -> {
                    closeList(); sb.append("<hr>")
                }
                else -> {
                    closeList(); sb.append("<p>").append(inline(t)).append("</p>")
                }
            }
        }
        if (inCode) sb.append("</code></pre>")
        closeList()
        sb.append("</body></html>")
        return sb.toString()
    }

    private fun escape(s: String): String = s
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private fun inline(s: String): String {
        var out = escape(s)
        out = out.replace(Regex("`([^`]+)`"), "<code>$1</code>")
        out = out.replace(Regex("\\*\\*([^*]+)\\*\\*"), "<strong>$1</strong>")
        out = out.replace(Regex("\\*([^*]+)\\*"), "<em>$1</em>")
        out = out.replace(Regex("\\[([^\\]]+)\\]\\(([^)]+)\\)"), "<a href=\"$2\">$1</a>")
        return out
    }
}
