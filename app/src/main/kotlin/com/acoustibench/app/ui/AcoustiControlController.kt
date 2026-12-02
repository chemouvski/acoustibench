package com.acoustibench.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.acoustibench.app.BuildConfig
import com.acoustibench.app.spatial.AppSpaceMode
import com.acoustibench.app.spatial.AudioLoopTrack
import com.acoustibench.app.spatial.ContainerStatus
import com.acoustibench.app.spatial.EnvironmentOverlayMode
import com.acoustibench.app.spatial.EnvironmentStatus
import com.acoustibench.app.spatial.PicoSpatialContainerBridge
import com.acoustibench.app.spatial.PicoSpatialEnvironmentBridge
import com.acoustibench.app.spatial.SceneBridgeDiagnostics
import com.acoustibench.app.spatial.SpatialAudioState
import com.acoustibench.app.spatial.SpatialBridges
import com.acoustibench.app.spatial.SpatialInputEvent
import com.acoustibench.app.spatial.SpatialSceneSyncSnapshot
import com.acoustibench.core.acoustics.AcousticBaffle
import com.acoustibench.core.acoustics.BaffleOrientation
import com.acoustibench.core.acoustics.MaterialCatalog
import com.acoustibench.core.acoustics.RoomDimensions
import com.acoustibench.core.acoustics.RoomPresets
import com.acoustibench.core.acoustics.RoomScene
import com.acoustibench.core.acoustics.Vec3
import com.acoustibench.core.acoustics.WallFace
import com.acoustibench.core.ai.AcousticCoachAdapter
import com.acoustibench.core.ai.CoachAdapterResult
import com.acoustibench.core.ai.CoachDecisionTranscript
import com.acoustibench.core.ai.CoachDecisionTranscriptBuilder
import com.acoustibench.core.ai.CoachExecutionReport
import com.acoustibench.core.ai.CoachMode
import com.acoustibench.core.ai.CoachRequest
import com.acoustibench.core.ai.FrontierLlmTransport
import com.acoustibench.core.ai.FrontierModelConfig
import com.acoustibench.core.ai.FrontierProvider
import com.acoustibench.core.ai.HttpUrlConnectionFrontierTransport
import com.acoustibench.core.ai.LiveFrontierCoachAdapter
import com.acoustibench.core.ai.OfflineDemoCoach
import com.acoustibench.core.ai.ResilientAcousticCoachAdapter
import com.acoustibench.core.state.AcoustiAction
import com.acoustibench.core.state.AcoustiState
import com.acoustibench.core.state.AcoustiStore
import com.acoustibench.core.state.CoachSessionSummary
import com.acoustibench.core.state.PresetImportResult
import java.util.Locale
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ControlDeckTab(
    val title: String,
) {
    ROOM_AND_PANELS("Room & Panels"),
    AI_COACH("AI Coach"),
    AUDIO_AND_PRESETS("Audio & Presets"),
}

/**
 * Optional dev defaults loaded from `local.properties` via [BuildConfig] (empty by default).
 */
data class CoachRuntimeDefaults(
    val provider: FrontierProvider = FrontierProvider.GEMINI,
    val model: String = DEFAULT_GEMINI_MODEL,
    val endpointUrl: String = "",
    val apiKey: String = "",
) {
    companion object {
        const val DEFAULT_GEMINI_MODEL = "gemini-2.5-flash"
        const val DEFAULT_OPENAI_MODEL = "gpt-4o-mini"

        fun defaultModelFor(provider: FrontierProvider): String =
            when (provider) {
                FrontierProvider.GEMINI -> DEFAULT_GEMINI_MODEL
                FrontierProvider.OPENAI_COMPATIBLE -> DEFAULT_OPENAI_MODEL
            }

        fun fromValues(
            providerRaw: String,
            modelRaw: String,
            endpointRaw: String,
            apiKeyRaw: String,
        ): CoachRuntimeDefaults {
            val normalizedProvider = providerRaw.trim().uppercase(Locale.US)
            val provider =
                when (normalizedProvider) {
                    "OPENAI", "OPENAI_COMPATIBLE" -> FrontierProvider.OPENAI_COMPATIBLE
                    else -> FrontierProvider.GEMINI
                }
            val model = modelRaw.trim().ifBlank { defaultModelFor(provider) }
            return CoachRuntimeDefaults(
                provider = provider,
                model = model,
                endpointUrl = endpointRaw.trim(),
                apiKey = apiKeyRaw.trim(),
            )
        }

        fun fromBuildConfig(): CoachRuntimeDefaults =
            fromValues(
                providerRaw = BuildConfig.ACOUSTI_COACH_PROVIDER,
                modelRaw = BuildConfig.ACOUSTI_COACH_MODEL,
                endpointRaw = BuildConfig.ACOUSTI_COACH_ENDPOINT,
                apiKeyRaw = BuildConfig.ACOUSTI_COACH_API_KEY,
            )
    }
}

/**
 * Plain Compose-observable controller bridging `:core-state`, `:core-ai`, and [SpatialBridges].
 */
class AcoustiControlController(
    private val store: AcoustiStore = AcoustiStore(initialScene = RoomPresets.bedroomDeskStudio()),
    private val coachAdapter: AcousticCoachAdapter = OfflineDemoCoach(),
    val bridges: SpatialBridges = SpatialBridges.stubs(),
    coachDefaults: CoachRuntimeDefaults = CoachRuntimeDefaults.fromBuildConfig(),
    private val frontierTransport: FrontierLlmTransport = HttpUrlConnectionFrontierTransport(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    var acoustiState: AcoustiState by mutableStateOf(store.state)
        private set

    var activeTab: ControlDeckTab by mutableStateOf(ControlDeckTab.ROOM_AND_PANELS)
        private set

    var showQuickStart: Boolean by mutableStateOf(true)
        private set

    var selectedWall: WallFace by mutableStateOf(WallFace.NORTH)
        private set

    var selectedTreatmentMaterialId: String by mutableStateOf(
        MaterialCatalog.treatmentMaterials.first().id,
    )
        private set

    var selectedBaffleId: String? by mutableStateOf(store.state.currentScene.baffles.firstOrNull()?.id)
        private set

    var selectedSourceId: String? by mutableStateOf(store.state.currentScene.sources.firstOrNull()?.id)
        private set

    var coachGoalInput: String by mutableStateOf("Reduce early reflections and flutter echo with up to 4 panels")
        private set

    var selectedCoachMode: CoachMode by mutableStateOf(CoachMode.OFFLINE_DEMO)
        private set

    var coachProvider: FrontierProvider by mutableStateOf(coachDefaults.provider)
        private set

    var coachModelInput: String by mutableStateOf(coachDefaults.model)
        private set

    var coachEndpointInput: String by mutableStateOf(coachDefaults.endpointUrl)
        private set

    var coachApiKey: String by mutableStateOf(coachDefaults.apiKey)
        private set

    val canUseLiveCoach: Boolean
        get() = coachApiKey.isNotBlank()

    var showLiveConfig: Boolean by mutableStateOf(false)
        private set

    var isCoachRunning: Boolean by mutableStateOf(false)
        private set

    var coachStatusMessage: String? by mutableStateOf(null)
        private set

    var coachErrorMessage: String? by mutableStateOf(null)
        private set

    var coachFallbackNote: String? by mutableStateOf(null)
        private set

    var lastCoachTranscript: CoachDecisionTranscript? by mutableStateOf(null)
        private set

    var showCoachTranscript: Boolean by mutableStateOf(false)
        private set

    private var activeCoachJob: Job? = null

    var presetJsonText: String by mutableStateOf("")
        private set

    var presetStatusMessage: String? by mutableStateOf(null)
        private set

    var containerStatus: ContainerStatus by mutableStateOf(bridges.containers.currentStatus())
        private set

    var environmentStatus: EnvironmentStatus by mutableStateOf(bridges.environment.currentStatus())
        private set

    var audioState: SpatialAudioState by mutableStateOf(bridges.audio.state())
        private set

    var sceneDiagnostics: SceneBridgeDiagnostics by mutableStateOf(
        bridges.scene.syncScene(buildSyncSnapshot(store.state)),
    )
        private set

    var volumeScaleFactor: Float by mutableStateOf(1.0f)
        private set

    var sceneSyncRevision: Int by mutableIntStateOf(0)
        private set

    init {
        audioState = bridges.audio.syncAcoustics(store.state.displayedScene, store.state.displayedAnalysis)
        bridges.input.setListener(::handleSpatialInput)
        (bridges.containers as? PicoSpatialContainerBridge)?.setOnExternalStatusChange { updated ->
            containerStatus = updated
        }
    }

    fun selectTab(tab: ControlDeckTab) {
        activeTab = tab
    }

    fun setQuickStartVisible(visible: Boolean) {
        showQuickStart = visible
    }

    fun selectWall(wall: WallFace) {
        selectedWall = wall
    }

    fun selectTreatmentMaterial(materialId: String) {
        if (MaterialCatalog.findById(materialId) != null) {
            selectedTreatmentMaterialId = materialId
        }
    }

    fun selectBaffle(baffleId: String?) {
        selectedBaffleId = baffleId
        syncSceneBridge()
    }

    fun selectSource(sourceId: String?) {
        selectedSourceId = sourceId
        syncSceneBridge()
    }

    fun updateCoachGoal(goal: String) {
        coachGoalInput = goal.take(500)
    }

    fun selectCoachMode(mode: CoachMode) {
        if (mode == CoachMode.LIVE_FRONTIER && !canUseLiveCoach) {
            selectedCoachMode = CoachMode.OFFLINE_DEMO
            coachStatusMessage = "Enter an API key in Live API Setup (memory-only) or local.properties to enable Live Frontier Coach."
            return
        }
        selectedCoachMode = mode
        coachErrorMessage = null
        coachFallbackNote = null
    }

    fun selectCoachProvider(provider: FrontierProvider) {
        val previousDefault = CoachRuntimeDefaults.defaultModelFor(coachProvider)
        coachProvider = provider
        if (coachModelInput.isBlank() || coachModelInput.trim() == previousDefault) {
            coachModelInput = CoachRuntimeDefaults.defaultModelFor(provider)
        }
    }

    fun updateCoachModel(model: String) {
        coachModelInput = model.take(120)
    }

    fun updateCoachEndpoint(endpoint: String) {
        coachEndpointInput = endpoint.take(300)
    }

    fun updateCoachApiKey(apiKey: String) {
        coachApiKey = apiKey.take(256)
        if (coachApiKey.isBlank() && selectedCoachMode == CoachMode.LIVE_FRONTIER) {
            selectedCoachMode = CoachMode.OFFLINE_DEMO
        }
    }

    fun clearCoachApiKey() {
        updateCoachApiKey("")
    }

    fun toggleLiveConfigVisible() {
        showLiveConfig = !showLiveConfig
    }

    fun setLiveConfigVisible(visible: Boolean) {
        showLiveConfig = visible
    }

    fun toggleCoachTranscriptVisible() {
        showCoachTranscript = !showCoachTranscript
    }

    fun setCoachTranscriptVisible(visible: Boolean) {
        showCoachTranscript = visible
    }

    fun updatePresetJsonText(json: String) {
        presetJsonText = json
    }

    fun selectPreset(scene: RoomScene) {
        dispatch(AcoustiAction.LoadScene(scene, resetBaseline = true))
        coachStatusMessage = "Loaded preset '${scene.name}'."
    }

    fun undo() = dispatch(AcoustiAction.Undo)

    fun redo() = dispatch(AcoustiAction.Redo)

    fun toggleBeforeAfter() = dispatch(AcoustiAction.ToggleComparisonMode)

    fun captureBaseline() {
        dispatch(AcoustiAction.CaptureBaseline)
        coachStatusMessage = "Captured current room as Before baseline."
    }

    fun clearError() = dispatch(AcoustiAction.ClearError)

    fun setWallMaterial(
        wall: WallFace,
        materialId: String,
    ) {
        dispatch(AcoustiAction.SetWallMaterial(wall = wall, materialId = materialId))
    }

    fun spawnBaffleOnSelectedWall() {
        val scene = acoustiState.currentScene
        val candidate = findNonOverlappingBaffle(scene, selectedWall, selectedTreatmentMaterialId)
        if (candidate == null) {
            coachStatusMessage = "No non-overlapping slot left on ${selectedWall.name}."
            return
        }
        dispatch(AcoustiAction.AddBaffle(candidate))
        if (acoustiState.lastError == null) {
            selectedBaffleId = candidate.id
            syncSceneBridge()
        }
    }

    fun nudgeSelectedBaffle(
        deltaU: Double,
        deltaV: Double,
    ) {
        val id = selectedBaffleId ?: return
        val scene = acoustiState.currentScene
        val baffle = scene.baffles.firstOrNull { it.id == id } ?: return
        val dims = scene.dimensions
        val updatedCenter = shiftBaffleCenter(baffle, dims, deltaU, deltaV)
        dispatch(AcoustiAction.MoveBaffle(baffleId = baffle.id, newCenter = updatedCenter))
    }

    fun removeSelectedBaffle() {
        val id = selectedBaffleId ?: return
        dispatch(AcoustiAction.RemoveBaffle(id))
    }

    fun nudgeSelectedSource(
        dx: Double,
        dz: Double,
    ) {
        val id = selectedSourceId ?: return
        val scene = acoustiState.currentScene
        val source = scene.sources.firstOrNull { it.id == id } ?: return
        val margin = RoomScene.ENTITY_WALL_MARGIN_METERS
        val newX = (source.position.x + dx).coerceIn(margin, scene.dimensions.width - margin)
        val newZ = (source.position.z + dz).coerceIn(margin, scene.dimensions.length - margin)
        dispatch(
            AcoustiAction.MoveSource(
                sourceId = source.id,
                newPosition = Vec3(newX, source.position.y, newZ),
            ),
        )
    }

    fun runCoach(overrideGoal: String? = null) {
        val spec = prepareCoachInvocation(overrideGoal) ?: return
        val report = executeCoachInvocation(spec)
        applyCoachInvocation(spec, report)
    }

    fun launchCoach(
        scope: CoroutineScope,
        overrideGoal: String? = null,
    ): Job? {
        if (isCoachRunning) {
            return activeCoachJob
        }
        val spec = prepareCoachInvocation(overrideGoal) ?: return null
        isCoachRunning = true
        coachStatusMessage =
            if (spec.requestedMode == CoachMode.LIVE_FRONTIER) {
                "Contacting ${spec.provider.name} (${spec.model})..."
            } else {
                "Running Offline Demo Coach..."
            }
        val job =
            scope.launch {
                try {
                    val report = withContext(ioDispatcher) { executeCoachInvocation(spec) }
                    applyCoachInvocation(spec, report)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (ex: Exception) {
                    val safeMsg =
                        CoachDecisionTranscriptBuilder.sanitizeSecret(
                            ex.message ?: ex::class.simpleName ?: "Unknown coach error",
                            spec.apiKey,
                        )
                    coachErrorMessage = "Coach failed: $safeMsg"
                    coachStatusMessage = "Coach failed: $safeMsg"
                } finally {
                    isCoachRunning = false
                }
            }
        activeCoachJob = job
        return job
    }

    private data class CoachInvocationSpec(
        val request: CoachRequest,
        val requestedMode: CoachMode,
        val provider: FrontierProvider,
        val model: String,
        val endpointUrl: String,
        val apiKey: String,
    )

    private fun prepareCoachInvocation(overrideGoal: String?): CoachInvocationSpec? {
        val goal = (overrideGoal ?: coachGoalInput).trim()
        if (overrideGoal != null) {
            coachGoalInput = goal.take(500)
        }
        if (goal.isBlank()) {
            coachStatusMessage = "Enter an acoustic goal before asking the coach."
            return null
        }
        coachErrorMessage = null
        coachFallbackNote = null
        val requestedMode =
            if (selectedCoachMode == CoachMode.LIVE_FRONTIER && canUseLiveCoach) {
                CoachMode.LIVE_FRONTIER
            } else {
                CoachMode.OFFLINE_DEMO
            }
        val resolvedModel = coachModelInput.trim().ifBlank { CoachRuntimeDefaults.defaultModelFor(coachProvider) }
        val request =
            CoachRequest(
                scene = acoustiState.currentScene,
                analysis = acoustiState.currentAnalysis,
                userGoal = goal,
            )
        return CoachInvocationSpec(
            request = request,
            requestedMode = requestedMode,
            provider = coachProvider,
            model = resolvedModel,
            endpointUrl = coachEndpointInput.trim(),
            apiKey = coachApiKey,
        )
    }

    private fun executeCoachInvocation(spec: CoachInvocationSpec): CoachExecutionReport {
        val offlineFallback =
            if (coachAdapter.mode == CoachMode.OFFLINE_DEMO) {
                coachAdapter
            } else {
                OfflineDemoCoach()
            }
        if (spec.requestedMode == CoachMode.OFFLINE_DEMO) {
            return ResilientAcousticCoachAdapter(
                liveAdapter = null,
                fallbackAdapter = offlineFallback,
            ).proposePlanWithReport(spec.request)
        }

        val liveAdapter: AcousticCoachAdapter =
            try {
                val config =
                    if (spec.endpointUrl.isBlank()) {
                        when (spec.provider) {
                            FrontierProvider.GEMINI ->
                                FrontierModelConfig.gemini(
                                    apiKey = spec.apiKey.trim(),
                                    model = spec.model,
                                )
                            FrontierProvider.OPENAI_COMPATIBLE ->
                                FrontierModelConfig.openAiCompatible(
                                    apiKey = spec.apiKey.trim(),
                                    model = spec.model,
                                )
                        }
                    } else {
                        FrontierModelConfig(
                            provider = spec.provider,
                            endpointUrl = spec.endpointUrl,
                            model = spec.model,
                            apiKey = spec.apiKey.trim(),
                        )
                    }
                LiveFrontierCoachAdapter(
                    config = config,
                    transport = frontierTransport,
                )
            } catch (ex: IllegalArgumentException) {
                val safeMsg =
                    CoachDecisionTranscriptBuilder.sanitizeSecret(
                        ex.message ?: "Invalid Live Frontier configuration",
                        spec.apiKey,
                    )
                object : AcousticCoachAdapter {
                    override val mode: CoachMode = CoachMode.LIVE_FRONTIER

                    override fun proposePlan(request: CoachRequest): CoachAdapterResult =
                        CoachAdapterResult.Failure(reason = safeMsg)
                }
            }

        return ResilientAcousticCoachAdapter(
            liveAdapter = liveAdapter,
            fallbackAdapter = offlineFallback,
        ).proposePlanWithReport(spec.request)
    }

    private fun applyCoachInvocation(
        spec: CoachInvocationSpec,
        report: CoachExecutionReport,
    ) {
        val safeFallbackReason =
            report.fallbackReason?.let {
                CoachDecisionTranscriptBuilder.sanitizeSecret(it, spec.apiKey)
            }
        lastCoachTranscript =
            CoachDecisionTranscriptBuilder.build(
                request = spec.request,
                report = report,
                secretToRedact = spec.apiKey,
            )

        if (report.usedFallback) {
            coachFallbackNote =
                "Live Frontier Coach failed (${safeFallbackReason ?: "unavailable"}); fell back to Offline Demo Coach."
        } else {
            coachFallbackNote = null
        }

        when (val result = report.result) {
            is CoachAdapterResult.Success -> {
                coachErrorMessage = null
                dispatch(
                    AcoustiAction.RecordCoachOutcome(
                        CoachSessionSummary(
                            requestedMode = report.requestedMode,
                            actualMode = report.actualMode,
                            usedFallback = report.usedFallback,
                            summary = result.plan.summary,
                            fallbackReason = safeFallbackReason,
                        ),
                    ),
                )
                dispatch(AcoustiAction.StageCoachPlan(result.plan))
                coachStatusMessage = result.plan.summary
            }
            is CoachAdapterResult.Failure -> {
                val safeReason = CoachDecisionTranscriptBuilder.sanitizeSecret(result.reason, spec.apiKey)
                coachErrorMessage = "Coach failed: $safeReason"
                coachStatusMessage = "Coach failed: $safeReason"
                dispatch(
                    AcoustiAction.RecordCoachOutcome(
                        CoachSessionSummary(
                            requestedMode = report.requestedMode,
                            actualMode = report.actualMode,
                            usedFallback = report.usedFallback,
                            summary = safeReason,
                            fallbackReason = safeFallbackReason,
                        ),
                    ),
                )
            }
        }
    }

    fun applyPendingPlan() {
        dispatch(AcoustiAction.ApplyPendingPlan)
        if (acoustiState.lastError == null) {
            coachStatusMessage = "Applied AI treatment plan (${acoustiState.currentScene.baffles.size} panels active)."
        }
    }

    fun rejectPendingPlan() {
        dispatch(AcoustiAction.RejectPendingPlan)
        coachStatusMessage = "Discarded pending AI plan."
    }

    fun exportPresetJson() {
        presetJsonText = store.exportCurrentPresetJson(prettyPrint = true)
        presetStatusMessage = "Exported '${acoustiState.currentScene.name}' JSON (schemaVersion = 1)."
    }

    fun importPresetJson() {
        when (val result = store.importPresetJson(presetJsonText, resetBaseline = true)) {
            is PresetImportResult.Success -> {
                refreshState()
                presetStatusMessage = "Imported '${result.scene.name}' (schema v${result.schemaVersion})."
            }
            is PresetImportResult.Failure -> {
                refreshState()
                presetStatusMessage = "Import failed (${result.errorCode}): ${result.message}"
            }
        }
    }

    fun toggleSpaceMode() {
        val next =
            when (containerStatus.spaceMode) {
                AppSpaceMode.SHARED_SPACE -> AppSpaceMode.FULL_SPACE
                AppSpaceMode.FULL_SPACE -> AppSpaceMode.SHARED_SPACE
            }
        containerStatus = bridges.containers.requestSpaceMode(next)
    }

    fun toggleVolumetricStage() {
        containerStatus = bridges.containers.setVolumetricStageOpen(!containerStatus.volumetricStageOpen)
    }

    fun closeVolumetricStage() {
        containerStatus = bridges.containers.setVolumetricStageOpen(false)
    }

    fun currentSceneSyncSnapshot(): SpatialSceneSyncSnapshot = buildSyncSnapshot(acoustiState)

    fun releaseBridges() {
        activeCoachJob?.cancel()
        activeCoachJob = null
        bridges.audio.release()
        bridges.scene.clear()
        (bridges.environment as? PicoSpatialEnvironmentBridge)?.release()
    }

    fun toggleEnvironmentMode() {
        val next =
            when (environmentStatus.mode) {
                EnvironmentOverlayMode.ROOM_PRESET_BOX -> EnvironmentOverlayMode.SIMULATED_VST_AND_MESH
                EnvironmentOverlayMode.SIMULATED_VST_AND_MESH -> EnvironmentOverlayMode.ROOM_PRESET_BOX
            }
        environmentStatus = bridges.environment.setMode(next)
    }

    fun toggleAudioPlayback() {
        audioState = bridges.audio.setPlaying(!audioState.isPlaying)
    }

    fun selectAudioTrack(track: AudioLoopTrack) {
        audioState = bridges.audio.selectTrack(track)
    }

    fun toggleSoloSource(sourceId: String) {
        val nextSolo = if (audioState.soloSourceId == sourceId) null else sourceId
        audioState = bridges.audio.setSoloSource(nextSolo)
    }

    private fun dispatch(action: AcoustiAction) {
        store.dispatch(action)
        refreshState()
    }

    private fun refreshState() {
        val next = store.state
        acoustiState = next
        if (selectedBaffleId != null && next.currentScene.baffles.none { it.id == selectedBaffleId }) {
            selectedBaffleId = next.currentScene.baffles.firstOrNull()?.id
        } else if (selectedBaffleId == null) {
            selectedBaffleId = next.currentScene.baffles.firstOrNull()?.id
        }
        if (selectedSourceId == null || next.currentScene.sources.none { it.id == selectedSourceId }) {
            selectedSourceId = next.currentScene.sources.firstOrNull()?.id
        }
        audioState = bridges.audio.syncAcoustics(next.displayedScene, next.displayedAnalysis)
        syncSceneBridge()
    }

    private fun syncSceneBridge() {
        sceneDiagnostics = bridges.scene.syncScene(buildSyncSnapshot(acoustiState))
        sceneSyncRevision++
    }

    private fun buildSyncSnapshot(state: AcoustiState): SpatialSceneSyncSnapshot =
        SpatialSceneSyncSnapshot(
            scene = state.displayedScene,
            analysis = state.displayedAnalysis,
            pendingPlan = state.pendingPlan,
            selectedBaffleId = selectedBaffleId,
            selectedSourceId = selectedSourceId,
        )

    private fun handleSpatialInput(event: SpatialInputEvent) {
        when (event) {
            is SpatialInputEvent.TapBaffle -> selectBaffle(event.baffleId)
            is SpatialInputEvent.TapSource -> selectSource(event.sourceId)
            is SpatialInputEvent.DragBaffle ->
                dispatch(AcoustiAction.MoveBaffle(baffleId = event.baffleId, newCenter = event.targetCenter))
            is SpatialInputEvent.DragSource ->
                dispatch(AcoustiAction.MoveSource(sourceId = event.sourceId, newPosition = event.targetPosition))
            is SpatialInputEvent.ScaleVolume -> {
                volumeScaleFactor = event.scaleFactor.coerceIn(0.3f, 2.5f)
            }
        }
    }

    private fun findNonOverlappingBaffle(
        scene: RoomScene,
        wall: WallFace,
        materialId: String,
    ): AcousticBaffle? {
        val dims = scene.dimensions
        val thickness = 0.08
        val (uSpan, vSpan) = wallSpans(dims, wall)
        val panelW = min(1.0, (uSpan - 0.30).coerceAtLeast(0.40))
        val panelH = min(1.0, (vSpan - 0.30).coerceAtLeast(0.40))
        val existingIds = scene.baffles.mapTo(HashSet()) { it.id }
        var index = scene.baffles.size + 1
        while ("panel_$index" in existingIds) {
            index++
        }
        val id = "panel_$index"

        val uFractions = listOf(0.50, 0.28, 0.72, 0.16, 0.84)
        val vFractions = listOf(0.52, 0.32, 0.72)
        for (vf in vFractions) {
            for (uf in uFractions) {
                val u = clampSpan(uf * uSpan, panelW, uSpan)
                val v = clampSpan(vf * vSpan, panelH, vSpan)
                val candidate = buildWallBaffle(id, dims, wall, u, v, panelW, panelH, thickness, materialId)
                val probeScene = scene.copy(baffles = scene.baffles + candidate)
                if (!probeScene.hasOverlappingBaffles()) {
                    return candidate
                }
            }
        }
        return null
    }

    private fun buildWallBaffle(
        id: String,
        dims: RoomDimensions,
        wall: WallFace,
        u: Double,
        v: Double,
        width: Double,
        height: Double,
        thickness: Double,
        materialId: String,
    ): AcousticBaffle {
        val (orientation, center) =
            when (wall) {
                WallFace.WEST -> BaffleOrientation.FACING_X to Vec3(thickness * 0.5, v, u)
                WallFace.EAST -> BaffleOrientation.FACING_X to Vec3(dims.width - thickness * 0.5, v, u)
                WallFace.FLOOR -> BaffleOrientation.FACING_Y to Vec3(u, thickness * 0.5, v)
                WallFace.CEILING -> BaffleOrientation.FACING_Y to Vec3(u, dims.height - thickness * 0.5, v)
                WallFace.NORTH -> BaffleOrientation.FACING_Z to Vec3(u, v, thickness * 0.5)
                WallFace.SOUTH -> BaffleOrientation.FACING_Z to Vec3(u, v, dims.length - thickness * 0.5)
            }
        return AcousticBaffle(
            id = id,
            center = center,
            width = width,
            height = height,
            thickness = thickness,
            orientation = orientation,
            materialId = materialId,
            mountedWall = wall,
        )
    }

    private fun shiftBaffleCenter(
        baffle: AcousticBaffle,
        dims: RoomDimensions,
        deltaU: Double,
        deltaV: Double,
    ): Vec3 {
        val c = baffle.center
        return when (baffle.orientation) {
            BaffleOrientation.FACING_X ->
                Vec3(
                    x = c.x.coerceIn(baffle.thickness * 0.5, dims.width - baffle.thickness * 0.5),
                    y = clampSpan(c.y + deltaV, baffle.height, dims.height),
                    z = clampSpan(c.z + deltaU, baffle.width, dims.length),
                )
            BaffleOrientation.FACING_Y ->
                Vec3(
                    x = clampSpan(c.x + deltaU, baffle.width, dims.width),
                    y = c.y.coerceIn(baffle.thickness * 0.5, dims.height - baffle.thickness * 0.5),
                    z = clampSpan(c.z + deltaV, baffle.height, dims.length),
                )
            BaffleOrientation.FACING_Z ->
                Vec3(
                    x = clampSpan(c.x + deltaU, baffle.width, dims.width),
                    y = clampSpan(c.y + deltaV, baffle.height, dims.height),
                    z = c.z.coerceIn(baffle.thickness * 0.5, dims.length - baffle.thickness * 0.5),
                )
        }
    }

    private fun wallSpans(
        dims: RoomDimensions,
        wall: WallFace,
    ): Pair<Double, Double> =
        when (wall) {
            WallFace.WEST, WallFace.EAST -> dims.length to dims.height
            WallFace.FLOOR, WallFace.CEILING -> dims.width to dims.length
            WallFace.NORTH, WallFace.SOUTH -> dims.width to dims.height
        }

    private fun clampSpan(
        value: Double,
        panelSpan: Double,
        roomSpan: Double,
    ): Double {
        val half = panelSpan * 0.5 + 0.02
        val maxVal = (roomSpan - half).coerceAtLeast(half)
        return value.coerceIn(half, maxVal)
    }
}
