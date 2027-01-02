package app.carlauncher

import android.media.AudioManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test fun keysChangeTheCallWhileThereIsOne() {
        assertEquals(AudioManager.STREAM_MUSIC, streamFor(AudioManager.MODE_NORMAL))
        assertEquals(AudioManager.STREAM_MUSIC, streamFor(AudioManager.MODE_RINGTONE))
        assertEquals(AudioManager.STREAM_VOICE_CALL, streamFor(AudioManager.MODE_IN_CALL))
        assertEquals(AudioManager.STREAM_VOICE_CALL, streamFor(AudioManager.MODE_IN_COMMUNICATION))
    }

    @Test fun volumeFollowsTheFingerAndStaysInRange() {
        assertEquals(7.5f, dragged(6f, .1f, 15), .001f)
        assertEquals(6f, dragged(6f, 0f, 15), 0f) // touching alone changes nothing
        assertEquals(15f, dragged(14f, .5f, 15), 0f)
        assertEquals(0f, dragged(2f, -1f, 15), 0f)
    }

    @Test fun weatherCodes() {
        assertEquals(R.string.wx_clear, weatherText(0, true))
        assertEquals(R.string.wx_clear_night, weatherText(1, false))
        assertEquals(R.string.wx_rain, weatherText(61, true))
        assertEquals(R.string.wx_storm, weatherText(95, true))
    }

    @Test fun sunIsAsStrongAsTheUvIndex() {
        fun weather(more: String) = parseWeather("""{"current":{"temperature_2m":31.7,"weather_code":0,"is_day":1$more}}""")
        assertEquals(Weather(32, R.string.wx_clear, 2.35f), weather(""","uv_index":2.35"""))
        assertNull("the service may leave it out", weather("").uv)
        assertNull(weather(""","uv_index":null""").uv)
        assertEquals(0f, sunPower(0f), 0f)
        assertEquals("extreme is the end", listOf(1f, 1f), listOf(sunPower(11f), sunPower(14f)))
        assertTrue(sunPower(3f) < sunPower(null) && sunPower(null) < sunPower(9f))
    }

    @Test fun wheelsOfTheCarStandOnTheRoad() {
        fun near(x: Int, y: Int, p: androidx.compose.ui.geometry.Offset) { assertEquals(x.toFloat(), p.x, 12f); assertEquals(y.toFloat(), p.y, 12f) }
        fun foot(wheel: Art) = (wheel.x + wheel.size.width / 2) to (wheel.y + wheel.size.height)
        foot(FRONT_WHEEL).let { (x, y) -> near(x, y, ground(0f, 0f)) }
        foot(REAR_WHEEL).let { (x, y) -> near(x, y, ground(2.61f, 0f)) }
    }

    @Test fun everyModelHasItsPictures() {
        val assets = java.io.File("src/main/assets")
        fun index(folder: String) = java.io.File(assets, "$folder/index.txt").useLines { places(it) }
        val shared = index("spin")
        for (m in CarModel.entries - CarModel.RS25) {
            val own = index(m.key)
            assertEquals(own.keys.map { "$it.webp" }.toSet() + "index.txt", java.io.File(assets, m.key).list()!!.toSet())
            if (m.whole) { // nothing of another car may be missing here, as nothing else steps in
                for (side in 1..71) for (layer in listOf("body", "body_k", "edges", "shadow", "lamps")) assertTrue("${m.key} $side $layer", "%02d_$layer".format(side) in own)
                assertTrue("${m.key}: only head-on no wheel turns", own.keys.count { it.endsWith("_wheels") } >= shared.keys.count { it.endsWith("_wheels") })
                val doors = (Door.entries - Door.HOOD).flatMap { DOOR_ART.getValue(it) }
                for (a in listOf(BODY, SHADOW, EDGES, FRONT_WHEEL, REAR_WHEEL, LOW, TURN_R, TURN_L, MIRROR_R, MIRROR_L) + doors) {
                    assertTrue("${m.key} ${a.name}", a.name in own)
                    if (a.black != 0) assertEquals("${a.name}_k", own[a.name], own["${a.name}_k"])
                }
                own.getValue(FRONT_WHEEL.name).let { val road = ground(0f, 0f); assertEquals(road.y, it.bottom.toFloat(), 12f) }
                continue
            }
            for (side in 0..71) assertTrue("${m.key} $side", own.keys.any { it.startsWith("%02d_body-".format(side)) })
            own.filterKeys { '-' in it }.forEach { (name, at) -> // a patch must lie inside the picture it goes into
                val whole = shared[name.substringBefore('-')] ?: return@forEach
                assertTrue("$name $at $whole", at.left >= whole.left && at.top >= whole.top && at.right <= whole.right && at.bottom <= whole.bottom)
            }
        }
    }

    @Test fun carTurnsAllTheWayRound() {
        assertEquals("a touch does not leave the usual view", 0, sideOf(2.4f))
        assertEquals(listOf(1, 71, 36, 0), listOf(sideOf(5f), sideOf(-5f), sideOf(180f), sideOf(359f)))
        // the road turns with it: half way round, the right front wheel is where the left rear one was
        onTurntable(0f, 0f, 180f).let { assertEquals(2.61f, it.x, .01f); assertEquals(1.52f, it.y, .01f) }
        onTurntable(3f, 1f, 0f).let { assertEquals(3f, it.x, .001f); assertEquals(1f, it.y, .001f) }
        assertEquals("the usual view stays as it is", 1f to 0f, fit(92, 886, 4..915))
        for ((left, right) in listOf(-91 to 959, -98 to 901, -46 to 960)) fit(left, right, 4..915).let { (scale, move) ->
            assertTrue("$left", 490 + (left - 490) * scale + move >= 3.9f && 490 + (right - 490) * scale + move <= 915.1f)
        }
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

    @Test fun appHasTheSameSignOnEveryButton() {
        fun sign(label: String) = jobOf(app(label, "x"))?.id
        assertEquals("avm", sign("Cam360")); assertEquals("avm", sign("360 Camera")); assertEquals("avm", sign("AVM"))
        assertEquals("ytmusic", sign("YT Music")); assertEquals("youtube", sign("YouTube"))
        assertEquals("link", sign("Phone Link")); assertEquals("phone", sign("BT Phone")); assertEquals("radio", sign("FM"))
        assertNull(sign("FMovies")); assertNull(sign("Chrome"))
    }

    @Test fun googleMapsHasItsOwnSign() {
        assertEquals("maps", jobOf(AppEntry("แผนที่", "com.google.android.apps.maps/x.Y"))?.id)
        assertEquals("maps", jobOf(app("Maps", "x"))?.id)
        assertNull(jobOf(app("Mapsify", "x")))
    }

    @Test fun oneAppIsOnOneButton() {
        val youtube = app("YouTube", "com.google.android.youtube"); val spotify = app("Spotify", "com.spotify.music")
        val avm = app("AVM", "x.avm"); val phone = app("Phone", "x.phone"); val chrome = app("Chrome", "x.chrome")
        val apps = listOf(youtube, spotify, avm, phone, chrome)
        fun bar(vararg picks: Pair<Slot, String>) = buttons(BAR_SLOTS, apps, { s -> picks.firstOrNull { it.first == s }?.second })
        assertTrue("nothing chosen, nothing lost", bar().values.none { it.empty })
        // as in the car: YouTube and Spotify also put on the phone and radio buttons
        val b = bar(PHONE to youtube.component, RADIO to spotify.component)
        assertEquals(listOf("spotify", "youtube"), b.filterValues { it.empty }.keys.sorted())
        assertEquals(YOUTUBE, b.getValue("phone").job)
        // the camera app moved to another button keeps its sign and name
        val moved = bar(PHONE to avm.component)
        assertEquals(CAMERA_360 to true, moved.getValue("phone").run { job to usual })
        assertTrue(moved.getValue("avm").empty)
        assertTrue(bar(RADIO to NO_APP).getValue("radio").empty)
        assertNull("an app without a sign shows its own icon", bar(RADIO to chrome.component).getValue("radio").job)
        // beside the map: follows the home screen, but an own choice comes first
        val half = buttons(HALF_SLOTS, apps, { if (it.id == "half_radio") youtube.component else null }) { if (it.id == "half_phone") youtube.component else null }
        assertTrue(half.getValue("half_phone").empty && !half.getValue("half_radio").empty)
    }

    @Test fun paintColoursOnlyWhatThePaintSendsBack() {
        fun px(vararg v: Int) = v.map { it.toByte() }.toByteArray()
        // paint, a black tyre, a half covered edge, and a cut-out the black picture does not have
        val white = px(200, 200, 200, 255, 10, 10, 10, 255, 100, 100, 100, 128, 7, 7, 7, 255)
        mix(white, 4, px(40, 40, 40, 255, 10, 10, 10, 255, 40, 40, 40, 255), 3, androidx.compose.ui.graphics.Color(1f, 0f, 0f))
        val got = white.map { it.toInt() and 255 }
        assertEquals("red keeps its light, the rest falls to the reflection", listOf(200, 40, 40, 255), got.subList(0, 4))
        assertEquals("not paint", listOf(10, 10, 10, 255), got.subList(4, 8))
        assertEquals(listOf(100, 20, 20, 128), got.subList(8, 12))
        assertEquals(listOf(7, 7, 7, 255), got.subList(12, 16))
        val shifted = px(9, 9, 9, 255, 200, 200, 200, 255)
        mix(shifted, 2, px(40, 40, 40, 255), 1, androidx.compose.ui.graphics.Color(1f, 0f, 0f), first = 1)
        assertEquals(listOf(9, 9, 9, 255, 200, 40, 40, 255), shifted.map { it.toInt() and 255 })
    }

    @Test fun sunRisesAndSetsOnTime() {
        fun at(local: String) = sunAt(java.time.LocalDateTime.parse(local).toInstant(java.time.ZoneOffset.ofHours(7)).toEpochMilli(), 18.8, 99.0)
        // Chiang Mai, times as given by Open-Meteo
        for ((up, down) in listOf("2026-12-29T06:55" to "2026-12-29T17:56", "2026-06-21T05:47" to "2026-06-21T19:03")) {
            fun shifted(t: String, minutes: Long) = at(java.time.LocalDateTime.parse(t).plusMinutes(minutes).toString())
            assertFalse(up, shifted(up, -3).isDay); assertTrue(up, shifted(up, 3).isDay)
            assertTrue(down, shifted(down, -3).isDay); assertFalse(down, shifted(down, 3).isDay)
        }
        assertEquals("noon", .5f, at("2026-12-29T12:25").along, .01f)
        assertEquals("the middle of the night", .5f, at("2026-12-29T00:25").along, .01f)
        assertEquals("highest in winter", 48f, at("2026-12-29T12:25").height, 1f)
        assertTrue("a summer night in the far north has sun", sunAt(1_781_989_200_000, 78.0, 15.0).isDay) // 20 June 2026, 21:00 UTC
    }

    @Test fun fuelUseIsReadInTheUnitOfTheCar() {
        assertEquals(22f, kmPerLitre(22f, 1)!!, .01f)
        assertEquals(20f, kmPerLitre(5f, 2)!!, .01f)
        assertEquals(21.3f, kmPerLitre(50f, 0)!!, .1f)
        assertNull("nothing told yet", kmPerLitre(0f, 1))
        assertNull(kmPerLitre(-1f, 1))
        assertNull(kmPerLitre(Float.NaN, 1))
        assertEquals(.2f, fuelBar(10f, 1, false)!!, 0f)
        assertEquals(0f, fuelBar(0f, 1, false)!!, 0f)
        assertEquals("no engine, whatever the value says", 1f, fuelBar(10f, 1, true)!!, 0f)
        assertNull("outside the bar", fuelBar(255f, 1, false))
        assertNull("a long bar would mean thirsty", fuelBar(10f, 2, true))
    }

    @Test fun engineOffIsReadFromTheEnergyFlow() {
        fun moves(vararg ways: String) = onBattery { if (it in ways) 1 else 0 }
        assertTrue(moves("batteryWheel"))
        assertTrue("braking", moves("wheelBattery"))
        assertFalse("standing", moves())
        assertFalse("engine makes the current", moves("engineBattery", "batteryWheel"))
        assertFalse("engine drives", moves("engineWheel"))
    }

    @Test fun compassTurnsTheShortWay() {
        assertEquals(370f, turnTo(350f, 10f), .01f)
        assertEquals(-10f, turnTo(10f, 350f), .01f)
        assertEquals("after a full round", 725f, turnTo(715f, 5f), .01f)
    }

    @Test fun recordingHoldsNothingPrivate() {
        assertTrue(aboutCar("SETTING_CANBOX_VERSION"))
        assertFalse(aboutCar("SPD_PASSWORD_DEVELOPER_MODE"))
        assertFalse(aboutCar("device_name"))
    }

    @Test fun carValuesAreShownInOneLine() {
        assertEquals("4", plain(mapOf("" to 4)))
        assertNull("nothing said", plain(mapOf("value" to listOf(0, 0), "text" to null, "on" to false)))
        assertEquals("20.9 km/l", plain(mapOf("value" to 20.9f, "unit" to 1), fuel = true))
        assertNull("a unit alone is no value", plain(mapOf("value" to 0f, "unit" to 1), fuel = true))
        assertNull(plain(mapOf("value" to -1f, "unit" to 1), fuel = true))
        assertEquals("681.2 508.3", plain(mapOf("record" to listOf(681.2f, 508.30002f))))
        assertEquals("enable 1", plain(mapOf("enable" to 1, "value" to listOf(0, 0))))
        assertEquals("a 1 · b 2", plain(linkedMapOf("a" to 1, "b" to 2)))
    }

    /** A reader in a car that gives [told], with the headers of whoever answers. Anything else gets NO DATA. */
    private class FakeReader(val protocol: String, val told: Map<String, String>) : Wire {
        val lines = ArrayList<String>()
        private var to = EVERYONE
        override fun ask(line: String, millis: Long): String {
            lines += line
            if (line.startsWith("ATSH")) to = line.drop(4) else if (line == "ATZ") to = EVERYONE
            return when {
                line == "ATDPN" -> protocol
                line.startsWith("AT") -> "OK\r\r"
                else -> told[if (to == EVERYONE) line else "$to $line"] ?: "NO DATA\r\r"
            }
        }
    }

    private fun told(elm: Elm, name: Int) = ASKS.first { it.name == name }.let { ask -> elm.ask(ask.command, ask.ecu).firstNotNullOfOrNull(ask::says) }

    // answers as real HR-Vs gave them, collected by OBDb
    private val brake = listOf("18DAF128103B6240040000FF", "18DAF12821FFFFFF7E720000", "18DAF1282200000F00FF01FF", "18DAF1282300FF008F8F0090", "18DAF12824000000000F0030",
        "18DAF12825290F000F007F00", "18DAF12826005E0007000002", "18DAF12827FF010000008000", "18DAF128280000FF00000000")

    @Test fun readerTellsWhatAHybridHondaAnswers() {
        val car = FakeReader("A7\r\r", mapOf(
            "0100" to "SEARCHING...\r18DAF110064100BE3FA813\r\r",
            "0105" to "18DAF1010341056E\r18DAF1060341056E\r\r",
            "015B" to "18DAF10E03410D00\r18DAF10103415B80\r\r", // a late answer to another question comes first
            "019A" to "18DAF1011008419A07003410\r18DAF10121003D5555555555\r\r",
            "010C" to "18DAF1EF04410C0B18\r18DAF11E04410C0B38\r\r",
            "015E" to "18DAF10E04415E00B2\r\r",
            "DA28F1 224004" to brake.joinToString("\r"),
        ))
        val elm = Elm(car) {}
        assertTrue(elm.reset() && elm.wake() && elm.honda)
        assertEquals("70 °C", told(elm, R.string.obd_coolant))
        assertEquals("50%", told(elm, R.string.car_battery))
        assertEquals("208 V · 6.1 A · 1.3 kW", told(elm, R.string.obd_hybrid))
        assertEquals("1", told(elm, R.string.obd_brake))
        assertEquals("710", told(elm, R.string.car_rpm)) // everyone is asked again after the brake
        assertEquals("8.90 l/h", told(elm, R.string.obd_fuel_rate))
        assertNull(told(elm, R.string.obd_12v)) // no answer is no value, not zero
        assertTrue(car.lines.all(::mayAsk))
    }

    @Test fun readerAsksOtherCarsOnlyStandardQuestions() {
        val car = FakeReader("A6\r\r", mapOf("0100" to "7E8 06 41 00 BE 3F A8 13\r", "0105" to "7E803410582\r"))
        val elm = Elm(car) {}
        assertTrue(elm.wake() && !elm.honda)
        assertEquals("90 °C", told(elm, R.string.obd_coolant))
        assertNull(told(elm, R.string.obd_brake))
        assertTrue(car.lines.none { it.startsWith("22") || it.startsWith("ATSH") })
        assertFalse(Elm(FakeReader("", mapOf("0100" to "SEARCHING...\rUNABLE TO CONNECT\r"))) {}.wake())
    }

    /** Too late once, at question number [at]; from then on each question gets the answer of the one before. */
    private class LateReader(val at: Int, val reader: Wire) : Wire {
        private var asked = 0
        private var before: String? = null
        override fun ask(line: String, millis: Long): String? {
            val now = reader.ask(line, millis)
            if (++asked < at) return now
            return before.also { before = now }
        }
    }

    @Test fun lateAnswerIsNeverTakenForAnotherQuestion() {
        val car = FakeReader("A7\r", mapOf("0100" to "18DAF110064100BE3FA813\r", "0105" to "18DAF1010341056E\r", "010D" to "18DAF11003410D3C\r"))
        val misses = HashMap<String, Int>()
        val seen = ArrayList<String>()
        val elm = Elm(LateReader(3, car), misses, seen::add)
        assertTrue(elm.wake() && !elm.missed)
        assertNull(told(elm, R.string.obd_coolant))
        assertTrue(elm.missed)
        val asked = car.lines.size
        assertNull(told(elm, R.string.car_speed))
        assertEquals("nothing is asked any more", asked, car.lines.size)
        assertTrue(seen.none { it.startsWith("010D") }) // and nothing wrong is written down
        val again = Elm(car, misses) {}
        assertTrue(again.wake())
        assertEquals("70 °C", told(again, R.string.obd_coolant)) // a new connection reads on
        assertTrue(misses.isEmpty())
    }

    @Test fun questionThatHangsTheReaderIsGivenUp() {
        val car = FakeReader("A7\r", mapOf("0100" to "18DAF110064100BE3FA813\r", "0105" to "18DAF1010341056E\r"))
        val hangs = Wire { line, millis -> if (line == "22202A") null else car.ask(line, millis) }
        val misses = HashMap<String, Int>()
        fun connect() = Elm(hangs, misses) {}.also { assertTrue(it.reset() && it.wake()); it.ask("22202A", "DA01F1") }
        repeat(3) { assertTrue(connect().missed) }
        assertEquals("70 °C", told(connect(), R.string.obd_coolant))
    }

    @Test fun longAnswerWithAMissingPartIsDropped() {
        assertEquals(1, answers(brake.joinToString("\r"), "224004").size)
        assertEquals(0, answers((brake - brake[3]).joinToString("\r"), "224004").size)
        assertEquals(0, answers(brake.dropLast(1).joinToString("\r"), "224004").size)
        assertEquals(0, answers("18DAF128037F2231\rBUFFER FULL\r?\r18DAF1", "224004").size)
    }

    @Test fun readerIsNeverToldToChangeAnything() {
        for (line in listOf("04", "0404", "2E4004FF", "2F4004", "3101FF00", "1003", "1101", "14FFFFFF", "2701", "0902", "ATMA", "ATSHDA28F1\r04", "", "22", "01")) assertFalse(line, mayAsk(line))
        for (ask in ASKS) assertTrue(mayAsk(ask.command) && mayAsk("ATSH${ask.ecu}"))
        for ((command, ecu) in ONCE) assertTrue(mayAsk(command) && mayAsk("ATSH$ecu"))
    }

    @Test fun faultCodesAreSpelledAsInTheBook() {
        val codes = { reply: String -> answers(reply, "03").map(::faults) }
        assertEquals(listOf("P0118 U0235"), codes("18DAF1100643020118C235\r"))
        assertEquals(listOf(""), codes("18DAF110024300\r"))
        assertEquals(listOf("P0A80"), codes("7E80443010A80\r"))
    }

    @Test fun newerVersionIsFoundNumberByNumber() {
        assertTrue(isNewer("1.0", "0.9.3"))
        assertTrue(isNewer("1.10", "1.9"))
        assertTrue(isNewer("1.0.1", "1.0"))
        assertFalse(isNewer("1.0", "1.0"))
        assertFalse(isNewer("1", "1.0"))
        assertFalse(isNewer("0.9", "1.0"))
        assertFalse("not a version", isNewer("nightly", "1.0"))
    }

    @Test fun onlyOurOwnApkIsTaken() {
        val sum = "a".repeat(64)
        fun json(url: String, digest: String?) = """{"tag_name":"v1.1","assets":[{"name":"notes.txt"},{"name":"CarLauncher-1.1.apk","size":7,"browser_download_url":"$url"${digest?.let { ",\"digest\":\"$it\"" }.orEmpty()}}]}"""
        val good = "https://github.com/kiraro33/CarLauncher/releases/download/v1.1/CarLauncher-1.1.apk"
        assertEquals(Release("1.1", good, 7, sum), parseRelease(json(good, "sha256:$sum")))
        assertNull("nothing to check it against", parseRelease(json(good, null)))
        assertNull("from elsewhere", parseRelease(json("https://example.com/CarLauncher-1.1.apk", "sha256:$sum")))
        assertNull(parseRelease("""{"tag_name":"v1.1","assets":[]}"""))
    }

    @Test fun playerIsToldToPlayUntilItDoes() {
        fun step(waited: Long, playsFor: Long? = null, sinceAsked: Long = 1_000, session: Boolean = true, paused: Boolean = false, call: Boolean = false, other: Boolean = false) =
            nextStep(waited, playsFor, sinceAsked, session, paused, call, other)
        assertEquals(Step.PLAY, step(0))
        assertEquals("not faster than once a second", Step.WAIT, step(200, sinceAsked = 200))
        assertEquals("a video that did not start is asked again", Step.PLAY, step(4_000))
        assertEquals("it may stop again", Step.WAIT, step(4_000, playsFor = 500))
        assertEquals(Step.DONE, step(6_000, playsFor = 3_100))
        assertEquals("its session may come back", Step.PLAY, step(3_000, session = false))
        assertEquals(Step.KEY, step(6_000, session = false))
        assertEquals("gives up", Step.DONE, step(15_100))
        assertEquals("paused by hand", Step.DONE, step(0, paused = true))
        assertEquals("never into a phone call", Step.DONE, step(0, call = true))
        assertEquals("never over another player", Step.DONE, step(0, other = true))
    }

    @Test fun nothingIsOpenedOverTheReversingCamera() {
        fun step(upFor: Long? = null, sinceBoot: Long = 90_000, touched: Boolean = false, wasUp: Boolean = false, covered: Int = 0, tries: Int = 0, screenOn: Boolean = true, pending: Boolean = false, reversing: Boolean = false) =
            startStep(upFor, sinceBoot, touched, wasUp, covered, tries, screenOn, pending, reversing)
        assertEquals(Start.OPEN, step())
        assertEquals("the car has not answered", Start.ASK, step(pending = true))
        assertEquals(Start.REVERSE, step(reversing = true))
        assertEquals("also when ours was up already", Start.REVERSE, step(wasUp = true, covered = 1, reversing = true))
        for (tries in 0..9) for (covered in 0..3) for (wasUp in listOf(true, false)) for (touched in listOf(true, false)) for (pending in listOf(true, false))
            assertFalse("$tries $covered $wasUp $touched $pending", step(touched = touched, wasUp = wasUp, covered = covered, tries = tries, pending = pending, reversing = !pending) == Start.OPEN)
        assertEquals("the unit insists: it may be a camera", Start.COVERED_AGAIN, step(wasUp = true, covered = 2))
        assertEquals("covered once is put right", Start.OPEN, step(wasUp = true, covered = 1))
        assertEquals(Start.GIVE_UP, step(tries = 8))
        assertEquals(Start.ASLEEP, step(screenOn = false, reversing = true))
        assertEquals(Start.HOLD, step(upFor = 5_000))
        assertEquals(Start.UP, step(upFor = 8_100))
        assertEquals("the unit is not done with its own screens", Start.HOLD, step(upFor = 20_000, sinceBoot = 40_000))
        assertEquals("the user is at work", Start.UP, step(upFor = 100, sinceBoot = 20_000, touched = true))
    }

    @Test fun keptCoverHasItsOwnShape() {
        assertEquals(300 to 300, coverSize(640, 640))
        assertEquals("a video", 300 to 169, coverSize(1280, 720))
        assertEquals("never made bigger", 120 to 90, coverSize(120, 90))
        assertEquals(300 to 1, coverSize(4000, 2))
    }

    @Test fun onlyTheSignalBringsTheMusicBack() {
        assertTrue("on right then", stoppedBySignal(10_000, 10_100))
        assertTrue("between two blinks", stoppedBySignal(10_000, 9_600))
        assertFalse("never on", stoppedBySignal(500, 0))
        assertFalse("paused by hand some time after a turn", stoppedBySignal(10_000, 8_000))
        assertFalse("paused by hand, then turned", stoppedBySignal(10_000, 11_000))
    }
}
