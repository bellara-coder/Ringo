package com.example.ringo.ai

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

sealed class TimeParseResult {
    data class Resolved(val epochMs: Long, val repeatDaily: Boolean, val summary: String) : TimeParseResult()
    data class NeedsClarification(val question: String) : TimeParseResult()
}

object NaturalTimeParser {

    fun parse(input: String, nowMs: Long = System.currentTimeMillis()): TimeParseResult {
        val text = input.lowercase(Locale.ROOT).trim()
        val zone = ZoneId.systemDefault()
        val nowZdt = java.time.Instant.ofEpochMilli(nowMs).atZone(zone)
        val repeatDaily = text.contains("every day") || text.contains("everyday") ||
            text.contains("daily") || text.contains("എല്ലാ ദിവസവും") || text.contains("ദിവസവും")

        // Relative minutes / hours: "after half an hour", "in 30 minutes", "അര മണിക്കൂർ കഴിഞ്ഞ്"
        if (text.contains("half an hour") || text.contains("അര മണിക്കൂർ")) {
            val target = nowMs + 30 * 60_000L
            return TimeParseResult.Resolved(target, false, "In 30 minutes")
        }
        Regex("(?:in|after)\\s+(\\d+)\\s*(?:min|minute|minutes|m)\\b").find(text)?.let { m ->
            val mins = m.groupValues[1].toLongOrNull()?.coerceIn(1, 1440) ?: 10L
            return TimeParseResult.Resolved(nowMs + mins * 60_000L, false, "In $mins minutes")
        }
        Regex("(\\d+)\\s*(?:മിനിറ്റ്|മിനിട്ട്)\\s*(?:കഴിഞ്ഞ്|ശേഷം)").find(text)?.let { m ->
            val mins = m.groupValues[1].toLongOrNull()?.coerceIn(1, 1440) ?: 10L
            return TimeParseResult.Resolved(nowMs + mins * 60_000L, false, "In $mins minutes")
        }
        Regex("(?:in|after)\\s+(\\d+)\\s*(?:hour|hours|hr|hrs)\\b").find(text)?.let { m ->
            val hrs = m.groupValues[1].toLongOrNull()?.coerceIn(1, 72) ?: 1L
            return TimeParseResult.Resolved(nowMs + hrs * 3_600_000L, false, "In $hrs hour(s)")
        }

        // Extract explicit time like "2 pm", "14:30", "8:15 am", "2 മണിക്ക്"
        var parsedTime: LocalTime? = null
        Regex("\\b(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)\\b").find(text)?.let { m ->
            var h = m.groupValues[1].toIntOrNull() ?: 9
            val min = m.groupValues[2].toIntOrNull() ?: 0
            val ampm = m.groupValues[3]
            if (ampm == "pm" && h < 12) h += 12
            if (ampm == "am" && h == 12) h = 0
            parsedTime = LocalTime.of(h.coerceIn(0, 23), min.coerceIn(0, 59))
        }
        if (parsedTime == null) {
            Regex("\\b(\\d{1,2}):(\\d{2})\\b").find(text)?.let { m ->
                val h = m.groupValues[1].toIntOrNull()?.coerceIn(0, 23) ?: 9
                val min = m.groupValues[2].toIntOrNull()?.coerceIn(0, 59) ?: 0
                parsedTime = LocalTime.of(h, min)
            }
        }
        if (parsedTime == null) {
            Regex("(?:at|@)\\s*(\\d{1,2})\\b").find(text)?.let { m ->
                val rawH = m.groupValues[1].toIntOrNull()?.coerceIn(0, 23) ?: 9
                val adjusted = if (rawH in 1..6 && (text.contains("evening") || text.contains("afternoon"))) rawH + 12 else rawH
                parsedTime = LocalTime.of(adjusted, 0)
            }
        }
        if (parsedTime == null) {
            Regex("(\\d{1,2})\\s*മണി").find(text)?.let { m ->
                var h = m.groupValues[1].toIntOrNull()?.coerceIn(0, 23) ?: 9
                if ((text.contains("വൈകീട്ട്") || text.contains("രാത്രി") || text.contains("ഉച്ചയ്ക്ക്")) && h in 1..11) {
                    h += 12
                }
                parsedTime = LocalTime.of(h, 0)
            }
        }

        // Day words
        var date: LocalDate = nowZdt.toLocalDate()
        var hasDateHint = false
        when {
            text.contains("tomorrow") || text.contains("നാളെ") -> {
                date = date.plusDays(1)
                hasDateHint = true
            }
            text.contains("tonight") || text.contains("ഇന്ന് രാത്രി") -> {
                hasDateHint = true
                if (parsedTime == null) parsedTime = LocalTime.of(20, 0)
            }
            text.contains("this evening") || text.contains("ഇന്ന് വൈകീട്ട്") -> {
                hasDateHint = true
                if (parsedTime == null) parsedTime = LocalTime.of(18, 30)
            }
            text.contains("this morning") || text.contains("ഇന്ന് രാവിലെ") -> {
                hasDateHint = true
                if (parsedTime == null) parsedTime = LocalTime.of(9, 0)
            }
            text.contains("today") || text.contains("ഇന്ന്") -> {
                hasDateHint = true
            }
            else -> {
                Regex("\\bon\\s+the\\s+(\\d{1,2})(?:st|nd|rd|th)?\\b").find(text)?.let { m ->
                    val dom = m.groupValues[1].toIntOrNull()?.coerceIn(1, 28) ?: 15
                    date = if (dom >= date.dayOfMonth) date.withDayOfMonth(dom) else date.plusMonths(1).withDayOfMonth(dom)
                    hasDateHint = true
                }
            }
        }

        if (parsedTime == null && !hasDateHint && !repeatDaily) {
            return TimeParseResult.NeedsClarification("What time should Ringo call you? (e.g. tomorrow 2 pm, in 30 minutes, tonight)")
        }

        val finalTime = parsedTime ?: LocalTime.of(9, 0)
        var target = LocalDateTime.of(date, finalTime).atZone(zone)
        if (!hasDateHint && target.toInstant().toEpochMilli() <= nowMs) {
            target = target.plusDays(1)
        }
        return TimeParseResult.Resolved(
            epochMs = target.toInstant().toEpochMilli(),
            repeatDaily = repeatDaily,
            summary = "${target.toLocalDate()} ${target.toLocalTime()}"
        )
    }
}
