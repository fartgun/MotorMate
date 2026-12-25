package uk.motormate.app.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uk.motormate.app.domain.CarView
import uk.motormate.core.CheapFuel
import uk.motormate.core.FuelOffer
import uk.motormate.core.Place
import uk.motormate.core.PumpFuel
import uk.motormate.core.daysText
import uk.motormate.core.litres
import uk.motormate.core.parseLitres
import uk.motormate.core.pounds
import uk.motormate.core.uk
import java.time.temporal.ChronoUnit
import java.util.Locale

private const val PRICE_PAGE = "https://www.gov.uk/guidance/access-the-latest-fuel-prices-and-forecourt-data-via-api-or-email"

/** Cheapest fill-up nearby, from the file the owner downloads. MotorMate itself never goes online for it. */
@Composable
fun PricesScreen(model: AppViewModel, car: CarView, back: () -> Unit) {
    val links = LocalUriHandler.current
    val file by model.prices.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { model.loadPrices() }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(model::readPrices) }
    var here by remember { mutableStateOf<Place?>(null) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { model.whereAmI { p -> here = p } }

    var fuel by rememberSaveable { mutableStateOf(if (car.vehicle.fuel.contains("diesel", true)) PumpFuel.B7S else PumpFuel.E10) }
    var postcode by rememberSaveable { mutableStateOf("") }
    var typedMpg by rememberSaveable { mutableStateOf("") }
    var amount by rememberSaveable { mutableStateOf(car.entries.firstNotNullOfOrNull { it.fuel?.ml }?.let { litres(it).removeSuffix(" L") } ?: "30") }

    Page("Cheaper fuel nearby", back) {
        val f = file
        if (f == null) {
            Text("The government publishes every forecourt's prices in a file, updated twice a day. Download it on this phone, then choose it here.")
            QuietButton("Open the GOV.UK page") { links.openUri(PRICE_PAGE) }
            BigButton("Choose the file") { pick.launch(arrayOf("text/*", "application/octet-stream", "application/vnd.ms-excel")) }
            return@Page
        }
        val age = f.updated?.let { ChronoUnit.DAYS.between(it, car.today) }
        if (age == null || age > 2) Warning(if (age == null) "The file doesn't say how old its prices are." else "These prices are ${daysText(age)} old, so they may be wrong by now.")
        Choice(PumpFuel.entries, fuel, { it.label }) { fuel = it }
        Input("How much", amount, { amount = it }, keyboard = KeyboardType.Decimal, suffix = "litres")
        Input("Near this postcode", postcode, { postcode = it.uppercase().take(8); here = null }, hint = if (here != null) "Using where you are now." else "The first half is enough.")
        if (car.fuel.averageMpg == null) Input("The car's mpg, if you know it", typedMpg, { typedMpg = it }, keyboard = KeyboardType.Decimal, hint = "So the drive there counts. MotorMate works it out itself after two full tanks.")
        QuietButton("Use where I am") { ask.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }

        val from = here ?: f.placeOf(postcode)
        val ml = parseLitres(amount)?.takeIf { it > 0 }
        when {
            from == null && postcode.length >= 2 -> Faded("No forecourt in the file shares that postcode. Try the first half of one nearby.")
            ml == null -> Faded("Type how many litres you want.")
            from != null -> {
                val mpg = car.fuel.averageMpg ?: typedMpg.toDoubleOrNull()?.takeIf { it in 5.0..150.0 }
                val found = CheapFuel.near(f, from, fuel, ml, mpg)
                val best = found.best
                if (best == null) Faded("No ${fuel.label.lowercase()} prices within 10 miles.")
                else {
                    Heading("Best for ${litres(ml)}")
                    Text(best.station.name, style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "${price(best)} a litre, ${pounds(best.totalPence)} in all." + when {
                            found.nearest == best -> " It's also the nearest."
                            found.saving > 0 -> " That saves ${pounds(found.saving)} over the nearest, ${found.nearest!!.station.name}."
                            else -> ""
                        },
                    )
                    car.fuel.pencePerLitre?.let { Faded("You last paid ${perMileText(it)} a litre.") }
                    QuietButton("Open in maps") { model.openLink("geo:${best.station.place.lat},${best.station.place.lon}?q=${best.station.place.lat},${best.station.place.lon}") }
                    Column {
                        found.offers.take(10).forEach { o ->
                            LineItem(
                                o.station.name, "${price(o)} a litre, about ${String.format(Locale.UK, "%.1f", o.miles)} miles" + (o.drivePence?.let { ", ${pounds(it)} of fuel to get there and back" } ?: ""),
                                { model.openLink("geo:${o.station.place.lat},${o.station.place.lon}?q=${o.station.place.lat},${o.station.place.lon}") }, trailing = pounds(o.totalPence),
                            )
                            Rule()
                        }
                    }
                    Faded(
                        "Distances are a straight line plus 30%, not a route." +
                            if (mpg == null) " The drive isn't counted yet, because the car's mpg isn't known." else " The drive is counted at ${String.format(Locale.UK, "%.1f", mpg)} mpg.",
                    )
                }
            }
        }
        Faded("${f.stations.size} forecourts${f.updated?.let { ", updated ${it.uk()}" }.orEmpty()}. Source: Fuel Finder, GOV.UK, under the Open Government Licence v3.0.", style = MaterialTheme.typography.bodySmall)
        QuietButton("Get a newer file") { links.openUri(PRICE_PAGE) }
        QuietButton("Choose the file") { pick.launch(arrayOf("text/*", "application/octet-stream", "application/vnd.ms-excel")) }
    }
}

private fun price(o: FuelOffer) = String.format(Locale.UK, "%.1fp", o.pencePerLitre)
