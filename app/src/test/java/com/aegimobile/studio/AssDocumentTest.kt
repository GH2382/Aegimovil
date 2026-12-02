package com.aegimobile.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AssDocumentTest {
    @Test
    fun untouchedDocumentRoundTripsIncludingUnknownSectionsAndTags() {
        val source = """[Script Info]
Title: preserve me
PlayResX: 1280
PlayResY: 720
X-Unknown-Metadata: keep-this

[Vendor Section]
Arbitrary: value

[V4+ Styles]
Format: Name, Fontname, Fontsize, PrimaryColour
Style: Default,Arial,65,&H00FF0000

[Events]
Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
Dialogue: 0,0:00:01.00,0:00:02.00,Default,,0,0,0,,{\an8\t(0,500,1,\fs70)}Hello, world
Comment: 0,0:00:02.00,0:00:03.00,Default,,0,0,0,,comment line
"""
        val document = AssDocument.parse(source)
        assertEquals(source, document.serialize())
        assertEquals(1, document.dialogueCount)
        assertEquals(1, document.commentCount)
        assertEquals(1280, document.playResX)
        assertEquals(720, document.playResY)
    }

    @Test
    fun editingAnEventKeepsTagsAndUnknownSections() {
        val source = """[Script Info]
PlayResX: 1920
[Vendor Data]
Keep: yes
[Events]
Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
Dialogue: 0,0:00:01.00,0:00:02.00,Default,,0,0,0,,{\blur2\pos(400,300)}Original
"""
        val document = AssDocument.parse(source)
        document.setEvent(0) { it.set("Text", "{\\blur2\\pos(400,300)}Edited") }
        val output = document.serialize()
        assertTrue(output.contains("[Vendor Data]\nKeep: yes"))
        assertTrue(output.contains("{\\blur2\\pos(400,300)}Edited"))
    }

    @Test
    fun doesNotHaveAnArtificialFourHundredEventLimit() {
        val document = AssDocument.blank()
        repeat(650) { index ->
            document.addEvent(index * 1000L, index * 1000L + 900, "Line $index")
        }
        val reparsed = AssDocument.parse(document.serialize())
        assertEquals(650, reparsed.eventCount)
        assertEquals("Line 649", reparsed.eventAt(649)?.text)
    }

    @Test
    fun importsSrtAndParsesMillisecondTimestamps() {
        val source = """1
00:00:01,250 --> 00:00:02,500
First line

2
00:00:03,000 --> 00:00:04,000
Second line
"""
        val document = AssDocument.fromSrt(source)
        assertEquals(2, document.eventCount)
        assertEquals(1250L, document.eventAt(0)?.startMs)
        assertTrue(document.serialize().contains("First line"))
    }

    @Test
    fun assTimeRoundTripsCentiseconds() {
        assertEquals(12340L, AssTime.parseAss("0:00:12.34"))
        assertEquals("0:00:12.34", AssTime.formatAss(12349L))
    }

    @Test
    fun shiftTimerSupportsAllEventsAndSelectedEventsWithSignedOffsets() {
        val source = """[Events]
Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
Dialogue: 0,0:00:01.00,0:00:02.00,Default,,0,0,0,,First
Dialogue: 0,0:00:03.00,0:00:05.00,Default,,0,0,0,,Second
"""
        val document = AssDocument.parse(source)
        document.shiftEvents(setOf(1), 250L)
        assertEquals(1000L, document.eventAt(0)?.startMs)
        assertEquals(3250L, document.eventAt(1)?.startMs)
        assertEquals(5250L, document.eventAt(1)?.endMs)
        document.shiftEvents(emptySet(), -500L)
        assertEquals(500L, document.eventAt(0)?.startMs)
        assertEquals(2750L, document.eventAt(1)?.startMs)
        assertEquals(4750L, document.eventAt(1)?.endMs)
    }

    @Test
    fun shiftTimerClampsNegativeStartsToZeroAndKeepsEndNonNegative() {
        val source = """[Events]
Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
Dialogue: 0,0:00:00.20,0:00:00.80,Default,,0,0,0,,Near zero
"""
        val document = AssDocument.parse(source)
        document.shiftEvents(emptySet(), -500L)
        assertEquals(0L, document.eventAt(0)?.startMs)
        assertEquals(300L, document.eventAt(0)?.endMs)
    }
    @Test
    fun styleCrudPreservesAssStyleFormatAndDefaults() {
        val document = AssDocument.blank()
        assertTrue(document.addStyle("BlueLock"))
        val blueLock = document.styles.first { it.name == "BlueLock" }
        assertEquals("Arial", blueLock.fontName)
        assertEquals(65f, blueLock.fontSize, 0.001f)
        assertEquals("2", blueLock.get("Alignment"))
        assertEquals("3", blueLock.get("Outline"))
        assertEquals("2", blueLock.get("Shadow"))

        val index = document.styles.indexOfFirst { it.name == "BlueLock" }
        assertTrue(document.setStyle(index) { it.set("Fontsize", "72") })
        assertEquals(72f, document.styles.first { it.name == "BlueLock" }.fontSize, 0.001f)
        assertTrue(document.duplicateStyle(index))
        assertTrue(document.styles.any { it.name == "BlueLock Copy" })
        val copyIndex = document.styles.indexOfFirst { it.name == "BlueLock Copy" }
        assertTrue(document.removeStyle(copyIndex))
        assertTrue(document.styles.none { it.name == "BlueLock Copy" })
        assertTrue(document.serialize().contains("Style: BlueLock,Arial,72"))
    }

    @Test
    fun assColorsRoundTripAlphaAndAbgrChannels() {
        val color = AssRgba.parse("&H00602010&")
        assertEquals(AssRgba(0x10, 0x20, 0x60, 255), color)
        assertEquals("&H00602010&", color?.toAss())
        assertEquals(AssRgba(0x10, 0x20, 0x60, 127), AssRgba.parse("&H80602010&"))
    }

    @Test
    fun karaokeAndPositionHelpersGenerateEditableAssTags() {
        val source = "{\\an8\\blur2}Hola mundo"
        val generated = KaraokeTools.createFromPlainText(source, 1200)
        assertTrue(generated.startsWith("{\\an8\\blur2}"))
        val syllables = KaraokeTools.parse(generated)
        assertEquals(2, syllables.size)
        assertEquals(120, syllables.sumOf { it.durationCentiseconds })
        assertEquals("{\\pos(400,900)}Hello", AssPositionTools.setPosition("Hello", 400, 900))
        assertEquals("{\\move(1,2,3,4,0,1000)}Hello", AssPositionTools.setMove("{\\pos(8,8)}Hello", 1, 2, 3, 4, 0, 1000))
    }


    @Test
    fun utf8BomDoesNotHideScriptInfoOrEventsAndIsPreserved() {
        val source = "\uFEFF" + """[Script Info]
Title: BOM test
PlayResX: 1980
PlayResY: 1080

[Events]
Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
Dialogue: 0,0:00:01.00,0:00:02.00,Default,,0,0,0,,{\alpha&H80&\1a&H40&}Opaque tag test
Comment: 0,0:00:02.00,0:00:03.00,Default,,0,0,0,,{\alpha&HFF&}Commented tag test
"""
        val document = AssDocument.parse(source)
        assertEquals(2, document.eventCount)
        assertEquals(1, document.dialogueCount)
        assertEquals(1, document.commentCount)
        assertEquals(1980, document.playResX)
        assertTrue(document.eventAt(0)?.text?.contains("\\alpha&H80&") == true)
        assertTrue(document.eventAt(1)?.isComment == true)
        assertEquals(source, document.serialize())
    }

    @Test
    fun preservesLeadingSpacesInEventTextAndOpaqueAndCommentTags() {
        val source = """[Events]
Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
Dialogue: 0,0:00:01.00,0:00:02.00,Default,,0,0,0,,  {\alpha&H00&\1a&H80&} opaque
Comment: 0,0:00:02.00,0:00:03.00,Default,,0,0,0,,{\alpha&HFF&\2a&H20&} hidden
"""
        val document = AssDocument.parse(source)
        assertEquals("  {\\alpha&H00&\\1a&H80&} opaque", document.eventAt(0)?.text)
        assertTrue(document.eventAt(1)?.isComment == true)
        assertTrue(document.serialize().contains("Comment:"))
        assertTrue(document.serialize().contains("\\2a&H20&"))
    }


    @Test
    fun preservesTheReported406DialogueAndCommentEventsWithOpaqueTags() {
        val source = buildString {
            append("[Script Info]\nPlayResX: 1980\nPlayResY: 1080\n\n")
            append("[Events]\n")
            append("Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\n")
            repeat(371) { index ->
                val alpha = if (index % 2 == 0) "&H00&" else "&H80&"
                append("Dialogue: 0,0:00:01.00,0:00:02.00,Default,,0,0,0,,{\\alpha$alpha\\1a&H40&}Dialogue $index\n")
            }
            repeat(35) { index ->
                append("Comment: 0,0:00:02.00,0:00:03.00,Default,,0,0,0,,{\\alpha&HFF&\\2a&H20&}Comment $index\n")
            }
        }
        val document = AssDocument.parse(source)
        assertEquals(406, document.eventCount)
        assertEquals(371, document.dialogueCount)
        assertEquals(35, document.commentCount)
        assertTrue(document.eventAt(0)?.text?.contains("\\alpha&H00&") == true)
        assertTrue(document.eventAt(405)?.isComment == true)
        assertEquals(source, document.serialize())
    }

}
