package com.example

import com.example.aurum.domain.MonteCarloParams
import com.example.aurum.domain.MonteCarloSimulator
import com.example.core.ApexDirection
import com.example.core.ApexQuantEngine
import com.example.core.BasisCalibrator
import com.example.core.Candle
import com.example.core.ChronoFixEngine
import com.example.core.DualEngineConfluence
import com.example.core.EngineSnapshot
import com.example.core.FeedSource
import com.example.core.LiveQuote
import com.example.core.MarketRegime
import com.example.core.MarketSession
import com.example.core.PulseVolEngine
import com.example.core.SpectraQuantEngine
import com.example.core.StratStructEngine
import com.example.core.ZfCoreEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveReadinessSweepTest {

    private fun buildTrendCandles(count: Int, startPrice: Double, step: Double, startTs: Long = 1_700_000_000_000L): List<Candle> {
        var price = startPrice
        return (0 until count).map { i ->
            val open = price
            val close = price + step
            val high = maxOf(open, close) + 0.6
            val low = minOf(open, close) - 0.3
            price = close
            Candle(startTs + i * 900_000L, open, high, low, close, volume = 140.0 + i)
        }
    }

    @Test
    fun stratStructEngine_ichimokuUsesShiftedCloudWhen52PlusBars() {
        // First 34 bars (t-59..t-26) flat around 2600 -> shifted cloud sits around 2600.
        // Next 26 bars (t-25..t) rally sharply to 2652 -> unshifted cloud would sit near 2626..2652,
        // whereas shifted 26-bar cloud is far below at 2600 so price is solidly above cloud.
        val ts0 = 1_700_000_000_000L
        val candles = (0 until 60).map { i ->
            val p = if (i < 34) 2600.0 + (i % 2) * 0.2 else 2600.0 + (i - 33) * 2.0
            Candle(ts0 + i * 900_000L, p - 0.2, p + 0.5, p - 0.5, p, volume = 150.0)
        }
        val h1 = buildTrendCandles(28, 2580.0, 2.5, ts0)
        // Put final candle close right inside a pullback to 2628 (below unshifted TK/cloud midpoint ~2635,
        // yet FAR ABOVE shifted cloud at ~2600)
        val modified = candles.dropLast(1) + candles.last().copy(open = 2627.0, high = 2630.0, low = 2625.0, close = 2628.0)
        val quote = LiveQuote(2628.0, 2628.25, quoteTimestampMs = modified.last().timestampMs, receivedAtMs = modified.last().timestampMs, source = FeedSource.SWISSQUOTE_BBO)
        val sig = StratStructEngine.evaluate(modified.last().timestampMs, quote, modified, h1)
        assertNotNull(sig)
        // At 2628, tenkan > kijun AND price 2628 >= shifted cloud (~2600) => BULLISH / TK↑ & Atas Awan
        assertEquals("Expected BULLISH above shifted cloud, got: ${sig!!.ichimokuState}", "BULLISH", sig.ichimokuState)
        assertTrue(
            "Expected factor readout 'Atas Awan', got: ${sig.factors.map { it.readout }}",
            sig.factors.any { it.readout.contains("Atas Awan") }
        )
    }

    @Test
    fun monteCarlo_inputsAlreadyNetDoesNotDoubleDeductBaseCost() {
        val grossStress = ZfCoreEngine.runMonteCarloSimulation(
            winRatePct = 46.0,
            avgRewardR = 1.60,
            riskPerTradePct = 0.75,
            costDragR = 0.10,
            tradesPerRun = 100,
            iterations = 500,
            seed = 99L,
            inputsAlreadyNet = false,
        )
        val netStress = ZfCoreEngine.runMonteCarloSimulation(
            winRatePct = 46.0,
            avgRewardR = 1.60,
            riskPerTradePct = 0.75,
            costDragR = 0.10,
            tradesPerRun = 100,
            iterations = 500,
            seed = 99L,
            inputsAlreadyNet = true,
        )
        assertTrue(
            "Net-input stress (${netStress.profitFactor2xCost}) must be higher than gross-input 2x cost (${grossStress.profitFactor2xCost})",
            netStress.profitFactor2xCost > grossStress.profitFactor2xCost
        )
    }

    @Test
    fun aurumMonteCarlo_empiricalAlreadyNetDoesNotDeductExtraSlippageAt1x() {
        val pool = List(20) { if (it % 2 == 0) 1.50 else -1.00 } // exact mean = +0.25R
        val res = MonteCarloSimulator.run(
            params = MonteCarloParams(
                slippageMultiplier = 1.0,
                topNRemoved = 0,
                numTrades = 40,
                simulations = 60,
                seed = 7,
            ),
            empiricalRPool = pool,
            empiricalAlreadyNet = true,
        )
        assertEquals(0.25, res.expectancyR, 1e-6)
    }

    @Test
    fun scoreStrings_doNotDisplayPercentOnConvictionOrSummary() {
        val m15 = buildTrendCandles(60, 2900.0, 1.3, 1_735_046_400_000L) // prime window
        val h1 = buildTrendCandles(28, 2880.0, 2.2, 1_735_046_400_000L)
        val m5 = buildTrendCandles(40, 2950.0, 0.5, 1_735_046_400_000L)
        val ts = m15.last().timestampMs
        val quote = LiveQuote(m15.last().close, m15.last().close + 0.25, quoteTimestampMs = ts, receivedAtMs = ts, source = FeedSource.SWISSQUOTE_BBO)

        val apex = ApexQuantEngine.evaluate(ts, quote, m15, h1)!!
        val strat = StratStructEngine.evaluate(ts, quote, m15, h1)!!
        val pulse = PulseVolEngine.evaluate(ts, quote, m15, h1)!!
        val spectra = SpectraQuantEngine.evaluate(ts, quote, m15, h1, m5)!!
        val chrono = ChronoFixEngine.evaluate(ts, quote, m15)!!

        assertFalse("STRAT-X summary must not use '%': ${strat.summary}", strat.summary.contains("${strat.convictionPct}%"))
        assertFalse("PULSE-V summary must not use '%': ${pulse.summary}", pulse.summary.contains("${pulse.convictionPct}%"))
        assertFalse("SPECTRA-Z summary must not use '%': ${spectra.summary}", spectra.summary.contains("${spectra.convictionPct}%"))
        assertFalse("CHRONO-F summary must not use '%': ${chrono.summary}", chrono.summary.contains("${chrono.convictionPct}%"))

        val conf = DualEngineConfluence.compare(
            mainSignal = null,
            mainHtfBias = "BULLISH",
            companion = apex,
            thirdEngine = strat,
            fourthEngine = pulse,
            sixthEngine = spectra,
            eighthEngine = chrono,
        )
        assertFalse("companionLabel must not use '%': ${conf.companionLabel}", conf.companionLabel.contains("%"))
        assertFalse("stratLabel must not use '%': ${conf.stratLabel}", conf.stratLabel.contains("%"))
        assertFalse("pulseLabel must not use '%': ${conf.pulseLabel}", conf.pulseLabel.contains("%"))
        assertFalse("spectraLabel must not use '%': ${conf.spectraLabel}", conf.spectraLabel.contains("%"))
        assertFalse("chronoLabel must not use '%': ${conf.chronoLabel}", conf.chronoLabel.contains("%"))

        val card = BasisCalibrator.buildSimpleVerdict(
            EngineSnapshot(
                quote = quote,
                candlesM15 = m15,
                candlesH1 = h1,
                apexSignal = apex,
                stratSignal = strat,
                pulseSignal = pulse,
                spectraSignal = spectra,
                chronoSignal = chrono,
                confluence = conf,
                regime = MarketRegime.TRENDING,
                session = MarketSession.LDN_NY_OVERLAP,
            )
        )
        assertFalse("BasisCalibrator checklist must not attach '%' to engine scores: ${card.checklistSummary}", Regex("[A-Z]{3}:\\d+%").containsMatchIn(card.checklistSummary))
    }

    @Test
    fun apexQuantEngine_convictionIsStrictlyBoundedByWeightedFactors() {
        val m15 = buildTrendCandles(40, 2900.0, 1.2)
        val h1 = buildTrendCandles(30, 2880.0, 2.0)
        // Flip last 2 bars down so not all factors vote BUY -> exposes any +8 r2Bonus inflation
        val modified = m15.dropLast(2) + listOf(
            m15[m15.size - 2].copy(open = 2948.0, high = 2948.5, low = 2942.0, close = 2942.5, volume = 300.0),
            m15.last().copy(open = 2942.5, high = 2943.0, low = 2939.0, close = 2939.5, volume = 320.0),
        )
        val quote = LiveQuote(2939.5, 2939.75, quoteTimestampMs = modified.last().timestampMs, receivedAtMs = modified.last().timestampMs, source = FeedSource.SWISSQUOTE_BBO)
        val sig = ApexQuantEngine.evaluate(modified.last().timestampMs, quote, modified, h1)!!
        val totalWeight = sig.factors.sumOf { it.weight }
        val expected = ((kotlin.math.abs(sig.factors.sumOf { it.vote * it.weight } / totalWeight)) * 100.0)
        assertEquals("convictionPct must equal weighted factor score without r2Bonus double-count", kotlin.math.round(expected).toInt().coerceIn(0, 100), sig.convictionPct)
    }
}
