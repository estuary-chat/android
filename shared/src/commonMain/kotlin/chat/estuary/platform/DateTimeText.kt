package chat.estuary.platform

import androidx.compose.runtime.Composable
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

// Dates and times as the user's locale writes them, in their time zone. Calendar arithmetic is
// common code (kotlinx-datetime); the wording is java.time's, or the platform's where it has its
// own (Android's DateUtils and settings).

private val timeFormatter = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
private val shortDateFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT)
private val longDateFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG)
private val dateTimeFormatter = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)

private fun local(epochMs: Long): ZonedDateTime = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault())

/** Time of day: "14:05", "2:05 PM". */
fun localTimeText(epochMs: Long): String = local(epochMs).format(timeFormatter)

/** Short date: "28/11/2026". */
fun localShortDateText(epochMs: Long): String = local(epochMs).format(shortDateFormatter)

/** Long date: "28 November 2026". */
fun localLongDateText(epochMs: Long): String = local(epochMs).format(longDateFormatter)

/** Short date and time: "28/11/2026, 14:05". */
fun localDateTimeText(epochMs: Long): String = local(epochMs).format(dateTimeFormatter)

/** Short weekday: "Mon". */
fun localWeekdayText(epochMs: Long): String =
    local(epochMs).dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())

/** Whether times are picked on a 24-hour clock (the system's setting where it has one). */
@Composable
expect fun is24HourClock(): Boolean

/**
 * A day and time, the month abbreviated and the year only when it isn't this year: "Dec 13,
 * 2:05 PM", "13 Dec 2025, 14:05" (a poll's closing time).
 */
expect fun localDayTimeText(epochMs: Long): String

/** Weekday, day, month and time, abbreviated: "Fri, 12 Dec, 09:00" (a scheduled message's time). */
expect fun localWeekdayDateTimeText(epochMs: Long): String

/** Weekday, day and month, abbreviated: "Fri, 20 Nov" (live location's end, far off). */
expect fun localWeekdayDateText(epochMs: Long): String

/** A span of time, abbreviated: "Fri, 12 Dec, 18:30 – 20:30" (an event's). */
expect fun localDateTimeRangeText(startMs: Long, endMs: Long): String

/** How long ago [epochMs] was, to the minute: "5 minutes ago" (the date and time where the platform has no such text). */
expect fun localRelativeTimeText(epochMs: Long): String
