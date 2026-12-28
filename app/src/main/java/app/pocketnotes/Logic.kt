package app.pocketnotes

import java.io.Serializable
import java.net.IDN
import java.net.URI
import java.net.URLDecoder
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.UUID

const val MAX_TEXT = 200_000

enum class Kind { IMAGE, LINK, NOTE }

/** An open editor. [id] is 0 for a new item. [text] is the note body or the link URL. */
data class Draft(
    val kind: Kind,
    val id: Long = 0,
    val text: String = "",
    val description: String = "",
    val day: String = LocalDate.now().toString(),
    val file: String? = null,
    val dirty: Boolean = false,
    val key: String = UUID.randomUUID().toString(),
) : Serializable

private val URL = Regex("""https?://([^/?#\\]+)([/?#].*)?""", RegexOption.IGNORE_CASE)
private val HOST_NAME = Regex("""[a-z0-9_-]+(\.[a-z0-9_-]+)*\.?""", RegexOption.IGNORE_CASE)
private val NUMERIC_END = Regex("""(^|\.)([0-9]+|0x[0-9a-f]*)\.?$""", RegexOption.IGNORE_CASE)
// No leading zeros: browsers read them as octal.
private val IPV4 = Regex("""((25[0-5]|2[0-4][0-9]|1[0-9][0-9]|[1-9]?[0-9])(\.|\.?$)){4}""")
private val MALFORMED = Regex("""[<>"]|%(?![0-9a-fA-F]{2})""")
private val HOST = Regex("""(\[[0-9a-f:.]+]|[^:\[\]<>"^`{|}]+)(:(\d{0,5}))?""", RegexOption.IGNORE_CASE)

/** Checks the ASCII form, so that look-alike digits and international names are judged as resolved. */
private fun isHostName(host: String): Boolean {
    val ascii = runCatching { IDN.toASCII(URLDecoder.decode(host, "UTF-8"), IDN.ALLOW_UNASSIGNED) }.getOrNull()
        ?: return false
    // A numeric last label can only be an IPv4 address.
    return ascii.removeSuffix(".").length <= 253 && HOST_NAME.matches(ascii) &&
        (!NUMERIC_END.containsMatchIn(ascii) || IPV4.matches(ascii))
}

fun isWebUrl(value: String): Boolean {
    if (value.any { it.isWhitespace() || it.isISOControl() }) return false
    if (MALFORMED.containsMatchIn(value)) return false
    val authority = URL.matchEntire(value)?.groupValues?.get(1) ?: return false
    val match = HOST.matchEntire(authority.substringAfterLast('@')) ?: return false
    val host = match.groupValues[1]
    val port = match.groupValues[3]
    val validHost =
        if (host.startsWith("[")) runCatching { URI("http://$host").host != null }.getOrDefault(false)
        else isHostName(host)
    return validHost && (port.isEmpty() || port.toInt() <= 65535)
}

/** Shared text that is a single web address becomes a link; anything else stays a note. */
fun sharedTextDraft(text: String): Draft {
    val trimmed = text.trim()
    return if (isWebUrl(trimmed)) Draft(Kind.LINK, text = trimmed) else Draft(Kind.NOTE, text = text)
}

/** Returns why the draft cannot be saved, or null. */
fun problemWith(draft: Draft): String? = when {
    draft.text.length + draft.description.length > MAX_TEXT -> "Text is too long"
    draft.kind == Kind.NOTE && draft.text.isBlank() -> "Note is empty"
    draft.kind == Kind.LINK && !isWebUrl(draft.text.trim()) -> "Enter a complete http:// or https:// address"
    else -> null
}

fun searchLinks(links: List<LinkItem>, query: String) = links.filter {
    it.url.contains(query, ignoreCase = true) || it.description.contains(query, ignoreCase = true)
}

fun searchNotes(notes: List<NoteItem>, query: String) =
    notes.filter { it.body.contains(query, ignoreCase = true) }

fun noteHeading(body: String) = body.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()

fun formatDay(day: String): String =
    LocalDate.parse(day).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
