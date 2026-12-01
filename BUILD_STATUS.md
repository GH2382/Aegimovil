# Build status

- Local Android APK: **not generated** (Android SDK, NDK and Gradle are not installed in the current build workspace).
- Kotlin core: compiled with `kotlinc`; focused smoke test passed.
- Native C++: CMake build passed; CTest 1/1 passed.
- Android dependency wiring: libass Media3 `io.github.peerless2012:ass-media:0.5.1` and AndroidX Media3 `1.8.0` are declared. Remote Gradle resolution and Android packaging remain to be tested.
- GitHub Actions: workflow configured for C++ tests, Kotlin unit tests, Debug APK build, checksum and artifact upload. It has not been executed against the user's GitHub repository from this workspace.

Do not install an APK from a failed Actions run. A green workflow confirms configured compilation/tests, not complete device-level functionality; verify real ASS rendering and player behavior on Android.
