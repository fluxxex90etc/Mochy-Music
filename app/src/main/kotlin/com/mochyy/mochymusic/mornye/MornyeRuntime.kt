// MornyeRuntime.kt
// Rhino (interpreted) host for Mornye .sflx extensions: log/storage/http/
// utils/file/session/ffmpeg globals, manifest network allowlist enforced.
// Based on Mochy Music (GPL-3.0); original credits stay in About.

package com.mochyy.mochymusic.mornye

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.util.Log
import org.json.JSONObject
import org.mozilla.javascript.Context as RhinoContext
import org.mozilla.javascript.Function
import org.mozilla.javascript.NativeArray
import org.mozilla.javascript.NativeObject
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.ScriptableObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

data class MornyeDownloadOutcome(
    val success: Boolean,
    val message: String,
    val savedName: String = "",
    val bitDepth: Int = 0,
    val sampleRate: Int = 0,
)

/**
 * One extension instance. All calls are blocking and must run on the same
 * background thread (Rhino contexts are thread-bound).
 */
class MornyeRuntime(
    context: Context,
    private val store: MornyeStore,
    private val ext: MornyeInstalled,
) {
    private val appContext = context.applicationContext
    val cancelled = AtomicBoolean(false)
    @Volatile var onProgress: ((Float) -> Unit)? = null

    private var rhino: RhinoContext? = null
    private var scope: Scriptable? = null
    private var started = false

    private fun ensureStarted() {
        if (started) return
        val cx = RhinoContext.enter()
        cx.optimizationLevel = -1 // interpreted: Android cannot use Rhino bytecode
        cx.languageVersion = RhinoContext.VERSION_ES6
        val sc = cx.initStandardObjects()
        rhino = cx
        scope = sc
        ScriptableObject.putProperty(sc, "__host", RhinoContext.javaToJS(Host(), sc))
        cx.evaluateString(sc, BRIDGE_JS, "fluxetune-bridge", 1, null)
        val indexJs = File(store.extensionDir(ext.id), "index.js")
        check(indexJs.exists()) { "index.js ${ext.displayName} tidak ditemukan, install ulang" }
        cx.evaluateString(sc, indexJs.readText(), "${ext.id}/index.js", 1, null)
        // initialize(config) once, config = manifest settings defaults.
        callJsJson("initialize", ext.settingsDefaultsJson)
        started = true
    }

    fun close() {
        runCatching { if (started) callJsJson("cleanup", null) }
        if (rhino != null) RhinoContext.exit()
        rhino = null
        scope = null
        started = false
    }

    fun search(query: String): List<MornyeTrack> {
        ensureStarted()
        val options = JSONObject()
            .put("limit", 30).put("offset", 0).put("filter", "tracks").toString()
        val json = callJsJson("customSearch", null, query, options)
            ?: throw IllegalStateException("${ext.displayName} tidak punya customSearch")
        return parseMornyeTracks(json)
    }

    fun download(track: MornyeTrack, quality: MornyeQualityOption): MornyeDownloadOutcome {
        ensureStarted()
        cancelled.set(false)
        val workDir = File(appContext.cacheDir, "mornye-downloads").apply { mkdirs() }
        val output = File(workDir, "download.flac")
        workDir.listFiles()?.forEach { it.delete() }
        val json = try {
            callJsJson(
                "download", null,
                track.id, quality.id, output.absolutePath,
            ) ?: return MornyeDownloadOutcome(false, "${ext.displayName} tidak punya fungsi download")
        } catch (e: Exception) {
            return MornyeDownloadOutcome(false, friendlyError(e))
        }
        val result = runCatching { JSONObject(json) }.getOrNull()
            ?: return MornyeDownloadOutcome(false, "Hasil download tidak terbaca: ${json.take(200)}")
        if (!result.optBoolean("success")) {
            val msg = result.optString("error_message")
                .ifBlank { result.optString("error") }
                .ifBlank { "Download gagal (${result.optString("error_type")})" }
            return MornyeDownloadOutcome(false, msg)
        }
        val produced = File(result.optString("file_path").ifBlank { output.absolutePath })
        if (!produced.exists() || produced.length() == 0L) {
            return MornyeDownloadOutcome(false, "Extension bilang sukses tapi file tidak ada/kosong")
        }
        val extName = produced.extension.lowercase().ifBlank { "flac" }
        val baseName = sanitizeFileName("${track.artist} - ${track.title}")
        val savedName = saveToMusic(produced, "$baseName.$extName", extName)
            ?: return MornyeDownloadOutcome(false, "Gagal menyimpan ke Music/Fluxetune")
        produced.delete()
        return MornyeDownloadOutcome(
            success = true,
            message = "Tersimpan: Music/Fluxetune/$savedName (${extName.uppercase()}, ${quality.label})",
            savedName = savedName,
            bitDepth = result.optInt("bit_depth"),
            sampleRate = result.optInt("sample_rate"),
        )
    }

    /**
     * Calls a global JS function through the bridge so the return value comes
     * back as a JSON string. [firstJsonArg] is parsed as JSON in JS; the rest
     * are plain strings. Returns null when the function does not exist.
     */
    private fun callJsJson(name: String, firstJsonArg: String?, vararg stringArgs: String): String? {
        val cx = rhino ?: return null
        val sc = scope ?: return null
        val fn = sc.get("__fluxCall", sc) as? Function ?: return null
        val args = arrayOf<Any?>(name, firstJsonArg, NativeArray(stringArgs.map { it as Any }.toTypedArray()))
        val value = fn.call(cx, sc, sc, args)
        if (value == null || value === org.mozilla.javascript.Undefined.instance) return null
        return RhinoContext.toString(value)
    }

    private fun friendlyError(e: Exception): String {
        val msg = e.message ?: e.toString()
        return if (msg.contains("verif", ignoreCase = true) ||
            msg.contains("signed session", ignoreCase = true) ||
            msg.contains("login", ignoreCase = true)
        ) {
            "Extension ini butuh verifikasi/login provider yang belum didukung Fluxetune. " +
                "Selesaikan verifikasi di aplikasi Mornye/provider-nya, atau pakai extension tanpa verifikasi. ($msg)"
        } else {
            msg
        }
    }

    private fun sanitizeFileName(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifBlank { "track" }

    private fun saveToMusic(source: File, displayName: String, extName: String): String? {
        val mime = when (extName) {
            "flac" -> "audio/flac"
            "m4a", "mp4", "aac" -> "audio/mp4"
            "mp3" -> "audio/mpeg"
            "ogg", "opus" -> "audio/ogg"
            "wav" -> "audio/wav"
            else -> "audio/*"
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Audio.Media.MIME_TYPE, mime)
                put(MediaStore.Audio.Media.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/Fluxetune")
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val resolver = appContext.contentResolver
            val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                ?: return null
            return runCatching {
                resolver.openOutputStream(uri)?.use { out ->
                    source.inputStream().use { it.copyTo(out) }
                } ?: error("openOutputStream null")
                values.clear()
                values.put(MediaStore.Audio.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                displayName
            }.getOrElse {
                runCatching { resolver.delete(uri, null, null) }
                null
            }
        }
        // Pre-Android 10 fallback: app-specific external Music folder.
        val dir = File(appContext.getExternalFilesDir(Environment.DIRECTORY_MUSIC), "Fluxetune")
        dir.mkdirs()
        val target = File(dir, displayName)
        return runCatching {
            source.inputStream().use { input -> target.outputStream().use { input.copyTo(it) } }
            displayName
        }.getOrNull()
    }

    private fun hostAllowed(url: String): Boolean {
        if (ext.networkDomains.isEmpty()) return true
        val host = runCatching { URL(url).host.lowercase() }.getOrNull() ?: return false
        return ext.networkDomains.any { pattern ->
            val p = pattern.lowercase().trim()
            if (p.startsWith("*.")) {
                val suffix = p.removePrefix("*")
                host.endsWith(suffix) && host.length > suffix.length
            } else {
                host == p
            }
        }
    }

    private fun openConnection(
        url: String,
        method: String,
        body: String?,
        headers: Map<String, String>,
    ): HttpURLConnection {
        check(hostAllowed(url)) {
            "Domain tidak ada di allowlist manifest ${ext.displayName}: ${runCatching { URL(url).host }.getOrDefault(url)}"
        }
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = 20_000
        conn.readTimeout = 60_000
        conn.instanceFollowRedirects = true
        if (headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
            conn.setRequestProperty("User-Agent", DEFAULT_UA)
        }
        headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
        if (body != null) {
            conn.doOutput = true
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        }
        return conn
    }

    private fun headersOf(obj: Any?): Map<String, String> {
        val scriptable = obj as? Scriptable ?: return emptyMap()
        val out = mutableMapOf<String, String>()
        for (id in scriptable.ids) {
            val key = id.toString()
            val value = scriptable.get(key, scriptable)
            if (value != null && value !== Scriptable.NOT_FOUND) out[key] = value.toString()
        }
        return out
    }

    private fun jsObject(vararg pairs: Pair<String, Any?>): NativeObject {
        val obj = NativeObject()
        pairs.forEach { (k, v) -> if (v != null) obj.put(k, obj, v) }
        return obj
    }

    private fun callProgress(fn: Any?, vararg args: Any) {
        val function = fn as? Function ?: return
        val cx = rhino ?: return
        val sc = scope ?: return
        runCatching { function.call(cx, sc, sc, args) }
    }

    /** Methods called from the JS bridge; keep them public for Rhino reflection. */
    inner class Host {
        @JvmField val extensionId: String = ext.id

        fun log(level: String, message: String) {
            Log.d("MornyeExt/${ext.id}", "[$level] $message")
        }

        fun storageGet(key: String): String? =
            appContext.getSharedPreferences("mornye_ext_${ext.id}", Context.MODE_PRIVATE)
                .getString(key, null)

        fun storageSet(key: String, value: String) {
            appContext.getSharedPreferences("mornye_ext_${ext.id}", Context.MODE_PRIVATE)
                .edit().putString(key, value).apply()
        }

        fun storageRemove(key: String) {
            appContext.getSharedPreferences("mornye_ext_${ext.id}", Context.MODE_PRIVATE)
                .edit().remove(key).apply()
        }

        fun httpRequest(method: String, url: String, body: String?, headers: Any?): Any {
            return try {
                val conn = openConnection(url, method, body, headersOf(headers))
                try {
                    val code = conn.responseCode
                    val stream = if (code in 200..399) conn.inputStream else conn.errorStream
                    val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                    jsObject(
                        "statusCode" to code,
                        "status" to code,
                        "body" to text,
                        "url" to conn.url.toString(),
                    )
                } finally {
                    conn.disconnect()
                }
            } catch (e: Exception) {
                jsObject("statusCode" to 0, "body" to "", "error" to (e.message ?: e.toString()))
            }
        }

        fun fileDownload(url: String, path: String, options: Any?): Any {
            val opts = options as? Scriptable
            val headers = headersOf(opts?.get("headers", opts))
            val progressFn = opts?.get("onProgress", opts)
            return try {
                val conn = openConnection(url, "GET", null, headers)
                try {
                    val code = conn.responseCode
                    check(code in 200..299) { "HTTP $code saat download file" }
                    val total = conn.contentLengthLong
                    val target = File(path)
                    target.parentFile?.mkdirs()
                    var written = 0L
                    conn.inputStream.use { input ->
                        target.outputStream().use { out ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                if (cancelled.get()) error("Download cancelled")
                                val read = input.read(buffer)
                                if (read < 0) break
                                out.write(buffer, 0, read)
                                written += read
                                callProgress(progressFn, written.toDouble(), total.toDouble())
                                if (total > 0) onProgress?.invoke(written.toFloat() / total)
                            }
                        }
                    }
                    jsObject("success" to true, "path" to path)
                } finally {
                    conn.disconnect()
                }
            } catch (e: Exception) {
                val cancelledNow = cancelled.get()
                jsObject(
                    "success" to false,
                    "error" to (e.message ?: e.toString()),
                    "error_type" to if (cancelledNow) "cancelled" else "download_error",
                )
            }
        }

        fun fileDownloadSegments(segments: Any?, path: String, options: Any?): Any {
            val opts = options as? Scriptable
            val baseHeaders = headersOf(opts?.get("headers", opts))
            val progressFn = opts?.get("onProgress", opts)
            val list = mutableListOf<Pair<String, Map<String, String>>>()
            val arr = segments as? Scriptable
            if (arr != null) {
                var i = 0
                while (true) {
                    val item = arr.get(i, arr)
                    if (item == null || item === Scriptable.NOT_FOUND) break
                    when (item) {
                        is String -> list += item to baseHeaders
                        is Scriptable -> {
                            val segUrl = item.get("url", item)?.toString().orEmpty()
                            val segHeaders = baseHeaders + headersOf(item.get("headers", item))
                            if (segUrl.isNotBlank()) list += segUrl to segHeaders
                        }
                    }
                    i++
                }
            }
            if (list.isEmpty()) {
                return jsObject("success" to false, "error" to "Daftar segment kosong", "error_type" to "download_error")
            }
            return try {
                val target = File(path)
                target.parentFile?.mkdirs()
                var written = 0L
                target.outputStream().use { out ->
                    list.forEachIndexed { index, (segUrl, segHeaders) ->
                        if (cancelled.get()) error("Download cancelled")
                        val conn = openConnection(segUrl, "GET", null, segHeaders)
                        try {
                            val code = conn.responseCode
                            check(code in 200..299) { "HTTP $code saat download segment ${index + 1}/${list.size}" }
                            conn.inputStream.use { input ->
                                val buffer = ByteArray(64 * 1024)
                                while (true) {
                                    if (cancelled.get()) error("Download cancelled")
                                    val read = input.read(buffer)
                                    if (read < 0) break
                                    out.write(buffer, 0, read)
                                    written += read
                                }
                            }
                        } finally {
                            conn.disconnect()
                        }
                        callProgress(
                            progressFn, written.toDouble(), -1.0,
                            (index + 1).toDouble(), list.size.toDouble(),
                        )
                        onProgress?.invoke((index + 1).toFloat() / list.size)
                    }
                }
                jsObject("success" to true, "path" to path)
            } catch (e: Exception) {
                jsObject(
                    "success" to false,
                    "error" to (e.message ?: e.toString()),
                    "error_type" to if (cancelled.get()) "cancelled" else "download_error",
                )
            }
        }

        fun fileDelete(path: String): Boolean = runCatching { File(path).delete() }.getOrDefault(false)

        fun fileExists(path: String): Boolean = File(path).exists()

        fun fileTransformPatternedBlocks(): Any = jsObject(
            "success" to false,
            "error" to "patternedFileTransform belum didukung Fluxetune",
            "error_type" to "unsupported",
        )

        /** No real remux yet: segments are already concatenated; just copy. */
        fun ffmpegConvert(input: String, output: String): Any {
            return try {
                val src = File(input)
                check(src.exists() && src.length() > 0) { "File hasil segment kosong" }
                if (src.absolutePath != File(output).absolutePath) {
                    src.inputStream().use { i -> File(output).outputStream().use { o -> i.copyTo(o) } }
                }
                jsObject("success" to true, "path" to output)
            } catch (e: Exception) {
                jsObject("success" to false, "error" to (e.message ?: e.toString()))
            }
        }

        fun sessionSignedFetch(): Any = jsObject(
            "success" to false,
            "needsVerification" to true,
            "statusCode" to 401,
            "error" to "Extension ini butuh verifikasi/login provider (signed session) " +
                "yang belum didukung Fluxetune. Selesaikan verifikasi di aplikasi Mornye/provider-nya, " +
                "atau pakai extension tanpa verifikasi.",
        )

        fun progressFraction(value: Double) {
            if (value in 0.0..1.0) onProgress?.invoke(value.toFloat())
        }

        fun randomUserAgent(): String = DEFAULT_UA
        fun appUserAgent(): String = DEFAULT_UA
        fun appVersion(): String = "10.5.0-fluxetune5"
        fun isDownloadCancelled(): Boolean = cancelled.get()

        fun sleep(ms: Double): Boolean {
            var remaining = ms.toLong().coerceIn(0, 30_000)
            while (remaining > 0) {
                if (cancelled.get()) return false
                val step = minOf(remaining, 100L)
                Thread.sleep(step)
                remaining -= step
            }
            return !cancelled.get()
        }

        fun sha256(text: String): String = digestHex("SHA-256", text)
        fun md5(text: String): String = digestHex("MD5", text)
        fun base64Encode(text: String): String =
            Base64.encodeToString(text.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        fun base64Decode(text: String): String =
            String(Base64.decode(text, Base64.DEFAULT), Charsets.UTF_8)

        private fun digestHex(algorithm: String, text: String): String =
            MessageDigest.getInstance(algorithm).digest(text.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val DEFAULT_UA =
            "Mozilla/5.0 (Linux; Android 14; SM-A057F) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36"

        // Host globals Mornye extensions expect, bridged to the Kotlin Host.
        val BRIDGE_JS = """
            var log = {
              info: function() { __host.log("info", Array.prototype.join.call(arguments, " ")); },
              debug: function() { __host.log("debug", Array.prototype.join.call(arguments, " ")); },
              warn: function() { __host.log("warn", Array.prototype.join.call(arguments, " ")); },
              error: function() { __host.log("error", Array.prototype.join.call(arguments, " ")); }
            };
            var console = log;
            var storage = {
              get: function(k) { return __host.storageGet(String(k)); },
              set: function(k, v) { __host.storageSet(String(k), String(v)); },
              remove: function(k) { __host.storageRemove(String(k)); }
            };
            var http = {
              get: function(url, headers) { return __host.httpRequest("GET", String(url), null, headers || null); },
              post: function(url, body, headers) {
                return __host.httpRequest("POST", String(url), body == null ? null : String(body), headers || null);
              }
            };
            var file = {
              download: function(url, path, options) { return __host.fileDownload(String(url), String(path), options || null); },
              downloadSegments: function(segments, path, options) {
                return __host.fileDownloadSegments(segments, String(path), options || null);
              },
              delete: function(path) { return __host.fileDelete(String(path)); },
              exists: function(path) { return __host.fileExists(String(path)); },
              transformPatternedBlocks: function() { return __host.fileTransformPatternedBlocks(); }
            };
            var utils = {
              randomUserAgent: function() { return __host.randomUserAgent(); },
              appUserAgent: function() { return __host.appUserAgent(); },
              appVersion: function() { return __host.appVersion(); },
              sleep: function(ms) { return __host.sleep(Number(ms) || 0); },
              isDownloadCancelled: function() { return __host.isDownloadCancelled(); },
              isRequestCancelled: function() { return __host.isDownloadCancelled(); },
              getResolutionRemainingMs: function() { return 0; },
              sha256: function(s) { return __host.sha256(String(s)); },
              md5: function(s) { return __host.md5(String(s)); },
              base64Encode: function(s) { return __host.base64Encode(String(s)); },
              base64Decode: function(s) { return __host.base64Decode(String(s)); }
            };
            var session = {
              signedFetch: function() { return __host.sessionSignedFetch(); },
              completeGrant: function() { return __host.sessionSignedFetch(); }
            };
            var ffmpeg = {
              convert: function(input, output, options) { return __host.ffmpegConvert(String(input), String(output)); }
            };
            function atob(s) { return __host.base64Decode(String(s)); }
            function btoa(s) { return __host.base64Encode(String(s)); }
            function URLSearchParams(init) {
              this._pairs = [];
              if (init) {
                var q = String(init).replace(/^\?/, "");
                if (q) {
                  var parts = q.split("&");
                  for (var i = 0; i < parts.length; i++) {
                    if (!parts[i]) continue;
                    var eq = parts[i].indexOf("=");
                    var k = eq < 0 ? parts[i] : parts[i].substring(0, eq);
                    var v = eq < 0 ? "" : parts[i].substring(eq + 1);
                    this._pairs.push([decodeURIComponent(k.replace(/\+/g, " ")),
                                      decodeURIComponent(v.replace(/\+/g, " "))]);
                  }
                }
              }
            }
            URLSearchParams.prototype.get = function(k) {
              for (var i = 0; i < this._pairs.length; i++) if (this._pairs[i][0] === k) return this._pairs[i][1];
              return null;
            };
            URLSearchParams.prototype.has = function(k) { return this.get(k) !== null; };
            URLSearchParams.prototype.set = function(k, v) {
              this.delete(k); this._pairs.push([String(k), String(v)]);
            };
            URLSearchParams.prototype.append = function(k, v) { this._pairs.push([String(k), String(v)]); };
            URLSearchParams.prototype.delete = function(k) {
              this._pairs = this._pairs.filter(function(p) { return p[0] !== k; });
            };
            URLSearchParams.prototype.toString = function() {
              return this._pairs.map(function(p) {
                return encodeURIComponent(p[0]) + "=" + encodeURIComponent(p[1]);
              }).join("&");
            };
            function URL(url, base) {
              var href = String(url);
              if (base && !/^[a-zA-Z][a-zA-Z0-9+.-]*:/.test(href)) {
                var b = new URL(String(base));
                if (href.indexOf("//") === 0) href = b.protocol + href;
                else if (href.charAt(0) === "/") href = b.origin + href;
                else href = b.origin + b.pathname.replace(/[^\/]*$/, "") + href;
              }
              var m = href.match(/^([a-zA-Z][a-zA-Z0-9+.-]*:)\/\/([^\/?#]*)([^?#]*)(\?[^#]*)?(#.*)?$/);
              if (!m) throw new Error("Invalid URL: " + href);
              this.href = href;
              this.protocol = m[1];
              this.host = m[2];
              this.hostname = m[2].split(":")[0];
              this.port = m[2].indexOf(":") >= 0 ? m[2].split(":")[1] : "";
              this.origin = m[1] + "//" + m[2];
              this.pathname = m[3] || "/";
              this.search = m[4] || "";
              this.hash = m[5] || "";
              this.searchParams = new URLSearchParams(this.search);
            }
            URL.prototype.toString = function() { return this.href; };
            function __fluxCall(name, firstJson, stringArgs) {
              var fn = this[name];
              if (typeof fn !== "function") return undefined;
              var args = [];
              if (firstJson != null) args.push(JSON.parse(firstJson));
              for (var i = 0; i < stringArgs.length; i++) args.push(stringArgs[i]);
              if (name === "customSearch") {
                args = [stringArgs[0], JSON.parse(stringArgs[1])];
              }
              if (name === "download") {
                args = [stringArgs[0], stringArgs[1], stringArgs[2],
                        function(p) { __host.progressFraction(Number(p) || 0); }, {}];
              }
              var result = fn.apply(this, args);
              return JSON.stringify(result === undefined ? null : result);
            }
        """.trimIndent()
    }
}
