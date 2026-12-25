package uk.motormate.core

/** Everything that can happen to a car. Names are stored in the database and in exports: never rename one. */
enum class EntryType(val label: String) {
    ODOMETER("Odometer"),
    FUEL("Fill-up"),
    TRIP("Trip"),
    SHIFT("Work shift"),
    OIL("Oil"),
    SERVICE("Service job"),
    PART_FITTED("Part fitted"),
    PART_REMOVED("Part removed"),
    FAULT("Fault code"),
    SYMPTOM("Symptom"),
    MOT("MOT"),
    TAX("Tax"),
    INSURANCE("Insurance"),
    PURCHASE("Purchase"),
    MOD("Mod"),
    NOTE("Note"),
}

enum class CarSystem(val label: String) {
    ENGINE("Engine"),
    OIL("Oil"),
    BRAKES("Brakes"),
    TYRES("Tyres"),
    GEARBOX("Clutch and gearbox"),
    ELECTRICS("Electrics"),
    BODY("Body"),
}

enum class FaultAction(val label: String) { SEEN("Seen"), CLEARED("Cleared") }

enum class OilAction(val label: String) { LEVEL("Dipstick check"), TOP_UP("Top-up") }

/** Warnings where the advice is to stop driving. Kept short and plain on purpose. */
enum class DangerSign(val label: String, val advice: String) {
    OIL_PRESSURE(
        "Oil pressure warning light",
        "Stop as soon as it is safe and switch the engine off. Don't restart it until the cause is found.",
    ),
    FLASHING_ENGINE_LIGHT(
        "Flashing engine light",
        "Stop driving as soon as it is safe. A flashing light usually means a misfire that can damage the catalytic converter.",
    ),
    OVERHEATING(
        "Overheating",
        "Stop as soon as it is safe and switch the engine off. Never open a hot coolant cap.",
    ),
    BRAKES(
        "Brake fault or brake warning light",
        "Don't drive it until the brakes have been checked.",
    ),
}

/** When a symptom shows up, so recordings made in the same conditions can be compared. */
enum class SymptomWhen(val label: String) {
    COLD_START("Cold start"),
    WARM_START("Warm start"),
    IDLING("Idling"),
    ACCELERATING("Accelerating"),
    CRUISING("Steady speed"),
    BRAKING("Braking"),
    TURNING("Turning"),
    BUMPS("Over bumps"),
    ALWAYS("All the time"),
}
