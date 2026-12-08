package com.nejuni.lsd

import android.content.Context
import android.os.Environment
import android.os.StatFs
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.BookmarkRemove
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderShared
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt

/**
 * Full iOS 26/27 Liquid Glass Settings sheet adapted for lsd:
 * Theme picker (Pure Liquid + Pure Liquid Light + Lsd + 20 palettes),
 * Glass intensity, Pill color strength + Live UI preview card,
 * Dual-pane typography/row density, Disable animations (battery & RAM),
 * File manager & Termux controls, and Code Editor defaults.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SettingsSheet(
    showHidden: Boolean,
    leftPath: String,
    rightPath: String,
    leftHome: String?,
    rightHome: String?,
    storageShortcuts: List<String>,
    termuxConnectedPath: String?,
    initialExpandedSection: String? = null,
    onClose: () -> Unit,
    onSelectTheme: (Themes.T) -> Unit,
    onToggleShowHidden: (Boolean) -> Unit,
    onClearHome: (isLeft: Boolean) -> Unit,
    onRemoveStorageShortcut: (String) -> Unit,
    onOpenSharedFolder: () -> Unit,
    onConnectOrOpenTermux: () -> Unit,
    onClearHistory: () -> Unit,
    onClearBookmarks: () -> Unit,
    onClearThumbs: () -> Unit,
    onPrivilegeChanged: () -> Unit = {},
    onToast: (String) -> Unit,
) {
    BackHandler { onClose() }
    LaunchedEffect(Unit) { RootManager.refreshStatusAsync() }
    val context = LocalContext.current
    val palette = G.palette
    val canvasBg = if (palette.isPureLiquid) palette.bg0H else palette.bg0
    val anim = remember { Animatable(if (G.animTransitions) 0f else 1f) }
    LaunchedEffect(G.animTransitions) {
        if (!G.animTransitions) anim.snapTo(1f)
        else anim.animateTo(1f, spring(dampingRatio = 0.86f, stiffness = 380f))
    }

    var openSection by remember(initialExpandedSection) { mutableStateOf(initialExpandedSection) }
    fun toggle(key: String) { openSection = if (openSection == key) null else key }

    var thumbCount by remember { mutableIntStateOf(Thumbs.cacheCount()) }
    val editorPrefs = remember { context.getSharedPreferences("editor", Context.MODE_PRIVATE) }
    var editorSoftWrap by remember { mutableStateOf(editorPrefs.getBoolean("softWrap", true)) }
    var editorFontSp by remember { mutableFloatStateOf(editorPrefs.getFloat("fontSp", 14f).coerceIn(8f, 32f)) }

    val stats = remember {
        runCatching {
            val sf = StatFs(Environment.getExternalStorageDirectory().path)
            val total = sf.totalBytes
            val used = (total - sf.availableBytes).coerceIn(0L, total)
            used to total
        }.getOrNull()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.56f * anim.value))
            .zIndex(20f)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationY = (1f - anim.value) * 90f
                    alpha = anim.value
                }
                .background(canvasBg)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Top bar: centered title + detached circular Close ('X') Liquid Glass button
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Text(
                    text = "Settings",
                    color = G.fg,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.Center)
                )
                LiquidCircleButton(
                    icon = Icons.Rounded.Close,
                    contentDescription = "Close Settings",
                    onClick = onClose,
                    size = 38.dp,
                    iconSize = 20.dp,
                    modifier = Modifier.align(Alignment.CenterEnd)
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                // ---- Overview card ----
                LiquidSettingsCard {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(50.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(G.badgeBg(G.folder))
                                .border(0.85.dp, G.pillBorder(G.folder, active = true), RoundedCornerShape(14.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Folder, null, tint = G.pillText(G.folder, active = true), modifier = Modifier.size(26.dp))
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("LSD File Manager", color = G.fg, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            Text("L: $leftPath", color = G.fg4, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("R: $rightPath", color = G.fg4, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    stats?.let { (used, total) ->
                        if (total > 0L) {
                            LiquidSettingsDivider()
                            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(Modifier.fillMaxWidth()) {
                                    Text("Internal storage", color = G.fg4, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                                    Text("${fmtGb(used)} / ${fmtGb(total)}", color = G.fg, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                                }
                                LiquidProgress((used.toDouble() / total.toDouble()).toFloat(), indeterminate = false, modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                }

                // ---- Section 1: APPEARANCE (matches umeos verbatim + file row options) ----
                Column {
                    LiquidSectionTitle("Appearance")
                    LiquidSettingsCard {
                        LiquidSettingsRow(
                            icon = Icons.Rounded.Palette,
                            iconTint = G.yellow,
                            title = "Theme",
                            trailingText = G.palette.name,
                            expanded = openSection == "theme",
                            onClick = { toggle("theme") },
                            trailingContent = {
                                Box(
                                    Modifier
                                        .size(12.dp)
                                        .clip(CircleShape)
                                        .background(G.yellow)
                                        .border(1.dp, G.fg.copy(alpha = 0.45f), CircleShape)
                                )
                            }
                        )
                        if (openSection == "theme") {
                            LiquidSettingsDivider(indented = true)
                            FlowRow(
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Themes.all.forEach { t ->
                                    val active = t.id == Themes.cur.id
                                    val accent = if (active) G.yellow else G.fg4
                                    Row(
                                        Modifier
                                            .liquidPressScale(target = 0.94f)
                                            .clip(Glass.pill)
                                            .background(G.pillBg(accent, active = active))
                                            .border(0.9.dp, G.pillBorder(accent, active = active), Glass.pill)
                                            .clickable { onSelectTheme(t) }
                                            .padding(horizontal = 11.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(
                                            Modifier
                                                .size(11.dp)
                                                .clip(CircleShape)
                                                .background(Color(t.folder))
                                                .border(1.dp, Color(t.panel).copy(alpha = 0.8f), CircleShape)
                                        )
                                        Text(
                                            t.name,
                                            color = if (active) G.pillText(G.yellow, active = true) else G.fg,
                                            fontSize = 12.5.sp,
                                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }

                        LiquidSettingsDivider(indented = true)

                        val glassPct = (G.glassLevel * 100f).roundToInt()
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("Liquid Glass intensity", color = G.fg, fontSize = 15.5.sp, modifier = Modifier.weight(1f))
                                Text(
                                    if (glassPct == (G.GLASS_DEFAULT * 100f).roundToInt()) "$glassPct% · Default" else "$glassPct%",
                                    color = G.pillText(G.yellow, active = true),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            LiquidSlider(
                                value = G.glassLevel,
                                onValueChange = { G.glassLevel = it },
                                onValueChangeFinished = { UiPrefs.saveGlass(context, G.glassLevel) },
                                valueRange = 0f..2f
                            )
                            if (glassPct != (G.GLASS_DEFAULT * 100f).roundToInt()) {
                                Text(
                                    "Reset to ${(G.GLASS_DEFAULT * 100f).roundToInt()}%",
                                    color = G.yellow,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.clickable {
                                        G.glassLevel = G.GLASS_DEFAULT
                                        UiPrefs.saveGlass(context, G.GLASS_DEFAULT)
                                    }
                                )
                            }
                        }

                        LiquidSettingsDivider(indented = true)

                        val pillPct = (G.pillColorStrength * 100f).roundToInt()
                        var previewSwitchOn by remember { mutableStateOf(true) }
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("Pill & accent color strength", color = G.fg, fontSize = 15.5.sp, modifier = Modifier.weight(1f))
                                Text(
                                    if (pillPct == (G.PILL_STRENGTH_DEFAULT * 100f).roundToInt()) "$pillPct% · Default" else "$pillPct%",
                                    color = G.pillText(G.yellow, active = true),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            LiquidSlider(
                                value = G.pillColorStrength,
                                onValueChange = { G.pillColorStrength = it },
                                onValueChangeFinished = { UiPrefs.savePillStrength(context, G.pillColorStrength) },
                                valueRange = 0.35f..1.50f
                            )
                            if (pillPct != (G.PILL_STRENGTH_DEFAULT * 100f).roundToInt()) {
                                Text(
                                    "Reset to ${(G.PILL_STRENGTH_DEFAULT * 100f).roundToInt()}%",
                                    color = G.yellow,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.clickable {
                                        G.pillColorStrength = G.PILL_STRENGTH_DEFAULT
                                        UiPrefs.savePillStrength(context, G.PILL_STRENGTH_DEFAULT)
                                    }
                                )
                            }

                            // Live UI preview updating immediately with Theme, Glass Intensity, Pill Strength, & Row font/compact settings
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(G.bg0.copy(alpha = 0.72f))
                                    .border(0.75.dp, G.fg.copy(alpha = 0.12f), RoundedCornerShape(16.dp))
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text("Live UI preview", color = G.fg4, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                    LiquidSwitch(
                                        checked = previewSwitchOn,
                                        onCheckedChange = { previewSwitchOn = it }
                                    )
                                }
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf("Sorted" to G.yellow, "Archive" to G.aqua, "Termux" to G.green).forEach { (label, col) ->
                                        Box(
                                            Modifier
                                                .clip(Glass.pill)
                                                .background(G.pillBg(col, active = true))
                                                .border(0.85.dp, G.pillBorder(col, active = true), Glass.pill)
                                                .padding(horizontal = 10.dp, vertical = 4.dp)
                                        ) {
                                            Text(label, color = G.pillText(col, active = true), fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                    Box(
                                        Modifier
                                            .clip(Glass.pill)
                                            .background(G.pillBg(G.yellow, active = false, enabled = false))
                                            .border(0.85.dp, G.pillBorder(G.yellow, active = false, enabled = false), Glass.pill)
                                            .padding(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text("Disabled", color = G.pillText(G.yellow, active = false, enabled = false), fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf(Icons.Rounded.ContentCut to G.yellow, Icons.Rounded.DeleteOutline to G.red).forEach { (ic, tint) ->
                                        Box(
                                            Modifier
                                                .size(30.dp)
                                                .clip(Glass.pill)
                                                .background(G.badgeBg(tint))
                                                .border(0.8.dp, G.pillBorder(tint, active = true), Glass.pill),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(ic, null, tint = G.pillText(tint, active = true), modifier = Modifier.size(15.dp))
                                        }
                                    }
                                    Spacer(Modifier.width(4.dp))
                                    // Mini dual-pane sample row reacting live to font size & compact toggle
                                    Row(
                                        Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(G.bg1.copy(alpha = 0.72f))
                                            .padding(horizontal = 6.dp, vertical = if (G.compactRows) 3.dp else 5.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            Modifier
                                                .size(if (G.compactRows) 26.dp else 30.dp)
                                                .clip(RoundedCornerShape(7.dp))
                                                .background(G.bg2.copy(alpha = 0.65f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(Icons.Rounded.Folder, null, tint = G.folder, modifier = Modifier.size(16.dp))
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        Column {
                                            Text("Google Play Store", color = G.fg, fontSize = G.fileFontSp.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text("07-12-2026  18:08", color = G.fg4, fontSize = 10.5.sp, maxLines = 1)
                                        }
                                    }
                                }
                            }
                        }

                        LiquidSettingsDivider(indented = true)

                        LiquidSettingsRow(
                            icon = Icons.Rounded.Tune,
                            iconTint = G.aqua,
                            title = "Dual-pane typography & density",
                            trailingText = "${G.fileFontSp.roundToInt()}sp",
                            expanded = openSection == "density",
                            onClick = { toggle("density") }
                        )
                        if (openSection == "density") {
                            LiquidSettingsDivider(indented = true)
                            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text("File name font size", color = G.fg, fontSize = 14.5.sp, modifier = Modifier.weight(1f))
                                    Text("${G.fileFontSp.roundToInt()} sp", color = G.pillText(G.yellow, active = true), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                }
                                LiquidSlider(
                                    value = G.fileFontSp,
                                    onValueChange = { G.fileFontSp = it },
                                    onValueChangeFinished = { UiPrefs.saveFileFontSp(context, G.fileFontSp) },
                                    valueRange = 12f..20f
                                )
                                if (G.fileFontSp.roundToInt() != G.FILE_FONT_DEFAULT.roundToInt()) {
                                    Text(
                                        "Reset to ${G.FILE_FONT_DEFAULT.roundToInt()} sp",
                                        color = G.yellow,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.clickable {
                                            G.fileFontSp = G.FILE_FONT_DEFAULT
                                            UiPrefs.saveFileFontSp(context, G.FILE_FONT_DEFAULT)
                                        }
                                    )
                                }
                            }
                            LiquidSettingsDivider(indented = true)
                            LiquidSettingsSwitchRow(
                                title = "Compact file rows",
                                subtitle = "Tighter vertical padding so more files fit per pane",
                                checked = G.compactRows,
                                onCheckedChange = { v ->
                                    G.compactRows = v
                                    UiPrefs.saveCompactRows(context, v)
                                }
                            )
                        }
                    }
                }

                // ---- Section 2: DISABLE ANIMATIONS (Battery & RAM) ----
                Column {
                    LiquidSectionTitle("Disable animations")
                    LiquidSettingsCard {
                        LiquidSettingsRow(
                            icon = Icons.Rounded.Speed,
                            iconTint = G.orange,
                            title = "Disable animations",
                            subtitle = if (G.disableAllAnimations) "All animations disabled" else "Battery & RAM optimization options",
                            expanded = openSection == "animations",
                            onClick = { toggle("animations") }
                        )
                        if (openSection == "animations") {
                            LiquidSettingsDivider(indented = true)
                            LiquidSettingsSwitchRow(
                                title = "Disable all animations",
                                subtitle = "Turns off dock springs, toggle droplets, bounce, and sheet slides",
                                checked = G.disableAllAnimations,
                                onCheckedChange = { v ->
                                    G.disableAllAnimations = v
                                    UiPrefs.saveDisableAll(context, v)
                                }
                            )
                            LiquidSettingsDivider()
                            LiquidSettingsSwitchRow(
                                title = "Disable bottom dock animation",
                                subtitle = "Instant pill switch without sliding lens spring",
                                checked = G.disableAllAnimations || G.disableDockAnimation,
                                enabled = !G.disableAllAnimations,
                                onCheckedChange = { v ->
                                    G.disableDockAnimation = v
                                    UiPrefs.saveDisableDock(context, v)
                                }
                            )
                            LiquidSettingsDivider()
                            LiquidSettingsSwitchRow(
                                title = "Disable switch droplet animation",
                                subtitle = "Skips AGSL refraction shader on toggles to save GPU power",
                                checked = G.disableAllAnimations || G.disableSwitchAnimation,
                                enabled = !G.disableAllAnimations,
                                onCheckedChange = { v ->
                                    G.disableSwitchAnimation = v
                                    UiPrefs.saveDisableSwitch(context, v)
                                }
                            )
                            LiquidSettingsDivider()
                            LiquidSettingsSwitchRow(
                                title = "Disable touch bounce & micro-drag",
                                subtitle = "Removes press squeeze and floating button drag physics",
                                checked = G.disableAllAnimations || G.disableTouchBounce,
                                enabled = !G.disableAllAnimations,
                                onCheckedChange = { v ->
                                    G.disableTouchBounce = v
                                    UiPrefs.saveDisableBounce(context, v)
                                }
                            )
                            LiquidSettingsDivider()
                            LiquidSettingsSwitchRow(
                                title = "Disable glass blur & backdrop orbs",
                                subtitle = "Disables dialog behind-blur and radial glow backdrop orbs",
                                checked = G.disableGlassBlur,
                                onCheckedChange = { v ->
                                    G.disableGlassBlur = v
                                    UiPrefs.saveDisableBlur(context, v)
                                }
                            )
                            LiquidSettingsDivider()
                            LiquidSettingsSwitchRow(
                                title = "Reduce thumbnail RAM usage",
                                subtitle = "Decodes smaller 96px thumbnails and lowers in-memory cache limit",
                                checked = G.lowRamMode,
                                onCheckedChange = { v ->
                                    G.lowRamMode = v
                                    UiPrefs.saveLowRam(context, v)
                                    thumbCount = Thumbs.cacheCount()
                                }
                            )
                        }
                    }
                }

                // ---- Section 3: FILE MANAGER ----
                Column {
                    LiquidSectionTitle("File manager")
                    LiquidSettingsCard {
                        LiquidSettingsSwitchRow(
                            title = "Show hidden files",
                            subtitle = "Display dotfiles and hidden directories in both panes",
                            checked = showHidden,
                            onCheckedChange = onToggleShowHidden
                        )
                        LiquidSettingsDivider()
                        LiquidSettingsRow(
                            icon = Icons.Rounded.FolderShared,
                            iconTint = G.aqua,
                            title = "Shared files folder",
                            subtitle = "Open temporary inbox for files sent from other apps",
                            showChevron = true,
                            onClick = { onOpenSharedFolder(); onClose() }
                        )
                        LiquidSettingsDivider(indented = true)
                        LiquidSettingsRow(
                            icon = Icons.Rounded.Terminal,
                            iconTint = G.green,
                            title = "Termux private folder",
                            subtitle = termuxConnectedPath ?: "Not connected — tap to grant folder access",
                            showChevron = true,
                            onClick = { onConnectOrOpenTermux(); onClose() }
                        )
                        if (leftHome != null) {
                            LiquidSettingsDivider(indented = true)
                            LiquidSettingsRow(
                                icon = Icons.Rounded.Folder,
                                iconTint = G.yellow,
                                title = "Left pane home",
                                subtitle = leftHome,
                                trailingText = "Clear",
                                onClick = { onClearHome(true) }
                            )
                        }
                        if (rightHome != null) {
                            LiquidSettingsDivider(indented = true)
                            LiquidSettingsRow(
                                icon = Icons.Rounded.Folder,
                                iconTint = G.yellow,
                                title = "Right pane home",
                                subtitle = rightHome,
                                trailingText = "Clear",
                                onClick = { onClearHome(false) }
                            )
                        }
                        storageShortcuts.forEach { shortcut ->
                            LiquidSettingsDivider(indented = true)
                            LiquidSettingsRow(
                                icon = Icons.Rounded.SdStorage,
                                iconTint = G.blue,
                                title = shortcut.substringAfterLast('/').ifBlank { shortcut },
                                subtitle = shortcut,
                                trailingText = "Remove",
                                onClick = { onRemoveStorageShortcut(shortcut) }
                            )
                        }
                    }
                }

                // ---- Section 3B: ROOT & SHIZUKU ----
                Column {
                    val activeBackend = RootManager.activeBackendState
                    val activeUid = RootManager.activeUidState
                    val shizukuRunning = RootManager.shizukuRunningState
                    val shizukuGranted = RootManager.shizukuGrantedState
                    val suAvailable = RootManager.suAvailableState
                    val strategy = RootManager.strategyState
                    val backendPref = RootManager.backendPrefState

                    val rootEnabled = RootManager.enabledState
                    val statusBadge = when {
                        !rootEnabled -> "Off"
                        activeBackend == ActiveBackend.ROOT -> "Root UID $activeUid"
                        activeBackend == ActiveBackend.SHIZUKU -> "Shizuku UID $activeUid"
                        else -> when {
                            suAvailable && shizukuGranted -> "Root + Shizuku ready"
                            suAvailable -> "su available"
                            shizukuGranted -> "Shizuku authorized"
                            shizukuRunning -> "Shizuku needs permission"
                            else -> "Standard"
                        }
                    }

                    LiquidSectionTitle("Root & Shizuku", trailing = statusBadge, trailingColor = if (rootEnabled && activeBackend != ActiveBackend.NONE) G.green else G.fg4)
                    LiquidSettingsCard {
                        LiquidToggleRow(
                            icon = Icons.Rounded.AdminPanelSettings,
                            iconTint = G.red,
                            title = "Enable Root & Shizuku",
                            subtitle = "Show Root / Android/data shortcuts, chmod, and elevated access",
                            checked = rootEnabled
                        ) {
                            RootManager.setEnabled(ctx, it)
                        }
                        if (rootEnabled) {
                            LiquidDivider()
                            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Elevation strategy", color = G.fg, fontSize = 15.5.sp)
                            Text(
                                "Automatic elevates on /, /data, /system, and Android/data while keeping normal storage fast.",
                                color = G.fg4,
                                fontSize = 12.5.sp,
                                lineHeight = 16.sp
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                RootStrategy.entries.forEach { st ->
                                    val selected = strategy == st
                                    val accent = if (selected) G.yellow else G.fg4
                                    Box(
                                        Modifier.clip(Glass.pill)
                                            .background(G.pillBg(accent, active = selected))
                                            .border(0.9.dp, G.pillBorder(accent, active = selected), Glass.pill)
                                            .clickable {
                                                RootManager.setStrategy(context, st)
                                                onPrivilegeChanged()
                                                onToast("Strategy: ${st.label}")
                                            }
                                            .padding(horizontal = 13.dp, vertical = 7.dp)
                                    ) {
                                        Text(
                                            st.label,
                                            color = G.pillText(accent, active = selected),
                                            fontSize = 13.sp,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }
                        LiquidSettingsDivider()
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Backend priority", color = G.fg, fontSize = 15.5.sp)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                PrivilegeBackend.entries.forEach { bp ->
                                    val selected = backendPref == bp
                                    val accent = if (selected) G.aqua else G.fg4
                                    Box(
                                        Modifier.clip(Glass.pill)
                                            .background(G.pillBg(accent, active = selected))
                                            .border(0.9.dp, G.pillBorder(accent, active = selected), Glass.pill)
                                            .clickable {
                                                RootManager.setBackendPref(context, bp)
                                                onPrivilegeChanged()
                                                onToast("Backend: ${bp.label}")
                                            }
                                            .padding(horizontal = 13.dp, vertical = 7.dp)
                                    ) {
                                        Text(
                                            bp.label,
                                            color = G.pillText(accent, active = selected),
                                            fontSize = 13.sp,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }
                        LiquidSettingsDivider(indented = true)
                        LiquidSettingsRow(
                            icon = Icons.Rounded.AdminPanelSettings,
                            iconTint = G.red,
                            title = if (activeBackend != ActiveBackend.NONE) "Reconnect elevated service" else "Test Root / Shizuku connection",
                            subtitle = if (activeBackend != ActiveBackend.NONE) "${activeBackend.label} · UID $activeUid" else if (suAvailable) "su binary detected — tap to verify root mount access" else "Checks Root (libsu) or Shizuku daemon",
                            onClick = {
                                Bg.io.execute {
                                    RootManager.disconnect()
                                    val (bk, uid) = RootManager.testOrConnect()
                                    Bg.main.post {
                                        if (bk != ActiveBackend.NONE) {
                                            onPrivilegeChanged()
                                            onToast("${bk.label} connected (UID $uid)")
                                        } else {
                                            onToast("Neither Root nor Shizuku granted")
                                        }
                                    }
                                }
                            }
                        )
                        LiquidSettingsDivider(indented = true)
                        LiquidSettingsRow(
                            icon = Icons.Rounded.Android,
                            iconTint = G.green,
                            title = "Shizuku access",
                            subtitle = when {
                                !shizukuRunning -> "Shizuku service is not running"
                                shizukuGranted -> "Authorized — ready for Android/data & shell access"
                                else -> "Running — tap to request Shizuku permission"
                            },
                            trailingText = when {
                                !shizukuRunning -> "Offline"
                                shizukuGranted -> "Granted"
                                else -> "Grant"
                            },
                            onClick = {
                                if (!shizukuRunning) {
                                    onToast("Start Shizuku app first")
                                } else if (shizukuGranted) {
                                    Bg.io.execute {
                                        val (bk, uid) = RootManager.testOrConnect()
                                        Bg.main.post {
                                            if (bk != ActiveBackend.NONE) {
                                                onPrivilegeChanged()
                                                onToast("${bk.label} connected (UID $uid)")
                                            }
                                        }
                                    }
                                } else {
                                    RootManager.requestShizukuPermission { granted ->
                                        onToast(if (granted) "Shizuku permission granted" else "Shizuku permission denied")
                                        if (granted) onPrivilegeChanged()
                                    }
                                }
                            }
                        )
                        }
                    }
                }

                // ---- Section 4: TEXT & CODE EDITOR ----
                Column {
                    LiquidSectionTitle("Code editor")
                    LiquidSettingsCard {
                        LiquidSettingsSwitchRow(
                            title = "Soft wrap long lines",
                            subtitle = "Wrap lines inside viewport without horizontal scrolling",
                            checked = editorSoftWrap,
                            onCheckedChange = { v ->
                                editorSoftWrap = v
                                editorPrefs.edit().putBoolean("softWrap", v).apply()
                            }
                        )
                        LiquidSettingsDivider()
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Code, null, tint = G.pillText(G.aqua, active = true), modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(10.dp))
                                Text("Editor font size", color = G.fg, fontSize = 15.5.sp, modifier = Modifier.weight(1f))
                                Text("${editorFontSp.roundToInt()} sp", color = G.pillText(G.yellow, active = true), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                            LiquidSlider(
                                value = editorFontSp,
                                onValueChange = { editorFontSp = it },
                                onValueChangeFinished = { editorPrefs.edit().putFloat("fontSp", editorFontSp).apply() },
                                valueRange = 8f..32f
                            )
                        }
                    }
                }

                // ---- Section 5: CLEANUP & CACHE ----
                Column {
                    LiquidSectionTitle("Storage & cleanup")
                    LiquidSettingsCard {
                        LiquidSettingsRow(
                            icon = Icons.Rounded.Visibility,
                            iconTint = G.aqua,
                            title = "Clear thumbnail cache",
                            subtitle = "$thumbCount cached image/video/APK thumbnails in memory",
                            titleColor = G.pillText(G.aqua, active = true),
                            onClick = {
                                onClearThumbs()
                                thumbCount = Thumbs.cacheCount()
                                onToast("Thumbnail cache cleared")
                            }
                        )
                        LiquidSettingsDivider(indented = true)
                        LiquidSettingsRow(
                            icon = Icons.Rounded.History,
                            iconTint = G.orange,
                            title = "Clear folder history",
                            onClick = {
                                onClearHistory()
                                onToast("Folder history cleared")
                            }
                        )
                        LiquidSettingsDivider(indented = true)
                        LiquidSettingsRow(
                            icon = Icons.Rounded.BookmarkRemove,
                            iconTint = G.red,
                            title = "Clear all bookmarks",
                            titleColor = G.pillText(G.red, active = true),
                            onClick = {
                                onClearBookmarks()
                                onToast("Bookmarks cleared")
                            }
                        )
                    }
                }

                Spacer(Modifier.height(24.dp))
            }
        }
    }
}
