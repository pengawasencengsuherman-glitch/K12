package com.example

import com.example.core.AdaptiveWeightTracker
import com.example.core.ApexDirection
import com.example.core.ApexQuantSignal
import com.example.core.BacktestEngine
import com.example.core.Candle
import com.example.core.ChronoFixSignal
import com.example.core.ConfluenceStatus
import com.example.core.DeskVote
import com.example.core.DualEngineConfluence
import com.example.core.EngineSnapshot
import com.example.core.EntropyKalmanSignal
import com.example.core.GlobalSafetyCheck
import com.example.core.MacroEngineSignal
import com.example.core.MarketGuards
import com.example.core.MarketRegime
import com.example.core.MarketSession
import com.example.core.MarketSessionClock
import com.example.core.PlaybookType
import com.example.core.PulseVolSignal
import com.example.core.RelValSpreadSignal
import com.example.core.SignalDirection
import com.example.core.SignalStatus
import com.example.core.SmtDivergenceState
import com.example.core.SpectraQuantSignal
import com.example.core.StratStructSignal
import com.example.core.StressTier
import com.example.core.SystemState
import com.example.core.TradingSignal
import com.example.core.VortexMicroSignal
import com.example.core.XauCommittee
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.sin

class SignalEngineUpgradeV45Test {

    private val ts = 1_766_400_000_000L

    private fun zf(dir: SignalDirection = SignalDirection.BUY) = TradingSignal(
        "ZF-$dir", ts, ts + 900_000L, PlaybookType.A_TREND, dir,
        3500.0, if (dir == SignalDirection.BUY) 3490.0 else 3510.0,
        if (dir == SignalDirection.BUY) 3520.0 else 3480.0,
        if (dir == SignalDirection.BUY) 3530.0 else 3470.0,
        1.9, 2.0, 0.05, 0.5, 4.5, 0.25, 0.7, 0.35,
        MarketRegime.TRENDING, MarketSession.LDN_NY_OVERLAP,
        if (dir == SignalDirection.BUY) "BULLISH" else "BEARISH",
        SmtDivergenceState.NONE, SignalStatus.ACTIVE
    )

    private fun apex(dir: ApexDirection = ApexDirection.BUY, conv: Int = 80) = ApexQuantSignal(
        "APX-$dir", ts, dir, conv, 3500.0, 3490.0, 3520.0, 3530.0, 1.9,
        dir == ApexDirection.BUY, dir == ApexDirection.BUY, 0.4, 0.3, 0.7, 75.0, 0.4,
        emptyList(), "APX", true
    )

    private fun strat(dir: ApexDirection = ApexDirection.BUY, conv: Int = 78) = StratStructSignal(
        "STR-$dir", ts, dir, conv, 3500.0, 3490.0, 3520.0, 3530.0, 1.9,
        "BOS", "BULL", 0.4, 55.0, 48.0, "BULL", emptyList(), "STR", true
    )

    private fun pulse(dir: ApexDirection = ApexDirection.BUY, conv: Int = 76) = PulseVolSignal(
        "PLS-$dir", ts, dir, conv, 3500.0, 3490.0, 3520.0, 3530.0, 1.9,
        "SQZ", "FVG", 0.3, 1.2, "EXP", emptyList(), "PLS", true
    )

    private fun macro(dir: ApexDirection = ApexDirection.BUY, conv: Int = 72) = MacroEngineSignal(
        "MAC-$dir", ts, dir, conv, 1, 1, 0, 0, emptyList(), "MAC online", true, true
    )

    private fun spectra(dir: ApexDirection = ApexDirection.BUY, conv: Int = 74) = SpectraQuantSignal(
        "SPC-$dir", ts, dir, conv, 3500.0, 3490.0, 3520.0, 3530.0, 1.9,
        80.0, 100.0, 0.7, "ABOVE", "M5", emptyList(), "SPC", true
    )

    private fun vortex(dir: ApexDirection = ApexDirection.BUY, conv: Int = 75) = VortexMicroSignal(
        "VTX-$dir", ts, dir, conv, 3500.0, 3490.0, 3520.0, 3530.0, 1.9,
        1.15, true, 60.0, "OB", 3498.0, emptyList(), "VTX", true
    )

    private fun chrono(dir: ApexDirection = ApexDirection.BUY, conv: Int = 75) = ChronoFixSignal(
        "CHR-$dir", ts, dir, conv, 3500.0, 3490.0, 3520.0, 3530.0, 1.9,
        "LDN PM FIX", "SWEEP", "ORB", true, emptyList(), "CHR", true
    )

    private fun relVal(dir: ApexDirection = ApexDirection.BUY, conv: Int = 72) = RelValSpreadSignal(
        "RVL-$dir", ts, dir, conv, 3500.0, 3490.0, 3520.0, 3530.0, 1.9,
        0.4, 0.3, -1.5, 4, emptyList(), "RVL", true
    )

    private fun entropy(dir: ApexDirection = ApexDirection.BUY, conv: Int = 78) = EntropyKalmanSignal(
        "ENT-$dir", ts, dir, conv, 3500.0, 3490.0, 3520.0, 3530.0, 1.9,
        0.65, 0.55, 3.0, 0.5, true, false, "UP", 1.1, 0.2, "PERSISTEN", "ENT", true
    )

    @Test
    fun supermajority_overridesSingleMinorityButVetoesCloseFight() {
        // 9 BUY vs 1 SELL -> MUST pass as CONFLUENCE_BUY with dissentCount = 1 and warning text
        val nineVsOne = DualEngineConfluence.compare(
            mainSignal = zf(SignalDirection.BUY),
            mainHtfBias = "BULLISH",
            companion = apex(ApexDirection.BUY),
            thirdEngine = strat(ApexDirection.BUY),
            fourthEngine = pulse(ApexDirection.BUY),
            fifthEngine = macro(ApexDirection.BUY),
            regime = MarketRegime.TRENDING,
            sixthEngine = spectra(ApexDirection.BUY),
            seventhEngine = vortex(ApexDirection.BUY),
            eighthEngine = chrono(ApexDirection.BUY),
            ninthEngine = relVal(ApexDirection.BUY),
            tenthEngine = entropy(ApexDirection.SELL, conv = 65)
        )
        assertEquals(ConfluenceStatus.CONFLUENCE_BUY, nineVsOne.status)
        assertEquals(9, nineVsOne.agreementCount)
        assertEquals(1, nineVsOne.dissentCount)
        assertTrue(nineVsOne.weightedConfidencePct in 70..95)
        assertTrue(nineVsOne.summary.contains("minoritas lawan ENTROPY-K"))

        // 3 BUY vs 1 SELL -> MUST still trigger hard CONFLICT veto (too small for supermajority)
        val threeVsOne = DualEngineConfluence.compare(
            mainSignal = zf(SignalDirection.BUY),
            mainHtfBias = "BULLISH",
            companion = apex(ApexDirection.BUY),
            thirdEngine = null,
            fourthEngine = pulse(ApexDirection.BUY),
            fifthEngine = macro(ApexDirection.SELL),
            regime = MarketRegime.TRENDING
        )
        assertEquals(ConfluenceStatus.CONFLICT, threeVsOne.status)
        assertEquals(0, threeVsOne.agreementCount)

        // 4 BUY vs 2 SELL -> MUST still trigger hard CONFLICT veto
        val fourVsTwo = DualEngineConfluence.compare(
            mainSignal = zf(SignalDirection.BUY),
            mainHtfBias = "BULLISH",
            companion = apex(ApexDirection.BUY),
            thirdEngine = strat(ApexDirection.BUY),
            fourthEngine = pulse(ApexDirection.BUY),
            fifthEngine = macro(ApexDirection.SELL),
            sixthEngine = spectra(ApexDirection.SELL),
            regime = MarketRegime.TRENDING
        )
        assertEquals(ConfluenceStatus.CONFLICT, fourVsTwo.status)
    }

    @Test
    fun familyCapping_valuesThreeDistinctFamiliesAboveTwoCorrelatedPlusOne() {
        // Group A: APEX + STRAT (both TREND_STRUCT) + MACRO (2 families total)
        val correlated = DualEngineConfluence.compare(
            mainSignal = null,
            mainHtfBias = "NEUTRAL",
            companion = apex(ApexDirection.BUY),
            thirdEngine = strat(ApexDirection.BUY),
            fifthEngine = macro(ApexDirection.BUY),
            regime = MarketRegime.TRANSITION
        )
        // Group B: ZF (STAT_MR) + APEX (TREND_STRUCT) + MACRO (MACRO_RELVAL) (3 families total)
        val orthogonal = DualEngineConfluence.compare(
            mainSignal = zf(SignalDirection.BUY),
            mainHtfBias = "BULLISH",
            companion = apex(ApexDirection.BUY),
            fifthEngine = macro(ApexDirection.BUY),
            regime = MarketRegime.TRANSITION
        )
        assertTrue(
            "3 orthogonal families (${orthogonal.calibratedEdgeScore}) must score strictly higher than 2 families with duplicate pair (${correlated.calibratedEdgeScore})",
            orthogonal.calibratedEdgeScore > correlated.calibratedEdgeScore
        )
        assertEquals(2, correlated.familyCount)
        assertEquals(3, orthogonal.familyCount)
    }

    @Test
    fun xauCommittee_resolvesThreeVsOneInsideStatDeskWhileKeepingCloseFightConflict() {
        val snap = EngineSnapshot(
            activeSignal = zf(SignalDirection.BUY),
            spectraSignal = spectra(ApexDirection.BUY),
            vortexSignal = vortex(ApexDirection.BUY),
            entropySignal = entropy(ApexDirection.SELL),
            globalSafety = GlobalSafetyCheck(true, null)
        )
        val verdict = XauCommittee.evaluate(snap)
        val statSeat = verdict.seats.first { it.id == "STAT" }
        assertEquals(DeskVote.BUY, statSeat.vote)
        assertTrue(statSeat.rationale.contains("1 berbeda arah"))
    }

    @Test
    fun adaptiveWeightTracker_winsorizesOutlierTradeSpike() {
        var extreme = AdaptiveWeightTracker.emptyMap()
        repeat(3) { i ->
            extreme = AdaptiveWeightTracker.recordOutcome(extreme, setOf("APEX"), realizedR = if (i == 0) 12.0 else 0.5)
        }
        var normal = AdaptiveWeightTracker.emptyMap()
        repeat(3) {
            normal = AdaptiveWeightTracker.recordOutcome(normal, setOf("APEX"), realizedR = 1.5)
        }
        val mExtreme = AdaptiveWeightTracker.multipliers(extreme)["APEX"]!!
        val mNormal = AdaptiveWeightTracker.multipliers(normal)["APEX"]!!
        assertTrue("Winsorized outlier ($mExtreme) must equal capped 1.5R average ($mNormal)", mExtreme == mNormal)
        assertTrue(mNormal > 1.0 && mNormal < 1.20)
    }

    @Test
    fun surgicalNyWhipsawAndPrimeOverlap_backtestCoverageImprovement() {
        val nyTz = TimeZone.getTimeZone("America/New_York")
        val baseCal = Calendar.getInstance(nyTz).apply {
            set(2026, Calendar.DECEMBER, 14, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        // Check a full trading day (96 M15 bars): old 07:00-11:00 ET blocked 16 bars/day;
        // surgical 08:15-08:50 & 09:20-09:45 ET should block ~5 bars/day (saving ~11 prime bars/day!).
        var oldBlocked = 0
        var newBlocked = 0
        var primeCount = 0
        for (i in 0 until 96) {
            val t = baseCal.timeInMillis + i * 900_000L
            val hr = MarketSessionClock.nyHourOfDay(t)
            if (hr in 7..10) oldBlocked++
            if (MarketSessionClock.isNyOpenWhipsawWindow(t)) newBlocked++
            if (MarketSessionClock.isPrimeTradingSession(MarketSessionClock.currentSession(t))) primeCount++
        }
        assertEquals(16, oldBlocked)
        assertTrue("Surgical whipsaw blocks far fewer bars ($newBlocked) than legacy 16 bars/day", newBlocked in 4..6)
        assertTrue("Prime sessions include LDN_NY_OVERLAP ($primeCount bars/day)", primeCount >= 35)

        // Verify MarketGuards accepts LDN_NY_OVERLAP at 10:00 ET even with both guards ON
        val ny1000 = Calendar.getInstance(nyTz).apply {
            set(2026, Calendar.DECEMBER, 16, 10, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val check = MarketGuards.evaluateGlobalAlertSafety(
            session = MarketSession.LDN_NY_OVERLAP,
            minutesToHighImpactNews = null,
            spreadPrice = 0.25,
            atrM5 = 3.0,
            systemState = SystemState.ACTIVE,
            stressTier = StressTier.NORMAL,
            refEntryPrice = 3500.0,
            refStopLoss = 3485.0,
            minSlPct = 0.27,
            onlyPrimeSessions = true,
            epochMs = ny1000,
            blockNyOpenWhipsaw = true
        )
        assertTrue(check.isSafeForConfluenceAlert)
        assertFalse(MarketSessionClock.isNyOpenWhipsawWindow(ny1000))

        // Backtest smoke check comparing blocked bars under new surgical window
        val m15 = (0 until 240).map { i ->
            val drift = i * 0.25 + sin(i * 0.3) * 3.5
            val o = 3500.0 + drift
            val c = o + if (i % 3 == 0) -1.1 else 1.5
            Candle(baseCal.timeInMillis + i * 900_000L, o, maxOf(o, c) + 2.0, minOf(o, c) - 2.0, c, 250.0)
        }
        val h1 = (0 until 80).map { i ->
            val o = 3500.0 + i * 0.9
            val c = o + 1.1
            Candle(baseCal.timeInMillis + i * 3_600_000L, o, c + 3.0, o - 2.0, c, 900.0)
        }
        val report = BacktestEngine.run(
            candlesM15 = m15,
            candlesH1 = h1,
            onlyPrimeSessions = true,
            blockNyOpenWhipsaw = true
        )
        assertTrue("Expected < 20 skipped spike bars across 2.5 days, got ${report.nyOpenSkippedBars}", report.nyOpenSkippedBars in 1..19)
    }
}
