package com.example.core

import com.yalda.vpn.Mobile

/** Loads the real upstream Concord JNI library, not the former NETRA-only placeholder ABI. */
object ConcordNativeBridge {
    @Volatile private var loadFailureReason: String? = null

    @Synchronized
    fun ensureLoaded(): Boolean {
        return try {
            // Accessing Mobile.loadError executes its static initializer and loads libcore_jni.so.
            val failure = Mobile.loadError
            loadFailureReason = failure
            failure == null
        } catch (t: Throwable) {
            loadFailureReason = t.message ?: t.javaClass.simpleName
            false
        }
    }

    fun isNativeAvailable(): Boolean = ensureLoaded()
    fun getLoadError(): String? = loadFailureReason ?: runCatching { Mobile.loadError }.getOrNull()
}
