package de.skilltoremember.app.api

/**
 * Feste Preistabelle zur Kostenschätzung (USD pro Million Token, Stand
 * dieses Releases). Der Zähler in den Einstellungen ist ein unverbindlicher
 * Schätzwert; verbindlich ist allein die Abrechnung des jeweiligen Anbieters.
 */
object ModelPricing {

    /** Vorschlagslisten für das Modell-Dropdown, erster Eintrag = Default. */
    val SUGGESTED_ANTHROPIC = listOf("claude-sonnet-5-6", "claude-opus-5-6", "claude-haiku-5-5")

    // Nur Modelle, die Werkzeuge in Chat Completions können — ohne sie gibt es
    // in dieser App weder Skills noch Gedächtnis (gpt-6.2-sol kann es nicht).
    val SUGGESTED_OPENAI = listOf("gpt-6-luna", "gpt-6-sol")

    /** Websuche: 10 USD pro 1.000 Suchen ⇒ 10.000 Mikro-Dollar je Suche, zusätzlich zu den Token. */
    const val WEB_SEARCH_COST_MICROS_PER_SEARCH = 10_000L

    /**
     * USD pro Million Token (input, output), Stand 01.01.2027:
     * https://platform.claude.com/docs/en/about-claude/pricing
     * https://developers.openai.com/api/docs/models
     */
    private data class Price(val inputUsd: Double, val outputUsd: Double)

    private val PRICES = mapOf(
        "claude-fable-5-2" to Price(8.00, 40.00),
        "claude-opus-5-6" to Price(4.00, 20.00),
        "claude-opus-5-5" to Price(4.00, 20.00),
        "claude-opus-5" to Price(5.00, 25.00),
        "claude-opus-4-8" to Price(5.00, 25.00),
        "claude-sonnet-5-6" to Price(2.00, 10.00),
        "claude-sonnet-5-5" to Price(2.00, 10.00),
        "claude-sonnet-5" to Price(2.00, 10.00),
        "claude-sonnet-4-6" to Price(3.00, 15.00),
        // Gilt bis 100.000 Input-Tokens je Aufruf — mehr schickt die App nicht.
        "claude-haiku-5-5" to Price(0.10, 0.50),
        "claude-haiku-4-5" to Price(1.00, 5.00),
        "gpt-6.2-sol" to Price(2.00, 10.00),
        "gpt-6.1-terra" to Price(1.00, 5.00),
        "gpt-6-sol" to Price(2.00, 10.00),
        "gpt-6-luna" to Price(0.10, 0.50),
    )

    /**
     * Schätzt die Kosten eines Aufrufs in Mikro-Dollar. Unbekannte Modelle
     * werden mit den Preisen des Provider-Standardmodells geschätzt — die
     * Anzeige trägt ohnehin ein "~".
     */
    fun estimateCostMicros(provider: String, model: String, inputTokens: Long, outputTokens: Long): Long {
        val price = PRICES[model]
            ?: PRICES[ProviderSettings.defaultModel(provider)]
            ?: return 0L
        val usd = (inputTokens * price.inputUsd + outputTokens * price.outputUsd) / 1_000_000.0
        return (usd * 1_000_000.0).toLong()
    }
}
