package dev.agypocket.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import dev.agypocket.app.ui.theme.ClaudeBorder
import dev.agypocket.app.ui.theme.ClaudeCodeBg
import dev.agypocket.app.ui.theme.ClaudeInk
import dev.agypocket.app.ui.theme.ClaudeMuted
import dev.agypocket.app.ui.theme.ClaudeSubtle
import dev.agypocket.app.ui.theme.ClaudeSurface
import dev.agypocket.app.ui.theme.ClaudeTerracotta
import dev.agypocket.app.ui.theme.ToneSuccess
import dev.agypocket.app.util.MarkdownBlock
import dev.agypocket.app.util.MarkdownParser
import dev.agypocket.app.util.RichTextPalette

private val ClaudeRichPalette = RichTextPalette(
    textColor = ClaudeInk,
    boldColor = Color(0xFFF7F5F0),
    mutedColor = ClaudeMuted,
    accentColor = ClaudeTerracotta,
    inlineCodeFg = Color(0xFFE8A088),
    inlineCodeBg = ClaudeCodeBg
)

@Composable
fun MarkdownProse(
    raw: String,
    onCopyCode: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val blocks = remember(raw) { MarkdownParser.parseBlocks(raw) }
    SelectionContainer(modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            blocks.forEach { block ->
                when (block) {
                    is MarkdownBlock.Paragraph -> {
                        val annotated = remember(block.text) {
                            MarkdownParser.parseInline(block.text, ClaudeRichPalette)
                        }
                        Text(
                            text = annotated,
                            style = MaterialTheme.typography.bodyLarge,
                            color = ClaudeInk
                        )
                    }

                    is MarkdownBlock.Heading -> {
                        val annotated = remember(block.text) {
                            MarkdownParser.parseInline(block.text, ClaudeRichPalette)
                        }
                        val (fontSize, lineHeight, topPad) = when (block.level) {
                            1 -> Triple(21.sp, 28.sp, 6.dp)
                            2 -> Triple(18.5.sp, 25.sp, 5.dp)
                            3 -> Triple(16.5.sp, 23.sp, 4.dp)
                            else -> Triple(15.5.sp, 22.sp, 2.dp)
                        }
                        Text(
                            text = annotated,
                            fontSize = fontSize,
                            lineHeight = lineHeight,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFFF7F5F0),
                            modifier = Modifier.padding(top = topPad)
                        )
                    }

                    is MarkdownBlock.CodeBlock -> {
                        MarkdownCodeBlock(
                            lang = block.lang,
                            code = block.code,
                            onCopyCode = onCopyCode
                        )
                    }

                    is MarkdownBlock.Blockquote -> {
                        val annotated = remember(block.text) {
                            MarkdownParser.parseInline(block.text, ClaudeRichPalette)
                        }
                        val barColor = ClaudeTerracotta.copy(alpha = 0.75f)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(ClaudeSurface.copy(alpha = 0.6f))
                                .drawBehind {
                                    // Draw accent bar without IntrinsicSize.Min double measurement
                                    drawRect(
                                        color = barColor,
                                        topLeft = Offset.Zero,
                                        size = Size(3.dp.toPx(), size.height)
                                    )
                                }
                        ) {
                            Text(
                                text = annotated,
                                style = MaterialTheme.typography.bodyMedium,
                                color = ClaudeMuted,
                                modifier = Modifier.padding(start = 15.dp, end = 12.dp, top = 8.dp, bottom = 8.dp)
                            )
                        }
                    }

                    is MarkdownBlock.BulletItem -> {
                        val annotated = remember(block.text) {
                            MarkdownParser.parseInline(block.text, ClaudeRichPalette)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = (block.indentLevel * 14).dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            val marker = when (block.checked) {
                                true -> "✓"
                                false -> "○"
                                null -> if (block.indentLevel > 0) "◦" else "•"
                            }
                            val markerColor = when (block.checked) {
                                true -> ToneSuccess
                                false -> ClaudeMuted
                                null -> ClaudeTerracotta
                            }
                            Text(
                                text = marker,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Bold,
                                color = markerColor,
                                modifier = Modifier.width(18.dp)
                            )
                            Text(
                                text = annotated,
                                style = MaterialTheme.typography.bodyLarge,
                                color = ClaudeInk,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    is MarkdownBlock.NumberedItem -> {
                        val annotated = remember(block.text) {
                            MarkdownParser.parseInline(block.text, ClaudeRichPalette)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = (block.indentLevel * 14).dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Text(
                                text = "${block.number}.",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                color = ClaudeTerracotta,
                                modifier = Modifier.padding(end = 6.dp)
                            )
                            Text(
                                text = annotated,
                                style = MaterialTheme.typography.bodyLarge,
                                color = ClaudeInk,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    is MarkdownBlock.Table -> {
                        MarkdownTable(block = block)
                    }

                    MarkdownBlock.HorizontalRule -> {
                        HorizontalDivider(
                            thickness = 0.75.dp,
                            color = ClaudeBorder,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MarkdownCodeBlock(
    lang: String,
    code: String,
    onCopyCode: (String) -> Unit
) {
    val styledCode = remember(code) { MarkdownParser.parseAnsiOnly(code, ClaudeRichPalette) }
    var copied by remember(code) { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1800L)
            copied = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(ClaudeCodeBg)
            .border(0.5.dp, ClaudeBorder, RoundedCornerShape(14.dp))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = lang.ifBlank { "kod" },
                style = MaterialTheme.typography.bodySmall,
                color = ClaudeSubtle
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (copied) {
                    Text(
                        text = "Kopyalandı",
                        style = MaterialTheme.typography.bodySmall,
                        color = ToneSuccess
                    )
                }
                IconButton(
                    onClick = {
                        onCopyCode(code)
                        copied = true
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = if (copied) Icons.Default.Check else Icons.Default.ContentCopy,
                        contentDescription = if (copied) "Kopyalandı" else "Kodu kopyala",
                        tint = if (copied) ToneSuccess else ClaudeMuted,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
        ) {
            Text(
                text = styledCode,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.5.sp,
                lineHeight = 19.sp,
                color = ClaudeInk
            )
        }
    }
}

@Composable
private fun MarkdownTable(block: MarkdownBlock.Table) {
    val colCount = maxOf(block.headers.size, block.rows.maxOfOrNull { it.size } ?: 0)
    if (colCount == 0) return

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(ClaudeCodeBg)
            .border(0.5.dp, ClaudeBorder, RoundedCornerShape(12.dp))
            .horizontalScroll(rememberScrollState())
    ) {
        Column {
            Row(
                modifier = Modifier
                    .background(ClaudeSurface)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                for (c in 0 until colCount) {
                    val cell = block.headers.getOrNull(c).orEmpty()
                    val annotated = remember(cell) { MarkdownParser.parseInline(cell, ClaudeRichPalette) }
                    Text(
                        text = annotated,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFF7F5F0),
                        modifier = Modifier.width(120.dp)
                    )
                }
            }
            block.rows.forEachIndexed { idx, row ->
                HorizontalDivider(thickness = 0.5.dp, color = ClaudeBorder)
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    for (c in 0 until colCount) {
                        val cell = row.getOrNull(c).orEmpty()
                        val annotated = remember(cell) { MarkdownParser.parseInline(cell, ClaudeRichPalette) }
                        Text(
                            text = annotated,
                            style = MaterialTheme.typography.bodySmall,
                            color = ClaudeInk,
                            modifier = Modifier.width(120.dp)
                        )
                    }
                }
            }
        }
    }
}
