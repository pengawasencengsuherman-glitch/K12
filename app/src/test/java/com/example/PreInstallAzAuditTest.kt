package com.example

import com.example.core.AdaptiveWeightTracker
import com.example.core.ApexDirection
import com.example.core.ApexQuantSignal
import com.example.core.BacktestEngine
import com.example.core.BasisCalibrator
import com.example.core.Candle
import com.example.core.ConfluenceStatus
import com.example.core.DualEngineComparison
import com.example.core.EngineConfig
import com.example.core.EnginePerfStat
import com.example.core.EngineSnapshot
import com.example.core.FeedSource
import com.example.core.LiveQuote
import com.example.core.QuickLotCalculator
import com.example.core.SignalDirection
import com.example.core.StratStructSignal
import com.example.core.StressTier
import com.example.core.ZfCoreEngine
import com.example.service.ZuhriSignalService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Targeted regression tests for the pre-install A-to-Z precision, calibration, NaN-safety,
 * and 24/5 runtime hardening audit fixes.
 */
class PreInstallAzAuditTest {

    @Test
    fun zfStressMetrics_nonFiniteSRawWithShortHistory_staysFiniteAndFractures() {
        val withEmpty = ZfCoreEngine.computeStressMetrics(
            pMarket = 2900.0,
            pAnchor = 2895.0,
            atrSetup = Double.NaN,
            vTick = 100.0,
            vMedianSameHour = 100.0,
            sRawHistory = emptyList(),
            recentSRawSeries = listOf(0.5, Double.NaN, 0.8)
        )
        assertTrue(withEmpty.p50.isFinite())
        assertTrue(withEmpty.p80.isFinite())
        assertTrue(withEmpty.p90.isFinite())
        assertTrue(withEmpty.p95.isFinite())
        assertEquals(0.9999, withEmpty.sNorm, 1e-9)
        assertEquals(StressTier.FRACTURE, withEmpty.tier)

        val withShortHistory = ZfCoreEngine.computeStressMetrics(
            pMarket = 2900.0,
            pAnchor = 2895.0,
            atrSetup = 0.0,
            vTick = 100.0,
            vMedianSameHour = 100.0,
            sRawHistory = listOf(0.4, 0.6, 0.9, 1.2, 1.5),
            recentSRawSeries = listOf(0.6, 1.2)
        )
        assertTrue(withShortHistory.p50.isFinite())
        assertTrue(withShortHistory.p80.isFinite())
        assertTrue(withShortHistory.p90.isFinite())
        assertTrue(withShortHistory.p95.isFinite())
        assertEquals(0.9999, withShortHistory.sNorm, 1e-9)
        assertEquals(StressTier.FRACTURE, withShortHistory.tier)
        assertTrue(withShortHistory.p95 >= withShortHistory.p50)
    }

    @Test
    fun quickLotCalculator_nonFiniteCommission_doesNotPropagateNaN() {
        val baseCfg = EngineConfig(
            baseRiskPct = 0.50,
            consecutiveLosses = 0,
            slippageBufferUsd = 0.20,
            commissionRtPerLot = Double.NaN,
            contractSizeOz = 100.0,
            lotStep = 0.01,
            minLot = 0.01
        )
        val nanPreview = QuickLotCalculator.compute(
            equityUsd = 10_000.0,
            entryPrice = 2900.0,
            stopLoss = 2895.0,
            config = baseCfg,
            spreadUsd = 0.25
        )
        assertTrue(nanPreview.isValid)
        assertTrue(nanPreview.lots.isFinite())
        assertTrue(nanPreview.estCostUsdPerLot.isFinite())
        assertEquals(45.0, nanPreview.estCostUsdPerLot, 1e-6)

        val infPreview = QuickLotCalculator.compute(
            equityUsd = 10_000.0,
            entryPrice = 2900.0,
            stopLoss = 2895.0,
            config = baseCfg.copy(commissionRtPerLot = Double.POSITIVE_INFINITY),
            spreadUsd = 0.25
        )
        assertTrue(infPreview.isValid)
        assertEquals(nanPreview.lots, infPreview.lots, 1e-9)
    }

    @Test
    fun buildSimpleVerdict_consensusNetRr_deductsSpreadSlippageAndCommission() {
        val apex = ApexQuantSignal(
            idempotencyKey = "APEX-1",
            timestampMs = 1_000L,
            direction = ApexDirection.BUY,
            convictionPct = 82,
            entryPrice = 2900.0,
            stopLoss = 2895.0,
            tp1Price = 2910.0,
            tp2Price = 2916.0,
            netRr = 1.9,
            supertrendM15Bull = true,
            supertrendH1Bull = true,
            hmaSlope = 0.4,
            linRegSlope = 0.3,
            linRegR2 = 0.75,
            donchianPosPct = 70.0,
            clvOrderflowImbalance = 0.3,
            factors = emptyList(),
            summary = "Bullish",
            isActionable = true
        )
        val strat = StratStructSignal(
            idempotencyKey = "STRAT-1",
            timestampMs = 1_000L,
            direction = ApexDirection.BUY,
            convictionPct = 80,
            entryPrice = 2900.0,
            stopLoss = 2895.0,
            tp1Price = 2910.0,
            tp2Price = 2916.0,
            netRr = 1.9,
            structureState = "BOS_UP",
            ichimokuState = "BULL",
            macdHistogram = 0.5,
            stochK = 65.0,
            stochD = 55.0,
            h1StructureState = "BULL",
            factors = emptyList(),
            summary = "Bullish",
            isActionable = true
        )
        val snap = EngineSnapshot(
            quote = LiveQuote(
                bid = 2899.85,
                ask = 2900.0,
                mid = 2899.925,
                spreadPrice = 0.15,
                quoteTimestampMs = 1_000L,
                receivedAtMs = 1_000L,
                source = FeedSource.SWISSQUOTE_BBO
            ),
            apexSignal = apex,
            stratSignal = strat,
            confluence = DualEngineComparison(
                status = ConfluenceStatus.CONFLUENCE_BUY,
                direction = SignalDirection.BUY,
                pairIdempotencyKey = "PAIR-2",
                mainLabel = "NETRAL",
                companionLabel = "BUY",
                stratLabel = "BUY",
                agreementCount = 2,
                totalEngines = 11,
                summary = "Searah"
            )
        )
        val cfg = EngineConfig(
            slippageBufferUsd = 0.25,
            commissionRtPerLot = 10.0,
            contractSizeOz = 100.0
        )
        val card = BasisCalibrator.buildSimpleVerdict(snap, cfg)
        // totalCost = spread (0.15) + slippage (0.25) + commission/oz (10/100 = 0.10) = 0.50
        // tp1Dist = 10.0, slDist = 5.0 -> netRr = (10.0 - 0.50) / (5.0 + 0.50) = 9.5 / 5.5
        val expectedNetRr = 9.5 / 5.5
        assertEquals(expectedNetRr, card.netRr!!, 1e-6)

        val nanContractCard = BasisCalibrator.buildSimpleVerdict(snap, cfg.copy(contractSizeOz = Double.NaN))
        assertTrue(nanContractCard.netRr!!.isFinite())
        assertEquals(expectedNetRr, nanContractCard.netRr!!, 1e-6)
    }

    @Test
    fun adaptiveWeightTracker_nonFiniteSoloWeight_usesSafeDefault() {
        val conf = mapOf("APEX" to EnginePerfStat(wins = 2, losses = 1, netR = 2.0))
        val solo = mapOf("APEX" to EnginePerfStat(wins = 5, losses = 0, netR = 5.0))
        val blended = AdaptiveWeightTracker.blendForWeighting(conf, solo, soloWeight = Double.NaN)
        val apex = blended.getValue("APEX")
        // Default soloWeight = 0.60 -> wins = 2 + round(3.0) = 5, netR = 2.0 + 3.0 = 5.0
        assertEquals(5, apex.wins)
        assertEquals(5.0, apex.netR, 1e-9)
    }

    @Test
    fun backtestEngine_sanitizesNonFiniteDailySwapInReport() {
        val baseTs = 1_764_770_400_000L
        val candles = List(70) { i ->
            val p = 2900.0 + i * 0.1
            Candle(
                timestampMs = baseTs + i * 15L * 60_000L,
                open = p,
                high = p + 1.0,
                low = p - 1.0,
                close = p + 0.05,
                volume = 100.0
            )
        }
        val (report, _, _) = BacktestEngine.runLegacyWithSplits(
            candlesM15 = candles,
            candlesH1 = emptyList(),
            dailySwapUsdPerOz = Double.NaN
        )
        assertTrue(report.dailySwapUsdPerOz.isFinite())
        assertEquals(0.0, report.dailySwapUsdPerOz, 1e-9)
    }

    @Test
    fun wakeLockTimeoutMs_shortensOnWeekendStandby() {
        val wednesdayMs = 1_764_770_400_000L // Active weekday overlap
        val saturdayMs = 1_765_029_600_000L  // WEEKEND_STANDBY
        assertEquals(15_000L, ZuhriSignalService.computeWakeLockTimeoutMs(wednesdayMs))
        assertEquals(5_000L, ZuhriSignalService.computeWakeLockTimeoutMs(saturdayMs))
    }
}
