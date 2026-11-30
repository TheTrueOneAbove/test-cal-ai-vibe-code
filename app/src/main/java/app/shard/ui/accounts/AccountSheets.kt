package app.shard.ui.accounts

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.shard.data.AccountManager
import app.shard.data.ModrinthAccount
import app.shard.ui.components.friendlyMessage
import app.shard.ui.components.rememberStillImage
import app.shard.ui.glass.GlassButton
import app.shard.ui.glass.GlassSheet
import app.shard.ui.glass.glassCard
import app.shard.ui.theme.Motion
import app.shard.ui.theme.Shard
import coil3.compose.AsyncImage
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedRectangle
import kotlinx.coroutines.launch

private const val MODRINTH_TOKENS_URL = "https://modrinth.com/settings/pats"
private const val CURSEFORGE_CONSOLE_URL = "https://console.curseforge.com/"

@Composable
fun ModrinthSignInSheet(
    visible: Boolean,
    account: ModrinthAccount?,
    accounts: AccountManager,
    onDismiss: () -> Unit,
) {
    val colors = Shard.colors
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var token by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(visible) {
        if (visible) {
            token = ""
            error = null
        }
    }

    GlassSheet(
        visible = visible,
        onDismiss = onDismiss,
        header = { SheetTitle(if (account != null) "Modrinth account" else "Sign in to Modrinth") },
        footer = {
            if (account != null) {
                GlassButton(
                    text = "Sign out",
                    onClick = {
                        scope.launch {
                            accounts.signOutModrinth()
                            onDismiss()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                GlassButton(
                    text = if (busy) "Checking…" else "Sign in",
                    accent = true,
                    enabled = !busy && token.isNotBlank(),
                    onClick = {
                        busy = true
                        error = null
                        scope.launch {
                            accounts.signInModrinth(token)
                                .onSuccess { onDismiss() }
                                .onFailure { error = if (it is IllegalArgumentException) it.message else it.friendlyMessage() }
                            busy = false
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
    ) {
        Column(Modifier.padding(horizontal = 20.dp)) {
            if (account != null) {
                Row(
                    Modifier.fillMaxWidth().glassCard(colors, RoundedRectangle(22.dp)).padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val avatar = rememberStillImage(account.avatarUrl)
                    Box(Modifier.size(52.dp).clip(CircleShape).background(colors.cardFillTop), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Person, null, tint = colors.textSecondary)
                        if (avatar != null) AsyncImage(avatar, null, contentScale = ContentScale.Crop, modifier = Modifier.size(52.dp))
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(account.displayName?.takeIf { it.isNotBlank() } ?: account.username, style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                        Text("@${account.username}", style = MaterialTheme.typography.bodySmall, color = colors.textTertiary)
                    }
                    Icon(Icons.Rounded.CheckCircle, "Signed in", tint = colors.success)
                }
                Spacer(Modifier.height(12.dp))
                Body("Follow projects from their pages, and see what you follow under Library → Following.")
            } else {
                Body("Modrinth signs apps in with a personal access token. Shard stores it encrypted on this device and only sends it to Modrinth.")
                Spacer(Modifier.height(14.dp))
                Step("1", "Create a token on modrinth.com. Enable the USER_READ and USER_WRITE scopes (needed to see and change what you follow).")
                Spacer(Modifier.height(8.dp))
                LinkChip("Open Modrinth token settings") { runCatching { uri.openUri(MODRINTH_TOKENS_URL) } }
                Spacer(Modifier.height(14.dp))
                Step("2", "Paste the token here.")
                Spacer(Modifier.height(8.dp))
                SecretField(value = token, onValueChange = { token = it; error = null }, placeholder = "mrp_…")
                ErrorText(error)
            }
        }
    }
}

@Composable
fun CurseForgeKeySheet(
    visible: Boolean,
    connected: Boolean,
    accounts: AccountManager,
    onDismiss: () -> Unit,
) {
    val colors = Shard.colors
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var key by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(visible) {
        if (visible) {
            key = ""
            error = null
        }
    }

    GlassSheet(
        visible = visible,
        onDismiss = onDismiss,
        header = { SheetTitle(if (connected) "CurseForge connected" else "Connect CurseForge") },
        footer = {
            if (connected) {
                GlassButton(
                    text = "Remove API key",
                    onClick = {
                        scope.launch {
                            accounts.disconnectCurseForge()
                            onDismiss()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                GlassButton(
                    text = if (busy) "Checking…" else "Connect",
                    accent = true,
                    enabled = !busy && key.isNotBlank(),
                    onClick = {
                        busy = true
                        error = null
                        scope.launch {
                            accounts.connectCurseForge(key)
                                .onSuccess { onDismiss() }
                                .onFailure { error = if (it is IllegalArgumentException) it.message else it.friendlyMessage() }
                            busy = false
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
    ) {
        Column(Modifier.padding(horizontal = 20.dp)) {
            if (connected) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.CheckCircle, null, tint = colors.success)
                    Spacer(Modifier.width(10.dp))
                    Body("Shard can browse CurseForge with your API key. It's stored encrypted on this device.")
                }
            } else {
                Body("CurseForge doesn't offer account sign-in to third-party apps. Instead, its API is unlocked with a free API key from the CurseForge for Studios console. Shard stores it encrypted and only sends it to CurseForge.")
                Spacer(Modifier.height(14.dp))
                Step("1", "Sign in to the CurseForge for Studios console and create an API key.")
                Spacer(Modifier.height(8.dp))
                LinkChip("Open CurseForge console") { runCatching { uri.openUri(CURSEFORGE_CONSOLE_URL) } }
                Spacer(Modifier.height(14.dp))
                Step("2", "Paste the key here.")
                Spacer(Modifier.height(8.dp))
                SecretField(value = key, onValueChange = { key = it; error = null }, placeholder = "API key")
                ErrorText(error)
            }
        }
    }
}

@Composable
fun SheetTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.headlineSmall,
        color = Shard.colors.textPrimary,
        modifier = Modifier.padding(start = 22.dp, end = 22.dp, bottom = 8.dp),
    )
}

@Composable
private fun Body(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = Shard.colors.textSecondary)
}

@Composable
private fun Step(number: String, text: String) {
    val colors = Shard.colors
    Row(verticalAlignment = Alignment.Top) {
        Box(
            Modifier.size(24.dp).clip(CircleShape).background(colors.accent.copy(alpha = 0.22f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(number, style = MaterialTheme.typography.labelMedium, color = colors.accentContent)
        }
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary, modifier = Modifier.weight(1f))
    }
}

@Composable
fun LinkChip(label: String, indent: Dp = 34.dp, onClick: () -> Unit) {
    val colors = Shard.colors
    Row(
        Modifier
            .padding(start = indent)
            .clip(Capsule())
            .background(colors.accent.copy(alpha = 0.16f))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = colors.accentContent)
        Spacer(Modifier.width(6.dp))
        Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, tint = colors.accentContent, modifier = Modifier.size(15.dp))
    }
}

@Composable
fun ErrorText(error: String?) {
    AnimatedVisibility(visible = error != null, enter = fadeIn(Motion.enter()), exit = fadeOut(Motion.exit())) {
        Text(
            error.orEmpty(),
            style = MaterialTheme.typography.bodySmall,
            color = Shard.colors.danger,
            modifier = Modifier.padding(top = 10.dp, start = 4.dp),
        )
    }
}

/** Masked single-line field for tokens and keys, with paste and show/hide. */
@Composable
fun SecretField(value: String, onValueChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
    val colors = Shard.colors
    val clipboard = LocalClipboardManager.current
    var revealed by remember { mutableStateOf(false) }
    Row(
        modifier
            .fillMaxWidth()
            .glassCard(colors, RoundedRectangle(18.dp))
            .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
    ) {
        Icon(Icons.Rounded.Lock, null, tint = colors.textTertiary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f).padding(vertical = 10.dp)) {
            if (value.isEmpty()) {
                Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = colors.textTertiary, maxLines = 1)
            }
            BasicTextField(
                value = value,
                onValueChange = { onValueChange(it.trim()) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.textPrimary, fontFamily = FontFamily.Monospace),
                cursorBrush = SolidColor(colors.accentContent),
                visualTransformation = if (revealed) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (value.isEmpty()) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).clickable(role = Role.Button) {
                    clipboard.getText()?.text?.trim()?.let(onValueChange)
                },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.ContentPaste, "Paste", tint = colors.accentContent, modifier = Modifier.size(20.dp))
            }
        } else {
            Box(
                Modifier.size(40.dp).clip(CircleShape).clickable(role = Role.Button) { revealed = !revealed },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (revealed) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                    if (revealed) "Hide" else "Show",
                    tint = colors.textSecondary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

