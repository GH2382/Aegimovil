# Test plan and evidence

## Automated tests included

- `AssDocumentTest.untouchedDocumentRoundTripsIncludingUnknownSectionsAndTags`: verifies exact text round-trip for unedited CRLF/LF records, unknown section/metadata, style rows, event comments and a nested transform tag.
- `AssDocumentTest.editingAnEventKeepsTagsAndUnknownSections`: verifies that editing text leaves an unknown section and existing ASS tags in the edited event.
- `AssDocumentTest.doesNotHaveAnArtificialFourHundredEventLimit`: creates and reparses 650 events.
- `AssDocumentTest.importsSrtAndParsesMillisecondTimestamps`: tests SRT conversion and timestamp conversion.
- `AssDocumentTest.assTimeRoundTripsCentiseconds`: tests ASS centisecond conversion.
- `AssDocumentTest.styleCrudPreservesAssStyleFormatAndDefaults`: tests ASS style creation, update, duplicate/delete and style defaults.
- `AssDocumentTest.assColorsRoundTripAlphaAndAbgrChannels`: tests ASS ABGR channel ordering and alpha.
- `AssDocumentTest.karaokeAndPositionHelpersGenerateEditableAssTags`: tests leading ASS-tag preservation, weighted karaoke timing, `\\pos` and `\\move` generation.
- `aegi_core_tests`: native C++ test for the JNI diagnostic summary's event/comment counts and PlayRes extraction.

## Execution status in the authoring environment

The environment has Java 21 and CMake 3.31.6, but does not have Gradle, Android SDK, or Android NDK installed. Therefore Android Gradle unit tests and APK assembly have **not** been executed here. The native host CMake test is run separately before packaging; see `BUILD_STATUS.md` for the recorded result.

## Required device tests still outstanding

- Install the Actions-built APK on at least one ARM64 Android phone.
- Import ASS/SSA/SRT through SAF; close/reopen; compare saved bytes and check non-UTF encodings.
- Run 1k/10k event responsiveness and memory measurements.
- Verify media playback support for representative MP4/MKV/MOV/MP3/WAV sources on actual device codecs.
- Test media permission persistence after process death and app restart.
- Verify the libass Media3 overlay after the dependency has resolved and the APK is installed.
- Test LuaJIT/Automation 4 macro/filter/dialog/progress/cancel semantics after that host is integrated.

## Local checks executed for this source package

- **Kotlin ASS core:** `AssDocument.kt` and `AssEditingTools.kt` compiled with the installed Kotlin compiler. A standalone smoke run passed: style create/edit/duplicate/delete, ABGR/alpha color round trip, tag-preserving karaoke generation, karaoke duration totals, `\\pos`/`\\move` generation, and 650-event import/reparse.
- **C++ JNI core:** CMake configured and built the host JNI shared library plus the test executable. `ctest` passed `aegi_core_tests` (1/1).
- **Android app:** not compiled. The Kotlin Android UI and Gradle plugin/dependency resolution still require the GitHub Actions run.
