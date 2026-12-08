package com.nejuni.lsd

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Environment
import android.os.StatFs
import android.webkit.MimeTypeMap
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkRemove
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FolderShared
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/* ========================================================================== *
 * Storage Drawer Overlay (Liquid Glass slide-from-left sheet)
 * ========================================================================== */

@Composable
internal fun StorageDrawerOverlay(
    rootPath: String,
    sdCards: List<Pair<String, File>>,
    storageShortcuts: List<String>,
    termuxConnected: Boolean,
    onDismiss: () -> Unit,
    onNavigate: (File) -> Unit,
    onAddLocalStorage: () -> Unit,
    onOpenTermux: () -> Unit,
    onOpenEditor: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    BackHandler { onDismiss() }
    val palette = G.palette
    val anim = remember { Animatable(if (G.animTransitions) 0f else 1f) }
    LaunchedEffect(G.animTransitions) {
        if (!G.animTransitions) anim.snapTo(1f)
        else anim.animateTo(1f, spring(dampingRatio = 0.86f, stiffness = 400f))
    }

    val stats = remember(rootPath) {
        runCatching {
            val sf = StatFs(rootPath)
            val total = sf.totalBytes
            val used = (total - sf.availableBytes).coerceIn(0L, total)
            used to total
        }.getOrNull()
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.52f * anim.value))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
            .zIndex(15f)
    ) {
        val drawerBg = if (palette.isPureLiquid) {
            if (palette.light) Color(0xFFF5F5F7).copy(alpha = 0.96f) else Color(0xFF141416).copy(alpha = 0.95f)
        } else {
            G.bg0H.copy(alpha = 0.96f)
        }
        val drawerShape = RoundedCornerShape(22.dp)
        Column(
            Modifier
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(10.dp)
                .width(272.dp)
                .fillMaxHeight()
                .graphicsLayer {
                    translationX = (anim.value - 1f) * 300f
                    alpha = anim.value
                }
                .clip(drawerShape)
                .background(drawerBg)
                .glass(drawerShape, tint = G.bg1, strength = 1.05f)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .padding(horizontal = 12.dp, vertical = 12.dp)
        ) {
            // Drawer Header
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    Modifier.size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(G.badgeBg(G.folder))
                        .border(0.85.dp, G.pillBorder(G.folder, active = true), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Folder, null, tint = G.pillText(G.folder, active = true), modifier = Modifier.size(22.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text("LSD", color = G.pillText(G.folder, active = true), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text("Dual-pane file manager", color = G.fg4, fontSize = 11.5.sp)
                }
                LiquidCircleButton(
                    icon = Icons.Rounded.Close,
                    contentDescription = "Close drawer",
                    onClick = onDismiss,
                    size = 32.dp,
                    iconSize = 16.dp
                )
            }

            stats?.let { (used, total) ->
                if (total > 0L) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(Modifier.fillMaxWidth()) {
                            Text("Internal storage", color = G.fg4, fontSize = 11.sp, modifier = Modifier.weight(1f))
                            Text("${fmtGb(used)} / ${fmtGb(total)}", color = G.fg, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                        }
                        LiquidProgress((used.toDouble() / total.toDouble()).toFloat(), indeterminate = false, modifier = Modifier.fillMaxWidth())
                    }
                }
            }

            LiquidSettingsDivider()
            Spacer(Modifier.height(4.dp))

            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SheetRow(Icons.Rounded.PhoneAndroid, "Internal storage", rootPath, tint = G.yellow) {
                    onNavigate(File(rootPath))
                    onDismiss()
                }
                sdCards.forEach { (label, dir) ->
                    SheetRow(Icons.Rounded.SdStorage, label, dir.path, tint = G.aqua) {
                        onNavigate(dir)
                        onDismiss()
                    }
                }
                if (RootManager.enabledState) {
                    val privSub = when (RootManager.activeBackendState) {
                        ActiveBackend.ROOT -> "Root active (UID ${RootManager.activeUidState})"
                        ActiveBackend.SHIZUKU -> "Shizuku active (UID ${RootManager.activeUidState})"
                        ActiveBackend.NONE -> if (RootManager.strategyState == RootStrategy.NEVER) "Disabled in Settings" else "Auto Root / Shizuku"
                    }
                    SheetRow(Icons.Rounded.AdminPanelSettings, "Root directory", "/ · $privSub", tint = G.red) {
                        onNavigate(Vfs.file("/"))
                        onDismiss()
                    }
                    SheetRow(Icons.Rounded.Android, "Android/data", "App data via Root or Shizuku", tint = G.green) {
                        onNavigate(Vfs.file("$rootPath/Android/data"))
                        onDismiss()
                    }
                }
                storageShortcuts.forEach { path ->
                    SheetRow(Icons.Rounded.FolderOpen, path.substringAfterLast('/').ifBlank { path }, path, tint = G.blue) {
                        onNavigate(Vfs.file(path))
                        onDismiss()
                    }
                }
                SheetRow(
                    Icons.Rounded.Terminal,
                    if (termuxConnected) "Termux folder" else "Connect Termux folder",
                    if (termuxConnected) Vfs.rootId ?: Vfs.TERMUX_HOME else "Browse /data/data/com.termux/files",
                    tint = G.green
                ) {
                    onOpenTermux()
                    onDismiss()
                }
                SheetRow(Icons.Rounded.Add, "Add local storage", "Pin a folder shortcut", tint = G.purple) {
                    onAddLocalStorage()
                    onDismiss()
                }
                SheetRow(Icons.Rounded.Code, "Text Editor", "Open blank scratch file", tint = G.aqua) {
                    onOpenEditor()
                    onDismiss()
                }
                SheetRow(Icons.Rounded.Settings, "Settings", "Themes, glass, preview & animations", tint = G.orange) {
                    onOpenSettings()
                    onDismiss()
                }
            }

            Spacer(Modifier.height(6.dp))
            GlassPillButton(
                text = "Minimize",
                onClick = onDismiss,
                color = G.yellow,
                modifier = Modifier.fillMaxWidth(),
                height = 38.dp
            )
        }
    }
}

/* ========================================================================== *
 * Top-right More Menu Dialog
 * ========================================================================== */

@Composable
internal fun TopMoreDialog(
    isHome: Boolean,
    onDismiss: () -> Unit,
    onSearch: () -> Unit,
    onSort: () -> Unit,
    onToggleHome: () -> Unit,
    onSharedFiles: () -> Unit,
    onSettings: () -> Unit,
) {
    GlassDialog(onDismissRequest = onDismiss) {
        Text("Pane actions", color = G.fg, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        SheetRow(Icons.Rounded.Search, "Search", "Search file names or text inside files", tint = G.yellow) {
            onDismiss(); onSearch()
        }
        SheetRow(Icons.Rounded.Sort, "Sort", "Change sort order & direction", tint = G.aqua) {
            onDismiss(); onSort()
        }
        SheetRow(
            Icons.Rounded.Home,
            if (isHome) "Remove home" else "Set as Home",
            "Remember this folder & sort on startup",
            tint = G.green
        ) {
            onDismiss(); onToggleHome()
        }
        SheetRow(Icons.Rounded.FolderShared, "Shared files", "Open private inbox from other apps", tint = G.purple) {
            onDismiss(); onSharedFiles()
        }
        SheetRow(Icons.Rounded.Settings, "Settings", "Appearance, animation & cache options", tint = G.orange) {
            onDismiss(); onSettings()
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            GlassPillButton("Cancel", onDismiss, color = G.fg, tint = G.bg3)
        }
    }
}

/* ========================================================================== *
 * Places Panel (History & Bookmarks)
 * ========================================================================== */

@Composable
internal fun PlacesDialog(
    history: List<String>,
    bookmarks: List<String>,
    onDismiss: () -> Unit,
    onOpenPath: (File) -> Unit,
    onRemoveBookmark: (String) -> Unit,
    onToast: (String) -> Unit,
) {
    var tab by remember { mutableIntStateOf(0) }
    val items = if (tab == 0) history else bookmarks
    GlassDialog(onDismissRequest = onDismiss) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("History" to 0, "Bookmarks" to 1).forEach { (label, idx) ->
                val active = tab == idx
                val accent = if (active) G.yellow else G.fg4
                Box(
                    Modifier
                        .weight(1f)
                        .clip(Glass.pill)
                        .background(G.pillBg(accent, active = active))
                        .border(0.9.dp, G.pillBorder(accent, active = active), Glass.pill)
                        .clickable { tab = idx }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(label, color = if (active) G.pillText(G.yellow, active = true) else G.fg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Column(Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (items.isEmpty()) {
                Text(
                    if (tab == 0) "No folder history yet." else "No bookmarks saved.",
                    color = G.fg4,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(12.dp)
                )
            } else {
                items.forEach { path ->
                    val file = remember(path) { Vfs.file(path) }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(Glass.small)
                            .clickable {
                                val target = if (file.isDirectory) file else file.parentFile
                                if (target == null || !target.exists()) onToast("Location is unavailable")
                                else {
                                    onOpenPath(target)
                                    onDismiss()
                                }
                            }
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier.size(36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(G.badgeBg(if (file.isDirectory) G.folder else G.aqua)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Folder, null, tint = if (file.isDirectory) G.folder else G.fg4, modifier = Modifier.size(19.dp))
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(file.name.ifBlank { "Storage" }, color = G.fg, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(path, color = G.fg4, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (tab == 1) {
                            IconButton(onClick = { onRemoveBookmark(path) }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Rounded.DeleteOutline, "Remove bookmark", tint = G.red, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            GlassPillButton("Close", onDismiss, color = G.fg, tint = G.bg3)
        }
    }
}

/* ========================================================================== *
 * Right-Swipe Item Action Menu
 * ========================================================================== */

@Composable
internal fun ItemActionsDialog(
    title: String,
    targets: List<File>,
    allArchives: Boolean,
    allBookmarked: Boolean,
    onDismiss: () -> Unit,
    onCut: () -> Unit,
    onCopy: () -> Unit,
    onExtract: () -> Unit,
    onArchive: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onToggleBookmark: () -> Unit,
    onOpenWith: () -> Unit,
    onInfo: () -> Unit,
) {
    GlassDialog(onDismissRequest = onDismiss) {
        Text(title, color = G.fg, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(8.dp))
        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
            SheetRow(Icons.Rounded.ContentCut, "Cut", "Move into the other pane", tint = G.yellow) { onDismiss(); onCut() }
            SheetRow(Icons.Rounded.ContentCopy, "Copy", "Copy into the other pane", tint = G.aqua) { onDismiss(); onCopy() }
            if (allArchives) {
                SheetRow(Icons.Rounded.Unarchive, "Extract to", "Unpack archive into the other pane", tint = G.green) { onDismiss(); onExtract() }
            }
            SheetRow(Icons.Rounded.Archive, "Add to archive", "Pack into ZIP or TAR", tint = G.purple) { onDismiss(); onArchive() }
            if (targets.size == 1) {
                SheetRow(Icons.Rounded.DriveFileRenameOutline, "Rename", "Change file or folder name", tint = G.blue) { onDismiss(); onRename() }
            }
            SheetRow(
                if (allBookmarked) Icons.Rounded.BookmarkRemove else Icons.Rounded.Bookmark,
                if (allBookmarked) "Remove bookmark" else "Bookmark",
                "Quick shortcut in Places",
                tint = G.orange
            ) { onDismiss(); onToggleBookmark() }
            if (targets.size == 1 && !targets[0].isDirectory) {
                SheetRow(Icons.AutoMirrored.Rounded.OpenInNew, "Open with", "Choose another Android app", tint = G.fg4) { onDismiss(); onOpenWith() }
            }
            SheetRow(Icons.Rounded.Info, "Properties", "Permissions, size & checksums", tint = G.aqua) { onDismiss(); onInfo() }
            SheetRow(Icons.Rounded.DeleteOutline, "Delete", "Remove permanently", tint = G.red) { onDismiss(); onDelete() }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            GlassPillButton("Cancel", onDismiss, color = G.fg, tint = G.bg3)
        }
    }
}

/* ========================================================================== *
 * Left-Swipe Properties & More Checksums
 * ========================================================================== */

@Composable
internal fun PropertiesDialog(
    targets: List<File>,
    onDismiss: () -> Unit,
    onToast: (String) -> Unit,
    onChanged: () -> Unit = {},
) {
    val context = LocalContext.current
    var showMoreTarget by remember { mutableStateOf<File?>(null) }
    var chmodTarget by remember { mutableStateOf<Pair<File, Int>?>(null) }
    var permRev by remember { mutableIntStateOf(0) }

    fun copyVal(v: String) {
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("lsd", v))
        onToast("Copied")
    }

    chmodTarget?.let { (file, initialMode) ->
        ChmodDialog(
            fileName = file.name,
            initialMode = initialMode,
            onDismiss = { chmodTarget = null },
            onApply = { newMode ->
                chmodTarget = null
                Bg.io.execute {
                    val ok = Vfs.chmod(file, newMode)
                    Bg.main.post {
                        if (ok) {
                            permRev++
                            onChanged()
                            onToast("Permissions set to ${String.format(Locale.US, "%04o", newMode and 0x0FFF)}")
                        } else {
                            onToast("Couldn't change permissions")
                        }
                    }
                }
            }
        )
        return
    }

    if (showMoreTarget != null) {
        MorePropertiesDialog(showMoreTarget!!, onBack = { showMoreTarget = null }, onCopy = ::copyVal)
        return
    }

    if (targets.size > 1) {
        var bytes by remember(targets) { mutableLongStateOf(-1L) }
        var filesCount by remember(targets) { mutableIntStateOf(0) }
        var dirsCount by remember(targets) { mutableIntStateOf(0) }
        LaunchedEffect(targets) {
            Thread {
                var b = 0L; var fc = 0; var dc = 0
                for (f in targets) {
                    if (f.isDirectory && !FileOps.isLink(f)) {
                        val st = FileOps.stats(f); b += st.bytes; fc += st.files; dc += st.folders + 1
                    } else { b += f.length(); fc++ }
                }
                bytes = b; filesCount = fc; dirsCount = dc
            }.start()
        }
        val parents = remember(targets) { targets.map { it.parentFile?.path }.distinct() }
        val dirs = remember(targets) { targets.count { it.isDirectory && !FileOps.isLink(it) } }
        val plain = targets.size - dirs
        val singleParent = parents.singleOrNull()

        GlassDialog(onDismissRequest = onDismiss) {
            Text("Properties · ${targets.size} items", color = G.fg, style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(10.dp))
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PropRow("Selected", "${targets.size} items ($plain files, $dirs folders)") { copyVal(it) }
                if (singleParent != null) {
                    val shown = if (singleParent.endsWith("/")) singleParent else "$singleParent/"
                    PropRow("Parent", shown) { copyVal(if (singleParent.length > 1) singleParent.trimEnd('/') else singleParent) }
                } else {
                    PropRow("Parent", "Multiple locations") {}
                }
                PropRow("Total size", if (bytes < 0) "calculating…" else sizeText(bytes)) { if (bytes >= 0) copyVal(it) }
                PropRow("Total files", if (bytes < 0) "…" else filesCount.toString()) {}
                PropRow("Total folders", if (bytes < 0) "…" else dirsCount.toString()) {}
                PropRow("Newest", fmtDateFull(targets.maxOf { it.lastModified() })) { copyVal(it) }
                PropRow("Oldest", fmtDateFull(targets.minOf { it.lastModified() })) { copyVal(it) }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                GlassPillButton("Close", onDismiss, color = G.yellow)
            }
        }
    } else if (targets.size == 1) {
        val f = targets[0]
        val isDir = f.isDirectory
        var stat by remember(f.path, permRev) { mutableStateOf<PosixStat?>(null) }
        var sizeStr by remember(f.path) { mutableStateOf(if (isDir) "calculating…" else sizeText(f.length())) }
        var fileCountStr by remember(f.path) { mutableStateOf("…") }
        var folderCountStr by remember(f.path) { mutableStateOf("…") }

        LaunchedEffect(f.path, permRev) {
            Bg.io.execute {
                val loadedStat = Vfs.lstat(f)
                Bg.main.post { stat = loadedStat }
            }
        }

        LaunchedEffect(f.path) {
            if (isDir) {
                Bg.io.execute {
                    val sts = FileOps.stats(f)
                    Bg.main.post {
                        sizeStr = sizeText(sts.bytes)
                        fileCountStr = sts.files.toString()
                        folderCountStr = sts.folders.toString()
                    }
                }
            }
        }

        val mime = remember(f.path) {
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase())
        }
        val typeText = when {
            stat?.isSymlink == true -> "Symlink" + (stat?.linkTarget?.let { " -> $it" } ?: "")
            FileOps.isLink(f) -> "Symlink"
            isDir -> "Folder"
            mime != null -> "File ($mime)"
            else -> "File"
        }

        GlassDialog(onDismissRequest = onDismiss) {
            Text("Properties", color = G.fg, style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(10.dp))
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PropRow("Name", f.name) { copyVal(it) }
                f.parentFile?.let { p ->
                    val shown = if (p.path.endsWith("/")) p.path else p.path + "/"
                    PropRow("Parent", shown) { copyVal(if (p.path.length > 1) p.path.trimEnd('/') else p.path) }
                } ?: PropRow("Parent", "-") {}
                PropRow("Type", typeText) { copyVal(it) }
                PropRow("Size", sizeStr) { copyVal(it) }
                PropRow("Modified", fmtDateFull(stat?.modified?.takeIf { it > 0L } ?: f.lastModified())) { copyVal(it) }
                PropRow("Permissions", stat?.takeIf { it.mode != 0 }?.let { permString(it.mode) } ?: "?") {
                    val mode = stat?.mode ?: 0
                    if (RootManager.enabledState && mode != 0 && f !is SafFile) chmodTarget = f to mode else copyVal(it)
                }
                PropRow("Owner", stat?.takeIf { it.uid >= 0 }?.let { uidName(it.uid) } ?: "?") { copyVal(it) }
                PropRow("Group", stat?.takeIf { it.gid >= 0 }?.let { gidName(it.gid) } ?: "?") { copyVal(it) }
                if (isDir) {
                    PropRow("File count", fileCountStr) {}
                    PropRow("Folder count", folderCountStr) {}
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                val curMode = stat?.mode ?: 0
                if (RootManager.enabledState && curMode != 0 && f !is SafFile) {
                    GlassPillButton("chmod", { chmodTarget = f to curMode }, color = G.purple)
                }
                GlassPillButton("More", { showMoreTarget = f }, color = G.aqua)
                GlassPillButton("Close", onDismiss, color = G.yellow)
            }
        }
    }
}

@Composable
private fun ChmodDialog(
    fileName: String,
    initialMode: Int,
    onDismiss: () -> Unit,
    onApply: (Int) -> Unit,
) {
    var mode by remember { mutableIntStateOf(initialMode and 0x0FFF) }
    val octal = String.format(Locale.US, "%04o", mode and 0x0FFF)

    GlassDialog(onDismissRequest = onDismiss) {
        Text("Permissions", color = G.fg, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(2.dp))
        Text("$fileName · $octal", color = G.fg4, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(12.dp))

        val rows = listOf(
            "Owner" to 6,
            "Group" to 3,
            "Other" to 0,
        )
        rows.forEach { (who, shift) ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(who, color = G.fg, fontSize = 14.sp, modifier = Modifier.width(62.dp))
                listOf("Read" to 4, "Write" to 2, "Exec" to 1).forEach { (label, bit) ->
                    val mask = bit shl shift
                    val on = (mode and mask) != 0
                    val accent = if (on) G.yellow else G.fg4
                    Box(
                        Modifier.weight(1f)
                            .clip(Glass.pill)
                            .background(G.pillBg(accent, active = on))
                            .border(0.9.dp, G.pillBorder(accent, active = on), Glass.pill)
                            .clickable { mode = mode xor mask }
                            .padding(vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(label, color = if (on) G.pillText(G.yellow, active = true) else G.fg, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            GlassPillButton("Cancel", onDismiss, color = G.fg, tint = G.bg3)
            GlassPillButton("Apply", { onApply(mode) }, color = G.yellow)
        }
    }
}

@Composable
private fun MorePropertiesDialog(f: File, onBack: () -> Unit, onCopy: (String) -> Unit) {
    var st by remember(f.path) { mutableStateOf<PosixStat?>(null) }
    val hashable = f.isFile && !FileOps.isLink(f)
    var md5 by remember(f.path) { mutableStateOf("calculating…") }
    var sha1 by remember(f.path) { mutableStateOf("calculating…") }
    var sha256 by remember(f.path) { mutableStateOf("calculating…") }

    LaunchedEffect(f.path) {
        Bg.io.execute {
            val loaded = Vfs.lstat(f)
            Bg.main.post { st = loaded }
        }
    }

    DisposableEffect(f.path) {
        val stop = AtomicBoolean(false)
        if (hashable) {
            Thread {
                try {
                    val d1 = MessageDigest.getInstance("MD5")
                    val d2 = MessageDigest.getInstance("SHA-1")
                    val d3 = MessageDigest.getInstance("SHA-256")
                    Vfs.openIn(f).use { input ->
                        val buf = ByteArray(256 * 1024)
                        while (!stop.get()) {
                            val n = input.read(buf)
                            if (n < 0) break
                            d1.update(buf, 0, n)
                            d2.update(buf, 0, n)
                            d3.update(buf, 0, n)
                        }
                    }
                    if (!stop.get()) {
                        md5 = hexBytes(d1.digest())
                        sha1 = hexBytes(d2.digest())
                        sha256 = hexBytes(d3.digest())
                    }
                } catch (_: Throwable) {
                    md5 = "?"; sha1 = "?"; sha256 = "?"
                }
            }.start()
        }
        onDispose { stop.set(true) }
    }

    GlassDialog(onDismissRequest = onBack) {
        Text("More details", color = G.fg, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(10.dp))
        Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            PropRow("Path", f.path) { onCopy(it) }
            val real = st?.realPath ?: runCatching { f.canonicalPath }.getOrNull()
            real?.takeIf { it != f.path }?.let { PropRow("Real path", it) { onCopy(it) } }
            st?.linkTarget?.let { PropRow("Link to", it) { onCopy(it) } }
            val stat = st
            if (stat != null) {
                if (stat.atime > 0L) PropRow("Accessed", fmtDateFull(stat.atime)) {}
                if (stat.ctime > 0L) PropRow("Changed", fmtDateFull(stat.ctime)) {}
                if (stat.ino > 0L) PropRow("Inode", stat.ino.toString()) {}
                if (stat.nlink > 0L) PropRow("Links", stat.nlink.toString()) {}
                PropRow(
                    "Access",
                    (if (stat.canRead) "read" else "no read") + ", " +
                        (if (stat.canWrite) "write" else "no write") + ", " +
                        (if (stat.canExecute) "execute" else "no execute")
                ) {}
            } else {
                PropRow(
                    "Access",
                    (if (f.canRead()) "read" else "no read") + ", " +
                        (if (f.canWrite()) "write" else "no write") + ", " +
                        (if (f.canExecute()) "execute" else "no execute")
                ) {}
            }
            PropRow("Hidden", if (f.name.startsWith(".")) "yes" else "no") {}
            if (hashable) {
                PropRow("MD5", md5, mono = true) { if (md5 != "calculating…" && md5 != "?") onCopy(md5) }
                PropRow("SHA-1", sha1, mono = true) { if (sha1 != "calculating…" && sha1 != "?") onCopy(sha1) }
                PropRow("SHA-256", sha256, mono = true) { if (sha256 != "calculating…" && sha256 != "?") onCopy(sha256) }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            GlassPillButton("Close", onBack, color = G.yellow)
        }
    }
}

@Composable
private fun PropRow(label: String, value: String, mono: Boolean = false, onTap: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { onTap(value) }.padding(vertical = 4.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(label, color = G.fg4, fontSize = 13.sp, modifier = Modifier.width(96.dp))
        Text(
            value,
            color = G.fg,
            fontSize = if (mono) 11.5.sp else 13.5.sp,
            fontFamily = if (mono) FontFamily.Monospace else LsdFontFamily,
            modifier = Modifier.weight(1f)
        )
    }
}

/* ========================================================================== *
 * Sort, Search & Input Dialogs
 * ========================================================================== */

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SortDialog(
    initialLeftActive: Boolean,
    leftKey: Int,
    leftReverse: Boolean,
    rightKey: Int,
    rightReverse: Boolean,
    onDismiss: () -> Unit,
    onApply: (forLeft: Boolean, key: Int, reverse: Boolean) -> Unit,
) {
    var forLeft by remember { mutableStateOf(initialLeftActive) }
    var key by remember { mutableIntStateOf(if (initialLeftActive) leftKey else rightKey) }
    var reverse by remember { mutableStateOf(if (initialLeftActive) leftReverse else rightReverse) }

    val orderHint = when (key) {
        FileOps.SORT_SIZE -> if (reverse) "Largest -> Smallest (folders Z -> A)" else "Smallest -> Largest (folders A -> Z)"
        FileOps.SORT_DATE -> if (reverse) "Newest -> Oldest" else "Oldest -> Newest"
        FileOps.SORT_TYPE -> if (reverse) "Extension Z -> A" else "Extension A -> Z"
        else -> if (reverse) "Z -> A" else "A -> Z"
    }

    GlassDialog(onDismissRequest = onDismiss) {
        Text("Sort pane", color = G.fg, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Left pane" to true, "Right pane" to false).forEach { (label, isL) ->
                val active = forLeft == isL
                val accent = if (active) G.aqua else G.fg4
                Box(
                    Modifier.weight(1f)
                        .clip(Glass.pill)
                        .background(G.pillBg(accent, active = active))
                        .border(0.9.dp, G.pillBorder(accent, active = active), Glass.pill)
                        .clickable {
                            forLeft = isL
                            key = if (isL) leftKey else rightKey
                            reverse = if (isL) leftReverse else rightReverse
                        }
                        .padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(label, color = if (active) G.pillText(G.aqua, active = true) else G.fg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Name" to FileOps.SORT_NAME, "Size" to FileOps.SORT_SIZE, "Date" to FileOps.SORT_DATE, "Type" to FileOps.SORT_TYPE).forEach { (label, k) ->
                val active = key == k
                val accent = if (active) G.yellow else G.fg4
                Box(
                    Modifier.clip(Glass.pill)
                        .background(G.pillBg(accent, active = active))
                        .border(0.9.dp, G.pillBorder(accent, active = active), Glass.pill)
                        .clickable { key = k }
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Text(label, color = if (active) G.pillText(G.yellow, active = true) else G.fg, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth()
                .clickable { val next = !reverse; reverse = next }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("Reverse order", color = G.fg, fontSize = 15.sp)
                Text(orderHint, color = G.fg4, fontSize = 11.5.sp)
            }
            LiquidSwitch(checked = reverse, onCheckedChange = { reverse = it })
        }
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            GlassPillButton("Cancel", onDismiss, color = G.fg, tint = G.bg3)
            GlassPillButton("Apply", { onApply(forLeft, key, reverse); onDismiss() }, color = G.yellow)
        }
    }
}

@Composable
internal fun SearchDialog(
    folderLabel: String,
    initialQuery: String,
    initialInFiles: Boolean,
    wasSearching: Boolean,
    onDismiss: () -> Unit,
    onClear: () -> Unit,
    onSearch: (query: String, inFiles: Boolean) -> Unit,
) {
    var queryField by remember {
        mutableStateOf(TextFieldValue(initialQuery, selection = TextRange(0, initialQuery.length)))
    }
    var inFiles by remember { mutableStateOf(initialInFiles) }
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) {
        delay(60)
        runCatching { focusRequester.requestFocus() }
        keyboard?.show()
    }

    GlassDialog(onDismissRequest = onDismiss, autoKeyboard = true) {
        Text("Search in $folderLabel", color = G.fg, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("File names" to false, "In-file text" to true).forEach { (label, inside) ->
                val active = inFiles == inside
                val accent = if (active) G.yellow else G.fg4
                Box(
                    Modifier.weight(1f)
                        .clip(Glass.pill)
                        .background(G.pillBg(accent, active = active))
                        .border(0.9.dp, G.pillBorder(accent, active = active), Glass.pill)
                        .clickable { inFiles = inside }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(label, color = if (active) G.pillText(G.yellow, active = true) else G.fg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = queryField,
            onValueChange = { queryField = it },
            label = { Text(if (inFiles) "Text inside files" else "File or folder name") },
            singleLine = true,
            shape = Glass.small,
            colors = glassFieldColors(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                onSearch(queryField.text.trim(), inFiles)
                onDismiss()
            }),
            modifier = Modifier.fillMaxWidth().focusRequester(focusRequester)
        )
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            if (wasSearching) {
                GlassPillButton("Clear", { onClear(); onDismiss() }, color = G.red)
            }
            GlassPillButton("Cancel", onDismiss, color = G.fg, tint = G.bg3)
            GlassPillButton("Search", { onSearch(queryField.text.trim(), inFiles); onDismiss() }, color = G.yellow)
        }
    }
}

@Composable
internal fun SingleInputDialog(
    title: String,
    label: String,
    initialValue: String = "",
    confirmLabel: String = "OK",
    selectBasename: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var field by remember {
        val sel = if (selectBasename && initialValue.isNotEmpty()) {
            val dot = initialValue.lastIndexOf('.')
            val end = if (dot > 0) dot else initialValue.length
            TextRange(0, end)
        } else {
            TextRange(initialValue.length)
        }
        mutableStateOf(TextFieldValue(initialValue, selection = sel))
    }
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) {
        delay(60)
        runCatching { focusRequester.requestFocus() }
        keyboard?.show()
    }

    GlassDialog(onDismissRequest = onDismiss, autoKeyboard = true) {
        Text(title, color = G.fg, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = field,
            onValueChange = { field = it },
            label = { Text(label) },
            singleLine = true,
            shape = Glass.small,
            colors = glassFieldColors(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                if (field.text.isNotBlank()) {
                    onConfirm(field.text)
                    onDismiss()
                }
            }),
            modifier = Modifier.fillMaxWidth().focusRequester(focusRequester)
        )
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            GlassPillButton("Cancel", onDismiss, color = G.fg, tint = G.bg3)
            GlassPillButton(confirmLabel, { onConfirm(field.text); onDismiss() }, color = G.yellow, enabled = field.text.isNotBlank())
        }
    }
}

@Composable
internal fun ArchiveCreateDialog(
    onDismiss: () -> Unit,
    onConfirm: (name: String, format: String) -> Unit,
) {
    var nameField by remember { mutableStateOf(TextFieldValue("")) }
    var format by remember { mutableStateOf(ArchiveOps.ZIP) }
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) {
        delay(60)
        runCatching { focusRequester.requestFocus() }
        keyboard?.show()
    }

    GlassDialog(onDismissRequest = onDismiss, autoKeyboard = true) {
        Text("Create archive", color = G.fg, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(ArchiveOps.ZIP to "ZIP", ArchiveOps.TAR to "TAR").forEach { (fmt, label) ->
                val active = format == fmt
                val accent = if (active) G.yellow else G.fg4
                Box(
                    Modifier.weight(1f)
                        .clip(Glass.pill)
                        .background(G.pillBg(accent, active = active))
                        .border(0.9.dp, G.pillBorder(accent, active = active), Glass.pill)
                        .clickable { format = fmt }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(label, color = if (active) G.pillText(G.yellow, active = true) else G.fg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = nameField,
            onValueChange = { nameField = it },
            label = { Text("Archive name") },
            singleLine = true,
            shape = Glass.small,
            colors = glassFieldColors(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                if (nameField.text.isNotBlank()) {
                    onConfirm(nameField.text.trim(), format)
                    onDismiss()
                }
            }),
            modifier = Modifier.fillMaxWidth().focusRequester(focusRequester)
        )
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            GlassPillButton("Cancel", onDismiss, color = G.fg, tint = G.bg3)
            GlassPillButton("Create", { onConfirm(nameField.text.trim(), format); onDismiss() }, color = G.yellow, enabled = nameField.text.isNotBlank())
        }
    }
}

/* ========================================================================== *
 * Property Formatting Helpers
 * ========================================================================== */

private fun sizeText(b: Long): String = fmtSize(b) + " (" + String.format(Locale.US, "%,d", b) + ")"

private fun hexBytes(b: ByteArray): String = buildString(b.size * 2) {
    for (x in b) append(String.format(Locale.US, "%02x", x.toInt() and 0xFF))
}

private fun permString(mode: Int): String {
    val t = when (mode and 0xF000) {
        0x4000 -> 'd'; 0xA000 -> 'l'; 0x8000 -> '-'; 0x2000 -> 'c'; 0x6000 -> 'b'; 0x1000 -> 'p'; 0xC000 -> 's'; else -> '?'
    }
    fun tri(shift: Int, special: Boolean, sc: Char): String {
        val r = if ((mode and (4 shl shift)) != 0) 'r' else '-'
        val w = if ((mode and (2 shl shift)) != 0) 'w' else '-'
        val xOn = (mode and (1 shl shift)) != 0
        val x = if (special) (if (xOn) sc else sc.uppercaseChar()) else (if (xOn) 'x' else '-')
        return "$r$w$x"
    }
    return t + tri(6, (mode and 0x800) != 0, 's') +
        tri(3, (mode and 0x400) != 0, 's') +
        tri(0, (mode and 0x200) != 0, 't') +
        String.format(Locale.US, "(%04o)", mode and 0xFFF)
}

private fun uidName(uid: Int): String = when {
    uid == 0 -> "root"; uid == 1000 -> "system"; uid == 2000 -> "shell"; uid == 1023 -> "media_rw"; uid == 1013 -> "media"
    uid >= 10000 -> {
        val app = uid % 100000; val user = uid / 100000
        if (app >= 10000) "u${user}_a${app - 10000}" else uid.toString()
    }
    else -> uid.toString()
}

private fun gidName(gid: Int): String = when {
    gid == 0 -> "root"; gid == 1000 -> "system"; gid == 2000 -> "shell"; gid == 1023 -> "media_rw"
    gid == 1015 -> "sdcard_rw"; gid == 1028 -> "sdcard_r"; gid == 1078 -> "ext_data_rw"; gid == 1079 -> "ext_obb_rw"
    gid == 9997 -> "everybody"; gid == 3003 -> "inet"
    gid in 10000..19999 -> "u0_a${gid - 10000}"
    gid in 20000..29999 -> "u0_a${gid - 20000}_cache"
    gid in 50000..59999 -> "all_a${gid - 50000}"
    else -> gid.toString()
}
