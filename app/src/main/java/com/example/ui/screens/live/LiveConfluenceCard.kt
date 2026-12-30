package com.example.ui.screens.live

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.remember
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
import com.example.core.ApexDirection
import com.example.core.ConfluenceStatus
import com.example.core.DualEngineConfluence
import com.example.core.EngineSnapshot
import com.example.core.HakimDecision
import com.example.core.HakimShadowFilter
import com.example.core.SignalDirection
import com.example.core.XauCommittee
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
import kotlin.math.abs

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
    val tournamentSignals = snapshot.tournamentSignals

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

    val buyVotes = tournamentSignals.count { it.isActionable && it.direction == ApexDirection.BUY }
    val sellVotes = tournamentSignals.count { it.isActionable && it.direction == ApexDirection.SELL }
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
                        text = "KOMPARASI 11 MESIN ORTOGONAL (${conf.totalFamilies} KELUARGA)",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (conf.isStrongConfluence) ChampagneGold else InkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Kausal tanpa V1 · 21 evaluasi backtest (V3/V2/Ortogonal) di Hitung",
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
                    text = if (showDetails) "Sembunyikan rincian 11 mesin ortogonal" else "Lihat rincian 11 mesin ortogonal",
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
                    tournamentSignals.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            pair.forEach { sig ->
                                val family = DualEngineConfluence.familyFor(sig.engineId)
                                MetricCell(
                                    label = "${sig.engineName} (${family.label})",
                                    value = when {
                                        sig.gateReason == "WARMUP" -> "WARMUP"
                                        sig.isActionable -> "${sig.direction.label} · ${sig.convictionPct}"
                                        else -> "WAIT"
                                    },
                                    valueColor = directionColor(sig.direction, sig.isActionable),
                                    subtext = if (sig.gateReason != "WARMUP") {
                                        "${sig.primaryMetricLabel}: ${sig.primaryMetricValue}"
                                    } else "Warmup data",
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (pair.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }

                    if (conf.v2Summary.isNotBlank() || conf.v3Summary.isNotBlank()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(ElevatedGraphite)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            if (conf.v2Summary.isNotBlank()) {
                                Text(conf.v2Summary, style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont), color = IceCyan)
                            }
                            if (conf.v3Summary.isNotBlank()) {
                                Text(conf.v3Summary, style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont), color = BullionGold)
                            }
                        }
                    }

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
                text = "Peringkat live lengkap 11 mesin ortogonal tersedia di tab Sinyal · 21 evaluasi BT di tab Hitung.",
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
