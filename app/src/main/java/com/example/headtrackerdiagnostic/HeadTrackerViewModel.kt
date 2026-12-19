package com.example.headtrackerdiagnostic

import android.app.Application
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioManager
import android.media.Spatializer
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.AndroidViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.Executors

data class SensorInfo(
    val name: String,
    val vendor: String,
    val stringType: String,
    val type: Int,
    val id: Int,
    val isDynamic: Boolean
)

data class DiagnosticUiState(
    // Layer 1: Spatializer
    val spatializerSupported: Boolean = false,
    val spatializerAvailable: Boolean = false,
    val spatializerEnabled: Boolean = false,
    val headTrackerAvailable: Boolean = false,
    val immersiveAudioLevel: String = "UNKNOWN",
    val headTrackerListenerEvents: Int = 0,
    val bluetoothPermissionGranted: Boolean = false,
    // Layer 2: Dynamic Sensors
    val dynamicSensors: List<SensorInfo> = emptyList(),
    val matchedHeadTrackerSensor: SensorInfo? = null,
    // Layer 3: Live Stream
    val streamStatus: String = "Not started",
    val eventCount: Int = 0,
    val rawValues: List<Float> = emptyList(),
    val yawDeg: Float? = null,
    val pitchDeg: Float? = null,
    val rollDeg: Float? = null,
    val lastError: String? = null
)

class HeadTrackerViewModel(application: Application) : AndroidViewModel(application),
    SensorEventListener {

    private val audioManager =
        application.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val sensorManager =
        application.getSystemService(Context.SENSOR_SERVICE) as SensorManager

    private val _state = MutableStateFlow(DiagnosticUiState())
    val state: StateFlow<DiagnosticUiState> = _state

    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private var spatializer: Spatializer? = null
    private var activeSensor: Sensor? = null

    private var headTrackerListenerRegistered = false
    private var spatializerStateListenerRegistered = false
    private var dynamicCallbackRegistered = false

    private val headTrackerListener =
        Spatializer.OnHeadTrackerAvailableListener { _, available ->
            _state.update {
                it.copy(
                    headTrackerAvailable = available,
                    headTrackerListenerEvents = it.headTrackerListenerEvents + 1
                )
            }
        }

    private val spatializerStateListener = object : Spatializer.OnSpatializerStateChangedListener {
        override fun onSpatializerEnabledChanged(spat: Spatializer, enabled: Boolean) {
            _state.update { it.copy(spatializerEnabled = enabled) }
        }

        override fun onSpatializerAvailableChanged(spat: Spatializer, available: Boolean) {
            _state.update { it.copy(spatializerAvailable = available) }
        }
    }

    private val dynamicSensorCallback = object : SensorManager.DynamicSensorCallback() {
        override fun onDynamicSensorConnected(sensor: Sensor) {
            refreshDynamicSensors()
        }

        override fun onDynamicSensorDisconnected(sensor: Sensor) {
            if (activeSensor?.id == sensor.id) {
                stopStream()
            }
            refreshDynamicSensors()
        }
    }

    fun startDiagnostics() {
        inspectSpatializer()
        if (!dynamicCallbackRegistered) {
            sensorManager.registerDynamicSensorCallback(dynamicSensorCallback, mainHandler)
            dynamicCallbackRegistered = true
        }
        refreshDynamicSensors()
    }

    fun updateBluetoothPermission(granted: Boolean) {
        _state.update { it.copy(bluetoothPermissionGranted = granted) }
        refreshDynamicSensors()
    }

    fun inspectSpatializer() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S_V2) {
            _state.update { it.copy(spatializerSupported = false) }
            return
        }
        val sp = audioManager.spatializer
        spatializer = sp
        if (!headTrackerListenerRegistered) {
            sp.addOnHeadTrackerAvailableListener(executor, headTrackerListener)
            headTrackerListenerRegistered = true
        }
        if (!spatializerStateListenerRegistered) {
            sp.addOnSpatializerStateChangedListener(executor, spatializerStateListener)
            spatializerStateListenerRegistered = true
        }

        val levelLabel = when (sp.immersiveAudioLevel) {
            Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_NONE -> "NONE"
            Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_MULTICHANNEL -> "MULTICHANNEL"
            // Value 2 is the AOSP @SystemApi constant SPATIALIZER_IMMERSIVE_LEVEL_MCHAN_BED_PLUS_OBJECTS.
            2 -> "MCHAN_BED_PLUS_OBJECTS"
            else -> "OTHER (${sp.immersiveAudioLevel})"
        }

        _state.update {
            it.copy(
                spatializerSupported = true,
                spatializerAvailable = sp.isAvailable,
                spatializerEnabled = sp.isEnabled,
                headTrackerAvailable = sp.isHeadTrackerAvailable,
                immersiveAudioLevel = levelLabel
            )
        }
    }

    fun refreshDynamicSensors() {
        val list = sensorManager.getDynamicSensorList(Sensor.TYPE_ALL)
        val mapped = list.map {
            SensorInfo(
                name = it.name ?: "Unknown",
                vendor = it.vendor ?: "Unknown",
                stringType = it.stringType ?: "",
                type = it.type,
                id = it.id,
                isDynamic = it.isDynamicSensor
            )
        }
        val match = mapped.firstOrNull {
            it.type == Sensor.TYPE_HEAD_TRACKER ||
                it.stringType.contains("head_tracker", ignoreCase = true) ||
                it.name.contains("head", ignoreCase = true)
        }

        _state.update {
            it.copy(
                dynamicSensors = mapped,
                matchedHeadTrackerSensor = match
            )
        }

        if (match != null && activeSensor == null) {
            val sensorObj = list.firstOrNull { it.id == match.id }
            if (sensorObj != null) startStream(sensorObj)
        }
    }

    private fun startStream(sensor: Sensor) {
        activeSensor = sensor
        val sensorName = sensor.name ?: "Unknown"
        _state.update { it.copy(streamStatus = "Subscribing to $sensorName...", lastError = null) }
        try {
            val ok = sensorManager.registerListener(
                this,
                sensor,
                SensorManager.SENSOR_DELAY_GAME
            )
            _state.update {
                it.copy(
                    streamStatus = if (ok) "Subscribed — waiting for events" else "registerListener returned false"
                )
            }
        } catch (se: SecurityException) {
            _state.update {
                it.copy(
                    streamStatus = "Blocked by SecurityException",
                    lastError = se.message ?: "SecurityException"
                )
            }
        } catch (e: Exception) {
            _state.update {
                it.copy(
                    streamStatus = "Error subscribing",
                    lastError = e.message ?: e.javaClass.simpleName
                )
            }
        }
    }

    private fun stopStream() {
        sensorManager.unregisterListener(this)
        activeSensor = null
        _state.update { it.copy(streamStatus = "Stopped") }
    }

    override fun onSensorChanged(event: SensorEvent) {
        val vals = event.values.toList()
        val rx = vals.getOrNull(0) ?: 0f
        val ry = vals.getOrNull(1) ?: 0f
        val rz = vals.getOrNull(2) ?: 0f
        val toDeg = (180.0 / Math.PI).toFloat()

        _state.update {
            it.copy(
                streamStatus = "Streaming live",
                eventCount = it.eventCount + 1,
                rawValues = vals,
                rollDeg = rx * toDeg,
                pitchDeg = ry * toDeg,
                yawDeg = rz * toDeg
            )
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onCleared() {
        super.onCleared()
        stopStream()
        if (dynamicCallbackRegistered) {
            sensorManager.unregisterDynamicSensorCallback(dynamicSensorCallback)
            dynamicCallbackRegistered = false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S_V2) {
            if (headTrackerListenerRegistered) {
                spatializer?.removeOnHeadTrackerAvailableListener(headTrackerListener)
                headTrackerListenerRegistered = false
            }
            if (spatializerStateListenerRegistered) {
                spatializer?.removeOnSpatializerStateChangedListener(spatializerStateListener)
                spatializerStateListenerRegistered = false
            }
        }
        executor.shutdown()
    }
}
