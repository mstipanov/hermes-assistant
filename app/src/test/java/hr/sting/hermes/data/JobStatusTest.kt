package hr.sting.hermes.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The marker rule that keeps a silent OpenCode run marked „radi".
 *
 * The wrapper's thread is closed (ended_at set) as soon as the opening marker turn finishes, and
 * nothing is written while OpenCode works, so every activity-based rule says „gotovo" after a few
 * minutes. The marker text is the only truth until the closing turn lands.
 */
class JobStatusTest {

    private val now = 1_793_652_600.0
    private val longAgo = now - 6 * 60 * 60.0

    @Test
    fun `still executing is running however old the last activity is`() {
        val status = jobStatusFor(
            title = "⚙ Tetris · razvoj [opencode]",
            lastText = "Razumijem — OpenCode izvršava kod u sesiji ses-job-1, a ja ne diram ništa.",
            endedAt = longAgo,
            lastActivityAt = longAgo,
            now = now,
        )

        assertEquals(JobStatus.RUNNING, status)
    }

    @Test
    fun `the wrapper's ascii opening marker also means running`() {
        val status = jobStatusFor(
            title = "⚙ Tetris · razvoj [opencode]",
            lastText = "Marker nit: kodiranje izvrsava OpenCode, ne ti.",
            endedAt = longAgo,
            lastActivityAt = longAgo,
            now = now,
        )

        assertEquals(JobStatus.RUNNING, status)
    }

    @Test
    fun `a finished marker means done`() {
        val status = jobStatusFor(
            title = "⚙ Tetris · razvoj [opencode]",
            lastText = "OpenCode je završio u 614 s (exit 0) i sve provjere su prošle.",
            endedAt = longAgo,
            lastActivityAt = longAgo,
            now = now,
        )

        assertEquals(JobStatus.DONE, status)
    }

    @Test
    fun `a failed marker is finished too`() {
        val status = jobStatusFor(
            title = "⚙ Tetris · razvoj [opencode]",
            lastText = "OpenCode je završio (status: failed, 12s, exit 1).",
            endedAt = longAgo,
            lastActivityAt = longAgo,
            now = now,
        )

        assertEquals(JobStatus.DONE, status)
    }

    @Test
    fun `a decision marker parks the job`() {
        val status = jobStatusFor(
            title = "⚙ Tetris · razvoj [opencode]",
            lastText = "OpenCode je završio, ali čeka odgovor.\nDECISION: OpenCode pita: crvena ili plava?",
            endedAt = longAgo,
            lastActivityAt = longAgo,
            now = now,
        )

        assertEquals(JobStatus.NEEDS_DECISION, status)
    }

    @Test
    fun `the wrapper's done token beats a stale decision line`() {
        val status = jobStatusFor(
            title = "⚙ Tetris · razvoj [opencode]",
            lastMessages = listOf(
                "OpenCode je završio, ali čeka odgovor.\nDECISION: OpenCode pita: crvena ili plava?",
                "Uzeo sam crvenu.\n[hermes-job status: done]",
                "Gotovo — sve provjere prolaze.",
            ),
            endedAt = longAgo,
            lastActivityAt = longAgo,
            now = now,
        )

        assertEquals(JobStatus.DONE, status)
    }

    @Test
    fun `a done token above the model's reply overrides an older decision`() {
        val status = jobStatusFor(
            title = "⚙ Tetris · razvoj [opencode]",
            lastMessages = listOf(
                "DECISION: hoćeš li nastaviti?",
                "Nastavljam.\n[hermes-job status: done]",
                "Sve je gotovo, ništa ne čeka odgovor.",
            ),
            endedAt = longAgo,
            lastActivityAt = longAgo,
            now = now,
        )

        assertEquals(JobStatus.DONE, status)
    }

    @Test
    fun `a running token keeps a silent thread running`() {
        val status = jobStatusFor(
            title = "⚙ Tetris · razvoj [opencode]",
            lastMessages = listOf(
                "[hermes-job status: running]",
                "Radim na tome.",
            ),
            endedAt = longAgo,
            lastActivityAt = longAgo,
            now = now,
        )

        assertEquals(JobStatus.RUNNING, status)
    }

    @Test
    fun `a needs_decision token parks the job without a decision line`() {
        val status = jobStatusFor(
            title = "⚙ Tetris · razvoj [opencode]",
            lastMessages = listOf(
                "[hermes-job status: needs_decision]",
                "Treba mi tvoj odabir.",
            ),
            endedAt = longAgo,
            lastActivityAt = longAgo,
            now = now,
        )

        assertEquals(JobStatus.NEEDS_DECISION, status)
    }

    @Test
    fun `a failed token is its own state`() {
        val status = jobStatusFor(
            title = "⚙ Tetris · razvoj [opencode]",
            lastMessages = listOf(
                "[hermes-job status: failed]",
                "OpenCode je pao.",
            ),
            endedAt = longAgo,
            lastActivityAt = longAgo,
            now = now,
        )

        assertEquals(JobStatus.FAILED, status)
    }

    @Test
    fun `an unknown token falls through to the old rules`() {
        val status = jobStatusFor(
            title = "⚙ Tetris · razvoj [opencode]",
            lastMessages = listOf(
                "DECISION: crvena ili plava?",
                "[hermes-job status: waiting_for_user]",
                "I dalje čekam.",
            ),
            endedAt = longAgo,
            lastActivityAt = longAgo,
            now = now,
        )

        assertEquals(JobStatus.NEEDS_DECISION, status)
    }

    @Test
    fun `a decision without a token is still red`() {
        val status = jobStatusFor(
            title = "⚙ Tetris · razvoj [opencode]",
            lastMessages = listOf(
                "OpenCode je završio.",
                "DECISION: crvena ili plava?",
            ),
            endedAt = longAgo,
            lastActivityAt = longAgo,
            now = now,
        )

        assertEquals(JobStatus.NEEDS_DECISION, status)
    }

    @Test
    fun `a transcript that merely mentions the decision line is not parked`() {
        val status = jobStatusFor(
            title = "⚙ Tetris · razvoj [opencode]",
            lastText = "Marker nit završava doslovno linijom `DECISION: …`; status ide na " +
                "`needs_decision`, `decision` = „OpenCode pita: …\".",
            endedAt = longAgo,
            lastActivityAt = longAgo,
            now = now,
        )

        assertEquals(JobStatus.DONE, status)
    }

    @Test
    fun `the wrapper's user turn is a marker, the assistant paraphrase is not`() {
        assertEquals(
            true,
            hasJobMarker("Marker nit: kodiranje izvrsava OpenCode, ne ti."),
        )
        assertEquals(
            false,
            hasJobMarker("Potvrđujem — OpenCode izvodi posao u sesiji ses-job-1."),
        )
    }

    @Test
    fun `a normal thread is unaffected`() {
        assertNull(
            jobStatusFor(
                title = "⚙ Tetris · razvoj",
                lastText = "OpenCode izvršava kod — ali ovo nije [opencode] nit.",
                endedAt = longAgo,
                lastActivityAt = longAgo,
                now = now,
            ),
        )
    }

    @Test
    fun `an opencode thread without a marker keeps the old activity rule`() {
        val old = jobStatusFor(
            title = "⚙ Tetris · razvoj [opencode]",
            lastText = "Neka obična poruka.",
            endedAt = longAgo,
            lastActivityAt = longAgo,
            now = now,
        )
        val fresh = jobStatusFor(
            title = "⚙ Tetris · razvoj [opencode]",
            lastText = "Neka obična poruka.",
            endedAt = null,
            lastActivityAt = now - 30,
            now = now,
        )

        assertEquals(JobStatus.DONE, old)
        assertEquals(JobStatus.RUNNING, fresh)
    }
}
