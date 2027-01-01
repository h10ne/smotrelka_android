package io.github.h10ne.smotrelka.data

data class Chapter(val startMs: Long, val title: String)

private val chapterLine = Regex("""^\s*(?:(\d{1,2}):)?(\d{1,2}):(\d{2})\s*[-–—:.]?\s+(\S.*)$""")

/**
 * Главы из описания по тем же правилам, что и на сайте: каждая на своей строке, первая с 0:00, время только растёт
 * @return Пустой список, если глав нет или таймкоды главами не являются
 */
fun chaptersOf(description: String?, durationMs: Long): List<Chapter> {
    val all = description.orEmpty().lines().mapNotNull { line ->
        val (hours, minutes, seconds, title) = chapterLine.find(line)?.destructured ?: return@mapNotNull null
        if (seconds.toInt() > 59 || (hours.isNotEmpty() && minutes.toInt() > 59)) return@mapNotNull null
        val total = (hours.ifEmpty { "0" }.toLong() * 60 + minutes.toLong()) * 60 + seconds.toLong()
        Chapter(total * 1000, title.trim())
    }
    val valid = all.firstOrNull()?.startMs == 0L && all.zipWithNext().all { (a, b) -> a.startMs < b.startMs }
    val inside = if (valid) all.filter { it.startMs < durationMs } else emptyList()
    return if (inside.size < 2) emptyList() else inside
}
