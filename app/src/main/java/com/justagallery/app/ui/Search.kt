package com.justagallery.app.ui

import com.justagallery.app.data.Media
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One searchable line of lowercase text per item, built once off the main thread. */
class SearchIndex(val entries: List<Pair<Media, String>>)

/**
 * Everything a person might type to find a photo, in one string per item:
 * file name (which includes the extension: ".dng", ".mkv"), folder, the date as words and numbers
 * ("oct october 2026 20"), resolution ("4000x3000 12mp"), and the camera model from EXIF.
 */
fun buildSearchIndex(items: List<Media>, cameras: Map<String, String>): SearchIndex {
    val locale = Locale.ENGLISH
    val format = SimpleDateFormat("d MMM yyyy dd MMMM yyyy EEEE", Locale.ENGLISH)
    val months = HashMap<Long, String>() // one formatted string per day, not per file
    return SearchIndex(items.map { m ->
        // Local calendar day: a UTC day spans two dates in India, which gave some photos the wrong date text
        val day = (m.dateTaken + java.util.TimeZone.getDefault().getOffset(m.dateTaken)) / 86_400_000L
        val date = if (m.dateTaken <= 0) "" else months.getOrPut(day) { format.format(Date(m.dateTaken)).lowercase(locale) }
        val size = if (m.width > 0 && m.height > 0) {
            "${m.width}x${m.height} ${"%.0f".format(m.width.toLong() * m.height / 1_000_000.0)}mp"
        } else ""
        val kind = if (m.isVideo) "video" else "photo image"
        m to listOf(m.name, m.bucketName, date, size, cameras[m.uri].orEmpty(), kind).joinToString(" ").lowercase(locale)
    })
}

private fun wordsOf(query: String) =
    query.trim().lowercase(Locale.ENGLISH).split(Regex("\\s+")).filter { it.isNotEmpty() }

/** Every word typed must appear somewhere in the item's line, in any order ("oct 2026 dng"). */
fun SearchIndex.find(query: String): List<Media> {
    val words = wordsOf(query)
    if (words.isEmpty()) return emptyList()
    return entries.filter { (_, line) -> words.all { it in line } }.map { it.first }
}
