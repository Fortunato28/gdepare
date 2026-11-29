# Contributing to GdePare

Thanks for helping! Bug reports, ideas, translations and code are all welcome.

## The one rule: never lose user data

People keep years of expenses and receipt photos in this app. So:
- **Database changes:** bump the Room `version`, add a migration (prefer `AutoMigration`), commit the exported schema in `app/schemas/`, and add a test to `MigrationTest`. Never use `fallbackToDestructiveMigration`.
- **Delete softly:** set `receipts.deletedAt`; don't delete rows. Only the photo cleanup the user configures (`PhotoCleaner`) deletes files.
- **Keep identities:** never change `applicationId`, the database file name, or anything that would make Android treat the app as new.
- **Keep raw data** (server responses, OCR text, notification text) so a fixed parser can re-read old data.
- **Don't run `connectedAndroidTest` on a phone with real data**: it uninstalls the app.

## Code

- Kotlin, Compose, Material 3. Follow the existing style. Small, focused pull requests.
- Money is `Long` in hundredths; never `Float`/`Double`. Times are UTC millis.
- Every user-visible string goes in `res/values/strings.xml`, with translations in `values-ru` and `values-sr` (Cyrillic). The Serbian Latin file is generated: run `python3 tools/gen_sr_latn.py` after editing `values-sr`.
- Every screen that shows amounts uses `Modifier.privateAmount()` (privacy mode).
- Every new kind of notification gets its own switch in Settings → Notifications.
- Any new network use must be added to [PRIVACY.md](PRIVACY.md) and the About screen ("What leaves your phone").
- Regexes with Cyrillic use `(?iu)`. Java's `(?i)` alone doesn't fold Cyrillic case.

## Tests

```bash
./gradlew testDebugUnitTest
```

Add or update tests with your change: parsers get sample-based tests, database code gets Robolectric tests. **Never commit real personal receipts**: invent the data, or replace identifiers (receipt numbers, card digits, names, addresses) with fake ones.

## Pull requests

1. Fork the repository and create a branch.
2. Make the change, run the tests, and describe what you checked on a real device if the UI changed.
3. Open a pull request and fill in the template.

## Reporting bugs

Use the issue templates, or Settings → Feedback in the app (it adds the app version and phone model for you). Please don't post screenshots with your real amounts: turn on privacy mode (the eye icon) first.
