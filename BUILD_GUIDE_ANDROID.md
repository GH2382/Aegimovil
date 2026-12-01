# Build guide

For the user's phone-first workflow, use [`CODESPACES_GUIDE.md`](CODESPACES_GUIDE.md): open the repository in GitHub Codespaces, upload and extract the project ZIP into the repository root, commit/push, and let GitHub Actions build the APK.

Do not use `github.dev` for this build workflow: it is a lightweight editor without the full cloud terminal. Codespaces is the cloud Linux workspace; Actions is the separate CI runner that installs JDK, Android SDK, NDK, CMake and Gradle.

## Local build requirements (optional)

- JDK 17
- Android SDK Platform 36 and Build Tools 36.0.0
- Android NDK 28.2.13676358
- CMake 3.31.6
- Gradle 8.13

Commands from the project root:

```bash
gradle --no-daemon :app:testDebugUnitTest
gradle --no-daemon :app:assembleDebug
```

APK output: `app/build/outputs/apk/debug/app-debug.apk`.

A successful build does not prove all device behavior works. ASS overlay rendering with the libass Media3 extension, font coverage, codecs, app permissions and actual playback must be checked on a physical Android device. LuaJIT/Automation 4 and waveform/spectrogram are still pending.
