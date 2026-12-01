package com.aegimobile.studio

import kotlin.math.floor

data class AssRgba(val red: Int, val green: Int, val blue: Int, val alpha: Int = 255) {
    fun toAndroidColor(): Int = ((alpha and 0xFF) shl 24) or ((red and 0xFF) shl 16) or ((green and 0xFF) shl 8) or (blue and 0xFF)
    fun toAss(): String {
        val transparency = 255 - alpha
        return "&H%02X%02X%02X%02X&".format(transparency, blue, green, red)
    }

    companion object {
        fun parse(value: String): AssRgba? {
            val digits = value.trim().removePrefix("&H").removePrefix("&h").removeSuffix("&")
            if (digits.length != 6 && digits.length != 8) return null
            val number = digits.toLongOrNull(16) ?: return null
            return if (digits.length == 8) {
                val transparency = ((number shr 24) and 0xFF).toInt()
                AssRgba(
                    (number and 0xFF).toInt(),
                    ((number shr 8) and 0xFF).toInt(),
                    ((number shr 16) and 0xFF).toInt(),
                    255 - transparency
                )
            } else {
                AssRgba(
                    (number and 0xFF).toInt(),
                    ((number shr 8) and 0xFF).toInt(),
                    ((number shr 16) and 0xFF).toInt(),
                    255
                )
            }
        }
    }
}

data class KaraokeSyllable(val tag: String, val durationCentiseconds: Int, val text: String)

object KaraokeTools {
    private val karaokeTag = Regex("\\\\(kf|ko|K|k)(\\d+)", RegexOption.IGNORE_CASE)

    fun parse(text: String): List<KaraokeSyllable> {
        val result = ArrayList<KaraokeSyllable>()
        var pendingTag = "k"
        var pendingDuration = 0
        var pendingText = StringBuilder()
        val blocks = Regex("\\{([^}]*)}").findAll(text).toList()
        var cursor = 0
        fun flush() {
            if (pendingText.isNotEmpty() || pendingDuration > 0) {
                result += KaraokeSyllable(pendingTag, pendingDuration, pendingText.toString())
                pendingText = StringBuilder()
            }
        }
        for (block in blocks) {
            val between = text.substring(cursor, block.range.first)
            pendingText.append(between)
            val contents = block.groupValues[1]
            val matches = karaokeTag.findAll(contents).toList()
            matches.forEach { match ->
                flush()
                pendingTag = match.groupValues[1]
                pendingDuration = match.groupValues[2].toIntOrNull() ?: 0
            }
            cursor = block.range.last + 1
        }
        pendingText.append(text.substring(cursor))
        flush()
        return result.filter { it.text.isNotEmpty() || it.durationCentiseconds > 0 }
    }

    fun createFromPlainText(source: String, durationMs: Long, tag: String = "k"): String {
        val safeTag = tag.takeIf { it in setOf("k", "K", "kf", "ko") } ?: "k"
        // Preserve line-wide ASS overrides (alignment, color, blur, etc.) while replacing
        // existing karaoke blocks. Inline overrides after the first text run are deliberately
        // removed by this basic auto-split operation; users can still edit the ASS text manually.
        val leadingOverride = Regex("^\\{([^}]*)}").find(source)
        val preservedTags = leadingOverride?.groupValues?.get(1)
            ?.replace(karaokeTag, "")?.trim().orEmpty()
        val withoutLeading = if (leadingOverride != null) source.removeRange(leadingOverride.range) else source
        val plain = withoutLeading.replace(Regex("\\{[^}]*}"), "")
            .replace("\\N", " ").replace("\\n", " ").trim()
        val words = Regex("\\S+").findAll(plain).toList()
        if (words.isEmpty()) return if (preservedTags.isBlank()) plain else "{$preservedTags}"
        val totalCs = ((durationMs.coerceAtLeast(0) + 5) / 10).toInt()
        val totalWeight = words.sumOf { it.value.length.coerceAtLeast(1) }.coerceAtLeast(1)
        var usedWeight = 0
        var usedCs = 0
        val result = StringBuilder()
        if (preservedTags.isNotBlank()) result.append("{$preservedTags}")
        words.forEachIndexed { index, match ->
            val nextWeight = match.value.length.coerceAtLeast(1)
            usedWeight += nextWeight
            val nextTotal = if (index == words.lastIndex) totalCs else floor(totalCs.toDouble() * usedWeight / totalWeight).toInt()
            val syllableDuration = (nextTotal - usedCs).coerceAtLeast(0)
            usedCs = nextTotal
            result.append("{\\$safeTag$syllableDuration}")
            result.append(match.value)
            if (index != words.lastIndex) result.append(' ')
        }
        return result.toString()
    }
}

object AssPositionTools {
    fun setPosition(text: String, x: Int, y: Int): String = upsert(text, "\\pos($x,$y)")
    fun setMove(text: String, x1: Int, y1: Int, x2: Int, y2: Int, startMs: Long? = null, endMs: Long? = null): String {
        val tag = if (startMs != null && endMs != null) "\\move($x1,$y1,$x2,$y2,$startMs,$endMs)" else "\\move($x1,$y1,$x2,$y2)"
        return upsert(text, tag)
    }
    private fun upsert(text: String, newTag: String): String {
        val first = Regex("^\\{([^}]*)}").find(text)
        val tagPattern = Regex("\\\\(pos|move)\\([^)]*\\)", RegexOption.IGNORE_CASE)
        return if (first != null) {
            val body = tagPattern.replace(first.groupValues[1], "")
            val updated = "{$body$newTag}"
            updated + text.substring(first.range.last + 1)
        } else "{$newTag}$text"
    }
}
