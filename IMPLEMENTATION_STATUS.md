# AegiMobile Studio — implementation status

Status labels are strict: **Implemented** means code exists and has a focused test or direct code-path evidence; it does not mean full device-level production validation. **Wired / build pending** means a dependency and app code are connected but the Android build/runtime has not yet been verified in GitHub Actions and on a device.

| Feature | State | Current evidence | Remaining work |
|---|---|---|---|
| Supplied Aegisub 3.2.2 source audit | Present; desktop port incomplete | `third_party_aegisub_3_2_2/`, dependency audit | Desktop wxWidgets application and its dependent systems are not ported into Android |
| Android Kotlin/C++ project | Present; Android build pending | Gradle project, JNI and CMake sources | Verify full Android build and install/run on device |
| Project Hub | Visual shell refreshed; data functions partial | Continue-last-project card, ASS/SRT import, recent project metadata cards, local recovery entry, Lua manager entry | Missing-file states, full settings screens, auto-recovery lifecycle and full UX/device testing |
| ASS/SSA import and preservation | Partial | Parser, BOM/UTF-16/UTF-8/Windows-1252 decoding, unknown-section and unedited-line preservation | More encoding/newline/attachment edge cases; full Aegisub document model |
| SRT import/export | Partial | Basic parser and serializer; unit tests | SRT cannot preserve ASS-only tags or styles |
| Event editor | Partial | Start/end/text/style/actor/effect/layer fields; add/duplicate/comment/delete | Multi-selection, robust large-file UX, complete field editor and validation |
| Styles manager | Expanded UI and document CRUD; device validation pending | Full-screen style manager/editor, eight requested family previews, color channels, alpha inputs, emphasis toggles, scale/spacing/angle, margins/encoding, 3×3 alignment, create/duplicate/delete | Font binaries/provider, real font availability, eyedropper, renderer preview fidelity and device testing |
| ASS color picker | Expanded | ASS ABGR-alpha conversion, HSV/opacity sliders, editable code, clipboard copy/paste, last ten colors | Eyedropper and direct rendered-style preview |
| Karaoke | Basic helper implemented | Parses `\\k`, `\\K`, `\\kf`, `\\ko`; weighted word splitting; preserves leading line override tags | Syllable block timeline, elastic adjacent boundaries, playback synchronization and full inline-tag preservation |
| Positioning | Basic helper implemented | `\\pos` / `\\move` insertion and directional adjustment fields | Drag directly over rendered video, transform/rotation tags and preview sync |
| Automatic media association | Implemented basic | SAF folder scan matches subtitle basename and prefers video extensions; persists URI | Recursive folder scan, multiple candidate chooser and broader storage edge cases |
| Media3 player + libass | Wired; Android build/runtime pending | `ass-media:0.5.1`, Media3 1.8.0 alignment, external ASS track and OpenGL overlay setup | Verify Maven resolution, Android build, actual subtitle rendering and device fallback behavior |
| Native JNI bridge | Partial diagnostic core | Host C++ compile and CTest passed 1/1 | It is not the original Aegisub engine; expand native bridge only as required |
| Lua script storage | Implemented | Bundled scripts copied to app-private folder; custom import/list/remove | Currently does not execute scripts |

| TypeMotion assets | Merged as bundled sources | Eight additional TypeMotion Auto4 Lua scripts, non-conflicting include modules, MoonScript sources and es_419 translation are included; duplicate Aegisub 3.2.2 include files are preserved | Scripts still need a real LuaJIT/Automation 4 runtime; source Kotlin and native JNI protocol were not supplied |
| TypeMotion native engine | Audited; not linked | Supplied ARM64 `libtypemotion.so` exports FFMS2, FreeType, libass and Lua symbols; indexed JNI API uses `app.typemotion.engine.NativeEngine` | Reconstruct the exact JNI callback/config protocol and build/verify per ABI before loading it |

| LuaJIT + Automation 4 | Pending | Original desktop source and LuaJIT source retained in upstream snapshot | Build an Android-supported LuaJIT, bridge the Automation 4 API and test real macros; no fake runtime claims |
| Waveform / spectrogram | Implemented in source; Android build/device validation pending | Streaming MediaExtractor/MediaCodec PCM decoder; bounded waveform peak envelope, 512-point FFT log-frequency bands; Canvas seek view with pinch zoom and pan | Compile Android sources, test MP3/AAC/Opus/FLAC/M4A/MKV, long files, malformed streams and lifecycle cancellation; add selection markers |
| Frame stepping | Basic source implementation; validation pending | Best-effort source FPS or packet interval detection; ExoPlayer SeekParameters.EXACT with ±1-frame controls | Validate variable-frame-rate media and actual displayed-frame accuracy on devices |
| Font manager / libass font provider | Partial | SAF TTF/OTF import, private storage, installed-font manager and seven requested family suggestions | Connect imported font directory to native libass fontconfig/provider; test family matching. Proprietary font files must be user-supplied with appropriate rights |
| Shift Timer | Partial | Signed millisecond offset for all events or selected event; negative boundary behavior covered by focused tests; undo integration; editor shortcut entry | Add multi-selection, video-frame offset and preview/history |
| Undo/redo | Partial | Up to 50 in-memory snapshots per editor session | Persist/recover transaction history across process death |
| Themes/languages/settings | Partial | Dark visual resources refreshed; language and palette preference storage; Hub settings entry | Apply all eight palettes dynamically, complete ES/PT/EN strings and configurable PlayRes |
| Editor navigation / shortcuts | Implemented in source; device validation pending | Fixed bottom navigation (Editor, Position, Karaoke, Grid, Styles); customizable shortcut row with add/remove/reorder and local persistence | Tablet/landscape tuning and full device interaction test |
| GitHub Actions | Configured; remote run required | Native CMake tests, Kotlin unit tests, Android Debug APK and artifact upload | Must pass on the user's repository; Android dependencies must resolve |
| APK | Not generated in this workspace | No Android SDK/NDK/Gradle available locally | Download only after Actions succeeds |

## Focused checks completed in this workspace

- Kotlin core sources (`AssDocument.kt` and `AssEditingTools.kt`) compiled with `kotlinc`; custom smoke tests passed for style CRUD, colors, karaoke and positioning.
- Native C++ project configured and built with CMake; CTest passed 1/1.
- Kotlin ASS unit suite: 13/13 tests passed, including BOM, 406 event lossless round trip, tags/comments and signed Shift Timer boundaries.
- Audio analyzer and waveform/spectrogram view passed a Kotlin compile check against minimal Android API stubs; this is not a substitute for the Android SDK build.
- ZIP integrity checked after packaging.
- 2026-12-04 visual shell additions passed source-level Kotlin parse scan (Android types remain unresolved without SDK) and focused ASS/Shift Timer smoke test.

## Not verified here

The Android Gradle build and APK were **not** generated in this environment because Android SDK/NDK/Gradle are unavailable. The libass Media3 dependency is connected in source but needs the GitHub Actions build and device playback validation. Audio analysis and player controls have only passed a Kotlin syntax check against lightweight Android stubs, not real codec playback. No LuaJIT/Automation 4 runtime, advanced karaoke timeline or native font provider is claimed as complete. The new font cards are previews/names only; Android may substitute missing families.
