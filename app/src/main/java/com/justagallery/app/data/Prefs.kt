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
    /** Theme Mode: "system" (follows the phone, dark side is Dark), "light", "dark" or "oled" (true black). */
    var theme by mutableStateOf("system")
        private set
    /** True OLED mode: pure black canvas. Derived from [theme] so the two can never disagree. */
    val oled: Boolean get() = theme == "oled"
    /** Surface Style of floating chrome: "solid", "frost" (Frosted Glass, default) or "liquid" (Liquid Glass). */
    var glassStyle by mutableStateOf("frost")
        private set
    /** The "On this day" memories row above Photos. */
    var memories by mutableStateOf(true)
        private set
    /** The day (see dayStamp) on which the memories row was dismissed; it returns the next day. */
    var memoriesDismissed by mutableIntStateOf(0)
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
    /** Days an item stays in the Bin before it is deleted for good: 0 (never), 15, 30 or 90. */
    var binDays by mutableIntStateOf(30)
        private set
    var showWhatsApp by mutableStateOf(false)
        private set
    /** WhatsApp package name to the folder the user granted (Android 11 and newer). */
    var waTrees by mutableStateOf(emptyMap<String, String>())
        private set
    var groupBursts by mutableStateOf(true)
        private set
    /** Burst group to the frame the user picked as its best shot. */
    var burstBest by mutableStateOf(emptyMap<String, String>())
        private set
    var vaultFlipLock by mutableStateOf(false)
        private set
    var vaultShakeLock by mutableStateOf(false)
        private set
    var vaultLockOnMinimize by mutableStateOf(true)
        private set
    /** Wrong PIN attempts before the Vault takes an Intruder Selfie: 0 (off), 2 or 3. */
    var vaultIntruder by mutableIntStateOf(0)
        private set
    /** Album name to item addresses. Nothing on disk is copied. */
    var virtualAlbums by mutableStateOf(emptyMap<String, Set<String>>())
        private set

    fun init(context: Context) {
        store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        columns = store.getInt("columns", 2)
        listView = store.getBoolean("list", false)
        seconds = store.getInt("seconds", 5)
        hiddenTypes = store.getStringSet("types", emptySet()).orEmpty().toSet()
        groupMode = store.getString("group", "month") ?: "month"
        sortMode = store.getString("sort", "newest") ?: "newest"
        dynamic = store.getBoolean("dynamic", false)
        theme = store.getString("theme", "system") ?: "system"
        // v2.1 kept "Pure black" as a separate switch; v2.2 folds it into Theme Mode
        if (theme == "dark" && store.getBoolean("oled", false)) {
            theme = "oled"
            store.edit().putString("theme", theme).remove("oled").apply()
        }
        if (theme !in listOf("system", "light", "dark", "oled")) theme = "system"
        glassStyle = store.getString("glassStyle", "frost") ?: "frost"
        if (glassStyle !in listOf("solid", "frost", "liquid")) glassStyle = "frost"
        chips = store.getBoolean("chips", true)
        memories = store.getBoolean("memories", true)
        memoriesDismissed = store.getInt("memoriesDismissed", 0)
        pinned = store.getStringSet("pinned", emptySet()).orEmpty().toSet()
        showVaultCard = store.getBoolean("showVaultCard", true)
        showBinCard = store.getBoolean("showBinCard", true)
        vaultFingerprint = store.getBoolean("vaultFingerprint", false)
        haptics = store.getBoolean("uiHaptics", true)
        binDays = store.getInt("binDays", 30)
        showWhatsApp = store.getBoolean("showWhatsApp", false)
        groupBursts = store.getBoolean("groupBursts", true)
        vaultFlipLock = store.getBoolean("vaultFlipLock", false)
        vaultShakeLock = store.getBoolean("vaultShakeLock", false)
        vaultLockOnMinimize = store.getBoolean("vaultLockOnMinimize", true)
        vaultIntruder = store.getInt("vaultIntruder", 0)
        waTrees = readMap("waTrees")
        burstBest = readMap("burstBest")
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
        hiddenFolders = store.getStringSet("hidden", emptySet()).orEmpty().toSet()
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
    fun chooseMemories(v: Boolean) { memories = v; store.edit().putBoolean("memories", v).apply() }
    fun dismissMemories(day: Int) { memoriesDismissed = day; store.edit().putInt("memoriesDismissed", day).apply() }
    fun chooseChips(v: Boolean) { chips = v; store.edit().putBoolean("chips", v).apply() }
    fun chooseGlassStyle(v: String) { glassStyle = v; store.edit().putString("glassStyle", v).apply() }
    fun togglePin(id: String) {
        pinned = if (id in pinned) pinned - id else pinned + id
        store.edit().putStringSet("pinned", pinned).apply()
    }

    fun chooseShowVaultCard(v: Boolean) { showVaultCard = v; store.edit().putBoolean("showVaultCard", v).apply() }
    fun chooseShowBinCard(v: Boolean) { showBinCard = v; store.edit().putBoolean("showBinCard", v).apply() }
    fun chooseVaultFingerprint(v: Boolean) { vaultFingerprint = v; store.edit().putBoolean("vaultFingerprint", v).apply() }
    private fun readMap(key: String): Map<String, String> = runCatching {
        val json = org.json.JSONObject(store.getString(key, "{}") ?: "{}")
        json.keys().asSequence().associateWith { json.getString(it) }
    }.getOrDefault(emptyMap())
    private fun writeMap(key: String, value: Map<String, String>) {
        val json = org.json.JSONObject()
        value.forEach { (k, v) -> json.put(k, v) }
        store.edit().putString(key, json.toString()).apply()
    }
    fun chooseBinDays(v: Int) { binDays = v; store.edit().putInt("binDays", v).apply() }
    fun chooseShowWhatsApp(v: Boolean) { showWhatsApp = v; store.edit().putBoolean("showWhatsApp", v).apply() }
    fun setWaTree(pkg: String, uri: String?) {
        waTrees = if (uri == null) waTrees - pkg else waTrees + (pkg to uri)
        writeMap("waTrees", waTrees)
    }
    fun chooseGroupBursts(v: Boolean) { groupBursts = v; store.edit().putBoolean("groupBursts", v).apply() }
    fun chooseBurstBest(group: String, uri: String) { burstBest = burstBest + (group to uri); writeMap("burstBest", burstBest) }
    fun chooseVaultFlipLock(v: Boolean) { vaultFlipLock = v; store.edit().putBoolean("vaultFlipLock", v).apply() }
    fun chooseVaultShakeLock(v: Boolean) { vaultShakeLock = v; store.edit().putBoolean("vaultShakeLock", v).apply() }
    fun chooseVaultLockOnMinimize(v: Boolean) { vaultLockOnMinimize = v; store.edit().putBoolean("vaultLockOnMinimize", v).apply() }
    fun chooseVaultIntruder(v: Int) { vaultIntruder = v; store.edit().putInt("vaultIntruder", v).apply() }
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
