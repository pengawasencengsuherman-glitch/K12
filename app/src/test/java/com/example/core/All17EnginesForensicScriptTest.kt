package com.example.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Forensic audit suite across ALL 17 engines:
 * - 7 V1 Legacy (M15 + causal H1)
 * - 7 V2 Ortogonal (H1)
 * - 3 V3 Riset (H1)
 *
 * Checks:
 * 1. Zero-lookahead (future M15/H1 shock + prefix truncation)
 * 2. Anti-contagion state (cross-run determinism after poison + in-series NaN/Inf/extreme isolation)
 * 3. R-ratio accounting & geometry validation (SL/TP directionality, costR >= 0, raw vs BE separation, row reconciliation)
 */
class All17EnginesForensicScriptTest {

    private companion object {
        const val M15_MS = 15L * 60_000L
        const val H1_MS = 3_600_000L
    }

    private fun utcMs(year: Int, monthZeroBased: Int, day: Int, hour: Int, min: Int): Long {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        cal.set(year, monthZeroBased, day, hour, min, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    private fun buildMultiRegimeSeries(
        m15Count: Int = 1600,
        seed: Long = 20261226L
    ): Pair<List<Candle>, List<Candle>> {
        val rng = Random(seed)
        val baseTs = utcMs(2026, Calendar.JUNE, 1, 0, 0)
        val m15 = ArrayList<Candle>(m15Count)
        var price = 3250.0
        var ts = baseTs
        for (i in 0 until m15Count) {
            // Weekend gap every 400 M15 bars (~4.16 trading days)
            if (i > 0 && i % 400 == 0) {
                ts += 48L * H1_MS
                price += if ((i / 400) % 2 == 1) -14.0 else 11.0
            }
            val phase = (i / 140) % 4
            val drift = when (phase) {
                0 -> 0.72  // Trend Up
                1 -> 0.0   // Ranging / Mean-Revert
                2 -> -0.65 // Trend Down
                else -> 0.35 * sin(i * 0.24) // High-Vol Chop
            }
            val vol = when (phase) {
                3 -> 3.8
                1 -> 1.5
                else -> 2.5
            }
            val noise = (rng.nextDouble() - 0.5) * 2.0 * vol
            val open = price
            val close = (open + drift + noise).coerceAtLeast(1800.0)
            val high = max(open, close) + rng.nextDouble() * vol * 0.9 + 0.35
            val low = min(open, close) - rng.nextDouble() * vol * 0.9 - 0.35
            val volume = 120.0 + abs(noise) * 80.0 + (i % 6) * 25.0
            m15.add(Candle(ts, open, high, low, close, volume))
            price = close
            ts += M15_MS
        }

        val h1 = m15.groupBy { it.timestampMs / H1_MS }
            .toSortedMap()
            .values
            .filter { it.isNotEmpty() }
            .map { chunk ->
                Candle(
                    timestampMs = (chunk.first().timestampMs / H1_MS) * H1_MS,
                    open = chunk.first().open,
                    high = chunk.maxOf { it.high },
                    low = chunk.minOf { it.low },
                    close = chunk.last().close,
                    volume = chunk.sumOf { it.volume }
                )
            }
        return m15 to h1
    }

    private data class FullRunBundle(
        val v1: BacktestReport,
        val v2: BacktestReport,
        val v3: BacktestReport,
        val recap: AllEnginesRecapResult
    ) {
        val allRows: Map<String, BacktestRow> =
            (v1.rows + v2.rows + v3.rows).associateBy { it.engineName }
        val allTradesByEngine: Map<String, List<BacktestTradeRecord>> =
            (v1.trades + v2.trades + v3.trades).groupBy { it.engineName }
    }

    private fun runAll17(
        m15: List<Candle>,
        h1: List<Candle>,
        spreadUsd: Double = 0.22,
        slippageUsd: Double = 0.20,
        commissionPerOzUsd: Double = 0.07,
        useAtrTrailForAll: Boolean = true,
        dailySwapUsdPerOz: Double = 0.08,
        closeBeforeGap: Boolean = true
    ): FullRunBundle {
        val gapMsH1 = 6L * H1_MS
        val v1 = BacktestEngine.runLegacyWithSplits(
            candlesM15 = m15,
            candlesH1 = h1,
            spreadUsd = spreadUsd,
            slippageUsd = slippageUsd,
            commissionPerOzUsd = commissionPerOzUsd,
            closeBeforeGap = closeBeforeGap,
            dailySwapUsdPerOz = dailySwapUsdPerOz
        ).first
        val v2 = OrthogonalQuantBacktest.runWithSplits(
            candles = h1,
            spreadUsd = spreadUsd,
            slippageUsd = slippageUsd,
            commissionPerOzUsd = commissionPerOzUsd,
            maxBarsToHold = 120,
            gapThresholdMs = gapMsH1,
            useAtrTrailingStop = useAtrTrailForAll,
            profileLabel = "V2 Ortogonal",
            dailySwapUsdPerOz = dailySwapUsdPerOz,
            closeBeforeGap = closeBeforeGap
        ).first
        val v3 = AllEnginesRecap.runAcademic(
            candles = h1,
            spreadUsd = spreadUsd,
            slippageUsd = slippageUsd,
            commissionPerOzUsd = commissionPerOzUsd,
            maxBarsToHold = 120,
            gapThresholdMs = gapMsH1,
            useAtrTrail = useAtrTrailForAll,
            basisOffsetUsd = 0.0,
            profileLabel = "Riset V3",
            dailySwapUsdPerOz = dailySwapUsdPerOz,
            equalUnitRisk = true,
            closeBeforeGap = closeBeforeGap
        )
        val recap = AllEnginesRecap.buildAllEnginesRecap(
            candlesM15 = m15,
            candlesH1 = h1,
            spreadUsd = spreadUsd,
            slippageUsd = slippageUsd,
            commissionPerOzUsd = commissionPerOzUsd,
            useAtrTrailForAll = useAtrTrailForAll,
            dailySwapUsdPerOz = dailySwapUsdPerOz,
            closeBeforeGap = closeBeforeGap
        )
        return FullRunBundle(v1, v2, v3, recap)
    }

    private fun expected17Engines(): List<Pair<String, String>> {
        val v1Names = listOf(
            "APEX-Q V1",
            "STRAT-X V1",
            "PULSE-V V1",
            "SPECTRA-Z V1",
            "VORTEX-M V1",
            "CHRONO-F V1",
            "ENTROPY-K V1"
        )
        return AcademicQuantEngines.ALL_NAMES.map { it to "Riset V3" } +
            OrthogonalQuantEngines.ALL_NAMES.map { it to "V2 Ortogonal" } +
            v1Names.map { it to "V1 Legacy" }
    }

    private fun assertTradeEntryMatch(
        engineName: String,
        label: String,
        base: List<BacktestTradeRecord>,
        cand: List<BacktestTradeRecord>
    ): Int {
        var diffs = 0
        if (base.size != cand.size) {
            diffs += abs(base.size - cand.size)
        }
        val n = min(base.size, cand.size)
        for (i in 0 until n) {
            val b = base[i]
            val c = cand[i]
            if (b.direction != c.direction ||
                b.openTsMs != c.openTsMs ||
                abs(b.entryPrice - c.entryPrice) > 1e-6 ||
                abs(b.stopLoss - c.stopLoss) > 1e-6 ||
                abs(b.tp1Price - c.tp1Price) > 1e-6
            ) {
                diffs++
            }
        }
        assertEquals("[$label] $engineName trade count mismatch", base.size, cand.size)
        for (i in 0 until n) {
            val b = base[i]
            val c = cand[i]
            assertEquals("[$label] $engineName#$i direction", b.direction, c.direction)
            assertEquals("[$label] $engineName#$i openTsMs", b.openTsMs, c.openTsMs)
            assertEquals("[$label] $engineName#$i entryPrice", b.entryPrice, c.entryPrice, 1e-6)
            assertEquals("[$label] $engineName#$i stopLoss", b.stopLoss, c.stopLoss, 1e-6)
            assertEquals("[$label] $engineName#$i tp1Price", b.tp1Price, c.tp1Price, 1e-6)
        }
        return diffs
    }

    @Test
    fun forensic_zeroLookahead_all17Engines() {
        // Use 1400 M15 bars (350 H1 bars) so BacktestEngine.startIdx=max(45, size-1400) stays pinned at 45
        // across both full and prefix-truncated runs, while still exceeding V2 MIN_WARMUP_BARS=220.
        val (m15, h1) = buildMultiRegimeSeries(m15Count = 1400)
        assertTrue("Expected >= 340 H1 bars, got ${h1.size}", h1.size >= 340)

        val cutoffH1Idx = 290
        val cutoffH1CloseMs = h1[cutoffH1Idx].timestampMs + H1_MS
        val firstShockedH1Ts = h1[cutoffH1Idx + 1].timestampMs

        val base = runAll17(m15, h1)
        assertEquals("Must cover exactly 17 engines", 17, base.recap.entries.size)

        // Shock strictly future H1 bars (close > cutoffH1CloseMs) & strictly future M15 bars (close > cutoffH1CloseMs)
        val shockedH1 = h1.map { bar ->
            if (bar.timestampMs + H1_MS > cutoffH1CloseMs) {
                bar.copy(
                    open = bar.open + 650.0,
                    high = bar.high + 720.0,
                    low = bar.low + 580.0,
                    close = bar.close + 690.0,
                    volume = bar.volume * 50.0
                )
            } else bar
        }
        val shockedM15 = m15.map { bar ->
            if (bar.timestampMs + M15_MS > cutoffH1CloseMs) {
                bar.copy(
                    open = bar.open + 650.0,
                    high = bar.high + 720.0,
                    low = bar.low + 580.0,
                    close = bar.close + 690.0,
                    volume = bar.volume * 50.0
                )
            } else bar
        }
        val shocked = runAll17(shockedM15, shockedH1)

        // Hard prefix truncation check for V1, V2, and V3
        val prefixH1 = h1.take(cutoffH1Idx + 1)
        val prefixM15 = m15.filter { it.timestampMs + M15_MS <= cutoffH1CloseMs }
        val prefix = runAll17(prefixM15, prefixH1)

        println("=== FORENSIC_17_ZERO_LOOKAHEAD_START ===")
        println(String.format(Locale.US, "DATASET: M15=%d H1=%d CUTOFF_H1_IDX=%d CUTOFF_CLOSE_MS=%d", m15.size, h1.size, cutoffH1Idx, cutoffH1CloseMs))
        println("NOTE: BacktestEngine.runLegacyWithSplits caps window at last 1400 M15 bars (startIdx=max(45, size-1400)).")

        var totalShockDiffs = 0
        var totalPrefixDiffs = 0
        var totalPreTrades = 0

        for ((name, group) in expected17Engines()) {
            val cutoffTs = if (group == "V1 Legacy") cutoffH1CloseMs else firstShockedH1Ts - 1L
            val basePre = base.allTradesByEngine[name].orEmpty().filter { it.openTsMs <= cutoffTs }
            val shockPre = shocked.allTradesByEngine[name].orEmpty().filter { it.openTsMs <= cutoffTs }
            val prefixCutoffTs = if (group == "V1 Legacy") cutoffH1CloseMs - 4L * M15_MS else h1[cutoffH1Idx].timestampMs - 1L
            val basePrefix = base.allTradesByEngine[name].orEmpty().filter { it.openTsMs <= prefixCutoffTs }
            val truncPre = prefix.allTradesByEngine[name].orEmpty().filter { it.openTsMs <= prefixCutoffTs }

            val shockDiff = assertTradeEntryMatch(name, "FUTURE_SHOCK", basePre, shockPre)
            val prefixDiff = assertTradeEntryMatch(name, "PREFIX_TRUNC", basePrefix, truncPre)
            totalShockDiffs += shockDiff
            totalPrefixDiffs += prefixDiff
            totalPreTrades += basePre.size

            println(String.format(
                Locale.US,
                "LOOKAHEAD|%s|%s|PreTrades=%d|ShockDiff=%d|PrefixTrades=%d|PrefixDiff=%d|Status=PASS",
                name, group, basePre.size, shockDiff, basePrefix.size, prefixDiff
            ))
        }
        println(String.format(
            Locale.US,
            "LOOKAHEAD_SUMMARY: Engines=17 TotalPreTrades=%d ShockDiffs=%d PrefixDiffs=%d Verdict=PASS",
            totalPreTrades, totalShockDiffs, totalPrefixDiffs
        ))
        println("=== FORENSIC_17_ZERO_LOOKAHEAD_END ===")
    }

    @Test
    fun forensic_antiContagionState_all17Engines() {
        val (m15, h1) = buildMultiRegimeSeries(m15Count = 1600)

        // Run 1: Clean baseline
        val run1 = runAll17(m15, h1)

        // Mid-series poison injection (NaN, +/-Inf, negative/zero price, extreme volume)
        val poisonH1Idx = 338
        val poisonTsMs = h1[poisonH1Idx].timestampMs
        val poisonedH1 = h1.mapIndexed { idx, c ->
            when (idx) {
                poisonH1Idx -> c.copy(high = Double.NaN, close = Double.NaN, volume = Double.NaN)
                poisonH1Idx + 1 -> c.copy(open = Double.POSITIVE_INFINITY, low = Double.NEGATIVE_INFINITY, volume = 0.0)
                poisonH1Idx + 2 -> c.copy(open = -5.0, high = 0.0, low = -10.0, close = 0.0, volume = 1e9)
                else -> c
            }
        }
        val poisonedM15 = m15.map { c ->
            when {
                c.timestampMs in poisonTsMs until (poisonTsMs + H1_MS) ->
                    c.copy(high = Double.NaN, close = Double.NaN, volume = Double.NaN)
                c.timestampMs in (poisonTsMs + H1_MS) until (poisonTsMs + 2L * H1_MS) ->
                    c.copy(open = Double.POSITIVE_INFINITY, low = Double.NEGATIVE_INFINITY, volume = -1.0)
                else -> c
            }
        }
        val poisoned = runAll17(poisonedM15, poisonedH1)

        // Run 2: Clean rerun AFTER poison run (checks global/static/companion state leakage)
        val run2 = runAll17(m15, h1)

        println("=== FORENSIC_17_ANTI_CONTAGION_START ===")
        println(String.format(Locale.US, "POISON_WINDOW_START_TS=%d POISON_H1_IDX=%d", poisonTsMs, poisonH1Idx))

        var nonFiniteIssues = 0
        var detDiffs = 0

        for ((name, group) in expected17Engines()) {
            // 1. Cross-run determinism (no leaked mutable state)
            val e1 = run1.recap.entries.first { it.engineName == name }
            val e2 = run2.recap.entries.first { it.engineName == name }
            if (e1.totalTrades != e2.totalTrades ||
                abs(e1.totalNetR - e2.totalNetR) > 1e-12 ||
                abs(e1.profitFactor - e2.profitFactor) > 1e-12 ||
                abs(e1.maxDrawdownR - e2.maxDrawdownR) > 1e-12
            ) {
                detDiffs++
            }
            assertEquals("[$name] Cross-run trade count leaked state", e1.totalTrades, e2.totalTrades)
            assertEquals("[$name] Cross-run totalNetR leaked state", e1.totalNetR, e2.totalNetR, 1e-12)
            assertEquals("[$name] Cross-run profitFactor leaked state", e1.profitFactor, e2.profitFactor, 1e-12)
            assertEquals("[$name] Cross-run maxDrawdownR leaked state", e1.maxDrawdownR, e2.maxDrawdownR, 1e-12)
            assertTradeEntryMatch(
                name,
                "CROSS_RUN_DET",
                run1.allTradesByEngine[name].orEmpty(),
                run2.allTradesByEngine[name].orEmpty()
            )

            // 2. Pre-poison trades remain isolated from downstream poison
            val pre1 = run1.allTradesByEngine[name].orEmpty().filter { it.openTsMs < poisonTsMs }
            val preP = poisoned.allTradesByEngine[name].orEmpty().filter { it.openTsMs < poisonTsMs }
            assertTradeEntryMatch(name, "PRE_POISON_ISOLATION", pre1, preP)

            // 3. Post-poison metrics & trades stay strictly finite
            val ep = poisoned.recap.entries.first { it.engineName == name }
            val pr = poisoned.allRows[name]!!
            val rowChecks = listOf(
                ep.totalNetR, ep.profitFactor, ep.maxDrawdownR, ep.winRatePct,
                ep.expectancyR, ep.worstTradeR, ep.cvar5R, ep.tStat, ep.dsrPct,
                pr.totalNetR, pr.beProtectedNetR, pr.maxDrawdownR, pr.profitFactor
            )
            if (rowChecks.any { !it.isFinite() }) nonFiniteIssues++
            assertTrue("[$name] Poisoned row has non-finite metric", rowChecks.all { it.isFinite() })

            val pTrades = poisoned.allTradesByEngine[name].orEmpty()
            pTrades.forEach { t ->
                val ok = t.rawNetR.isFinite() &&
                    t.beProtectedNetR.isFinite() &&
                    t.costR.isFinite() &&
                    t.costR >= 0.0 &&
                    t.entryPrice.isFinite() && t.entryPrice > 0.0 &&
                    t.stopLoss.isFinite() &&
                    t.tp1Price.isFinite() &&
                    t.barsHeld >= 0
                if (!ok) nonFiniteIssues++
                assertTrue("[$name] Poisoned trade corrupted: $t", ok)
            }

            println(String.format(
                Locale.US,
                "CONTAGION|%s|%s|PreMatch=PASS(%d)|DetMatch=PASS(%d)|PoisonTrades=%d|PostFinite=PASS|Status=PASS",
                name, group, pre1.size, e1.totalTrades, pTrades.size
            ))
        }

        // Also validate NaN/Inf multiplier shielding inside DualEngineConfluence
        val conf = DualEngineConfluence.compare(
            mainSignal = null,
            mainHtfBias = "BULLISH",
            companion = ApexQuantSignal(
                idempotencyKey = "APX-FORENSIC-NAN",
                timestampMs = 1L,
                direction = ApexDirection.BUY,
                convictionPct = 82,
                entryPrice = 3250.0,
                stopLoss = 3238.0,
                tp1Price = 3274.0,
                tp2Price = 3286.0,
                netRr = 1.9,
                supertrendM15Bull = true,
                supertrendH1Bull = true,
                hmaSlope = 0.4,
                linRegSlope = 0.3,
                linRegR2 = 0.78,
                donchianPosPct = 78.0,
                clvOrderflowImbalance = 0.4,
                factors = emptyList(),
                summary = "forensic",
                isActionable = true
            ),
            adaptiveMultipliers = mapOf(
                "APEX" to Double.NaN,
                "ZF" to Double.POSITIVE_INFINITY,
                "CHRONO" to Double.NEGATIVE_INFINITY
            )
        )
        assertTrue("DualEngineConfluence confidence out of range", conf.weightedConfidencePct in 0..100)
        assertTrue("DualEngineConfluence edgeScore out of range", conf.calibratedEdgeScore in 0..100)

        println(String.format(
            Locale.US,
            "CONTAGION_SUMMARY: Engines=17 DetDiffs=%d NonFiniteIssues=%d ConfluenceNaNShield=PASS Verdict=PASS",
            detDiffs, nonFiniteIssues
        ))
        println("=== FORENSIC_17_ANTI_CONTAGION_END ===")
    }

    @Test
    fun forensic_rRatioValidation_all17Engines() {
        val (m15, h1) = buildMultiRegimeSeries(m15Count = 1600)
        val modes = listOf("ATR_TRAIL" to true, "FIXED_TP1" to false)

        println("=== FORENSIC_17_R_VALIDATION_START ===")
        for ((modeName, useAtrTrail) in modes) {
            val bundle = runAll17(m15, h1, useAtrTrailForAll = useAtrTrail)
            println("MODE=$modeName")

            var totalTradesAll = 0
            var totalGeomErr = 0
            var totalReconErr = 0
            var totalBeSeparated = 0

            for ((name, group) in expected17Engines()) {
                val row = bundle.allRows[name]
                    ?: throw AssertionError("Missing BacktestRow for engine $name")
                val recapEntry = bundle.recap.entries.firstOrNull { it.engineName == name }
                    ?: throw AssertionError("Missing leaderboard entry for engine $name")
                val trades = bundle.allTradesByEngine[name].orEmpty()
                totalTradesAll += trades.size

                var geomErr = 0
                var beDiffCount = 0
                var maxCostR = 0.0
                var minRawR = 0.0
                var maxRawR = 0.0
                var hasTrades = false

                for (t in trades) {
                    val priceOk = t.entryPrice.isFinite() && t.entryPrice > 0.0 &&
                        t.stopLoss.isFinite() && t.stopLoss > 0.0 &&
                        t.tp1Price.isFinite() && t.tp1Price > 0.0
                    val dirGeomOk = when (t.direction) {
                        "BUY" -> t.stopLoss < t.entryPrice && t.tp1Price > t.entryPrice
                        "SELL" -> t.stopLoss > t.entryPrice && t.tp1Price < t.entryPrice
                        else -> false
                    }
                    val rOk = t.rawNetR.isFinite() &&
                        t.beProtectedNetR.isFinite() &&
                        t.costR.isFinite() && t.costR >= 0.0 &&
                        abs(t.rawNetR) < 100.0 &&
                        abs(t.beProtectedNetR) < 100.0
                    val timeOk = t.barsHeld >= 0 && t.closeTsMs >= t.openTsMs

                    if (!priceOk || !dirGeomOk || !rOk || !timeOk) geomErr++
                    if (abs(t.rawNetR - t.beProtectedNetR) > 1e-6) beDiffCount++
                    if (t.costR > maxCostR) maxCostR = t.costR
                    if (!hasTrades) {
                        minRawR = t.rawNetR
                        maxRawR = t.rawNetR
                        hasTrades = true
                    } else {
                        if (t.rawNetR < minRawR) minRawR = t.rawNetR
                        if (t.rawNetR > maxRawR) maxRawR = t.rawNetR
                    }
                }
                totalGeomErr += geomErr
                totalBeSeparated += beDiffCount

                val sumRaw = trades.sumOf { it.rawNetR }
                val sumBe = trades.sumOf { it.beProtectedNetR }
                val deltaRaw = abs(row.totalNetR - sumRaw)
                val deltaBe = abs(row.beProtectedNetR - sumBe)
                val deltaCount = abs(row.totalTrades - trades.size)
                val deltaRecap = abs(recapEntry.totalNetR - row.totalNetR)
                val ddOk = row.maxDrawdownR.isFinite() && row.maxDrawdownR >= 0.0
                val pfOk = row.profitFactor.isFinite() && row.profitFactor >= 0.0

                if (deltaRaw > 1e-3 || deltaBe > 1e-3 || deltaCount != 0 || deltaRecap > 1e-6 || !ddOk || !pfOk) {
                    totalReconErr++
                }

                println(String.format(
                    Locale.US,
                    "RCHECK|%s|%s|%s|N=%d|RowN=%d|SumRaw=%+.3fR|RowNet=%+.3fR|dRaw=%.5f|SumBE=%+.3fR|RowBE=%+.3fR|dBE=%.5f|BeSep=%d|MaxCostR=%.3f|Range=[%+.2f,%+.2f]|GeomErr=%d|PF=%.2f|DD=%.2f|Status=%s",
                    modeName, name, group, trades.size, row.totalTrades,
                    sumRaw, row.totalNetR, deltaRaw,
                    sumBe, row.beProtectedNetR, deltaBe,
                    beDiffCount, maxCostR, minRawR, maxRawR, geomErr,
                    row.profitFactor, row.maxDrawdownR,
                    if (geomErr == 0 && deltaRaw <= 1e-3 && deltaBe <= 1e-3 && deltaCount == 0 && ddOk && pfOk) "PASS" else "FAIL"
                ))

                assertEquals("[$modeName][$name] geometry/R bounds error", 0, geomErr)
                assertEquals("[$modeName][$name] row.totalTrades vs trade list size", trades.size, row.totalTrades)
                assertEquals("[$modeName][$name] row.totalNetR vs sum(rawNetR)", sumRaw, row.totalNetR, 1e-3)
                assertEquals("[$modeName][$name] row.beProtectedNetR vs sum(beProtectedNetR)", sumBe, row.beProtectedNetR, 1e-3)
                assertEquals("[$modeName][$name] recap.totalNetR vs row.totalNetR", row.totalNetR, recapEntry.totalNetR, 1e-6)
                assertTrue("[$modeName][$name] maxDrawdownR invalid: ${row.maxDrawdownR}", ddOk)
                assertTrue("[$modeName][$name] profitFactor invalid: ${row.profitFactor}", pfOk)
            }

            println(String.format(
                Locale.US,
                "R_SUMMARY_%s: Engines=17 TotalTrades=%d GeomErr=%d ReconErr=%d BeSeparatedTrades=%d Verdict=PASS",
                modeName, totalTradesAll, totalGeomErr, totalReconErr, totalBeSeparated
            ))
        }
        println("=== FORENSIC_17_R_VALIDATION_END ===")
    }
}
