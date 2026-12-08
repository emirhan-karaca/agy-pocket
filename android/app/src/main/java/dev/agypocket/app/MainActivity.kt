package dev.agypocket.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Difference
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import dev.agypocket.app.data.model.ConnectionStatus
import dev.agypocket.app.data.repository.AgentRepository
import dev.agypocket.app.data.repository.RuntimeMode
import dev.agypocket.app.service.AgentForegroundService
import dev.agypocket.app.ui.screens.ChatScreen
import dev.agypocket.app.ui.screens.DiffExplorerScreen
import dev.agypocket.app.ui.screens.OnboardingScreen
import dev.agypocket.app.ui.screens.SettingsScreen
import dev.agypocket.app.ui.screens.TerminalScreen
import dev.agypocket.app.ui.screens.WebPreviewScreen
import dev.agypocket.app.ui.theme.AgyPocketTheme
import dev.agypocket.app.ui.theme.ClaudeBg
import dev.agypocket.app.ui.theme.ClaudeBorder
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
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

private enum class AppDestination {
    CHAT,
    DIFF,
    WEB_PREVIEW,
    TERMINAL,
    SETTINGS
}

class MainActivity : ComponentActivity() {

    private var deepLinkUriState = mutableStateOf<String?>(null)

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Official Android edge-to-edge setup (prevents double IME inset lift & system bar scrims)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }

        handleIncomingIntent(intent)
        requestNotificationPermissionIfNeeded()

        val app = application as AgyPocketApp

        setContent {
            AgyPocketTheme {
                AgyPocketRoot(
                    repo = app.repository,
                    pendingDeepLink = deepLinkUriState.value,
                    onDeepLinkConsumed = { deepLinkUriState.value = null },
                    onStartForegroundService = { AgentForegroundService.start(this) },
                    onStopForegroundService = { AgentForegroundService.stop(this) }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val data = intent?.dataString
        if (!data.isNullOrBlank() && data.startsWith("agypocket://pair", ignoreCase = true)) {
            deepLinkUriState.value = data
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}

@Composable
private fun AgyPocketRoot(
    repo: AgentRepository,
    pendingDeepLink: String?,
    onDeepLinkConsumed: () -> Unit,
    onStartForegroundService: () -> Unit,
    onStopForegroundService: () -> Unit
) {
    val config by repo.config.collectAsState()
    val runtimeMode by repo.runtimeMode.collectAsState()
    val embeddedOnboarded by repo.embeddedOnboarded.collectAsState()
    var forceOnboarding by rememberSaveable { mutableStateOf(false) }
    var destinationName by rememberSaveable { mutableStateOf(AppDestination.CHAT.name) }
    val destination = remember(destinationName) {
        runCatching { AppDestination.valueOf(destinationName) }.getOrDefault(AppDestination.CHAT)
    }
    fun navigateTo(target: AppDestination) {
        destinationName = target.name
    }

    val readyForMain = when (runtimeMode) {
        RuntimeMode.EMBEDDED -> embeddedOnboarded && repo.isEmbeddedBinaryAvailable
        RuntimeMode.BRIDGE -> config.isConfigured
    }

    val lastServiceReady = remember { mutableStateOf(false) }
    val lastDeepLinkSeen = remember { mutableStateOf<String?>(null) }
    SideEffect {
        if (readyForMain && !lastServiceReady.value) {
            lastServiceReady.value = true
            onStartForegroundService()
        } else if (!readyForMain) {
            lastServiceReady.value = false
        }
        if (!pendingDeepLink.isNullOrBlank() && pendingDeepLink != lastDeepLinkSeen.value) {
            lastDeepLinkSeen.value = pendingDeepLink
            forceOnboarding = true
        } else if (pendingDeepLink.isNullOrBlank()) {
            lastDeepLinkSeen.value = null
        }
    }

    if (!readyForMain || forceOnboarding) {
        OnboardingScreen(
            repo = repo,
            pendingDeepLink = pendingDeepLink,
            onDeepLinkConsumed = onDeepLinkConsumed,
            onDone = {
                forceOnboarding = false
                onStartForegroundService()
            }
        )
        return
    }

    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    // Android Back press closes drawer first, then returns to Chat instead of exiting the app
    BackHandler(enabled = drawerState.isOpen || destination != AppDestination.CHAT) {
        if (drawerState.isOpen) {
            scope.launch { drawerState.close() }
        } else {
            navigateTo(AppDestination.CHAT)
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        scrimColor = Color.Black.copy(alpha = 0.55f),
        drawerContent = {
            ClaudeDrawerContent(
                repo = repo,
                currentDestination = destination,
                onSelectDestination = { target ->
                    navigateTo(target)
                    scope.launch { drawerState.close() }
                },
                onNewChat = {
                    repo.startNewSession()
                    navigateTo(AppDestination.CHAT)
                    scope.launch { drawerState.close() }
                },
                onSelectSavedSession = { historyId ->
                    repo.loadSavedSession(historyId)
                    navigateTo(AppDestination.CHAT)
                    scope.launch { drawerState.close() }
                },
                onDeleteSavedSession = { historyId ->
                    repo.deleteSavedSession(historyId)
                },
                onSelectWorkspace = { path ->
                    repo.selectWorkspace(path)
                    navigateTo(AppDestination.CHAT)
                    scope.launch { drawerState.close() }
                },
                onReconnect = {
                    repo.reconnectNow()
                    onStartForegroundService()
                }
            )
        }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(ClaudeBg)
        ) {
            when (destination) {
                AppDestination.CHAT -> ChatScreen(
                    repo = repo,
                    onOpenDrawer = { scope.launch { drawerState.open() } },
                    onOpenDiff = { navigateTo(AppDestination.DIFF) },
                    onOpenWebPreview = { url ->
                        repo.openWebPreviewUrl(url)
                        navigateTo(AppDestination.WEB_PREVIEW)
                    },
                    onOpenAuth = { forceOnboarding = true },
                    onEnsureService = onStartForegroundService
                )

                AppDestination.DIFF -> DiffExplorerScreen(
                    repo = repo,
                    onOpenDrawer = { scope.launch { drawerState.open() } },
                    onOpenHtmlInWebPreview = { title, html ->
                        repo.openLocalHtmlPreview(title, html)
                        navigateTo(AppDestination.WEB_PREVIEW)
                    },
                    onSendToAgent = { prompt ->
                        navigateTo(AppDestination.CHAT)
                        repo.sendPrompt(prompt)
                    }
                )

                AppDestination.WEB_PREVIEW -> WebPreviewScreen(
                    repo = repo,
                    onOpenDrawer = { scope.launch { drawerState.open() } },
                    onSendErrorToChat = { prompt ->
                        navigateTo(AppDestination.CHAT)
                        repo.sendPrompt(prompt)
                    }
                )

                AppDestination.TERMINAL -> TerminalScreen(
                    repo = repo,
                    onOpenDrawer = { scope.launch { drawerState.open() } },
                    onOpenWebPreview = { url ->
                        repo.openWebPreviewUrl(url)
                        navigateTo(AppDestination.WEB_PREVIEW)
                    }
                )

                AppDestination.SETTINGS -> SettingsScreen(
                    repo = repo,
                    onOpenDrawer = { scope.launch { drawerState.open() } },
                    onEnsureService = onStartForegroundService,
                    onOpenRePair = { forceOnboarding = true },
                    onResetPairing = {
                        onStopForegroundService()
                        repo.resetPairing()
                    }
                )
            }
        }
    }
}

@Composable
private fun ClaudeDrawerContent(
    repo: AgentRepository,
    currentDestination: AppDestination,
    onSelectDestination: (AppDestination) -> Unit,
    onNewChat: () -> Unit,
    onSelectSavedSession: (String) -> Unit,
    onDeleteSavedSession: (String) -> Unit,
    onSelectWorkspace: (String) -> Unit,
    onReconnect: () -> Unit
) {
    val runtimeMode by repo.runtimeMode.collectAsState()
    val connectionStatus by repo.connectionStatus.collectAsState()
    val workspaces by repo.workspaces.collectAsState()
    val selectedWorkspace by repo.selectedWorkspace.collectAsState()
    val config by repo.config.collectAsState()
    val gitStatus by repo.gitStatus.collectAsState()
    val savedSessions by repo.savedSessions.collectAsState()
    val activeHistoryId by repo.activeHistoryId.collectAsState()

    ModalDrawerSheet(
        drawerContainerColor = ClaudeSurface,
        drawerContentColor = ClaudeInk,
        modifier = Modifier.width(304.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            // Brand header with signature warm terracotta spark mark
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TerracottaSparkIcon(modifier = Modifier.size(24.dp))
                Text(
                    text = "AgyPocket",
                    fontFamily = FontFamily.Serif,
                    fontSize = 21.sp,
                    color = ClaudeInk
                )
            }

            Spacer(Modifier.height(10.dp))

            // Primary New Chat pill (Claude Mobile style)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(ClaudeTerracottaSoft)
                    .clickable(onClick = onNewChat)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = null,
                    tint = ClaudeTerracotta,
                    modifier = Modifier.size(19.dp)
                )
                Text(
                    text = "Yeni sohbet",
                    style = MaterialTheme.typography.titleMedium,
                    color = ClaudeTerracotta
                )
            }

            Spacer(Modifier.height(14.dp))

            DrawerNavRow(
                icon = Icons.AutoMirrored.Filled.Chat,
                label = "Sohbet",
                selected = currentDestination == AppDestination.CHAT,
                onClick = { onSelectDestination(AppDestination.CHAT) }
            )
            val diffCount = gitStatus?.files?.size ?: 0
            DrawerNavRow(
                icon = Icons.Default.Difference,
                label = if (diffCount > 0) "Değişiklikler ($diffCount)" else "Değişiklikler ve dosyalar",
                selected = currentDestination == AppDestination.DIFF,
                onClick = { onSelectDestination(AppDestination.DIFF) }
            )
            DrawerNavRow(
                icon = Icons.Default.Language,
                label = "Web Önizleme (Tarayıcı)",
                selected = currentDestination == AppDestination.WEB_PREVIEW,
                onClick = { onSelectDestination(AppDestination.WEB_PREVIEW) }
            )
            DrawerNavRow(
                icon = Icons.Default.Terminal,
                label = "Dahili Terminal",
                selected = currentDestination == AppDestination.TERMINAL,
                onClick = { onSelectDestination(AppDestination.TERMINAL) }
            )
            DrawerNavRow(
                icon = Icons.Default.Tune,
                label = "Ayarlar",
                selected = currentDestination == AppDestination.SETTINGS,
                onClick = { onSelectDestination(AppDestination.SETTINGS) }
            )

            Spacer(Modifier.height(12.dp))
            HorizontalDivider(thickness = 0.5.dp, color = ClaudeBorder)
            Spacer(Modifier.height(10.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (savedSessions.isNotEmpty()) {
                    Text(
                        text = "Son sohbetler",
                        style = MaterialTheme.typography.bodySmall,
                        color = ClaudeSubtle,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                    savedSessions.take(8).forEach { sess ->
                        val active = sess.id == activeHistoryId && currentDestination == AppDestination.CHAT
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) ClaudeSurfaceRaised else Color.Transparent)
                                .clickable { onSelectSavedSession(sess.id) }
                                .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.History,
                                contentDescription = null,
                                tint = if (active) ClaudeTerracotta else ClaudeSubtle,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = sess.title,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (active) ClaudeInk else ClaudeMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { onDeleteSavedSession(sess.id) },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Sohbeti sil",
                                    tint = ClaudeSubtle,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider(thickness = 0.5.dp, color = ClaudeBorder)
                    Spacer(Modifier.height(8.dp))
                }

                Text(
                    text = "Çalışma alanları",
                    style = MaterialTheme.typography.bodySmall,
                    color = ClaudeSubtle,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )

                if (workspaces.isEmpty()) {
                    Text(
                        text = "Bağlanınca projeler burada görünür",
                        style = MaterialTheme.typography.bodySmall,
                        color = ClaudeSubtle,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                } else {
                    workspaces.forEach { ws ->
                        val active = ws.path == selectedWorkspace
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) ClaudeSurfaceRaised else Color.Transparent)
                                .clickable { onSelectWorkspace(ws.path) }
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Folder,
                                contentDescription = null,
                                tint = if (active) ClaudeTerracotta else ClaudeMuted,
                                modifier = Modifier.size(17.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = ws.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                                    color = if (active) ClaudeInk else ClaudeMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                ws.branch?.let { branch ->
                                    Text(
                                        text = branch,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ClaudeSubtle,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = ClaudeBorder)
            Spacer(Modifier.height(10.dp))

            // Footer bridge status
            val (dotColor, statusText) = when (connectionStatus) {
                ConnectionStatus.CONNECTED -> ToneSuccess to "Bağlı"
                ConnectionStatus.CONNECTING -> ToneWarning to "Bağlanıyor"
                ConnectionStatus.RECONNECTING -> ToneWarning to "Yeniden bağlanıyor"
                ConnectionStatus.AUTH_ERROR -> ToneDanger to "Anahtar hatası"
                else -> ClaudeSubtle to "Bağlı değil"
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(enabled = connectionStatus != ConnectionStatus.CONNECTED) { onReconnect() }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                    Column {
                        Text(
                            text = if (runtimeMode == RuntimeMode.EMBEDDED) {
                                "Dahili Motor"
                            } else config.deviceName,
                            style = MaterialTheme.typography.labelMedium,
                            color = ClaudeInk
                        )
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.bodySmall,
                            color = ClaudeMuted
                        )
                    }
                }
                if (connectionStatus != ConnectionStatus.CONNECTED) {
                    Text(
                        text = "Bağlan",
                        style = MaterialTheme.typography.labelMedium,
                        color = ClaudeTerracotta
                    )
                }
            }
        }
    }
}

@Composable
private fun DrawerNavRow(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) ClaudeSurfaceRaised else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) ClaudeInk else ClaudeMuted,
            modifier = Modifier.size(19.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            color = if (selected) ClaudeInk else ClaudeMuted
        )
    }
}

/**
 * Claude-inspired 8-ray warm terracotta spark emblem drawn with drawWithCache
 * (zero per-frame allocations per jetpack-compose-performance skill).
 */
@Composable
fun TerracottaSparkIcon(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.drawWithCache {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val outer = size.minDimension * 0.44f
            val inner = size.minDimension * 0.12f
            val strokeW = size.minDimension * 0.095f
            val rays = List(8) { i ->
                val angle = Math.toRadians(i * 45.0)
                val cosA = cos(angle).toFloat()
                val sinA = sin(angle).toFloat()
                Offset(cx + cosA * inner, cy + sinA * inner) to
                    Offset(cx + cosA * outer, cy + sinA * outer)
            }
            onDrawBehind {
                for ((start, end) in rays) {
                    drawLine(
                        color = ClaudeTerracotta,
                        start = start,
                        end = end,
                        strokeWidth = strokeW,
                        cap = StrokeCap.Round
                    )
                }
            }
        }
    )
}
