package app.pocketnotes

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.maxBitmapSize
import coil3.size.Size
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@Composable
fun App(model: AppViewModel, shared: Boolean, finish: () -> Unit) {
    val done = shared && model.ready && !model.importing && model.draft == null && model.message == null
    LaunchedEffect(done) { if (done) finish() }
    val home = rememberSaveableStateHolder()

    Surface(Modifier.fillMaxSize()) {
        Box(Modifier.safeDrawingPadding().imePadding()) {
            val draft = model.draft
            val viewed = model.images.firstOrNull { it.id == model.viewing }
            when {
                model.failed -> Text(
                    "Pocket Notes cannot open your data. Nothing was deleted. " +
                        "Do not uninstall the app or clear its storage.",
                    Modifier.padding(24.dp),
                )
                draft != null -> Editor(model, draft)
                model.importing -> {
                    BackHandler { model.cancel() }
                    Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        TextButton(model::cancel) { Text("Cancel") }
                    }
                }
                shared -> Unit
                viewed != null -> Viewer(model, viewed)
                else -> home.SaveableStateProvider("home") { Home(model) }
            }
        }
        model.message?.let {
            AlertDialog(
                onDismissRequest = { model.message = null },
                confirmButton = { TextButton({ model.message = null }) { Text("OK") } },
                text = { Text(it) },
            )
        }
    }
}

@Composable
private fun Home(model: AppViewModel) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var day by rememberSaveable { mutableStateOf<String?>(null) }
    var linkQuery by rememberSaveable { mutableStateOf("") }
    var noteQuery by rememberSaveable { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { it?.let(model::addImage) }

    Box(Modifier.fillMaxSize()) {
        Column {
            PrimaryTabRow(tab) {
                listOf("Images", "Links", "Notes").forEachIndexed { index, title ->
                    Tab(tab == index, { tab = index }, text = { Text(title) })
                }
            }
            when (tab) {
                0 -> Images(model, day) { day = it }
                1 -> Links(model, linkQuery) { linkQuery = it }
                else -> Notes(model, noteQuery) { noteQuery = it }
            }
        }
        ExtendedFloatingActionButton(
            onClick = {
                when (tab) {
                    0 -> picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
                    1 -> model.edit(Draft(Kind.LINK))
                    else -> model.edit(Draft(Kind.NOTE))
                }
            },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        ) {
            Text(listOf("Add image", "Add link", "Add note")[tab])
        }
    }
}

private val listPadding = PaddingValues(start = 12.dp, top = 4.dp, end = 12.dp, bottom = 96.dp)

@Composable
private fun Images(model: AppViewModel, day: String?, onDay: (String?) -> Unit) {
    val context = LocalContext.current
    var picking by rememberSaveable { mutableStateOf(false) }
    val shown = if (day == null) model.images else model.images.filter { it.day == day }
    val placeholder = ColorPainter(MaterialTheme.colorScheme.surfaceVariant)

    Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
        OutlinedButton({ picking = true }) { Text(day?.let(::formatDay) ?: "Filter by day") }
        if (day != null) TextButton({ onDay(null) }) { Text("Clear") }
    }
    if (picking) DayPicker(day, onPick = onDay, onDismiss = { picking = false })
    if (shown.isEmpty()) Empty(if (day == null) "No images yet" else "No images on this day")
    LazyVerticalGrid(
        GridCells.Adaptive(110.dp),
        contentPadding = listPadding,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items(shown, key = { it.id }) { image ->
            AsyncImage(
                model = imageFile(context, image.file),
                contentDescription = "Image from ${formatDay(image.day)}",
                contentScale = ContentScale.Crop,
                placeholder = placeholder,
                error = placeholder,
                modifier = Modifier.aspectRatio(1f).clickable { model.viewing = image.id },
            )
        }
    }
}

@Composable
private fun Links(model: AppViewModel, query: String, onQuery: (String) -> Unit) {
    val context = LocalContext.current
    val shown = searchLinks(model.links, query)

    Search(query, onQuery)
    if (shown.isEmpty()) Empty(if (query.isEmpty()) "No links yet" else "No matches")
    LazyColumn(contentPadding = listPadding, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(shown, key = { it.id }) { link ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(start = 12.dp, top = 12.dp, end = 12.dp)) {
                    Text(
                        link.description.ifEmpty { formatDay(link.day) },
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(link.url, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    Row {
                        TextButton({ copy(context, link.url) }) { Text("Copy") }
                        TextButton({
                            if (!open(context, link.url)) model.message = "No app can open this link"
                        }) { Text("Open") }
                        TextButton({
                            model.edit(Draft(Kind.LINK, link.id, link.url, link.description, link.day))
                        }) { Text("Edit") }
                    }
                }
            }
        }
    }
}

@Composable
private fun Notes(model: AppViewModel, query: String, onQuery: (String) -> Unit) {
    val shown = searchNotes(model.notes, query)

    Search(query, onQuery)
    if (shown.isEmpty()) Empty(if (query.isEmpty()) "No notes yet" else "No matches")
    LazyColumn(contentPadding = listPadding, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(shown, key = { it.id }) { note ->
            Card(
                onClick = { model.edit(Draft(Kind.NOTE, note.id, note.body)) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    noteHeading(note.body),
                    Modifier.padding(16.dp),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun Search(query: String, onQuery: (String) -> Unit) {
    OutlinedTextField(
        query,
        onQuery,
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).testTag("search"),
        label = { Text("Search") },
        singleLine = true,
        trailingIcon = { if (query.isNotEmpty()) TextButton({ onQuery("") }) { Text("Clear") } },
    )
}

@Composable
private fun Empty(text: String) = Text(text, Modifier.padding(16.dp))

@Composable
private fun ColumnScope.Field(
    label: String,
    value: String,
    readOnly: Boolean,
    modifier: Modifier = Modifier,
    onChange: (String) -> Unit,
) = OutlinedTextField(
    value,
    onChange,
    modifier.fillMaxWidth().testTag(label),
    readOnly = readOnly,
    label = { Text(label) },
)

@Composable
private fun Editor(model: AppViewModel, draft: Draft) {
    val context = LocalContext.current
    var discarding by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val saving = model.saving
    val leave = { if (draft.dirty) discarding = true else model.cancel() }
    BackHandler { if (!saving) leave() }

    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(leave, enabled = !saving) { Text("Cancel") }
            Box(Modifier.weight(1f))
            if (draft.id != 0L && draft.kind != Kind.IMAGE) {
                TextButton({ deleting = true }, enabled = !saving) { Text("Delete") }
            }
            Button(model::save, enabled = !saving) { Text("Save") }
        }
        fun change(value: Draft) = model.edit(value.copy(dirty = true))
        when (draft.kind) {
            Kind.IMAGE -> {
                OutlinedButton({ picking = true }, enabled = !saving) { Text(formatDay(draft.day)) }
                AsyncImage(
                    model = imageFile(context, draft.file.orEmpty()),
                    contentDescription = "Preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }
            Kind.LINK -> Column(Modifier.verticalScroll(rememberScrollState())) {
                Field("URL", draft.text, saving) { change(draft.copy(text = it)) }
                Field("Description (optional)", draft.description, saving) {
                    change(draft.copy(description = it))
                }
            }
            Kind.NOTE -> Field("Note", draft.text, saving, Modifier.weight(1f)) {
                change(draft.copy(text = it))
            }
        }
    }

    if (picking) {
        DayPicker(
            draft.day,
            onPick = { model.edit(draft.copy(day = it, dirty = true)) },
            onDismiss = { picking = false },
        )
    }
    if (discarding) {
        Confirm("Discard changes?", "Discard", { discarding = false }) { model.cancel() }
    }
    if (deleting) {
        Confirm("Delete this item?", "Delete", { deleting = false }) { model.delete(draft.kind, draft.id) }
    }
}

@Composable
private fun Viewer(model: AppViewModel, image: ImageItem) {
    val context = LocalContext.current
    var deleting by rememberSaveable { mutableStateOf(false) }
    var scale by remember(image.id) { mutableFloatStateOf(1f) }
    var offset by remember(image.id) { mutableStateOf(Offset.Zero) }
    val request = remember(image.file) {
        // Keeps tall screenshots readable while staying under Android's drawable bitmap limit.
        ImageRequest.Builder(context)
            .data(imageFile(context, image.file))
            .size(Size.ORIGINAL)
            .maxBitmapSize(Size(2560, 8192))
            .build()
    }
    val busy = model.saving
    BackHandler { if (!busy) model.viewing = null }

    Column(Modifier.fillMaxSize()) {
        Row {
            TextButton({ model.viewing = null }, enabled = !busy) { Text("Back") }
            Box(Modifier.weight(1f))
            TextButton(
                { model.edit(Draft(Kind.IMAGE, image.id, day = image.day, file = image.file)) },
                enabled = !busy,
            ) { Text("Edit date") }
            TextButton({ deleting = true }, enabled = !busy) { Text("Delete") }
        }
        Text(formatDay(image.day), Modifier.padding(horizontal = 12.dp))
        Box(
            Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.surface).clipToBounds()
                .pointerInput(image.id) {
                    detectTransformGestures { centroid, pan, zoom, _ ->
                        val next = (scale * zoom).coerceIn(1f, 10f)
                        val focus = centroid - Offset(size.width / 2f, size.height / 2f)
                        val moved = (offset - focus) * (next / scale) + focus + pan
                        val maxX = size.width * (next - 1) / 2
                        val maxY = size.height * (next - 1) / 2
                        offset = Offset(moved.x.coerceIn(-maxX, maxX), moved.y.coerceIn(-maxY, maxY))
                        scale = next
                    }
                }
        ) {
            AsyncImage(
                model = request,
                contentDescription = "Image",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
            )
        }
    }
    if (deleting) {
        Confirm("Delete this image?", "Delete", { deleting = false }) { model.delete(Kind.IMAGE, image.id) }
    }
}

@Composable
private fun Confirm(question: String, action: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton({
                onDismiss()
                onConfirm()
            }) { Text(action) }
        },
        dismissButton = { TextButton(onDismiss) { Text("Keep") } },
        text = { Text(question) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DayPicker(day: String?, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    // The Material picker works in UTC midnights; convert without applying the device time zone.
    val initial = day?.let { LocalDate.parse(it) } ?: LocalDate.now()
    val state = rememberDatePickerState(initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton({
                state.selectedDateMillis?.let {
                    onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString())
                }
                onDismiss()
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    ) {
        DatePicker(state, Modifier.verticalScroll(rememberScrollState()))
    }
}

private fun copy(context: Context, url: String) {
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Link", url))
    // Android 13 and later confirm a copy themselves.
    if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
}

private fun open(context: Context, url: String): Boolean = try {
    context.startActivity(
        Intent(Intent.ACTION_VIEW, Uri.parse(url).normalizeScheme()).addCategory(Intent.CATEGORY_BROWSABLE)
    )
    true
} catch (e: Exception) {
    false
}
