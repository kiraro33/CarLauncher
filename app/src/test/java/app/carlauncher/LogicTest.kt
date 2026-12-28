package app.carlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {
    private fun app(label: String, pkg: String) = AppEntry(label, "$pkg/$pkg.Main")

    @Test fun speedHidesOldOrMissingReadings() {
        assertNull(speedKmh(20f, true, 6_000))
        assertNull(speedKmh(0f, false, 0))
        assertEquals(0, speedKmh(0.5f, true, 0))
        assertEquals(72, speedKmh(20f, true, 100))
    }

    @Test fun slotPrefersUserThenPackageThenName() {
        val spotify = app("Spotify", "com.spotify.music")
        val other = app("Spotify", "com.fake")
        val slot = SPOTIFY
        assertEquals(spotify, resolve(slot, null, listOf(other, spotify)))
        assertEquals(other, resolve(slot, other.component, listOf(other, spotify)))
        assertEquals(spotify, resolve(slot, "removed/app", listOf(spotify)))
    }

    @Test fun headUnitNamesMatch() {
        val avm = CAMERA_360
        assertEquals("AVM", resolve(avm, null, listOf(app("AVM", "x.avm")))?.label)
        assertNull(resolve(YOUTUBE, null, listOf(app("YouTubeish", "a"))))
        // "FM" must win over an unrelated app that merely contains the letters
        assertEquals("FM", resolve(RADIO, null, listOf(app("FMovies", "a"), app("FM", "b")))?.label)
    }

    @Test fun phoneButtonNeverOpensPhoneLink() {
        assertNull(resolve(PHONE, null, listOf(app("BT", "a"), app("Phone Link", "b"), app("Bluetooth Music", "c"))))
        assertEquals("Bluetooth", resolve(PHONE, null, listOf(app("Phone Link", "b"), app("Bluetooth", "a")))?.label)
    }

    @Test fun soundWithoutTitleCanStillBePaused() {
        assertEquals(1, choosePlayer(listOf(false to "paused song", true to null)))
        assertEquals(1, choosePlayer(listOf(false to null, false to "paused song")))
        assertEquals(-1, choosePlayer(listOf(false to null)))
        assertEquals(-1, choosePlayer(emptyList()))
        // just paused, still untitled: play must resume it, not the other app
        assertEquals(1, choosePlayer(listOf(false to "other", false to null), current = 1))
    }

    @Test fun blankTitlesAreSkipped() {
        assertEquals("song", firstTitle("  ", "song"))
        assertNull(firstTitle("", null))
    }

    @Test fun weatherCodes() {
        assertEquals(R.string.wx_clear, weatherText(0, true))
        assertEquals(R.string.wx_clear_night, weatherText(1, false))
        assertEquals(R.string.wx_rain, weatherText(61, true))
        assertEquals(R.string.wx_storm, weatherText(95, true))
    }

    @Test fun wheelsOfTheCarStandOnTheRoad() {
        fun near(x: Int, y: Int, p: androidx.compose.ui.geometry.Offset) { assertEquals(x.toFloat(), p.x, 12f); assertEquals(y.toFloat(), p.y, 12f) }
        fun foot(wheel: Art) = (wheel.x + wheel.size.width / 2) to (wheel.y + wheel.size.height)
        foot(FRONT_WHEEL).let { (x, y) -> near(x, y, ground(0f, 0f)) }
        foot(REAR_WHEEL).let { (x, y) -> near(x, y, ground(2.61f, 0f)) }
    }

    @Test fun wheelNeverSeemsToTurnBackwards() {
        // five spokes, 30 pictures a second: more than half a spoke, 36 degrees, would look like the other way round
        for (kmh in listOf(5, 30, 72, 120, 180)) assertTrue("$kmh km/h", Math.toDegrees(wheelTurn(kmh / 3.6f) / 30.0) in 0.1..36.0)
    }

    @Test fun turnSignalRunsOutwardsThenGoesDark() {
        val steps = (0..100).map { sweep(it / 100f) }
        val lit = steps.takeWhile { it > 0 }
        assertEquals("never shrinks while it runs", lit.sorted(), lit)
        assertEquals("eight LEDs", 8, lit.distinct().size)
        assertEquals(8, lit.last())
        assertTrue("dark for about a third", steps.drop(lit.size).all { it == 0 } && lit.size in 60..70)
    }

    @Test fun frontWheelsFollowTheSteeringWheel() {
        assertEquals(0f, wheelAngle(0f), .01f)
        assertEquals("a quarter turn to the right, as seen in the car", -6.4f, wheelAngle(90f / 540), .1f)
        assertEquals("never beyond the pictures", 32f, wheelAngle(-1f), .01f)
        assertEquals(0f, wheelAngle(Float.NaN), .01f)
        assertEquals("straight on is the middle row", 8, steerRow(0f))
        assertEquals("small corrections do not twitch", 8, steerRow(1.9f))
        assertEquals(0 to 16, steerRow(-32f) to steerRow(32f))
    }

    @Test fun buttonKeepsItsSignOnlyForItsOwnJob() {
        assertTrue(PHONE.fits(app("BT Phone", "a")))
        assertTrue(CAMERA_360.fits(app("360 Camera", "a")))
        assertTrue(!RADIO.fits(app("Spotify", "com.spotify.music")))
        assertTrue(!PHONE.fits(app("YT Music", "a")))
        assertTrue("an app button always takes the icon", !SPOTIFY.fits(app("Spotify Lite", "a")))
    }
}
