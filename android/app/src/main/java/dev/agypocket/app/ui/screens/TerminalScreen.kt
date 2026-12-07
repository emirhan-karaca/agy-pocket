package dev.agypocket.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.agypocket.app.data.repository.AgentRepository
import dev.agypocket.app.ui.theme.ClaudeBg
import dev.agypocket.app.ui.theme.ClaudeBorder
import dev.agypocket.app.ui.theme.ClaudeCodeBg
import dev.agypocket.app.ui.theme.ClaudeInk
import dev.agypocket.app.ui.theme.ClaudeMuted
import dev.agypocket.app.ui.theme.ClaudeSubtle
import dev.agypocket.app.ui.theme.ClaudeSurface
import dev.agypocket.app.ui.theme.ClaudeSurfaceRaised
import dev.agypocket.app.ui.theme.ClaudeTerracotta
import dev.agypocket.app.ui.theme.ClaudeTerracottaSoft
import dev.agypocket.app.util.MarkdownParser
import dev.agypocket.app.util.WebPreviewHelper

@Composable
fun TerminalScreen(
    repo: AgentRepository,
    onOpenDrawer: () -> Unit,
    onOpenWebPreview: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val terminalOutput by repo.terminalOutput.collectAsState()
    val debugLogs by repo.debugLogs.collectAsState()
    val detectedWebUrls by repo.detectedWebUrls.collectAsState()
    var selectedTab by remember { mutableIntStateOf(0) }
    var commandText by remember { mutableStateOf("") }

    val shellScroll = rememberScrollState()
    val logListState = rememberLazyListState()

    LaunchedEffect(terminalOutput.length) {
        shellScroll.scrollTo(shellScroll.maxValue)
    }
    LaunchedEffect(debugLogs.size) {
        if (debugLogs.isNotEmpty()) {
            logListState.scrollToItem(debugLogs.lastIndex)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ClaudeBg)
    ) {
        // Minimal top bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(54.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onOpenDrawer) {
                    Icon(Icons.Default.Menu, contentDescription = "Menü", tint = ClaudeInk)
                }
                Text(text = "Dahili Terminal", style = MaterialTheme.typography.titleMedium)
            }
            if (selectedTab == 0) {
                IconButton(onClick = { repo.clearTerminal() }) {
                    Icon(Icons.Default.DeleteSweep, contentDescription = "Temizle", tint = ClaudeMuted)
                }
            }
        }

        // Segmented switcher: Kabuk vs ACP Logları
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(ClaudeSurface)
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf("Kabuk (sh + agy)", "ACP Logları (${debugLogs.size})").forEachIndexed { idx, label ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (selectedTab == idx) ClaudeSurfaceRaised else Color.Transparent)
                        .clickable { selectedTab = idx }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selectedTab == idx) ClaudeInk else ClaudeMuted
                    )
                }
            }
        }

        HorizontalDivider(thickness = 0.5.dp, color = ClaudeBorder)

        if (selectedTab == 0) {
            // Quick shell presets
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("agy --version", "ls -la", "pwd", "env | grep -E 'HOME|SHELL|SSL'").forEach { preset ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(ClaudeSurface)
                            .clickable { repo.runTerminalCommand(preset) }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = preset,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.5.sp,
                            color = ClaudeMuted
                        )
                    }
                }
            }

            // Quick dev-server preview bar when localhost/web URL is detected
            val liveUrl = detectedWebUrls.firstOrNull()
            if (liveUrl != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(ClaudeSurface)
                        .border(0.5.dp, ClaudeBorder, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Language,
                        contentDescription = null,
                        tint = ClaudeTerracotta,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = liveUrl,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        color = ClaudeInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "Önizle",
                        style = MaterialTheme.typography.labelMedium,
                        color = ClaudeTerracotta,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(ClaudeTerracottaSoft)
                            .clickable { onOpenWebPreview(liveUrl) }
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = "Harici tarayıcıda aç",
                        tint = ClaudeMuted,
                        modifier = Modifier
                            .size(19.dp)
                            .clickable { WebPreviewHelper.openInExternalBrowser(context, liveUrl) }
                    )
                }
            }

            // Terminal output viewport (renders ANSI color codes cleanly)
            val styledTerminal = remember(terminalOutput) {
                MarkdownParser.parseAnsiOnly(terminalOutput.ifBlank { "$ " })
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(ClaudeCodeBg)
                    .border(0.5.dp, ClaudeBorder, RoundedCornerShape(14.dp))
                    .verticalScroll(shellScroll)
                    .padding(12.dp)
            ) {
                Text(
                    text = styledTerminal,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = ClaudeInk
                )
            }

            // Command composer with clean edge-to-edge IME inset
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(ClaudeSurface)
                    .border(0.75.dp, ClaudeBorder, RoundedCornerShape(22.dp))
                    .padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "$ ",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 14.sp,
                    color = ClaudeTerracotta
                )
                Box(modifier = Modifier.weight(1f)) {
                    if (commandText.isEmpty()) {
                        Text(
                            text = "Komut yazın (ör. agy --version)...",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp,
                            color = ClaudeSubtle
                        )
                    }
                    BasicTextField(
                        value = commandText,
                        onValueChange = { commandText = it },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = FontFamily.Monospace,
                            color = ClaudeInk
                        ),
                        cursorBrush = SolidColor(ClaudeTerracotta),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(
                            onSend = {
                                if (commandText.isNotBlank()) {
                                    val cmd = commandText
                                    commandText = ""
                                    repo.runTerminalCommand(cmd)
                                }
                            }
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(if (commandText.isNotBlank()) ClaudeTerracotta else ClaudeSurfaceRaised)
                        .clickable(enabled = commandText.isNotBlank()) {
                            val cmd = commandText
                            commandText = ""
                            repo.runTerminalCommand(cmd)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.ArrowUpward,
                        contentDescription = "Çalıştır",
                        tint = if (commandText.isNotBlank()) Color.White else ClaudeSubtle,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
        } else {
            val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            LazyColumn(
                state = logListState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(ClaudeCodeBg),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 12.dp + navBottom),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (debugLogs.isEmpty()) {
                    item(key = "no_logs", contentType = "empty") {
                        Text(
                            text = "Henüz ACP logu kaydedilmedi.",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            color = ClaudeSubtle
                        )
                    }
                } else {
                    items(
                        items = debugLogs,
                        key = { it.id },
                        contentType = { "log" }
                    ) { entry ->
                        val line = entry.text
                        Text(
                            text = line,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp,
                            color = when {
                                line.startsWith("[stderr]") || line.contains("err", ignoreCase = true) ->
                                    ClaudeTerracotta
                                line.startsWith("[tx]") -> ClaudeMuted
                                else -> ClaudeInk
                            }
                        )
                    }
                }
            }
        }
    }
}
