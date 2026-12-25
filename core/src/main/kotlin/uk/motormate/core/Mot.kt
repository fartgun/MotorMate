package uk.motormate.core

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale
import kotlin.math.roundToInt

/** How the tester marked something. Names are stored: never rename one. */
enum class MotKind(val label: String) {
    DANGEROUS("Dangerous"),
    /** Also used for "reason for failure" on tests from before May 2018, which had no grades. */
    MAJOR("Reason for failure"),
    MINOR("Minor defect"),
    ADVISORY("Advisory"),
    ;

    val fails get() = this == DANGEROUS || this == MAJOR
}

data class MotFinding(val kind: MotKind, val text: String)

data class MotTest(
    val date: LocalDate,
    val passed: Boolean?,
    val miles: Int? = null,
    val expires: LocalDate? = null,
    val number: String = "",
    val findings: List<MotFinding> = emptyList(),
)

/**
 * Reads text copied from the GOV.UK "Check MOT history" page. DVSA's API is closed to new sign-ups, so the
 * owner copies the page instead. It goes by the labels and ignores what it doesn't know, because the page can
 * change, and the owner sees what was found before anything is saved.
 */
object MotText {
    private val DATES = listOf("d MMMM uuuu", "d MMM uuuu", "d/M/uuuu").map { DateTimeFormatter.ofPattern(it, Locale.UK) }
    private val DATE = Regex("""\d{1,2}(?:/\d{1,2}/|\s+[A-Za-z]{3,9}\s+)\d{4}""")
    private val MILES = Regex("""([\d,]+)\s*(miles|mi|km|kilometres)\b""", RegexOption.IGNORE_CASE)
    private const val TESTED = "date tested"
    private const val EXPIRY = "expiry date"
    private const val MILEAGE = "mileage"
    private const val NUMBER = "mot test number"
    private val LABELS = listOf(TESTED, EXPIRY, MILEAGE, NUMBER)
    /** Lines that end a list of defects, because they belong to the page and not the car. */
    private val PAGE = Regex("""^(what are|test location|view |print|download|mot test certificate|test certificate|back to|if you |get |is this page|help |cookies|contact|©|all content|show |hide |outstanding|safety recall|mot history|mot valid|check another|feedback|this is a new).*""", RegexOption.IGNORE_CASE)

    fun read(text: String): List<MotTest> {
        val out = mutableListOf<MotTest>()
        var test: MotTest? = null
        var label: String? = null
        var kind: MotKind? = null
        fun close() { test?.takeIf { it.date != LocalDate.MIN }?.let { out += it }; test = null }

        text.lines().map { it.replace('\u00a0', ' ').trim().trimStart('•', '*', '-', '·').trim() }.filter { it.isNotEmpty() }.forEach { line ->
            val lower = line.lowercase()
            val found = LABELS.firstOrNull { lower.startsWith(it) }
            if (found != null) {
                kind = null
                if (found == TESTED) { close(); test = MotTest(LocalDate.MIN, null) }
                val rest = line.drop(found.length).trim(' ', ':')
                label = found
                if (rest.isEmpty()) return@forEach
                test = test?.let { put(it, found, rest) }
                label = null
                // The result can share the line with the date.
                resultIn(rest)?.let { r -> test = test?.copy(passed = r) }
                return@forEach
            }
            val t = test ?: return@forEach
            val waiting = label
            if (waiting != null) {
                test = put(t, waiting, line)
                label = null
                if (test != t) return@forEach
            }
            heading(lower)?.let { kind = it; return@forEach }
            if (kind == null) resultIn(line)?.let { r -> test = test?.copy(passed = t.passed ?: r); return@forEach }
            if (PAGE.matches(line)) { kind = null; return@forEach }
            val k = kind
            if (k != null && line.length >= 6 && line.any(Char::isLetter)) test = test?.let { it.copy(findings = it.findings + MotFinding(k, line)) }
        }
        close()
        return out.distinct()
    }

    private fun resultIn(line: String): Boolean? = when (line.lowercase().substringAfterLast(' ')) {
        "pass", "passed" -> true
        "fail", "failed" -> false
        else -> null
    }.takeIf { line.length < 40 }

    private fun put(t: MotTest, label: String, value: String): MotTest = when (label) {
        TESTED -> date(value)?.let { t.copy(date = it) } ?: t
        EXPIRY -> date(value)?.let { t.copy(expires = it) } ?: t
        MILEAGE -> MILES.find(value)?.let { m ->
            val n = m.groupValues[1].replace(",", "").toIntOrNull()
            t.copy(miles = if (m.groupValues[2].startsWith("k", true)) n?.let { (it * 0.621371).roundToInt() } else n)
        } ?: t
        else -> value.filter(Char::isDigit).takeIf { it.length >= 8 }?.let { t.copy(number = it) } ?: t
    }

    private fun date(text: String): LocalDate? {
        val d = DATE.find(text)?.value?.replace(Regex("\\s+"), " ") ?: return null
        return DATES.firstNotNullOfOrNull { f -> try { LocalDate.parse(d, f) } catch (_: DateTimeParseException) { null } }
    }

    private fun heading(lower: String): MotKind? = when {
        lower.startsWith("what are") -> null
        "dangerous defect" in lower || lower.startsWith("do not drive until") -> MotKind.DANGEROUS
        "major defect" in lower || Regex("""^reasons?(\(s\))? for (failure|refusal)""").containsMatchIn(lower) -> MotKind.MAJOR
        "minor defect" in lower -> MotKind.MINOR
        lower.startsWith("monitor and repair") || Regex("""^advisory (notice|item|information)""").containsMatchIn(lower) || lower.trimEnd(':') == "advisories" -> MotKind.ADVISORY
        else -> null
    }

    /** The same defect worded the same way, whatever the manual reference printed after it. */
    fun key(text: String): String = text.lowercase().replace(Regex("""\([^()]*(\([^()]*\)[^()]*)*\)|\[[^]]*]"""), " ").replace(Regex("[^a-z0-9]+"), " ").trim()

    /** Which part of the car it's about, so the job lands in the right place. The owner can change it. */
    fun system(text: String): CarSystem {
        val t = text.lowercase()
        fun has(vararg words: String) = words.any { it in t }
        return when {
            has("brake") && !has("brake lamp", "brake light", "stop lamp") -> CarSystem.BRAKES
            has("tyre", "road wheel", "wheel rim") -> CarSystem.TYRES
            has("lamp", "light", "battery", "wiring", "horn", "indicator") -> CarSystem.ELECTRICS
            has("oil leak") -> CarSystem.OIL
            has("exhaust", "emission", "engine", "fuel system") -> CarSystem.ENGINE
            has("clutch", "gearbox", "drive shaft", "driveshaft", "constant velocity") -> CarSystem.GEARBOX
            else -> CarSystem.BODY
        }
    }
}

/** One thing to look at in the driveway before the test. */
data class DrivewayCheck(val name: String, val how: String, val system: CarSystem)

/** What a driver can check without tools. */
object DrivewayChecks {
    const val SOURCE = "SMMT, \"Pass my MOT\", and GOV.UK, \"Car parts checked at an MOT\", both read December 2026"
    val ALL = listOf(
        DrivewayCheck("Lights", "Headlights, sidelights, rear lights, hazards and indicators all work.", CarSystem.ELECTRICS),
        DrivewayCheck("Brake lights", "Ask someone to look, or back up to something that reflects.", CarSystem.ELECTRICS),
        DrivewayCheck("Warning lights", "Engine, ABS, airbag, seatbelt, steering and brake lights come on, then go out.", CarSystem.ELECTRICS),
        DrivewayCheck("Tyres", "At least 1.6 mm of tread, the legal minimum, and no cuts or bulges.", CarSystem.TYRES),
        DrivewayCheck("Windscreen", "No damage wider than 10 mm in front of the driver, or 40 mm anywhere the wipers sweep.", CarSystem.BODY),
        DrivewayCheck("Wipers", "They clear the screen, with no tears in the rubber.", CarSystem.BODY),
        DrivewayCheck("Screenwash", "Topped up and spraying.", CarSystem.BODY),
        DrivewayCheck("Horn", "One short blast.", CarSystem.ELECTRICS),
        DrivewayCheck("Seatbelts and seats", "Each belt is undamaged and locks when tugged sharply. The driver's seat slides.", CarSystem.BODY),
        DrivewayCheck("Mirrors", "All there, secure and not badly cracked.", CarSystem.BODY),
        DrivewayCheck("Doors, bonnet and boot", "They open and latch shut. Front doors open from inside and outside.", CarSystem.BODY),
        DrivewayCheck("Number plates", "Clean, secure and easy to read.", CarSystem.BODY),
        DrivewayCheck("Fuel cap", "It fastens and seals. The tester needs to open it, so leave the key.", CarSystem.BODY),
        DrivewayCheck("Fuel and engine oil", "Enough of both for the test. Let the engine cool before you check the oil.", CarSystem.OIL),
    )
}
