// Fluxetune theme concepts, recreated from the idea of Mellifluous-style
// customisation (closed-source app, no code or assets copied). Every effect
// here is a static colour/shape change so it stays cheap on a 4 GB phone:
// no per-frame blur, no refraction shader, no particles.

package com.mochyy.mochymusic.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max

enum class FluxThemeConcept(val label: String, val desc: String) {
    DEFAULT("Default", "Tampilan bawaan Mochy"),
    LIQUID_GLASS("Liquid Glass", "Permukaan tembus cahaya, ringan tanpa blur berat"),
    NEOBRUTALISM("Neobrutalism", "Garis tegas, sudut kotak, aksen berani"),
    NEUMORPHISM("Neumorphism", "Permukaan lembut sewarna latar"),
    CLAYMORPHISM("Claymorphism", "Sudut sangat bulat, terasa empuk"),
}

/** manual accent choices; purple first, matching the Fluxetune logo */
val FluxAccentChoices: List<Pair<String, Color>> = listOf(
    "Ungu Fluxetune" to Color(0xFF9D6BFF),
    "Biru" to Color(0xFF5EA8FF),
    "Teal" to Color(0xFF2DD4BF),
    "Hijau" to Color(0xFF4ADE80),
    "Kuning" to Color(0xFFFACC15),
    "Oranye" to Color(0xFFFB923C),
    "Pink" to Color(0xFFF472B6),
    "Merah" to Color(0xFFF87171),
    "Putih" to Color(0xFFE0E0E0),
)

private fun onColorFor(color: Color): Color =
    if (color.luminance() > 0.45f) Color.Black else Color.White

/**
 * Lay a Fluxetune concept over the current scheme. [accent] (dynamic from
 * album art or a manual pick) drives primary/tertiary in every concept.
 * Pure black wins for background/surface so AMOLED stays truly black.
 */
fun ColorScheme.fluxConcept(
    concept: FluxThemeConcept,
    accent: Color?,
    pureBlack: Boolean,
): ColorScheme {
    val lit = accent ?: primary
    val base = when (concept) {
        FluxThemeConcept.DEFAULT -> this
        FluxThemeConcept.LIQUID_GLASS -> copy(
            background = Color(0xFF0B0714),
            surface = Color.White.copy(alpha = 0.07f),
            surfaceVariant = Color.White.copy(alpha = 0.10f),
            surfaceContainerLowest = Color.White.copy(alpha = 0.04f),
            surfaceContainerLow = Color.White.copy(alpha = 0.06f),
            surfaceContainer = Color.White.copy(alpha = 0.08f),
            surfaceContainerHigh = Color.White.copy(alpha = 0.12f),
            surfaceContainerHighest = Color.White.copy(alpha = 0.16f),
            outline = Color.White.copy(alpha = 0.38f),
            outlineVariant = Color.White.copy(alpha = 0.18f),
        )
        FluxThemeConcept.NEOBRUTALISM -> copy(
            background = Color(0xFF141414),
            surface = Color(0xFF1E1E1E),
            surfaceVariant = Color(0xFF262626),
            surfaceContainerLowest = Color(0xFF101010),
            surfaceContainerLow = Color(0xFF1A1A1A),
            surfaceContainer = Color(0xFF1E1E1E),
            surfaceContainerHigh = Color(0xFF2A2A2A),
            surfaceContainerHighest = Color(0xFF333333),
            outline = Color.White,
            outlineVariant = Color.White.copy(alpha = 0.65f),
        )
        FluxThemeConcept.NEUMORPHISM -> copy(
            background = Color(0xFF23262B),
            surface = Color(0xFF26292F),
            surfaceVariant = Color(0xFF2B2F36),
            surfaceContainerLowest = Color(0xFF1E2126),
            surfaceContainerLow = Color(0xFF22252B),
            surfaceContainer = Color(0xFF26292F),
            surfaceContainerHigh = Color(0xFF2D3139),
            surfaceContainerHighest = Color(0xFF343943),
            outline = Color.White.copy(alpha = 0.14f),
            outlineVariant = Color.White.copy(alpha = 0.08f),
        )
        FluxThemeConcept.CLAYMORPHISM -> copy(
            background = Color(0xFF1B1426),
            surface = Color(0xFF2A2138),
            surfaceVariant = Color(0xFF342A47),
            surfaceContainerLowest = Color(0xFF171021),
            surfaceContainerLow = Color(0xFF241B33),
            surfaceContainer = Color(0xFF2A2138),
            surfaceContainerHigh = Color(0xFF3A2F52),
            surfaceContainerHighest = Color(0xFF463A63),
            outline = lit.copy(alpha = 0.45f),
            outlineVariant = lit.copy(alpha = 0.22f),
        )
    }
    val accented = if (accent == null) {
        base
    } else {
        base.copy(
            primary = lit,
            onPrimary = onColorFor(lit),
            primaryContainer = lit.copy(alpha = 0.28f).compositeOver(base.surfaceContainer),
            onPrimaryContainer = Color.White,
            tertiary = lit,
            onTertiary = onColorFor(lit),
            surfaceTint = lit,
        )
    }
    return if (pureBlack) {
        accented.copy(background = Color.Black, surface = Color.Black)
    } else {
        accented
    }
}

/** corner language per concept; null keeps Mochy's own shapes */
fun fluxShapes(concept: FluxThemeConcept): Shapes? = when (concept) {
    FluxThemeConcept.DEFAULT -> null
    FluxThemeConcept.LIQUID_GLASS -> Shapes(
        extraSmall = RoundedCornerShape(10.dp),
        small = RoundedCornerShape(14.dp),
        medium = RoundedCornerShape(20.dp),
        large = RoundedCornerShape(26.dp),
        extraLarge = RoundedCornerShape(34.dp),
    )
    FluxThemeConcept.NEOBRUTALISM -> Shapes(
        extraSmall = RoundedCornerShape(2.dp),
        small = RoundedCornerShape(4.dp),
        medium = RoundedCornerShape(6.dp),
        large = RoundedCornerShape(8.dp),
        extraLarge = RoundedCornerShape(10.dp),
    )
    FluxThemeConcept.NEUMORPHISM -> Shapes(
        extraSmall = RoundedCornerShape(8.dp),
        small = RoundedCornerShape(14.dp),
        medium = RoundedCornerShape(20.dp),
        large = RoundedCornerShape(26.dp),
        extraLarge = RoundedCornerShape(32.dp),
    )
    FluxThemeConcept.CLAYMORPHISM -> Shapes(
        extraSmall = RoundedCornerShape(14.dp),
        small = RoundedCornerShape(20.dp),
        medium = RoundedCornerShape(28.dp),
        large = RoundedCornerShape(36.dp),
        extraLarge = RoundedCornerShape(44.dp),
    )
}

// ---- custom wallpaper: decoded small and blurred once, then cached ----

private const val WallpaperFileName = "fluxetune_wallpaper.jpg"
private const val WallpaperMaxWidth = 360

fun fluxWallpaperFile(context: Context): File = File(context.filesDir, WallpaperFileName)

fun loadFluxWallpaper(context: Context): Bitmap? {
    val file = fluxWallpaperFile(context)
    if (!file.exists()) return null
    return runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
}

/**
 * Copy the picked image into app storage at most [WallpaperMaxWidth] px wide
 * with a cheap one-time box blur baked in, so drawing it later is a single
 * static bitmap with no per-frame cost. Returns false if it cannot be read.
 */
fun saveFluxWallpaper(context: Context, uri: Uri): Boolean = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, bounds)
    } ?: return false
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= WallpaperMaxWidth) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    val decoded = context.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, options)
    } ?: return false
    val scaled = if (decoded.width > WallpaperMaxWidth) {
        val height = max(1, decoded.height * WallpaperMaxWidth / decoded.width)
        Bitmap.createScaledBitmap(decoded, WallpaperMaxWidth, height, true)
    } else {
        decoded
    }
    val blurred = boxBlur(scaled, radius = 3, passes = 2)
    FileOutputStream(fluxWallpaperFile(context)).use { out ->
        blurred.compress(Bitmap.CompressFormat.JPEG, 82, out)
    }
    true
}.getOrDefault(false)

fun clearFluxWallpaper(context: Context) {
    runCatching { fluxWallpaperFile(context).delete() }
}

/** tiny separable box blur, only ever run on the small cached wallpaper */
private fun boxBlur(source: Bitmap, radius: Int, passes: Int): Bitmap {
    var current = source.copy(Bitmap.Config.ARGB_8888, true)
    repeat(passes) {
        current = blurPass(current, radius, horizontal = true)
        current = blurPass(current, radius, horizontal = false)
    }
    return current
}

private fun blurPass(source: Bitmap, radius: Int, horizontal: Boolean): Bitmap {
    val width = source.width
    val height = source.height
    val pixels = IntArray(width * height)
    source.getPixels(pixels, 0, width, 0, 0, width, height)
    val out = IntArray(width * height)
    val window = radius * 2 + 1
    for (y in 0 until height) {
        for (x in 0 until width) {
            var r = 0
            var g = 0
            var b = 0
            for (k in -radius..radius) {
                val sx = if (horizontal) (x + k).coerceIn(0, width - 1) else x
                val sy = if (horizontal) y else (y + k).coerceIn(0, height - 1)
                val pixel = pixels[sy * width + sx]
                r += (pixel shr 16) and 0xFF
                g += (pixel shr 8) and 0xFF
                b += pixel and 0xFF
            }
            out[y * width + x] = (0xFF shl 24) or ((r / window) shl 16) or
                ((g / window) shl 8) or (b / window)
        }
    }
    return Bitmap.createBitmap(out, width, height, Bitmap.Config.ARGB_8888)
}
