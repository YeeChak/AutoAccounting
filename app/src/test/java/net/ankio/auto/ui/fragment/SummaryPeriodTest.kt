package net.ankio.auto.ui.fragment

import org.ezbook.server.db.model.TrendRowModel
import org.ezbook.server.tools.SummaryPeriod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.util.TimeZone

class SummaryPeriodTest {
    private val local = TimeZone.getTimeZone("Asia/Shanghai")

    private fun at(date: String, time: String = "00:00:00", zone: TimeZone = local): Long =
        LocalDateTime.parse(date + "T" + time).atZone(zone.toZoneId()).toInstant().toEpochMilli()

    @Test
    fun sevenDatesIncludeTodayAndEveryMissingDay() {
        val start = at("2026-12-14")
        val end = at("2026-12-20", "17:21:45")
        val period = SummaryPeriod(start, end, local)
        assertEquals(7L, period.days)
        assertEquals(end + 1, period.endExclusive)
        assertEquals(at("2026-12-07"), period.previousStart)
        assertEquals(at("2026-12-13", "17:21:45") + 1, period.previousEndExclusive)
        val trend = period.trend(listOf(
            TrendRowModel("2026-12-14", 100.0, 10.0),
            TrendRowModel("2026-12-20", null, -8.0)
        ))
        assertEquals((14..20).map { "2026-12-" + it }, trend["labels"])
        assertEquals(listOf(10.0, 0.0, 0.0, 0.0, 0.0, 0.0, -8.0), trend["expenses"])
        assertEquals(0.0, trend["incomes"]?.last())
    }

    @Test
    fun lastMillisecondIsIncludedAndNoRecordIsCountedTwice() {
        val start = at("2024-02-01")
        val march = at("2024-03-01")
        val february = SummaryPeriod(start, march - 1, local)
        assertEquals(29L, february.days)
        assertEquals(march, february.endExclusive)
        assertEquals(start, february.previousEndExclusive)
        assertEquals(29, february.trend(emptyList())["labels"]?.size)
        val instant = SummaryPeriod(march, march, local)
        assertEquals(1L, instant.days)
        assertEquals(listOf("2024-03-01"), instant.trend(emptyList())["labels"])
    }

    @Test
    fun daylightSavingDoesNotChangeDayCount() {
        val ny = TimeZone.getTimeZone("America/New_York")
        for (dates in listOf("2026-03-07" to "2026-03-10", "2026-10-31" to "2026-11-03")) {
            val start = at(dates.first, zone = ny)
            val end = at(dates.second, zone = ny) - 1
            val period = SummaryPeriod(start, end, ny)
            assertEquals(3L, period.days)
            assertEquals(start, period.previousEndExclusive)
            assertEquals(3, period.trend(emptyList())["labels"]?.size)
        }
    }

    @Test
    fun theWholeLeapYearStillShowsEachMonth() {
        val period = SummaryPeriod(at("2024-01-01"), at("2025-01-01") - 1, local)
        assertEquals(366L, period.days)
        assertFalse(period.daily)
        val trend = period.trend(listOf(TrendRowModel("2024-02", 0.0, 200.0)))
        assertEquals(12, trend["labels"]?.size)
        assertEquals("2024-12", trend["labels"]?.last())
        assertEquals(200.0, trend["expenses"]?.get(1))
    }

    @Test
    fun endOfMonthDoesNotSkipFebruaryAndYearBucketsSumRefunds() {
        val range = SummaryPeriod(at("2025-01-31"), at("2025-03-04"), local)
        assertEquals(listOf("2025-01", "2025-02", "2025-03"), range.trend(emptyList())["labels"])
        val period = SummaryPeriod(at("2024-02-12"), at("2026-01-02"), local)
        val trend = period.trend(listOf(
            TrendRowModel("2024-05", 1.0, 30.0),
            TrendRowModel("2024-11", 2.0, -10.0),
            TrendRowModel("2026-01", 12.0, 5.0)
        ))
        assertEquals(listOf("2024", "2025", "2026"), trend["labels"])
        assertEquals(listOf(3.0, 0.0, 12.0), trend["incomes"])
        assertEquals(listOf(20.0, 0.0, 5.0), trend["expenses"])
        assertTrue(SummaryPeriod(0L, Long.MAX_VALUE, local).trend(emptyList())["labels"].isNullOrEmpty())
    }
}
