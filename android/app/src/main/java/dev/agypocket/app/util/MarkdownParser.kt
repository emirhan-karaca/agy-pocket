package dev.agypocket.app.util

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.sp

sealed class MarkdownBlock {
    data class Paragraph(val text: String) : MarkdownBlock()
    data class Heading(val level: Int, val text: String) : MarkdownBlock()
    data class CodeBlock(val lang: String, val code: String) : MarkdownBlock()
    data class Blockquote(val text: String) : MarkdownBlock()
    data class BulletItem(
        val indentLevel: Int,
        val text: String,
        val checked: Boolean? = null
    ) : MarkdownBlock()

    data class NumberedItem(
        val indentLevel: Int,
        val number: String,
        val text: String
    ) : MarkdownBlock()

    data class Table(
        val headers: List<String>,
        val rows: List<List<String>>
    ) : MarkdownBlock()

    data object HorizontalRule : MarkdownBlock()
}

data class RichTextPalette(
    val textColor: Color = Color(0xFFECEAE4),
    val boldColor: Color = Color(0xFFF7F5F0),
    val mutedColor: Color = Color(0xFF9E9A90),
    val accentColor: Color = Color(0xFFD97757),
    val inlineCodeFg: Color = Color(0xFFE8A088),
    val inlineCodeBg: Color = Color(0xFF161514),
    val markBg: Color = Color(0xFF4D3E1C)
)

object MarkdownParser {

    private val headingRegex = Regex("""^(#{1,6})\s+(.+?)\s*#*$""")
    private val hrRegex = Regex("""^\s*(?:[-*_]\s*){3,}$""")
    private val bulletRegex = Regex("""^(\s*)[-*+]\s+(.*)$""")
    private val taskPrefixRegex = Regex("""^\[([ xX])\]\s+(.*)$""")
    private val numberedRegex = Regex("""^(\s*)(\d+)[.)]\s+(.*)$""")
    private val tableSeparatorRegex = Regex("""^\s*\|?(?:\s*:?-{3,}:?\s*\|)+\s*:?-{3,}:?\s*\|?\s*$""")
    private val ansiSgrRegex = Regex("""\u001B\[([0-9;]*)m""")
    private val ansiOtherCsiRegex = Regex("""\u001B\[[0-9;?]*[A-Za-z]""")
    private val htmlOpenTagRegex = Regex("""<([a-zA-Z][a-zA-Z0-9]*)\b([^>]*)(/?)>""")
    private val htmlCloseTagRegex = Regex("""</([a-zA-Z][a-zA-Z0-9]*)\s*>""")
    private val stylePropRegex = Regex("""([a-zA-Z-]+)\s*:\s*([^;]+)""")
    private val colorAttrRegex = Regex("""\bcolor\s*=\s*(?:"([^"]+)"|'([^']+)'|([^\s>]+))""", RegexOption.IGNORE_CASE)
    private val styleAttrRegex = Regex("""\bstyle\s*=\s*(?:"([^"]*)"|'([^']*)')""", RegexOption.IGNORE_CASE)
    private val rgbRegex = Regex("""rgba?\(\s*(\d{1,3})\s*,\s*(\d{1,3})\s*,\s*(\d{1,3})(?:\s*,\s*([0-9.]+))?\s*\)""", RegexOption.IGNORE_CASE)

    fun parseBlocks(raw: String): List<MarkdownBlock> {
        if (raw.isBlank()) return emptyList()
        val lines = raw.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val blocks = mutableListOf<MarkdownBlock>()
        val paraBuf = StringBuilder()

        fun flushParagraph() {
            val text = paraBuf.toString().trim()
            paraBuf.clear()
            if (text.isNotEmpty()) {
                blocks.add(MarkdownBlock.Paragraph(text))
            }
        }

        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()

            // 1. Fenced code blocks (``` or ~~~), including still-streaming unclosed fences
            if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                flushParagraph()
                val fence = if (trimmed.startsWith("```")) "```" else "~~~"
                val lang = trimmed.removePrefix(fence).trim().take(24)
                val codeLines = mutableListOf<String>()
                i++
                while (i < lines.size && !lines[i].trim().startsWith(fence)) {
                    codeLines.add(lines[i])
                    i++
                }
                if (i < lines.size && lines[i].trim().startsWith(fence)) {
                    i++
                }
                val body = codeLines.joinToString("\n").trimEnd()
                if (body.isNotEmpty() || lang.isNotEmpty()) {
                    blocks.add(MarkdownBlock.CodeBlock(lang = lang, code = body))
                }
                continue
            }

            // 2. Blank line flushes active paragraph
            if (trimmed.isEmpty()) {
                flushParagraph()
                i++
                continue
            }

            // 3. Horizontal rule
            if (hrRegex.matches(line)) {
                flushParagraph()
                blocks.add(MarkdownBlock.HorizontalRule)
                i++
                continue
            }

            // 4. Headings (# .. ######)
            val headingMatch = headingRegex.matchEntire(trimmed)
            if (headingMatch != null) {
                flushParagraph()
                blocks.add(
                    MarkdownBlock.Heading(
                        level = headingMatch.groupValues[1].length,
                        text = headingMatch.groupValues[2].trim()
                    )
                )
                i++
                continue
            }

            // 5. Blockquotes (> ...)
            if (trimmed.startsWith(">")) {
                flushParagraph()
                val quoteLines = mutableListOf<String>()
                while (i < lines.size && lines[i].trim().startsWith(">")) {
                    quoteLines.add(lines[i].trim().removePrefix(">").trimStart())
                    i++
                }
                blocks.add(MarkdownBlock.Blockquote(quoteLines.joinToString("\n").trim()))
                continue
            }

            // 6. Markdown tables (header + separator + 0..N rows)
            if (line.contains('|') && i + 1 < lines.size && tableSeparatorRegex.matches(lines[i + 1])) {
                flushParagraph()
                val headers = splitTableRow(line)
                i += 2
                val rows = mutableListOf<List<String>>()
                while (i < lines.size && lines[i].contains('|') && lines[i].isNotBlank()) {
                    rows.add(splitTableRow(lines[i]))
                    i++
                }
                if (headers.isNotEmpty()) {
                    blocks.add(MarkdownBlock.Table(headers = headers, rows = rows))
                }
                continue
            }

            // 7. Bullet & task lists
            val bulletMatch = bulletRegex.matchEntire(line)
            if (bulletMatch != null) {
                flushParagraph()
                val indent = (bulletMatch.groupValues[1].length / 2).coerceAtMost(3)
                val body = bulletMatch.groupValues[2]
                val taskMatch = taskPrefixRegex.matchEntire(body)
                if (taskMatch != null) {
                    val checked = taskMatch.groupValues[1].equals("x", ignoreCase = true)
                    blocks.add(MarkdownBlock.BulletItem(indent, taskMatch.groupValues[2], checked))
                } else {
                    blocks.add(MarkdownBlock.BulletItem(indent, body, null))
                }
                i++
                continue
            }

            // 8. Ordered lists
            val numMatch = numberedRegex.matchEntire(line)
            if (numMatch != null) {
                flushParagraph()
                val indent = (numMatch.groupValues[1].length / 2).coerceAtMost(3)
                blocks.add(
                    MarkdownBlock.NumberedItem(
                        indentLevel = indent,
                        number = numMatch.groupValues[2],
                        text = numMatch.groupValues[3]
                    )
                )
                i++
                continue
            }

            // 9. Regular paragraph line
            if (paraBuf.isNotEmpty()) paraBuf.append('\n')
            paraBuf.append(line)
            i++
        }

        flushParagraph()
        return blocks
    }

    /**
     * Parses inline Markdown (`**bold**`, `*italic*`, `***both***`, `~~strike~~`, `` `code` ``,
     * `[link](url)`), HTML color/emphasis tags (`<span style="color:...">`, `<font color="...">`,
     * `<b>`, `<i>`, `<u>`, `<mark>`, `<br>`), and ANSI SGR color escape codes into a Compose
     * [AnnotatedString].
     */
    fun parseInline(
        raw: String,
        palette: RichTextPalette = RichTextPalette()
    ): AnnotatedString {
        if (raw.isEmpty()) return AnnotatedString("")
        return buildAnnotatedString {
            parseInlineInto(this, raw, palette, SpanStyle())
        }
    }

    /**
     * Parses raw terminal / shell output containing ANSI SGR color & style escape sequences into a
     * styled [AnnotatedString], stripping non-SGR control sequences cleanly.
     */
    fun parseAnsiOnly(
        raw: String,
        palette: RichTextPalette = RichTextPalette()
    ): AnnotatedString {
        if (raw.isEmpty()) return AnnotatedString("")
        return buildAnnotatedString {
            var currentStyle = SpanStyle()
            var i = 0
            while (i < raw.length) {
                if (raw[i] == '\u001B') {
                    val sgr = ansiSgrRegex.matchAt(raw, i)
                    if (sgr != null) {
                        currentStyle = applyAnsiSgr(currentStyle, sgr.groupValues[1])
                        i = sgr.range.last + 1
                        continue
                    }
                    val other = ansiOtherCsiRegex.matchAt(raw, i)
                    if (other != null) {
                        i = other.range.last + 1
                        continue
                    }
                }
                val nextEsc = raw.indexOf('\u001B', i).let { if (it == -1) raw.length else it }
                val chunk = raw.substring(i, nextEsc)
                if (currentStyle == SpanStyle()) {
                    append(chunk)
                } else {
                    pushStyle(currentStyle)
                    append(chunk)
                    pop()
                }
                i = nextEsc
            }
        }
    }

    private fun parseInlineInto(
        builder: AnnotatedString.Builder,
        text: String,
        palette: RichTextPalette,
        inherited: SpanStyle
    ) {
        var ansiStyle = SpanStyle()
        var i = 0
        val len = text.length
        val plainBuf = StringBuilder()

        fun effectiveStyle(): SpanStyle = inherited.merge(ansiStyle)

        fun flushPlain() {
            if (plainBuf.isEmpty()) return
            val s = plainBuf.toString()
            plainBuf.clear()
            if (ansiStyle == SpanStyle()) {
                builder.append(s)
            } else {
                builder.pushStyle(ansiStyle)
                builder.append(s)
                builder.pop()
            }
        }

        fun runNested(inner: String, extra: SpanStyle) {
            flushPlain()
            val pushed = ansiStyle.merge(extra)
            if (pushed == SpanStyle()) {
                parseInlineInto(builder, inner, palette, effectiveStyle())
            } else {
                builder.pushStyle(pushed)
                parseInlineInto(builder, inner, palette, effectiveStyle().merge(extra))
                builder.pop()
            }
        }

        fun appendStyledBlock(str: String, extra: SpanStyle) {
            flushPlain()
            val merged = ansiStyle.merge(extra)
            if (merged == SpanStyle()) {
                builder.append(str)
            } else {
                builder.pushStyle(merged)
                builder.append(str)
                builder.pop()
            }
        }

        while (i < len) {
            val c = text[i]

            // 1. ANSI escape sequence (\u001B[...m or other CSI)
            if (c == '\u001B') {
                val sgr = ansiSgrRegex.matchAt(text, i)
                if (sgr != null) {
                    flushPlain()
                    ansiStyle = applyAnsiSgr(ansiStyle, sgr.groupValues[1])
                    i = sgr.range.last + 1
                    continue
                }
                val other = ansiOtherCsiRegex.matchAt(text, i)
                if (other != null) {
                    i = other.range.last + 1
                    continue
                }
            }

            // 2. Backslash escape for Markdown punctuation
            if (c == '\\' && i + 1 < len && text[i + 1] in "\\`*_{}[]()#+-.!~<>") {
                plainBuf.append(text[i + 1])
                i += 2
                continue
            }

            // 3. Inline code (`code` or ``code``)
            if (c == '`') {
                var ticks = 0
                while (i + ticks < len && text[i + ticks] == '`') ticks++
                val delim = text.substring(i, i + ticks)
                val close = text.indexOf(delim, i + ticks)
                if (close > i + ticks) {
                    val codeBody = text.substring(i + ticks, close).trim()
                    appendStyledBlock(
                        str = " $codeBody ",
                        extra = SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.5.sp,
                            color = palette.inlineCodeFg,
                            background = palette.inlineCodeBg
                        )
                    )
                    i = close + ticks
                    continue
                }
            }

            // 4. HTML tags (<span style="color:...">, <font color="...">, <b>, <i>, <u>, <s>, <mark>, <code>, <br>)
            if (c == '<') {
                val openMatch = htmlOpenTagRegex.matchAt(text, i)
                if (openMatch != null) {
                    val tag = openMatch.groupValues[1].lowercase()
                    val attrs = openMatch.groupValues[2]
                    val selfClosing = openMatch.groupValues[3] == "/"
                    if (tag == "br") {
                        plainBuf.append('\n')
                        i = openMatch.range.last + 1
                        continue
                    }
                    val tagStyle = htmlTagToSpanStyle(tag, attrs, palette)
                    if (tagStyle != null && !selfClosing) {
                        val contentStart = openMatch.range.last + 1
                        val closeIdx = findMatchingHtmlClose(text, contentStart, tag)
                        if (closeIdx >= 0) {
                            val inner = text.substring(contentStart, closeIdx)
                            val closeMatch = htmlCloseTagRegex.matchAt(text, closeIdx)
                            val nextPos = (closeMatch?.range?.last ?: (closeIdx + tag.length + 2)) + 1
                            if (tag == "code") {
                                appendStyledBlock(" $inner ", tagStyle)
                            } else {
                                runNested(inner, tagStyle)
                            }
                            i = nextPos
                            continue
                        }
                    }
                }
                // Drop stray closing tags of known formatting elements cleanly
                val closeMatch = htmlCloseTagRegex.matchAt(text, i)
                if (closeMatch != null && closeMatch.groupValues[1].lowercase() in KNOWN_HTML_TAGS) {
                    i = closeMatch.range.last + 1
                    continue
                }
            }

            // 5. Markdown links: [label](url)
            if (c == '[') {
                val closeBracket = findClosingBracket(text, i)
                if (closeBracket > i + 1 && closeBracket + 1 < len && text[closeBracket + 1] == '(') {
                    val closeParen = text.indexOf(')', closeBracket + 2)
                    if (closeParen > closeBracket + 2) {
                        val label = text.substring(i + 1, closeBracket)
                        val url = text.substring(closeBracket + 2, closeParen).trim()
                        val linkStyle = SpanStyle(
                            color = palette.accentColor,
                            textDecoration = TextDecoration.Underline
                        )
                        val isSafeUrl = url.startsWith("https://", ignoreCase = true) ||
                            url.startsWith("http://", ignoreCase = true) ||
                            url.startsWith("mailto:", ignoreCase = true)
                        flushPlain()
                        if (isSafeUrl) {
                            builder.pushLink(
                                LinkAnnotation.Url(
                                    url = url,
                                    styles = TextLinkStyles(style = linkStyle)
                                )
                            )
                            runNested(label, linkStyle)
                            builder.pop()
                        } else {
                            runNested(label, linkStyle)
                        }
                        i = closeParen + 1
                        continue
                    }
                }
            }

            // 6. Bold + Italic: ***text*** or ___text___
            if ((c == '*' || c == '_') && i + 2 < len && text[i + 1] == c && text[i + 2] == c) {
                val delim = "$c$c$c"
                val close = findClosingDelimiter(text, i + 3, delim)
                if (close > i + 3) {
                    val inner = text.substring(i + 3, close)
                    val style = SpanStyle(
                        fontWeight = FontWeight.Bold,
                        fontStyle = FontStyle.Italic,
                        color = if (effectiveStyle().color == Color.Unspecified) palette.boldColor else Color.Unspecified
                    )
                    runNested(inner, style)
                    i = close + 3
                    continue
                }
            }

            // 7. Bold: **text** or __text__
            if ((c == '*' || c == '_') && i + 1 < len && text[i + 1] == c) {
                val delim = "$c$c"
                val boundaryOk = c == '*' || isWordBoundaryBefore(text, i)
                if (boundaryOk) {
                    val close = findClosingDelimiter(text, i + 2, delim, requireWordBoundaryAfter = (c == '_'))
                    if (close > i + 2) {
                        val inner = text.substring(i + 2, close)
                        val style = SpanStyle(
                            fontWeight = FontWeight.Bold,
                            color = if (effectiveStyle().color == Color.Unspecified) palette.boldColor else Color.Unspecified
                        )
                        runNested(inner, style)
                        i = close + 2
                        continue
                    }
                }
            }

            // 8. Strikethrough: ~~text~~
            if (c == '~' && i + 1 < len && text[i + 1] == '~') {
                val close = findClosingDelimiter(text, i + 2, "~~")
                if (close > i + 2) {
                    val inner = text.substring(i + 2, close)
                    val style = SpanStyle(
                        textDecoration = TextDecoration.LineThrough,
                        color = if (effectiveStyle().color == Color.Unspecified) palette.mutedColor else Color.Unspecified
                    )
                    runNested(inner, style)
                    i = close + 2
                    continue
                }
            }

            // 9. Italic: *text* or _text_ (word-boundary safe for `_` so snake_case is preserved!)
            if ((c == '*' || c == '_') && i + 1 < len && !text[i + 1].isWhitespace() && text[i + 1] != c) {
                val boundaryOk = c == '*' || isWordBoundaryBefore(text, i)
                if (boundaryOk) {
                    val close = findClosingSingleDelim(text, i + 1, c, requireWordBoundaryAfter = (c == '_'))
                    if (close > i + 1) {
                        val inner = text.substring(i + 1, close)
                        runNested(inner, SpanStyle(fontStyle = FontStyle.Italic))
                        i = close + 1
                        continue
                    }
                }
            }

            // Plain character
            plainBuf.append(c)
            i++
        }

        flushPlain()
    }

    private fun splitTableRow(line: String): List<String> {
        val trimmed = line.trim().removePrefix("|").removeSuffix("|")
        return trimmed.split('|').map { it.trim() }
    }

    private fun isWordBoundaryBefore(text: String, idx: Int): Boolean {
        if (idx == 0) return true
        val prev = text[idx - 1]
        return !prev.isLetterOrDigit()
    }

    private fun isWordBoundaryAfter(text: String, endExclusive: Int): Boolean {
        if (endExclusive >= text.length) return true
        val next = text[endExclusive]
        return !next.isLetterOrDigit()
    }

    private fun findClosingDelimiter(
        text: String,
        start: Int,
        delim: String,
        requireWordBoundaryAfter: Boolean = false
    ): Int {
        var pos = start
        while (pos < text.length) {
            val found = text.indexOf(delim, pos)
            if (found < 0) return -1
            if (found > start && text[found - 1] == '\\') {
                pos = found + 1
                continue
            }
            if (!requireWordBoundaryAfter || isWordBoundaryAfter(text, found + delim.length)) {
                return found
            }
            pos = found + 1
        }
        return -1
    }

    private fun findClosingSingleDelim(
        text: String,
        start: Int,
        delim: Char,
        requireWordBoundaryAfter: Boolean
    ): Int {
        var pos = start
        while (pos < text.length) {
            val found = text.indexOf(delim, pos)
            if (found < 0) return -1
            if (found > start && text[found - 1] == '\\') {
                pos = found + 1
                continue
            }
            // Do not match inside a double delimiter like `**`
            if (found + 1 < text.length && text[found + 1] == delim) {
                pos = found + 2
                continue
            }
            if (!text[found - 1].isWhitespace() &&
                (!requireWordBoundaryAfter || isWordBoundaryAfter(text, found + 1))
            ) {
                return found
            }
            pos = found + 1
        }
        return -1
    }

    private fun findClosingBracket(text: String, openIdx: Int): Int {
        var depth = 0
        var i = openIdx
        while (i < text.length) {
            when (text[i]) {
                '\\' -> i += 2
                '[' -> {
                    depth++
                    i++
                }
                ']' -> {
                    depth--
                    if (depth == 0) return i
                    i++
                }
                else -> i++
            }
        }
        return -1
    }

    private fun findMatchingHtmlClose(text: String, start: Int, tag: String): Int {
        var depth = 1
        var i = start
        while (i < text.length) {
            val lt = text.indexOf('<', i)
            if (lt < 0) return -1
            val open = htmlOpenTagRegex.matchAt(text, lt)
            if (open != null && open.groupValues[1].equals(tag, ignoreCase = true) && open.groupValues[3] != "/") {
                depth++
                i = open.range.last + 1
                continue
            }
            val close = htmlCloseTagRegex.matchAt(text, lt)
            if (close != null && close.groupValues[1].equals(tag, ignoreCase = true)) {
                depth--
                if (depth == 0) return lt
                i = close.range.last + 1
                continue
            }
            i = lt + 1
        }
        return -1
    }

    private fun htmlTagToSpanStyle(tag: String, attrs: String, palette: RichTextPalette): SpanStyle? {
        return when (tag) {
            "b", "strong" -> SpanStyle(fontWeight = FontWeight.Bold, color = palette.boldColor)
            "i", "em" -> SpanStyle(fontStyle = FontStyle.Italic)
            "u" -> SpanStyle(textDecoration = TextDecoration.Underline)
            "s", "del", "strike" -> SpanStyle(textDecoration = TextDecoration.LineThrough, color = palette.mutedColor)
            "mark" -> SpanStyle(background = palette.markBg, color = palette.boldColor)
            "code" -> SpanStyle(
                fontFamily = FontFamily.Monospace,
                fontSize = 13.5.sp,
                color = palette.inlineCodeFg,
                background = palette.inlineCodeBg
            )
            "font" -> {
                val colorVal = colorAttrRegex.find(attrs)?.let { m ->
                    m.groupValues[1].ifEmpty { m.groupValues[2].ifEmpty { m.groupValues[3] } }
                }
                val parsed = colorVal?.let(::parseCssColor)
                SpanStyle(color = parsed ?: Color.Unspecified)
            }
            "span" -> parseInlineCssStyle(attrs, palette)
            else -> null
        }
    }

    private fun parseInlineCssStyle(attrs: String, palette: RichTextPalette): SpanStyle {
        val styleBody = styleAttrRegex.find(attrs)?.let { m ->
            m.groupValues[1].ifEmpty { m.groupValues[2] }
        } ?: return SpanStyle()

        var color = Color.Unspecified
        var background = Color.Unspecified
        var fontWeight: FontWeight? = null
        var fontStyle: FontStyle? = null
        var decoration: TextDecoration? = null

        stylePropRegex.findAll(styleBody).forEach { match ->
            val key = match.groupValues[1].trim().lowercase()
            val value = match.groupValues[2].trim()
            when (key) {
                "color" -> parseCssColor(value)?.let { color = it }
                "background", "background-color" -> parseCssColor(value)?.let { background = it }
                "font-weight" -> {
                    val v = value.lowercase()
                    if (v == "bold" || v == "bolder" || (v.toIntOrNull() ?: 0) >= 600) {
                        fontWeight = FontWeight.Bold
                        if (color == Color.Unspecified) color = palette.boldColor
                    }
                }
                "font-style" -> if (value.equals("italic", ignoreCase = true)) {
                    fontStyle = FontStyle.Italic
                }
                "text-decoration" -> {
                    val v = value.lowercase()
                    decoration = when {
                        v.contains("line-through") -> TextDecoration.LineThrough
                        v.contains("underline") -> TextDecoration.Underline
                        else -> decoration
                    }
                }
            }
        }
        return SpanStyle(
            color = color,
            background = background,
            fontWeight = fontWeight,
            fontStyle = fontStyle,
            textDecoration = decoration
        )
    }

    internal fun parseCssColor(raw: String): Color? {
        val v = raw.trim().lowercase()
        if (v.startsWith("#")) {
            val hex = v.removePrefix("#")
            return when (hex.length) {
                3 -> {
                    val r = hex[0].digitToIntOrNull(16)?.let { it * 17 } ?: return null
                    val g = hex[1].digitToIntOrNull(16)?.let { it * 17 } ?: return null
                    val b = hex[2].digitToIntOrNull(16)?.let { it * 17 } ?: return null
                    Color(r, g, b)
                }
                6 -> {
                    val rgb = hex.toLongOrNull(16) ?: return null
                    Color((0xFF000000L or rgb).toInt())
                }
                8 -> {
                    val argb = hex.toLongOrNull(16) ?: return null
                    Color(argb.toInt())
                }
                else -> null
            }
        }
        val rgbMatch = rgbRegex.matchEntire(v)
        if (rgbMatch != null) {
            val r = rgbMatch.groupValues[1].toIntOrNull()?.coerceIn(0, 255) ?: return null
            val g = rgbMatch.groupValues[2].toIntOrNull()?.coerceIn(0, 255) ?: return null
            val b = rgbMatch.groupValues[3].toIntOrNull()?.coerceIn(0, 255) ?: return null
            val a = rgbMatch.groupValues[4].toFloatOrNull()?.coerceIn(0f, 1f) ?: 1f
            return Color(red = r / 255f, green = g / 255f, blue = b / 255f, alpha = a)
        }
        return NAMED_COLORS[v]
    }

    private fun applyAnsiSgr(current: SpanStyle, paramsRaw: String): SpanStyle {
        val codes = if (paramsRaw.isBlank()) listOf(0) else {
            paramsRaw.split(';').mapNotNull { it.toIntOrNull() }.ifEmpty { listOf(0) }
        }
        var style = current
        var idx = 0
        while (idx < codes.size) {
            when (val code = codes[idx]) {
                0 -> style = SpanStyle()
                1 -> style = style.copy(fontWeight = FontWeight.Bold)
                2 -> style = style.copy(color = Color(0xFF9E9A90))
                3 -> style = style.copy(fontStyle = FontStyle.Italic)
                4 -> style = style.copy(textDecoration = TextDecoration.Underline)
                9 -> style = style.copy(textDecoration = TextDecoration.LineThrough)
                22 -> style = style.copy(fontWeight = FontWeight.Normal)
                23 -> style = style.copy(fontStyle = FontStyle.Normal)
                24, 29 -> style = style.copy(textDecoration = TextDecoration.None)
                in 30..37 -> style = style.copy(color = ANSI_STANDARD_COLORS[code - 30])
                39 -> style = style.copy(color = Color.Unspecified)
                in 40..47 -> style = style.copy(background = ANSI_STANDARD_COLORS[code - 40].copy(alpha = 0.28f))
                49 -> style = style.copy(background = Color.Unspecified)
                in 90..97 -> style = style.copy(color = ANSI_BRIGHT_COLORS[code - 90])
                in 100..107 -> style = style.copy(background = ANSI_BRIGHT_COLORS[code - 100].copy(alpha = 0.28f))
                38, 48 -> {
                    val isBg = code == 48
                    if (idx + 2 < codes.size && codes[idx + 1] == 5) {
                        val c = ansi256Color(codes[idx + 2])
                        style = if (isBg) style.copy(background = c.copy(alpha = 0.30f)) else style.copy(color = c)
                        idx += 2
                    } else if (idx + 4 < codes.size && codes[idx + 1] == 2) {
                        val c = Color(
                            codes[idx + 2].coerceIn(0, 255),
                            codes[idx + 3].coerceIn(0, 255),
                            codes[idx + 4].coerceIn(0, 255)
                        )
                        style = if (isBg) style.copy(background = c.copy(alpha = 0.30f)) else style.copy(color = c)
                        idx += 4
                    }
                }
            }
            idx++
        }
        return style
    }

    private fun ansi256Color(n: Int): Color {
        val idx = n.coerceIn(0, 255)
        if (idx < 8) return ANSI_STANDARD_COLORS[idx]
        if (idx < 16) return ANSI_BRIGHT_COLORS[idx - 8]
        if (idx < 232) {
            val v = idx - 16
            val r = (v / 36) * 51
            val g = ((v % 36) / 6) * 51
            val b = (v % 6) * 51
            return Color(r, g, b)
        }
        val gray = 8 + (idx - 232) * 10
        return Color(gray, gray, gray)
    }

    private val KNOWN_HTML_TAGS = setOf(
        "span", "font", "b", "strong", "i", "em", "u", "s", "del", "strike", "code", "mark", "br"
    )

    // Curated colors with clear contrast on dark charcoal (#1F1E1D)
    private val NAMED_COLORS = mapOf(
        "red" to Color(0xFFFF6B6B),
        "crimson" to Color(0xFFFF5252),
        "coral" to Color(0xFFFF8A65),
        "orange" to Color(0xFFFFA726),
        "amber" to Color(0xFFFFCA28),
        "gold" to Color(0xFFFFD54F),
        "yellow" to Color(0xFFFFEE58),
        "lime" to Color(0xFFAEEA00),
        "green" to Color(0xFF59D499),
        "emerald" to Color(0xFF34D399),
        "teal" to Color(0xFF2DD4BF),
        "cyan" to Color(0xFF4DD0E1),
        "aqua" to Color(0xFF4DD0E1),
        "sky" to Color(0xFF38BDF8),
        "blue" to Color(0xFF64B5F6),
        "indigo" to Color(0xFF818CF8),
        "violet" to Color(0xFFA78BFA),
        "purple" to Color(0xFFCE93D8),
        "magenta" to Color(0xFFF472B6),
        "pink" to Color(0xFFF48FB1),
        "rose" to Color(0xFFFB7185),
        "white" to Color(0xFFFFFFFF),
        "silver" to Color(0xFFD4D4D8),
        "gray" to Color(0xFF9E9A90),
        "grey" to Color(0xFF9E9A90),
        "brown" to Color(0xFFBC8A5F),
        "black" to Color(0xFF27272A),
        "terracotta" to Color(0xFFD97757)
    )

    private val ANSI_STANDARD_COLORS = listOf(
        Color(0xFF6B6860), // 30 black (legible slate on dark bg)
        Color(0xFFE06C6C), // 31 red
        Color(0xFF59B886), // 32 green
        Color(0xFFE0A458), // 33 yellow
        Color(0xFF64B5F6), // 34 blue
        Color(0xFFCE93D8), // 35 magenta
        Color(0xFF4DD0E1), // 36 cyan
        Color(0xFFECEAE4)  // 37 white
    )

    private val ANSI_BRIGHT_COLORS = listOf(
        Color(0xFF9E9A90), // 90 bright black
        Color(0xFFFF7B7B), // 91 bright red
        Color(0xFF7BE3AE), // 92 bright green
        Color(0xFFFFD54F), // 93 bright yellow
        Color(0xFF90CAF9), // 94 bright blue
        Color(0xFFE1BEE7), // 95 bright magenta
        Color(0xFF80DEEA), // 96 bright cyan
        Color(0xFFFFFFFF)  // 97 bright white
    )
}
