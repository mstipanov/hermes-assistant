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

    @Test
    fun `a drawer job thread unwinds thread then job list then drawer then chat`() {
        // Thread -> the job's own thread list. The drawer stays behind the job list.
        val afterThread = listToReturnTo(
            ThreadReturn.SHEET,
            openJob = "Hermes Assistant",
            drawerOpen = false,
        )
        assertEquals("Hermes Assistant", afterThread.openJob)
        assertFalse(afterThread.drawerOpen)

        // Job list -> the drawer it was opened from.
        val afterJob = drawerBackTarget(fromDrawer = true)
        assertNull(afterJob.openJob)
        assertTrue(afterJob.drawerOpen)

        // Drawer -> chat: the next back press reveals no list at all.
        val afterDrawer = listToReturnTo(ThreadReturn.CHAT, null, drawerOpen = afterJob.drawerOpen)
        assertNull(afterDrawer.openJob)
        assertFalse(afterDrawer.drawerOpen)
    }

    @Test
    fun `a job thread opened from a task sheet returns to its list and then the chat`() {
        // Thread -> the job's thread list, with no drawer behind it.
        val afterThread = listToReturnTo(ThreadReturn.SHEET, "Tetris", drawerOpen = false)
        assertEquals("Tetris", afterThread.openJob)
        assertFalse(afterThread.drawerOpen)

        // Job list -> the sheet's owner (the chat); it was not picked in the drawer.
        val afterJob = drawerBackTarget(fromDrawer = false)
        assertNull(afterJob.openJob)
        assertFalse(afterJob.drawerOpen)
    }

    @Test
    fun `a notification thread clears both lists even when they were open earlier`() {
        val target = listToReturnTo(
            ThreadReturn.CHAT,
            openJob = "Tetris",
            drawerOpen = true,
        )

        assertNull(target.openJob)
        assertFalse(target.drawerOpen)
    }

    @Test
    fun `a plain session picked in the drawer returns to the drawer and then the chat`() {
        val afterSession = drawerBackTarget(fromDrawer = true)
        assertTrue(afterSession.drawerOpen)

        val afterDrawer = drawerBackTarget(fromDrawer = false)
        assertFalse(afterDrawer.drawerOpen)
    }
}
