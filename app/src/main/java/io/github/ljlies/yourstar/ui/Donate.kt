// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.ljlies.yourstar.R
import io.github.ljlies.yourstar.data.AppRecord
import io.github.ljlies.yourstar.data.DonationLink

/** The ways to support [app]: pages open in the browser, payment addresses in a wallet app. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DonateSheet(app: AppRecord, onOpened: () -> Unit = {}, onDismiss: () -> Unit) {
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(app.pkg, app.label, 40.dp)
                Text(stringResource(R.string.donate_title, app.label), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 14.dp))
            }
            Text(
                stringResource(if (app.fdroidDonations.isNotEmpty()) R.string.donate_from_fdroid else R.string.donate_from_repo),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
            )
            for (d in app.donations) {
                ListItem(
                    leadingContent = {
                        if (d.isPaymentUri) Icon(Icons.Rounded.AccountBalanceWallet, null)
                        else Icon(Icons.AutoMirrored.Filled.OpenInNew, null)
                    },
                    headlineContent = { Text(d.label) },
                    supportingContent = {
                        Text(if (d.isPaymentUri) d.address else d.url.removePrefix("https://"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable { openDonation(context, d); onOpened() },
                )
            }
        }
    }
}

/**
 * A page opens in the browser. A payment URI (bitcoin:…) opens the wallet app that takes it, as
 * F-Droid does; with none installed, the address is copied instead.
 */
fun openDonation(context: Context, d: DonationLink) {
    if (!d.isPaymentUri) return openUrl(context, d.url)
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, d.url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(d.label, d.address))
        Toast.makeText(context, context.getString(R.string.donate_no_wallet, d.label), Toast.LENGTH_LONG).show()
    }
}
