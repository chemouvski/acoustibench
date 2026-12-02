package com.acoustibench.core.state

import com.acoustibench.core.acoustics.RoomPresets
import com.acoustibench.core.acoustics.RoomScene

/**
 * Stateful holder wrapping [AcoustiState], [AcoustiReducer], and [PresetCodec].
 */
class AcoustiStore(
    initialScene: RoomScene = RoomPresets.bedroomDeskStudio(),
    maxHistorySize: Int = AcoustiState.DEFAULT_MAX_HISTORY_SIZE,
) {
    var state: AcoustiState = AcoustiState.initial(initialScene, maxHistorySize)
        private set

    fun dispatch(action: AcoustiAction): AcoustiState {
        state = AcoustiReducer.reduce(state, action)
        return state
    }

    fun exportCurrentPresetJson(prettyPrint: Boolean = true): String =
        PresetCodec.exportJson(state.currentScene, prettyPrint = prettyPrint)

    fun importPresetJson(
        rawJson: String,
        resetBaseline: Boolean = true,
    ): PresetImportResult {
        val result = PresetCodec.importJson(rawJson)
        when (result) {
            is PresetImportResult.Success -> dispatch(AcoustiAction.LoadScene(result.scene, resetBaseline = resetBaseline))
            is PresetImportResult.Failure -> state = state.copy(lastError = result.message)
        }
        return result
    }
}
