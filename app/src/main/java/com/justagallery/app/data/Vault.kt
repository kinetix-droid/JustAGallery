package com.justagallery.app.data

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.webkit.MimeTypeMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import android.os.SystemClock
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class VaultItem(
    val id: String, val name: String, val mime: String, val video: Boolean, val size: Long,
    val date: Long, val hash: String, val iv: String, val thumbIv: String, val legacy: Boolean = false,
    /** Where the file lived before it was hidden, e.g. "DCIM/Camera" (empty for items hidden by older versions). */
    val relPath: String = "",
    /** Original DATE_MODIFIED in seconds, or 0 when unknown. */
    val modified: Long = 0L
)

/**
 * Encrypted storage inside the app's private folder. Files get random names with no extension.
 *
 * Speed: the Android Keystore is slow when it has to encrypt every chunk of a big file, so it only protects a
 * random 256-bit data key (unwrapped once per launch). The files themselves are encrypted in-process with
 * that key, which is fast. Uninstalling the app deletes both the files and the Keystore key.
 */
object Vault {
    private const val ALIAS = "justagallery_vault_key"
    private const val MODE = "AES/CTR/NoPadding"
    private const val BUFFER = 64 * 1024
    private var cachedKey: SecretKeySpec? = null

    private fun dir(c: Context) = File(c.filesDir, "private_vault").apply { mkdirs() }
    private fun randomBytes(n: Int) = ByteArray(n).also { SecureRandom().nextBytes(it) }
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private fun unhex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    private fun sha(text: String) = hex(MessageDigest.getInstance("SHA-256").digest(text.toByteArray()))

    /** Deliberately slow, so guessing a short PIN from a copied settings file costs real time. */
    private fun pinHash(pin: String, salt: String) = "v2:" + hex(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1")
        .generateSecret(PBEKeySpec(pin.toCharArray(), salt.toByteArray(), 120_000, 256)).encoded)

    private object Sink : OutputStream() {
        override fun write(b: Int) {}
        override fun write(b: ByteArray, off: Int, len: Int) {}
    }

    // ---- keys ----
    private fun keystoreKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_CTR)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build()
        )
        return generator.generateKey()
    }

    private fun keystoreCipher(mode: Int, iv: ByteArray?) = Cipher.getInstance(MODE).apply {
        if (iv == null) init(mode, keystoreKey()) else init(mode, keystoreKey(), IvParameterSpec(iv))
    }

    @Synchronized
    private fun dataKey(c: Context): SecretKeySpec {
        cachedKey?.let { return it }
        val file = File(dir(c), "dk")
        val bytes = if (file.exists()) {
            val raw = file.readBytes()
            keystoreCipher(Cipher.DECRYPT_MODE, raw.copyOfRange(0, 16)).doFinal(raw, 16, raw.size - 16)
        } else {
            val fresh = randomBytes(32)
            val cipher = keystoreCipher(Cipher.ENCRYPT_MODE, null)
            // Written to a temporary file and renamed, so a crash half way never leaves a broken key that locks the Vault for good
            val tmp = File(dir(c), "dk.tmp")
            tmp.writeBytes(cipher.iv + cipher.doFinal(fresh))
            check(tmp.renameTo(file))
            fresh
        }
        return SecretKeySpec(bytes, "AES").also { cachedKey = it }
    }

    /** [legacy] items were made by v8 and are still encrypted by the Keystore key directly. */
    private fun cipherFor(c: Context, mode: Int, iv: ByteArray, legacy: Boolean = false): Cipher =
        if (legacy) keystoreCipher(mode, iv)
        else Cipher.getInstance(MODE).apply { init(mode, dataKey(c), IvParameterSpec(iv)) }

    // ---- settings file (PIN hash and item list) ----
    @Synchronized
    private fun readMeta(c: Context): JSONObject {
        val file = File(dir(c), "meta2")
        if (file.exists()) {
            val raw = file.readBytes()
            return JSONObject(String(cipherFor(c, Cipher.DECRYPT_MODE, raw.copyOfRange(0, 16)).doFinal(raw, 16, raw.size - 16)))
        }
        val old = File(dir(c), "meta")
        if (!old.exists()) return JSONObject()
        // A Vault made by v8: keep every item readable, and flag it so it uses the old key
        val raw = old.readBytes()
        val json = JSONObject(String(keystoreCipher(Cipher.DECRYPT_MODE, raw.copyOfRange(0, 16)).doFinal(raw, 16, raw.size - 16)))
        json.optJSONArray("items")?.let { for (i in 0 until it.length()) it.getJSONObject(i).put("legacy", true) }
        writeMeta(c, json)
        old.delete()
        return json
    }

    @Synchronized
    private fun writeMeta(c: Context, json: JSONObject) {
        val iv = randomBytes(16)
        val tmp = File(dir(c), "meta2.tmp")
        tmp.writeBytes(iv + cipherFor(c, Cipher.ENCRYPT_MODE, iv).doFinal(json.toString().toByteArray()))
        check(tmp.renameTo(File(dir(c), "meta2")))
    }

    fun isSetUp(c: Context) = runCatching { readMeta(c).has("hash") }.getOrDefault(false)
    fun pinLength(c: Context) = runCatching { readMeta(c).optInt("len") }.getOrDefault(0)

    @Synchronized
    fun setPin(c: Context, pin: String) {
        val salt = hex(randomBytes(16))
        val meta = runCatching { readMeta(c) }.getOrDefault(JSONObject())
        meta.put("salt", salt).put("hash", pinHash(pin, salt)).put("len", pin.length).put("fails", 0).put("lockFor", 0L)
        meta.remove("decoyHash") // a decoy PIN must match the length of the real one, so a new PIN clears it
        meta.remove("decoySalt")
        if (!meta.has("items")) meta.put("items", JSONArray())
        writeMeta(c, meta)
    }

    /** 0 = correct, -1 = wrong, -2 = the decoy PIN (show an empty Vault), -3 = wiped after too many wrong PINs, above 0 = locked for that many seconds. */
    @Synchronized
    fun checkPin(c: Context, pin: String): Int {
        val meta = readMeta(c)
        // Time since boot, so changing the phone's clock does not end a lockout
        val now = SystemClock.elapsedRealtime()
        val wait = meta.optLong("lockFor")
        if (wait > 0) {
            var from = meta.optLong("lockAt")
            if (now < from) { from = now; writeMeta(c, meta.put("lockAt", now)) } // the phone restarted
            val left = from + wait - now
            if (left > 0) return (left / 1000 + 1).toInt()
        }
        val salt = meta.getString("salt")
        val stored = meta.getString("hash")
        val slow = stored.startsWith("v2:")
        if ((if (slow) pinHash(pin, salt) else sha(salt + pin)) == stored) {
            if (!slow) meta.put("hash", pinHash(pin, salt)) // upgrade an older Vault on its first unlock
            writeMeta(c, meta.put("fails", 0).put("lockFor", 0L))
            return 0
        }
        if (meta.has("decoyHash") && pinHash(pin, meta.optString("decoySalt")) == meta.optString("decoyHash")) {
            writeMeta(c, meta.put("fails", 0).put("lockFor", 0L))
            return -2
        }
        val fails = meta.optInt("fails") + 1
        meta.put("fails", fails)
        if (meta.optBoolean("wipe") && fails >= 10) {
            reset(c) // self-destruct: the files and the Keystore key are gone
            return -3
        }
        if (fails >= 5) meta.put("lockAt", now).put("lockFor", 30_000L * (fails - 4))
        writeMeta(c, meta)
        return -1
    }

    // ---- v1.2: decoy PIN, self-destruct, backup status ----
    class Security(val decoy: Boolean, val wipe: Boolean, val backupAt: Long, val backupCount: Int, val fails: Int)

    @Synchronized
    fun security(c: Context): Security = runCatching {
        val m = readMeta(c)
        Security(m.has("decoyHash"), m.optBoolean("wipe"), m.optLong("backupAt"), m.optInt("backupCount"), m.optInt("fails"))
    }.getOrDefault(Security(false, false, 0L, 0, 0))

    @Synchronized
    fun setWipe(c: Context, on: Boolean) { writeMeta(c, readMeta(c).put("wipe", on)) }

    /** Sets (or with null removes) the decoy PIN. It must be as long as the real PIN and different from it. */
    @Synchronized
    fun setDecoyPin(c: Context, pin: String?): Boolean {
        val meta = readMeta(c)
        if (pin == null) {
            meta.remove("decoyHash")
            meta.remove("decoySalt")
        } else {
            if (pin.length != meta.optInt("len")) return false
            val stored = meta.optString("hash")
            val same = if (stored.startsWith("v2:")) pinHash(pin, meta.optString("salt")) == stored else sha(meta.optString("salt") + pin) == stored
            if (same) return false
            val salt = hex(randomBytes(16))
            meta.put("decoySalt", salt).put("decoyHash", pinHash(pin, salt))
        }
        writeMeta(c, meta)
        return true
    }

    @Synchronized
    fun recordBackup(c: Context, count: Int) {
        writeMeta(c, readMeta(c).put("backupAt", System.currentTimeMillis()).put("backupCount", count))
    }

    /** Stores a front-camera photo, encrypted like every other Vault item. */
    suspend fun addIntruder(c: Context, jpeg: ByteArray, time: Long): VaultItem? = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val file = File(dir(c), id)
        val thumbFile = File(dir(c), "$id.t")
        try {
            val iv = randomBytes(16)
            CipherOutputStream(BufferedOutputStream(file.outputStream(), BUFFER), cipherFor(c, Cipher.ENCRYPT_MODE, iv)).use { it.write(jpeg) }
            val thumbIv = runCatching {
                val full = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
                val scale = 360f / maxOf(full.width, full.height)
                val small = if (scale >= 1f) full else Bitmap.createScaledBitmap(full, (full.width * scale).toInt().coerceAtLeast(1), (full.height * scale).toInt().coerceAtLeast(1), true)
                val bytes = ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 75, it) }.toByteArray()
                val tiv = randomBytes(16)
                thumbFile.writeBytes(cipherFor(c, Cipher.ENCRYPT_MODE, tiv).doFinal(bytes))
                hex(tiv)
            }.getOrDefault("")
            val name = "Intruder_" + java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date(time)) + ".jpg"
            val item = VaultItem(id, name, "image/jpeg", false, jpeg.size.toLong(), time,
                hex(MessageDigest.getInstance("SHA-256").digest(jpeg)), hex(iv), thumbIv)
            saveItems(c, items(c) + item)
            item
        } catch (e: Throwable) {
            file.delete()
            thumbFile.delete()
            if (e is CancellationException) throw e
            null
        }
    }

    @Synchronized
    fun items(c: Context): List<VaultItem> {
        val array = readMeta(c).optJSONArray("items") ?: return emptyList()
        return List(array.length()) { i ->
            val o = array.getJSONObject(i)
            VaultItem(o.getString("id"), o.getString("name"), o.getString("mime"), o.getBoolean("video"),
                o.getLong("size"), o.getLong("date"), o.getString("hash"), o.getString("iv"),
                o.optString("thumbIv"), o.optBoolean("legacy"), o.optString("rel"), o.optLong("mod"))
        }
    }

    @Synchronized
    private fun saveItems(c: Context, list: List<VaultItem>) {
        val array = JSONArray()
        list.forEach {
            array.put(JSONObject().put("id", it.id).put("name", it.name).put("mime", it.mime).put("video", it.video)
                .put("size", it.size).put("date", it.date).put("hash", it.hash).put("iv", it.iv)
                .put("thumbIv", it.thumbIv).put("legacy", it.legacy).put("rel", it.relPath).put("mod", it.modified))
        }
        writeMeta(c, readMeta(c).put("items", array))
    }

    // ---- streaming ----
    /** Copies in 64 KB steps and stops at once if the calling coroutine is cancelled (for example when you press Back). */
    private suspend fun pump(input: InputStream, output: OutputStream, onChunk: (ByteArray, Int) -> Unit = { _, _ -> }): Long {
        val buffer = ByteArray(BUFFER)
        var total = 0L
        while (true) {
            currentCoroutineContext().ensureActive()
            val n = input.read(buffer)
            if (n < 0) break
            output.write(buffer, 0, n)
            onChunk(buffer, n)
            total += n
        }
        return total
    }

    private fun decryptStream(c: Context, file: File, iv: String, legacy: Boolean) = CipherInputStream(
        BufferedInputStream(file.inputStream(), BUFFER), cipherFor(c, Cipher.DECRYPT_MODE, unhex(iv), legacy))

    private suspend fun digestOf(c: Context, file: File, iv: String, legacy: Boolean): String {
        val digest = MessageDigest.getInstance("SHA-256")
        decryptStream(c, file, iv, legacy).use { pump(it, Sink) { b, n -> digest.update(b, 0, n) } }
        return hex(digest.digest())
    }

    /** Encrypts a copy, proves it decrypts to identical bytes, and only then records it. Null means nothing was kept. */
    suspend fun add(c: Context, m: Media): VaultItem? = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val file = File(dir(c), id)
        val thumbFile = File(dir(c), "$id.t")
        try {
            val uri = Uri.parse(m.uri)
            val iv = randomBytes(16)
            val digest = MessageDigest.getInstance("SHA-256")
            val written = BufferedInputStream(checkNotNull(c.contentResolver.openInputStream(originalUri(c, uri))), BUFFER).use { input ->
                CipherOutputStream(BufferedOutputStream(file.outputStream(), BUFFER), cipherFor(c, Cipher.ENCRYPT_MODE, iv)).use { out ->
                    pump(input, out) { b, n -> digest.update(b, 0, n) }
                }
            }
            val hash = hex(digest.digest())
            check(written > 0 && file.length() == written)
            check(digestOf(c, file, hex(iv), false) == hash)
            val item = VaultItem(id, m.name, m.mimeType, m.isVideo, written, m.dateTaken, hash, hex(iv),
                writeThumb(c, uri, m.isVideo, thumbFile), false, relativeDir(m.path), dateModified(c, uri))
            saveItems(c, items(c) + item)
            item
        } catch (e: Throwable) {
            file.delete()
            thumbFile.delete()
            if (e is CancellationException) throw e
            null
        }
    }

    private fun writeThumb(c: Context, uri: Uri, video: Boolean, out: File): String = runCatching {
        val bitmap = thumbBitmap(c, uri, video) ?: return ""
        val bytes = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 75, it) }.toByteArray()
        val iv = randomBytes(16)
        out.writeBytes(cipherFor(c, Cipher.ENCRYPT_MODE, iv).doFinal(bytes))
        hex(iv)
    }.getOrDefault("")

    private fun thumbBitmap(c: Context, uri: Uri, video: Boolean): Bitmap? {
        if (video) {
            val retriever = MediaMetadataRetriever()
            return try {
                retriever.setDataSource(c, uri)
                retriever.getFrameAtTime(0)?.let {
                    val scale = 360f / maxOf(it.width, it.height)
                    if (scale >= 1f) it else Bitmap.createScaledBitmap(it, (it.width * scale).toInt().coerceAtLeast(1), (it.height * scale).toInt().coerceAtLeast(1), true)
                }
            } finally {
                retriever.release()
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        c.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 360) sample *= 2
        return c.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    }

    fun thumb(c: Context, item: VaultItem): Bitmap? {
        if (item.thumbIv.isEmpty()) return null
        return runCatching {
            val bytes = cipherFor(c, Cipher.DECRYPT_MODE, unhex(item.thumbIv), item.legacy)
                .doFinal(File(dir(c), "${item.id}.t").readBytes())
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }.getOrNull()
    }

    /** Decrypts to a temporary file in the app cache for viewing. Stops quickly if cancelled. Cleared when the Vault closes. */
    suspend fun openTemp(c: Context, item: VaultItem): File = withContext(Dispatchers.IO) {
        val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(item.mime) ?: if (item.video) "mp4" else "jpg"
        val folder = File(c.cacheDir, "vault_view").apply { mkdirs() }
        val out = File(folder, "${item.id}.$ext")
        if (!out.exists()) {
            val part = File(folder, "${item.id}.part")
            try {
                decryptStream(c, File(dir(c), item.id), item.iv, item.legacy).use { input ->
                    BufferedOutputStream(part.outputStream(), BUFFER).use { pump(input, it) }
                }
                check(part.renameTo(out))
            } catch (e: Throwable) {
                part.delete()
                throw e
            }
        }
        out
    }

    fun clearTemp(c: Context) { File(c.cacheDir, "vault_view").deleteRecursively() }

    private fun dateModified(c: Context, uri: Uri): Long = runCatching {
        c.contentResolver.query(uri, arrayOf("date_modified"), null, null, null)?.use { if (it.moveToFirst()) it.getLong(0) else 0L }
    }.getOrNull() ?: 0L

    /**
     * Decrypts back into the folder the file came from, with its original name and timestamps, checks size and
     * contents, then removes the item from the Vault. If Android refuses the original folder (some folders cannot
     * hold photos on Android 10+) it falls back to Pictures/Restored. Returns null on success, otherwise the reason
     * it failed (nothing is removed in that case).
     */
    suspend fun restore(c: Context, item: VaultItem): String? = withContext(Dispatchers.IO) {
        val resolver = c.contentResolver
        val base = if (item.video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val fallback = (if (item.video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES) + "/Restored"
        val wanted = item.relPath.ifEmpty { fallback }

        fun insert(dir: String): Uri? = runCatching {
            val values = ContentValues().apply {
                put("_display_name", item.name)
                put("mime_type", item.mime)
                if (item.date > 0) put("datetaken", item.date)
                if (Build.VERSION.SDK_INT >= 29) {
                    put("relative_path", dir)
                    put("is_pending", 1)
                } else {
                    val target = File(Environment.getExternalStorageDirectory(), dir).apply { mkdirs() }
                    put("_data", File(target, item.name).path)
                }
            }
            resolver.insert(base, values)
        }.getOrNull()

        val out = insert(wanted) ?: insert(fallback) ?: return@withContext "Android would not create the file"
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val written = decryptStream(c, File(dir(c), item.id), item.iv, item.legacy).use { input ->
                BufferedOutputStream(checkNotNull(resolver.openOutputStream(out)), BUFFER).use { stream ->
                    pump(input, stream) { b, n -> digest.update(b, 0, n) }
                }
            }
            val done = ContentValues().apply {
                if (Build.VERSION.SDK_INT >= 29) put("is_pending", 0)
                if (item.modified > 0) put("date_modified", item.modified)
            }
            // The timestamp is best effort: some Android versions ignore it, which never blocks the restore
            if (done.size() > 0) runCatching { resolver.update(out, done, null, null) }
                .onFailure { if (Build.VERSION.SDK_INT >= 29) resolver.update(out, ContentValues().apply { put("is_pending", 0) }, null, null) }
            val stored = resolver.openAssetFileDescriptor(out, "r")?.use { it.length } ?: -1L
            check(written > 0 && written == item.size) { "the restored size was wrong" }
            check(stored < 0 || stored == item.size) { "the saved file has the wrong size" }
            check(hex(digest.digest()) == item.hash) { "the contents did not match" }
            if (Build.VERSION.SDK_INT < 29) {
                resolver.query(out, arrayOf("_data"), null, null, null)?.use {
                    if (it.moveToFirst()) {
                        val file = File(it.getString(0))
                        if (item.modified > 0) file.setLastModified(item.modified * 1000)
                        MediaScannerConnection.scanFile(c, arrayOf(file.path), arrayOf(item.mime), null)
                    }
                }
            }
            removeMany(c, listOf(item))
            null
        } catch (e: Throwable) {
            resolver.delete(out, null, null)
            if (e is CancellationException) throw e
            e.message ?: e.javaClass.simpleName
        }
    }

    // ---- encrypted backup (.jgv) ----
    // Layout: "JGV1" | kdf id (1) | iterations (4) | salt (16) | iv (16) | AES-256-CTR body | HMAC-SHA256 (32).
    // The body is: item count, then for each item a JSON header, its byte length and its plain bytes.
    // Keys come from the password with PBKDF2 (64 bytes: 32 for encryption, 32 for the MAC). The MAC covers the
    // whole file and is checked before anything is decrypted, so a wrong password or a damaged file is caught early.
    private const val MAGIC = "JGV1"
    private const val MAC_LEN = 32

    private fun backupKeys(password: CharArray, salt: ByteArray, kdf: Int, iterations: Int): Pair<SecretKeySpec, SecretKeySpec> {
        val name = if (kdf == 1) "PBKDF2WithHmacSHA256" else "PBKDF2WithHmacSHA1"
        val bytes = SecretKeyFactory.getInstance(name).generateSecret(PBEKeySpec(password, salt, iterations, 512)).encoded
        return SecretKeySpec(bytes.copyOfRange(0, 32), "AES") to SecretKeySpec(bytes.copyOfRange(32, 64), "HmacSHA256")
    }

    /** Reads at most [limit] bytes and never closes the stream underneath. */
    private class Bounded(private val src: InputStream, private var left: Long) : InputStream() {
        override fun read(): Int {
            if (left <= 0) return -1
            val b = src.read()
            if (b >= 0) left--
            return b
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (left <= 0) return -1
            val n = src.read(b, off, minOf(len.toLong(), left).toInt())
            if (n > 0) left -= n
            return n
        }
        override fun close() {}
    }

    /**
     * Writes Vault items into [out] as one password-protected file. With [only] (item ids) just those items are
     * exported; with null, every item. Returns how many items were saved.
     */
    suspend fun exportBackup(c: Context, out: OutputStream, password: CharArray, only: Set<String>? = null): Int = withContext(Dispatchers.IO) {
        val list = items(c).let { all -> if (only == null) all else all.filter { it.id in only } }
        val salt = randomBytes(16)
        val iv = randomBytes(16)
        val kdf = if (Build.VERSION.SDK_INT >= 26) 1 else 0
        val iterations = if (kdf == 1) 150_000 else 100_000
        val (encKey, macKey) = backupKeys(password, salt, kdf, iterations)
        val mac = Mac.getInstance("HmacSHA256").apply { init(macKey) }
        val header = ByteArrayOutputStream().also { h ->
            DataOutputStream(h).apply { write(MAGIC.toByteArray()); writeByte(kdf); writeInt(iterations); write(salt); write(iv) }
        }.toByteArray()
        mac.update(header)
        val raw = BufferedOutputStream(out, BUFFER)
        raw.write(header)
        val tapped = object : OutputStream() {
            override fun write(b: Int) { mac.update(b.toByte()); raw.write(b) }
            override fun write(b: ByteArray, off: Int, len: Int) { mac.update(b, off, len); raw.write(b, off, len) }
            override fun close() {} // the MAC is still to be written after the cipher finishes
        }
        val cipher = Cipher.getInstance(MODE).apply { init(Cipher.ENCRYPT_MODE, encKey, IvParameterSpec(iv)) }
        val body = DataOutputStream(CipherOutputStream(tapped, cipher))
        body.writeInt(list.size)
        for (item in list) {
            currentCoroutineContext().ensureActive()
            body.writeUTF(JSONObject().put("name", item.name).put("mime", item.mime).put("video", item.video)
                .put("date", item.date).put("hash", item.hash).put("rel", item.relPath).put("mod", item.modified).toString())
            body.writeLong(item.size)
            val copied = decryptStream(c, File(dir(c), item.id), item.iv, item.legacy).use { pump(it, body) }
            check(copied == item.size) { "an item could not be read back" }
        }
        body.close()
        raw.write(mac.doFinal())
        raw.flush()
        list.size
    }

    class ImportResult(val added: Int, val skipped: Int)

    /**
     * Reads a .jgv file. Items already in the Vault (same content) are skipped. A failure is thrown as an
     * [IllegalStateException] whose message is safe to show to the person.
     */
    suspend fun importBackup(c: Context, input: InputStream, password: CharArray): ImportResult = withContext(Dispatchers.IO) {
        val temp = File(c.cacheDir, "vault_import.jgv")
        val made = mutableListOf<VaultItem>()
        try {
            temp.outputStream().use { o -> input.use { pump(it, o) } }
            val total = temp.length()
            val headerLen = 4 + 1 + 4 + 16 + 16
            if (total < headerLen + MAC_LEN) error("This is not a JustAGallery backup")
            val head = DataInputStream(temp.inputStream())
            var kdf = 0
            var iterations = 0
            val salt = ByteArray(16)
            val iv = ByteArray(16)
            head.use {
                val magic = ByteArray(4).also { b -> it.readFully(b) }
                if (String(magic) != MAGIC) error("This is not a JustAGallery backup")
                kdf = it.readUnsignedByte()
                iterations = it.readInt()
                if (kdf !in 0..1 || iterations !in 10_000..2_000_000) error("This backup is damaged")
                it.readFully(salt)
                it.readFully(iv)
            }
            val (encKey, macKey) = backupKeys(password, salt, kdf, iterations)
            val mac = Mac.getInstance("HmacSHA256").apply { init(macKey) }
            val bodyLen = total - headerLen - MAC_LEN
            temp.inputStream().buffered(BUFFER).use { stream ->
                val buffer = ByteArray(BUFFER)
                var left = total - MAC_LEN
                while (left > 0) {
                    currentCoroutineContext().ensureActive()
                    val n = stream.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
                    if (n < 0) error("This backup is damaged")
                    mac.update(buffer, 0, n)
                    left -= n
                }
                val stored = ByteArray(MAC_LEN)
                DataInputStream(stream).readFully(stored)
                if (!MessageDigest.isEqual(stored, mac.doFinal())) error("Wrong password, or the backup is damaged")
            }
            val cipher = Cipher.getInstance(MODE).apply { init(Cipher.DECRYPT_MODE, encKey, IvParameterSpec(iv)) }
            val existing = items(c).map { it.hash }.toMutableSet()
            var skipped = 0
            temp.inputStream().let { raw ->
                raw.skip(headerLen.toLong())
                DataInputStream(CipherInputStream(BufferedInputStream(Bounded(raw, bodyLen), BUFFER), cipher))
            }.use { body ->
                repeat(body.readInt()) {
                    currentCoroutineContext().ensureActive()
                    val json = JSONObject(body.readUTF())
                    val size = body.readLong()
                    val hash = json.getString("hash")
                    if (hash in existing) {
                        pump(Bounded(body, size), Sink)
                        skipped++
                        return@repeat
                    }
                    val id = UUID.randomUUID().toString()
                    val file = File(dir(c), id)
                    val newIv = randomBytes(16)
                    val digest = MessageDigest.getInstance("SHA-256")
                    try {
                        val written = CipherOutputStream(BufferedOutputStream(file.outputStream(), BUFFER),
                            cipherFor(c, Cipher.ENCRYPT_MODE, newIv)).use { out ->
                            pump(Bounded(body, size), out) { b, n -> digest.update(b, 0, n) }
                        }
                        check(written == size && hex(digest.digest()) == hash) { "This backup is damaged" }
                    } catch (e: Throwable) {
                        file.delete()
                        throw e
                    }
                    var item = VaultItem(id, json.getString("name"), json.getString("mime"), json.getBoolean("video"), size,
                        json.getLong("date"), hash, hex(newIv), "", false, json.optString("rel"), json.optLong("mod"))
                    // Recorded at once, so a failure further on deletes this file too instead of leaving it behind
                    made += item
                    existing += hash
                    // A missing thumbnail never fails an import: the item simply shows a blank tile
                    val thumbIv = runCatching {
                        val tmp = openTemp(c, item)
                        try { writeThumb(c, Uri.fromFile(tmp), item.video, File(dir(c), "$id.t")) } finally { tmp.delete() }
                    }.getOrElse { if (it is CancellationException) throw it else "" }
                    item = VaultItem(id, item.name, item.mime, item.video, size, item.date, hash, item.iv, thumbIv, false,
                        item.relPath, item.modified)
                    made[made.lastIndex] = item
                }
            }
            if (made.isNotEmpty()) saveItems(c, items(c) + made)
            ImportResult(made.size, skipped)
        } catch (e: Throwable) {
            made.forEach { File(dir(c), it.id).delete(); File(dir(c), "${it.id}.t").delete() }
            if (e is CancellationException) throw e
            throw if (e is IllegalStateException) e else IllegalStateException("Could not read this backup (${e.javaClass.simpleName})")
        } finally {
            temp.delete()
        }
    }

    suspend fun removeMany(c: Context, list: List<VaultItem>) = withContext(Dispatchers.IO) {
        val ids = list.map { it.id }.toSet()
        list.forEach {
            File(dir(c), it.id).delete()
            File(dir(c), "${it.id}.t").delete()
        }
        saveItems(c, items(c).filter { it.id !in ids })
    }

    /** Forgot PIN: deletes everything in the Vault and its key. */
    @Synchronized
    fun reset(c: Context) {
        dir(c).deleteRecursively()
        clearTemp(c)
        cachedKey = null
        runCatching { KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(ALIAS) }
    }
}

/** "/storage/emulated/0/DCIM/Camera/IMG.jpg" -> "DCIM/Camera". Empty when the path is not on primary storage. */
fun relativeDir(path: String): String =
    Regex("""^(?:/storage/emulated/\d+|/sdcard|/mnt/sdcard)/(.+)/[^/]+$""").find(path)?.groupValues?.get(1).orEmpty()
