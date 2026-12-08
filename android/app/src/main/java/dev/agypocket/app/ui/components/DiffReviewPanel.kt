package dev.agypocket.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.QuestionAnswer
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.agypocket.app.ui.theme.DiffAddAccent
import dev.agypocket.app.ui.theme.DiffAddBg
import dev.agypocket.app.ui.theme.DiffAddFg
import dev.agypocket.app.ui.theme.DiffDelAccent
import dev.agypocket.app.ui.theme.DiffDelBg
import dev.agypocket.app.ui.theme.DiffDelFg
import dev.agypocket.app.ui.theme.DiffHunkBg
import dev.agypocket.app.ui.theme.DiffHunkFg
import dev.agypocket.app.util.DiffFile
import dev.agypocket.app.util.DiffHunk
import dev.agypocket.app.util.DiffLine
import dev.agypocket.app.util.DiffLineType

@Composable
fun DiffReviewPanel(
    file: DiffFile,
    onAskAgent: (DiffFile, DiffHunk) -> Unit,
    modifier: Modifier = Modifier,
    searchQuery: String = ""
) {
    // Store explicit user overrides per hunk ID; default is first hunk open, others collapsed
    val expandedOverrides = remember(file.stableKey) {
        mutableStateMapOf<String, Boolean>()
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = file.displayPath,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.titleSmall
                )

                if (file.isNew) {
                    MetricChip(
                        text = "YENİ",
                        color = DiffAddAccent,
                        monospace = false
                    )
                } else if (file.isDeleted) {
                    MetricChip(
                        text = "SİLİNDİ",
                        color = DiffDelAccent,
                        monospace = false
                    )
                }

                if (file.additions > 0 || file.hunks.isNotEmpty()) {
                    MetricChip(
                        text = "+${file.additions}",
                        color = DiffAddAccent
                    )
                }

                if (file.deletions > 0 || file.hunks.isNotEmpty()) {
                    MetricChip(
                        text = "-${file.deletions}",
                        color = DiffDelAccent
                    )
                }
            }

            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
            )

            if (file.hunks.isEmpty()) {
                Text(
                    text = "Metin satırı değişikliği yok (ikili dosya veya dosya modu değişikliği).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                )
            } else {
                file.hunks.forEachIndexed { index, hunk ->
                    val matchesSearch = searchQuery.isNotBlank() && (
                        hunk.header.contains(searchQuery, ignoreCase = true) ||
                            hunk.lines.any { it.content.contains(searchQuery, ignoreCase = true) }
                        )
                    val expanded = expandedOverrides[hunk.id] ?: (index == 0 || matchesSearch)

                    HunkHeader(
                        hunk = hunk,
                        expanded = expanded,
                        onToggle = {
                            expandedOverrides[hunk.id] = !expanded
                        },
                        onAskAgent = {
                            onAskAgent(file, hunk)
                        }
                    )

                    AnimatedVisibility(visible = expanded) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(bottom = 4.dp)
                        ) {
                            hunk.lines.forEach { line ->
                                DiffCodeLine(line = line)
                            }
                        }
                    }

                    if (index < file.hunks.lastIndex) {
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HunkHeader(
    hunk: DiffHunk,
    expanded: Boolean,
    onToggle: () -> Unit,
    onAskAgent: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .background(DiffHunkBg)
            .clickable(onClick = onToggle)
            .padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = if (expanded) {
                Icons.Rounded.ExpandLess
            } else {
                Icons.Rounded.ExpandMore
            },
            contentDescription = if (expanded) "Daralt" else "Genişlet",
            tint = DiffHunkFg,
            modifier = Modifier.size(20.dp)
        )

        Text(
            text = hunk.header,
            modifier = Modifier.weight(1f),
            color = DiffHunkFg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.bodySmall
        )

        TextButton(
            onClick = onAskAgent,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            colors = ButtonDefaults.textButtonColors(contentColor = DiffHunkFg)
        ) {
            Icon(
                imageVector = Icons.Rounded.QuestionAnswer,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "Sor",
                style = MaterialTheme.typography.labelMedium,
                color = DiffHunkFg,
                modifier = Modifier.padding(start = 5.dp)
            )
        }
    }
}

@Composable
private fun DiffCodeLine(line: DiffLine) {
    val background = when (line.type) {
        DiffLineType.ADDED -> DiffAddBg
        DiffLineType.REMOVED -> DiffDelBg
        else -> MaterialTheme.colorScheme.surfaceContainer
    }

    val contentColor = when (line.type) {
        DiffLineType.ADDED -> DiffAddFg
        DiffLineType.REMOVED -> DiffDelFg
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    val oldNum = line.oldLineNumber?.toString()?.padStart(4) ?: "    "
    val newNum = line.newLineNumber?.toString()?.padStart(4) ?: "    "

    Row(
        modifier = Modifier
            .defaultMinSize(minWidth = 360.dp)
            .fillMaxWidth()
            .background(background)
            .padding(horizontal = 10.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "$oldNum $newNum  ",
            color = contentColor.copy(alpha = 0.55f),
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            lineHeight = 18.sp,
            softWrap = false
        )

        Text(
            text = line.content,
            color = contentColor,
            softWrap = false,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.5.sp,
            lineHeight = 18.sp
        )
    }
}
