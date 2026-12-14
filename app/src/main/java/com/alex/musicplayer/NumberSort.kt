package com.alex.musicplayer

import java.text.Collator
import java.util.Locale

// "Песня_12.mp3" -> имя "Песня", номер 12
private val numberSuffix = Regex("""_\s*(\d+)\s*$""")

/**
 * Порядок по номеру после последнего подчёркивания, читается СНИЗУ ВВЕРХ:
 * самый низ - номер 1, выше 2, 3..., над всеми номерами - треки без номера.
 * Одинаковые номера и треки без номера идут по алфавиту тоже снизу вверх.
 */
fun sortByNumberBottomUp(tracks: List<Track>): List<Track> {
    val collator = Collator.getInstance(Locale("ru")).apply { strength = Collator.SECONDARY }

    class Key(val track: Track) {
        val base = track.fileName.substringBeforeLast('.')
        val match = numberSuffix.find(base)
        val number = match?.groupValues?.get(1)?.toLongOrNull()
        val name = if (number != null) base.substring(0, match!!.range.first) else base
    }

    // сначала обычный порядок прослушивания, затем переворачиваем для показа на экране
    return tracks.map { Key(it) }
        .sortedWith(
            compareBy<Key, Long?>(nullsLast()) { it.number }
                .thenComparator { a, b -> collator.compare(a.name, b.name) }
        )
        .map { it.track }
        .asReversed()
}
