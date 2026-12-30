package com.example

import com.example.core.ApexDirection
import com.example.core.ApexQuantEngine
import com.example.core.ApexQuantSignal
import com.example.core.Candle
import com.example.core.ChronoFixEngine
import com.example.core.DeskVote
import com.example.core.EngineConfig
import com.example.core.EngineSnapshot
import com.example.core.FeedSource
import com.example.core.GlobalSafetyCheck
import com.example.core.IndicatorSnapshot
import com.example.core.Indicators
import com.example.core.LiveQuote
import com.example.core.MacroIntermarketEngine
import com.example.core.MacroSnapshot
import com.example.core.MarketGuards
import com.example.core.MarketRegime
import com.example.core.MarketSession
import com.example.core.MarketSessionClock
import com.example.core.MomentumState
import com.example.core.OrthogonalEngineSignal
import com.example.core.OrthogonalQuantEngines
import com.example.core.PulseVolSignal
import com.example.core.RelValSpreadEngine
import com.example.core.SmtDivergenceState
import com.example.core.SpectraQuantEngine
import com.example.core.StratStructSignal
import com.example.core.StressMetrics
import com.example.core.StressTier
import com.example.core.XauCommittee
import com.example.core.ZfCoreEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class Fase3SignalLogicAuditTest {

    private fun utcMs(year: Int, monthZeroBased: Int, day: Int, hour: Int, min: Int): Long =
        Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            set(year, monthZeroBased, day, hour, min, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    private fun liveQuote(mid: Double, ts: Long, spread: Double = 0.4): LiveQuote = LiveQuote(
        bid = mid - spread / 2.0,
        ask = mid + spread / 2.0,
        mid = mid,
        spreadPrice = spread,
        quoteTimestampMs = ts,
        receivedAtMs = ts,
        source = FeedSource.SWISSQUOTE_BBO
    )

    private fun m15Bars(startTs: Long, count: Int, base: Double = 3200.0, step: Double = 0.8): List<Candle> {
        val out = ArrayList<Candle>(count)
        var p = base
        for (i in 0 until count) {
            val open = p
            val close = p + step
            out.add(
                Candle(
                    timestampMs = startTs + i * 15L * 60_000L,
                    open = open,
                    high = maxOf(open, close) + 1.2,
                    low = minOf(open, close) - 1.2,
                    close = close,
                    volume = 100.0
                )
            )
            p = close
        }
        return out
    }

    @Test
    fun indicators_nanInputDoesNotPoisonSubsequentEmaOrAtr() {
        val values = listOf(100.0, 101.0, Double.NaN, 103.0, 104.0, 105.0)
        val ema = Indicators.emaSeries(values, 3)
        assertTrue("emaSeries must not stay poisoned by NaN: $ema", ema.all { it.isFinite() })
        assertTrue("emaLast must stay finite on NaN spike", Indicators.emaLast(values, 3).isFinite())

        val start = utcMs(2026, Calendar.JUNE, 3, 0, 0)
        val bars = m15Bars(start, 20).toMutableList()
        bars[10] = bars[10].copy(high = Double.NaN, low = 3200.0, close = Double.NaN)
        val atr = Indicators.wilderAtr(bars, 14)
        assertTrue("wilderAtr must remain finite despite a corrupt bar, got $atr", atr.isFinite() && atr > 0.0)
    }

    @Test
    fun zfCore_nanSlippageOrCostCannotBypassMinNetRrGate() {
        // Construct a clean Playbook A trend continuation candle
        val nowMs = utcMs(2026, Calendar.JUNE, 3, 13, 15) // Wed 09:15 EDT (LDN-NY Overlap)
        val bars = m15Bars(nowMs - 40L * 15L * 60_000L, 40, base = 3200.0, step = 0.6).toMutableList()
        val last = bars.last()
        bars[bars.lastIndex] = last.copy(
            open = 3222.0,
            low = 3220.5,
            high = 3226.5,
            close = 3225.5
        )
        val quote = liveQuote(3225.5, nowMs)
        val indicators = IndicatorSnapshot(
            pAnchorVwap = 3222.0,
            atrM5 = 3.0,
            atrM15 = 3.0,
            adx14 = 28.0,
            er14 = 0.55,
            rsi14 = 58.0,
            bbUpper = 3230.0,
            bbMid = 3222.0,
            bbLower = 3214.0,
            ema50Htf = 3218.0,
            ema200Htf = 3200.0,
            htfBias = "BULLISH",
            medianSpreadSameHour = 0.4,
            medianVolumeSameHour = 100.0,
            currentVolumeM15 = 110.0,
            zDriftHistory90thRanging = Double.NaN
        )
        val stress = StressMetrics(
            zDrift = 0.5,
            vRatio = 1.1,
            sRaw = 1.0,
            sNorm = 0.2,
            stressImpulse = 0.0,
            p50 = 1.0,
            p80 = 1.5,
            p90 = 2.0,
            p95 = 2.5,
            tier = StressTier.NORMAL,
            historyCount = 100
        )
        val momentum = MomentumState(0.1, 0.2, -0.05, false, 1)
        val gate = ZfCoreEngine.evaluateExecutionGate(
            spreadPrice = 0.4,
            atrM5 = 3.0,
            medianSpreadSameHour = 0.4,
            session = MarketSession.LDN_NY_OVERLAP,
            minutesToHighImpactNews = 120.0,
            staleTickSec = 1.0,
            ntpDriftMs = 0L,
            stress = stress,
            isWarmup = false
        )
        val badConfig = EngineConfig(slippageBufferUsd = Double.NaN)
        val res = ZfCoreEngine.evaluatePlaybooksWithReason(
            nowMs = nowMs,
            quote = quote,
            candlesM15 = bars,
            indicators = indicators,
            stress = stress,
            momentum = momentum,
            regime = MarketRegime.TRENDING,
            session = MarketSession.LDN_NY_OVERLAP,
            smt = SmtDivergenceState.NONE,
            gate = gate,
            config = badConfig
        )
        assertNull("NaN slippage/netRr MUST be blocked by buildVerifiedSignal", res.signal)

        // Also check NaN minutesToHighImpactNews in execution gate
        val gateNanNews = ZfCoreEngine.evaluateExecutionGate(
            spreadPrice = 0.4,
            atrM5 = 3.0,
            medianSpreadSameHour = 0.4,
            session = MarketSession.LDN_NY_OVERLAP,
            minutesToHighImpactNews = Double.NaN,
            staleTickSec = 1.0,
            ntpDriftMs = 0L,
            stress = stress,
            isWarmup = false,
            calendarStatus = MarketGuards.CalendarStatus.FRESH
        )
        assertFalse("NaN minutesToHighImpactNews must fail-closed", gateNanNews.passed)
    }

    @Test
    fun xauCommittee_doesNotDoubleCountV1AndV2SameEngineVotes() {
        val ts = utcMs(2026, Calendar.JUNE, 3, 13, 0)
        val apexSell = ApexQuantSignal(
            idempotencyKey = "APX-1", timestampMs = ts, direction = ApexDirection.SELL,
            convictionPct = 80, entryPrice = 3200.0, stopLoss = 3206.0, tp1Price = 3189.0, tp2Price = 3182.0,
            netRr = 1.7, supertrendM15Bull = false, supertrendH1Bull = false,
            hmaSlope = -0.3, linRegSlope = -0.2, linRegR2 = 0.7,
            donchianPosPct = 20.0, clvOrderflowImbalance = -0.4,
            factors = emptyList(), summary = "SELL", isActionable = true
        )
        val stratBuy = StratStructSignal(
            idempotencyKey = "STR-1", timestampMs = ts, direction = ApexDirection.BUY,
            convictionPct = 78, entryPrice = 3200.0, stopLoss = 3194.0, tp1Price = 3211.0, tp2Price = 3218.0,
            netRr = 1.7, structureState = "BOS BULL", ichimokuState = "ABOVE",
            macdHistogram = 0.4, stochK = 62.0, stochD = 54.0, h1StructureState = "BULL",
            factors = emptyList(), summary = "BUY", isActionable = true
        )
        val pulseBuy = PulseVolSignal(
            idempotencyKey = "PLS-1", timestampMs = ts, direction = ApexDirection.BUY,
            convictionPct = 76, entryPrice = 3200.0, stopLoss = 3194.0, tp1Price = 3211.0, tp2Price = 3218.0,
            netRr = 1.7, squeezeState = "FIRE UP", fvgState = "BULL",
            rocPct = 0.35, impulseRatio = 0.65, h1ExpansionState = "EXP UP",
            factors = emptyList(), summary = "BUY", isActionable = true
        )
        val stratV2Buy = OrthogonalEngineSignal(
            engineName = OrthogonalQuantEngines.NAME_STRAT_X,
            tactic = "BOS", timestampMs = ts, direction = ApexDirection.BUY,
            entryPrice = 3200.0, stopLoss = 3192.0, tp1Price = 3216.0, tp2Price = 3225.0,
            riskUsd = 8.0, netRr = 1.8, readout = "H1 BUY", isActionable = true
        )
        val pulseV2Buy = OrthogonalEngineSignal(
            engineName = OrthogonalQuantEngines.NAME_PULSE_V,
            tactic = "SQZ", timestampMs = ts, direction = ApexDirection.BUY,
            entryPrice = 3200.0, stopLoss = 3192.0, tp1Price = 3216.0, tp2Price = 3225.0,
            riskUsd = 8.0, netRr = 1.8, readout = "H1 BUY", isActionable = true
        )
        val snap = EngineSnapshot(
            apexSignal = apexSell,
            stratSignal = stratBuy,
            pulseSignal = pulseBuy,
            orthogonalV2Signals = listOf(stratV2Buy, pulseV2Buy),
            globalSafety = GlobalSafetyCheck(true, null)
        )
        val verdict = XauCommittee.evaluate(snap)
        val structSeat = verdict.seats.first { it.id == "STRUCT" }
        assertEquals("STRAT-X V1+V2 and PULSE-V V1+V2 must count as 2 logical BUY votes, not 4", 2, structSeat.buyCount)
        assertEquals("2 distinct BUY vs 1 distinct SELL inside STRUCT must be CONFLICT", DeskVote.CONFLICT, structSeat.vote)
    }

    @Test
    fun relValAndMacro_abstainOnStaleDxyOrFutureTimestamps() {
        val nowMs = utcMs(2026, Calendar.JUNE, 3, 14, 0)
        val xauBars = m15Bars(nowMs - 40L * 15L * 60_000L, 40, base = 3200.0, step = 0.4)
        // DXY candles frozen 3 hours earlier (matching older XAU buckets so bucket intersection is non-empty!)
        val staleDxyBars = m15Bars(nowMs - 52L * 15L * 60_000L, 40, base = 104.0, step = -0.05)
        val macroWithFreshMetaButStaleDxy = MacroSnapshot(
            dxyPrice = 102.0, dxyChangePct = -0.4,
            dxyCandles = staleDxyBars,
            xagPrice = 34.0, xagChangePct = 0.8,
            us10yYield = 4.2, us10yChangePct = -0.5,
            smtDivergence = SmtDivergenceState.NONE,
            updatedAtMs = nowMs - 2L * 60_000L
        )
        val quote = liveQuote(3216.0, nowMs)
        val relVal = RelValSpreadEngine.evaluate(nowMs, quote, xauBars, macroWithFreshMetaButStaleDxy)
        val alphaFactor = relVal.factors.first { it.id == "dxy_alpha" }
        assertEquals("Stale DXY candles (>45m old) must abstain residual alpha", 0, alphaFactor.vote)
        assertTrue(
            "Expected abstain/stale readout, got: ${alphaFactor.readout}",
            alphaFactor.readout.contains("usang", ignoreCase = true) || alphaFactor.readout.contains("abstain", ignoreCase = true)
        )

        val futureMacro = macroWithFreshMetaButStaleDxy.copy(updatedAtMs = nowMs + 60L * 60_000L)
        val macroSig = MacroIntermarketEngine.evaluate(nowMs, futureMacro, quote, atrM5 = 3.0, session = MarketSession.LDN_NY_OVERLAP)
        assertFalse("Future macro.updatedAtMs must be treated as stale/invalid", macroSig.isActionable)
    }

    @Test
    fun swapDays_usesActual1700EtRolloverCrossingNotUtcMidnight() {
        // 2026-06-03 is Wednesday (EDT = UTC-4, so 17:00 ET = 21:00 UTC)
        val wed2230Utc = utcMs(2026, Calendar.JUNE, 3, 22, 30) // 18:30 EDT (AFTER Wed rollover)
        val thu0100Utc = utcMs(2026, Calendar.JUNE, 4, 1, 0)   // 21:00 EDT (BEFORE Thu rollover)
        assertEquals(
            "Opening after Wed 17:00 ET rollover and closing before Thu 17:00 ET must incur 0 swap",
            0,
            MarketSessionClock.computeSwapDaysWithTripleWednesday(wed2230Utc, thu0100Utc)
        )

        val wed2000Utc = utcMs(2026, Calendar.JUNE, 3, 20, 0)  // 16:00 EDT (BEFORE Wed rollover)
        val wed2330Utc = utcMs(2026, Calendar.JUNE, 3, 23, 30) // 19:30 EDT (AFTER Wed rollover)
        assertEquals(
            "Crossing Wed 17:00 ET rollover intraday UTC must incur 3x Wednesday swap",
            3,
            MarketSessionClock.computeSwapDaysWithTripleWednesday(wed2000Utc, wed2330Utc)
        )
    }

    @Test
    fun chronoFix_usesDstAwareAsianSessionNotHardcodedUtc00To06() {
        // During EDT (June 2026), Asian session 19:00-01:59 ET = 23:00-05:59 UTC.
        // Provide 4 bars inside 23:00..23:45 UTC (inside ET Asia, outside UTC 00..06) and NO bars in UTC 00..06.
        val startAsiaEt = utcMs(2026, Calendar.JUNE, 2, 23, 0) // Tue 19:00 EDT
        val bars = ArrayList<Candle>()
        for (i in 0 until 20) {
            val ts = utcMs(2026, Calendar.JUNE, 2, 18, 0) + i * 15L * 60_000L // 18:00..22:45 UTC (NOT Asian)
            bars.add(Candle(ts, 3200.0, 3201.0, 3199.0, 3200.0, 100.0))
        }
        for (i in 0 until 4) {
            val ts = startAsiaEt + i * 15L * 60_000L // 23:00..23:45 UTC (19:00..19:45 EDT = INSIDE ET Asian session)
            bars.add(Candle(ts, 3200.0, 3212.0, 3188.0, 3202.0, 120.0))
        }
        for (i in 0 until 10) {
            val ts = utcMs(2026, Calendar.JUNE, 3, 7, 0) + i * 15L * 60_000L // 07:00..09:15 UTC (London)
            bars.add(Candle(ts, 3205.0, 3208.0, 3202.0, 3206.0, 120.0))
        }
        val nowMs = utcMs(2026, Calendar.JUNE, 3, 9, 30)
        val quote = liveQuote(3206.0, nowMs)
        val sig = ChronoFixEngine.evaluate(nowMs, quote, bars, asianHigh = 0.0, asianLow = 0.0)
        assertNotNull(sig)
        val asiaFactor = sig!!.factors.first { it.id == "asia_sweep" }
        assertFalse(
            "ET-aware Asian session (23:00-23:45 UTC = 19:00-19:45 EDT) must yield >=4 bars, got: ${asiaFactor.readout}",
            asiaFactor.readout.contains("belum", ignoreCase = true) ||
                asiaFactor.readout.contains("tidak tersedia", ignoreCase = true) ||
                asiaFactor.readout.contains("kosong", ignoreCase = true)
        )
    }

    @Test
    fun spectraQuant_rejectsStale35MinuteM5Bars() {
        val nowMs = utcMs(2026, Calendar.JUNE, 3, 14, 0)
        val m15 = m15Bars(nowMs - 40L * 15L * 60_000L, 40, base = 3200.0, step = 0.7)
        val h1 = (0 until 24).map { idx ->
            val p = 3190.0 + idx * 1.0
            Candle(nowMs - (24 - idx) * 60L * 60_000L, p, p + 2.0, p - 1.0, p + 1.0, 150.0)
        }
        // Build 30 strongly bullish M5 bars ending 35 minutes BEFORE nowMs (stale!)
        val staleEnd = nowMs - 35L * 60_000L
        val m5Stale = (0 until 30).map { i ->
            val ts = staleEnd - (29 - i) * 5L * 60_000L
            Candle(ts, 3200.0 + i * 0.5, 3201.0 + i * 0.5, 3199.5 + i * 0.5, 3200.6 + i * 0.5, 80.0)
        }
        val quote = liveQuote(3228.0, nowMs)
        val sig = SpectraQuantEngine.evaluate(nowMs, quote, m15, h1, candlesM5 = m5Stale)
        assertNotNull(sig)
        assertFalse(
            "35-min-old M5 bars must NOT be reported as fresh M5 timing, got state=${sig!!.m5MicroState}",
            sig.m5MicroState.startsWith("M5 ")
        )
    }

    @Test
    fun apexQuant_nanExtraCostProducesFiniteNetRrAndIsNotActionable() {
        val nowMs = utcMs(2026, Calendar.JUNE, 3, 14, 0)
        val m15 = m15Bars(nowMs - 40L * 15L * 60_000L, 40, base = 3200.0, step = 0.8)
        val h1 = (0 until 25).map { i ->
            val p = 3180.0 + i * 2.0
            Candle(nowMs - (25 - i) * 60L * 60_000L, p, p + 3.0, p - 1.0, p + 1.8, 200.0)
        }
        val quote = liveQuote(3232.0, nowMs)
        val sig = ApexQuantEngine.evaluate(nowMs, quote, m15, h1, extraCostPerOzUsd = Double.NaN)
        assertNotNull(sig)
        assertTrue("netRr must be finite when extraCostPerOzUsd is NaN, got ${sig!!.netRr}", sig.netRr.isFinite())
        assertFalse("ApexQuant must fail-closed (not actionable) when extraCostPerOzUsd is NaN", sig.isActionable)
    }
}
