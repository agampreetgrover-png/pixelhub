package com.agam.pixelhub.university

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.util.Log
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.time.LocalDate
import java.time.ZonedDateTime

/**
 * The Amizone connection: the saved login, the schedule, and one refresh at a time. A refresh runs
 * in [scope], so it finishes whoever started it; [arm] and [disarm] set the alarm for the next one.
 */
class UniversityRepository(
    context: Context,
    private val scope: CoroutineScope,
    private val store: UniversityStore,
    private val arm: (atMillis: Long) -> Unit,
    private val disarm: () -> Unit,
) : UniversitySource {
    private val appContext = context.applicationContext
    private val credentials = AmizoneCredentials(appContext)
    private val _state = MutableStateFlow(UniversityState())
    override val state: StateFlow<UniversityState> = _state.asStateFlow()

    /** Held while connecting, disconnecting, arming or starting a refresh; never while one runs. */
    private val lock = Mutex()

    /** The latest refresh, perhaps over. Guarded by [lock]. */
    private var run: Job? = null

    /** Whether the login screen is showing; null when [run] isn't the login screen's. */
    private var screenShown: (() -> Boolean)? = null

    private val loading = scope.launch {
        val userId = credentials.userId()
        val data = if (userId == null) UniversityData() else store.load()
        _state.value = UniversityState(loaded = true, userId = userId, data = data)
    }

    override fun connect(userId: String, password: String) {
        val id = userId.trim()
        if (id.isEmpty() || password.isEmpty()) return
        change {
            stopRun()
            // Saved under another ID, the data is another student's.
            val old = if (id == _state.value.userId) _state.value.data else UniversityData()
            val kept = old.copy(problem = loggedOut().toProblem())
            try {
                // Logged out first, so the new login is really tested.
                AmizoneBrowser.clearCookies()
                store.save(kept)
                _state.update { it.copy(data = kept) }
                credentials.save(id, password)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logFailure("Saving the Amizone login failed", e)
                record(SyncFailure(ProblemKind.OTHER, "PixelHub couldn't save the login on this phone").toProblem())
                return@change
            }
            _state.update { it.copy(userId = id) }
            forgetNote()
            armNext()
        }
    }

    override fun refresh() = change {
        if (_state.value.connected && activeRun() == null) {
            // Started at once rather than by a job, so that being offline shows at once too.
            startRefresh(fromJob = false)
            UniversityRefreshJob.hold(appContext)
        }
    }

    override fun openLogin(context: Context) {
        val intent = Intent(context, AmizoneLoginActivity::class.java)
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    override fun disconnect() = change {
        stopRun()
        disarm()
        UniversityRefreshJob.cancel(appContext)
        UniversityNotifier.cancel(appContext)
        // Each on its own: one that fails mustn't keep the rest from being deleted.
        attempt { credentials.clear() }
        attempt { store.clear() }
        attempt { AmizoneBrowser.clearAll(appContext) }
        _state.value = UniversityState(loaded = true)
    }

    /**
     * Puts the next refresh back into AlarmManager. If the last one armed has passed without
     * running (the phone was off), it also runs one now, however many were missed.
     */
    suspend fun rearm() {
        loading.join()
        lock.withLock {
            if (!_state.value.connected) return disarm()
            val due = credentials.armedFor
            armNext()
            if (due != null && due <= System.currentTimeMillis()) UniversityRefreshJob.schedule(appContext)
        }
    }

    /** The alarm went off: arm the next time first, then leave the work to a job. */
    suspend fun onRefreshDue() {
        loading.join()
        lock.withLock {
            if (!_state.value.connected) return disarm()
            armNext()
            UniversityRefreshJob.schedule(appContext)
        }
    }

    /**
     * One refresh for [UniversityRefreshJob]; returns when it is over, with true if Amizone couldn't
     * be reached. Cancelling it stops the refresh too, unless that was already running for someone else.
     */
    internal suspend fun refreshInJob(): Boolean {
        loading.join()
        var own: Job? = null
        val current = lock.withLock {
            activeRun() ?: if (_state.value.connected) startRefresh(fromJob = true).also { own = it } else null
        }
        try {
            current?.join()
        } catch (e: CancellationException) {
            own?.let { withContext(NonCancellable) { stoppedByAndroid(it) } }
            throw e
        }
        return _state.value.data.problem?.kind == ProblemKind.OFFLINE
    }

    /** Returns once no refresh is running, other than the login screen's. Starts and stops none. */
    internal suspend fun awaitRefresh() {
        while (true) {
            val current = lock.withLock { run?.takeIf { it.isActive && screenShown == null } } ?: return
            current.join()
        }
    }

    /**
     * The login screen's refresh, in a WebView the user can see ([show], null once it is gone) and
     * with no limit on the Cloudflare check. Takes the place of a running refresh, and the next
     * refresh takes its place if the user has left the screen. Returns how it ended, for a toast, or
     * null if it was stopped or there is no saved login.
     */
    internal suspend fun logInOnScreen(activity: ComponentActivity, show: (WebView?) -> Unit, status: (String) -> Unit): String? {
        loading.join()
        val own = lock.withLock {
            stopRun()
            if (!_state.value.connected) return null
            forgetNote()
            val shown = { activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) }
            launchRun(activity, fromJob = false, limitMs = AmizoneBrowser.NO_LIMIT, shown = shown, show = show) { onScreen(status) }
        }
        try {
            own.join()
        } catch (e: CancellationException) {
            own.cancel()
            throw e
        }
        if (own.isCancelled) return null
        return _state.value.data.problem?.message ?: "Amizone is up to date."
    }

    /** Runs [block] once the saved data is in, one change at a time and to its end. */
    private fun change(block: suspend () -> Unit) {
        scope.launch {
            loading.join()
            lock.withLock { block() }
        }
    }

    private suspend fun attempt(block: suspend () -> Unit) = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logFailure("Deleting part of the Amizone data failed", e)
    }

    private fun armNext() {
        val at = RefreshTimes.next(ZonedDateTime.now()).toInstant().toEpochMilli()
        credentials.armedFor = at
        arm(at)
    }

    /**
     * The refresh still going, if any. One already told to stop is waited for: it still has its
     * WebView. A login screen the user has left is stopped: it could wait for them forever.
     */
    private suspend fun activeRun(): Job? {
        val current = run ?: return null
        if (screenShown?.invoke() == false) current.cancel()
        if (current.isCancelled) current.join()
        return current.takeIf { it.isActive }
    }

    private suspend fun stopRun() {
        run?.cancelAndJoin()
        run = null
    }

    private suspend fun stoppedByAndroid(own: Job) {
        own.cancelAndJoin()
        if (!own.isCancelled) return // it had just finished
        lock.withLock {
            // Not when disconnecting, or a newer refresh, is what ended it.
            if (run === own) record(SyncProblem(ProblemKind.OTHER, "Android stopped the last refresh before it finished.", System.currentTimeMillis()))
        }
    }

    private fun startRefresh(fromJob: Boolean): Job = launchRun(appContext, fromJob, RUN_MS) { inBackground() }

    /** Opens a WebView, does [work] in it for at most [limitMs], records how it went and closes it. */
    private fun launchRun(
        context: Context,
        fromJob: Boolean,
        limitMs: Long,
        shown: (() -> Boolean)? = null,
        show: (WebView?) -> Unit = {},
        work: suspend Visit.() -> Unit,
    ): Job {
        screenShown = shown // before the launch, which starts at once
        return scope.launch { visit(context, fromJob, limitMs, show, work) }.also { run = it }
    }

    private suspend fun visit(
        context: Context,
        fromJob: Boolean,
        limitMs: Long,
        show: (WebView?) -> Unit,
        work: suspend Visit.() -> Unit,
    ) {
        setStep(SyncStep.OPENING)
        var browser: AmizoneBrowser? = null
        try {
            browser = AmizoneBrowser(context)
            show(browser.view)
            val visit = Visit(browser)
            val stoppedBy = try {
                val finished = withTimeoutOrNull(limitMs) {
                    visit.work()
                    true
                }
                if (finished == null) SyncFailure(ProblemKind.OFFLINE, "Amizone took too long to answer") else null
            } catch (e: SyncFailure) {
                e
            }
            val problem = visit.problem(stoppedBy)
            record(problem)
            notifyUser(problem, visit.gotIn, fromJob)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A missing or updating WebView package, for one.
            logFailure("Amizone refresh failed", e)
            record(SyncFailure(ProblemKind.OTHER, "PixelHub couldn't finish the last refresh").toProblem())
        } finally {
            withContext(NonCancellable) {
                browser?.let {
                    show(null)
                    it.close()
                    AmizoneBrowser.flushCookies()
                }
            }
            screenShown = null
            _state.update { it.copy(sync = SyncStatus.Idle) }
        }
    }

    /** Not for the login screen, which shows its own status: once left, it mustn't block "Refresh". */
    private fun setStep(step: SyncStep) {
        if (screenShown == null) _state.update { it.copy(sync = SyncStatus.Running(step)) }
    }

    /** Saves a part that was just read. Not cut short by a cancel, so the screens always match the file. */
    private suspend fun save(change: (UniversityData) -> UniversityData) = withContext(NonCancellable) {
        val data = change(_state.value.data)
        store.save(data)
        _state.update { it.copy(data = data) }
    }

    /** Shows [problem], or that there is none, even when it can't be written to the file. */
    private suspend fun record(problem: SyncProblem?) = withContext(NonCancellable) {
        val data = _state.value.data.copy(problem = problem)
        try {
            store.save(data)
        } catch (e: IOException) {
            logFailure("Saving the Amizone data failed", e)
        }
        _state.update { it.copy(data = data) }
    }

    /** Once per episode: after the first note, nothing more until the user answers it or a refresh gets in. */
    private fun notifyUser(problem: SyncProblem?, gotIn: Boolean, fromJob: Boolean) {
        if (problem?.kind == ProblemKind.NEEDS_USER) {
            if (fromJob && !credentials.needsUserNotified) credentials.needsUserNotified = UniversityNotifier.showNeedsUser(appContext)
        } else if (gotIn) {
            forgetNote()
        }
    }

    /** Takes the note down and lets the next one be posted. */
    private fun forgetNote() {
        credentials.needsUserNotified = false
        UniversityNotifier.cancel(appContext)
    }

    /** One visit to Amizone: on screen the login first, then both parts. */
    private inner class Visit(private val browser: AmizoneBrowser) {
        private val updated = mutableSetOf<SyncStep>()
        private val failures = mutableMapOf<SyncStep, SyncFailure>()

        val gotIn: Boolean get() = updated.isNotEmpty()

        suspend fun inBackground() {
            // Home's error page will do: the timetable can still be fetched from it.
            if (browser.open(AmizoneScripts.HOME_URL, errorPages = true).kind == PageKind.LOGIN) throw loggedOut()
            readBoth()
        }

        /** The same, but with the user there to log in. */
        suspend fun onScreen(status: (String) -> Unit) {
            status("Opening Amizone. If it shows a check, tap it.")
            var page = browser.open(AmizoneScripts.HOME_URL, challengeMs = AmizoneBrowser.NO_LIMIT)
            if (page.kind == PageKind.LOGIN) {
                page = browser.open(AmizoneScripts.LOGIN_URL, challengeMs = AmizoneBrowser.NO_LIMIT)
            }
            logInHere(page, status)
            status("Logged in. Reading your timetable and attendance…")
            AmizoneBrowser.flushCookies()
            readBoth()
        }

        /** Fills in the saved login and returns once the user has logged in with it, or with their own. */
        private suspend fun logInHere(first: PageState, status: (String) -> Unit) {
            var page = first
            var refused = false
            while (true) {
                if (page.kind == PageKind.IN) {
                    // Amizone has pages of its own for people who aren't logged in.
                    if (fetch(AmizoneScripts.HOME_PATH) != null) return
                    status("Go back to Amizone's login page to continue.")
                } else {
                    // Once refused, the saved password isn't offered again: repeating it could lock the account.
                    val password = if (refused) null else credentials.password()
                    val filled = browser.fill(_state.value.userId.orEmpty(), password)
                    status(
                        when {
                            refused -> "Amizone didn't accept that. Type your password again, and if it has changed, update it in Settings too."
                            !filled -> "Log in on the page below."
                            password == null -> "Type your password, then tap Login."
                            else -> "Your login is filled in. Once Cloudflare shows a tick, tap Login."
                        },
                    )
                }
                val before = page.kind
                page = nextPage()
                if (before == PageKind.LOGIN && page.kind == PageKind.LOGIN) refused = true
            }
        }

        private suspend fun nextPage() = browser.awaitPage(AmizoneBrowser.NO_LIMIT, AmizoneBrowser.NO_LIMIT)

        private suspend fun readBoth() {
            part(SyncStep.TIMETABLE) {
                val from = TimetableRules.weekStart(LocalDate.now())
                val until = from.plusDays(TimetableRules.DAYS)
                val text = read(SyncStep.TIMETABLE, "/Calendar/home/GetDiaryEvents?start=$from&end=$until")
                val classes = withContext(Dispatchers.Default) { AmizoneParser.timetable(text, from, until) }
                save { it.copy(timetable = TimetableData(classes, from, until, System.currentTimeMillis())) }
            }
            part(SyncStep.ATTENDANCE) {
                val html = read(SyncStep.ATTENDANCE, AmizoneScripts.HOME_PATH)
                val subjects = withContext(Dispatchers.Default) { AmizoneParser.attendance(html) }
                save { it.copy(attendance = AttendanceData(subjects, System.currentTimeMillis())) }
            }
        }

        /** Keeps one part's failure from stopping the other, unless the other would fail the same way. */
        private suspend fun part(step: SyncStep, work: suspend () -> Unit) {
            try {
                work()
                updated += step
            } catch (e: SyncFailure) {
                if (e.stops) throw e
                failures[step] = e
            } catch (_: UnreadablePageException) {
                failures[step] = SyncFailure(ProblemKind.UNREADABLE, "Amizone's page looks different", stops = false)
            } catch (e: IOException) {
                logFailure("Saving the Amizone data failed", e)
                failures[step] = SyncFailure(ProblemKind.OTHER, "PixelHub couldn't save it on this phone", stops = false)
            }
        }

        private suspend fun read(step: SyncStep, path: String): String {
            setStep(step)
            return fetch(path) ?: throw loggedOut()
        }

        /** The text at [path], or null when Amizone sends the login page instead. */
        private suspend fun fetch(path: String): String? {
            val page = browser.fetch(path)
            if (page.status == 0) throw SyncFailure(ProblemKind.OFFLINE, "PixelHub couldn't reach Amizone", stops = false)
            if (page.mitigated == "challenge") throw AmizoneBrowser.needsUser()
            if (withContext(Dispatchers.Default) { AmizoneParser.isLoginPage(page.text) }) return null
            if (page.status !in 200..299 || !AmizoneScripts.isAllowed(page.url)) throw AmizoneBrowser.siteError(stops = false)
            return page.text
        }

        /** How the visit went in one problem naming the part that is missing, or null if none is. */
        fun problem(stoppedBy: SyncFailure?): SyncProblem? {
            val timetable = SyncStep.TIMETABLE in updated
            val attendance = SyncStep.ATTENDANCE in updated
            if (timetable && attendance) return null
            val cause = stoppedBy ?: failures.values.first()
            val reason = when {
                timetable -> "The timetable was updated, but attendance wasn't: ${cause.reason}"
                attendance -> "Attendance was updated, but the timetable wasn't: ${cause.reason}"
                stoppedBy != null -> cause.reason
                else -> "The timetable and attendance weren't updated: ${cause.reason}"
            }
            return SyncFailure(cause.kind, reason).toProblem()
        }
    }

    /** PixelHub never logs in by itself: Amizone takes a login only from someone touching its page. */
    private fun loggedOut() =
        SyncFailure(ProblemKind.NEEDS_USER, "You're logged out of Amizone. Open the login page and tap Login")

    private fun SyncFailure.toProblem() = SyncProblem(kind, "$reason.", System.currentTimeMillis())

    /** Only the type: an exception's message can quote a page. */
    private fun logFailure(what: String, e: Exception) {
        Log.e("PixelHub", "$what: ${e.javaClass.simpleName}")
    }

    private companion object {
        /** An expedited job gets only a few minutes. */
        const val RUN_MS = 150_000L
    }
}
