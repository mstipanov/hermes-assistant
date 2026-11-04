package hr.sting.hermes.data

import java.text.Normalizer

/** What an `[opencode]` job thread is doing, as read from its own marker messages. */
enum class JobStatus { RUNNING, NEEDS_DECISION, DONE, FAILED }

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
 * The deterministic status the wrapper writes into the thread:
 * `[hermes-job status: running|done|failed|needs_decision]`.
 *
 * Unlike the marker prose below it is machine-written, so it stays true after the model has
 * paraphrased the wrapper's turn and after a DECISION line has been answered.
 */
private val STATUS_TOKEN = Regex("""\[hermes-job\s+status:\s*([a-z_]+)\s*]""")

/**
 * Status of a job thread, with the wrapper's own status token winning over everything else.
 *
 * A running OpenCode task writes nothing into its Hermes thread for as long as it works, so the
 * old rule (recent activity means running) flipped a live task to „gotovo". The wrapper repairs
 * that by writing the state itself; [lastMessages] is the thread's last few messages, oldest
 * first, because the wrapper's own message may sit above the model's reply. The newest token in
 * that window is the truth: still executing means running however old the last message is, a
 * closing token means done (or failed), and a needs_decision token means parked.
 *
 * Without a token the pre-existing marker rules apply unchanged: a DECISION line is red, an
 * execution marker is running, otherwise the old activity rule decides. An unknown word inside
 * the token is ignored rather than turned into a state.
 *
 * Returns null for every thread that is not `[opencode]`; callers keep the old activity rule there.
 */
fun jobStatusFor(
    title: String,
    lastMessages: List<String>,
    endedAt: Double?,
    lastActivityAt: Double?,
    now: Double,
): JobStatus? {
    if (parseJobThreadTitle(title)?.engine != ENGINE_OPENCODE) return null
    val folded = lastMessages.map(::fold)
    statusFromToken(folded)?.let { return it }
    return markerStatus(folded, endedAt, lastActivityAt, now)
}

/** Convenience for a caller that only holds the newest message. */
fun jobStatusFor(
    title: String,
    lastText: String?,
    endedAt: Double?,
    lastActivityAt: Double?,
    now: Double,
): JobStatus? = jobStatusFor(title, listOfNotNull(lastText), endedAt, lastActivityAt, now)

/**
 * The newest `[hermes-job status: …]` token in [folded] (oldest first), or null when there is
 * none. An unknown word is deliberately not mapped: the caller falls through to the old rules.
 */
private fun statusFromToken(folded: List<String>): JobStatus? {
    for (message in folded.asReversed()) {
        val word = STATUS_TOKEN.findAll(message).lastOrNull()?.groupValues?.get(1) ?: continue
        return when (word) {
            "running" -> JobStatus.RUNNING
            "done" -> JobStatus.DONE
            "failed" -> JobStatus.FAILED
            "needs_decision" -> JobStatus.NEEDS_DECISION
            else -> null
        }
    }
    return null
}

/**
 * The pre-token rules, applied per message from newest to oldest.
 *
 * Searching the whole window as one blob let an old DECISION line outlive the closing markers
 * below it, so a finished thread stayed red forever. The newest message that carries a marker
 * is the truth: its decision check comes first because a parked run's closing marker carries
 * both a decision and „završio". A marker-carrying message that matches none of the three
 * states is skipped, and only a window with no markers at all falls back to the activity rule.
 */
private fun markerStatus(
    folded: List<String>,
    endedAt: Double?,
    lastActivityAt: Double?,
    now: Double,
): JobStatus {
    for (message in folded.asReversed()) {
        val status = markerMessageStatus(message)
        if (status != null) return status
    }
    return legacyStatus(endedAt, lastActivityAt, now)
}

/** The status one message states, or null when it carries no marker we understand. */
private fun markerMessageStatus(folded: String): JobStatus? = when {
    hasDecisionMarker(folded) -> JobStatus.NEEDS_DECISION
    DONE_MARKERS.any { folded.contains(it) } -> JobStatus.DONE
    RUNNING_MARKERS.any { folded.contains(it) } -> JobStatus.RUNNING
    else -> null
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
        RUNNING_MARKERS.any { folded.contains(it) } ||
        STATUS_TOKEN.containsMatchIn(folded)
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
