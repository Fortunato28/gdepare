package dev.anton.finance.dev

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import dev.anton.finance.FinanceApp
import dev.anton.finance.autocat.AiProvider
import kotlinx.coroutines.launch

/**
 * Developer commands over adb, for setting things up without typing on the phone. Only the shell
 * (adb) or the system can send them: the receiver requires android.permission.DUMP, which apps
 * can't get. Secrets are never logged.
 *
 *   adb shell am broadcast -a dev.anton.finance.SET_AI -n dev.anton.finance/.dev.DevCommandsReceiver \
 *       --es provider ANTHROPIC --es model claude-haiku-5-5 --es key "$KEY"
 *   adb shell am broadcast -a dev.anton.finance.RECATEGORIZE -n dev.anton.finance/.dev.DevCommandsReceiver --el receiptId 20
 *   adb shell am broadcast -a dev.anton.finance.CLASSIFY_SHOPS -n dev.anton.finance/.dev.DevCommandsReceiver --es names "MAXI 123|BENU"
 *       (asks the AI what kind of place each shop is and logs the answers; nothing is saved)
 *   adb shell am broadcast -a dev.anton.finance.READ_RECEIPT -n dev.anton.finance/.dev.DevCommandsReceiver --el receiptId 26
 *       (reads a receipt without QR again, like "Read again")
 */
class DevCommandsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val container = (context.applicationContext as FinanceApp).container
        val pending = goAsync()
        container.appScope.launch {
            try {
                when (intent.action) {
                    ACTION_SET_AI -> {
                        val ai = container.aiSettings
                        intent.getStringExtra("provider")?.let { p -> AiProvider.entries.firstOrNull { it.name == p } }?.let { ai.provider = it }
                        intent.getStringExtra("model")?.let { ai.model = it }
                        intent.getStringExtra("key")?.let { ai.apiKey = it }
                        if (intent.hasExtra("readPhotos")) ai.readPhotos = intent.getBooleanExtra("readPhotos", false)
                        ai.pausedUntil = 0
                        Log.i(TAG, "AI set: ${ai.provider} ${ai.model}, key ${if (ai.apiKey.isNullOrBlank()) "empty" else "saved"}, read photos ${ai.readPhotos}")
                    }
                    ACTION_CLASSIFY_SHOPS -> {
                        val names = intent.getStringExtra("names").orEmpty().split('|').map { it.trim() }.filter { it.isNotEmpty() }
                        val answers = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { container.aiCategorizer.classifyShops(names) }
                        names.forEachIndexed { i, n -> Log.i(TAG, "Shop: $n -> ${answers[i]?.name ?: if (i in answers) "other" else "no answer"}") }
                    }
                    ACTION_READ_RECEIPT -> {
                        val id = intent.getLongExtra("receiptId", -1)
                        if (id > 0) dev.anton.finance.ocr.OcrWorker.enqueue(androidx.work.WorkManager.getInstance(context), id, force = true)
                        Log.i(TAG, "Reading receipt $id")
                    }
                    ACTION_RECATEGORIZE -> {
                        val id = intent.getLongExtra("receiptId", -1)
                        if (id > 0) container.database.categorizeDao().clearAutoOf(id)
                        val n = container.autoCategorizer.run(forceAi = true)
                        Log.i(TAG, "Recategorized: $n item(s); AI: ${container.aiSettings.lastStatus?.take(120)}")
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Command failed: ${e.javaClass.simpleName}: ${(e as? dev.anton.finance.autocat.AiCategorizer.AiException)?.message?.take(200).orEmpty()}")
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val TAG = "DevCommands"
        const val ACTION_SET_AI = "dev.anton.finance.SET_AI"
        const val ACTION_RECATEGORIZE = "dev.anton.finance.RECATEGORIZE"
        const val ACTION_CLASSIFY_SHOPS = "dev.anton.finance.CLASSIFY_SHOPS"
        const val ACTION_READ_RECEIPT = "dev.anton.finance.READ_RECEIPT"
    }
}
