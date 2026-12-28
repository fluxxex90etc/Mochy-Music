// MornyeModels.kt
// Fluxetune Stage 5: Mornye (.sflx) extension support.
// Based on Mochy Music (GPL-3.0); original credits stay in About.

package com.mochyy.mochymusic.mornye

import org.json.JSONArray
import org.json.JSONObject

const val MornyeRoute = "mornye_extensions"
const val MornyeDefaultRegistryUrl =
    "https://raw.githubusercontent.com/mornyeapp/Mornye-Extension/main/registry.json"

data class MornyeRegistryEntry(
    val id: String,
    val displayName: String,
    val version: String,
    val description: String,
    val downloadUrl: String,
    val sha256: String,
    val category: String,
)

data class MornyeQualityOption(
    val id: String,
    val label: String,
    val description: String,
)

data class MornyeInstalled(
    val id: String,
    val displayName: String,
    val version: String,
    val category: String,
    val qualityOptions: List<MornyeQualityOption>,
    val networkDomains: List<String>,
    val settingsDefaultsJson: String,
    val enabled: Boolean,
)

data class MornyeTrack(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val coverUrl: String,
)

internal fun parseMornyeRegistry(json: String): List<MornyeRegistryEntry> {
    val root = JSONObject(json)
    val arr = root.optJSONArray("extensions") ?: JSONArray()
    val out = mutableListOf<MornyeRegistryEntry>()
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val id = o.optString("id").ifBlank { o.optString("name") }
        if (id.isBlank()) continue
        out += MornyeRegistryEntry(
            id = id,
            displayName = o.optString("display_name").ifBlank { id },
            version = o.optString("version"),
            description = o.optString("description"),
            downloadUrl = o.optString("download_url"),
            sha256 = o.optString("sha256"),
            category = o.optString("category").ifBlank { "download" },
        )
    }
    return out
}

internal fun parseMornyeManifest(
    manifestJson: String,
    category: String,
    enabled: Boolean,
): MornyeInstalled {
    val o = JSONObject(manifestJson)
    val qualities = mutableListOf<MornyeQualityOption>()
    val qArr = o.optJSONArray("qualityOptions") ?: JSONArray()
    for (i in 0 until qArr.length()) {
        val q = qArr.optJSONObject(i) ?: continue
        val qid = q.optString("id")
        if (qid.isBlank()) continue
        qualities += MornyeQualityOption(
            id = qid,
            label = q.optString("label").ifBlank { qid },
            description = q.optString("description"),
        )
    }
    val domains = mutableListOf<String>()
    val net = o.optJSONObject("permissions")?.optJSONArray("network") ?: JSONArray()
    for (i in 0 until net.length()) {
        val d = net.optString(i).trim()
        if (d.isNotBlank()) domains += d
    }
    // initialize(config) receives the manifest settings defaults, like Mornye.
    val defaults = JSONObject()
    val sArr = o.optJSONArray("settings") ?: JSONArray()
    for (i in 0 until sArr.length()) {
        val s = sArr.optJSONObject(i) ?: continue
        val key = s.optString("key")
        if (key.isNotBlank() && s.has("default")) defaults.put(key, s.opt("default"))
    }
    return MornyeInstalled(
        id = o.optString("name"),
        displayName = o.optString("displayName").ifBlank { o.optString("name") },
        version = o.optString("version"),
        category = category,
        qualityOptions = qualities,
        networkDomains = domains,
        settingsDefaultsJson = defaults.toString(),
        enabled = enabled,
    )
}

internal fun parseMornyeTracks(json: String): List<MornyeTrack> {
    val trimmed = json.trim()
    if (trimmed.isEmpty() || trimmed == "null" || trimmed == "undefined") return emptyList()
    val arr: JSONArray = if (trimmed.startsWith("[")) {
        JSONArray(trimmed)
    } else {
        val o = JSONObject(trimmed)
        o.optJSONArray("tracks") ?: o.optJSONArray("results")
            ?: o.optJSONArray("items") ?: JSONArray()
    }
    val out = mutableListOf<MornyeTrack>()
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val type = o.optString("item_type").ifBlank { o.optString("type") }
        if (type.isNotBlank() && type != "track" && type != "song") continue
        val id = o.optString("id").ifBlank { o.optString("token") }
        val title = o.optString("name").ifBlank { o.optString("title") }
        if (id.isBlank() || title.isBlank()) continue
        out += MornyeTrack(
            id = id,
            title = title,
            artist = artistText(o),
            album = o.optString("album_name").ifBlank { o.optString("album") },
            durationMs = durationMs(o),
            coverUrl = o.optString("cover_url")
                .ifBlank { o.optString("images") }
                .ifBlank { o.optString("cover") }
                .ifBlank { o.optString("artwork_url") }
                .ifBlank { o.optString("image") },
        )
    }
    return out
}

private fun artistText(o: JSONObject): String {
    val artistsValue = o.opt("artists")
    if (artistsValue is String && artistsValue.isNotBlank()) return artistsValue
    val direct = o.optString("artist")
    if (direct.isNotBlank()) return direct
    val arr = o.optJSONArray("artists") ?: return ""
    val names = mutableListOf<String>()
    for (i in 0 until arr.length()) {
        val item = arr.opt(i)
        when (item) {
            is JSONObject -> item.optString("name").takeIf { it.isNotBlank() }?.let { names += it }
            is String -> if (item.isNotBlank()) names += item
        }
    }
    return names.joinToString(", ")
}

private fun durationMs(o: JSONObject): Long {
    val ms = o.optLong("duration_ms", 0L)
    if (ms > 0) return ms
    val d = o.optLong("duration", 0L)
    // Providers report either seconds or milliseconds in "duration".
    return if (d in 1..3600) d * 1000 else d
}
