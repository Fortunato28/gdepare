# Third-party components

GdePare is MIT-licensed. It uses these components:

| Component | License | Notes |
|---|---|---|
| AndroidX: Core, Activity, Compose, Material 3, Navigation, Lifecycle, Room, WorkManager, CameraX | Apache 2.0 | |
| Kotlin, kotlinx.coroutines, kotlinx.serialization | Apache 2.0 | |
| OkHttp | Apache 2.0 | |
| Tesseract4Android (adaptech-cz) | Apache 2.0 | Bundles Tesseract OCR (Apache 2.0) and Leptonica (BSD-2-Clause). |
| Tesseract `tessdata_best` models (`srp`, `srp_latn`, `eng`) | Apache 2.0 | Downloaded on first use; not part of the APK. |
| Google ML Kit: Barcode Scanning, Text Recognition | Proprietary, free to use ([ML Kit Terms](https://developers.google.com/ml-kit/terms)) | **Not open source.** Runs on the device; used for QR codes and Latin text. Its usage reporting to Google is removed from the app (no upload components). |
| Robolectric, JUnit, AndroidX Test (tests only) | MIT / EPL 1.0 / Apache 2.0 | |

**Data sources used at run time:**
- Serbian tax office receipt verification (public);
- [fawazahmed0/exchange-api](https://github.com/fawazahmed0/exchange-api) (CC0-1.0);
- [Open Food Facts](https://world.openfoodfacts.org) (database under ODbL);
- the GdePare catalog ([gdepare-catalog](https://github.com/Fortunato28/gdepare-catalog)).
