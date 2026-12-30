package com.example.core

import androidx.compose.runtime.Immutable
import kotlin.math.roundToInt

enum class ConfluenceStatus(val label: String, val shortLabel: String) {
    CONFLUENCE_BUY("KONFLUENSI SEARAH · BUY", "SEARAH BUY"),
    CONFLUENCE_SELL("KONFLUENSI SEARAH · SELL", "SEARAH SELL"),
    CONFLICT("ARAH BERLAWANAN", "KONFLIK"),
    ALIGNED_BIAS_WAIT("BIAS SEARAH (TUNGGU KONFIRMASI)", "BIAS SEARAH"),
    SINGLE_MAIN("SINYAL ZF-CORE SAJA", "ZF SAJA"),
    SINGLE_COMPANION("SINYAL PENDAMPING SAJA", "PENDAMPING"),
    NEUTRAL_WAIT("MENUNGGU SINYAL", "NETRAL")
}

@Immutable
data class DualEngineComparison(
    val status: ConfluenceStatus = ConfluenceStatus.NEUTRAL_WAIT,
    val direction: SignalDirection? = null,
    val pairIdempotencyKey: String? = null,
    val mainLabel: String = "MENUNGGU",
    val companionLabel: String = "NETRAL",
    val stratLabel: String = "NETRAL",
    val pulseLabel: String = "NETRAL",
    val macroLabel: String = "NETRAL",
    val spectraLabel: String = "NETRAL",
    val vortexLabel: String = "NETRAL",
    val chronoLabel: String = "OFFLINE",
    val relValLabel: String = "OFFLINE",
    val entropyLabel: String = "OFFLINE",
    val emaAdxLabel: String = "OFFLINE",
    val agreementCount: Int = 0,
    val totalEngines: Int = 11,
    val weightedConfidencePct: Int = 0,
    val familyCount: Int = 0,
    val totalFamilies: Int = 7,
    val calibratedEdgeScore: Int = 0,
    val sameFamilyDampened: Boolean = false,
    val dissentCount: Int = 0,
    val paxgBasisHaircutApplied: Boolean = false,
    val summary: String = "Membandingkan 11 mesin (7 keluarga strategi): ZF-Core, APEX-Q, STRAT-X, PULSE-V, MACRO-X, SPECTRA-Z, VORTEX-M, CHRONO-F, RELVAL-G, ENTROPY-K, dan EMAX-17."
) {
    val isStrongConfluence: Boolean
        get() = status == ConfluenceStatus.CONFLUENCE_BUY || status == ConfluenceStatus.CONFLUENCE_SELL

    fun isEligibleForLiveAlert(minRequiredAgreement: Int): Boolean =
        isStrongConfluence &&
            agreementCount >= minRequiredAgreement.coerceIn(2, 11) &&
            familyCount >= 2

    val isTripleConfluence: Boolean
        get() = isStrongConfluence && agreementCount >= 3

    val isQuadConfluence: Boolean
        get() = isStrongConfluence && agreementCount >= 4

    val isPentaConfluence: Boolean
        get() = isStrongConfluence && agreementCount >= 5

    val isHexaConfluence: Boolean
        get() = isStrongConfluence && agreementCount >= 6

    val isHeptaConfluence: Boolean
        get() = isStrongConfluence && agreementCount >= 7

    val isOctaConfluence: Boolean
        get() = isStrongConfluence && agreementCount >= 8

    val isNonaConfluence: Boolean
        get() = isStrongConfluence && agreementCount >= 9

    val isDecaConfluence: Boolean
        get() = isStrongConfluence && agreementCount >= 10

    val isUndecaConfluence: Boolean
        get() = isStrongConfluence && agreementCount >= 11
}

enum class StrategyFamily(val label: String) {
    STAT_MR("Statistik/MR"),
    TREND_STRUCT("Tren/Struktur"),
    VOL_PULSE("Volatilitas/FVG"),
    MACRO_RELVAL("Makro/RelVal"),
    AUCTION_MICRO("Lelang/Mikro"),
    SESSION_FIX("Sesi/Fix"),
    ENTROPY_INFO("Entropi/Kalman")
}

object DualEngineConfluence {

    const val PAXG_BASIS_HAIRCUT_FACTOR = 0.85

    fun compare(
        mainSignal: TradingSignal?,
        mainHtfBias: String,
        companion: ApexQuantSignal?,
        thirdEngine: StratStructSignal? = null,
        fourthEngine: PulseVolSignal? = null,
        fifthEngine: MacroEngineSignal? = null,
        regime: MarketRegime = MarketRegime.TRANSITION,
        adaptiveMultipliers: Map<String, Double> = emptyMap(),
        sixthEngine: SpectraQuantSignal? = null,
        seventhEngine: VortexMicroSignal? = null,
        eighthEngine: ChronoFixSignal? = null,
        ninthEngine: RelValSpreadSignal? = null,
        tenthEngine: EntropyKalmanSignal? = null,
        eleventhEngine: EmaAdxRsiSignal? = null,
        isPaxgFailover: Boolean = false
    ): DualEngineComparison {
        val apexDir = when {
            companion == null || !companion.isActionable -> null
            companion.direction == ApexDirection.BUY -> SignalDirection.BUY
            companion.direction == ApexDirection.SELL -> SignalDirection.SELL
            else -> null
        }
        val stratDir = when {
            thirdEngine == null || !thirdEngine.isActionable -> null
            thirdEngine.direction == ApexDirection.BUY -> SignalDirection.BUY
            thirdEngine.direction == ApexDirection.SELL -> SignalDirection.SELL
            else -> null
        }
        val pulseDir = when {
            fourthEngine == null || !fourthEngine.isActionable -> null
            fourthEngine.direction == ApexDirection.BUY -> SignalDirection.BUY
            fourthEngine.direction == ApexDirection.SELL -> SignalDirection.SELL
            else -> null
        }
        val macroValid = fifthEngine?.takeIf {
            !it.summary.startsWith("MACRO-X menunggu data", ignoreCase = true) &&
                !it.isMacroStale
        }
        val macroOnline = macroValid != null
        val macroDir = when {
            macroValid == null || !macroValid.isActionable -> null
            macroValid.direction == ApexDirection.BUY -> SignalDirection.BUY
            macroValid.direction == ApexDirection.SELL -> SignalDirection.SELL
            else -> null
        }
        val spectraDir = when {
            sixthEngine == null || !sixthEngine.isActionable -> null
            sixthEngine.direction == ApexDirection.BUY -> SignalDirection.BUY
            sixthEngine.direction == ApexDirection.SELL -> SignalDirection.SELL
            else -> null
        }
        val vortexDir = when {
            seventhEngine == null || !seventhEngine.isActionable -> null
            seventhEngine.direction == ApexDirection.BUY -> SignalDirection.BUY
            seventhEngine.direction == ApexDirection.SELL -> SignalDirection.SELL
            else -> null
        }
        // Honest offline exclusion: CHRONO-F outside prime LDN/NY hours, RELVAL-G with <2 real feeds,
        // and ENTROPY-K in STANDBY (insufficient closed M15 bars or near-zero ATR).
        val chronoValid = eighthEngine?.takeIf { it.isPrimeWindow }
        val chronoOnline = chronoValid != null
        val chronoDir = when {
            chronoValid == null || !chronoValid.isActionable -> null
            chronoValid.direction == ApexDirection.BUY -> SignalDirection.BUY
            chronoValid.direction == ApexDirection.SELL -> SignalDirection.SELL
            else -> null
        }
        val relValValid = ninthEngine?.takeIf {
            it.onlineInputs >= 2 && !it.isMacroStale
        }
        val relValOnline = relValValid != null
        val relValDir = when {
            relValValid == null || !relValValid.isActionable -> null
            relValValid.direction == ApexDirection.BUY -> SignalDirection.BUY
            relValValid.direction == ApexDirection.SELL -> SignalDirection.SELL
            else -> null
        }
        val entropyValid = tenthEngine?.takeIf { it.regimeMode != "STANDBY" }
        val entropyOnline = entropyValid != null
        val entropyDir = when {
            entropyValid == null || !entropyValid.isActionable -> null
            entropyValid.direction == ApexDirection.BUY -> SignalDirection.BUY
            entropyValid.direction == ApexDirection.SELL -> SignalDirection.SELL
            else -> null
        }
        val emaxValid = eleventhEngine?.takeIf { it.stateLabel != "STANDBY" }
        val emaxOnline = emaxValid != null
        val emaxDir = when {
            emaxValid == null || !emaxValid.isActionable -> null
            emaxValid.direction == ApexDirection.BUY -> SignalDirection.BUY
            emaxValid.direction == ApexDirection.SELL -> SignalDirection.SELL
            else -> null
        }

        // 11-engine Mixture-of-Experts weights per regime (each row sums strictly to 1.00)
        // Rebalanced from empirical CSV forensic audit: down-weight weak V1 M15 engines
        // (PULSE, SPECTRA, VORTEX, CHRONO) and emphasize resilient anchors.
        // Order: ZF, APEX, STRAT, PULSE, MACRO, SPECTRA, VORTEX, CHRONO, RELVAL, ENTROPY, EMAX
        val baseWeights = when (regime) {
            MarketRegime.TRENDING -> doubleArrayOf(0.12, 0.13, 0.14, 0.04, 0.10, 0.04, 0.04, 0.04, 0.09, 0.12, 0.14)
            MarketRegime.RANGING -> doubleArrayOf(0.18, 0.08, 0.10, 0.04, 0.14, 0.06, 0.05, 0.04, 0.12, 0.13, 0.06)
            MarketRegime.EARLY_EXPANSION -> doubleArrayOf(0.11, 0.14, 0.13, 0.06, 0.09, 0.04, 0.04, 0.05, 0.08, 0.12, 0.14)
            MarketRegime.CHOPPY -> doubleArrayOf(0.18, 0.07, 0.10, 0.03, 0.16, 0.05, 0.04, 0.03, 0.15, 0.14, 0.05)
            MarketRegime.TRANSITION -> doubleArrayOf(0.12, 0.11, 0.12, 0.04, 0.11, 0.04, 0.04, 0.04, 0.11, 0.13, 0.14)
        }
        fun safeMult(key: String): Double {
            val v = adaptiveMultipliers[key]
            return if (v != null && v.isFinite()) v.coerceIn(0.55, 1.45) else 1.0
        }
        val wZf = baseWeights[0] * safeMult("ZF")
        val wApex = baseWeights[1] * safeMult("APEX")
        val wStrat = baseWeights[2] * safeMult("STRAT")
        val wPulse = baseWeights[3] * safeMult("PULSE")
        val wMacro = baseWeights[4] * safeMult("MACRO")
        val wSpectra = baseWeights[5] * safeMult("SPECTRA")
        val wVortex = baseWeights[6] * safeMult("VORTEX")
        val wChrono = baseWeights[7] * safeMult("CHRONO")
        val wRelVal = baseWeights[8] * safeMult("RELVAL")
        val wEntropy = baseWeights[9] * safeMult("ENTROPY")
        val wEmax = baseWeights[10] * safeMult("EMAX")

        val mainText = mainSignal?.let { "${it.direction.label} (${it.playbook.code})" } ?: "HTF $mainHtfBias"
        val apexText = companion?.let {
            if (it.direction == ApexDirection.NEUTRAL) "NETRAL (skor ${it.convictionPct})"
            else "${it.direction.label} (skor ${it.convictionPct})"
        } ?: "OFFLINE"
        val stratText = thirdEngine?.let {
            if (it.direction == ApexDirection.NEUTRAL) "NETRAL (skor ${it.convictionPct})"
            else "${it.direction.label} (skor ${it.convictionPct})"
        } ?: "OFFLINE"
        val pulseText = fourthEngine?.let {
            if (it.direction == ApexDirection.NEUTRAL) "NETRAL (skor ${it.convictionPct})"
            else "${it.direction.label} (skor ${it.convictionPct})"
        } ?: "OFFLINE"
        val macroText = macroValid?.let {
            if (it.direction == ApexDirection.NEUTRAL) "NETRAL (skor ${it.convictionPct})"
            else "${it.direction.label} (skor ${it.convictionPct})"
        } ?: "OFFLINE"
        val spectraText = sixthEngine?.let {
            if (it.direction == ApexDirection.NEUTRAL) "NETRAL (skor ${it.convictionPct})"
            else "${it.direction.label} (skor ${it.convictionPct})"
        } ?: "OFFLINE"
        val vortexText = seventhEngine?.let {
            if (it.direction == ApexDirection.NEUTRAL) "NETRAL (skor ${it.convictionPct})"
            else "${it.direction.label} (skor ${it.convictionPct})"
        } ?: "OFFLINE"
        val chronoText = when {
            eighthEngine == null -> "OFFLINE"
            !eighthEngine.isPrimeWindow -> "SIAGA (${eighthEngine.windowLabel})"
            eighthEngine.direction == ApexDirection.NEUTRAL -> "NETRAL (skor ${eighthEngine.convictionPct})"
            else -> "${eighthEngine.direction.label} (skor ${eighthEngine.convictionPct})"
        }
        val relValText = when {
            relValValid == null -> "OFFLINE"
            relValValid.direction == ApexDirection.NEUTRAL -> "NETRAL (skor ${relValValid.convictionPct})"
            else -> "${relValValid.direction.label} (skor ${relValValid.convictionPct})"
        }
        val entropyText = when {
            tenthEngine == null || tenthEngine.regimeMode == "STANDBY" -> "OFFLINE"
            tenthEngine.direction == ApexDirection.NEUTRAL -> "NETRAL (${tenthEngine.regimeMode})"
            else -> "${tenthEngine.direction.label} (skor ${tenthEngine.convictionPct})"
        }
        val emaxText = when {
            eleventhEngine == null || eleventhEngine.stateLabel == "STANDBY" -> "OFFLINE"
            eleventhEngine.direction == ApexDirection.NEUTRAL -> "NETRAL (${eleventhEngine.stateLabel})"
            else -> "${eleventhEngine.direction.label} (skor ${eleventhEngine.convictionPct})"
        }

        data class EngineVote(
            val name: String,
            val family: StrategyFamily,
            val dir: SignalDirection,
            val key: String,
            val detail: String,
            val weight: Double,
            val convictionPct: Int
        )
        val zfConv = if (mainSignal != null) {
            ((mainSignal.netRr / 2.2) * 85.0).roundToInt().coerceIn(60, 95)
        } else 0
        val activeVotes = buildList {
            if (mainSignal != null) add(EngineVote("ZF-Core", StrategyFamily.STAT_MR, mainSignal.direction, mainSignal.idempotencyKey, "PB ${mainSignal.playbook.code}", wZf, zfConv))
            if (companion != null && apexDir != null) add(EngineVote("APEX-Q", StrategyFamily.TREND_STRUCT, apexDir, companion.idempotencyKey, "skor ${companion.convictionPct}", wApex, companion.convictionPct))
            if (thirdEngine != null && stratDir != null) add(EngineVote("STRAT-X", StrategyFamily.TREND_STRUCT, stratDir, thirdEngine.idempotencyKey, "skor ${thirdEngine.convictionPct}", wStrat, thirdEngine.convictionPct))
            if (fourthEngine != null && pulseDir != null) add(EngineVote("PULSE-V", StrategyFamily.VOL_PULSE, pulseDir, fourthEngine.idempotencyKey, "skor ${fourthEngine.convictionPct}", wPulse, fourthEngine.convictionPct))
            if (macroValid != null && macroDir != null) add(EngineVote("MACRO-X", StrategyFamily.MACRO_RELVAL, macroDir, macroValid.idempotencyKey, "skor ${macroValid.convictionPct}", wMacro, macroValid.convictionPct))
            if (sixthEngine != null && spectraDir != null) add(EngineVote("SPECTRA-Z", StrategyFamily.AUCTION_MICRO, spectraDir, sixthEngine.idempotencyKey, "skor ${sixthEngine.convictionPct}", wSpectra, sixthEngine.convictionPct))
            if (seventhEngine != null && vortexDir != null) add(EngineVote("VORTEX-M", StrategyFamily.AUCTION_MICRO, vortexDir, seventhEngine.idempotencyKey, "skor ${seventhEngine.convictionPct}", wVortex, seventhEngine.convictionPct))
            if (chronoValid != null && chronoDir != null) add(EngineVote("CHRONO-F", StrategyFamily.SESSION_FIX, chronoDir, chronoValid.idempotencyKey, "skor ${chronoValid.convictionPct}", wChrono, chronoValid.convictionPct))
            if (relValValid != null && relValDir != null) add(EngineVote("RELVAL-G", StrategyFamily.MACRO_RELVAL, relValDir, relValValid.idempotencyKey, "skor ${relValValid.convictionPct}", wRelVal, relValValid.convictionPct))
            if (entropyValid != null && entropyDir != null) add(EngineVote("ENTROPY-K", StrategyFamily.ENTROPY_INFO, entropyDir, entropyValid.idempotencyKey, "skor ${entropyValid.convictionPct}", wEntropy, entropyValid.convictionPct))
            if (emaxValid != null && emaxDir != null) add(EngineVote("EMAX-17", StrategyFamily.TREND_STRUCT, emaxDir, emaxValid.idempotencyKey, "skor ${emaxValid.convictionPct}", wEmax, emaxValid.convictionPct))
        }

        val totalPresent = listOf(
            true,
            companion != null,
            thirdEngine != null,
            fourthEngine != null,
            macroOnline,
            sixthEngine != null,
            seventhEngine != null,
            chronoOnline,
            relValOnline,
            entropyOnline,
            emaxOnline
        ).count { it }

        val availFamilies = buildSet {
            add(StrategyFamily.STAT_MR)
            if (companion != null || thirdEngine != null || emaxOnline) add(StrategyFamily.TREND_STRUCT)
            if (fourthEngine != null) add(StrategyFamily.VOL_PULSE)
            if (macroOnline || relValOnline) add(StrategyFamily.MACRO_RELVAL)
            if (sixthEngine != null || seventhEngine != null) add(StrategyFamily.AUCTION_MICRO)
            if (chronoOnline) add(StrategyFamily.SESSION_FIX)
            if (entropyOnline) add(StrategyFamily.ENTROPY_INFO)
        }
        val totalFamilies = availFamilies.size.coerceAtLeast(1)

        // Family-capped diminishing-returns weighting: prevents correlated pairs (APEX+STRAT,
        // MACRO+RELVAL, SPECTRA+VORTEX) from double-counting at 100% each while keeping unanimous
        // 11/11, 10/10 & 9/9 consensus strictly normalized at 100%.
        fun familyCapSum(weights: List<Double>): Double {
            if (weights.isEmpty()) return 0.0
            val sorted = weights.sortedDescending()
            var sum = 0.0
            for (idx in sorted.indices) {
                val factor = when (idx) {
                    0 -> 1.0
                    1 -> 0.60
                    else -> 0.40
                }
                sum += sorted[idx] * factor
            }
            return sum
        }

        fun familyCapConvPower(votes: List<EngineVote>): Double {
            if (votes.isEmpty()) return 0.0
            return votes.groupBy { it.family }.values.sumOf { famVotes ->
                val scaled = famVotes.map { it.weight * (it.convictionPct.coerceIn(40, 100) / 100.0) }
                familyCapSum(scaled)
            }
        }

        val availWeightSum = buildList {
            add(StrategyFamily.STAT_MR to wZf)
            if (companion != null) add(StrategyFamily.TREND_STRUCT to wApex)
            if (thirdEngine != null) add(StrategyFamily.TREND_STRUCT to wStrat)
            if (fourthEngine != null) add(StrategyFamily.VOL_PULSE to wPulse)
            if (macroOnline) add(StrategyFamily.MACRO_RELVAL to wMacro)
            if (sixthEngine != null) add(StrategyFamily.AUCTION_MICRO to wSpectra)
            if (seventhEngine != null) add(StrategyFamily.AUCTION_MICRO to wVortex)
            if (chronoOnline) add(StrategyFamily.SESSION_FIX to wChrono)
            if (relValOnline) add(StrategyFamily.MACRO_RELVAL to wRelVal)
            if (entropyOnline) add(StrategyFamily.ENTROPY_INFO to wEntropy)
            if (emaxOnline) add(StrategyFamily.TREND_STRUCT to wEmax)
        }.groupBy({ it.first }, { it.second }).values.sumOf { familyCapSum(it) }.coerceAtLeast(0.01)

        val buyList = activeVotes.filter { it.dir == SignalDirection.BUY }
        val sellList = activeVotes.filter { it.dir == SignalDirection.SELL }
        val buyVotes = buyList.size
        val sellVotes = sellList.size
        val buyPower = familyCapConvPower(buyList)
        val sellPower = familyCapConvPower(sellList)
        val totalPower = (buyPower + sellPower).coerceAtLeast(1e-6)

        val hasAnyConflict = buyVotes > 0 && sellVotes > 0
        val majorList = if (buyPower >= sellPower) buyList else sellList
        val minorList = if (buyPower >= sellPower) sellList else buyList
        val majorFamilies = majorList.map { it.family }.toSet().size
        val dominanceRatio = if (hasAnyConflict) maxOf(buyPower, sellPower) / totalPower else 1.0

        // Resilient supermajority override: stops a single weak/outlier or contrarian V1 engine
        // from vetoing an aligned consensus (e.g. 9v1, or 3+ across >=2 families vs lone ENTROPY-K/PULSE-V/SPECTRA-Z/VORTEX-M),
        // while keeping close fights and MACRO vetoes (1v1, 2v1, 3v1 vs MACRO, 4v2) strictly vetoed as CONFLICT.
        val contrarianMinorityNames = setOf("ENTROPY-K", "PULSE-V", "SPECTRA-Z", "VORTEX-M")
        val isLoneContrarianV1 = minorList.size == 1 && minorList.first().name in contrarianMinorityNames
        val allowSupermajority = hasAnyConflict && (
            (((majorList.size >= 4 && minorList.size <= 1) || (majorList.size >= 7 && minorList.size <= 2)) &&
                majorFamilies >= 3 &&
                dominanceRatio >= 0.78) ||
                (isLoneContrarianV1 && majorList.size >= 3 && majorFamilies >= 2 && dominanceRatio >= 0.72)
            )
        val hasHardConflict = hasAnyConflict && !allowSupermajority
        val effectiveVotes = if (allowSupermajority) majorList else activeVotes
        val dissentCount = if (allowSupermajority) minorList.size else 0
        val dissentPenalty = when (dissentCount) {
            0 -> 1.0
            1 -> 0.88
            else -> 0.80
        }

        val activeFamilies = effectiveVotes.map { it.family }.toSet()
        val familyCount = activeFamilies.size

        // Anti-correlation dampening when multiple engines vote in the exact same strategy family ONLY.
        val sameFamilyOnly = effectiveVotes.size >= 2 && familyCount == 1
        val paxgHaircut = if (isPaxgFailover) PAXG_BASIS_HAIRCUT_FACTOR else 1.0
        val dampingFactor = (if (sameFamilyOnly) 0.75 else 1.0) * dissentPenalty * paxgHaircut

        val activeWeightSum = effectiveVotes.groupBy({ it.family }, { it.weight }).values.sumOf { familyCapSum(it) }
        val rawWeightedPct = ((activeWeightSum / availWeightSum) * 100.0)
        val weightedPct = (rawWeightedPct * dampingFactor).roundToInt().coerceIn(0, 100)
        val familyDiversityPct = (familyCount.toDouble() / totalFamilies.toDouble()) * 100.0
        val calibratedEdgeScore = if (hasHardConflict || effectiveVotes.isEmpty()) {
            0
        } else {
            ((rawWeightedPct * 0.60 + familyDiversityPct * 0.40) * dampingFactor).roundToInt().coerceIn(0, 100)
        }

        val paxgSuffix = if (isPaxgFailover) " · ⚠ PAXG failover (haircut 0.85×)" else ""
        val dissentSuffix = if (dissentCount > 0) {
            val domPct = (dominanceRatio * 100.0).roundToInt()
            " · ⚠ minoritas lawan ${minorList.joinToString(", ") { it.name }} (dominansi $domPct%)"
        } else ""
        val famSuffix = if (sameFamilyOnly) {
            " · 1/$totalFamilies keluarga (redaman 0.75×)$paxgSuffix"
        } else {
            " · $familyCount/$totalFamilies keluarga · Skor Edge $calibratedEdgeScore$dissentSuffix$paxgSuffix"
        }

        fun buildAligned(prefix: String, headline: String, dir: SignalDirection): DualEngineComparison {
            val status = if (dir == SignalDirection.BUY) ConfluenceStatus.CONFLUENCE_BUY else ConfluenceStatus.CONFLUENCE_SELL
            return DualEngineComparison(
                status = status,
                direction = dir,
                pairIdempotencyKey = "$prefix|${effectiveVotes.joinToString("|") { it.key }}",
                mainLabel = mainText,
                companionLabel = apexText,
                stratLabel = stratText,
                pulseLabel = pulseText,
                macroLabel = macroText,
                spectraLabel = spectraText,
                vortexLabel = vortexText,
                chronoLabel = chronoText,
                relValLabel = relValText,
                entropyLabel = entropyText,
                emaAdxLabel = emaxText,
                agreementCount = effectiveVotes.size,
                totalEngines = totalPresent,
                weightedConfidencePct = weightedPct,
                familyCount = familyCount,
                totalFamilies = totalFamilies,
                calibratedEdgeScore = calibratedEdgeScore,
                sameFamilyDampened = sameFamilyOnly,
                dissentCount = dissentCount,
                paxgBasisHaircutApplied = isPaxgFailover,
                summary = headline
            )
        }

        val alignedCount = effectiveVotes.size
        val alignedDir = effectiveVotes.firstOrNull()?.dir

        return when {
            hasHardConflict -> DualEngineComparison(
                status = ConfluenceStatus.CONFLICT,
                direction = null,
                pairIdempotencyKey = null,
                mainLabel = mainText,
                companionLabel = apexText,
                stratLabel = stratText,
                pulseLabel = pulseText,
                macroLabel = macroText,
                spectraLabel = spectraText,
                vortexLabel = vortexText,
                chronoLabel = chronoText,
                relValLabel = relValText,
                entropyLabel = entropyText,
                emaAdxLabel = emaxText,
                agreementCount = 0,
                totalEngines = totalPresent,
                weightedConfidencePct = 0,
                familyCount = 0,
                totalFamilies = totalFamilies,
                calibratedEdgeScore = 0,
                sameFamilyDampened = false,
                dissentCount = minorList.size,
                summary = "Peringatan Konflik (Veto): $buyVotes mesin BUY vs $sellVotes mesin SELL (dominansi ${(dominanceRatio * 100.0).roundToInt()}%). Tahan entry sampai arah sepakat."
            )

            // 11/11 UNDECA CONFLUENCE
            alignedCount >= 11 && alignedDir != null -> {
                buildAligned(
                    prefix = "UNDECA",
                    headline = "KONFLUENSI TINGGI 11/11 ($weightedPct%$famSuffix): seluruh 11 mesin (7/7 keluarga) searah ${alignedDir.label}. Tetap patuhi batas risiko & SL.",
                    dir = alignedDir
                )
            }

            // 10/N DECA CONFLUENCE
            alignedCount == 10 && alignedDir != null -> {
                buildAligned(
                    prefix = "DECA",
                    headline = "KONFLUENSI TINGGI 10/$totalPresent ($weightedPct%$famSuffix): ${if (totalPresent == 10) "seluruh 10 mesin ($totalFamilies/7 keluarga)" else effectiveVotes.joinToString(", ") { it.name }} searah ${alignedDir.label}. Tetap patuhi batas risiko & SL.",
                    dir = alignedDir
                )
            }

            // 9/N NONA CONFLUENCE
            alignedCount == 9 && alignedDir != null -> {
                buildAligned(
                    prefix = "NONA",
                    headline = "KONFLUENSI TINGGI 9/$totalPresent ($weightedPct%$famSuffix): ${effectiveVotes.joinToString(", ") { it.name }} searah ${alignedDir.label}.",
                    dir = alignedDir
                )
            }

            // 8/N OCTA CONFLUENCE
            alignedCount == 8 && alignedDir != null -> {
                buildAligned(
                    prefix = "OCTA",
                    headline = "KONFLUENSI TINGGI 8/$totalPresent ($weightedPct%$famSuffix): ${effectiveVotes.joinToString(", ") { it.name }} searah ${alignedDir.label}.",
                    dir = alignedDir
                )
            }

            // 7/N HEPTA CONFLUENCE
            alignedCount == 7 && alignedDir != null -> {
                buildAligned(
                    prefix = "HEPTA",
                    headline = "KONFLUENSI KUAT 7/$totalPresent ($weightedPct%$famSuffix): ${effectiveVotes.joinToString(", ") { it.name }} searah ${alignedDir.label}.",
                    dir = alignedDir
                )
            }

            // 6/N HEXA CONFLUENCE
            alignedCount == 6 && alignedDir != null -> {
                buildAligned(
                    prefix = "HEXA",
                    headline = "KONFLUENSI KUAT 6/$totalPresent ($weightedPct%$famSuffix): ${effectiveVotes.joinToString(", ") { it.name }} searah ${alignedDir.label}.",
                    dir = alignedDir
                )
            }

            // 5/N PENTA CONFLUENCE
            alignedCount == 5 && alignedDir != null -> {
                buildAligned(
                    prefix = "PENTA",
                    headline = "KONFLUENSI KUAT 5/$totalPresent ($weightedPct%$famSuffix): ${effectiveVotes.joinToString(", ") { it.name }} searah ${alignedDir.label}.",
                    dir = alignedDir
                )
            }

            // 4/N QUAD CONFLUENCE
            alignedCount == 4 && alignedDir != null -> {
                buildAligned(
                    prefix = "QUAD",
                    headline = "KONFLUENSI 4/$totalPresent ($weightedPct%$famSuffix): ${effectiveVotes.joinToString(", ") { it.name }} sepakat ${alignedDir.label}.",
                    dir = alignedDir
                )
            }

            // 3/N TRIPLE CONFLUENCE
            alignedCount == 3 && alignedDir != null -> {
                val names = effectiveVotes.joinToString(", ") { "${it.name} (${it.detail})" }
                buildAligned(
                    prefix = "TRI",
                    headline = "KUAT 3/$totalPresent ($weightedPct%$famSuffix): $names sepakat ${alignedDir.label}.",
                    dir = alignedDir
                )
            }

            // 2/N ALIGNED CONFLUENCE (dampened 0.75x when both come from the exact same family)
            alignedCount == 2 && alignedDir != null -> {
                val names = effectiveVotes.joinToString(" & ") { "${it.name} (${it.detail})" }
                val label = if (sameFamilyOnly) "SEARAH 1-KELUARGA" else "SEARAH"
                buildAligned(
                    prefix = "DUO",
                    headline = "$label 2/$totalPresent ($weightedPct%$famSuffix): $names sepakat ${alignedDir.label}.",
                    dir = alignedDir
                )
            }

            alignedCount == 1 && mainSignal != null -> DualEngineComparison(
                status = ConfluenceStatus.SINGLE_MAIN,
                direction = mainSignal.direction,
                pairIdempotencyKey = null,
                mainLabel = mainText,
                companionLabel = apexText,
                stratLabel = stratText,
                pulseLabel = pulseText,
                macroLabel = macroText,
                spectraLabel = spectraText,
                vortexLabel = vortexText,
                chronoLabel = chronoText,
                relValLabel = relValText,
                entropyLabel = entropyText,
                emaAdxLabel = emaxText,
                agreementCount = 1,
                totalEngines = totalPresent,
                weightedConfidencePct = weightedPct,
                familyCount = 1,
                totalFamilies = totalFamilies,
                calibratedEdgeScore = calibratedEdgeScore,
                paxgBasisHaircutApplied = isPaxgFailover,
                summary = "Baru ZF-Core (${mainSignal.playbook.code}) aktif ${mainSignal.direction.label}. Pendamping belum mengonfirmasi.$paxgSuffix"
            )

            alignedCount == 1 && (
                (alignedDir == SignalDirection.BUY && mainHtfBias == "BULLISH") ||
                    (alignedDir == SignalDirection.SELL && mainHtfBias == "BEARISH")
                ) -> {
                val lead = effectiveVotes.first()
                DualEngineComparison(
                    status = ConfluenceStatus.ALIGNED_BIAS_WAIT,
                    direction = lead.dir,
                    pairIdempotencyKey = null,
                    mainLabel = mainText,
                    companionLabel = apexText,
                    stratLabel = stratText,
                    pulseLabel = pulseText,
                    macroLabel = macroText,
                    spectraLabel = spectraText,
                    vortexLabel = vortexText,
                    chronoLabel = chronoText,
                    relValLabel = relValText,
                    entropyLabel = entropyText,
                    emaAdxLabel = emaxText,
                    agreementCount = 1,
                    totalEngines = totalPresent,
                    weightedConfidencePct = weightedPct,
                    familyCount = 1,
                    totalFamilies = totalFamilies,
                    calibratedEdgeScore = calibratedEdgeScore,
                    paxgBasisHaircutApplied = isPaxgFailover,
                    summary = "${lead.name} (${lead.detail}) searah HTF $mainHtfBias. Menunggu konfirmasi keluarga strategi lain.$paxgSuffix"
                )
            }

            alignedCount == 1 -> {
                val lead = effectiveVotes.first()
                DualEngineComparison(
                    status = ConfluenceStatus.SINGLE_COMPANION,
                    direction = lead.dir,
                    pairIdempotencyKey = null,
                    mainLabel = mainText,
                    companionLabel = apexText,
                    stratLabel = stratText,
                    pulseLabel = pulseText,
                    macroLabel = macroText,
                    spectraLabel = spectraText,
                    vortexLabel = vortexText,
                    chronoLabel = chronoText,
                    relValLabel = relValText,
                    entropyLabel = entropyText,
                    emaAdxLabel = emaxText,
                    agreementCount = 1,
                    totalEngines = totalPresent,
                    weightedConfidencePct = weightedPct,
                    familyCount = 1,
                    totalFamilies = totalFamilies,
                    calibratedEdgeScore = calibratedEdgeScore,
                    paxgBasisHaircutApplied = isPaxgFailover,
                    summary = "${lead.name} (${lead.detail}) mendeteksi ${lead.dir.label} mandiri, menunggu validasi keluarga strategi lain.$paxgSuffix"
                )
            }

            else -> DualEngineComparison(
                status = ConfluenceStatus.NEUTRAL_WAIT,
                direction = null,
                pairIdempotencyKey = null,
                mainLabel = mainText,
                companionLabel = apexText,
                stratLabel = stratText,
                pulseLabel = pulseText,
                macroLabel = macroText,
                spectraLabel = spectraText,
                vortexLabel = vortexText,
                chronoLabel = chronoText,
                relValLabel = relValText,
                entropyLabel = entropyText,
                emaAdxLabel = emaxText,
                agreementCount = 0,
                totalEngines = totalPresent,
                weightedConfidencePct = 0,
                familyCount = 0,
                totalFamilies = totalFamilies,
                calibratedEdgeScore = 0,
                summary = "Ke-$totalPresent mesin aktif ($totalFamilies keluarga) belum menunjukkan konfirmasi entry searah."
            )
        }
    }
}