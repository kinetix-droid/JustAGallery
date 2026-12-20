package com.justagallery.app.data

import java.util.Calendar

// 100% offline smart filters. They only look at what Room already holds: names, folders, shape and the lens name.

private val selfieAnywhere = Regex("selfie|front[ _-]?cam")
private val selfieInCameraRoll = Regex("front|beauty|portrait|face")

/**
 * A front-camera photo: the EXIF lens says "front", the file or folder says "selfie", or it sits in the camera roll,
 * is upright, and is named like a beauty or portrait capture. Videos are never selfies here.
 */
fun isSelfie(m: Media, frontLens: Set<String>): Boolean {
    if (m.isVideo || m.mimeType == "image/gif") return false
    if (m.uri in frontLens) return true
    val label = "${m.name} ${m.path}".lowercase()
    if (selfieAnywhere.containsMatchIn(label)) return true
    val cameraRoll = label.contains("/dcim/camera") || m.bucketName.equals("Camera", true)
    return cameraRoll && m.height >= m.width && selfieInCameraRoll.containsMatchIn(m.name.lowercase())
}

private val documentFolder = Regex("camscanner|scanner|adobe[ _-]?scan|genius[ _-]?scan|office[ _-]?lens|documents?|scans?|receipts?|docs?")
private val documentName = Regex("camscanner|scanner|adobe[ _-]?scan|genius[ _-]?scan|office[ _-]?lens|receipt|invoice|whiteboard|" +
    "(^|[^a-z])(doc|docs|document|documents|scan|scanned)([^a-z]|$)")

/**
 * A document or scan: a scanner-app or document folder, a scan-like file name, or an upright A4-shaped page picture
 * saved outside the camera roll and screenshots.
 */
fun isDocument(m: Media): Boolean {
    if (m.isVideo || m.mimeType == "image/gif") return false
    val folder = m.bucketName.lowercase()
    if (documentFolder.containsMatchIn(folder) || documentName.containsMatchIn(m.name.lowercase())) return true
    val ordinary = folder == "camera" || folder.contains("screenshot") || m.path.lowercase().contains("/dcim/camera")
    if (ordinary || m.width <= 0 || m.height <= 0 || m.height < 1000 || m.height <= m.width) return false
    val ratio = m.width.toFloat() / m.height // A4 is 1 : 1.414 = 0.707
    return ratio in 0.685f..0.73f
}

/** The photos and videos taken on this month and day in earlier years, grouped by year (newest year first). */
class Memory(val year: Int, val yearsAgo: Int, val items: List<Media>)

/** Today's year, month and day as one number such as 20261218, for "dismissed today" checks. */
fun dayStamp(now: Long = System.currentTimeMillis()): Int {
    val c = Calendar.getInstance().apply { timeInMillis = now }
    return c.get(Calendar.YEAR) * 10_000 + (c.get(Calendar.MONTH) + 1) * 100 + c.get(Calendar.DAY_OF_MONTH)
}

/**
 * "On this day": items from the saved Room list whose capture date falls on today's month and day in an earlier year.
 * [items] is expected to be the library list that already leaves out the Bin and excluded folders; Vault files are
 * not in the media list at all, because moving them in removes the originals.
 */
fun onThisDay(items: List<Media>, now: Long = System.currentTimeMillis()): List<Memory> {
    val today = Calendar.getInstance().apply { timeInMillis = now }
    val year = today.get(Calendar.YEAR)
    val month = today.get(Calendar.MONTH)
    val day = today.get(Calendar.DAY_OF_MONTH)
    val cal = Calendar.getInstance()
    val byYear = HashMap<Int, MutableList<Media>>()
    for (m in items) {
        if (m.dateTaken <= 0) continue
        cal.timeInMillis = m.dateTaken
        val y = cal.get(Calendar.YEAR)
        if (y >= year || cal.get(Calendar.MONTH) != month || cal.get(Calendar.DAY_OF_MONTH) != day) continue
        byYear.getOrPut(y) { mutableListOf() }.add(m)
    }
    return byYear.entries.sortedByDescending { it.key }
        .map { (y, list) -> Memory(y, year - y, list.sortedBy { it.dateTaken }) }
}
