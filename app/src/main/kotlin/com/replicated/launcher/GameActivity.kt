package com.replicated.launcher

import android.os.Bundle
import android.os.Process
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import java.io.File
import kotlin.concurrent.thread

/** Runs in the :game process. HotSpot can be created only once per process. */
class GameActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val view = TextView(this).apply {
            text = "Starting JVM…"
            setPadding(48, 48, 48, 48)
        }
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(view)
        })

        val app = applicationContext
        thread(name = "jvm-probe") {
            val result = runCatching {
                val manager = RuntimePackageManager(app)
                val runtime = requireNotNull(manager.current()) { "No runtime imported" }
                manager.verify(runtime)
                val work = File(app.filesDir, "jvm").apply { mkdirs() }
                NativeCore.runJvm(runtime.home.absolutePath, work.absolutePath)
            }.getOrElse { "FAILED: ${it.message}" }
            File(app.filesDir, "jvm_probe.txt").writeText(result)
            runOnUiThread { view.text = result }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) Process.killProcess(Process.myPid())
    }
}
