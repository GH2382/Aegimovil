# Build status

- Local Android APK: **not generated** (Android SDK, NDK and Gradle are not installed in the current build workspace).
- Kotlin ASS core: 13/13 unit tests passed with BOM, leading-space, opaque tags/comments, 650-event round-trip, exact 406-entry regression, and signed Shift Timer tests.
- Android UI changes (searchable, full-text event list, comments, PCM waveform/spectrogram, playback tools, fonts and Shift Timer) are source changes only; the audio classes passed a Kotlin syntax compile against lightweight Android stubs, and MainActivity has no Kotlin parser errors. Full Android compilation still requires GitHub Actions / Android SDK.
- Native C++: CMake build passed; CTest 1/1 passed.
- Android dependency wiring: libass Media3 `io.github.peerless2012:ass-media:0.5.1` and AndroidX Media3 `1.8.0` are declared. Remote Gradle resolution and Android packaging remain to be tested. Imported font files are not yet passed to the renderer.
- LuaJIT / Automation 4: not implemented; Lua files still import and list only.
- GitHub Actions: workflow configured for C++ tests, Kotlin unit tests, Debug APK build, checksum and artifact upload. It has not been executed against the user's GitHub repository from this workspace.

Do not install an APK from a failed Actions run. A green workflow confirms configured compilation/tests, not complete device-level functionality; verify real ASS rendering and player behavior on Android.
