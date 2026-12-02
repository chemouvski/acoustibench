package com.acoustibench.app.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.acoustibench.app.spatial.AudioLoopTrack
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.TextArea
import java.util.Locale

@Composable
fun AudioAndPresetsSection(
    controller: AcoustiControlController,
    modifier: Modifier = Modifier,
) {
    val scene = controller.acoustiState.displayedScene
    val analysis = controller.acoustiState.displayedAnalysis
    val audioState = controller.audioState
    val containerStatus = controller.containerStatus
    val envStatus = controller.environmentStatus

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Audio Transport & Occlusion Telemetry
        SectionCard(title = "Spatial Audio Transport") {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AcoustiPrimaryButton(
                    text = if (audioState.isPlaying) "Pause Loop" else "Play Loop",
                    onClick = { controller.toggleAudioPlayback() },
                )
                AudioLoopTrack.entries.forEach { track ->
                    AcoustiSelectableChip(
                        text = track.displayName,
                        selected = track == audioState.activeTrack,
                        onClick = { controller.selectAudioTrack(track) },
                    )
                }
            }

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                scene.sources.forEach { source ->
                    val occlusion = analysis.sourceOcclusions[source.id]
                    val attenText =
                        if (occlusion != null && occlusion.isOccluded) {
                            String.format(Locale.US, "%.1f dB", occlusion.estimatedAttenuationDb1kHz)
                        } else {
                            "0.0 dB (clear)"
                        }
                    AcoustiSelectableChip(
                        text = "Solo ${source.name}: $attenText",
                        selected = audioState.soloSourceId == source.id,
                        onClick = { controller.toggleSoloSource(source.id) },
                    )
                }
            }

            AcoustiText(
                text = audioState.implementationNote,
                style = PicoTheme.typography.bodySmall,
                color = AcoustiColors.OnSurfaceVariant,
            )
        }

        // Spatial Containers, Gestures & Environment Status
        SectionCard(title = "PICO Spatial SDK Status") {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AcoustiOutlinedButton(
                    text = "Space: ${containerStatus.spaceMode.name}",
                    onClick = { controller.toggleSpaceMode() },
                )
                AcoustiOutlinedButton(
                    text = "Volumetric Stage: ${if (containerStatus.volumetricStageOpen) "ON" else "OFF"}",
                    onClick = { controller.toggleVolumetricStage() },
                )
                AcoustiOutlinedButton(
                    text = "Env: ${envStatus.mode.label}",
                    onClick = { controller.toggleEnvironmentMode() },
                )
            }
            AcoustiText(
                text = "Scene diagnostics: ${controller.sceneDiagnostics.syncedEntityCount} entities, ${controller.sceneDiagnostics.raySegmentCount} ray segments",
                style = PicoTheme.typography.labelMedium,
                color = AcoustiColors.Secondary,
            )
            AcoustiText(
                text = "${containerStatus.implementationNote}\n${envStatus.implementationNote}\n${controller.bridges.input.statusNote()}",
                style = PicoTheme.typography.bodySmall,
                color = AcoustiColors.OnSurfaceVariant,
            )
        }

        // Preset JSON Export / Import
        SectionCard(title = "Preset JSON Export & Import (PresetCodec v1)") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AcoustiPrimaryButton(
                    text = "Export Current JSON",
                    onClick = { controller.exportPresetJson() },
                )
                AcoustiOutlinedButton(
                    text = "Import JSON",
                    onClick = { controller.importPresetJson() },
                )
            }
            controller.presetStatusMessage?.let { msg ->
                AcoustiText(
                    text = msg,
                    style = PicoTheme.typography.bodySmall,
                    color = AcoustiColors.Primary,
                )
            }
            AcoustiText(
                text = "Preset JSON Payload",
                style = PicoTheme.typography.labelMedium,
                color = AcoustiColors.OnSurfaceVariant,
            )
            TextArea(
                controller.presetJsonText,
                controller::updatePresetJsonText,
                Modifier.fillMaxWidth().height(140.dp),
            )
        }
    }
}
