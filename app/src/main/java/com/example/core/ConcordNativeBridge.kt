package com.example.core

/**
 * JNI bridge contract for the native Rust Concord core (`libconcord.so`).
 * Safely detects whether the compiled native library is bundled in the APK.
 * Never fabricates native execution or pretends a tunnel is active when `libconcord.so` is absent.
 */
object ConcordNativeBridge {

    private const val LIB_NAME = "concord"

    @Volatile
    private var loadAttempted = false

    @Volatile
    private var isLoaded = false

    @Volatile
    private var loadFailureReason: String? = null

    fun ensureLoaded(): Boolean {
        if (loadAttempted) return isLoaded
        synchronized(this) {
            if (loadAttempted) return isLoaded
            loadAttempted = true
            try {
                System.loadLibrary(LIB_NAME)
                isLoaded = true
                loadFailureReason = null
            } catch (t: UnsatisfiedLinkError) {
                isLoaded = false
                loadFailureReason = "Native binary lib$LIB_NAME.so is not bundled in this build."
            } catch (t: SecurityException) {
                isLoaded = false
                loadFailureReason = "Security policy blocked loading lib$LIB_NAME.so."
            }
            return isLoaded
        }
    }

    fun isNativeAvailable(): Boolean = ensureLoaded()

    fun getLoadError(): String? = loadFailureReason

    // External JNI entry points matching native Rust C-ABI exports (libconcord.so)
    external fun nativeInit(workDir: String): Int
    external fun nativeStart(configYaml: String, tunFd: Int): Int
    external fun nativeStop(): Int
    external fun nativeValidate(configYaml: String): String?
    external fun nativeGetVersion(): String?
    external fun nativeGetStatsJson(): String?
    external fun nativeGetLogs(maxLines: Int): String?
}
