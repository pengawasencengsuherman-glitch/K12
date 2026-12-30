package com.example

import com.example.core.ApexDirection
import com.example.core.ApexQuantSignal
import com.example.core.BackupPayload
import com.example.core.BasisCalibrator
import com.example.core.Candle
import com.example.core.ConfluenceStatus
import com.example.core.DualEngineConfluence
import com.example.core.EngineConfig
import com.example.core.FeedSource
import com.example.core.LiveQuote
import com.example.core.MarketGuards
import com.example.core.MarketRegime
import com.example.core.MarketSession
import com.example.core.OrthogonalEngineSignal
import com.example.core.PlaybookType
import com.example.core.SignalAutoResolver
import com.example.core.SignalDirection
import com.example.core.SignalStatus
import com.example.core.SmtDivergenceState
import com.example.core.StratStructSignal
import com.example.core.TradingSignal
import com.example.data.FreeMarketClient
import com.example.data.ZuhriRepositoryHelpers
import com.example.data.ZuhriSignalCoordinator
import com.example.service.ZuhriSignalService
import com.example.ui.screens.BACKUP_REMINDER_INTERVAL_MS
import com.example.ui.screens.shouldShowBackupReminder
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Ka10HardeningAuditTest {

    private fun apexBuy(key: String = "apx_1"): ApexQuantSignal = ApexQuantSignal(
        idempotencyKey = key,
        timestampMs = 1_760_000_000_000L,
        direction = ApexDirection.BUY,
        convictionPct = 80,
        entryPrice = 2650.0,
        stopLoss = 2642.0,
        tp1Price = 2666.0,
        tp2Price = 2674.0,
        netRr = 1.9,
        supertrendM15Bull = true,
        supertrendH1Bull = true,
        hmaSlope = 0.5,
        linRegSlope = 0.3,
        linRegR2 = 0.8,
        donchianPosPct = 75.0,
        clvOrderflowImbalance = 0.4,
        factors = emptyList(),
        summary = "APEX BUY test",
        isActionable = true
    )

    private fun stratSell(key: String = "str_1"): StratStructSignal = StratStructSignal(
        idempotencyKey = key,
        timestampMs = 1_760_000_000_000L,
        direction = ApexDirection.SELL,
        convictionPct = 80,
        entryPrice = 2650.0,
        stopLoss = 2658.0,
        tp1Price = 2634.0,
        tp2Price = 2626.0,
        netRr = 1.9,
        structureState = "BOS_BEAR",
        ichimokuState = "BELOW",
        macdHistogram = -0.4,
        stochK = 25.0,
        stochD = 30.0,
        h1StructureState = "BEARISH",
        factors = emptyList(),
        summary = "STRAT SELL test",
        isActionable = true
    )

    @Test
    fun parseBinanceBookTicker_usesServerEpochAndRejectsExtremeSpreadOrPrice() {
        val client = FreeMarketClient()
        val serverTs = 1_766_500_000_000L

        val withServerTs = client.parseBinanceBookTicker(
            body = """{"symbol":"PAXGUSDT","bidPrice":"2650.00","askPrice":"2651.00"}""",
            latencyMs = 85L,
            serverEpochMs = serverTs
        )
        assertNotNull(withServerTs)
        assertEquals(serverTs, withServerTs?.quoteTimestampMs)
        assertTrue(withServerTs?.hasServerTimestamp == true)

        val withoutServerTs = client.parseBinanceBookTicker(
            body = """{"symbol":"PAXGUSDT","bidPrice":"2650.00","askPrice":"2651.00"}""",
            latencyMs = 85L,
            serverEpochMs = null
        )
        assertNotNull(withoutServerTs)
        assertFalse(withoutServerTs?.hasServerTimestamp == true)

        // Spread > 5% rejected
        val spreadGlitch = client.parseBinanceBookTicker(
            body = """{"symbol":"PAXGUSDT","bidPrice":"2650.00","askPrice":"2800.00"}""",
            latencyMs = 50L,
            serverEpochMs = serverTs
        )
        assertNull(spreadGlitch)

        // Price > 100_000 rejected
        val priceGlitch = client.parseBinanceBookTicker(
            body = """{"symbol":"PAXGUSDT","bidPrice":"100001.00","askPrice":"100002.00"}""",
            latencyMs = 50L,
            serverEpochMs = serverTs
        )
        assertNull(priceGlitch)
    }

    @Test
    fun freeMarketClient_computeBackoffMs_appliesBoundedJitterAndCap() {
        val client = FreeMarketClient()
        // fails=1 -> base = 4000ms; jitter -1.0 -> 3200ms, +1.0 -> 4800ms
        assertEquals(3_200L, client.computeBackoffMs(fails = 1, jitterUnit = -1.0))
        assertEquals(4_000L, client.computeBackoffMs(fails = 1, jitterUnit = 0.0))
        assertEquals(4_800L, client.computeBackoffMs(fails = 1, jitterUnit = 1.0))

        // fails=5 -> base = 60000ms cap; even +1.0 stays <= 60000ms, -1.0 is 48000ms
        assertEquals(48_000L, client.computeBackoffMs(fails = 5, jitterUnit = -1.0))
        assertEquals(60_000L, client.computeBackoffMs(fails = 5, jitterUnit = 1.0))

        // Non-finite jitter falls back to 0.0 safely
        assertEquals(4_000L, client.computeBackoffMs(fails = 1, jitterUnit = Double.NaN))
    }

    @Test
    fun dualEngineConfluence_appliesPaxgBasisRiskHaircut() {
        val baseline = DualEngineConfluence.compare(
            mainSignal = null,
            mainHtfBias = "BULLISH",
            companion = apexBuy(),
            regime = MarketRegime.TRENDING,
            isPaxgFailover = false
        )
        val paxg = DualEngineConfluence.compare(
            mainSignal = null,
            mainHtfBias = "BULLISH",
            companion = apexBuy(),
            regime = MarketRegime.TRENDING,
            isPaxgFailover = true
        )
        assertFalse(baseline.paxgBasisHaircutApplied)
        assertTrue(paxg.paxgBasisHaircutApplied)
        assertTrue(
            "PAXG failover confidence (${paxg.weightedConfidencePct}) must be lower than baseline (${baseline.weightedConfidencePct})",
            paxg.weightedConfidencePct < baseline.weightedConfidencePct
        )
        assertTrue(
            "PAXG failover edge (${paxg.calibratedEdgeScore}) must be lower than baseline (${baseline.calibratedEdgeScore})",
            paxg.calibratedEdgeScore < baseline.calibratedEdgeScore
        )
        assertTrue(paxg.summary.contains("PAXG failover"))
    }

    @Test
    fun dualEngineConfluence_vetosBalancedConflict() {
        val conflict = DualEngineConfluence.compare(
            mainSignal = null,
            mainHtfBias = "NETRAL",
            companion = apexBuy(),
            thirdEngine = stratSell(),
            regime = MarketRegime.TRENDING
        )
        assertEquals(ConfluenceStatus.CONFLICT, conflict.status)
        assertNull(conflict.direction)
        assertEquals(0, conflict.calibratedEdgeScore)
    }

    @Test
    fun watchdogDelayMs_distinguishesActiveWeekdayAndWeekendStandby() {
        // Wednesday 2025-12-03 14:00:00 UTC -> active London/NY overlap
        val wednesdayMs = 1_764_770_400_000L
        // Saturday 2025-12-06 14:00:00 UTC -> WEEKEND_STANDBY
        val saturdayMs = 1_765_029_600_000L

        assertEquals(9L * 60_000L, ZuhriSignalService.computeWatchdogDelayMs(wednesdayMs))
        assertEquals(30L * 60_000L, ZuhriSignalService.computeWatchdogDelayMs(saturdayMs))
    }

    @Test
    fun marketGuards_blocksNaNOhlcvAndClockSkew() {
        val nowMs = 1_764_770_400_000L
        val badCandles = listOf(
            Candle(
                timestampMs = nowMs - 15L * 60_000L,
                open = 2650.0,
                high = Double.NaN,
                low = 2648.0,
                close = 2649.0,
                volume = 100.0
            )
        )
        val report = MarketGuards.evaluateDataQuality(
            candlesM15 = badCandles,
            m5Source = FeedSource.YAHOO_GCF,
            m15Source = FeedSource.YAHOO_GCF,
            h1Source = FeedSource.YAHOO_GCF,
            quote = null,
            nowMs = nowMs,
            session = MarketSession.LDN_NY_OVERLAP,
            basisAnomalySkipped = false,
            ntpDriftMs = 45_000L,
            hasClockSync = true,
            hasM5Data = false,
            hasH1Data = false
        )
        assertFalse(report.isUsable)
        assertTrue(report.hasSpikeBar)
        assertTrue(report.blockingReasons.any { it.contains("korup", ignoreCase = true) })
        assertTrue(report.blockingReasons.any { it.contains("meleset", ignoreCase = true) })
    }

    @Test
    fun signalAutoResolver_ignoresQuoteWithHasServerTimestampTrueAndZeroTimestamp() {
        val nowMs = 1_764_770_400_000L
        val sig = TradingSignal(
            idempotencyKey = "sig_bad_ts",
            timestampMs = nowMs - 60_000L,
            expiresAtMs = nowMs + 600_000L,
            playbook = PlaybookType.A_TREND,
            direction = SignalDirection.BUY,
            entryPrice = 2650.0,
            stopLoss = 2642.0,
            tp1Price = 2666.0,
            tp2Price = 2674.0,
            netRr = 1.9,
            grossRr = 2.0,
            suggestedLots = 0.05,
            riskPctUsed = 0.5,
            atrM15 = 4.0,
            spreadAtSignal = 0.25,
            sRawAtSignal = 1.0,
            sNormAtSignal = 0.4,
            regime = MarketRegime.TRENDING,
            session = MarketSession.LDN_NY_OVERLAP,
            htfBias = "BULLISH",
            smtState = SmtDivergenceState.NONE,
            status = SignalStatus.ACTIVE
        )
        val malformedQuote = LiveQuote(
            bid = 2640.0, // would hit SL if accepted
            ask = 2640.3,
            mid = 2640.15,
            spreadPrice = 0.30,
            quoteTimestampMs = 0L,
            receivedAtMs = nowMs - 1_000L,
            source = FeedSource.SWISSQUOTE_BBO,
            spreadProfile = "prime",
            latencyMs = 50L,
            isEstimatedSpread = false,
            hasServerTimestamp = true
        )
        val outcome = SignalAutoResolver.evaluateSignal(
            signal = sig,
            quote = malformedQuote,
            candlesM15AfterSignal = emptyList(),
            nowMs = nowMs,
            alreadyMovedToBe = false
        )
        assertNull(outcome)
    }

    @Test
    fun repositoryHelpers_writeCacheSourceSidecar_isAtomicAndRoundTrips() {
        val tempDir = Files.createTempDirectory("ka10_sidecar_test").toFile()
        try {
            val sidecarName = "m15_source.txt"
            ZuhriRepositoryHelpers.writeCacheSourceSidecar(tempDir, sidecarName, FeedSource.BINANCE_PAXG)
            val target = File(tempDir, sidecarName)
            val tmp = File(tempDir, "$sidecarName.tmp")
            assertTrue(target.exists())
            assertFalse(tmp.exists())
            assertEquals(FeedSource.BINANCE_PAXG, ZuhriRepositoryHelpers.readCacheSourceSidecar(target))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun engineConfig_defaultsAreConservativeForLiveReal() {
        val cfg = EngineConfig()
        assertEquals(0.5, cfg.baseRiskPct, 1e-9)
        assertTrue(cfg.onlyPrimeSessionsAlert)
    }

    @Test
    fun backupReminder_triggersOnlyWithSignalsAndStaleOrMissingExport() {
        val nowMs = 1_765_000_000_000L
        // No signals -> never nag
        assertFalse(shouldShowBackupReminder(signalCount = 0, lastBackupExportMs = 0L, nowMs = nowMs))
        // Has signals, never backed up -> remind
        assertTrue(shouldShowBackupReminder(signalCount = 3, lastBackupExportMs = 0L, nowMs = nowMs))
        // Backed up 6 days ago -> do not remind
        assertFalse(
            shouldShowBackupReminder(
                signalCount = 3,
                lastBackupExportMs = nowMs - (BACKUP_REMINDER_INTERVAL_MS - 60_000L),
                nowMs = nowMs
            )
        )
        // Backed up exactly 7 days ago -> remind
        assertTrue(
            shouldShowBackupReminder(
                signalCount = 3,
                lastBackupExportMs = nowMs - BACKUP_REMINDER_INTERVAL_MS,
                nowMs = nowMs
            )
        )
    }

    @Test
    fun v2LiveNotificationText_surfacesProxyAndEstimatedSpreadWarnings() {
        val sampleEngine = OrthogonalEngineSignal(
            engineName = "E1",
            tactic = "Trend",
            timestampMs = 1_765_000_000_000L,
            direction = ApexDirection.BUY,
            entryPrice = 2650.0,
            stopLoss = 2642.0,
            tp1Price = 2666.0,
            tp2Price = 2674.0,
            riskUsd = 8.0,
            netRr = 1.85,
            readout = "BUY test",
            isActionable = true
        )
        val plan = BasisCalibrator.CoreV2Plan(
            direction = SignalDirection.BUY,
            activeEngines = listOf(sampleEngine, sampleEngine.copy(engineName = "E2")),
            coreTag = "2/4",
            lead = sampleEngine,
            entryPrice = 2650.0,
            stopLoss = 2642.0,
            tp1Price = 2666.0,
            tp2Price = 2674.0,
            netRr = 1.85,
            grossRr = 2.0,
            riskPctUsed = 0.5,
            safeLots = 0.05,
            zoneText = "2649.00-2651.00"
        )
        val clean = ZuhriSignalCoordinator.buildV2LiveNotificationText(
            v2LivePlan = plan,
            offset = Double.NaN,
            isPaxgFailover = false,
            isEstimatedSpread = false
        )
        assertFalse(clean.title.contains("PAXG"))
        assertFalse(clean.title.contains("EST. SPREAD"))
        assertTrue(clean.body.contains("2650.00"))

        val warned = ZuhriSignalCoordinator.buildV2LiveNotificationText(
            v2LivePlan = plan,
            offset = 0.5,
            isPaxgFailover = true,
            isEstimatedSpread = true
        )
        assertTrue(warned.title.contains("[PAXG 0.85×]"))
        assertTrue(warned.title.contains("[EST. SPREAD]"))
        assertTrue(warned.body.contains("2650.50"))
        assertTrue(warned.extra.contains("haircut 0.85×"))
        assertTrue(warned.extra.contains("spread estimasi"))
    }

    @Test
    fun parsersAndBackup_sanitizeNaNAndAlignServerTimestampAndRiskDefault() {
        val client = FreeMarketClient()
        val serverTs = 1_766_500_000_000L

        // Gold-API with NaN fallbackSpread must emit finite 0.25 spread, never NaN
        val goldQuote = client.parseGoldApi(
            body = """{"price":2650.0}""",
            latencyMs = 40L,
            fallbackSpread = Double.NaN,
            serverEpochMs = serverTs
        )
        assertNotNull(goldQuote)
        assertTrue(goldQuote!!.spreadPrice.isFinite())
        assertEquals(0.25, goldQuote.spreadPrice, 1e-6)
        assertTrue(goldQuote.isEstimatedSpread)
        assertTrue(goldQuote.hasServerTimestamp)
        assertEquals(serverTs, goldQuote.quoteTimestampMs)

        // Swissquote omitting JSON ts falls back to valid HTTP Date serverEpochMs
        val sqWithHttpDate = client.parseSwissquoteBbo(
            body = """[{"spreadProfilePrices":[{"spreadProfile":"prime","bid":2650.0,"ask":2650.3}]}]""",
            latencyMs = 30L,
            serverEpochMs = serverTs
        )
        assertNotNull(sqWithHttpDate)
        assertTrue(sqWithHttpDate!!.hasServerTimestamp)
        assertEquals(serverTs, sqWithHttpDate.quoteTimestampMs)

        val sqNoTs = client.parseSwissquoteBbo(
            body = """[{"spreadProfilePrices":[{"spreadProfile":"prime","bid":2650.0,"ask":2650.3}]}]""",
            latencyMs = 30L,
            serverEpochMs = null
        )
        assertNotNull(sqNoTs)
        assertFalse(sqNoTs!!.hasServerTimestamp)

        // Yahoo candle parser sanitizes negative/invalid volume to 0.0
        val candles = client.parseYahooCandles(
            """{"chart":{"result":[{"timestamp":[1766500000],"indicators":{"quote":[{"open":[2650],"high":[2652],"low":[2649],"close":[2651],"volume":[-5]}]}}]}}"""
        )
        assertEquals(1, candles.size)
        assertEquals(0.0, candles[0].volume, 1e-9)

        // BackupPayload default matches EngineConfig conservative live default (0.5%)
        assertEquals(0.5, BackupPayload().baseRiskPct, 1e-9)
    }
}
