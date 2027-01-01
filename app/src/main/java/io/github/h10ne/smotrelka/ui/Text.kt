package io.github.h10ne.smotrelka.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import java.util.Locale

private val linkOrTime = Regex("""https?://[^\s<>"]+|(?<![\d:])(?:\d{1,2}:)?\d{1,2}:\d{2}(?![\d:])""")

/** Делает в тексте кликабельными ссылки и таймкоды */
fun linkify(text: String, color: Color, onSeek: ((Long) -> Unit)?): AnnotatedString = buildAnnotatedString {
    val style = TextLinkStyles(SpanStyle(color = color))
    val source = text.replace("\r\n", "\n").trim()
    var last = 0
    for (match in linkOrTime.findAll(source)) {
        val isUrl = match.value.startsWith("http")
        // Знаки препинания после адреса к нему не относятся
        val value = if (isUrl) match.value.trimEnd('.', ',', ';', ':', '!', '?', ')', '»') else match.value
        if (!isUrl && onSeek == null) continue
        append(source, last, match.range.first)
        val link = if (isUrl) LinkAnnotation.Url(value, style)
        else LinkAnnotation.Clickable("seek", style) { onSeek?.invoke(parseTime(value)) }
        withLink(link) { append(value) }
        last = match.range.first + value.length
    }
    append(source, last, source.length)
}

/** `1:02:03` в миллисекунды */
fun parseTime(time: String): Long = time.split(':').fold(0L) { total, part -> total * 60 + part.toLong() } * 1000

fun formatTime(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    val (h, m, s) = Triple(seconds / 3600, seconds / 60 % 60, seconds % 60)
    return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s) else String.format(Locale.ROOT, "%d:%02d", m, s)
}

/** 1 видео, 2 канала, 5 каналов */
fun plural(count: Long, one: String, few: String, many: String): String {
    val word = when {
        // 1,2 тыс. подписчиков
        count >= 1_000 || count % 100 in 11..14 -> many
        count % 10 == 1L -> one
        count % 10 in 2..4 -> few
        else -> many
    }
    return "${compact(count)} $word"
}

/** 1226 -> 1,2 тыс. */
fun compact(count: Long): String {
    fun short(divider: Double, unit: String) =
        String.format(Locale.ROOT, "%.1f", Math.floor(count / divider * 10) / 10).removeSuffix(".0").replace('.', ',') + " " + unit
    return when {
        count < 1_000 -> "$count"
        count < 1_000_000 -> short(1e3, "тыс.")
        else -> short(1e6, "млн")
    }
}
