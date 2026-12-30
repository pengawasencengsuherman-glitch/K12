package com.example

import com.example.core.AdaptiveWeightTracker
import com.example.core.ApexDirection
import com.example.core.ApexQuantSignal
import com.example.core.BacktestEngine
import com.example.core.BackupPayload
import com.example.core.BackupSerializer
import com.example.core.BasisCalibrator
import com.example.core.Candle
import com.example.core.ChronoFixSignal
import com.example.core.ConfluenceStatus
import com.example.core.DeskVote
import com.example.core.DualEngineConfluence
import com.example.core.EmaAdxRsiEngine
import com.example.core.EmaAdxRsiSignal
import com.example.core.EngineSnapshot
import com.example.core.EntropyKalmanSignal
import com.example.core.FeedSource
import com.example.core.GlobalSafetyCheck
import com.example.core.LiveQuote
import com.example.core.MacroEngineSignal
import com.example.core.MarketRegime
import com.example.core.MarketSession
import com.example.core.PlaybookType
import com.example.core.PulseVolSignal
import com.example.core.RelValSpreadSignal
import com.example.core.SignalDirection
import com.example.core.SignalStatus
import com.example.core.SimpleActionVerdict
import com.example.core.SmtDivergenceState
import com.example.core.SpectraQuantSignal
import com.example.core.StratStructSignal
import com.example.core.TradingSignal
import com.example.core.VortexMicroSignal
import com.example.core.XauCommittee
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EmaAdxRsiEngineTest {

    private val m15Ms = 15L * 60_000L
    private val baseTs = 1_764_547_200_000L // 2025-12-01 UTC

    private fun quoteAt(price: Double, ts: Long, spread: Double = 0.25) = LiveQuote(
        bid = price - spread / 2.0,
        ask = price + spread / 2.0,
        mid = price,
        spreadPrice = spread,
        quoteTimestampMs = ts,
        receivedAtMs = ts,
        source = FeedSource.CACHE
    )

    private fun makeSeries(closes: List<Double>, halfRange: Double = 2.0): List<Candle> {
        return closes.mapIndexed { idx, c ->
            val prev = if (idx > 0) closes[idx - 1] else c
            val hi = maxOf(prev, c) + halfRange
            val lo = minOf(prev, c) - halfRange
            Candle(
                timestampMs = baseTs + idx * m15Ms,
                open = prev,
                high = hi,
                low = lo,
                close = c,
                volume = 100.0
            )
        }
    }

    @Test
    fun emaAndWilderMathMatchPandasAdjustFalse() {
        val values = doubleArrayOf(100.0, 102.0, 101.0, 105.0, 107.0)
        val ema3 = EmaAdxRsiEngine.computeEmaSeries(values, 3)
        // alpha = 2 / (3 + 1) = 0.5
        assertEquals(100.0, ema3[0], 1e-9)
        assertEquals(101.0, ema3[1], 1e-9)
        assertEquals(101.0, ema3[2], 1e-9)
        assertEquals(103.0, ema3[3], 1e-9)
        assertEquals(105.0, ema3[4], 1e-9)

        val wilder4 = EmaAdxRsiEngine.computeWilderEmaSeries(values, 4)
        // alpha = 1 / 4 = 0.25
        assertEquals(100.0, wilder4[0], 1e-9)
        assertEquals(100.5, wilder4[1], 1e-9)
        assertEquals(100.625, wilder4[2], 1e-9)
    }

    @Test
    fun rsiFixesZeroLossEdgeCaseAndMatchesFlatSeries() {
        val rising = DoubleArray(30) { 2600.0 + it * 2.0 }
        val rsiRising = EmaAdxRsiEngine.computeRsiSeries(rising, 14)
        assertEquals(100.0, rsiRising.last(), 1e-6)

        val flat = DoubleArray(30) { 2650.0 }
        val rsiFlat = EmaAdxRsiEngine.computeRsiSeries(flat, 14)
        assertEquals(50.0, rsiFlat.last(), 1e-6)

        val falling = DoubleArray(30) { 2700.0 - it * 2.0 }
        val rsiFalling = EmaAdxRsiEngine.computeRsiSeries(falling, 14)
        assertEquals(0.0, rsiFalling.last(), 1e-6)
    }

    @Test
    fun standbyWhenInsufficientClosedBarsOrDeadAtr() {
        val shortCandles = makeSeries(List(60) { 2650.0 + it * 0.5 })
        val lastTs = shortCandles.last().timestampMs + m15Ms
        val stub = EmaAdxRsiEngine.evaluate(lastTs, quoteAt(2680.0, lastTs), shortCandles)
        assertEquals("STANDBY", stub.stateLabel)
        assertFalse(stub.isActionable)
        assertEquals(ApexDirection.NEUTRAL, stub.direction)

        // Dead flat market (ATR ~ 0.10 <= 0.25)
        val flatCandles = makeSeries(List(100) { 2650.0 }, halfRange = 0.05)
        val flatTs = flatCandles.last().timestampMs + m15Ms
        val flatSig = EmaAdxRsiEngine.evaluate(flatTs, quoteAt(2650.0, flatTs), flatCandles)
        assertEquals("STANDBY", flatSig.stateLabel)
        assertFalse(flatSig.isActionable)
    }

    @Test
    fun detectsCalibratedBuyCrossoverWithExactAtrSlTp() {
        // Long decline so EMA17 < EMA65, followed by a steady reversal until EMA17 crosses above EMA65
        val closes = ArrayList<Double>()
        var p = 2720.0
        repeat(80) {
            p -= 0.8
            closes.add(p)
        }
        // Build step-by-step until the exact first fresh cross bar with healthy RSI < 70 & ADX >= 20
        var matchedSig: EmaAdxRsiSignal? = null
        for (step in 1..60) {
            p += if (step % 3 == 0) -0.9 else 2.6
            closes.add(p)
            val candles = makeSeries(closes, halfRange = 2.0)
            val nowMs = candles.last().timestampMs + m15Ms
            val sig = EmaAdxRsiEngine.evaluate(nowMs, quoteAt(p, nowMs, spread = 0.20), candles, extraCostPerOzUsd = 0.15)
            if (sig.barsSinceCross == 0 && sig.emaFast > sig.emaSlow) {
                matchedSig = sig
                break
            }
        }
        assertNotNull("Expected a fresh bullish EMA(17/65) crossover", matchedSig)
        val sig = matchedSig!!
        assertEquals(0, sig.barsSinceCross)
        assertTrue(sig.emaFast > sig.emaSlow)
        // Verify exact 1.5x ATR SL and 2.5x ATR TP1 distance
        val expectedSlDist = sig.atr14 * 1.5
        val expectedTpDist = sig.atr14 * 2.5
        assertEquals(expectedSlDist, abs(sig.entryPrice - sig.stopLoss), 1e-4)
        assertEquals(expectedTpDist, abs(sig.tp1Price - sig.entryPrice), 1e-4)
        assertTrue("SL should be below entry for bullish cross", sig.stopLoss < sig.entryPrice)
        assertTrue("TP1 should be above entry for bullish cross", sig.tp1Price > sig.entryPrice)
        if (sig.adx14 >= 20.0 && sig.rsi14 < 70.0 && sig.plusDi >= sig.minusDi && sig.netRr >= 1.25 && sig.convictionPct >= 55) {
            assertTrue(sig.isActionable)
            assertEquals(ApexDirection.BUY, sig.direction)
            assertEquals("CROSS BARU", sig.stateLabel)
        }
    }

    @Test
    fun detectsSellCrossoverLevelsAndBlocksRsiOversoldOrOldTrend() {
        val closes = ArrayList<Double>()
        var p = 2580.0
        repeat(80) {
            p += 0.8
            closes.add(p)
        }
        var freshSellCross: EmaAdxRsiSignal? = null
        var lateTrendSig: EmaAdxRsiSignal? = null
        for (step in 1..60) {
            p += if (step % 3 == 0) 0.9 else -2.6
            closes.add(p)
            val candles = makeSeries(closes, halfRange = 2.0)
            val nowMs = candles.last().timestampMs + m15Ms
            val sig = EmaAdxRsiEngine.evaluate(nowMs, quoteAt(p, nowMs, spread = 0.20), candles, extraCostPerOzUsd = 0.15)
            if (sig.barsSinceCross == 0 && sig.emaFast < sig.emaSlow && freshSellCross == null) {
                freshSellCross = sig
            }
            if (sig.barsSinceCross >= 3 && sig.emaFast < sig.emaSlow && lateTrendSig == null) {
                lateTrendSig = sig
            }
        }
        assertNotNull("Expected a fresh bearish EMA(17/65) crossover", freshSellCross)
        val sellSig = freshSellCross!!
        assertTrue(sellSig.stopLoss > sellSig.entryPrice)
        assertTrue(sellSig.tp1Price < sellSig.entryPrice)
        assertNotNull("Expected an established non-actionable trend bar", lateTrendSig)
        assertFalse("Old cross (barsSinceCross >= 3) must not fire actionable entry", lateTrendSig!!.isActionable)
        assertEquals("TREN AKTIF", lateTrendSig.stateLabel)
    }

    @Test
    fun undecaConfluenceAndHonestStandbyExclusion() {
        val ts = 1_760_000_000_000L
        val zf = TradingSignal(
            "ZF-11", ts, ts + 1_800_000L, PlaybookType.A_TREND, SignalDirection.BUY,
            3600.0, 3594.0, 3610.5, 3618.0, 1.65, 1.75, 0.05, 0.5, 3.2, 0.25, 0.8, 0.4,
            MarketRegime.TRENDING, MarketSession.LDN_NY_OVERLAP, "BULLISH", SmtDivergenceState.NONE,
            SignalStatus.ACTIVE
        )
        val apex = ApexQuantSignal("APX-11", ts, ApexDirection.BUY, 82, 3600.0, 3594.0, 3610.5, 3618.0, 1.65, true, true, 0.5, 0.4, 0.82, 75.0, 0.4, emptyList(), "APX", true)
        val strat = StratStructSignal("STR-11", ts, ApexDirection.BUY, 78, 3600.0, 3594.0, 3610.5, 3618.0, 1.65, "BOS", "BULL", 0.5, 55.0, 48.0, "BULL", emptyList(), "STR", true)
        val pulse = PulseVolSignal("PLS-11", ts, ApexDirection.BUY, 76, 3600.0, 3594.0, 3610.5, 3618.0, 1.65, "SQZ", "FVG", 0.3, 1.2, "EXP", emptyList(), "PLS", true)
        val macro = MacroEngineSignal("MAC-11", ts, ApexDirection.BUY, 74, 1, 1, 1, 0, emptyList(), "MAC online", true, true)
        val spectra = SpectraQuantSignal("SPC-11", ts, ApexDirection.BUY, 75, 3600.0, 3594.0, 3610.5, 3618.0, 1.65, 80.0, 108.0, 0.8, "ABOVE", "M5 BULL", emptyList(), "SPC", true)
        val vortex = VortexMicroSignal("VTX-11", ts, ApexDirection.BUY, 80, 3600.0, 3594.0, 3610.5, 3618.0, 1.65, 1.18, true, 62.0, "OB BULL", 3597.5, emptyList(), "VTX", true)
        val chrono = ChronoFixSignal("CHR-11", ts, ApexDirection.BUY, 78, 3600.0, 3594.0, 3610.5, 3618.0, 1.65, "LDN PM FIX", "SWEEP LOW", "ORB UP", true, emptyList(), "CHR", true)
        val relVal = RelValSpreadSignal("RVL-11", ts, ApexDirection.BUY, 74, 3600.0, 3594.0, 3610.5, 3618.0, 1.65, 0.4, 0.3, -2.0, 4, emptyList(), "RVL", true)
        val entropy = EntropyKalmanSignal(
            "ENT-B-11", ts, ApexDirection.BUY, 81, 3600.0, 3594.0, 3610.5, 3618.0, 1.65,
            0.72, 0.58, 4.5, 0.6, true, false, "SHIFT UP", 1.12, 0.45, "PERSISTEN", "ENTROPY-K BUY", true
        )
        val emaxBuy = EmaAdxRsiSignal(
            "EMX-B-11", ts, ApexDirection.BUY, 79, 3600.0, 3594.0, 3610.0, 3614.0, 1.50,
            3598.5, 3596.0, 29.0, 31.0, 14.0, 58.0, 4.0, 0, "CROSS BARU", "EMAX-17 BUY", true
        )
        val emaxStandby = emaxBuy.copy(direction = ApexDirection.NEUTRAL, stateLabel = "STANDBY", isActionable = false)

        // STANDBY must be honestly excluded (remains 10/10 DECA)
        val deca = DualEngineConfluence.compare(
            mainSignal = zf, mainHtfBias = "BULLISH",
            companion = apex, thirdEngine = strat, fourthEngine = pulse, fifthEngine = macro,
            regime = MarketRegime.TRENDING, adaptiveMultipliers = AdaptiveWeightTracker.multipliers(emptyMap()),
            sixthEngine = spectra, seventhEngine = vortex, eighthEngine = chrono,
            ninthEngine = relVal, tenthEngine = entropy, eleventhEngine = emaxStandby
        )
        assertEquals(10, deca.totalEngines)
        assertEquals(10, deca.agreementCount)
        assertTrue(deca.isDecaConfluence)
        assertFalse(deca.isUndecaConfluence)

        // Active 11th engine produces 11/11 UNDECA at exact 100% weight
        val undeca = DualEngineConfluence.compare(
            mainSignal = zf, mainHtfBias = "BULLISH",
            companion = apex, thirdEngine = strat, fourthEngine = pulse, fifthEngine = macro,
            regime = MarketRegime.TRENDING, adaptiveMultipliers = AdaptiveWeightTracker.multipliers(emptyMap()),
            sixthEngine = spectra, seventhEngine = vortex, eighthEngine = chrono,
            ninthEngine = relVal, tenthEngine = entropy, eleventhEngine = emaxBuy
        )
        assertEquals(11, undeca.totalEngines)
        assertEquals(11, undeca.agreementCount)
        assertTrue(undeca.isUndecaConfluence)
        assertEquals(100, undeca.weightedConfidencePct)
        assertEquals(100, undeca.calibratedEdgeScore)
        assertEquals(ConfluenceStatus.CONFLUENCE_BUY, undeca.status)
        assertTrue(undeca.summary.contains("11/11"))

        val verdict = BasisCalibrator.buildSimpleVerdict(
            EngineSnapshot(
                activeSignal = zf, apexSignal = apex, stratSignal = strat, pulseSignal = pulse,
                macroSignal = macro, spectraSignal = spectra, vortexSignal = vortex,
                chronoSignal = chrono, relValSignal = relVal, entropySignal = entropy,
                emaAdxSignal = emaxBuy, confluence = undeca,
                globalSafety = GlobalSafetyCheck(true, null)
            )
        )
        assertEquals(SimpleActionVerdict.UNDECA_BUY, verdict.verdict)
        assertTrue(verdict.checklistSummary.contains("EMX:BUY"))

        // Committee STRUCT seat includes EMAX-17
        val committee = XauCommittee.evaluate(
            EngineSnapshot(emaAdxSignal = emaxBuy, globalSafety = GlobalSafetyCheck(true, null))
        )
        val structSeat = committee.seats.first { it.id == "STRUCT" }
        assertTrue(structSeat.enginesLabel.contains("EMAX-17"))
        assertEquals(DeskVote.BUY, structSeat.vote)
        assertEquals(1, structSeat.buyCount)

        // Adaptive tracker & BackupSerializer support 11th engine
        val updatedWeights = AdaptiveWeightTracker.recordOutcome(AdaptiveWeightTracker.emptyMap(), setOf("EMAX"), 1.5)
        assertEquals(1, updatedWeights["EMAX"]!!.wins)
        assertEquals(11, AdaptiveWeightTracker.ENGINE_IDS.size)
        val encoded = BackupSerializer.encode(BackupPayload(minConfluenceAlerts = 11))
        assertEquals(11, BackupSerializer.decode(encoded)!!.minConfluenceAlerts)
    }

    @Test
    fun backtestIncludesEmax17RowAndEightEngineConsensus() {
        val closes = List(220) { i -> 2650.0 + kotlin.math.sin(i / 8.0) * 18.0 + i * 0.08 }
        val m15 = makeSeries(closes, halfRange = 2.5)
        val report = BacktestEngine.run(
            candlesM15 = m15,
            candlesH1 = emptyList(),
            includePulseV = true,
            minConsensusEngines = 2
        )
        assertEquals(9, report.rows.size)
        assertTrue(report.rows.any { it.engineName == "EMAX-17 V1" })
        assertEquals("Konsensus ≥2/8", report.consensusRowName)
        assertTrue(report.note.contains("EMAX-17"))
    }
}
