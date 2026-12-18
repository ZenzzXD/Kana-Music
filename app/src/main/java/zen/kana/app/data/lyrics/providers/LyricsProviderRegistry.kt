package zen.kana.app.data.lyrics.providers

import zen.kana.app.data.lyrics.LyricsData

/**
 * Resolves which providers to try, in what order, given the user's settings.
 *
 * MANUAL mode: exactly the selected provider, no silent fallback.
 * AUTO mode: enabled providers, ordered by user priority (default order fallback).
 */
data class ProviderPlan(
    /** Ordered list of providers the orchestrator should attempt. */
    val chain: List<LyricsProvider>,
    val mode: LyricsSelectionMode
)

class LyricsProviderRegistry(
    private val settings: ProviderSettingsSource
) {
    private val providersById: Map<LyricsProviderId, LyricsProvider> = mapOf(
        LyricsProviderId.LRCRED to LrcRedProvider(),
        LyricsProviderId.LRCLIB to LrcLibProvider(),
        LyricsProviderId.KUGOU to KuGouProvider(),
        LyricsProviderId.BINILYRICS to BiniLyricsProvider(),
        LyricsProviderId.UNISON to UnisonProvider(),
        LyricsProviderId.SIMPMUSIC to SimpMusicProvider(),
        LyricsProviderId.LYRICSPLUS to LyricsPlusProvider(),
        LyricsProviderId.PAXSENIX to PaxsenixProvider(),
        LyricsProviderId.ZEMER to ZemerProvider(),
        LyricsProviderId.YTMUSIC to YtMusicProvider(),
        LyricsProviderId.YT_SUBTITLE to YtSubtitleProvider()
    )

    fun all(): List<LyricsProviderId> = providersById.keys.toList()

    fun displayName(id: LyricsProviderId): String = id.displayName

    fun buildPlan(query: LyricsQuery): ProviderPlan {
        val mode = settings.selectionMode()
        if (mode == LyricsSelectionMode.MANUAL) {
            val primary = settings.manualProvider()
            val provider = primary?.let { providersById[it] }
            return if (provider != null) ProviderPlan(listOf(provider), LyricsSelectionMode.MANUAL)
            else ProviderPlan(emptyList(), LyricsSelectionMode.MANUAL)
        }
        val order = settings.autoOrder().filter { settings.isEnabled(it) }
        val chain = order.mapNotNull { providersById[it] }
        return ProviderPlan(chain, LyricsSelectionMode.AUTO)
    }
}

/** Read-only provider config the registry uses to build a plan. */
interface ProviderSettingsSource {
    fun selectionMode(): LyricsSelectionMode
    /** Used only in MANUAL mode. */
    fun manualProvider(): LyricsProviderId?
    /** Ordered providers for AUTO mode (may include disabled ones; they are filtered). */
    fun autoOrder(): List<LyricsProviderId>
    fun isEnabled(id: LyricsProviderId): Boolean
}

/** Result of running the whole plan, surfaced to the UI. */
data class LyricsFetchOutcome(
    val data: LyricsData?,
    /** Provider whose result was accepted, or null. */
    val usedProvider: LyricsProviderId?,
    /** All providers that returned Empty (not Error) in this run. */
    val emptyProviders: List<LyricsProviderId>,
    /** All providers that errored, with message. */
    val errorProviders: List<Pair<LyricsProviderId, String?>>,
    val mode: LyricsSelectionMode
)
