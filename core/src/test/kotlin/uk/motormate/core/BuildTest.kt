package uk.motormate.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BuildTest {
    private val bumper = PlannedMod("a", "Bumper", listOf("Front bumper"))
    private val lights = PlannedMod("b", "Headlights", listOf("the front bumper", "Headlights"))
    private val camera = PlannedMod("c", "Camera", listOf("Boot trim"))
    private val fogs = PlannedMod("d", "Fog lights", listOf("headlights"))

    @Test fun `mods that need the same things off are grouped`() {
        val g = BuildPlan.shared(listOf(bumper, camera, lights, fogs)).single()
        assertEquals(setOf("a", "b", "d"), g.mods.map { it.id }.toSet())
        assertEquals(listOf("Front bumper", "Headlights"), g.comesOff)
        assertTrue(BuildPlan.shared(listOf(bumper, camera)).isEmpty())
        assertTrue(BuildPlan.shared(listOf(PlannedMod("x", "X", emptyList()), PlannedMod("y", "Y", emptyList()))).isEmpty())
    }

    @Test fun `things come off once and go back in reverse`() {
        assertEquals(
            listOf("Take off: Front bumper", "Take off: Headlights", "Fit: Bumper", "Fit: Headlights", "Put back: Headlights", "Put back: Front bumper"),
            BuildPlan.steps(listOf(bumper, lights)),
        )
    }
}
