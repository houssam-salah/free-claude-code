package com.freeclaudecode.proxy

import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArraySet

/** Lifecycle of the embedded proxy server. */
sealed interface ProxyStatus {
    data object Stopped : ProxyStatus
    data object Starting : ProxyStatus
    data class Running(val address: String) : ProxyStatus
    data object Stopping : ProxyStatus
    data class Failed(val message: String) : ProxyStatus
}

/** Process-wide observable proxy status; listeners are always called on the main thread. */
object ProxyState {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<(ProxyStatus) -> Unit>()

    @Volatile
    var status: ProxyStatus = ProxyStatus.Stopped
        private set

    fun update(newStatus: ProxyStatus) {
        status = newStatus
        mainHandler.post { listeners.forEach { it(newStatus) } }
    }

    fun observe(listener: (ProxyStatus) -> Unit) {
        listeners += listener
        mainHandler.post { listener(status) }
    }

    fun remove(listener: (ProxyStatus) -> Unit) {
        listeners -= listener
    }
}
