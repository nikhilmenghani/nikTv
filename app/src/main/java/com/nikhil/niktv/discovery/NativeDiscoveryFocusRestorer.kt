package com.nikhil.niktv.discovery

/** Imperative view ownership, without turning native focus into feed Compose state. */
internal class NativeDiscoveryFocusRestorer {
    private var owner: Any? = null
    private var stationaryRequest: (() -> Boolean)? = null
    private var request: (() -> Boolean)? = null

    fun attach(owner: Any, preserveViewport: (() -> Boolean)? = null, request: () -> Boolean) {
        this.owner = owner; this.request = request; stationaryRequest = preserveViewport
    }
    fun detach(owner: Any) { if (this.owner === owner) { this.owner = null; request = null; stationaryRequest = null } }
    fun restorePreservingViewport(): Boolean = (stationaryRequest ?: request)?.invoke() ?: false
    fun restore(): Boolean = request?.invoke() ?: false
}
