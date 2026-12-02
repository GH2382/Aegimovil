package com.aegimobile.studio

import java.util.Locale

private val DEFAULT_STYLE_FORMAT = listOf(
    "Name", "Fontname", "Fontsize", "PrimaryColour", "SecondaryColour", "OutlineColour", "BackColour",
    "Bold", "Italic", "Underline", "StrikeOut", "ScaleX", "ScaleY", "Spacing", "Angle",
    "BorderStyle", "Outline", "Shadow", "Alignment", "MarginL", "MarginR", "MarginV", "Encoding"
)

private val DEFAULT_EVENT_FORMAT = listOf(
    "Layer", "Start", "End", "Style", "Name", "MarginL", "MarginR", "MarginV", "Effect", "Text"
)

class AssStyle internal constructor(
    val fields: LinkedHashMap<String, String>,
    val format: List<String>,
    private val originalLine: String
) {
    private var dirty = false
    fun get(name: String, fallback: String = ""): String =
        fields.entries.firstOrNull { it.key.equals(name, true) }?.value ?: fallback
    fun set(name: String, value: String) {
        val key = fields.keys.firstOrNull { it.equals(name, true) } ?: return
        if (fields[key] != value) { fields[key] = value; dirty = true }
    }
    val name: String get() = get("Name", "Default")
    val fontName: String get() = get("Fontname", "Arial")
    val fontSize: Float get() = get("Fontsize", "65").toFloatOrNull() ?: 65f
    internal fun serialize(): String {
        if (!dirty) return originalLine
        return "Style: " + format.joinToString(",") { key ->
            fields.entries.firstOrNull { it.key.equals(key, true) }?.value.orEmpty()
        }
    }
    internal fun duplicate(): AssStyle = AssStyle(LinkedHashMap(fields), format, serialize())
}

class AssEvent internal constructor(
    val prefix: String,
    val fields: LinkedHashMap<String, String>,
    val format: List<String>,
    private val originalLine: String
) {
    internal var dirty: Boolean = false
        private set

    fun get(name: String, fallback: String = ""): String =
        fields.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value ?: fallback

    fun set(name: String, value: String) {
        val key = fields.keys.firstOrNull { it.equals(name, ignoreCase = true) } ?: return
        if (fields[key] != value) {
            fields[key] = value
            dirty = true
        }
    }

    fun setComment(comment: Boolean) {
        val next = if (comment) "Comment" else "Dialogue"
        if (prefix != next) {
            mutablePrefix = next
            dirty = true
        }
    }

    private var mutablePrefix: String = prefix
    val isComment: Boolean get() = mutablePrefix.equals("Comment", true)
    val startMs: Long get() = AssTime.parseAss(get("Start"))
    val endMs: Long get() = AssTime.parseAss(get("End"))
    val text: String get() = get("Text")
    val style: String get() = get("Style", "Default")

    internal fun serialize(): String {
        if (!dirty) return originalLine
        val payload = format.joinToString(",") { key -> fields.entries.firstOrNull { it.key.equals(key, true) }?.value.orEmpty() }
        return "$mutablePrefix: $payload"
    }

    internal fun forceDirty() { dirty = true }

    internal fun duplicate(): AssEvent = AssEvent(mutablePrefix, LinkedHashMap(fields), format, serialize()).also { it.forceDirty() }
}

private sealed class AssRecord(var eol: String) {
    class Raw(var line: String, eol: String) : AssRecord(eol)
    class Event(val event: AssEvent, eol: String) : AssRecord(eol)
}

class AssDocument private constructor(
    private val records: MutableList<AssRecord>,
    private val preferredEol: String
) {
    val events: List<AssEvent>
        get() = records.mapNotNull { (it as? AssRecord.Event)?.event }

    val dialogueCount: Int get() = events.count { !it.isComment }
    val commentCount: Int get() = events.count { it.isComment }
    val eventCount: Int get() = events.size
    val playResX: Int get() = infoValue("PlayResX")?.toIntOrNull() ?: 0
    val playResY: Int get() = infoValue("PlayResY")?.toIntOrNull() ?: 0

    val styles: List<AssStyle> get() = styleRecordIndices().mapNotNull { index ->
        val raw = records[index] as? AssRecord.Raw ?: return@mapNotNull null
        val format = styleFormatForRecord(index)
        val payload = raw.line.substringAfter(':', "").trimStart()
        val values = splitFields(payload, format.size)
        val mapped = linkedMapOf<String, String>()
        format.forEachIndexed { i, key -> mapped[key] = values.getOrElse(i) { "" } }
        AssStyle(mapped, format, raw.line)
    }

    fun styleAt(index: Int): AssStyle? = styles.getOrNull(index)

    fun setStyle(index: Int, update: (AssStyle) -> Unit): Boolean {
        val recordIndex = styleRecordIndices().getOrNull(index) ?: return false
        val raw = records[recordIndex] as? AssRecord.Raw ?: return false
        val format = styleFormatForRecord(recordIndex)
        val payload = raw.line.substringAfter(':', "").trimStart()
        val values = splitFields(payload, format.size)
        val mapped = linkedMapOf<String, String>()
        format.forEachIndexed { i, key -> mapped[key] = values.getOrElse(i) { "" } }
        val style = AssStyle(mapped, format, raw.line)
        update(style)
        raw.line = style.serialize()
        return true
    }

    fun addStyle(name: String = "Style ${styles.size + 1}"): Boolean {
        if (styles.any { it.name.equals(name, true) }) return false
        val format = findStyleFormat()
        val values = linkedMapOf<String, String>()
        format.forEach { key -> values[key] = defaultStyleValue(key, name) }
        val line = "Style: " + format.joinToString(",") { key -> values.entries.firstOrNull { it.key.equals(key, true) }?.value.orEmpty() }
        val sectionIndex = records.indexOfLast { record ->
            record is AssRecord.Raw && record.line.trim().equals("[V4+ Styles]", true)
        }.takeIf { it >= 0 } ?: records.indexOfLast { record ->
            record is AssRecord.Raw && record.line.trim().equals("[V4 Styles]", true)
        }
        if (sectionIndex < 0) {
            val eventsIndex = records.indexOfFirst { it is AssRecord.Raw && it.line.trim().equals("[Events]", true) }
            val at = if (eventsIndex >= 0) eventsIndex else records.size
            records.add(at, AssRecord.Raw("[V4+ Styles]", preferredEol))
            records.add(at + 1, AssRecord.Raw("Format: ${format.joinToString(", ")}", preferredEol))
            records.add(at + 2, AssRecord.Raw(line, preferredEol))
        } else {
            var at = sectionIndex + 1
            while (at < records.size) {
                val raw = (records[at] as? AssRecord.Raw)?.line?.trim().orEmpty()
                if (raw.startsWith("[") && raw.endsWith("]")) break
                at++
            }
            records.add(at, AssRecord.Raw(line, preferredEol))
        }
        return true
    }

    fun duplicateStyle(index: Int): Boolean {
        val source = styles.getOrNull(index) ?: return false
        var candidate = "${source.name} Copy"
        var suffix = 2
        while (styles.any { it.name.equals(candidate, true) }) candidate = "${source.name} Copy $suffix".also { suffix++ }
        val sourceFormat = source.format
        val values = LinkedHashMap(source.fields)
        values.entries.firstOrNull { it.key.equals("Name", true) }?.setValue(candidate)
        val line = "Style: " + sourceFormat.joinToString(",") { key -> values.entries.firstOrNull { it.key.equals(key, true) }?.value.orEmpty() }
        val recordIndex = styleRecordIndices().getOrNull(index) ?: return false
        val after = recordIndex + 1
        records.add(after, AssRecord.Raw(line, records[recordIndex].eol.ifEmpty { preferredEol }))
        return true
    }

    fun removeStyle(index: Int): Boolean {
        val recordIndex = styleRecordIndices().getOrNull(index) ?: return false
        val targetName = styles.getOrNull(index)?.name ?: return false
        if (targetName.equals("Default", true) || events.any { it.style.equals(targetName, true) }) return false
        records.removeAt(recordIndex)
        return true
    }

    private fun styleRecordIndices(): List<Int> {
        val result = ArrayList<Int>()
        var inStyles = false
        records.forEachIndexed { index, record ->
            val line = (record as? AssRecord.Raw)?.line ?: return@forEachIndexed
            val clean = line.trim()
            if (clean.startsWith("[") && clean.endsWith("]")) {
                inStyles = clean.equals("[V4+ Styles]", true) || clean.equals("[V4 Styles]", true)
            } else if (inStyles && clean.startsWith("Style:", true)) result += index
        }
        return result
    }

    private fun styleFormatForRecord(recordIndex: Int): List<String> {
        var inStyles = false
        for (i in 0..recordIndex) {
            val line = (records[i] as? AssRecord.Raw)?.line ?: continue
            val clean = line.trim()
            if (clean.startsWith("[") && clean.endsWith("]"))
                inStyles = clean.equals("[V4+ Styles]", true) || clean.equals("[V4 Styles]", true)
            else if (inStyles && clean.startsWith("Format:", true))
                return clean.substringAfter(':').split(',').map { it.trim() }.filter { it.isNotEmpty() }
        }
        return DEFAULT_STYLE_FORMAT
    }

    private fun findStyleFormat(): List<String> {
        val indices = styleRecordIndices()
        if (indices.isNotEmpty()) return styleFormatForRecord(indices.first())
        var inStyles = false
        records.forEach { record ->
            val clean = (record as? AssRecord.Raw)?.line?.trim().orEmpty()
            if (clean.startsWith("[") && clean.endsWith("]")) inStyles = clean.equals("[V4+ Styles]", true) || clean.equals("[V4 Styles]", true)
            if (inStyles && clean.startsWith("Format:", true)) return clean.substringAfter(':').split(',').map { it.trim() }
        }
        return DEFAULT_STYLE_FORMAT
    }

    private fun defaultStyleValue(key: String, name: String): String = when (key.lowercase(Locale.ROOT)) {
        "name" -> name
        "fontname" -> "Arial"
        "fontsize" -> "65"
        "primarycolour" -> "&H00FF0000"
        "secondarycolour" -> "&H00FFFFFF"
        "outlinecolour", "backcolour" -> "&H00602010"
        "bold", "italic", "underline", "strikeout" -> "0"
        "scalex", "scaley" -> "100"
        "spacing", "angle" -> "0"
        "shadow" -> "2"
        "borderstyle" -> "1"
        "outline" -> "3"
        "alignment" -> "2"
        "marginl", "marginr", "marginv" -> "10"
        "encoding" -> "1"
        else -> "0"
    }

    private fun infoValue(key: String): String? {
        var inInfo = false
        for (record in records) {
            val line = (record as? AssRecord.Raw)?.line ?: continue
            val clean = line.removePrefix("\uFEFF").trim()
            if (clean.startsWith("[") && clean.endsWith("]")) inInfo = clean.equals("[Script Info]", true)
            if (inInfo && clean.startsWith("$key:", true)) return clean.substringAfter(':').trim()
        }
        return null
    }

    fun eventAt(index: Int): AssEvent? = records.asSequence()
        .filterIsInstance<AssRecord.Event>().map { it.event }.toList().getOrNull(index)

    fun setEvent(index: Int, update: (AssEvent) -> Unit): Boolean {
        val event = eventAt(index) ?: return false
        update(event)
        return true
    }

    fun duplicateEvent(index: Int): Boolean {
        val target = records.filterIsInstance<AssRecord.Event>().getOrNull(index) ?: return false
        val recordIndex = records.indexOf(target)
        if (target.eol.isEmpty()) target.eol = preferredEol
        val copy = target.event.duplicate()
        copy.set("Start", AssTime.formatAss(copy.startMs + 1000))
        copy.set("End", AssTime.formatAss(copy.endMs + 1000))
        records.add(recordIndex + 1, AssRecord.Event(copy, target.eol))
        return true
    }

    fun removeEvent(index: Int): Boolean {
        val target = records.filterIsInstance<AssRecord.Event>().getOrNull(index) ?: return false
        return records.remove(target)
    }

    fun addEvent(startMs: Long = 0, endMs: Long = 2000, text: String = "") {
        val names = currentEventFormat()
        val values = linkedMapOf<String, String>()
        names.forEach { name ->
            values[name] = when (name.lowercase(Locale.ROOT)) {
                "layer", "marked" -> "0"
                "start" -> AssTime.formatAss(startMs)
                "end" -> AssTime.formatAss(endMs)
                "style" -> "Default"
                "name", "actor", "effect", "text" -> if (name.equals("Text", true)) text else ""
                else -> "0"
            }
        }
        val event = AssEvent("Dialogue", values, names, "").also { it.forceDirty() }
        val header = records.indexOfLast { record ->
            record is AssRecord.Raw && record.line.trim().equals("[Events]", true)
        }
        var insertAt = if (header >= 0) header + 1 else records.size
        while (insertAt < records.size) {
            val raw = (records[insertAt] as? AssRecord.Raw)?.line?.trim().orEmpty()
            if (raw.startsWith("[") && raw.endsWith("]")) break
            insertAt++
        }
        if (insertAt > 0 && records[insertAt - 1].eol.isEmpty()) {
            val previous = records.removeAt(insertAt - 1)
            records.add(insertAt - 1, when (previous) {
                is AssRecord.Raw -> AssRecord.Raw(previous.line, preferredEol)
                is AssRecord.Event -> AssRecord.Event(previous.event, preferredEol)
            })
        }
        records.add(insertAt, AssRecord.Event(event, preferredEol))
    }

    fun shiftEvents(indices: Set<Int>, deltaMs: Long) {
        if (deltaMs == 0L) return
        events.forEachIndexed { index, event ->
            if (indices.isEmpty() || index in indices) {
                val start = (event.startMs + deltaMs).coerceAtLeast(0)
                val end = (event.endMs + deltaMs).coerceAtLeast(start)
                event.set("Start", AssTime.formatAss(start))
                event.set("End", AssTime.formatAss(end))
            }
        }
    }

    fun serialize(): String = buildString {
        records.forEach { record ->
            when (record) {
                is AssRecord.Raw -> append(record.line)
                is AssRecord.Event -> append(record.event.serialize())
            }
            append(record.eol)
        }
    }

    fun toSrt(): String = events.filterNot { it.isComment }
        .sortedBy { it.startMs }
        .mapIndexed { index, event ->
            val body = event.text
                .replace(Regex("\\{[^}]*}"), "")
                .replace("\\N", "\n")
                .replace("\\n", "\n")
                .replace("\\h", " ")
            "${index + 1}\n${AssTime.formatSrt(event.startMs)} --> ${AssTime.formatSrt(event.endMs)}\n$body"
        }.joinToString("\n\n", postfix = if (eventCount > 0) "\n" else "")

    private fun currentEventFormat(): List<String> {
        var inEvents = false
        records.forEach { record ->
            val line = (record as? AssRecord.Raw)?.line ?: return@forEach
            val clean = line.trim()
            if (clean.startsWith("[") && clean.endsWith("]")) inEvents = clean.equals("[Events]", true)
            if (inEvents && clean.startsWith("Format:", true)) return clean.substringAfter(':').split(',').map { it.trim() }
        }
        return DEFAULT_EVENT_FORMAT
    }

    companion object {
        fun parse(source: String): AssDocument {
            val records = mutableListOf<AssRecord>()
            var currentSection = ""
            var eventFormat = DEFAULT_EVENT_FORMAT
            var preferredEol = if (source.contains("\r\n")) "\r\n" else "\n"
            var offset = 0

            while (offset < source.length) {
                val newline = source.indexOf('\n', offset)
                val hasNewline = newline >= 0
                val end = if (hasNewline) newline else source.length
                var raw = source.substring(offset, end)
                val eol = if (hasNewline) {
                    if (raw.endsWith('\r')) {
                        raw = raw.dropLast(1)
                        "\r\n"
                    } else "\n"
                } else ""
                // A UTF-8 BOM belongs to the file header, not to the section name.
                // Keep the original raw line for byte/text round-trip, but ignore the BOM
                // while recognizing the first section and its records.
                val classificationLine = if (offset == 0) raw.removePrefix("\uFEFF") else raw
                val trimmed = classificationLine.trim()
                if (trimmed.startsWith("[") && trimmed.endsWith("]")) currentSection = trimmed
                if (currentSection.equals("[Events]", true) && trimmed.startsWith("Format:", true)) {
                    val parsed = trimmed.substringAfter(':').split(',').map { it.trim() }.filter { it.isNotEmpty() }
                    if (parsed.isNotEmpty()) eventFormat = parsed
                    records += AssRecord.Raw(raw, eol)
                } else {
                    val eventPrefix = when {
                        currentSection.equals("[Events]", true) && trimmed.startsWith("Dialogue:", true) -> "Dialogue"
                        currentSection.equals("[Events]", true) && trimmed.startsWith("Comment:", true) -> "Comment"
                        else -> null
                    }
                    if (eventPrefix != null) {
                        // Remove only the conventional separator space after "Dialogue:" /
                        // "Comment:". Further spaces may be the actual beginning of Text.
                        val payload = raw.substringAfter(':').removePrefix(" ")
                        val values = splitFields(payload, eventFormat.size)
                        val mapped = linkedMapOf<String, String>()
                        eventFormat.forEachIndexed { index, key -> mapped[key] = values.getOrElse(index) { "" } }
                        val event = AssEvent(eventPrefix, mapped, eventFormat, raw)
                        records += AssRecord.Event(event, eol)
                    } else records += AssRecord.Raw(raw, eol)
                }
                offset = if (hasNewline) newline + 1 else source.length
            }
            if (source.isEmpty()) records += AssRecord.Raw("", "")
            return AssDocument(records, preferredEol)
        }

        fun fromSrt(source: String): AssDocument {
            val blocks = source.replace("\r\n", "\n").replace('\r', '\n').split(Regex("\\n\\s*\\n"))
            val eventLines = blocks.mapNotNull { block ->
                val lines = block.lines().filter { it.isNotBlank() }
                val timingIndex = lines.indexOfFirst { it.contains("-->") }
                if (timingIndex < 0) return@mapNotNull null
                val timing = lines[timingIndex].split("-->", limit = 2)
                if (timing.size != 2) return@mapNotNull null
                val start = AssTime.parseSrt(timing[0].trim())
                val end = AssTime.parseSrt(timing[1].trim().split(' ')[0])
                val text = lines.drop(timingIndex + 1).joinToString("\\N")
                "Dialogue: 0,${AssTime.formatAss(start)},${AssTime.formatAss(end)},Default,,0,0,0,,$text"
            }
            val head = defaultHeader()
            val content = buildString {
                append(head)
                if (eventLines.isNotEmpty()) append(eventLines.joinToString("\n", postfix = "\n"))
            }
            return parse(content)
        }

        fun blank(): AssDocument = parse(defaultHeader())

        private fun defaultHeader(): String = """[Script Info]
; AegiMobile Studio project
Title: untitled
ScriptType: v4.00+
WrapStyle: 0
ScaledBorderAndShadow: yes
PlayResX: 1920
PlayResY: 1080
YCbCr Matrix: None

[V4+ Styles]
Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding
Style: Default,Arial,65,&H00FF0000,&H00FFFFFF,&H00602010,&H00602010,0,0,0,0,100,100,0,0,1,3,2,2,10,10,10,1

[Events]
Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
"""

        private fun splitFields(payload: String, count: Int): List<String> {
            if (count <= 1) return listOf(payload)
            val result = ArrayList<String>(count)
            var start = 0
            repeat(count - 1) {
                val comma = payload.indexOf(',', start)
                if (comma < 0) {
                    result += payload.substring(start)
                    while (result.size < count) result += ""
                    return result
                }
                result += payload.substring(start, comma)
                start = comma + 1
            }
            result += payload.substring(start)
            return result
        }
    }
}

object AssTime {
    fun isValidAss(value: String): Boolean {
        val match = Regex("^(\\d+):(\\d{2}):(\\d{2})[.](\\d{1,2})$").matchEntire(value.trim()) ?: return false
        val minutes = match.groupValues[2].toIntOrNull() ?: return false
        val seconds = match.groupValues[3].toIntOrNull() ?: return false
        return minutes in 0..59 && seconds in 0..59
    }

    fun parseAss(value: String): Long {
        val match = Regex("^(\\d+):(\\d{2}):(\\d{2})[.](\\d{1,3})$").matchEntire(value.trim()) ?: return 0
        val h = match.groupValues[1].toLongOrNull() ?: return 0
        val m = match.groupValues[2].toLongOrNull() ?: return 0
        val s = match.groupValues[3].toLongOrNull() ?: return 0
        val fraction = match.groupValues[4].padEnd(2, '0').take(2).toLongOrNull() ?: 0
        return ((h * 3600 + m * 60 + s) * 1000 + fraction * 10).coerceAtLeast(0)
    }

    fun parseSrt(value: String): Long {
        val normalized = value.trim().replace(',', '.')
        val match = Regex("^(\\d+):(\\d{2}):(\\d{2})[.](\\d{1,3})$").matchEntire(normalized) ?: return 0
        val h = match.groupValues[1].toLongOrNull() ?: return 0
        val m = match.groupValues[2].toLongOrNull() ?: return 0
        val s = match.groupValues[3].toLongOrNull() ?: return 0
        val ms = match.groupValues[4].padEnd(3, '0').take(3).toLongOrNull() ?: 0
        return ((h * 3600 + m * 60 + s) * 1000 + ms).coerceAtLeast(0)
    }

    fun formatAss(ms: Long): String {
        val safe = ms.coerceAtLeast(0)
        val centiseconds = safe / 10
        val hours = centiseconds / 360000
        val minutes = centiseconds / 6000 % 60
        val seconds = centiseconds / 100 % 60
        val cs = centiseconds % 100
        return "%d:%02d:%02d.%02d".format(Locale.ROOT, hours, minutes, seconds, cs)
    }

    fun formatSrt(ms: Long): String {
        val safe = ms.coerceAtLeast(0)
        val hours = safe / 3600000
        val minutes = safe / 60000 % 60
        val seconds = safe / 1000 % 60
        val millis = safe % 1000
        return "%02d:%02d:%02d,%03d".format(Locale.ROOT, hours, minutes, seconds, millis)
    }
}
