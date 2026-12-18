# Architecture

One Android app module. Kotlin, Jetpack Compose (Material 3), a single Activity with Navigation Compose, Room, coroutines and Flow, WorkManager, CameraX, OkHttp. Dependency injection is manual (`AppContainer`), with no Hilt. minSdk 33.

## Data model

Everything is a **receipt with items**. A scanned fiscal receipt, a photo read by OCR, a manual expense, a recurring expense and a "no receipt" card payment all become rows in `receipts` + `items`, so statistics treat them all the same.

- Money is `Long` in hundredths (1 RSD = 100). Never `Float`/`Double`. Amounts from JSON go through `BigDecimal`.
- Quantity is `Long` in thousandths.
- Time is UTC epoch millis, shown in the phone's time zone (`Time.ZONE`).
- Raw data is always kept (`raw_receipts`: QR URL and the full server response; `ocr_results`: recognised text; `wallet_payments`: notification text), so a parser fix can re-read old receipts.
- Deleting is soft (`receipts.deletedAt`, the Trash screen).
- Exchange rates are stored per day (`exchange_rates`, units per 1 EUR as a decimal string). Conversion happens only when showing; stored amounts never change.

The schema is in `data/db/Entities.kt` and is versioned with Room auto-migrations. Exported schemas live in `app/schemas/` and are committed, and every migration has a test in `MigrationTest`.

## Packages (`app/src/main/java/dev/anton/finance/`)

| Package | What |
|---|---|
| `data/`, `data/db/` | Room database, DAOs, entities, migrations, starter data (`Seed`, `StarterNames`), photo storage (`PhotoStore`: `filesDir/receipts/`, never the gallery). |
| `ui/camera/` | In-app CameraX camera: live QR detection (ML Kit), auto-capture, gallery import. |
| `fiscal/` | Serbian fiscal receipts: QR → tax office JSON (`ReceiptFetcher`, `FetchReceiptWorker` with an offline queue), `FiscalReceiptParser`, `JournalParser` (VAT labels), `ItemNames` (normalisation). |
| `ocr/` | Receipts without QR: ML Kit Latin + Tesseract (Serbian Cyrillic/Latin, English), `ReceiptTextParser` (total, date, shop, items, currency). |
| `autocat/` | Automatic categories: `ProductDictionary`, `SharedCatalog`, `OpenFoodFacts`, `AiCategorizer` (raw HTTP, several providers), `AutoCategorizer` (runs the layers). |
| `wallet/` | Google Wallet notification listener, payment matching, reminders, `MerchantCategories`, `AppSettings`. |
| `accounts/`, `recurring/`, `rates/` | Accounts and balances, recurring expenses (`Schedule`), exchange rates. |
| `stats/` | `StatsCalculator` (pure functions, unit-tested) and the Stats screen. |
| `storage/`, `export/` | Photo cleanup by age; export of the database (`VACUUM INTO`) and photos as a zip. |
| `feedback/`, `news/` | Voice feedback through the user's email app; developer news from a JSON file. |
| `ui/` | Screens, theme (dark/light), privacy mode (`LocalPrivacy` + `Modifier.privateAmount()`), navigation (`FinanceNavHost`). |
| `util/` | Money, time, Serbian Cyrillic↔Latin (`SerbianScript`), per-app language. |

## Flows

**Scan:** the camera finds a fiscal QR in two frames in a row, takes a photo and creates a `PENDING` receipt. `FetchReceiptWorker` downloads the JSON. The parser fills in the store, items and VAT, and rules plus `AutoCategorizer` set the categories. A Wallet notification within ±30 min with the same amount links the card and account.

**Photo without QR:** `OcrWorker` runs ML Kit and Tesseract (raw and binarised), `ReceiptTextParser` builds a draft, and the draft is applied at once as `RECOGNIZED` for the user to confirm.

**Categories:** rule → dictionary → shared catalog → Open Food Facts (barcode) → AI (opt-in). Answers are cached in `products`, including misses. A manual change creates a rule and, if sharing is on, queues an anonymous vote for the shared catalog (`catalog_outbox`).

## External services

All of them are listed in [PRIVACY.md](../PRIVACY.md). The shared catalog and developer news are static files in [gdepare-catalog](https://github.com/Fortunato28/gdepare-catalog), fed by a small Cloudflare Worker that collects votes and publishes only entries enough installs agree on.

## Tests

`./gradlew testDebugUnitTest` runs everything on the PC under Robolectric: parsers on sample receipts (`app/src/test/resources/`), DAOs on a real in-memory Room database, migrations from version 1 to the latest, statistics, export (a real database zipped and reopened). Instrumented tests are deliberately not used: `connectedAndroidTest` uninstalls the app, and with it the user's data.
