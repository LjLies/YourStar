// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import io.github.ljlies.yourstar.R
import io.github.ljlies.yourstar.StarViewModel

@Composable
fun SettingsScreen(vm: StarViewModel, onBack: () -> Unit, onAccounts: () -> Unit, onRepos: () -> Unit, onAbout: () -> Unit) {
    val s = vm.settings
    val state by vm.state.collectAsState()
    val repos by vm.repos.collectAsState()
    var guess by remember { mutableStateOf(s.guessFromPackageNames) }
    var dialog by remember { mutableStateOf<String?>(null) }
    var metered by remember { mutableStateOf(s.meteredIndexes) }
    val obtainium = remember(state.lastScan) { vm.obtainiumCount() }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importObtainium(uri)
    }

    Scaffold(containerColor = Color.Transparent, topBar = { BackTopBar(stringResource(R.string.settings), onBack) }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
            SectionTitle(stringResource(R.string.settings_starring))
            Row2(
                stringResource(R.string.accounts),
                if (state.tokenHosts.isEmpty()) stringResource(R.string.accounts_none) else state.tokenHosts.sorted().joinToString(", "),
                onAccounts,
            )

            SectionTitle(stringResource(R.string.settings_finding))
            Row2(
                stringResource(R.string.fdroid_repos),
                stringResource(R.string.fdroid_repos_desc, repos.count { it.enabled }, repos.size),
                onRepos,
            )
            Row2(
                stringResource(R.string.obtainium_import),
                stringResource(R.string.obtainium_import_desc) + if (obtainium > 0) "\n" + pluralStringResource(R.plurals.obtainium_imported, obtainium, obtainium) else "",
            ) { pick.launch(arrayOf("application/json", "text/plain", "application/octet-stream", "*/*")) }
            Row2(stringResource(R.string.settings_metered), stringResource(meteredLabel(metered))) { dialog = "metered" }
            SwitchRow(stringResource(R.string.guess), stringResource(R.string.guess_desc), guess) {
                guess = it; s.guessFromPackageNames = it
            }

            SectionTitle(stringResource(R.string.settings_general))
            Row2(stringResource(R.string.settings_language), languageName(AppCompatDelegate.getApplicationLocales().toLanguageTags().take(2))) { dialog = "language" }
            Row2(stringResource(R.string.about_title), stringResource(R.string.settings_about_desc), onClick = onAbout)
        }
    }

    when (dialog) {
        "metered" -> ChoiceDialog(
            stringResource(R.string.settings_metered),
            listOf(io.github.ljlies.yourstar.Settings.METERED_ASK, io.github.ljlies.yourstar.Settings.METERED_ALLOW, io.github.ljlies.yourstar.Settings.METERED_WIFI_ONLY),
            metered, { stringResource(meteredLabel(it)) },
        ) { metered = it; s.meteredIndexes = it; dialog = null }
        "language" -> {
            val current = AppCompatDelegate.getApplicationLocales().toLanguageTags().take(2)
            ChoiceDialog(stringResource(R.string.settings_language), listOf("", "en", "it"), current, { languageName(it) }) {
                dialog = null
                AppCompatDelegate.setApplicationLocales(
                    if (it.isEmpty()) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(it),
                )
            }
        }
    }
}

@Composable
private fun languageName(tag: String): String = when (tag) {
    "en" -> "English"
    "it" -> "Italiano"
    else -> stringResource(R.string.language_system)
}

private fun meteredLabel(v: Int): Int = when (v) {
    io.github.ljlies.yourstar.Settings.METERED_ALLOW -> R.string.metered_allow
    io.github.ljlies.yourstar.Settings.METERED_WIFI_ONLY -> R.string.metered_wifi_only
    else -> R.string.metered_ask
}
