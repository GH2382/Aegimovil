# Aegimovil changes — 2026-12-01

## ASS import and fidelity
- Recognize a UTF-8 BOM on the first line when detecting `[Script Info]` and subsequent ASS sections, without deleting the BOM from the serialized source.
- Preserve additional spaces at the beginning of an event's `Text` field. Only the conventional single separator space after `Dialogue:` / `Comment:` is removed.
- Keep Dialogue and Comment records, opaque alpha tags (`\alpha`, `\1a`–`\4a`), unknown sections and raw ASS override blocks intact during an untouched round trip.

## Event editor
- Replace the two-line ellipsized event preview with fully wrapped, selectable raw ASS text.
- Give the event list a larger, independently scrollable viewport.
- Show total events, Dialogue count and Comment count separately.
- Mark Comment rows as comments that do not render as dialogue.
- Add search across event number, start/end time, style, actor, effect and raw ASS text/tags.
- Keep the original document index in each filtered row, so selecting an item from search never edits a different event.
- Reset the search when opening another project.

## Regression verification
- Added a 406-event regression test (371 Dialogue + 35 Comment) containing opaque alpha tags and asserting exact serialization.
- Added UTF-8 BOM, metadata, leading Text whitespace, Comment and opaque-tag preservation tests.
- Kotlin ASS core compiled and passed a smoke test covering BOM, metadata, tags, comments, leading spaces and a 650-event round trip.
- Native C++ build and CTest passed (1/1).
- Android Gradle packaging was not run in this workspace because Android SDK/NDK and Gradle are unavailable here. Run the included GitHub Actions workflow to verify the APK build.


## Audio, player, fonts and Shift Timer (source-level update)
- Added streaming PCM decoding through MediaExtractor/MediaCodec; the entire decoded audio is not retained in memory.
- Added bounded waveform peak envelopes, 512-sample FFT log-frequency spectrum, waveform/spectrogram Canvas modes, seek-on-touch, playback cursor and pinch zoom/pan.
- Added play/pause, volume, speed presets, ±1-frame (best-effort interval), ±1/5-second seek, timeline slider and active-line sync.
- Added app-private TTF/OTF import/list/remove and suggestions for the seven font families in the supplied image.
- Expanded Shift Timer to whole-project and selected-event signed millisecond offsets, with undo.
- Important limitations: fonts are not yet exposed to the native libass font provider; Automation 4/LuaJIT still cannot execute scripts; frame stepping needs device validation.
- Android SDK/NDK/Gradle are not available here, so there is no Android APK build or real-device verification.
