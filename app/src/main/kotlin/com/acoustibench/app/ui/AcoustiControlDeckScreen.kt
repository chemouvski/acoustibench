package com.acoustibench.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.acoustibench.app.spatial.AppSpaceMode
import com.acoustibench.core.acoustics.AcousticAnalysisResult
import com.acoustibench.core.acoustics.AcousticSolver
import com.acoustibench.core.acoustics.FlutterSeverity
import com.acoustibench.core.acoustics.FrequencyBand
import com.acoustibench.core.acoustics.RoomPresets
import com.acoustibench.core.state.AcoustiComparison
import com.acoustibench.core.state.ComparisonMode
import com.pico.spatial.ui.design.PicoTheme
import java.util.Locale

@Composable
fun AcoustiControlDeckScreen(
    controller: AcoustiControlController,
    modifier: Modifier = Modifier,
) {
    val state = controller.acoustiState
    val displayedScene = state.displayedScene
    val displayedAnalysis = state.displayedAnalysis

    val deckShape = RoundedCornerShape(20.dp)
    Box(
        modifier =
            modifier
                .fillMaxSize()
                .clip(deckShape)
                .background(AcoustiColors.Background, deckShape)
                .border(1.dp, AcoustiColors.Outline.copy(alpha = 0.55f), deckShape),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            HeaderBar(controller = controller)

            if (controller.showQuickStart) {
                QuickStartBanner(onDismiss = { controller.setQuickStartVisible(false) })
            }

            state.lastError?.let { errorMsg ->
                ErrorBanner(message = errorMsg, onDismiss = { controller.clearError() })
            }

            AcousticKpiStrip(
                analysis = displayedAnalysis,
                comparison = state.comparison,
                comparisonMode = state.comparisonMode,
            )

            RoomFloorplanCanvas(
                scene = displayedScene,
                analysis = displayedAnalysis,
                pendingPlan = state.pendingPlan,
                selectedBaffleId = controller.selectedBaffleId,
                selectedSourceId = controller.selectedSourceId,
            )

            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .background(AcoustiColors.SurfaceVariant, RoundedCornerShape(12.dp))
                        .border(1.dp, AcoustiColors.Outline, RoundedCornerShape(12.dp))
                        .padding(6.dp)
                        .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ControlDeckTab.entries.forEach { tab ->
                    AcoustiSelectableChip(
                        text = tab.title,
                        selected = tab == controller.activeTab,
                        onClick = { controller.selectTab(tab) },
                    )
                }
            }

            when (controller.activeTab) {
                ControlDeckTab.ROOM_AND_PANELS -> MaterialsAndBafflesSection(controller = controller)
                ControlDeckTab.AI_COACH -> CoachSection(controller = controller)
                ControlDeckTab.AUDIO_AND_PRESETS -> AudioAndPresetsSection(controller = controller)
            }
        }
    }
}

@Composable
private fun HeaderBar(controller: AcoustiControlController) {
    val state = controller.acoustiState
    val isFullSpace = controller.containerStatus.spaceMode == AppSpaceMode.FULL_SPACE

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                AcoustiText(
                    text = "AcoustiBench Control Deck",
                    style = PicoTheme.typography.titleLarge,
                    color = AcoustiColors.OnBackground,
                )
                AcoustiText(
                    text = "Active Room: ${state.displayedScene.name} (${state.comparisonMode.name})",
                    style = PicoTheme.typography.labelMedium,
                    color = AcoustiColors.Primary,
                )
            }
            AcoustiTextButton(
                text = if (controller.showQuickStart) "Hide Guide" else "Guide",
                onClick = { controller.setQuickStartVisible(!controller.showQuickStart) },
            )
        }

        // Preset selector row
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            RoomPresets.all.forEach { preset ->
                AcoustiSelectableChip(
                    text = preset.name,
                    selected = preset.id == state.currentScene.id,
                    onClick = { controller.selectPreset(preset) },
                )
            }
        }

        // Action toolbar
        val comparisonLabel =
            when (state.comparisonMode) {
                ComparisonMode.AFTER_CURRENT -> "View: After (Tap for Before)"
                ComparisonMode.BEFORE_BASELINE -> "View: Before (Tap for After)"
            }
        val stageToggleLabel =
            if (controller.containerStatus.volumetricStageOpen) {
                "Close 3D Stage"
            } else {
                "Open 3D Stage"
            }
        if (isFullSpace) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                AcoustiPrimaryButton(
                    text = comparisonLabel,
                    onClick = { controller.toggleBeforeAfter() },
                )

                AcoustiOutlinedButton(
                    text = stageToggleLabel,
                    onClick = { controller.toggleVolumetricStage() },
                )

                AcoustiOutlinedButton(
                    text = "Exit Full Space",
                    onClick = { controller.toggleSpaceMode() },
                )
            }

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                AcoustiOutlinedButton(
                    text = "Undo",
                    onClick = { controller.undo() },
                    enabled = state.canUndo,
                )

                AcoustiOutlinedButton(
                    text = "Redo",
                    onClick = { controller.redo() },
                    enabled = state.canRedo,
                )

                AcoustiOutlinedButton(
                    text = "Set Baseline",
                    onClick = { controller.captureBaseline() },
                )
            }
        } else {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                AcoustiOutlinedButton(
                    text = "Undo",
                    onClick = { controller.undo() },
                    enabled = state.canUndo,
                )

                AcoustiOutlinedButton(
                    text = "Redo",
                    onClick = { controller.redo() },
                    enabled = state.canRedo,
                )

                AcoustiPrimaryButton(
                    text = comparisonLabel,
                    onClick = { controller.toggleBeforeAfter() },
                )

                AcoustiOutlinedButton(
                    text = "Set Baseline",
                    onClick = { controller.captureBaseline() },
                )

                AcoustiOutlinedButton(
                    text = stageToggleLabel,
                    onClick = { controller.toggleVolumetricStage() },
                )

                AcoustiOutlinedButton(
                    text = "Full Space",
                    onClick = { controller.toggleSpaceMode() },
                )
            }
        }
    }
}

@Composable
private fun QuickStartBanner(onDismiss: () -> Unit) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(AcoustiColors.SecondaryContainer.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                .border(1.dp, AcoustiColors.Secondary, RoundedCornerShape(10.dp))
                .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AcoustiText(
                text = "Quick Start (3 Steps)",
                style = PicoTheme.typography.labelLarge,
                color = AcoustiColors.Secondary,
            )
            AcoustiTextButton(text = "Dismiss", onClick = onDismiss)
        }
        AcoustiText(
            text = "1. Pick a room preset above or adjust wall surfaces & add panels in Room & Panels.\n" +
                "2. Open AI Coach to stage validated treatments with Offline Demo Coach.\n" +
                "3. Toggle Before / After to inspect RT60, clarity, and flutter echo deltas.",
            style = PicoTheme.typography.bodySmall,
            color = AcoustiColors.OnSurface,
        )
    }
}

@Composable
private fun ErrorBanner(
    message: String,
    onDismiss: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(AcoustiColors.Error.copy(alpha = 0.18f), RoundedCornerShape(10.dp))
                .border(1.dp, AcoustiColors.Error, RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AcoustiText(
            text = message,
            style = PicoTheme.typography.bodySmall,
            color = AcoustiColors.Error,
            modifier = Modifier.weight(1f),
        )
        AcoustiTextButton(text = "Dismiss", onClick = onDismiss)
    }
}

@Composable
private fun AcousticKpiStrip(
    analysis: AcousticAnalysisResult,
    comparison: AcoustiComparison,
    comparisonMode: ComparisonMode,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(AcoustiColors.SurfaceVariant, RoundedCornerShape(12.dp))
                .border(1.dp, AcoustiColors.Outline, RoundedCornerShape(12.dp))
                .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FrequencyBand.entries.forEach { band ->
                val m = analysis.bandMetrics.getValue(band)
                val delta = comparison.bandDeltas.getValue(band)
                val deltaSuffix =
                    if (comparisonMode == ComparisonMode.AFTER_CURRENT && kotlin.math.abs(delta.eyringRt60DeltaSeconds) >= 0.005) {
                        String.format(Locale.US, " (%+.2fs)", delta.eyringRt60DeltaSeconds)
                    } else {
                        ""
                    }
                KpiChip(
                    title = "Eyring ${band.label}",
                    value = String.format(Locale.US, "%.2f s%s", m.eyringRt60SecondsEstimate, deltaSuffix),
                    subtitle = String.format(Locale.US, "Sabine %.2fs • C50 %.1fdB", m.sabineRt60SecondsEstimate, m.diffuseClarityC50DbEstimate),
                )
            }

            val mid = analysis.bandMetrics.getValue(FrequencyBand.MID_1000)
            KpiChip(
                title = "Clarity & Crossover",
                value = String.format(Locale.US, "C80 %.1f dB", mid.diffuseClarityC80DbEstimate),
                subtitle = String.format(Locale.US, "Schroeder %.0f Hz", analysis.schroederFrequencyHzEstimate),
            )

            KpiChip(
                title = "Treatment Coverage",
                value = "${analysis.panelCount} panels",
                subtitle = String.format(Locale.US, "%.2f m² treated", analysis.treatedAreaSqM),
            )
        }

        val flutterSummary =
            if (analysis.flutterEchoRisks.isEmpty()) {
                "Flutter Echo: None flagged"
            } else {
                "Flutter Risk: " +
                    analysis.flutterEchoRisks.joinToString(", ") { risk ->
                        val tag = if (risk.severity == FlutterSeverity.HIGH) "HIGH" else "MOD"
                        "${risk.wallA.name}/${risk.wallB.name} ($tag)"
                    }
            }
        AcoustiText(
            text = flutterSummary,
            style = PicoTheme.typography.labelMedium,
            color =
                if (analysis.flutterEchoRisks.isEmpty()) {
                    AcoustiColors.Secondary
                } else {
                    AcoustiColors.Tertiary
                },
        )
        AcoustiText(
            text = AcousticSolver.ESTIMATE_DISCLAIMER,
            style = PicoTheme.typography.labelSmall,
            color = AcoustiColors.OnSurfaceVariant,
        )
    }
}

@Composable
private fun KpiChip(
    title: String,
    value: String,
    subtitle: String,
) {
    Column(
        modifier =
            Modifier
                .background(AcoustiColors.Surface, RoundedCornerShape(10.dp))
                .border(1.dp, AcoustiColors.Outline, RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        AcoustiText(
            text = title,
            style = PicoTheme.typography.labelSmall,
            color = AcoustiColors.OnSurfaceVariant,
        )
        AcoustiText(
            text = value,
            style = PicoTheme.typography.titleSmall,
            color = AcoustiColors.OnSurface,
        )
        AcoustiText(
            text = subtitle,
            style = PicoTheme.typography.labelSmall,
            color = AcoustiColors.Primary,
        )
    }
}
