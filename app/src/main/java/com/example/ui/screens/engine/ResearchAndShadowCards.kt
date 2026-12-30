package com.example.ui.screens.engine

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.ApexDirection
import com.example.core.EngineSnapshot
import com.example.ui.components.MetricCell
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.TerminalCard
import com.example.ui.theme.AmberGate
import com.example.ui.theme.BullionGold
import com.example.ui.theme.CrimsonDim
import com.example.ui.theme.CrimsonSell
import com.example.ui.theme.ElevatedGraphite
import com.example.ui.theme.EmeraldBuy
import com.example.ui.theme.EmeraldDim
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.IceCyan
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.InkTertiary
import com.example.ui.theme.MonoFont
import java.util.Locale

internal data class ShadowFactorItem(
    val name: String,
    val readout: String,
    val vote: Int,
    val customLabel: String? = null,
    val customColor: Color? = null
)

@Composable
internal fun ResearchV2V3LiveCard(snapshot: EngineSnapshot) {
    val v3 = snapshot.academicV3Signals
    val v2 = snapshot.orthogonalV2Signals
    val activeCount = v3.count { it.isActionable } + v2.count { it.isActionable }
    TerminalCard(
        borderColor = if (activeCount > 0) IceCyan.copy(alpha = 0.55f) else HairlineBorder,
        modifier = Modifier.testTag("research_v2_v3_live_card")
    ) {
        SectionHeader(
            title = "Riset V3 (3) & V2 Ortogonal (7) · H1",
            badge = if (v3.isEmpty() && v2.isEmpty()) "WARMUP" else "$activeCount AKTIF",
            badgeColor = if (activeCount > 0) EmeraldBuy else IceCyan
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "${snapshot.researchConsensusLabel} · Bagian dari 17 evaluasi backtest (7 V1 + 7 V2 + 3 V3).",
            style = MaterialTheme.typography.bodySmall,
            color = if (activeCount > 0) EmeraldBuy else InkSecondary,
            fontWeight = FontWeight.SemiBold
        )
        if (v3.isNotEmpty() || v2.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                v3.forEach { sig ->
                    val c = when {
                        sig.isActionable && sig.direction == ApexDirection.BUY -> EmeraldBuy
                        sig.isActionable && sig.direction == ApexDirection.SELL -> CrimsonSell
                        else -> InkTertiary
                    }
                    val bg = when {
                        sig.isActionable && sig.direction == ApexDirection.BUY -> EmeraldDim
                        sig.isActionable && sig.direction == ApexDirection.SELL -> CrimsonDim
                        else -> ElevatedGraphite
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(ElevatedGraphite)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${sig.engineName} · V3", style = MaterialTheme.typography.labelMedium, color = InkPrimary, fontWeight = FontWeight.Bold)
                            Text(sig.readout, style = MaterialTheme.typography.labelSmall, color = InkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        StatusPill(text = if (sig.isActionable) sig.direction.label else "WAIT", color = c, bgColor = bg)
                    }
                }
                if (v2.isNotEmpty()) {
                    val v2Buy = v2.count { it.isActionable && it.direction == ApexDirection.BUY }
                    val v2Sell = v2.count { it.isActionable && it.direction == ApexDirection.SELL }
                    val v2Summary = buildString {
                        append("V2 Ortogonal: ")
                        append(if (v2Buy == 0 && v2Sell == 0) "7/7 netral" else "$v2Buy BUY · $v2Sell SELL")
                        val activeNames = v2.filter { it.isActionable }
                            .joinToString(", ") { "${it.engineName.substringBefore(" ")}:${it.direction.label.first()}" }
                        if (activeNames.isNotEmpty()) append(" ($activeNames)")
                    }
                    Text(
                        text = v2Summary,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                        color = IceCyan
                    )
                }
            }
        }
    }
}

@Composable
internal fun ShadowEngineFactorCard(
    title: String,
    description: String,
    badge: String,
    badgeColor: Color,
    borderColor: Color,
    factors: List<ShadowFactorItem>?,
    entryLabel: String = "ENTRY",
    entryPrice: Double = 0.0,
    slLabel: String = "SL",
    stopLoss: Double = 0.0,
    tpLabel: String = "TP1",
    tp1Price: Double = 0.0,
    showPriceRow: Boolean = true
) {
    TerminalCard(borderColor = borderColor) {
        SectionHeader(
            title = title,
            badge = badge,
            badgeColor = badgeColor
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = description,
            style = MaterialTheme.typography.labelSmall,
            color = InkTertiary
        )
        if (!factors.isNullOrEmpty()) {
            Spacer(modifier = Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                factors.forEach { f ->
                    val fc = f.customColor ?: when {
                        f.vote > 0 -> EmeraldBuy
                        f.vote < 0 -> CrimsonSell
                        else -> InkSecondary
                    }
                    val pillText = f.customLabel ?: when {
                        f.vote > 0 -> "BULL"
                        f.vote < 0 -> "BEAR"
                        else -> "NETRAL"
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(fc.copy(alpha = 0.12f))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(f.name, style = MaterialTheme.typography.bodySmall, color = InkPrimary, fontWeight = FontWeight.Medium)
                            Text(f.readout, style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont), color = InkSecondary)
                        }
                        StatusPill(
                            text = pillText,
                            color = fc,
                            bgColor = fc.copy(alpha = 0.18f)
                        )
                    }
                }
            }
            if (showPriceRow && entryPrice > 0.0) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    MetricCell(entryLabel, String.format(Locale.US, "%.2f", entryPrice), Modifier.weight(1f), InkPrimary)
                    MetricCell(slLabel, String.format(Locale.US, "%.2f", stopLoss), Modifier.weight(1f), CrimsonSell)
                    MetricCell(tpLabel, String.format(Locale.US, "%.2f", tp1Price), Modifier.weight(1f), EmeraldBuy)
                }
            }
        }
    }
}

internal fun directionBorderColor(direction: ApexDirection?, enabled: Boolean = true): Color = when {
    !enabled -> HairlineBorder
    direction == ApexDirection.BUY -> EmeraldBuy.copy(alpha = 0.55f)
    direction == ApexDirection.SELL -> CrimsonSell.copy(alpha = 0.55f)
    else -> HairlineBorder
}

internal fun directionBadgeColor(direction: ApexDirection?, fallback: Color = IceCyan): Color = when (direction) {
    ApexDirection.BUY -> EmeraldBuy
    ApexDirection.SELL -> CrimsonSell
    else -> fallback
}

@Composable
internal fun ApexShadowCard(snapshot: EngineSnapshot) {
    val apex = snapshot.apexSignal
    ShadowEngineFactorCard(
        title = "Pendamping APEX-Q V1 (Independen)",
        description = "Murni terpisah dari ZF-Core V3: tanpa VWAP z_drift, tanpa S_raw, tanpa ADX/ER. Membaca OHLCV mentah secara mandiri.",
        badge = apex?.let { "${it.direction.label} · Skor ${it.convictionPct}" } ?: "MEMUAT",
        badgeColor = directionBadgeColor(apex?.direction, IceCyan),
        borderColor = directionBorderColor(apex?.direction),
        factors = apex?.factors?.map { ShadowFactorItem(it.name, it.readout, it.vote) },
        entryPrice = apex?.entryPrice ?: 0.0,
        slLabel = "SL (ST/ATR)",
        stopLoss = apex?.stopLoss ?: 0.0,
        tpLabel = "TP1 (1.8R)",
        tp1Price = apex?.tp1Price ?: 0.0
    )
}

@Composable
internal fun StratShadowCard(snapshot: EngineSnapshot) {
    val strat = snapshot.stratSignal
    ShadowEngineFactorCard(
        title = "Pendamping STRAT-X V1 (Struktur)",
        description = "Murni terpisah dari ZF-Core V3 & APEX-Q V1: tanpa VWAP/S_raw/ADX/ER maupun Supertrend/HMA/LinReg/Donchian/CLV.",
        badge = strat?.let { "${it.direction.label} · Skor ${it.convictionPct}" } ?: "MEMUAT",
        badgeColor = directionBadgeColor(strat?.direction, BullionGold),
        borderColor = directionBorderColor(strat?.direction),
        factors = strat?.factors?.map { ShadowFactorItem(it.name, it.readout, it.vote) },
        entryPrice = strat?.entryPrice ?: 0.0,
        slLabel = "SL (1.6 ATR)",
        stopLoss = strat?.stopLoss ?: 0.0,
        tpLabel = "TP1 (1.75R)",
        tp1Price = strat?.tp1Price ?: 0.0
    )
}

@Composable
internal fun PulseShadowCard(snapshot: EngineSnapshot) {
    val pulse = snapshot.pulseSignal
    ShadowEngineFactorCard(
        title = "Pendamping PULSE-V V1 (Vol/FVG)",
        description = "Murni terpisah dari 3 mesin lain: fokus kompresi TTM Squeeze, imbalance FVG institusional, ROC(10), impuls body 3-bar, & ekspansi ATR H1.",
        badge = pulse?.let { "${it.direction.label} · Skor ${it.convictionPct}" } ?: "MEMUAT",
        badgeColor = directionBadgeColor(pulse?.direction, IceCyan),
        borderColor = directionBorderColor(pulse?.direction),
        factors = pulse?.factors?.map { ShadowFactorItem(it.name, it.readout, it.vote) },
        entryPrice = pulse?.entryPrice ?: 0.0,
        slLabel = "SL (1.45 ATR)",
        stopLoss = pulse?.stopLoss ?: 0.0,
        tpLabel = "TP1 (1.70R)",
        tp1Price = pulse?.tp1Price ?: 0.0
    )
}

@Composable
internal fun MacroShadowCard(snapshot: EngineSnapshot) {
    val macro = snapshot.macroSignal
    ShadowEngineFactorCard(
        title = "Pendamping MACRO-X V1 (Makro)",
        description = "SUMBER DATA BERBEDA TOTAL (nol candle emas): murni membaca DXY, imbal hasil US10Y, Silver (SI=F), divergensi SMT, & kualitas spread live.",
        badge = macro?.let { "${it.direction.label} · Skor ${it.convictionPct}" } ?: "MEMUAT",
        badgeColor = directionBadgeColor(macro?.direction, BullionGold),
        borderColor = directionBorderColor(macro?.direction),
        factors = macro?.factors?.map { f ->
            if (f.id == "liq") {
                ShadowFactorItem(
                    name = f.name,
                    readout = f.readout,
                    vote = f.vote,
                    customLabel = if (macro.isLiquidityHealthy) "AMAN" else "LEBAR",
                    customColor = if (macro.isLiquidityHealthy) EmeraldBuy else AmberGate
                )
            } else {
                ShadowFactorItem(f.name, f.readout, f.vote)
            }
        },
        showPriceRow = false
    )
}

@Composable
internal fun SpectraShadowCard(snapshot: EngineSnapshot) {
    val spectra = snapshot.spectraSignal
    ShadowEngineFactorCard(
        title = "Pendamping SPECTRA-Z V1 (M5/Lelang)",
        description = "Mesin ortogonal ke-6: memadukan Aroon(25), CCI(20), Ehlers Fisher Gaussian(10), Ekilibrium Harian (PDH/PDL), & konfirmasi mikro M5.",
        badge = spectra?.let { "${it.direction.label} · Skor ${it.convictionPct}" } ?: "MEMUAT",
        badgeColor = directionBadgeColor(spectra?.direction, IceCyan),
        borderColor = directionBorderColor(spectra?.direction),
        factors = spectra?.factors?.map { ShadowFactorItem(it.name, it.readout, it.vote) },
        entryPrice = spectra?.entryPrice ?: 0.0,
        slLabel = "SL (1.5 ATR)",
        stopLoss = spectra?.stopLoss ?: 0.0,
        tpLabel = "TP1 (1.75R)",
        tp1Price = spectra?.tp1Price ?: 0.0
    )
}

@Composable
internal fun VortexShadowCard(snapshot: EngineSnapshot) {
    val vortex = snapshot.vortexSignal
    ShadowEngineFactorCard(
        title = "Pendamping VORTEX-M V1 (Mikro/SAR)",
        description = "Mesin ortogonal ke-7 ultra-ringan O(N): Variance Ratio VR(4), Parabolic SAR, Money Flow Index(14), Order Block Rejection, & migrasi POC Volume Profile.",
        badge = vortex?.let { "${it.direction.label} · Skor ${it.convictionPct}" } ?: "MEMUAT",
        badgeColor = directionBadgeColor(vortex?.direction, IceCyan),
        borderColor = directionBorderColor(vortex?.direction),
        factors = vortex?.factors?.map { ShadowFactorItem(it.name, it.readout, it.vote) },
        entryPrice = vortex?.entryPrice ?: 0.0,
        slLabel = "SL (SAR/ATR)",
        stopLoss = vortex?.stopLoss ?: 0.0,
        tpLabel = vortex?.let { "TP1 (NET ${String.format(Locale.US, "%.1f", it.netRr)}R)" } ?: "TP1",
        tp1Price = vortex?.tp1Price ?: 0.0
    )
}

@Composable
internal fun ChronoShadowCard(snapshot: EngineSnapshot) {
    val chrono = snapshot.chronoSignal
    ShadowEngineFactorCard(
        title = "Pendamping CHRONO-F V1 (Sesi/Fix)",
        description = "Mesin ortogonal ke-8 (O(N), 0 HTTP ekstra): Sweep & Reclaim Range Asia, arus LBMA AM/PM Fix, Opening Range Breakout (ORB), drift vs tengah Asia, & guard jam likuiditas DST-aware.",
        badge = chrono?.let {
            if (!it.isPrimeWindow) "SIAGA · ${it.windowLabel}"
            else "${it.direction.label} · Skor ${it.convictionPct}"
        } ?: "MEMUAT",
        badgeColor = if (chrono == null || !chrono.isPrimeWindow) InkSecondary else directionBadgeColor(chrono.direction, BullionGold),
        borderColor = directionBorderColor(chrono?.direction, enabled = chrono?.isPrimeWindow == true),
        factors = chrono?.factors?.map { ShadowFactorItem(it.name, it.readout, it.vote) },
        entryPrice = chrono?.entryPrice ?: 0.0,
        slLabel = "SL (1.45 ATR)",
        stopLoss = chrono?.stopLoss ?: 0.0,
        tpLabel = chrono?.let { "TP1 (NET ${String.format(Locale.US, "%.1f", it.netRr)}R)" } ?: "TP1",
        tp1Price = chrono?.tp1Price ?: 0.0
    )
}

@Composable
internal fun RelValShadowCard(snapshot: EngineSnapshot) {
    val relVal = snapshot.relValSignal
    ShadowEngineFactorCard(
        title = "Pendamping RELVAL-G V1 (RelVal)",
        description = "Mesin ortogonal ke-9 (0 HTTP ekstra, jujur offline jika <2 feed): spread GSR (XAG vs XAU), alpha residual beta DXY sinkron M15, elastisitas yield US10Y/safe-haven, basis Spot vs GC=F, & guard dispersi.",
        badge = relVal?.let {
            if (it.onlineInputs < 2) "OFFLINE (${it.onlineInputs}/4)"
            else "${it.direction.label} · Skor ${it.convictionPct}"
        } ?: "MEMUAT",
        badgeColor = if (relVal == null || relVal.onlineInputs < 2) InkSecondary else directionBadgeColor(relVal.direction, IceCyan),
        borderColor = directionBorderColor(relVal?.direction, enabled = (relVal?.onlineInputs ?: 0) >= 2),
        factors = relVal?.factors?.map { ShadowFactorItem(it.name, it.readout, it.vote) },
        entryPrice = relVal?.entryPrice ?: 0.0,
        slLabel = "SL (1.6 ATR)",
        stopLoss = relVal?.stopLoss ?: 0.0,
        tpLabel = relVal?.let { "TP1 (NET ${String.format(Locale.US, "%.1f", it.netRr)}R)" } ?: "TP1",
        tp1Price = relVal?.tp1Price ?: 0.0,
        showPriceRow = (relVal?.onlineInputs ?: 0) >= 2
    )
}

@Composable
internal fun EntropyShadowCard(snapshot: EngineSnapshot) {
    val ent = snapshot.entropySignal
    TerminalCard(
        borderColor = directionBorderColor(ent?.direction, enabled = ent?.isActionable == true)
    ) {
        SectionHeader(
            title = "Pendamping ENTROPY-K V1 (Entropi/Kalman)",
            badge = ent?.let {
                when {
                    it.regimeMode == "STANDBY" -> "STANDBY"
                    it.isActionable -> "${it.direction.label} · Skor ${it.convictionPct}"
                    else -> "NETRAL · ${it.regimeMode}"
                }
            } ?: "MEMUAT",
            badgeColor = when {
                ent == null || ent.regimeMode == "STANDBY" -> InkSecondary
                ent.isActionable && ent.direction == ApexDirection.BUY -> EmeraldBuy
                ent.isActionable && ent.direction == ApexDirection.SELL -> CrimsonSell
                else -> IceCyan
            }
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Mesin ortogonal ke-10 (0 HTTP ekstra, bar M15 tertutup): 2-state Kalman Filter, detektor change-point Page-Hinkley, Shannon Permutation Entropy (m=3), Hurst R/S (48 bar), serta rasio variansi Garman-Klass & skewness ekor.",
            style = MaterialTheme.typography.labelSmall,
            color = InkTertiary
        )
        if (ent != null) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                MetricCell(
                    label = "HURST (R/S)",
                    value = String.format(Locale.US, "%.2f", ent.hurstExponent),
                    valueColor = when {
                        ent.hurstExponent > 0.56 -> EmeraldBuy
                        ent.hurstExponent < 0.44 -> AmberGate
                        else -> InkSecondary
                    },
                    subtext = ent.regimeMode,
                    modifier = Modifier.weight(1f)
                )
                MetricCell(
                    label = "ENTROPY (m=3)",
                    value = String.format(Locale.US, "%.2f", ent.permEntropy),
                    valueColor = when {
                        ent.permEntropy > 0.88 -> CrimsonSell
                        ent.permEntropy < 0.72 -> EmeraldBuy
                        else -> InkPrimary
                    },
                    subtext = if (ent.permEntropy > 0.88) "Acak (Blok)" else if (ent.permEntropy < 0.72) "Teratur" else "Sedang",
                    modifier = Modifier.weight(1f)
                )
                MetricCell(
                    label = "CHANGE-POINT",
                    value = ent.changePointLabel,
                    valueColor = when {
                        ent.phUp && !ent.phDown -> EmeraldBuy
                        ent.phDown && !ent.phUp -> CrimsonSell
                        ent.phUp && ent.phDown -> AmberGate
                        else -> InkSecondary
                    },
                    subtext = "Page-Hinkley",
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                MetricCell(
                    label = "KALMAN v (bps)",
                    value = String.format(Locale.US, "%+.2f", ent.kalmanVelocityBps),
                    valueColor = if (ent.kalmanVelocityBps > 0.15) EmeraldBuy else if (ent.kalmanVelocityBps < -0.15) CrimsonSell else InkSecondary,
                    subtext = String.format(Locale.US, "InnovZ %+.2f", ent.innovationZ),
                    modifier = Modifier.weight(1f)
                )
                MetricCell(
                    label = "GK VR & SKEW",
                    value = String.format(Locale.US, "%.2f×", ent.gkVarianceRatio),
                    valueColor = if (ent.gkVarianceRatio >= 0.65) IceCyan else AmberGate,
                    subtext = String.format(Locale.US, "Skew %+.2f", ent.tailSkewness),
                    modifier = Modifier.weight(1f)
                )
            }
            if (ent.regimeMode != "STANDBY" && ent.entryPrice > 0.0) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    MetricCell("ENTRY", String.format(Locale.US, "%.2f", ent.entryPrice), Modifier.weight(1f), InkPrimary)
                    MetricCell("SL (≥1.35 ATR)", String.format(Locale.US, "%.2f", ent.stopLoss), Modifier.weight(1f), CrimsonSell)
                    MetricCell("TP1 (NET ${String.format(Locale.US, "%.1f", ent.netRr)}R)", String.format(Locale.US, "%.2f", ent.tp1Price), Modifier.weight(1f), EmeraldBuy)
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = ent.summary,
                style = MaterialTheme.typography.labelSmall,
                color = InkSecondary
            )
        }
    }
}

@Composable
internal fun EmaxShadowCard(snapshot: EngineSnapshot) {
    val emx = snapshot.emaAdxSignal
    TerminalCard(
        borderColor = directionBorderColor(emx?.direction, enabled = emx?.isActionable == true)
    ) {
        SectionHeader(
            title = "Pendamping EMAX-17 V1 (EMA 17/65 · ADX · RSI)",
            badge = emx?.let {
                when {
                    it.stateLabel == "STANDBY" -> "STANDBY"
                    it.isActionable -> "${it.direction.label} · Skor ${it.convictionPct}"
                    else -> "NETRAL · ${it.stateLabel}"
                }
            } ?: "MEMUAT",
            badgeColor = when {
                emx == null || emx.stateLabel == "STANDBY" -> InkSecondary
                emx.isActionable && emx.direction == ApexDirection.BUY -> EmeraldBuy
                emx.isActionable && emx.direction == ApexDirection.SELL -> CrimsonSell
                else -> IceCyan
            }
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Mesin ke-11 (keluarga Tren/Struktur, bar M15 tertutup): crossover EMA(17)/EMA(65) dengan filter Wilder ADX(14) ≥ 20, keselarasan +DI/-DI, RSI(14) (<70 BUY / >30 SELL), serta SL 1.5× ATR & TP1 2.5× ATR.",
            style = MaterialTheme.typography.labelSmall,
            color = InkTertiary
        )
        if (emx != null) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                MetricCell(
                    label = "EMA 17 / 65",
                    value = String.format(Locale.US, "%.1f", emx.emaFast),
                    valueColor = when {
                        emx.emaFast > emx.emaSlow -> EmeraldBuy
                        emx.emaFast < emx.emaSlow -> CrimsonSell
                        else -> InkSecondary
                    },
                    subtext = String.format(Locale.US, "Slow %.1f", emx.emaSlow),
                    modifier = Modifier.weight(1f)
                )
                MetricCell(
                    label = "ADX(14) & DI",
                    value = String.format(Locale.US, "%.1f", emx.adx14),
                    valueColor = if (emx.adx14 >= 20.0) EmeraldBuy else AmberGate,
                    subtext = String.format(Locale.US, "+%.0f / -%.0f", emx.plusDi, emx.minusDi),
                    modifier = Modifier.weight(1f)
                )
                MetricCell(
                    label = "RSI(14)",
                    value = String.format(Locale.US, "%.1f", emx.rsi14),
                    valueColor = when {
                        emx.rsi14 >= 70.0 -> CrimsonSell
                        emx.rsi14 <= 30.0 -> EmeraldBuy
                        else -> InkPrimary
                    },
                    subtext = if (emx.rsi14 >= 70.0) "Overbought" else if (emx.rsi14 <= 30.0) "Oversold" else "Sehat",
                    modifier = Modifier.weight(1f)
                )
            }
            if (emx.stateLabel != "STANDBY" && emx.entryPrice > 0.0) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    MetricCell("ENTRY", String.format(Locale.US, "%.2f", emx.entryPrice), Modifier.weight(1f), InkPrimary)
                    MetricCell("SL (1.5× ATR)", String.format(Locale.US, "%.2f", emx.stopLoss), Modifier.weight(1f), CrimsonSell)
                    MetricCell("TP1 (NET ${String.format(Locale.US, "%.2f", emx.netRr)}R)", String.format(Locale.US, "%.2f", emx.tp1Price), Modifier.weight(1f), EmeraldBuy)
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = emx.summary,
                style = MaterialTheme.typography.labelSmall,
                color = InkSecondary
            )
        }
    }
}
