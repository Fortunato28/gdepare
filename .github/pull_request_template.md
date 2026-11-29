## What and why

## Checklist
- [ ] `./gradlew testDebugUnitTest` passes
- [ ] Database change? Version bumped, migration added, schema in `app/schemas/` committed, `MigrationTest` updated
- [ ] New strings translated (en, ru, sr; sr-Latn regenerated with `tools/gen_sr_latn.py`)
- [ ] Amounts use `privateAmount()`; new notifications have a switch; new network use is in PRIVACY.md and About
- [ ] No real receipts, card numbers, keys or other personal data in code or tests
- [ ] Checked on a device (describe what you tried):
