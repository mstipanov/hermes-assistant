package hr.sting.hermes.data

import java.text.Normalizer

/** What an `[opencode]` job thread is doing, as read from its own marker messages. */
enum class JobStatus { RUNNING, NEEDS_DECISION, DONE }

/** The wrapper's opening marker: written before the OpenCode process starts. */
private val RUNNING_MARKERS = listOf(
    "opencode izvrsava",
    "kodiranje izvrsava opencode",
    "opencode radi",
)

/**
 * The wrapper's closing markers. A failed run has no separate word in the app, so it joins
 * finished under „gotovo"; the log carries the failure itself.
 */
private val DONE_MARKERS = listOf(
    "opencode je zavrsio",
    "opencode je dobio odgovor",
    "opencode je primio odgovor",
    "opencode nije uspio",
    "odgovoreno je na opencode pitanje",
    "status: done",
    "status: failed",
)

/**
 * A parked run. The closing marker for a question carries both „završio" and the decision line,
 * so this is checked first. The DECISION line must start a line: a transcript can discuss the
 * marker („marker nit završava linijom `DECISION: …`") without being parked.
 */
private val DECISION_MARKERS = listOf(
    "pitanje koje ceka odgovor",
)

/**
 * Status of a job thread, with the `[opencode]` marker text winning over message age.
 *
 * A running OpenCode task writes nothing into its Hermes thread for as long as it works, so the
 * old rule (recent activity means running) flipped a live task to „gotovo". The wrapper's marker
 * messages are the truth instead: still executing means running however old the last message is,
 * and a closing marker means done (or parked on a question).
 *
 * Returns null for every thread that is not `[opencode]`; callers keep the old activity rule there.
 * When an `[opencode]` thread's text carries no marker, the old rule also applies unchanged.
 */
fun jobStatusFor(
    title: String,
    lastText: String?,
    endedAt: Double?,
    lastActivityAt: Double?,
    now: Double,
): JobStatus? {
    if (parseJobThreadTitle(title)?.engine != ENGINE_OPENCODE) return null
    val text = fold(lastText.orEmpty())
    return when {
        hasDecisionMarker(text) -> JobStatus.NEEDS_DECISION
        DONE_MARKERS.any { text.contains(it) } -> JobStatus.DONE
        RUNNING_MARKERS.any { text.contains(it) } -> JobStatus.RUNNING
        else -> legacyStatus(endedAt, lastActivityAt, now)
    }
}

private fun hasDecisionMarker(folded: String): Boolean =
    DECISION_MARKERS.any { folded.contains(it) } ||
        folded.lineSequence().any { it.trim().trim('`', '*', '_', '„', '“', '"').startsWith("decision:") }

/**
 * True when [text] carries one of the wrapper's markers.
 *
 * Used to pick the marker turn out of the last couple of messages: Hermes paraphrases the
 * wrapper's prompt in its reply („OpenCode izvodi posao"), so the deterministic user turn — not
 * the newest assistant sentence — is what identifies the state.
 */
fun hasJobMarker(text: String?): Boolean {
    val folded = fold(text.orEmpty())
    return hasDecisionMarker(folded) ||
        DONE_MARKERS.any { folded.contains(it) } ||
        RUNNING_MARKERS.any { folded.contains(it) }
}

/** The pre-existing rule: a closed or quiet thread is finished. */
private fun legacyStatus(endedAt: Double?, lastActivityAt: Double?, now: Double): JobStatus {
    val active = endedAt == null && lastActivityAt != null &&
        now - lastActivityAt <= SessionRow.ACTIVE_WINDOW_SECONDS
    return if (active) JobStatus.RUNNING else JobStatus.DONE
}

/** Lowercase without diacritics, so „izvršava" and the wrapper's ASCII form match the same marker. */
private fun fold(text: String): String =
    Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
        .replace(COMBINING_MARKS, "")

private val COMBINING_MARKS = Regex("\\p{Mn}+")
