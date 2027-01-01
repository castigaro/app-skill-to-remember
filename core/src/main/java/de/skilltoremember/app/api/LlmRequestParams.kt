package de.skilltoremember.app.api

import org.json.JSONObject

/**
 * Modellabhängige Aufruf-Parameter für Anthropic (Messages API) und OpenAI
 * (Chat Completions).
 *
 * Hintergrund: Neuere Modelle denken vor der Antwort. Diese Denk-Tokens zählen
 * auf `max_tokens`, kosten Geld und verlängern die Wartezeit — die App sieht
 * solange nichts. Für kurze, strukturierte Antworten lohnt das nicht:
 *  - abschaltbar → Denken aus,
 *  - nicht abschaltbar → geringster Aufwand plus Token-Reserve, damit das
 *    Denken die eigentliche Antwort nicht abschneidet.
 *
 * Mit Werkzeugen bleibt das Denken bei Anthropic an — es hilft bei der
 * Werkzeugwahl — und bekommt nur die Reserve. Stammt aus android-apps-common,
 * dort ohne den Werkzeug-Fall.
 *
 * Quelle: https://platform.claude.com/docs/en/build-with-claude/thinking/reference/configuration
 */
object LlmRequestParams {

    /** Zusätzliche Tokens für Modelle, deren Denken sich nicht abschalten lässt. */
    const val THINKING_RESERVE = 8192

    private enum class Denken { AUS, ABSCHALTBAR, VORAB_ABSCHALTBAR, IMMER }

    /** claude-<familie>-<major>[-<minor>][-<datum>] */
    private val CLAUDE = Regex("""claude-([a-z]+)-(\d+)(?:-(\d{1,2}))?(?:-\d{8})?""")

    /** OpenAI-Modelle, die `reasoning_effort: none` annehmen. */
    private val OPENAI_OHNE_DENKEN = Regex("""gpt-6-(luna|sol)|gpt-6\.1-terra""")

    /** Übrige OpenAI-Modelle mit Reasoning (GPT-5 und neuer, o-Serie). */
    private val OPENAI_MIT_DENKEN = Regex("""(gpt-([5-9]|\d{2,})|o\d)([.-].*)?""")

    /** GPT-6 Astra sowie Sol ab 6.1 können Werkzeuge nur über die Responses-API. */
    private val OPENAI_OHNE_WERKZEUGE = Regex("""gpt-6(\.\d+)?-astra.*|gpt-6\.\d+-sol.*""")

    private fun denken(model: String): Denken {
        val treffer = CLAUDE.matchEntire(model) ?: return Denken.AUS
        val (familie, majorText, minorText) = treffer.destructured
        val major = majorText.toInt()
        val minor = minorText.toIntOrNull() ?: 0
        return when {
            // Bis 4.x ist das Denken ohne ausdrücklichen Wunsch aus.
            major < 5 -> Denken.AUS
            major == 5 && minor == 0 && familie in setOf("sonnet", "opus") -> Denken.ABSCHALTBAR
            major == 5 && minor == 5 && familie == "haiku" -> Denken.ABSCHALTBAR
            major == 5 && minor == 5 && familie == "sonnet" -> Denken.VORAB_ABSCHALTBAR
            else -> Denken.IMMER
        }
    }

    /**
     * Setzt `max_tokens` und die Denk-Einstellung. [maxTokens] meint die
     * sichtbare Antwort. Ein vorhandenes `output_config` bleibt erhalten.
     */
    fun applyAnthropic(body: JSONObject, model: String, maxTokens: Int, withTools: Boolean = false) {
        val denken = denken(model)
        if (withTools && denken != Denken.AUS) {
            body.put("max_tokens", maxTokens + THINKING_RESERVE)
            return
        }
        var limit = maxTokens
        when (denken) {
            Denken.AUS -> Unit
            Denken.ABSCHALTBAR -> body.put("thinking", JSONObject().put("type", "disabled"))
            Denken.VORAB_ABSCHALTBAR -> body.put("thinking", JSONObject().put("type", "between_tools"))
            Denken.IMMER -> {
                val config = body.optJSONObject("output_config") ?: JSONObject()
                body.put("output_config", config.put("effort", "low"))
                limit += THINKING_RESERVE
            }
        }
        body.put("max_tokens", limit)
    }

    fun openAiSupportsTools(model: String): Boolean = !OPENAI_OHNE_WERKZEUGE.matches(model)

    /**
     * Setzt das Token-Limit und den Reasoning-Aufwand. `max_completion_tokens`
     * statt `max_tokens`: Neuere Modelle lehnen das alte Feld ab, die
     * bisherigen nehmen beide.
     */
    fun applyOpenAi(body: JSONObject, model: String, maxTokens: Int) {
        var limit = maxTokens
        when {
            OPENAI_OHNE_DENKEN.matches(model) -> body.put("reasoning_effort", "none")
            OPENAI_MIT_DENKEN.matches(model) -> {
                body.put("reasoning_effort", "low")
                limit += THINKING_RESERVE
            }
        }
        body.put("max_completion_tokens", limit)
    }
}
