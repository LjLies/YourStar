// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar.ui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontFamily
import io.github.ljlies.yourstar.data.DeviceSignIn
import kotlinx.coroutines.Job
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.ljlies.yourstar.R
import io.github.ljlies.yourstar.StarViewModel
import io.github.ljlies.yourstar.data.Forge
import io.github.ljlies.yourstar.data.RepoLink
import kotlinx.coroutines.launch

/** The forge on [host], from the built-in lists or what was found out about it. */
fun forgeOf(host: String, known: Map<String, Forge>): Forge = when (host) {
    "github.com" -> Forge.GITHUB
    in RepoLink.KNOWN_GITLAB -> Forge.GITLAB
    in RepoLink.KNOWN_GITEA -> Forge.GITEA
    else -> known[host] ?: Forge.OTHER
}

@Composable
fun forgeName(forge: Forge): String = when (forge) {
    Forge.GITHUB -> "GitHub"
    Forge.GITLAB -> "GitLab"
    Forge.GITEA -> "Forgejo / Gitea"
    Forge.OTHER -> stringResource(R.string.forge_other)
}

/** Where to make a token that can star, and what to tick. */
fun tokenPage(host: String, forge: Forge): String = when (forge) {
    // Classic, with public_repo ticked: a fine-grained token can only star the repositories it was
    // given (the owner's own, or some of them), never anyone else's
    Forge.GITHUB -> "https://github.com/settings/tokens/new?scopes=public_repo&description=YourStar"
    Forge.GITLAB -> "https://$host/-/user_settings/personal_access_tokens?name=YourStar&scopes=api"
    Forge.GITEA -> "https://$host/user/settings/applications"
    Forge.OTHER -> "https://$host"
}

@Composable
fun AccountsScreen(vm: StarViewModel, onBack: () -> Unit) {
    val state by vm.state.collectAsState()
    var editing by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }
    // The big three, then every host an app's repository is on that has an API, then any with a token
    val hosts = remember(state.apps, state.tokenHosts, state.hostForges) {
        (listOf("github.com", "codeberg.org", "gitlab.com") +
            state.apps.mapNotNull { state.link(it) }.filter { it.forge != Forge.OTHER }.map { it.host }.sorted() +
            state.tokenHosts.sorted()).distinct()
    }
    Scaffold(containerColor = Color.Transparent, topBar = { BackTopBar(stringResource(R.string.accounts), onBack) }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
            Text(
                stringResource(R.string.accounts_intro), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp),
            )
            for (host in hosts) {
                val forge = forgeOf(host, state.hostForges)
                val apps = state.apps.count { state.link(it)?.host == host && it.installed }
                val user = if (host in state.tokenHosts) vm.tokenUser(host) ?: "✓" else null
                ListItem(
                    leadingContent = {
                        if (user != null) Icon(Icons.Rounded.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
                        else Icon(Icons.Rounded.Key, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    },
                    headlineContent = { Text(host) },
                    supportingContent = {
                        Text(
                            forgeName(forge) + " · " + (user?.let { stringResource(R.string.signed_in_as, it) } ?: stringResource(R.string.no_token)) +
                                if (apps > 0) " · " + androidx.compose.ui.res.pluralStringResource(R.plurals.apps_count, apps, apps) else "",
                        )
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable { editing = host },
                )
            }
            TextButton(onClick = { adding = true }, modifier = Modifier.padding(start = 8.dp, top = 8.dp)) {
                Icon(Icons.Rounded.Add, null)
                Text(stringResource(R.string.add_server), modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
    editing?.let { host ->
        TokenDialog(vm, host, forgeOf(host, state.hostForges), onDismiss = { editing = null })
    }
    if (adding) AddServerDialog(vm, onDismiss = { adding = false }) { host -> adding = false; editing = host }
}

/**
 * Connecting one site: signing in where the app can, else (or as well) pasting a token. From a
 * star tapped without a connected account, [onConnected] goes on to star that app, and
 * [onBrowserInstead] offers to star it in the browser.
 */
@Composable
fun TokenDialog(
    vm: StarViewModel,
    host: String,
    initialForge: Forge,
    onDismiss: () -> Unit,
    onConnected: () -> Unit = onDismiss,
    onBrowserInstead: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var token by remember { mutableStateOf(vm.storedToken(host).orEmpty()) }
    var forge by remember { mutableStateOf(initialForge) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val hadToken = remember { host in vm.state.value.tokenHosts }
    // Where the app can sign in (GitHub, gitlab.com): that's the way; pasting a token is the fallback
    val signIn = vm.canSignIn(host)
    val site = forgeName(forge)
    var pasting by remember { mutableStateOf(!signIn || (hadToken && !vm.signedIn(host))) }
    var code by remember { mutableStateOf<DeviceSignIn.DeviceCode?>(null) }
    var signInJob by remember { mutableStateOf<Job?>(null) }
    // The browser sign-in (Codeberg): second to the token, since it grants the whole account
    val browserSignIn = !signIn && vm.canSignInInBrowser(host)
    var browserJob by remember { mutableStateOf<Job?>(null) }

    fun startBrowserSignIn() {
        error = null
        browserJob = scope.launch {
            try {
                error = vm.browserSignIn(host, forge) { openCustomTab(context, it) }
                if (error == null) onConnected()
            } finally {
                browserJob = null
            }
        }
    }

    fun startSignIn() {
        error = null
        signInJob = scope.launch {
            try {
                val c = vm.signInCode(host)
                code = c
                error = vm.signInWait(host, forge, c)
                if (error == null) onConnected()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                error = e.message ?: e.toString()
            } finally {
                code = null
                signInJob = null
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(host) },
        text = {
          Column {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (forge == Forge.OTHER) {
                    // A server the app doesn't know: let the user say what it runs
                    Text(stringResource(R.string.which_forge), style = MaterialTheme.typography.bodyMedium)
                    for (f in listOf(Forge.GITEA, Forge.GITLAB)) OutlinedButton(onClick = { forge = f; vm.setHostForge(host, f) }) { Text(forgeName(f)) }
                    return@Column
                }
                if (signIn) {
                    val c = code
                    when {
                        c != null -> {
                            // The code to approve on github.com, and a button that copies it and goes there
                            Text(stringResource(R.string.sign_in_code_help, site), style = MaterialTheme.typography.bodyMedium)
                            Text(
                                c.userCode, style = MaterialTheme.typography.headlineMedium, fontFamily = FontFamily.Monospace,
                                modifier = Modifier.align(Alignment.CenterHorizontally),
                            )
                            FilledTonalButton(
                                onClick = {
                                    val clipboard = context.getSystemService(ClipboardManager::class.java)
                                    clipboard.setPrimaryClip(ClipData.newPlainText("$site code", c.userCode))
                                    openUrl(context, c.openUri)
                                },
                                modifier = Modifier.align(Alignment.CenterHorizontally),
                            ) {
                                Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(18.dp))
                                Text(stringResource(R.string.sign_in_copy_open, site), modifier = Modifier.padding(start = 8.dp))
                            }
                            // For signing in from another device, e.g. a computer already signed in to the site
                            SelectionContainer {
                                Text(
                                    stringResource(R.string.sign_in_elsewhere, c.verificationUri),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                Text(stringResource(R.string.sign_in_waiting, site), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 10.dp))
                            }
                            Text(stringResource(R.string.sign_in_phishing), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        signInJob != null -> CircularProgressIndicator(Modifier.size(24.dp).align(Alignment.CenterHorizontally))
                        else -> {
                            if (hadToken && vm.signedIn(host)) {
                                Text(stringResource(R.string.signed_in_explained, vm.tokenUser(host) ?: host), style = MaterialTheme.typography.bodyMedium)
                            } else {
                                Text(
                                    stringResource(if (forge == Forge.GITLAB) R.string.sign_in_help_gitlab else R.string.sign_in_help),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Button(onClick = { startSignIn() }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                                    Text(stringResource(R.string.sign_in_with, site))
                                }
                            }
                            error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                            if (!pasting) TextButton(onClick = { pasting = true }) { Text(stringResource(R.string.paste_token_instead)) }
                        }
                    }
                    if (!pasting || code != null || signInJob != null) return@Column
                }
                Text(
                    when (forge) {
                        Forge.GITHUB -> stringResource(R.string.token_help_github)
                        Forge.GITLAB -> stringResource(R.string.token_help_gitlab)
                        else -> stringResource(R.string.token_help_gitea)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                FilledTonalButton(onClick = { openUrl(context, tokenPage(host, forge)) }) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(18.dp))
                    Text(stringResource(R.string.create_token), modifier = Modifier.padding(start = 8.dp))
                }
                // For making the token on a computer, where one may be signed in already
                SelectionContainer {
                    Text(
                        stringResource(R.string.token_page_elsewhere, tokenPage(host, forge)),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedTextField(
                    value = token, onValueChange = { token = it; error = null },
                    label = { Text(stringResource(R.string.token)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    isError = error != null && !signIn,
                    supportingText = ((if (!signIn) error else null) ?: if (forge == Forge.GITHUB && token.trim().startsWith("github_pat_")) stringResource(R.string.token_fine_grained_warning) else null)
                        ?.let { { Text(it) } },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(stringResource(R.string.token_storage), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (browserSignIn) {
                    if (browserJob != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text(stringResource(R.string.browser_sign_in_waiting), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 10.dp))
                        }
                    } else {
                        Text(
                            stringResource(R.string.browser_sign_in_help, host), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp),
                        )
                        OutlinedButton(onClick = { startBrowserSignIn() }) { Text(stringResource(R.string.browser_sign_in)) }
                    }
                }
            }
            if (onBrowserInstead != null && code == null && signInJob == null && !saving) {
                TextButton(onClick = onBrowserInstead) { Text(stringResource(R.string.star_in_browser_instead)) }
            }
          }
        },
        confirmButton = {
            when {
                saving -> CircularProgressIndicator(Modifier.size(24.dp))
                signInJob != null -> TextButton(onClick = { signInJob?.cancel() }) { Text(stringResource(R.string.cancel)) }
                browserJob != null -> TextButton(onClick = { browserJob?.cancel() }) { Text(stringResource(R.string.cancel)) }
                forge != Forge.OTHER && pasting -> TextButton(onClick = {
                    saving = true
                    scope.launch {
                        error = vm.saveToken(host, forge, token)
                        saving = false
                        if (error == null) onConnected()
                    }
                }) { Text(stringResource(R.string.save)) }
            }
        },
        dismissButton = {
            if (signInJob == null && browserJob == null) {
                if (hadToken && !saving) TextButton(onClick = {
                    scope.launch { vm.saveToken(host, forge, ""); onDismiss() }
                }) { Text(stringResource(if (vm.signedIn(host)) R.string.sign_out else R.string.remove)) }
                else TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}

@Composable
private fun AddServerDialog(vm: StarViewModel, onDismiss: () -> Unit, onAdded: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.add_server)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.add_server_help), style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = text, onValueChange = { text = it }, singleLine = true, placeholder = { Text("git.example.org") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
            }
        },
        confirmButton = {
            if (checking) CircularProgressIndicator(Modifier.size(24.dp))
            else TextButton(onClick = {
                val host = RepoLink.parse(text)?.host ?: return@TextButton
                checking = true
                scope.launch {
                    if (forgeOf(host, vm.state.value.hostForges) == Forge.OTHER) vm.setHostForge(host, vm.detectForge(host))
                    checking = false
                    onAdded(host)
                }
            }) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
