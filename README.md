# GdePare

**GdePare** ("Where's the money?" in Serbian) is an Android expense tracker built around receipts. Point the camera at a Serbian fiscal receipt and the app finds the QR code, downloads the full receipt from the tax office, and sorts every item into categories. Your data stays on your phone: there's no account, no ads and no analytics.

<p align="center"><img src="docs/icon.svg" width="120" alt="GdePare icon: a peach piggy bank"></p>

## Features

**Capturing expenses**
- An in-app camera that finds the fiscal QR code by itself and takes the photo the moment it reads it, with no button press.
- Full receipts from the Serbian tax office (SUF/PURS): shop, items, quantities, prices, VAT, time. If you're offline, the download is queued and retried later.
- Receipts without a QR code: text recognition (ML Kit and Tesseract, offline, Serbian Cyrillic and Latin plus English) reads the shop, date, total and items.
- Import from the gallery, several photos per receipt, and manual expenses entered in seconds.
- Google Wallet payment notifications catch card payments you forgot to scan, and you can match them to a receipt or turn them into an expense.
- Recurring expenses (rent, subscriptions) are added automatically on schedule.

**Organising**
- Two-level categories with emoji icons and colours. A correction you make once becomes a rule for that product.
- Automatic categorisation down to the subcategory. The layers, in order:
  1. your rules;
  2. a built-in dictionary;
  3. a shared community catalog;
  4. Open Food Facts by barcode;
  5. optionally, an AI model with your own key (Anthropic, OpenAI, Gemini, Mistral, DeepSeek, OpenRouter, or any OpenAI-compatible server such as Ollama). It learns from your own corrections, and, if you allow it, tells what kind of place an unknown shop is.
- Accounts and cards with balances, and multiple currencies converted at the day's exchange rate.

**Understanding**
- Statistics:
  - periods with comparison to the previous one, and the month's pace;
  - categories and subcategories;
  - what you buy and how its price changes;
  - shops, accounts, VAT paid, the largest purchases;
  - a day-of-week × hour heatmap.
- Privacy mode blurs every amount, so you can show the app to someone.

**Everything else**
- English, Russian and Serbian (Cyrillic and Latin); light and dark themes; adjustable display size.
- Export of the whole database and all photos as one zip, and restore from it (the replaced data is put aside and can be brought back).
- Voice feedback straight from the app, and news from the developer.

## Privacy

GdePare keeps everything on the phone. The network is used only for what each feature needs, listed in [PRIVACY.md](PRIVACY.md) and in the app under Settings → About → "What leaves your phone". Receipt photos never leave the device.

## Building

You need:
- JDK 17 or newer;
- the Android SDK with `ANDROID_HOME` set (Android Studio is optional; everything works from the terminal);
- an Android 13+ phone or emulator.

```bash
./gradlew assembleDebug           # app/build/outputs/apk/debug/app-debug.apk
./gradlew installDebug            # install on a connected device
./gradlew testDebugUnitTest       # unit, database and migration tests (Robolectric, on the PC)
```

**Signing.** Without any setup the build is signed with the standard Android debug key. To sign with your own key, which keeps the same installation updatable across machines, add the following to `~/.gradle/gradle.properties` (never to the repository):

```properties
FINANCE_KEYSTORE=/path/to/your.jks        # default: ~/keys/finance.jks
FINANCE_KEYSTORE_PASSWORD=...
FINANCE_KEY_ALIAS=...
FINANCE_KEY_PASSWORD=...
GDEPARE_ABIS=arm64-v8a                    # optional: phone-only APK (default also includes x86_64 for the emulator)
```

**Phone over Wi-Fi.** `deploy.sh` finds a phone with wireless debugging on, installs the build on top of the existing app (your data is kept), starts it and prints crashes from logcat.

**OCR accuracy.** `ReceiptDatasetEval` measures receipt reading on public datasets (SROIE and others). Point `DATASET_DIR` at a downloaded dataset and run it as a unit test.

## Project layout

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for how the app is put together. The shared product catalog and the developer news live in a separate repository: [gdepare-catalog](https://github.com/Fortunato28/gdepare-catalog).

## Contributing

Bug reports, ideas and pull requests are welcome. Please read [CONTRIBUTING.md](CONTRIBUTING.md) first; the most important rule is that **user data is never lost**. You can also send feedback from the app: Settings → Feedback.

## License

[MIT](LICENSE). Third-party components and their licenses are listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). Note that Google ML Kit is free to use but not open source.
