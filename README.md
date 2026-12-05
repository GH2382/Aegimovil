# AegiMobile Studio — Professional Subtitle Editor

Android-native development base derived from the supplied Aegisub 3.2.2 source tree. The application UI is Kotlin/Android Views; the native module is C++/JNI; media playback uses AndroidX Media3. This repository deliberately distinguishes implemented behavior from unfinished integrations.

> **Development status:** this is an Android-native development base, not yet a complete port of desktop Aegisub. It now includes basic ASS style tools, color conversion/HSV picker, karaoke helper, `\pos`/`\move` helper, SAF same-basename media association, and a Media3 player wired to the `libass-android` ASS renderer extension. The Android Gradle build and on-device rendering still need verification in GitHub Actions and on a physical device. Waveform/spectrogram and player-control code is now present but awaits Android/device validation. LuaJIT/Automation 4 execution, native font-provider integration, frame-accurate presentation validation, advanced karaoke timing and full localization remain unfinished. No APK is included in the source ZIP.

## Source archives analyzed

The supplied `Aegisub-3.2.2-migrated(1).zip` and `Aegisub-master.zip` have the same 2,193 file contents (different ZIP hashes/metadata only). The first archive is retained under `third_party_aegisub_3_2_2/`. Several declared git submodules in the original archive are empty directories; see [dependency audit](docs/DEPENDENCIES.md).

## Implemented in this base

- Native Android application shell and Project Hub.
- Open ASS, SSA and SRT with Android Storage Access Framework; imported files are copied into app-private project storage.
- ASS text model that preserves unedited source lines, original per-line newline endings, unknown sections/metadata, styles, comments and raw tag text.
- Dialogue/Comment event listing and basic editing, duplication, comment toggle, removal, creation, whole-project and selected-event Shift Timer in signed milliseconds, in-memory undo/redo snapshots (50 states per open session), and ASS/SRT export.
- Event-list search across event number, timestamps, style, actor, effect, raw ASS text and tags. Filtered rows retain their original document indices, so editing a search result targets the correct event.
- Full, wrapped event text in the list without the previous two-line ellipsis; comments are visibly identified and counted separately from dialogue events.
- ASS parser hardening for UTF-8 BOM headers and preservation of leading spaces in the Text field after the ASS field separator. Regression coverage includes opaque alpha tags, commented events and large event counts.
- Default blank ASS project named `untitled.ass`, with PlayRes 1920×1080 and the requested Arial 65 / blue-white-dark-blue style values.
- Atomic local saves with a temporary file and backup/rollback attempt.
- Persistent recent-project metadata and persisted media URI reference.
- Media3 video/audio playback using device-supported decoders, with a same-basename SAF media-folder matcher and a libass Media3 external ASS subtitle track wired into the player. Added source-level waveform/FFT spectrogram, PCM decoding, seek marker, touch scrub, pinch zoom, ±1/5-second seek, speed and volume controls; device-level rendering and codec coverage remain pending.
- Original Aegisub `automation/autoload/*.lua` files bundled into app-private storage on first launch; custom Lua import/list/remove. Scripts are still not executable because the Android LuaJIT/Automation 4 runtime has not been ported.
- TTF/OTF font file import/list/remove in private storage, plus style-font suggestions for Carrois Gothic SC, Comic Sans MS, Courier New, Lucida Console, Monotype Corsiva, Roboto and Times New Roman. Imported fonts are not yet connected to libass native fontconfig.
- C++/JNI diagnostic summary bridge and host-side native unit test.
- GitHub Actions workflow for Android Debug APK artifact generation.

## Recommended build workflow: Codespaces + Actions

The simplest phone-only process is documented in [`CODESPACES_GUIDE.md`](CODESPACES_GUIDE.md). Open your GitHub repository in **Code → Codespaces**, upload the project ZIP into the Codespace Explorer, extract it into the repository root, and run `git add -A`, `git commit` and `git push`. GitHub Actions then runs the configured tests and builds the Debug APK. Codespaces is the cloud editor/terminal; Actions is the Android build server.

After a successful run, open **Actions → Android APK and native checks → Artifacts** and download `AegiMobileStudio-debug`. The artifact contains `AegiMobileStudio-debug.apk` and `SHA256SUMS.txt`.

You can also start the workflow manually from **Actions → Android APK and native checks → Run workflow**.

## Local build

Requires JDK 17, Android SDK platform 36, Android build-tools 36.0.0, NDK 28.2.13676358, CMake 3.31.6 and Gradle 8.13. Then run:

```sh
gradle :app:testDebugUnitTest :app:assembleDebug
```

Expected output: `app/build/outputs/apk/debug/app-debug.apk`.

## Important technical boundaries

- The desktop `src/*.cpp` files are preserved in `third_party_aegisub_3_2_2/`, but the old wxWidgets desktop application has not been compiled into Android. Its dependencies and UI framework make this a porting job, not a direct Gradle import.
- The original desktop source dependencies include empty submodule placeholders. The Android player uses the separately published `libass-android` Media3 extension; that does not mean the entire desktop Aegisub engine has been ported.
- The original LuaJIT source and Automation 4 source/scripts are retained in the original tree, but are not built into the APK and cannot execute scripts yet.
- SRT conversion cannot preserve ASS-only styling, vector drawings, karaoke timing, or other properties not representable in SRT.

See `PROGRESS.md`, `IMPLEMENTATION_STATUS.md`, `BUILD_STATUS.md`, `CODESPACES_GUIDE.md`, and the `docs/` directory before treating this as a production editor.

## Current feature matrix

See [`IMPLEMENTATION_STATUS.md`](IMPLEMENTATION_STATUS.md) for the feature-by-feature state, [`PROGRESS.md`](PROGRESS.md) for completed work and next steps, and [`BUILD_STATUS.md`](BUILD_STATUS.md) for exact APK status. These files are part of the project and should be updated after every subsequent integration session.


## Visual shell update (2026-12-04)

See [VISUAL_SHELL_2026-12-04.md](VISUAL_SHELL_2026-12-04.md) for the updated Hub, editor navigation, customizable shortcuts, and expanded ASS style manager. This is a UI refresh on the existing native project, not a standalone HTML prototype. Font binaries are not bundled, and Automation 4 execution plus native libass font-provider wiring remain pending.


## TypeMotion integration audit

The project now includes additional TypeMotion automation sources and the es_419 translation catalogue. See `TYPEMOTION_INTEGRATION_2026-12-04.md` for the asset inventory, class architecture findings, native library audit and safe integration plan. TypeMotion's prebuilt native binary is not loaded by Aegimovil yet; Automation 4 execution is still pending.
