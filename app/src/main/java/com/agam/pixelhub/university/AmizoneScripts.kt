package com.agam.pixelhub.university

import kotlinx.serialization.json.JsonPrimitive
import java.net.URI
import java.net.URISyntaxException

/**
 * The JavaScript PixelHub runs in Amizone's pages, and the check on where those pages may go.
 * Every script looks at location.origin itself: the page can change between two calls.
 */
internal object AmizoneScripts {
    private const val HOST = "s.amizone.net"
    const val ORIGIN = "https://$HOST"
    const val LOGIN_URL = "$ORIGIN/"
    const val HOME_PATH = "/Home"
    const val HOME_URL = ORIGIN + HOME_PATH

    /** What [fill] and [fetch] answer when they did their work; anything else says why not. */
    const val DONE = "done"

    /** True only for https on exactly Amizone's host and default port, with no user info. */
    fun isAllowed(url: String): Boolean {
        // The query and fragment can hold characters java.net.URI refuses, and don't change the host.
        val uri = try {
            URI(url.substringBefore('#').substringBefore('?'))
        } catch (_: URISyntaxException) {
            return false
        }
        return uri.scheme.equals("https", ignoreCase = true) &&
            uri.host.equals(HOST, ignoreCase = true) &&
            uri.rawUserInfo == null &&
            (uri.port == -1 || uri.port == 443)
    }

    /**
     * [PageState] of the document now on top, or null while it isn't Amizone's. A Cloudflare
     * full-page check defines _cf_chl_opt; its script's URL alone also appears on normal pages.
     */
    val page = onAmizone(
        """
        var nav = performance.getEntriesByType('navigation')[0];
        return {
          id: performance.timeOrigin,
          ready: document.readyState === 'complete',
          kind: document.getElementById('loginform') ? 'LOGIN' : window._cf_chl_opt ? 'CHALLENGE' : 'IN',
          status: (nav && nav.responseStatus) || 0
        };
        """,
    )

    /**
     * Fills the login form; a null [password] fills only the ID. The user taps "Login": Amizone takes
     * a login only from someone touching its page. The form can be sent only once, because a second
     * tap would send the same Cloudflare token again, which Amizone refuses as if the password were
     * wrong. A send the page itself stopped doesn't count.
     */
    fun fill(userId: String, password: String?): String = onAmizone(
        """
        var form = document.getElementById('loginform');
        if (!form) return 'no form';
        var user = form.querySelector('[name="_UserName"]');
        var pass = form.querySelector('[name="_Password"]');
        if (!user || !pass) return 'no fields';
        function set(field, value) {
          field.value = value;
          field.dispatchEvent(new Event('input', { bubbles: true }));
          field.dispatchEvent(new Event('change', { bubbles: true }));
        }
        set(user, ${quote(userId)});
        ${if (password != null) "set(pass, ${quote(password)});" else ""}
        window.addEventListener('submit', function (event) {
          if (event.target !== form) return;
          var sent = window.pixelhubSent;
          if (sent && !sent.defaultPrevented) {
            event.preventDefault();
            event.stopImmediatePropagation();
          } else {
            window.pixelhubSent = event;
          }
        }, true);
        return '$DONE';
        """,
    )

    /**
     * Starts fetching [path]; evaluateJavascript can't wait for it, so [fetched] is polled for the
     * answer. Each fetch has its own place for it, so one given up on can't answer for the next.
     */
    fun fetch(path: String): String = onAmizone(
        """
        var answer = window.pixelhubAnswer = { page: null };
        fetch(${quote(path)}, { credentials: 'same-origin' }).then(function (r) {
          return r.text().then(function (text) {
            answer.page = {
              status: r.status, url: r.url, mitigated: r.headers.get('cf-mitigated'), text: text
            };
          });
        }).catch(function () { answer.page = { status: 0 }; });
        return '$DONE';
        """,
    )

    /** The [FetchedPage] of the last [fetch], or null while it is still loading. */
    val fetched = onAmizone("return window.pixelhubAnswer ? window.pixelhubAnswer.page : null;")

    /** [text] as a JavaScript string literal. */
    fun quote(text: String): String = JsonPrimitive(text).toString()
        .replace("</", "<\\/")
        .replace("\u2028", "\\u2028")
        .replace("\u2029", "\\u2029")

    /** Runs [body] only on Amizone's own origin; anywhere else the script does nothing and gives null. */
    private fun onAmizone(body: String): String =
        "(function () {\nif (location.origin !== '$ORIGIN') return null;\n${body.trimIndent()}\n})()"
}
