package dev.agypocket.app.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Difference
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import dev.agypocket.app.TerracottaSparkIcon
import dev.agypocket.app.data.model.ChatMessage
import dev.agypocket.app.data.model.ConnectionStatus
import dev.agypocket.app.data.model.DefaultAntigravityOptions
import dev.agypocket.app.data.model.LocalPermissionPreset
import dev.agypocket.app.data.model.MessageRole
import dev.agypocket.app.data.model.PendingPermission
import dev.agypocket.app.data.model.SessionConfigOption
import dev.agypocket.app.data.model.ToolCallItem
import dev.agypocket.app.data.repository.AgentRepository
import dev.agypocket.app.ui.components.MarkdownProse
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
import dev.agypocket.app.util.AppPermissionsHelper
import dev.agypocket.app.util.MarkdownParser
import dev.agypocket.app.util.VoiceInputHelper
import dev.agypocket.app.util.WebPreviewHelper

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    repo: AgentRepository,
    onOpenDrawer: () -> Unit,
    onOpenDiff: () -> Unit,
    onOpenWebPreview: (String) -> Unit,
    onOpenAuth: () -> Unit,
    onEnsureService: () -> Unit
) {
    val context = LocalContext.current
    val listState = rememberLazyListState()

    val connectionStatus by repo.connectionStatus.collectAsState()
    val statusDetail by repo.statusDetail.collectAsState()
    val authRequired by repo.authRequired.collectAsState()
    val workspaces by repo.workspaces.collectAsState()
    val selectedWorkspace by repo.selectedWorkspace.collectAsState()
    val configOptions by repo.configOptions.collectAsState()
    val permissionPreset by repo.permissionPreset.collectAsState()
    val allowNonWorkspace by repo.allowNonWorkspaceAccess.collectAsState()
    val messages by repo.messages.collectAsState()
    val pendingAttachments by repo.pendingAttachments.collectAsState()
    val detectedWebUrls by repo.detectedWebUrls.collectAsState()
    val pendingPermissions by repo.pendingPermissions.collectAsState()
    val isTurnActive by repo.isTurnActive.collectAsState()

    // Guaranteed non-null Model & Thinking options so tapping ALWAYS opens the picker sheet
    val modelOption = remember(configOptions) {
        configOptions.firstOrNull { it.isModelOption }
            ?: DefaultAntigravityOptions.defaultModelOption()
    }
    val thinkingOption = remember(configOptions) {
        configOptions.firstOrNull { it.isThinkingOption }
            ?: DefaultAntigravityOptions.defaultThinkingOption()
    }

    var promptText by remember { mutableStateOf("") }
    var isListeningVoice by remember { mutableStateOf(false) }
    var voiceNotice by remember { mutableStateOf<String?>(null) }
    var micPermanentlyDenied by remember { mutableStateOf(false) }
    var openSheetOptionId by remember { mutableStateOf<String?>(null) }
    var showPermissionsSheet by remember { mutableStateOf(false) }

    // Zero-permission Android Photo Picker (android-permissions-security)
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            repo.attachPickedImage(uri) { err ->
                voiceNotice = err
            }
        }
    }

    val voiceHelper = remember(context) {
        VoiceInputHelper(
            context = context,
            onPartialText = { partial -> promptText = partial },
            onFinalText = { finalText ->
                promptText = finalText
                voiceNotice = null
            },
            onStateChanged = { listening -> isListeningVoice = listening },
            onError = { err -> voiceNotice = err }
        )
    }

    DisposableEffect(voiceHelper) {
        onDispose { voiceHelper.stopListening() }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            voiceNotice = null
            micPermanentlyDenied = false
            voiceHelper.startListening()
        } else {
            val permanent = AppPermissionsHelper.isPermanentlyDeniedAfterResult(
                context,
                Manifest.permission.RECORD_AUDIO
            )
            micPermanentlyDenied = permanent
            voiceNotice = if (permanent) {
                "Mikrofon izni kalıcı olarak kapatılmış."
            } else {
                "Sesli giriş için mikrofon izni gerekli."
            }
        }
    }

    // Smooth non-flickering scroll
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.scrollToItem(messages.lastIndex)
        }
    }
    val lastTextLen = messages.lastOrNull()?.text?.length ?: 0
    LaunchedEffect(lastTextLen) {
        if (messages.isNotEmpty() && lastTextLen > 0) {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            if (lastVisible >= messages.lastIndex - 1) {
                listState.scrollToItem(messages.lastIndex)
            }
        }
    }

    // Claude-style ModalBottomSheet for Model or Thinking Level selection
    val activeSheetOption = remember(openSheetOptionId, configOptions, modelOption, thinkingOption) {
        when (openSheetOptionId) {
            null -> null
            modelOption.id -> modelOption
            thinkingOption.id -> thinkingOption
            else -> configOptions.firstOrNull { it.id == openSheetOptionId }
        }
    }

    if (activeSheetOption != null) {
        ModalBottomSheet(
            onDismissRequest = { openSheetOptionId = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = ClaudeSurface,
            contentColor = ClaudeInk
        ) {
            ClaudeOptionSheet(
                option = activeSheetOption,
                onSelect = { value ->
                    repo.selectConfigOption(activeSheetOption, value)
                    openSheetOptionId = null
                }
            )
        }
    }

    if (showPermissionsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showPermissionsSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = ClaudeSurface,
            contentColor = ClaudeInk
        ) {
            LocalPermissionsSheet(
                currentPreset = permissionPreset,
                allowNonWorkspace = allowNonWorkspace,
                hasAllFilesAccess = AppPermissionsHelper.hasAllFilesAccess(context),
                onSelectPreset = { preset ->
                    repo.selectPermissionPreset(preset)
                    showPermissionsSheet = false
                },
                onToggleNonWorkspace = { allow ->
                    repo.setAllowNonWorkspaceAccess(allow)
                },
                onGrantAllFilesAccess = {
                    AppPermissionsHelper.openAllFilesAccessSettings(context)
                }
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ClaudeBg)
    ) {
        // Claude Mobile minimal top bar: Left Menu | Center Model Selector | Right Diff + New Chat
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(54.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(onClick = onOpenDrawer) {
                Icon(
                    imageVector = Icons.Default.Menu,
                    contentDescription = "Menü",
                    tint = ClaudeInk,
                    modifier = Modifier.size(22.dp)
                )
            }

            // Centered tappable Model picker (Claude Mobile signature!)
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { openSheetOptionId = modelOption.id }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = modelOption.currentLabel,
                    style = MaterialTheme.typography.titleMedium,
                    color = ClaudeInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = "Model seç",
                    tint = ClaudeMuted,
                    modifier = Modifier.size(17.dp)
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (detectedWebUrls.isNotEmpty()) {
                    IconButton(onClick = { onOpenWebPreview(detectedWebUrls.first()) }) {
                        Icon(
                            imageVector = Icons.Default.Language,
                            contentDescription = "Web Önizleme",
                            tint = ClaudeTerracotta,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                IconButton(onClick = onOpenDiff) {
                    Icon(
                        imageVector = Icons.Default.Difference,
                        contentDescription = "Değişiklikler",
                        tint = ClaudeMuted,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(onClick = { repo.startNewSession() }) {
                    Icon(
                        imageVector = Icons.Default.EditNote,
                        contentDescription = "Yeni sohbet",
                        tint = ClaudeInk,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }

        // Calm inline banner for auth-required or hard connection error
        AnimatedVisibility(
            visible = authRequired ||
                connectionStatus == ConnectionStatus.AUTH_ERROR ||
                connectionStatus == ConnectionStatus.ERROR
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (authRequired) ClaudeTerracottaSoft else ToneDanger.copy(alpha = 0.14f))
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (authRequired) {
                        "Antigravity için giriş yapmanız gerekiyor"
                    } else {
                        statusDetail ?: "Motora bağlanılamadı"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (authRequired) ClaudeInk else ToneDanger,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = if (authRequired) "Giriş yap" else "Tekrar dene",
                    style = MaterialTheme.typography.labelMedium,
                    color = ClaudeTerracotta,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            if (authRequired) {
                                onOpenAuth()
                            } else {
                                repo.reconnectNow()
                                onEnsureService()
                            }
                        }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }

        // Conversation feed (key + contentType for zero-jank slot reuse)
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp)
        ) {
            if (messages.isEmpty()) {
                item(key = "claude_empty", contentType = "empty") {
                    val activeWsName = workspaces
                        .firstOrNull { it.path == selectedWorkspace }
                        ?.name
                        ?: selectedWorkspace?.substringAfterLast('/')
                    ClaudeEmptyGreeting(
                        workspaceName = activeWsName,
                        connectionStatus = connectionStatus,
                        onReconnect = {
                            repo.reconnectNow()
                            onEnsureService()
                        },
                        onQuickPrompt = { promptText = it }
                    )
                }
            }
            items(
                items = messages,
                key = { it.id },
                contentType = { it.role }
            ) { msg ->
                ClaudeMessageItem(
                    msg = msg,
                    onCopyCode = { code ->
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("Code", code))
                    },
                    onOpenInAppBrowser = onOpenWebPreview,
                    onOpenInExternalBrowser = { url ->
                        WebPreviewHelper.openInExternalBrowser(context, url)
                    }
                )
            }
        }

        // Pending permission card pinned cleanly right above the composer
        if (pendingPermissions.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                pendingPermissions.forEach { perm ->
                    ClaudePermissionCard(
                        perm = perm,
                        onDecision = { optId -> repo.respondToPermission(perm.requestId, optId) }
                    )
                }
            }
        }

        AnimatedVisibility(visible = isListeningVoice || !voiceNotice.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (isListeningVoice) "Dinleniyor..." else voiceNotice.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isListeningVoice) ClaudeTerracotta else ToneWarning,
                    modifier = Modifier.weight(1f)
                )
                if (micPermanentlyDenied) {
                    Text(
                        text = "Ayarları aç",
                        style = MaterialTheme.typography.labelMedium,
                        color = ClaudeTerracotta,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { AppPermissionsHelper.openAppDetailsSettings(context) }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }

        // Pending Photo Picker attachments strip
        AnimatedVisibility(visible = pendingAttachments.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                pendingAttachments.forEach { img ->
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(ClaudeSurfaceRaised)
                            .border(0.5.dp, ClaudeBorder, RoundedCornerShape(10.dp))
                            .padding(start = 9.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Image,
                            contentDescription = null,
                            tint = ClaudeTerracotta,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = img.fileName.take(24),
                            style = MaterialTheme.typography.bodySmall,
                            color = ClaudeInk,
                            maxLines = 1
                        )
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Eki kaldır",
                            tint = ClaudeMuted,
                            modifier = Modifier
                                .size(16.dp)
                                .clickable { repo.removePendingAttachment(img.localPath) }
                        )
                    }
                }
            }
        }

        // Claude Mobile floating composer — `navigationBars.union(ime)` guarantees ZERO double lift!
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(26.dp))
                    .background(ClaudeSurface)
                    .border(0.75.dp, ClaudeBorder, RoundedCornerShape(26.dp))
                    .padding(start = 18.dp, end = 10.dp, top = 14.dp, bottom = 10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 8.dp, bottom = 12.dp)
                ) {
                    if (promptText.isEmpty()) {
                        Text(
                            text = "Antigravity'ye yanıt ver...",
                            style = MaterialTheme.typography.bodyLarge,
                            color = ClaudeSubtle
                        )
                    }
                    BasicTextField(
                        value = promptText,
                        onValueChange = { promptText = it },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = ClaudeInk),
                        cursorBrush = SolidColor(ClaudeTerracotta),
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // Bottom composer controls: Thinking pill + Model pill | Voice Mic + Terracotta Send
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val isDeepThinking = thinkingOption.currentValue.lowercase() in
                            setOf("high", "xhigh", "max")

                        // Thinking Level pill — ALWAYS clickable
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isDeepThinking) ClaudeTerracottaSoft else ClaudeSurfaceRaised)
                                .clickable { openSheetOptionId = thinkingOption.id }
                                .padding(horizontal = 11.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Psychology,
                                contentDescription = null,
                                tint = if (isDeepThinking) ClaudeTerracotta else ClaudeMuted,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = thinkingOption.currentLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isDeepThinking) ClaudeTerracotta else ClaudeInk,
                                maxLines = 1
                            )
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowDown,
                                contentDescription = null,
                                tint = if (isDeepThinking) ClaudeTerracotta else ClaudeMuted,
                                modifier = Modifier.size(14.dp)
                            )
                        }

                        // Local Permissions pill — ALWAYS clickable
                        val permBg = when (permissionPreset) {
                            LocalPermissionPreset.TURBO -> ClaudeTerracottaSoft
                            LocalPermissionPreset.AUTO -> ToneSuccess.copy(alpha = 0.16f)
                            else -> ClaudeSurfaceRaised
                        }
                        val permFg = when (permissionPreset) {
                            LocalPermissionPreset.TURBO -> ClaudeTerracotta
                            LocalPermissionPreset.AUTO -> ToneSuccess
                            else -> ClaudeInk
                        }
                        val permIcon = when (permissionPreset) {
                            LocalPermissionPreset.TURBO -> Icons.Default.Bolt
                            LocalPermissionPreset.AUTO -> Icons.Default.VerifiedUser
                            else -> Icons.Default.Shield
                        }
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(permBg)
                                .clickable { showPermissionsSheet = true }
                                .padding(horizontal = 11.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = permIcon,
                                contentDescription = "Yerel izinler",
                                tint = permFg,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = permissionPreset.shortLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = permFg,
                                maxLines = 1
                            )
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowDown,
                                contentDescription = null,
                                tint = permFg,
                                modifier = Modifier.size(14.dp)
                            )
                        }

                        // Model pill — ALWAYS clickable
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(ClaudeSurfaceRaised)
                                .clickable { openSheetOptionId = modelOption.id }
                                .padding(horizontal = 11.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = modelOption.currentLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = ClaudeInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowDown,
                                contentDescription = null,
                                tint = ClaudeMuted,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }

                    Spacer(Modifier.width(8.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(0.dp)
                    ) {
                        IconButton(
                            onClick = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier.size(44.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.AddPhotoAlternate,
                                contentDescription = "Görsel ekle",
                                tint = ClaudeMuted,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        IconButton(
                            onClick = {
                                if (isListeningVoice) {
                                    voiceHelper.stopListening()
                                } else {
                                    val granted = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (granted) {
                                        voiceNotice = null
                                        micPermanentlyDenied = false
                                        voiceHelper.startListening()
                                    } else {
                                        audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                }
                            },
                            modifier = Modifier.size(44.dp)
                        ) {
                            Icon(
                                imageVector = if (isListeningVoice) Icons.Default.MicOff else Icons.Default.Mic,
                                contentDescription = "Sesli giriş",
                                tint = if (isListeningVoice) ClaudeTerracotta else ClaudeMuted,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        if (isTurnActive) {
                            IconButton(
                                onClick = { repo.cancelActiveTurn() },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(ClaudeInk),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Stop,
                                        contentDescription = "Durdur",
                                        tint = ClaudeBg,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        } else {
                            val canSend = (promptText.isNotBlank() || pendingAttachments.isNotEmpty()) &&
                                connectionStatus == ConnectionStatus.CONNECTED
                            IconButton(
                                onClick = {
                                    val toSend = promptText
                                    promptText = ""
                                    repo.sendPrompt(toSend)
                                },
                                enabled = canSend,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(if (canSend) ClaudeTerracotta else ClaudeSurfaceRaised),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ArrowUpward,
                                        contentDescription = "Gönder",
                                        tint = if (canSend) Color.White else ClaudeSubtle,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ClaudeOptionSheet(
    option: SessionConfigOption,
    onSelect: (String) -> Unit
) {
    val title = when {
        option.isModelOption -> "Model seçin"
        option.isThinkingOption -> "Düşünme seviyesi"
        else -> option.name
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(bottom = 6.dp)
        )

        option.options.forEach { choice ->
            val selected = choice.value == option.currentValue
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (selected) ClaudeTerracottaSoft else Color.Transparent)
                    .clickable { onSelect(choice.value) }
                    .padding(horizontal = 14.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = choice.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (selected) ClaudeTerracotta else ClaudeInk
                    )
                    if (!choice.description.isNullOrBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = choice.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = ClaudeMuted
                        )
                    }
                }
                if (selected) {
                    Spacer(Modifier.width(12.dp))
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = "Seçili",
                        tint = ClaudeTerracotta,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun LocalPermissionsSheet(
    currentPreset: LocalPermissionPreset,
    allowNonWorkspace: Boolean,
    hasAllFilesAccess: Boolean,
    onSelectPreset: (LocalPermissionPreset) -> Unit,
    onToggleNonWorkspace: (Boolean) -> Unit,
    onGrantAllFilesAccess: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = "Yerel İzinler (Local Permissions)",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(bottom = 4.dp)
        )
        Text(
            text = "Ajanın dosya, kabuk komutu, web ve MCP araçlarını çalıştırırken nasıl onay isteyeceğini seçin.",
            style = MaterialTheme.typography.bodySmall,
            color = ClaudeMuted,
            modifier = Modifier.padding(bottom = 6.dp)
        )

        LocalPermissionPreset.entries.forEach { preset ->
            val selected = preset == currentPreset
            val accent = when (preset) {
                LocalPermissionPreset.TURBO -> ClaudeTerracotta
                LocalPermissionPreset.AUTO -> ToneSuccess
                else -> ClaudeTerracotta
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (selected) accent.copy(alpha = 0.16f) else Color.Transparent)
                    .clickable { onSelectPreset(preset) }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = preset.label,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (selected) accent else ClaudeInk
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = preset.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = ClaudeMuted
                    )
                }
                if (selected) {
                    Spacer(Modifier.width(12.dp))
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = "Seçili",
                        tint = accent,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }

        HorizontalDivider(
            thickness = 0.5.dp,
            color = ClaudeBorder,
            modifier = Modifier.padding(vertical = 6.dp)
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    text = "Çalışma alanı dışı dosya erişimi",
                    style = MaterialTheme.typography.bodyMedium,
                    color = ClaudeInk
                )
                Text(
                    text = "Ajanın aktif proje klasörü dışındaki dosyalara erişmesine izin verir.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ClaudeMuted
                )
            }
            Switch(
                checked = allowNonWorkspace,
                onCheckedChange = onToggleNonWorkspace,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = ClaudeTerracotta
                )
            )
        }

        if (!hasAllFilesAccess) {
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(ClaudeTerracottaSoft)
                    .clickable(onClick = onGrantAllFilesAccess)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.FolderOpen,
                    contentDescription = null,
                    tint = ClaudeTerracotta,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Tam yetkili dosya erişimi için Android \"Tüm Dosyalara Erişim\" iznini açın",
                    style = MaterialTheme.typography.bodySmall,
                    color = ClaudeInk,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "Aç",
                    style = MaterialTheme.typography.labelMedium,
                    color = ClaudeTerracotta
                )
            }
        }
    }
}

@Composable
private fun ClaudeEmptyGreeting(
    workspaceName: String?,
    connectionStatus: ConnectionStatus,
    onReconnect: () -> Unit,
    onQuickPrompt: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 64.dp, bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        TerracottaSparkIcon(modifier = Modifier.size(40.dp))

        Text(
            text = "Bugün ne üzerinde\nçalışalım?",
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center
        )

        if (!workspaceName.isNullOrBlank() || connectionStatus != ConnectionStatus.CONNECTED) {
            val statusColor = if (connectionStatus == ConnectionStatus.CONNECTED) ToneSuccess else ToneWarning
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(ClaudeSurface)
                    .clickable(enabled = connectionStatus != ConnectionStatus.CONNECTED) { onReconnect() }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(statusColor)
                )
                Text(
                    text = if (connectionStatus == ConnectionStatus.CONNECTED) {
                        workspaceName ?: "Bağlı"
                    } else {
                        "Köprüye bağlanıyor (dokunarak yenile)"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = ClaudeMuted
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        if (connectionStatus == ConnectionStatus.CONNECTED) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    "Projedeki son değişiklikleri özetle",
                    "Testleri çalıştır ve hataları incele",
                    "Kod yapısını analiz edip öneriler ver"
                ).forEach { prompt ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(ClaudeSurface)
                            .clickable { onQuickPrompt(prompt) }
                            .padding(horizontal = 15.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = prompt,
                            style = MaterialTheme.typography.bodyMedium,
                            color = ClaudeInk,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = ClaudeSubtle,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ClaudeMessageItem(
    msg: ChatMessage,
    onCopyCode: (String) -> Unit,
    onOpenInAppBrowser: (String) -> Unit,
    onOpenInExternalBrowser: (String) -> Unit
) {
    when (msg.role) {
        MessageRole.SYSTEM -> {
            Text(
                text = msg.text,
                style = MaterialTheme.typography.bodySmall,
                color = ClaudeMuted
            )
        }

        MessageRole.USER -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.84f)
                        .clip(RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp))
                        .background(ClaudeSurfaceRaised)
                        .padding(horizontal = 16.dp, vertical = 11.dp)
                ) {
                    Text(
                        text = msg.text,
                        style = MaterialTheme.typography.bodyLarge,
                        color = ClaudeInk
                    )
                }
            }
        }

        MessageRole.AGENT -> {
            var thoughtExpanded by remember(msg.id) { mutableStateOf(false) }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (msg.thought.isNotBlank()) {
                    Column {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { thoughtExpanded = !thoughtExpanded }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = if (thoughtExpanded) Icons.Default.KeyboardArrowDown
                                else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = ClaudeSubtle,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Düşünce süreci",
                                style = MaterialTheme.typography.bodySmall,
                                color = ClaudeMuted
                            )
                        }
                        AnimatedVisibility(visible = thoughtExpanded) {
                            val styledThought = remember(msg.thought) {
                                MarkdownParser.parseInline(msg.thought)
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp, start = 8.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(ClaudeSurface)
                                    .padding(12.dp)
                            ) {
                                Text(
                                    text = styledThought,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ClaudeMuted
                                )
                            }
                        }
                    }
                }

                if (msg.toolCalls.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        msg.toolCalls.forEach { tc ->
                            ClaudeToolRow(tc)
                        }
                    }
                }

                if (msg.text.isNotBlank()) {
                    MarkdownProse(raw = msg.text, onCopyCode = onCopyCode)
                    val messageUrls = remember(msg.text, msg.isStreaming) {
                        if (msg.isStreaming) emptyList() else WebPreviewHelper.extractPreviewUrls(msg.text)
                    }
                    if (messageUrls.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            messageUrls.take(3).forEach { url ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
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
                                        text = url,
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
                                            .clickable { onOpenInAppBrowser(url) }
                                            .padding(horizontal = 9.dp, vertical = 5.dp)
                                    )
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                        contentDescription = "Harici tarayıcıda aç",
                                        tint = ClaudeMuted,
                                        modifier = Modifier
                                            .size(20.dp)
                                            .clickable { onOpenInExternalBrowser(url) }
                                    )
                                }
                            }
                        }
                    }
                } else if (msg.isStreaming && msg.toolCalls.isEmpty() && msg.thought.isBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TerracottaSparkIcon(modifier = Modifier.size(16.dp))
                        Text(
                            text = "Düşünüyor...",
                            style = MaterialTheme.typography.bodySmall,
                            color = ClaudeMuted
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ClaudeToolRow(tc: ToolCallItem) {
    var expanded by remember(tc.toolCallId) { mutableStateOf(false) }
    val (icon, tint) = when (tc.status.lowercase()) {
        "completed" -> Icons.Default.CheckCircle to ToneSuccess
        "failed", "denied" -> Icons.Default.ErrorOutline to ToneDanger
        else -> Icons.Default.Tune to ClaudeTerracotta
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(ClaudeSurface)
            .clickable(enabled = !tc.inputPreview.isNullOrBlank() || !tc.outputPreview.isNullOrBlank()) {
                expanded = !expanded
            }
            .padding(horizontal = 12.dp, vertical = 9.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(15.dp))
            Text(
                text = tc.title,
                style = MaterialTheme.typography.bodySmall,
                color = ClaudeInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = when (tc.status.lowercase()) {
                    "completed" -> "Tamamlandı"
                    "failed" -> "Hata"
                    "pending" -> "Onay bekliyor"
                    else -> "Çalışıyor"
                },
                style = MaterialTheme.typography.bodySmall,
                color = tint
            )
        }
        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier.padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (!tc.inputPreview.isNullOrBlank()) {
                    Text(
                        text = tc.inputPreview.take(300),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = ClaudeMuted
                    )
                }
                if (!tc.outputPreview.isNullOrBlank()) {
                    Text(
                        text = tc.outputPreview.take(300),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = ClaudeInk
                    )
                }
            }
        }
    }
}

@Composable
private fun ClaudePermissionCard(
    perm: PendingPermission,
    onDecision: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(ClaudeSurface)
            .border(1.dp, ClaudeTerracotta.copy(alpha = 0.65f), RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = perm.title,
            style = MaterialTheme.typography.titleMedium,
            color = ClaudeInk
        )
        if (!perm.commandPreview.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(ClaudeCodeBg)
                    .padding(10.dp)
            ) {
                Text(
                    text = perm.commandPreview,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = ClaudeInk
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            perm.options.forEach { opt ->
                val isReject = opt.kind.contains("reject", ignoreCase = true) ||
                    opt.kind.contains("deny", ignoreCase = true)
                if (isReject) {
                    OutlinedButton(
                        onClick = { onDecision(opt.optionId) },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = ToneDanger)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(opt.name, maxLines = 1, fontSize = 13.sp)
                    }
                } else {
                    Button(
                        onClick = { onDecision(opt.optionId) },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = ClaudeTerracotta)
                    ) {
                        Text(opt.name, maxLines = 1, fontSize = 13.sp, color = Color.White)
                    }
                }
            }
        }
    }
}
