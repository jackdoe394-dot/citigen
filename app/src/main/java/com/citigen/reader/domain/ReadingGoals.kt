package com.citigen.reader.domain

import kotlin.math.roundToInt

data class GoalProgress(
    val current: Int,
    val target: Int,
    val fraction: Float,
    val complete: Boolean,
)

data class ReadingGoals(
    val daily: GoalProgress,
    val weekly: GoalProgress,
    val weeklyPages: Int,
    val streakDays: Int,
)

data class Achievement(
    val id: String,
    val title: String,
    val description: String,
    val unlocked: Boolean,
    val progress: Float,
)

/** Pure goal math. Targets are validated again here for restored settings. */
fun readingGoalsOf(
    stats: ReadingStats,
    dailyGoal: Int,
    weeklyGoal: Int,
): ReadingGoals {
    val dailyTarget = dailyGoal.coerceIn(1, 500)
    val weeklyTarget = weeklyGoal.coerceIn(1, 5_000)
    val weeklyPages = stats.weeklyPages.sum()
    return ReadingGoals(
        daily = goalProgress(stats.todayPages, dailyTarget),
        weekly = goalProgress(weeklyPages, weeklyTarget),
        weeklyPages = weeklyPages,
        streakDays = stats.streakDays,
    )
}

private fun goalProgress(current: Int, target: Int): GoalProgress = GoalProgress(
    current = current,
    target = target,
    fraction = (current.toFloat() / target).coerceIn(0f, 1f),
    complete = current >= target,
)

/**
 * Achievements are derived, not stored: reinstalling or restoring a backup can
 * never make a badge disagree with the underlying history.
 */
fun achievementsOf(stats: ReadingStats): List<Achievement> {
    val weeklyPages = stats.weeklyPages.sum()
    return listOf(
        Achievement(
            id = "first_page",
            title = "First page",
            description = "Read your first tracked page.",
            unlocked = stats.totalPages >= 1,
            progress = stats.totalPages.coerceAtMost(1).toFloat(),
        ),
        Achievement(
            id = "seven_day_streak",
            title = "Seven-day streak",
            description = "Read on seven consecutive days.",
            unlocked = stats.streakDays >= 7,
            progress = (stats.streakDays.toFloat() / 7f).coerceIn(0f, 1f),
        ),
        Achievement(
            id = "century",
            title = "Century",
            description = "Track 100 pages in total.",
            unlocked = stats.totalPages >= 100,
            progress = (stats.totalPages.toFloat() / 100f).coerceIn(0f, 1f),
        ),
        Achievement(
            id = "week_warrior",
            title = "Week warrior",
            description = "Spend five hours reading in one week.",
            unlocked = stats.weekMinutes >= 300,
            progress = (stats.weekMinutes.toFloat() / 300f).coerceIn(0f, 1f),
        ),
    )
}

/** Kept for callers that want a rounded percentage without repeating math. */
fun GoalProgress.percent(): Int = (fraction * 100).roundToInt()
