package com.agam.pixelhub.university

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AmizoneScriptsTest {
    private val awkward = "a\"b\\c\nd\r\te</script>f\u2028g\u2029h'i\${j}`k é ₹"

    @Test fun `a quoted string reads back as it was`() {
        assertEquals(awkward, Json.parseToJsonElement(AmizoneScripts.quote(awkward)).jsonPrimitive.content)
        assertEquals("\"\"", AmizoneScripts.quote(""))
    }

    @Test fun `nothing in a quoted string can end it`() {
        val inside = AmizoneScripts.quote(awkward).removeSurrounding("\"")
        assertFalse("unescaped quote", Regex("(?<!\\\\)(\\\\\\\\)*\"").containsMatchIn(inside))
        assertFalse("line break", inside.any { it in "\n\r\u2028\u2029" })
        assertFalse("closing tag", "</script" in inside)
        assertEquals("\"\\\\\"", AmizoneScripts.quote("\\"))
        assertEquals("\"\\\";alert(1)//\"", AmizoneScripts.quote("\";alert(1)//"))
    }

    @Test fun `fill embeds both values quoted`() {
        val script = AmizoneScripts.fill("demo-id", awkward)
        assertTrue("set(user, \"demo-id\");" in script)
        assertTrue("set(pass, ${AmizoneScripts.quote(awkward)});" in script)
    }

    @Test fun `fill without a password leaves that field alone`() {
        val script = AmizoneScripts.fill("demo-id", null)
        assertTrue("set(user, \"demo-id\");" in script)
        assertFalse("set(pass" in script)
    }

    @Test fun `filling never sends the form`() {
        // Amizone takes a login only from a real tap, so that is left to the user.
        val script = AmizoneScripts.fill("demo-id", "demo-password")
        listOf(".click(", ".submit(", "requestSubmit", "userActive").forEach { assertFalse(it, it in script) }
    }

    @Test fun `the filled form can be sent only once`() {
        // A second tap would reuse the Cloudflare token and look like a wrong password.
        assertTrue("if (sent && !sent.defaultPrevented)" in AmizoneScripts.fill("demo-id", "demo-password"))
    }

    @Test fun `a late answer can't pass for the next fetch's`() {
        val script = AmizoneScripts.fetch("/Home")
        assertTrue("var answer = window.pixelhubAnswer = { page: null };" in script)
        assertEquals("only the fetch's own place is filled", 2, Regex("\\banswer\\.page = ").findAll(script).count())
    }

    @Test fun `every script checks the origin before anything else`() {
        val scripts = listOf(
            AmizoneScripts.page, AmizoneScripts.fetched,
            AmizoneScripts.fill("demo-id", "demo-password"), AmizoneScripts.fetch("/Home"),
        )
        scripts.forEach {
            assertTrue(it.startsWith("(function () {\nif (location.origin !== 'https://s.amizone.net') return null;\n"))
        }
    }

    @Test fun `Amizone's own pages are allowed`() {
        listOf(
            AmizoneScripts.LOGIN_URL,
            AmizoneScripts.HOME_URL,
            "https://s.amizone.net",
            "https://s.amizone.net:443/Home",
            "https://s.amizone.net/?returnUrl=%2FHome|x y",
            "https://s.amizone.net/Home#tasks",
        ).forEach { assertTrue(it, AmizoneScripts.isAllowed(it)) }
    }

    @Test fun `everything else is not`() {
        listOf(
            "http://s.amizone.net/",
            "https://amizone.net/",
            "https://www.amizone.net/",
            "https://x.s.amizone.net/",
            "https://s.amizone.net.evil.example/",
            "https://evil.example/s.amizone.net",
            "https://evil.example/?https://s.amizone.net/",
            "https://s.amizone.net@evil.example/",
            "https://s.amizone.net:443@evil.example/",
            "https://evil.example@s.amizone.net/",
            "https://evil.example\\@s.amizone.net/",
            "https://s.amizone.net\\@evil.example/",
            "https://s.amizone.net:8443/",
            "https://s.amizone.net:80/",
            "https://s.amizone.net./",
            "https:///s.amizone.net/",
            "//s.amizone.net/",
            "javascript:alert(1)",
            "data:text/html,s.amizone.net",
            "file:///s.amizone.net",
            "about:blank",
            "",
        ).forEach { assertFalse(it, AmizoneScripts.isAllowed(it)) }
    }
}
