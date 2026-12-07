package dev.agypocket.app.ui.screens

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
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
import dev.agypocket.app.ui.theme.ToneDanger
import dev.agypocket.app.ui.theme.ToneSuccess
import dev.agypocket.app.ui.theme.ToneWarning
import dev.agypocket.app.util.WebPreviewHelper
import java.util.concurrent.atomic.AtomicLong

private const val DESKTOP_USER_AGENT =
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

private val DEFAULT_DEV_URLS = listOf(
    "http://127.0.0.1:3000",
    "http://127.0.0.1:5173",
    "http://127.0.0.1:8080",
    "http://127.0.0.1:4200"
)

private data class WebConsoleEntry(
    val id: Long,
    val level: String,
    val message: String,
    val source: String
)

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebPreviewScreen(
    repo: AgentRepository,
    onOpenDrawer: () -> Unit,
    onSendErrorToChat: (String) -> Unit
) {
    val context = LocalContext.current
    val targetUrl by repo.webPreviewUrl.collectAsState()
    val localHtml by repo.webPreviewHtml.collectAsState()
    val detectedUrls by repo.detectedWebUrls.collectAsState()

    var addressInput by remember(targetUrl, localHtml) {
        mutableStateOf(localHtml?.first ?: targetUrl)
    }
    var loadingProgress by remember { mutableIntStateOf(100) }
    var isLoading by remember { mutableStateOf(false) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var desktopMode by remember { mutableStateOf(false) }
    var showConsole by remember { mutableStateOf(false) }
    var pageError by remember { mutableStateOf<String?>(null) }
    var browserNotice by remember { mutableStateOf<String?>(null) }
    var consoleLogs by remember { mutableStateOf<List<WebConsoleEntry>>(emptyList()) }
    val consoleIdGen = remember { AtomicLong(1L) }

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    val defaultMobileUa = remember {
        runCatching { WebSettings.getDefaultUserAgent(context) }.getOrDefault("")
    }

    fun navigateToInput(raw: String) {
        val safe = WebPreviewHelper.normalizeUserUrl(raw)
        if (safe == null) {
            pageError = "Yalnızca geçerli http:// veya https:// adresleri açılabilir."
            return
        }
        pageError = null
        browserNotice = null
        repo.openWebPreviewUrl(safe)
        addressInput = safe
        webViewRef?.loadUrl(safe)
    }

    // Back gesture steps inside WebView history before returning to Chat
    BackHandler(enabled = canGoBack) {
        webViewRef?.goBack()
    }

    LaunchedEffect(targetUrl, localHtml) {
        val wv = webViewRef ?: return@LaunchedEffect
        val htmlPair = localHtml
        if (htmlPair != null) {
            pageError = null
            addressInput = htmlPair.first
            wv.loadDataWithBaseURL(
                "http://127.0.0.1/",
                htmlPair.second,
                "text/html",
                "UTF-8",
                null
            )
        } else if (WebPreviewHelper.isAllowedWebUrl(targetUrl)) {
            if (wv.url != targetUrl) {
                pageError = null
                wv.loadUrl(targetUrl)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.let { wv ->
                runCatching {
                    wv.stopLoading()
                    wv.loadUrl("about:blank")
                    wv.clearHistory()
                    wv.removeAllViews()
                    wv.destroy()
                }
            }
            webViewRef = null
        }
    }

    val errorCount = remember(consoleLogs) {
        consoleLogs.count { it.level == "ERROR" }
    }

    val quickUrls = remember(detectedUrls) {
        val merged = LinkedHashSet<String>()
        detectedUrls.forEach { merged.add(it) }
        DEFAULT_DEV_URLS.forEach { merged.add(it) }
        merged.toList().take(8)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ClaudeBg)
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
    ) {
        // Top browser chrome bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(54.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onOpenDrawer) {
                Icon(Icons.Default.Menu, contentDescription = "Menü", tint = ClaudeInk)
            }

            // Address input bar
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(ClaudeSurface)
                    .border(0.75.dp, ClaudeBorder, RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BasicTextField(
                    value = addressInput,
                    onValueChange = { addressInput = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = FontFamily.Monospace,
                        color = ClaudeInk
                    ),
                    cursorBrush = SolidColor(ClaudeTerracotta),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Go
                    ),
                    keyboardActions = KeyboardActions(
                        onGo = { navigateToInput(addressInput) }
                    ),
                    modifier = Modifier.weight(1f)
                )
            }

            IconButton(
                onClick = {
                    if (isLoading) {
                        webViewRef?.stopLoading()
                    } else if (localHtml != null) {
                        val htmlPair = localHtml
                        if (htmlPair != null) {
                            webViewRef?.loadDataWithBaseURL(
                                "http://127.0.0.1/",
                                htmlPair.second,
                                "text/html",
                                "UTF-8",
                                null
                            )
                        }
                    } else {
                        val cur = webViewRef?.url
                        if (!cur.isNullOrBlank() && WebPreviewHelper.isAllowedWebUrl(cur)) {
                            webViewRef?.reload()
                        } else {
                            navigateToInput(addressInput)
                        }
                    }
                }
            ) {
                Icon(
                    imageVector = if (isLoading) Icons.Default.Close else Icons.Default.Refresh,
                    contentDescription = if (isLoading) "Durdur" else "Yenile",
                    tint = ClaudeInk
                )
            }

            IconButton(
                onClick = {
                    val toOpen = if (localHtml == null) addressInput else targetUrl
                    WebPreviewHelper.openInExternalBrowser(context, toOpen)
                        .onSuccess { browserNotice = "Harici tarayıcıda açıldı." }
                        .onFailure { err -> browserNotice = err.message }
                }
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = "Harici tarayıcıda aç",
                    tint = ClaudeTerracotta
                )
            }
        }

        if (isLoading && loadingProgress in 1..99) {
            LinearProgressIndicator(
                progress = { loadingProgress / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
                color = ClaudeTerracotta,
                trackColor = ClaudeBorder
            )
        } else {
            HorizontalDivider(thickness = 0.5.dp, color = ClaudeBorder)
        }

        // Secondary toolbar: Nav back/forward + Mobile/Desktop toggle + Console toggle + Quick URLs
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ClaudeSurface.copy(alpha = 0.7f))
                .padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = { webViewRef?.goBack() },
                enabled = canGoBack
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Geri",
                    tint = if (canGoBack) ClaudeInk else ClaudeSubtle,
                    modifier = Modifier.size(19.dp)
                )
            }
            IconButton(
                onClick = { webViewRef?.goForward() },
                enabled = canGoForward
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = "İleri",
                    tint = if (canGoForward) ClaudeInk else ClaudeSubtle,
                    modifier = Modifier.size(19.dp)
                )
            }
            IconButton(
                onClick = {
                    desktopMode = !desktopMode
                    webViewRef?.let { wv ->
                        wv.settings.userAgentString = if (desktopMode) DESKTOP_USER_AGENT else defaultMobileUa
                        wv.settings.useWideViewPort = desktopMode
                        wv.settings.loadWithOverviewMode = desktopMode
                        wv.reload()
                    }
                }
            ) {
                Icon(
                    imageVector = if (desktopMode) Icons.Default.DesktopWindows else Icons.Default.PhoneAndroid,
                    contentDescription = if (desktopMode) "Masaüstü görünüm" else "Mobil görünüm",
                    tint = if (desktopMode) ClaudeTerracotta else ClaudeMuted,
                    modifier = Modifier.size(19.dp)
                )
            }
            IconButton(onClick = { showConsole = !showConsole }) {
                Icon(
                    imageVector = Icons.Default.BugReport,
                    contentDescription = "Konsol logları",
                    tint = when {
                        errorCount > 0 -> ToneDanger
                        showConsole -> ClaudeTerracotta
                        else -> ClaudeMuted
                    },
                    modifier = Modifier.size(19.dp)
                )
            }

            // Detected & common dev server quick chips
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState())
                    .padding(end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                quickUrls.forEach { preset ->
                    val active = localHtml == null && addressInput.trimEnd('/') == preset.trimEnd('/')
                    val shortLabel = preset
                        .removePrefix("http://")
                        .removePrefix("https://")
                        .removePrefix("127.0.0.1")
                        .let { if (it.startsWith(":")) "localhost$it" else it }
                        .take(26)
                    Text(
                        text = shortLabel,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = if (active) ClaudeTerracotta else ClaudeMuted,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (active) ClaudeTerracottaSoft else ClaudeSurfaceRaised)
                            .clickable { navigateToInput(preset) }
                            .padding(horizontal = 9.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // Inline error or notice bar with 1-tap External Browser fallback
        AnimatedVisibility(visible = !pageError.isNullOrBlank() || !browserNotice.isNullOrBlank()) {
            val isErr = !pageError.isNullOrBlank()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(if (isErr) ToneDanger.copy(alpha = 0.14f) else ToneSuccess.copy(alpha = 0.12f))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = pageError ?: browserNotice.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isErr) ToneDanger else ToneSuccess,
                    modifier = Modifier.weight(1f)
                )
                if (isErr && localHtml == null) {
                    Text(
                        text = "Harici Tarayıcı",
                        style = MaterialTheme.typography.labelMedium,
                        color = ClaudeTerracotta,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(ClaudeTerracottaSoft)
                            .clickable {
                                WebPreviewHelper.openInExternalBrowser(context, addressInput)
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // Live sandboxed WebView viewport
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.builtInZoomControls = true
                        settings.displayZoomControls = false
                        // Strict file/content isolation per android-intent-security
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        @Suppress("DEPRECATION")
                        settings.allowFileAccessFromFileURLs = false
                        @Suppress("DEPRECATION")
                        settings.allowUniversalAccessFromFileURLs = false
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE

                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val nextUrl = request?.url?.toString().orEmpty()
                                return !WebPreviewHelper.isAllowedWebUrl(nextUrl)
                            }

                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                isLoading = true
                                pageError = null
                                if (!url.isNullOrBlank() && url != "about:blank" && localHtml == null) {
                                    addressInput = url
                                }
                                canGoBack = view?.canGoBack() == true
                                canGoForward = view?.canGoForward() == true
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                isLoading = false
                                loadingProgress = 100
                                canGoBack = view?.canGoBack() == true
                                canGoForward = view?.canGoForward() == true
                            }

                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: WebResourceError?
                            ) {
                                if (request?.isForMainFrame == true) {
                                    isLoading = false
                                    val desc = error?.description?.toString().orEmpty()
                                    pageError = when {
                                        desc.contains("CLEARTEXT", ignoreCase = true) ->
                                            "Yerleşik WebView yalnızca localhost veya HTTPS'e izin verir. Bu LAN adresini Harici Tarayıcıda açabilirsiniz."
                                        desc.contains("CONNECTION_REFUSED", ignoreCase = true) ->
                                            "Sunucuya bağlanılamadı ($addressInput). Dev sunucusu çalışıyor mu?"
                                        else -> "Sayfa yüklenemedi: $desc"
                                    }
                                }
                            }
                        }

                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                loadingProgress = newProgress
                            }

                            override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                                if (consoleMessage != null) {
                                    val level = consoleMessage.messageLevel()?.name ?: "LOG"
                                    val entry = WebConsoleEntry(
                                        id = consoleIdGen.getAndIncrement(),
                                        level = level,
                                        message = consoleMessage.message().orEmpty(),
                                        source = "${consoleMessage.sourceId().orEmpty().substringAfterLast('/')}:${consoleMessage.lineNumber()}"
                                    )
                                    consoleLogs = (consoleLogs + entry).takeLast(120)
                                }
                                return true
                            }
                        }

                        webViewRef = this
                        val initialHtml = localHtml
                        if (initialHtml != null) {
                            loadDataWithBaseURL(
                                "http://127.0.0.1/",
                                initialHtml.second,
                                "text/html",
                                "UTF-8",
                                null
                            )
                        } else if (WebPreviewHelper.isAllowedWebUrl(targetUrl)) {
                            loadUrl(targetUrl)
                        }
                    }
                }
            )
        }

        // Collapsible DevTools Console Drawer
        AnimatedVisibility(visible = showConsole) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .background(ClaudeCodeBg)
            ) {
                HorizontalDivider(thickness = 0.75.dp, color = ClaudeBorder)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ClaudeSurface)
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Konsol (${consoleLogs.size}" + if (errorCount > 0) " · $errorCount hata)" else ")",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (errorCount > 0) ToneDanger else ClaudeInk
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (consoleLogs.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(ClaudeTerracottaSoft)
                                    .clickable {
                                        val report = consoleLogs
                                            .takeLast(20)
                                            .joinToString("\n") { "[${it.level}] (${it.source}) ${it.message}" }
                                        onSendErrorToChat(
                                            "Web önizlemede ($addressInput) şu konsol çıktıları/hataları oluştu, inceleyip düzelt:\n\n```text\n$report\n```"
                                        )
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Send,
                                    contentDescription = null,
                                    tint = ClaudeTerracotta,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = "Ajana gönder",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ClaudeTerracotta
                                )
                            }
                            Spacer(Modifier.width(4.dp))
                        }
                        IconButton(onClick = { consoleLogs = emptyList() }) {
                            Icon(
                                imageVector = Icons.Default.DeleteSweep,
                                contentDescription = "Konsolu temizle",
                                tint = ClaudeMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (consoleLogs.isEmpty()) {
                        item(key = "console_empty", contentType = "empty") {
                            Text(
                                text = "Henüz JS konsol çıktısı yok.",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.5.sp,
                                color = ClaudeSubtle
                            )
                        }
                    } else {
                        items(
                            items = consoleLogs,
                            key = { it.id },
                            contentType = { it.level }
                        ) { entry ->
                            val color = when (entry.level) {
                                "ERROR" -> ToneDanger
                                "WARNING" -> ToneWarning
                                else -> ClaudeInk
                            }
                            Text(
                                text = "[${entry.level}] ${entry.message} (${entry.source})",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp,
                                color = color,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}
