package app.komanoki.data

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** What a stretch of time looked like, put together from the sittings and day totals kept on the device. */
class Reading(
    val from: LocalDate,
    val until: LocalDate,
    val seconds: Int,
    val pages: Int,
    val days: Map<LocalDate, ReadingDay>,
    /** Titles by seconds, longest first. */
    val titles: List<Pair<Manga, Int>>,
    val genres: List<Pair<String, Int>>,
    val hours: List<Int>,
    val sittings: Int,
    val longest: Session?,
    val longestTitle: String?,
    /** Share of the time spent in long strips, or null when no sitting is known. */
    val strips: Float?,
    val streak: Int,
) {
    val best: ReadingDay? get() = days.values.maxByOrNull { it.seconds }
    val isEmpty get() = seconds == 0 && pages == 0

    /** When this reader reads. */
    val habit: Pair<String, String>? get() {
        if (hours.sum() == 0) return null
        fun part(vararg h: IntRange) = h.sumOf { r -> r.sumOf { hours[it] } }
        return listOf(
            Triple("Night owl", "The best chapters come after midnight", part(0..4, 23..23)), Triple("Early bird", "A chapter before breakfast", part(5..9)),
            Triple("Daydreamer", "There is always time for one more in the afternoon", part(10..16)), Triple("Evening reader", "The day ends with a story", part(17..22)),
        ).maxBy { it.third }.let { it.first to it.second }
    }

    companion object {
        /** [until] is the last day counted. */
        suspend fun of(db: Db, days: List<ReadingDay>, from: LocalDate, until: LocalDate): Reading {
            val zone = ZoneId.systemDefault()
            val sessions = db.taste().sessions(from.atStartOfDay(zone).toInstant().toEpochMilli(), until.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
            val within = days.associateBy { LocalDate.ofEpochDay(it.day) }.filterKeys { it in from..until }
            val titles = sessions.groupBy { it.mangaId }.mapNotNull { (id, list) -> db.manga().get(id)?.let { it to list.sumOf { s -> s.seconds } } }.sortedByDescending { it.second }
            val hours = IntArray(24)
            sessions.forEach { hours[LocalTime.ofInstant(Instant.ofEpochMilli(it.startedAt), zone).hour] += it.seconds }
            val longest = sessions.maxByOrNull { it.seconds }
            val total = sessions.sumOf { it.seconds }
            return Reading(
                from, until, within.values.sumOf { it.seconds }, within.values.sumOf { it.pages }, within, titles,
                titles.flatMap { (m, s) -> m.genres.map { it to s } }.groupBy({ it.first }, { it.second }).map { it.key to it.value.sum() }.sortedByDescending { it.second },
                hours.toList(), sessions.size, longest, longest?.let { l -> titles.firstOrNull { it.first.id == l.mangaId }?.first?.title },
                if (total == 0) null else sessions.filter { it.strip }.sumOf { it.seconds } / total.toFloat(), streak(within.filterValues { it.pages > 0 }.keys),
            )
        }

        /** The most days in a row. */
        fun streak(days: Set<LocalDate>): Int {
            var best = 0
            var run = 0
            var last: LocalDate? = null
            days.sorted().forEach { d ->
                run = if (last?.plusDays(1) == d) run + 1 else 1
                last = d
                best = maxOf(best, run)
            }
            return best
        }

        fun duration(seconds: Int) = when { seconds < 60 -> "$seconds s"; seconds < 3600 -> "${seconds / 60} min"; else -> "${seconds / 3600} h ${seconds % 3600 / 60} min" }
    }
}
