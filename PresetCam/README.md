# PresetCam

A native pro camera for the Galaxy S25 Ultra (minSdk 29, target/compile SDK 36), built on CameraX
with Camera2 interop where CameraX has no API. Every control maps to a real camera parameter;
anything the phone does not expose to third-party apps is detected and labelled, never faked.

## Status: Step 0 (v1 builds) + Step 1 (capability probe)

| Area | State |
| --- | --- |
| Build (Gradle 8.14.3 wrapper, AGP 8.11.2, Kotlin 2.2.21) | ✅ compiles, lint clean |
| Unit tests (planner, formatting, JSON codec, preset merge, feature matrix) | ✅ 42 passing |
| Camera Lab probe + JSON export + FEATURE_MATRIX.md generator | ✅ built, ⏳ needs a run on the phone |
| Debug + release APK | ✅ built in CI (`presetcam-apks` artifact) |
| On-device test on the S25 Ultra | ⏳ needs you: install the APK and report back |

### Camera Lab (Step 1)

The flask icon opens Camera Lab. It dumps every logical **and physical** camera: sensors, focal lengths,
apertures, pixel arrays (including maximum-resolution mode), JPEG/RAW sizes, ISO and exposure ranges,
zoom range, OIS/EIS/preview stabilization, max fps per video size, constrained high-speed configs,
10-bit profiles, output formats (JPEG_R, HEIC, HEIC_ULTRAHDR, P010), Android 16 CCT white balance,
tonemap modes, colour spaces, stream use cases, Camera2 extensions, concurrent camera sets, and CameraX's own
view (extensions per lens, SDR/HLG qualities, feature-group queries such as HLG10 + 60 fps + preview stabilization).
It shows the results as an on-screen table, writes `device_profile.json` and `FEATURE_MATRIX.md`, and
shares both.

### What v1 does

- **Photo**: JPEG, RAW (DNG), RAW + JPEG (CameraX 1.5 `OUTPUT_FORMAT_RAW_JPEG`), saved to `Pictures/PresetCam`.
- **Video**: 480p–4K, 24/30/60 fps with a 60 → 30 fallback, audio optional, saved to `Movies/PresetCam`.
- **Samsung processing** through CameraX Extensions (Auto, HDR, Night, Bokeh, Face retouch):
  offered only for the ones the phone reports, and photo-only.
- **Manual**: ISO, shutter, EV, AWB illuminant presets, AWB lock, manual focus / infinity, via Camera2 interop.
- **ExposurePlanner**: resolves every preset against the real capabilities and your shooting rules,
  and shows each adjustment as a warning (ISO ≤ 400 on the main sensor, handheld shutter ≥ 1/(2 × focal),
  1/125 for people, native stops 0.6/1/2/3/5/10x, past ~30x is mostly upscaling).
- **Presets**: the 8 agreed built-ins (Daily, Daylight RAW, Portrait 3x, Night, Tripod night RAW, Action,
  Zoom 5x, Video 4K60). Edit, save, save as new, revert, delete, and reset a built-in to its default.
- **Settings to keep**: the last preset and its live values (mode, zoom, Pro values) are restored at launch.
- **Live 3A overlay**: ISO, exposure time, focus distance, focal length, and AE/AF/AWB state from capture results.

Rebind rules: a CameraX rebind happens only when mode / extension / format / quality / fps changes.
Camera2 overrides are cleared on every new session. Zoom, ISO, shutter, WB, focus and EV are applied live.

## Layout

```
app/src/main/java/com/presetcam/
  domain/       pure Kotlin: CameraPreset, ExposurePlanner, CameraCapabilities, DefaultPresets
  data/         PresetCodec (versioned JSON), PresetRepository + SessionStateRepository (DataStore)
  camera/       CameraEngine (CameraX + Camera2 interop)
  processing/   (Step 2+: GPU pipeline, multi-frame engine)
  ui/           MainActivity gate, CameraViewModel, CameraScreen, PresetEditorSheet
  ui/components shutter, zoom pills, mode selector, gallery thumbnail, 3A overlay
```

## Build

```bash
cd PresetCam
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### Release signing

CI signs the release APK when these repository secrets exist. Without them the APK is left
unsigned, never debug-signed.

| Secret | Value |
| --- | --- |
| `PRESETCAM_KEYSTORE_BASE64` | `base64 -w0 release.jks` |
| `PRESETCAM_KEYSTORE_PASSWORD` | keystore password |
| `PRESETCAM_KEY_ALIAS` | key alias |
| `PRESETCAM_KEY_PASSWORD` | key password |

Create a keystore once with
`keytool -genkeypair -v -keystore release.jks -keyalg RSA -keysize 4096 -validity 10000 -alias presetcam`.
For a local release build, put the same values in a git-ignored `PresetCam/keystore.properties`
(`storeFile`, `storePassword`, `keyAlias`, `keyPassword`).

## Honest limits (verified per device by the Step 1 probe)

A third-party app cannot use Samsung's internal ISP pipeline, Space Zoom AI or 960 fps super slow-mo.
Where Samsung's processing is better, PresetCam uses the CameraX extensions Samsung exposes. Where an
app can do better (RAW, manual control, presets, pro video tools, multi-frame merge), PresetCam builds it.
