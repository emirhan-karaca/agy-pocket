package dev.agypocket.app.ui.screens

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DeveloperMode
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Screenshot
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import dev.agypocket.app.data.model.ConnectionStatus
import dev.agypocket.app.data.model.LocalPermissionPreset
import dev.agypocket.app.data.repository.AgentRepository
import dev.agypocket.app.data.repository.RuntimeMode
import dev.agypocket.app.ui.theme.ClaudeBg
import dev.agypocket.app.ui.theme.ClaudeBorder
import dev.agypocket.app.ui.theme.ClaudeCodeBg
import dev.agypocket.app.ui.theme.ClaudeInk
import dev.agypocket.app.ui.theme.ClaudeMuted
import dev.agypocket.app.ui.theme.ClaudeSubtle
import dev.agypocket.app.ui.theme.ClaudeSurface
import dev.agypocket.app.ui.theme.ClaudeSurfaceRaised
import dev.agypocket.app.ui.theme.ClaudeTerracotta
import dev.agypocket.app.ui.theme.ToneDanger
import dev.agypocket.app.ui.theme.ToneSuccess
import dev.agypocket.app.ui.theme.ToneWarning
import dev.agypocket.app.util.AppPermissionsHelper
import dev.agypocket.app.util.AvfSetupExporter
import dev.agypocket.app.util.TerminalEnvironment
import dev.agypocket.app.util.WirelessAdbDiscovery

private const val AVF_DOZE_ADB_CMD =
    "adb shell cmd deviceidle whitelist +com.android.virtualization.terminal"

@OptIn(ExperimentalLayoutApi::class)
@SuppressLint("BatteryLife")
@Composable
fun SettingsScreen(
    repo: AgentRepository,
    onOpenDrawer: () -> Unit,
    onEnsureService: () -> Unit,
    onOpenRePair: () -> Unit,
    onResetPairing: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val config by repo.config.collectAsState()
    val runtimeMode by repo.runtimeMode.collectAsState()
    val connectionStatus by repo.connectionStatus.collectAsState()
    val bridgeStatus by repo.bridgeStatus.collectAsState()
    val replayStats by repo.replayStats.collectAsState()
    val permissionPreset by repo.permissionPreset.collectAsState()
    val allowNonWorkspace by repo.allowNonWorkspaceAccess.collectAsState()
    val adbStatus by repo.adbStatus.collectAsState()
    val adbBusy by repo.adbBusy.collectAsState()
    val adbMessage by repo.adbMessage.collectAsState()

    val adbDiscovery = remember(context) { WirelessAdbDiscovery(context) }
    val discoveredAdb by adbDiscovery.discovered.collectAsStateWithLifecycle()
    val detectedTerminalEnv = remember(context) { AvfSetupExporter.detectTerminalEnvironment(context) }
    val uiScope = rememberCoroutineScope()

    var permSnapshot by remember { mutableStateOf(AppPermissionsHelper.inspect(context)) }
    var permissionNotice by remember { mutableStateOf<String?>(null) }
    var copiedAdb by remember { mutableStateOf(false) }
    var sdkExportStatus by remember { mutableStateOf<String?>(null) }
    var adbHostInput by remember { mutableStateOf("127.0.0.1") }
    var pairPortInput by remember { mutableStateOf("") }
    var pairCodeInput by remember { mutableStateOf("") }
    var connectPortInput by remember { mutableStateOf("") }
    var testScreenshotBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var screenshotStatus by remember { mutableStateOf<String?>(null) }
    var loadingScreenshot by remember { mutableStateOf(false) }

    val runtimePermissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        permSnapshot = AppPermissionsHelper.inspect(context)
        repo.refreshBridgeDiagnostics()
        val permanentlyDeniedAny = results.entries.any { (perm, granted) ->
            !granted && AppPermissionsHelper.isPermanentlyDeniedAfterResult(context, perm)
        }
        if (permanentlyDeniedAny) {
            permissionNotice = "Bazı izinler sistem tarafından kalıcı olarak engellendi; Android uygulama ayarları açılıyor."
            AppPermissionsHelper.openAppDetailsSettings(context)
        } else {
            permissionNotice = null
        }
    }

    // Lifecycle-aware mDNS discovery (releases MulticastLock on ON_STOP) + permission re-inspection on ON_RESUME
    DisposableEffect(lifecycleOwner, context, adbDiscovery) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> adbDiscovery.start()
                Lifecycle.Event.ON_RESUME -> {
                    permSnapshot = AppPermissionsHelper.inspect(context)
                    repo.refreshBridgeDiagnostics()
                }
                Lifecycle.Event.ON_STOP -> adbDiscovery.stop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            adbDiscovery.start()
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            adbDiscovery.stop()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ClaudeBg)
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
    ) {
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
                Text(text = "Ayarlar", style = MaterialTheme.typography.titleMedium)
            }
            IconButton(onClick = {
                permSnapshot = AppPermissionsHelper.inspect(context)
                repo.refreshBridgeDiagnostics()
            }) {
                Icon(Icons.Default.Refresh, contentDescription = "Durumu yenile", tint = ClaudeMuted)
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = ClaudeBorder)

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            // 1. Local Agent Permissions (Request Review / Default / Auto / Turbo)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Yerel ajan izinleri (Local Permissions)",
                    style = MaterialTheme.typography.titleMedium,
                    color = ClaudeInk
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(ClaudeSurface)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    LocalPermissionPreset.entries.forEach { preset ->
                        val selected = preset == permissionPreset
                        val accent = if (preset == LocalPermissionPreset.AUTO) ToneSuccess else ClaudeTerracotta
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) accent.copy(alpha = 0.16f) else Color.Transparent)
                                .clickable { repo.selectPermissionPreset(preset) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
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
                                Spacer(Modifier.width(10.dp))
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = "Seçili",
                                    tint = accent,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = ClaudeBorder,
                        modifier = Modifier.padding(vertical = 6.dp, horizontal = 4.dp)
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 4.dp),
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
                                text = "Aktif proje klasörü dışındaki dosya okuma/yazma işlemlerini etkinleştirir.",
                                style = MaterialTheme.typography.bodySmall,
                                color = ClaudeMuted
                            )
                        }
                        Switch(
                            checked = allowNonWorkspace,
                            onCheckedChange = { repo.setAllowNonWorkspaceAccess(it) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = ClaudeTerracotta
                            )
                        )
                    }
                }
            }

            // 2. Full App Permissions Center (Android OS Permissions for Full Agent Power)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Uygulama izinleri (Tam Yetki)",
                        style = MaterialTheme.typography.titleMedium,
                        color = ClaudeInk
                    )
                    Text(
                        text = "${permSnapshot.grantedCount}/${permSnapshot.totalCount}",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (permSnapshot.allGranted) ToneSuccess else ToneWarning
                    )
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(ClaudeSurface)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    PermissionStatusRow(
                        title = "Tüm dosyalara erişim (/sdcard)",
                        subtitle = "Ajanın cihaz depolamasındaki projeleri okuyup düzenlemesi için",
                        granted = permSnapshot.allFilesAccess,
                        actionLabel = "Ayarları aç",
                        onAction = { AppPermissionsHelper.openAllFilesAccessSettings(context) }
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = ClaudeBorder)
                    PermissionStatusRow(
                        title = "Pil kısıtlaması muafiyeti",
                        subtitle = "Ekran kilitliyken uzun ajan görevlerinin kesilmemesi için",
                        granted = permSnapshot.ignoringBatteryOptimizations,
                        actionLabel = "Muafiyet ver",
                        onAction = { AppPermissionsHelper.openBatteryExemptionSettings(context) }
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = ClaudeBorder)
                    PermissionStatusRow(
                        title = "APK kurulumu (Bilinmeyen kaynaklar)",
                        subtitle = "Derlenen Android uygulamalarını tek dokunuşla cihaza kurmak için",
                        granted = permSnapshot.installPackagesGranted,
                        actionLabel = "Ayarları aç",
                        onAction = { AppPermissionsHelper.openInstallPackagesSettings(context) }
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = ClaudeBorder)
                    PermissionStatusRow(
                        title = "Bildirimler",
                        subtitle = "Arka planda onay bildirimleri ve görev durumu için",
                        granted = permSnapshot.notificationsGranted,
                        actionLabel = "İzin ver",
                        onAction = {
                            if (permSnapshot.missingRuntimePermissions.isNotEmpty()) {
                                runtimePermissionsLauncher.launch(permSnapshot.missingRuntimePermissions.toTypedArray())
                            } else {
                                AppPermissionsHelper.openAppDetailsSettings(context)
                            }
                        }
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = ClaudeBorder)
                    PermissionStatusRow(
                        title = "Mikrofon & Kamera",
                        subtitle = "Sesli komut girişi ve QR kod eşleştirme için",
                        granted = permSnapshot.microphoneGranted && permSnapshot.cameraGranted,
                        actionLabel = "İzin ver",
                        onAction = {
                            if (permSnapshot.missingRuntimePermissions.isNotEmpty()) {
                                runtimePermissionsLauncher.launch(permSnapshot.missingRuntimePermissions.toTypedArray())
                            } else {
                                AppPermissionsHelper.openAppDetailsSettings(context)
                            }
                        }
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = ClaudeBorder)
                    PermissionStatusRow(
                        title = "Medya dosyaları erişimi",
                        subtitle = "Ekran görüntüsü ve medya dosyalarını analiz etmek için",
                        granted = permSnapshot.mediaGranted,
                        actionLabel = "İzin ver",
                        onAction = {
                            if (permSnapshot.missingRuntimePermissions.isNotEmpty()) {
                                runtimePermissionsLauncher.launch(permSnapshot.missingRuntimePermissions.toTypedArray())
                            } else {
                                AppPermissionsHelper.openAppDetailsSettings(context)
                            }
                        }
                    )

                    if (!permissionNotice.isNullOrBlank()) {
                        Text(
                            text = permissionNotice.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = ToneWarning
                        )
                    }

                    if (permSnapshot.missingRuntimePermissions.isNotEmpty()) {
                        Button(
                            onClick = {
                                runtimePermissionsLauncher.launch(permSnapshot.missingRuntimePermissions.toTypedArray())
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = ClaudeTerracotta)
                        ) {
                            Text("Eksik çalışma izinlerini tek tıkla ver", color = Color.White)
                        }
                    }

                    OutlinedButton(
                        onClick = { AppPermissionsHelper.openAppDetailsSettings(context) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Android uygulama izin ayarlarını aç")
                    }
                }
            }

            // 2.5 On-Device Android App Build & Self-ADB Testing
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Cihaz üstü derleme & test (Self-ADB)",
                        style = MaterialTheme.typography.titleMedium,
                        color = ClaudeInk
                    )
                    val readyBadge = when {
                        adbStatus?.connected == true && adbStatus?.androidBuildReady == true -> "Tam Hazır"
                        adbStatus?.connected == true -> "ADB Bağlı"
                        adbStatus?.androidBuildReady == true -> "SDK Hazır"
                        else -> null
                    }
                    if (readyBadge != null) {
                        Text(
                            text = readyBadge,
                            style = MaterialTheme.typography.labelMedium,
                            color = ToneSuccess
                        )
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(ClaudeSurface)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Ajanın cihaz üzerinde Android APK derlemesi, kurması, ekran görüntüsü ve logcat ile kendi testini yapması için JDK/SDK + Kablosuz ADB eşleştirin.",
                        style = MaterialTheme.typography.bodySmall,
                        color = ClaudeMuted
                    )

                    if (runtimeMode == RuntimeMode.BRIDGE) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ToolchainStatusChip("ADB", adbStatus?.adbAvailable == true)
                            ToolchainStatusChip("JDK 17", adbStatus?.javaAvailable == true)
                            ToolchainStatusChip("Gradle", adbStatus?.gradleAvailable == true)
                            ToolchainStatusChip("aapt2", adbStatus?.aapt2Available == true)
                            ToolchainStatusChip("Android SDK", !adbStatus?.androidSdkHome.isNullOrBlank())
                        }
                        val connectedDevice = adbStatus?.devices?.firstOrNull { it.state == "device" }
                        if (connectedDevice != null) {
                            Text(
                                text = "Bağlı cihaz: ${connectedDevice.serial}",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = ToneSuccess
                            )
                        }
                    } else {
                        Text(
                            text = "Not: Otomatik Gradle derlemesi ve Self-ADB için Harici Köprü (Termux veya AVF Debian) modu gerekir. Derlenen .apk dosyalarını her iki modda da Dosyalar sekmesinden tek tıkla kurabilirsiniz.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ToneWarning
                        )
                    }

                    // One-tap SDK script export + Developer Options
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                AvfSetupExporter.exportAndroidSdkScriptAndCopyCommand(context)
                                    .onSuccess { cmd ->
                                        sdkExportStatus = "Kopyalandı: $cmd"
                                    }
                                    .onFailure { err ->
                                        sdkExportStatus = "Aktarım hatası: ${err.message}"
                                    }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Android,
                                contentDescription = null,
                                tint = ToneSuccess,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("SDK Kurulumunu Kopyala", maxLines = 1)
                        }

                        if (detectedTerminalEnv != TerminalEnvironment.NONE) {
                            OutlinedButton(
                                onClick = { AvfSetupExporter.launchDetectedTerminal(context) }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Terminal,
                                    contentDescription = "Terminal aç",
                                    tint = ClaudeTerracotta,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    if (!sdkExportStatus.isNullOrBlank()) {
                        Text(
                            text = sdkExportStatus.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = ToneSuccess
                        )
                    }

                    OutlinedButton(
                        onClick = { AvfSetupExporter.openDeveloperOptions(context) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeveloperMode,
                            contentDescription = null,
                            tint = ClaudeTerracotta,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Geliştirici Seçenekleri → Kablosuz Hata Ayıklama")
                    }

                    // Live mDNS discovered Wireless Debugging ports
                    if (discoveredAdb.pairingPort != null || discoveredAdb.connectPort != null) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            discoveredAdb.pairingPort?.let { pPort ->
                                val hostLabel = discoveredAdb.pairingHost?.let { "$it:" }.orEmpty()
                                Text(
                                    text = "Bulunan Eşleştirme: $hostLabel$pPort",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ClaudeTerracotta,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(ClaudeTerracotta.copy(alpha = 0.16f))
                                        .clickable {
                                            pairPortInput = pPort.toString()
                                            if (detectedTerminalEnv == TerminalEnvironment.AVF &&
                                                !discoveredAdb.pairingHost.isNullOrBlank()
                                            ) {
                                                adbHostInput = discoveredAdb.pairingHost.orEmpty()
                                            }
                                        }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                            discoveredAdb.connectPort?.let { cPort ->
                                val hostLabel = discoveredAdb.connectHost?.let { "$it:" }.orEmpty()
                                Text(
                                    text = "Bulunan Bağlantı: $hostLabel$cPort",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ToneSuccess,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(ToneSuccess.copy(alpha = 0.16f))
                                        .clickable {
                                            connectPortInput = cPort.toString()
                                            if (detectedTerminalEnv == TerminalEnvironment.AVF &&
                                                !discoveredAdb.connectHost.isNullOrBlank()
                                            ) {
                                                adbHostInput = discoveredAdb.connectHost.orEmpty()
                                            }
                                        }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }

                    if (runtimeMode == RuntimeMode.BRIDGE) {
                        HorizontalDivider(thickness = 0.5.dp, color = ClaudeBorder)

                        val fieldColors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ClaudeTerracotta,
                            unfocusedBorderColor = ClaudeBorder,
                            focusedTextColor = ClaudeInk,
                            unfocusedTextColor = ClaudeInk,
                            focusedLabelColor = ClaudeTerracotta,
                            unfocusedLabelColor = ClaudeMuted
                        )

                        OutlinedTextField(
                            value = adbHostInput,
                            onValueChange = { adbHostInput = it },
                            label = { Text("ADB Host (Termux: 127.0.0.1, AVF: Wi-Fi IP)") },
                            singleLine = true,
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )

                        // Pairing row: Port + 6-digit code + Pair button
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = pairPortInput,
                                onValueChange = { pairPortInput = it.filter(Char::isDigit).take(5) },
                                label = { Text("Eşl. Port") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                colors = fieldColors,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = pairCodeInput,
                                onValueChange = { pairCodeInput = it.filter(Char::isDigit).take(6) },
                                label = { Text("6 Hane Kod") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                colors = fieldColors,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = {
                                    val port = pairPortInput.toIntOrNull()
                                    if (port != null && pairCodeInput.length == 6) {
                                        repo.pairWirelessAdb(port, pairCodeInput, adbHostInput)
                                    }
                                },
                                enabled = !adbBusy &&
                                    (pairPortInput.toIntOrNull() in 1..65535) &&
                                    pairCodeInput.length == 6,
                                colors = ButtonDefaults.buttonColors(containerColor = ClaudeTerracotta)
                            ) {
                                Text("Eşle", color = Color.White)
                            }
                        }

                        // Connect row: Connect port + Connect button
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = connectPortInput,
                                onValueChange = { connectPortInput = it.filter(Char::isDigit).take(5) },
                                label = { Text("Kablosuz ADB Bağlantı Portu") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                colors = fieldColors,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = {
                                    val port = connectPortInput.toIntOrNull()
                                    if (port != null) {
                                        repo.connectWirelessAdb(port, adbHostInput)
                                    }
                                },
                                enabled = !adbBusy && (connectPortInput.toIntOrNull() in 1..65535),
                                colors = ButtonDefaults.buttonColors(containerColor = ToneSuccess)
                            ) {
                                Text("Bağlan", color = Color.Black)
                            }
                        }

                        if (adbStatus?.connected == true) {
                            OutlinedButton(
                                onClick = { repo.disconnectWirelessAdb() },
                                enabled = !adbBusy,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("ADB bağlantısını kes")
                            }
                        }

                        if (!adbMessage.isNullOrBlank()) {
                            Text(
                                text = adbMessage.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (adbMessage.orEmpty().contains("hata", ignoreCase = true) ||
                                    adbMessage.orEmpty().contains("başarısız", ignoreCase = true)
                                ) ToneDanger else ToneSuccess
                            )
                        }

                        Text(
                            text = "İpucu: Ajan sohbetten `agy-android-test . paket/.MainActivity` komutuyla derleme + kurulum + ekran görüntüsü + UI ağacı + logcat testini otomatik çalıştırabilir.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ClaudeSubtle
                        )

                        HorizontalDivider(thickness = 0.5.dp, color = ClaudeBorder)

                        // Visual inspection of `agy-android-test` or live `adb screencap` output
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    loadingScreenshot = true
                                    screenshotStatus = "Son test görüntüsü yükleniyor..."
                                    repo.fetchLatestTestScreenshot(
                                        live = false,
                                        onReady = { file ->
                                            uiScope.launch {
                                                val bmp = withContext(Dispatchers.IO) {
                                                    runCatching { BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap() }.getOrNull()
                                                }
                                                loadingScreenshot = false
                                                testScreenshotBitmap = bmp
                                                screenshotStatus = if (bmp != null) "Son agy-android-test görüntüsü" else "Görsel çözümlenemedi"
                                            }
                                        },
                                        onError = { err ->
                                            loadingScreenshot = false
                                            screenshotStatus = err
                                        }
                                    )
                                },
                                enabled = !loadingScreenshot,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Screenshot,
                                    contentDescription = null,
                                    tint = ClaudeTerracotta,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(5.dp))
                                Text("Test Görüntüsü", maxLines = 1)
                            }

                            OutlinedButton(
                                onClick = {
                                    loadingScreenshot = true
                                    screenshotStatus = "Canlı ADB ekran görüntüsü alınıyor..."
                                    repo.fetchLatestTestScreenshot(
                                        live = true,
                                        onReady = { file ->
                                            uiScope.launch {
                                                val bmp = withContext(Dispatchers.IO) {
                                                    runCatching { BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap() }.getOrNull()
                                                }
                                                loadingScreenshot = false
                                                testScreenshotBitmap = bmp
                                                screenshotStatus = if (bmp != null) "Canlı cihaz ekran görüntüsü" else "Görsel çözümlenemedi"
                                            }
                                        },
                                        onError = { err ->
                                            loadingScreenshot = false
                                            screenshotStatus = err
                                        }
                                    )
                                },
                                enabled = !loadingScreenshot && adbStatus?.connected == true,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Canlı Yakala", maxLines = 1)
                            }
                        }

                        if (!screenshotStatus.isNullOrBlank()) {
                            Text(
                                text = screenshotStatus.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (testScreenshotBitmap != null) ToneSuccess else ClaudeMuted
                            )
                        }

                        testScreenshotBitmap?.let { bmp ->
                            Image(
                                bitmap = bmp,
                                contentDescription = "Test ekran görüntüsü",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(320.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(ClaudeCodeBg)
                                    .border(0.75.dp, ClaudeBorder, RoundedCornerShape(12.dp))
                            )
                        }
                    }
                }
            }

            // 3. Bridge / Runtime Status
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Köprü durumu",
                    style = MaterialTheme.typography.titleMedium,
                    color = ClaudeInk
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(ClaudeSurface)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SettingRow(
                        "Çalışma modu",
                        if (runtimeMode == RuntimeMode.EMBEDDED) "Dahili motor (Termux'suz)" else "Harici köprü (${config.host}:${config.port})"
                    )
                    SettingRow(
                        "Bağlantı",
                        when (connectionStatus) {
                            ConnectionStatus.CONNECTED -> "Hazır"
                            ConnectionStatus.CONNECTING -> "Başlatılıyor"
                            ConnectionStatus.RECONNECTING -> "Yeniden bağlanıyor"
                            ConnectionStatus.AUTH_ERROR -> "Giriş gerekli"
                            else -> "Kapalı"
                        },
                        valueColor = if (connectionStatus == ConnectionStatus.CONNECTED) ToneSuccess else ClaudeMuted
                    )
                    SettingRow(
                        "Ajan motoru",
                        if (bridgeStatus.acpRunning) "${bridgeStatus.mode} (çalışıyor)" else "${bridgeStatus.mode} (durdu)"
                    )
                    SettingRow("Son olay", "#${replayStats.lastSeq}")
                    SettingRow("Tampon aralığı", "#${bridgeStatus.bufferedFrom} – #${bridgeStatus.latestSeq}")

                    if (!bridgeStatus.lastError.isNullOrBlank()) {
                        Text(
                            text = bridgeStatus.lastError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = ToneDanger
                        )
                    }
                }

                Button(
                    onClick = {
                        repo.reconnectNow()
                        onEnsureService()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = ClaudeTerracotta)
                ) {
                    Text("Yeniden bağlan", color = Color.White)
                }
            }

            // 4. Optional AVF Doze ADB Command
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "AVF uyku muafiyeti (isteğe bağlı)",
                    style = MaterialTheme.typography.titleMedium,
                    color = ClaudeInk
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(ClaudeSurface)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Harici AVF Linux Terminal köprüsü kullanıyorsanız Doze muafiyeti komutu:",
                        style = MaterialTheme.typography.bodySmall,
                        color = ClaudeSubtle
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(ClaudeCodeBg)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = AVF_DOZE_ADB_CMD,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.5.sp,
                            color = ClaudeMuted,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("AVF ADB", AVF_DOZE_ADB_CMD))
                                copiedAdb = true
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                Icons.Default.ContentCopy,
                                contentDescription = "Kopyala",
                                tint = ClaudeTerracotta,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                    if (copiedAdb) {
                        Text("Kopyalandı", style = MaterialTheme.typography.bodySmall, color = ToneSuccess)
                    }
                }
            }

            // 5. Pairing & Account
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Eşleştirme",
                    style = MaterialTheme.typography.titleMedium,
                    color = ClaudeInk
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(ClaudeSurface)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onOpenRePair)
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            Icons.Default.QrCodeScanner,
                            contentDescription = null,
                            tint = ClaudeTerracotta,
                            modifier = Modifier.size(19.dp)
                        )
                        Text("Hesap girişi veya mod değiştir", style = MaterialTheme.typography.bodyMedium)
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = ClaudeBorder)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onResetPairing)
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            Icons.Default.DeleteOutline,
                            contentDescription = null,
                            tint = ToneDanger,
                            modifier = Modifier.size(19.dp)
                        )
                        Text(
                            "Anahtarı ve eşleştirmeyi sil",
                            style = MaterialTheme.typography.bodyMedium,
                            color = ToneDanger
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun PermissionStatusRow(
    title: String,
    subtitle: String,
    granted: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = if (granted) Icons.Default.CheckCircle else Icons.Default.WarningAmber,
            contentDescription = null,
            tint = if (granted) ToneSuccess else ToneWarning,
            modifier = Modifier.size(18.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = ClaudeInk
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = ClaudeMuted
            )
        }
        if (granted) {
            Text(
                text = "Açık",
                style = MaterialTheme.typography.labelMedium,
                color = ToneSuccess
            )
        } else {
            Text(
                text = actionLabel,
                style = MaterialTheme.typography.labelMedium,
                color = ClaudeTerracotta,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onAction)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
private fun ToolchainStatusChip(
    label: String,
    ready: Boolean
) {
    val accent = if (ready) ToneSuccess else ClaudeMuted
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (ready) ToneSuccess.copy(alpha = 0.14f) else ClaudeSurfaceRaised)
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(
            imageVector = if (ready) Icons.Default.CheckCircle else Icons.Default.WarningAmber,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(13.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = accent
        )
    }
}

@Composable
private fun SettingRow(
    label: String,
    value: String,
    valueColor: Color = ClaudeInk
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, style = MaterialTheme.typography.bodySmall, color = ClaudeMuted)
        Text(text = value, style = MaterialTheme.typography.bodySmall, color = valueColor)
    }
}
