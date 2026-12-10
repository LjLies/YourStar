// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.graphics.drawable.toBitmap
import io.github.ljlies.yourstar.data.AppRecord
import io.github.ljlies.yourstar.data.Origin
import io.github.ljlies.yourstar.ui.formatCount
import io.github.ljlies.yourstar.data.Status
import io.github.ljlies.yourstar.ui.openDonation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/**
 * Some time after an app is installed, a notification asks whether to star it: once YourStar
 * knows its repository, which for an app new on F-Droid can take a few index updates. Its
 * buttons: Star (right there, when the site has a token; otherwise in the app), Donate (straight
 * to the only way there is, or the app's list of them), Later. Swiping it away means "don't ask".
 */
object NewApps {
    private const val CHANNEL = "new_apps"
    private const val GROUP = "new_apps"
    private const val JOB_ID = 1

    /** The background check, and a fresh look at the indexes when the last one is this old. */
    const val CHECK_EVERY = 12 * 60 * 60 * 1000L
    const val LATER = 3 * StarModel.DAY
    /** Ten apps installed on one day don't make ten notifications at once. */
    const val MAX_AT_ONCE = 3

    const val EXTRA_PKG = "io.github.ljlies.yourstar.PKG"
    const val EXTRA_DONATE = "io.github.ljlies.yourstar.DONATE"
    const val ACTION_STAR = "io.github.ljlies.yourstar.STAR"
    const val ACTION_LATER = "io.github.ljlies.yourstar.LATER"
    const val ACTION_DISMISSED = "io.github.ljlies.yourstar.DISMISSED"

    /**
     * Whether to ask about [a] now: installed [days] days ago (after [since], when YourStar
     * started looking), still in the queue with a repository known, not asked about yet, or
     * asked to be asked again by now.
     */
    fun isDue(a: AppRecord, days: Int, since: Long, now: Long, self: String): Boolean = when {
        days == 0 || a.noPrompt || !a.installed || a.pkg == self -> false
        a.status != Status.QUEUE || a.starredByMe == true || a.repoUrl == null -> false
        a.installedAt <= since -> false
        a.promptAgainAt != 0L -> now >= a.promptAgainAt
        a.promptedAt != 0L -> false
        else -> now - a.installedAt >= if (days < 0) 60_000L else days * StarModel.DAY
    }

    /** How often to check: a couple of times a day; every 15 minutes (Android's least) when trying it out. */
    fun checkEvery(days: Int) = if (days < 0) 15 * 60 * 1000L else CHECK_EVERY

    /** Runs [NewAppsJob] a couple of times a day, with a network; or stops it ([days] 0). */
    fun schedule(context: Context, days: Int) {
        val js = context.getSystemService(JobScheduler::class.java) ?: return
        if (days == 0) return js.cancel(JOB_ID)
        if (js.getPendingJob(JOB_ID)?.intervalMillis == checkEvery(days)) return
        js.schedule(
            JobInfo.Builder(JOB_ID, ComponentName(context, NewAppsJob::class.java))
                .setPeriodic(checkEvery(days), checkEvery(days) / 3)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
                .build(),
        )
    }

    private fun id(pkg: String) = pkg.hashCode()

    fun cancel(context: Context, pkg: String) = NotificationManagerCompat.from(context).cancel(id(pkg))

    private fun channel(context: Context) {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.channel_new_apps), NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = context.getString(R.string.channel_new_apps_about) },
        )
    }

    private fun flags() = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    /** The app's details in YourStar ([donate]: its ways to donate). */
    private fun openApp(context: Context, pkg: String, donate: Boolean = false): PendingIntent =
        PendingIntent.getActivity(
            context, id(pkg) * 4 + if (donate) 1 else 0,
            Intent(context, MainActivity::class.java).putExtra(EXTRA_PKG, pkg).putExtra(EXTRA_DONATE, donate)
                .setAction("show:$pkg:$donate").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            flags(),
        )

    private fun broadcast(context: Context, action: String, pkg: String): PendingIntent =
        PendingIntent.getBroadcast(
            context, id(pkg) * 4 + 2 + if (action == ACTION_LATER) 1 else 0,
            Intent(context, NewAppsReceiver::class.java).setAction(action).putExtra(EXTRA_PKG, pkg),
            flags(),
        )

    private fun donate(context: Context, a: AppRecord): PendingIntent =
        PendingIntent.getActivity(
            context, id(a.pkg) * 4 + 3,
            Intent(context, DonateActivity::class.java).putExtra(EXTRA_PKG, a.pkg).setAction("donate:${a.pkg}"),
            flags(),
        )

    private fun base(context: Context, a: AppRecord): NotificationCompat.Builder {
        channel(context)
        val icon = runCatching { context.packageManager.getApplicationIcon(a.pkg).toBitmap(128, 128) }.getOrNull()
        return NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setLargeIcon(icon)
            .setGroup(GROUP)
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setContentIntent(openApp(context, a.pkg))
            .setAutoCancel(true)
    }

    /** The question. */
    fun notify(context: Context, a: AppRecord, state: UiState) {
        state.link(a) ?: return
        val date = DateFormat.getDateInstance(DateFormat.MEDIUM, context.resources.configuration.locales[0]).format(Date(a.installedAt))
        // Mentions donating only when there's a Donate button
        val text = context.getString(if (a.donations.isNotEmpty()) R.string.new_app_text else R.string.new_app_text_star, date)
        // Expanded, it reads like the app's card: what it is, its stars and where it was found
        val facts = listOfNotNull(a.stars?.let { "★ " + formatCount(it) }, origin(context, a)).joinToString(" · ")
        val card = listOfNotNull(a.description?.let { shorten(it) }, facts.ifEmpty { null }, text).joinToString("\n")
        // Starred right here when the site has a token; otherwise the app's star button knows what to do
        val star = if (state.canStar(a) && state.hasToken(a)) broadcast(context, ACTION_STAR, a.pkg) else openApp(context, a.pkg)
        val n = base(context, a)
            .setContentTitle(context.getString(R.string.new_app_title, a.label))
            .setContentText(a.description ?: text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(card))
            .setDeleteIntent(broadcast(context, ACTION_DISMISSED, a.pkg))
            .addAction(0, context.getString(R.string.star), star)
            .apply { if (a.donations.isNotEmpty()) addAction(0, context.getString(R.string.donate), donate(context, a)) }
            .addAction(0, context.getString(R.string.later), broadcast(context, ACTION_LATER, a.pkg))
        post(context, a.pkg, n)
    }

    /**
     * An expanded notification shows ten lines or so: a long description gets about three, so
     * the rest still shows (the whole of it is on the app's card, a tap away).
     */
    fun shorten(text: String, max: Int = DESCRIPTION_MAX): String {
        val t = text.trim()
        if (t.length <= max) return t
        val cut = t.lastIndexOf(' ', max).takeIf { it > max / 2 } ?: max
        return t.substring(0, cut).trimEnd(' ', ',', ';', ':', '.', '-', '–') + "…"
    }

    private const val DESCRIPTION_MAX = 130

    private fun origin(context: Context, a: AppRecord): String? = when (a.origin?.kind) {
        Origin.Kind.FDROID -> a.origin.detail ?: "F-Droid"
        Origin.Kind.OBTAINIUM -> "Obtainium"
        Origin.Kind.GUESS -> context.getString(R.string.origin_guess)
        Origin.Kind.MANUAL -> context.getString(R.string.origin_manual)
        Origin.Kind.BUILT_IN -> context.getString(R.string.origin_built_in)
        null -> null
    }

    /** After Star: done (with the Donate button still there, if it was), or what went wrong. */
    fun starred(context: Context, a: AppRecord, error: String?) {
        val n = base(context, a)
        if (error != null) {
            n.setContentTitle(context.getString(R.string.new_app_star_failed, a.label)).setContentText(error)
                .setStyle(NotificationCompat.BigTextStyle().bigText(error))
        } else {
            n.setContentTitle(context.getString(R.string.new_app_starred, a.label)).setOnlyAlertOnce(true)
            if (a.donations.isNotEmpty() && a.donatedAt == 0L) {
                n.setContentText(context.getString(R.string.new_app_donate_too))
                    .addAction(0, context.getString(R.string.donate), donate(context, a))
            } else {
                n.setTimeoutAfter(4_000)
            }
        }
        post(context, a.pkg, n)
    }

    private fun post(context: Context, pkg: String, n: NotificationCompat.Builder) {
        val nm = NotificationManagerCompat.from(context)
        if (!nm.areNotificationsEnabled()) return
        try {
            nm.notify(id(pkg), n.build())
        } catch (_: SecurityException) {
            // The permission was taken away just now
        }
    }
}

/** The check for new apps, a couple of times a day. */
class NewAppsJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        job = scope.launch {
            try {
                StarModel.get(applicationContext).checkNewApps()
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        job?.cancel()
        return true
    }
}

/** The notification's Star and Later buttons, and its swiping away. */
class NewAppsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pkg = intent.getStringExtra(NewApps.EXTRA_PKG) ?: return
        val model = StarModel.get(context)
        when (intent.action) {
            NewApps.ACTION_STAR -> {
                val done = goAsync()
                CoroutineScope(Dispatchers.Main).launch {
                    try {
                        val error = model.starFromNotification(pkg)
                        model.record(pkg)?.let { NewApps.starred(context, it, error) }
                    } finally {
                        done.finish()
                    }
                }
            }
            NewApps.ACTION_LATER -> {
                model.promptLater(pkg)
                NewApps.cancel(context, pkg)
            }
            NewApps.ACTION_DISMISSED -> model.noMorePrompts(pkg)
        }
    }
}

/**
 * The notification's Donate button. With one way to donate, it opens right away (no screen of
 * YourStar's in between); with several, YourStar shows them.
 */
class DonateActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pkg = intent.getStringExtra(NewApps.EXTRA_PKG)
        val model = StarModel.get(this)
        val a = pkg?.let { model.record(it) }
        if (a != null) {
            NewApps.cancel(this, a.pkg)
            val ways = a.donations
            if (ways.size == 1) {
                openDonation(this, ways.single())
                model.donated(a.pkg)
            } else if (ways.isNotEmpty()) {
                startActivity(Intent(this, MainActivity::class.java).putExtra(NewApps.EXTRA_PKG, a.pkg).putExtra(NewApps.EXTRA_DONATE, true))
            }
        }
        finish()
    }
}
