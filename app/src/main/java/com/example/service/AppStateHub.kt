package com.example.service

import com.example.model.AppState
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * In-process event bus shared by ForCifyDaemonService and the UI.
 * Package events (force stop, install, remove) arrive from system broadcasts and
 * let the UI update immediately instead of waiting for the next poll.
 *
 * It also holds the newest known app states. The daemon keeps this map fresh while the UI is closed,
 * so a freshly created screen can draw the correct state on its very first frame.
 */
object AppStateHub {

    data class LiveState(
        val state: AppState,
        val detail: String,
        val secondary: String
    )

    private val _packageEvents = MutableSharedFlow<String>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val packageEvents: SharedFlow<String> = _packageEvents.asSharedFlow()

    private val _screenOn = MutableStateFlow(true)
    val screenOn: StateFlow<Boolean> = _screenOn.asStateFlow()

    @Volatile
    var uiVisible: Boolean = false

    @Volatile
    private var liveStates: Map<String, LiveState> = emptyMap()

    @Volatile
    var liveStatesAt: Long = 0L
        private set

    fun emitPackage(packageName: String) {
        _packageEvents.tryEmit(packageName)
    }

    fun setScreenOn(on: Boolean) {
        _screenOn.value = on
    }

    fun snapshot(): Map<String, LiveState> = liveStates

    /** Replace states of the given packages, keep every other entry. */
    @Synchronized
    fun publish(update: Map<String, LiveState>) {
        if (update.isEmpty()) return
        liveStates = liveStates + update
        liveStatesAt = System.currentTimeMillis()
    }

    @Synchronized
    fun forget(packageName: String) {
        liveStates = liveStates - packageName
    }
}
