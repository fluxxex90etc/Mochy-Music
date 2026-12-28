// MornyeStore.kt
// Registry fetch, .sflx install (sha256-verified), installed state.
// Based on Mochy Music (GPL-3.0); original credits stay in About.

package com.mochyy.mochymusic.mornye

import android.content.Context
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/** Blocking store; call from Dispatchers.IO. */
class MornyeStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("mornye_extensions", Context.MODE_PRIVATE)
    private val rootDir = File(appContext.filesDir, "mornye-extensions")

    fun registryUrl(): String =
        prefs.getString("registry_url", MornyeDefaultRegistryUrl) ?: MornyeDefaultRegistryUrl

    fun setRegistryUrl(url: String) {
        prefs.edit().putString("registry_url", url.trim()).apply()
    }

    fun fetchRegistry(url: String): List<MornyeRegistryEntry> {
        val body = httpGetText(url)
        return parseMornyeRegistry(body)
    }

    fun installed(): List<MornyeInstalled> {
        val dirs = rootDir.listFiles()?.filter { it.isDirectory } ?: return emptyList()
        return dirs.mapNotNull { dir ->
            runCatching {
                val manifest = File(dir, "manifest.json").readText()
                val meta = File(dir, "fluxetune-meta.json")
                    .takeIf { it.exists() }?.let { JSONObject(it.readText()) }
                val category = meta?.optString("category")?.ifBlank { "download" } ?: "download"
                val parsed = parseMornyeManifest(manifest, category, isEnabled(dir.name))
                // The directory name is the registry id; trust it over the manifest name.
                parsed.copy(id = dir.name)
            }.getOrNull()
        }.sortedBy { it.displayName.lowercase() }
    }

    fun extensionDir(id: String): File = File(rootDir, sanitizeId(id))

    fun isEnabled(id: String): Boolean = prefs.getBoolean("enabled_$id", true)

    fun setEnabled(id: String, enabled: Boolean) {
        prefs.edit().putBoolean("enabled_$id", enabled).apply()
    }

    fun remove(id: String) {
        extensionDir(id).deleteRecursively()
        prefs.edit().remove("enabled_$id").apply()
    }

    /** Downloads the .sflx, verifies sha256 from the registry, unzips manifest + index.js. */
    fun install(entry: MornyeRegistryEntry): MornyeInstalled {
        require(entry.downloadUrl.isNotBlank()) { "URL download kosong untuk ${entry.id}" }
        val bytes = httpGetBytes(entry.downloadUrl)
        if (entry.sha256.isNotBlank()) {
            val actual = MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { "%02x".format(it) }
            require(actual.equals(entry.sha256, ignoreCase = true)) {
                "SHA-256 tidak cocok untuk ${entry.displayName} (registry: ${entry.sha256.take(12)}…, file: ${actual.take(12)}…). Install dibatalkan."
            }
        }
        val dir = extensionDir(entry.id)
        val tmp = File(rootDir, sanitizeId(entry.id) + ".tmp")
        tmp.deleteRecursively()
        tmp.mkdirs()
        var sawManifest = false
        var sawIndex = false
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var zipEntry = zip.nextEntry
            while (zipEntry != null) {
                // Only flat, known files; never trust paths inside the zip.
                val name = File(zipEntry.name).name
                if (!zipEntry.isDirectory && name in ALLOWED_FILES) {
                    File(tmp, name).outputStream().use { out -> zip.copyTo(out) }
                    if (name == "manifest.json") sawManifest = true
                    if (name == "index.js") sawIndex = true
                }
                zip.closeEntry()
                zipEntry = zip.nextEntry
            }
        }
        require(sawManifest && sawIndex) {
            "Paket ${entry.displayName} tidak berisi manifest.json + index.js"
        }
        File(tmp, "fluxetune-meta.json").writeText(
            JSONObject()
                .put("id", entry.id)
                .put("category", entry.category)
                .put("registryVersion", entry.version)
                .toString(),
        )
        dir.deleteRecursively()
        check(tmp.renameTo(dir)) { "Gagal menyimpan extension ${entry.displayName}" }
        setEnabled(entry.id, true)
        return installed().first { it.id == entry.id }
    }

    private fun sanitizeId(id: String): String =
        id.replace(Regex("[^A-Za-z0-9._-]"), "_")

    private fun httpGetText(url: String): String = httpGetBytes(url).toString(Charsets.UTF_8)

    private fun httpGetBytes(url: String): ByteArray {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 20_000
        conn.readTimeout = 60_000
        conn.setRequestProperty("User-Agent", "Fluxetune Mornye extensions")
        try {
            val code = conn.responseCode
            require(code in 200..299) { "HTTP $code dari $url" }
            return conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }

    private companion object {
        val ALLOWED_FILES = setOf("manifest.json", "index.js", "LICENSE", "NOTICE", "COPYING")
    }
}
