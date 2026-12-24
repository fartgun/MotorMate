# MotorMate

Android app that is a car's memory, mechanic's notebook and accountant. One real user first (the owner), UK units.
The guiding rule: **a feature that only stores data and never joins it to anything isn't finished.**

## State

Phase 1 (foundations) is built. Next is phase 2: case files, gap chart, causes checklist, symptom clips, oil
prediction, mechanic summary PDF. Build one phase at a time. Ask the owner before phase 6 (trips, OBD2).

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
- `app/backup`, `app/work`: export, import, automatic backup, the daily reminder check.
- `app/ui`: Compose screens. `Parts.kt` has the shared pieces, `Theme.kt` the colours.
- `seed/`: gitignored real data. `scripts/smoke.py`: drives the release build on an emulator in CI.

## Decisions

- **Estimated mileages, links and statuses are never stored.** They are worked out from the timeline each time.
- An upper-limit estimate (before the first reading) is shown as "at most" and never used in sums.
- Money is whole pence, volumes millilitres, shift miles tenths. Ids are UUIDs so exports can be merged.
- **Database changes:** raise the version, write a Migration, extend `MigrationTest`, commit the schema JSON, and give
  new fields defaults so old exports load. Never add a destructive fallback.
- MotorMate is for the car, not work. Drops, pay, the HMRC claim and "does drop pay cover the car" belong in WorkMate.
- Work miles come in through a "car-miles" file (`CarMilesFile`) that any app can write. WorkMate exports one: dates,
  miles and odometer readings only. `ShiftDetail.drops` and `mileagePayPence` are left over from 0.1.0 and only kept.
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
