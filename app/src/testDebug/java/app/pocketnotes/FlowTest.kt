package app.pocketnotes

import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.geometry.Offset
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ActivityScenario
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FlowTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val dao get() = app.database.items()

    // Windows cannot delete an open file, so image loading must not run on background threads here.
    @OptIn(DelicateCoilApi::class)
    @Before
    fun loadImagesOnTheMainThread() =
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(app).coroutineContext(Dispatchers.Main).build())

    // Coroutines resume on the main looper, which Robolectric runs only when idled.
    private fun await(condition: () -> Boolean) = compose.waitUntil(5_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun launcher() = ActivityScenario.launch(MainActivity::class.java)

    private fun share(type: String, extras: Intent.() -> Unit) = ActivityScenario.launch<MainActivity>(
        Intent(app, MainActivity::class.java).setAction(Intent.ACTION_SEND).setType(type).apply(extras)
    )

    private fun waitForText(text: String) = await {
        compose.onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun waitForClose(scenario: ActivityScenario<MainActivity>) = await {
        var finishing = false
        scenario.onActivity { finishing = it.isFinishing }
        finishing
    }

    private fun click(text: String) = compose.onNodeWithText(text).performClick()

    @Test
    fun sharedTextIsNotSavedUntilSaveAndSurvivesRotation() {
        val scenario = share("text/plain") { putExtra(Intent.EXTRA_TEXT, "Shared thought") }
        waitForText("Shared thought")
        assertEquals(0, runBlocking { dao.notes().first().size })

        compose.onNodeWithTag("Note").performTextInput("My ")
        scenario.recreate()
        waitForText("My Shared thought")

        click("Save")
        waitForClose(scenario)
        assertEquals(listOf("My Shared thought"), runBlocking { dao.notes().first().map { it.body } })
    }

    /** Restores a draft whose row was committed but whose cleared state was lost with the process. */
    private fun restore(draft: Draft): AppViewModel {
        lateinit var model: AppViewModel
        launcher().onActivity { model = AppViewModel(app, SavedStateHandle(mapOf("draft" to draft))) }
        await { !model.saving }
        return model
    }

    @Test
    fun restoredSavedNoteIsUpdatedNotDuplicated() {
        runBlocking { dao.insert(NoteItem(createdAt = 5, body = "Once", draftKey = "mine")) }
        val model = restore(Draft(Kind.NOTE, text = "Once", key = "mine"))
        model.edit(model.draft!!.copy(text = "Once more"))
        model.save()
        await { model.draft == null }
        assertEquals(listOf("Once more"), runBlocking { dao.notes().first().map { it.body } })
    }

    @Test
    fun restoredUnsavedNoteDoesNotTakeOverAnIdenticalOne() {
        runBlocking { dao.insert(NoteItem(createdAt = 5, body = "Same")) }
        val model = restore(Draft(Kind.NOTE, text = "Same"))
        model.save()
        await { model.draft == null }
        assertEquals(2, runBlocking { dao.notes().first().size })
    }

    @Test
    fun restoredSavedImageKeepsADayCorrection() {
        runBlocking {
            importImage(app, gallery(png()), "saved")
            dao.insert(ImageItem(createdAt = 5, day = "2026-01-01", file = "saved"))
        }
        val model = restore(Draft(Kind.IMAGE, file = "saved", day = "2026-01-01"))
        model.edit(model.draft!!.copy(day = "2025-12-31"))
        model.save()
        await { model.draft == null }
        assertEquals("2025-12-31", runBlocking { dao.images().first().single().day })
    }

    @Test
    fun saveDuringStartupWritesNothingWhenTheDatabaseCannotOpen() {
        val file = app.getDatabasePath("pocket_notes.db")
        file.parentFile!!.mkdirs()
        val garbage = ByteArray(8192) { 7 }
        file.writeBytes(garbage)
        val scenario = share("text/plain") { putExtra(Intent.EXTRA_TEXT, "Lost?") }
        lateinit var model: AppViewModel
        scenario.onActivity {
            model = it.model
            model.save()
        }
        await { model.failed && !model.saving }
        assertEquals("Lost?", model.draft?.text)
        assertArrayEquals(garbage, file.readBytes())
    }

    @Test
    fun largeShareReadAgainIsNotOfferedAfterItWasSaved() {
        val text = "a".repeat(120_000)
        val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        runBlocking { dao.insert(NoteItem(createdAt = 5, body = text, draftKey = "saved")) }
        lateinit var saved: AppViewModel
        lateinit var unsaved: AppViewModel
        launcher().onActivity {
            saved = AppViewModel(app, SavedStateHandle(mapOf("key" to "saved"))).apply { receive(intent) }
            unsaved = AppViewModel(app, SavedStateHandle(mapOf("key" to "other"))).apply { receive(intent) }
        }
        await { !saved.saving && !unsaved.saving }
        assertEquals(null, saved.draft)
        assertEquals("other", unsaved.draft?.key)
    }

    @Test
    fun shareDeliveredToAnOpenScreenStartsItsOwn() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        controller.newIntent(
            Intent(app, MainActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain")
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(Intent.EXTRA_TEXT, "Later")
        )
        val started = shadowOf(controller.get()).nextStartedActivity
        assertEquals("Later", started.getStringExtra(Intent.EXTRA_TEXT))
        assertEquals(0, started.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP)
        assertEquals(null, controller.get().model.draft)
    }

    @Test
    fun imageShareReadAgainIsNotCopiedOrOfferedAfterItWasSaved() {
        val intent = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, gallery(png()))
        val interrupted = SavedStateHandle()
        lateinit var first: AppViewModel
        val screen = launcher()
        screen.onActivity { first = AppViewModel(app, interrupted).apply { receive(intent) } }
        // The name is known before the copy finishes, so an early state snapshot contains it.
        val name = interrupted.get<String>("key")!!
        await { first.draft != null }
        first.save()
        await { first.draft == null }

        lateinit var again: AppViewModel
        screen.onActivity {
            again = AppViewModel(app, SavedStateHandle(mapOf("key" to name))).apply { receive(intent) }
        }
        await { !again.importing }
        assertEquals(null, again.draft)
        assertEquals(listOf(name), storedImages())
        assertEquals(1, runBlocking { dao.images().first().size })
    }

    @Test
    fun sharedUrlBecomesLinkWithSaveDate() {
        val scenario = share("text/plain") { putExtra(Intent.EXTRA_TEXT, "https://example.com/page") }
        waitForText("Description (optional)")
        click("Save")
        waitForClose(scenario)
        val link = runBlocking { dao.links().first().single() }
        assertEquals("https://example.com/page", link.url)
        assertEquals("", link.description)
        assertEquals(LocalDate.now().toString(), link.day)
    }

    @Test
    fun sharedImageIsStoredPrivatelyOnce() {
        val source: Uri = gallery(png())
        val scenario = share("image/png") { putExtra(Intent.EXTRA_STREAM, source) }
        await { storedImages().size == 1 }
        waitForText("Save")
        scenario.recreate()
        waitForText("Save")
        scenario.onActivity {
            it.model.save()
            it.model.save()
        }
        waitForClose(scenario)
        val image = runBlocking { dao.images().first().single() }
        assertEquals(listOf(image.file), storedImages())
        assertEquals(LocalDate.now().toString(), image.day)
    }

    @Test
    fun cancelingSharedImageRemovesOnlyThePrivateCopy() {
        val scenario = share("image/png") { putExtra(Intent.EXTRA_STREAM, gallery(png())) }
        await { storedImages().size == 1 }
        waitForText("Cancel")
        click("Cancel")
        waitForClose(scenario)
        await { storedImages().isEmpty() }
        assertEquals(0, runBlocking { dao.images().first().size })
    }

    @Test
    fun unreadableShareReportsAndSavesNothing() {
        val scenario = share("image/png") { putExtra(Intent.EXTRA_STREAM, gallery(byteArrayOf(1, 2, 3))) }
        await {
            compose.onAllNodes(androidx.compose.ui.test.hasText("OK")).fetchSemanticsNodes().isNotEmpty()
        }
        click("OK")
        waitForClose(scenario)
        assertEquals(emptyList<String>(), storedImages())
    }

    @Test
    fun filtersViewsAndDeletesImages() {
        runBlocking {
            importImage(app, gallery(png()), "today")
            importImage(app, gallery(png()), "older")
            dao.insert(ImageItem(createdAt = 1, day = LocalDate.now().toString(), file = "today"))
            dao.insert(ImageItem(createdAt = 2, day = "2020-05-05", file = "older"))
        }
        launcher()
        val today = "Image from ${formatDay(LocalDate.now().toString())}"
        val older = "Image from ${formatDay("2020-05-05")}"
        await {
            compose.onAllNodes(androidx.compose.ui.test.hasContentDescription(older))
                .fetchSemanticsNodes().isNotEmpty()
        }
        click("Filter by day")
        click("OK")
        compose.onNodeWithContentDescription(today).assertIsDisplayed()
        compose.onNodeWithContentDescription(older).assertDoesNotExist()
        click("Clear")
        compose.onNodeWithContentDescription(older).performClick()
        compose.onNodeWithContentDescription("Image").performTouchInput {
            pinch(center - Offset(20f, 0f), center - Offset(80f, 0f), center + Offset(20f, 0f), center + Offset(80f, 0f))
        }
        click("Delete")
        compose.onNodeWithText("Delete this image?").assertIsDisplayed()
        compose.onAllNodes(androidx.compose.ui.test.hasText("Delete"))[1].performClick()
        await { storedImages() == listOf("today") }
        assertEquals(listOf("today"), runBlocking { dao.images().first().map { it.file } })
    }

    @Test
    fun addsSearchesEditsAndDeletesLinksAndNotes() {
        launcher()
        click("Links")
        click("Add link")
        compose.onNodeWithTag("URL").performTextInput("not a url")
        click("Save")
        waitForText("Enter a complete http:// or https:// address")
        click("OK")
        click("Cancel")
        click("Discard")
        click("Add link")
        compose.onNodeWithTag("URL").performTextInput("https://example.org/abc")
        compose.onNodeWithTag("Description (optional)").performTextInput("Суп")
        click("Save")
        waitForText("Суп")
        compose.onNodeWithTag("search").performTextInput("zzz")
        waitForText("No matches")
        click("Clear")
        click("Edit")
        compose.onNodeWithTag("Description (optional)").performTextInput("Горячий ")
        click("Save")
        waitForText("Горячий Суп")

        click("Notes")
        click("Add note")
        compose.onNodeWithTag("Note").performTextInput("Heading\nbody words")
        click("Save")
        waitForText("Heading")
        compose.onNodeWithTag("search").performTextInput("WORDS")
        waitForText("Heading")
        click("Heading")
        click("Delete")
        compose.onAllNodes(androidx.compose.ui.test.hasText("Delete"))[1].performClick()
        waitForText("No matches")
        assertEquals(0, runBlocking { dao.notes().first().size })
        assertEquals(1, runBlocking { dao.links().first().size })
    }
}
