package com.acoustibench.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import com.acoustibench.app.spatial.AppSpaceMode
import com.acoustibench.app.spatial.PicoSpatialContainerBridge
import com.acoustibench.app.spatial.SpatialBridges
import com.acoustibench.app.ui.AcoustiControlController
import com.acoustibench.app.ui.AcoustiControlDeckScreen
import com.acoustibench.app.ui.AcoustiSpatialStageView
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.DefaultWindowContainer
import com.pico.spatial.ui.foundation.dsl.Form
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope
import com.pico.spatial.ui.foundation.dsl.Stage
import com.pico.spatial.ui.foundation.dsl.VolumeAlignment
import com.pico.spatial.ui.foundation.dsl.WindowContainer
import com.pico.spatial.ui.foundation.dsl.WindowContainerSize
import com.pico.spatial.ui.foundation.dsl.WorldScale
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.resize.ContainerResizeRestriction
import com.pico.spatial.ui.platform.resize.ContainerResizeType
import com.pico.spatial.ui.platform.resize.VolumeBasePanelType

fun mainApp(scope: SpatialAppScope) =
    with(scope) {
        val controller = AcoustiControlController(bridges = SpatialBridges.pico(scope.context))
        val containerBridge = controller.bridges.containers as? PicoSpatialContainerBridge

        DefaultWindowContainer {
            PicoTheme {
                BindContainerLifecycle(
                    navKey = PicoSpatialContainerBridge.NAV_KEY_DEFAULT,
                    controller = controller,
                    containerBridge = containerBridge,
                )
                if (controller.containerStatus.spaceMode != AppSpaceMode.FULL_SPACE) {
                    AcoustiControlDeckScreen(controller = controller)
                }
            }
        }

        WindowContainer(
            PicoSpatialContainerBridge.STAGE_WINDOW_ID,
            Form.Volumetric,
            {
                defaultSize = WindowContainerSize(1.05f, 0.85f, 1.05f, LengthUnit.Meters)
                resizeType = ContainerResizeType.Automatic
                defaultResizeRestriction = ContainerResizeRestriction.UniformResizable
                enableMaterialBackground = false
                volumeAlignment = VolumeAlignment.Gravity
                defaultVolumeBasePanelType = VolumeBasePanelType.Default
                worldScale = WorldScale.Fixed
            },
        ) {
            PicoTheme {
                BindContainerLifecycle(
                    navKey = PicoSpatialContainerBridge.NAV_KEY_VOLUME,
                    controller = controller,
                    containerBridge = containerBridge,
                )
                AcoustiSpatialStageView(
                    controller = controller,
                    isFullSpace = false,
                )
            }
        }

        Stage(PicoSpatialContainerBridge.FULL_SPACE_STAGE_ID) {
            PicoTheme {
                BindContainerLifecycle(
                    navKey = PicoSpatialContainerBridge.NAV_KEY_STAGE,
                    controller = controller,
                    containerBridge = containerBridge,
                )
                AcoustiSpatialStageView(
                    controller = controller,
                    isFullSpace = true,
                )
            }
        }

        WindowContainer(
            PicoSpatialContainerBridge.FULL_SPACE_DECK_WINDOW_ID,
            Form.Planar,
            {
                defaultSize = WindowContainerSize(0.46f, 0.38f, 0.04f, LengthUnit.Meters)
                resizeType = ContainerResizeType.Automatic
                defaultResizeRestriction = ContainerResizeRestriction.UniformResizable
                enableMaterialBackground = false
                worldScale = WorldScale.Dynamic
            },
        ) {
            PicoTheme {
                BindContainerLifecycle(
                    navKey = PicoSpatialContainerBridge.NAV_KEY_FULL_SPACE_DECK,
                    controller = controller,
                    containerBridge = containerBridge,
                )
                AcoustiControlDeckScreen(controller = controller)
            }
        }
    }

@Composable
private fun BindContainerLifecycle(
    navKey: String,
    controller: AcoustiControlController,
    containerBridge: PicoSpatialContainerBridge?,
) {
    val navigator = LocalSpatialNavigator.current
    val uiScope = rememberCoroutineScope()
    LaunchedEffect(navigator, uiScope, containerBridge, navKey) {
        containerBridge?.bindNavigator(navKey, navigator, uiScope)
    }
    DisposableEffect(controller, containerBridge, navKey) {
        containerBridge?.onContainerActive(navKey)
        onDispose {
            containerBridge?.unbindNavigator(navKey)
            if (containerBridge != null) {
                containerBridge.onContainerDisposed(navKey) {
                    controller.releaseBridges()
                }
            } else {
                controller.releaseBridges()
            }
        }
    }
}
