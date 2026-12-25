# MotorMate

An offline Android app that keeps a car's whole history on one timeline and joins it up: a fault code knows which oil
change came before it, and a part knows how many miles it has done.

Needs Android 12 or later. No account, and nothing leaves the phone unless you export it.

Build with `./gradlew :app:assembleDebug` (JDK 21 and the Android SDK). See [CLAUDE.md](CLAUDE.md) for how it's put
together, and [seed/README.md](seed/README.md) for loading data from a file.

The Barlow typeface is under the SIL Open Font Licence, in `licences/`.
