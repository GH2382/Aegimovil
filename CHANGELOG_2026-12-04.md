# Changelog — 2026-12-04

## Visual shell refresh

- Rebuilt the Project Hub as a mobile-first dark studio home with a continuation card, create/import actions, local recovery entry point, Lua manager entry point, recent project cards, and honest engine-status disclosure.
- Converted ASS style administration and editing into full-screen dark panels with font-family previews, four ASS color channels, per-channel opacity inputs, text emphasis toggles, complete core typography/geometry fields, and a 3×3 Alignment selector.
- Expanded the HSV/alpha color picker with editable ASS code, clipboard paste/copy, and a ten-color recent palette.
- Added fixed editor navigation for Editor, Position, Karaoke, Grid, and Styles.
- Added persistent, add/remove/reorder editor shortcuts.
- Added selected-line playback and audio-only line audition controls, playback stop at event end, and an eight-way positional pad with center reset.
- Added duration, character count, CPS, PlayRes, and detected-FPS information to the editor.
- Updated the application dark palette and theme resources.


## TypeMotion merge
- Added eight additional TypeMotion Auto4 Lua scripts to the bundled automation catalogue.
- Merged non-conflicting TypeMotion include libraries and retained colliding 3.4.2 variants separately without replacing Aegisub 3.2.2 files.
- Added the TypeMotion es_419 PO catalogue as a localization source.
- Audited the TypeMotion ARM64 native library and JNI contract; intentionally not loaded or packaged as an app runtime until its config/protocol can be reconstructed.
