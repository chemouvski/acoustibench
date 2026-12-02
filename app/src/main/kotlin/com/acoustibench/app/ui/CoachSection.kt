package com.acoustibench.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.acoustibench.core.acoustics.FrequencyBand
import com.acoustibench.core.ai.CoachAction
import com.acoustibench.core.ai.CoachDecisionTranscript
import com.acoustibench.core.ai.CoachMode
import com.acoustibench.core.ai.FrontierProvider
import com.acoustibench.core.ai.TranscriptStepStatus
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.TextArea
import com.pico.spatial.ui.design.TextField
import java.util.Locale

private val QUICK_COACH_PROMPTS =
    listOf(
        "Fix early reflections at the desk using 3 panels",
        "Reduce flutter echo between parallel walls with 4 panels",
        "Tame high RT60 across 250 Hz - 4 kHz with 6 panels",
    )

@Composable
fun CoachSection(
    controller: AcoustiControlController,
    modifier: Modifier = Modifier,
) {
    val state = controller.acoustiState
    val pending = state.pendingPlan
    val coachScope = rememberCoroutineScope()
    val isLiveMode = controller.selectedCoachMode == CoachMode.LIVE_FRONTIER

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (pending != null) {
            val currentRt1k = state.currentAnalysis.bandMetrics.getValue(FrequencyBand.MID_1000).eyringRt60SecondsEstimate
            val previewRt1k = pending.previewAnalysis.bandMetrics.getValue(FrequencyBand.MID_1000).eyringRt60SecondsEstimate
            val deltaRt1k = previewRt1k - currentRt1k

            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .background(AcoustiColors.PrimaryContainer.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
                        .border(1.dp, AcoustiColors.Primary, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AcoustiText(
                    text = "Staged Ghost Preview (${pending.plan.mode.name})",
                    style = PicoTheme.typography.titleSmall,
                    color = AcoustiColors.Primary,
                )
                AcoustiText(
                    text = pending.plan.summary,
                    style = PicoTheme.typography.bodySmall,
                    color = AcoustiColors.OnSurface,
                )
                AcoustiText(
                    text =
                        String.format(
                            Locale.US,
                            "Preview 1 kHz Eyring RT60: %.2f s -> %.2f s (%+.2f s) • Panels: %d -> %d",
                            currentRt1k,
                            previewRt1k,
                            deltaRt1k,
                            state.currentScene.baffles.size,
                            pending.previewScene.baffles.size,
                        ),
                    style = PicoTheme.typography.labelMedium,
                    color = AcoustiColors.Secondary,
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AcoustiPrimaryButton(
                        text = "Apply Plan",
                        onClick = { controller.applyPendingPlan() },
                    )
                    AcoustiOutlinedButton(
                        text = "Discard",
                        onClick = { controller.rejectPendingPlan() },
                    )
                }

                pending.plan.actions.forEach { action ->
                    val line =
                        when (action) {
                            is CoachAction.ExplainIssue -> "[${action.issueCode}] ${action.explanation}"
                            is CoachAction.AddBaffle ->
                                "+ Add ${action.baffleId} (${action.materialId}) on ${action.mountedWall?.name ?: "FREESTANDING"} — ${action.rationale}"
                            is CoachAction.MoveBaffle -> "~ Move ${action.baffleId} — ${action.rationale}"
                            is CoachAction.RemoveBaffle -> "- Remove ${action.baffleId} — ${action.rationale}"
                            is CoachAction.UpdateBaffleMaterial -> "* Update ${action.baffleId} -> ${action.materialId} — ${action.rationale}"
                            is CoachAction.SetWallMaterial -> "* Wall ${action.wall.name} -> ${action.materialId} — ${action.rationale}"
                            is CoachAction.SetSourcePosition -> "~ Move source ${action.sourceId} — ${action.rationale}"
                        }
                    AcoustiText(
                        text = line,
                        style = PicoTheme.typography.bodySmall,
                        color = AcoustiColors.OnSurfaceVariant,
                    )
                }
            }
        }

        controller.lastCoachTranscript?.let { transcript ->
            CoachDecisionTranscriptPanel(
                transcript = transcript,
                expanded = controller.showCoachTranscript,
                onToggleExpanded = { controller.toggleCoachTranscriptVisible() },
            )
        }

        SectionCard(title = "AI Acoustic Coach") {
            AcoustiText(
                text =
                    if (isLiveMode) {
                        "Active: Live Frontier (${controller.coachProvider.name} / ${controller.coachModelInput.ifBlank { "default" }}) — validates JSON via CoachPlanValidator with repair & offline fallback."
                    } else {
                        "Active: Offline Demo Coach — deterministic rule-based coach runs locally via :core-ai and validates every placement."
                    },
                style = PicoTheme.typography.bodySmall,
                color = AcoustiColors.OnSurfaceVariant,
            )

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                AcoustiSelectableChip(
                    text = "Offline Demo Coach (no API key)",
                    selected = controller.selectedCoachMode == CoachMode.OFFLINE_DEMO,
                    enabled = !controller.isCoachRunning,
                    onClick = { controller.selectCoachMode(CoachMode.OFFLINE_DEMO) },
                )
                AcoustiSelectableChip(
                    text = "Live Frontier Coach",
                    selected = controller.selectedCoachMode == CoachMode.LIVE_FRONTIER,
                    enabled = controller.canUseLiveCoach && !controller.isCoachRunning,
                    onClick = { controller.selectCoachMode(CoachMode.LIVE_FRONTIER) },
                )
            }

            if (!controller.canUseLiveCoach) {
                AcoustiText(
                    text = "Live Frontier Coach is disabled until you enter an API key in Live API Setup (memory-only) or local.properties.",
                    style = PicoTheme.typography.labelSmall,
                    color = AcoustiColors.Tertiary,
                )
            }

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AcoustiPrimaryButton(
                    text = if (controller.isCoachRunning) "Running Coach..." else "Ask Acoustic Coach",
                    enabled = !controller.isCoachRunning,
                    onClick = { controller.launchCoach(coachScope) },
                )
                val setupLabel =
                    when {
                        controller.showLiveConfig -> "Hide Live API Setup"
                        controller.canUseLiveCoach -> "Live API Setup (Key Set)"
                        else -> "Live API Setup (No Key)"
                    }
                AcoustiOutlinedButton(
                    text = setupLabel,
                    onClick = { controller.toggleLiveConfigVisible() },
                    enabled = !controller.isCoachRunning,
                )
                if (controller.canUseLiveCoach) {
                    AcoustiTextButton(
                        text = "Clear Key",
                        onClick = { controller.clearCoachApiKey() },
                        enabled = !controller.isCoachRunning,
                    )
                }
            }

            if (controller.isCoachRunning) {
                AcoustiText(
                    text = "Validating plan off main thread...",
                    style = PicoTheme.typography.labelSmall,
                    color = AcoustiColors.PrimaryTextAccent,
                )
            }

            controller.coachFallbackNote?.let { fallbackMsg ->
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .background(AcoustiColors.Tertiary.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
                            .border(1.dp, AcoustiColors.Tertiary, RoundedCornerShape(8.dp))
                            .padding(8.dp),
                ) {
                    AcoustiText(
                        text = fallbackMsg,
                        style = PicoTheme.typography.bodySmall,
                        color = AcoustiColors.Tertiary,
                    )
                }
            }

            controller.coachErrorMessage?.let { errMsg ->
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .background(AcoustiColors.Error.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
                            .border(1.dp, AcoustiColors.Error, RoundedCornerShape(8.dp))
                            .padding(8.dp),
                ) {
                    AcoustiText(
                        text = errMsg,
                        style = PicoTheme.typography.bodySmall,
                        color = AcoustiColors.Error,
                    )
                }
            }

            controller.coachStatusMessage?.let { status ->
                AcoustiText(
                    text = status,
                    style = PicoTheme.typography.bodySmall,
                    color = AcoustiColors.Primary,
                )
            }

            if (controller.showLiveConfig) {
                LiveCoachConfigBox(controller = controller)
            }

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                QUICK_COACH_PROMPTS.forEach { prompt ->
                    AcoustiActionChip(
                        text = prompt,
                        enabled = !controller.isCoachRunning,
                        onClick = { controller.launchCoach(coachScope, prompt) },
                    )
                }
            }

            AcoustiText(
                text = "Acoustic Goal",
                style = PicoTheme.typography.labelMedium,
                color = AcoustiColors.OnSurfaceVariant,
            )

            TextArea(
                value = controller.coachGoalInput,
                onValueChange = controller::updateCoachGoal,
                modifier = Modifier.fillMaxWidth().height(72.dp),
                enabled = !controller.isCoachRunning,
            )
        }
    }
}

@Composable
private fun LiveCoachConfigBox(controller: AcoustiControlController) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(AcoustiColors.Surface, RoundedCornerShape(10.dp))
                .border(1.dp, AcoustiColors.Outline, RoundedCornerShape(10.dp))
                .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AcoustiText(
            text = "Live Frontier Settings (kept in memory only, never saved or logged)",
            style = PicoTheme.typography.labelSmall,
            color = AcoustiColors.PrimaryTextAccent,
        )

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            AcoustiSelectableChip(
                text = "Gemini",
                selected = controller.coachProvider == FrontierProvider.GEMINI,
                enabled = !controller.isCoachRunning,
                onClick = { controller.selectCoachProvider(FrontierProvider.GEMINI) },
            )
            AcoustiSelectableChip(
                text = "OpenAI-Compatible",
                selected = controller.coachProvider == FrontierProvider.OPENAI_COMPATIBLE,
                enabled = !controller.isCoachRunning,
                onClick = { controller.selectCoachProvider(FrontierProvider.OPENAI_COMPATIBLE) },
            )
        }

        AcoustiText(
            text = "Model Name",
            style = PicoTheme.typography.labelSmall,
            color = AcoustiColors.OnSurfaceVariant,
        )
        TextField(
            value = controller.coachModelInput,
            onValueChange = controller::updateCoachModel,
            modifier = Modifier.fillMaxWidth(),
            placeholder = {
                AcoustiText(
                    text = CoachRuntimeDefaults.defaultModelFor(controller.coachProvider),
                    style = PicoTheme.typography.bodySmall,
                    color = AcoustiColors.ButtonDisabledText,
                )
            },
            enabled = !controller.isCoachRunning,
            singleLine = true,
        )

        AcoustiText(
            text = "Optional Custom Endpoint",
            style = PicoTheme.typography.labelSmall,
            color = AcoustiColors.OnSurfaceVariant,
        )
        TextField(
            value = controller.coachEndpointInput,
            onValueChange = controller::updateCoachEndpoint,
            modifier = Modifier.fillMaxWidth(),
            placeholder = {
                AcoustiText(
                    text = "Default provider URL if blank",
                    style = PicoTheme.typography.bodySmall,
                    color = AcoustiColors.ButtonDisabledText,
                )
            },
            enabled = !controller.isCoachRunning,
            singleLine = true,
        )

        AcoustiText(
            text = "API Key (masked, memory-only)",
            style = PicoTheme.typography.labelSmall,
            color = AcoustiColors.OnSurfaceVariant,
        )
        TextField(
            value = controller.coachApiKey,
            onValueChange = controller::updateCoachApiKey,
            modifier = Modifier.fillMaxWidth(),
            placeholder = {
                AcoustiText(
                    text = "Paste API key to enable Live Frontier Coach",
                    style = PicoTheme.typography.bodySmall,
                    color = AcoustiColors.ButtonDisabledText,
                )
            },
            enabled = !controller.isCoachRunning,
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
        )
    }
}

@Composable
private fun CoachDecisionTranscriptPanel(
    transcript: CoachDecisionTranscript,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
) {
    val cardShape = RoundedCornerShape(12.dp)
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(cardShape)
                .background(AcoustiColors.SurfaceVariant, cardShape)
                .border(1.dp, AcoustiColors.Outline, cardShape)
                .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpanded),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f).padding(end = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                AcoustiText(
                    text = "How the Coach Decided",
                    style = PicoTheme.typography.titleSmall,
                    color = AcoustiColors.OnSurface,
                )
                AcoustiText(
                    text = transcript.headline,
                    style = PicoTheme.typography.labelSmall,
                    color = AcoustiColors.PrimaryTextAccent,
                )
            }
            AcoustiOutlinedButton(
                text = if (expanded) "Hide Steps" else "Show Steps",
                onClick = onToggleExpanded,
            )
        }

        if (expanded) {
            AcoustiText(
                text = "Loop: Prompt -> Model JSON -> Validator -> Repair Retry -> Validated Plan",
                style = PicoTheme.typography.labelSmall,
                color = AcoustiColors.OnSurfaceVariant,
            )
            transcript.steps.forEach { step ->
                val accent =
                    when (step.status) {
                        TranscriptStepStatus.INFO -> AcoustiColors.Primary
                        TranscriptStepStatus.PASS -> AcoustiColors.Secondary
                        TranscriptStepStatus.WARN -> AcoustiColors.Tertiary
                        TranscriptStepStatus.ERROR -> AcoustiColors.Error
                    }
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .background(AcoustiColors.Surface, RoundedCornerShape(8.dp))
                            .border(1.dp, accent.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    AcoustiText(
                        text = "${step.index}. [${step.stage}] ${step.title}",
                        style = PicoTheme.typography.labelMedium,
                        color = accent,
                    )
                    AcoustiText(
                        text = step.detail,
                        style = PicoTheme.typography.bodySmall,
                        color = AcoustiColors.OnSurfaceVariant,
                    )
                }
            }
        }
    }
}
