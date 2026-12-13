// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.outlined.VolunteerActivism
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.VolunteerActivism
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.ljlies.yourstar.R
import io.github.ljlies.yourstar.SortOrder
import io.github.ljlies.yourstar.UiState
import io.github.ljlies.yourstar.data.AppRecord
import io.github.ljlies.yourstar.data.Forge
import io.github.ljlies.yourstar.data.Installed
import io.github.ljlies.yourstar.data.Status
import kotlinx.coroutines.launch

/** What the screens can do to an app. */
class AppActions(
    /** Stars, or unstars when the star is solid. */
    val toggleStar: (AppRecord) -> Unit = {},
    /** Opens the repository in the browser. */
    val open: (AppRecord) -> Unit = {},
    val skip: (AppRecord) -> Unit = {},
    val requeue: (AppRecord) -> Unit = {},
    val loadInfo: (AppRecord) -> Unit = {},
    val setRepo: (AppRecord, String) -> Unit = { _, _ -> },
    val searchRepo: (AppRecord) -> Unit = {},
    /** Shows the ways to support the app. */
    val donate: (AppRecord) -> Unit = {},
)

enum class AppFilter { QUEUE, STARRED, SKIPPED, DONATE, NO_REPO }

/** The apps that belong under [filter] now. */
fun UiState.filtered(filter: AppFilter): List<AppRecord> = when (filter) {
    AppFilter.QUEUE -> queue
    AppFilter.STARRED -> apps.filter { it.status == Status.STARRED && it.repoUrl != null }
    AppFilter.SKIPPED -> apps.filter { it.status == Status.SKIPPED && it.repoUrl != null }
    // Starred or not: with a way to donate known, and none opened yet
    AppFilter.DONATE -> apps.filter { it.installed && it.donatedAt == 0L && it.donations.isNotEmpty() }
    AppFilter.NO_REPO -> apps.filter { it.repoUrl == null && it.installed }
}

private val AppFilter.label: Int
    get() = when (this) {
        AppFilter.QUEUE -> R.string.filter_queue
        AppFilter.STARRED -> R.string.filter_starred
        AppFilter.SKIPPED -> R.string.filter_skipped
        AppFilter.DONATE -> R.string.donate
        AppFilter.NO_REPO -> R.string.filter_no_repo
    }

/**
 * The apps under one filter. An app that stops belonging there (starred in the queue, unstarred
 * in Starred…) stays, faded, until the filter changes or the screen is left: nothing jumps away
 * under a finger. Swiping takes an app out at once: from the queue to Skipped, from Skipped back
 * to the queue, or a faded one just out of sight.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    state: UiState,
    actions: AppActions,
    filter: AppFilter,
    listState: LazyListState,
    onFilter: (AppFilter) -> Unit,
    onRefresh: () -> Unit,
    onSettings: () -> Unit,
    onAccounts: () -> Unit,
    onDismissTokenCard: (String) -> Unit,
    onSort: (SortOrder) -> Unit,
    /** An app whose details to open (from a notification). */
    openDetails: String? = null,
    onDetailsOpened: () -> Unit = {},
) {
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(openDetails) {
        if (openDetails != null) { selected = openDetails; onDetailsOpened() }
    }

    val belonging = state.filtered(filter)
    val belongs = belonging.mapTo(HashSet()) { it.pkg }
    // Everything shown under this filter since it was picked, and what was swiped away
    val seen = remember(filter) { HashSet<String>() }
    val swiped = remember(filter) { mutableStateListOf<String>() }
    SideEffect { seen += belongs }
    val q = query.trim().lowercase()
    // Each app's star count as first sorted by: starring one adds a star, and it shouldn't move for that
    val sortedStars = remember(filter, state.sort) { HashMap<String, Int>() }
    fun stars(app: AppRecord): Int? = sortedStars[app.pkg] ?: app.stars?.also { sortedStars[app.pkg] = it }
    val list = state.apps
        .filter { it.pkg in belongs || (it.pkg in seen && it.pkg !in swiped) }
        .filter { q.isEmpty() || it.label.lowercase().contains(q) || it.pkg.contains(q) || it.repoUrl?.lowercase()?.contains(q) == true }
        .let { l ->
            // Without a repository: the apps from free software installers first, the likeliest to have one
            if (filter == AppFilter.NO_REPO) l.sortedWith(compareBy({ it.installer !in Installed.FOSS_INSTALLERS }, { it.label.lowercase() }))
            else when (state.sort) {
                // Unknown counts last either way
                SortOrder.FEWEST_STARS -> l.sortedWith(compareBy({ stars(it) == null }, { stars(it) }, { it.label.lowercase() }))
                SortOrder.MOST_STARS -> l.sortedWith(compareBy({ stars(it) == null }, { -(stars(it) ?: 0) }, { it.label.lowercase() }))
                // By when they were installed; unknown dates (apps no longer installed) last either way
                SortOrder.NEWEST -> l.sortedWith(compareBy({ it.installedAt == 0L }, { -it.installedAt }, { it.label.lowercase() }))
                SortOrder.OLDEST -> l.sortedWith(compareBy({ it.installedAt == 0L }, { it.installedAt }, { it.label.lowercase() }))
                SortOrder.NAME -> l.sortedBy { it.label.lowercase() }
            }
        }
    val scope = rememberCoroutineScope()
    val tokenHost = if (filter == AppFilter.QUEUE) state.tokenSuggestion(state.dismissedCards) else null

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(filter.label))
                        Text(
                            if (filter == AppFilter.QUEUE && belonging.isNotEmpty()) pluralStringResource(R.plurals.queue_count, belonging.size, belonging.size)
                            else pluralStringResource(R.plurals.apps_count, belonging.size, belonging.size),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { searching = !searching; if (!searching) query = "" }) {
                        Icon(if (searching) Icons.Rounded.SearchOff else Icons.Rounded.Search, stringResource(R.string.search))
                    }
                    if (filter != AppFilter.NO_REPO) SortMenu(state.sort) {
                        onSort(it)
                        scope.launch { listState.scrollToItem(0) }
                    }
                    IconButton(onClick = onRefresh, enabled = !state.scanning) { Icon(Icons.Rounded.Refresh, stringResource(R.string.refresh)) }
                    IconButton(onClick = onSettings) { Icon(Icons.Rounded.Settings, stringResource(R.string.settings)) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (f in AppFilter.entries) {
                    FilterChip(selected = f == filter, onClick = { onFilter(f) }, label = {
                            // A middle dot reads as the Arabic zero (٠): in right-to-left languages, brackets
                            val n = "%d".format(state.filtered(f).size)
                            Text(stringResource(f.label) + if (LocalLayoutDirection.current == LayoutDirection.Rtl) " ($n)" else " · $n")
                        })
                }
            }
            if (searching) OutlinedTextField(
                value = query, onValueChange = { query = it },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                placeholder = { Text(stringResource(R.string.search)) },
                singleLine = true, shape = RoundedCornerShape(50),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            )
            if (state.scanning) ScanProgress(state.progress)
            when {
                list.isEmpty() && state.scanning -> Unit
                list.isEmpty() && filter == AppFilter.QUEUE && state.lastScan == 0L -> Welcome(onRefresh)
                list.isEmpty() && filter == AppFilter.QUEUE && q.isEmpty() -> AllDone(state) { onFilter(AppFilter.STARRED) }
                // The Donate filter keeps its explanation, and how the search for more goes
                list.isEmpty() && filter != AppFilter.DONATE -> Text(
                    stringResource(R.string.list_empty), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp),
                )
                else -> LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (tokenHost != null) item("token-card") {
                        TokenCard(tokenHost, onAccounts, { onDismissTokenCard(tokenHost) }, Modifier.animateItem())
                    }
                    if (filter == AppFilter.DONATE) item("donate-help") {
                        Column(Modifier.padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(stringResource(R.string.donate_explained), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            state.donationSearch?.let {
                                Text(
                                    if (it.waitingForWifi) stringResource(R.string.donate_search_wifi)
                                    else stringResource(R.string.donate_searching, "%d".format(it.done), "%d".format(it.total)),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                    if (filter == AppFilter.NO_REPO) item("no-repo-help") {
                        Text(
                            stringResource(R.string.no_repo_explained), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp),
                        )
                    }
                    if (filter == AppFilter.QUEUE && q.isEmpty()) item("swipe-help") {
                        Text(
                            stringResource(R.string.swipe_hint), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp),
                        )
                    }
                    items(list, key = { it.pkg }) { app ->
                        LaunchedEffect(app.pkg) { actions.loadInfo(app) }
                        val faded = app.pkg !in belongs
                        // A faded app is only hidden; otherwise the swipe moves it (and the snackbar can undo that)
                        val onSwipe: (() -> Unit)? = when {
                            faded -> ({ swiped += app.pkg })
                            filter == AppFilter.QUEUE -> ({ swiped += app.pkg; actions.skip(app) })
                            filter == AppFilter.SKIPPED -> ({ swiped += app.pkg; actions.requeue(app) })
                            else -> null
                        }
                        SwipeAway(onSwipe, requeue = filter == AppFilter.SKIPPED && !faded, modifier = Modifier.animateItem()) {
                            AppCard(app, state, actions, faded) { selected = app.pkg }
                        }
                    }
                }
            }
        }
    }
    selected?.let { pkg ->
        state.apps.firstOrNull { it.pkg == pkg }?.let { AppDetailsSheet(it, state, actions) { selected = null } }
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

/** Swiping either way calls [onSwipe]; with null, the content doesn't swipe. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeAway(onSwipe: (() -> Unit)?, requeue: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    if (onSwipe == null) {
        Box(modifier) { content() }
        return
    }
    val swipe = rememberSwipeToDismissBoxState()
    val scope = rememberCoroutineScope()
    SwipeToDismissBox(
        state = swipe,
        modifier = modifier,
        backgroundContent = {
            val active = swipe.dismissDirection != SwipeToDismissBoxValue.Settled
            Box(
                Modifier.fillMaxSize().clip(MaterialTheme.shapes.large)
                    .background(if (active) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent)
                    .padding(horizontal = 28.dp),
                contentAlignment = if (swipe.dismissDirection == SwipeToDismissBoxValue.StartToEnd) Alignment.CenterStart else Alignment.CenterEnd,
            ) {
                if (active) {
                    if (requeue) Icon(Icons.Rounded.Replay, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(28.dp))
                    else Icon(Icons.Rounded.VisibilityOff, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(28.dp))
                }
            }
        },
        onDismiss = {
            onSwipe()
            // The card has left the list by now; should it come back (undo), it's in place
            scope.launch { swipe.reset() }
        },
    ) { content() }
}

@Composable
fun AppCard(app: AppRecord, state: UiState, actions: AppActions, faded: Boolean = false, onClick: () -> Unit = {}) {
    val link = state.link(app)
    val sky = LocalSky.current
    val alpha by animateFloatAsState(if (faded) 0.45f else 1f, label = "fade")
    Card(
        shape = MaterialTheme.shapes.large,
        // Faded: the card and its text, not the star, which shows what just happened
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.4f + 0.6f * alpha)),
        modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).clickable(onClick = onClick),
    ) {
        Row(Modifier.padding(start = 16.dp, top = 14.dp, bottom = 14.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.alpha(alpha)) { AppIcon(app.pkg, app.label) }
            Column(Modifier.weight(1f).padding(start = 14.dp, end = 4.dp).alpha(alpha), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(app.label, style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Content), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (link != null) {
                    Text(
                        link.display, style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Content), color = MaterialTheme.colorScheme.primary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { actions.open(app) },
                    )
                } else {
                    val installer = Installed.FOSS_INSTALLERS[app.installer]
                    Text(
                        installer?.let { stringResource(R.string.installed_by, it) } ?: app.pkg,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                app.description?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Content), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                if (link != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 2.dp)) {
                    app.stars?.let { Tag(formatCount(it), icon = { Icon(Icons.Rounded.Star, null, tint = sky.star, modifier = Modifier.size(13.dp)) }) }
                    originLabel(app.origin)?.let { Tag(it) }
                    if (!app.installed) Tag(stringResource(R.string.not_installed))
                    if (app.archived) Tag(stringResource(R.string.tag_archived), icon = { Icon(Icons.Rounded.Archive, null, modifier = Modifier.size(13.dp)) })
                }
            }
            // At the top: a Donate button found later goes in below the star, which stays put
            if (link != null) Column(Modifier.align(Alignment.Top), horizontalAlignment = Alignment.CenterHorizontally) {
                StarButton(app, state, actions)
                // Quiet next to the star; when found only after the card was shown (a lookup in
                // the repository), it fades in instead of popping up
                val hasDonations = app.donations.isNotEmpty()
                val visible = remember(app.pkg) { MutableTransitionState(hasDonations) }
                visible.targetState = hasDonations
                AnimatedVisibility(visible, enter = fadeIn(tween(700)) + expandVertically(tween(400), expandFrom = Alignment.Top), exit = fadeOut() + shrinkVertically()) {
                    IconButton(onClick = { actions.donate(app) }, modifier = Modifier.padding(top = 2.dp).size(40.dp)) {
                        // Solid once a way to donate was opened
                        Icon(
                            if (app.donatedAt != 0L) Icons.Rounded.VolunteerActivism else Icons.Outlined.VolunteerActivism,
                            stringResource(if (app.donatedAt != 0L) R.string.donate_opened else R.string.donate),
                            tint = if (app.donatedAt != 0L) sky.star else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
        }
    }
}

/** The sort button and its menu of orders, the current one ticked. */
@Composable
private fun SortMenu(sort: SortOrder, onSort: (SortOrder) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.AutoMirrored.Rounded.Sort, stringResource(R.string.sort)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (o in SortOrder.entries) DropdownMenuItem(
                text = {
                    Text(stringResource(when (o) {
                        SortOrder.FEWEST_STARS -> R.string.sort_fewest_stars
                        SortOrder.MOST_STARS -> R.string.sort_most_stars
                        SortOrder.NEWEST -> R.string.sort_newest
                        SortOrder.OLDEST -> R.string.sort_oldest
                        SortOrder.NAME -> R.string.sort_name
                    }))
                },
                trailingIcon = { if (o == sort) Icon(Icons.Rounded.Check, null) },
                onClick = { open = false; if (o != sort) onSort(o) },
            )
        }
    }
}

/** Outline: not starred, tap to star. Solid: starred, tap to unstar. A small arrow: it happens in the browser. */
@Composable
private fun StarButton(app: AppRecord, state: UiState, actions: AppActions) {
    val sky = LocalSky.current
    val starred = state.isStarred(app)
    val inBrowser = !state.canStar(app)
    val container by animateColorAsState(
        if (starred) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh, label = "star",
    )
    Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
        if (app.pkg in state.busy) {
            CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
        } else {
            FilledIconButton(
                onClick = { actions.toggleStar(app) },
                modifier = Modifier.size(52.dp),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = container, contentColor = sky.star),
            ) {
                Icon(
                    if (starred) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                    stringResource(
                        when {
                            starred -> R.string.unstar
                            inBrowser -> R.string.star_in_browser
                            else -> R.string.star
                        },
                    ),
                    Modifier.size(30.dp),
                )
            }
            if (inBrowser) Icon(
                Icons.AutoMirrored.Filled.OpenInNew, null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.BottomEnd).size(16.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerLow).padding(2.dp),
            )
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

/** Suggests a token for a site with many apps in the queue; swiped away or closed, it doesn't come back for that site. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TokenCard(host: String, onAccounts: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val swipe = rememberSwipeToDismissBoxState()
    SwipeToDismissBox(state = swipe, modifier = modifier, backgroundContent = {}, onDismiss = { onDismiss() }) {
        SoftCard(container = MaterialTheme.colorScheme.primaryContainer) {
            Row(verticalAlignment = Alignment.Top) {
                Icon(Icons.Rounded.Key, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.padding(top = 2.dp))
                Text(
                    stringResource(R.string.token_hint, host), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                )
                Icon(
                    Icons.Rounded.Close, stringResource(R.string.dismiss), tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.clip(CircleShape).clickable(onClick = onDismiss).padding(2.dp),
                )
            }
            FilledTonalButton(onClick = onAccounts, modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.add_token)) }
        }
    }
}

@Composable
private fun Welcome(onRefresh: () -> Unit) {
    CenterMessage(stringResource(R.string.welcome_title), stringResource(R.string.welcome_body)) {
        FilledTonalButton(onClick = onRefresh) { Text(stringResource(R.string.welcome_button)) }
    }
}

@Composable
private fun AllDone(state: UiState, onStarred: () -> Unit) {
    val starred = state.apps.count { it.status == Status.STARRED }
    val skipped = state.apps.count { it.status == Status.SKIPPED }
    CenterMessage(
        stringResource(R.string.done_title),
        pluralStringResource(R.plurals.done_starred, starred, starred) + " " + pluralStringResource(R.plurals.done_skipped, skipped, skipped),
    ) {
        FilledTonalButton(onClick = onStarred) { Text(stringResource(R.string.filter_starred)) }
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

/** For [AppDetailsSheet]: the forge has no API. */
internal fun UiState.noApi(app: AppRecord): Boolean = link(app)?.forge == Forge.OTHER
