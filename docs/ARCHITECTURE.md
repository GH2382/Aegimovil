# Architecture

## Current Android modules

| Layer | Current implementation | Boundary |
|---|---|---|
| Android UI | Kotlin `AppCompatActivity` and native Android Views | Editor is a first vertical workflow, not the complete desktop-style workspace |
| Project Hub | `ProjectStore`, private app files, SharedPreferences metadata | Recent project details are basic; no Room schema/migrations yet |
| ASS document | `AssDocument` preserves raw lines and parses event fields | Not the original `AssFile` class; not a complete format validator |
| Native bridge | C++17 / JNI (`aegi_native`) | Diagnostic summary only; not the Aegisub core or libass renderer |
| Multimedia | AndroidX Media3 ExoPlayer + `PlayerView` | Uses platform-supported codecs; no ASS overlay renderer |
| File access | Storage Access Framework `OpenDocument` / `CreateDocument` | Imports copy subtitle bytes to private storage; external grants are retained where supported |
| Automation files | App-private `automation/autoload` directory | Import/list/remove only; no Lua execution host |

## Original source placement

The complete supplied Aegisub 3.2.2 tree is kept at `third_party_aegisub_3_2_2/`. The original `ass_file.cpp`, `ass_karaoke.cpp`, `auto4_lua.cpp`, `subtitles_provider_libass.cpp`, and audio renderers are preserved there. They are not currently compiled by the Android CMake target because the original program is tightly coupled to wxWidgets, libaegisub, Boost and desktop APIs, and declared submodule sources are absent.

## Next integration sequence

1. Obtain and pin the missing third-party source revisions and license notices.
2. Build FreeType, FriBidi, HarfBuzz and libass for Android ABIs through NDK/CMake; expose a small JNI API that returns rendered RGBA bitmaps.
3. Connect that surface to Media3 frame timestamps without blocking the UI thread.
4. Build LuaJIT for Android ABIs and port Aegisub Automation 4 host semantics: script discovery, top-level registration, subtitles/style objects, dialog callbacks, progress/cancel and transactional commit/undo.
5. Port karaoke parsing/timing from Aegisub semantics; then waveform/spectrogram, style editor, font discovery and positioning coordinate transforms.
6. Add instrumentation tests on physical Android devices for SAF, player lifecycle, memory, and rendering.
