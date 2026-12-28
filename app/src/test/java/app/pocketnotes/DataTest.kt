package app.pocketnotes

import java.io.IOException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DataTest {
    @Test
    fun importPreservesOriginalBytes() = runBlocking {
        val bytes = png()
        importImage(app, gallery(bytes), "a")
        assertArrayEquals(bytes, imageFile(app, "a").readBytes())
    }

    @Test
    fun failedImportsLeaveNothingAndKeepExistingImages() = runBlocking {
        importImage(app, gallery(png()), "kept")
        assertThrows(IOException::class.java) {
            runBlocking { importImage(app, gallery("not an image".toByteArray(), "2"), "bad") }
        }
        assertThrows(IOException::class.java) {
            runBlocking { importImage(app, gallery(png(), "3"), "big", limit = 10) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                importImage(app, android.net.Uri.fromFile(imageFile(app, "kept")), "private")
            }
        }
        assertEquals(listOf("kept"), storedImages())
    }

    @Test
    fun savedItemsSurviveReopeningAndKeepOrder() = runBlocking {
        app.database.items().run {
            insert(ImageItem(createdAt = 3, day = "2026-01-01", file = "old-day"))
            insert(ImageItem(createdAt = 1, day = "2026-02-01", file = "new-day"))
            insert(NoteItem(createdAt = 1, body = "первая"))
            val second = insert(NoteItem(createdAt = 2, body = "second"))
            insert(LinkItem(createdAt = 1, day = "2026-01-02", url = "https://a.example", description = "d"))
            updateNote(1, "edited")
            assertEquals(second, notes().first().first().id)
        }
        app.database.close()

        val reopened = PocketAppProbe().database.items()
        assertEquals(listOf("new-day", "old-day"), reopened.images().first().map { it.file })
        assertEquals(listOf("second", "edited"), reopened.notes().first().map { it.body })
        assertEquals(1L, reopened.notes().first().last().createdAt)
        assertEquals("2026-01-02", reopened.links().first().single().day)
    }

    @Test
    fun corruptDatabaseIsKept() {
        val file = app.getDatabasePath("pocket_notes.db")
        file.parentFile!!.mkdirs()
        val garbage = ByteArray(8192) { 7 }
        file.writeBytes(garbage)
        assertThrows(Exception::class.java) { app.database.openHelper.writableDatabase }
        assertArrayEquals(garbage, file.readBytes())
    }

    /** A second Application over the same files, as after a process restart. */
    private class PocketAppProbe {
        val database = PocketApp().also {
            val attach = android.content.ContextWrapper::class.java
                .getDeclaredMethod("attachBaseContext", android.content.Context::class.java)
            attach.isAccessible = true
            attach.invoke(it, app.baseContext)
        }.database
    }
}
