package hr.sting.hermes.data

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Threads created before the wrapper wrote `[hermes-job status: …]` must decide from their newest
 * marker message, not from a blob that also contains an already-answered question.
 */
class JobStatusWindowTest {

    private val now = 1_793_652_600.0
    private val longAgo = now - 6 * 60 * 60.0

    private fun statusOf(vararg messages: String, endedAt: Double? = longAgo): JobStatus? =
        jobStatusFor(
            title = "⚙ BojaTest2 · pitanje [opencode]",
            lastMessages = messages.toList(),
            endedAt = endedAt,
            lastActivityAt = longAgo,
            now = now,
        )

    @Test
    fun `an answered question is done even though an older message carries the decision`() {
        val status = statusOf(
            "Marker nit: OpenCode je zavrsio (status: needs_decision, 4s, exit 0)…\n" +
                "DECISION: OpenCode pita: crvena ili plava?",
            "OpenCode je zavrsio u 4 sekunde (exit 0), ali je zastao.",
            "Marker nit: odgovoreno je na OpenCode pitanje (status: done)…",
            "OpenCode je dobio odgovor na pitanje o boji i sesija je zavrsena sa statusom done.",
        )

        assertEquals(JobStatus.DONE, status)
    }

    @Test
    fun `a genuine park stays parked even when an older message says the run is executing`() {
        val status = statusOf(
            "Marker nit: kodiranje izvrsava OpenCode, ne ti.",
            "OpenCode radi na zadatku.",
            "Marker nit: OpenCode je zavrsio (status: needs_decision, 4s, exit 0)…",
            "OpenCode je zavrsio, ali ceka odgovor.\nDECISION: crvena ili plava?",
        )

        assertEquals(JobStatus.NEEDS_DECISION, status)
    }

    @Test
    fun `an answered job without a token is done`() {
        val status = statusOf(
            "OpenCode je zavrsio, ali ceka odgovor.\nDECISION: crvena ili plava?",
            "Odgovoreno je na OpenCode pitanje (status: done).",
            "OpenCode je dobio odgovor i sesija je zavrsena.",
        )

        assertEquals(JobStatus.DONE, status)
    }

    @Test
    fun `a live run with only the opening marker is running however old the activity is`() {
        val status = statusOf(
            "Marker nit: kodiranje izvrsava OpenCode, ne ti.",
            endedAt = null,
        )

        assertEquals(JobStatus.RUNNING, status)
    }

    @Test
    fun `a thread without markers keeps the activity rule`() {
        val old = jobStatusFor(
            title = "⚙ BojaTest2 · pitanje [opencode]",
            lastMessages = listOf("Neka obicna poruka.", "I jos jedna."),
            endedAt = longAgo,
            lastActivityAt = longAgo,
            now = now,
        )
        val fresh = jobStatusFor(
            title = "⚙ BojaTest2 · pitanje [opencode]",
            lastMessages = listOf("Neka obicna poruka.", "I jos jedna."),
            endedAt = null,
            lastActivityAt = now - 30,
            now = now,
        )

        assertEquals(JobStatus.DONE, old)
        assertEquals(JobStatus.RUNNING, fresh)
    }

    @Test
    fun `the token still beats every prose rule`() {
        val status = statusOf(
            "[hermes-job status: done]",
            "OpenCode je zavrsio, ali ceka odgovor.\nDECISION: crvena ili plava?",
        )

        assertEquals(JobStatus.DONE, status)
    }
}
