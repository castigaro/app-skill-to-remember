package de.skilltoremember.app.api

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.TimeUnit

/**
 * Aufruf-Parameter je Modell und Fehlertexte, gegen einen lokalen Server.
 * Geprüft über den Skill-Autor: gleicher Aufrufweg, aber ohne Werkzeuge.
 */
@RunWith(RobolectricTestRunner::class)
class ChatApiRequestTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val echterClient = ChatApi.client
    private lateinit var server: MockWebServer

    private val skill = "---\nname: test\ndescription: Test.\n---\nAnleitung"

    @Before
    fun setup() {
        server = MockWebServer()
        server.start()
        ChatApi.anthropicUrl = server.url("/anthropic").toString()
        ChatApi.openAiUrl = server.url("/openai").toString()
        ChatApi.client = OkHttpClient.Builder()
            .readTimeout(500, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    @After
    fun teardown() {
        ChatApi.client = echterClient
        server.shutdown()
    }

    private fun nutze(provider: String, model: String) = ProviderSettings.save(
        context,
        primaryProvider = provider,
        anthropicKey = "k", anthropicModel = model, anthropicEnabled = true,
        openaiKey = "k", openaiModel = model, openaiEnabled = true,
    )

    private fun anthropic(text: String) = MockResponse().setBody(
        JSONObject()
            .put("stop_reason", "end_turn")
            .put("content", JSONArray()
                .put(JSONObject().put("type", "thinking").put("thinking", ""))
                .put(JSONObject().put("type", "text").put("text", text)))
            .toString(),
    )

    private fun gesendet() = JSONObject(server.takeRequest().body.readUtf8())

    private fun autor() = runBlocking { ChatApi.generateSkill(context, "Einkaufsliste") }

    @Test
    fun `Sonnet 5 schreibt Skills ohne Denkphase`() {
        nutze(ProviderSettings.PROVIDER_ANTHROPIC, "claude-sonnet-5")
        server.enqueue(anthropic(skill))

        assertEquals("test", autor().name)

        val body = gesendet()
        assertEquals("disabled", body.getJSONObject("thinking").getString("type"))
        assertEquals(2048, body.getInt("max_tokens"))
    }

    @Test
    fun `mit Werkzeugen bleibt das Denken an und bekommt eine Reserve`() {
        listOf("claude-sonnet-5", "claude-sonnet-5-6").forEach { model ->
            val body = JSONObject()
            LlmRequestParams.applyAnthropic(body, model, 2048, withTools = true)
            assertEquals(model, 1, body.length())
            assertEquals(model, 2048 + LlmRequestParams.THINKING_RESERVE, body.getInt("max_tokens"))
        }
    }

    @Test
    fun `abgeschaltetes OpenAI-Modell wechselt auf den Nachfolger`() {
        nutze(ProviderSettings.PROVIDER_OPENAI, "gpt-4o-mini")
        assertEquals("gpt-6-luna", ProviderSettings.activeConfig(context)!!.model)
        nutze(ProviderSettings.PROVIDER_OPENAI, "gpt-6-sol")
        assertEquals("gpt-6-sol", ProviderSettings.activeConfig(context)!!.model)
    }

    @Test
    fun `vorgeschlagene OpenAI-Modelle koennen Werkzeuge und fragen ohne Reasoning an`() {
        ModelPricing.SUGGESTED_OPENAI.forEach { model ->
            assertTrue(model, LlmRequestParams.openAiSupportsTools(model))
            val body = JSONObject()
            LlmRequestParams.applyOpenAi(body, model, 2048)
            assertEquals(model, "none", body.getString("reasoning_effort"))
        }
        assertFalse(LlmRequestParams.openAiSupportsTools("gpt-6.2-sol"))
        assertFalse(LlmRequestParams.openAiSupportsTools("gpt-6.3-astra"))
    }

    @Test
    fun `Zeitueberschreitung meldet sich im Klartext`() {
        nutze(ProviderSettings.PROVIDER_ANTHROPIC, "claude-sonnet-5")
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))

        val e = runCatching { autor() }.exceptionOrNull()

        assertTrue("war: $e", e is ChatApi.ApiException)
        assertTrue(e!!.message!!.contains("Zeitüberschreitung"))
    }
}
