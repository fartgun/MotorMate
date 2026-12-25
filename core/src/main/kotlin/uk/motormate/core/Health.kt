package uk.motormate.core

import java.time.LocalDate

enum class Status(val label: String) { STOP("Stop"), ATTENTION("Needs attention"), OK("Fine"), UNKNOWN("Not known") }

data class SystemHealth(val system: CarSystem, val status: Status, val reasons: List<String>)

data class JobDue(val jobId: String, val name: String, val system: CarSystem, val due: Due)

/** Every status comes with the evidence for it. With no evidence, the answer is "not known", not "fine". */
object Health {
    fun of(today: LocalDate, moments: List<Moment>, jobs: List<JobDue>, oilCheckEveryDays: Int, oilUse: OilSummary? = null): List<SystemHealth> =
        CarSystem.entries.map { system ->
            val stop = mutableListOf<String>()
            val attention = mutableListOf<String>()
            val fine = mutableListOf<String>()

            Story.openCodes(moments).filter { FaultCodes.system(it.code!!) == system }.forEach {
                attention += "${it.code} seen ${it.date.uk()} and not cleared since"
            }
            Story.openSymptoms(moments).filter { it.system == system }.forEach {
                if (it.danger != null) stop += "${it.danger.label}, logged ${it.date.uk()}. ${it.danger.advice}"
                else attention += "Symptom still open: ${it.title}"
            }
            jobs.filter { it.system == system }.forEach {
                when (it.due.state) {
                    Due.State.OVERDUE, Due.State.SOON -> attention += "${it.name}. ${it.due.reason}"
                    Due.State.OK -> fine += "${it.name}. ${it.due.reason}"
                    else -> Unit
                }
            }
            if (system == CarSystem.OIL) oil(today, moments, oilCheckEveryDays, oilUse, stop, attention, fine)

            if (fine.isEmpty()) {
                moments.filter { it.system == system && it.type != EntryType.SYMPTOM }.maxWithOrNull(STORY_ORDER)
                    ?.let { fine += "${it.title}, ${it.date.uk()}" }
            }
            when {
                stop.isNotEmpty() -> SystemHealth(system, Status.STOP, stop + attention)
                attention.isNotEmpty() -> SystemHealth(system, Status.ATTENTION, attention)
                fine.isNotEmpty() -> SystemHealth(system, Status.OK, fine)
                else -> SystemHealth(system, Status.UNKNOWN, listOf("Nothing logged yet"))
            }
        }

    private fun oil(
        today: LocalDate, moments: List<Moment>, checkEvery: Int, use: OilSummary?,
        stop: MutableList<String>, attention: MutableList<String>, fine: MutableList<String>,
    ) {
        val known = moments.filter { it.isOilChange || it.oilAction != null }.maxWithOrNull(STORY_ORDER)
        if (known == null) {
            attention += "No oil check logged. Check the dipstick"
            return
        }
        val days = known.date.daysTo(today)
        val level = known.oilPercent
        if (use?.checkNow == true && (level == null || level > 25)) attention += "Oil is probably getting low. Check the dipstick"
        when {
            level != null && level <= 0 ->
                stop += "Oil was at or below the minimum mark on ${known.date.uk()}. Top it up before driving"
            level != null && level <= 25 -> attention += "Oil was near the minimum mark on ${known.date.uk()}"
        }
        if (days > checkEvery) attention += "Oil not checked for ${daysText(days)}"
        else if (attention.isEmpty() && (level == null || level > 25)) fine += "${if (known.isOilChange) "Oil changed" else "Oil checked"} ${known.date.uk()}"
    }
}
