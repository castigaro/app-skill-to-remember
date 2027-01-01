package de.skilltoremember.app.api

import org.json.JSONObject

/**
 * Modellabhängige Aufruf-Parameter für Anthropic (Messages API) und OpenAI
 * (Chat Completions).
 *
 * Hintergrund: Neuere Modelle denken vor der Antwort. Diese Denk-Tokens zählen
 * auf `max_tokens`, kosten Geld und verlängern die Wartezeit – die App sieht
 * solange nichts. Für kurze, strukturierte Antworten lohnt das nicht:
 *  - abschaltbar → Denken aus,
 *  - nicht abschaltbar → geringster Aufwand plus Token-Reserve, damit das
 *    Denken die eigentliche Antwort nicht abschneidet.
 *
 * Mit Werkzeugen bleibt das Denken bei Anthropic an – es hilft bei der
 * Werkzeugwahl – und bekommt nur die Reserve. Stammt aus android-apps-common,
 * dort ohne den Werkzeug-Fall.
 *
 * Quelle: https://platform.claude.com/docs/en/build-with-claude/thinking/reference/configuration
 */
object LlmRequestParams {

    /** Zusätzliche Tokens für Modelle, deren Denken sich nicht abschalten lässt. */
    const val THINKING_RESERVE = 8192

    private enum class Thinking { OFF, DISABLABLE, BETWEEN_TOOLS, ALWAYS }

    /** claude-<family>-<major>[-<minor>][-<datum>] */
    private val CLAUDE = Regex("""claude-([a-z]+)-(\d+)(?:-(\d{1,2}))?(?:-\d{8})?""")

    /** OpenAI-Modelle, die `reasoning_effort: none` annehmen. */
    private val OPENAI_NO_REASONING = Regex("""gpt-6-(luna|sol)|gpt-6\.1-terra""")

    /** Übrige OpenAI-Modelle mit Reasoning (GPT-5 und neuer, o-Serie). */
    private val OPENAI_REASONING = Regex("""(gpt-([5-9]|\d{2,})|o\d)([.-].*)?""")

    /** GPT-6 Astra sowie Sol ab 6.1 können Werkzeuge nur über die Responses-API. */
    private val OPENAI_OHNE_WERKZEUGE = Regex("""gpt-6(\.\d+)?-astra.*|gpt-6\.\d+-sol.*""")

    private fun thinking(model: String): Thinking {
        val match = CLAUDE.matchEntire(model) ?: return Thinking.OFF
        val (family, majorText, minorText) = match.destructured
        val major = majorText.toInt()
        val minor = minorText.toIntOrNull() ?: 0
        return when {
            // Bis 4.x ist das Denken ohne ausdrücklichen Wunsch aus.
            major < 5 -> Thinking.OFF
            major == 5 && minor == 0 && family in setOf("sonnet", "opus") -> Thinking.DISABLABLE
            major == 5 && minor == 5 && family == "haiku" -> Thinking.DISABLABLE
            major == 5 && minor == 5 && family == "sonnet" -> Thinking.BETWEEN_TOOLS
            else -> Thinking.ALWAYS
        }
    }

    /**
     * Setzt `max_tokens` und die Denk-Einstellung. [maxTokens] meint die
     * sichtbare Antwort. Ein vorhandenes `output_config` bleibt erhalten.
     */
    fun applyAnthropic(body: JSONObject, model: String, maxTokens: Int, withTools: Boolean = false) {
        val thinking = thinking(model)
        if (withTools && thinking != Thinking.OFF) {
            body.put("max_tokens", maxTokens + THINKING_RESERVE)
            return
        }
        var limit = maxTokens
        when (thinking) {
            Thinking.OFF -> Unit
            Thinking.DISABLABLE -> body.put("thinking", JSONObject().put("type", "disabled"))
            Thinking.BETWEEN_TOOLS -> body.put("thinking", JSONObject().put("type", "between_tools"))
            Thinking.ALWAYS -> {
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
            OPENAI_NO_REASONING.matches(model) -> body.put("reasoning_effort", "none")
            OPENAI_REASONING.matches(model) -> {
                body.put("reasoning_effort", "low")
                limit += THINKING_RESERVE
            }
        }
        body.put("max_completion_tokens", limit)
    }
}
