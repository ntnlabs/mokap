package sk.ntnlabs.kyberia.work

import android.content.Context
import java.io.IOException
import java.time.LocalTime
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import sk.ntnlabs.kyberia.data.AuthRepository
import sk.ntnlabs.kyberia.data.BookmarksPage
import sk.ntnlabs.kyberia.data.BookmarksRepository
import sk.ntnlabs.kyberia.data.CheckEntry
import sk.ntnlabs.kyberia.data.CheckResult
import sk.ntnlabs.kyberia.data.CheckTrigger
import sk.ntnlabs.kyberia.data.DiagnosticsStore
import sk.ntnlabs.kyberia.data.KCatchUp
import sk.ntnlabs.kyberia.data.LatestPage
import sk.ntnlabs.kyberia.data.MailNews
import sk.ntnlabs.kyberia.data.MailRepository
import sk.ntnlabs.kyberia.data.NewsTracker
import sk.ntnlabs.kyberia.data.Nsfw
import sk.ntnlabs.kyberia.data.RefreshTimer
import sk.ntnlabs.kyberia.data.SessionExpiredException
import sk.ntnlabs.kyberia.data.SettingsStore
import sk.ntnlabs.kyberia.notify.Notifier
import sk.ntnlabs.kyberia.parse.MailCheck

/**
 * Jedna kontrola kyberie a notifikácie o novinkách. Mutex zabráni súbehu – kontroly v pozadí, strážcu aj obnovenia
 * v appke: inak by staršia stránka mohla prepísať novšiu a K či pošta by zazvonili dvakrát.
 */
class NewsChecker(
    private val context: Context,
    private val auth: AuthRepository,
    private val bookmarks: BookmarksRepository,
    private val mail: MailRepository,
    private val tracker: NewsTracker,
    private val settings: SettingsStore,
    private val diagnostics: DiagnosticsStore,
    private val latest: LatestPage,
    private val scheduler: CheckScheduler,
) {
    private val mutex = Mutex()

    /** Vráti false pri dočasnej chybe (treba skúsiť znova). */
    suspend fun run(trigger: CheckTrigger): Boolean = mutex.withLock {
        if (!auth.loggedIn.value) return true
        val current = settings.current
        // V tichom režime len strážca session: jedna požiadavka, aby kyberia po 2 h neodhlásila.
        // Bez notifikácií a bez posunu „videného“ – novinky z noci prídu po skončení tichého režimu.
        val quiet = current.isQuiet(LocalTime.now().hour)
        if (quiet && trigger != CheckTrigger.KEEPALIVE) return true
        val now = System.currentTimeMillis()

        // Otvorená appka stránku stiahla pred chvíľou (a novinky ukázala) – druhýkrát ju netreba; pošta je zvlášť.
        // Počíta sa len načítanie v appke: WorkManager nespúšťa presne, vlastné behy by si navzájom prekážali.
        val lastAppLoad = diagnostics.current.last
            ?.takeIf { it.trigger == CheckTrigger.APP && it.result == CheckResult.OK }
            ?.atMillis
        if (trigger == CheckTrigger.SCHEDULED &&
            RefreshTimer.recentlyLoaded(lastAppLoad, now, current.intervalMinutes * 60_000L)
        ) {
            if (current.notifyMail) checkMail()
            return true
        }

        val page = try {
            loadPage(quiet)
        } catch (e: SessionExpiredException) {
            diagnostics.record(CheckEntry(now, CheckResult.EXPIRED, trigger, e.detail))
            auth.sessionEnded()
            Notifier.sessionExpired(context, runCatching { NetworkProbe.dataSaverBlocks(context) }.getOrDefault(false))
            return true
        } catch (e: IOException) {
            // K chybe aj stav siete – offline telefón a sieť zakázaná Androidom vyzerajú rovnako („Unable to resolve host“).
            val network = runCatching { NetworkProbe.conditions(context).describe() }.getOrNull()
            val reason = e.message ?: e.javaClass.simpleName
            diagnostics.record(CheckEntry(now, CheckResult.ERROR, trigger, listOfNotNull(reason, network).joinToString(" · ")))
            return false
        }

        diagnostics.record(CheckEntry(now, CheckResult.OK, trigger))
        latest.publish(page, now)
        scheduler.touch()
        if (quiet) return true

        // Stav sa aktualizuje vždy, aby po zapnutí notifikácie neprišla stará záplava.
        val replies = tracker.updateReplies(page.replies, page.user.userId)
        val increases = tracker.updateBookmarks(page.bookmarks)
        val friends = tracker.updateFriends(page.friends)

        val shownReplies = Nsfw.replies(replies, current.hideNsfw)
        val shownIncreases = Nsfw.increases(increases, current.hideNsfw)
        if (current.notifyReplies && shownReplies.isNotEmpty()) Notifier.replies(context, shownReplies)
        if (current.notifyBookmarks && shownIncreases.isNotEmpty()) Notifier.bookmarks(context, shownIncreases)
        if (current.notifyFriends && friends.isNotEmpty()) Notifier.friendsOnline(context, friends)
        processK(page, now)
        // Pošta je jedna malá požiadavka navyše – len keď o ňu používateľ stojí.
        if (current.notifyMail) checkMail()
        true
    }

    /** /id/19/ pre obnovenie v appke – s dobiehaním a notifikáciami K ako kontrola v pozadí (záložka K nemá bodku). */
    suspend fun loadForApp(): BookmarksPage = mutex.withLock {
        val now = System.currentTimeMillis()
        val page = loadPage(quiet = settings.current.isQuiet(LocalTime.now().hour))
        processK(page, now)
        page
    }

    /**
     * /id/19/; po výpadku dlhšom ako hodina ([KCatchUp]) s blokom K za celý výpadok (ten istý POST ako „Za N h“, nie
     * požiadavka navyše), inak by K z noci (tichý režim, Doze) z hodinového bloku vypadli. V tichom režime nie.
     */
    private suspend fun loadPage(quiet: Boolean): BookmarksPage {
        val hours = if (quiet || !settings.current.notifyK) null else KCatchUp.hours(tracker.kCheckedAt, System.currentTimeMillis())
        return bookmarks.load(kHours = hours)
    }

    /**
     * K na tvoje príspevky – notifikácia pri každom náraste. V tichom režime nič (ani snímka), nočné K dobehne prvé
     * načítanie po ňom. [now] = čas pred požiadavkou, nech ďalšie dobiehanie siaha radšej ďalej ako kratšie.
     */
    private fun processK(page: BookmarksPage, now: Long) {
        val current = settings.current
        if (current.isQuiet(LocalTime.now().hour)) return
        val gains = Nsfw.kGains(tracker.updateK(page.myK, now), current.hideNsfw)
        if (current.notifyK && gains.isNotEmpty()) Notifier.k(context, gains)
    }

    /**
     * Pošta pri obnovení otvorenej appky – jedna malá požiadavka (pár bajtov), ak o poštu používateľ stojí. Hlavne aby
     * notifikácia zmizla hneď, keď si poštu prečítal na webe, a nie až pri ďalšej kontrole v pozadí. V tichom režime
     * nič nové nehlási, len opraví alebo zruší to, čo visí.
     */
    suspend fun syncMail(): Unit = mutex.withLock {
        val current = settings.current
        if (!current.notifyMail || !auth.loggedIn.value) return@withLock
        checkMail(notifyNew = !current.isQuiet(LocalTime.now().hour))
    }

    private suspend fun checkMail(notifyNew: Boolean = true) {
        val check = try {
            mail.check()
        } catch (e: IOException) {
            return
        }
        if (check !is MailCheck.Unread) return
        val previous = tracker.updateMail(check.count) ?: return // prvá kontrola len nastaví základ
        when {
            check.count == 0 -> Notifier.cancelMail(context) // prečítané na webe
            MailNews.added(previous, check.count) > 0 -> Notifier.mail(context, check.count, check.lastFrom, silent = !notifyNew)
            check.count < previous -> Notifier.mail(context, check.count, check.lastFrom, silent = true)
        }
    }
}
