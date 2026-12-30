package com.example.data

import com.example.core.ApexDirection
import com.example.core.ApexQuantSignal
import com.example.core.BacktestEngine
import com.example.core.Candle
import com.example.core.ChronoFixSignal
import com.example.core.EmaAdxRsiSignal
import com.example.core.EntropyKalmanSignal
import com.example.core.FeedSource
import com.example.core.LiveQuote
import com.example.core.MacroEngineSignal
import com.example.core.MarketGuards
import com.example.core.PulseVolSignal
import com.example.core.RelValSpreadSignal
import com.example.core.SignalDirection
import com.example.core.SpectraQuantSignal
import com.example.core.StratStructSignal
import com.example.core.TradingSignal
import com.example.core.VortexMicroSignal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File

/**
 * Pure, stateless helpers extracted from [ZuhriRepository]:
 * - Warmup OHLCV disk cache JSON & feed-source sidecar I/O
 * - Consensus trade-geometry reference resolution across the 11 engines
 * - V2 H1 delivery-expiry check
 * - Verified backtested confluence voter check
 */
internal object ZuhriRepositoryHelpers {

    fun readCacheSourceSidecar(file: File): FeedSource {
        if (!file.exists() || !file.isFile) return FeedSource.YAHOO_GCF
        val raw = runCatching { file.readText(Charsets.UTF_8).trim() }.getOrDefault("")
        return FeedSource.entries.firstOrNull { it.name == raw } ?: FeedSource.YAHOO_GCF
    }

    fun writeCacheSourceSidecar(cacheDir: File?, fileName: String, source: FeedSource) {
        val dir = cacheDir ?: return
        runCatching {
            val target = File(dir, fileName)
            val tmp = File(dir, "$fileName.tmp")
            tmp.writeText(source.name, Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                target.writeText(source.name, Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    suspend fun saveWarmupCacheToDisk(
        cacheDir: File?,
        fileName: String,
        candles: List<Candle>
    ) = withContext(Dispatchers.IO) {
        val dir = cacheDir ?: return@withContext
        runCatching {
            val arr = JSONArray()
            candles.forEach { c ->
                val row = JSONArray()
                    .put(c.timestampMs)
                    .put(c.open)
                    .put(c.high)
                    .put(c.low)
                    .put(c.close)
                    .put(c.volume)
                arr.put(row)
            }
            val tmp = File(dir, "$fileName.tmp")
            val target = File(dir, fileName)
            tmp.writeText(arr.toString())
            if (!tmp.renameTo(target)) {
                target.writeText(arr.toString())
                tmp.delete()
            }
        }
    }

    fun readCandlesJson(file: File): List<Candle> {
        if (!file.exists() || !file.isFile || file.length() > 4L * 1024L * 1024L) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            val out = ArrayList<Candle>(arr.length())
            for (i in 0 until arr.length()) {
                val r = arr.getJSONArray(i)
                if (r.length() < 6) continue
                val ts = r.optLong(0, -1L)
                val o = r.optDouble(1)
                val h = r.optDouble(2)
                val l = r.optDouble(3)
                val c = r.optDouble(4)
                val v = r.optDouble(5, 0.0)
                if (ts > 0L && o.isFinite() && h.isFinite() && l.isFinite() && c.isFinite() &&
                    v.isFinite() && v >= 0.0 &&
                    minOf(o, h, l, c) > 0.0 &&
                    h >= l && h >= maxOf(o, c) && l <= minOf(o, c)
                ) {
                    out.add(Candle(ts, o, h, l, c, v))
                }
            }
            out.sortedBy { it.timestampMs }.distinctBy { it.timestampMs }
        }.getOrDefault(emptyList())
    }

    fun resolveConsensusReference(
        refDir: SignalDirection?,
        activeSig: TradingSignal?,
        anchorQuote: LiveQuote?,
        apexSignal: ApexQuantSignal?,
        stratSignal: StratStructSignal?,
        pulseSignal: PulseVolSignal?,
        spectraSignal: SpectraQuantSignal?,
        vortexSignal: VortexMicroSignal?,
        chronoSignal: ChronoFixSignal?,
        relValSignal: RelValSpreadSignal,
        entropySignal: EntropyKalmanSignal,
        emaAdxSignal: EmaAdxRsiSignal
    ): Triple<Double?, Double?, Double?> {
        if (activeSig != null) {
            return Triple(activeSig.entryPrice, activeSig.stopLoss, activeSig.tp1Price)
        }
        val candidates = ArrayList<Triple<Double, Double, Double>>(9)
        if (refDir != null) {
            val wantDir = if (refDir == SignalDirection.BUY) ApexDirection.BUY else ApexDirection.SELL
            if (apexSignal?.isActionable == true && apexSignal.direction == wantDir) candidates.add(Triple(apexSignal.entryPrice, apexSignal.stopLoss, apexSignal.tp1Price))
            if (stratSignal?.isActionable == true && stratSignal.direction == wantDir) candidates.add(Triple(stratSignal.entryPrice, stratSignal.stopLoss, stratSignal.tp1Price))
            if (pulseSignal?.isActionable == true && pulseSignal.direction == wantDir) candidates.add(Triple(pulseSignal.entryPrice, pulseSignal.stopLoss, pulseSignal.tp1Price))
            if (spectraSignal?.isActionable == true && spectraSignal.direction == wantDir) candidates.add(Triple(spectraSignal.entryPrice, spectraSignal.stopLoss, spectraSignal.tp1Price))
            if (vortexSignal?.isActionable == true && vortexSignal.direction == wantDir) candidates.add(Triple(vortexSignal.entryPrice, vortexSignal.stopLoss, vortexSignal.tp1Price))
            if (chronoSignal?.isActionable == true && chronoSignal.direction == wantDir) candidates.add(Triple(chronoSignal.entryPrice, chronoSignal.stopLoss, chronoSignal.tp1Price))
            if (relValSignal.isActionable && relValSignal.direction == wantDir) candidates.add(Triple(relValSignal.entryPrice, relValSignal.stopLoss, relValSignal.tp1Price))
            if (entropySignal.isActionable && entropySignal.direction == wantDir) candidates.add(Triple(entropySignal.entryPrice, entropySignal.stopLoss, entropySignal.tp1Price))
            if (emaAdxSignal.isActionable && emaAdxSignal.direction == wantDir) candidates.add(Triple(emaAdxSignal.entryPrice, emaAdxSignal.stopLoss, emaAdxSignal.tp1Price))
        }
        if (refDir != null && candidates.isNotEmpty()) {
            val isBuy = refDir == SignalDirection.BUY
            val anchor = anchorQuote?.let {
                val side = if (isBuy) it.ask else it.bid
                if (side.isFinite() && side > 0.0) side else it.mid.takeIf { m -> m.isFinite() && m > 0.0 }
            } ?: candidates.first().first
            val med = MarketGuards.buildMedianTradeGeometry(isBuy, anchor, candidates)
            if (med != null) return Triple(med.entryPrice, med.stopLoss, med.tp1Price)
        }
        val fallback = apexSignal?.takeIf { it.isActionable }?.let { Triple(it.entryPrice, it.stopLoss, it.tp1Price) }
            ?: stratSignal?.takeIf { it.isActionable }?.let { Triple(it.entryPrice, it.stopLoss, it.tp1Price) }
            ?: pulseSignal?.takeIf { it.isActionable }?.let { Triple(it.entryPrice, it.stopLoss, it.tp1Price) }
            ?: spectraSignal?.takeIf { it.isActionable }?.let { Triple(it.entryPrice, it.stopLoss, it.tp1Price) }
            ?: vortexSignal?.takeIf { it.isActionable }?.let { Triple(it.entryPrice, it.stopLoss, it.tp1Price) }
            ?: chronoSignal?.takeIf { it.isActionable }?.let { Triple(it.entryPrice, it.stopLoss, it.tp1Price) }
            ?: relValSignal.takeIf { it.isActionable }?.let { Triple(it.entryPrice, it.stopLoss, it.tp1Price) }
            ?: entropySignal.takeIf { it.isActionable }?.let { Triple(it.entryPrice, it.stopLoss, it.tp1Price) }
            ?: emaAdxSignal.takeIf { it.isActionable }?.let { Triple(it.entryPrice, it.stopLoss, it.tp1Price) }
        return Triple(fallback?.first, fallback?.second, fallback?.third)
    }

    fun checkV2DeliveryExpiry(
        latestH1BarTs: Long,
        fallbackNowMs: Long,
        entryPrice: Double,
        stopLoss: Double,
        livePrice: Double,
        nowMs: Long = System.currentTimeMillis()
    ): Pair<Boolean, String?> {
        val barCloseMs = if (latestH1BarTs > 0L) latestH1BarTs + 60L * 60_000L else fallbackNowMs
        return MarketGuards.isSignalDeliveryExpired(
            signalTimestampMs = barCloseMs,
            nowMs = nowMs,
            entryPrice = entryPrice,
            stopLoss = stopLoss,
            livePrice = livePrice
        )
    }

    fun hasBacktestedConfluenceVoter(
        targetDir: SignalDirection?,
        activeSig: TradingSignal?,
        apexSignal: ApexQuantSignal?,
        stratSignal: StratStructSignal?,
        pulseSignal: PulseVolSignal?,
        macroSignal: MacroEngineSignal,
        spectraSignal: SpectraQuantSignal?,
        vortexSignal: VortexMicroSignal?,
        chronoSignal: ChronoFixSignal?,
        relValSignal: RelValSpreadSignal,
        entropySignal: EntropyKalmanSignal,
        emaAdxSignal: EmaAdxRsiSignal
    ): Boolean {
        if (targetDir == null) return false
        val names = buildList {
            if (activeSig != null && activeSig.direction == targetDir) add("ZF-Core")
            if (apexSignal?.isActionable == true && apexSignal.direction.name == targetDir.name) add("APEX-Q V1")
            if (stratSignal?.isActionable == true && stratSignal.direction.name == targetDir.name) add("STRAT-X V1")
            if (pulseSignal?.isActionable == true && pulseSignal.direction.name == targetDir.name) add("PULSE-V V1")
            if (macroSignal.isActionable && macroSignal.direction.name == targetDir.name) add("MACRO-X")
            if (spectraSignal?.isActionable == true && spectraSignal.direction.name == targetDir.name) add("SPECTRA-Z V1")
            if (vortexSignal?.isActionable == true && vortexSignal.direction.name == targetDir.name) add("VORTEX-M V1")
            if (chronoSignal?.isActionable == true && chronoSignal.direction.name == targetDir.name) add("CHRONO-F V1")
            if (relValSignal.isActionable && relValSignal.direction.name == targetDir.name) add("RELVAL-G")
            if (entropySignal.isActionable && entropySignal.direction.name == targetDir.name) add("ENTROPY-K V1")
            if (emaAdxSignal.isActionable && emaAdxSignal.direction.name == targetDir.name) add("EMAX-17 V1")
        }
        return BacktestEngine.hasVerifiedEntryEngine(names)
    }
}
