package com.replicated.launcher

import android.content.Context
import java.io.File
import java.time.Instant

object CrashStore {
    private const val FILE_NAME = "last_crash.txt"

    private fun file(context: Context) = File(context.filesDir, FILE_NAME)

    fun install(context: Context) {
        val target = file(context.applicationContext)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                target.writeText(
                    "${Instant.now()} thread=${thread.name}\n${error.stackTraceToString()}"
                )
            } catch (_: Throwable) {
                // Never mask the original crash.
            } finally {
                previous?.uncaughtException(thread, error)
            }
        }
    }

    fun read(context: Context): String? =
        file(context).takeIf { it.isFile }?.readText()

    fun clear(context: Context) {
        file(context).delete()
    }
}
