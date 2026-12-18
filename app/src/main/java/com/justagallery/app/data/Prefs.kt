package com.justagallery.app.data

import android.content.Context
import androidx.compose.runtime.*

object Prefs {
    private lateinit var store: android.content.SharedPreferences
    val types = listOf("Images", "Videos", "GIFs", "RAW", "Screenshots")

    var columns by mutableIntStateOf(2) // 0 = automatic
        private set
    var listView by mutableStateOf(false)
        private set
    var photosList by mutableStateOf(false)
        private set
    var squareCrop by mutableStateOf(true)
        private set
    var animateGifs by mutableStateOf(false)
        private set
    var seconds by mutableIntStateOf(5)
        private set
    var hiddenTypes by mutableStateOf(emptySet<String>())
        private set

    var groupMode by mutableStateOf("month") // month, day, type or none
        private set
    var sortMode by mutableStateOf("newest")
        private set
    var dynamic by mutableStateOf(false)
        private set
    var theme by mutableStateOf("system") // system, light or dark
        private set
    var oled by mutableStateOf(false)
        private set
    /** "frost" (HyperOS 4 Frost, default) or "liquid". */
    var glassStyle by mutableStateOf("frost")
        private set
    var chips by mutableStateOf(true)
        private set
    var pinned by mutableStateOf(emptySet<String>())
        private set
    var showHidden by mutableStateOf(false)
        private set
    var hiddenFolders by mutableStateOf(emptySet<String>())
        private set

    var showVaultCard by mutableStateOf(true)
        private set
    var showBinCard by mutableStateOf(true)
        private set

    var vaultFingerprint by mutableStateOf(false)
        private set
    /** Light system vibrations (Settings > Haptics). On by default. */
    var haptics by mutableStateOf(true)
        private set
    /** Album name to item addresses. Nothing on disk is copied. */
    var virtualAlbums by mutableStateOf(emptyMap<String, Set<String>>())
        private set

    fun init(context: Context) {
        store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        columns = store.getInt("columns", 2)
        listView = store.getBoolean("list", false)
        seconds = store.getInt("seconds", 5)
        hiddenTypes = store.getStringSet("types", emptySet())!!.toSet()
        groupMode = store.getString("group", "month") ?: "month"
        sortMode = store.getString("sort", "newest") ?: "newest"
        dynamic = store.getBoolean("dynamic", false)
        theme = store.getString("theme", "system") ?: "system"
        oled = store.getBoolean("oled", false)
        glassStyle = store.getString("glassStyle", "frost") ?: "frost"
        chips = store.getBoolean("chips", true)
        pinned = store.getStringSet("pinned", emptySet())!!.toSet()
        showVaultCard = store.getBoolean("showVaultCard", true)
        showBinCard = store.getBoolean("showBinCard", true)
        vaultFingerprint = store.getBoolean("vaultFingerprint", false)
        haptics = store.getBoolean("uiHaptics", true)
        virtualAlbums = runCatching {
            val json = org.json.JSONObject(store.getString("virtual", "{}") ?: "{}")
            json.keys().asSequence().associateWith { key ->
                val array = json.getJSONArray(key)
                (0 until array.length()).map { array.getString(it) }.toSet()
            }
        }.getOrDefault(emptyMap())
        photosList = store.getBoolean("photosList", false)
        squareCrop = store.getBoolean("squareCrop", true)
        animateGifs = store.getBoolean("animateGifs", false)
        hiddenFolders = store.getStringSet("hidden", emptySet())!!.toSet()
        store.getStringSet("excluded", null)?.let { old ->
            hiddenFolders = hiddenFolders + old
            store.edit().putStringSet("hidden", hiddenFolders).remove("excluded").apply()
        }
    }

    fun chooseColumns(v: Int) { columns = v; store.edit().putInt("columns", v).apply() }
    fun chooseList(v: Boolean) { listView = v; store.edit().putBoolean("list", v).apply() }
    fun chooseSeconds(v: Int) { seconds = v; store.edit().putInt("seconds", v).apply() }
    fun toggleType(t: String) {
        hiddenTypes = if (t in hiddenTypes) hiddenTypes - t else hiddenTypes + t
        store.edit().putStringSet("types", hiddenTypes).apply()
    }
    fun chooseChips(v: Boolean) { chips = v; store.edit().putBoolean("chips", v).apply() }
    fun chooseGlassStyle(v: String) { glassStyle = v; store.edit().putString("glassStyle", v).apply() }
    fun chooseOled(v: Boolean) { oled = v; store.edit().putBoolean("oled", v).apply() }
    fun togglePin(id: String) {
        pinned = if (id in pinned) pinned - id else pinned + id
        store.edit().putStringSet("pinned", pinned).apply()
    }

    fun chooseShowVaultCard(v: Boolean) { showVaultCard = v; store.edit().putBoolean("showVaultCard", v).apply() }
    fun chooseShowBinCard(v: Boolean) { showBinCard = v; store.edit().putBoolean("showBinCard", v).apply() }
    fun chooseVaultFingerprint(v: Boolean) { vaultFingerprint = v; store.edit().putBoolean("vaultFingerprint", v).apply() }
    fun chooseHaptics(v: Boolean) { haptics = v; store.edit().putBoolean("uiHaptics", v).apply() }

    private fun saveAlbums(value: Map<String, Set<String>>) {
        virtualAlbums = value
        val json = org.json.JSONObject()
        value.forEach { (name, uris) -> json.put(name, org.json.JSONArray(uris.toList())) }
        store.edit().putString("virtual", json.toString()).apply()
    }
    fun addToAlbum(name: String, uris: Set<String>) = saveAlbums(virtualAlbums + (name to (virtualAlbums[name].orEmpty() + uris)))
    fun removeFromAlbum(name: String, uris: Set<String>) = saveAlbums(virtualAlbums + (name to (virtualAlbums[name].orEmpty() - uris)))
    fun deleteAlbum(name: String) {
        saveAlbums(virtualAlbums - name)
        if ("v:$name" in pinned) togglePin("v:$name")
    }
    /** Android 10 gives a renamed file a new address, so albums follow it. */
    fun replaceInAlbums(old: String, new: String) =
        saveAlbums(virtualAlbums.mapValues { (_, uris) -> if (old in uris) uris - old + new else uris })

    fun chooseTheme(v: String) { theme = v; store.edit().putString("theme", v).apply() }
    fun sortLabel() = when (sortMode) {
        "oldest" -> "Oldest"
        "az" -> "A–Z"
        "za" -> "Z–A"
        "large" -> "Largest"
        "small" -> "Smallest"
        else -> "Recent"
    }

    fun chooseGroup(v: String) { groupMode = v; store.edit().putString("group", v).apply() }
    fun chooseSort(v: String) { sortMode = v; store.edit().putString("sort", v).apply() }
    fun chooseDynamic(v: Boolean) { dynamic = v; store.edit().putBoolean("dynamic", v).apply() }
    /** "Show excluded": deliberately not saved, so it is off again after the app restarts. */
    fun chooseShowHidden(v: Boolean) { showHidden = v }
    fun choosePhotosList(v: Boolean) { photosList = v; store.edit().putBoolean("photosList", v).apply() }
    fun chooseSquareCrop(v: Boolean) { squareCrop = v; store.edit().putBoolean("squareCrop", v).apply() }
    fun chooseAnimateGifs(v: Boolean) { animateGifs = v; store.edit().putBoolean("animateGifs", v).apply() }
    fun isExcluded(bucketId: String) = hiddenFolders.any { it.substringBefore('|') == bucketId }
    fun include(bucketId: String) {
        hiddenFolders = hiddenFolders.filterNot { it.substringBefore('|') == bucketId }.toSet()
        saveHidden()
    }
    fun hide(entry: String) { hiddenFolders = hiddenFolders + entry; saveHidden() }
    fun unhide(entry: String) { hiddenFolders = hiddenFolders - entry; saveHidden() }
    private fun saveHidden() = store.edit().putStringSet("hidden", hiddenFolders).apply()

    fun sorted(list: List<Media>) = when (sortMode) {
        "oldest" -> list.sortedBy { it.dateTaken }
        "az" -> list.sortedBy { it.name.lowercase() }
        "za" -> list.sortedByDescending { it.name.lowercase() }
        "large" -> list.sortedByDescending { it.size }
        "small" -> list.sortedBy { it.size }
        else -> list.sortedByDescending { it.dateTaken }
    }

    fun visible(m: Media): Boolean {
        val type = when {
            m.bucketName.contains("screenshot", true) -> "Screenshots"
            m.mimeType == "image/gif" -> "GIFs"
            m.name.substringAfterLast('.').lowercase() in listOf("dng", "raw", "cr2", "nef", "arw") -> "RAW"
            m.isVideo -> "Videos"
            else -> "Images"
        }
        val id = m.bucketId.toString()
        return type !in hiddenTypes && (showHidden || hiddenFolders.none { it.substringBefore('|') == id })
    }
}
