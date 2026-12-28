// Settings > Customisation > Tema Fluxetune: Mellifluous-style concepts
// recreated lightweight for a 4 GB phone (static colours/shapes only).

package com.mochyy.mochymusic.ui.screens.gesture

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.mochyy.mochymusic.constants.DynamicThemeKey
import com.mochyy.mochymusic.constants.FluxAccentManualKey
import com.mochyy.mochymusic.constants.FluxThemeConceptKey
import com.mochyy.mochymusic.constants.FluxWallpaperDimKey
import com.mochyy.mochymusic.constants.FluxWallpaperOpacityKey
import com.mochyy.mochymusic.constants.FluxWallpaperVersionKey
import com.mochyy.mochymusic.constants.PureBlackKey
import com.mochyy.mochymusic.constants.SelectedThemeColorKey
import com.mochyy.mochymusic.ui.screens.audiolab.LabCard
import com.mochyy.mochymusic.ui.screens.audiolab.LabColors
import com.mochyy.mochymusic.ui.screens.audiolab.LabSlider
import com.mochyy.mochymusic.ui.screens.audiolab.LabToggleRow
import com.mochyy.mochymusic.ui.theme.FluxAccentChoices
import com.mochyy.mochymusic.ui.theme.FluxThemeConcept
import com.mochyy.mochymusic.ui.theme.InterFontFamily
import com.mochyy.mochymusic.ui.theme.clearFluxWallpaper
import com.mochyy.mochymusic.ui.theme.saveFluxWallpaper
import com.mochyy.mochymusic.utils.rememberEnumPreference
import com.mochyy.mochymusic.utils.rememberPreference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FluxetuneThemeSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val (concept, setConcept) = rememberEnumPreference(
        FluxThemeConceptKey,
        defaultValue = FluxThemeConcept.DEFAULT,
    )
    val (dynamicAccent, setDynamicAccent) = rememberPreference(DynamicThemeKey, defaultValue = true)
    val (manualAccent, setManualAccent) = rememberPreference(FluxAccentManualKey, defaultValue = false)
    val (selectedColor, setSelectedColor) = rememberPreference(
        SelectedThemeColorKey,
        defaultValue = FluxAccentChoices.first().second.toArgb(),
    )
    val (pureBlack, setPureBlack) = rememberPreference(PureBlackKey, defaultValue = false)
    val (wallpaperVersion, setWallpaperVersion) = rememberPreference(FluxWallpaperVersionKey, defaultValue = 0)
    val (wallpaperOpacity, setWallpaperOpacity) = rememberPreference(FluxWallpaperOpacityKey, defaultValue = 0.55f)
    val (wallpaperDim, setWallpaperDim) = rememberPreference(FluxWallpaperDimKey, defaultValue = 0.45f)

    val wallpaperPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val saved = withContext(Dispatchers.IO) { saveFluxWallpaper(context, uri) }
                if (saved) setWallpaperVersion(wallpaperVersion + 1)
            }
        }
    }

    Column {
        Text(
            text = "Tema Fluxetune",
            style = TextStyle(
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 24.sp,
                letterSpacing = (-0.05).em,
            ),
            color = Color.White,
        )
        Spacer(Modifier.height(14.dp))
        LabCard(padding = 20.dp) {
            Text(
                "Konsep tema",
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp,
                color = LabColors.Primary,
            )
            Text(
                "Versi ringan buat HP kamu: warna dan bentuk saja, tanpa blur berat.",
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 13.sp,
                color = LabColors.Secondary,
                modifier = Modifier.padding(top = 2.dp),
            )
            Spacer(Modifier.height(14.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FluxThemeConcept.entries.forEach { option ->
                    val selected = option == concept
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (selected) Color.White else LabColors.Chip)
                            .clickable { setConcept(option) }
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                    ) {
                        Text(
                            option.label,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            color = if (selected) Color.Black else LabColors.Primary,
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                concept.desc,
                fontFamily = InterFontFamily,
                fontSize = 13.sp,
                color = LabColors.Secondary,
            )
            Spacer(Modifier.height(8.dp))
            LabToggleRow(
                title = "Aksen dinamis dari cover album",
                subtitle = "Warna aksen mengikuti lagu yang diputar",
                checked = dynamicAccent,
                onCheckedChange = { setDynamicAccent(it) },
            )
            LabToggleRow(
                title = "Hitam pekat AMOLED",
                subtitle = "Latar dan permukaan jadi hitam murni",
                checked = pureBlack,
                onCheckedChange = { setPureBlack(it) },
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "Warna aksen manual",
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                color = LabColors.Primary,
            )
            Text(
                "Memilih warna mematikan aksen dinamis.",
                fontFamily = InterFontFamily,
                fontSize = 12.sp,
                color = LabColors.Secondary,
                modifier = Modifier.padding(top = 2.dp),
            )
            Spacer(Modifier.height(12.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FluxAccentChoices.forEach { (_, color) ->
                    val selected = manualAccent && !dynamicAccent && selectedColor == color.toArgb()
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(color)
                            .then(
                                if (selected) {
                                    Modifier.border(3.dp, Color.White, CircleShape)
                                } else {
                                    Modifier.border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                                },
                            )
                            .clickable {
                                setSelectedColor(color.toArgb())
                                setManualAccent(true)
                                setDynamicAccent(false)
                            },
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            Text(
                "Wallpaper latar",
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                color = LabColors.Primary,
            )
            Text(
                if (wallpaperVersion > 0) {
                    "Wallpaper terpasang, diburamkan sekali biar ringan."
                } else {
                    "Pilih gambar buat latar aplikasi."
                },
                fontFamily = InterFontFamily,
                fontSize = 12.sp,
                color = LabColors.Secondary,
                modifier = Modifier.padding(top = 2.dp),
            )
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.White)
                        .clickable { wallpaperPicker.launch("image/*") }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Text(
                        if (wallpaperVersion > 0) "Ganti wallpaper" else "Pilih wallpaper",
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        color = Color.Black,
                    )
                }
                if (wallpaperVersion > 0) {
                    Spacer(Modifier.width(10.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(LabColors.Chip)
                            .clickable {
                                scope.launch {
                                    withContext(Dispatchers.IO) { clearFluxWallpaper(context) }
                                    setWallpaperVersion(0)
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    ) {
                        Text(
                            "Hapus",
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            color = LabColors.Primary,
                        )
                    }
                }
            }
            if (wallpaperVersion > 0) {
                Spacer(Modifier.height(14.dp))
                LabSlider(
                    label = "Kekuatan wallpaper",
                    valueText = "${(wallpaperOpacity * 100).toInt()}%",
                    value = wallpaperOpacity,
                    onValueChange = setWallpaperOpacity,
                    valueRange = 0.1f..1f,
                )
                LabSlider(
                    label = "Peredup wallpaper",
                    valueText = "${(wallpaperDim * 100).toInt()}%",
                    value = wallpaperDim,
                    onValueChange = setWallpaperDim,
                    valueRange = 0f..0.9f,
                )
            }
        }
    }
}
