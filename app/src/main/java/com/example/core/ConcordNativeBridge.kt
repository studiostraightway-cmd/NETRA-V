package com.example.core

import com.example.security.LogRedactor
import com.yalda.vpn.Mobile

/** Loads Concord's JNI bridge and preserves the actual linker failure for diagnostics. */
object ConcordNativeBridge {
    @Volatile private var loadFailureReason: String? = null

    @Synchronized
    fun ensureLoaded(): Boolean {
        return try {
            // Accessing Mobile.loadError executes its static initializer and loads libcore_jni.so.
            // Its linker may also need libconcord.so and the NDK libc++_shared.so dependency.
            val failure = Mobile.loadError
            loadFailureReason = failure?.takeIf { it.isNotBlank() }?.let { LogRedactor.redact(it) }
            failure == null
        } catch (t: Throwable) {
            loadFailureReason = describeFailure(t)
            false
        }
    }

    fun isNativeAvailable(): Boolean = ensureLoaded()

    fun getLoadError(): String? =
        loadFailureReason ?: runCatching { Mobile.loadError }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?.let { LogRedactor.redact(it) }

    private fun describeFailure(error: Throwable): String {
        val chain = generateSequence(error) { it.cause }
            .take(4)
            .joinToString(" caused by ") { cause ->
                val message = cause.message?.takeIf { it.isNotBlank() }
                if (message == null) cause.javaClass.simpleName
                else "${cause.javaClass.simpleName}: $message"
            }
        return LogRedactor.redact(chain.ifBlank { error.javaClass.simpleName })
    }
}
