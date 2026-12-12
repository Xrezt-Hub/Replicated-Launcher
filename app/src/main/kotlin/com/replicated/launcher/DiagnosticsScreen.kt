package com.replicated.launcher

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.DisposableEffect
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun DiagnosticsScreen(onTestJvm: () -> Unit, onCopy: (String) -> Unit) {
    val context = LocalContext.current.applicationContext
    var revision by remember { mutableIntStateOf(0) }
    val report by produceState<Report?>(null, revision) {
        value = withContext(Dispatchers.IO) { Diagnostics.collect(context) }
    }

    var message by remember { mutableStateOf<String?>(null) }
    var importing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            importing = true
            message = "Importing…"
            scope.launch {
                message = withContext(Dispatchers.IO) {
                    runCatching { "Imported Java ${RuntimePackageManager(context).import(uri).version}" }
                        .getOrElse { "Import failed: ${it.message}" }
                }
                importing = false
                revision++
            }
        }
    }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) revision++
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    MaterialTheme(colorScheme = darkColorScheme()) {
        Surface(Modifier.fillMaxSize()) {
            Row(
                Modifier.safeDrawingPadding().padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(
                    Modifier.weight(0.3f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("Diagnostics", style = MaterialTheme.typography.headlineSmall)
                    Button(
                        onClick = { picker.launch(arrayOf("application/zip")) },
                        enabled = !importing,
                    ) { Text("Import runtime") }
                    Button(onClick = onTestJvm, enabled = !importing) { Text("Test JVM") }
                    message?.let { Text(it) }
                    Button(onClick = { revision++ }) { Text("Refresh") }
                    Button(
                        onClick = { report?.let { onCopy(it.asText()) } },
                        enabled = report != null,
                    ) { Text("Copy report") }
                    OutlinedButton(onClick = { CrashStore.clear(context); revision++ }) {
                        Text("Clear crash")
                    }
                }
                Card(Modifier.weight(0.7f).fillMaxHeight()) {
                    Text(
                        report?.asText() ?: "Collecting…",
                        Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}
