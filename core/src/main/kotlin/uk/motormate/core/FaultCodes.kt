package uk.motormate.core

data class CodeMeaning(val meaning: String, val source: String, val sourceUrl: String? = null)

object FaultCodes {
    private val FORMAT = Regex("^[PCBU][0-3][0-9A-F]{3}$")

    /** Tidies what was typed: "p 0o16" becomes "P0016". The letter O is never valid after the first character. */
    fun tidy(input: String): String {
        val s = input.uppercase().filter { it.isLetterOrDigit() }
        if (s.isEmpty()) return s
        return s.take(1) + s.drop(1).replace('O', '0').replace('I', '1')
    }

    fun isValid(code: String): Boolean = FORMAT.matches(code)

    fun problemWith(input: String): String? {
        val code = tidy(input)
        return when {
            code.isEmpty() -> "Type the code from the scanner, such as P0016."
            code.first() !in "PCBU" -> "Codes start with P, C, B or U."
            code.length < 5 -> "Codes have a letter and four characters, such as P0016."
            !isValid(code) -> "$code isn't a standard code. Check it against the scanner."
            else -> null
        }
    }

    /** What the shape of the code says by itself, which is true of any car. */
    fun family(code: String): String {
        val area = when (code.first()) {
            'P' -> "Engine or gearbox"
            'C' -> "Chassis, such as brakes or steering"
            'B' -> "Body"
            else -> "Communication between the car's computers"
        }
        return "$area code"
    }

    fun system(code: String): CarSystem = when {
        code.startsWith("P07") || code.startsWith("P08") -> CarSystem.GEARBOX
        code.startsWith("P") -> CarSystem.ENGINE
        code.startsWith("C") -> CarSystem.BRAKES
        code.startsWith("B") -> CarSystem.BODY
        else -> CarSystem.ELECTRICS
    }

    /** Only meanings checked against a source go in here. Everything else asks the owner to look it up. */
    private val CHECKED = mapOf(
        "P0016" to CodeMeaning(
            "Crankshaft and camshaft positions don't match (bank 1, sensor A). The engine computer sees the intake " +
                "camshaft out of step with the crankshaft.",
            "Toyota 1NR-FE engine section, 2012 Scion iQ repair manual",
            "https://manuals.autorepairshq.com/Scion/2012/iQ%20L4-1.3L%20%281NR-FE%29/Repair%20and%20Diagnosis/" +
                "A%20L%20L%20%20Diagnostic%20Trouble%20Codes%20%28%20DTC%20%29/Testing%20and%20Inspection/P%20Code%20Charts/P0016",
        ),
    )

    fun checkedMeaning(code: String): CodeMeaning? = CHECKED[code]
}
