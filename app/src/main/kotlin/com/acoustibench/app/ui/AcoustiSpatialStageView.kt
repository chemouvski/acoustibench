package com.acoustibench.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.acoustibench.app.spatial.AppSpaceMode
import com.acoustibench.app.spatial.PicoSpatialContainerBridge
import com.acoustibench.app.spatial.PicoSpatialInputBridge
import com.acoustibench.app.spatial.PicoSpatialSceneBridge
import com.acoustibench.app.spatial.Vec3f
import com.acoustibench.core.acoustics.FrequencyBand
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialDragGesture
import com.pico.spatial.ui.foundation.gesture.detectSpatialScaleGesture
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * Real 3D PICO `SpatialView` container content rendered inside either the Shared Space Volumetric
 * `WindowContainer` ("AcoustiRoomVolume") or the Full Space Mixed Reality `Stage`.
 */
@Composable
fun AcoustiSpatialStageView(
    controller: AcoustiControlController,
    isFullSpace: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lengthConverter = LocalPhysicalLengthConverter.current
    val sceneBridge = controller.bridges.scene as? PicoSpatialSceneBridge
    val inputBridge = controller.bridges.input as? PicoSpatialInputBridge
    val containerBridge = controller.bridges.containers as? PicoSpatialContainerBridge

    val state = controller.acoustiState
    val analysis = state.displayedAnalysis
    val audioState = controller.audioState
    val envStatus = controller.environmentStatus
    val syncRevision = controller.sceneSyncRevision
    var lastAppliedRevision by remember { mutableIntStateOf(-1) }
    var initialized by remember { mutableStateOf(false) }
    var attachedContent by remember { mutableStateOf<SpatialViewContent?>(null) }
    var showInlineDeck by remember { mutableStateOf(false) }
    var fullSpaceDeckFallbackActive by remember(isFullSpace) { mutableStateOf(false) }
    val fullSpaceDeckWindowOpen = controller.containerStatus.fullSpaceDeckOpen
    val spaceMode = controller.containerStatus.spaceMode
    val showInStageFallbackHud = !isFullSpace || (fullSpaceDeckFallbackActive && !fullSpaceDeckWindowOpen)

    LaunchedEffect(isFullSpace, fullSpaceDeckWindowOpen, spaceMode) {
        if (
            !isFullSpace ||
            spaceMode != AppSpaceMode.FULL_SPACE ||
            fullSpaceDeckWindowOpen ||
            containerBridge?.isFullSpaceDeckActive() == true
        ) {
            fullSpaceDeckFallbackActive = false
            showInlineDeck = false
        } else {
            if (containerBridge?.hasFullSpaceDeckLaunchFailed() != true) {
                delay(2500L)
            }
            val deckNowOpen =
                controller.containerStatus.fullSpaceDeckOpen ||
                    containerBridge?.isFullSpaceDeckActive() == true
            val stillInFullSpace = controller.containerStatus.spaceMode == AppSpaceMode.FULL_SPACE
            if (stillInFullSpace && !deckNowOpen) {
                fullSpaceDeckFallbackActive = true
            }
        }
    }

    DisposableEffect(sceneBridge, containerBridge, isFullSpace) {
        containerBridge?.onStageCompositionActive(isFullSpace)
        onDispose {
            containerBridge?.onStageCompositionDisposed(isFullSpace)
            attachedContent?.let { content ->
                sceneBridge?.detachViewContent(expectedContent = content)
            }
            attachedContent = null
            initialized = false
            lastAppliedRevision = -1
        }
    }

    LaunchedEffect(syncRevision, initialized) {
        if (initialized && sceneBridge != null && syncRevision != lastAppliedRevision) {
            sceneBridge.syncScene(controller.currentSceneSyncSnapshot())
            lastAppliedRevision = syncRevision
        }
    }

    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
    ) {
        val hasFiniteBounds =
            constraints.hasBoundedWidth &&
                constraints.hasBoundedHeight &&
                maxWidth >= 200.dp &&
                maxHeight >= 200.dp
        val stageSizeModifier =
            if (isFullSpace && !hasFiniteBounds) {
                Modifier.size(1280.dp, 880.dp)
            } else {
                Modifier.fillMaxSize()
            }

        val (widthM, heightM, depthM) =
            if (isFullSpace) {
                Triple(0.54f, 0.42f, 0.54f)
            } else {
                val w = lengthConverter.dpToLength(maxWidth, LengthUnit.Meters).coerceIn(0.4f, 4.0f)
                val h = lengthConverter.dpToLength(maxHeight, LengthUnit.Meters).coerceIn(0.4f, 4.0f)
                val d = minOf(w, h).coerceIn(0.4f, 3.0f)
                Triple(w, h, d)
            }

        val gestureModifier =
            Modifier
                .fillMaxSize()
                .pointerInput(context, inputBridge) {
                    detectSpatialTapGesture(
                        context,
                        TargetEntity.any(),
                    ) { tapValue ->
                        inputBridge?.handleTapEntity(tapValue.targetEntity)
                    }
                }
                .pointerInput(context, inputBridge, lengthConverter) {
                    detectSpatialDragGesture(
                        context,
                        TargetEntity.any(),
                        { _, _ -> },
                        { _ -> },
                        { _ -> },
                    ) { dragValue ->
                        val amount = dragValue.dragAmount
                        if (amount.isValid()) {
                            val dx =
                                lengthConverter.dpToLength(
                                    with(lengthConverter) { amount.x.toDp() },
                                    LengthUnit.Meters,
                                )
                            val dy =
                                -lengthConverter.dpToLength(
                                    with(lengthConverter) { amount.y.toDp() },
                                    LengthUnit.Meters,
                                )
                            val dz =
                                lengthConverter.dpToLength(
                                    with(lengthConverter) { amount.z.toDp() },
                                    LengthUnit.Meters,
                                )
                            inputBridge?.handleDragEntity(
                                entity = dragValue.targetEntity,
                                deltaContainerMeters = Vec3f(dx, dy, dz),
                            )
                        }
                    }
                }
                .pointerInput(context, inputBridge, controller) {
                    var startScale = 1.0f
                    detectSpatialScaleGesture(
                        context,
                        TargetEntity.any(),
                        { _ -> startScale = controller.volumeScaleFactor },
                        { _ -> },
                        { _ -> },
                    ) { scaleValue ->
                        val nextScale = startScale * scaleValue.scaleValue
                        inputBridge?.handleScaleGesture(nextScale)
                    }
                }

        Box(modifier = stageSizeModifier) {
            SpatialView(
                gestureModifier,
                { content, _ ->
                    if (!initialized && sceneBridge != null && !sceneBridge.isAttachedTo(content)) {
                        sceneBridge.attachViewContent(
                            content = content,
                            containerWidthMeters = widthM,
                            containerHeightMeters = heightM,
                            containerDepthMeters = depthM,
                            isFullSpace = isFullSpace,
                        )
                        sceneBridge.syncScene(controller.currentSceneSyncSnapshot())
                        attachedContent = content
                        lastAppliedRevision = syncRevision
                        initialized = true
                    } else if (initialized && sceneBridge != null) {
                        sceneBridge.updateContainerSize(
                            widthMeters = widthM,
                            heightMeters = heightM,
                            depthMeters = depthM,
                            isFullSpace = isFullSpace,
                        )
                        if (syncRevision != lastAppliedRevision) {
                            sceneBridge.syncScene(controller.currentSceneSyncSnapshot())
                            lastAppliedRevision = syncRevision
                        }
                    }
                },
                {},
            ) { content, _ ->
                sceneBridge?.attachViewContent(
                    content = content,
                    containerWidthMeters = widthM,
                    containerHeightMeters = heightM,
                    containerDepthMeters = depthM,
                    isFullSpace = isFullSpace,
                )
                sceneBridge?.syncScene(controller.currentSceneSyncSnapshot())
                attachedContent = content
                lastAppliedRevision = syncRevision
                initialized = true
            }

            if (isFullSpace && fullSpaceDeckFallbackActive && !fullSpaceDeckWindowOpen && showInlineDeck) {
                Box(
                    modifier =
                        Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = 16.dp, top = 16.dp, bottom = 96.dp)
                            .width(440.dp)
                            .fillMaxHeight(0.82f)
                            .clip(RoundedCornerShape(14.dp))
                            .border(1.dp, AcoustiColors.Outline, RoundedCornerShape(14.dp)),
                ) {
                    AcoustiControlDeckScreen(controller = controller)
                }
            }

            // Compact floating telemetry & mode HUD inside the 3D Stage (Volumetric mode, or Full Space fallback only when the planar deck window is not open)
            if (showInStageFallbackHud) {
                Box(
                    modifier =
                        Modifier
                            .align(Alignment.BottomCenter)
                            .padding(12.dp),
                ) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .background(AcoustiColors.Surface.copy(alpha = 0.88f), RoundedCornerShape(14.dp))
                            .border(1.dp, AcoustiColors.Outline, RoundedCornerShape(14.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val rt60MidSec =
                        analysis.bandMetrics[FrequencyBand.MID_1000]?.eyringRt60SecondsEstimate ?: 0.0
                    val firstOrderPaths = analysis.reflectionPaths.filter { it.order == 1 }
                    val firstReflectionDelaySec =
                        firstOrderPaths.minOfOrNull { it.arrivalDelaySeconds } ?: 0.0
                    val treatedFirstOrderCount =
                        firstOrderPaths.count {
                            it.interceptedBaffleIds.isNotEmpty() || it.occludedByFreestandingIds.isNotEmpty()
                        }
                    val treatedReflectionRatio =
                        if (firstOrderPaths.isEmpty()) 0.0 else treatedFirstOrderCount.toDouble() / firstOrderPaths.size.toDouble()
                    AcoustiText(
                        text =
                            String.format(
                                Locale.US,
                                "%s · RT60 %.2fs · Early %.2fs · Treated %.0f%% · Scale %.2fx",
                                state.displayedScene.name,
                                rt60MidSec,
                                firstReflectionDelaySec,
                                treatedReflectionRatio * 100.0,
                                controller.volumeScaleFactor,
                            ),
                        style = PicoTheme.typography.labelMedium,
                        color = AcoustiColors.OnSurface,
                    )

                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AcoustiPrimaryButton(
                            text = if (audioState.isPlaying) "Pause Audio" else "Play Audio",
                            onClick = { controller.toggleAudioPlayback() },
                        )
                        if (isFullSpace) {
                            AcoustiOutlinedButton(
                                text = if (showInlineDeck) "Hide Deck" else "Control Deck",
                                onClick = {
                                    val nextShow = !showInlineDeck
                                    showInlineDeck = nextShow
                                    if (nextShow) {
                                        containerBridge?.openFullSpaceDeckWindow()
                                    }
                                },
                            )
                        }
                        AcoustiOutlinedButton(
                            text = "Env: ${envStatus.mode.label}",
                            onClick = { controller.toggleEnvironmentMode() },
                        )
                        AcoustiOutlinedButton(
                            text = if (isFullSpace) "Exit Full Space" else "Enter Full Space",
                            onClick = { controller.toggleSpaceMode() },
                        )
                        AcoustiOutlinedButton(
                            text = "Close 3D Stage",
                            onClick = { controller.closeVolumetricStage() },
                        )
                    }
                }
            }
            }
        }
    }
}
