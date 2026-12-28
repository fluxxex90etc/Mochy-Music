// MornyeScreen.kt
// Settings > Extension Mornye: registry, install, search, download.
// Based on Mochy Music (GPL-3.0); original credits stay in About.

package com.mochyy.mochymusic.mornye

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import com.mochyy.mochymusic.ui.component.SubSettingsScaffold
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun MornyeScreen(navController: NavController) {
    val context = LocalContext.current
    val store = remember { MornyeStore(context) }
    val scope = rememberCoroutineScope()

    var registryUrl by remember { mutableStateOf(store.registryUrl()) }
    var available by remember { mutableStateOf<List<MornyeRegistryEntry>>(emptyList()) }
    var installed by remember { mutableStateOf<List<MornyeInstalled>>(emptyList()) }
    var busy by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    var query by remember { mutableStateOf("") }
    var selectedExtId by remember { mutableStateOf<String?>(null) }
    var results by remember { mutableStateOf<List<MornyeTrack>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var pendingTrack by remember { mutableStateOf<MornyeTrack?>(null) }
    var downloadProgress by remember { mutableStateOf<Float?>(null) }
    var activeRuntime by remember { mutableStateOf<MornyeRuntime?>(null) }

    val downloadable = installed.filter { it.enabled && it.category == "download" }
    val selectedExt = downloadable.firstOrNull { it.id == selectedExtId }
        ?: downloadable.firstOrNull()

    fun refreshInstalled() {
        scope.launch {
            installed = withContext(Dispatchers.IO) { store.installed() }
        }
    }

    fun refreshRegistry() {
        busy = "registry"
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    store.setRegistryUrl(registryUrl)
                    store.fetchRegistry(registryUrl)
                }
            }.onSuccess {
                available = it
                message = "Registry dimuat: ${it.size} extension"
            }.onFailure {
                message = "Gagal memuat registry: ${it.message}"
            }
            busy = null
        }
    }

    LaunchedEffect(Unit) {
        refreshInstalled()
        refreshRegistry()
    }

    fun startDownload(track: MornyeTrack, quality: MornyeQualityOption) {
        val ext = selectedExt ?: return
        downloadProgress = 0f
        message = "Download ${track.title} (${quality.label})…"
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                val runtime = MornyeRuntime(context, store, ext)
                activeRuntime = runtime
                runtime.onProgress = { p ->
                    scope.launch { downloadProgress = p }
                }
                try {
                    runtime.download(track, quality)
                } catch (e: Exception) {
                    MornyeDownloadOutcome(false, e.message ?: e.toString())
                } finally {
                    runtime.close()
                    activeRuntime = null
                }
            }
            downloadProgress = null
            message = if (outcome.success) {
                val spec = if (outcome.bitDepth > 0 && outcome.sampleRate > 0) {
                    " • ${outcome.bitDepth}-bit/${outcome.sampleRate} Hz"
                } else {
                    ""
                }
                outcome.message + spec
            } else {
                "Download gagal: ${outcome.message}"
            }
        }
    }

    SubSettingsScaffold(
        title = "Extension Mornye",
        onBack = { navController.navigateUp() },
    ) {
        Text(
            text = "Extension Mornye (.sflx) untuk cari & download lagu. " +
                "Hasil download disimpan ke Music/Fluxetune dengan label kualitas apa adanya. " +
                "Sebagian extension (mis. Deezer/Qobuz/Tidal) butuh verifikasi/login provider " +
                "yang belum didukung di sini — kalau muncul error verifikasi, selesaikan di " +
                "aplikasi Mornye/provider-nya, atau pakai extension tanpa verifikasi " +
                "(mis. SoundCloud, JioSaavn). Jangan pernah kirim password/akun di chat.",
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.65f),
            modifier = Modifier.padding(bottom = 16.dp),
        )

        message?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White,
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }

        downloadProgress?.let { progress ->
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Download ${(progress * 100).toInt()}%",
                    color = Color.White.copy(alpha = 0.7f),
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.width(12.dp))
                TextButton(onClick = { activeRuntime?.cancelled?.set(true) }) {
                    Text("Batalkan")
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        SectionTitle("Cari & download")
        if (downloadable.isEmpty()) {
            Text(
                text = "Belum ada extension download yang aktif. Install dulu dari daftar di bawah.",
                color = Color.White.copy(alpha = 0.6f),
                style = MaterialTheme.typography.bodyMedium,
            )
        } else {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 8.dp),
            ) {
                downloadable.forEach { ext ->
                    if (selectedExt?.id == ext.id) {
                        Button(onClick = { selectedExtId = ext.id }) { Text(ext.displayName) }
                    } else {
                        OutlinedButton(onClick = { selectedExtId = ext.id }) { Text(ext.displayName) }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Judul / artis") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    enabled = !searching && query.isNotBlank() && selectedExt != null,
                    onClick = {
                        val ext = selectedExt ?: return@Button
                        searching = true
                        results = emptyList()
                        scope.launch {
                            runCatching {
                                withContext(Dispatchers.IO) {
                                    val runtime = MornyeRuntime(context, store, ext)
                                    try {
                                        runtime.search(query)
                                    } finally {
                                        runtime.close()
                                    }
                                }
                            }.onSuccess {
                                results = it
                                message = if (it.isEmpty()) {
                                    "Tidak ada hasil di ${ext.displayName}"
                                } else {
                                    "${it.size} hasil dari ${ext.displayName} — ketuk lagu untuk download"
                                }
                            }.onFailure {
                                message = "Pencarian gagal: ${it.message}"
                            }
                            searching = false
                        }
                    },
                ) {
                    Text(if (searching) "Mencari…" else "Cari")
                }
            }
            if (searching) {
                CircularProgressIndicator(modifier = Modifier.padding(top = 12.dp))
            }
            results.forEach { track ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = downloadProgress == null) {
                            val qualities = selectedExt?.qualityOptions.orEmpty()
                            if (qualities.size <= 1) {
                                startDownload(
                                    track,
                                    qualities.firstOrNull()
                                        ?: MornyeQualityOption("", "Default", ""),
                                )
                            } else {
                                pendingTrack = track
                            }
                        }
                        .padding(vertical = 8.dp),
                ) {
                    if (track.coverUrl.isNotBlank()) {
                        AsyncImage(
                            model = track.coverUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)),
                        )
                        Spacer(Modifier.width(12.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(track.title, color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = listOf(track.artist, track.album, formatDuration(track.durationMs))
                                .filter { it.isNotBlank() }.joinToString(" • "),
                            color = Color.White.copy(alpha = 0.6f),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Text("Download", color = Color.White.copy(alpha = 0.8f))
                }
            }
        }

        Spacer(Modifier.height(24.dp))
        SectionTitle("Terinstall")
        if (installed.isEmpty()) {
            Text(
                text = "Belum ada extension terinstall.",
                color = Color.White.copy(alpha = 0.6f),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        installed.forEach { ext ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "${ext.displayName} ${ext.version}",
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = ext.category + if (ext.qualityOptions.isNotEmpty()) {
                            " • " + ext.qualityOptions.joinToString(", ") { it.label }
                        } else {
                            ""
                        },
                        color = Color.White.copy(alpha = 0.6f),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(
                    checked = ext.enabled,
                    onCheckedChange = { enabled ->
                        store.setEnabled(ext.id, enabled)
                        refreshInstalled()
                    },
                )
                TextButton(onClick = {
                    scope.launch {
                        withContext(Dispatchers.IO) { store.remove(ext.id) }
                        message = "${ext.displayName} dihapus"
                        refreshInstalled()
                    }
                }) {
                    Text("Hapus")
                }
            }
        }

        Spacer(Modifier.height(24.dp))
        SectionTitle("Registry")
        OutlinedTextField(
            value = registryUrl,
            onValueChange = { registryUrl = it },
            label = { Text("URL registry Mornye") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            enabled = busy == null,
            onClick = { refreshRegistry() },
        ) {
            Text(if (busy == "registry") "Memuat…" else "Muat ulang registry")
        }
        Spacer(Modifier.height(12.dp))
        available.forEach { entry ->
            val already = installed.firstOrNull { it.id == entry.id }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "${entry.displayName} ${entry.version}",
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "${entry.category} • ${entry.description}",
                        color = Color.White.copy(alpha = 0.6f),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Button(
                    enabled = busy == null,
                    onClick = {
                        busy = entry.id
                        scope.launch {
                            runCatching {
                                withContext(Dispatchers.IO) { store.install(entry) }
                            }.onSuccess {
                                message = "${entry.displayName} ${entry.version} terinstall (SHA-256 cocok)"
                                refreshInstalled()
                            }.onFailure {
                                message = "Install gagal: ${it.message}"
                            }
                            busy = null
                        }
                    },
                ) {
                    Text(
                        when {
                            busy == entry.id -> "Install…"
                            already == null -> "Install"
                            already.version == entry.version -> "Install ulang"
                            else -> "Update"
                        },
                    )
                }
            }
        }
        Spacer(Modifier.height(32.dp))
    }

    pendingTrack?.let { track ->
        val qualities = selectedExt?.qualityOptions.orEmpty()
        AlertDialog(
            onDismissRequest = { pendingTrack = null },
            title = { Text("Pilih kualitas") },
            text = {
                Column {
                    Text(
                        "${track.artist} - ${track.title}",
                        color = Color.White.copy(alpha = 0.7f),
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    qualities.forEach { quality ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    pendingTrack = null
                                    startDownload(track, quality)
                                }
                                .padding(vertical = 8.dp),
                        ) {
                            Text(quality.label, fontWeight = FontWeight.SemiBold)
                            if (quality.description.isNotBlank()) {
                                Text(
                                    quality.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.6f),
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { pendingTrack = null }) { Text("Batal") }
            },
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = Color.White,
        modifier = Modifier.padding(bottom = 8.dp),
    )
}

private fun formatDuration(ms: Long): String {
    if (ms <= 0) return ""
    val totalSeconds = ms / 1000
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}
