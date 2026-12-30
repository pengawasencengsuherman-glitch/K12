package com.example.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Forensic audit of:
 * 1. Cross-engine correlation & directional overlap across all 17 engines (7 V1 + 7 V2 + 3 V3)
 * 2. be_net_r vs raw_net_r separation, accounting, BE impact, and CSV/JSON export fidelity
 */
@RunWith(RobolectricTestRunner::class)
class CorrelationAndBeAuditTest {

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
            if (i > 0 && i % 400 == 0) {
                ts += 48L * H1_MS
                price += if ((i / 400) % 2 == 1) -14.0 else 11.0
            }
            val phase = (i / 140) % 4
            val drift = when (phase) {
                0 -> 0.72
                1 -> 0.0
                2 -> -0.65
                else -> 0.35 * sin(i * 0.24)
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

    private fun familyOf(engineName: String): String = when {
        engineName in AcademicQuantEngines.ALL_NAMES -> "V3"
        engineName in OrthogonalQuantEngines.ALL_NAMES -> "V2"
        else -> "V1"
    }

    private fun familyPairKey(a: String, b: String): String {
        val list = listOf(familyOf(a), familyOf(b)).sorted()
        return "${list[0]}-${list[1]}"
    }

    private fun computePfAndDd(rs: List<Double>): Pair<Double, Double> {
        var win = 0.0
        var loss = 0.0
        var eq = 0.0
        var peak = 0.0
        var dd = 0.0
        for (r in rs) {
            if (r > 0.0) win += r else if (r < 0.0) loss += abs(r)
            eq += r
            if (eq > peak) peak = eq
            val curDd = peak - eq
            if (curDd > dd) dd = curDd
        }
        val pf = when {
            loss > 1e-9 -> min(99.9, win / loss)
            win > 1e-9 -> 99.9
            else -> 0.0
        }
        return pf to dd
    }

    private data class PairMetric(
        val a: String,
        val b: String,
        val familyPair: String,
        val jaccard: Double,
        val pearsonDir: Double,
        val pearsonRet: Double
    )

    @Test
    fun audit_crossFamilyCorrelation_and_beVsRawMetrics() {
        val (m15, h1) = buildMultiRegimeSeries(m15Count = 1600)

        val v1Report = BacktestEngine.runLegacyWithSplits(
            candlesM15 = m15,
            candlesH1 = h1,
            spreadUsd = 0.22,
            slippageUsd = 0.20,
            commissionPerOzUsd = 0.07,
            closeBeforeGap = true,
            dailySwapUsdPerOz = 0.08
        ).first
        val v2Report = OrthogonalQuantBacktest.runWithSplits(
            candles = h1,
            spreadUsd = 0.22,
            slippageUsd = 0.20,
            commissionPerOzUsd = 0.07,
            maxBarsToHold = 120,
            gapThresholdMs = 6L * H1_MS,
            useAtrTrailingStop = true,
            profileLabel = "V2 Ortogonal",
            dailySwapUsdPerOz = 0.08,
            closeBeforeGap = true
        ).first
        val v3Report = AllEnginesRecap.runAcademic(
            candles = h1,
            spreadUsd = 0.22,
            slippageUsd = 0.20,
            commissionPerOzUsd = 0.07,
            maxBarsToHold = 120,
            gapThresholdMs = 6L * H1_MS,
            useAtrTrail = true,
            basisOffsetUsd = 0.0,
            profileLabel = "Riset V3",
            dailySwapUsdPerOz = 0.08,
            equalUnitRisk = true,
            closeBeforeGap = true
        )

        val v1Names = listOf(
            "APEX-Q V1", "STRAT-X V1", "PULSE-V V1",
            "SPECTRA-Z V1", "VORTEX-M V1", "CHRONO-F V1", "ENTROPY-K V1"
        )
        val allEngines = v1Names + OrthogonalQuantEngines.ALL_NAMES + AcademicQuantEngines.ALL_NAMES
        assertEquals(17, allEngines.size)

        val allTrades = (v1Report.trades + v2Report.trades + v3Report.trades).groupBy { it.engineName }
        val allRows = (v1Report.rows + v2Report.rows + v3Report.rows).associateBy { it.engineName }

        // 1. Cross-engine correlation matrix on H1 aligned buckets
        val h1Buckets = h1.map { it.timestampMs / H1_MS }.distinct().sorted()
        val bucketIdx = h1Buckets.withIndex().associate { (idx, b) -> b to idx }

        val dirStreams = HashMap<String, IntArray>(17)
        val dirDoubleStreams = HashMap<String, DoubleArray>(17)
        val retStreams = HashMap<String, DoubleArray>(17)

        for (eng in allEngines) {
            val dInt = IntArray(h1Buckets.size)
            val dDbl = DoubleArray(h1Buckets.size)
            val rDbl = DoubleArray(h1Buckets.size)
            allTrades[eng].orEmpty().forEach { t ->
                val bi = bucketIdx[t.openTsMs / H1_MS]
                if (bi != null) {
                    val sgn = if (t.direction == "BUY") 1 else -1
                    dInt[bi] = sgn
                    dDbl[bi] = sgn.toDouble()
                    rDbl[bi] += t.rawNetR
                }
            }
            dirStreams[eng] = dInt
            dirDoubleStreams[eng] = dDbl
            retStreams[eng] = rDbl
        }

        val pairs = ArrayList<PairMetric>(136)
        for (i in allEngines.indices) {
            for (j in i + 1 until allEngines.size) {
                val a = allEngines[i]
                val b = allEngines[j]
                val jac = QuantDiagnostics.directionalOverlap(dirStreams[a]!!, dirStreams[b]!!)
                val pDir = QuantDiagnostics.pearsonCorrelation(dirDoubleStreams[a]!!, dirDoubleStreams[b]!!)
                val pRet = QuantDiagnostics.pearsonCorrelation(retStreams[a]!!, retStreams[b]!!)
                assertTrue("Jaccard non-finite for $a vs $b", jac.isFinite() && jac in 0.0..1.0)
                assertTrue("PearsonDir non-finite for $a vs $b", pDir.isFinite() && pDir in -1.0001..1.0001)
                assertTrue("PearsonRet non-finite for $a vs $b", pRet.isFinite() && pRet in -1.0001..1.0001)
                pairs.add(PairMetric(a, b, familyPairKey(a, b), jac, pDir, pRet))
            }
        }
        assertEquals(136, pairs.size)

        println("=== CORRELATION_AND_BE_AUDIT_START ===")
        println("DATASET=SYNTHETIC_MULTI_REGIME M15=${m15.size} H1=${h1.size} BUCKETS=${h1Buckets.size} TAG=HYPOTHESIS_UNVERIFIED")
        println("PAIR_COUNT=${pairs.size}")

        for (fam in listOf("V1-V1", "V1-V2", "V1-V3", "V2-V2", "V2-V3", "V3-V3")) {
            val sub = pairs.filter { it.familyPair == fam }
            val avgJac = sub.map { it.jaccard }.average()
            val maxJac = sub.maxOf { it.jaccard }
            val avgAbsDir = sub.map { abs(it.pearsonDir) }.average()
            val maxAbsDir = sub.maxOf { abs(it.pearsonDir) }
            val maxAbsRet = sub.maxOf { abs(it.pearsonRet) }
            println(String.format(
                Locale.US,
                "FAM|%s|Pairs=%d|AvgJac=%.3f|MaxJac=%.3f|AvgAbsRDir=%.3f|MaxAbsRDir=%.3f|MaxAbsRRet=%.3f",
                fam, sub.size, avgJac, maxJac, avgAbsDir, maxAbsDir, maxAbsRet
            ))
        }

        val redundant = pairs.filter { it.jaccard >= 0.35 || abs(it.pearsonDir) >= 0.40 }
        println("REDUNDANT_PAIRS_COUNT=${redundant.size} (threshold: Jaccard>=0.35 or |r_dir|>=0.40)")

        pairs.sortedByDescending { it.jaccard }.take(10).forEachIndexed { idx, pm ->
            println(String.format(
                Locale.US,
                "TOP_PAIR|%d|%s|%s|%s|Jac=%.3f|rDir=%+.3f|rRet=%+.3f",
                idx + 1, pm.familyPair, pm.a, pm.b, pm.jaccard, pm.pearsonDir, pm.pearsonRet
            ))
        }

        // 2. Audit be_net_r vs raw_net_r across all 17 engines
        var totalDivergedV1 = 0
        var totalDivergedV2V3 = 0
        val divExitReasons = HashMap<String, Int>()

        for (eng in allEngines) {
            val fam = familyOf(eng)
            val trades = allTrades[eng].orEmpty()
            val row = allRows[eng]!!
            val rawRs = trades.map { it.rawNetR }
            val beRs = trades.map { it.beProtectedNetR }
            val sumRaw = rawRs.sum()
            val sumBe = beRs.sum()
            val (rawPf, rawDd) = computePfAndDd(rawRs)
            val (bePf, beDd) = computePfAndDd(beRs)

            var divCount = 0
            var improved = 0
            var hurt = 0
            for (t in trades) {
                val d = t.beProtectedNetR - t.rawNetR
                if (abs(d) > 1e-6) {
                    divCount++
                    if (d > 0) improved++ else hurt++
                    divExitReasons[t.exitReason] = (divExitReasons[t.exitReason] ?: 0) + 1
                }
            }
            if (fam == "V1") totalDivergedV1 += divCount else totalDivergedV2V3 += divCount

            assertEquals("[$eng] row.totalNetR mismatch", sumRaw, row.totalNetR, 1e-3)
            assertEquals("[$eng] row.beProtectedNetR mismatch", sumBe, row.beProtectedNetR, 1e-3)
            assertEquals("[$eng] row.maxDrawdownR mismatch", rawDd, row.maxDrawdownR, 1e-2)

            val divPct = if (trades.isNotEmpty()) (divCount * 100.0) / trades.size else 0.0
            println(String.format(
                Locale.US,
                "BE_RAW|%s|%s|N=%d|Raw=%+.3fR|BE=%+.3fR|Delta=%+.3fR|Div=%d(%.1f%%)|Imp=%d|Hurt=%d|RawPF=%.2f|BePF=%.2f|RawDD=%.2f|BeDD=%.2f",
                fam, eng, trades.size, sumRaw, sumBe, sumBe - sumRaw,
                divCount, divPct, improved, hurt, rawPf, bePf, rawDd, beDd
            ))
        }

        // Also check V1 consensus row (IS vs OOS)
        v1Report.inSampleRow?.let { isr ->
            println(String.format(Locale.US, "BE_RAW_CONS|IS|N=%d|Raw=%+.3fR|BE=%+.3fR|Delta=%+.3fR|RawPF=%.2f|RawDD=%.2f|BeDD=%.2f",
                isr.totalTrades, isr.totalNetR, isr.beProtectedNetR, isr.beProtectedNetR - isr.totalNetR,
                isr.profitFactor, isr.maxDrawdownR, isr.beMaxDrawdownR))
        }
        v1Report.outOfSampleRow?.let { oos ->
            println(String.format(Locale.US, "BE_RAW_CONS|OOS|N=%d|Raw=%+.3fR|BE=%+.3fR|Delta=%+.3fR|RawPF=%.2f|RawDD=%.2f|BeDD=%.2f",
                oos.totalTrades, oos.totalNetR, oos.beProtectedNetR, oos.beProtectedNetR - oos.totalNetR,
                oos.profitFactor, oos.maxDrawdownR, oos.beMaxDrawdownR))
        }
        println("BE_DIV_TOTAL|V1=$totalDivergedV1|V2V3=$totalDivergedV2V3|ExitReasons=$divExitReasons")

        // 3. Verify CSV & JSON export preserve distinct raw_net_r vs be_net_r columns
        val csv = BacktestEngine.toTradesCsv(v1Report)
        val csvLines = csv.lines().filter { it.isNotBlank() }
        val header = csvLines.first().split(",")
        val rawCol = header.indexOf("raw_net_r")
        val beCol = header.indexOf("be_net_r")
        assertTrue("CSV must have distinct raw_net_r and be_net_r columns", rawCol >= 0 && beCol >= 0 && rawCol != beCol)
        assertEquals("CSV row count mismatch", v1Report.trades.size + 1, csvLines.size)

        var csvDiverged = 0
        for (idx in v1Report.trades.indices) {
            val cols = csvLines[idx + 1].split(",")
            val csvRaw = cols[rawCol].toDouble()
            val csvBe = cols[beCol].toDouble()
            val trade = v1Report.trades[idx]
            assertEquals("CSV raw_net_r mismatch row $idx", trade.rawNetR, csvRaw, 1e-4)
            assertEquals("CSV be_net_r mismatch row $idx", trade.beProtectedNetR, csvBe, 1e-4)
            if (abs(csvRaw - csvBe) > 1e-4) csvDiverged++
        }
        assertTrue("Expected non-zero diverged rows in V1 CSV export", csvDiverged > 0)

        val jsonObj = JSONObject(BacktestEngine.toMetricsJson(v1Report))
        val rowsArr = jsonObj.getJSONArray("rows")
        assertTrue("JSON must contain rows array", rowsArr.length() > 0)
        var jsonDivergedRows = 0
        for (i in 0 until rowsArr.length()) {
            val r = rowsArr.getJSONObject(i)
            val rawNet = r.getDouble("totalNetR")
            val beNet = r.getDouble("beProtectedNetR")
            if (abs(rawNet - beNet) > 1e-4) jsonDivergedRows++
        }
        assertTrue("JSON rows must distinguish totalNetR vs beProtectedNetR", jsonDivergedRows > 0)

        println("EXPORT_CHECK|CSV_Rows=${csvLines.size - 1}|CSV_Diverged=$csvDiverged|RawCol=$rawCol|BeCol=$beCol|JSON_DivergedRows=$jsonDivergedRows|Status=PASS")
        println("=== CORRELATION_AND_BE_AUDIT_END ===")
    }
}
