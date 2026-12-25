package uk.motormate.core

/** How far along a planned mod is. Names are stored: never rename one. */
enum class ModStatus(val label: String) { IDEA("Idea"), SAVING("Saving"), ORDERED("Ordered"), FITTED("Fitted") }

/** A mod as far as grouping is concerned. */
data class PlannedMod(val id: String, val name: String, val comesOff: List<String>)

/** Something that has to come off for more than one mod, so it may as well only come off once. */
data class SharedWork(val comesOff: List<String>, val mods: List<PlannedMod>)

object BuildPlan {
    fun lines(text: String): List<String> = text.lines().map { it.trim().trimStart('-', '•', '*').trim() }.filter { it.isNotEmpty() }

    private fun key(text: String) = text.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim().removePrefix("the ")

    /** Mods joined by anything they share, directly or through another mod. Biggest groups first. */
    fun shared(mods: List<PlannedMod>): List<SharedWork> {
        val left = mods.filter { it.comesOff.isNotEmpty() }.toMutableList()
        val out = mutableListOf<SharedWork>()
        while (left.isNotEmpty()) {
            val group = mutableListOf(left.removeAt(0))
            while (true) {
                val keys = group.flatMap { g -> g.comesOff.map(::key) }.toSet()
                val next = left.filter { m -> m.comesOff.any { key(it) in keys } }
                if (next.isEmpty()) break
                group += next
                left -= next.toSet()
            }
            val common = group.flatMap { g -> g.comesOff.distinctBy(::key) }.groupBy(::key).values.filter { it.size > 1 }.map { it.first() }
            if (group.size > 1) out += SharedWork(common, group)
        }
        return out.sortedByDescending { it.mods.size }
    }

    /** Steps for fitting some mods together: everything off once, the mods on, then back together in reverse. */
    fun steps(mods: List<PlannedMod>): List<String> {
        val off = mods.flatMap { it.comesOff }.distinctBy(::key)
        return off.map { "Take off: $it" } + mods.map { "Fit: ${it.name}" } + off.reversed().map { "Put back: $it" }
    }
}
