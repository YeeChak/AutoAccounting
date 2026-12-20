package org.ezbook.server.tools

import org.ezbook.server.db.model.TrendRowModel
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.Locale
import java.util.TimeZone

/** The summary picker includes both local dates. Only the monthly totals DAO uses an exclusive end. */
class SummaryPeriod(
    private val start: Long,
    private val end: Long,
    private val zone: TimeZone = TimeZone.getDefault(),
) {
    private val dayMillis = 86_400_000L

    private fun localDay(time: Long) = time.floorDiv(dayMillis) +
        (time.mod(dayMillis) + zone.getOffset(time)).floorDiv(dayMillis)

    val days = (localDay(end) - localDay(start) + 1).coerceAtLeast(1)
    val daily = days <= 31
    val endExclusive = exclusive(end)
    val previousStart = previous(start)
    val previousEndExclusive = minOf(start, exclusive(previous(end)))

    private fun exclusive(time: Long) = if (time < Long.MAX_VALUE) time + 1 else time

    private fun calendar(time: Long) = GregorianCalendar(zone, Locale.US).apply { timeInMillis = time }

    // Compare the same number of local dates, up to the same time of day, even across DST.
    private fun previous(time: Long): Long {
        if (days > Int.MAX_VALUE) return Long.MIN_VALUE
        return calendar(time).apply { add(Calendar.DAY_OF_YEAR, -days.toInt()) }.timeInMillis
    }

    /** Fill missing days/months with zeros so a long gap is never drawn as a single step. */
    fun trend(rows: List<TrendRowModel>): Map<String, List<*>> {
        val yearly = days > 366
        val values = mutableMapOf<String, Pair<Double, Double>>()
        rows.forEach { row ->
            val key = if (yearly) row.day.take(4) else row.day
            val prior = values[key]
            values[key] = (prior?.first.orZero() + row.income.orZero()) to
                (prior?.second.orZero() + row.expense.orZero())
        }

        val labels = if (yearly) {
            val first = calendar(start)[Calendar.YEAR]
            val last = calendar(end)[Calendar.YEAR]
            // An arbitrary API interval must not allocate an unbounded list of empty years.
            if (last - first in 0..200) (first..last).map { it.toString() } else values.keys.sorted()
        } else {
            val format = SimpleDateFormat(if (daily) "yyyy-MM-dd" else "yyyy-MM", Locale.US)
            format.timeZone = zone
            val cursor = calendar(start)
            if (!daily) cursor.set(Calendar.DAY_OF_MONTH, 1)
            val bucketLimit = if (daily) 31 else 13
            val last = format.format(calendar(end).time)
            buildList {
                do {
                    val key = format.format(cursor.time)
                    add(key)
                    if (key == last) break
                    cursor.add(if (daily) Calendar.DAY_OF_YEAR else Calendar.MONTH, 1)
                } while (size < bucketLimit)
            }
        }
        return mapOf(
            "labels" to labels,
            "incomes" to labels.map { values[it]?.first.orZero() },
            "expenses" to labels.map { values[it]?.second.orZero() }
        )
    }

    private fun Double?.orZero() = this ?: 0.0
}
