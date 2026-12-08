// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar.ui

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
    Forge.GITHUB -> "https://github.com/settings/personal-access-tokens/new"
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
        TokenDialog(vm, host, forgeOf(host, state.hostForges)) { editing = null }
    }
    if (adding) AddServerDialog(vm, onDismiss = { adding = false }) { host -> adding = false; editing = host }
}

@Composable
private fun TokenDialog(vm: StarViewModel, host: String, initialForge: Forge, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var token by remember { mutableStateOf(vm.token(host).orEmpty()) }
    var forge by remember { mutableStateOf(initialForge) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val hadToken = remember { vm.token(host) != null }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(host) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (forge == Forge.OTHER) {
                    // A server the app doesn't know: let the user say what it runs
                    Text(stringResource(R.string.which_forge), style = MaterialTheme.typography.bodyMedium)
                    for (f in listOf(Forge.GITEA, Forge.GITLAB)) OutlinedButton(onClick = { forge = f; vm.setHostForge(host, f) }) { Text(forgeName(f)) }
                    return@Column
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
                OutlinedTextField(
                    value = token, onValueChange = { token = it; error = null },
                    label = { Text(stringResource(R.string.token)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    isError = error != null,
                    supportingText = error?.let { { Text(it) } },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(stringResource(R.string.token_storage), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            if (saving) CircularProgressIndicator(Modifier.size(24.dp))
            else if (forge != Forge.OTHER) TextButton(onClick = {
                saving = true
                scope.launch {
                    error = vm.saveToken(host, forge, token)
                    saving = false
                    if (error == null) onDismiss()
                }
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            if (hadToken && !saving) TextButton(onClick = {
                scope.launch { vm.saveToken(host, forge, ""); onDismiss() }
            }) { Text(stringResource(R.string.remove)) }
            else TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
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
