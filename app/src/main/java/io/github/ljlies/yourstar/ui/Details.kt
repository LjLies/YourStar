// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.outlined.VolunteerActivism
import androidx.compose.material.icons.rounded.VolunteerActivism
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import io.github.ljlies.yourstar.R
import io.github.ljlies.yourstar.UiState
import io.github.ljlies.yourstar.data.AppRecord
import io.github.ljlies.yourstar.data.Status

/** Everything about one app, and every way to change it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppDetailsSheet(app: AppRecord, state: UiState, actions: AppActions, onDismiss: () -> Unit) {
    var editing by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val link = state.link(app)
    val sky = LocalSky.current
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(app.pkg, app.label, 56.dp)
                Column(Modifier.padding(start = 16.dp)) {
                    Text(app.label, style = MaterialTheme.typography.titleLarge.copy(textDirection = TextDirection.Content))
                    Text(app.pkg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer), shape = MaterialTheme.shapes.medium) {
                Column(Modifier.padding(16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (link == null) {
                        Text(stringResource(R.string.no_repo), style = MaterialTheme.typography.bodyMedium)
                    } else {
                        Text(link.display, style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content), color = MaterialTheme.colorScheme.primary)
                        app.description?.let { Text(it, style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Content)) }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            app.stars?.let { Tag(formatCount(it), icon = { Icon(Icons.Rounded.Star, null, tint = sky.star, modifier = Modifier.size(13.dp)) }) }
                            originLabel(app.origin)?.let { Tag(if (app.origin?.kind == io.github.ljlies.yourstar.data.Origin.Kind.BUILT_IN) it else stringResource(R.string.found_in, it)) }
                            Tag(stringResource(statusLabel(app)), highlight = state.isStarred(app))
                            if (app.archived) Tag(stringResource(R.string.tag_archived))
                        }
                        if (state.noApi(app)) Text(
                            stringResource(R.string.no_api_explained, link.host), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                // To remember what an app is: open it
                val launch = remember(app.pkg) { context.packageManager.getLaunchIntentForPackage(app.pkg) }
                if (launch != null) AssistChip(
                    onClick = { runCatching { context.startActivity(launch) } },
                    label = { Text(stringResource(R.string.open_app)) },
                    leadingIcon = { Icon(Icons.Rounded.PlayArrow, null) },
                )
                if (link != null) {
                    val starred = state.isStarred(app)
                    AssistChip(
                        onClick = { actions.toggleStar(app) },
                        label = { Text(stringResource(if (starred) R.string.unstar else R.string.star)) },
                        leadingIcon = { Icon(if (starred) Icons.Rounded.Star else Icons.Rounded.StarOutline, null, tint = sky.star) },
                    )
                    if (app.status == Status.QUEUE) AssistChip(
                        onClick = { actions.skip(app); onDismiss() },
                        label = { Text(stringResource(R.string.skip)) },
                        leadingIcon = { Icon(Icons.Rounded.VisibilityOff, null) },
                    )
                    if (app.status == Status.SKIPPED) AssistChip(
                        onClick = { actions.requeue(app); onDismiss() },
                        label = { Text(stringResource(R.string.requeue)) },
                        leadingIcon = { Icon(Icons.Rounded.Replay, null) },
                    )
                    if (app.donations.isNotEmpty()) AssistChip(
                        onClick = { actions.donate(app) },
                        label = { Text(stringResource(R.string.donate)) },
                        leadingIcon = { Icon(if (app.donatedAt != 0L) Icons.Rounded.VolunteerActivism else Icons.Outlined.VolunteerActivism, null) },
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

private fun statusLabel(app: AppRecord): Int = when {
    app.status == Status.STARRED && app.byHand -> R.string.status_starred_by_hand
    app.status == Status.STARRED || app.starredByMe == true -> R.string.status_starred
    app.status == Status.SKIPPED -> R.string.status_skipped
    else -> R.string.status_queue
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
