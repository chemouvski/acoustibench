package com.acoustibench.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.acoustibench.core.acoustics.AcousticAnalysisResult
import com.acoustibench.core.acoustics.RoomScene
import com.acoustibench.core.state.PendingCoachPlan
import com.pico.spatial.ui.design.PicoTheme
import kotlin.math.min

/**
 * Top-down 2D room floorplan preview rendered with standard Jetpack Compose [Canvas].
 *
 * Serves as the live visual fallback for the 3D Volumetric `SpatialView` while PICO Spatial SDK
 * ECS signatures remain decoupled behind `SpatialSceneBridge`.
 */
@Composable
fun RoomFloorplanCanvas(
    scene: RoomScene,
    analysis: AcousticAnalysisResult,
    pendingPlan: PendingCoachPlan?,
    selectedBaffleId: String?,
    selectedSourceId: String?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .background(AcoustiColors.SurfaceVariant, RoundedCornerShape(12.dp))
                .border(1.dp, AcoustiColors.Outline, RoundedCornerShape(12.dp))
                .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            AcoustiText(
                text = "2D Floorplan & Heatmap Preview (N=top, W=left)",
                style = PicoTheme.typography.labelLarge,
                color = AcoustiColors.OnSurface,
            )
            AcoustiText(
                text = "${scene.dimensions.width}m × ${scene.dimensions.length}m",
                style = PicoTheme.typography.labelMedium,
                color = AcoustiColors.OnSurfaceVariant,
            )
        }

        Canvas(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(170.dp),
        ) {
            val paddingPx = 10.dp.toPx()
            val availW = (size.width - paddingPx * 2f).coerceAtLeast(1f)
            val availH = (size.height - paddingPx * 2f).coerceAtLeast(1f)
            val roomW = scene.dimensions.width.toFloat().coerceAtLeast(0.1f)
            val roomL = scene.dimensions.length.toFloat().coerceAtLeast(0.1f)
            val scale = min(availW / roomW, availH / roomL)
            val drawW = roomW * scale
            val drawH = roomL * scale
            val originX = (size.width - drawW) * 0.5f
            val originY = (size.height - drawH) * 0.5f

            fun toScreen(
                xMeters: Double,
                zMeters: Double,
            ): Offset = Offset(originX + xMeters.toFloat() * scale, originY + zMeters.toFloat() * scale)

            // 1. Floor energy heatmap grid
            val heatmap = analysis.floorHeatmap
            val cellW = drawW / heatmap.colsX
            val cellH = drawH / heatmap.rowsZ
            for (cell in heatmap.cells) {
                val heat = cell.normalizedHeat.toFloat().coerceIn(0f, 1f)
                val color = heatmapColor(heat)
                drawRect(
                    color = color,
                    topLeft = Offset(originX + cell.col * cellW, originY + cell.row * cellH),
                    size = Size(cellW + 0.5f, cellH + 0.5f),
                )
            }

            // 2. Room boundary frame
            drawRect(
                color = Color(0xFF94A3B8),
                topLeft = Offset(originX, originY),
                size = Size(drawW, drawH),
                style = Stroke(width = 2.dp.toPx()),
            )

            // 3. 1st-order reflection paths (cyan/green if intercepted by a baffle, amber/red if untreated)
            for (path in analysis.reflectionPaths) {
                if (path.order != 1 || path.points.size < 3) continue
                val controlled = path.interceptedBaffleIds.isNotEmpty() || path.occludedByFreestandingIds.isNotEmpty()
                val rayColor = if (controlled) Color(0x9934D399) else Color(0xAAFB7185)
                for (idx in 0 until path.points.size - 1) {
                    val p0 = path.points[idx]
                    val p1 = path.points[idx + 1]
                    drawLine(
                        color = rayColor,
                        start = toScreen(p0.x, p0.z),
                        end = toScreen(p1.x, p1.z),
                        strokeWidth = if (controlled) 1.5.dp.toPx() else 2.dp.toPx(),
                    )
                }
            }

            // 4. Current baffles
            for (baffle in scene.baffles) {
                val box = baffle.aabb()
                val isSelected = baffle.id == selectedBaffleId
                val topLeft = toScreen(box.min.x, box.min.z)
                val boxW = ((box.max.x - box.min.x).toFloat() * scale).coerceAtLeast(4.dp.toPx())
                val boxH = ((box.max.z - box.min.z).toFloat() * scale).coerceAtLeast(4.dp.toPx())
                drawRect(
                    color = if (isSelected) Color(0xFF38BDF8) else Color(0xFF22C55E),
                    topLeft = topLeft,
                    size = Size(boxW, boxH),
                )
            }

            // 5. Pending AI ghost baffles (dashed cyan outline)
            val existingIds = scene.baffles.mapTo(HashSet()) { it.id }
            val dashEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
            pendingPlan?.previewScene?.baffles?.forEach { ghost ->
                if (ghost.id !in existingIds) {
                    val box = ghost.aabb()
                    val topLeft = toScreen(box.min.x, box.min.z)
                    val boxW = ((box.max.x - box.min.x).toFloat() * scale).coerceAtLeast(6.dp.toPx())
                    val boxH = ((box.max.z - box.min.z).toFloat() * scale).coerceAtLeast(6.dp.toPx())
                    drawRect(
                        color = Color(0xFF38BDF8),
                        topLeft = topLeft,
                        size = Size(boxW, boxH),
                        style = Stroke(width = 2.dp.toPx(), pathEffect = dashEffect),
                    )
                }
            }

            // 6. Sound sources
            for (source in scene.sources) {
                val center = toScreen(source.position.x, source.position.z)
                val isSelected = source.id == selectedSourceId
                drawCircle(
                    color = if (isSelected) Color(0xFFFDE047) else Color(0xFFF59E0B),
                    radius = if (isSelected) 7.dp.toPx() else 5.5.dp.toPx(),
                    center = center,
                )
            }

            // 7. Listener marker & forward vector
            val listenerPos = toScreen(scene.listener.position.x, scene.listener.position.z)
            val fwd = scene.listener.unitForward
            val nose =
                Offset(
                    x = listenerPos.x + fwd.x.toFloat() * 14.dp.toPx(),
                    y = listenerPos.y + fwd.z.toFloat() * 14.dp.toPx(),
                )
            drawLine(
                color = Color.White,
                start = listenerPos,
                end = nose,
                strokeWidth = 2.dp.toPx(),
            )
            drawCircle(
                color = Color(0xFF38BDF8),
                radius = 6.dp.toPx(),
                center = listenerPos,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            LegendText("Sources: Amber", Color(0xFFF59E0B))
            LegendText("Listener: Cyan", Color(0xFF38BDF8))
            LegendText("Panels: Green", Color(0xFF22C55E))
            LegendText("Untreated Rays: Rose", Color(0xFFFB7185))
        }
    }
}

@Composable
private fun LegendText(
    label: String,
    color: Color,
) {
    AcoustiText(
        text = label,
        style = PicoTheme.typography.labelSmall,
        color = color,
    )
}

private fun heatmapColor(heat: Float): Color =
    if (heat < 0.5f) {
        val t = heat * 2f
        Color(
            red = 0.08f + 0.12f * t,
            green = 0.22f + 0.40f * t,
            blue = 0.55f - 0.15f * t,
            alpha = 0.45f,
        )
    } else {
        val t = (heat - 0.5f) * 2f
        Color(
            red = 0.20f + 0.72f * t,
            green = 0.62f - 0.38f * t,
            blue = 0.40f - 0.30f * t,
            alpha = 0.55f,
        )
    }
