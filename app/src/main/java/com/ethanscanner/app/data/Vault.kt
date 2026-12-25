package com.ethanscanner.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.ethanscanner.app.core.SealedStream
import com.ethanscanner.app.core.VaultState
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.KeyStore
import java.security.SecureRandom
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Every scan and the list of scans is stored AES-256-GCM encrypted. The data key is itself wrapped
 * by a key that lives in the phone's Keystore and cannot be copied off the device.
 */
class Vault(context: Context, private val alias: String = "ethan_vault", folder: String = "vault") {
    private val dir = File(context.filesDir, folder).apply { mkdirs() }
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val key: SecretKeySpec by lazy(::loadKey)

    // ---- list of documents ----

    /** Throws if the list exists but cannot be read; callers must never replace it with an empty one. */
    fun loadState(): VaultState =
        if (!file(INDEX).exists()) VaultState() else json.decodeFromString(read(INDEX).decodeToString())

    fun saveState(state: VaultState) = write(INDEX, json.encodeToString(VaultState.serializer(), state).toByteArray())

    // ---- encrypted files ----

    fun write(name: String, bytes: ByteArray) {
        val c = Cipher.getInstance(GCM).apply {
            val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
            init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv)); updateAAD(name.toByteArray())
        }
        put(name, c.iv + c.doFinal(bytes))
    }

    fun read(name: String): ByteArray {
        val raw = file(name).readBytes()
        return Cipher.getInstance(GCM).run {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, raw, 0, 12)); updateAAD(name.toByteArray())
            doFinal(raw, 12, raw.size - 12)
        }
    }

    fun deletePage(id: String) = PARTS.forEach { file("$id.$it").delete() }

    private fun file(name: String): File {
        require(SAFE.matches(name)) { "Bad file name" }
        return File(dir, name)
    }

    /** Write-then-rename, so a crash leaves the old file intact. */
    private fun put(name: String, bytes: ByteArray) {
        val tmp = File(dir, "$name.tmp")
        FileOutputStream(tmp).use { it.write(bytes); it.fd.sync() }
        if (!tmp.renameTo(file(name))) throw IOException("Could not save to the vault. Is the phone full?")
    }

    private fun loadKey(): SecretKeySpec {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val wrapped = file(KEY)
        if (wrapped.exists()) {
            val outer = store.getKey(alias, null) as? SecretKey ?: throw IOException("This phone's vault key is missing. Restore from a backup.")
            val raw = wrapped.readBytes()
            return Cipher.getInstance(GCM).run {
                init(Cipher.DECRYPT_MODE, outer, GCMParameterSpec(128, raw, 0, 12)); SecretKeySpec(doFinal(raw, 12, raw.size - 12), "AES")
            }
        }
        if (file(INDEX).exists()) throw IOException("This phone's vault key is missing. Restore from a backup.")
        val outer = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
            generateKey()
        }
        val data = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val c = Cipher.getInstance(GCM).apply { init(Cipher.ENCRYPT_MODE, outer) }
        put(KEY, c.iv + c.doFinal(data))
        return SecretKeySpec(data, "AES")
    }

    // ---- backup ----

    fun backup(out: OutputStream, password: CharArray, state: VaultState) {
        ZipOutputStream(SealedStream.writer(out, password)).use { zip ->
            zip.setLevel(1) // photos are already compressed
            fun add(name: String, bytes: ByteArray) { zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry() }
            add("state.json", json.encodeToString(VaultState.serializer(), state).toByteArray())
            for (d in state.docs) for (p in d.pages) for (part in PARTS) add("${p.id}.$part", read("${p.id}.$part"))
        }
    }

    /** Adds what is missing from [current]; never changes or removes anything already on this phone. */
    fun restore(input: InputStream, password: CharArray, current: VaultState): VaultState {
        val written = mutableListOf<String>()
        try {
            val sealed = SealedStream.reader(input, password)
            val zip = ZipInputStream(sealed)
            if (zip.nextEntry?.name != "state.json") throw IOException("This is not an EthanScanner backup.")
            val saved: VaultState = json.decodeFromString(zip.readBytes().decodeToString())
            val haveDocs = current.docs.map { it.id }.toSet(); val haveCases = current.cases.map { it.id }.toSet(); val haveFolders = current.folders.map { it.id }.toSet()
            val newDocs = saved.docs.filter { it.id !in haveDocs }
            val wanted = newDocs.flatMap { d -> d.pages.flatMap { p -> PARTS.map { "${p.id}.$it" } } }.toMutableSet()
            while (true) {
                val e = zip.nextEntry ?: break
                if (!wanted.remove(e.name) || file(e.name).exists()) continue
                write(e.name, zip.readBytes()); written += e.name
            }
            val rest = ByteArray(8192); while (sealed.read(rest) != -1) Unit // checks the file is complete
            if (wanted.any { !file(it).exists() }) throw IOException("The backup is missing some pages.")
            return current.copy(docs = current.docs + newDocs, cases = current.cases + saved.cases.filter { it.id !in haveCases },
                folders = current.folders + saved.folders.filter { it.id !in haveFolders })
                .also(::saveState)
        } catch (e: Exception) {
            written.forEach { file(it).delete() }
            throw e
        }
    }

    companion object {
        const val ORIGINAL = "o"; const val FINISHED = "p"; const val THUMB = "t"
        private val PARTS = listOf(ORIGINAL, FINISHED, THUMB)
        private const val INDEX = "index.bin"
        private const val KEY = "key.bin"
        private const val GCM = "AES/GCM/NoPadding"
        private val SAFE = Regex("[a-z0-9-]{1,40}\\.[a-z]{1,3}")
    }
}
