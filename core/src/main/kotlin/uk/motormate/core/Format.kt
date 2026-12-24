package uk.motormate.core

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val UK_DATE = DateTimeFormatter.ofPattern("dd/MM/uuuu", Locale.UK).withResolverStyle(ResolverStyle.STRICT)
private val UK_DATE_LENIENT = DateTimeFormatter.ofPattern("d/M/uuuu", Locale.UK).withResolverStyle(ResolverStyle.STRICT)

fun LocalDate.uk(): String = format(UK_DATE)

/** Reads dd/mm/yyyy, also accepting single digits. Returns null for anything else, including 31/02. */
fun parseUkDate(text: String): LocalDate? = try {
    LocalDate.parse(text.trim(), UK_DATE_LENIENT)
} catch (_: DateTimeParseException) {
    null
}

fun Int.grouped(): String = String.format(Locale.UK, "%,d", this)

fun milesText(miles: Int): String = "${miles.grouped()} ${if (abs(miles) == 1) "mile" else "miles"}"

fun daysText(days: Long): String = "${days.toInt().grouped()} ${if (abs(days) == 1L) "day" else "days"}"

fun pounds(pence: Int): String {
    val sign = if (pence < 0) "-" else ""
    val p = abs(pence)
    return String.format(Locale.UK, "%s£%,d.%02d", sign, p / 100, p % 100)
}

/** "12.5" or "£1,250" to pence. Null when it isn't a plain amount of money. */
fun parsePounds(text: String): Int? {
    val clean = text.trim().removePrefix("£").replace(",", "")
    if (!Regex("""\d{1,7}(\.\d{0,2})?""").matches(clean)) return null
    return clean.toBigDecimal().movePointRight(2).toInt()
}

/** "113,440" to 113440. Rejects decimals, so 11344.0 can't quietly become a reading ten times out. */
fun parseMiles(text: String): Int? {
    val clean = text.trim().replace(",", "").replace(" ", "")
    if (!Regex("""\d{1,7}""").matches(clean)) return null
    return clean.toInt()
}

/** Litres typed as "0.5" to millilitres. */
fun parseLitres(text: String): Int? {
    val clean = text.trim().replace(",", "")
    if (!Regex("""\d{1,4}(\.\d{0,3})?""").matches(clean)) return null
    return (clean.toDouble() * 1000).roundToInt()
}

fun litres(ml: Int): String = String.format(Locale.UK, "%.2f", ml / 1000.0).trimEnd('0').trimEnd('.') + " L"
