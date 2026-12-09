// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.Composable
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
import io.github.ljlies.yourstar.StarViewModel
import java.net.URLEncoder

enum class Screen(val parent: Screen?) {
    MAIN(null), SETTINGS(MAIN), ACCOUNTS(SETTINGS), REPOS(SETTINGS), ABOUT(SETTINGS)
}

@Composable
fun AppRoot(vm: StarViewModel) {
    val context = LocalContext.current
    var screen by rememberSaveable { mutableStateOf(Screen.MAIN) }
    // Where Accounts goes back to: Settings, or the queue when it was opened from there
    var accountsFrom by rememberSaveable { mutableStateOf(Screen.SETTINGS) }
    val state by vm.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    var filter by rememberSaveable { mutableStateOf(AppFilter.QUEUE) }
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
            loadInfo = { vm.loadInfo(it.pkg) },
            requeue = { vm.requeue(it.pkg) },
            setRepo = { a, url -> vm.setRepo(a.pkg, url) },
            searchRepo = { a ->
                val q = URLEncoder.encode("\"${a.pkg}\"", "UTF-8")
                openUrl(context, "https://github.com/search?q=$q&type=code")
            },
        )
    }
    val openAccounts = { from: Screen -> accountsFrom = from; screen = Screen.ACCOUNTS }

    // Back from another filter goes to the queue first
    BackHandler(enabled = screen == Screen.MAIN && filter != AppFilter.QUEUE) { filter = AppFilter.QUEUE }
    BackHandler(enabled = screen != Screen.MAIN) {
        screen = if (screen == Screen.ACCOUNTS) accountsFrom else screen.parent ?: Screen.MAIN
    }

    StarrySky {
        AnimatedContent(screen, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "screen") { s ->
            when (s) {
                Screen.MAIN -> MainScreen(
                    state, actions, filter, onFilter = { filter = it }, onRefresh = vm::scan,
                    onSettings = { screen = Screen.SETTINGS }, onAccounts = { openAccounts(Screen.MAIN) },
                    onDismissTokenCard = vm::dismissTokenCard,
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

    // Starring on a forge with no token yet: add one, or star it in the browser
    state.tokenPrompt?.let { pkg ->
        val app = state.apps.firstOrNull { it.pkg == pkg } ?: return@let
        val link = state.link(app) ?: return@let
        AlertDialog(
            onDismissRequest = vm::dismissTokenPrompt,
            title = { Text(stringResource(R.string.no_token_title, link.host)) },
            text = { Text(stringResource(R.string.no_token_body, link.host)) },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(0.dp)) {
                    TextButton(onClick = { vm.dismissTokenPrompt(); openAccounts(screen) }) { Text(stringResource(R.string.add_token)) }
                    TextButton(onClick = { vm.toggleByHand(app.pkg) }) { Text(stringResource(R.string.star_in_browser)) }
                    TextButton(onClick = vm::dismissTokenPrompt) { Text(stringResource(R.string.cancel)) }
                }
            },
        )
    }
}
