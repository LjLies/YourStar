// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.Composable
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.ljlies.yourstar.R
import io.github.ljlies.yourstar.StarModel
import java.net.URLEncoder

enum class Screen(val parent: Screen?) {
    MAIN(null), SETTINGS(MAIN), ACCOUNTS(SETTINGS), REPOS(SETTINGS), ABOUT(SETTINGS)
}

@Composable
fun AppRoot(vm: StarModel) {
    val context = LocalContext.current
    var screen by rememberSaveable { mutableStateOf(Screen.MAIN) }
    // Where Accounts goes back to: Settings, or the queue when it was opened from there
    var accountsFrom by rememberSaveable { mutableStateOf(Screen.SETTINGS) }
    val state by vm.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    var filter by rememberSaveable { mutableStateOf(AppFilter.QUEUE) }
    var donateFor by rememberSaveable { mutableStateOf<String?>(null) }
    // Each filter's scroll position, kept while other screens are open (Accounts, Settings…)
    val listStates = remember { HashMap<AppFilter, LazyListState>() }
    val undoLabel = stringResource(R.string.undo)

    // Cleared only once shown: a newer message replaces it (cancelling this one), nothing else does.
    // Errors stay until dismissed, so they can be read (and quoted) in full.
    LaunchedEffect(state.message?.id) {
        val m = state.message ?: return@LaunchedEffect
        val result = snackbar.showSnackbar(
            m.text, if (m.undo) undoLabel else null, withDismissAction = m.error,
            duration = when {
                m.error -> SnackbarDuration.Indefinite
                m.undo -> SnackbarDuration.Long
                else -> SnackbarDuration.Short
            },
        )
        if (result == SnackbarResult.ActionPerformed) vm.undo()
        vm.messageShown(m.id)
    }

    // Starring by hand: the repository opens, to star (or unstar) it there
    LaunchedEffect(state.openUrl) {
        state.openUrl?.let { openUrl(context, it); vm.urlOpened() }
    }

    val actions = remember(vm) {
        AppActions(
            toggleStar = { vm.toggleStar(it.pkg) },
            skip = { vm.skip(it.pkg) },
            open = { a -> vm.state.value.link(a)?.let { openUrl(context, it.webUrl) } },
            loadInfo = { vm.loadInfo(it.pkg); vm.loadDonations(it.pkg) },
            donate = { donateFor = it.pkg },
            requeue = { vm.requeue(it.pkg) },
            setRepo = { a, url -> vm.setRepo(a.pkg, url) },
            searchRepo = { a ->
                val q = URLEncoder.encode("\"${a.pkg}\"", "UTF-8")
                openUrl(context, "https://github.com/search?q=$q&type=code")
            },
        )
    }
    val openAccounts = { from: Screen -> accountsFrom = from; screen = Screen.ACCOUNTS }

    // From a notification: that app's details, or its ways to donate
    var detailsFor by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(state.show) {
        val (pkg, donate) = state.show ?: return@LaunchedEffect
        screen = Screen.MAIN
        if (donate) donateFor = pkg else detailsFor = pkg
        vm.shown()
    }

    // Android 13+: notifications need asking for. Once, after the first look at the phone,
    // since they're how YourStar asks about new apps later
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(state.lastScan) {
        if (Build.VERSION.SDK_INT >= 33 && state.lastScan != 0L && vm.settings.newAppDays != 0 && !vm.settings.notificationsAsked) {
            vm.settings.notificationsAsked = true
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // The Donate filter: look for ways to donate in the repositories not asked lately
    LaunchedEffect(filter) { if (filter == AppFilter.DONATE) vm.findDonations() }

    // Back from another filter goes to the queue first
    BackHandler(enabled = screen == Screen.MAIN && filter != AppFilter.QUEUE) { filter = AppFilter.QUEUE }
    BackHandler(enabled = screen != Screen.MAIN) {
        screen = if (screen == Screen.ACCOUNTS) accountsFrom else screen.parent ?: Screen.MAIN
    }

    StarrySky {
        AnimatedContent(screen, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "screen") { s ->
            when (s) {
                Screen.MAIN -> MainScreen(
                    state, actions, filter, listStates.getOrPut(filter) { LazyListState() }, onFilter = { filter = it }, onRefresh = vm::scan,
                    onSettings = { screen = Screen.SETTINGS }, onAccounts = { openAccounts(Screen.MAIN) },
                    onDismissTokenCard = vm::dismissTokenCard, onSort = vm::setSort,
                    openDetails = detailsFor, onDetailsOpened = { detailsFor = null },
                )
                Screen.SETTINGS -> SettingsScreen(
                    vm, onBack = { screen = Screen.MAIN }, onAccounts = { openAccounts(Screen.SETTINGS) },
                    onRepos = { screen = Screen.REPOS }, onAbout = { screen = Screen.ABOUT },
                )
                Screen.ACCOUNTS -> AccountsScreen(vm, onBack = { screen = accountsFrom })
                Screen.REPOS -> ReposScreen(vm, onBack = { screen = Screen.SETTINGS })
                Screen.ABOUT -> AboutScreen(onBack = { screen = Screen.SETTINGS })
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars).padding(8.dp))
    }

    if (state.meteredPrompt) MeteredDialog(vm::answerMetered)

    donateFor?.let { pkg ->
        state.apps.firstOrNull { it.pkg == pkg }?.takeIf { it.donations.isNotEmpty() }
            ?.let { DonateSheet(it, onOpened = { vm.donated(pkg) }) { donateFor = null } }
    }

    // A star tapped where no account is connected yet: that site's own sign-in or token dialog,
    // right over the list. Once connected, the app gets its star; or it's starred in the browser.
    state.tokenPrompt?.let { pkg ->
        val app = state.apps.firstOrNull { it.pkg == pkg } ?: return@let
        val link = state.link(app) ?: return@let
        TokenDialog(
            vm, link.host, forgeOf(link.host, state.hostForges),
            onDismiss = vm::dismissTokenPrompt,
            onConnected = { vm.dismissTokenPrompt(); vm.toggleStar(pkg) },
            onBrowserInstead = { vm.toggleByHand(pkg) },
        )
    }
}

/** On mobile data, before the first (or a requested) download of the F-Droid indexes. */
@Composable
private fun MeteredDialog(onAnswer: (download: Boolean, remember: Boolean) -> Unit) {
    var remember by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { onAnswer(false, false) },
        title = { Text(stringResource(R.string.metered_title)) },
        text = {
            Column {
                Text(stringResource(R.string.metered_body))
                Row(
                    Modifier.padding(top = 8.dp).toggleable(value = remember, onValueChange = { remember = it }),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = remember, onCheckedChange = null)
                    Text(stringResource(R.string.metered_remember), modifier = Modifier.padding(start = 8.dp))
                }
            }
        },
        confirmButton = { TextButton(onClick = { onAnswer(true, remember) }) { Text(stringResource(R.string.metered_download)) } },
        dismissButton = { TextButton(onClick = { onAnswer(false, remember) }) { Text(stringResource(R.string.metered_wait)) } },
    )
}
