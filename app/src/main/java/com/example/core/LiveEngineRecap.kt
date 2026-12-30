package com.example.core

import androidx.compose.runtime.Immutable
import kotlin.math.abs

enum class LiveRecapMode(val label: String) {
    SOLO("Solo Mesin"),
    CONFLUENCE("Konfluensi")
}

enum class LiveEngineTier(val label: String) {
    UNGGUL("UNGGUL"),
    SEHAT("SEHAT"),
    WASPADA("WASPADA"),
    KALIBRASI("KALIBRASI"),
    MENUNGGU("MENUNGGU")
}

@Immutable
data class LiveEngineMeta(
    val id: String,
    val displayName: String,
    val shortCode: String,
    val familyLabel: String
)

@Immutable
data class LiveEngineRankRow(
    val rank: Int,
    val engineId: String,
    val displayName: String,
    val shortCode: String,
    val familyLabel: String,
    val wins: Int,
    val losses: Int,
    val breakevens: Int,
    val totalDecisive: Int,
    val totalAll: Int,
    val winRatePct: Double,
    val netR: Double,
    val expectancyR: Double,
    val rankingScore: Double,
    val weightMultiplier: Double,
    val hasOpenShadow: Boolean,
    val openDirLabel: String?,
    val openMovedToBe: Boolean,
    val tier: LiveEngineTier
)

/**
 * Pure Kotlin calculator ranking all 11 live engines best -> worst from REAL tracked shadow trades.
 * Never fabricates data: engines with 0 closed trades stay labeled MENUNGGU at the bottom.
 */
object LiveEngineRecapCalculator {

    const val PRIOR_TRADES = 10.0

    val ENGINE_METADATA: List<LiveEngineMeta> = listOf(
        LiveEngineMeta("ZF", "ZF-Core V3.0", "ZF", "Playbook A–D"),
        LiveEngineMeta("APEX", "APEX-Q V1", "APX", "Trend / Mom"),
        LiveEngineMeta("STRAT", "STRAT-X V1", "STR", "Struktur Pasar"),
        LiveEngineMeta("PULSE", "PULSE-V V1", "PLS", "Volatilitas"),
        LiveEngineMeta("MACRO", "MACRO-X V1", "MAC", "Makro · ATR*"),
        LiveEngineMeta("SPECTRA", "SPECTRA-Z V1", "SPC", "Spektral / Level"),
        LiveEngineMeta("VORTEX", "VORTEX-M V1", "VTX", "Mikrostruktur"),
        LiveEngineMeta("CHRONO", "CHRONO-F V1", "CHR", "Waktu / Sesi"),
        LiveEngineMeta("RELVAL", "RELVAL-G V1", "RVL", "Cross-Asset"),
        LiveEngineMeta("ENTROPY", "ENTROPY-K V1", "ENT", "Fisika / Kalman"),
        LiveEngineMeta("EMAX", "EMAX-17 V1", "EMX", "EMA 17/65 · ADX")
    )

    private val META_INDEX: Map<String, Int> =
        ENGINE_METADATA.withIndex().associate { (idx, meta) -> meta.id to idx }

    fun isValidBracket(
        dir: SignalDirection,
        entry: Double,
        sl: Double,
        tp1: Double
    ): Boolean {
        if (!entry.isFinite() || !sl.isFinite() || !tp1.isFinite()) return false
        if (entry <= 100.0 || sl <= 100.0 || tp1 <= 100.0) return false
        if (abs(entry - sl) < 0.5 || abs(tp1 - entry) < 0.5) return false
        return when (dir) {
            SignalDirection.BUY -> sl < entry && tp1 > entry
            SignalDirection.SELL -> sl > entry && tp1 < entry
        }
    }

    /**
     * Empirical-Bayes shrunk expectancy score so a single lucky +2R trade does not outrank
     * a proven engine with 15+ consistent live trades.
     */
    fun computeRankingScore(stat: EnginePerfStat): Double {
        if (stat.totalAll <= 0 || !stat.netR.isFinite()) return Double.NEGATIVE_INFINITY
        return stat.netR / (stat.totalAll.toDouble() + PRIOR_TRADES)
    }

    fun classifyTier(stat: EnginePerfStat, winRatePct: Double): LiveEngineTier {
        return when {
            stat.totalAll <= 0 -> LiveEngineTier.MENUNGGU
            stat.totalDecisive < 3 -> LiveEngineTier.KALIBRASI
            stat.netR > 0.0 && winRatePct >= 48.0 -> LiveEngineTier.UNGGUL
            stat.netR >= 0.0 -> LiveEngineTier.SEHAT
            else -> LiveEngineTier.WASPADA
        }
    }

    fun rankEngines(
        stats: Map<String, EnginePerfStat>,
        weightSourceStats: Map<String, EnginePerfStat> = stats,
        openShadows: Map<String, ShadowPositionRecord> = emptyMap()
    ): List<LiveEngineRankRow> {
        val raw = ENGINE_METADATA.map { meta ->
            val s = stats[meta.id] ?: EnginePerfStat()
            val wStat = weightSourceStats[meta.id] ?: EnginePerfStat()
            val wr = if (s.totalDecisive > 0) (s.wins.toDouble() / s.totalDecisive.toDouble()) * 100.0 else 0.0
            val open = openShadows[meta.id]
            val safeNetR = if (s.netR.isFinite()) s.netR else 0.0
            val safeExp = if (s.totalAll > 0) safeNetR / s.totalAll.toDouble() else 0.0
            val score = computeRankingScore(s.copy(netR = safeNetR))
            LiveEngineRankRow(
                rank = 0,
                engineId = meta.id,
                displayName = meta.displayName,
                shortCode = meta.shortCode,
                familyLabel = meta.familyLabel,
                wins = s.wins,
                losses = s.losses,
                breakevens = s.breakevens,
                totalDecisive = s.totalDecisive,
                totalAll = s.totalAll,
                winRatePct = wr,
                netR = safeNetR,
                expectancyR = safeExp,
                rankingScore = score,
                weightMultiplier = wStat.weightMultiplier(),
                hasOpenShadow = open != null,
                openDirLabel = open?.dir?.label,
                openMovedToBe = open?.movedToBe == true,
                tier = classifyTier(s.copy(netR = safeNetR), wr)
            )
        }

        val sorted = raw.sortedWith(
            compareByDescending<LiveEngineRankRow> { it.totalAll > 0 }
                .thenByDescending { if (it.totalAll > 0) it.rankingScore else Double.NEGATIVE_INFINITY }
                .thenByDescending { it.netR }
                .thenByDescending { it.winRatePct }
                .thenByDescending { it.totalAll }
                .thenByDescending { it.hasOpenShadow }
                .thenBy { META_INDEX[it.engineId] ?: 99 }
        )

        return sorted.mapIndexed { index, row -> row.copy(rank = index + 1) }
    }
}
