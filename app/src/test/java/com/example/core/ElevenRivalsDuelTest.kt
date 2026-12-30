package com.example.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class ElevenRivalsDuelTest {

    private fun oscillation(count: Int, amp: Double = 3.0): MutableList<Candle> {
        val list = ArrayList<Candle>(count)
        val baseTs = 1_750_000_000_000L
        var p = 3000.0
        for (i in 0 until count) {
            val target = 3000.0 + sin(i * 1.45) * amp
            val o = p
            val c = target
            list.add(Candle(baseTs + i * 3_600_000L, o, maxOf(o, c) + 1.1, minOf(o, c) - 1.1, c, 150.0))
            p = c
        }
        return list
    }

    private fun bullDrift(count: Int, step: Double = 5.0): MutableList<Candle> {
        val list = ArrayList<Candle>(count)
        val baseTs = 1_750_000_000_000L
        var p = 3000.0
        for (i in 0 until count) {
            val o = p
            val c = p + step + sin(i * 0.5) * 0.4
            list.add(Candle(baseTs + i * 3_600_000L, o, maxOf(o, c) + 1.2, minOf(o, c) - 0.8, c, 210.0))
            p = c
        }
        return list
    }

    @Test
    fun pairings_coverEverySingleLegacyEngineWithUniqueOrthogonalRival() {
        val pairings = QuantTournamentEngine.RIVAL_PAIRINGS
        assertEquals(11, pairings.size)
        assertEquals(AdaptiveWeightTracker.ENGINE_IDS.toSet(), pairings.map { it.legacyId }.toSet())
        assertEquals(11, pairings.map { it.rivalId }.toSet().size)
        assertEquals(11, QuantTournamentEngine.ALL_IDS.size)

        val evaluated = QuantTournamentEngine.evaluateAllLatest(bullDrift(120))
        assertEquals(11, evaluated.size)
        assertEquals(QuantTournamentEngine.ALL_IDS.toSet(), evaluated.map { it.engineId }.toSet())
    }

    @Test
    fun sevenNewRivals_areStrictlyCausalAndFailClosed() {
        val barsA = bullDrift(130)
        val barsB = barsA.toMutableList()
        for (i in 96 until barsB.size) {
            barsB[i] = Candle(barsB[i].timestampMs, 4800.0, 5000.0, 4600.0, 4950.0, 9999.0)
        }

        // Strict zero-lookahead causality
        assertEquals(EvtGpdEngine.evaluateAt(barsA, 95), EvtGpdEngine.evaluateAt(barsB, 95))
        assertEquals(VarianceRatioEngine.evaluateAt(barsA, 95), VarianceRatioEngine.evaluateAt(barsB, 95))
        assertEquals(HmmFilterEngine.evaluateAt(barsA, 95), HmmFilterEngine.evaluateAt(barsB, 95))
        assertEquals(GoertzelCycleEngine.evaluateAt(barsA, 95), GoertzelCycleEngine.evaluateAt(barsB, 95))
        assertEquals(MarkovChainEngine.evaluateAt(barsA, 95), MarkovChainEngine.evaluateAt(barsB, 95))
        assertEquals(TheilSenEngine.evaluateAt(barsA, 95), TheilSenEngine.evaluateAt(barsB, 95))
        assertEquals(PermEntropyEngine.evaluateAt(barsA, 95), PermEntropyEngine.evaluateAt(barsB, 95))

        // Fail-closed on empty / short warmup / corrupt data
        val short = oscillation(20)
        val bad = listOf(Candle(1_000L, Double.NaN, 10.0, 5.0, 7.0, 1.0))
        for (ds in listOf(emptyList(), short, bad)) {
            listOf(
                EvtGpdEngine.evaluateLatest(ds),
                VarianceRatioEngine.evaluateLatest(ds),
                HmmFilterEngine.evaluateLatest(ds),
                GoertzelCycleEngine.evaluateLatest(ds),
                MarkovChainEngine.evaluateLatest(ds),
                TheilSenEngine.evaluateLatest(ds),
                PermEntropyEngine.evaluateLatest(ds)
            ).forEach { sig ->
                assertFalse("${sig.engineName} must fail closed", sig.isActionable)
                assertTrue(sig.netRr.isFinite())
            }
        }
    }

    @Test
    fun coreMath_theilSenPermEntropyVrAndHmmSanityChecks() {
        // Theil-Sen outlier immunity
        val ys = DoubleArray(20) { i -> 8.0 + i * 0.01 }
        ys[10] = 7.4 // massive downward spike outlier
        val (slope, tau) = TheilSenEngine.computeTheilSenAndTau(ys)
        assertTrue("Theil-Sen slope must stay positive despite outlier (got $slope)", slope > 0.005)
        assertTrue("Kendall tau must stay strongly positive (got $tau)", tau > 0.65)

        // Permutation Entropy exact bounds
        val rising = DoubleArray(20) { i -> 3000.0 + i }
        val falling = DoubleArray(20) { i -> 3000.0 - i }
        val (peUp, asymUp) = PermEntropyEngine.computePermutationEntropy(rising)
        val (peDn, asymDn) = PermEntropyEngine.computePermutationEntropy(falling)
        assertEquals(0.0, peUp, 1e-6)
        assertEquals(1.0, asymUp, 1e-6)
        assertEquals(0.0, peDn, 1e-6)
        assertEquals(-1.0, asymDn, 1e-6)

        // Variance Ratio separation
        val osc = oscillation(80, amp = 8.0)
        val trend = bullDrift(80, step = 6.0)
        val vrOsc = VarianceRatioEngine.computeVarianceRatio(osc, 10, 75, 4)
        val vrTrend = VarianceRatioEngine.computeVarianceRatio(trend, 10, 75, 4)
        assertTrue("Expected VR(osc) < VR(trend) (osc=$vrOsc, trend=$vrTrend)", vrOsc < vrTrend)

        // HMM-3 bullish state lock
        val hmmSig = HmmFilterEngine.evaluateLatest(bullDrift(100, step = 6.5))
        assertTrue("Expected HMM-3 BUY on sustained drift (gate=${hmmSig.gateReason}, p=${hmmSig.primaryMetricValue})", hmmSig.isActionable)
        assertEquals(ApexDirection.BUY, hmmSig.direction)
    }

    @Test
    fun attachSameTimeframeDuels_enforcesSymmetricRulesAndBothFailed_onM15() {
        fun cs(id: String, name: String, mult: Double, trades: Int, netR: Double, pf: Double = if (netR > 0) 1.5 else 0.8) =
            ChallengerBacktestStats(
                engineId = id, engineName = name, familyTag = "Test",
                costMultiplier = mult, barsEvaluated = 500, trades = trades,
                wins = (trades * 0.55).toInt(), losses = (trades * 0.45).toInt(),
                winRatePct = 55.0, netR = netR, profitFactor = pf,
                maxDrawdownR = 3.0, expectancyR = if (trades > 0) netR / trades else 0.0,
                lowerConfBoundR = if (trades > 0) (netR / trades) - 0.1 else Double.NEGATIVE_INFINITY
            )

        val pairs = QuantTournamentEngine.RIVAL_PAIRINGS.map { p ->
            when (p.rivalId) {
                // Rival passes & Legacy fails 2x cost -> RIVAL wins, legacy eliminated
                DfaOuEngine.ENGINE_ID -> cs(p.rivalId, p.rivalName, 1.0, 20, 8.0) to cs(p.rivalId, p.rivalName, 2.0, 20, 5.0)
                // Legacy passes & Rival loses direct 2x Net R -> LEGACY wins, rival eliminated
                EvtGpdEngine.ENGINE_ID -> cs(p.rivalId, p.rivalName, 1.0, 20, 4.0) to cs(p.rivalId, p.rivalName, 2.0, 20, 1.5)
                // Both fail 2x cost -> BOTH_FAILED, both eliminated
                CusumSprtEngine.ENGINE_ID -> cs(p.rivalId, p.rivalName, 1.0, 20, 0.5, pf = 1.02) to cs(p.rivalId, p.rivalName, 2.0, 20, -2.0, pf = 0.8)
                // Too few trades -> WARMUP / PENDING
                else -> cs(p.rivalId, p.rivalName, 1.0, 3, 1.0) to cs(p.rivalId, p.rivalName, 2.0, 3, 0.5)
            }
        }
        val baseReport = QuantTournamentEngine.adjudicateWalkForward(
            pairs = pairs,
            minTradesRequired = 10,
            timeframe = TournamentTimeframe.M15
        )
        val legacy1x = listOf(
            BacktestRow("APEX-Q V1", 20, 10, 10, 50.0, 1.15, 2.0, 3.0),
            BacktestRow("STRAT-X V1", 20, 12, 8, 60.0, 1.80, 7.5, 2.5),
            BacktestRow("EMAX-17 V1", 20, 9, 11, 45.0, 0.90, -1.0, 5.0),
            // Composite pair must NOT accidentally match STRAT-X V1
            BacktestRow("STRAT-X+ENTROPY-K", 50, 40, 10, 80.0, 3.0, 40.0, 1.0)
        )
        val legacy2x = listOf(
            BacktestRow("APEX-Q V1", 20, 8, 12, 40.0, 0.85, -1.2, 4.5),
            BacktestRow("STRAT-X V1", 20, 11, 9, 55.0, 1.50, 4.5, 2.8),
            BacktestRow("EMAX-17 V1", 20, 7, 13, 35.0, 0.70, -4.0, 6.0),
            BacktestRow("STRAT-X+ENTROPY-K", 50, 38, 12, 76.0, 2.5, 30.0, 1.2)
        )

        val report = QuantTournamentEngine.attachSameTimeframeDuels(
            baseReport = baseReport,
            timeframe = TournamentTimeframe.M15,
            legacyRows1x = legacy1x,
            legacyRows2x = legacy2x
        )
        val duelByLegacy = report.duels.associateBy { it.legacyId }
        val rowByRival = report.rows.associateBy { it.engineId }

        assertEquals(DuelWinner.RIVAL, duelByLegacy["APEX"]!!.winner)
        assertTrue(duelByLegacy["APEX"]!!.legacyEliminated)
        assertFalse(duelByLegacy["APEX"]!!.rivalEliminated)
        assertEquals("APEX-Q", duelByLegacy["APEX"]!!.eliminatedName)

        assertEquals(DuelWinner.LEGACY, duelByLegacy["STRAT"]!!.winner)
        assertFalse(duelByLegacy["STRAT"]!!.legacyEliminated)
        assertTrue(duelByLegacy["STRAT"]!!.rivalEliminated)
        assertEquals("EVT-GPD", duelByLegacy["STRAT"]!!.eliminatedName)
        assertEquals(TournamentStatus.ELIMINATED, rowByRival[EvtGpdEngine.ENGINE_ID]!!.status)
        assertTrue(rowByRival[EvtGpdEngine.ENGINE_ID]!!.eliminationReason!!.contains("STRAT-X"))

        assertEquals(DuelWinner.BOTH_FAILED, duelByLegacy["EMAX"]!!.winner)
        assertTrue(duelByLegacy["EMAX"]!!.legacyEliminated)
        assertTrue(duelByLegacy["EMAX"]!!.rivalEliminated)
        assertEquals(TournamentStatus.ELIMINATED, rowByRival[CusumSprtEngine.ENGINE_ID]!!.status)

        assertEquals(DuelWinner.PENDING, duelByLegacy["ZF"]!!.winner)
        assertFalse(duelByLegacy["ZF"]!!.legacyAvailableOnTf)
        assertNull(duelByLegacy["ZF"]!!.eliminatedName)

        assertEquals(TournamentTimeframe.M15, report.timeframe)
        assertEquals(1, report.rivalWins)
        assertEquals(1, report.legacyWins)
        assertEquals(1, report.bothFailedDuels)
        assertEquals(8, report.pendingDuels)
    }

    @Test
    fun adjudicateWalkForward_andH1Duels_areStrictlyIndependentAndMatchH1KeysOnly() {
        fun cs(id: String, name: String, mult: Double, trades: Int, netR: Double) =
            ChallengerBacktestStats(
                engineId = id, engineName = name, familyTag = "Test",
                costMultiplier = mult, barsEvaluated = 500, trades = trades,
                wins = (trades * 0.55).toInt(), losses = (trades * 0.45).toInt(),
                winRatePct = 55.0, netR = netR, profitFactor = 1.4,
                maxDrawdownR = 2.0, expectancyR = netR / trades,
                lowerConfBoundR = (netR / trades) - 0.1
            )

        // Scenario A: moderate rival sits alone with weak peers
        val pairsA = QuantTournamentEngine.RIVAL_PAIRINGS.map { p ->
            when (p.rivalId) {
                EvtGpdEngine.ENGINE_ID -> cs(p.rivalId, p.rivalName, 1.0, 20, 4.0) to cs(p.rivalId, p.rivalName, 2.0, 20, 1.0)
                else -> cs(p.rivalId, p.rivalName, 1.0, 20, 3.0) to cs(p.rivalId, p.rivalName, 2.0, 20, 0.8)
            }
        }
        // Scenario B: unrelated peer (DFA-OU) has a massive score -> must NOT eliminate EVT-GPD!
        val pairsB = QuantTournamentEngine.RIVAL_PAIRINGS.map { p ->
            when (p.rivalId) {
                DfaOuEngine.ENGINE_ID -> cs(p.rivalId, p.rivalName, 1.0, 50, 95.0) to cs(p.rivalId, p.rivalName, 2.0, 50, 80.0)
                EvtGpdEngine.ENGINE_ID -> cs(p.rivalId, p.rivalName, 1.0, 20, 4.0) to cs(p.rivalId, p.rivalName, 2.0, 20, 1.0)
                else -> cs(p.rivalId, p.rivalName, 1.0, 20, 3.0) to cs(p.rivalId, p.rivalName, 2.0, 20, 0.8)
            }
        }

        val repA = QuantTournamentEngine.adjudicateWalkForward(pairsA, minTradesRequired = 10, timeframe = TournamentTimeframe.H1)
        val repB = QuantTournamentEngine.adjudicateWalkForward(pairsB, minTradesRequired = 10, timeframe = TournamentTimeframe.H1)
        val evtStatusA = repA.rows.first { it.engineId == EvtGpdEngine.ENGINE_ID }.status
        val evtStatusB = repB.rows.first { it.engineId == EvtGpdEngine.ENGINE_ID }.status
        assertTrue(evtStatusA == TournamentStatus.CHAMPION || evtStatusA == TournamentStatus.SURVIVOR)
        assertEquals(TournamentStatus.SURVIVOR, evtStatusB)
        assertNull(repB.rows.first { it.engineId == EvtGpdEngine.ENGINE_ID }.eliminationReason)

        // In H1 mode, EMAX-17 has no H1 V2 engine -> must stay PENDING even if an M15 row is passed!
        val h1Legacy1x = listOf(
            BacktestRow(OrthogonalQuantEngines.NAME_APEX_Q, 20, 10, 10, 50.0, 1.2, 4.0, 2.0),
            BacktestRow("EMAX-17 V1", 20, 15, 5, 75.0, 3.0, 20.0, 1.0)
        )
        val h1Legacy2x = listOf(
            BacktestRow(OrthogonalQuantEngines.NAME_APEX_Q, 20, 9, 11, 45.0, 1.1, 2.0, 2.5),
            BacktestRow("EMAX-17 V1", 20, 14, 6, 70.0, 2.6, 16.0, 1.5)
        )
        val h1Report = QuantTournamentEngine.attachSameTimeframeDuels(
            baseReport = repB,
            timeframe = TournamentTimeframe.H1,
            legacyRows1x = h1Legacy1x,
            legacyRows2x = h1Legacy2x
        )
        val h1ByLegacy = h1Report.duels.associateBy { it.legacyId }
        assertTrue(h1ByLegacy["APEX"]!!.legacyAvailableOnTf)
        assertEquals(DuelWinner.RIVAL, h1ByLegacy["APEX"]!!.winner)
        assertFalse(h1ByLegacy["EMAX"]!!.legacyAvailableOnTf)
        assertEquals(DuelWinner.PENDING, h1ByLegacy["EMAX"]!!.winner)
    }
}
