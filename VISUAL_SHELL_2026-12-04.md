# Aegimovil — Visual shell refresh (2026-12-04)

This update applies the supplied Hub, subtitle-style panel, and editor-HUD references to the existing Android project. It keeps the native Android application architecture and the existing ASS document/player/audio implementation; it is not a separate HTML mockup.

## Implemented in this pass

- Dark visual system: `#090B11` background, graphite/navy panels, near-black fields, lavender-blue accent, and muted secondary text.
- Project Hub with product identity, continuation card, create-new ASS and import actions, recent projects with format/resolution/event/media metadata, Lua manager entry point, and transparent engine status.
- Full-screen style manager with style previews and create, edit, duplicate, and delete actions.
- Full-screen style editor with the reference font-family names, in-app sample previews, style name and font size, Bold/Italic/Underline/StrikeOut toggles, four ASS color channels (Primary, Secondary, Outline, Back), per-channel alpha values, border style/width, shadow, scale X/Y, spacing, angle, 3×3 alignment, margins, and encoding.
- Existing HSV/alpha ASS color picker retained; recently used colors remain stored in the app preferences.
- Fixed editor bottom navigation for Editor, Position, Karaoke, Grid, and Styles.
- User-configurable editor shortcut row. Shortcuts can be added, removed, reordered, and saved locally.

## Limits that remain explicit

- The font family names shown in the selector are candidates/previews. The application does not bundle licensed font binaries for all listed families. Android may substitute a similar face if the family is not installed. Imported TTF/OTF files are stored privately, but wiring them into libass's native font provider remains a separate implementation task.
- The style editor writes ASS style fields to the document; visual rendering still depends on the linked libass renderer and must be validated on-device against test videos and ASS scripts.
- Automation 4/Lua macro execution is not implemented yet; imported scripts remain stored but are not run.
- Karaoke, Position, and Grid remain entry points into the current working tools/list, not a complete replacement for all Aegisub desktop workflows.
- Android Gradle/APK build and device screenshot testing were not run in this environment because Android SDK/NDK and Gradle are not installed here.
