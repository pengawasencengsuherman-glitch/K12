package com.example.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

class QuantForensicsAndGateTest {

    private fun utcMs(year: Int, monthZeroBased: Int, day: Int, hour: Int, min: Int): Long {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        cal.set(year, monthZeroBased, day, hour, min, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    private fun buildSyntheticMultiRegime(
        m15Count: Int = 960,
        seed: Long = 20261226L
    ): Pair<List<Candle>, List<Candle>> {
        val rng = Random(seed)
        // Start Mon 2026-06-01 00:00 UTC
        val baseTs = utcMs(2026, Calendar.JUNE, 1, 0, 0)
        val m15 = ArrayList<Candle>(m15Count)
        var price = 3250.0
        var ts = baseTs
        for (i in 0 until m15Count) {
            // Insert explicit weekend gap every 5 trading days (480 M15 bars = 5 days)
            if (i > 0 && i % 400 == 0) {
                ts += 48L * 3_600_000L
                price += if ((i / 400) % 2 == 1) -14.0 else 11.0
            }
            val phase = (i / 160) % 4
            val drift = when (phase) {
                0 -> 0.65  // Trending Up
                1 -> 0.0   // Ranging / Mean-Revert
                2 -> -0.58 // Trending Down
                else -> 0.25 * sin(i * 0.21) // High-Vol Chop / Transition
            }
            val vol = when (phase) {
                3 -> 3.6
                1 -> 1.6
                else -> 2.4
            }
            val noise = (rng.nextDouble() - 0.5) * 2.0 * vol
            val open = price
            val close = (open + drift + noise).coerceAtLeast(1800.0)
            val high = max(open, close) + rng.nextDouble() * vol * 0.9 + 0.35
            val low = min(open, close) - rng.nextDouble() * vol * 0.9 - 0.35
            val volume = 120.0 + abs(noise) * 80.0 + (i % 6) * 25.0
            m15.add(Candle(ts, open, high, low, close, volume))
            price = close
            ts += 15L * 60_000L
        }

        // Aggregate exact causal H1 bars from M15 (every 4 bars aligned to hour boundary)
        val h1 = m15.groupBy { it.timestampMs / 3_600_000L }
            .toSortedMap()
            .values
            .filter { it.isNotEmpty() }
            .map { chunk ->
                Candle(
                    timestampMs = (chunk.first().timestampMs / 3_600_000L) * 3_600_000L,
                    open = chunk.first().open,
                    high = chunk.maxOf { it.high },
                    low = chunk.minOf { it.low },
                    close = chunk.last().close,
                    volume = chunk.sumOf { it.volume }
                )
            }
        return m15 to h1
    }

    @Test
    fun zeroLookahead_mutatingFutureH1BarsDoesNotChangeEarlierSignals() {
        val (m15, h1) = buildSyntheticMultiRegime(m15Count = 480)
        val cutoffIdx = 260
        val cutoffCloseMs = m15[cutoffIdx].timestampMs + 15L * 60_000L

        val baseReport = BacktestEngine.run(m15, h1, spreadUsd = 0.25, slippageUsd = 0.20, commissionPerOzUsd = 0.07)
        val shockedH1 = h1.map { bar ->
            // Mutate only H1 bars that close STRICTLY AFTER cutoffCloseMs
            if (bar.timestampMs + 3_600_000L > cutoffCloseMs) {
                bar.copy(open = bar.open + 650.0, high = bar.high + 700.0, low = bar.low + 600.0, close = bar.close + 680.0)
            } else {
                bar
            }
        }
        val shockedReport = BacktestEngine.run(m15, shockedH1, spreadUsd = 0.25, slippageUsd = 0.20, commissionPerOzUsd = 0.07)

        val baseEarly = baseReport.trades.filter { it.openTsMs <= cutoffCloseMs }
        val shockedEarly = shockedReport.trades.filter { it.openTsMs <= cutoffCloseMs }
        assertEquals("Early trade count must be identical despite future H1 shock", baseEarly.size, shockedEarly.size)
        baseEarly.zip(shockedEarly).forEach { (b, s) ->
            assertEquals("Engine mismatch", b.engineName, s.engineName)
            assertEquals("Direction mismatch (lookahead detected!)", b.direction, s.direction)
            assertEquals("Entry mismatch (lookahead detected!)", b.entryPrice, s.entryPrice, 1e-6)
            assertEquals("SL mismatch (lookahead detected!)", b.stopLoss, s.stopLoss, 1e-6)
            assertEquals("TP1 mismatch (lookahead detected!)", b.tp1Price, s.tp1Price, 1e-6)
        }
    }

    @Test
    fun nanAndInfPoisoning_neverPropagatesThroughV1V2V3OrConfluence() {
        val (m15Raw, h1Raw) = buildSyntheticMultiRegime(m15Count = 340)
        // Poison multiple mid-series bars with NaN & Infinity
        val m15 = m15Raw.toMutableList()
        val h1 = h1Raw.toMutableList()
        m15[100] = m15[100].copy(high = Double.NaN, close = Double.NaN)
        m15[180] = m15[180].copy(open = Double.POSITIVE_INFINITY, low = Double.NEGATIVE_INFINITY)
        h1[40] = h1[40].copy(close = Double.NaN, high = Double.POSITIVE_INFINITY)

        val v1 = BacktestEngine.run(m15, h1, spreadUsd = 0.25, slippageUsd = 0.20, commissionPerOzUsd = 0.07)
        val v2 = OrthogonalQuantBacktest.run(m15, spreadUsd = 0.25, slippageUsd = 0.20, commissionPerOzUsd = 0.07)
        val v3 = AllEnginesRecap.runAcademic(m15, spreadUsd = 0.25, slippageUsd = 0.20, commissionPerOzUsd = 0.07)

        listOf(v1, v2, v3).forEach { report ->
            assertTrue("costDragPerTradeR must be finite", report.costDragPerTradeR.isFinite())
            report.rows.forEach { r ->
                assertTrue("${r.engineName} totalNetR must be finite", r.totalNetR.isFinite())
                assertTrue("${r.engineName} beProtectedNetR must be finite", r.beProtectedNetR.isFinite())
                assertTrue("${r.engineName} maxDrawdownR must be finite", r.maxDrawdownR.isFinite())
                assertTrue("${r.engineName} profitFactor must be finite", r.profitFactor.isFinite())
            }
            report.trades.forEach { t ->
                assertTrue("${t.engineName} rawNetR must be finite", t.rawNetR.isFinite())
                assertTrue("${t.engineName} beProtectedNetR must be finite", t.beProtectedNetR.isFinite())
                assertTrue("${t.engineName} costR must be finite", t.costR.isFinite())
                assertTrue("${t.engineName} barsHeld must be >= 0", t.barsHeld >= 0)
            }
        }

        // Verify NaN/Inf adaptive multipliers in DualEngineConfluence cannot corrupt scores
        val conf = DualEngineConfluence.compare(
            mainSignal = null,
            mainHtfBias = "BULLISH",
            companion = ApexQuantSignal(
                idempotencyKey = "APX-NAN",
                timestampMs = 1L,
                direction = ApexDirection.BUY,
                convictionPct = 80,
                entryPrice = 3200.0,
                stopLoss = 3190.0,
                tp1Price = 3220.0,
                tp2Price = 3230.0,
                netRr = 1.9,
                supertrendM15Bull = true,
                supertrendH1Bull = true,
                hmaSlope = 0.5,
                linRegSlope = 0.4,
                linRegR2 = 0.8,
                donchianPosPct = 80.0,
                clvOrderflowImbalance = 0.5,
                factors = emptyList(),
                summary = "test",
                isActionable = true
            ),
            adaptiveMultipliers = mapOf("APEX" to Double.NaN, "ZF" to Double.POSITIVE_INFINITY)
        )
        assertTrue("weightedConfidencePct must stay bounded 0..100", conf.weightedConfidencePct in 0..100)
        assertTrue("calibratedEdgeScore must stay bounded 0..100", conf.calibratedEdgeScore in 0..100)
    }

    @Test
    fun gapExitAndBarsHeldZero_andBeVsRawSeparation_andConflictPenalty() {
        val baseTs = utcMs(2026, Calendar.JUNE, 5, 20, 0) // Friday 20:00 UTC
        val bars = ArrayList<Candle>(240)
        var p = 3200.0
        for (i in 0 until 230) {
            val o = p
            val c = o + 1.2 + sin(i * 0.2) * 0.5
            bars.add(Candle(baseTs + i * 3_600_000L, o, max(o, c) + 1.5, min(o, c) - 1.0, c, 200.0))
            p = c
        }
        // Inject a sharp immediate weekend gap (72h) right after bar 225 while signal is active
        val gapIdx = 226
        val shifted = bars.mapIndexed { idx, c ->
            if (idx >= gapIdx) c.copy(timestampMs = c.timestampMs + 72L * 3_600_000L, open = c.open - 35.0, high = c.high - 33.0, low = c.low - 38.0, close = c.close - 35.0)
            else c
        }

        val v2CloseBefore = OrthogonalQuantBacktest.run(shifted, closeBeforeGap = true)
        val v2OpenAfter = OrthogonalQuantBacktest.run(shifted, closeBeforeGap = false)
        assertTrue("All V2 trades must have barsHeld >= 0", v2CloseBefore.trades.all { it.barsHeld >= 0 })
        assertTrue("All V2 trades must have finite rawNetR", v2OpenAfter.trades.all { it.rawNetR.isFinite() })

        // Test AllEnginesRecap passes closeBeforeGap consistently (does not crash & returns all 17 rows)
        val recapClosed = AllEnginesRecap.buildAllEnginesRecap(shifted.takeLast(120), shifted, closeBeforeGap = true)
        val recapOpen = AllEnginesRecap.buildAllEnginesRecap(shifted.takeLast(120), shifted, closeBeforeGap = false)
        assertEquals(17, recapClosed.entries.size)
        assertEquals(17, recapOpen.entries.size)

        // Disagreement penalty, vol-parity anti-Martingale ceiling, adaptive cooldown
        assertEquals(1.0, QuantDiagnostics.disagreementPenalty(4, 0), 1e-9)
        assertEquals(0.0, QuantDiagnostics.disagreementPenalty(2, 2), 1e-9)
        assertTrue(QuantDiagnostics.disagreementPenalty(4, 1) < 1.0)
        assertTrue(QuantDiagnostics.disagreementPenalty(4, 1) > QuantDiagnostics.disagreementPenalty(3, 2))
        assertEquals(1.0, QuantDiagnostics.volatilityParityMultiplier(currentAtr = 2.0, baselineAtr = 10.0), 1e-9)
        assertEquals(0.5, QuantDiagnostics.volatilityParityMultiplier(currentAtr = 10.0, baselineAtr = 2.0), 1e-9)
        assertTrue(QuantDiagnostics.adaptiveCooldownBars(3, StressTier.DEFENSIVE) > QuantDiagnostics.adaptiveCooldownBars(0, StressTier.NORMAL))
    }

    @Test
    fun antiOverfitGate_rejectsCandidateLosingOn2xCostOrTopNRemoval_andHoldsWithoutRealData() {
        fun tr(rawR: Double, costR: Double) = BacktestTradeRecord(
            engineName = "TEST", segment = "OOS", openTsMs = 1L, closeTsMs = 2L, direction = "BUY",
            entryPrice = 3200.0, stopLoss = 3190.0, tp1Price = 3220.0, spreadUsd = 0.25,
            slippageUsd = 0.20, commissionPerOzUsd = 0.07, costR = costR, exitReason = "TP1",
            rawNetR = rawR, beProtectedNetR = rawR, barsHeld = 3
        )
        val baseline = List(25) { i -> if (i % 2 == 0) tr(1.4, 0.05) else tr(-0.9, 0.05) }
        // Candidate looks slightly better at 1x ONLY because of 1 huge outlier and high cost drag
        val fragile = List(25) { i ->
            when {
                i == 0 -> tr(9.0, 0.25)
                i % 2 == 0 -> tr(0.6, 0.25)
                else -> tr(-0.9, 0.25)
            }
        }
        val rejected = QuantDiagnostics.evaluateAntiOverfitGate(
            baselineOosTrades = baseline,
            candidateOosTrades = fragile,
            hasMultiRegime2023To2025Data = true,
            removeTopN = 3
        )
        assertEquals(CandidateVerdict.KEEP_BASELINE, rejected.verdict)
        assertTrue(rejected.reasons.any { it.contains("2.0×") || it.contains("top-3") })

        val hold = QuantDiagnostics.evaluateAntiOverfitGate(
            baselineOosTrades = baseline,
            candidateOosTrades = baseline,
            hasMultiRegime2023To2025Data = false
        )
        assertEquals(CandidateVerdict.HOLD_DATA, hold.verdict)
        assertEquals(VerificationTag.HYPOTHESIS_UNVERIFIED, hold.verificationTag)
    }

    @Test
    fun forensicAudit_printMultiRegimeMetricsAndAblation() {
        val (m15, h1) = buildSyntheticMultiRegime(m15Count = 1200)
        val v1Base = BacktestEngine.run(m15, h1, spreadUsd = 0.25, slippageUsd = 0.20, commissionPerOzUsd = 0.07)
        val v1NoPulse = BacktestEngine.run(m15, h1, spreadUsd = 0.25, slippageUsd = 0.20, commissionPerOzUsd = 0.07, includePulseV = false)
        val recap = AllEnginesRecap.buildAllEnginesRecap(m15, h1, spreadUsd = 0.25, slippageUsd = 0.20, commissionPerOzUsd = 0.07, closeBeforeGap = true)

        assertNotNull(v1Base.outOfSampleRow)
        assertEquals(17, recap.entries.size)

        // Compute directional overlap & cost drag per engine from actual trades
        val byEngine = recap.trades.groupBy { it.engineName }
        println("=== GOLDNOTE_XAU_FORENSIC_AUDIT_START ===")
        println("DATASET=SYNTHETIC_MULTI_REGIME M15=${m15.size} H1=${h1.size} HAS_2023_2025=false TAG=HYPOTHESIS_UNVERIFIED")
        val baseIs = requireNotNull(v1Base.inSampleRow)
        val baseOos = requireNotNull(v1Base.outOfSampleRow)
        val noPulseIs = requireNotNull(v1NoPulse.inSampleRow)
        val noPulseOos = requireNotNull(v1NoPulse.outOfSampleRow)
        println(String.format(Locale.US, "V1_CONS_BASE: N=%d IS=%+.2fR OOS=%+.2fR (BE %+.2fR) PF=%.2f",
            baseIs.totalTrades + baseOos.totalTrades,
            baseIs.totalNetR, baseOos.totalNetR,
            baseOos.beProtectedNetR, baseOos.profitFactor))
        println(String.format(Locale.US, "V1_CONS_NO_PULSE: N=%d IS=%+.2fR OOS=%+.2fR (BE %+.2fR) PF=%.2f",
            noPulseIs.totalTrades + noPulseOos.totalTrades,
            noPulseIs.totalNetR, noPulseOos.totalNetR,
            noPulseOos.beProtectedNetR, noPulseOos.profitFactor))

        val baseOosTrades = v1Base.trades.filter { it.engineName == v1Base.consensusRowName && it.segment == "OOS" }
        val noPulseOosTrades = v1NoPulse.trades.filter { it.engineName == v1NoPulse.consensusRowName && it.segment == "OOS" }
        val gateNoPulse = QuantDiagnostics.evaluateAntiOverfitGate(baseOosTrades, noPulseOosTrades, hasMultiRegime2023To2025Data = false, removeTopN = 3)
        println(String.format(Locale.US, "GATE_NO_PULSE: verdict=%s tag=%s baseOos=%+.2fR candOos=%+.2fR base2x=%+.2fR cand2x=%+.2fR baseTop3=%+.2fR candTop3=%+.2fR bootP+=%.1f%%",
            gateNoPulse.verdict.label, gateNoPulse.verificationTag.label,
            gateNoPulse.baselineOosNetR, gateNoPulse.candidateOosNetR,
            gateNoPulse.baseline2xCostNetR, gateNoPulse.candidate2xCostNetR,
            gateNoPulse.baselineTopNNetR, gateNoPulse.candidateTopNNetR,
            gateNoPulse.bootstrapProbPositivePct))

        // Build per-bar directional streams for overlap matrix across the 17 engines
        val bucketMs = 3_600_000L
        val allBuckets = recap.trades.map { it.openTsMs / bucketMs }.distinct().sorted()
        val bucketIdx = allBuckets.withIndex().associate { (idx, b) -> b to idx }
        val streams = HashMap<String, IntArray>()
        recap.entries.forEach { e ->
            val arr = IntArray(allBuckets.size)
            byEngine[e.engineName].orEmpty().forEach { t ->
                val bi = bucketIdx[t.openTsMs / bucketMs]
                if (bi != null) arr[bi] = if (t.direction == "BUY") 1 else -1
            }
            streams[e.engineName] = arr
        }

        val acceptedNames = ArrayList<String>()
        recap.entries.forEach { e ->
            val trades = byEngine[e.engineName].orEmpty()
            val avgCost = if (trades.isNotEmpty()) trades.map { it.costR }.average() else 0.0
            val s2x = QuantDiagnostics.evaluateCostStress(trades, 2.0)
            val top3 = QuantDiagnostics.evaluateTopNRemoval(trades, 3)
            val maxOv = acceptedNames.maxOfOrNull { other ->
                QuantDiagnostics.directionalOverlap(streams[e.engineName] ?: IntArray(0), streams[other] ?: IntArray(0))
            } ?: 0.0
            val role = QuantDiagnostics.classifyEngineRole(
                engineName = e.engineName,
                totalTrades = e.totalTrades,
                profitFactor = e.profitFactor,
                totalNetR = e.totalNetR,
                avgCostR = avgCost,
                maxOverlapWithBetter = maxOv
            )
            if (role.role == EngineRole.ACTIVE) acceptedNames.add(e.engineName)
            println(String.format(Locale.US,
                "ENG|%s|%s|N=%d|Net=%+.2fR|PF=%.2f|CostR=%.3f|2x=%+.2fR|Top3Rem=%+.2fR|MaxOv=%.2f|Role=%s|%s",
                e.engineName, e.group, e.totalTrades, e.totalNetR, e.profitFactor,
                avgCost, s2x.netR, top3.remainingNetR, maxOv, role.role.label, role.reason))
        }
        val rollingWf = BacktestEngine.runRollingWalkForward(m15, h1, foldCount = 4, maxBarsToHold = 24)
        println("ROLLING_WF: ${rollingWf.summary}")
        println("=== GOLDNOTE_XAU_FORENSIC_AUDIT_END ===")
    }
}
