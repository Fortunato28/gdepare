package dev.anton.finance.data.db

// Enums are stored in the database by name (TEXT). Never rename existing constants:
// that would break rows already on the phone. Adding new constants is fine.

enum class ReceiptSource {
    CAMERA,
    GALLERY,
    MANUAL,

    /** Created from a card payment notification when there is no receipt ("I have no receipt"). */
    WALLET,

    /** Created automatically by a recurring expense (subscription, rent...). */
    RECURRING,

    /** Created from a payment confirmation email (Booking.com) seen in a mail app's notification. */
    EMAIL,

    /** Created from another app's payment notification (AnyGo car sharing, ...). */
    APP,
}

enum class Frequency { MONTHLY, WEEKLY, YEARLY, EVERY_N_DAYS }

enum class ReceiptType { SALE, REFUND }

enum class ReceiptStatus {
    /** QR found, waiting for the full receipt to be downloaded. */
    PENDING,

    /** Receipt downloaded from the tax service; data is complete. */
    FETCHED,

    /** Photo taken, but no QR code found. To be processed later. */
    NO_QR,

    /** Download or parsing failed. Raw data is kept for a retry. */
    FAILED,

    /** Entered by hand. Nothing to download. */
    MANUAL,

    /** No QR: amount, date, shop and products were read off the photo automatically. Worth a check. */
    RECOGNIZED,
}

/** RULE: my rule for this name; MANUAL: set by me; AUTO: guessed (dictionary, catalog, AI) — shown with a mark. */
enum class CategorySource { RULE, MANUAL, AUTO }

enum class AccountKind { CASH, BANK }

enum class PaymentStatus {
    /** No receipt found for this card payment yet: maybe I forgot to scan it. */
    UNMATCHED,

    /** Linked to a receipt (automatically or by adding it as an expense). */
    MATCHED,

    /** I said this payment needs no receipt. */
    IGNORED,

    /**
     * Not a payment of its own: Google Wallet updated a notification it had already shown (same
     * notification, amount and card, usually with a nicer merchant name). The row keeps the raw text;
     * the first row of that notification is the payment and takes the better name.
     */
    DUPLICATE,
}
