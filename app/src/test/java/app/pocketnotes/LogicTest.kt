package app.pocketnotes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {
    @Test
    fun acceptsOnlyCompleteWebUrls() {
        listOf(
            "http://example.com",
            "HTTPS://Example.com/a?b=c&d=%20#e",
            "https://user:pass@host.example:8080/path",
            "http://localhost:3000",
            "http://192.168.0.255:8080/a",
            "http://127.0.0.1./",
            "https://my_host-1.example.com./",
            "https://123.example",
            "https://%65xample.com/",
            "https://%D0%BF%D1%80.example/",
            "https://☃.net/",
            "http://１.2.3.4/",
            "https://हि.example",
            "http://[::1]:80/",
            "http://[2001:db8::1]/a",
            "https://пример.рф/путь",
            "https://en.wikipedia.org/wiki/Foo_(bar)",
        ).forEach { assertTrue(it, isWebUrl(it)) }
        listOf(
            "",
            "example.com",
            "ftp://example.com",
            "https://",
            "https:///path",
            "https://?q=1",
            "https://exa mple.com",
            "https://example.com/a b",
            "https://example.com:99999",
            "https://example.com:abc",
            "see https://example.com",
            "https://...",
            "https://[:::]/",
            "https://[1.2]/",
            "http://256.256.256.256/",
            "http://1.2.3/",
            "http://1.2.3.4.5/",
            "http://1234/",
            "http://example.0x1/",
            "https://exa%20mple.com/",
            "https://a%2Fb.com/",
            "http://09.0.0.1/",
            "http://010.0.0.1/",
            "https://a..example",
            "https://" + "abcdefghi.".repeat(30) + "com",
            "https://a,b.example",
            "http://２５６.256.256.256/",
            "https://example.com/%ZZ",
            "https://example.com/100%",
            "https://example.com/<a>",
        ).forEach { assertFalse(it, isWebUrl(it)) }
    }

    @Test
    fun routesSharedText() {
        assertEquals(Kind.LINK, sharedTextDraft("  https://example.com/x \n").kind)
        assertEquals("https://example.com/x", sharedTextDraft("  https://example.com/x \n").text)
        assertEquals(Kind.NOTE, sharedTextDraft("Look: https://example.com").kind)
        assertEquals(Kind.NOTE, sharedTextDraft("https://a.com https://b.com").kind)
        assertEquals("  keep\nspacing  ", sharedTextDraft("  keep\nspacing  ").text)
    }

    @Test
    fun rejectsEmptyNotesAndInvalidLinks() {
        assertNotNull(problemWith(Draft(Kind.NOTE, text = " \n\t")))
        assertNotNull(problemWith(Draft(Kind.LINK, text = "example")))
        assertNotNull(problemWith(Draft(Kind.NOTE, text = "a".repeat(MAX_TEXT + 1))))
        assertNull(problemWith(Draft(Kind.LINK, text = " https://example.com ")))
        assertNull(problemWith(Draft(Kind.NOTE, text = "x")))
    }

    @Test
    fun searchesLiterallyIgnoringCase() {
        val notes = listOf("Hello World", "Привет, МИР! Ёж", "a.b*c [x] 100%").mapIndexed { i, body ->
            NoteItem(i.toLong(), 0, body)
        }
        assertEquals(listOf(0L), searchNotes(notes, "o w").map { it.id })
        assertEquals(listOf(1L), searchNotes(notes, "мир! ё").map { it.id })
        assertEquals(listOf(2L), searchNotes(notes, ".B*C [X] 100%").map { it.id })
        assertEquals(3, searchNotes(notes, "").size)
        assertEquals(0, searchNotes(notes, ".*").size)

        val links = listOf(LinkItem(1, 0, "2026-01-01", "https://example.com/Path?q=1", "Рецепт супа"))
        assertEquals(1, searchLinks(links, "PATH?Q").size)
        assertEquals(1, searchLinks(links, "СУП").size)
        assertEquals(0, searchLinks(links, "2026").size)
    }

    @Test
    fun usesFirstNonblankLineAsHeading() {
        assertEquals("Title", noteHeading("\n  \r\n  Title  \nbody"))
    }
}
