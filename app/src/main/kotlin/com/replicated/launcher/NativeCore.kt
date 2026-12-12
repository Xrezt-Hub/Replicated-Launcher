package com.replicated.launcher

object NativeCore {
    private val loadError: Throwable? =
        runCatching { System.loadLibrary("saltos_core") }.exceptionOrNull()

    fun status(): String {
        loadError?.let { return "FAILED: ${it.message}" }
        return runCatching { "loaded, version ${nativeVersion()}" }
            .getOrElse { "FAILED: ${it.message}" }
    }

    fun runJvm(javaHome: String, workDir: String): String {
        loadError?.let { throw it }
        return nativeRunJvm(javaHome, workDir)
    }

    private external fun nativeVersion(): String
    private external fun nativeRunJvm(javaHome: String, workDir: String): String
}
