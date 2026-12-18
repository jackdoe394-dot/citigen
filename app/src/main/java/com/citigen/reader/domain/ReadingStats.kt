package com.citigen.reader.domain

import com.citigen.reader.data.model.PageHistoryEvent
import com.citigen.reader.data.model.ReadingSession
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class ReadingStats(
    val todayPages: Int = 0,
    val streakDays: Int = 0,
    /** Seven buckets, oldest first, in the device's current time zone. */
    val weeklyPages: List<Int> = List(7) { 0 },
    val weekMinutes: Long = 0L,
    val sessionsThisWeek: Int = 0,
    val totalPages: Int = 0,
    val pagesByBook: Map<String, Int> = emptyMap(),
    val recentEvents: List<PageHistoryEvent> = emptyList(),
) {
    companion object {
        val EMPTY = ReadingStats()
    }
}

private fun dayOf(millis: Long): LocalDate =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()

/** Pure aggregation of session and page-history rows. Safe to call on any thread. */
fun readingStatsOf(
    sessions: List<ReadingSession>,
    events: List<PageHistoryEvent>,
    nowMillis: Long = System.currentTimeMillis(),
): ReadingStats {
    val today = dayOf(nowMillis)
    val qualifyingDays = events.map { dayOf(it.createdAt) }.toMutableSet()
    sessions.filter { it.pagesRead > 0 }.forEach { qualifyingDays.add(dayOf(it.startedAt)) }

    var streak = 0
    var cursor = if (today in qualifyingDays) today else today.minusDays(1)
    while (cursor in qualifyingDays) {
        streak++
        cursor = cursor.minusDays(1)
    }

    val days = (6 downTo 0).map { today.minusDays(it.toLong()) }
    val weekly = days.map { day -> events.count { dayOf(it.createdAt) == day } }
    val weekStart = days.first().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    val weekSessions = sessions.filter { it.startedAt >= weekStart }
    val weekMinutes = weekSessions.sumOf { session ->
        val end = session.endedAt ?: session.lastEventAt
        ((end - session.startedAt).coerceIn(0L, 6L * 60 * 60 * 1000) / 60_000L)
    }

    return ReadingStats(
        todayPages = events.count { dayOf(it.createdAt) == today },
        streakDays = streak,
        weeklyPages = weekly,
        weekMinutes = weekMinutes,
        sessionsThisWeek = weekSessions.size,
        totalPages = events.size,
        pagesByBook = events.groupingBy { it.bookId }.eachCount(),
        recentEvents = events,
    )
}

/** Epoch millis for the start of the local day, used as a Room query bound. */
fun startOfLocalDay(nowMillis: Long = System.currentTimeMillis()): Long =
    dayOf(nowMillis).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

/** Epoch millis for the start of the local day N days ago. */
fun startOfLocalDaysAgo(days: Long, nowMillis: Long = System.currentTimeMillis()): Long =
    dayOf(nowMillis).minusDays(days).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
