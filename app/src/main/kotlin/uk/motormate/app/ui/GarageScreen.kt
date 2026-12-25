package uk.motormate.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import uk.motormate.app.R
import uk.motormate.app.domain.CarView
import uk.motormate.app.domain.NextUp
import uk.motormate.app.domain.Renewal
import uk.motormate.core.Costs
import uk.motormate.core.EntryType
import uk.motormate.core.SystemHealth
import uk.motormate.core.daysText
import uk.motormate.core.pounds
import uk.motormate.core.uk
import java.util.Locale

@Composable
fun GarageScreen(car: CarView, running: String?, go: (String) -> Unit, tabs: @Composable () -> Unit) {
    Page(
        car.vehicle.name,
        actions = { IconButton({ go(Routes.CARS) }, Modifier.size(TOUCH)) { Icon(painterResource(R.drawable.ic_garage), "Change car") } },
        bottom = { Column { QuickKeys(go); tabs() } },
    ) {
        if (running != null) BigButton("Carry on: $running") { go(Routes.JOB_MODE) }
        if (car.vehicle.archived) Faded("Archived. ${car.vehicle.archivedReason}")
        val now = car.now
        if (now == null) {
            Warning("Log the mileage on the dashboard and MotorMate can start working things out.")
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OdometerDrum(now)
                val last = car.readings.maxWithOrNull(compareBy({ it.date }, { it.miles }))!!
                Faded(
                    when {
                        !now.estimated || last.date == car.today -> "Read today"
                        now.atLeast -> "At least this. Last read ${last.date.uk()}."
                        else -> "Estimated from recent driving. Last read ${last.date.uk()}."
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        Heading("What's next")
        if (car.nextUp.isEmpty()) Faded("Nothing due. Add service jobs in Workshop to be told when they're coming up.")
        Column {
            car.nextUp.take(3).forEachIndexed { i, item ->
                if (i > 0) Rule()
                NextLine(i + 1, item, go)
            }
        }

        Heading("Is it alright?")
        Column {
            car.health.sortedBy { it.status.ordinal }.forEachIndexed { i, h ->
                if (i > 0) Rule()
                HealthLine(h)
            }
        }

        Heading("What it costs")
        CostLines(car, go)

        if (car.renewals.isNotEmpty()) {
            Heading("Paperwork")
            Column { car.renewals.forEach { RenewalLine(it) { go(Routes.entry(it.entryId)) } } }
        }
    }
}

@Composable
private fun NextLine(number: Int, item: NextUp, go: (String) -> Unit) {
    val p = LocalPalette.current
    LineItem(
        item.title, item.reason,
        onClick = {
            go(
                when (val t = item.target) {
                    is NextUp.Target.OpenEntry -> Routes.entry(t.id)
                    is NextUp.Target.OpenCase -> Routes.case(t.code)
                    NextUp.Target.OpenMoney -> Routes.MONEY
                    NextUp.Target.OpenMot -> Routes.MOT
                    is NextUp.Target.OpenMod -> Routes.mod(t.id)
                    is NextUp.Target.OpenJob -> Routes.job(t.id)
                    NextUp.Target.LogOil -> Routes.add(EntryType.OIL)
                },
            )
        },
        leading = {
            Text(number.toString(), Modifier.size(width = 22.dp, height = 36.dp), style = MaterialTheme.typography.headlineMedium, color = p.needle)
        },
    )
}

@Composable
private fun HealthLine(h: SystemHealth) {
    var open by rememberSaveable(h.system) { mutableStateOf(false) }
    val more = h.reasons.size > 1
    Column(
        Modifier.fillMaxWidth().then(if (more) Modifier.clickable(onClickLabel = if (open) "Show less" else "Show all reasons") { open = !open } else Modifier)
            .heightIn(min = TOUCH).padding(vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(h.system.label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            StatusMark(h.status)
        }
        Faded(h.reasons.first() + if (more && !open) " (and ${h.reasons.size - 1} more)" else "")
        AnimatedVisibility(open) { Column { h.reasons.drop(1).forEach { Faded(it) } } }
    }
}

@Composable
private fun CostLines(car: CarView, go: (String) -> Unit) {
    val c = car.trueCost()
    if (c == null) Faded("No costs logged yet. Add a price to a fill-up, part or job and it counts here.")
    else {
        val perMile = c.pencePerMile
        val perMonth = c.perMonth
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (perMile != null) Figure(perMileText(perMile), "a mile")
            if (perMonth != null) Figure(pounds(perMonth), "a month")
            car.fuel.averageMpg?.let { Figure(String.format(Locale.UK, "%.1f", it), "mpg") }
            if (perMile == null || perMonth == null) Figure(pounds(car.spentLast30Days), "last 30 days")
        }
        if (perMile == null) Faded("Cost per mile appears once there are ${Costs.MIN_MILES} miles of costs to go on.")
    }
    QuietButton("See where it goes") { go(Routes.MONEY) }
}

@Composable
fun Figure(value: String, label: String) = Column {
    Text(value, style = MaterialTheme.typography.headlineMedium)
    Faded(label, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun RenewalLine(r: Renewal, onClick: () -> Unit) {
    val state = when {
        r.daysLeft < 0 -> "Ran out"
        r.daysLeft == 0L -> "Today"
        else -> daysText(r.daysLeft)
    }
    LineItem(r.type.label, "Runs out ${r.expires.uk()}", onClick, trailing = state)
}

private val KEYS = listOf(
    Triple(EntryType.ODOMETER, "Odometer", R.drawable.ic_odometer),
    Triple(EntryType.FAULT, "Code", R.drawable.ic_code),
    Triple(EntryType.OIL, "Oil", R.drawable.ic_oil),
    Triple(EntryType.FUEL, "Fuel", R.drawable.ic_fuel),
)

/** The things logged most, always in thumb reach. */
@Composable
private fun QuickKeys(go: (String) -> Unit) {
    val p = LocalPalette.current
    var sheet by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().background(p.panel).padding(horizontal = 8.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        KEYS.forEach { (type, label, icon) -> Key(label, icon, Modifier.weight(1f)) { go(Routes.add(type)) } }
        Key("Other", R.drawable.ic_add, Modifier.weight(1f)) { sheet = true }
    }
    if (sheet) AddSheet(onClose = { sheet = false }) { sheet = false; go(Routes.add(it)) }
}

@Composable
private fun Key(label: String, icon: Int, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    Column(
        modifier.clip(RoundedCornerShape(8.dp)).background(p.raised).border(1.dp, p.rule, RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClick = onClick).padding(vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(painterResource(icon), null, Modifier.size(26.dp), tint = p.needle)
        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

/** Trips are added by the trip detector in a later phase, and parts come off from the part's own page. */
private val ADDABLE = EntryType.entries - EntryType.TRIP - EntryType.PART_REMOVED

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddSheet(onClose: () -> Unit, onPick: (EntryType) -> Unit) {
    val p = LocalPalette.current
    ModalBottomSheet(onClose, containerColor = p.panel) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("What happened?", style = MaterialTheme.typography.headlineSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = 2) {
                ADDABLE.forEach { type ->
                    Box(
                        Modifier.weight(1f).heightIn(min = TOUCH).clip(RoundedCornerShape(8.dp)).background(p.raised)
                            .clickable(role = Role.Button) { onPick(type) }.padding(16.dp),
                    ) { Text(type.label, style = MaterialTheme.typography.titleMedium) }
                }
            }
        }
    }
}
