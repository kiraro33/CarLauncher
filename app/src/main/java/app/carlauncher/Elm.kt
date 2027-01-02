package app.carlauncher

import java.util.Locale

/** Takes a line to the OBD-II reader and brings back all it says until it is ready for the next one. Null when that takes too long. */
internal fun interface Wire { fun ask(line: String, millis: Long): String? }

internal const val EVERYONE = "DB33F1" // the address all control units of a car listen to

/** One value: the [command] that asks for it, how many bytes the answer must have, and how to read them. [often] for what changes quickly. */
internal class Ask(val name: Int, val command: String, private val size: Int, val ecu: String = EVERYONE, val often: Boolean = false, private val read: (List<Int>) -> String?) {
    fun says(bytes: List<Int>) = if (bytes.size < size) null else read(bytes)
}

private fun word(high: Int, low: Int) = high * 256 + low
private fun number(value: Double, digits: Int) = "%.${digits}f".format(Locale.US, value)

/**
 * All but one are of the OBD-II standard (SAE J1979), and each car answers only some of them.
 * The brake switch is Honda's own, found by the volunteers of OBDb (github.com/OBDb/Honda-HR-V, CC BY-SA 4.0).
 */
internal val ASKS = listOf(
    Ask(R.string.obd_coolant, "0105", 1) { "${it[0] - 40} °C" },
    Ask(R.string.car_battery, "015B", 1) { "${number(it[0] / 2.55, 0)}%" },
    Ask(R.string.obd_hybrid, "019A", 6) {
        val volts = word(it[2], it[3]) / 64.0
        val amps = word(it[4], it[5]).toShort() / 10.0
        if (it[0] and 6 != 6) null // the car has no such sensors
        else "${number(volts, 0)} V · ${number(amps, 1)} A · ${number(volts * amps / 1000, 1)} kW"
    },
    Ask(R.string.car_rpm, "010C", 2, often = true) { number(word(it[0], it[1]) / 4.0, 0) },
    Ask(R.string.car_speed, "010D", 1) { "${it[0]} km/h" },
    Ask(R.string.obd_fuel_rate, "015E", 2) { "${number(word(it[0], it[1]) / 20.0, 2)} l/h" },
    Ask(R.string.obd_fuel_level, "012F", 1) { "${number(it[0] / 2.55, 0)}%" },
    Ask(R.string.obd_12v, "0142", 2) { "${number(word(it[0], it[1]) / 1000.0, 1)} V" },
    Ask(R.string.obd_brake, "224004", 16, ecu = "DA28F1", often = true) { "${it[15] and 1}" },
    Ask(R.string.obd_codes, "03", 1) { faults(it) },
)

/** Asked once, only for the recording: which standard values the car has, and the battery page of other Honda hybrids. */
internal val ONCE = listOf("0120", "0140", "0160", "0180", "01A0").map { it to EVERYONE } + ("22202A" to "DA01F1")

private val SETUP = listOf("ATE0", "ATL0", "ATS0", "ATH1", "ATSP0") // no echo, no line feeds, no spaces, who answers, find the car's protocol
private val MAY_ASK = Regex("AT(Z|I|RV|DPN|SH[0-9A-F]{6})|01[0-9A-F]{2}|03|22[0-9A-F]{4}")

/** Only what reads. Other services clear fault codes (04) or make the car do something, and none of them is ever sent. */
internal fun mayAsk(line: String) = line in SETUP || MAY_ASK.matches(line)

/** The fault codes of a control unit, as P0118, after the byte that counts them. */
internal fun faults(bytes: List<Int>) = bytes.drop(1).chunked(2).filter { it.size == 2 && it.sum() != 0 }.joinToString(" ") { (a, b) -> "%c%d%X%02X".format(Locale.US, "PCBU"[a shr 6], a shr 4 and 3, a and 15, b) }

private class Part(val length: Int, val bytes: List<Int>, val next: Int)

/** What each control unit answered to [command], without the repeated command. Long answers come in parts, and one with a part missing is dropped. */
internal fun answers(reply: String, command: String): List<List<Int>> {
    val asked = command.chunked(2).map { it.toInt(16) }
    val echo = listOf(asked[0] + 0x40) + asked.drop(1)
    val open = HashMap<String, Part>()
    val whole = ArrayList<List<Int>>()
    for (line in reply.replace("SEARCHING...", "").split('\r', '\n')) {
        val hex = line.filter { it != ' ' }
        val from = if (hex.startsWith("18DA")) 8 else 3 // newer cars have long addresses, others as 7E8
        if (hex.length < from + 4 || (hex.length - from) % 2 != 0 || hex.any { it !in '0'..'9' && it !in 'A'..'F' }) continue
        val ecu = hex.take(from)
        val bytes = hex.drop(from).chunked(2).map { it.toInt(16) }
        when (bytes[0] shr 4) {
            0 -> if (bytes.size > bytes[0]) whole += bytes.subList(1, bytes[0] + 1)
            1 -> open[ecu] = Part(word(bytes[0] and 15, bytes[1]), bytes.drop(2), 1)
            2 -> open.remove(ecu)?.takeIf { it.next == bytes[0] and 15 }?.let {
                val all = it.bytes + bytes.drop(1)
                if (all.size >= it.length) whole += all.take(it.length) else open[ecu] = Part(it.length, all, (it.next + 1) % 16)
            }
        }
    }
    return whole.filter { it.size > echo.size && it.subList(0, echo.size) == echo }.map { it.drop(echo.size) }
}

private const val TRIES = 3

/**
 * Speaks the language of the ELM327, which all these readers know. Made for one connection. [note] gets every answer that differs from the one before.
 * [misses] outlives the connection: how often in a row a question got no answer at all. One that always hangs the reader is given up.
 */
internal class Elm(private val wire: Wire, private val misses: MutableMap<String, Int> = HashMap(), private val note: (String) -> Unit) {
    private val before = HashMap<String, String?>()
    private var to = EVERYONE

    /** Long addresses at 500 kbit/s, as Hondas have them: only there its own questions make sense. */
    var honda = false
        private set

    /** An answer did not come in time. It may still come, and then each later question would get the answer of the one before: nothing more is asked until a new connection. */
    var missed = false
        private set

    private fun say(line: String, millis: Long = 3_000): String? {
        require(mayAsk(line)) { line }
        if (missed) return null
        val reply = wire.ask(line, millis)
        missed = reply == null
        val key = if (to == EVERYONE) line else "$to $line"
        if (key !in before || before[key] != reply) note("$key = ${reply?.trim()?.replace(Regex("[\r\n]+"), " | ") ?: "(no answer)"}")
        before[key] = reply
        return reply
    }

    /** False when this is no such reader. */
    fun reset() = say("ATZ", 5_000) != null && SETUP.all { say(it) != null }.also { say("ATI"); say("ATRV") }

    /** True once the car has answered. The reader tries all protocols for that, which takes a while. */
    fun wake(): Boolean {
        if (answers(say("0100", 15_000).orEmpty(), "0100").isEmpty()) return false
        honda = say("ATDPN").orEmpty().trim().endsWith("7")
        return true
    }

    fun ask(command: String, ecu: String = EVERYONE): List<List<Int>> {
        if (missed || ecu != EVERYONE && !honda || (misses[command] ?: 0) >= TRIES) return emptyList()
        val told = if (ecu == to || say("ATSH$ecu")?.contains("OK") == true) { to = ecu; say(command).orEmpty() } else ""
        if (missed) misses[command] = (misses[command] ?: 0) + 1 else misses -= command
        return answers(told, command)
    }
}
