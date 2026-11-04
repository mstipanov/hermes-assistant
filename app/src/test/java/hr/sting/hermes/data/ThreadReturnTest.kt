package hr.sting.hermes.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Where backing out of a job thread lands.
 *
 * A thread opened from a job's own thread list belongs to that list; one opened in the sessions
 * drawer belongs to the drawer; a thread opened from anywhere else (a notification, a deep link)
 * belongs to the chat. The decision is data, not a flag per screen, so it can be checked without
 * composing either screen.
 */
class ThreadReturnTest {

    @Test
    fun `a thread opened from the task list returns to that same list`() {
        val target = listToReturnTo(ThreadReturn.SHEET, "Tetris")

        assertEquals("Tetris", target.openJob)
        assertFalse(target.drawerOpen)
    }

    @Test
    fun `a thread opened in the sessions drawer reopens the drawer`() {
        val target = listToReturnTo(ThreadReturn.DRAWER, null)

        assertNull(target.openJob)
        assertTrue(target.drawerOpen)
    }

    @Test
    fun `a thread opened from the chat or a notification returns to the chat`() {
        val fromChat = listToReturnTo(ThreadReturn.CHAT, "Tetris")

        assertNull(fromChat.openJob)
        assertFalse(fromChat.drawerOpen)
    }

    @Test
    fun `a sheet return without an open job still lands on the chat`() {
        val target = listToReturnTo(ThreadReturn.SHEET, null)

        assertNull(target.openJob)
        assertFalse(target.drawerOpen)
    }
}
