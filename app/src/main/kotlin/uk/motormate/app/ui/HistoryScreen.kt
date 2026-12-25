package uk.motormate.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import uk.motormate.app.domain.CarView
import uk.motormate.app.domain.PackChoice
import uk.motormate.app.domain.PackSection
import uk.motormate.app.domain.historyPack

@Composable
fun HistoryScreen(model: AppViewModel, car: CarView, back: () -> Unit) {
    // Held as names, because Android can save a list of text but not a set of our own things.
    var chosen by rememberSaveable { mutableStateOf(PackChoice().sections.map { it.name }) }
    Page("History pack", back) {
        BigButton("Make the PDF") {
            model.sharePdf("${car.vehicle.name} history", car.historyPack(PackChoice(PackSection.entries.filter { it.name in chosen }.toSet())))
        }
        Faded("The car's history on paper, for a buyer. Receipts can show your name, address or card details, so look through it before you send it.")
        Heading("What goes in")
        PackSection.entries.forEach { s ->
            Toggle(s.label, s.name in chosen, s.detail) { on -> chosen = if (on) chosen + s.name else chosen - s.name }
        }
    }
}
