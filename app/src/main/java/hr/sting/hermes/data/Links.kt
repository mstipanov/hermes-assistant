package hr.sting.hermes.data

/**
 * Link helpers shared by the transcript and the job rows.
 *
 * Two things need to agree on what a URL is: the chat bubble, which draws every http/https URL in a
 * message as a tappable link, and the „OpenCode ↗" chip, which picks the console URL out of a
 * thread's transcript. Both go through [httpLinks], so the chip can never point at something the
 * bubble would refuse to open.
 */

/** One URL inside a text, as a half-open range: `text.substring(start, end) == url`. */
data class LinkSpan(val start: Int, val end: Int, val url: String)

/**
 * http and https only. Anything else (`javascript:`, `mailto:`, `file:`, a bare `data:`) is left as
 * plain text: a message from the agent must not be able to launch an arbitrary scheme on a tap.
 * The character class stops at whitespace and at the punctuation that surrounds a link in prose.
 */
private val HTTP_URL = Regex("""https?://[^\s<>"`]+""", RegexOption.IGNORE_CASE)

/**
 * An OpenCode console URL by shape, not by host: `/server/<workspace token>/session/<session id>`.
 * Any self-hosted OpenCode matches this, and a stranger's console is on their own domain.
 */
private val OPENCODE_CONSOLE = Regex(
    """^https?://[^/]+/server/[A-Za-z0-9_=-]+/session/[A-Za-z0-9_\-]+$""",
    RegexOption.IGNORE_CASE,
)

/** Punctuation a sentence leaves on the end of a URL: „…-7cec." or „(…-7cec)". */
private const val TRAILING_PUNCTUATION = ".,;:!?»…'\""

/** Every http/https URL in [text], in the order it appears, trailing punctuation trimmed off. */
fun httpLinks(text: String): List<LinkSpan> {
    if (text.isEmpty()) return emptyList()
    val spans = mutableListOf<LinkSpan>()
    for (match in HTTP_URL.findAll(text)) {
        val url = trimUrlEnd(match.value)
        // „https://" alone is not a link: there has to be something to open.
        if (url.length <= "https://".length) continue
        spans += LinkSpan(match.range.first, match.range.first + url.length, url)
    }
    return spans
}

/**
 * The OpenCode console URL of a job thread — `<console host>/server/<workspace>/session/ses-job-…` —
 * which the `hermes-job` wrapper writes into its marker note. Matched by shape so it works against any
 * console host, not only the author's. Null when the transcript carries none yet: a thread that has not
 * been hydrated has no messages to read.
 */
fun openCodeConsoleUrl(text: String): String? =
    httpLinks(text).firstOrNull { span -> OPENCODE_CONSOLE.matches(span.url) }?.url

/** The first console URL among [messages]: the marker note arrives before the work it announces. */
fun openCodeConsoleUrl(messages: List<ChatMessage>): String? =
    messages.asSequence().mapNotNull { openCodeConsoleUrl(it.text) }.firstOrNull()

/**
 * [candidate] without the punctuation a sentence leaves on its tail. A closing bracket is kept when
 * it is balanced by an opening one inside the URL, so `…/wiki/Foo_(bar)` survives while
 * `(see …/session/ses-1)` loses its `)`.
 */
private fun trimUrlEnd(candidate: String): String {
    var end = candidate.length
    while (end > 0) {
        val last = candidate[end - 1]
        val bracket = last == ')' || last == ']' || last == '}'
        if (last in TRAILING_PUNCTUATION || (bracket && isUnbalanced(candidate, end))) {
            end--
        } else {
            break
        }
    }
    return candidate.substring(0, end)
}

/** True when the closing bracket at [end] has more closers than openers before it. */
private fun isUnbalanced(text: String, end: Int): Boolean {
    val close = text[end - 1]
    val open = when (close) {
        ')' -> '('
        ']' -> '['
        else -> '{'
    }
    var depth = 0
    for (index in 0 until end) {
        when (text[index]) {
            open -> depth++
            close -> depth--
        }
    }
    return depth < 0
}
