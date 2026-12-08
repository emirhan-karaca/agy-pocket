package dev.agypocket.app.ui.screens

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.charset.StandardCharsets
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.agypocket.app.data.model.FileContentResponse
import dev.agypocket.app.data.model.FileEntry
import dev.agypocket.app.data.model.GitDiffResponse
import dev.agypocket.app.data.model.GitStatusResponse
import dev.agypocket.app.data.repository.AgentRepository
import dev.agypocket.app.ui.components.AgySegmentedButton
import dev.agypocket.app.ui.components.DiffReviewPanel
import dev.agypocket.app.ui.components.MetricChip
import dev.agypocket.app.ui.theme.ClaudeBg
import dev.agypocket.app.ui.theme.ClaudeBorder
import dev.agypocket.app.ui.theme.ClaudeInk
import dev.agypocket.app.ui.theme.ClaudeMuted
import dev.agypocket.app.ui.theme.ClaudeSubtle
import dev.agypocket.app.ui.theme.ClaudeSurface
import dev.agypocket.app.ui.theme.ClaudeTerracotta
import dev.agypocket.app.ui.theme.ClaudeTerracottaSoft
import dev.agypocket.app.ui.theme.DiffAddAccent
import dev.agypocket.app.ui.theme.DiffDelAccent
import dev.agypocket.app.ui.theme.ToneDanger
import dev.agypocket.app.ui.theme.ToneSuccess
import dev.agypocket.app.ui.theme.ToneWarning
import dev.agypocket.app.util.ApkInstaller
import dev.agypocket.app.util.DiffParser

@Composable
fun DiffExplorerScreen(
    repo: AgentRepository,
    onOpenDrawer: () -> Unit,
    onOpenHtmlInWebPreview: (title: String, html: String) -> Unit = { _, _ -> },
    onSendToAgent: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val uiScope = rememberCoroutineScope()
    val gitStatus by repo.gitStatus.collectAsState()
    val gitDiff by repo.gitDiff.collectAsState()
    val currentDirPath by repo.currentDirPath.collectAsState()
    val fileEntries by repo.fileEntries.collectAsState()
    val openFile by repo.openFile.collectAsState()
    val errorMessage by repo.explorerError.collectAsState()
    val apkInstallingPath by repo.apkInstallingPath.collectAsState()

    var selectedTab by remember { mutableIntStateOf(0) }
    var selectedDiffFile by remember { mutableStateOf<String?>(null) }
    var installNotice by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var previewImage by remember { mutableStateOf<Pair<String, ImageBitmap>?>(null) }

    val handleOpenHtmlFile: (String) -> Unit = { relPath ->
        installNotice = false to "HTML dosyası hazırlanıyor..."
        repo.prepareWorkspaceFile(
            relativePath = relPath,
            onReady = { file ->
                uiScope.launch {
                    val html = withContext(Dispatchers.IO) {
                        runCatching { file.readText(StandardCharsets.UTF_8) }.getOrNull()
                    }
                    if (html != null) {
                        installNotice = null
                        onOpenHtmlInWebPreview(file.name, html)
                    } else {
                        installNotice = true to "HTML dosyası okunamadı."
                    }
                }
            },
            onError = { err -> installNotice = true to err }
        )
    }

    val handleOpenImageFile: (String) -> Unit = { relPath ->
        installNotice = false to "Görsel yükleniyor..."
        repo.prepareWorkspaceFile(
            relativePath = relPath,
            onReady = { file ->
                uiScope.launch {
                    val bmp = withContext(Dispatchers.IO) {
                        runCatching { BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap() }.getOrNull()
                    }
                    if (bmp != null) {
                        installNotice = null
                        previewImage = relPath to bmp
                    } else {
                        installNotice = true to "Görsel çözümlenemedi."
                    }
                }
            },
            onError = { err -> installNotice = true to err }
        )
    }

    val handleInstallApk: (String) -> Unit = { relPath ->
        installNotice = false to "APK hazırlanıyor..."
        repo.prepareApkForInstall(
            relativePath = relPath,
            onReady = { apkFile ->
                ApkInstaller.installApk(context, apkFile)
                    .onSuccess {
                        installNotice = false to "Paket yükleyici açıldı: ${apkFile.name}"
                    }
                    .onFailure { err ->
                        installNotice = true to (err.message ?: "APK yükleyici başlatılamadı")
                    }
            },
            onError = { errMsg ->
                installNotice = true to errMsg
            }
        )
    }

    LaunchedEffect(Unit) {
        repo.refreshGitAndFiles()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ClaudeBg)
    ) {
        // Minimal top bar with drawer menu button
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
                Text(
                    text = "Değişiklikler",
                    style = MaterialTheme.typography.titleMedium
                )
                gitStatus?.branch?.let { branch ->
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = branch,
                        style = MaterialTheme.typography.bodySmall,
                        color = ClaudeTerracotta,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(ClaudeTerracottaSoft)
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
            IconButton(onClick = { repo.refreshGitAndFiles() }) {
                Icon(Icons.Default.Refresh, contentDescription = "Yenile", tint = ClaudeMuted)
            }
        }

        // Segmented switcher
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(ClaudeSurface)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            val changedCount = gitStatus?.files?.size ?: 0
            AgySegmentedButton(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = if (changedCount > 0) "Git Diff ($changedCount)" else "Git Diff",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (selectedTab == 0) ClaudeInk else ClaudeMuted
                )
            }
            AgySegmentedButton(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = "Dosyalar",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (selectedTab == 1) ClaudeInk else ClaudeMuted
                )
            }
        }

        Spacer(Modifier.height(4.dp))
        HorizontalDivider(thickness = 0.5.dp, color = ClaudeBorder)

        if (!errorMessage.isNullOrBlank()) {
            Text(
                text = errorMessage.orEmpty(),
                color = ToneDanger,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            )
        }

        installNotice?.let { (isError, msg) ->
            Text(
                text = msg,
                color = if (isError) ToneDanger else ToneSuccess,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(if (isError) ToneDanger.copy(alpha = 0.12f) else ToneSuccess.copy(alpha = 0.12f))
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }

        if (selectedTab == 0) {
            GitDiffPane(
                gitStatus = gitStatus,
                gitDiff = gitDiff,
                selectedFile = selectedDiffFile,
                onSelectFile = { f ->
                    selectedDiffFile = f
                    repo.loadFileDiff(f)
                },
                onSendToAgent = onSendToAgent
            )
        } else {
            FileExplorerPane(
                currentDirPath = currentDirPath,
                entries = fileEntries,
                openFile = openFile,
                previewImage = previewImage,
                apkInstallingPath = apkInstallingPath,
                onBrowseDirectory = {
                    previewImage = null
                    repo.browseDirectory(it)
                },
                onOpenFile = { repo.openFilePreview(it) },
                onCloseFile = {
                    previewImage = null
                    repo.closeFilePreview()
                },
                onInstallApk = handleInstallApk,
                onOpenHtml = handleOpenHtmlFile,
                onOpenImage = handleOpenImageFile
            )
        }
    }
}

@Composable
private fun GitDiffPane(
    gitStatus: GitStatusResponse?,
    gitDiff: GitDiffResponse?,
    selectedFile: String?,
    onSelectFile: (String?) -> Unit,
    onSendToAgent: (String) -> Unit
) {
    var diffQuery by rememberSaveable { mutableStateOf("") }

    val parsedDiff = remember(gitDiff?.diff) {
        DiffParser.parse(gitDiff?.diff.orEmpty())
    }

    val visibleFiles = remember(parsedDiff, diffQuery) {
        val query = diffQuery.trim()
        if (query.isEmpty()) {
            parsedDiff.files
        } else {
            parsedDiff.files.filter { file ->
                file.displayPath.contains(query, ignoreCase = true) ||
                    file.hunks.any { hunk ->
                        hunk.header.contains(query, ignoreCase = true) ||
                            hunk.lines.any { line ->
                                line.content.contains(query, ignoreCase = true)
                            }
                    }
            }
        }
    }

    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
    ) {
        if (!gitStatus?.files.isNullOrEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item(key = "all", contentType = "pill") {
                    DiffFileChip(
                        label = "Tümü",
                        selected = selectedFile == null,
                        onClick = { onSelectFile(null) }
                    )
                }
                items(
                    items = gitStatus?.files.orEmpty(),
                    key = { it.path },
                    contentType = { "pill" }
                ) { f ->
                    DiffFileChip(
                        label = "${f.badge} ${f.path.substringAfterLast('/')}",
                        selected = selectedFile == f.path,
                        onClick = { onSelectFile(f.path) }
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (gitStatus?.isGit == false) {
                            "Bu klasörde git deposu yok"
                        } else {
                            "${parsedDiff.files.size} dosya değişti"
                        },
                        color = if (gitStatus?.isGit == false) ToneWarning else ClaudeMuted,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }

                if (parsedDiff.additions > 0 || parsedDiff.deletions > 0) {
                    MetricChip(
                        text = "+${parsedDiff.additions}",
                        color = DiffAddAccent
                    )
                    Spacer(Modifier.width(6.dp))
                    MetricChip(
                        text = "-${parsedDiff.deletions}",
                        color = DiffDelAccent
                    )
                }
            }

            if (parsedDiff.files.isNotEmpty() || diffQuery.isNotBlank()) {
                OutlinedTextField(
                    value = diffQuery,
                    onValueChange = { diffQuery = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = "Dosya veya kod içinde ara",
                            style = MaterialTheme.typography.bodyMedium,
                            color = ClaudeSubtle
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = ClaudeMuted
                        )
                    },
                    trailingIcon = {
                        if (diffQuery.isNotBlank()) {
                            IconButton(onClick = { diffQuery = "" }) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Aramayı temizle",
                                    tint = ClaudeMuted
                                )
                            }
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = ClaudeSurface,
                        unfocusedContainerColor = ClaudeSurface,
                        focusedBorderColor = ClaudeTerracotta,
                        unfocusedBorderColor = ClaudeBorder,
                        cursorColor = ClaudeTerracotta,
                        focusedTextColor = ClaudeInk,
                        unfocusedTextColor = ClaudeInk
                    )
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 8.dp,
                bottom = 24.dp + navBottom
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(
                items = visibleFiles,
                key = { it.stableKey },
                contentType = { "diff_file" }
            ) { file ->
                DiffReviewPanel(
                    file = file,
                    searchQuery = diffQuery.trim(),
                    onAskAgent = { selectedDiffObj, hunk ->
                        val maxLines = 220
                        val snippetLines = hunk.lines.take(maxLines)
                        val prompt = buildString {
                            append("Şu değişikliği incele ve neden gerekli olduğunu açıkla.\n\n")
                            append("Dosya: ${selectedDiffObj.displayPath}\n")
                            append("Hunk: ${hunk.header}\n\n")
                            append("```diff\n")
                            snippetLines.forEach { line ->
                                appendLine(line.content)
                            }
                            if (hunk.lines.size > maxLines) {
                                appendLine("... (+${hunk.lines.size - maxLines} satır daha)")
                            }
                            append("```")
                        }
                        onSendToAgent(prompt)
                    }
                )
            }

            if (visibleFiles.isEmpty()) {
                item(key = "empty_diff", contentType = "empty") {
                    EmptyDiffState(
                        hasQuery = diffQuery.isNotBlank(),
                        isGitRepo = gitStatus?.isGit != false,
                        onClearQuery = { diffQuery = "" }
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyDiffState(
    hasQuery: Boolean,
    isGitRepo: Boolean,
    onClearQuery: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 24.dp),
        shape = RoundedCornerShape(16.dp),
        color = ClaudeSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = when {
                    hasQuery -> "Aramanızla eşleşen değişiklik bulunamadı."
                    !isGitRepo -> "Bu çalışma alanı bir Git deposu değil."
                    else -> "Bekleyen kod değişikliği yok."
                },
                style = MaterialTheme.typography.titleSmall,
                color = ClaudeInk
            )
            Text(
                text = when {
                    hasQuery -> "Farklı bir dosya adı veya kod ifadesi deneyin."
                    !isGitRepo -> "Dosyalar sekmesinden proje dosyalarını inceleyebilirsiniz."
                    else -> "Ajan bir dosyayı düzenlediğinde değişiklikler dosya ve hunk bazında burada görünecek."
                },
                style = MaterialTheme.typography.bodySmall,
                color = ClaudeMuted
            )
            if (hasQuery) {
                OutlinedButton(onClick = onClearQuery) {
                    Text(text = "Aramayı temizle")
                }
            }
        }
    }
}

@Composable
private fun DiffFileChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) ClaudeTerracottaSoft else ClaudeSurface)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) ClaudeTerracotta else ClaudeMuted
        )
    }
}

@Composable
private fun FileExplorerPane(
    currentDirPath: String,
    entries: List<FileEntry>,
    openFile: FileContentResponse?,
    previewImage: Pair<String, ImageBitmap>?,
    apkInstallingPath: String?,
    onBrowseDirectory: (String) -> Unit,
    onOpenFile: (String) -> Unit,
    onCloseFile: () -> Unit,
    onInstallApk: (String) -> Unit,
    onOpenHtml: (String) -> Unit,
    onOpenImage: (String) -> Unit
) {
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    if (previewImage != null) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ClaudeSurface)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onCloseFile) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri", tint = ClaudeInk)
                }
                Text(
                    text = previewImage.first,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    color = ClaudeInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp)
                    .padding(bottom = navBottom),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    bitmap = previewImage.second,
                    contentDescription = previewImage.first,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(12.dp))
                )
            }
        }
        return
    }

    if (openFile != null) {
        val isApkPreview = openFile.relativePath.endsWith(".apk", ignoreCase = true)
        val isHtmlPreview = openFile.relativePath.endsWith(".html", ignoreCase = true) ||
            openFile.relativePath.endsWith(".htm", ignoreCase = true)
        val isInstallingPreview = apkInstallingPath == openFile.relativePath
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ClaudeSurface)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onCloseFile) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri", tint = ClaudeInk)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = openFile.relativePath,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        color = ClaudeInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = formatSize(openFile.size) + if (openFile.truncated) " (kırpıldı)" else "",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                if (isHtmlPreview) {
                    Row(
                        modifier = Modifier
                            .padding(end = 6.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(ClaudeTerracottaSoft)
                            .clickable { onOpenHtml(openFile.relativePath) }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Language,
                            contentDescription = "Tarayıcıda Aç",
                            tint = ClaudeTerracotta,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "Tarayıcıda Aç",
                            style = MaterialTheme.typography.labelMedium,
                            color = ClaudeTerracotta
                        )
                    }
                }
                if (isApkPreview) {
                    Row(
                        modifier = Modifier
                            .padding(end = 6.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(ToneSuccess.copy(alpha = 0.18f))
                            .clickable(enabled = !isInstallingPreview) {
                                onInstallApk(openFile.relativePath)
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.SystemUpdateAlt,
                            contentDescription = "APK Kur",
                            tint = ToneSuccess,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = if (isInstallingPreview) "Hazırlanıyor..." else "APK'yı Kur",
                            style = MaterialTheme.typography.labelMedium,
                            color = ToneSuccess
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .horizontalScroll(rememberScrollState())
                    .padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 14.dp + navBottom)
            ) {
                Text(
                    text = openFile.content,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.5.sp,
                    lineHeight = 19.sp,
                    color = ClaudeInk
                )
            }
        }
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (currentDirPath.isNotBlank()) {
                IconButton(
                    onClick = {
                        val parent = currentDirPath.substringBeforeLast('/', "")
                        onBrowseDirectory(parent)
                    },
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Üst klasör",
                        tint = ClaudeTerracotta,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(Modifier.width(4.dp))
            }
            Text(
                text = "/$currentDirPath",
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
                color = ClaudeMuted
            )
        }

        HorizontalDivider(thickness = 0.5.dp, color = ClaudeBorder)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = navBottom + 12.dp)
        ) {
            items(
                items = entries,
                key = { it.relativePath },
                contentType = {
                    val lower = it.name.lowercase()
                    when {
                        it.isDir -> "dir"
                        lower.endsWith(".apk") -> "apk"
                        lower.endsWith(".html") || lower.endsWith(".htm") -> "html"
                        lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".webp") -> "image"
                        else -> "file"
                    }
                }
            ) { entry ->
                val lowerName = entry.name.lowercase()
                val isApk = !entry.isDir && lowerName.endsWith(".apk")
                val isHtml = !entry.isDir && (lowerName.endsWith(".html") || lowerName.endsWith(".htm"))
                val isImage = !entry.isDir && (
                    lowerName.endsWith(".png") ||
                        lowerName.endsWith(".jpg") ||
                        lowerName.endsWith(".jpeg") ||
                        lowerName.endsWith(".webp")
                    )
                val isInstalling = apkInstallingPath == entry.relativePath
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            when {
                                entry.isDir -> onBrowseDirectory(entry.relativePath)
                                isApk && !isInstalling -> onInstallApk(entry.relativePath)
                                isImage -> onOpenImage(entry.relativePath)
                                else -> onOpenFile(entry.relativePath)
                            }
                        }
                        .padding(horizontal = 18.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = when {
                            entry.isDir -> Icons.Default.Folder
                            isApk -> Icons.Default.Android
                            isHtml -> Icons.Default.Language
                            isImage -> Icons.Default.Image
                            else -> Icons.AutoMirrored.Filled.InsertDriveFile
                        },
                        contentDescription = null,
                        tint = when {
                            entry.isDir -> ClaudeTerracotta
                            isApk -> ToneSuccess
                            isHtml -> ClaudeTerracotta
                            isImage -> ToneWarning
                            else -> ClaudeMuted
                        },
                        modifier = Modifier.size(19.dp)
                    )
                    Spacer(Modifier.width(14.dp))
                    Text(
                        text = entry.name,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!entry.isDir) {
                        Text(
                            text = formatSize(entry.size),
                            style = MaterialTheme.typography.bodySmall,
                            color = ClaudeSubtle
                        )
                    }
                    if (isHtml) {
                        Spacer(Modifier.width(10.dp))
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(ClaudeTerracottaSoft)
                                .clickable { onOpenHtml(entry.relativePath) }
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Language,
                                contentDescription = "Tarayıcıda Aç",
                                tint = ClaudeTerracotta,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "Önizle",
                                style = MaterialTheme.typography.labelMedium,
                                color = ClaudeTerracotta
                            )
                        }
                    }
                    if (isApk) {
                        Spacer(Modifier.width(10.dp))
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(ToneSuccess.copy(alpha = 0.16f))
                                .clickable(enabled = !isInstalling) {
                                    onInstallApk(entry.relativePath)
                                }
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.SystemUpdateAlt,
                                contentDescription = "APK Kur",
                                tint = ToneSuccess,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = if (isInstalling) "Yükleniyor..." else "Kur",
                                style = MaterialTheme.typography.labelMedium,
                                color = ToneSuccess
                            )
                        }
                    }
                }
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = ClaudeBorder.copy(alpha = 0.55f),
                    modifier = Modifier.padding(start = 50.dp)
                )
            }
        }
    }
}

private fun formatSize(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> "${bytes / (1024 * 1024)} MB"
    bytes >= 1024 -> "${bytes / 1024} KB"
    else -> "$bytes B"
}
