package app.pocketnotes

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import java.time.LocalDate
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Larger drafts survive rotation only; the saved instance state has a hard size limit.
private const val MAX_SAVED_DRAFT = 100_000

class AppViewModel(app: Application, private val state: SavedStateHandle) : AndroidViewModel(app) {
    private val database = (app as PocketApp).database
    private val dao get() = database.items()

    var failed by mutableStateOf(false)
        private set
    var ready by mutableStateOf(false)
        private set
    var images by mutableStateOf(emptyList<ImageItem>())
        private set
    var links by mutableStateOf(emptyList<LinkItem>())
        private set
    var notes by mutableStateOf(emptyList<NoteItem>())
        private set

    var draft by mutableStateOf(state.get<Draft>("draft"))
        private set
    var importing by mutableStateOf(false)
        private set
    // Blocked until a restored new draft has been checked against the database.
    var saving by mutableStateOf(draft?.id == 0L)
        private set
    var message by mutableStateOf<String?>(null)

    private var viewingState by mutableStateOf(state.get<Long>("viewing"))
    var viewing: Long?
        get() = viewingState
        set(value) {
            viewingState = value
            state["viewing"] = value
        }

    private var importJob: Job? = null

    private val restored = draft

    private val opened = viewModelScope.async {
        try {
            withContext(Dispatchers.IO) { database.openHelper.writableDatabase }
            true
        } catch (e: Exception) {
            failed = true
            false
        }
    }

    init {
        viewModelScope.launch {
            if (!opened.await()) return@launch
            try {
                if (restored?.id == 0L) adoptSaved(restored)
                coroutineScope {
                    launch { dao.images().collect { images = it; ready = true } }
                    launch { dao.links().collect { links = it } }
                    launch { dao.notes().collect { notes = it } }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed = true
            }
        }
    }

    /**
     * The process can die after a save but before the cleared state is stored. If the restored
     * draft is already in the database, edit that row so saving again cannot duplicate it.
     */
    private suspend fun adoptSaved(draft: Draft) {
        val id = when (draft.kind) {
            Kind.IMAGE -> draft.file?.let { dao.findImage(it) }
            Kind.LINK -> dao.findLink(draft.key)
            Kind.NOTE -> dao.findNote(draft.key)
        }
        if (id != null) show(draft.copy(id = id))
        saving = false
    }

    /** Nothing is written or cleaned up unless the database opened and still works. */
    private suspend fun canWrite() = opened.await() && !failed

    private fun show(value: Draft?) {
        draft = value
        val fits = value != null && value.text.length + value.description.length <= MAX_SAVED_DRAFT
        state["draft"] = if (fits) value else null
        // Once handled, a share is not read again when the activity is recreated.
        state["shared"] = value == null || fits
    }

    fun edit(value: Draft) {
        if (!saving) show(value)
    }

    /** Opens the editor for an ACTION_SEND intent. Nothing is saved until the user taps Save. */
    fun receive(intent: Intent) {
        if (state.get<Boolean>("shared") == true || draft != null || importing) return
        if (intent.type?.startsWith("image/") == true) {
            val uri = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            if (uri != null) return openSharedImage(uri)
        } else {
            val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            if (!text.isNullOrBlank()) return openSharedText(text)
        }
        message = "There is nothing to save"
        state["shared"] = true
    }

    /** A large share is read again after process death, so its key is kept to recognize an earlier save. */
    private fun openSharedText(text: String) {
        val earlier = state.get<String>("key")
        val opening = sharedTextDraft(text).let { if (earlier == null) it else it.copy(key = earlier) }
        state["key"] = opening.key
        show(opening)
        if (earlier == null) return
        saving = true
        viewModelScope.launch {
            try {
                if (canWrite() && (dao.findNote(earlier) ?: dao.findLink(earlier)) != null) show(null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed = true
            } finally {
                saving = false
            }
        }
    }

    /** The file name is kept before copying, so a share read again after process death is recognized. */
    private fun openSharedImage(uri: Uri) {
        val name = state.get<String>("key") ?: UUID.randomUUID().toString()
        state["key"] = name
        addImage(uri, name)
    }

    fun addImage(uri: Uri) = addImage(uri, UUID.randomUUID().toString())

    private fun addImage(uri: Uri, name: String) {
        if (draft != null || importing || saving) return
        importing = true
        importJob = viewModelScope.launch {
            var copying = false
            try {
                if (canWrite()) {
                    if (dao.countImageFile(name) == 0) {
                        copying = true
                        importImage(getApplication(), uri, name)
                        show(Draft(Kind.IMAGE, file = name))
                    } else {
                        show(null) // Already saved.
                    }
                }
            } catch (e: CancellationException) {
                // A file that was not being copied may belong to a saved image.
                if (copying) {
                    withContext(NonCancellable + Dispatchers.IO) { imageFile(getApplication(), name).delete() }
                }
                throw e
            } catch (e: Exception) {
                message = "Couldn't add this image. It may be unreadable, over 50 MB, or storage is full."
                state["shared"] = true
            } catch (e: OutOfMemoryError) {
                message = "This image is too large to open"
                state["shared"] = true
            } finally {
                importing = false
            }
        }
    }

    fun cancel() {
        if (saving) return
        importJob?.cancel()
        val old = draft
        show(null)
        val file = old?.file
        if (old?.kind == Kind.IMAGE && old.id == 0L && file != null) {
            viewModelScope.launch {
                withContext(NonCancellable) {
                    // A restored draft may name a file that was already saved. If unsure, keep it.
                    try {
                        if (canWrite() && dao.countImageFile(file) == 0) {
                            withContext(Dispatchers.IO) { imageFile(getApplication(), file).delete() }
                        }
                    } catch (e: Exception) {
                        Unit
                    }
                }
            }
        }
    }

    fun save() {
        val current = draft ?: return
        if (saving) return
        problemWith(current)?.let {
            message = it
            return
        }
        saving = true
        viewModelScope.launch {
            try {
                if (!canWrite()) return@launch
                withContext(NonCancellable) { write(current) }
                show(null)
                Toast.makeText(getApplication(), "Saved", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                message = "Couldn't save. Your draft is kept."
            } finally {
                saving = false
            }
        }
    }

    private suspend fun write(draft: Draft) {
        val now = System.currentTimeMillis()
        val updated = when (draft.kind) {
            Kind.IMAGE -> {
                val file = checkNotNull(draft.file)
                if (draft.id != 0L) {
                    dao.updateImage(draft.id, draft.day)
                } else {
                    check(withContext(Dispatchers.IO) { imageFile(getApplication(), file).isFile })
                    dao.insert(ImageItem(createdAt = now, day = draft.day, file = file))
                    1
                }
            }
            Kind.LINK -> {
                val url = draft.text.trim()
                val description = draft.description.trim()
                if (draft.id != 0L) {
                    dao.updateLink(draft.id, url, description)
                } else {
                    val today = LocalDate.now().toString()
                    dao.insert(LinkItem(
                        createdAt = now, day = today, url = url, description = description, draftKey = draft.key,
                    ))
                    1
                }
            }
            Kind.NOTE ->
                if (draft.id != 0L) {
                    dao.updateNote(draft.id, draft.text)
                } else {
                    dao.insert(NoteItem(createdAt = now, body = draft.text, draftKey = draft.key))
                    1
                }
        }
        check(updated == 1) { "Item no longer exists" }
    }

    /** Deletes the saved item behind the open editor or viewer. */
    fun delete(kind: Kind, id: Long) {
        if (saving) return
        saving = true
        viewModelScope.launch {
            try {
                if (!canWrite()) return@launch
                withContext(NonCancellable) {
                    when (kind) {
                        Kind.IMAGE -> {
                            val file = images.firstOrNull { it.id == id }?.file
                            // Row first: a failure may leave an unused file but never a row without one.
                            if (dao.deleteImage(id) == 1 && file != null) {
                                withContext(Dispatchers.IO) { imageFile(getApplication(), file).delete() }
                            }
                        }
                        Kind.LINK -> dao.deleteLink(id)
                        Kind.NOTE -> dao.deleteNote(id)
                    }
                }
                show(null)
                viewing = null
            } catch (e: Exception) {
                message = "Couldn't delete"
            } finally {
                saving = false
            }
        }
    }
}
