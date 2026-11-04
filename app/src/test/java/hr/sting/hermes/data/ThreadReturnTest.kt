package hr.sting.hermes.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Where backing out of a job thread lands.
 *
 * A thread opened from a job's thread list belongs to that list; a thread opened from anywhere
 * else (a notification, a drawer link) belongs to the chat. The decision is data, not a flag per
 * screen, so it can be checked without composing either screen.
 */
class ThreadReturnTest {

    @Test
    fun `a thread opened from the task list returns to that same list`() {
        assertEquals(
            "Tetris",
            jobListToReturnTo(ThreadReturn.SHEET, "Tetris"),
        )
    }

    @Test
    fun `a thread opened from the chat or a notification returns to the chat`() {
        assertNull(jobListToReturnTo(ThreadReturn.CHAT, "Tetris"))
        assertNull(jobListToReturnTo(ThreadReturn.CHAT, null))
    }

    @Test
    fun `a sheet return without an open job still lands on the chat`() {
        assertNull(jobListToReturnTo(ThreadReturn.SHEET, null))
    }
}
