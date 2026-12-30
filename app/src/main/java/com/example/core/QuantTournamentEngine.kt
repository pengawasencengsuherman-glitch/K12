package com.example.core

import androidx.compose.runtime.Immutable
import org.json.JSONObject
import java.util.Locale
import kotlin.math.sqrt

enum class TournamentStatus(val label: String) {
    CHAMPION("JUARA"),
    SURVIVOR("LOLOS"),
    WARMUP("WARMUP"),
    ELIMINATED("GUGUR")
}

enum class TournamentTimeframe(val label: String) {
    H1("H1"),
    M15("M15")
}

enum class DuelWinner(val label: String) {
    RIVAL("BARU MENANG"),
    LEGACY("LAMA MENANG"),
    BOTH_FAILED("KEDUANYA GUGUR"),
    PENDING("WARMUP")
}

@Immutable
data class RivalPairing(
    val legacyId: String,
    val legacyName: String,
    val rivalId: String,
    val rivalName: String,
    val legacyMatchKeyM15: String,
    val legacyMatchKeyH1: String? = null
)

@Immutable
data class TournamentDuelRow(
    val legacyId: String,
    val legacyName: String,
    val rivalId: String,
    val rivalName: String,
    val timeframeLabel: String = "H1",
    val legacyAvailableOnTf: Boolean = true,
    val legacyTrades: Int,
    val legacyNetR1x: Double,
    val legacyNetR2x: Double = 0.0,
    val legacyPf1x: Double = 0.0,
    val legacyMaxDdR: Double = 0.0,
    val legacyEliminated: Boolean = false,
    val legacyElimReason: String? = null,
    val rivalTrades: Int,
    val rivalNetR1x: Double,
    val rivalNetR2x: Double,
    val rivalPf1x: Double = 0.0,
    val rivalMaxDdR: Double = 0.0,
    val rivalEliminated: Boolean = false,
    val rivalElimReason: String? = null,
    val winner: DuelWinner,
    val eliminatedName: String?
)

@Immutable
data class TournamentArenaRow(
    val rank: Int,
    val engineId: String,
    val engineName: String,
    val familyTag: String,
    val rivalLegacyName: String,
    val status: TournamentStatus,
    val eliminationReason: String?,
    val stats1x: ChallengerBacktestStats,
    val stats2x: ChallengerBacktestStats
)

@Immutable
data class TournamentReport(
    val computedAtMs: Long = 0L,
    val timeframe: TournamentTimeframe = TournamentTimeframe.H1,
    val datasetLabel: String = "-",
    val minTradesRequired: Int = QuantTournamentEngine.DEFAULT_MIN_WF_TRADES,
    val rows: List<TournamentArenaRow> = emptyList(),
    val duels: List<TournamentDuelRow> = emptyList(),
    val rivalWins: Int = 0,
    val legacyWins: Int = 0,
    val bothFailedDuels: Int = 0,
    val pendingDuels: Int = 0,
    val championName: String? = null,
    val eliminatedCount: Int = 0,
    val survivorCount: Int = 0,
    val zfM15Available: Boolean = false,
    val zfM15Trades: Int = 0,
    val zfM15WinRatePct: Double = 0.0,
    val zfM15NetR: Double = 0.0,
    val zfM15Pf: Double = 0.0,
    val zfM15MaxDdR: Double = 0.0,
    val summaryNote: String = ""
)

@Immutable
data class TournamentEngineRecord(
    val stat: EnginePerfStat = EnginePerfStat(),
    val openShadow: ShadowPositionRecord? = null,
    val eliminated: Boolean = false,
    val eliminationReason: String? = null
)

@Immutable
data class TournamentLiveState(
    val autoElimEnabled: Boolean = true,
    val records: Map<String, TournamentEngineRecord> = QuantTournamentEngine.ALL_IDS.associateWith { TournamentEngineRecord() }
)

@Immutable
data class TournamentLiveRow(
    val rank: Int,
    val engineId: String,
    val engineName: String,
    val familyTag: String,
    val rivalLegacyName: String,
    val status: TournamentStatus,
    val eliminationReason: String?,
    val stat: EnginePerfStat,
    val openDirLabel: String?,
    val openMovedToBe: Boolean,
    val signal: ChallengerSignal?
)

/**
 * Darwinian 11-vs-11 Auto-Elimination Arena matching EVERY existing live engine
 * against a strictly orthogonal rival using zero-lookahead causal evaluation
 * and honest, unbiased elimination rules.
 */
object QuantTournamentEngine {

    val RIVAL_PAIRINGS: List<RivalPairing> = listOf(
        RivalPairing("ZF", "ZF-Core", BocpdHawkesEngine.ENGINE_ID, BocpdHawkesEngine.ENGINE_NAME, "ZF-Core", null),
        RivalPairing("APEX", "APEX-Q", DfaOuEngine.ENGINE_ID, DfaOuEngine.ENGINE_NAME, "APEX-Q V1", OrthogonalQuantEngines.NAME_APEX_Q),
        RivalPairing("STRAT", "STRAT-X", EvtGpdEngine.ENGINE_ID, EvtGpdEngine.ENGINE_NAME, "STRAT-X V1", OrthogonalQuantEngines.NAME_STRAT_X),
        RivalPairing("PULSE", "PULSE-V", VarianceRatioEngine.ENGINE_ID, VarianceRatioEngine.ENGINE_NAME, "PULSE-V V1", OrthogonalQuantEngines.NAME_PULSE_V),
        RivalPairing("MACRO", "MACRO-X", HmmFilterEngine.ENGINE_ID, HmmFilterEngine.ENGINE_NAME, "MACRO-X", null),
        RivalPairing("SPECTRA", "SPECTRA-Z", GoertzelCycleEngine.ENGINE_ID, GoertzelCycleEngine.ENGINE_NAME, "SPECTRA-Z V1", OrthogonalQuantEngines.NAME_SPECTRA_Z),
        RivalPairing("VORTEX", "VORTEX-M", VpinKyleEngine.ENGINE_ID, VpinKyleEngine.ENGINE_NAME, "VORTEX-M V1", OrthogonalQuantEngines.NAME_VORTEX_M),
        RivalPairing("CHRONO", "CHRONO-F", MarkovChainEngine.ENGINE_ID, MarkovChainEngine.ENGINE_NAME, "CHRONO-F V1", OrthogonalQuantEngines.NAME_CHRONO_F),
        RivalPairing("RELVAL", "RELVAL-G", TheilSenEngine.ENGINE_ID, TheilSenEngine.ENGINE_NAME, "RELVAL-G", null),
        RivalPairing("ENTROPY", "ENTROPY-K", PermEntropyEngine.ENGINE_ID, PermEntropyEngine.ENGINE_NAME, "ENTROPY-K V1", OrthogonalQuantEngines.NAME_ENTROPY_K),
        RivalPairing("EMAX", "EMAX-17", CusumSprtEngine.ENGINE_ID, CusumSprtEngine.ENGINE_NAME, "EMAX-17 V1", null)
    )

    val ALL_IDS: List<String> = RIVAL_PAIRINGS.map { it.rivalId }

    private val RIVAL_TO_LEGACY_NAME: Map<String, String> =
        RIVAL_PAIRINGS.associate { it.rivalId to it.legacyName }

    const val DEFAULT_MIN_WF_TRADES = 10
    const val DEFAULT_MIN_LIVE_DECISIVE = 10
    const val MAX_DRAWDOWN_R = 8.0
    const val MIN_PROFIT_FACTOR = 1.05
    const val LCB_OUTRANK_MARGIN_R = 0.15

    fun metaFor(id: String): Pair<String, String> = when (id) {
        BocpdHawkesEngine.ENGINE_ID -> BocpdHawkesEngine.ENGINE_NAME to "Change-Point · Hawkes"
        DfaOuEngine.ENGINE_ID -> DfaOuEngine.ENGINE_NAME to DfaOuEngine.FAMILY_TAG
        EvtGpdEngine.ENGINE_ID -> EvtGpdEngine.ENGINE_NAME to EvtGpdEngine.FAMILY_TAG
        VarianceRatioEngine.ENGINE_ID -> VarianceRatioEngine.ENGINE_NAME to VarianceRatioEngine.FAMILY_TAG
        HmmFilterEngine.ENGINE_ID -> HmmFilterEngine.ENGINE_NAME to HmmFilterEngine.FAMILY_TAG
        GoertzelCycleEngine.ENGINE_ID -> GoertzelCycleEngine.ENGINE_NAME to GoertzelCycleEngine.FAMILY_TAG
        VpinKyleEngine.ENGINE_ID -> VpinKyleEngine.ENGINE_NAME to VpinKyleEngine.FAMILY_TAG
        MarkovChainEngine.ENGINE_ID -> MarkovChainEngine.ENGINE_NAME to MarkovChainEngine.FAMILY_TAG
        TheilSenEngine.ENGINE_ID -> TheilSenEngine.ENGINE_NAME to TheilSenEngine.FAMILY_TAG
        PermEntropyEngine.ENGINE_ID -> PermEntropyEngine.ENGINE_NAME to PermEntropyEngine.FAMILY_TAG
        CusumSprtEngine.ENGINE_ID -> CusumSprtEngine.ENGINE_NAME to CusumSprtEngine.FAMILY_TAG
        else -> id to "Kustom"
    }

    fun evaluateAllLatest(
        candles: List<Candle>,
        spreadUsd: Double = 0.25,
        slippageUsd: Double = 0.20,
        commissionPerOzUsd: Double = 0.07
    ): List<ChallengerSignal> = listOf(
        toChallengerSignal(BocpdHawkesEngine.evaluateLatest(candles, spreadUsd, slippageUsd, commissionPerOzUsd)),
        DfaOuEngine.evaluateLatest(candles, spreadUsd, slippageUsd, commissionPerOzUsd),
        EvtGpdEngine.evaluateLatest(candles, spreadUsd, slippageUsd, commissionPerOzUsd),
        VarianceRatioEngine.evaluateLatest(candles, spreadUsd, slippageUsd, commissionPerOzUsd),
        HmmFilterEngine.evaluateLatest(candles, spreadUsd, slippageUsd, commissionPerOzUsd),
        GoertzelCycleEngine.evaluateLatest(candles, spreadUsd, slippageUsd, commissionPerOzUsd),
        VpinKyleEngine.evaluateLatest(candles, spreadUsd, slippageUsd, commissionPerOzUsd),
        MarkovChainEngine.evaluateLatest(candles, spreadUsd, slippageUsd, commissionPerOzUsd),
        TheilSenEngine.evaluateLatest(candles, spreadUsd, slippageUsd, commissionPerOzUsd),
        PermEntropyEngine.evaluateLatest(candles, spreadUsd, slippageUsd, commissionPerOzUsd),
        CusumSprtEngine.evaluateLatest(candles, spreadUsd, slippageUsd, commissionPerOzUsd)
    )

    fun toChallengerSignal(s: BocpdHawkesSignal): ChallengerSignal = ChallengerSignal(
        engineId = BocpdHawkesEngine.ENGINE_ID,
        engineName = BocpdHawkesEngine.ENGINE_NAME,
        familyTag = "Change-Point · Hawkes",
        timestampMs = s.timestampMs,
        direction = s.direction,
        convictionPct = s.convictionPct,
        entryPrice = s.entryPrice,
        stopLoss = s.stopLoss,
        tp1Price = s.tp1Price,
        tp2Price = s.tp2Price,
        riskUsd = s.riskUsd,
        netRr = s.netRr,
        primaryMetricLabel = "P(CP) / λ",
        primaryMetricValue = String.format(Locale.US, "%.0f%% · %.2f", s.changePointProb * 100.0, s.hawkesLambda),
        secondaryMetricLabel = "RS± SKEW",
        secondaryMetricValue = String.format(Locale.US, "%+.2f", s.semivarianceSkew),
        isActionable = s.isActionable,
        gateReason = s.gateReason,
        rationale = s.rationale
    )

    private fun bocpdToChallengerStats(b: BocpdHawkesBacktestStats): ChallengerBacktestStats {
        val approxSe = if (b.trades >= 2) {
            val wr = (b.winRatePct / 100.0).coerceIn(0.0, 1.0)
            val variance = (wr * (1.0 - wr) * 9.0).coerceAtLeast(0.25)
            sqrt(variance / b.trades.toDouble())
        } else 99.0
        val lcb = if (b.trades >= 2) b.expectancyR - 0.75 * approxSe else Double.NEGATIVE_INFINITY
        return ChallengerBacktestStats(
            engineId = BocpdHawkesEngine.ENGINE_ID,
            engineName = BocpdHawkesEngine.ENGINE_NAME,
            familyTag = "Change-Point · Hawkes",
            costMultiplier = b.costMultiplier,
            barsEvaluated = b.barsEvaluated,
            trades = b.trades,
            wins = b.wins,
            losses = b.losses,
            timeStops = b.timeStops,
            winRatePct = b.winRatePct,
            netR = b.netR,
            profitFactor = b.profitFactor,
            maxDrawdownR = b.maxDrawdownR,
            expectancyR = b.expectancyR,
            lowerConfBoundR = lcb
        )
    }

    fun runWalkForwardTournament(
        candles: List<Candle>,
        spreadUsd: Double = 0.25,
        slippageUsd: Double = 0.20,
        commissionPerOzUsd: Double = 0.07,
        minTradesRequired: Int = DEFAULT_MIN_WF_TRADES,
        timeframe: TournamentTimeframe = TournamentTimeframe.H1,
        datasetLabel: String = "${timeframe.label} ${candles.size} bar",
        nowMs: Long = System.currentTimeMillis()
    ): TournamentReport {
        val pairs = listOf(
            bocpdToChallengerStats(BocpdHawkesEngine.runBacktest(candles, spreadUsd, slippageUsd, commissionPerOzUsd, 1.0, timeframe.label)) to
                bocpdToChallengerStats(BocpdHawkesEngine.runBacktest(candles, spreadUsd, slippageUsd, commissionPerOzUsd, 2.0, timeframe.label)),
            DfaOuEngine.runBacktest(candles, spreadUsd, slippageUsd, commissionPerOzUsd, 1.0) to
                DfaOuEngine.runBacktest(candles, spreadUsd, slippageUsd, commissionPerOzUsd, 2.0),
            EvtGpdEngine.runBacktest(candles, spreadUsd, slippageUsd, commissionPerOzUsd, 1.0) to
                EvtGpdEngine.runBacktest(candles, spreadUsd, slippageUsd, commissionPerOzUsd, 2.0),
            VarianceRatioEngine.runBacktest(candles, spreadUsd, slippageUsd, commissionPerOzUsd, 1.0) to
                VarianceRatioEngine.runBacktest(candles, spreadUsd, slippageUsd, commissionPerOzUsd, 2.0),
            HmmFilterEngine.runBacktest(candles, spreadUsd, slippageUsd, commissionPerOzUsd, 1.0) to
                HmmFilterEngine.runBacktest(candles, spreadUsd, slippageUsd, commissionPerOzUsd, 2.0),
            GoertzelCycleEngine.runBacktest(candles, spreadUsd, slippageUsd, commissionPerOzUsd, 1.0) to
                GoertzelCycleEngine.runBacktest(candles, spreadUsd, slippageUsd, commissionPerOzUsd, 2.0),
            VpinKyleEngine.runBacktest(candles, spreadUsd, slippageUsd, commissionPerOzUsd, 1.0) to
                VpinKyleEngine.runBacktest(candles, spreadUsd, slippageUsd, commissionPerOzUsd, 2.0),
            MarkovChainEngine.runBacktest(candles, spreadUsd, slippageUsd, commissionPerOzUsd, 1.0) to
                MarkovChainEngine.runBacktest(candles, spreadUsd, slippageUsd, commissionPerOzUsd, 2.0),
            TheilSenEngine.runBacktest(candles, spreadUsd, slippageUsd, commissionPerOzUsd, 1.0) to
                TheilSenEngine.runBacktest(candles, spreadUsd, slippageUsd, commissionPerOzUsd, 2.0),
            PermEntropyEngine.runBacktest(candles, spreadUsd, slippageUsd, commissionPerOzUsd, 1.0) to
                PermEntropyEngine.runBacktest(candles, spreadUsd, slippageUsd, commissionPerOzUsd, 2.0),
            CusumSprtEngine.runBacktest(candles, spreadUsd, slippageUsd, commissionPerOzUsd, 1.0) to
                CusumSprtEngine.runBacktest(candles, spreadUsd, slippageUsd, commissionPerOzUsd, 2.0)
        )
        return adjudicateWalkForward(
            pairs = pairs,
            minTradesRequired = minTradesRequired,
            timeframe = timeframe,
            datasetLabel = datasetLabel,
            nowMs = nowMs
        )
    }

    fun adjudicateWalkForward(
        pairs: List<Pair<ChallengerBacktestStats, ChallengerBacktestStats>>,
        minTradesRequired: Int = DEFAULT_MIN_WF_TRADES,
        timeframe: TournamentTimeframe = TournamentTimeframe.H1,
        datasetLabel: String = "-",
        nowMs: Long = System.currentTimeMillis()
    ): TournamentReport {
        val prelim = pairs.map { (s1, s2) ->
            // Strictly independent self-qualification: never influenced by unrelated engines
            val reason = evaluateSelfFailureReason(
                trades = s1.trades,
                netR1x = s1.netR,
                netR2x = s2.netR,
                pf1x = s1.profitFactor,
                maxDdR = s1.maxDrawdownR,
                minTradesRequired = minTradesRequired
            )
            val status = when {
                s1.trades < minTradesRequired -> TournamentStatus.WARMUP
                reason != null -> TournamentStatus.ELIMINATED
                else -> TournamentStatus.SURVIVOR
            }
            TournamentArenaRow(
                rank = 0,
                engineId = s1.engineId,
                engineName = s1.engineName,
                familyTag = s1.familyTag,
                rivalLegacyName = RIVAL_TO_LEGACY_NAME[s1.engineId] ?: "-",
                status = status,
                eliminationReason = reason,
                stats1x = s1,
                stats2x = s2
            )
        }

        val leaderId = prelim
            .filter { it.status == TournamentStatus.SURVIVOR }
            .sortedWith(
                compareByDescending<TournamentArenaRow> { it.stats2x.netR }
                    .thenByDescending { it.stats1x.profitFactor }
                    .thenBy { it.stats1x.maxDrawdownR }
            )
            .firstOrNull()?.engineId

        val updated = prelim.map { row ->
            if (row.engineId == leaderId) row.copy(status = TournamentStatus.CHAMPION) else row
        }

        val finalSorted = updated.sortedWith(
            compareBy<TournamentArenaRow> {
                when (it.status) {
                    TournamentStatus.CHAMPION -> 0
                    TournamentStatus.SURVIVOR -> 1
                    TournamentStatus.WARMUP -> 2
                    TournamentStatus.ELIMINATED -> 3
                }
            }
                .thenByDescending { if (it.stats1x.trades > 0) it.stats2x.netR else Double.NEGATIVE_INFINITY }
                .thenByDescending { it.stats1x.netR }
                .thenByDescending { it.stats1x.trades }
        ).mapIndexed { index, r -> r.copy(rank = index + 1) }

        val champ = finalSorted.firstOrNull { it.status == TournamentStatus.CHAMPION }
        val elimCount = finalSorted.count { it.status == TournamentStatus.ELIMINATED }
        val survCount = finalSorted.count { it.status == TournamentStatus.CHAMPION || it.status == TournamentStatus.SURVIVOR }
        val note = when {
            champ != null -> "TF ${timeframe.label} · Juara independen: ${champ.engineName} (2× ${formatR(champ.stats2x.netR)}). $elimCount gugur sendiri; $survCount lolos."
            elimCount > 0 -> "TF ${timeframe.label} · Belum ada rival lolos semua gerbang (2× ≥ 0 & ≥$minTradesRequired trade). $elimCount gugur."
            else -> "TF ${timeframe.label} · Belum cukup trade (butuh ≥$minTradesRequired trade/mesin)."
        }

        return TournamentReport(
            computedAtMs = nowMs,
            timeframe = timeframe,
            datasetLabel = datasetLabel,
            minTradesRequired = minTradesRequired,
            rows = finalSorted,
            championName = champ?.engineName,
            eliminatedCount = elimCount,
            survivorCount = survCount,
            summaryNote = note
        )
    }

    /**
     * Strictly independent, symmetric, same-timeframe 1-vs-1 duel adjudication.
     * Both Legacy and Rival MUST run on the exact same [timeframe] bars under identical
     * 1x and 2x transaction cost rules. Zero cross-pair influence: only direct opponents
     * decide each duel.
     */
    fun attachSameTimeframeDuels(
        baseReport: TournamentReport,
        timeframe: TournamentTimeframe,
        legacyRows1x: List<BacktestRow>,
        legacyRows2x: List<BacktestRow>,
        minTradesRequired: Int = baseReport.minTradesRequired
    ): TournamentReport {
        val rivalById = baseReport.rows.associateBy { it.engineId }
        val duels = ArrayList<TournamentDuelRow>(RIVAL_PAIRINGS.size)
        var rivalWins = 0
        var legacyWins = 0
        var bothFailed = 0
        var pending = 0
        val rivalUpdateMap = HashMap<String, Pair<TournamentStatus, String?>>()

        for (pair in RIVAL_PAIRINGS) {
            val matchKey = when (timeframe) {
                TournamentTimeframe.M15 -> pair.legacyMatchKeyM15
                TournamentTimeframe.H1 -> pair.legacyMatchKeyH1
            }
            val leg1 = matchKey?.let { key -> legacyRows1x.firstOrNull { it.engineName.equals(key, ignoreCase = true) } }
            val leg2 = matchKey?.let { key -> legacyRows2x.firstOrNull { it.engineName.equals(key, ignoreCase = true) } }
            val riv = rivalById[pair.rivalId]

            val legTrades = leg1?.totalTrades ?: 0
            val legNet1 = leg1?.totalNetR ?: 0.0
            val legNet2 = leg2?.totalNetR ?: legNet1
            val legPf1 = leg1?.profitFactor ?: 0.0
            val legDd = leg1?.maxDrawdownR ?: 0.0

            val rivTrades = riv?.stats1x?.trades ?: 0
            val rivNet1 = riv?.stats1x?.netR ?: 0.0
            val rivNet2 = riv?.stats2x?.netR ?: 0.0
            val rivPf1 = riv?.stats1x?.profitFactor ?: 0.0
            val rivDd = riv?.stats1x?.maxDrawdownR ?: 0.0

            val legAvailable = leg1 != null && leg2 != null
            val bothReady = legAvailable && legTrades >= minTradesRequired && rivTrades >= minTradesRequired

            val legFail = if (legAvailable && legTrades >= minTradesRequired) {
                evaluateSelfFailureReason(legTrades, legNet1, legNet2, legPf1, legDd, minTradesRequired)
            } else null
            val rivFail = if (rivTrades >= minTradesRequired) {
                evaluateSelfFailureReason(rivTrades, rivNet1, rivNet2, rivPf1, rivDd, minTradesRequired)
            } else null

            val winner: DuelWinner
            var legElim = false
            var rivElim = false
            var legReason = legFail
            var rivReason = rivFail
            val elimName: String?

            if (!bothReady) {
                winner = DuelWinner.PENDING
                pending++
                // Even if legacy is unavailable on this TF, a rival still faces its own independent rules
                if (rivFail != null) {
                    rivElim = true
                    rivalUpdateMap[pair.rivalId] = TournamentStatus.ELIMINATED to rivFail
                }
                elimName = if (!legAvailable && rivElim) pair.rivalName else null
            } else {
                val legPassed = legFail == null
                val rivPassed = rivFail == null
                when {
                    rivPassed && !legPassed -> {
                        winner = DuelWinner.RIVAL
                        legElim = true
                        rivalWins++
                        elimName = pair.legacyName
                    }
                    legPassed && !rivPassed -> {
                        winner = DuelWinner.LEGACY
                        rivElim = true
                        legacyWins++
                        elimName = pair.rivalName
                    }
                    !legPassed && !rivPassed -> {
                        winner = DuelWinner.BOTH_FAILED
                        legElim = true
                        rivElim = true
                        bothFailed++
                        elimName = "${pair.legacyName} & ${pair.rivalName}"
                    }
                    else -> {
                        // Both passed independent rules -> compare directly on 2x Net R, then 1x PF, then lower MaxDD
                        val rivWinsDirect = when {
                            rivNet2 > legNet2 + 1e-6 -> true
                            legNet2 > rivNet2 + 1e-6 -> false
                            rivPf1 > legPf1 + 1e-6 -> true
                            legPf1 > rivPf1 + 1e-6 -> false
                            else -> rivDd <= legDd
                        }
                        if (rivWinsDirect) {
                            winner = DuelWinner.RIVAL
                            legElim = true
                            legReason = "Kalah duel ${timeframe.label} vs ${pair.rivalName} (2× ${formatR(legNet2)} vs ${formatR(rivNet2)})"
                            rivalWins++
                            elimName = pair.legacyName
                        } else {
                            winner = DuelWinner.LEGACY
                            rivElim = true
                            rivReason = "Kalah duel ${timeframe.label} vs ${pair.legacyName} (2× ${formatR(rivNet2)} vs ${formatR(legNet2)})"
                            legacyWins++
                            elimName = pair.rivalName
                        }
                    }
                }
                rivalUpdateMap[pair.rivalId] = if (rivElim) {
                    TournamentStatus.ELIMINATED to (rivReason ?: "Gugur di duel ${timeframe.label}")
                } else {
                    TournamentStatus.SURVIVOR to null
                }
            }

            duels.add(
                TournamentDuelRow(
                    legacyId = pair.legacyId,
                    legacyName = pair.legacyName,
                    rivalId = pair.rivalId,
                    rivalName = pair.rivalName,
                    timeframeLabel = timeframe.label,
                    legacyAvailableOnTf = legAvailable,
                    legacyTrades = legTrades,
                    legacyNetR1x = legNet1,
                    legacyNetR2x = legNet2,
                    legacyPf1x = legPf1,
                    legacyMaxDdR = legDd,
                    legacyEliminated = legElim,
                    legacyElimReason = legReason,
                    rivalTrades = rivTrades,
                    rivalNetR1x = rivNet1,
                    rivalNetR2x = rivNet2,
                    rivalPf1x = rivPf1,
                    rivalMaxDdR = rivDd,
                    rivalEliminated = rivElim,
                    rivalElimReason = rivReason,
                    winner = winner,
                    eliminatedName = elimName
                )
            )
        }

        val updatedRows = baseReport.rows.map { row ->
            val upd = rivalUpdateMap[row.engineId]
            if (upd != null) {
                row.copy(status = upd.first, eliminationReason = upd.second)
            } else row
        }
        val champRow = updatedRows
            .filter { it.status == TournamentStatus.SURVIVOR || it.status == TournamentStatus.CHAMPION }
            .maxByOrNull { it.stats2x.netR }
        val finalRows = updatedRows.map { r ->
            when {
                champRow != null && r.engineId == champRow.engineId -> r.copy(status = TournamentStatus.CHAMPION)
                r.status == TournamentStatus.CHAMPION && r.engineId != champRow?.engineId -> r.copy(status = TournamentStatus.SURVIVOR)
                else -> r
            }
        }
        val missingNote = when (timeframe) {
            TournamentTimeframe.H1 -> "ZF-Core, MACRO-X, RELVAL-G & EMAX-17 belum ada mesin H1 offline (diadu via shadow live)."
            TournamentTimeframe.M15 -> "ZF-Core, MACRO-X & RELVAL-G belum ada backtest M15 offline (diadu via shadow live)."
        }
        val note = "Aturan adil TF ${timeframe.label} (1× & 2× sama persis, analisa independen): " +
            "Baru $rivalWins · Lama $legacyWins · Keduanya Gugur $bothFailed · Warmup $pending. $missingNote"

        return baseReport.copy(
            timeframe = timeframe,
            rows = finalRows,
            duels = duels,
            rivalWins = rivalWins,
            legacyWins = legacyWins,
            bothFailedDuels = bothFailed,
            pendingDuels = pending,
            championName = champRow?.engineName,
            eliminatedCount = finalRows.count { it.status == TournamentStatus.ELIMINATED },
            survivorCount = finalRows.count { it.status == TournamentStatus.CHAMPION || it.status == TournamentStatus.SURVIVOR },
            summaryNote = note
        )
    }

    private fun evaluateSelfFailureReason(
        trades: Int,
        netR1x: Double,
        netR2x: Double,
        pf1x: Double,
        maxDdR: Double,
        minTradesRequired: Int
    ): String? {
        if (trades < minTradesRequired) return null
        val exp1x = netR1x / trades.toDouble()
        return when {
            !netR2x.isFinite() || netR2x < 0.0 -> "Gagal biaya 2× (${formatR(netR2x)})"
            !exp1x.isFinite() || exp1x < 0.0 || !pf1x.isFinite() || pf1x < MIN_PROFIT_FACTOR ->
                "Expectancy/PF lemah (PF ${String.format(Locale.US, "%.2f", pf1x)})"
            !maxDdR.isFinite() || maxDdR > MAX_DRAWDOWN_R ->
                "Drawdown berlebih (${String.format(Locale.US, "%.1fR", maxDdR)})"
            else -> null
        }
    }

    fun applyLiveElimination(
        records: Map<String, TournamentEngineRecord>,
        autoElimEnabled: Boolean,
        minDecisive: Int = DEFAULT_MIN_LIVE_DECISIVE
    ): Pair<Map<String, TournamentEngineRecord>, Boolean> {
        if (!autoElimEnabled) return records to false
        var changed = false
        val next = LinkedHashMap<String, TournamentEngineRecord>(ALL_IDS.size)
        for (id in ALL_IDS) {
            val rec = records[id] ?: TournamentEngineRecord()
            if (!rec.eliminated && rec.stat.totalDecisive >= minDecisive && rec.stat.netR < 0.0) {
                next[id] = rec.copy(
                    eliminated = true,
                    eliminationReason = "Shadow kalah (${formatR(rec.stat.netR)} / ${rec.stat.totalDecisive}t)",
                    openShadow = null
                )
                changed = true
            } else {
                next[id] = rec
            }
        }
        return next to changed
    }

    fun buildLiveRows(
        state: TournamentLiveState,
        signals: List<ChallengerSignal>,
        minDecisive: Int = DEFAULT_MIN_LIVE_DECISIVE
    ): List<TournamentLiveRow> {
        val sigMap = signals.associateBy { it.engineId }
        val qualifiedIds = ALL_IDS.filter { id ->
            val rec = state.records[id] ?: TournamentEngineRecord()
            !rec.eliminated && rec.stat.totalDecisive >= minDecisive && rec.stat.netR > 0.0
        }
        val champId = qualifiedIds.maxByOrNull { id ->
            val s = state.records[id]?.stat ?: EnginePerfStat()
            s.netR / (s.totalAll.toDouble() + 8.0)
        }

        return ALL_IDS.map { id ->
            val (name, fam) = metaFor(id)
            val rec = state.records[id] ?: TournamentEngineRecord()
            val status = when {
                rec.eliminated -> TournamentStatus.ELIMINATED
                id == champId -> TournamentStatus.CHAMPION
                rec.stat.totalDecisive >= minDecisive -> TournamentStatus.SURVIVOR
                else -> TournamentStatus.WARMUP
            }
            TournamentLiveRow(
                rank = 0,
                engineId = id,
                engineName = name,
                familyTag = fam,
                rivalLegacyName = RIVAL_TO_LEGACY_NAME[id] ?: "-",
                status = status,
                eliminationReason = rec.eliminationReason,
                stat = rec.stat,
                openDirLabel = rec.openShadow?.dir?.label,
                openMovedToBe = rec.openShadow?.movedToBe == true,
                signal = sigMap[id]
            )
        }.sortedWith(
            compareBy<TournamentLiveRow> {
                when (it.status) {
                    TournamentStatus.CHAMPION -> 0
                    TournamentStatus.SURVIVOR -> 1
                    TournamentStatus.WARMUP -> 2
                    TournamentStatus.ELIMINATED -> 3
                }
            }
                .thenByDescending { if (it.stat.totalAll > 0) it.stat.netR else Double.NEGATIVE_INFINITY }
                .thenByDescending { it.openDirLabel != null }
                .thenBy { ALL_IDS.indexOf(it.engineId) }
        ).mapIndexed { idx, row -> row.copy(rank = idx + 1) }
    }

    fun encodeLiveState(state: TournamentLiveState): String {
        val root = JSONObject()
        root.put("auto", state.autoElimEnabled)
        val recs = JSONObject()
        for (id in ALL_IDS) {
            val r = state.records[id] ?: TournamentEngineRecord()
            val obj = JSONObject()
                .put("w", r.stat.wins)
                .put("l", r.stat.losses)
                .put("b", r.stat.breakevens)
                .put("r", if (r.stat.netR.isFinite()) r.stat.netR else 0.0)
                .put("el", r.eliminated)
            if (!r.eliminationReason.isNullOrBlank()) {
                obj.put("er", r.eliminationReason)
            }
            val open = r.openShadow
            if (open != null) {
                obj.put(
                    "open",
                    JSONObject()
                        .put("k", open.key)
                        .put("d", open.dir.name)
                        .put("e", open.entry)
                        .put("s", open.sl)
                        .put("t", open.tp1)
                        .put("m", open.movedToBe)
                        .put("ts", open.openedAtMs)
                )
            }
            recs.put(id, obj)
        }
        root.put("recs", recs)
        return root.toString()
    }

    fun decodeLiveState(raw: String?): TournamentLiveState {
        if (raw.isNullOrBlank()) return TournamentLiveState()
        return runCatching {
            val root = JSONObject(raw)
            val autoElim = root.optBoolean("auto", true)
            val recsObj = root.optJSONObject("recs")
            val map = LinkedHashMap<String, TournamentEngineRecord>(ALL_IDS.size)
            for (id in ALL_IDS) {
                val obj = recsObj?.optJSONObject(id)
                if (obj == null) {
                    map[id] = TournamentEngineRecord()
                    continue
                }
                val stat = EnginePerfStat(
                    wins = obj.optInt("w", 0).coerceAtLeast(0),
                    losses = obj.optInt("l", 0).coerceAtLeast(0),
                    breakevens = obj.optInt("b", 0).coerceAtLeast(0),
                    netR = obj.optDouble("r", 0.0).let { if (it.isFinite()) it else 0.0 }
                )
                val openObj = obj.optJSONObject("open")
                val open = if (openObj != null) {
                    val dir = runCatching { SignalDirection.valueOf(openObj.optString("d", "BUY")) }.getOrDefault(SignalDirection.BUY)
                    val entry = openObj.optDouble("e", 0.0)
                    val sl = openObj.optDouble("s", 0.0)
                    val tp1 = openObj.optDouble("t", 0.0)
                    if (LiveEngineRecapCalculator.isValidBracket(dir, entry, sl, tp1)) {
                        ShadowPositionRecord(
                            key = openObj.optString("k", id),
                            dir = dir,
                            entry = entry,
                            sl = sl,
                            tp1 = tp1,
                            engines = setOf(id),
                            movedToBe = openObj.optBoolean("m", false),
                            openedAtMs = openObj.optLong("ts", 0L).coerceAtLeast(0L)
                        )
                    } else null
                } else null
                val eliminated = obj.optBoolean("el", false)
                val reason = obj.optString("er", "").takeIf { it.isNotBlank() }
                map[id] = TournamentEngineRecord(
                    stat = stat,
                    openShadow = if (eliminated) null else open,
                    eliminated = eliminated,
                    eliminationReason = reason
                )
            }
            TournamentLiveState(autoElimEnabled = autoElim, records = map)
        }.getOrDefault(TournamentLiveState())
    }

    fun applyWalkForwardElimination(
        current: TournamentLiveState,
        report: TournamentReport
    ): TournamentLiveState {
        if (!current.autoElimEnabled) return current
        val next = LinkedHashMap<String, TournamentEngineRecord>(ALL_IDS.size)
        val byId = report.rows.associateBy { it.engineId }
        for (id in ALL_IDS) {
            val old = current.records[id] ?: TournamentEngineRecord()
            val row = byId[id]
            next[id] = when (row?.status) {
                TournamentStatus.ELIMINATED -> old.copy(
                    eliminated = true,
                    eliminationReason = row.eliminationReason ?: "Eliminasi walk-forward",
                    openShadow = null
                )
                TournamentStatus.CHAMPION, TournamentStatus.SURVIVOR -> old.copy(
                    eliminated = false,
                    eliminationReason = null
                )
                else -> old
            }
        }
        return current.copy(records = next)
    }

    private fun formatR(value: Double): String =
        if (value.isFinite()) String.format(Locale.US, "%+.2fR", value) else "—"
}
