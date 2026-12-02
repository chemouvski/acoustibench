package com.acoustibench.app.spatial

import android.content.Context
import android.os.Bundle
import com.pico.spatial.core.container.SpaceState
import com.pico.spatial.core.container.getSelfSpaceState
import com.pico.spatial.ui.platform.ability.UpperLimbRenderMode
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import com.pico.spatial.ui.platform.containers.StageStyle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Real PICO Spatial SDK 6.2.8 container bridge managing transitions between:
 * - Planar `DefaultWindowContainer` ("AcoustiControlDeck") in Shared Space,
 * - Volumetric `WindowContainer` ([STAGE_WINDOW_ID], `Form.Volumetric`) in Shared Space, and
 * - Full Space mixed-reality [Stage] ([FULL_SPACE_STAGE_ID], `StageStyle.Mixed`) via [SpatialNavigator].
 */
class PicoSpatialContainerBridge(
    private val context: Context,
) : SpatialContainerBridge {
    private val navigatorBindings = LinkedHashMap<String, Pair<SpatialNavigator, CoroutineScope>>()
    private val transitionScope: CoroutineScope by lazy {
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }
    private val activeContainerCounts = LinkedHashMap<String, Int>()
    private var suppressReleaseDuringTransition: Boolean = false
    private var pendingCloseDefaultAfterFullSpaceOpens: Boolean = false
    private var pendingCloseFullSpaceDeckAfterDefaultOpens: Boolean = false
    private var exitingFullSpace: Boolean = false
    private var fullSpaceDeckLaunchFailed: Boolean = false
    private var defaultWindowMinimized: Boolean = false
    private var closeDefaultRetryJob: Job? = null
    private var exitFullSpaceRetryJob: Job? = null
    private var closeFullSpaceDeckRetryJob: Job? = null

    private var status =
        ContainerStatus(
            spaceMode = AppSpaceMode.SHARED_SPACE,
            volumetricStageOpen = false,
            implementationNote = NOTE_SHARED_DECK,
            fullSpaceDeckOpen = false,
        )

    private var onExternalStatusChange: ((ContainerStatus) -> Unit)? = null

    private fun isContainerActive(navKey: String): Boolean =
        (activeContainerCounts[navKey] ?: 0) > 0

    fun isFullSpaceDeckActive(): Boolean = isContainerActive(NAV_KEY_FULL_SPACE_DECK)

    fun hasFullSpaceDeckLaunchFailed(): Boolean = fullSpaceDeckLaunchFailed

    private fun totalActiveContainers(): Int =
        activeContainerCounts.values.sum()

    fun bindNavigator(
        spatialNavigator: SpatialNavigator,
        scope: CoroutineScope,
    ) {
        bindNavigator(NAV_KEY_DEFAULT, spatialNavigator, scope)
    }

    fun bindNavigator(
        key: String,
        spatialNavigator: SpatialNavigator,
        scope: CoroutineScope,
    ) {
        navigatorBindings[key] = spatialNavigator to scope
        syncObservedSpaceState()
        maybeCompletePendingTransitions()
    }

    fun unbindNavigator(key: String) {
        navigatorBindings.remove(key)
        if (key == NAV_KEY_STAGE) {
            exitingFullSpace = false
        }
    }

    fun onContainerActive(navKey: String = NAV_KEY_DEFAULT) {
        activeContainerCounts[navKey] = (activeContainerCounts[navKey] ?: 0) + 1
        if (navKey == NAV_KEY_FULL_SPACE_DECK) {
            fullSpaceDeckLaunchFailed = false
            if (!status.fullSpaceDeckOpen) {
                val updated = status.copy(fullSpaceDeckOpen = true)
                status = updated
                onExternalStatusChange?.invoke(updated)
            }
        }
        if (navKey == NAV_KEY_DEFAULT) {
            exitFullSpaceRetryJob?.cancel()
            exitFullSpaceRetryJob = null
            if (status.spaceMode == AppSpaceMode.SHARED_SPACE) {
                defaultWindowMinimized = false
            }
        }
        if (
            (status.spaceMode == AppSpaceMode.FULL_SPACE &&
                (navKey == NAV_KEY_FULL_SPACE_DECK || navKey == NAV_KEY_STAGE)) ||
            (status.spaceMode == AppSpaceMode.SHARED_SPACE && navKey == NAV_KEY_DEFAULT)
        ) {
            suppressReleaseDuringTransition = false
        }
        maybeCompletePendingTransitions()
    }

    fun onContainerDisposed(
        navKey: String = NAV_KEY_DEFAULT,
        onAllContainersClosed: () -> Unit,
    ) {
        val remaining = (activeContainerCounts[navKey] ?: 0) - 1
        if (remaining > 0) {
            activeContainerCounts[navKey] = remaining
        } else {
            activeContainerCounts.remove(navKey)
        }
        if (navKey == NAV_KEY_STAGE && !isContainerActive(NAV_KEY_STAGE)) {
            exitingFullSpace = false
        }
        if (navKey == NAV_KEY_DEFAULT && !isContainerActive(NAV_KEY_DEFAULT)) {
            pendingCloseDefaultAfterFullSpaceOpens = false
            defaultWindowMinimized = false
            closeDefaultRetryJob?.cancel()
            closeDefaultRetryJob = null
        }
        if (navKey == NAV_KEY_FULL_SPACE_DECK && !isContainerActive(NAV_KEY_FULL_SPACE_DECK)) {
            pendingCloseFullSpaceDeckAfterDefaultOpens = false
            closeFullSpaceDeckRetryJob?.cancel()
            closeFullSpaceDeckRetryJob = null
            if (status.fullSpaceDeckOpen) {
                val updated = status.copy(fullSpaceDeckOpen = false)
                status = updated
                onExternalStatusChange?.invoke(updated)
            }
        }
        if (totalActiveContainers() == 0 && !suppressReleaseDuringTransition) {
            onAllContainersClosed()
        }
    }

    private fun maybeCompletePendingTransitions() {
        if (
            pendingCloseDefaultAfterFullSpaceOpens &&
            status.spaceMode == AppSpaceMode.FULL_SPACE &&
            isContainerActive(NAV_KEY_FULL_SPACE_DECK)
        ) {
            if (!isContainerActive(NAV_KEY_DEFAULT)) {
                pendingCloseDefaultAfterFullSpaceOpens = false
                closeDefaultRetryJob?.cancel()
                closeDefaultRetryJob = null
            } else {
                val binding =
                    navigatorBindings[NAV_KEY_FULL_SPACE_DECK]
                        ?: navigatorBindings[NAV_KEY_DEFAULT]
                if (binding != null) {
                    closeDefaultRetryJob?.cancel()
                    closeDefaultRetryJob =
                        launchTransition(binding.second) {
                            closeDefaultDeckWindowOnce(binding.first)
                            val retryDelays = longArrayOf(200L, 450L, 900L)
                            for (waitMs in retryDelays) {
                                delay(waitMs)
                                if (
                                    status.spaceMode != AppSpaceMode.FULL_SPACE ||
                                    defaultWindowMinimized ||
                                    !isContainerActive(NAV_KEY_DEFAULT) ||
                                    !isContainerActive(NAV_KEY_FULL_SPACE_DECK)
                                ) {
                                    break
                                }
                                closeDefaultDeckWindowOnce(binding.first)
                            }
                        }
                }
            }
        }
        if (
            pendingCloseFullSpaceDeckAfterDefaultOpens &&
            status.spaceMode == AppSpaceMode.SHARED_SPACE &&
            isContainerActive(NAV_KEY_DEFAULT)
        ) {
            suppressReleaseDuringTransition = false
            if (!isContainerActive(NAV_KEY_FULL_SPACE_DECK)) {
                pendingCloseFullSpaceDeckAfterDefaultOpens = false
                closeFullSpaceDeckRetryJob?.cancel()
                closeFullSpaceDeckRetryJob = null
            } else {
                val binding =
                    navigatorBindings[NAV_KEY_DEFAULT]
                        ?: navigatorBindings[NAV_KEY_FULL_SPACE_DECK]
                        ?: resolveNavigatorBindingForExit()
                if (binding != null) {
                    scheduleCloseFullSpaceDeckRetries(binding)
                }
            }
        }
    }

    private fun closeDefaultDeckWindowOnce(fallbackNav: SpatialNavigator) {
        val defaultNav = navigatorBindings[NAV_KEY_DEFAULT]?.first
        if (defaultNav != null) {
            try {
                if (defaultNav.minimizeWindowContainer()) {
                    defaultWindowMinimized = true
                    pendingCloseDefaultAfterFullSpaceOpens = false
                    closeDefaultRetryJob?.cancel()
                    closeDefaultRetryJob = null
                    return
                }
            } catch (_: Throwable) {
            }
        }
        try {
            (defaultNav ?: fallbackNav)
                .closeWindowContainer(DEFAULT_DECK_WINDOW_ID, DEFAULT_DECK_WINDOW_TAG)
        } catch (_: Throwable) {
        }
        if (isContainerActive(NAV_KEY_DEFAULT)) {
            val fullSpaceNav = navigatorBindings[NAV_KEY_FULL_SPACE_DECK]?.first
            if (fullSpaceNav != null) {
                try {
                    fullSpaceNav.closeWindowContainer(DEFAULT_DECK_WINDOW_ID, DEFAULT_DECK_WINDOW_TAG)
                } catch (_: Throwable) {
                }
            }
        }
    }

    private fun closeFullSpaceWindowsOnce(fallbackNav: SpatialNavigator) {
        val primaryNav = navigatorBindings[NAV_KEY_DEFAULT]?.first ?: fallbackNav
        try {
            primaryNav.closeWindowContainer(STAGE_WINDOW_ID, STAGE_WINDOW_TAG)
        } catch (_: Throwable) {
        }
        try {
            primaryNav.closeWindowContainer(
                FULL_SPACE_DECK_WINDOW_ID,
                FULL_SPACE_DECK_WINDOW_TAG,
            )
        } catch (_: Throwable) {
        }
        val fullSpaceNav = navigatorBindings[NAV_KEY_FULL_SPACE_DECK]?.first
        if (fullSpaceNav != null && fullSpaceNav !== primaryNav) {
            try {
                fullSpaceNav.closeWindowContainer(
                    FULL_SPACE_DECK_WINDOW_ID,
                    FULL_SPACE_DECK_WINDOW_TAG,
                )
            } catch (_: Throwable) {
            }
        }
        if (isContainerActive(NAV_KEY_FULL_SPACE_DECK)) {
            try {
                fullSpaceNav?.closeWindowContainer()
            } catch (_: Throwable) {
            }
        }
    }

    private fun scheduleCloseFullSpaceDeckRetries(binding: Pair<SpatialNavigator, CoroutineScope>) {
        closeFullSpaceDeckRetryJob?.cancel()
        closeFullSpaceDeckRetryJob =
            launchTransition(binding.second) {
                closeFullSpaceWindowsOnce(binding.first)
                val retryDelays = longArrayOf(200L, 500L)
                for (waitMs in retryDelays) {
                    delay(waitMs)
                    if (
                        status.spaceMode != AppSpaceMode.SHARED_SPACE ||
                        !isContainerActive(NAV_KEY_DEFAULT) ||
                        !isContainerActive(NAV_KEY_FULL_SPACE_DECK)
                    ) {
                        break
                    }
                    closeFullSpaceWindowsOnce(binding.first)
                }
            }
    }

    private fun launchTransition(
        fallbackScope: CoroutineScope,
        block: suspend () -> Unit,
    ): Job {
        val targetScope =
            try {
                transitionScope
            } catch (_: Throwable) {
                fallbackScope
            }
        return targetScope.launch {
            block()
        }
    }

    private fun resolveNavigatorBinding(): Pair<SpatialNavigator, CoroutineScope>? =
        navigatorBindings[NAV_KEY_STAGE]
            ?: navigatorBindings[NAV_KEY_FULL_SPACE_DECK]
            ?: navigatorBindings[NAV_KEY_VOLUME]
            ?: navigatorBindings[NAV_KEY_DEFAULT]
            ?: navigatorBindings.values.firstOrNull()

    private fun resolveNavigatorBindingForExit(): Pair<SpatialNavigator, CoroutineScope>? =
        navigatorBindings[NAV_KEY_DEFAULT]
            ?: navigatorBindings[NAV_KEY_FULL_SPACE_DECK]
            ?: navigatorBindings[NAV_KEY_VOLUME]
            ?: navigatorBindings[NAV_KEY_STAGE]
            ?: navigatorBindings.values.firstOrNull()

    fun openFullSpaceDeckWindow() {
        val (nav, scope) = resolveNavigatorBinding() ?: return
        launchTransition(scope) {
            try {
                nav.openWindowContainer(FULL_SPACE_DECK_WINDOW_ID, FULL_SPACE_DECK_WINDOW_TAG, Bundle())
            } catch (_: Throwable) {
            }
        }
    }

    fun closeFullSpaceDeckWindow() {
        val (nav, _) = resolveNavigatorBinding() ?: return
        try {
            nav.closeWindowContainer(FULL_SPACE_DECK_WINDOW_ID, FULL_SPACE_DECK_WINDOW_TAG)
        } catch (_: Throwable) {
        }
    }

    fun setOnExternalStatusChange(listener: ((ContainerStatus) -> Unit)?) {
        onExternalStatusChange = listener
    }

    fun onStageCompositionActive(isFullSpaceStage: Boolean) {
        val updated =
            if (isFullSpaceStage) {
                exitingFullSpace = false
                status.copy(
                    spaceMode = AppSpaceMode.FULL_SPACE,
                    volumetricStageOpen = true,
                    implementationNote = NOTE_FULL_SPACE,
                    fullSpaceDeckOpen = isContainerActive(NAV_KEY_FULL_SPACE_DECK),
                )
            } else {
                status.copy(
                    volumetricStageOpen = true,
                    implementationNote =
                        if (status.spaceMode == AppSpaceMode.FULL_SPACE) {
                            NOTE_FULL_SPACE
                        } else {
                            NOTE_SHARED_VOLUME
                        },
                )
            }
        if (updated != status) {
            status = updated
            onExternalStatusChange?.invoke(updated)
        }
    }

    fun onStageCompositionDisposed(wasFullSpaceStage: Boolean) {
        val updated =
            if (wasFullSpaceStage && status.spaceMode == AppSpaceMode.FULL_SPACE) {
                exitingFullSpace = true
                pendingCloseDefaultAfterFullSpaceOpens = false
                status.copy(
                    spaceMode = AppSpaceMode.SHARED_SPACE,
                    volumetricStageOpen = false,
                    implementationNote = NOTE_SHARED_DECK,
                    fullSpaceDeckOpen = isContainerActive(NAV_KEY_FULL_SPACE_DECK),
                )
            } else if (!wasFullSpaceStage && status.spaceMode == AppSpaceMode.SHARED_SPACE && status.volumetricStageOpen) {
                status.copy(
                    volumetricStageOpen = false,
                    implementationNote = NOTE_SHARED_DECK,
                )
            } else {
                return
            }
        status = updated
        onExternalStatusChange?.invoke(updated)
        if (wasFullSpaceStage) {
            resolveNavigatorBindingForExit()?.let { binding ->
                exitFullSpaceContainers(binding, closeStage = false)
            }
        }
    }

    override fun currentStatus(): ContainerStatus = status

    override fun requestSpaceMode(target: AppSpaceMode): ContainerStatus {
        when (target) {
            AppSpaceMode.FULL_SPACE -> {
                closeDefaultRetryJob?.cancel()
                closeDefaultRetryJob = null
                exitFullSpaceRetryJob?.cancel()
                exitFullSpaceRetryJob = null
                closeFullSpaceDeckRetryJob?.cancel()
                closeFullSpaceDeckRetryJob = null
                exitingFullSpace = false
                pendingCloseFullSpaceDeckAfterDefaultOpens = false
                fullSpaceDeckLaunchFailed = false
                val binding = navigatorBindings[NAV_KEY_DEFAULT] ?: resolveNavigatorBinding()
                status =
                    ContainerStatus(
                        spaceMode = AppSpaceMode.FULL_SPACE,
                        volumetricStageOpen = true,
                        implementationNote =
                            if (binding != null) {
                                NOTE_FULL_SPACE
                            } else {
                                "PicoSpatialContainerBridge: FULL_SPACE requested (awaiting SpatialNavigator)"
                            },
                        fullSpaceDeckOpen = isContainerActive(NAV_KEY_FULL_SPACE_DECK),
                    )
                if (binding != null) {
                    val (nav, scope) = binding
                    suppressReleaseDuringTransition = true
                    pendingCloseDefaultAfterFullSpaceOpens = isContainerActive(NAV_KEY_DEFAULT)
                    launchTransition(scope) {
                        try {
                            nav.closeWindowContainer(STAGE_WINDOW_ID, STAGE_WINDOW_TAG)
                        } catch (_: Throwable) {
                        }
                        try {
                            nav.openStage(
                                FULL_SPACE_STAGE_ID,
                                StageStyle.Mixed,
                                Bundle(),
                                UpperLimbRenderMode.Visible,
                            )
                        } catch (_: Throwable) {
                        }
                        try {
                            nav.openWindowContainer(
                                FULL_SPACE_DECK_WINDOW_ID,
                                FULL_SPACE_DECK_WINDOW_TAG,
                                Bundle(),
                            )
                        } catch (_: Throwable) {
                            fullSpaceDeckLaunchFailed = true
                        }
                    }
                    maybeCompletePendingTransitions()
                }
            }
            AppSpaceMode.SHARED_SPACE -> {
                closeDefaultRetryJob?.cancel()
                closeDefaultRetryJob = null
                exitFullSpaceRetryJob?.cancel()
                exitFullSpaceRetryJob = null
                closeFullSpaceDeckRetryJob?.cancel()
                closeFullSpaceDeckRetryJob = null
                exitingFullSpace = true
                pendingCloseDefaultAfterFullSpaceOpens = false
                fullSpaceDeckLaunchFailed = false
                status =
                    ContainerStatus(
                        spaceMode = AppSpaceMode.SHARED_SPACE,
                        volumetricStageOpen = false,
                        implementationNote = NOTE_SHARED_DECK,
                        fullSpaceDeckOpen = isContainerActive(NAV_KEY_FULL_SPACE_DECK),
                    )
                val binding = resolveNavigatorBindingForExit()
                if (binding != null) {
                    exitFullSpaceContainers(binding, closeStage = true)
                }
            }
        }
        return status
    }

    private fun exitFullSpaceContainers(
        fallbackBinding: Pair<SpatialNavigator, CoroutineScope>,
        closeStage: Boolean,
    ) {
        closeDefaultRetryJob?.cancel()
        closeDefaultRetryJob = null
        pendingCloseDefaultAfterFullSpaceOpens = false
        val stageNav = navigatorBindings[NAV_KEY_STAGE]?.first ?: fallbackBinding.first
        val windowNav =
            navigatorBindings[NAV_KEY_DEFAULT]?.first
                ?: navigatorBindings[NAV_KEY_FULL_SPACE_DECK]?.first
                ?: fallbackBinding.first
        val defaultAlreadyActive = isContainerActive(NAV_KEY_DEFAULT)
        suppressReleaseDuringTransition = true
        pendingCloseFullSpaceDeckAfterDefaultOpens =
            if (!defaultAlreadyActive) {
                true
            } else {
                isContainerActive(NAV_KEY_FULL_SPACE_DECK)
            }
        exitFullSpaceRetryJob?.cancel()
        exitFullSpaceRetryJob =
            launchTransition(fallbackBinding.second) {
                if (!defaultAlreadyActive) {
                    try {
                        windowNav.openWindowContainer(DEFAULT_DECK_WINDOW_ID, DEFAULT_DECK_WINDOW_TAG, Bundle())
                    } catch (_: Throwable) {
                    }
                    if (closeStage) {
                        try {
                            stageNav.closeStage()
                        } catch (_: Throwable) {
                        }
                    }
                    try {
                        windowNav.closeWindowContainer(STAGE_WINDOW_ID, STAGE_WINDOW_TAG)
                    } catch (_: Throwable) {
                    }
                    val retryDelays = longArrayOf(250L, 600L)
                    for (waitMs in retryDelays) {
                        delay(waitMs)
                        if (
                            status.spaceMode != AppSpaceMode.SHARED_SPACE ||
                            isContainerActive(NAV_KEY_DEFAULT)
                        ) {
                            break
                        }
                        val retryNav =
                            navigatorBindings[NAV_KEY_FULL_SPACE_DECK]?.first
                                ?: resolveNavigatorBindingForExit()?.first
                                ?: windowNav
                        try {
                            retryNav.openWindowContainer(
                                DEFAULT_DECK_WINDOW_ID,
                                DEFAULT_DECK_WINDOW_TAG,
                                Bundle(),
                            )
                        } catch (_: Throwable) {
                        }
                    }
                } else {
                    try {
                        navigatorBindings[NAV_KEY_DEFAULT]?.first?.restoreWindowContainer()
                    } catch (_: Throwable) {
                    }
                    defaultWindowMinimized = false
                    if (closeStage) {
                        try {
                            stageNav.closeStage()
                        } catch (_: Throwable) {
                        }
                    }
                    try {
                        windowNav.closeWindowContainer(STAGE_WINDOW_ID, STAGE_WINDOW_TAG)
                    } catch (_: Throwable) {
                    }
                    suppressReleaseDuringTransition = false
                    if (isContainerActive(NAV_KEY_FULL_SPACE_DECK)) {
                        scheduleCloseFullSpaceDeckRetries(fallbackBinding)
                    }
                }
            }
    }

    override fun setVolumetricStageOpen(open: Boolean): ContainerStatus {
        val binding = resolveNavigatorBinding()
        val nav = binding?.first
        val scope = binding?.second
        if (open) {
            if (status.spaceMode == AppSpaceMode.SHARED_SPACE) {
                try {
                    nav?.openWindowContainer(STAGE_WINDOW_ID, STAGE_WINDOW_TAG, Bundle())
                } catch (_: Throwable) {
                }
            }
            status =
                status.copy(
                    volumetricStageOpen = true,
                    implementationNote =
                        if (status.spaceMode == AppSpaceMode.FULL_SPACE) {
                            NOTE_FULL_SPACE
                        } else if (nav != null) {
                            NOTE_SHARED_VOLUME
                        } else {
                            "PicoSpatialContainerBridge: Volumetric WindowContainer staged (awaiting SpatialNavigator)"
                        },
                )
        } else {
            if (status.spaceMode == AppSpaceMode.FULL_SPACE) {
                return requestSpaceMode(AppSpaceMode.SHARED_SPACE)
            }
            if (nav != null && scope != null) {
                launchTransition(scope) {
                    try {
                        nav.closeWindowContainer(STAGE_WINDOW_ID, STAGE_WINDOW_TAG)
                    } catch (_: Throwable) {
                    }
                    try {
                        nav.closeWindowContainer(
                            FULL_SPACE_DECK_WINDOW_ID,
                            FULL_SPACE_DECK_WINDOW_TAG,
                        )
                    } catch (_: Throwable) {
                    }
                }
            }
            status =
                ContainerStatus(
                    spaceMode = AppSpaceMode.SHARED_SPACE,
                    volumetricStageOpen = false,
                    implementationNote = NOTE_SHARED_DECK,
                    fullSpaceDeckOpen = isContainerActive(NAV_KEY_FULL_SPACE_DECK),
                )
        }
        return status
    }

    private fun syncObservedSpaceState() {
        val observed =
            try {
                context.getSelfSpaceState()
            } catch (_: Throwable) {
                null
            }
        if (observed == SpaceState.SHARED_SPACE) {
            exitingFullSpace = false
        }
        if (
            !exitingFullSpace &&
            observed == SpaceState.FULL_SPACE &&
            navigatorBindings.containsKey(NAV_KEY_STAGE) &&
            status.spaceMode != AppSpaceMode.FULL_SPACE
        ) {
            val updated =
                status.copy(
                    spaceMode = AppSpaceMode.FULL_SPACE,
                    volumetricStageOpen = true,
                    implementationNote = NOTE_FULL_SPACE,
                    fullSpaceDeckOpen = isContainerActive(NAV_KEY_FULL_SPACE_DECK),
                )
            status = updated
            onExternalStatusChange?.invoke(updated)
        }
    }

    companion object {
        const val DEFAULT_DECK_WINDOW_ID = "AcoustiControlDeck"
        const val DEFAULT_DECK_WINDOW_TAG = ""
        const val STAGE_WINDOW_ID = "AcoustiRoomVolume"
        const val STAGE_WINDOW_TAG = "acousti_room_volume"
        const val FULL_SPACE_STAGE_ID = "AcoustiFullSpaceStage"
        const val FULL_SPACE_DECK_WINDOW_ID = "AcoustiFullSpaceDeck"
        const val FULL_SPACE_DECK_WINDOW_TAG = "acousti_full_space_deck"

        const val NAV_KEY_DEFAULT = "default"
        const val NAV_KEY_VOLUME = "volume"
        const val NAV_KEY_STAGE = "stage"
        const val NAV_KEY_FULL_SPACE_DECK = "full_space_deck"

        const val NOTE_SHARED_DECK =
            "PicoSpatialContainerBridge: Planar DefaultWindowContainer in SHARED_SPACE"
        const val NOTE_SHARED_VOLUME =
            "PicoSpatialContainerBridge: Dual Planar + Volumetric WindowContainer (Form.Volumetric) in SHARED_SPACE"
        const val NOTE_FULL_SPACE =
            "PicoSpatialContainerBridge: Mixed-reality Stage (StageStyle.Mixed) active in FULL_SPACE"
    }
}
