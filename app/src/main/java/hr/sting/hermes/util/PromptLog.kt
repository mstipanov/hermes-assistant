package hr.sting.hermes.util

import hr.sting.hermes.data.MessageOrigin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One `prompt.submit` this app sent: when, from which origin, and the first line of the text. */
data class SubmittedPrompt(
    val at: Long,
    val origin: MessageOrigin,
    val text: String,
)

/**
 * The last [MAX] prompts actually submitted to the gateway, newest last.
 *
 * It answers "where did that message come from?" from the phone itself: [AppLog] keeps client
 * events but not what was sent, and the gateway stores no provenance. Diagnostics only — the text
 * is the user's own prompt, never audio, tokens or credentials.
 */
object PromptLog {
    private const val MAX = 20
    private const val PREVIEW_CHARS = 100
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale("hr", "HR"))

    private val _entries = MutableStateFlow<List<SubmittedPrompt>>(emptyList())
    val entries: StateFlow<List<SubmittedPrompt>> = _entries.asStateFlow()

    fun record(origin: MessageOrigin, text: String) {
        val line = text.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().trim()
        val preview = if (line.length > PREVIEW_CHARS) line.take(PREVIEW_CHARS) + "…" else line
        _entries.update {
            (it + SubmittedPrompt(System.currentTimeMillis(), origin, preview)).takeLast(MAX)
        }
    }

    /** "21:14:07  typed  napiši test" — one line per submitted prompt, in the diagnostics screen. */
    fun line(entry: SubmittedPrompt): String =
        "${timeFormat.format(Date(entry.at))}  ${entry.origin.name.lowercase()}  ${entry.text}"

    fun clear() {
        _entries.value = emptyList()
    }
}
