package dev.agypocket.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.agypocket.app.TerracottaSparkIcon
import dev.agypocket.app.data.model.ConnectionConfig
import dev.agypocket.app.data.repository.AgentRepository
import dev.agypocket.app.ui.components.QrScannerDialog
import dev.agypocket.app.ui.theme.ClaudeBg
import dev.agypocket.app.ui.theme.ClaudeBorder
import dev.agypocket.app.ui.theme.ClaudeCodeBg
import dev.agypocket.app.ui.theme.ClaudeInk
import dev.agypocket.app.ui.theme.ClaudeMuted
import dev.agypocket.app.ui.theme.ClaudeSurface
import dev.agypocket.app.ui.theme.ClaudeTerracotta
import dev.agypocket.app.ui.theme.ToneDanger
import dev.agypocket.app.ui.theme.ToneSuccess
import dev.agypocket.app.ui.theme.ToneWarning
import dev.agypocket.app.util.PairingUriParser
import kotlinx.coroutines.launch

@Composable
fun OnboardingScreen(
    repo: AgentRepository,
    pendingDeepLink: String?,
    onDeepLinkConsumed: () -> Unit,
    onDone: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val embeddedAvailable = repo.isEmbeddedBinaryAvailable
    val loginOutput by repo.loginOutput.collectAsState()
    val detectedLoginUrl by repo.detectedLoginUrl.collectAsState()
    val isLoginRunning by repo.isLoginRunning.collectAsState()
    val existingBridgeCfg by repo.config.collectAsState()

    var oauthCode by remember { mutableStateOf("") }
    var geminiApiKey by remember { mutableStateOf("") }
    var showApiKeyPanel by remember { mutableStateOf(false) }
    var showRemoteBridgePanel by remember { mutableStateOf(!embeddedAvailable) }

    // Optional external bridge state
    var host by remember { mutableStateOf(existingBridgeCfg.host.ifBlank { "127.0.0.1" }) }
    var port by remember { mutableStateOf(existingBridgeCfg.port.toString()) }
    var pinInput by remember { mutableStateOf("") }
    var showQrScanner by remember { mutableStateOf(false) }
    var claimingPin by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var feedbackError by remember { mutableStateOf(false) }
    var pendingConfirmConfig by remember { mutableStateOf<ConnectionConfig?>(null) }

    fun openUrl(url: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("Google OAuth URL", url))
            feedbackError = false
            feedback = "Giriş bağlantısı panoya kopyalandı, tarayıcıda açabilirsiniz."
        }
    }

    fun applyBridgeUri(uri: String, requireUserConfirmation: Boolean = false) {
        PairingUriParser.parse(uri).fold(
            onSuccess = { parsed ->
                if (requireUserConfirmation) {
                    pendingConfirmConfig = parsed
                } else {
                    repo.saveAndConnect(parsed)
                    onDone()
                }
            },
            onFailure = { err ->
                feedbackError = true
                feedback = err.message ?: "Geçersiz eşleştirme linki"
            }
        )
    }

    LaunchedEffect(pendingDeepLink) {
        if (!pendingDeepLink.isNullOrBlank()) {
            // Security (android-intent-security): require explicit confirmation before replacing active bridge credentials
            applyBridgeUri(pendingDeepLink, requireUserConfirmation = true)
            onDeepLinkConsumed()
        }
    }

    pendingConfirmConfig?.let { candidate ->
        val isLocal = candidate.host == "127.0.0.1" || candidate.host.equals("localhost", ignoreCase = true)
        AlertDialog(
            onDismissRequest = { pendingConfirmConfig = null },
            containerColor = ClaudeSurface,
            titleContentColor = ClaudeInk,
            textContentColor = ClaudeMuted,
            title = { Text("Köprü eşleştirmesini onayla") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Bir eşleştirme bağlantısı alındı. Yeni köprü ayarlarına geçmek istiyor musunuz?",
                        style = MaterialTheme.typography.bodySmall,
                        color = ClaudeInk
                    )
                    Text(
                        text = "Cihaz: ${candidate.deviceName}\nAdres: ${candidate.host}:${candidate.port}",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        color = ClaudeMuted
                    )
                    if (!isLocal) {
                        Text(
                            text = "Uyarı: Bu adres yerel cihaz (127.0.0.1) değil. Yalnızca güvendiğiniz köprüleri onaylayın.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ToneWarning
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingConfirmConfig = null
                        repo.saveAndConnect(candidate)
                        onDone()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ClaudeTerracotta)
                ) {
                    Text("Onayla ve bağlan", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingConfirmConfig = null }) {
                    Text("İptal", color = ClaudeMuted)
                }
            }
        )
    }

    if (showQrScanner) {
        QrScannerDialog(
            onQrDetected = { raw ->
                showQrScanner = false
                applyBridgeUri(raw)
            },
            onDismiss = { showQrScanner = false }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ClaudeBg)
            .statusBarsPadding()
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp)
    ) {
        // Editorial Claude-style welcome header
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            TerracottaSparkIcon(modifier = Modifier.size(44.dp))
            Text(
                text = "AgyPocket",
                style = MaterialTheme.typography.headlineSmall
            )
            Text(
                text = if (embeddedAvailable) {
                    "Antigravity doğrudan bu uygulamanın içinde çalışır. Termux veya harici kurulum gerekmez."
                } else {
                    "Yerel veya uzak Antigravity köprüsüne bağlanın."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = ClaudeMuted,
                textAlign = TextAlign.Center
            )
        }

        if (embeddedAvailable) {
            // Option A: Native In-App Google Sign-In (`libagy.so acp --login`)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(ClaudeSurface)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Google hesabıyla giriş",
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = "Antigravity hesabınızla tek seferlik oturum açın; kimlik bilgileri cihazınızda güvenle saklanır.",
                    style = MaterialTheme.typography.bodySmall
                )

                Button(
                    onClick = {
                        repo.startGoogleLogin(onOpenBrowser = ::openUrl)
                    },
                    enabled = !isLoginRunning,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = ClaudeTerracotta)
                ) {
                    if (isLoginRunning) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Giriş bekleniyor...", color = Color.White)
                    } else {
                        Icon(
                            Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Google ile giriş yap", color = Color.White, fontWeight = FontWeight.Medium)
                    }
                }

                // If Google login printed an OAuth link / code prompt, show 1-tap open & code paste
                AnimatedVisibility(visible = isLoginRunning || loginOutput.isNotBlank()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        detectedLoginUrl?.let { url ->
                            OutlinedButton(
                                onClick = { openUrl(url) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Tarayıcı giriş sayfasını tekrar aç")
                            }
                        }

                        if (isLoginRunning) {
                            OutlinedTextField(
                                value = oauthCode,
                                onValueChange = { oauthCode = it },
                                label = { Text("Tarayıcıdan aldığınız doğrulama kodu") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { repo.cancelGoogleLogin() },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("İptal")
                                }
                                Button(
                                    enabled = oauthCode.isNotBlank(),
                                    onClick = {
                                        val ok = repo.submitGoogleLoginCode(oauthCode)
                                        if (ok) oauthCode = ""
                                    },
                                    modifier = Modifier.weight(1.4f),
                                    colors = ButtonDefaults.buttonColors(containerColor = ToneSuccess)
                                ) {
                                    Text("Kodu onayla", color = Color(0xFF0A2116))
                                }
                            }
                        }

                        if (loginOutput.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(ClaudeCodeBg)
                                    .padding(10.dp)
                            ) {
                                Text(
                                    text = loginOutput.takeLast(600),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    lineHeight = 15.sp,
                                    color = ClaudeMuted
                                )
                            }
                        }
                    }
                }
            }

            // Option B: Instant Gemini API Key Sign-In
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(ClaudeSurface)
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showApiKeyPanel = !showApiKeyPanel },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            Icons.Default.Key,
                            contentDescription = null,
                            tint = ClaudeTerracotta,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "veya Gemini API anahtarıyla başla",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    Icon(
                        imageVector = if (showApiKeyPanel) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null,
                        tint = ClaudeMuted
                    )
                }

                AnimatedVisibility(visible = showApiKeyPanel) {
                    Column(
                        modifier = Modifier.padding(top = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Google AI Studio API anahtarınız Android Keystore ile şifrelenir ve doğrudan dahili Antigravity motoruna verilir.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        OutlinedTextField(
                            value = geminiApiKey,
                            onValueChange = { geminiApiKey = it.trim() },
                            label = { Text("GEMINI_API_KEY") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            enabled = geminiApiKey.length >= 16,
                            onClick = {
                                repo.saveGeminiApiKeyAndStart(geminiApiKey)
                                onDone()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = ClaudeTerracotta)
                        ) {
                            Text("Anahtarla başla", color = Color.White)
                        }
                    }
                }
            }

            // Quick direct continue if user already signed in or wants to inspect Terminal first
            OutlinedButton(
                onClick = {
                    repo.continueEmbeddedDirectly()
                    onDone()
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Girişi sonra yap, uygulamayı aç")
            }
        }

        HorizontalDivider(thickness = 0.5.dp, color = ClaudeBorder)

        // Option C (Collapsed): External Bridge Mode (AVF / Termux / Remote PC)
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showRemoteBridgePanel = !showRemoteBridgePanel }
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Harici köprüye bağlan (Termux, AVF veya PC)",
                    style = MaterialTheme.typography.bodySmall,
                    color = ClaudeMuted
                )
                Icon(
                    imageVector = if (showRemoteBridgePanel) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null,
                    tint = ClaudeMuted
                )
            }

            AnimatedVisibility(visible = showRemoteBridgePanel) {
                Column(
                    modifier = Modifier.padding(top = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = host,
                            onValueChange = { host = it.trim() },
                            label = { Text("Host") },
                            singleLine = true,
                            modifier = Modifier.weight(2f)
                        )
                        OutlinedTextField(
                            value = port,
                            onValueChange = { port = it.filter(Char::isDigit) },
                            label = { Text("Port") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { raw ->
                            val digits = raw.filter(Char::isDigit).take(6)
                            pinInput = if (digits.length > 3) {
                                "${digits.substring(0, 3)}-${digits.substring(3)}"
                            } else digits
                        },
                        label = { Text("6 haneli eşleştirme kodu") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )

                    val cleanPin = pinInput.filter(Char::isDigit)
                    val activePort = port.toIntOrNull() ?: 18420
                    Button(
                        enabled = cleanPin.length == 6 && !claimingPin,
                        onClick = {
                            claimingPin = true
                            feedback = null
                            scope.launch {
                                val res = repo.claimPairingCode(host.ifBlank { "127.0.0.1" }, activePort, cleanPin)
                                claimingPin = false
                                res.fold(
                                    onSuccess = { cfg ->
                                        repo.saveAndConnect(cfg)
                                        onDone()
                                    },
                                    onFailure = { err ->
                                        feedbackError = true
                                        feedback = err.message ?: "Kod doğrulanamadı"
                                    }
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = ClaudeTerracotta)
                    ) {
                        Text(if (claimingPin) "Doğrulanıyor..." else "Köprüye bağlan", color = Color.White)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showQrScanner = true },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("QR tara")
                        }
                        OutlinedButton(
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val clip = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
                                if (!clip.isNullOrBlank()) {
                                    applyBridgeUri(clip)
                                } else {
                                    feedbackError = true
                                    feedback = "Panoda eşleştirme linki yok."
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Link yapıştır")
                        }
                    }
                }
            }
        }

        if (!feedback.isNullOrBlank()) {
            Text(
                text = feedback.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = if (feedbackError) ToneDanger else ToneSuccess
            )
        }
    }
}
