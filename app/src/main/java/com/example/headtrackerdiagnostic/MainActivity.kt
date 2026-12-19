package com.example.headtrackerdiagnostic

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {
    private val viewModel: HeadTrackerViewModel by viewModels()

    private val bluetoothPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.updateBluetoothPermission(granted)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val hasBluetoothPermission = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.BLUETOOTH_CONNECT
        ) == PackageManager.PERMISSION_GRANTED
        viewModel.updateBluetoothPermission(hasBluetoothPermission)
        if (!hasBluetoothPermission) {
            bluetoothPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
        }

        viewModel.startDiagnostics()

        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    DiagnosticScreen(viewModel = viewModel)
                }
            }
        }
    }
}

private fun formatDiagnosticReport(s: DiagnosticUiState): String = buildString {
    appendLine("Head Tracker Diagnostic Report")
    appendLine("------------------------------")
    appendLine("1. System Spatializer")
    appendLine("  Supported (API 32+): ${s.spatializerSupported}")
    appendLine("  BLUETOOTH_CONNECT granted: ${s.bluetoothPermissionGranted}")
    appendLine("  isAvailable: ${s.spatializerAvailable}")
    appendLine("  isEnabled: ${s.spatializerEnabled}")
    appendLine("  isHeadTrackerAvailable: ${s.headTrackerAvailable}")
    appendLine("  immersiveAudioLevel: ${s.immersiveAudioLevel}")
    appendLine("  Listener callbacks: ${s.headTrackerListenerEvents}")
    appendLine("2. Dynamic Sensors (TYPE_ALL)")
    appendLine("  Found: ${s.dynamicSensors.size}")
    s.dynamicSensors.forEach { info ->
        appendLine("  - Name: ${info.name}")
        appendLine("    Vendor: ${info.vendor}")
        appendLine("    StringType: ${info.stringType}")
        appendLine("    Type ID: ${info.type} | Sensor ID: ${info.id} | Dynamic: ${info.isDynamic}")
    }
    appendLine("3. Live Event Stream")
    appendLine("  Status: ${s.streamStatus}")
    appendLine("  Event count: ${s.eventCount}")
    s.lastError?.let { appendLine("  Error: $it") }
    if (s.rawValues.isNotEmpty()) {
        appendLine("  Raw values: ${s.rawValues.joinToString { "%.3f".format(it) }}")
        appendLine("  Roll (deg): ${"%.1f".format(s.rollDeg ?: 0f)}")
        appendLine("  Pitch (deg): ${"%.1f".format(s.pitchDeg ?: 0f)}")
        appendLine("  Yaw (deg): ${"%.1f".format(s.yawDeg ?: 0f)}")
    }
}

@Composable
fun DiagnosticScreen(viewModel: HeadTrackerViewModel) {
    val s by viewModel.state.collectAsState()
    val clipboardManager = LocalClipboardManager.current
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Head Tracker Diagnostic", style = MaterialTheme.typography.headlineSmall)

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                viewModel.inspectSpatializer()
                viewModel.refreshDynamicSensors()
            }) {
                Text("Refresh All Layers")
            }
            OutlinedButton(onClick = {
                clipboardManager.setText(AnnotatedString(formatDiagnosticReport(s)))
                Toast.makeText(context, "Diagnostic report copied", Toast.LENGTH_SHORT).show()
            }) {
                Text("Copy Report")
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("1. System Spatializer", style = MaterialTheme.typography.titleMedium)
                Text("Supported (API 32+): ${s.spatializerSupported}")
                Text("BLUETOOTH_CONNECT granted: ${s.bluetoothPermissionGranted}")
                Text("isAvailable: ${s.spatializerAvailable}")
                Text("isEnabled: ${s.spatializerEnabled}")
                Text("isHeadTrackerAvailable: ${s.headTrackerAvailable}")
                Text("immersiveAudioLevel: ${s.immersiveAudioLevel}")
                Text("Listener callbacks: ${s.headTrackerListenerEvents}")
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("2. Dynamic Sensors (TYPE_ALL)", style = MaterialTheme.typography.titleMedium)
                Text("Found: ${s.dynamicSensors.size}")
                if (s.dynamicSensors.isEmpty()) {
                    Text("No dynamic sensors exposed. Check Bluetooth connection & Spatial Audio toggle.")
                } else {
                    s.dynamicSensors.forEach { info ->
                        HorizontalDivider(Modifier.padding(vertical = 4.dp))
                        Text("Name: ${info.name}")
                        Text("Vendor: ${info.vendor}")
                        Text("StringType: ${info.stringType}")
                        Text("Type ID: ${info.type} | Sensor ID: ${info.id}")
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("3. Live Event Stream", style = MaterialTheme.typography.titleMedium)
                Text("Status: ${s.streamStatus}")
                Text("Event count: ${s.eventCount}")
                s.lastError?.let { Text("Error: $it", color = MaterialTheme.colorScheme.error) }
                if (s.rawValues.isNotEmpty()) {
                    Text("Raw values: ${s.rawValues.joinToString { "%.3f".format(it) }}")
                    Text("Roll (deg): ${"%.1f".format(s.rollDeg ?: 0f)}")
                    Text("Pitch (deg): ${"%.1f".format(s.pitchDeg ?: 0f)}")
                    Text("Yaw (deg): ${"%.1f".format(s.yawDeg ?: 0f)}")
                }
            }
        }
    }
}
