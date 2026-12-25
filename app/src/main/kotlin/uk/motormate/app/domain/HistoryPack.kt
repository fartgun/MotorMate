package uk.motormate.app.domain

import kotlinx.serialization.Serializable
import uk.motormate.app.data.FullEntry
import uk.motormate.app.data.isPicture
import uk.motormate.core.EntryType
import uk.motormate.core.grouped
import uk.motormate.core.litres
import uk.motormate.core.pounds
import uk.motormate.core.uk

enum class PackSection(val label: String, val detail: String) {
    WORK("Servicing and parts", "Jobs done, parts fitted and mods"),
    MOT("MOTs", "Results, mileages and what the tester found"),
    OIL("Oil", "Top-ups and dipstick checks"),
    FAULTS("Faults and symptoms", "Codes seen and cleared, and noises"),
    MPG("Fuel economy", "The average, not every fill-up"),
    COSTS("Prices", "What each job and part cost"),
    NOTES("My notes", "What you typed on each entry"),
    PHOTOS("Receipts and photos", "Pictures attached to what's included"),
    REGISTRATION("Registration", "The number plate, on the first line"),
    VIN("VIN", "The chassis number. Share it only with a serious buyer"),
}

@Serializable
data class PackChoice(val sections: Set<PackSection> = PackSection.entries.toSet() - PackSection.VIN - PackSection.OIL)

/** The car's whole history for a buyer. The owner picks what goes in, and the page says that they did. */
fun CarView.historyPack(choice: PackChoice): Doc {
    val want = choice.sections
    val prices = PackSection.COSTS in want
    val blocks = mutableListOf<Doc.Block>()
    val shown = mutableListOf<FullEntry>()

    fun about(e: FullEntry): String = listOfNotNull(
        titleOf(e),
        part(e.partEvent?.partId)?.let { p -> listOf(p.brand, p.partNumber).filter { it.isNotBlank() }.joinToString(" ").ifBlank { null } },
        part(e.partEvent?.partId)?.takeIf { e.entry.type == EntryType.PART_FITTED }?.warrantyEnds?.takeIf { it >= today }?.let { "Warranty until ${it.uk()}" },
        e.oil?.addedMl?.let { "${litres(it)} added" },
        e.symptom?.resolvedOn?.let { "Sorted ${it.uk()}" },
        e.motItems.sortedBy { it.kind }.joinToString("; ") { "${it.kind.label}: ${it.text}" }.ifBlank { null },
        e.entry.notes.takeIf { PackSection.NOTES in want && it.isNotBlank() },
    ).joinToString(". ")

    fun table(heading: String, types: Set<EntryType>, costs: Boolean = prices) {
        val rows = entries.filter { it.entry.type in types }
        if (rows.isEmpty()) return
        shown += rows
        blocks += Doc.Heading(heading)
        val cost = costs && rows.any { it.entry.costPence != null }
        blocks += Doc.Table(
            if (cost) listOf(2, 2, 6, 2) else listOf(2, 2, 8), listOf("Date", "Miles", "What") + if (cost) listOf("Cost") else emptyList(),
            rows.map { e ->
                val m = milesFor(e)
                listOf(
                    (if (e.entry.dateApprox) "~" else "") + e.entry.date.uk(),
                    m?.let { (if (it.atMost) "< " else if (it.estimated) "~" else "") + it.miles.grouped() }.orEmpty(), about(e),
                ) + if (cost) listOf(e.entry.costPence?.let(::pounds).orEmpty()) else emptyList()
            },
        )
    }

    val bought = entries.lastOrNull { it.entry.type == EntryType.PURCHASE }
    val facts = listOfNotNull(
        bought?.let { "Owned since ${it.entry.date.uk()}." },
        renewals.firstOrNull { it.type == EntryType.MOT }?.let { if (it.daysLeft >= 0) "MOT until ${it.expires.uk()}." else "The MOT ran out on ${it.expires.uk()}." }?.takeIf { PackSection.MOT in want },
        fuel.averageMpg?.takeIf { PackSection.MPG in want }?.let { String.format(java.util.Locale.UK, "Averages %.1f mpg over %d full tanks.", it, fuel.tanks.count { t -> t.doubt == null }) },
        if (PackSection.VIN in want && vehicle.vin.isNotBlank()) "VIN ${vehicle.vin}." else null,
    )
    if (facts.isNotEmpty()) blocks += Doc.Para(facts.joinToString(" "))
    if (PackSection.WORK in want) table("Servicing, parts and mods", setOf(EntryType.SERVICE, EntryType.PART_FITTED, EntryType.PART_REMOVED, EntryType.MOD))
    if (PackSection.MOT in want) table("MOTs", setOf(EntryType.MOT))
    if (PackSection.FAULTS in want) table("Faults and symptoms", setOf(EntryType.FAULT, EntryType.SYMPTOM), costs = false)
    if (PackSection.OIL in want) table("Oil", setOf(EntryType.OIL), costs = false)

    if (PackSection.PHOTOS in want) {
        val withPhotos = shown.filter { e -> e.attachments.any { it.isPicture } }
        if (withPhotos.isNotEmpty()) blocks += Doc.Heading("Receipts and photos")
        withPhotos.forEach { e ->
            blocks += Doc.Para("${titleOf(e)}, ${e.entry.date.uk()}", keepWithNext = true)
            blocks += Doc.Pictures(e.attachments.filter { it.isPicture }.map { it.fileName }, across = 2)
        }
    }
    if (shown.isEmpty()) blocks += Doc.Para("Nothing chosen has any history yet.")
    val miles = now?.let { (if (it.atLeast) "at least " else if (it.estimated) "about " else "") + "${it.miles.grouped()} miles" }
    return Doc(
        carLine(),
        listOfNotNull(vehicle.registration.ifBlank { null }?.takeIf { PackSection.REGISTRATION in want }, miles, "printed ${today.uk()}").joinToString(" · "),
        blocks, "Kept by the owner in MotorMate, who chose what to include. ~ marks an estimate.",
    )
}
