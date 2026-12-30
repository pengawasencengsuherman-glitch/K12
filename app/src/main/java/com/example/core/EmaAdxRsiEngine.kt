package com.example.core

import androidx.compose.runtime.Immutable
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

@Immutable
data class EmaAdxRsiSignal(
    val idempotencyKey: String,
    val timestampMs: Long,
    val direction: ApexDirection,
    val convictionPct: Int,
    val entryPrice: Double,
    val stopLoss: Double,
    val tp1Price: Double,
    val tp2Price: Double,
    val netRr: Double,
    val emaFast: Double,
    val emaSlow: Double,
    val adx14: Double,
    val plusDi: Double,
    val minusDi: Double,
    val rsi14: Double,
    val atr14: Double,
    val barsSinceCross: Int,
    val stateLabel: String,
    val summary: String,
    val isActionable: Boolean
)

data class AtrAdxSeriesResult(
    val atr: DoubleArray,
    val adx: DoubleArray,
    val plusDi: DoubleArray,
    val minusDi: DoubleArray
)

/**
 * EMAX-17 V1 — Eleventh Independent Signal Engine (Filtered EMA Crossover).
 *
 * Faithful native Kotlin port & XAUUSD calibration of the user's strategy:
 * - EMA Fast (17) / EMA Slow (65) standard crossover (alpha = 2 / (span + 1), adjust = false)
 * - Wilder ADX (14) >= 20.0 trend strength filter (alpha = 1 / period, adjust = false)
 * - Wilder RSI (14) momentum headroom filter (< 70.0 for BUY, > 30.0 for SELL)
 * - Wilder ATR (14) stop/target sizing (SL = 1.5x ATR, TP1 = 2.5x ATR, TP2 = 3.5x ATR)
 *
 * Calibrations added for live XAUUSD APK safety:
 * 1. Zero-loss RSI edge-case fix (avgLoss == 0 && avgGain > 0 -> 100.0; both zero -> 50.0)
 * 2. Closed M15 bars only (no intrabar repainting / zero lookahead bias)
 * 3. +DI / -DI directional alignment check (+DI >= -DI for BUY, -DI >= +DI for SELL)
 * 4. Fresh cross (bar 0) + 1-bar confirmation window (bar 1) so missed polls don't drop setups
 * 5. Dead-market ATR floor + MarketGuards overextension check + spread/cost Net RR >= 1.25R gate
 */
object EmaAdxRsiEngine {

    const val MIN_CLOSED_BARS = 70
    private const val MAX_WINDOW_BARS = 200

    const val FAST_PERIOD = 17
    const val SLOW_PERIOD = 65
    const val ADX_PERIOD = 14
    const val ADX_MIN = 20.0
    const val RSI_PERIOD = 14
    const val RSI_MAX_BUY = 70.0
    const val RSI_MIN_SELL = 30.0
    const val ATR_PERIOD = 14
    const val SL_MULT = 1.5
    const val TP_MULT = 2.5
    const val TP2_MULT = 3.5

    private const val MIN_ATR_USD = 0.25
    private const val MIN_ATR_RATIO = 0.00035
    private const val MIN_NET_RR = 1.25
    private const val ACTIONABLE_CONVICTION = 55
    private const val MAX_CONFIRM_BARS = 1

    fun evaluate(
        nowMs: Long,
        quote: LiveQuote?,
        candlesM15: List<Candle>,
        extraCostPerOzUsd: Double = 0.0
    ): EmaAdxRsiSignal {
        val rawClosed = BasisCalibrator.closedBarsOnly(candlesM15, 15L * 60_000L, nowMs)
        val closed = if (rawClosed.size > MAX_WINDOW_BARS) {
            rawClosed.subList(rawClosed.size - MAX_WINDOW_BARS, rawClosed.size)
        } else rawClosed
        val lastBar = closed.lastOrNull()
        val entry = quote?.mid ?: lastBar?.close ?: 0.0
        val spread = quote?.spreadPrice?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.25
        val safeExtraCost = extraCostPerOzUsd.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0
        val totalCostPerOz = spread + safeExtraCost
        val bucket = (lastBar?.timestampMs ?: nowMs) / (15L * 60_000L)

        if (closed.size < MIN_CLOSED_BARS || !entry.isFinite() || entry <= 0.0) {
            return neutralStub(
                bucket = bucket,
                nowMs = nowMs,
                entry = if (entry.isFinite()) entry else 0.0,
                summary = "EMAX-17 menunggu ≥$MIN_CLOSED_BARS bar M15 tertutup (${closed.size}/$MIN_CLOSED_BARS)."
            )
        }
        val hasInvalidOhlc = closed.any { c ->
            !c.open.isFinite() || !c.high.isFinite() || !c.low.isFinite() || !c.close.isFinite() ||
                c.open <= 0.0 || c.high <= 0.0 || c.low <= 0.0 || c.close <= 0.0 || c.high < c.low
        }
        if (hasInvalidOhlc) {
            return neutralStub(
                bucket = bucket,
                nowMs = nowMs,
                entry = entry,
                summary = "EMAX-17 ditahan: data OHLC M15 korup (NaN/nol/high<low)."
            )
        }

        val n = closed.size
        val closes = DoubleArray(n) { closed[it].close }
        val highs = DoubleArray(n) { closed[it].high }
        val lows = DoubleArray(n) { closed[it].low }

        val emaFastSeries = computeEmaSeries(closes, FAST_PERIOD)
        val emaSlowSeries = computeEmaSeries(closes, SLOW_PERIOD)
        val rsiSeries = computeRsiSeries(closes, RSI_PERIOD)
        val atrAdx = computeAtrAdxSeries(highs, lows, closes, ATR_PERIOD)

        val lastIdx = n - 1
        val emaFast = emaFastSeries[lastIdx]
        val emaSlow = emaSlowSeries[lastIdx]
        val rsi = rsiSeries[lastIdx]
        val atr = atrAdx.atr[lastIdx]
        val adx = atrAdx.adx[lastIdx]
        val plusDi = atrAdx.plusDi[lastIdx]
        val minusDi = atrAdx.minusDi[lastIdx]

        if (!atr.isFinite() || atr <= MIN_ATR_USD || (atr / entry) < MIN_ATR_RATIO) {
            return EmaAdxRsiSignal(
                idempotencyKey = "EMX-N-$bucket",
                timestampMs = nowMs,
                direction = ApexDirection.NEUTRAL,
                convictionPct = 0,
                entryPrice = entry,
                stopLoss = entry,
                tp1Price = entry,
                tp2Price = entry,
                netRr = 0.0,
                emaFast = emaFast,
                emaSlow = emaSlow,
                adx14 = adx,
                plusDi = plusDi,
                minusDi = minusDi,
                rsi14 = rsi,
                atr14 = if (atr.isFinite()) atr else 0.0,
                barsSinceCross = -1,
                stateLabel = "STANDBY",
                summary = String.format(
                    Locale.US,
                    "EMAX-17 ditahan: volatilitas ATR terlalu datar ($%.2f, min >$%.2f & ≥0.035%% harga).",
                    if (atr.isFinite()) atr else 0.0,
                    MIN_ATR_USD
                ),
                isActionable = false
            )
        }

        // Determine current trend side and exact bars since the last EMA(17/65) crossover
        val isBullSide = emaFast > emaSlow
        val isBearSide = emaFast < emaSlow
        var barsSinceCross = -1
        if (isBullSide) {
            for (i in lastIdx downTo 1) {
                if (emaFastSeries[i - 1] <= emaSlowSeries[i - 1] && emaFastSeries[i] > emaSlowSeries[i]) {
                    barsSinceCross = lastIdx - i
                    break
                }
                if (emaFastSeries[i - 1] < emaSlowSeries[i - 1]) break
            }
        } else if (isBearSide) {
            for (i in lastIdx downTo 1) {
                if (emaFastSeries[i - 1] >= emaSlowSeries[i - 1] && emaFastSeries[i] < emaSlowSeries[i]) {
                    barsSinceCross = lastIdx - i
                    break
                }
                if (emaFastSeries[i - 1] > emaSlowSeries[i - 1]) break
            }
        }

        val inCrossWindow = barsSinceCross in 0..MAX_CONFIRM_BARS
        val candDir = when {
            isBullSide && inCrossWindow -> ApexDirection.BUY
            isBearSide && inCrossWindow -> ApexDirection.SELL
            else -> ApexDirection.NEUTRAL
        }

        val slDist = max(atr * SL_MULT, 0.50)
        val tp1Dist = atr * TP_MULT
        val tp2Dist = atr * TP2_MULT
        val refDirForLevels = when {
            candDir != ApexDirection.NEUTRAL -> candDir
            isBullSide -> ApexDirection.BUY
            isBearSide -> ApexDirection.SELL
            else -> ApexDirection.NEUTRAL
        }
        val stopLoss = if (refDirForLevels == ApexDirection.SELL) entry + slDist else entry - slDist
        val tp1Price = if (refDirForLevels == ApexDirection.SELL) entry - tp1Dist else entry + tp1Dist
        val tp2Price = if (refDirForLevels == ApexDirection.SELL) entry - tp2Dist else entry + tp2Dist
        val netRr = ((tp1Dist - totalCostPerOz).coerceAtLeast(0.0)) / (slDist + totalCostPerOz)

        val adxOk = adx.isFinite() && adx >= ADX_MIN
        val rsiOk = when (candDir) {
            ApexDirection.BUY -> rsi < RSI_MAX_BUY
            ApexDirection.SELL -> rsi > RSI_MIN_SELL
            ApexDirection.NEUTRAL -> false
        }
        val diAligned = when (candDir) {
            ApexDirection.BUY -> plusDi >= minusDi
            ApexDirection.SELL -> minusDi >= plusDi
            ApexDirection.NEUTRAL -> false
        }

        val exhaust = if (candDir != ApexDirection.NEUTRAL) {
            MarketGuards.checkOverextension(closed, entry, candDir, atr)
        } else {
            OverextensionCheck(false, 0.0, null)
        }

        // Smooth calibrated conviction (0..100) reflecting ADX strength, RSI headroom, DI spread, freshness & net RR
        val convictionPct = if (candDir == ApexDirection.NEUTRAL) {
            0
        } else {
            var score = 40.0
            // ADX trend strength (20..40+ maps to 0..20)
            score += ((adx - ADX_MIN) / 20.0).coerceIn(-0.4, 1.0) * 20.0
            // RSI headroom away from overbought (70) / oversold (30)
            val headroom = if (candDir == ApexDirection.BUY) {
                ((RSI_MAX_BUY - rsi) / 25.0).coerceIn(-0.5, 1.0)
            } else {
                ((rsi - RSI_MIN_SELL) / 25.0).coerceIn(-0.5, 1.0)
            }
            score += headroom * 14.0
            // DI spread confirmation
            val diDiff = if (candDir == ApexDirection.BUY) plusDi - minusDi else minusDi - plusDi
            score += (diDiff / 20.0).coerceIn(-0.5, 1.0) * 12.0
            // Fresh cross bonus vs +1 confirmation bar
            if (barsSinceCross == 0) score += 10.0 else if (barsSinceCross == 1) score += 5.0
            // Net RR quality adjustment
            if (netRr >= 1.40) score += 6.0 else if (netRr < MIN_NET_RR) score -= 12.0
            score.roundToInt().coerceIn(0, 100)
        }

        val isActionable = candDir != ApexDirection.NEUTRAL &&
            adxOk &&
            rsiOk &&
            diAligned &&
            !exhaust.isOverextended &&
            convictionPct >= ACTIONABLE_CONVICTION &&
            netRr >= MIN_NET_RR

        val stateLabel = when {
            isActionable && barsSinceCross == 0 -> "CROSS BARU"
            isActionable && barsSinceCross == 1 -> "KONFIRMASI +1"
            candDir != ApexDirection.NEUTRAL && !adxOk -> "SIDEWAYS"
            candDir != ApexDirection.NEUTRAL && !rsiOk -> "JENUH"
            candDir != ApexDirection.NEUTRAL && !diAligned -> "BERLAWANAN"
            candDir != ApexDirection.NEUTRAL && exhaust.isOverextended -> "RAWAN SPIKE"
            candDir != ApexDirection.NEUTRAL -> "TAHAN"
            isBullSide || isBearSide -> "TREN AKTIF"
            else -> "DATAR"
        }

        val dirOut = if (isActionable) candDir else ApexDirection.NEUTRAL
        val summary = when {
            isActionable -> String.format(
                Locale.US,
                "EMAX-17 %s (%d%% · %s): EMA17 %.2f %s EMA65 %.2f · ADX %.1f · DI %.1f/%.1f · RSI %.1f · ATR %.2f | Net %.2fR.",
                candDir.label,
                convictionPct,
                stateLabel,
                emaFast,
                if (candDir == ApexDirection.BUY) ">" else "<",
                emaSlow,
                adx,
                plusDi,
                minusDi,
                rsi,
                atr,
                netRr
            )
            candDir != ApexDirection.NEUTRAL && !adxOk -> String.format(
                Locale.US,
                "EMAX-17 tahan (%s): cross %s tapi ADX %.1f < %.0f (tren lemah).",
                stateLabel, candDir.label, adx, ADX_MIN
            )
            candDir != ApexDirection.NEUTRAL && !rsiOk -> String.format(
                Locale.US,
                "EMAX-17 tahan (%s): cross %s tapi RSI %.1f melewati batas (%.0f/%.0f).",
                stateLabel, candDir.label, rsi, RSI_MIN_SELL, RSI_MAX_BUY
            )
            candDir != ApexDirection.NEUTRAL && !diAligned -> String.format(
                Locale.US,
                "EMAX-17 tahan (%s): cross %s berlawanan arah DI (+DI %.1f / -DI %.1f).",
                stateLabel, candDir.label, plusDi, minusDi
            )
            candDir != ApexDirection.NEUTRAL && exhaust.isOverextended -> "EMAX-17 tahan ($stateLabel): ${exhaust.reason}"
            candDir != ApexDirection.NEUTRAL && netRr < MIN_NET_RR -> String.format(
                Locale.US,
                "EMAX-17 tahan: Net RR %.2fR < %.2fR setelah biaya spread/slippage.",
                netRr, MIN_NET_RR
            )
            candDir != ApexDirection.NEUTRAL -> String.format(
                Locale.US,
                "EMAX-17 tahan: konviksi %d%% < %d%% (ADX %.1f · RSI %.1f · DI %.1f/%.1f).",
                convictionPct, ACTIONABLE_CONVICTION, adx, rsi, plusDi, minusDi
            )
            else -> String.format(
                Locale.US,
                "EMAX-17 %s (%s): EMA17 %.2f vs EMA65 %.2f · ADX %.1f · RSI %.1f (menunggu cross baru).",
                if (isBullSide) "di atas" else if (isBearSide) "di bawah" else "sejajar",
                stateLabel,
                emaFast,
                emaSlow,
                adx,
                rsi
            )
        }

        val dirChar = dirOut.name.first()
        return EmaAdxRsiSignal(
            idempotencyKey = "EMX-$dirChar-$bucket",
            timestampMs = nowMs,
            direction = dirOut,
            convictionPct = convictionPct,
            entryPrice = entry,
            stopLoss = stopLoss,
            tp1Price = tp1Price,
            tp2Price = tp2Price,
            netRr = netRr,
            emaFast = emaFast,
            emaSlow = emaSlow,
            adx14 = adx,
            plusDi = plusDi,
            minusDi = minusDi,
            rsi14 = rsi,
            atr14 = atr,
            barsSinceCross = barsSinceCross,
            stateLabel = stateLabel,
            summary = summary,
            isActionable = isActionable
        )
    }

    /** Standard pandas ewm(span=period, adjust=False).mean() */
    internal fun computeEmaSeries(values: DoubleArray, period: Int): DoubleArray {
        val out = DoubleArray(values.size)
        if (values.isEmpty()) return out
        val alpha = 2.0 / (period.coerceAtLeast(1) + 1.0)
        out[0] = values[0]
        for (i in 1 until values.size) {
            out[i] = alpha * values[i] + (1.0 - alpha) * out[i - 1]
        }
        return out
    }

    /** Wilder EMA: pandas ewm(alpha=1.0/period, adjust=False).mean() */
    internal fun computeWilderEmaSeries(values: DoubleArray, period: Int): DoubleArray {
        val out = DoubleArray(values.size)
        if (values.isEmpty()) return out
        val alpha = 1.0 / period.coerceAtLeast(1).toDouble()
        out[0] = values[0]
        for (i in 1 until values.size) {
            out[i] = alpha * values[i] + (1.0 - alpha) * out[i - 1]
        }
        return out
    }

    /** Wilder RSI(period) with zero-loss calibration fix (pure gain -> 100.0, flat -> 50.0). */
    internal fun computeRsiSeries(closes: DoubleArray, period: Int = RSI_PERIOD): DoubleArray {
        val n = closes.size
        val out = DoubleArray(n) { 50.0 }
        if (n < 2) return out

        val gains = DoubleArray(n)
        val losses = DoubleArray(n)
        for (i in 1 until n) {
            val delta = closes[i] - closes[i - 1]
            if (delta > 0.0) {
                gains[i] = delta
            } else if (delta < 0.0) {
                losses[i] = -delta
            }
        }
        val avgGain = computeWilderEmaSeries(gains, period)
        val avgLoss = computeWilderEmaSeries(losses, period)

        for (i in 1 until n) {
            val g = avgGain[i]
            val l = avgLoss[i]
            out[i] = when {
                l <= 1e-12 && g > 1e-12 -> 100.0
                l <= 1e-12 && g <= 1e-12 -> 50.0
                else -> {
                    val rs = g / l
                    (100.0 - (100.0 / (1.0 + rs))).coerceIn(0.0, 100.0)
                }
            }
        }
        return out
    }

    /** Wilder ATR, +DI, -DI, and ADX matching pandas ewm(alpha=1/period, adjust=False). */
    internal fun computeAtrAdxSeries(
        highs: DoubleArray,
        lows: DoubleArray,
        closes: DoubleArray,
        period: Int = ADX_PERIOD
    ): AtrAdxSeriesResult {
        val n = closes.size
        if (n == 0) {
            return AtrAdxSeriesResult(DoubleArray(0), DoubleArray(0), DoubleArray(0), DoubleArray(0))
        }
        val tr = DoubleArray(n)
        val plusDm = DoubleArray(n)
        val minusDm = DoubleArray(n)

        tr[0] = max(0.0, highs[0] - lows[0])
        for (i in 1 until n) {
            val prevClose = closes[i - 1]
            val hl = highs[i] - lows[i]
            val hc = abs(highs[i] - prevClose)
            val lc = abs(lows[i] - prevClose)
            tr[i] = max(hl, max(hc, lc))

            val upMove = highs[i] - highs[i - 1]
            val downMove = lows[i - 1] - lows[i]
            if (upMove > downMove && upMove > 0.0) plusDm[i] = upMove
            if (downMove > upMove && downMove > 0.0) minusDm[i] = downMove
        }

        val atr = computeWilderEmaSeries(tr, period)
        val smoothPlusDm = computeWilderEmaSeries(plusDm, period)
        val smoothMinusDm = computeWilderEmaSeries(minusDm, period)

        val plusDi = DoubleArray(n)
        val minusDi = DoubleArray(n)
        val dx = DoubleArray(n)
        for (i in 0 until n) {
            val a = atr[i]
            if (a > 1e-12 && a.isFinite()) {
                val pdi = 100.0 * smoothPlusDm[i] / a
                val mdi = 100.0 * smoothMinusDm[i] / a
                plusDi[i] = pdi
                minusDi[i] = mdi
                val sum = pdi + mdi
                dx[i] = if (sum > 1e-12) 100.0 * abs(pdi - mdi) / sum else 0.0
            }
        }
        val adx = computeWilderEmaSeries(dx, period)
        return AtrAdxSeriesResult(atr = atr, adx = adx, plusDi = plusDi, minusDi = minusDi)
    }

    private fun neutralStub(bucket: Long, nowMs: Long, entry: Double, summary: String) = EmaAdxRsiSignal(
        idempotencyKey = "EMX-N-$bucket",
        timestampMs = nowMs,
        direction = ApexDirection.NEUTRAL,
        convictionPct = 0,
        entryPrice = entry,
        stopLoss = entry,
        tp1Price = entry,
        tp2Price = entry,
        netRr = 0.0,
        emaFast = entry,
        emaSlow = entry,
        adx14 = 0.0,
        plusDi = 0.0,
        minusDi = 0.0,
        rsi14 = 50.0,
        atr14 = 0.0,
        barsSinceCross = -1,
        stateLabel = "STANDBY",
        summary = summary,
        isActionable = false
    )
}
