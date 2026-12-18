# GdePare: notes for AI coding assistants

An Android expense tracker built around Serbian fiscal receipts. Start with [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md), [CONTRIBUTING.md](CONTRIBUTING.md) and [PRIVACY.md](PRIVACY.md); the rules there apply to you.

## Never lose user data
- **Room schema changes:** bump `version`, add a migration (`AutoMigration` preferred), commit `app/schemas/`, add a `MigrationTest` case. Never use `fallbackToDestructiveMigration`.
- **Never** uninstall the app, clear its data, run `connectedAndroidTest` on a real phone, or push a database to the device.
- **Before deploying a schema migration** to a phone with real data, copy its database off the device first: `adb exec-out run-as <applicationId> cat databases/finance.db` (plus `-wal` and `-shm`).
- **Don't change** `applicationId`, the database file name or the signing setup.
- **If installing fails** with `INSTALL_FAILED_UPDATE_INCOMPATIBLE` or a signature error, stop and ask. Never uninstall to make it install.

## Conventions
- Money is `Long` in hundredths, quantity `Long` in thousandths, time UTC epoch millis shown in the phone's time zone (`Time.ZONE`; unit tests run in Europe/Belgrade). Parse decimals with `BigDecimal`.
- Strings are in en, ru and sr (Cyrillic). Regenerate sr-Latn with `python3 tools/gen_sr_latn.py`.
- Amounts on screen use `Modifier.privateAmount()`. New notification kinds get a switch in Settings → Notifications. New network uses go into PRIVACY.md and the About screen.
- Cyrillic regexes use `(?iu)`.

## Workflow
Build → `./gradlew testDebugUnitTest` → `./deploy.sh` (installs over the existing app, then prints crashes from logcat) → commit. Don't call something done before it has built and started without crashes. Say exactly what needs checking by hand on the phone.

Never commit secrets, signing keys, real receipts or personal data. Personal, machine-specific notes go in `CLAUDE.local.md`, which is git-ignored.
