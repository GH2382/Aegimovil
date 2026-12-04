# Development progress

## Completed in this integration pass

- Connected the Media3 playback source to the `libass-android` ASS renderer dependency, using the published `ass-media:0.5.1` artifact and the matching Media3 `1.8.0` runtime line.
- Added external project ASS subtitle track configuration to the video player using the local project file and an OpenGL overlay renderer configuration.
- Added basic ASS style CRUD to the document model and UI: create, edit, duplicate and guarded delete; fixed serialization for newly created/duplicated styles.
- Added ASS color conversion for ABGR/alpha and a basic HSV/opacity selector with ten recent colors.
- Added basic karaoke parsing and weighted word timing generation for `\\k`, `\\K`, `\\kf` and `\\ko`; preserve leading line-wide override tags when auto-generating.
- Added basic `\\pos` and `\\move` helpers with directional coordinate adjustment fields.
- Added SAF same-basename media association, video preference and persisted media folder/media URI metadata.
- Expanded focused Kotlin tests and updated build/status documentation.
- Added a dedicated phone-first GitHub Codespaces + Actions guide.

## Checks completed

- Kotlin core compilation and focused smoke test: passed.
- Native CMake compile and CTest: passed (1/1).
- Android Gradle APK build: not run in this workspace; run through GitHub Actions.

## Remaining major engineering tasks

1. Build and connect Android-compatible LuaJIT, then implement the Automation 4 runtime surface (`register_macro`, subtitle data, selected/active lines, dialogs, undo points and script errors) and test actual Aegisub macros.
2. Implement waveform/spectrogram decoding and a memory-safe downsampled timeline.
3. Implement karaoke syllable timeline with elastic adjacent timing and playback sync.
4. Complete font import/provider integration with libass.
5. Add frame-accurate stepping, full theme/language resources and process-persistent undo history.
6. Validate external ASS rendering, fonts, all media formats and large projects on a physical Android device.


## Visual shell pass — 2026-12-04

- Applied the supplied mobile dark-UI reference to the existing native Android screens: Hub, editor HUD, style manager, style editor, color picker and positioning controls.
- Added persistent reorderable shortcuts and fixed editor section navigation.
- Added selected-line playback/solo-audio audition controls and event metrics (duration, character count, CPS).
- The updated MainActivity has not been compiled against a real Android SDK in this workspace.
