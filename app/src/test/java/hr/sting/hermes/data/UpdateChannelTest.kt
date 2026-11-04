package hr.sting.hermes.data

import hr.sting.hermes.BuildConfig
import hr.sting.hermes.util.Updater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * The channel is a setting, so the URL comes from the chosen channel — never from the installed
 * build type — and equal/older channel builds are answers, not a silent "nothing found".
 */
class UpdateChannelTest {

    @Test
    fun `stable follows the stable base`() {
        assertEquals(
            BuildConfig.UPDATE_BASE_URL.trimEnd('/'),
            Updater.baseUrl(UpdateChannel.STABLE),
        )
    }

    @Test
    fun `beta follows the beta base`() {
        assertEquals(
            BuildConfig.UPDATE_BETA_BASE_URL.trimEnd('/'),
            Updater.baseUrl(UpdateChannel.BETA),
        )
    }

    @Test
    fun `the two channels do not share a base`() {
        assertNotEquals(
            Updater.baseUrl(UpdateChannel.STABLE),
            Updater.baseUrl(UpdateChannel.BETA),
        )
    }

    @Test
    fun `a beta build starts on the beta channel`() {
        assertEquals(UpdateChannel.BETA, UpdateChannel.defaultFor("0.59-beta2"))
    }

    @Test
    fun `a stable build starts on the stable channel`() {
        assertEquals(UpdateChannel.STABLE, UpdateChannel.defaultFor("0.59"))
    }

    @Test
    fun `a newer channel build is installable`() {
        assertEquals(UpdateOutcome.NEWER, updateOutcome(installedVersionCode = 85, channelVersionCode = 86))
    }

    @Test
    fun `an equal channel build is up to date`() {
        assertEquals(UpdateOutcome.SAME, updateOutcome(installedVersionCode = 85, channelVersionCode = 85))
    }

    @Test
    fun `an older channel build cannot downgrade`() {
        assertEquals(UpdateOutcome.OLDER, updateOutcome(installedVersionCode = 85, channelVersionCode = 83))
    }
}
