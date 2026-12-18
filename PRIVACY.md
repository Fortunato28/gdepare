# Privacy

GdePare stores everything on your phone: the database, receipt photos, settings. There is no account, no server of ours that holds your data, no ads, no analytics and no crash reporting.

The network is used only for the following, and only for the job described.

| What | Where it goes | What is sent |
|---|---|---|
| Downloading a scanned receipt | The Serbian tax office (`suf.purs.gov.rs`) | The link from the receipt's QR code. The tax office already has this receipt. |
| Exchange rates | jsDelivr / currency-api (Cloudflare Pages mirror) | A date. No amounts. |
| Shared product catalog, download | GitHub / jsDelivr | Nothing (a file download, once a day). |
| Shared product catalog, your corrections | The catalog collector (Cloudflare Worker) | Only if "Share my corrections" is on (on by default; Settings → AI product recognition): a normalised product name, its barcode and the category, with a random anonymous install ID, of which only a hash is stored. No prices, shops, dates or accounts. |
| Open Food Facts | `world.openfoodfacts.org` | A product barcode. |
| AI product recognition | The provider you choose, with your own key | Only if you switch it on: product names, the kind of shop when known ("pharmacy", "restaurant"), and, as examples, your own category choices for products from printed receipts, downloaded or read off a photo (never names you typed for manual expenses or card-payment merchants). The shop's name only if you also switch on "Send shop names too" (off by default). The photos of a receipt whose QR code can't be read only if you switch on "Read receipts without a working QR code" (off by default): the whole photo, so anything printed on the receipt. Nothing else. |
| Text recognition models | GitHub (`tesseract-ocr/tessdata_best`) | Nothing (a one-time download; the Thai model only when a Thai receipt is first read). Recognition runs on the phone; photos are not sent anywhere. |
| News from the developer | GitHub / jsDelivr | Nothing (a file download, once a day). |
| Feedback | Your own email app | Only when you press Send: your message, the pictures you attach (re-encoded, without photo metadata), app version, phone model, Android version and language. Dictation uses the phone's speech recognition service. |
| Export | Wherever you share or save the zip | Your whole database and photos, only to the place you pick. Restoring reads a zip you pick; nothing is sent. |

**Never sent:** receipt photos, amounts, shops, accounts, balances, Google Wallet notifications, emails.

**Google ML Kit** (QR codes and Latin text, on the phone) normally queues usage reports for Google. GdePare removes ML Kit's upload components from the app, so those reports are never sent.

**Google Wallet notifications** are read on the phone, only if you grant notification access, to match card payments with receipts. Their text is stored in the local database.

**Booking.com payment emails**: with the same notification access, notifications of mail apps (Gmail, Samsung Email, Outlook, Proton Mail) and of the Booking.com app are looked at on the phone. Only a Booking.com "Payment successful" email is used: it becomes an expense, and its text is stored in the local database without the booking PIN. Every other email is ignored and not stored. Nothing is sent anywhere. It can be switched off in Settings → Payments from other apps.

**AnyGo notifications** (car sharing) are read the same way: the end-of-rental notification ("Rent is over. Total: …") becomes an expense and its text is stored locally. Nothing is sent anywhere. Also switched in Settings → Payments from other apps.

**Wolt receipt emails** are read the same way from mail app notifications: an "order delivered" email with the receipt becomes an expense (what was paid, without Wolt credits) and its text is stored locally. Other emails from Wolt and anyone else are ignored and not stored. Nothing is sent anywhere. Also switched in Settings → Payments from other apps.

**Grab e-receipt emails** (rides, GrabFood, GrabMart) are read the same way: the "Total Paid" amount becomes an expense and the email text is stored locally. Grab's own "your card has been charged" notification becomes an expense too (named and filed once the email comes). Its order and payment notifications are written to the app log on the phone (title and text, not calls or chats with the driver). Nothing is sent anywhere. Also switched in Settings → Payments from other apps.

**The app log** (`files/logs` inside the app, up to about 1 MB) records what the app did in the background: downloads of receipts, the notification listener connecting, and the text of Google Wallet notifications it could not read as a payment. It stays on the phone and is never sent anywhere; it is not part of exports.

**Your AI key** is encrypted with the Android Keystore and never leaves the phone except in requests to the provider you chose.

Every network use must be listed here and on the in-app About screen. A pull request that adds one without that will not be merged.
