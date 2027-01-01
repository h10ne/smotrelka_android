package io.github.h10ne.smotrelka.player

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** Какие куски видео посмотрены. Отчёт повторяет тот, что шлёт плеер сайта */
class WatchSession(val videoId: String, private val key: String) {
    /** Просмотренные отрезки в секундах, не пересекаются и идут по порядку */
    var intervals = emptyList<ClosedFloatingPointRange<Double>>()
        private set
    var played = 0.0
        private set
    private var position = 0.0
    private var seeks = 0
    private var sequence = 0
    private var reported = 0.0

    val hasNews get() = played > reported

    /** @param elapsed Сколько секунд прошло с прошлого вызова */
    fun advance(from: Double, to: Double, elapsed: Double, speed: Float) {
        position = to
        val step = to - from
        when {
            step > 0 && step <= elapsed * speed + 0.75 -> {
                played += elapsed
                intervals = merge(intervals + listOf(from..to))
            }
            step != 0.0 -> seeks++
        }
    }

    fun report(ended: Boolean): JsonObject {
        reported = played
        return buildJsonObject {
            put("kind", "watch")
            put("video_id", videoId)
            put("session_key", key)
            put("sequence", sequence++)
            putJsonArray("intervals") {
                intervals.forEach {
                    addJsonArray {
                        add(it.start)
                        add(it.endInclusive)
                    }
                }
            }
            put("progress", position.toLong())
            put("seek_count", seeks)
            put("played_seconds", played)
            put("source", "direct")
            put("ended", ended)
        }
    }

    private fun merge(all: List<ClosedFloatingPointRange<Double>>) =
        all.sortedBy { it.start }.fold(emptyList<ClosedFloatingPointRange<Double>>()) { done, next ->
            val last = done.lastOrNull()
            if (last != null && next.start <= last.endInclusive) {
                done.dropLast(1) + listOf(last.start..maxOf(last.endInclusive, next.endInclusive))
            } else {
                done + listOf(next)
            }
        }
}
