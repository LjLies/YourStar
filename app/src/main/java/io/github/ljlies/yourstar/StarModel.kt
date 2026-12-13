// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar

import android.app.Application
import android.net.Uri
import io.github.ljlies.yourstar.data.AppRecord
import io.github.ljlies.yourstar.data.AppStore
import io.github.ljlies.yourstar.data.FdroidIndex
import io.github.ljlies.yourstar.data.FdroidRepo
import io.github.ljlies.yourstar.data.FdroidRepoStore
import io.github.ljlies.yourstar.data.Forge
import io.github.ljlies.yourstar.data.ForgeApi
import io.github.ljlies.yourstar.data.ForgeDetector
import io.github.ljlies.yourstar.data.ForgeException
import io.github.ljlies.yourstar.data.DeviceSignIn
import io.github.ljlies.yourstar.data.Installed
import io.github.ljlies.yourstar.data.Matcher
import io.github.ljlies.yourstar.data.Obtainium
import io.github.ljlies.yourstar.data.Origin
import io.github.ljlies.yourstar.data.PackageGuess
import io.github.ljlies.yourstar.data.RepoIndex
import io.github.ljlies.yourstar.data.RepoLink
import io.github.ljlies.yourstar.data.Status
import io.github.ljlies.yourstar.data.Tokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** How the lists are sorted. Fewest stars first by default: the apps that could use one the most. */
enum class SortOrder { FEWEST_STARS, MOST_STARS, NEWEST, OLDEST, NAME }

/** How far the look for ways to donate is: [done] apps of [total]. */
data class DonationSearch(val done: Int, val total: Int, val waitingForWifi: Boolean = false)

/** What's on screen. */
data class UiState(
    /** Opened from a notification: show this app's details, or its ways to donate. */
    val show: Pair<String, Boolean>? = null,
    val apps: List<AppRecord> = emptyList(),
    val scanning: Boolean = false,
    val progress: String? = null,
    val lastScan: Long = 0,
    /** Apps with a request to their forge in flight. */
    val busy: Set<String> = emptySet(),
    /** Hosts with a token. */
    val tokenHosts: Set<String> = emptySet(),
    val hostForges: Map<String, Forge> = emptyMap(),
    /** An app the user wanted to star on a forge with no token yet: ask what to do. */
    val tokenPrompt: String? = null,
    val message: UserMessage? = null,
    /** On mobile data, with indexes to download: ask first (true while the question is shown). */
    val meteredPrompt: Boolean = false,
    /** A page to open in the browser (starring by hand): the screen opens it, then calls urlOpened. */
    val openUrl: String? = null,
    /** Sites whose "add a token" card was closed. */
    val dismissedCards: Set<String> = emptySet(),
    val sort: SortOrder = SortOrder.FEWEST_STARS,
    /** The Donate filter's look through the repositories, while it goes on (or waits for Wi-Fi). */
    val donationSearch: DonationSearch? = null,
) {
    fun link(app: AppRecord): RepoLink? = app.repoUrl?.let { url -> RepoLink.parse(url) { hostForges[it] } }

    /** Whether starring [app] can go through its forge's API (else it's done in the browser). */
    fun canStar(app: AppRecord): Boolean = link(app)?.let { it.forge != Forge.OTHER } ?: false

    fun hasToken(app: AppRecord): Boolean = link(app)?.host in tokenHosts

    /** Whether [app]'s star shows solid: starred here, or found starred on its site. */
    fun isStarred(app: AppRecord): Boolean = app.status == Status.STARRED || app.starredByMe == true

    val queue: List<AppRecord>
        get() = apps.filter { it.status == Status.QUEUE && it.repoUrl != null && it.installed }.sortedBy { it.label.lowercase() }

    /**
     * The site worth suggesting a token for: the one with the most queued apps that could be
     * starred from here without a token, if they're at least [TOKEN_CARD_MIN] and a tenth of the
     * queue. Smaller sites aren't worth a card: tapping one of their stars asks for a token then.
     */
    fun tokenSuggestion(dismissed: Set<String>): String? {
        val q = queue
        val (host, n) = q.mapNotNull { link(it) }.filter { it.forge != Forge.OTHER && it.host !in tokenHosts && it.host !in dismissed }
            .groupingBy { it.host }.eachCount().maxByOrNull { it.value } ?: return null
        return host.takeIf { n >= TOKEN_CARD_MIN && n * 10 >= q.size }
    }

    companion object {
        const val TOKEN_CARD_MIN = 5
    }
}

/**
 * A message for the snackbar. [undo] offers to take back the last skip; an [error] stays until
 * it's dismissed.
 */
data class UserMessage(val text: String, val undo: Boolean = false, val error: Boolean = false, val id: Long = System.nanoTime())

/**
 * Everything YourStar knows and does, once for the whole process: the screens and the
 * background check for new apps share it, so neither overwrites what the other saved.
 */
class StarModel internal constructor(private val ctx: Application) {
    private val viewModelScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main.immediate)
    private val store = AppStore(ctx)
    private val repoStore = FdroidRepoStore(ctx)
    private val tokens = Tokens(ctx)
    val settings = Settings(ctx)

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val _repos = MutableStateFlow(repoStore.load())
    val repos: StateFlow<List<FdroidRepo>> = _repos.asStateFlow()

    private val infoLoading = ConcurrentHashMap.newKeySet<String>()

    /** Whether the app is on screen (from MainActivity): network calls that need it wait for it. */
    private val foreground = MutableStateFlow(false)

    fun setForeground(on: Boolean) {
        foreground.value = on
    }
    private val infoLimit = Semaphore(4)

    /** The app as it was before the last skip or move back to the queue, to undo it. */
    private var undo: AppRecord? = null

    init {
        tokens.renew = { host, refreshToken ->
            (signIns[host] ?: browserSignIns[host])?.let { signIn: io.github.ljlies.yourstar.data.TokenRenewer ->
                try {
                    signIn.refresh(refreshToken).also { tokens.lastRenewOffline = false }
                } catch (e: IOException) {
                    tokens.lastRenewOffline = true
                    null
                } catch (e: ForgeException) {
                    tokens.lastRenewOffline = false
                    null
                }
            }
        }
        _state.value = UiState(
            apps = store.load(), lastScan = settings.lastScan, tokenHosts = tokens.hosts(), hostForges = settings.hostForges,
            dismissedCards = settings.dismissedTokenCards, sort = settings.sortOrder,
        )
        // Read now, so it's set from the first start: apps installed after it are new
        settings.newAppsSince
    }

    /** From the screen: the first time, look at the phone right away; then once a day, for new apps and new index entries. */
    fun scanIfStale() {
        if (System.currentTimeMillis() - settings.lastScan > DAY) scan(userAsked = false)
    }

    private fun str(id: Int, vararg args: Any): String = ctx.getString(id, *args)

    private fun say(text: String, undo: Boolean = false) = _state.update { it.copy(message = UserMessage(text, undo)) }

    private fun sayError(text: String) = _state.update { it.copy(message = UserMessage(text, error = true)) }

    fun messageShown(id: Long) = _state.update { if (it.message?.id == id) it.copy(message = null) else it }

    fun record(pkg: String): AppRecord? = _state.value.apps.firstOrNull { it.pkg == pkg }

    /** Changes one app's record and saves them all. */
    @Synchronized
    private fun change(pkg: String, transform: (AppRecord) -> AppRecord) {
        _state.update { s -> s.copy(apps = s.apps.map { if (it.pkg == pkg) transform(it) else it }) }
        store.save(_state.value.apps)
    }

    @Synchronized
    private fun replaceAll(apps: List<AppRecord>) {
        _state.update { it.copy(apps = apps) }
        store.save(apps)
    }

    private fun busy(pkg: String, on: Boolean) = _state.update { it.copy(busy = if (on) it.busy + pkg else it.busy - pkg) }

    // ---- Finding the apps and their repositories ----

    private fun metered(): Boolean =
        ctx.getSystemService(android.net.ConnectivityManager::class.java)?.isActiveNetworkMetered ?: false

    /**
     * Looks at the phone and the indexes again. On mobile data, the F-Droid indexes (tens of MB,
     * new ones several times a day) are only downloaded as the settings say: when they say to ask,
     * the user is asked if they started this (or it's the very first look, with nothing cached);
     * a daily refresh uses the copies it has.
     */
    fun scan(userAsked: Boolean = true) {
        if (_state.value.scanning) return
        val download = when {
            !metered() -> true
            settings.meteredIndexes == Settings.METERED_ALLOW -> true
            settings.meteredIndexes == Settings.METERED_WIFI_ONLY -> false
            userAsked || settings.lastScan == 0L -> {
                _state.update { it.copy(meteredPrompt = true) }
                return
            }
            else -> false
        }
        startScan(download)
    }

    /** The answer to the mobile data question; [remember] makes it the setting. */
    fun answerMetered(download: Boolean, remember: Boolean) {
        _state.update { it.copy(meteredPrompt = false) }
        if (remember) settings.meteredIndexes = if (download) Settings.METERED_ALLOW else Settings.METERED_WIFI_ONLY
        startScan(download)
    }

    private fun startScan(download: Boolean) {
        if (_state.value.scanning) return
        _state.update { it.copy(scanning = true, progress = str(R.string.scan_installed)) }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { doScan(download) }
                val withRepo = _state.value.apps.count { it.repoUrl != null && it.installed }
                say(ctx.resources.getQuantityString(R.plurals.scan_done, withRepo, withRepo))
            } catch (e: Exception) {
                sayError(e.message ?: e.toString())
            } finally {
                settings.lastScan = System.currentTimeMillis()
                _state.update { it.copy(scanning = false, progress = null, lastScan = settings.lastScan) }
            }
        }
    }

    private fun progress(text: String) = _state.update { it.copy(progress = text) }

    /** [download]: false uses the indexes already downloaded (mobile data), without asking the repositories. */
    private suspend fun doScan(download: Boolean) = kotlinx.coroutines.coroutineScope {
        val installed = Installed.list(ctx)

        // The F-Droid indexes, a few at a time; a repository that can't be read now uses its last copy
        val repos = _repos.value
        val enabled = repos.filter { it.enabled }
        val done = AtomicInteger(0)
        progress(str(R.string.scan_repos, 0, enabled.size))
        val limit = Semaphore(4)
        val results: List<Pair<FdroidRepo, RepoIndex?>> = enabled.map { r ->
            async {
                limit.withPermit {
                    val cached = repoStore.cached(r.address)
                    val result = if (!download) {
                        r.copy(error = if (cached == null) str(R.string.repos_waiting_wifi) else r.error) to cached
                    } else try {
                        val idx = FdroidIndex.fetch(r.address, cached)
                        if (idx !== cached) repoStore.cache(r.address, idx)
                        r.copy(apps = idx.sources.size, error = null) to idx
                    } catch (e: Exception) {
                        r.copy(error = e.message ?: e.toString()) to cached
                    }
                    progress(str(R.string.scan_repos, done.incrementAndGet(), enabled.size))
                    result
                }
            }
        }.awaitAll()
        val updated = results.associateBy({ it.first.address }, { it.first })
        _repos.value = repos.map { updated[it.address] ?: it }
        repoStore.save(_repos.value)

        var apps = Matcher.merge(
            _state.value.apps, installed,
            results.mapNotNull { (r, idx) -> idx?.let { r.name to it.sources } },
            store.obtainium(),
            unavailable = results.filter { it.second == null }.map { it.first.name }.toSet(),
            // Earlier repositories in the list win, as for source code
            builtIn = mapOf(ctx.packageName to BuildConfig.SOURCE_URL),
            donations = buildMap {
                for ((_, idx) in results.reversed()) idx?.donations?.let { putAll(it) }
            },
        )
        replaceAll(apps)

        // Which forge runs on hosts the app doesn't know yet
        val forges = settings.hostForges.toMutableMap()
        val unknown = apps.mapNotNull { a -> a.repoUrl?.let { RepoLink.parse(it) } }
            .filter { it.forge == Forge.OTHER && it.host !in RepoLink.KNOWN_OTHER && it.host !in forges }
            .map { it.host }.distinct()
        if (unknown.isNotEmpty()) {
            progress(str(R.string.scan_hosts))
            unknown.map { host -> async { limit.withPermit { host to ForgeDetector.detect(host) } } }.awaitAll()
                .forEach { (host, forge) -> forges[host] = forge }
            settings.hostForges = forges
            _state.update { it.copy(hostForges = forges) }
        }

        // Package names that point to a repository: only for apps no source knows
        if (settings.guessFromPackageNames) {
            val toGuess = apps.filter { it.repoUrl == null && !it.guessed && it.installed }
            val guessed = AtomicInteger(0)
            var rateLimited = false
            progress(str(R.string.scan_guess, 0, toGuess.size))
            val found = toGuess.map { a ->
                async {
                    limit.withPermit {
                        var result: AppRecord = a.copy(guessed = true)
                        for (candidate in PackageGuess.candidates(a.pkg)) {
                            if (rateLimited) { result = a; break }
                            try {
                                val info = ForgeApi.of(candidate.forge)!!.info(candidate, token(candidate.host))
                                result = a.copy(
                                    repoUrl = info.canonical.webUrl, origin = Origin(Origin.Kind.GUESS), guessed = true,
                                    description = info.description, stars = info.stars, archived = info.archived,
                                    starredByMe = info.starredByMe, infoAt = System.currentTimeMillis(),
                                )
                                break
                            } catch (e: ForgeException) {
                                if (e.kind == ForgeException.Kind.RATE_LIMITED) { rateLimited = true; result = a }
                            } catch (e: IOException) {
                                result = a // offline: try again next time
                                break
                            }
                        }
                        progress(str(R.string.scan_guess, guessed.incrementAndGet(), toGuess.size))
                        result
                    }
                }
            }.awaitAll().associateBy { it.pkg }
            apps = _state.value.apps.map { found[it.pkg] ?: it }
            replaceAll(apps)
        }

        syncStars()
        countStars()
    }

    /**
     * Fetches the star counts that aren't known yet for the queue, so it can be sorted by them
     * from the start, instead of apps moving as their cards come into view. A site that says
     * it's had enough for now is left alone; its apps' counts come as they're shown, later.
     */
    private suspend fun countStars() = kotlinx.coroutines.coroutineScope {
        val todo = _state.value.queue.filter { it.stars == null && it.infoAt == 0L && _state.value.canStar(it) }
        if (todo.isEmpty()) return@coroutineScope
        val done = AtomicInteger()
        progress(str(R.string.scan_counting, 0, todo.size))
        todo.map { a ->
            async(Dispatchers.IO) {
                fetchInfo(a.pkg)
                progress(str(R.string.scan_counting, done.incrementAndGet(), todo.size))
            }
        }.awaitAll()
    }

    /**
     * Asks each site with a token which repositories the account starred, all at once: apps
     * starred there leave the queue (nothing to do for them), and every app's star shows right.
     */
    private suspend fun syncStars(onlyHost: String? = null) = kotlinx.coroutines.coroutineScope {
        val s = _state.value
        val hosts = s.apps.mapNotNull { s.link(it) }.filter { it.forge != Forge.OTHER && (onlyHost == null || it.host == onlyHost) }
            .associate { it.host to it.forge }.filterKeys { it in s.tokenHosts }
        if (hosts.isEmpty()) return@coroutineScope
        progress(str(R.string.scan_stars))
        val starred: Map<String, Set<String>> = hosts.map { (host, forge) ->
            async { host to runCatching { ForgeApi.of(forge)!!.starredRepos(host, token(host)!!) }.getOrNull() }
        }.awaitAll().mapNotNull { (h, set) -> set?.let { h to it } }.toMap()
        val apps = _state.value.apps.map { a ->
            val link = _state.value.link(a) ?: return@map a
            val set = starred[link.host] ?: return@map a
            if (link.path.lowercase() in set) {
                a.copy(starredByMe = true, status = if (a.status == Status.QUEUE) Status.STARRED else a.status)
            } else {
                // Not in the list (or listed under a new name after a rename: the app's details sort that out)
                a.copy(starredByMe = false)
            }
        }
        replaceAll(apps)
    }

    // ---- Details from the forges ----

    /** Fetches [pkg]'s repository details (description, stars, whether it's starred) when they're a day old. */
    fun loadInfo(pkg: String, force: Boolean = false) {
        val a = record(pkg) ?: return
        if (!force && System.currentTimeMillis() - a.infoAt < DAY) return
        viewModelScope.launch(Dispatchers.IO) { fetchInfo(pkg) }
    }

    /** Sites that answered "too many requests", until when: no more asking them until then. */
    private val rateLimited = ConcurrentHashMap<String, Long>()

    private suspend fun fetchInfo(pkg: String) {
        val a = record(pkg) ?: return
        val link = _state.value.link(a) ?: return
        val api = ForgeApi.of(link.forge) ?: return
        if ((rateLimited[link.host] ?: 0) > System.currentTimeMillis()) return
        if (!infoLoading.add(pkg)) return
        try {
            infoLimit.withPermit {
                if ((rateLimited[link.host] ?: 0) > System.currentTimeMillis()) return
                val info = api.info(link, token(link.host))
                change(pkg) {
                    it.copy(
                        repoUrl = if (info.canonical != link) info.canonical.webUrl else it.repoUrl,
                        description = info.description, stars = info.stars, archived = info.archived,
                        starredByMe = info.starredByMe ?: it.starredByMe, infoAt = System.currentTimeMillis(),
                        // Starred on the site already: nothing left to do for it
                        status = if (info.starredByMe == true && it.status == Status.QUEUE) Status.STARRED else it.status,
                    )
                }
            }
        } catch (e: ForgeException) {
            when (e.kind) {
                // Not found: don't ask again today; anything else: next time
                ForgeException.Kind.NOT_FOUND -> change(pkg) { it.copy(infoAt = System.currentTimeMillis()) }
                ForgeException.Kind.RATE_LIMITED -> rateLimited[link.host] = System.currentTimeMillis() + RATE_LIMIT_PAUSE
                else -> Unit
            }
        } catch (_: IOException) {
        } finally {
            infoLoading.remove(pkg)
        }
    }

    private val donationsLoading = ConcurrentHashMap.newKeySet<String>()

    /**
     * Looks up the ways to donate in the app's repository, at most once a day, and only when no
     * F-Droid repository lists some (those come with the index, already on the phone). Called as
     * apps scroll into view, so only the apps seen are looked up (and by [findDonations]).
     */
    fun loadDonations(pkg: String) {
        viewModelScope.launch(Dispatchers.IO) { runCatching { fetchDonations(pkg, DAY) } }
    }

    /** Whether [app]'s repository can be asked for ways to donate (they're older than [maxAge]). */
    private fun donationsDue(app: AppRecord, maxAge: Long): Boolean =
        app.fdroidDonations.isEmpty() && _state.value.link(app)?.let { it.forge != Forge.OTHER } == true &&
            System.currentTimeMillis() - app.donationsAt >= maxAge

    /** Throws [Http.StatusException] for a site's error (too many requests…); offline is just skipped. */
    private suspend fun fetchDonations(pkg: String, maxAge: Long) {
        val a = record(pkg) ?: return
        if (!donationsDue(a, maxAge)) return
        val link = _state.value.link(a) ?: return
        if (!donationsLoading.add(pkg)) return
        try {
            infoLimit.withPermit {
                val found = io.github.ljlies.yourstar.data.RepoFiles.donations(link)
                change(pkg) { it.copy(repoDonations = found, donationsAt = System.currentTimeMillis()) }
            }
        } catch (e: io.github.ljlies.yourstar.data.Http.StatusException) {
            throw e
        } catch (_: IOException) {
            // Offline: next time
        } finally {
            donationsLoading.remove(pkg)
        }
    }

    private var donationSearch: kotlinx.coroutines.Job? = null

    /**
     * For the Donate filter: looks up the ways to donate of every app whose repository wasn't
     * asked this week, one app at a time with a pause in between, so no site minds. Only while
     * YourStar is on screen; on mobile data only if the index setting says to download anyway.
     * A site that answers with an error (too many requests…) is left out until next time.
     */
    fun findDonations() {
        if (donationSearch?.isActive == true) return
        donationSearch = viewModelScope.launch(Dispatchers.IO) {
            val todo = _state.value.apps.filter { it.installed && it.donatedAt == 0L && donationsDue(it, WEEK) }
                .sortedBy { it.label.lowercase() }.map { it.pkg }
            val failing = HashSet<String>()
            try {
                todo.forEachIndexed { i, pkg ->
                    foreground.first { it }
                    if (metered() && settings.meteredIndexes != Settings.METERED_ALLOW) {
                        _state.update { it.copy(donationSearch = DonationSearch(i, todo.size, waitingForWifi = true)) }
                        return@launch
                    }
                    _state.update { it.copy(donationSearch = DonationSearch(i, todo.size)) }
                    val host = record(pkg)?.let { _state.value.link(it)?.host } ?: return@forEachIndexed
                    if (host in failing) return@forEachIndexed
                    try {
                        fetchDonations(pkg, WEEK)
                    } catch (_: io.github.ljlies.yourstar.data.Http.StatusException) {
                        failing += host
                    }
                    kotlinx.coroutines.delay(DONATION_SEARCH_PAUSE)
                }
                _state.update { it.copy(donationSearch = null) }
            } finally {
                _state.update { if (it.donationSearch?.waitingForWifi == true) it else it.copy(donationSearch = null) }
            }
        }
    }

    // ---- Starring and skipping ----

    /**
     * The star: stars the app's repository, or unstars it when its star is solid. Through the
     * site's API when it has one and there's a token; otherwise in the browser (see [toggleByHand]).
     */
    fun toggleStar(pkg: String) {
        val a = record(pkg) ?: return
        val link = _state.value.link(a) ?: return
        val starring = !_state.value.isStarred(a)
        val api = ForgeApi.of(link.forge) ?: return toggleByHand(pkg)
        if (link.host !in _state.value.tokenHosts) {
            if (starring) _state.update { it.copy(tokenPrompt = pkg) } else toggleByHand(pkg)
            return
        }
        busy(pkg, true)
        viewModelScope.launch {
            try {
                // The token may need renewing first, which takes a request
                val token = withContext(Dispatchers.IO) { token(link.host) } ?: return@launch
                withContext(Dispatchers.IO) { api.setStarred(link, token, starring) }
                NewApps.cancel(ctx, pkg)
                change(pkg) {
                    val was = it.starredByMe == true
                    it.copy(
                        status = if (starring) Status.STARRED else if (it.status == Status.STARRED) Status.QUEUE else it.status,
                        starredByMe = starring, byHand = false, decidedAt = System.currentTimeMillis(),
                        stars = it.stars?.let { n -> n + (if (starring && !was) 1 else if (!starring && was) -1 else 0) },
                    )
                }
            } catch (e: Exception) {
                sayError(errorText(e, link))
            } finally {
                busy(pkg, false)
            }
        }
    }

    /**
     * Starring where the app can't: opens the repository in the browser (the screen does) and
     * notes the app as starred there, or no longer starred.
     */
    fun toggleByHand(pkg: String) {
        val a = record(pkg) ?: return
        val starring = !_state.value.isStarred(a)
        _state.update { it.copy(tokenPrompt = null) }
        NewApps.cancel(ctx, pkg)
        change(pkg) {
            if (starring) it.copy(status = Status.STARRED, byHand = true, decidedAt = System.currentTimeMillis())
            else it.copy(status = if (it.status == Status.STARRED) Status.QUEUE else it.status, byHand = false, starredByMe = false)
        }
        _state.update { it.copy(openUrl = _state.value.link(a)?.webUrl) }
    }

    fun urlOpened() = _state.update { it.copy(openUrl = null) }

    fun dismissTokenCard(host: String) {
        settings.dismissedTokenCards = settings.dismissedTokenCards + host
        _state.update { it.copy(dismissedCards = settings.dismissedTokenCards) }
    }

    fun dismissTokenPrompt() = _state.update { it.copy(tokenPrompt = null) }

    /** Swiped away in the queue: skipped, and nothing changes on its site. */
    fun setSort(sort: SortOrder) {
        settings.sortOrder = sort
        _state.update { it.copy(sort = sort) }
    }

    /** One of [pkg]'s ways to donate was opened: whether it went through, there's no knowing. */
    fun donated(pkg: String) = change(pkg) { it.copy(donatedAt = System.currentTimeMillis()) }

    // ---- New apps: the notification asking to star them ----

    /** Opened from a notification. */
    fun show(pkg: String, donate: Boolean) = _state.update { it.copy(show = pkg to donate) }

    fun shown() = _state.update { it.copy(show = null) }

    /**
     * The background check (a few times a day): looks at the phone and the indexes again, then
     * asks about the apps installed long enough ago whose repository is known by now. A few at
     * a time; the rest the next time.
     */
    suspend fun checkNewApps() {
        val days = settings.newAppDays
        if (days == 0 || settings.lastScan == 0L) return
        if (!androidx.core.app.NotificationManagerCompat.from(ctx).areNotificationsEnabled()) return
        if (System.currentTimeMillis() - settings.lastScan > NewApps.checkEvery(days) - 60_000 && !_state.value.scanning) withContext(Dispatchers.Main) { scan(userAsked = false) }
        _state.first { !it.scanning }
        val since = settings.newAppsSince
        fun due() = _state.value.apps.filter { NewApps.isDue(it, days, since, System.currentTimeMillis(), ctx.packageName) }
        for (a in due().take(NewApps.MAX_AT_ONCE)) {
            // Whether it's starred already, its stars; its ways to donate, for the Donate button
            fetchInfo(a.pkg)
            runCatching { fetchDonations(a.pkg, DAY) }
        }
        for (a in due().take(NewApps.MAX_AT_ONCE)) {
            NewApps.notify(ctx, a, _state.value)
            change(a.pkg) { it.copy(promptedAt = System.currentTimeMillis(), promptAgainAt = 0) }
        }
    }

    /** The notification's Star button: null when starred, or what went wrong. */
    suspend fun starFromNotification(pkg: String): String? {
        val a = record(pkg) ?: return null
        val link = _state.value.link(a) ?: return null
        val api = ForgeApi.of(link.forge) ?: return null
        return try {
            val token = withContext(Dispatchers.IO) { token(link.host) } ?: throw ForgeException(ForgeException.Kind.BAD_TOKEN, link.host)
            withContext(Dispatchers.IO) { api.setStarred(link, token, true) }
            change(pkg) {
                it.copy(
                    status = Status.STARRED, starredByMe = true, byHand = false, decidedAt = System.currentTimeMillis(),
                    stars = it.stars?.let { n -> if (it.starredByMe == true) n else n + 1 },
                )
            }
            null
        } catch (e: Exception) {
            errorText(e, link)
        }
    }

    /** "Later": ask again in a few days. */
    fun promptLater(pkg: String) = change(pkg) { it.copy(promptAgainAt = System.currentTimeMillis() + NewApps.LATER) }

    /** Swiped away: don't ask about it again (it stays in the queue). */
    fun noMorePrompts(pkg: String) = change(pkg) { it.copy(noPrompt = true, promptAgainAt = 0) }

    fun setNewAppDays(days: Int) {
        settings.newAppDays = days
        NewApps.schedule(ctx, days)
    }

    fun skip(pkg: String) = move(pkg, Status.SKIPPED, R.string.skipped_msg)

    /** Swiped away in Skipped: back in the queue. */
    fun requeue(pkg: String) = move(pkg, Status.QUEUE, R.string.requeued_msg)

    private fun move(pkg: String, status: Status, message: Int) {
        val a = record(pkg) ?: return
        undo = a
        NewApps.cancel(ctx, pkg)
        change(pkg) { it.copy(status = status, decidedAt = System.currentTimeMillis()) }
        say(str(message, a.label), undo = true)
    }

    /** Takes back the last skip or move to the queue. */
    fun undo() {
        val before = undo ?: return
        undo = null
        change(before.pkg) { it.copy(status = before.status, decidedAt = before.decidedAt) }
    }

    /** Sets the repository address by hand; empty clears it (the next refresh may find one again). */
    fun setRepo(pkg: String, url: String) {
        val clean = url.trim()
        if (clean.isEmpty()) {
            change(pkg) { it.copy(repoUrl = null, origin = null, infoAt = 0, description = null, stars = null, starredByMe = null, guessed = true) }
            return
        }
        val link = RepoLink.parse(clean) { _state.value.hostForges[it] } ?: return say(str(R.string.bad_url_msg))
        change(pkg) {
            it.copy(
                repoUrl = link.webUrl, origin = Origin(Origin.Kind.MANUAL), infoAt = 0,
                description = null, stars = null, starredByMe = null,
                status = if (it.repoUrl == null) Status.QUEUE else it.status,
            )
        }
        // A host the app doesn't know yet: find out what it runs
        if (link.forge == Forge.OTHER && link.host !in RepoLink.KNOWN_OTHER && link.host !in _state.value.hostForges) {
            viewModelScope.launch(Dispatchers.IO) {
                val forge = ForgeDetector.detect(link.host)
                setHostForge(link.host, forge)
                loadInfo(pkg, force = true)
            }
        } else {
            loadInfo(pkg, force = true)
        }
    }

    /** What went wrong, and below it the site's own answer (status and message), to know exactly why. */
    private fun errorText(e: Exception, link: RepoLink): String = when {
        e is ForgeException && e.kind == ForgeException.Kind.BAD_TOKEN -> str(R.string.error_bad_token, link.host)
        e is ForgeException && e.kind == ForgeException.Kind.NO_PERMISSION ->
            when (link.forge) {
                Forge.GITHUB -> str(R.string.error_no_permission_github)
                Forge.GITLAB -> str(R.string.error_no_permission_gitlab)
                else -> str(R.string.error_no_permission_gitea)
            }
        e is ForgeException && e.kind == ForgeException.Kind.NOT_FOUND -> str(R.string.error_not_found, link.display)
        e is ForgeException && e.kind == ForgeException.Kind.RATE_LIMITED -> str(R.string.error_rate, link.host)
        e is IOException -> str(R.string.error_network, link.host)
        else -> null
    }.let { summary -> listOfNotNull(summary, e.message ?: e.toString()).joinToString("\n") }

    // ---- Accounts ----

    /**
     * The token to use for [host], renewed if it's about to expire (blocking: off the main thread).
     * A sign-in that couldn't be renewed is gone: the user is told to sign in again.
     */
    private fun token(host: String): String? {
        val t = tokens.get(host)
        if (t == null && host in tokens.lost) {
            tokens.lost -= host
            _state.update { it.copy(tokenHosts = tokens.hosts()) }
            sayError(str(R.string.sign_in_again, host))
        }
        return t
    }

    /** The stored token, for the token dialog. */
    fun storedToken(host: String): String? = tokens.stored(host).takeUnless { tokens.signedIn(host) }
    fun tokenUser(host: String): String? = tokens.user(host)
    fun signedIn(host: String): Boolean = tokens.signedIn(host)

    /**
     * The sites where the app can sign in, by host: those whose OAuth app this build has a client
     * ID for (a fork without its own leaves them empty, and offers only pasted tokens).
     */
    private val signIns: Map<String, DeviceSignIn> = buildMap {
        BuildConfig.GITHUB_CLIENT_ID.takeIf { it.isNotBlank() }?.let { put(GITHUB, DeviceSignIn.gitHub(it)) }
        BuildConfig.GITLAB_CLIENT_ID.takeIf { it.isNotBlank() }?.let { put(GITLAB, DeviceSignIn.gitLab(GITLAB, it)) }
    }

    fun canSignIn(host: String): Boolean = host in signIns

    /** Sites with a browser sign-in only (no device flow): offered after the token, not instead of it. */
    private val browserSignIns: Map<String, io.github.ljlies.yourstar.data.LoopbackSignIn> = buildMap {
        BuildConfig.CODEBERG_CLIENT_ID.takeIf { it.isNotBlank() }?.let { put(CODEBERG, io.github.ljlies.yourstar.data.LoopbackSignIn.forgejo(CODEBERG, it)) }
    }

    fun canSignInInBrowser(host: String): Boolean = host in browserSignIns

    /**
     * Signing in through this phone's browser: [open] opens the site's page; this waits for the
     * browser to come back to the app, then saves the token. Returns an error to show, or null.
     */
    suspend fun browserSignIn(host: String, forge: Forge, open: (String) -> Unit): String? = withContext(Dispatchers.IO) {
        val signIn = browserSignIns.getValue(host)
        try {
            val pending = signIn.start()
            withContext(Dispatchers.Main) { open(pending.url) }
            val deadline = System.currentTimeMillis() + 10 * 60 * 1000L
            val job = coroutineContext[kotlinx.coroutines.Job]
            val code = signIn.await(pending, str(R.string.browser_sign_in_done), str(R.string.browser_sign_in_back)) {
                job?.isActive != false && System.currentTimeMillis() < deadline
            }
            // The browser is still in front: wait for the app to be back, where Android lets it
            // reach the network, and try a few times while it settles
            var grant: io.github.ljlies.yourstar.data.DeviceSignIn.Grant? = null
            var attempt = 0
            while (grant == null) {
                foreground.first { it }
                try {
                    grant = signIn.exchange(pending, code)
                } catch (e: IOException) {
                    if (++attempt >= 5) throw e
                    kotlinx.coroutines.delay(1500L * attempt)
                }
            }
            val api = ForgeApi.of(forge)!!
            val user = api.whoAmI(host, grant.accessToken)
            api.checkCanStar(host, grant.accessToken, forge)
            tokens.saveGrant(host, grant, user)
            tokensChanged(host)
            null
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            str(R.string.sign_in_failed, e.message ?: e.toString())
        }
    }

    /** Step 1 of signing in: the code the user approves on the site. */
    suspend fun signInCode(host: String): DeviceSignIn.DeviceCode = withContext(Dispatchers.IO) { signIns.getValue(host).requestCode() }

    /**
     * Step 2: waits until the user approved [code] (or refused it, or it expired), then saves the
     * token. Returns an error to show, or null when signed in. Cancelling the coroutine stops it.
     */
    suspend fun signInWait(host: String, forge: Forge, code: DeviceSignIn.DeviceCode): String? = withContext(Dispatchers.IO) {
        val signIn = signIns.getValue(host)
        var interval = code.interval.coerceAtLeast(1)
        val deadline = System.currentTimeMillis() + code.expiresIn * 1000L
        while (System.currentTimeMillis() < deadline) {
            kotlinx.coroutines.delay(interval * 1000L)
            val poll = try {
                signIn.poll(code)
            } catch (e: IOException) {
                continue // a blip: ask again at the next interval
            }
            when (poll) {
                DeviceSignIn.Poll.Pending -> Unit
                DeviceSignIn.Poll.SlowDown -> interval += 5
                is DeviceSignIn.Poll.Failed -> return@withContext str(R.string.sign_in_failed, poll.error)
                is DeviceSignIn.Poll.Done -> return@withContext try {
                    val api = ForgeApi.of(forge)!!
                    val user = api.whoAmI(host, poll.grant.accessToken)
                    api.checkCanStar(host, poll.grant.accessToken, forge)
                    tokens.saveGrant(host, poll.grant, user)
                    tokensChanged(host)
                    null
                } catch (e: Exception) {
                    e.message ?: e.toString()
                }
            }
        }
        str(R.string.sign_in_failed, "expired_token")
    }

    /** After a token was added or changed: ask again whether each app there is starred. */
    private suspend fun tokensChanged(host: String) {
        _state.update { it.copy(tokenHosts = tokens.hosts()) }
        _state.value.apps.filter { _state.value.link(it)?.host == host }.forEach { a -> change(a.pkg) { it.copy(infoAt = 0) } }
        withContext(Dispatchers.IO) { syncStars(host) }
    }

    /**
     * Checks [token] with [host]'s forge and saves it. Returns an error to show, or null when it
     * worked. An empty token removes it.
     */
    suspend fun saveToken(host: String, forge: Forge, token: String): String? {
        if (token.isBlank()) {
            tokens.set(host, null)
            _state.update { it.copy(tokenHosts = tokens.hosts()) }
            return null
        }
        val api = ForgeApi.of(forge) ?: return str(R.string.error_no_api, host)
        return try {
            val user = withContext(Dispatchers.IO) {
                api.whoAmI(host, token.trim()).also { api.checkCanStar(host, token.trim(), forge) }
            }
            tokens.set(host, token, user)
            if (host != GITHUB && host !in RepoLink.KNOWN_GITLAB && host !in RepoLink.KNOWN_GITEA) setHostForge(host, forge)
            tokensChanged(host)
            null
        } catch (e: ForgeException) {
            when (e.kind) {
                ForgeException.Kind.BAD_TOKEN -> str(R.string.error_bad_token, host)
                // Not saved: say what the token is missing, for this kind of site
                ForgeException.Kind.NO_PERMISSION -> str(
                    when (forge) {
                        Forge.GITHUB -> R.string.error_no_permission_github
                        Forge.GITLAB -> R.string.error_no_permission_gitlab
                        else -> R.string.error_no_permission_gitea
                    },
                ) + "\n" + e.message
                else -> e.message
            }
        } catch (e: IOException) {
            str(R.string.error_network, host)
        } catch (e: Exception) {
            // The Keystore can fail on some phones
            e.message ?: e.toString()
        }
    }

    fun setHostForge(host: String, forge: Forge) {
        val m = settings.hostForges + (host to forge)
        settings.hostForges = m
        _state.update { it.copy(hostForges = m) }
    }

    /** Asks [host] which forge it runs. */
    suspend fun detectForge(host: String): Forge = withContext(Dispatchers.IO) { ForgeDetector.detect(host) }

    // ---- F-Droid repositories and Obtainium ----

    fun setRepoEnabled(address: String, enabled: Boolean) = saveRepos(_repos.value.map { if (it.address == address) it.copy(enabled = enabled) else it })

    fun addRepo(address: String, name: String) {
        val a = FdroidIndex.normalizeAddress(address)
        if (_repos.value.any { FdroidIndex.normalizeAddress(it.address) == a }) return
        saveRepos(_repos.value + FdroidRepo(a, name.ifBlank { RepoLink.parse(a)?.host ?: a }))
    }

    fun removeRepo(address: String) = saveRepos(_repos.value.filter { it.address != address })

    fun resetRepos() = saveRepos(FdroidRepo.DEFAULTS)

    private fun saveRepos(list: List<FdroidRepo>) {
        _repos.value = list
        repoStore.save(list)
    }

    fun obtainiumCount(): Int = store.obtainium().size

    fun importObtainium(uri: Uri) {
        viewModelScope.launch {
            val links = withContext(Dispatchers.IO) {
                runCatching {
                    ctx.contentResolver.openInputStream(uri)!!.use { Obtainium.parse(it.readBytes().toString(Charsets.UTF_8)) }
                }.getOrNull()
            }
            if (links == null) {
                say(str(R.string.obtainium_error))
                return@launch
            }
            withContext(Dispatchers.IO) { store.saveObtainium(links) }
            say(ctx.resources.getQuantityString(R.plurals.obtainium_imported, links.size, links.size))
            scan()
        }
    }

    companion object {
        @Volatile private var instance: StarModel? = null

        fun get(context: android.content.Context): StarModel = instance ?: synchronized(this) {
            instance ?: StarModel(context.applicationContext as Application).also { instance = it }
        }

        private const val GITHUB = "github.com"
        private const val GITLAB = "gitlab.com"
        private const val CODEBERG = "codeberg.org"
        const val DAY = 24 * 60 * 60 * 1000L
        private const val RATE_LIMIT_PAUSE = 15 * 60 * 1000L
        const val WEEK = 7 * DAY
        /** Between two apps' repositories: each is up to six small requests. */
        private const val DONATION_SEARCH_PAUSE = 2_000L
    }
}
