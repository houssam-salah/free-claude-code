# PresetCam feature matrix — awaiting the S25 Ultra probe

This file is **generated on the phone** by Camera Lab and is deliberately empty until the probe has
run on the real device. No value here is guessed.

To fill it in:

1. Install the debug APK (CI artifact `presetcam-apks`, or `./gradlew :app:installDebug`).
2. Open PresetCam, then tap the flask icon (top bar) to open **Camera Lab**, then tap **Run probe**.
3. Tap **Share JSON + matrix**, or pull the files over USB:
   `adb pull /sdcard/Android/data/com.presetcam.debug/files/probe/`
4. Commit `FEATURE_MATRIX.md` over this file and `device_profile.json` next to it.

The matrix grades ~55 features in five groups (sensor and stills, video, colour and formats,
Samsung extensions and multi-camera, dependent modes) as SUPPORTED / PARTIAL / NOT EXPOSED, each
with the Camera2/CameraX evidence behind it. The rules are in
`app/src/main/java/com/presetcam/domain/probe/FeatureMatrix.kt` and covered by `FeatureMatrixTest`.
