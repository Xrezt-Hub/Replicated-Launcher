package com.replicated.launcher

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.system.Os
import android.system.OsConstants
import java.time.Instant

data class Report(val system: String, val jvm: String, val crash: String, val exits: String) {
    fun asText() =
        "SYSTEM\n$system\n\nJVM\n$jvm\n\nLAST JAVA CRASH\n$crash\n\nPROCESS EXITS\n$exits"
}

object Diagnostics {
    fun collect(context: Context) = Report(
        system = listOf(
            "Device: ${Build.MANUFACTURER} ${Build.MODEL}",
            "Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            "ABIs: ${Build.SUPPORTED_ABIS.joinToString()}",
            "Page size: ${Os.sysconf(OsConstants._SC_PAGESIZE)} bytes",
            "Native core: ${NativeCore.status()}",
        ).joinToString("\n"),
        jvm = jvmStatus(context),
        crash = CrashStore.read(context) ?: "None recorded",
        exits = exitHistory(context),
    )

    private fun jvmStatus(context: Context): String {
        val runtime = runCatching {
            RuntimePackageManager(context).current()?.version ?: "not imported"
        }.getOrElse { "invalid: ${it.message}" }
        val logs = listOf("jvm_probe.txt", "jvm/jvm.log", "jvm/hs_err.log").mapNotNull { name ->
            val file = java.io.File(context.filesDir, name)
            if (file.isFile) "[$name]\n" + file.readText().take(4000) else null
        }
        return (listOf("Runtime: $runtime") + logs).joinToString("\n")
    }

    private fun exitHistory(context: Context): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return "Requires Android 11+"
        val manager = context.getSystemService(ActivityManager::class.java)
        return manager.getHistoricalProcessExitReasons(context.packageName, 0, 5)
            .joinToString("\n") {
                "${Instant.ofEpochMilli(it.timestamp)} ${it.processName} " +
                    "reason=${it.reason} status=${it.status} ${it.description.orEmpty()}"
            }
            .ifEmpty { "None recorded" }
    }
}
