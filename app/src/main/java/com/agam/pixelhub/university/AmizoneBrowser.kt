package com.agam.pixelhub.university

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.coroutines.resume

/** LOGIN: the login form. CHALLENGE: Cloudflare's full-page check. IN: any other Amizone page. */
internal enum class PageKind { LOGIN, CHALLENGE, IN }

/** The page on top. [id] differs for every page loaded; [status] is its HTTP status, 0 if unknown. */
@Serializable
internal data class PageState(val id: Double, val ready: Boolean, val kind: PageKind, val status: Int)

/** An answer to the page's own fetch(). [status] is 0 when there was none. */
@Serializable
internal data class FetchedPage(
    val status: Int,
    val url: String = "",
    /** Cloudflare's cf-mitigated header: "challenge" when it answered instead of Amizone. */
    val mitigated: String? = null,
    val text: String = "",
)

/**
 * Why a refresh, or one part of it, failed. [reason] is for the user: it stands on its own and
 * after "attendance wasn't: ", with no full stop and no page contents. [stops] is true when the
 * rest of the refresh would fail the same way.
 */
internal class SyncFailure(val kind: ProblemKind, val reason: String, val stops: Boolean = true) : Exception(reason)

/**
 * Amizone in one WebView, as an ordinary browser: default user agent, and Cloudflare's check is
 * left to pass by itself or by the user's tap. Main thread only. [view] can be shown on screen;
 * otherwise it is laid out at the phone's size so the page has a viewport. Waits throw [SyncFailure].
 */
internal class AmizoneBrowser(context: Context) {
    val view = WebView(context)

    /** What went wrong since the last [open]; WebView reports it in callbacks, the waits below throw it. */
    private var failure: SyncFailure? = null
    private var httpError = false

    /** The page last returned by [awaitPage], which waits for a different one. */
    private var currentPage = 0.0

    init {
        setUp()
    }

    @SuppressLint("SetJavaScriptEnabled") // Amizone and Cloudflare's check need it; only Amizone's host opens.
    private fun setUp() {
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            loadWithOverviewMode = true
            useWideViewPort = true
        }
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            // Cloudflare's check runs in a third-party frame; its WebView guide asks for this.
            setAcceptThirdPartyCookies(view, true)
        }
        view.webViewClient = Client()
        view.webChromeClient = object : WebChromeClient() {
            /** Keeps what the page prints out of logcat. */
            override fun onConsoleMessage(message: ConsoleMessage): Boolean = true
        }
        val screen = view.resources.displayMetrics
        view.measure(
            View.MeasureSpec.makeMeasureSpec(screen.widthPixels, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(screen.heightPixels, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, screen.widthPixels, screen.heightPixels)
    }

    /** Loads [url] and waits for the page it ends on; [errorPages] as in [awaitPage]. */
    suspend fun open(url: String, challengeMs: Long = CHECK_MS, errorPages: Boolean = false): PageState {
        failure = null
        httpError = false
        view.loadUrl(url)
        return awaitPage(challengeMs = challengeMs, errorPages = errorPages)
    }

    /**
     * Waits for a page other than the last one returned: at most [pageMs] for it to load, and
     * [challengeMs] for Cloudflare's full-page check to clear by itself. Never returns a CHALLENGE,
     * and an HTTP error page only with [errorPages].
     */
    suspend fun awaitPage(pageMs: Long = PAGE_MS, challengeMs: Long = CHECK_MS, errorPages: Boolean = false): PageState {
        var waitingSince = SystemClock.elapsedRealtime()
        var challengedSince: Long? = null
        while (true) {
            failure?.let { throw it }
            val page = ask<PageState>(AmizoneScripts.page)?.takeIf { it.id != currentPage }
            val now = SystemClock.elapsedRealtime()
            if (page?.kind == PageKind.CHALLENGE) {
                val since = challengedSince ?: now.also { challengedSince = it }
                if (now - since > challengeMs) throw needsUser()
                waitingSince = now // the real page gets its own time to load
            } else if (page?.ready == true) {
                currentPage = page.id
                if (!errorPages && page.kind == PageKind.IN && page.status >= 400) throw siteError(stops = true)
                return page
            } else if (now - waitingSince > pageMs) {
                throw if (httpError) siteError(stops = true) else noAnswer()
            }
            delay(POLL_MS)
        }
    }

    /** Fills the login form on the current page; a null [password] fills only the ID. False if it isn't there. */
    suspend fun fill(userId: String, password: String?): Boolean =
        ask<String>(AmizoneScripts.fill(userId, password)) == AmizoneScripts.DONE

    /** Fetches [path] from inside the current page, with its session. */
    suspend fun fetch(path: String): FetchedPage {
        if (ask<String>(AmizoneScripts.fetch(path)) != AmizoneScripts.DONE) throw noAnswer()
        val start = SystemClock.elapsedRealtime()
        while (SystemClock.elapsedRealtime() - start <= PAGE_MS) {
            failure?.let { throw it }
            ask<FetchedPage>(AmizoneScripts.fetched)?.let { return it }
            delay(POLL_MS)
        }
        throw noAnswer(stops = false) // only this path may be slow
    }

    fun close() {
        (view.parent as? ViewGroup)?.removeView(view)
        view.stopLoading()
        view.destroy()
    }

    /** Runs [script] and decodes its answer; null for a JavaScript null, an error or no answer in time. */
    private suspend inline fun <reified T : Any> ask(script: String): T? {
        val answer = withTimeoutOrNull(SCRIPT_MS) {
            suspendCancellableCoroutine<String?> { waiting ->
                view.evaluateJavascript(script) { if (waiting.isActive) waiting.resume(it) }
            }
        } ?: return null
        // A whole Home page comes through here, so not on the main thread.
        return withContext(Dispatchers.Default) { json.decodeFromString<T?>(answer) }
    }

    private inner class Client : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            // Only the page itself is held to Amizone's host: Cloudflare's check runs in a frame.
            if (!request.isForMainFrame || AmizoneScripts.isAllowed(request.url.toString())) return false
            // A link the user tapped just doesn't open; Amizone itself leading away ends the refresh.
            if (!request.hasGesture()) failure = leftSite()
            return true
        }

        /** Form posts and some redirects never reach shouldOverrideUrlLoading. */
        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            if (AmizoneScripts.isAllowed(url)) return
            view.stopLoading()
            failure = failure ?: leftSite() // an error page can come through here too: keep its own reason
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) failure = SyncFailure(ProblemKind.OFFLINE, "PixelHub couldn't reach Amizone")
        }

        /** Not a failure yet: Cloudflare's check is a 403 that turns into the real page. */
        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
            if (request.isForMainFrame) httpError = true
        }

        /** Returning false would take the whole app down with the page. */
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            failure = SyncFailure(ProblemKind.OTHER, "Android closed Amizone's page before it finished")
            return true
        }

        private fun leftSite() = SyncFailure(ProblemKind.SITE_ERROR, "Amizone led to another website, which PixelHub doesn't open")
    }

    companion object {
        /** How long a page may take to load, and a fetch to answer. */
        const val PAGE_MS = 30_000L

        /** How long Cloudflare's check gets to pass by itself. */
        private const val CHECK_MS = 45_000L
        private const val POLL_MS = 400L
        private const val SCRIPT_MS = 10_000L
        private const val COOKIES_MS = 5_000L

        /** For waits on the user. */
        const val NO_LIMIT = Long.MAX_VALUE

        private val json = Json { ignoreUnknownKeys = true }

        fun needsUser() = SyncFailure(ProblemKind.NEEDS_USER, "Amizone's Cloudflare check needs a tap on its login page")
        fun siteError(stops: Boolean) = SyncFailure(ProblemKind.SITE_ERROR, "Amizone answered with an error page", stops)
        fun noAnswer(stops: Boolean = true) = SyncFailure(ProblemKind.OFFLINE, "Amizone didn't answer in time", stops)

        /** Writes the session to disk, so the next process finds it. */
        suspend fun flushCookies() = withContext(Dispatchers.IO) { CookieManager.getInstance().flush() }

        /** Logs out on this phone. Nothing else in PixelHub uses a WebView, so every cookie is Amizone's. */
        suspend fun clearCookies() {
            withTimeoutOrNull(COOKIES_MS) {
                suspendCancellableCoroutine<Unit> { waiting ->
                    CookieManager.getInstance().removeAllCookies { if (waiting.isActive) waiting.resume(Unit) }
                }
            }
            flushCookies()
        }

        /** Deletes everything the WebView keeps: cookies, page storage and its disk cache. */
        suspend fun clearAll(context: Context) {
            clearCookies()
            WebStorage.getInstance().deleteAllData()
            WebView(context).apply {
                clearCache(true)
                destroy()
            }
        }
    }
}
