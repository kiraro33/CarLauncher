package app.carlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class TripTest {
    private val t0 = 1_798_268_400_000L // 2026-12-26 07:00:00 UTC
    private fun at(second: Int, kmh: Float, accuracy: Float = 5f) = Point(t0 + second * 1000L, 18.79, 98.99, kmh, accuracy)

    @Test fun shortStopKeepsTheTripLongStopEndsIt() {
        val trip = Trip(1, t0, t0, 0.0, 0f)
        assertTrue(startsNewTrip(null, t0))
        assertFalse(startsNewTrip(trip, t0 + 29 * 60_000))
        assertTrue(startsNewTrip(trip, t0 + 31 * 60_000))
        assertTrue("clock went back", startsNewTrip(trip, t0 - 1000))
    }

    @Test fun oneHourAt72() {
        var trip = Trip(1, t0, t0, 0.0, 0f)
        for (s in 1..3600) trip = advance(trip, at(s - 1, 72f), at(s, 72f), 20.0)
        assertEquals(72_000.0, trip.meters, 0.1)
        assertEquals(72.0, trip.averageKmh, 0.1)
        assertEquals(72f, trip.maxKmh)
    }

    @Test fun parkedCarDoesNotDrift() {
        val trip = advance(Trip(1, t0, t0, 100.0, 50f), at(0, 0f), at(1, 1f), 4.0)
        assertEquals(100.0, trip.meters, 0.0)
        assertEquals("standing still does not lengthen the trip", t0, trip.end)
    }

    @Test fun tunnelCountsButAPositionJumpDoesNot() {
        val trip = Trip(1, t0, t0, 0.0, 0f)
        assertEquals(1500.0, advance(trip, at(0, 80f), at(60, 0f), 1500.0).meters, 0.0)
        assertEquals(0.0, advance(trip, at(0, 80f), at(1, 80f), 5000.0).meters, 0.0)
    }

    @Test fun badFixDoesNotSetTheRecord() = assertEquals(60f, advance(Trip(1, t0, t0, 0.0, 60f), at(0, 60f), at(1, 180f, accuracy = 80f), 20.0).maxKmh)

    @Test fun aWrongDateNeverWipesTheHistory() {
        val year = 365 * 24 * 3600_000L
        assertEquals("a year back", t0 - year, keptSince(t0, t0 + 60_000))
        assertEquals("the satellites once said 2046", t0 - year, keptSince(2_413_000_000_000, t0))
        assertTrue("the unit's clock starts in 1970", keptSince(t0, 5_000) < 0)
        assertTrue("no trips yet", keptSince(0, t0) < 0)
    }

    @Test fun chartPicksTheRightSecond() {
        val points = (0..100).map { at(it, 50f) }
        assertEquals(0, indexAt(points, -1f))
        assertEquals(23, indexAt(points, .23f))
        assertEquals(24, indexAt(points, .236f))
        assertEquals(100, indexAt(points, 2f))
        assertEquals(0, indexAt(points.take(1), .5f))
    }

    @Test fun csvHasBothTimes() {
        val lines = tripCsv(listOf(at(0, 88.44f)), TimeZone.getTimeZone("Asia/Bangkok")).trim().lines()
        assertEquals("time_local,time_utc_gps,latitude,longitude,speed_kmh,position_error_m", lines[0])
        assertEquals("2026-12-26T14:00:00+07:00,2026-12-26T07:00:00Z,18.790000,98.990000,88.4,5", lines[1])
    }

    @Test fun nearestStationWithAReading() {
        fun s(lat: String, lon: String, pm: String, date: String = "2026-12-26") = """{"lat":"$lat","long":"$lon","AQILast":{"date":"$date","time":"14:00","PM25":{"value":"$pm"}}}"""
        val all = parseStations("{\"stations\":[" + listOf(s("18.79", "98.99", "-1"), s("18.79", "98.99", "N/A"), s("18.79", "98.99", "3", date = "2026-12-21"), s("18.79", "98.99", "4", date = ""), s("18.84", "98.97", "29.0"), s("13.7", "100.5", "12")).joinToString() + "]}")
        assertEquals("without a value or a date it is no reading", 3, all.size)
        val (station, km) = nearestStation(all, 18.79, 98.99, t0)!! // t0 is 14:00 in Thailand
        assertEquals(29.0, station.pm25, 0.0)
        assertEquals(5.9, km, 0.2)
        assertNull("another country", nearestStation(all, 35.0, 135.0, t0))
        assertEquals("three hours later it still counts", 29.0, nearestStation(all, 18.79, 98.99, t0 + 3 * 3600_000)!!.first.pm25, 0.0)
        assertNull("the next day nobody has a reading", nearestStation(all, 18.79, 98.99, t0 + 24 * 3600_000))
    }

    @Test fun airLevels() {
        assertEquals(R.string.air_moderate, airLevel(26.1).first)
        assertEquals(R.string.air_very_high, airLevel(75.1).first)
    }
}
