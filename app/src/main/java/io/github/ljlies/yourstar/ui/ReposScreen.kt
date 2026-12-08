// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.ljlies.yourstar.R
import io.github.ljlies.yourstar.StarViewModel

@Composable
fun ReposScreen(vm: StarViewModel, onBack: () -> Unit) {
    val repos by vm.repos.collectAsState()
    var adding by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<String?>(null) }
    var resetting by remember { mutableStateOf(false) }
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            BackTopBar(stringResource(R.string.fdroid_repos), onBack) {
                IconButton(onClick = { resetting = true }) { Icon(Icons.Rounded.RestartAlt, stringResource(R.string.repos_reset)) }
            }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { adding = true },
                icon = { Icon(Icons.Rounded.Add, null) },
                text = { Text(stringResource(R.string.repos_add)) },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 96.dp)) {
            item {
                Text(
                    stringResource(R.string.repos_intro), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp),
                )
            }
            items(repos, key = { it.address }) { r ->
                ListItem(
                    headlineContent = { Text(r.name) },
                    supportingContent = {
                        Column {
                            Text(r.address.removePrefix("https://"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            when {
                                r.error != null -> Text(stringResource(R.string.repos_error, r.error), color = MaterialTheme.colorScheme.error, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                r.apps != null -> Text(pluralStringResource(R.plurals.apps_count, r.apps, r.apps))
                            }
                        }
                    },
                    trailingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { removing = r.address }) { Icon(Icons.Rounded.Delete, stringResource(R.string.remove)) }
                            Switch(checked = r.enabled, onCheckedChange = { vm.setRepoEnabled(r.address, it) })
                        }
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
            }
        }
    }
    if (adding) AddRepoDialog(onDismiss = { adding = false }) { address, name -> vm.addRepo(address, name); adding = false }
    removing?.let { address ->
        ConfirmDialog(stringResource(R.string.repos_remove_confirm, repos.firstOrNull { it.address == address }?.name ?: address), {
            vm.removeRepo(address); removing = null
        }) { removing = null }
    }
    if (resetting) ConfirmDialog(stringResource(R.string.repos_reset_confirm), { vm.resetRepos(); resetting = false }) { resetting = false }
}

@Composable
private fun AddRepoDialog(onDismiss: () -> Unit, onAdd: (String, String) -> Unit) {
    var address by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.repos_add)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = address, onValueChange = { address = it }, singleLine = true,
                    label = { Text(stringResource(R.string.repos_address)) },
                    placeholder = { Text("https://example.org/fdroid/repo") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                OutlinedTextField(
                    value = name, onValueChange = { name = it }, singleLine = true,
                    label = { Text(stringResource(R.string.repos_name)) },
                )
            }
        },
        confirmButton = { TextButton(onClick = { if (address.isNotBlank()) onAdd(address, name) }) { Text(stringResource(R.string.ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
