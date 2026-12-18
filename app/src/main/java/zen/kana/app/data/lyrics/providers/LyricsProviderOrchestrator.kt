package zen.kana.app.data.lyrics.providers

import zen.kana.app.data.lyrics.LrcParser
import zen.kana.app.data.lyrics.LyricsData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Runs the [ProviderPlan] produced by [LyricsProviderRegistry].
 *
 * MANUAL mode: exactly one provider attempted. Empty / Error surfaced honestly.
 * AUTO mode: walks priority chain; stops at first non-Empty result.
 *   Empty results accumulate so caller can show "none of N providers had this".
 *   Error results do NOT stop the chain (network blip on one provider shouldn't
 *   kill the whole lookup), but are recorded in the outcome.
 */
class LyricsProviderOrchestrator(
    private val registry: LyricsProviderRegistry
) {
    suspend fun fetch(query: LyricsQuery): LyricsFetchOutcome = withContext(Dispatchers.IO) {
        val plan = registry.buildPlan(query)
        if (plan.chain.isEmpty()) {
            return@withContext LyricsFetchOutcome(
                data = null, usedProvider = null,
                emptyProviders = emptyList(), errorProviders = emptyList(),
                mode = plan.mode
            )
        }
        val empties = mutableListOf<LyricsProviderId>()
        val errors = mutableListOf<Pair<LyricsProviderId, String?>>()

        for (provider in plan.chain) {
            val result = try {
                provider.fetch(query)
            } catch (t: Throwable) {
                errors.add(provider.id to t.message)
                continue
            }
            when (result) {
                is ProviderResult.Success -> {
                    val validated = validate(result.data, query)
                    if (validated != null) {
                        return@withContext LyricsFetchOutcome(
                            data = validated.copy(providerName = result.provider.displayName),
                            usedProvider = result.provider,
                            emptyProviders = empties.toList(),
                            errorProviders = errors.toList(),
                            mode = plan.mode
                        )
                    } else {
                        empties.add(provider.id)
                    }
                }
                is ProviderResult.Empty -> empties.add(provider.id)
                is ProviderResult.Error -> errors.add(provider.id to result.message)
            }
            if (plan.mode == LyricsSelectionMode.MANUAL) break
        }
        LyricsFetchOutcome(
            data = null, usedProvider = null,
            emptyProviders = empties.toList(),
            errorProviders = errors.toList(),
            mode = plan.mode
        )
    }

    /**
     * Final guard against empty/junk lines. Delegates to Kana's existing
     * validity check so providers can't sneak in a stub.
     */
    private fun validate(data: LyricsData, query: LyricsQuery): LyricsData? {
        val sanitized = LrcParser.sanitizeLines(data.lines)
        if (sanitized.isEmpty()) return null
        val nonBlank = sanitized.filter { it.text.isNotBlank() && !zen.kana.app.data.lyrics.isIntroToken(it.text) }
        if (nonBlank.isEmpty()) return null
        return data.copy(lines = sanitized)
    }
}
