package dev.anton.finance.autocat

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.LocalDate
import java.time.LocalTime
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A receipt whose QR can't be read, read by the AI from its photo. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class AiReceiptReadingTest {
    private val answer = """
        {"shop":"Kadinjača","company":"DELHAIZE SERBIA DOO BEOGRAD","date":"2026-11-27","time":"15:39",
         "total":"174.99","currency":"RSD",
         "items":[{"name":"Slane perece Elephant 300g/KOM","quantity":"1","unitPrice":"174.99","total":"174.99"}]}
    """.trimIndent()

    @Test
    fun answerBecomesADraft_amountsExact() {
        val r = AiCategorizer.parseReading(answer)!!
        val d = r.draft
        assertEquals(17499L, d.total)
        assertEquals("RSD", d.currency)
        assertEquals(LocalDate.of(2026, 11, 27), d.date)
        assertEquals(LocalTime.of(15, 39), d.time)
        assertEquals("Kadinjača", d.shop)
        assertEquals(1, d.items.size)
        assertEquals(1000L, d.items[0].quantity)
        assertEquals(17499L, d.items[0].total)
        assertEquals("DELHAIZE SERBIA DOO BEOGRAD", r.company)
    }

    @Test
    fun unreadableOrMissingTotalGivesNothing_andNullsStayNull() {
        assertNull(AiCategorizer.parseReading("""{"shop":"X","total":null}"""))
        assertNull(AiCategorizer.parseReading("not json"))
        val d = AiCategorizer.parseReading("""{"total":1234.5,"date":"27.11.2026","currency":"dinars","items":[{"name":"A","total":"2,50","quantity":"0.5"}]}""")!!.draft
        assertEquals(123450L, d.total)
        assertNull(d.date)
        assertNull(d.currency)
        assertEquals(500L, d.items[0].quantity)
        assertEquals(500L, d.items[0].unitPrice)
    }

    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val settings = AiSettings(ctx)

    @After
    fun tearDown() { settings.provider = null }

    private fun clientAnswering(sent: MutableList<String>, reply: (String) -> String) = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
        val body = Buffer().also { chain.request().body!!.writeTo(it) }.readUtf8()
        sent += body
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .body(reply(body).toResponseBody("application/json".toMediaType())).build()
    }).build()

    @Test
    fun photoGoesToAnthropicAsAnImage() {
        settings.provider = AiProvider.ANTHROPIC
        settings.model = "claude-haiku-5-5"
        val sent = mutableListOf<String>()
        val reply = """{"content":[{"type":"text","text":${kotlinx.serialization.json.JsonPrimitive(answer)}}],"stop_reason":"end_turn"}"""
        val r = AiCategorizer(settings, clientAnswering(sent) { reply }).readReceipt(listOf(byteArrayOf(1, 2, 3)))!!
        assertEquals(17499L, r.draft.total)
        val body = sent.single()
        assertTrue(body, "\"type\":\"image\"" in body && "\"media_type\":\"image/jpeg\"" in body && "\"data\":\"AQID\"" in body)
    }

    @Test
    fun photoGoesToOpenAiStyleProvidersAsADataUrl() {
        settings.provider = AiProvider.CUSTOM
        settings.customBaseUrl = "http://ai.test/v1"
        settings.model = "m"
        val sent = mutableListOf<String>()
        val reply = """{"choices":[{"message":{"content":${kotlinx.serialization.json.JsonPrimitive(answer)}}}]}"""
        AiCategorizer(settings, clientAnswering(sent) { reply }).readReceipt(listOf(byteArrayOf(1, 2, 3)))
        assertTrue(sent.single(), "data:image/jpeg;base64,AQID" in sent.single())
    }
}
