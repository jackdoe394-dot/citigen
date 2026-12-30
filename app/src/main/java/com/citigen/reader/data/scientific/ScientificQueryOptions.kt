package com.citigen.reader.data.scientific

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** Discipline presets used to route searches across all live, catalog, and web sources. */
enum class SubjectPreset(val displayName: String, val shortLabel: String) {
    GENERAL("General Academic", "General"),
    PHYSICS_CS_ENERGY("Physics, Math, CS & Energy", "Physics/CS"),
    MEDICINE_BIO("Medicine, Health & Life Sciences", "Medicine"),
    CHEMISTRY_MATERIALS("Chemistry & Materials", "Chemistry"),
    EARTH_CLIMATE_BIO("Earth, Climate & Biodiversity", "Earth/Bio"),
    PSYCHOLOGY_EDUCATION("Psychology, Brain & Education", "Psych/Ed"),
    ECONOMICS_LAW_POLICY("Economics, Law & Public Policy", "Econ/Policy"),
    HISTORY_ARCHAEOLOGY("History, Archaeology & Ancient", "History"),
    HUMANITIES_ART_BOOKS("Humanities, Art & Books", "Humanities"),
}

/** How a database handles a PublicationWindow filter. */
enum class DateFilterMode {
    NATIVE_API,
    POST_FILTER,
    TIMELESS_ARCHIVE,
}

/** Sort / discovery mode modeled on Didakt's Feed enum. */
enum class FeedMode(val displayName: String) {
    BEST_MATCH("Best match"),
    RECENT("Recent"),
    MOST_CITED("Most cited"),
    HOT("Hot (week)"),
    POPULAR("Popular (month)"),
}

/** Recency or historical year-range bound shared across all sources. */
sealed interface PublicationWindow {
    data object AnyTime : PublicationWindow
    data class LastDays(val days: Int) : PublicationWindow
    data class YearRange(val fromYear: Int, val toYear: Int) : PublicationWindow

    val isActive: Boolean
        get() = this !is AnyTime

    /** True for short recency slices where timeless archives should be skipped. */
    val skipsTimelessArchives: Boolean
        get() = this is LastDays && days <= 366

    fun label(): String = when (this) {
        AnyTime -> "Any date"
        is LastDays -> when (days) {
            7 -> "Last 7 days"
            30 -> "Last 30 days"
            365 -> "Last year"
            1825 -> "Last 5 years"
            else -> "Last $days days"
        }
        is YearRange -> "${minOf(fromYear, toYear)}-${maxOf(fromYear, toYear)}"
    }

    /** Inclusive start date formatted as YYYY-MM-DD (UTC), or null for AnyTime. */
    fun fromIsoDate(todayEpochMs: Long = System.currentTimeMillis()): String? = when (this) {
        AnyTime -> null
        is LastDays -> formatOffsetUtc(todayEpochMs, -days.coerceAtLeast(1), "%04d-%02d-%02d")
        is YearRange -> String.format(Locale.US, "%04d-01-01", minOf(fromYear, toYear))
    }

    /** Inclusive end date formatted as YYYY-MM-DD (UTC), or null for AnyTime. */
    fun toIsoDate(todayEpochMs: Long = System.currentTimeMillis()): String? = when (this) {
        AnyTime -> null
        is LastDays -> formatOffsetUtc(todayEpochMs, 0, "%04d-%02d-%02d")
        is YearRange -> String.format(Locale.US, "%04d-12-31", maxOf(fromYear, toYear))
    }

    /** Inclusive start date formatted as MM/DD/YYYY (UTC) for APIs like OSTI.gov. */
    fun fromUsDate(todayEpochMs: Long = System.currentTimeMillis()): String? = when (this) {
        AnyTime -> null
        is LastDays -> {
            val cal = utcCal(todayEpochMs).apply { add(Calendar.DAY_OF_YEAR, -days.coerceAtLeast(1)) }
            String.format(
                Locale.US, "%02d/%02d/%04d",
                cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH), cal.get(Calendar.YEAR),
            )
        }
        is YearRange -> String.format(Locale.US, "01/01/%04d", minOf(fromYear, toYear))
    }

    fun fromCompactDate(todayEpochMs: Long = System.currentTimeMillis()): String? =
        fromIsoDate(todayEpochMs)?.replace("-", "")
    fun toCompactDate(todayEpochMs: Long = System.currentTimeMillis()): String? =
        toIsoDate(todayEpochMs)?.replace("-", "")
    fun fromSlashDate(todayEpochMs: Long = System.currentTimeMillis()): String? =
        fromIsoDate(todayEpochMs)?.replace("-", "/")
    fun toSlashDate(todayEpochMs: Long = System.currentTimeMillis()): String? =
        toIsoDate(todayEpochMs)?.replace("-", "/")

    fun fromYear(todayEpochMs: Long = System.currentTimeMillis()): Int? = when (this) {
        AnyTime -> null
        is LastDays -> utcCal(todayEpochMs).apply {
            add(Calendar.DAY_OF_YEAR, -days.coerceAtLeast(1))
        }.get(Calendar.YEAR)
        is YearRange -> minOf(fromYear, toYear)
    }

    fun toYear(todayEpochMs: Long = System.currentTimeMillis()): Int? = when (this) {
        AnyTime -> null
        is LastDays -> utcCal(todayEpochMs).get(Calendar.YEAR)
        is YearRange -> maxOf(fromYear, toYear)
    }

    /** Post-filter check for sources without native date params. Undated hits drop when active. */
    fun matchesYear(yearText: String?, todayEpochMs: Long = System.currentTimeMillis()): Boolean {
        if (this is AnyTime) return true
        val parsed = extractYear(yearText) ?: return false
        val lo = fromYear(todayEpochMs) ?: Int.MIN_VALUE
        val hi = toYear(todayEpochMs) ?: Int.MAX_VALUE
        return parsed in lo..hi
    }

    companion object {
        private val YEAR_REGEX = Regex("""\b(1\d{3}|20\d{2})\b""")

        val PRESETS: List<PublicationWindow> = listOf(
            AnyTime,
            LastDays(7),
            LastDays(30),
            LastDays(365),
            LastDays(1825),
        )

        fun extractYear(text: String?): Int? =
            text?.let { YEAR_REGEX.find(it)?.groupValues?.get(1)?.toIntOrNull() }

        private fun utcCal(epochMs: Long): Calendar =
            Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = epochMs }

        private fun formatOffsetUtc(epochMs: Long, dayOffset: Int, pattern: String): String {
            val cal = utcCal(epochMs).apply { if (dayOffset != 0) add(Calendar.DAY_OF_YEAR, dayOffset) }
            return String.format(
                Locale.US, pattern,
                cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH),
            )
        }
    }
}
