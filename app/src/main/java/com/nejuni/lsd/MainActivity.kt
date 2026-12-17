package com.nejuni.lsd

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.Settings
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import java.io.File
import kotlin.math.abs

class MainActivity : ComponentActivity() {

    var showHidden by mutableStateOf(true)
        private set

    private lateinit var left: Pane
    private lateinit var right: Pane
    private var activePaneState by mutableStateOf<Pane?>(null)
    private val active: Pane get() = activePaneState ?: left

    private var panesReady by mutableStateOf(false)
    private var hasStorageAccess by mutableStateOf(false)
    private var askedNotif = false
    private var openSharedWhenReady = false
    private val STORAGE_PICKER_REQUEST = 2401
    private val TERMUX_PICKER_REQUEST = 2402

    // Live UI state
    private var drawerOpen by mutableStateOf(false)
    private var settingsOpen by mutableStateOf(false)
    private var moreMenuOpen by mutableStateOf(false)
    private var placesOpen by mutableStateOf(false)
    private var streamDialogOpen by mutableStateOf(false)
    private var createDialogOpen by mutableStateOf(false)
    private var goToDialogOpen by mutableStateOf(false)
    private var searchDialogOpen by mutableStateOf(false)
    private var sortDialogOpen by mutableStateOf(false)

    private var itemMenuTarget by mutableStateOf<Pair<Pane, Entry>?>(null)
    private var propsTargets by mutableStateOf<List<File>?>(null)
    private var renameTarget by mutableStateOf<File?>(null)
    private var deleteTargets by mutableStateOf<List<File>?>(null)
    private var extractTarget by mutableStateOf<Pair<Pane, List<File>>?>(null)
    private var archiveTargets by mutableStateOf<Pair<Pane, List<File>>?>(null)
    private var genericTextTarget by mutableStateOf<File?>(null)
    private var receivingShareName by mutableStateOf<String?>(null)

    private var opRunning by mutableStateOf(false)
    private var opTitle by mutableStateOf("")
    private var opDetail by mutableStateOf("")
    private var opPct by mutableIntStateOf(0)
    private var opIndet by mutableStateOf(true)

    private var prefsVersion by mutableIntStateOf(0)

    private companion object {
        var pendingLeft: File? = null
        var pendingRight: File? = null
        var pendingActiveRight = false
        var pendingReopenSettings = false
        var pendingLeftSort: Pair<Int, Boolean>? = null
        var pendingRightSort: Pair<Int, Boolean>? = null
        val VIDEO_EXTENSIONS = setOf("mp4", "mkv", "webm", "avi", "mov", "m4v", "3gp", "ts", "m2ts", "mpg", "mpeg", "vob", "ogv", "wmv", "flv", "f4v", "mpe", "m2v", "mts", "divx", "xvid", "asf", "rm", "rmvb", "mxf", "roq", "nsv", "yuv", "y4m", "ivf", "vp8", "vp9", "av1", "h264", "h265", "hevc")
        val AUDIO_EXTENSIONS = setOf("mp3", "m4a", "aac", "flac", "wav", "ogg", "oga", "opus", "wma", "aiff", "aif", "ape", "alac", "ac3", "eac3", "dts", "mka", "mid", "midi", "amr", "au", "caf", "tta", "wv", "mpc", "tak", "spx", "ra")
    }

    private val rootPath: String get() = Environment.getExternalStorageDirectory().path

    override fun onCreate(savedInstanceState: Bundle?) {
        Themes.apply(this)
        UiPrefs.load(this)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        showHidden = getSharedPreferences("lsd", MODE_PRIVATE).getBoolean("showHidden", true)
        Vfs.init(this)
        hasStorageAccess = Environment.isExternalStorageManager()

        if (hasStorageAccess) {
            initPanes()
        }

        OpService.onProgress = { title, detail, pct, indet ->
            if (OpService.running) {
                opRunning = true
                opTitle = title
                opDetail = detail
                opPct = pct
                opIndet = indet
            }
        }
        if (OpService.running) {
            opRunning = true
            opTitle = OpService.lastTitle
            opDetail = OpService.lastDetail
            opPct = OpService.lastPct
            opIndet = OpService.lastIndeterminate
        }
        OpService.onFinished = {
            opRunning = false
            if (panesReady) {
                left.load()
                right.load()
            }
        }

        if (savedInstanceState == null) {
            // "Open with lsd" on a video (yazi Enter / Ctrl+O, browsers...): play it right away, no file browser.
            if (playIncomingVideo(intent)) {
                finish()
                return
            }
            handleShare(intent)
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (SystemClock.elapsedRealtime() - MpvPlayerActivity.closedAt < 900) return
                if (!panesReady) { finish(); return }
                val holder = selPane()
                if (holder != null) { holder.clearSelection(); return }
                if (active.searching) { active.clearSearch(); return }
                if (active.dir.path != rootPath && active.goUp()) return
                finish()
            }
        })

        setContent {
            val isLightTheme = G.palette.light
            SideEffect {
                val style = if (isLightTheme) SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                else SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                window.isNavigationBarContrastEnforced = false
            }
            LsdTheme {
                LsdMainUi()
            }
        }
    }

    @Composable
    private fun LsdMainUi() {
        val currentActive = activePaneState
        val selectionPane = selPane()
        val hasSel = selectionPane != null
        val pathLabel = remember(panesReady, currentActive?.displayPath) {
            if (!panesReady || currentActive == null) "lsd"
            else {
                val p = currentActive.displayPath
                if (p.endsWith("/")) p else "$p/"
            }
        }
        val infoLabel = remember(
            panesReady, currentActive?.folders, currentActive?.files,
            currentActive?.searching, currentActive?.searchContent, currentActive?.searchQuery,
            currentActive?.searchBusy, currentActive?.isArchivePreview, currentActive?.archiveTruncated,
            currentActive?.selectionRevision, selectionPane
        ) {
            if (!panesReady || currentActive == null) "" else buildInfoLine(currentActive)
        }

        val headerBg = when {
            G.palette.isPureLiquid && !G.palette.light -> Color(0xFF0A0A0C).copy(alpha = (0.78f * G.glassLevel).coerceIn(0.42f, 0.96f))
            G.palette.isPureLiquid -> Color(0xFFF7F7FA).copy(alpha = (0.86f * G.glassLevel).coerceIn(0.55f, 0.96f))
            else -> G.bg0H.copy(alpha = (0.72f * G.glassLevel).coerceIn(0.45f, 0.96f))
        }

        GlassBackdrop {
            Column(Modifier.fillMaxSize()) {
                // Clean, full-width top bar matching Screenshot #1 spacious proportions with Liquid Glass buttons
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(headerBg)
                        .statusBarsPadding()
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LiquidCircleButton(
                            icon = Icons.Rounded.Menu,
                            contentDescription = "Menu",
                            onClick = {
                                if (panesReady) {
                                    drawerOpen = true
                                    RootManager.refreshStatusAsync()
                                }
                            },
                            size = 38.dp,
                            iconSize = 20.dp
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(enabled = panesReady) {
                                    currentActive?.let {
                                        val p = it.displayPath
                                        copyText(if (p.length > 1) p.trimEnd('/') else p)
                                    }
                                }
                                .padding(vertical = 2.dp)
                        ) {
                            Text(
                                text = pathLabel,
                                color = G.fg,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.StartEllipsis
                            )
                            Text(
                                text = infoLabel,
                                color = G.fg4,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        LiquidCircleButton(
                            icon = Icons.Rounded.MoreVert,
                            contentDescription = "More",
                            onClick = { if (panesReady) moreMenuOpen = true },
                            size = 38.dp,
                            iconSize = 20.dp
                        )
                    }
                    HorizontalDivider(thickness = 0.6.dp, color = G.palette.dividerInk)
                }

                // Dual-Pane Content: full horizontal width (no cramped pill frames!) so long filenames never squeeze
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (!hasStorageAccess) {
                        Column(
                            Modifier.fillMaxSize().padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                "lsd needs All files access to browse, copy and move your files.",
                                color = G.fg,
                                fontSize = 16.sp,
                                textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(18.dp))
                            GlassPillButton("Grant access", { requestAllFilesAccess() }, color = G.yellow)
                        }
                    } else if (panesReady) {
                        Row(Modifier.fillMaxSize()) {
                            PaneColumn(
                                pane = left,
                                isActive = currentActive === left,
                                onPaneTouch = { onPaneTouched(left) },
                                modifier = Modifier.weight(1f).fillMaxHeight()
                            )
                            Box(
                                Modifier
                                    .width(0.75.dp)
                                    .fillMaxHeight()
                                    .background(G.palette.dividerInk)
                            )
                            PaneColumn(
                                pane = right,
                                isActive = currentActive === right,
                                onPaneTouch = { onPaneTouched(right) },
                                modifier = Modifier.weight(1f).fillMaxHeight()
                            )
                        }
                    }

                    // Bottom Overlay: Transfer progress bar + Floating Liquid Glass Dock
                    Column(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .navigationBarsPadding(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (opRunning) {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 4.dp)
                                    .glass(Glass.small, tint = G.bg1, strength = 1.15f)
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(opTitle, color = G.fg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    if (!opIndet) Text("$opPct%", color = G.pillText(G.yellow, active = true), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                }
                                Text(opDetail, color = G.fg4, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                LiquidProgress(opPct / 100f, indeterminate = opIndet, modifier = Modifier.fillMaxWidth())
                            }
                        }

                        LsdBottomDock(
                            selectionActive = hasSel,
                            placesOpen = placesOpen,
                            onStream = { streamDialogOpen = true },
                            onPlaces = { placesOpen = true },
                            onSwap = { mirrorToOtherPane() },
                            onUp = { if (panesReady) active.goUp() },
                            onNewItem = { if (panesReady && !active.isArchivePreview) createDialogOpen = true },
                            onGoToFolder = { if (panesReady) goToDialogOpen = true },
                            onCopy = { stash(false) },
                            onCut = { stash(true) },
                            onSelectAll = { if (panesReady) (selPane() ?: active).selectAll() },
                            onCancelSelection = { if (panesReady) selPane()?.clearSelection() }
                        )
                    }
                }
            }

            // Overlays & Modal Dialogs
            if (drawerOpen) {
                val shortcuts = remember(prefsVersion) { loadStorageLocations() }
                val sds = remember(prefsVersion) { sdCards() }
                StorageDrawerOverlay(
                    rootPath = rootPath,
                    sdCards = sds,
                    storageShortcuts = shortcuts,
                    termuxConnected = Vfs.isGranted(),
                    onDismiss = { drawerOpen = false },
                    onNavigate = { target -> active.navigate(target) },
                    onAddLocalStorage = { addLocalStorage() },
                    onOpenTermux = { openTermux() },
                    onOpenEditor = {
                        val start = File(cacheDir, "shared").apply { mkdirs() }
                        CodeEditorActivity.openDraft(this@MainActivity, start.absolutePath)
                    },
                    onOpenSettings = { settingsOpen = true }
                )
            }

            if (settingsOpen && panesReady) {
                val shortcuts = remember(prefsVersion) { loadStorageLocations() }
                val prefs = remember(prefsVersion) { getSharedPreferences("lsd", MODE_PRIVATE) }
                SettingsSheet(
                    showHidden = showHidden,
                    leftPath = left.displayPath,
                    rightPath = right.displayPath,
                    leftHome = prefs.getString("homeLeft", null),
                    rightHome = prefs.getString("homeRight", null),
                    storageShortcuts = shortcuts,
                    termuxConnectedPath = Vfs.rootId,
                    onClose = { settingsOpen = false },
                    onSelectTheme = { th -> applyThemeSelection(th) },
                    onToggleShowHidden = { v ->
                        showHidden = v
                        getSharedPreferences("lsd", MODE_PRIVATE).edit().putBoolean("showHidden", v).apply()
                        left.load()
                        right.load()
                    },
                    onClearHome = { isLeft ->
                        val key = if (isLeft) "homeLeft" else "homeRight"
                        getSharedPreferences("lsd", MODE_PRIVATE).edit()
                            .remove(key).remove(key + "Sort").remove(key + "SortRev").apply()
                        prefsVersion++
                        toast(if (isLeft) "Left pane home cleared" else "Right pane home cleared")
                    },
                    onRemoveStorageShortcut = { sc ->
                        val p = getSharedPreferences("lsd", MODE_PRIVATE)
                        val cur = p.getStringSet("storageLocations", emptySet()).orEmpty().toMutableSet()
                        cur.remove(sc)
                        p.edit().putStringSet("storageLocations", cur).apply()
                        prefsVersion++
                    },
                    onOpenSharedFolder = { showSharedFolder() },
                    onConnectOrOpenTermux = { openTermux() },
                    onClearHistory = { saveHistory(emptyList()); prefsVersion++ },
                    onClearBookmarks = { saveBookmarks(emptyList()); prefsVersion++ },
                    onClearThumbs = { Thumbs.clear() },
                    onPrivilegeChanged = {
                        left.refreshPrivilege()
                        right.refreshPrivilege()
                        prefsVersion++
                    },
                    onToast = ::toast
                )
            }

            if (moreMenuOpen && panesReady) {
                TopMoreDialog(
                    isHome = isHome(active),
                    onDismiss = { moreMenuOpen = false },
                    onSearch = { searchDialogOpen = true },
                    onSort = { sortDialogOpen = true },
                    onToggleHome = { toggleHome(); prefsVersion++ },
                    onSharedFiles = { showSharedFolder() },
                    onSettings = { settingsOpen = true }
                )
            }

            if (placesOpen) {
                val hist = remember(prefsVersion, placesOpen) { history() }
                val marks = remember(prefsVersion, placesOpen) { bookmarks() }
                PlacesDialog(
                    history = hist,
                    bookmarks = marks,
                    onDismiss = { placesOpen = false },
                    onOpenPath = { target -> if (panesReady) active.navigate(target) },
                    onRemoveBookmark = { path ->
                        saveBookmarks(bookmarks().apply { remove(path) })
                        prefsVersion++
                    },
                    onToast = ::toast
                )
            }

            if (streamDialogOpen) {
                SingleInputDialog(
                    title = "Stream URL",
                    label = "Video or audio link",
                    confirmLabel = "Play",
                    onDismiss = { streamDialogOpen = false },
                    onConfirm = { url -> if (url.trim().isNotEmpty()) openMpv(url.trim()) }
                )
            }

            if (createDialogOpen && panesReady) {
                val parent = active.dir
                SingleInputDialog(
                    title = "New in ${parent.name.ifEmpty { "/" }}",
                    label = "Name (end with / for folder)",
                    confirmLabel = "Create",
                    onDismiss = { createDialogOpen = false },
                    onConfirm = { raw -> createEntry(parent, raw) }
                )
            }

            if (goToDialogOpen && panesReady) {
                SingleInputDialog(
                    title = "Go to folder",
                    label = "Path (e.g. /storage/emulated/0/Music)",
                    initialValue = active.displayPath,
                    confirmLabel = "Go",
                    onDismiss = { goToDialogOpen = false },
                    onConfirm = { raw -> navigateToUserInput(raw) }
                )
            }

            if (searchDialogOpen && panesReady) {
                SearchDialog(
                    folderLabel = active.dir.name.ifEmpty { "/" },
                    initialQuery = active.searchQuery ?: "",
                    initialInFiles = active.searchContent,
                    wasSearching = active.searching,
                    onDismiss = { searchDialogOpen = false },
                    onClear = { active.clearSearch() },
                    onSearch = { q, inFiles ->
                        if (q.isEmpty()) active.clearSearch()
                        else if (inFiles && active.dir is SafFile) toast("In-file search isn't available in the Termux folder")
                        else active.startSearch(q, inFiles)
                    }
                )
            }

            if (sortDialogOpen && panesReady) {
                SortDialog(
                    initialLeftActive = active === left,
                    leftKey = left.sortKey,
                    leftReverse = left.sortReverse,
                    rightKey = right.sortKey,
                    rightReverse = right.sortReverse,
                    onDismiss = { sortDialogOpen = false },
                    onApply = { forLeft, k, rev ->
                        val target = if (forLeft) left else right
                        setActive(target)
                        target.setSort(k, rev)
                    }
                )
            }

            itemMenuTarget?.let { (pane, entry) ->
                val targets = swipeTargets(pane, entry)
                val bms = remember(prefsVersion, targets) { bookmarks() }
                ItemActionsDialog(
                    title = if (targets.size > 1) "${targets.size} items" else entry.displayName,
                    targets = targets,
                    allArchives = targets.all { isArchiveFile(it) },
                    allBookmarked = targets.all { it.path in bms },
                    onDismiss = { itemMenuTarget = null },
                    onCut = { askTransfer(targets, true, pane) },
                    onCopy = { askTransfer(targets, false, pane) },
                    onExtract = {
                        val dest = otherPane(pane).dir
                        if (dest is SafFile || targets.any { it is SafFile }) {
                            toast("Extracting to or from the Termux folder isn't supported. Use shared storage.")
                        } else {
                            extractTarget = pane to targets
                        }
                    },
                    onArchive = {
                        val dest = otherPane(pane).dir
                        if (dest is SafFile || targets.any { it is SafFile }) {
                            toast("Archives can't be created from or into the Termux folder. Use shared storage.")
                        } else {
                            archiveTargets = pane to targets
                        }
                    },
                    onRename = { renameTarget = targets[0] },
                    onDelete = { deleteTargets = targets },
                    onToggleBookmark = { toggleBookmark(targets); prefsVersion++ },
                    onOpenWith = { openWithChooser(targets[0]) },
                    onInfo = { propsTargets = targets }
                )
            }

            propsTargets?.let { targets ->
                PropertiesDialog(
                    targets = targets,
                    onDismiss = { propsTargets = null },
                    onToast = ::toast,
                    onChanged = {
                        if (panesReady) {
                            left.load()
                            right.load()
                        }
                    }
                )
            }

            renameTarget?.let { f ->
                SingleInputDialog(
                    title = if (f.isDirectory) "Rename folder" else "Rename file",
                    label = "New name",
                    initialValue = f.name,
                    confirmLabel = "Rename",
                    selectBasename = !f.isDirectory,
                    onDismiss = { renameTarget = null },
                    onConfirm = { newName -> renameEntry(f, newName) }
                )
            }

            deleteTargets?.let { files ->
                val what = if (files.size == 1) "\"${files[0].name}\"" else "${files.size} items"
                GlassAlert(
                    title = "Delete",
                    message = "Delete $what permanently? This cannot be undone.",
                    confirmText = "Delete",
                    destructive = true,
                    onConfirm = { deleteTargets = null; deleteFiles(files) },
                    onDismiss = { deleteTargets = null }
                )
            }

            extractTarget?.let { (pane, archives) ->
                val destination = otherPane(pane).dir
                val what = if (archives.size == 1) archives[0].name else "${archives.size} archives"
                val destPath = if (destination.path.endsWith("/")) destination.path else destination.path + "/"
                GlassAlert(
                    title = "Extract archive",
                    message = "Extract $what into $destPath?",
                    confirmText = "Extract",
                    onConfirm = {
                        extractTarget = null
                        pane.clearSelection()
                        OpService.startExtract(this@MainActivity, archives.map { it.path }, destination.path)
                    },
                    onDismiss = { extractTarget = null }
                )
            }

            archiveTargets?.let { (pane, files) ->
                ArchiveCreateDialog(
                    onDismiss = { archiveTargets = null },
                    onConfirm = { name, format ->
                        val destination = otherPane(pane).dir
                        if (name.isNotEmpty()) OpService.startArchive(this@MainActivity, files.map { it.path }, destination.path, name, format)
                        else toast("Enter an archive name")
                    }
                )
            }

            genericTextTarget?.let { f ->
                GlassAlert(
                    title = f.name,
                    message = "Open this file in the text editor with Shell highlighting?",
                    confirmText = "Open editor",
                    onConfirm = {
                        genericTextTarget = null
                        startActivity(Intent(this@MainActivity, CodeEditorActivity::class.java).putExtra("path", f.path).putExtra("syntax", "shell"))
                    },
                    onDismiss = { genericTextTarget = null }
                )
            }

            receivingShareName?.let { msg ->
                GlassDialog(onDismissRequest = {}) {
                    Text("Receiving shared files", color = G.fg, style = androidx.compose.material3.MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(10.dp))
                    Text(msg, color = G.fg4, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(12.dp))
                    LiquidProgress(0.5f, indeterminate = true, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    private fun PaneColumn(
        pane: Pane,
        isActive: Boolean,
        onPaneTouch: () -> Unit,
        modifier: Modifier = Modifier,
    ) {
        val density = LocalDensity.current
        val swipeDistPx = remember(density) { with(density) { 40.dp.toPx() } }
        val touchSlopPx = remember(density) { with(density) { 10.dp.toPx() } }
        val fontSp = G.fileFontSp
        val subFontSp = (fontSp - 3.5f).coerceIn(9.5f, 15f)
        val vertPad = if (G.compactRows) 4.dp else 7.dp
        val tileSize = if (G.compactRows) 34.dp else 38.dp

        Column(
            modifier = modifier
                .background(if (isActive) G.fg.copy(alpha = 0.018f) else Color.Transparent)
                .pointerInput(pane) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        onPaneTouch()
                    }
                }
        ) {
            LazyColumn(
                state = pane.listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 3.dp, bottom = 92.dp)
            ) {
                items(
                    items = pane.entries,
                    key = { (if (it.isParent) "parent:" else "e:") + it.file.path + "|" + (it.archiveMember ?: "") },
                    contentType = { "entry" }
                ) { entry ->
                    val selected = pane.isSelected(entry)
                    val ext = entry.file.extension.lowercase()
                    val rowBg = if (selected) G.pillBg(G.yellow, active = true) else Color.Transparent

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(rowBg)
                            .pointerInput(entry.file.path, pane.isArchivePreview) {
                                if (entry.isParent || pane.isArchivePreview) return@pointerInput
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    var triggered = false
                                    var abortedForScroll = false
                                    while (!triggered && !abortedForScroll) {
                                        val ev = awaitPointerEvent(PointerEventPass.Main)
                                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: ev.changes.firstOrNull()
                                        if (ch == null || !ch.pressed) break
                                        val dx = ch.position.x - down.position.x
                                        val dy = ch.position.y - down.position.y
                                        if (abs(dy) > touchSlopPx && abs(dy) > abs(dx) * 1.15f) {
                                            abortedForScroll = true
                                        } else if (abs(dx) >= swipeDistPx && abs(dx) > abs(dy) * 1.35f) {
                                            triggered = true
                                            ch.consume()
                                            setActive(pane)
                                            if (dx > 0f) showItemMenu(pane, entry)
                                            else showSwipeInfo(pane, entry)
                                        }
                                    }
                                }
                            }
                            .combinedClickable(
                                onClick = { pane.onClick(entry) },
                                onLongClick = { pane.onLongClick(entry) }
                            )
                            .padding(horizontal = 5.dp, vertical = vertPad),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        EntryThumbTile(
                            entry = entry,
                            ext = ext,
                            archivePreview = pane.isArchivePreview,
                            sizeDp = tileSize,
                            onIconTap = { pane.onIconClick(entry) }
                        )
                        Spacer(Modifier.width(7.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = if (entry.isParent) ".." else entry.displayName,
                                color = G.fg,
                                fontSize = fontSp.sp,
                                lineHeight = (fontSp + 3f).sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (!entry.isParent && !pane.isArchivePreview) {
                                val baseSub = if (entry.isDir) fmtDate(entry.modified) else fmtDate(entry.modified) + "  " + fmtSize(entry.size)
                                val subText = if (pane.searching) {
                                    val parentPath = entry.file.parent ?: ""
                                    val rel = parentPath.removePrefix(pane.dir.path).trimStart('/')
                                    (if (rel.isEmpty()) "./" else "$rel/") + "  " + baseSub
                                } else baseSub
                                Text(
                                    text = subText,
                                    color = G.fg4,
                                    fontSize = subFontSp.sp,
                                    lineHeight = (subFontSp + 2.5f).sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun EntryThumbTile(
        entry: Entry,
        ext: String,
        archivePreview: Boolean,
        sizeDp: androidx.compose.ui.unit.Dp,
        onIconTap: () -> Unit,
    ) {
        val context = LocalContext.current
        val thumbKey = entry.file.path + "|" + entry.modified
        val canLoadThumb = !archivePreview && !entry.isDir && !entry.isParent && entry.file !is SafFile && Thumbs.canThumb(ext)
        var bitmap by remember(thumbKey, G.lowRamMode) {
            mutableStateOf<Bitmap?>(if (canLoadThumb) Thumbs.cachedBitmap(entry) else null)
        }

        DisposableEffect(thumbKey, canLoadThumb, G.lowRamMode) {
            if (!canLoadThumb || bitmap != null) {
                onDispose {}
            } else {
                val cancelled = java.util.concurrent.atomic.AtomicBoolean(false)
                Thumbs.loadBitmap(context, entry, ext, cancelled) { loadedBmp ->
                    if (!cancelled.get() && loadedBmp != null) bitmap = loadedBmp
                }
                onDispose { cancelled.set(true) }
            }
        }

        val tileShape = RoundedCornerShape(9.dp)
        val tileBg = if (G.palette.isPureLiquid) {
            if (G.palette.light) Color.Black.copy(alpha = 0.05f) else Color(0xFF1C1C1E)
        } else {
            G.bg0H.copy(alpha = 0.85f)
        }

        Box(
            Modifier
                .size(sizeDp)
                .clip(tileShape)
                .background(tileBg)
                .clickable(onClick = onIconTap),
            contentAlignment = Alignment.Center
        ) {
            val bmp = bitmap
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = null,
                    contentScale = if (ext == "apk") ContentScale.Fit else ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().padding(if (ext == "apk") 3.dp else 0.dp)
                )
            } else {
                Icon(
                    imageVector = if (entry.isDir) Icons.Rounded.Folder else Icons.Rounded.InsertDriveFile,
                    contentDescription = null,
                    tint = if (entry.isDir) G.folder else G.fg,
                    modifier = Modifier.size(sizeDp * 0.58f)
                )
            }
        }
    }

    // ---------- lifecycle & intents ----------

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (playIncomingVideo(intent)) return
        handleShare(intent)
    }

    override fun onResume() {
        super.onResume()
        val granted = Environment.isExternalStorageManager()
        hasStorageAccess = granted
        if (granted) {
            if (!panesReady) initPanes()
            else {
                left.load()
                right.load()
            }
            askNotificationPermission()
        }
    }

    override fun onDestroy() {
        OpService.onFinished = null
        OpService.onProgress = null
        super.onDestroy()
    }

    private fun initPanes() {
        left = Pane(this, pendingLeft ?: homeOf(true))
        right = Pane(this, pendingRight ?: homeOf(false))
        activePaneState = if (pendingActiveRight) right else left
        pendingLeft = null; pendingRight = null; pendingActiveRight = false
        restoreHomeSort(left)
        restoreHomeSort(right)
        pendingLeftSort?.let { (k, rev) -> left.restoreSort(k, rev) }
        pendingRightSort?.let { (k, rev) -> right.restoreSort(k, rev) }
        pendingLeftSort = null
        pendingRightSort = null
        panesReady = true
        left.load(true)
        right.load(true)
        onDirectoryVisited(left)
        if (pendingReopenSettings) {
            pendingReopenSettings = false
            settingsOpen = true
        }
        if (openSharedWhenReady) {
            openSharedWhenReady = false
            showSharedFolder()
        }
    }

    private fun applyThemeSelection(th: Themes.T) {
        if (th === Themes.cur) return
        if (panesReady) {
            pendingLeft = left.dir
            pendingRight = right.dir
            pendingActiveRight = active === right
            pendingLeftSort = left.sortKey to left.sortReverse
            pendingRightSort = right.sortKey to right.sortReverse
        }
        Themes.select(this, th)
        settingsOpen = false
        pendingReopenSettings = true
        recreate()
    }

    /** Plays a VIEW-intent video in the built-in mpv player. Returns true when the intent was handled. */
    private fun playIncomingVideo(i: Intent?): Boolean {
        if (i == null || !Incoming.isVideoView(this, i)) return false
        val uri = i.data ?: return false
        val source = Incoming.playableSource(this, uri)
        if (source == null) {
            toast("Can't read this video")
            return false
        }
        val title = Incoming.displayName(contentResolver, uri)?.substringAfterLast('/')
        Thumbs.clear()
        return try {
            startActivity(
                Intent(this, MpvPlayerActivity::class.java)
                    .putExtra("media", source)
                    .putExtra("title", title)
            )
            true
        } catch (_: Throwable) {
            toast("Could not open player")
            false
        }
    }

    private fun handleShare(i: Intent?) {
        if (i == null || !Incoming.isIncoming(i)) return
        if (i.action == Intent.ACTION_VIEW && i.data?.authority == "$packageName.fileprovider") {
            toast("This file is already in lsd")
            return
        }
        receivingShareName = "Saving shared files…"
        Thread {
            val r = try {
                Incoming.receive(this, i) { name -> runOnUiThread { receivingShareName = name } }
            } catch (_: Throwable) {
                Incoming.Result(0, 1)
            }
            runOnUiThread {
                receivingShareName = null
                if (r.saved > 0) {
                    toast(
                        "Received ${r.saved} " + (if (r.saved == 1) "file" else "files") +
                            (if (r.failed > 0) ", ${r.failed} failed" else "")
                    )
                    if (panesReady) showSharedFolder() else openSharedWhenReady = true
                } else {
                    toast(if (r.failed > 0) "Could not receive the shared file" else "Nothing to receive")
                }
            }
        }.start()
    }

    private fun showSharedFolder() {
        if (!panesReady) return
        active.navigate(Incoming.dir(this))
    }

    // ---------- permissions & external storage ----------

    private fun requestAllFilesAccess() {
        try {
            startActivity(
                Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))
            )
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        }
    }

    private fun loadStorageLocations(): List<String> = getSharedPreferences("lsd", MODE_PRIVATE)
        .getStringSet("storageLocations", emptySet())
        ?.toList()?.sorted() ?: emptyList()

    private fun addLocalStorage() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, STORAGE_PICKER_REQUEST)
        } catch (_: ActivityNotFoundException) {
            toast("Folder picker is unavailable")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == TERMUX_PICKER_REQUEST) {
            handleTermuxResult(resultCode, data)
            return
        }
        if (requestCode != STORAGE_PICKER_REQUEST || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        val path = try { localStoragePath(uri) } catch (_: Throwable) { null }
        if (path == null || !File(path).isDirectory) {
            toast("Choose a folder on device storage")
            return
        }
        val prefs = getSharedPreferences("lsd", MODE_PRIVATE)
        val saved = prefs.getStringSet("storageLocations", emptySet()).orEmpty().toMutableSet()
        saved.add(File(path).canonicalPath)
        prefs.edit().putStringSet("storageLocations", saved).apply()
        prefsVersion++
        if (panesReady) active.navigate(File(path))
        toast("Local storage location added")
    }

    private fun localStoragePath(uri: Uri): String? {
        if (uri.authority != "com.android.externalstorage.documents") return null
        val id = DocumentsContract.getTreeDocumentId(uri)
        val volume = id.substringBefore(':')
        val relative = id.substringAfter(':', "").trim('/')
        val volumeRoot = if (volume.equals("primary", ignoreCase = true)) {
            Environment.getExternalStorageDirectory()
        } else {
            val external = getExternalFilesDirs(null).filterNotNull().firstOrNull { candidate ->
                val marker = "/Android/data/"
                candidate.path.contains(marker) && candidate.path.substringBefore(marker).endsWith("/$volume", ignoreCase = true)
            }
            external?.let { File(it.path.substringBefore("/Android/data/")) }
                ?: File("/storage/$volume").takeIf { it.isDirectory }
        } ?: return null
        val selected = if (relative.isEmpty()) volumeRoot else File(volumeRoot, relative)
        val root = volumeRoot.canonicalPath.trimEnd(File.separatorChar)
        val result = selected.canonicalPath
        return result.takeIf { selected.isDirectory && (it == root || it.startsWith(root + File.separator)) }
    }

    private fun sdCards(): List<Pair<String, File>> {
        val result = ArrayList<Pair<String, File>>()
        try {
            val sm = getSystemService(StorageManager::class.java)
            for (v in sm.storageVolumes) {
                if (v.isPrimary || v.isEmulated) continue
                val state = v.state
                if (state != Environment.MEDIA_MOUNTED && state != Environment.MEDIA_MOUNTED_READ_ONLY) continue
                val dir = v.directory ?: continue
                val label = v.getDescription(this)
                result.add(Pair(if (label.isNullOrBlank()) dir.name else label, dir))
            }
        } catch (_: Throwable) {
        }
        if (result.isEmpty()) {
            try {
                val marker = "/Android/data/"
                for (d in getExternalFilesDirs(null)) {
                    if (d == null) continue
                    val i = d.path.indexOf(marker)
                    if (i <= 0) continue
                    val volumeRoot = File(d.path.substring(0, i))
                    if (volumeRoot.path == rootPath || volumeRoot.path.startsWith("/storage/emulated")) continue
                    if (volumeRoot.isDirectory) result.add(Pair(volumeRoot.name, volumeRoot))
                }
            } catch (_: Throwable) {
            }
        }
        return result
    }

    private fun openTermux() {
        if (!panesReady) return
        val root = Vfs.rootId
        if (!Vfs.isGranted() || root == null) {
            requestTermuxAccess()
            return
        }
        val target = if (Vfs.isSaf(Vfs.TERMUX_HOME)) Vfs.TERMUX_HOME else root
        active.navigate(Vfs.file(target))
    }

    private fun requestTermuxAccess() {
        val installed = try {
            packageManager.getPackageInfo(Vfs.TERMUX_PACKAGE, 0)
            true
        } catch (_: Throwable) {
            false
        }
        if (!installed) {
            toast("Termux is not installed")
            return
        }
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            putExtra(
                DocumentsContract.EXTRA_INITIAL_URI,
                DocumentsContract.buildDocumentUri(Vfs.TERMUX_AUTHORITY, Vfs.TERMUX_HOME)
            )
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
            )
        }
        toast("Pick the Termux folder, then tap \"Use this folder\"")
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, TERMUX_PICKER_REQUEST)
        } catch (_: ActivityNotFoundException) {
            toast("Folder picker is unavailable")
        }
    }

    private fun handleTermuxResult(resultCode: Int, data: Intent?) {
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        if (uri.authority != Vfs.TERMUX_AUTHORITY) {
            toast("Please choose the Termux folder")
            return
        }
        try {
            contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        } catch (_: Throwable) {
        }
        if (!Vfs.grant(this, uri)) {
            toast("Can't use that folder")
            return
        }
        prefsVersion++
        toast("Termux folder connected")
        openTermux()
    }

    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 && !askedNotif &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            askedNotif = true
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    // ---------- panes / header / history ----------

    fun setActive(p: Pane) {
        if (!panesReady || activePaneState === p) return
        activePaneState = p
        onSelectionChanged()
    }

    private fun onPaneTouched(p: Pane) {
        if (!panesReady || activePaneState === p) return
        activePaneState = p
        onSelectionChanged()
    }

    fun onSortChanged(p: Pane) {
        if (!panesReady) return
        if (isHome(p)) {
            getSharedPreferences("lsd", MODE_PRIVATE).edit()
                .putInt(sortKeyPref(p), p.sortKey)
                .putBoolean(sortRevPref(p), p.sortReverse)
                .apply()
        }
    }

    fun onPaneChanged(p: Pane) {
        // State objects inside Pane automatically recompose header & list
    }

    private fun otherPane(p: Pane): Pane = if (p === left) right else left

    private fun selPane(): Pane? {
        if (!panesReady) return null
        active.selectionRevision
        otherPane(active).selectionRevision
        if (active.selected.isNotEmpty()) return active
        val o = otherPane(active)
        return if (o.selected.isNotEmpty()) o else null
    }

    fun onSelectionStarting(p: Pane) {
        if (!panesReady) return
        val o = otherPane(p)
        if (o.selected.isNotEmpty()) o.clearSelection()
    }

    fun onSelectionChanged() {
        // Compose reads selPane() reactively
    }

    private fun buildInfoLine(p: Pane): String {
        val selCount = if (selPane() === p) p.selected.size else 0
        val prefix = if (selCount > 0) "$selCount selected  " else ""
        return prefix + if (p.searching) {
            "Search ${if (p.searchContent) "in files " else ""}\"${p.searchQuery}\": ${p.folders + p.files} found" + (if (p.searchBusy) " · searching…" else "")
        } else if (p.isArchivePreview) {
            "Folders: ${p.folders}  Files: ${p.files}" +
                (if (p.archiveTruncated) "  Preview limited" else "")
        } else {
            "Folders: ${p.folders}  Files: ${p.files}" + (if (selCount > 0) "" else "  Disk: ${disk()}")
        }
    }

    private fun disk(): String {
        val d = if (panesReady) active.dir else null
        val first = if (d == null || d is SafFile) filesDir.path else d.path
        for (p in listOf(first, rootPath)) {
            try {
                val sf = StatFs(p)
                val total = sf.blockCountLong * sf.blockSizeLong
                val free = sf.availableBlocksLong * sf.blockSizeLong
                return "${fmtGb(total - free)}/${fmtGb(total)}"
            } catch (_: Exception) {
            }
        }
        return "?"
    }

    private fun history(): MutableList<String> = getSharedPreferences("lsd", MODE_PRIVATE)
        .getString("folderHistory", "").orEmpty().split('\n').filter { it.isNotBlank() }.toMutableList()

    private fun saveHistory(paths: List<String>) {
        getSharedPreferences("lsd", MODE_PRIVATE).edit().putString("folderHistory", paths.take(9).joinToString("\n")).apply()
    }

    fun onDirectoryVisited(pane: Pane) {
        if (pane.isArchivePreview || pane.searching) return
        val path = pane.dir.path
        val updated = history().apply { remove(path); add(0, path) }.take(9)
        saveHistory(updated)
    }

    private fun bookmarks(): MutableList<String> = getSharedPreferences("lsd", MODE_PRIVATE)
        .getString("bookmarks", "").orEmpty().split('\n').filter { it.isNotBlank() }.toMutableList()

    private fun saveBookmarks(paths: List<String>) {
        getSharedPreferences("lsd", MODE_PRIVATE).edit().putString("bookmarks", paths.distinct().take(200).joinToString("\n")).apply()
    }

    private fun toggleBookmark(files: List<File>) {
        val paths = bookmarks()
        files.forEach { f -> if (!paths.remove(f.path)) paths.add(0, f.path) }
        saveBookmarks(paths)
        toast(if (files.size == 1 && files[0].path in paths) "Bookmarked" else "Bookmark updated")
    }

    // ---------- transfers & operations ----------

    private fun stash(cut: Boolean) {
        if (!panesReady) return
        val src = selPane()
        val f = src?.selectedFiles().orEmpty()
        if (src == null || f.isEmpty()) {
            toast("Select files first (long-press)")
            return
        }
        askTransfer(f, cut, src)
    }

    private fun askTransfer(f: List<File>, cut: Boolean, src: Pane = active) {
        if (!panesReady || f.isEmpty()) return
        val dest = otherPane(src).dir
        if (cut && f.all { it.parentFile?.path == dest.path }) {
            toast("Open another folder in the other pane first")
            return
        }
        src.clearSelection()
        OpService.start(this, f.map { it.path }, dest.path, cut)
    }

    private fun isArchiveFile(file: File): Boolean =
        file.isFile && file.extension.lowercase() in setOf(ArchiveOps.ZIP, ArchiveOps.TAR)

    private fun swipeTargets(pane: Pane, e: Entry): List<File> =
        if (pane.selected.contains(e.file.path)) pane.selectedFiles() else listOf(e.file)

    fun showSwipeInfo(pane: Pane, e: Entry) {
        propsTargets = swipeTargets(pane, e)
    }

    fun showItemMenu(pane: Pane, e: Entry) {
        itemMenuTarget = pane to e
    }

    private fun renameEntry(f: File, raw: String) {
        val name = raw.trim()
        if (name == f.name) return
        if (name.isEmpty() || name == "." || name == ".." || name.contains('/') || name.contains('\u0000')) {
            toast("Invalid name")
            return
        }
        val parent = f.parentFile
        if (parent == null) {
            toast("Can't rename")
            return
        }
        val target = Vfs.child(parent, name)
        Bg.io.execute {
            val conflict = target.exists() && !name.equals(f.name, ignoreCase = true)
            val renamed = if (conflict) false else f.renameTo(target)
            runOnUiThread {
                when {
                    conflict -> toast("Already exists: $name")
                    renamed -> toast("Renamed to $name")
                    else -> toast("Can't rename")
                }
                if (panesReady) {
                    active.clearSelection()
                    left.load()
                    right.load()
                }
            }
        }
    }

    private fun deleteFiles(files: List<File>) {
        if (panesReady) active.clearSelection()
        toast("Deleting…")
        Thread {
            var failed = 0
            for (f in files) if (!FileOps.deleteTree(f)) failed++
            runOnUiThread {
                val ok = files.size - failed
                toast(
                    if (failed == 0) "Deleted $ok " + (if (ok == 1) "item" else "items")
                    else "Deleted $ok, $failed failed"
                )
                if (panesReady) {
                    left.load()
                    right.load()
                }
            }
        }.start()
    }

    private fun createEntry(parent: File, raw: String) {
        val text = raw.trim()
        if (text.isEmpty()) return
        val isDir = text.endsWith("/")
        val rel = text.trim('/')
        val parts = rel.split('/')
        if (rel.isEmpty() || parts.any { it.isEmpty() || it == "." || it == ".." || it.contains('\u0000') }) {
            toast("Invalid name")
            return
        }
        val target = Vfs.child(parent, rel)
        Bg.io.execute {
            val status = try {
                if (target.exists()) {
                    "Already exists: $rel"
                } else {
                    if (isDir) {
                        if (!target.mkdirs()) throw java.io.IOException("mkdirs failed")
                    } else {
                        target.parentFile?.let { if (!it.isDirectory && !it.mkdirs()) throw java.io.IOException("mkdirs failed") }
                        if (!target.createNewFile()) throw java.io.IOException("create failed")
                    }
                    (if (isDir) "Folder created: " else "File created: ") + rel
                }
            } catch (ex: Exception) {
                "Can't create: ${ex.message}"
            }
            runOnUiThread {
                toast(status)
                if (panesReady) {
                    left.load()
                    right.load()
                }
            }
        }
    }

    private fun navigateToUserInput(raw: String) {
        var p = raw.trim()
        if (p.isNotEmpty()) {
            if (p == "~" || p.startsWith("~/")) p = rootPath + p.substring(1)
            val f = if (p.startsWith("/")) Vfs.file(p) else Vfs.file(active.dir.path.trimEnd('/') + "/" + p)
            Bg.io.execute {
                val ok = f.isDirectory
                runOnUiThread {
                    if (ok && panesReady) active.navigate(f) else toast("No such folder")
                }
            }
        }
    }

    private fun mirrorToOtherPane() {
        if (!panesReady) return
        val other = otherPane(active)
        if (active.searching) other.showSearchOf(active) else other.navigate(active.dir)
    }

    private fun homeKey(p: Pane) = if (p === left) "homeLeft" else "homeRight"

    private fun homeOf(isLeft: Boolean): File {
        val saved = getSharedPreferences("lsd", MODE_PRIVATE).getString(if (isLeft) "homeLeft" else "homeRight", null)
        if (saved != null) {
            val f = Vfs.file(saved)
            if (f is PrivilegedFile || f.isDirectory) return f
        }
        return Environment.getExternalStorageDirectory()
    }

    private fun isHome(p: Pane): Boolean =
        getSharedPreferences("lsd", MODE_PRIVATE).getString(homeKey(p), null) == p.dir.path

    private fun sortKeyPref(p: Pane) = homeKey(p) + "Sort"
    private fun sortRevPref(p: Pane) = homeKey(p) + "SortRev"

    private fun restoreHomeSort(p: Pane) {
        val prefs = getSharedPreferences("lsd", MODE_PRIVATE)
        if (prefs.contains(sortKeyPref(p))) {
            p.restoreSort(prefs.getInt(sortKeyPref(p), FileOps.SORT_NAME), prefs.getBoolean(sortRevPref(p), false))
        }
    }

    private fun toggleHome() {
        if (!panesReady) return
        val p = active
        val side = if (p === left) "Left" else "Right"
        val prefs = getSharedPreferences("lsd", MODE_PRIVATE)
        if (isHome(p)) {
            prefs.edit()
                .remove(homeKey(p))
                .remove(sortKeyPref(p))
                .remove(sortRevPref(p))
                .apply()
            toast("$side pane home removed")
        } else {
            prefs.edit()
                .putString(homeKey(p), p.dir.path)
                .putInt(sortKeyPref(p), p.sortKey)
                .putBoolean(sortRevPref(p), p.sortReverse)
                .apply()
            toast("$side pane home: ${p.dir.path} (sort saved)")
        }
    }

    // ---------- opening files ----------

    fun openFile(f: File) {
        val ext = f.extension.lowercase()
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext).orEmpty()
        if (ext in VIDEO_EXTENSIONS || ext in AUDIO_EXTENSIONS || mime.startsWith("video/") || mime.startsWith("audio/")) {
            if (f is SafFile) {
                toast("Media in the Termux folder can't be played. Copy it to shared storage first.")
                return
            }
            if (f is PrivilegedFile && !File(f.path).canRead()) {
                toast("Preparing ${f.name}…")
                Bg.io.execute {
                    val staged = runCatching { Vfs.stageReadableFile(this, f) }.getOrNull()
                    runOnUiThread {
                        if (staged == null) toast("Can't read this file") else openMpv(staged.path)
                    }
                }
                return
            }
            openMpv(f.path)
            return
        }
        if (ext == ArchiveOps.ZIP || ext == ArchiveOps.TAR) {
            if (f is SafFile) {
                toast("Archives in the Termux folder can't be opened here. Copy it to shared storage first.")
                return
            }
            active.openArchive(f)
            return
        }
        if (CodeEditorActivity.supports(f)) {
            if (CodeEditorActivity.isGenericTextCandidate(f)) {
                if (f.length() > CodeEditorActivity.MAX_EDIT_BYTES) { openWithChooser(f); return }
                genericTextTarget = f
                return
            }
            startActivity(Intent(this, CodeEditorActivity::class.java).putExtra("path", f.path))
            return
        }
        if (f is SafFile || (f is PrivilegedFile && !File(f.path).canRead())) {
            openStagedFile(f)
            return
        }
        openWithSystem(f)
    }

    private fun openMpv(media: String) {
        Thumbs.clear()
        try {
            startActivity(Intent(this, MpvPlayerActivity::class.java).putExtra("media", media))
        } catch (_: Throwable) {
            toast("Could not open player")
        }
    }

    private fun openStagedFile(f: File, chooser: Boolean = false) {
        toast("Preparing ${f.name}…")
        Thread {
            val copy: File? = try {
                val dir = File(cacheDir, "open")
                FileOps.deleteTree(dir)
                dir.mkdirs()
                val dst = File(dir, f.name)
                Vfs.openIn(f).use { input ->
                    java.io.FileOutputStream(dst).use { output -> input.copyTo(output, 256 * 1024) }
                }
                dst
            } catch (_: Throwable) {
                null
            }
            runOnUiThread {
                if (copy == null) toast("Can't read this file") else openWithSystem(copy, chooser)
            }
        }.start()
    }

    private fun openWithChooser(f: File) {
        if (f is SafFile || (f is PrivilegedFile && !File(f.path).canRead())) {
            openStagedFile(f, chooser = true)
        } else {
            openWithSystem(f, chooser = true)
        }
    }

    private fun openWithSystem(f: File, chooser: Boolean = false) {
        val ext = f.extension.lowercase()
        try {
            if (ext == "apk" && !packageManager.canRequestPackageInstalls()) {
                toast("Allow installs from lsd, then tap the APK again")
                startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))
                )
                return
            }
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", f)
            val mime = if (ext == "apk") "application/vnd.android.package-archive"
            else MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
            val viewIntent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (chooser) {
                val chooserIntent = Intent.createChooser(viewIntent, "Open with")
                if (Build.VERSION.SDK_INT >= 24) {
                    chooserIntent.putExtra(
                        Intent.EXTRA_EXCLUDE_COMPONENTS,
                        arrayOf(ComponentName(this, "${packageName}.ViewReceiver"))
                    )
                }
                startActivity(chooserIntent)
            } else {
                startActivity(viewIntent)
            }
        } catch (_: ActivityNotFoundException) {
            toast("No app can open this file")
        } catch (e: Exception) {
            toast("Can't open: ${e.message}")
        }
    }

    fun showArchiveError(message: String?) = toast("Can't preview archive${message?.let { ": $it" } ?: ""}")

    private fun copyText(t: String) {
        val cm = getSystemService(ClipboardManager::class.java)
        cm.setPrimaryClip(ClipData.newPlainText("lsd", t))
    }

    // ---------- back ----------

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
