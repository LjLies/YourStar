// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.ljlies.yourstar.R
import io.github.ljlies.yourstar.UiState
import io.github.ljlies.yourstar.data.AppRecord
import io.github.ljlies.yourstar.data.Forge
import io.github.ljlies.yourstar.data.Status
import kotlinx.coroutines.launch

/** What the screens can do to an app. */
class AppActions(
    val star: (AppRecord) -> Unit = {},
    val skip: (AppRecord) -> Unit = {},
    /** Opens the repository in the browser. */
    val open: (AppRecord) -> Unit = {},
    /** For forges without a starring API: opens the repository to star it there, and notes it as starred. */
    val starByHand: (AppRecord) -> Unit = {},
    val loadInfo: (AppRecord) -> Unit = {},
    val requeue: (AppRecord) -> Unit = {},
    val unstar: (AppRecord) -> Unit = {},
    val setRepo: (AppRecord, String) -> Unit = { _, _ -> },
    val searchRepo: (AppRecord) -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueScreen(
    state: UiState,
    actions: AppActions,
    onRefresh: () -> Unit,
    onAll: () -> Unit,
    onSettings: () -> Unit,
    onAccounts: () -> Unit,
) {
    val queue = state.queue
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.app_name))
                        if (queue.isNotEmpty()) Text(
                            pluralStringResource(R.plurals.queue_count, queue.size, queue.size),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onRefresh, enabled = !state.scanning) {
                        Icon(Icons.Rounded.Refresh, stringResource(R.string.refresh))
                    }
                    IconButton(onClick = onAll) { Icon(Icons.AutoMirrored.Rounded.List, stringResource(R.string.all_apps)) }
                    IconButton(onClick = onSettings) { Icon(Icons.Rounded.Settings, stringResource(R.string.settings)) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (state.scanning) ScanProgress(state.progress)
            val needsToken = queue.mapNotNull { state.link(it) }.filter { it.forge != Forge.OTHER && it.host !in state.tokenHosts }
                .groupingBy { it.host }.eachCount().maxByOrNull { it.value }?.key
            when {
                queue.isEmpty() && state.scanning -> Unit
                queue.isEmpty() && state.lastScan == 0L -> Welcome(onRefresh)
                queue.isEmpty() -> AllDone(state, onAll)
                else -> LazyColumn(
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (needsToken != null) item("token-hint") { TokenHint(needsToken, onAccounts) }
                    items(queue, key = { it.pkg }) { app ->
                        LaunchedEffect(app.pkg) { actions.loadInfo(app) }
                        SwipeableCard(app, state, actions, Modifier.animateItem())
                    }
                }
            }
        }
    }
}

@Composable
private fun ScanProgress(text: String?) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        LinearProgressIndicator(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)))
        if (text != null) Text(
            text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

/** Swipe right to star, left to skip; or the buttons. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeableCard(app: AppRecord, state: UiState, actions: AppActions, modifier: Modifier = Modifier) {
    val swipe = rememberSwipeToDismissBoxState()
    val scope = rememberCoroutineScope()
    val sky = LocalSky.current
    SwipeToDismissBox(
        state = swipe,
        modifier = modifier,
        backgroundContent = {
            val toStar = swipe.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            val toSkip = swipe.dismissDirection == SwipeToDismissBoxValue.EndToStart
            Box(
                Modifier.fillMaxSize().clip(MaterialTheme.shapes.large).background(
                    when {
                        toStar -> MaterialTheme.colorScheme.tertiaryContainer
                        toSkip -> MaterialTheme.colorScheme.surfaceContainerHighest
                        else -> Color.Transparent
                    },
                ).padding(horizontal = 28.dp),
                contentAlignment = if (toStar) Alignment.CenterStart else Alignment.CenterEnd,
            ) {
                if (toStar) Icon(Icons.Rounded.Star, null, tint = sky.star, modifier = Modifier.size(32.dp))
                if (toSkip) StarOffIcon(null, tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 30.dp)
            }
        },
        onDismiss = { value ->
            when (value) {
                SwipeToDismissBoxValue.StartToEnd -> starOrOpen(app, state, actions)
                SwipeToDismissBoxValue.EndToStart -> actions.skip(app)
                else -> Unit
            }
            // The card leaves the list once the app has moved; if it couldn't, it comes back
            scope.launch { swipe.reset() }
        },
    ) {
        AppCard(app, state, actions)
    }
}

private fun starOrOpen(app: AppRecord, state: UiState, actions: AppActions) = if (state.canStar(app)) actions.star(app) else actions.starByHand(app)

@Composable
fun AppCard(app: AppRecord, state: UiState, actions: AppActions) {
    val link = state.link(app)
    val sky = LocalSky.current
    val busy = app.pkg in state.busy
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(start = 16.dp, top = 14.dp, bottom = 14.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(app.pkg, app.label)
            Column(Modifier.weight(1f).padding(start = 14.dp, end = 4.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(app.label, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (link != null) Text(
                    link.display, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { actions.open(app) },
                )
                app.description?.let {
                    Text(
                        it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3, overflow = TextOverflow.Ellipsis,
                    )
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 2.dp)) {
                    app.stars?.let { Tag(formatCount(it), icon = { Icon(Icons.Rounded.Star, null, tint = sky.star, modifier = Modifier.size(13.dp)) }) }
                    originLabel(app.origin)?.let { Tag(it) }
                    if (app.starredByMe == true) Tag(stringResource(R.string.tag_already_starred), highlight = true)
                    if (app.archived) Tag(stringResource(R.string.tag_archived), icon = { Icon(Icons.Rounded.Archive, null, modifier = Modifier.size(13.dp)) })
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val canStar = state.canStar(app)
                Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
                    if (busy) {
                        CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
                    } else {
                        FilledIconButton(
                            onClick = { starOrOpen(app, state, actions) },
                            modifier = Modifier.size(52.dp),
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = if (canStar) sky.star else MaterialTheme.colorScheme.onTertiaryContainer,
                            ),
                        ) {
                            if (canStar) Icon(Icons.Rounded.Star, stringResource(R.string.star), Modifier.size(30.dp))
                            else Icon(Icons.AutoMirrored.Filled.OpenInNew, stringResource(R.string.star_in_browser), Modifier.size(24.dp))
                        }
                    }
                }
                IconButton(onClick = { actions.skip(app) }, enabled = !busy) {
                    StarOffIcon(stringResource(R.string.skip), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
fun Tag(text: String, highlight: Boolean = false, icon: (@Composable () -> Unit)? = null) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(
            if (highlight) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
        ).padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { icon(); Spacer(Modifier.width(3.dp)) }
        Text(
            text, style = MaterialTheme.typography.labelSmall,
            color = if (highlight) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun TokenHint(host: String, onAccounts: () -> Unit) {
    SoftCard(container = MaterialTheme.colorScheme.primaryContainer) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Key, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            Text(
                stringResource(R.string.token_hint, host), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.weight(1f).padding(start = 12.dp),
            )
        }
        FilledTonalButton(onClick = onAccounts, modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.add_token)) }
    }
}

@Composable
private fun Welcome(onRefresh: () -> Unit) {
    CenterMessage(stringResource(R.string.welcome_title), stringResource(R.string.welcome_body)) {
        FilledTonalButton(onClick = onRefresh) { Text(stringResource(R.string.welcome_button)) }
    }
}

@Composable
private fun AllDone(state: UiState, onAll: () -> Unit) {
    val starred = state.apps.count { it.status == Status.STARRED }
    val skipped = state.apps.count { it.status == Status.SKIPPED }
    CenterMessage(
        stringResource(R.string.done_title),
        pluralStringResource(R.plurals.done_starred, starred, starred) + " " + pluralStringResource(R.plurals.done_skipped, skipped, skipped),
    ) {
        FilledTonalButton(onClick = onAll) { Text(stringResource(R.string.all_apps)) }
    }
}

@Composable
private fun CenterMessage(title: String, body: String, action: @Composable () -> Unit) {
    val sky = LocalSky.current
    Column(
        Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Rounded.Star, null, tint = sky.star, modifier = Modifier.size(72.dp))
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(20.dp))
        action()
    }
}
