# HeadTrackerDiagnostic

A three-layer Android diagnostic app (`com.example.headtrackerdiagnostic`, Kotlin + Jetpack Compose Material 3, Android 13 / API 33+) for testing Bluetooth earbud head tracking (e.g., Pixel Buds Pro / Pro 2, or Sony WH-1000XM5 as a control) on Android devices.

Android's `Sensor.TYPE_HEAD_TRACKER` API is typically restricted from third-party apps. To avoid silent failures, the app logs three separate layers side by side and includes a **Copy Report** button to export the snapshot:

1. **System Capability (`Spatializer`)** — `isAvailable`, `isEnabled`, `isHeadTrackerAvailable`, `immersiveAudioLevel`, listener callback count, and `BLUETOOTH_CONNECT` permission status.
2. **Dynamic Sensor Discovery (`SensorManager.getDynamicSensorList(Sensor.TYPE_ALL)`)** — Lists any connected dynamic sensors and highlights a head-tracker match.
3. **Live Event Stream (`SensorEventListener` / `onSensorChanged`)** — Attempts to subscribe at `SENSOR_DELAY_GAME`, captures `SecurityException` or errors, and renders live event count, raw values, and roll/pitch/yaw angles in degrees.

## Step 0: Pre-Flight `adb` Check

Connect your earbuds, start audio playback (multi-channel preferred), enable Spatial Audio / Head tracking if visible in settings, and run:

1. Check platform `Spatializer` configuration:

   ```bash
   adb shell dumpsys audio
   ```

   Look under `Spatial audio:` for `mHasSpatializerEffect:true` and `isSpatializerEnabled:true`.

2. Check for a registered dynamic head-tracker sensor:

   - macOS/Linux:
     ```bash
     adb shell dumpsys sensorservice | grep -i -E "dynamic|head_tracker"
     ```
   - Windows PowerShell:
     ```powershell
     adb shell dumpsys sensorservice | Select-String -Pattern "dynamic|head_tracker"
     ```

   *(Control tip: If Pixel Buds Pro show nothing, pair a Sony WH-1000XM5 headset and re-run to separate OEM OS support from earbud HID advertisement.)*

## Download the Debug APK (GitHub Actions)

Every push to `main` (or manual **Run workflow** dispatch) runs `.github/workflows/build-apk.yml` and uploads the compiled debug APK:

1. Open the **Actions** tab in this repository and select the latest green **Build Debug APK** run.
2. Under **Artifacts**, download `HeadTrackerDiagnostic-debug-apk` and extract `app-debug.apk`.
3. Install on your phone via sideloading or `adb install app-debug.apk`.

## Build Locally

Requires JDK 17+ and Android SDK (API 34):

```bash
./gradlew assembleDebug --stacktrace
```

The APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.

## Diagnosis Matrix

| `adb` `sensorservice` | App `Spatializer` | App Dynamic Sensor List | App `onSensorChanged` | Exact Verdict |
| :--- | :--- | :--- | :--- | :--- |
| Has `head_tracker` | `isHeadTrackerAvailable: true` | Lists sensor | Events firing | **Full app-level access works** — live head pose streaming is confirmed. |
| Has `head_tracker` | `isHeadTrackerAvailable: true` | Empty or blocked | `SecurityException` or 0 events | **OS supports it; app sandbox blocks direct reads** — third-party apps cannot read raw pose on this build. |
| Empty | `isAvailable: false` | Empty | 0 events | **OEM disabled Spatializer/HID head tracking** (or Spatial Audio toggle is off in settings). |
| Empty on Buds, present on XM5 | Changes with XM5 | Present on XM5 | Depends on sandbox | **Buds did not advertise `#AndroidHeadTracker#`** to this phone; OS itself supports the protocol. |

## HID Feature Property Reference

Compliant headsets advertise Usage Page `0x20` (Sensor), Usage `0xE1` (Head Tracker), with sensor description `#AndroidHeadTracker#1.0` (Classic Bluetooth) or `#AndroidHeadTracker#2.0#` (LE Audio, Android 15+).

Head-pose packets do not stream until the host sets three HID feature properties:
1. **Power State:** `Full Power` (`0x0851`)
2. **Reporting State:** `All Events` (`0x0841`)
3. **Reporting Interval:** Non-zero interval (in milliseconds)

Non-rooted Android apps cannot open `/dev/hidraw*` directly; the OS HID / Sensor HAL configures these properties when head tracking is enabled in system settings.
