# MotorMate

Android app that is a car's memory, mechanic's notebook and accountant. One real user first (the owner), UK units.
The guiding rule: **a feature that only stores data and never joins it to anything isn't finished.**

## State

Phases 1 to 5 are built. Next is phase 6, which needs the owner's go-ahead. Build one phase at a time. Ask the owner before phase 6 (trips, OBD2).

| Phase | Contents |
|---|---|
| 1 | Timeline, cars, odometer, jobs, parts, specs, reminders, export/import, code and oil logging, shift import |
| 2 | Detective and oil tracker |
| 3 | Money: mpg, true cost per mile |
| 4 | MOT, tax, fuel prices |
| 5 | Job mode, build planner, history pack, widget |
| 6 | Automatic trips, then OBD2 |
| 7 | Ask MotorMate |

## Layout

- `core/`: plain Kotlin, no Android. All sums and joining-up rules. Tests run in seconds.
- `app/data`: Room tables (also the export format), `Garage` (the only reader and writer), settings, photos.
- `app/domain`: `CarView` joins one car's data up. `EntryForm` validates typing. Both plain Kotlin.
- `app/pdf`: draws a `Doc` (plain description of a page, in `app/domain`) onto A4.
- `app/backup`, `app/work`: export, import, automatic backup, the daily reminder check.
- `app/widget`: the home screen widget, drawn by the launcher from a plain layout file (RemoteViews, not Compose).
- `app/ui`: Compose screens. `Parts.kt` has the shared pieces, `Theme.kt` the colours.
- `seed/`: gitignored real data. `scripts/smoke.py`: drives the release build on an emulator in CI.

## Decisions

- **Estimated mileages, links and statuses are never stored.** They are worked out from the timeline each time.
- An upper-limit estimate (before the first reading) is shown as "at most" and never used in sums.
- Money is whole pence, volumes millilitres, shift miles tenths. Ids are UUIDs so exports can be merged.
- **Database changes:** raise the version, add an `AutoMigration`, extend `MigrationTest`, commit the schema JSON, give
  new fields defaults so old exports load, and raise `Snapshot.VERSION`. Never add a destructive fallback.
- MotorMate is for the car, not work. Drops, pay, the HMRC claim and "does drop pay cover the car" belong in WorkMate.
- Work miles come in through a "car-miles" file (`CarMilesFile`) that any app can write. WorkMate exports one: dates,
  miles and odometer readings only. `ShiftDetail.drops` and `mileagePayPence` are left over from 0.1.0 and only kept.
- Oil use needs 300 miles between dipstick checks before anything is claimed. Litres need the size of the dipstick range,
  given by the owner or learned from a level checked either side of a top-up.
- Mpg needs typed odometer readings and full tanks either side. An alert needs a 15% drop against at least three earlier tanks.
- Insurance, tax and MOT costs are spread over the days they cover, and lost value evenly over ownership. What was paid for the car isn't a cost.
- Receipts are read by ML Kit with the model inside the app, so nothing leaves the phone. Its usage reporting service is removed in the
  manifest. `PumpText` only trusts numbers it can find, and the owner always checks them before saving.
- DVSA's MOT API is closed to new sign-ups (checked December 2026), so MOT history is pasted from the GOV.UK page and read by `MotText`,
  which goes by labels and shows what it found before saving. Only the latest test's findings become jobs; the same words again reuse the job.
- Fuel prices come from the Fuel Finder CSV the owner downloads. No backend and no keys. The file isn't backed up. Drive distance is a straight
  line plus 30%, and the screen says so.
- The keep rules for ML Kit in `proguard-rules.pro` are needed: without them the release build crashes when it reads a photo. Unit tests can't see this, only `smoke.py`.
- A job in progress (`Session`) lives in a file, not the database, one at a time. Finishing it writes every entry through `EntryForm`, so it
  gets the same checks as typing, in one transaction. Steps added along the way are kept on the job.
- Mods are grouped when they share something that has to come off. Before photos sit on a timeline note, after photos on the fitting entry.
- The history pack leaves the VIN and oil checks out unless chosen, and its footer says the owner chose the contents.
- Published causes (`KnownCauses`) are only saved once the owner touches one. The app reports facts and never says a fix worked.
- Every status shows its reason. No evidence means "not known", never "fine". No scores or percentages.
- Code meanings go in `FaultCodes.CHECKED` only with a source someone has read. Never invent specs, intervals or torques.
- "Work miles count as X%" is the owner's own number. There is no published figure.
- Kotlin stays on 2.4 until Hilt can read 2.5 metadata.

## Rules

- Never commit registrations, VINs, keys, receipts or real history. **The repository is public.**
- Release builds are signed with a key kept outside the repository, named by the gitignored `keystore.properties`.
  Losing or changing it means users must uninstall, which loses data. Raise `versionCode` for every release.
- The owner codes but is new to Android: explain Android-specific things.

## Commands

```
./gradlew :core:test :app:testDebugUnitTest   # screens are drawn to app/build/screens
./gradlew :app:assembleRelease
```
