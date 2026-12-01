# Supplied-source and dependency audit

## Archive comparison

- `Aegisub-3.2.2-migrated(1).zip`: 2,338 ZIP entries; 2,193 regular files; approximately 26.9 MB uncompressed.
- `Aegisub-master.zip`: same entry/file counts and same SHA-256 for every corresponding regular file. Archive-level SHA-256 differs because ZIP metadata/container bytes differ.
- The first archive is copied into `third_party_aegisub_3_2_2/`; storing the duplicate a second time would add no source content.

## Relevant original components found

- `src/ass_file.cpp`
- `src/ass_karaoke.cpp`
- `src/auto4_lua.cpp`
- `src/subtitles_provider_libass.cpp`
- `src/audio_renderer_waveform.cpp`
- `src/audio_renderer_spectrum.cpp`
- `automation/autoload/*.lua`
- `automation/include/`
- `automation/tests/`
- `vendor/luajit/` source tree

## Submodule state observed

`.gitmodules` declares submodules for FreeType, wxWidgets, GoogleTest, FFmpeg, FFMS2, libass, ICU, Boost, FFTW and uchardet. In the supplied ZIP, the corresponding `vendor/` directories are empty placeholders (directory entries only) for these modules. `vendor/luajit/`, `vendor/luabins/`, `vendor/iconv/`, and `vendor/hunspell/` do contain files.

The original `configure.ac` requires desktop wxWidgets support (including OpenGL and StyledTextCtrl) and probes for FreeType, libass, ICU, LuaJIT and other dependencies. The supplied source README describes an Autotools/desktop build, not an Android NDK build. Therefore the source tree alone cannot satisfy a native Android build of the entire desktop application.

## Android dependencies currently declared

- Android Gradle Plugin 8.11.1; Kotlin Gradle Plugin 2.2.21.
- Android SDK 36; minSdk 26; targetSdk 36.
- AndroidX Media3 ExoPlayer and UI 1.8.0 (aligned with the libass Media3 extension).
- `io.github.peerless2012:ass-media:0.5.1` from Maven Central; the extension adds the libass overlay renderer for Media3 and supports ASS/SSA external subtitle tracks.
- AndroidX AppCompat 1.7.1, Core KTX 1.17.0, RecyclerView 1.4.0, DocumentFile 1.0.1.
- Android NDK 28.2.13676358; CMake 3.31.6; JDK 17; Gradle 8.13 in Actions.

The libass extension is published as an Android AAR and its Maven metadata lists Media3 runtime dependencies at 1.8.0. Dependency versions are pinned in Gradle/workflow files rather than being resolved as `latest`.

## Not yet declared/built for Android

- A separate app-managed font provider for user-installed fonts and per-project font bundles.
- LuaJIT shared library for Android ABIs and the Automation 4 bridge.
- A complete FFmpeg/FFMS2 build (Media3 currently handles supported playback through platform decoders).
- FFTW/audio analysis dependencies for high-quality spectrum processing.

These are implementation blockers, not dependencies silently supplied by the current APK build.
