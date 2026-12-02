package com.acoustibench.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.acoustibench.core.acoustics.MaterialCatalog
import com.acoustibench.core.acoustics.WallFace
import com.pico.spatial.ui.design.PicoTheme
import java.util.Locale

@Composable
fun MaterialsAndBafflesSection(
    controller: AcoustiControlController,
    modifier: Modifier = Modifier,
) {
    val scene = controller.acoustiState.currentScene
    val selectedWall = controller.selectedWall
    val currentWallMaterialId = scene.wallMaterialIds.getValue(selectedWall)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Wall selector + surface material assignment
        SectionCard(title = "Wall Surfaces") {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                WallFace.entries.forEach { wall ->
                    AcoustiSelectableChip(
                        text = wall.name,
                        selected = wall == selectedWall,
                        onClick = { controller.selectWall(wall) },
                    )
                }
            }
            AcoustiText(
                text = "Surface for ${selectedWall.name}:",
                style = PicoTheme.typography.labelMedium,
                color = AcoustiColors.OnSurfaceVariant,
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                MaterialCatalog.surfaceMaterials.forEach { mat ->
                    AcoustiSelectableChip(
                        text = "${mat.displayName} (α1k=${String.format(Locale.US, "%.2f", mat.absorption.at1000Hz)})",
                        selected = mat.id == currentWallMaterialId,
                        onClick = { controller.setWallMaterial(selectedWall, mat.id) },
                    )
                }
            }
        }

        // Treatment material palette + spawn panel
        SectionCard(title = "Acoustic Treatment Palette") {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                MaterialCatalog.treatmentMaterials.forEach { mat ->
                    AcoustiSelectableChip(
                        text = mat.displayName,
                        selected = mat.id == controller.selectedTreatmentMaterialId,
                        onClick = { controller.selectTreatmentMaterial(mat.id) },
                    )
                }
            }
            val selectedMat = MaterialCatalog.requireById(controller.selectedTreatmentMaterialId)
            AcoustiText(
                text =
                    String.format(
                        Locale.US,
                        "Absorption α: 250Hz=%.2f | 1kHz=%.2f | 4kHz=%.2f — %s",
                        selectedMat.absorption.at250Hz,
                        selectedMat.absorption.at1000Hz,
                        selectedMat.absorption.at4000Hz,
                        selectedMat.notes,
                    ),
                style = PicoTheme.typography.bodySmall,
                color = AcoustiColors.OnSurfaceVariant,
            )
            AcoustiPrimaryButton(
                text = "Add Panel to ${selectedWall.name}",
                onClick = { controller.spawnBaffleOnSelectedWall() },
            )
        }

        // Active baffles list + nudge/remove
        SectionCard(title = "Placed Panels (${scene.baffles.size})") {
            if (scene.baffles.isEmpty()) {
                AcoustiText(
                    text = "No acoustic panels placed yet. Add one above or ask the AI Coach.",
                    style = PicoTheme.typography.bodySmall,
                    color = AcoustiColors.OnSurfaceVariant,
                )
            } else {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    scene.baffles.forEach { baffle ->
                        val wallTag = baffle.mountedWall?.name ?: "FREE"
                        AcoustiSelectableChip(
                            text = "${baffle.id} ($wallTag)",
                            selected = baffle.id == controller.selectedBaffleId,
                            onClick = { controller.selectBaffle(baffle.id) },
                        )
                    }
                }
                val selectedBaffle = scene.baffles.firstOrNull { it.id == controller.selectedBaffleId }
                if (selectedBaffle != null) {
                    AcoustiText(
                        text =
                            String.format(
                                Locale.US,
                                "%s • %s • center=(%.2f, %.2f, %.2f)m",
                                selectedBaffle.id,
                                selectedBaffle.material().displayName,
                                selectedBaffle.center.x,
                                selectedBaffle.center.y,
                                selectedBaffle.center.z,
                            ),
                        style = PicoTheme.typography.bodySmall,
                        color = AcoustiColors.OnSurface,
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        AcoustiOutlinedButton(text = "-U", onClick = { controller.nudgeSelectedBaffle(-0.25, 0.0) })
                        AcoustiOutlinedButton(text = "+U", onClick = { controller.nudgeSelectedBaffle(0.25, 0.0) })
                        AcoustiOutlinedButton(text = "-V", onClick = { controller.nudgeSelectedBaffle(0.0, -0.20) })
                        AcoustiOutlinedButton(text = "+V", onClick = { controller.nudgeSelectedBaffle(0.0, 0.20) })
                        AcoustiOutlinedButton(text = "Remove", onClick = { controller.removeSelectedBaffle() })
                    }
                }
            }
        }

        // Sound source selection & nudge
        SectionCard(title = "Sound Sources (${scene.sources.size})") {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                scene.sources.forEach { source ->
                    AcoustiSelectableChip(
                        text = source.name,
                        selected = source.id == controller.selectedSourceId,
                        onClick = { controller.selectSource(source.id) },
                    )
                }
            }
            val selectedSource = scene.sources.firstOrNull { it.id == controller.selectedSourceId }
            if (selectedSource != null) {
                AcoustiText(
                    text =
                        String.format(
                            Locale.US,
                            "%s (%s) • pos=(%.2f, %.2f, %.2f)m",
                            selectedSource.name,
                            selectedSource.kind.name,
                            selectedSource.position.x,
                            selectedSource.position.y,
                            selectedSource.position.z,
                        ),
                    style = PicoTheme.typography.bodySmall,
                    color = AcoustiColors.OnSurface,
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    AcoustiOutlinedButton(text = "-X", onClick = { controller.nudgeSelectedSource(-0.25, 0.0) })
                    AcoustiOutlinedButton(text = "+X", onClick = { controller.nudgeSelectedSource(0.25, 0.0) })
                    AcoustiOutlinedButton(text = "-Z", onClick = { controller.nudgeSelectedSource(0.0, -0.25) })
                    AcoustiOutlinedButton(text = "+Z", onClick = { controller.nudgeSelectedSource(0.0, 0.25) })
                }
            }
        }
    }
}

@Composable
internal fun SectionCard(
    title: String,
    content: @Composable () -> Unit,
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
        AcoustiText(
            text = title,
            style = PicoTheme.typography.titleSmall,
            color = AcoustiColors.OnSurface,
        )
        content()
    }
}
