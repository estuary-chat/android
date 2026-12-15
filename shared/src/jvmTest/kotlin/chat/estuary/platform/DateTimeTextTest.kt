package chat.estuary.platform

import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/**
 * Every desktop date and time text formats, in a few locales: the JDK throws on a localized
 * pattern whose letters are out of its order, and in the app that ended it (the "Seen by" list).
 */
class DateTimeTextTest {
    private val now = System.currentTimeMillis()
    private val lastYear = now - 400L * 24 * 60 * 60 * 1000

    @Test
    fun everyTextFormats() {
        val default = Locale.getDefault()
        try {
            for (locale in listOf(Locale.UK, Locale.US, Locale.GERMANY, Locale.forLanguageTag("hi-IN"), Locale.JAPAN)) {
                Locale.setDefault(locale)
                for (ms in listOf(now, lastYear)) {
                    val texts = mapOf(
                        "time" to localTimeText(ms),
                        "short date" to localShortDateText(ms),
                        "long date" to localLongDateText(ms),
                        "date and time" to localDateTimeText(ms),
                        "weekday" to localWeekdayText(ms),
                        "day and time" to localDayTimeText(ms),
                        "weekday, date and time" to localWeekdayDateTimeText(ms),
                        "weekday and date" to localWeekdayDateText(ms),
                        "range" to localDateTimeRangeText(ms, ms + 90 * 60 * 1000),
                        "range over days" to localDateTimeRangeText(ms, ms + 3L * 24 * 60 * 60 * 1000),
                        "relative" to localRelativeTimeText(ms),
                    )
                    texts.forEach { (name, text) -> assertTrue("$name in $locale is empty", text.isNotBlank()) }
                }
            }
        } finally {
            Locale.setDefault(default)
        }
    }
}
