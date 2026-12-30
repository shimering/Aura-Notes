package com.auranotes.android.feature.sync

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.auranotes.android.core.model.AppSettings
import com.auranotes.android.core.ui.components.LiquidGlassSurface
import com.auranotes.android.core.ui.theme.LocalAuraPalette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Cloud Sync, Account Authentication & Local Backup dialog mirroring
 * `src/components/SyncModal.tsx` and `src/components/AccountPanel.tsx`.
 */
@Composable
fun SyncDialog(
    settings: AppSettings,
    syncOrigin: String,
    authSession: AuthSession,
    authConfig: AuthConfig,
    isSyncing: Boolean,
    isAuthBusy: Boolean,
    syncError: String?,
    authError: String?,
    lastSyncSummary: SyncRunSummary?,
    onSignInEmail: (email: String, password: String) -> Unit,
    onSignUpEmail: (name: String, email: String, password: String) -> Unit,
    onSignInGoogle: (onUrlReady: (String) -> Unit) -> Unit,
    onSignOut: () -> Unit,
    onChangePassword: (current: String, next: String) -> Unit,
    onRefreshSession: () -> Unit,
    onCreateVault: () -> Unit,
    onConnectVault: (String) -> Unit,
    onDisconnectVault: () -> Unit,
    onSyncNow: () -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onExportJson: () -> Unit,
    onImportJson: () -> Unit,
    onExportMarkdown: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalAuraPalette.current
    val context = LocalContext.current

    var isSignUpMode by remember { mutableStateOf(false) }
    var nameInput by remember { mutableStateOf("") }
    var emailInput by remember { mutableStateOf("") }
    var passwordInput by remember { mutableStateOf("") }
    var showChangePassword by remember { mutableStateOf(false) }
    var currentPw by remember { mutableStateOf("") }
    var newPw by remember { mutableStateOf("") }

    var vaultKeyInput by remember { mutableStateOf("") }
    var showDisconnectConfirm by remember { mutableStateOf(false) }
    var copiedNotice by remember { mutableStateOf(false) }

    val hasVault = SyncLogic.isValidVaultKey(settings.syncVaultKey)
    val signedInUser = (authSession as? AuthSession.SignedIn)?.user

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        LiquidGlassSurface(
            modifier = Modifier
                .widthIn(max = 580.dp)
                .fillMaxWidth(0.92f)
                .heightIn(max = 760.dp),
            shape = RoundedCornerShape(28.dp),
            thick = true,
            solid = true,
            elevation = 20.dp
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Cloud Sync & Backup", style = MaterialTheme.typography.headlineSmall, color = palette.uiText)
                    IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close sync", tint = palette.uiMuted)
                    }
                }

                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // ---- Section 1: Aura Account (Better Auth) ----
                    SyncSectionHeader("Aura Account")

                    if (signedInUser != null) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(palette.uiActive)
                                .border(1.dp, palette.uiAccent.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(42.dp)
                                        .clip(CircleShape)
                                        .background(palette.uiAccent),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = signedInUser.displayName.take(1).uppercase(),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = if (palette.isDark) Color(0xFF2E125E) else Color.White
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = signedInUser.displayName,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = palette.uiText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (signedInUser.email.isNotBlank()) {
                                        Text(
                                            text = signedInUser.email,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = palette.uiMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                TextButton(onClick = onSignOut, enabled = !isAuthBusy) {
                                    Text("Sign out", color = palette.danger)
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(onClick = { showChangePassword = !showChangePassword }) {
                                    Text(if (showChangePassword) "Hide password form" else "Change password")
                                }
                                Button(
                                    onClick = onSyncNow,
                                    enabled = !isSyncing,
                                    modifier = Modifier.height(44.dp)
                                ) {
                                    if (isSyncing) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                        Spacer(Modifier.width(8.dp))
                                        Text("Syncing…")
                                    } else {
                                        Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Sync Now")
                                    }
                                }
                            }

                            if (showChangePassword) {
                                OutlinedTextField(
                                    value = currentPw,
                                    onValueChange = { currentPw = it },
                                    label = { Text("Current password") },
                                    visualTransformation = PasswordVisualTransformation(),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = newPw,
                                    onValueChange = { newPw = it },
                                    label = { Text("New password (8+ chars)") },
                                    visualTransformation = PasswordVisualTransformation(),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Button(
                                    onClick = {
                                        onChangePassword(currentPw, newPw)
                                        currentPw = ""
                                        newPw = ""
                                        showChangePassword = false
                                    },
                                    enabled = !isAuthBusy && currentPw.isNotEmpty() && newPw.length >= 8,
                                    modifier = Modifier.fillMaxWidth().height(44.dp)
                                ) {
                                    Text("Update password")
                                }
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .border(1.dp, palette.uiLine, RoundedCornerShape(18.dp))
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                ModePill("Sign in", !isSignUpMode, Modifier.weight(1f)) { isSignUpMode = false }
                                ModePill("Create account", isSignUpMode, Modifier.weight(1f)) { isSignUpMode = true }
                            }

                            if (isSignUpMode) {
                                OutlinedTextField(
                                    value = nameInput,
                                    onValueChange = { nameInput = it },
                                    label = { Text("Name") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            OutlinedTextField(
                                value = emailInput,
                                onValueChange = { emailInput = it },
                                label = { Text("Email") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = passwordInput,
                                onValueChange = { passwordInput = it },
                                label = { Text("Password (8+ characters)") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )

                            authError?.let { err ->
                                Text(err, style = MaterialTheme.typography.labelMedium, color = palette.danger)
                            }

                            Button(
                                onClick = {
                                    if (isSignUpMode) onSignUpEmail(nameInput, emailInput, passwordInput)
                                    else onSignInEmail(emailInput, passwordInput)
                                },
                                enabled = !isAuthBusy && emailInput.isNotBlank() && passwordInput.length >= 8,
                                modifier = Modifier.fillMaxWidth().height(48.dp)
                            ) {
                                if (isAuthBusy) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.Rounded.Person, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (isSignUpMode) "Create Account" else "Sign In")
                                }
                            }

                            if (authConfig.google) {
                                OutlinedButton(
                                    onClick = {
                                        onSignInGoogle { url ->
                                            runCatching {
                                                CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(url))
                                            }
                                        }
                                    },
                                    enabled = !isAuthBusy,
                                    modifier = Modifier.fillMaxWidth().height(48.dp)
                                ) {
                                    Text("Continue with Google (Browser)")
                                }
                            }

                            if (authSession is AuthSession.Unavailable) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "Server unreachable or offline",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.warning
                                    )
                                    TextButton(onClick = onRefreshSession) { Text("Retry") }
                                }
                            }
                        }
                    }

                    // ---- Section 2: Cloud Vault Key Pairing (when not signed in) ----
                    if (signedInUser == null) {
                        HorizontalDivider(color = palette.uiLine)
                        SyncSectionHeader("Cloud Vault Key Pairing")

                        if (hasVault) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(palette.uiActive)
                                    .border(1.dp, palette.uiAccent.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Rounded.CloudDone, contentDescription = null, tint = palette.uiAccent)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Connected Vault", style = MaterialTheme.typography.labelSmall, color = palette.uiMuted)
                                        Text(
                                            text = settings.syncVaultKey,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = palette.uiText
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            cm.setPrimaryClip(ClipData.newPlainText("Aura Sync Key", settings.syncVaultKey))
                                            copiedNotice = true
                                        },
                                        modifier = Modifier.size(44.dp)
                                    ) {
                                        Icon(
                                            if (copiedNotice) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                            contentDescription = "Copy vault key",
                                            tint = palette.uiAccent
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            val link = "$syncOrigin/?sync=${settings.syncVaultKey}"
                                            val share = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(Intent.EXTRA_TEXT, link)
                                            }
                                            context.startActivity(Intent.createChooser(share, "Share Aura Notes Vault Link"))
                                        },
                                        modifier = Modifier.size(44.dp)
                                    ) {
                                        Icon(Icons.Rounded.Share, contentDescription = "Share vault link", tint = palette.uiAccent)
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = onSyncNow,
                                        enabled = !isSyncing,
                                        modifier = Modifier.weight(1f).height(46.dp)
                                    ) {
                                        if (isSyncing) {
                                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                            Spacer(Modifier.width(8.dp))
                                            Text("Syncing…")
                                        } else {
                                            Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Sync Now")
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = { showDisconnectConfirm = true },
                                        modifier = Modifier.height(46.dp)
                                    ) {
                                        Icon(Icons.Rounded.LinkOff, contentDescription = null, tint = palette.danger, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Disconnect", color = palette.danger)
                                    }
                                }
                            }
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(18.dp))
                                    .border(1.dp, palette.uiLine, RoundedCornerShape(18.dp))
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    "Pair this device with your Aura Notes web app using a shared Sync Vault Key (no account needed).",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.uiMuted
                                )
                                Button(
                                    onClick = onCreateVault,
                                    enabled = !isSyncing,
                                    modifier = Modifier.fillMaxWidth().height(46.dp)
                                ) {
                                    Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Create New Sync Vault")
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedTextField(
                                        value = vaultKeyInput,
                                        onValueChange = { vaultKeyInput = it },
                                        placeholder = { Text("aura-sync-xxxx-xxxx-xxxx") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Button(
                                        onClick = {
                                            onConnectVault(vaultKeyInput.trim())
                                            vaultKeyInput = ""
                                        },
                                        enabled = !isSyncing && SyncLogic.isValidVaultKey(vaultKeyInput),
                                        modifier = Modifier.height(52.dp)
                                    ) {
                                        Text("Connect")
                                    }
                                }
                            }
                        }
                    }

                    // Sync status / error readout
                    syncError?.let { err ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(palette.dangerBg)
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.CloudOff, contentDescription = null, tint = palette.danger, modifier = Modifier.size(18.dp))
                            Text(err, style = MaterialTheme.typography.labelMedium, color = palette.danger)
                        }
                    }

                    val lastSynced = settings.lastSyncedAt ?: lastSyncSummary?.syncedAt
                    if (lastSynced != null) {
                        val timeStr = remember(lastSynced) {
                            SimpleDateFormat("MMM d, HH:mm:ss", Locale.getDefault()).format(Date(lastSynced))
                        }
                        val detail = lastSyncSummary?.let {
                            " (${it.mode}: ${it.pushed} pushed, ${it.pulled} pulled, ${it.deleted} deleted)"
                        } ?: ""
                        Text(
                            text = "Last synced: $timeStr$detail",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.uiMuted
                        )
                    }

                    HorizontalDivider(color = palette.uiLine)

                    // ---- Section 3: Sync Preferences ----
                    SyncSectionHeader("Sync Preferences")
                    SyncSwitchRow(
                        label = "Auto-sync in background",
                        checked = settings.autoSyncEnabled,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(autoSyncEnabled = v) } }
                    )
                    SyncSwitchRow(
                        label = "Sync theme & layout",
                        checked = settings.syncThemeAndLayout,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(syncThemeAndLayout = v) } }
                    )
                    SyncSwitchRow(
                        label = "Sync stylus & inking defaults",
                        checked = settings.syncStylusPrefs,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(syncStylusPrefs = v) } }
                    )

                    HorizontalDivider(color = palette.uiLine)

                    // ---- Section 4: Local Backup & Export ----
                    SyncSectionHeader("Local Backup & Export")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onExportJson,
                            modifier = Modifier.weight(1f).height(46.dp)
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Export JSON")
                        }
                        OutlinedButton(
                            onClick = onImportJson,
                            modifier = Modifier.weight(1f).height(46.dp)
                        ) {
                            Icon(Icons.Rounded.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Import JSON")
                        }
                    }
                    OutlinedButton(
                        onClick = onExportMarkdown,
                        modifier = Modifier.fillMaxWidth().height(46.dp)
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Export All Notes as Markdown (.md)")
                    }
                }
            }
        }
    }

    if (showDisconnectConfirm) {
        AlertDialog(
            onDismissRequest = { showDisconnectConfirm = false },
            title = { Text("Disconnect Sync Vault?") },
            text = { Text("Notes already saved on this device will remain locally, but automatic cloud sync will stop.") },
            confirmButton = {
                TextButton(onClick = {
                    showDisconnectConfirm = false
                    onDisconnectVault()
                }) { Text("Disconnect", color = palette.danger) }
            },
            dismissButton = {
                TextButton(onClick = { showDisconnectConfirm = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun SyncSectionHeader(title: String) {
    val palette = LocalAuraPalette.current
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = palette.uiAccent
    )
}

@Composable
private fun ModePill(label: String, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val palette = LocalAuraPalette.current
    Box(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (active) palette.uiActive else Color.Transparent)
            .border(
                width = if (active) 1.5.dp else 1.dp,
                color = if (active) palette.uiAccent else palette.uiLine,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            color = if (active) palette.uiAccent else palette.uiText
        )
    }
}

@Composable
private fun SyncSwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val palette = LocalAuraPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clickable { onCheckedChange(!checked) },
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = palette.uiText)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
