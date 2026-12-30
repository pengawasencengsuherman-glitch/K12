package com.example.ui.screens.live

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.remember
import com.example.core.ApexDirection
import com.example.core.ConfluenceStatus
import com.example.core.EngineSnapshot
import com.example.core.HakimDecision
import com.example.core.HakimShadowFilter
import com.example.core.SignalDirection
import com.example.core.XauCommittee
import kotlin.math.abs
import com.example.ui.components.MetricCell
import com.example.ui.components.StatusPill
import com.example.ui.theme.AmberDim
import com.example.ui.theme.AmberGate
import com.example.ui.theme.BullionGold
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.CrimsonDim
import com.example.ui.theme.CrimsonSell
import com.example.ui.theme.CyanDim
import com.example.ui.theme.ElevatedGraphite
import com.example.ui.theme.EmeraldBuy
import com.example.ui.theme.EmeraldDim
import com.example.ui.theme.GoldContainer
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.IceCyan
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.InkTertiary
import com.example.ui.theme.MonoFont
import java.util.Locale

private data class FactorChipData(val shortLabel: String, val color: Color)

private data class FactorGroupRow(val title: String, val chips: List<FactorChipData>)

private fun voteColor(vote: Int): Color = when {
    vote > 0 -> EmeraldBuy
    vote < 0 -> CrimsonSell
    else -> InkTertiary
}

private fun directionColor(direction: ApexDirection?, actionable: Boolean): Color = when {
    direction == null || !actionable -> InkSecondary
    direction == ApexDirection.BUY -> EmeraldBuy
    direction == ApexDirection.SELL -> CrimsonSell
    else -> InkSecondary
}

@Composable
fun DualEngineConfluenceCard(
    snapshot: EngineSnapshot,
    onOpenEngineTab: () -> Unit
) {
    var showDetails by rememberSaveable { mutableStateOf(false) }

    val conf = snapshot.confluence
    val apex = snapshot.apexSignal
    val strat = snapshot.stratSignal
    val pulse = snapshot.pulseSignal
    val macro = snapshot.macroSignal
    val spectra = snapshot.spectraSignal
    val vortex = snapshot.vortexSignal
    val chrono = snapshot.chronoSignal
    val relVal = snapshot.relValSignal
    val entropy = snapshot.entropySignal
    val emaAdx = snapshot.emaAdxSignal

    val isHighTier = conf.isUndecaConfluence || conf.isDecaConfluence || conf.isNonaConfluence ||
        conf.isOctaConfluence || conf.isHeptaConfluence || conf.isHexaConfluence || conf.isPentaConfluence
    val isQuad = conf.isQuadConfluence
    val isTriple = conf.isTripleConfluence

    val borderColor = when {
        isHighTier && conf.direction == SignalDirection.BUY -> EmeraldBuy
        isHighTier && conf.direction == SignalDirection.SELL -> CrimsonSell
        isTriple && conf.direction == SignalDirection.BUY -> EmeraldBuy
        isTriple && conf.direction == SignalDirection.SELL -> CrimsonSell
        conf.status == ConfluenceStatus.CONFLUENCE_BUY -> EmeraldBuy.copy(alpha = 0.85f)
        conf.status == ConfluenceStatus.CONFLUENCE_SELL -> CrimsonSell.copy(alpha = 0.85f)
        conf.status == ConfluenceStatus.CONFLICT -> AmberGate
        conf.status == ConfluenceStatus.ALIGNED_BIAS_WAIT -> BullionGold.copy(alpha = 0.65f)
        else -> HairlineBorder
    }
    val (badgeColor, badgeBg) = when (conf.status) {
        ConfluenceStatus.CONFLUENCE_BUY -> EmeraldBuy to EmeraldDim
        ConfluenceStatus.CONFLUENCE_SELL -> CrimsonSell to CrimsonDim
        ConfluenceStatus.CONFLICT -> AmberGate to AmberDim
        ConfluenceStatus.ALIGNED_BIAS_WAIT -> BullionGold to GoldContainer
        ConfluenceStatus.SINGLE_COMPANION -> IceCyan to CyanDim
        else -> InkSecondary to ElevatedGraphite
    }
    val dirText = conf.direction?.label ?: ""
    val badgeLabel = when {
        conf.isUndecaConfluence -> "11/11 $dirText · Skor ${conf.weightedConfidencePct}".trim()
        conf.isStrongConfluence -> "${conf.agreementCount}/${conf.totalEngines} $dirText · Skor ${conf.weightedConfidencePct}".trim()
        else -> conf.status.shortLabel
    }

    val surfaceAlpha = when {
        conf.isDecaConfluence || conf.isNonaConfluence || conf.isOctaConfluence -> 0.98f
        conf.isHeptaConfluence -> 0.94f
        conf.isHexaConfluence -> 0.88f
        conf.isPentaConfluence -> 0.82f
        isQuad -> 0.72f
        isTriple -> 0.58f
        else -> 0.42f
    }
    val borderWidth = when {
        isHighTier -> 3.dp
        isQuad -> 2.5.dp
        isTriple -> 2.dp
        conf.isStrongConfluence -> 1.5.dp
        else -> 1.dp
    }

    val buyVotes = listOf(
        snapshot.activeSignal?.direction == SignalDirection.BUY,
        apex?.let { it.isActionable && it.direction == ApexDirection.BUY } == true,
        strat?.let { it.isActionable && it.direction == ApexDirection.BUY } == true,
        pulse?.let { it.isActionable && it.direction == ApexDirection.BUY } == true,
        macro?.let { it.isActionable && !it.isMacroStale && it.direction == ApexDirection.BUY } == true,
        spectra?.let { it.isActionable && it.direction == ApexDirection.BUY } == true,
        vortex?.let { it.isActionable && it.direction == ApexDirection.BUY } == true,
        chrono?.let { it.isPrimeWindow && it.isActionable && it.direction == ApexDirection.BUY } == true,
        relVal?.let { it.onlineInputs >= 2 && it.isActionable && !it.isMacroStale && it.direction == ApexDirection.BUY } == true,
        entropy?.let { it.regimeMode != "STANDBY" && it.isActionable && it.direction == ApexDirection.BUY } == true,
        emaAdx?.let { it.stateLabel != "STANDBY" && it.isActionable && it.direction == ApexDirection.BUY } == true,
    ).count { it }

    val sellVotes = listOf(
        snapshot.activeSignal?.direction == SignalDirection.SELL,
        apex?.let { it.isActionable && it.direction == ApexDirection.SELL } == true,
        strat?.let { it.isActionable && it.direction == ApexDirection.SELL } == true,
        pulse?.let { it.isActionable && it.direction == ApexDirection.SELL } == true,
        macro?.let { it.isActionable && !it.isMacroStale && it.direction == ApexDirection.SELL } == true,
        spectra?.let { it.isActionable && it.direction == ApexDirection.SELL } == true,
        vortex?.let { it.isActionable && it.direction == ApexDirection.SELL } == true,
        chrono?.let { it.isPrimeWindow && it.isActionable && it.direction == ApexDirection.SELL } == true,
        relVal?.let { it.onlineInputs >= 2 && it.isActionable && !it.isMacroStale && it.direction == ApexDirection.SELL } == true,
        entropy?.let { it.regimeMode != "STANDBY" && it.isActionable && it.direction == ApexDirection.SELL } == true,
        emaAdx?.let { it.stateLabel != "STANDBY" && it.isActionable && it.direction == ApexDirection.SELL } == true,
    ).count { it }
    val neutralVotes = (11 - buyVotes - sellVotes).coerceAtLeast(0)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpenEngineTab() }
            .testTag("dual_engine_confluence_card"),
        shape = RoundedCornerShape(14.dp),
        color = if (conf.isStrongConfluence) badgeBg.copy(alpha = surfaceAlpha) else CarbonSurface,
        border = BorderStroke(borderWidth, borderColor)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = "KOMPARASI 11 MESIN LIVE (7 KELUARGA)",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (conf.isStrongConfluence) ChampagneGold else InkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Live ortogonal · Backtest 17 mesin (7 V1 + 7 V2 + 3 V3) di Hitung",
                        style = MaterialTheme.typography.labelSmall,
                        color = InkTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                StatusPill(
                    text = badgeLabel,
                    color = badgeColor,
                    bgColor = badgeBg,
                    showDot = conf.isStrongConfluence
                )
            }

            if (!snapshot.globalSafety.isSafeForConfluenceAlert) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(AmberDim.copy(alpha = 0.65f))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = AmberGate,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = snapshot.globalSafety.blockingReason ?: "Alert global ditahan demi keamanan.",
                        style = MaterialTheme.typography.labelSmall,
                        color = AmberGate,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Compact vote distribution strip for 1-second scan
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(ElevatedGraphite)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                VoteCountPill("BUY", buyVotes, EmeraldBuy)
                VoteCountPill("NETRAL", neutralVotes, InkSecondary)
                VoteCountPill("SELL", sellVotes, CrimsonSell)
                Text(
                    text = "Edge ${conf.calibratedEdgeScore}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                    color = if (conf.calibratedEdgeScore >= 60) EmeraldBuy else BullionGold,
                    fontWeight = FontWeight.Bold
                )
            }

            // Read-only HAKIM shadow filter indicator (does not alter live signal alerts)
            val hakimVerdict = remember(snapshot) {
                val votes = XauCommittee.buildHakimVotes(snapshot)
                val estCost = snapshot.activeSignal?.spreadAtSignal
                    ?: snapshot.quote?.spreadPrice
                    ?: Double.NaN
                val estSl = snapshot.activeSignal?.let { abs(it.entryPrice - it.stopLoss) }
                    ?: (snapshot.indicators.atrM15 * 1.5).takeIf { it.isFinite() && it > 0.0 }
                    ?: Double.NaN
                HakimShadowFilter.evaluate(
                    votes = votes,
                    costPerOzUsd = estCost,
                    slDistancePrice = estSl,
                    closedBarRegime = snapshot.regime,
                    isClosedBarRegime = XauCommittee.isClosedM15BarRegime(snapshot),
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            val hakimTint = when (hakimVerdict.decision) {
                HakimDecision.ALLOW -> EmeraldBuy
                HakimDecision.WAIT -> BullionGold
                HakimDecision.REJECT -> CrimsonSell
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(ElevatedGraphite.copy(alpha = 0.7f))
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .testTag("hakim_shadow_strip"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "HAKIM (Bayangan) · ${hakimVerdict.decision.label}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                    color = hakimTint,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = hakimVerdict.reason,
                    style = MaterialTheme.typography.labelSmall,
                    color = InkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = conf.summary,
                style = MaterialTheme.typography.bodySmall,
                color = if (conf.isStrongConfluence) InkPrimary else InkSecondary,
                maxLines = if (showDetails) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { showDetails = !showDetails }
                    .padding(horizontal = 4.dp)
                    .testTag("toggle_confluence_details"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (showDetails) "Sembunyikan rincian 11 mesin & faktor" else "Lihat rincian 11 mesin & faktor",
                    style = MaterialTheme.typography.labelLarge,
                    color = ChampagneGold
                )
                Icon(
                    imageVector = if (showDetails) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (showDetails) "Tutup rincian mesin" else "Buka rincian mesin",
                    tint = ChampagneGold
                )
            }

            AnimatedVisibility(visible = showDetails) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MetricCell(
                            label = "ZF-CORE V3 (STATISTIK)",
                            value = snapshot.activeSignal?.direction?.label ?: "TUNGGU",
                            valueColor = when (snapshot.activeSignal?.direction) {
                                SignalDirection.BUY -> EmeraldBuy
                                SignalDirection.SELL -> CrimsonSell
                                null -> BullionGold
                            },
                            subtext = snapshot.activeSignal?.let { "Playbook ${it.playbook.code}" } ?: "HTF ${snapshot.indicators.htfBias}",
                            modifier = Modifier.weight(1f)
                        )
                        MetricCell(
                            label = "APEX-Q V1 (TREN/CLV)",
                            value = apex?.let { if (it.isActionable) it.direction.label else "NETRAL" } ?: "—",
                            valueColor = directionColor(apex?.direction, apex?.isActionable == true),
                            subtext = apex?.let { "Skor ${it.convictionPct}" } ?: "Memuat…",
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MetricCell(
                            label = "STRAT-X V1 (STRUKTUR)",
                            value = strat?.let { if (it.isActionable) it.direction.label else "NETRAL" } ?: "—",
                            valueColor = directionColor(strat?.direction, strat?.isActionable == true),
                            subtext = strat?.let { "Skor ${it.convictionPct}" } ?: "Memuat…",
                            modifier = Modifier.weight(1f)
                        )
                        MetricCell(
                            label = "PULSE-V V1 (VOL/FVG)",
                            value = pulse?.let { if (it.isActionable) it.direction.label else "NETRAL" } ?: "—",
                            valueColor = directionColor(pulse?.direction, pulse?.isActionable == true),
                            subtext = pulse?.let { "Skor ${it.convictionPct}" } ?: "Memuat…",
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MetricCell(
                            label = "MACRO-X V1 (MAKRO)",
                            value = macro?.let { if (it.isActionable) it.direction.label else "NETRAL" } ?: "—",
                            valueColor = directionColor(macro?.direction, macro?.isActionable == true),
                            subtext = macro?.let { "Skor ${it.convictionPct} · DXY/10Y" } ?: "Memuat…",
                            modifier = Modifier.weight(1f)
                        )
                        MetricCell(
                            label = "SPECTRA-Z V1 (M5/LELANG)",
                            value = spectra?.let { if (it.isActionable) it.direction.label else "NETRAL" } ?: "—",
                            valueColor = directionColor(spectra?.direction, spectra?.isActionable == true),
                            subtext = spectra?.let { "Skor ${it.convictionPct} · ${it.m5MicroState}" } ?: "Memuat…",
                            modifier = Modifier.weight(1f)
                        )
                    }

                    MetricCell(
                        label = "VORTEX-M V1 (VR4 · SAR · MFI · OB · POC)",
                        value = vortex?.let { if (it.isActionable) it.direction.label else "NETRAL" } ?: "—",
                        valueColor = directionColor(vortex?.direction, vortex?.isActionable == true),
                        subtext = vortex?.let { "Skor ${it.convictionPct} · ${it.orderBlockState} · VR ${String.format(Locale.US, "%.2f", it.varianceRatio)}" } ?: "Memuat…",
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MetricCell(
                            label = "CHRONO-F V1 (SESI/FIX)",
                            value = chrono?.let {
                                when {
                                    !it.isPrimeWindow -> "SIAGA"
                                    it.isActionable -> it.direction.label
                                    else -> "NETRAL"
                                }
                            } ?: "—",
                            valueColor = directionColor(chrono?.direction, chrono?.isPrimeWindow == true && chrono.isActionable),
                            subtext = chrono?.let {
                                if (!it.isPrimeWindow) it.windowLabel
                                else "Skor ${it.convictionPct} · ${it.asianSweepState}"
                            } ?: "Memuat…",
                            modifier = Modifier.weight(1f)
                        )
                        MetricCell(
                            label = "RELVAL-G V1 (RELVAL)",
                            value = relVal?.let {
                                when {
                                    it.onlineInputs < 2 -> "OFFLINE"
                                    it.isActionable -> it.direction.label
                                    else -> "NETRAL"
                                }
                            } ?: "—",
                            valueColor = directionColor(relVal?.direction, relVal?.onlineInputs?.let { it >= 2 } == true && relVal.isActionable),
                            subtext = relVal?.let {
                                if (it.onlineInputs < 2) "${it.onlineInputs}/4 feed aktif"
                                else "Skor ${it.convictionPct} · ${it.onlineInputs}/4 aset"
                            } ?: "Memuat…",
                            modifier = Modifier.weight(1f)
                        )
                    }

                    MetricCell(
                        label = "ENTROPY-K V1 (FISIKA / KALMAN)",
                        value = entropy?.let {
                            when {
                                it.regimeMode == "STANDBY" -> "STANDBY"
                                it.isActionable -> "${it.direction.label} · Skor ${it.convictionPct}"
                                else -> "NETRAL (${it.regimeMode})"
                            }
                        } ?: "—",
                        valueColor = when {
                            entropy == null || entropy.regimeMode == "STANDBY" -> InkSecondary
                            entropy.isActionable && entropy.direction == ApexDirection.BUY -> EmeraldBuy
                            entropy.isActionable && entropy.direction == ApexDirection.SELL -> CrimsonSell
                            else -> IceCyan
                        },
                        subtext = entropy?.let {
                            String.format(
                                Locale.US,
                                "H %.2f · PE %.2f · v %+.1fbps · %s · Skew %+.2f",
                                it.hurstExponent, it.permEntropy, it.kalmanVelocityBps, it.changePointLabel, it.tailSkewness
                            )
                        } ?: "Memuat 5 pilar fisika kuantitatif…",
                        modifier = Modifier.fillMaxWidth()
                    )

                    MetricCell(
                        label = "EMAX-17 V1 (EMA 17/65 · ADX · RSI)",
                        value = emaAdx?.let {
                            when {
                                it.stateLabel == "STANDBY" -> "STANDBY"
                                it.isActionable -> "${it.direction.label} · Skor ${it.convictionPct}"
                                else -> "NETRAL (${it.stateLabel})"
                            }
                        } ?: "—",
                        valueColor = when {
                            emaAdx == null || emaAdx.stateLabel == "STANDBY" -> InkSecondary
                            emaAdx.isActionable && emaAdx.direction == ApexDirection.BUY -> EmeraldBuy
                            emaAdx.isActionable && emaAdx.direction == ApexDirection.SELL -> CrimsonSell
                            else -> IceCyan
                        },
                        subtext = emaAdx?.let {
                            String.format(
                                Locale.US,
                                "EMA %.1f/%.1f · ADX %.1f · RSI %.1f · ATR %.2f",
                                it.emaFast, it.emaSlow, it.adx14, it.rsi14, it.atr14
                            )
                        } ?: "Memuat EMA 17/65 + Wilder ADX/RSI…",
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (conf.familyCount > 0) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(ElevatedGraphite)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (conf.sameFamilyDampened) {
                                    "Diversitas: ${conf.familyCount}/${conf.totalFamilies} keluarga (redaman 0.75×)"
                                } else {
                                    "Diversitas: ${conf.familyCount}/${conf.totalFamilies} keluarga strategi"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (conf.sameFamilyDampened) AmberGate else IceCyan
                            )
                        }
                    }

                    // Data-driven factor pill strips
                    val factorGroups = buildList {
                        apex?.factors?.takeIf { it.isNotEmpty() }?.let { list ->
                            add(
                                FactorGroupRow(
                                    "APEX-Q (Supertrend · HMA · LinReg · Donchian · CLV)",
                                    list.map { f ->
                                        val lbl = when (f.id) {
                                            "supertrend" -> "ST"
                                            "hma16" -> "HMA"
                                            "linreg" -> "LR"
                                            "donchian" -> "DON"
                                            else -> "CLV"
                                        }
                                        FactorChipData(lbl, voteColor(f.vote))
                                    }
                                )
                            )
                        }
                        strat?.factors?.takeIf { it.isNotEmpty() }?.let { list ->
                            add(
                                FactorGroupRow(
                                    "STRAT-X (BOS · Ichimoku · MACD · Stoch · H1)",
                                    list.map { f ->
                                        val lbl = when (f.id) {
                                            "bos" -> "BOS"
                                            "ichimoku" -> "ICH"
                                            "macd" -> "MACD"
                                            "stoch" -> "STO"
                                            else -> "H1S"
                                        }
                                        FactorChipData(lbl, voteColor(f.vote))
                                    }
                                )
                            )
                        }
                        pulse?.factors?.takeIf { it.isNotEmpty() }?.let { list ->
                            add(
                                FactorGroupRow(
                                    "PULSE-V (Squeeze · FVG · ROC · Impuls · H1 Vol)",
                                    list.map { f ->
                                        val lbl = when (f.id) {
                                            "squeeze" -> "SQZ"
                                            "fvg" -> "FVG"
                                            "roc" -> "ROC"
                                            "impulse" -> "IMP"
                                            else -> "H1V"
                                        }
                                        FactorChipData(lbl, voteColor(f.vote))
                                    }
                                )
                            )
                        }
                        macro?.factors?.takeIf { it.isNotEmpty() }?.let { list ->
                            add(
                                FactorGroupRow(
                                    "MACRO-X (DXY · US10Y · Silver · SMT · Likuiditas)",
                                    list.map { f ->
                                        val lbl = when (f.id) {
                                            "dxy" -> "DXY"
                                            "us10y" -> "10Y"
                                            "silver" -> "XAG"
                                            "smt" -> "SMT"
                                            else -> "LIQ"
                                        }
                                        val col = if (f.id == "liq") {
                                            if (macro.isLiquidityHealthy) EmeraldBuy else AmberGate
                                        } else voteColor(f.vote)
                                        FactorChipData(lbl, col)
                                    }
                                )
                            )
                        }
                        spectra?.factors?.takeIf { it.isNotEmpty() }?.let { list ->
                            add(
                                FactorGroupRow(
                                    "SPECTRA-Z (Aroon · CCI · Fisher · Ekilibrium · M5)",
                                    list.map { f ->
                                        val lbl = when (f.id) {
                                            "aroon" -> "ARN"
                                            "cci" -> "CCI"
                                            "fisher" -> "FSH"
                                            "pivot" -> "EQB"
                                            else -> "M5"
                                        }
                                        FactorChipData(lbl, voteColor(f.vote))
                                    }
                                )
                            )
                        }
                        vortex?.factors?.takeIf { it.isNotEmpty() }?.let { list ->
                            add(
                                FactorGroupRow(
                                    "VORTEX-M (VR4 · SAR · MFI · OB · POC)",
                                    list.map { f ->
                                        val lbl = when (f.id) {
                                            "vr4" -> "VR4"
                                            "psar" -> "SAR"
                                            "mfi14" -> "MFI"
                                            "ob" -> "OB"
                                            else -> "POC"
                                        }
                                        FactorChipData(lbl, voteColor(f.vote))
                                    }
                                )
                            )
                        }
                        chrono?.factors?.takeIf { it.isNotEmpty() }?.let { list ->
                            add(
                                FactorGroupRow(
                                    "CHRONO-F (SWP · FIX · ORB · DRF · LIQ)",
                                    list.map { f ->
                                        val lbl = when (f.id) {
                                            "asia_sweep" -> "SWP"
                                            "fix_window" -> "FIX"
                                            "orb" -> "ORB"
                                            "sess_drift" -> "DRF"
                                            else -> "LIQ"
                                        }
                                        FactorChipData(lbl, voteColor(f.vote))
                                    }
                                )
                            )
                        }
                        relVal?.factors?.takeIf { it.isNotEmpty() }?.let { list ->
                            add(
                                FactorGroupRow(
                                    "RELVAL-G (GSR · ALP · 10Y · BAS · DSP)",
                                    list.map { f ->
                                        val lbl = when (f.id) {
                                            "gsr_rel" -> "GSR"
                                            "dxy_alpha" -> "ALP"
                                            "yield_el" -> "10Y"
                                            "basis_z" -> "BAS"
                                            else -> "DSP"
                                        }
                                        FactorChipData(lbl, voteColor(f.vote))
                                    }
                                )
                            )
                        }
                    }

                    factorGroups.forEach { group ->
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(group.title, style = MaterialTheme.typography.labelSmall, color = InkTertiary)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                group.chips.forEach { chip ->
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(chip.color.copy(alpha = 0.14f))
                                            .padding(vertical = 4.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = chip.shortLabel,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                            color = chip.color,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Shadow Live: ${snapshot.shadowSummary}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                        color = IceCyan
                    )
                    Text(
                        text = snapshot.adaptiveWeightsSummary,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                        color = BullionGold
                    )
                }
            }

            Text(
                text = "Peringkat live lengkap 11 mesin tersedia di tab Sinyal · 17 evaluasi BT di tab Hitung.",
                style = MaterialTheme.typography.labelSmall,
                color = InkTertiary
            )
        }
    }
}

@Composable
private fun VoteCountPill(label: String, count: Int, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "$label ",
            style = MaterialTheme.typography.labelSmall,
            color = InkTertiary
        )
        Text(
            text = "$count",
            style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFont),
            color = color,
            fontWeight = FontWeight.ExtraBold
        )
    }
}
