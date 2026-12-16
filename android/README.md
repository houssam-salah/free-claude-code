# Free Claude Code — Android app

Runs the free-claude-code proxy **on your phone** as an APK. The app embeds
CPython 3.14 (via [Chaquopy](https://chaquo.com/chaquopy/)) and the proxy's own
Python packages, and keeps the server alive in a foreground service.

Claude Code itself does not run inside the app. Point any Claude Code client at
it, for example Claude Code in [Termux](https://termux.dev) on the same phone, or
a laptop on the same Wi-Fi.

## Use it

1. Install the APK. Android asks you to allow installs from your browser or file manager.
2. Open **Free Claude Code**. In **Configuration (.env)**, set a provider key and
   `MODEL` (e.g. `NVIDIA_NIM_API_KEY` + `MODEL="nvidia_nim/z-ai/glm4.7"`), then **Save**.
3. Tap **Start proxy**. The first start downloads the tokenizer, so it needs internet.
4. Run the command shown under **Connect Claude Code**, e.g. in Termux:

   ```bash
   ANTHROPIC_BASE_URL="http://127.0.0.1:8082" ANTHROPIC_AUTH_TOKEN="freecc" claude
   ```

`HOST="127.0.0.1"` (the default) accepts only apps on the phone. Set
`HOST="0.0.0.0"` to accept other devices on your network, and set
`ANTHROPIC_AUTH_TOKEN` when you do.

### Differences from the desktop proxy

| Feature | Android |
| --- | --- |
| Proxy API, all six providers, model routing, streaming, web tools | Yes |
| Discord / Telegram bots | No: they launch the `claude` CLI, which an app cannot run. `MESSAGING_PLATFORM` is forced to `none` |
| Voice transcription | No |
| CPU | arm64-v8a only (all phones from the last ~8 years) |

## Build it

Requirements: JDK 17+, Android SDK (platform 36), Python 3.14 on `PATH`
(Chaquopy uses it at build time), and a UTF-8 locale. Python 3.14's `venv`
creates a `𝜋thon` symlink that Gradle cannot hash under the C locale.

```bash
cd android
echo "sdk.dir=$ANDROID_HOME" > local.properties
LC_ALL=C.UTF-8 ./gradlew assembleRelease
# -> app/build/outputs/apk/release/app-release.apk
```

The Gradle build copies `api/ cli/ config/ core/ messaging/ providers/` and
`.env.example` from the repository root, so the app always ships the current
proxy code.

### Native wheels

PyPI has no Android builds of `pydantic-core`, `jiter`, `tiktoken`, `regex`, or
`aiohttp` 3.13.5. Prebuilt wheels for CPython 3.14 / arm64-v8a are committed in
`wheels/`. `build-wheels.sh` rebuilds them. It needs the Android NDK, rustup
with the `aarch64-linux-android` target, and `python3.14`. Run it after changing
any of those versions in `uv.lock`, and keep `app/requirements-android.txt` in
sync.

### Signing

Without configuration, release builds are signed with the local debug key. To
install updates over an existing install, sign every build with the same key.
Create `android/keystore.properties` (it is git-ignored):

```properties
storeFile=release.keystore
storePassword=...
keyAlias=...
keyPassword=...
```
