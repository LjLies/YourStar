// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.HourglassEmpty
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.ljlies.yourstar.R
import io.github.ljlies.yourstar.UiState
import io.github.ljlies.yourstar.data.AppRecord
import io.github.ljlies.yourstar.data.Installed
import io.github.ljlies.yourstar.data.Status

enum class AppFilter { QUEUE, STARRED, SKIPPED, NO_REPO }

fun UiState.filtered(filter: AppFilter): List<AppRecord> = when (filter) {
    AppFilter.QUEUE -> apps.filter { it.status == Status.QUEUE && it.repoUrl != null }
    AppFilter.STARRED -> apps.filter { it.status == Status.STARRED && it.repoUrl != null }
    AppFilter.SKIPPED -> apps.filter { it.status == Status.SKIPPED && it.repoUrl != null }
    // Apps from free software installers first: they're the ones likely to have a repository
    AppFilter.NO_REPO -> apps.filter { it.repoUrl == null && it.installed }
        .sortedWith(compareBy({ it.installer !in Installed.FOSS_INSTALLERS }, { it.label.lowercase() }))
}.let { list -> if (filter == AppFilter.NO_REPO) list else list.sortedBy { it.label.lowercase() } }

@Composable
fun AllAppsScreen(state: UiState, actions: AppActions, onBack: () -> Unit, initialFilter: AppFilter = AppFilter.STARRED) {
    var filter by rememberSaveable { mutableStateOf(initialFilter) }
    var query by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    Scaffold(containerColor = Color.Transparent, topBar = { BackTopBar(stringResource(R.string.all_apps), onBack) }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (f in AppFilter.entries) {
                    val n = state.filtered(f).size
                    FilterChip(
                        selected = f == filter, onClick = { filter = f },
                        label = { Text(stringResource(f.label) + " · " + n) },
                    )
                }
            }
            OutlinedTextField(
                value = query, onValueChange = { query = it },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                placeholder = { Text(stringResource(R.string.search)) },
                singleLine = true,
                shape = RoundedCornerShape(50),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            )
            val q = query.trim().lowercase()
            val list = state.filtered(filter).filter {
                q.isEmpty() || it.label.lowercase().contains(q) || it.pkg.contains(q) || it.repoUrl?.lowercase()?.contains(q) == true
            }
            if (list.isEmpty()) {
                Text(
                    stringResource(R.string.list_empty), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp),
                )
            }
            if (filter == AppFilter.NO_REPO && list.isNotEmpty()) {
                Text(
                    stringResource(R.string.no_repo_explained), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }
            LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 96.dp)) {
                items(list, key = { it.pkg }) { app -> AppRow(app, state) { selected = app.pkg } }
            }
        }
    }
    selected?.let { pkg ->
        state.apps.firstOrNull { it.pkg == pkg }?.let { AppDetailsSheet(it, state, actions) { selected = null } }
    }
}

private val AppFilter.label: Int
    get() = when (this) {
        AppFilter.QUEUE -> R.string.filter_queue
        AppFilter.STARRED -> R.string.filter_starred
        AppFilter.SKIPPED -> R.string.filter_skipped
        AppFilter.NO_REPO -> R.string.filter_no_repo
    }

@Composable
private fun AppRow(app: AppRecord, state: UiState, onClick: () -> Unit) {
    val sky = LocalSky.current
    ListItem(
        leadingContent = { AppIcon(app.pkg, app.label, 40.dp) },
        headlineContent = { Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            val link = state.link(app)
            val installer = Installed.FOSS_INSTALLERS[app.installer]
            Text(
                when {
                    link != null -> link.display + if (!app.installed) " · " + stringResource(R.string.not_installed) else ""
                    installer != null -> stringResource(R.string.installed_by, installer)
                    else -> app.pkg
                },
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        },
        trailingContent = {
            when {
                app.repoUrl == null -> Unit
                app.status == Status.STARRED -> Icon(Icons.Rounded.Star, stringResource(R.string.filter_starred), tint = sky.star)
                app.status == Status.SKIPPED -> StarOffIcon(stringResource(R.string.filter_skipped), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> Icon(Icons.Rounded.HourglassEmpty, stringResource(R.string.filter_queue), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick),
    )
}

/** Everything about one app, and every way to change it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppDetailsSheet(app: AppRecord, state: UiState, actions: AppActions, onDismiss: () -> Unit) {
    var editing by remember { mutableStateOf(false) }
    val link = state.link(app)
    val sky = LocalSky.current
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(app.pkg, app.label, 56.dp)
                Column(Modifier.padding(start = 16.dp)) {
                    Text(app.label, style = MaterialTheme.typography.titleLarge)
                    Text(app.pkg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer), shape = MaterialTheme.shapes.medium) {
                Column(Modifier.padding(16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (link == null) {
                        Text(stringResource(R.string.no_repo), style = MaterialTheme.typography.bodyMedium)
                    } else {
                        Text(link.display, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                        app.description?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            app.stars?.let { Tag(formatCount(it), icon = { Icon(Icons.Rounded.Star, null, tint = sky.star, modifier = Modifier.size(13.dp)) }) }
                            originLabel(app.origin)?.let { Tag(stringResource(R.string.found_in, it)) }
                            Tag(stringResource(statusLabel(app)), highlight = app.status == Status.STARRED)
                            if (app.starredByMe == true && app.status != Status.STARRED) Tag(stringResource(R.string.tag_already_starred), highlight = true)
                            if (app.archived) Tag(stringResource(R.string.tag_archived))
                        }
                        if (link.forge == io.github.ljlies.yourstar.data.Forge.OTHER) Text(
                            stringResource(R.string.no_api_explained, link.host), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (link != null) {
                    val canStar = state.canStar(app)
                    if (app.status != Status.STARRED || (canStar && app.starredByMe == false)) AssistChip(
                        onClick = { if (canStar) actions.star(app) else actions.starByHand(app) },
                        label = { Text(stringResource(if (canStar) R.string.star else R.string.star_in_browser)) },
                        leadingIcon = { Icon(Icons.Rounded.Star, null, tint = sky.star) },
                    )
                    if (canStar && state.hasToken(app) && (app.starredByMe == true || (app.status == Status.STARRED && !app.byHand))) AssistChip(
                        onClick = { actions.unstar(app) },
                        label = { Text(stringResource(R.string.unstar)) },
                        leadingIcon = { StarOffIcon(null, size = 18.dp) },
                    )
                    if (app.status != Status.SKIPPED) AssistChip(
                        onClick = { actions.skip(app) },
                        label = { Text(stringResource(R.string.skip)) },
                        leadingIcon = { StarOffIcon(null, size = 18.dp) },
                    )
                    if (app.status != Status.QUEUE) AssistChip(
                        onClick = { actions.requeue(app) },
                        label = { Text(stringResource(R.string.requeue)) },
                        leadingIcon = { Icon(Icons.Rounded.Replay, null) },
                    )
                    AssistChip(
                        onClick = { actions.open(app) },
                        label = { Text(stringResource(R.string.open_repo)) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, null) },
                    )
                } else {
                    AssistChip(
                        onClick = { actions.searchRepo(app) },
                        label = { Text(stringResource(R.string.search_github)) },
                        leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    )
                }
                AssistChip(
                    onClick = { editing = true },
                    label = { Text(stringResource(if (link == null) R.string.add_repo_address else R.string.edit_repo_address)) },
                    leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                )
            }
        }
    }
    if (editing) RepoAddressDialog(app.repoUrl.orEmpty(), onDismiss = { editing = false }) {
        actions.setRepo(app, it)
        editing = false
    }
}

private fun statusLabel(app: AppRecord): Int = when (app.status) {
    Status.QUEUE -> R.string.status_queue
    Status.STARRED -> if (app.byHand) R.string.status_starred_by_hand else R.string.status_starred
    Status.SKIPPED -> R.string.status_skipped
}

@Composable
private fun RepoAddressDialog(current: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.repo_address)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.repo_address_help), style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = text, onValueChange = { text = it }, singleLine = true,
                    placeholder = { Text("https://github.com/owner/repo") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(text) }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
