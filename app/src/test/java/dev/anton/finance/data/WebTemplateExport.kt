package dev.anton.finance.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.anton.finance.data.db.FinanceDatabase
import dev.anton.finance.data.db.Seed
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * For the web version (GdePare_IOS): writes an empty, seeded database made by this app's own code
 * (same schema, starter data and Room identity), and the starter category names in every language.
 * Runs only when asked: GDEPARE_WEB_TEMPLATE=<output dir> ./gradlew testDebugUnitTest --tests '*WebTemplateExport*'
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class WebTemplateExport {
    @Test
    fun export() {
        val out = System.getenv("GDEPARE_WEB_TEMPLATE")
        assumeTrue(out != null)
        val dir = File(out!!).apply { mkdirs() }
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val room = FinanceDatabase.create(ctx)
        val db = room.openHelper.writableDatabase
        Seed.ensureLaterStarters(db)
        val keys = mutableListOf<String>()
        db.query("SELECT stableKey FROM categories WHERE stableKey IS NOT NULL ORDER BY id").use { while (it.moveToNext()) keys += it.getString(0) }
        val target = File(dir, "template.db").apply { delete() }
        db.execSQL("VACUUM INTO '${target.path}'")
        room.close()
        val json = keys.joinToString(",\n", "{\n", "\n}\n") { k ->
            val n = StarterNames.Lang.entries.joinToString(",") { l -> "\"${l.name.lowercase()}\":\"${StarterNames.name(k, l)!!.replace("\"", "\\\"")}\"" }
            "  \"$k\":{$n}"
        }
        File(dir, "starter-names.json").writeText(json)
    }
}
