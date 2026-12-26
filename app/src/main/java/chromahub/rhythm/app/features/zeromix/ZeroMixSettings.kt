/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.zeromix

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chromahub.rhythm.app.R
import chromahub.rhythm.app.shared.data.model.AppSettings
import chromahub.rhythm.app.shared.presentation.components.common.rememberSyncedSliderState
import chromahub.rhythm.app.shared.presentation.components.icons.Icon
import chromahub.rhythm.app.shared.presentation.components.icons.MaterialSymbolIcon
import chromahub.rhythm.app.shared.presentation.screens.settings.SettingsRoutes
import chromahub.rhythm.app.ui.LocalMiniPlayerPadding
import chromahub.rhythm.app.ui.theme.PRESET_THEMES
import chromahub.rhythm.app.ui.theme.getCustomColorScheme

private class SettingsEntry(val titleRes: Int, val textRes: Int, val icon: String, val route: String)

/** Settings screens that belong together, shown behind one entry of the main list. */
enum class SettingsGroup(internal val titleRes: Int) {
    NOW_PLAYING(R.string.zm_set_now_playing),
    LIBRARY(R.string.zm_library),
    IMAGES(R.string.zm_set_images),
    AUDIO(R.string.zm_set_audio);

    val route = "zeromix_group_$name"

    companion object {
        fun fromRoute(route: String?): SettingsGroup? = entries.firstOrNull { it.route == route }
    }
}

object ZeroMixSettingsRoutes {
    const val THEMES = "zeromix_themes"

    /** The complete list of settings, with search. */
    const val ALL = "zeromix_all_settings"
}

private val mainEntries = listOf(
    SettingsEntry(R.string.zm_themes_colors, R.string.zm_themes_colors_desc, "palette", ZeroMixSettingsRoutes.THEMES),
    SettingsEntry(R.string.zm_set_now_playing, R.string.zm_set_now_playing_desc, "play_arrow", SettingsGroup.NOW_PLAYING.route),
    SettingsEntry(R.string.zm_library, R.string.zm_set_library_desc, "category", SettingsGroup.LIBRARY.route),
    SettingsEntry(R.string.zm_set_images, R.string.zm_set_images_desc, "image", SettingsGroup.IMAGES.route),
    SettingsEntry(R.string.zm_set_audio, R.string.zm_set_audio_desc, "music_note", SettingsGroup.AUDIO.route),
    SettingsEntry(R.string.zm_playlists, R.string.zm_set_playlists_desc, "queue_music", SettingsRoutes.PLAYLISTS),
    SettingsEntry(R.string.zm_set_lyrics, R.string.zm_set_lyrics_desc, "lyrics", SettingsRoutes.LYRICS),
    SettingsEntry(R.string.zm_set_widgets, R.string.zm_set_widgets_desc, "widgets", SettingsRoutes.WIDGET),
    SettingsEntry(R.string.zm_set_notifications, R.string.zm_set_notifications_desc, "notifications", SettingsRoutes.NOTIFICATIONS),
    SettingsEntry(R.string.zm_set_backup, R.string.zm_set_backup_desc, "backup", SettingsRoutes.BACKUP_RESTORE),
    SettingsEntry(R.string.zm_set_advanced, R.string.zm_set_advanced_desc, "tune", ZeroMixSettingsRoutes.ALL),
    SettingsEntry(R.string.zm_about, R.string.zm_set_about_desc, "info", SettingsRoutes.ABOUT)
)

private fun entriesOf(group: SettingsGroup): List<SettingsEntry> = when (group) {
    SettingsGroup.NOW_PLAYING -> listOf(
        SettingsEntry(R.string.settings_player_customization, R.string.settings_player_customization_desc, "play_circle", SettingsRoutes.PLAYER_CUSTOMIZATION),
        SettingsEntry(R.string.settings_miniplayer_customization, R.string.settings_miniplayer_customization_desc, "music_note", SettingsRoutes.MINIPLAYER_CUSTOMIZATION),
        SettingsEntry(R.string.settings_external_player_customization, R.string.settings_external_player_customization_desc, "headphones", SettingsRoutes.EXTERNAL_PLAYER_CUSTOMIZATION),
        SettingsEntry(R.string.settings_queue, R.string.settings_queue_desc, "queue_music", SettingsRoutes.QUEUE)
    )
    SettingsGroup.LIBRARY -> listOf(
        SettingsEntry(R.string.settings_library_settings, R.string.settings_library_settings_desc, "library_music", SettingsRoutes.LIBRARY_SETTINGS),
        SettingsEntry(R.string.settings_artist_parsing, R.string.settings_artist_parsing_desc, "artist", SettingsRoutes.ARTIST_SEPARATORS),
        SettingsEntry(R.string.settings_media_scan_title, R.string.settings_media_scan_desc, "folder", SettingsRoutes.MEDIA_SCAN)
    )
    SettingsGroup.IMAGES -> listOf(
        SettingsEntry(R.string.settings_cache_management_title, R.string.settings_cache_management_desc, "image", SettingsRoutes.CACHE_MANAGEMENT),
        SettingsEntry(R.string.settings_api_management, R.string.settings_api_management_desc, "sync", SettingsRoutes.API_MANAGEMENT),
        SettingsEntry(R.string.settings_shapes, R.string.settings_shapes_desc, "category", SettingsRoutes.EXPRESSIVE_SHAPES)
    )
    SettingsGroup.AUDIO -> listOf(
        SettingsEntry(R.string.settings_playback, R.string.settings_playback_desc, "graphic_eq", SettingsRoutes.PLAYBACK),
        SettingsEntry(R.string.settings_equalizer_title, R.string.settings_equalizer_desc, "equalizer", SettingsRoutes.EQUALIZER)
    )
}

@Composable
fun ZeroMixSettingsScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    SettingsList(stringResource(R.string.zm_settings), mainEntries, onBack, onOpen)
}

@Composable
fun ZeroMixSettingsGroupScreen(group: SettingsGroup, onBack: () -> Unit, onOpen: (String) -> Unit) {
    SettingsList(stringResource(group.titleRes), entriesOf(group), onBack, onOpen)
}

@Composable
private fun SettingsList(title: String, entries: List<SettingsEntry>, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val margin = contentMargin()
    Column(Modifier.fillMaxSize().background(colors.background)) {
        ScreenTopBar(title, onBack)
        LazyColumn(
            contentPadding = PaddingValues(
                start = margin,
                end = margin,
                top = 8.dp,
                bottom = LocalMiniPlayerPadding.current.calculateBottomPadding() + 16.dp
            ),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            itemsIndexed(entries, key = { _, entry -> entry.route }) { index, entry ->
                val top = if (index == 0) 24.dp else 4.dp
                val bottom = if (index == entries.lastIndex) 24.dp else 4.dp
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(top, top, bottom, bottom))
                        .background(colors.surfaceContainer)
                        .clickable(role = Role.Button) { onOpen(entry.route) }
                        .heightIn(min = 96.dp)
                        .padding(horizontal = 24.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        icon = MaterialSymbolIcon(entry.icon),
                        contentDescription = null,
                        tint = colors.onSurface.copy(alpha = 0.8f),
                        size = 26.dp
                    )
                    Column(Modifier.padding(start = 28.dp)) {
                        Text(stringResource(entry.titleRes), color = colors.onSurface, fontSize = 18.sp, lineHeight = 24.sp)
                        Text(
                            stringResource(entry.textRes),
                            color = colors.onSurfaceVariant,
                            fontSize = 14.sp,
                            lineHeight = 19.sp
                        )
                    }
                }
            }
        }
    }
}

private enum class ColorTarget { ACCENT, HIGHLIGHT }

private const val WALLPAPER = "wallpaper"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ZeroMixThemeScreen(appSettings: AppSettings, onBack: () -> Unit, onMoreOptions: () -> Unit) {
    val prefs = appSettings.uiPrefs
    val followSystem by appSettings.useSystemTheme.collectAsState()
    val dark by appSettings.darkMode.collectAsState()
    val extraDark by appSettings.amoledTheme.collectAsState()
    val colorSource by appSettings.colorSource.collectAsState()
    val dynamicColors by appSettings.useDynamicColors.collectAsState()
    val preset by appSettings.customColorScheme.collectAsState()
    val accent by prefs.accentColor.collectAsState()
    val highlight by prefs.highlightColor.collectAsState()
    val highlightAlpha by prefs.highlightAlpha.collectAsState()
    var picking by rememberSaveable { mutableStateOf<ColorTarget?>(null) }

    val materialYou = dynamicColors || colorSource != ZeroMixDefaults.COLOR_SOURCE
    val hasWallpaperColors = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val selectTheme = { name: String ->
        if (name == WALLPAPER) {
            appSettings.setColorSource("MONET")
            appSettings.setUseDynamicColors(true)
        } else {
            appSettings.setCustomColorScheme(name)
            appSettings.setColorSource("CUSTOM")
            appSettings.setUseDynamicColors(false)
        }
    }

    val colors = MaterialTheme.colorScheme
    val margin = contentMargin()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = colors.background,
        topBar = {
            LargeTopAppBar(
                title = {
                    // The same title is drawn twice: large below the bar, and small inside it once scrolled.
                    val large = LocalTextStyle.current.fontSize > 24.sp
                    Text(
                        text = stringResource(R.string.zm_themes_colors),
                        modifier = if (large) Modifier.padding(start = margin - 16.dp) else Modifier,
                        fontSize = if (large) 34.sp else TextUnit.Unspecified,
                        fontWeight = FontWeight.Medium
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        SymbolIcon(MaterialSymbolIcon("arrow_back"), stringResource(R.string.zm_back), tint = colors.onSurface.copy(alpha = 0.8f))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.background,
                    scrolledContainerColor = colors.surfaceContainer
                ),
                scrollBehavior = scrollBehavior
            )
        }
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 16.dp,
                bottom = LocalMiniPlayerPadding.current.calculateBottomPadding() + 24.dp
            )
        ) {
            item {
                Box(Modifier.fillMaxWidth().padding(horizontal = margin), contentAlignment = Alignment.Center) {
                    val selected = if (followSystem) 2 else if (dark) 1 else 0
                    ThemeModeSelector(selected) { mode ->
                        appSettings.setUseSystemTheme(mode == 2)
                        if (mode != 2) appSettings.setDarkMode(mode == 1)
                    }
                }
            }
            item {
                SwitchRow(R.string.zm_material_you, R.string.zm_material_you_desc, materialYou) { on ->
                    if (on) {
                        selectTheme(preset)
                    } else {
                        appSettings.setUseDynamicColors(false)
                        appSettings.setColorSource(ZeroMixDefaults.COLOR_SOURCE)
                    }
                }
            }
            item {
                val names = remember { (if (hasWallpaperColors) listOf(WALLPAPER) else emptyList()) + PRESET_THEMES.map { it.name } }
                val selected = when {
                    !materialYou -> null
                    dynamicColors || colorSource == "MONET" -> WALLPAPER
                    colorSource == "CUSTOM" -> preset
                    else -> null
                }
                val rowState = rememberLazyListState()
                LaunchedEffect(Unit) {
                    val index = names.indexOf(selected)
                    if (index > 0) rowState.scrollToItem(index - 1)
                }
                LazyRow(
                    state = rowState,
                    modifier = Modifier.selectableGroup(),
                    contentPadding = PaddingValues(horizontal = margin, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    items(names, key = { it }) { name ->
                        ThemeSwatch(name, name == selected) { selectTheme(name) }
                    }
                }
            }
            item {
                SwitchRow(R.string.zm_extra_dark, R.string.zm_extra_dark_desc, extraDark, appSettings::setAmoledTheme)
            }
            item {
                SettingRow(R.string.zm_accent, R.string.zm_accent_desc, { picking = ColorTarget.ACCENT }) { ColorDot(Color(accent)) }
            }
            item {
                SettingRow(R.string.zm_highlight, R.string.zm_highlight_desc, { picking = ColorTarget.HIGHLIGHT }) {
                    ColorDot(Color(highlight))
                }
            }
            item {
                Column(Modifier.fillMaxWidth().padding(horizontal = margin, vertical = 16.dp)) {
                    RowText(R.string.zm_highlight_alpha, R.string.zm_highlight_alpha_desc)
                    val label = stringResource(R.string.zm_highlight_alpha)
                    ThinSlider(highlightAlpha, prefs::setHighlightAlpha, Modifier.semantics { contentDescription = label })
                }
            }
            item {
                SettingRow(R.string.zm_more_appearance, R.string.zm_more_appearance_desc, onMoreOptions) {
                    SymbolIcon(MaterialSymbolIcon("arrow_forward"), null, tint = colors.onSurfaceVariant)
                }
            }
        }
    }

    picking?.let { target ->
        ColorPickerDialog(
            title = stringResource(if (target == ColorTarget.ACCENT) R.string.zm_accent else R.string.zm_highlight),
            initial = if (target == ColorTarget.ACCENT) accent else highlight,
            onDismiss = { picking = null },
            onPick = {
                if (target == ColorTarget.ACCENT) prefs.setAccentColor(it) else prefs.setHighlightColor(it)
                picking = null
            }
        )
    }
}

@Composable
private fun ThemeModeSelector(selected: Int, onSelect: (Int) -> Unit) {
    val container = MaterialTheme.colorScheme.onBackground
    val onContainer = MaterialTheme.colorScheme.background
    Row(
        Modifier
            .widthIn(max = 480.dp)
            .fillMaxWidth()
            .height(48.dp)
            .clip(CircleShape)
            .background(container)
            .padding(4.dp)
            .selectableGroup()
    ) {
        listOf(R.string.zm_theme_light, R.string.zm_theme_dark, R.string.zm_theme_system).forEachIndexed { index, label ->
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(if (index == selected) onContainer else Color.Transparent)
                    .selectable(selected = index == selected, role = Role.RadioButton) { onSelect(index) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(label),
                    color = if (index == selected) container else onContainer,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

@Composable
private fun swatchScheme(name: String): ColorScheme {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    if (name == WALLPAPER && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val context = LocalContext.current
        return if (dark) {
            androidx.compose.material3.dynamicDarkColorScheme(context)
        } else {
            androidx.compose.material3.dynamicLightColorScheme(context)
        }
    }
    return remember(name, dark) { getCustomColorScheme(name, dark) }
}

@Composable
private fun ThemeSwatch(name: String, selected: Boolean, onClick: () -> Unit) {
    val scheme = swatchScheme(name)
    val label = if (name == WALLPAPER) {
        stringResource(R.string.zm_wallpaper_colors)
    } else {
        stringResource(PRESET_THEMES.first { it.name == name }.titleRes)
    }
    val shape = RoundedCornerShape(20.dp)
    Box(
        Modifier
            .size(88.dp)
            .clip(shape)
            .background(scheme.primary.copy(alpha = 0.10f))
            .then(if (selected) Modifier.border(BorderStroke(3.dp, scheme.primary.copy(alpha = 0.7f)), shape) else Modifier)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.size(62.dp)) {
            val ring = 12.dp.toPx()
            val inset = ring / 2
            val area = Size(size.width - ring, size.height - ring)
            drawCircle(scheme.primaryContainer, radius = size.width / 2 - ring)
            listOf(scheme.primary, scheme.tertiary).forEachIndexed { half, color ->
                drawArc(
                    color = color.copy(alpha = 0.75f),
                    startAngle = 180f - half * 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = area,
                    style = Stroke(ring)
                )
            }
        }
    }
}

@Composable
private fun RowText(titleRes: Int, textRes: Int) {
    Text(stringResource(titleRes), color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp, lineHeight = 21.sp)
    Text(stringResource(textRes), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, lineHeight = 18.sp)
}

@Composable
private fun SettingRow(titleRes: Int, textRes: Int, onClick: () -> Unit, trailing: @Composable () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 92.dp)
            .padding(horizontal = contentMargin(), vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) { RowText(titleRes, textRes) }
        trailing()
    }
}

@Composable
private fun SwitchRow(titleRes: Int, textRes: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(checked, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 92.dp)
            .padding(horizontal = contentMargin(), vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) { RowText(titleRes, textRes) }
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(checkedTrackColor = colors.primary, checkedThumbColor = Color.White)
        )
    }
}

@Composable
private fun ColorDot(color: Color) {
    Box(Modifier.size(44.dp).clip(CircleShape).background(color))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThinSlider(value: Float, onValueChange: (Float) -> Unit, modifier: Modifier = Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    val rest = MaterialTheme.colorScheme.outlineVariant
    Slider(
        state = rememberSyncedSliderState(value),
        onValueChange = onValueChange,
        modifier = modifier,
        thumb = { Box(Modifier.size(14.dp).clip(CircleShape).background(accent)) },
        track = { state ->
            Canvas(Modifier.fillMaxWidth().height(2.dp)) {
                drawRect(rest)
                drawRect(accent, size = Size(size.width * state.value, size.height))
            }
        }
    )
}

internal fun parseHexColor(text: String): Int? {
    val digits = text.trim().removePrefix("#")
    if (digits.length != 6 || !digits.all { it.isDigit() || it.uppercaseChar() in 'A'..'F' }) return null
    return digits.toIntOrNull(16)?.let { it or 0xFF000000.toInt() }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColorPickerDialog(title: String, initial: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    var text by rememberSaveable { mutableStateOf("%06X".format(initial and 0xFFFFFF)) }
    val color = parseHexColor(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ZeroMixDefaults.PALETTE.forEach { option ->
                        val hex = "%06X".format(option and 0xFFFFFF)
                        Box(
                            Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(Color(option))
                                .selectable(option == color, role = Role.RadioButton) { text = hex }
                                .semantics { contentDescription = "#$hex" },
                            contentAlignment = Alignment.Center
                        ) {
                            if (option == color) {
                                SymbolIcon(
                                    MaterialSymbolIcon("check"),
                                    null,
                                    tint = if (Color(option).luminance() > 0.45f) Color.Black else Color.White
                                )
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(7) },
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                    label = { Text(stringResource(R.string.zm_custom_hex)) },
                    prefix = if (text.startsWith("#")) null else ({ Text("#") }),
                    trailingIcon = { color?.let { Box(Modifier.size(24.dp).clip(CircleShape).background(Color(it))) } },
                    isError = color == null,
                    singleLine = true
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { color?.let(onPick) }, enabled = color != null) { Text(stringResource(R.string.zm_ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.zm_cancel)) } }
    )
}
