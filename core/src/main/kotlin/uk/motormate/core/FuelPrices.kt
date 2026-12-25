package uk.motormate.core

import java.io.Reader
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Fuels as the government's file names them. */
enum class PumpFuel(val label: String, internal val column: String) {
    E10("Petrol (E10)", "E10"),
    E5("Super (E5)", "E5"),
    B7S("Diesel", "B7S"),
    B7P("Premium diesel", "B7P"),
}

data class Place(val lat: Double, val lon: Double)

data class Station(val id: String, val name: String, val brand: String, val postcode: String, val place: Place, val pencePerLitre: Map<PumpFuel, Double>)

class NotAPriceFile(message: String) : Exception(message)

/** The government's Fuel Finder file, as downloaded from GOV.UK. */
class PriceFile(val stations: List<Station>, val updated: LocalDate?) {

    /** Finds a rough position from a postcode by averaging the forecourts that share the most of it. */
    fun placeOf(postcode: String): Place? {
        val p = tidy(postcode)
        if (p.length < 2) return null
        // Whole postcode, then the sector (NP4 6), then the district (NP4).
        val tries = listOfNotNull(p, p.dropLast(2).takeIf { p.length >= 5 }, p.dropLast(3).takeIf { p.length >= 5 }).distinct()
        return tries.firstNotNullOfOrNull { t ->
            val near = stations.filter { s ->
                val q = tidy(s.postcode)
                q.length >= 5 && if (t.length >= 5 && t == p) q == t else if (t.length == p.length - 2) q.dropLast(2) == t else q.dropLast(3) == t
            }
            if (near.isEmpty()) null else Place(near.map { it.place.lat }.average(), near.map { it.place.lon }.average())
        }
    }

    companion object {
        private const val P = "forecourts."
        private val STAMP = DateTimeFormatter.ofPattern("EEE MMM dd yyyy", Locale.ENGLISH)

        fun tidy(postcode: String) = postcode.uppercase().filter(Char::isLetterOrDigit)

        fun read(reader: Reader): PriceFile {
            val rows = csv(reader.buffered()).iterator()
            val head = if (rows.hasNext()) rows.next().map { it.trim('\uFEFF', ' ') } else emptyList()
            fun col(name: String) = head.indexOf(name)
            val lat = col("${P}location.latitude")
            val lon = col("${P}location.longitude")
            val fuels = PumpFuel.entries.map { it to col("${P}fuel_price.${it.column}") }.filter { it.second >= 0 }
            if (lat < 0 || lon < 0 || fuels.isEmpty()) throw NotAPriceFile("That isn't the Fuel Finder price file from GOV.UK, or its layout has changed.")
            val id = col("${P}node_id")
            val name = col("${P}trading_name")
            val brand = col("${P}brand_name")
            val postcode = col("${P}location.postcode")
            val closed = listOf(col("${P}temporary_closure"), col("${P}permanent_closure"))
            val stamp = col("latest_update_timestamp")
            var newest: LocalDate? = null
            val out = mutableListOf<Station>()
            rows.forEach { r ->
                fun at(i: Int) = r.getOrNull(i)?.trim().orEmpty()
                date(at(stamp))?.let { d -> if (newest == null || d > newest!!) newest = d }
                if (closed.any { at(it).equals("true", true) }) return@forEach
                val place = Place(at(lat).toDoubleOrNull() ?: return@forEach, at(lon).toDoubleOrNull() ?: return@forEach)
                // Anything outside the UK is a typing slip in the file.
                if (place.lat !in 49.0..61.5 || place.lon !in -9.0..2.5) return@forEach
                val prices = fuels.mapNotNull { (f, i) -> pence(at(i))?.let { f to it } }.toMap()
                if (prices.isNotEmpty()) out += Station(at(id).ifEmpty { "${place.lat},${place.lon}" }, nice(at(name).ifEmpty { at(brand) }), nice(at(brand)), at(postcode).uppercase(), place, prices)
            }
            return PriceFile(out, newest)
        }

        /** Stations type these by hand, so pounds (1.329) and tenths of a penny (1329) turn up. Anything still silly is dropped. */
        internal fun pence(text: String): Double? {
            val n = text.toDoubleOrNull() ?: return null
            val p = when {
                n in 0.8..3.5 -> n * 100
                n in 800.0..3500.0 -> n / 10
                else -> n
            }
            return p.takeIf { it in 80.0..350.0 }
        }

        private fun date(text: String): LocalDate? = try {
            if (text.length >= 15 && text[0].isLetter()) LocalDate.parse(text.take(15), STAMP) else LocalDate.parse(text.take(10))
        } catch (_: DateTimeParseException) {
            null
        }

        private fun nice(text: String) = if (text.any(Char::isLowerCase)) text else text.lowercase().replace(Regex("""\b[a-z]""")) { it.value.uppercase() }

        /** Rows of a CSV, allowing quoted commas, quotes and line breaks. */
        private fun csv(reader: Reader): Sequence<List<String>> = sequence {
            val cell = StringBuilder()
            var row = mutableListOf<String>()
            var quoted = false
            var c = reader.read()
            while (c >= 0) {
                val ch = c.toChar()
                var next = -2
                when {
                    quoted && ch == '"' -> { next = reader.read(); if (next == '"'.code) { cell.append('"'); next = -2 } else quoted = false }
                    quoted -> cell.append(ch)
                    ch == '"' -> quoted = true
                    ch == ',' -> { row += cell.toString(); cell.clear() }
                    ch == '\n' -> { row += cell.toString(); cell.clear(); yield(row); row = mutableListOf() }
                    ch != '\r' -> cell.append(ch)
                }
                c = if (next == -2) reader.read() else next
            }
            if (cell.isNotEmpty() || row.isNotEmpty()) { row += cell.toString(); yield(row) }
        }
    }
}

/** A forecourt with what a fill-up there really costs, counting the drive there and back when the car's mpg is known. */
data class FuelOffer(val station: Station, val pencePerLitre: Double, val miles: Double, val drivePence: Int?, val totalPence: Int)

data class FuelChoice(val offers: List<FuelOffer>, val nearest: FuelOffer?) {
    val best get() = offers.firstOrNull()

    /** What going to the best one saves over the nearest one. */
    val saving: Int get() = if (best == null || nearest == null) 0 else nearest.totalPence - best!!.totalPence
}

object CheapFuel {
    /** Roads wander. This is a rule of thumb, not a route, and the screen says so. */
    const val ROAD_FACTOR = 1.3

    fun near(file: PriceFile, from: Place, fuel: PumpFuel, ml: Int, mpg: Double?, withinMiles: Double = 10.0): FuelChoice {
        val offers = file.stations.mapNotNull { s ->
            val price = s.pencePerLitre[fuel] ?: return@mapNotNull null
            val miles = milesApart(from, s.place) * ROAD_FACTOR
            if (miles > withinMiles) return@mapNotNull null
            val drive = mpg?.takeIf { it > 0 }?.let { (2 * miles / it * LITRES_PER_UK_GALLON * price).roundToInt() }
            FuelOffer(s, price, miles, drive, (ml / 1000.0 * price).roundToInt() + (drive ?: 0))
        }
        return FuelChoice(offers.sortedWith(compareBy({ it.totalPence }, { it.miles })), offers.minByOrNull { it.miles })
    }

    internal fun milesApart(a: Place, b: Place): Double {
        fun r(d: Double) = Math.toRadians(d)
        val h = sin(r(b.lat - a.lat) / 2).pow(2) + cos(r(a.lat)) * cos(r(b.lat)) * sin(r(b.lon - a.lon) / 2).pow(2)
        return 2 * 3958.8 * asin(sqrt(h))
    }
}
