package com.nejuni.lsd

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.DialogInterface
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.Settings
import android.provider.DocumentsContract
import android.system.Os
import android.system.StructStat
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.view.Gravity
import android.view.MotionEvent
import android.view.inputmethod.EditorInfo
import android.webkit.MimeTypeMap
import android.window.OnBackInvokedDispatcher
import android.widget.CheckBox
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.PopupWindow
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import java.util.Locale
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : Activity() {

    /** Hidden files are shown by default. */
    var showHidden = true
        private set

    private lateinit var left: Pane
    private lateinit var right: Pane
    private lateinit var active: Pane
    private var panesReady = false
    private var askedNotif = false
    private var openSharedWhenReady = false
    private val storageLocations = LinkedHashSet<String>()
    private val STORAGE_PICKER_REQUEST = 2401
    private val TERMUX_PICKER_REQUEST = 2402

    private lateinit var pathText: TextView
    private lateinit var infoText: TextView
    private lateinit var permPanel: View
    private lateinit var barNav: View
    private lateinit var barSel: View

    private companion object {
        // pane state carried over a theme switch (the activity is recreated)
        var pendingLeft: File? = null
        var pendingRight: File? = null
        var pendingActiveRight = false
        var pendingReopenSettings = false
        var pendingReopenDrawer = false
        const val RADIO_BASE = 7000
        val VIDEO_EXTENSIONS = setOf("mp4", "mkv", "webm", "avi", "mov", "m4v", "3gp", "ts", "m2ts", "mpg", "mpeg", "vob", "ogv", "wmv", "flv", "f4v", "mpe", "m2v", "mts", "divx", "xvid", "asf", "rm", "rmvb", "mxf", "roq", "nsv", "yuv", "y4m", "ivf", "vp8", "vp9", "av1", "h264", "h265", "hevc")
        val AUDIO_EXTENSIONS = setOf("mp3", "m4a", "aac", "flac", "wav", "ogg", "oga", "opus", "wma", "aiff", "aif", "ape", "alac", "ac3", "eac3", "dts", "mka", "mid", "midi", "amr", "au", "caf", "tta", "wv", "mpc", "tak", "spx", "ra")
    }

    private val rootPath: String get() = Environment.getExternalStorageDirectory().path

    override fun onCreate(savedInstanceState: Bundle?) {
        Themes.apply(this)
        super.onCreate(savedInstanceState)
        showHidden = getSharedPreferences("lsd", MODE_PRIVATE).getBoolean("showHidden", true)
        Vfs.init(this)
        window.setDecorFitsSystemWindows(false)
        window.isNavigationBarContrastEnforced = false
        setContentView(R.layout.activity_main)

        pathText = findViewById(R.id.pathText)
        infoText = findViewById(R.id.infoText)
        permPanel = findViewById(R.id.permPanel)
        barNav = findViewById(R.id.barNav)
        barSel = findViewById(R.id.barSel)

        // tap the address bar -> copy the current folder path
        findViewById<View>(R.id.pathBox).setOnClickListener {
            if (panesReady) {
                val path = active.displayPath
                copyText(if (path.length > 1) path.trimEnd('/') else path)
            }
        }

        // Edge-to-edge insets: header gets the status bar, the floating bottom bar sits above the nav bar.
        val root = findViewById<View>(R.id.root)
        val header = findViewById<View>(R.id.header)
        val bottom = findViewById<View>(R.id.bottomContainer)
        applyGlass(root, header, bottom)
        val bottomGap = (bottom.layoutParams as ViewGroup.MarginLayoutParams).bottomMargin
        root.setOnApplyWindowInsetsListener { _, ins ->
            val b = ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            root.setPadding(b.left, 0, b.right, 0)
            header.setPadding(0, b.top, 0, 0)
            bottom.layoutParams = (bottom.layoutParams as ViewGroup.MarginLayoutParams).apply {
                bottomMargin = bottomGap + b.bottom
            }
            ins
        }
        root.requestApplyInsets()

        findViewById<View>(R.id.btnGrant).setOnClickListener { requestAllFilesAccess() }

        findViewById<View>(R.id.btnBack).setOnClickListener { showStreamDialog() }
        findViewById<View>(R.id.btnFwd).setOnClickListener { showPlacesPanel() }
        findViewById<View>(R.id.btnUp).setOnClickListener { if (panesReady) active.goUp() }
        // "+" : new file / folder in the active pane
        findViewById<View>(R.id.btnAdd).setOnClickListener { showCreateDialog() }
        // long-press "+": type a folder path and open it in the left pane
        findViewById<View>(R.id.btnAdd).setOnLongClickListener {
            showGoToFolderDialog()
            true
        }
        // arrows: show the active pane's folder in the other pane too
        findViewById<View>(R.id.btnSwap).setOnClickListener { mirrorToOtherPane() }

        findViewById<View>(R.id.btnCopy).setOnClickListener { stash(false) }
        findViewById<View>(R.id.btnCut).setOnClickListener { stash(true) }
        findViewById<View>(R.id.btnAll).setOnClickListener { if (panesReady) (selPane() ?: active).selectAll() }
        findViewById<View>(R.id.btnCancel).setOnClickListener { if (panesReady) selPane()?.clearSelection() }

        findViewById<View>(R.id.btnMenu).setOnClickListener { v ->
            if (!panesReady) return@setOnClickListener
            showStorageDrawer(v)
        }
        findViewById<View>(R.id.btnMore).setOnClickListener { v ->
            if (!panesReady) return@setOnClickListener
            PopupMenu(this, v).apply {
                menu.add(0, 1, 0, "Search")
                menu.add(0, 3, 1, "Sort")
                menu.add(0, 4, 2, if (isHome(active)) "Remove home" else "Set as Home")
                menu.add(0, 5, 3, "Shared files")
                setOnMenuItemClickListener {
                    when (it.itemId) {
                        1 -> showSearchDialog()
                        3 -> showSortDialog()
                        4 -> toggleHome()
                        5 -> showSharedFolder()
                    }
                    true
                }
                show()
            }
        }

        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT
            ) { handleBack() }
        }

        // in-app progress bar (themed) for copy / move / archive jobs
        val opPanel = findViewById<View>(R.id.opPanel)
        val opTitle = findViewById<TextView>(R.id.opTitle)
        val opPct = findViewById<TextView>(R.id.opPct)
        val opDetail = findViewById<TextView>(R.id.opDetail)
        val opBar = findViewById<android.widget.ProgressBar>(R.id.opBar)
        val showOp = { title: String, detail: String, pct: Int, indet: Boolean ->
            opPanel.visibility = View.VISIBLE
            opTitle.text = title
            opDetail.text = detail
            opBar.isIndeterminate = indet
            if (!indet) opBar.progress = pct
            opPct.text = if (indet) "" else "$pct%"
        }
        OpService.onProgress = { title, detail, pct, indet -> if (OpService.running) showOp(title, detail, pct, indet) }
        if (OpService.running) showOp(OpService.lastTitle, OpService.lastDetail, OpService.lastPct, OpService.lastIndeterminate)
        OpService.onFinished = {
            opPanel.visibility = View.GONE
            if (panesReady) {
                left.load()
                right.load()
            }
        }

        // launched from another app's share sheet
        if (savedInstanceState == null) handleShare(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShare(intent)
    }

    override fun onResume() {
        super.onResume()
        if (Environment.isExternalStorageManager()) {
            permPanel.visibility = View.GONE
            if (!panesReady) initPanes() else {
                left.load()
                right.load()
            }
            askNotificationPermission()
        } else {
            permPanel.visibility = View.VISIBLE
        }
    }

    override fun onDestroy() {
        OpService.onFinished = null
        OpService.onProgress = null
        settingsDialog?.dismiss(); settingsDialog = null
        super.onDestroy()
    }

    private fun initPanes() {
        left = Pane(this, findViewById<RecyclerView>(R.id.rvLeft), findViewById(R.id.indLeft), pendingLeft ?: homeOf(true))
        right = Pane(this, findViewById<RecyclerView>(R.id.rvRight), findViewById(R.id.indRight), pendingRight ?: homeOf(false))
        active = if (pendingActiveRight) right else left
        pendingLeft = null; pendingRight = null; pendingActiveRight = false
        restoreHomeSort(left)
        restoreHomeSort(right)
        panesReady = true
        refreshIndicators()
        left.load(true)
        right.load(true)
        onSelectionChanged()
        onDirectoryVisited(left)
        if (pendingReopenSettings) {
            pendingReopenSettings = false
            window.decorView.post { if (!isFinishing && !isDestroyed) showSettingsDialog() }
        }
        if (pendingReopenDrawer) {
            pendingReopenDrawer = false
            window.decorView.post { if (!isFinishing && !isDestroyed) showStorageDrawer(findViewById(R.id.btnMenu)) }
        }
        if (openSharedWhenReady) {
            openSharedWhenReady = false
            showSharedFolder()
        }
    }

    // ---------- files shared from other apps ----------

    /**
     * "Send to lsd" (share) or "Open with" -> lsd: copy the file(s) into the private temp folder,
     * then show that folder.
     */
    private fun handleShare(i: Intent?) {
        if (i == null || !Incoming.isIncoming(i)) return
        // a file lsd itself offered to the system (tapping a file inside lsd): it is already here
        if (i.action == Intent.ACTION_VIEW && i.data?.authority == "$packageName.fileprovider") {
            toast("This file is already in lsd")
            return
        }
        val dlg = AlertDialog.Builder(this)
            .setTitle("Receiving")
            .setMessage("Saving shared files…")
            .setCancelable(false)
            .create()
        dlg.show()
        Thread {
            val r = try {
                Incoming.receive(this, i) { name -> runOnUiThread { dlg.setMessage(name) } }
            } catch (_: Throwable) {
                Incoming.Result(0, 1)
            }
            runOnUiThread {
                try {
                    dlg.dismiss()
                } catch (_: Throwable) {
                }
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

    /** Show the private folder that holds shared files in the active pane. */
    private fun showSharedFolder() {
        if (!panesReady) return
        active.navigate(Incoming.dir(this))
    }

    // ---------- permissions ----------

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

    private var drawerThemeOpen = false

    /**
     * Sidebar, styled like the umeos sidebar: an inset, near-opaque glass card with pill rows, an expandable
     * Theme chip and the same open / close animation (256 ms slide + dimmed scrim).
     */
    private fun showStorageDrawer(anchor: View) {
        val d = resources.displayMetrics.density
        val th = Themes.cur
        val slide = android.view.animation.PathInterpolator(0.4f, 0f, 0.2f, 1f) // fast-out-slow-in
        val duration = 256L
        val statusTop = window.decorView.rootWindowInsets?.getInsets(WindowInsets.Type.statusBars())?.top ?: dp(24)
        val navBottom = window.decorView.rootWindowInsets?.getInsets(WindowInsets.Type.navigationBars())?.bottom ?: dp(24)
        val cardW = dp(272)
        val gap = dp(10)
        lateinit var popup: PopupWindow
        var closing = false

        val root = FrameLayout(this)
        val scrim = View(this).apply { setBackgroundColor(Color.BLACK); alpha = 0f; isClickable = true }
        root.addView(scrim, FrameLayout.LayoutParams(-1, -1))
        val card = FrameLayout(this).apply {
            background = Glass.panel(24f, d, strength = 0.9f, tint = th.header, fillAlpha = 0.97f)
            clipToOutline = true
            isClickable = true
        }
        val cardLp = FrameLayout.LayoutParams(cardW, -1, Gravity.START).apply { setMargins(gap, statusTop + gap, 0, navBottom + gap) }
        root.addView(card, cardLp)

        fun close() {
            if (closing) return
            closing = true
            scrim.animate().alpha(0f).setDuration(duration).setInterpolator(slide).start()
            card.animate().translationX(-(cardW + gap).toFloat()).setDuration(duration).setInterpolator(slide)
                .withEndAction { if (popup.isShowing) popup.dismiss() }.start()
        }
        scrim.setOnClickListener { close() }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(content)
        }
        card.addView(scroll, FrameLayout.LayoutParams(-1, -1))

        fun pill(iconRes: Int, label: String, value: String? = null, action: () -> Unit): LinearLayout {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(10), dp(14), dp(10))
                background = Glass.chip(26f, d)
                isClickable = true
            }
            row.addView(ImageView(this).apply { setImageResource(iconRes); setColorFilter(th.accent) }, LinearLayout.LayoutParams(dp(20), dp(20)))
            row.addView(TextView(this).apply {
                text = label; textSize = 15f; setTextColor(th.text); maxLines = 1
                setPadding(dp(12), 0, 0, 0)
            })
            if (value != null) row.addView(TextView(this).apply {
                id = View.generateViewId()
                text = value; textSize = 12f; setTextColor(th.subtext); maxLines = 1
                setPadding(dp(10), 0, 0, 0)
            })
            row.setOnClickListener { action() }
            content.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            return row
        }

        content.addView(drawerHeader(0))
        pill(R.drawable.ic_folder, "Internal storage") { active.navigate(File(rootPath)); close() }
        sdCards().forEach { (label, dir) -> pill(R.drawable.ic_folder, label) { active.navigate(dir); close() } }
        // Termux private folder (connected through the document provider, see Vfs)
        if (Vfs.isGranted()) pill(R.drawable.ic_folder, "Termux") { openTermux(); close() }
        // folders added earlier with "Add local storage"
        loadStorageLocations().filter { File(it).isDirectory && it != rootPath && sdCards().none { c -> c.second.path == it } }
            .forEach { path -> pill(R.drawable.ic_folder, File(path).name.ifBlank { path }) { active.navigate(File(path)); close() } }
        pill(R.drawable.ic_add, "Add local storage") { addLocalStorage(); close() }
        pill(R.drawable.ic_file, "Text Editor") {
            val start = File(cacheDir, "shared").apply { mkdirs() }
            CodeEditorActivity.openDraft(this, start.absolutePath)
            close()
        }
        // hidden files switch (moved here from the old Settings dialog)
        lateinit var hiddenValue: TextView
        val hiddenRow = pill(R.drawable.ic_player_settings, "Hidden files", if (showHidden) "shown" else "hidden") {
            showHidden = !showHidden
            getSharedPreferences("lsd", MODE_PRIVATE).edit().putBoolean("showHidden", showHidden).apply()
            if (panesReady) { left.load(); right.load() }
            hiddenValue.text = if (showHidden) "shown" else "hidden"
        }
        hiddenValue = hiddenRow.getChildAt(2) as TextView

        // ---- Theme chip + expandable theme pills (same idea as the umeos sidebar) ----
        val themeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = Glass.chip(26f, d)
            isClickable = true
        }
        themeRow.addView(ImageView(this).apply { setImageResource(R.drawable.ic_palette); setColorFilter(th.accent) }, LinearLayout.LayoutParams(dp(20), dp(20)))
        themeRow.addView(TextView(this).apply { text = "Theme"; textSize = 15f; setTextColor(th.text); setPadding(dp(12), 0, 0, 0) })
        themeRow.addView(TextView(this).apply {
            text = th.name; textSize = 12f; setTextColor(th.subtext); maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(dp(10), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        val arrow = TextView(this).apply { textSize = 12f; setTextColor(th.subtext); setPadding(dp(8), 0, 0, 0) }
        themeRow.addView(arrow)
        content.addView(themeRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        val flow = FlowLayout(this, dp(6), dp(6)).apply { visibility = if (drawerThemeOpen) View.VISIBLE else View.GONE }
        Themes.all.forEach { t ->
            val isCur = t === th
            val chip = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(6), dp(12), dp(6))
                background = Glass.chip(26f, d, active = isCur)
                isClickable = true
            }
            chip.addView(View(this).apply {
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    setColor(t.accent); setStroke(dp(1), (t.text and 0xFFFFFF) or 0x80000000.toInt())
                }
            }, LinearLayout.LayoutParams(dp(10), dp(10)))
            chip.addView(TextView(this).apply {
                text = t.name; textSize = 12f; maxLines = 1
                setTextColor(if (isCur) th.accent else th.text); setPadding(dp(6), 0, 0, 0)
            })
            chip.setOnClickListener {
                if (isCur) return@setOnClickListener
                if (panesReady) {
                    pendingLeft = left.dir
                    pendingRight = right.dir
                    pendingActiveRight = active === right
                }
                Themes.select(this, t)
                pendingReopenDrawer = true // the sidebar comes back, in the new theme, still showing the theme list
                if (popup.isShowing) popup.dismiss()
                recreate()
            }
            flow.addView(chip)
        }
        content.addView(flow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        fun syncArrow() { arrow.text = if (drawerThemeOpen) "▴" else "▾" }
        syncArrow()
        themeRow.setOnClickListener {
            drawerThemeOpen = !drawerThemeOpen
            flow.visibility = if (drawerThemeOpen) View.VISIBLE else View.GONE
            syncArrow()
        }

        popup = PopupWindow(root, -1, -1, true)
        popup.isClippingEnabled = false
        popup.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        popup.animationStyle = 0
        popup.isOutsideTouchable = true
        popup.showAtLocation(anchor, Gravity.TOP or Gravity.START, 0, 0)

        // if the popup window starts below the status bar, keep the card clear of it exactly once
        root.post {
            val loc = IntArray(2)
            root.getLocationOnScreen(loc)
            val below = (resources.displayMetrics.heightPixels - (loc[1] + root.height)).coerceAtLeast(0)
            cardLp.topMargin = (statusTop - loc[1]).coerceAtLeast(0) + gap
            cardLp.bottomMargin = (navBottom - below).coerceAtLeast(0) + gap
            card.layoutParams = cardLp
            card.translationX = -(cardW + gap).toFloat()
            scrim.animate().alpha(0.32f).setDuration(duration).setInterpolator(slide).start()
            card.animate().translationX(0f).setDuration(duration).setInterpolator(slide).start()
        }
    }

    /** Drawer header: logo tile + title, and an internal-storage usage bar. All colours come from the selected theme. */
    private fun drawerHeader(statusTop: Int): View {
        val stats = runCatching { StatFs(rootPath).let { it.totalBytes to (it.totalBytes - it.availableBytes) } }.getOrNull()
        val total = stats?.first ?: 0L
        val used = (stats?.second ?: 0L).coerceIn(0L, total)
        return drawerHeaderBody(statusTop, used, total)
    }

    private fun drawerHeaderBody(statusTop: Int, used: Long, total: Long): View {
        val th = Themes.cur
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), statusTop, dp(4), dp(8))
        }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_logo_glyph)
            imageTintList = android.content.res.ColorStateList.valueOf(th.header)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(th.folder); cornerRadius = dp(16).toFloat()
            }
        }, LinearLayout.LayoutParams(dp(56), dp(56)))
        val names = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, 0, 0) }
        names.addView(TextView(this).apply {
            text = "LSD"; textSize = 20f; setTypeface(null, Typeface.BOLD); setTextColor(th.folder)
        })
        names.addView(TextView(this).apply { text = "File manager"; textSize = 12f; setTextColor(th.subtext) })
        top.addView(names)
        box.addView(top)
        if (total > 0) {
            val labels = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            labels.addView(TextView(this).apply { text = "Internal storage"; textSize = 12f; setTextColor(th.subtext) },
                LinearLayout.LayoutParams(0, -2, 1f))
            labels.addView(TextView(this).apply { text = fmtGb(used) + " / " + fmtGb(total); textSize = 12f; setTextColor(th.subtext) })
            box.addView(labels, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18) })
            val track = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; weightSum = 1000f
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor((th.text and 0xFFFFFF) or 0x24000000); cornerRadius = dp(3).toFloat()
                }
            }
            val fraction = (used.toDouble() / total.toDouble() * 1000.0).toInt().coerceIn(8, 1000)
            track.addView(View(this).apply {
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(th.folder); cornerRadius = dp(3).toFloat()
                }
            }, LinearLayout.LayoutParams(0, -1, fraction.toFloat()))
            box.addView(track, LinearLayout.LayoutParams(-1, dp(6)).apply { topMargin = dp(6) })
        }
        return box
    }

    /** Rounded fill with a ripple, used by the themed buttons and dialogs. */
    private fun roundedBg(color: Int, radiusDp: Int, ripple: Int): android.graphics.drawable.Drawable {
        val radius = dp(radiusDp).toFloat()
        val face = android.graphics.drawable.GradientDrawable().apply {
            setColor(color); cornerRadius = radius
        }
        val mask = android.graphics.drawable.GradientDrawable().apply {
            setColor(Color.BLACK); cornerRadius = radius
        }
        return android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(ripple), face, mask
        )
    }

    /** Full-width, rounded, theme-main-colour (folder colour) "MINIMIZE" button shared by the storage drawer and Settings. */
    private fun minimizeButton(onClick: () -> Unit): TextView = TextView(this).apply {
        text = "MINIMIZE"; textSize = 16f; setTypeface(null, Typeface.BOLD)
        gravity = Gravity.CENTER; setTextColor(Themes.cur.header)
        background = Glass.accent(24f, resources.displayMetrics.density)
        isClickable = true
        setOnClickListener { onClick() }
    }

    private var settingsDialog: AlertDialog? = null

    private fun showSettingsDialog() {
        val hidden = CheckBox(this).apply {
            text = "Hide hidden files"; textSize = 16f; setTextColor(Themes.cur.text)
            isChecked = !showHidden; buttonTintList = android.content.res.ColorStateList.valueOf(Themes.cur.accent)
        }
        lateinit var dialog: AlertDialog
        settingsDialog?.dismiss()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(22), dp(20), dp(22), dp(20))
            addView(TextView(this@MainActivity).apply {
                text = "Settings"; textSize = 20f; setTypeface(null, Typeface.BOLD)
                setTextColor(Themes.cur.folder); setPadding(0, 0, 0, dp(6))
            })
            addView(TextView(this@MainActivity).apply {
                text = "Theme"; textSize = 15f; setTextColor(Themes.cur.subtext); setPadding(0, dp(8), 0, dp(6))
            })
            addView(
                TextView(this@MainActivity).apply {
                    text = Themes.cur.name.uppercase(); textSize = 15f; setTypeface(null, Typeface.BOLD)
                    gravity = Gravity.CENTER; setTextColor(Themes.cur.text)
                    background = Glass.chip(24f, resources.displayMetrics.density)
                    isClickable = true
                    setOnClickListener { showThemeDialog(onApplied = { dialog.dismiss() }) }
                },
                LinearLayout.LayoutParams(-1, dp(48))
            )
            addView(hidden, LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(8) })
            addView(
                minimizeButton {
                    showHidden = !hidden.isChecked
                    getSharedPreferences("lsd", MODE_PRIVATE).edit().putBoolean("showHidden", showHidden).apply()
                    if (panesReady) { this@MainActivity.left.load(); this@MainActivity.right.load() }
                    dialog.dismiss()
                },
                LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(20) }
            )
        }
        dialog = AlertDialog.Builder(this).setView(box).create()
        settingsDialog = dialog
        dialog.setOnDismissListener { if (settingsDialog === dialog) settingsDialog = null }
        dialog.show()
        dialog.window?.setBackgroundDrawable(Glass.panel(26f, resources.displayMetrics.density, strength = 1.5f))
        Glass.blur(dialog.window)
    }

    private fun addLocalStorage() {
        // The system picker lists every storage provider in its side menu, including "Termux" (its private
        // folder, published through Storage Access Framework). Pick it, open the folder, tap "Use this folder".
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
            )
        }
        try {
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
        if (uri.authority == Vfs.TERMUX_AUTHORITY) { // the "Termux" drive shown by the system picker
            handleTermuxResult(resultCode, data)
            return
        }
        val path = try { localStoragePath(uri) } catch (_: Throwable) { null }
        if (path == null || !File(path).isDirectory) {
            toast("Choose a folder on device storage, or the Termux drive")
            return
        }
        val prefs = getSharedPreferences("lsd", MODE_PRIVATE)
        val saved = prefs.getStringSet("storageLocations", emptySet()).orEmpty().toMutableSet()
        saved.add(File(path).canonicalPath)
        prefs.edit().putStringSet("storageLocations", saved).apply()
        if (panesReady) active.navigate(File(path))
        toast("Local storage location added")
    }

    /** Convert Android's external-storage picker IDs to the corresponding shared-storage path. */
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

    // ---------- SD card / Termux private folder ----------

    /** Mounted removable volumes (SD card, USB drive) as label to root folder. */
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
            // fallback: the app-specific folders of every volume reveal each volume's root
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

    /** Open Termux's private folder in the active pane, asking for access the first time. */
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

    /** One-time grant: the system folder picker opens on Termux; the user taps "Use this folder". */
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

    // ---------- panes / header ----------

    fun setActive(p: Pane) {
        if (!panesReady || active === p) return
        active = p
        refreshIndicators()
        onSelectionChanged()
    }

    private fun refreshIndicators() {
        left.indicator.visibility = View.GONE
        right.indicator.visibility = View.GONE
        updateCards()
    }

    // ---------- liquid glass ----------

    private fun applyGlass(root: View, header: View, bottom: View) {
        val d = resources.displayMetrics.density
        root.background = Glass.backdrop()
        header.background = Glass.panel(26f, d, strength = 1.25f, roundTop = false)
        bottom.background = Glass.panel(30f, d, strength = 1.5f, tint = Themes.cur.header)
        findViewById<View>(R.id.opPanel).background = Glass.panel(20f, d, strength = 1.25f, tint = Themes.cur.header)
        findViewById<View>(R.id.permPanel).background = Glass.panel(24f, d)
        findViewById<View>(R.id.permPanel).clipToOutline = true
        findViewById<android.widget.Button>(R.id.btnGrant).apply {
            background = Glass.accent(24f, d)
            setTextColor(Themes.cur.header)
            stateListAnimator = null
            setPadding(dp(28), 0, dp(28), 0)
        }
        updateCards()
    }

    /** The two panes are glass cards; the active one gets a brighter accent-tinted rim. */
    private fun updateCards() {
        val d = resources.displayMetrics.density
        val activeRight = panesReady && active === right
        val activeLeft = panesReady && active === left
        findViewById<View>(R.id.cardLeft)?.background = Glass.panel(22f, d, strength = if (activeLeft) 1.15f else 0.85f, accentRim = activeLeft)
        findViewById<View>(R.id.cardRight)?.background = Glass.panel(22f, d, strength = if (activeRight) 1.15f else 0.85f, accentRim = activeRight)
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
        files.forEach { f -> if (paths.remove(f.path).not()) paths.add(0, f.path) }
        saveBookmarks(paths)
        toast(if (files.size == 1 && files[0].path in paths) "Bookmarked" else "Bookmark updated")
    }

    private fun showPlacesPanel() {
        val dialog = android.app.Dialog(this)
        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Glass.panel(26f, resources.displayMetrics.density, strength = 1.5f, roundBottom = false, fillAlpha = 0.96f)
        }
        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(12), dp(8), dp(12), dp(8)) }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply { addView(list) }
        var selectedTab = 0
        var historyTab: TextView? = null
        var bookmarkTab: TextView? = null
        fun draw(tab: Int) {
            selectedTab = tab
            historyTab?.apply { setTextColor(if (tab == 0) Themes.cur.accent else Themes.cur.text); setTypeface(null, if (tab == 0) Typeface.BOLD else Typeface.NORMAL) }
            bookmarkTab?.apply { setTextColor(if (tab == 1) Themes.cur.accent else Themes.cur.text); setTypeface(null, if (tab == 1) Typeface.BOLD else Typeface.NORMAL) }
            list.removeAllViews()
            val items = if (tab == 0) history() else bookmarks()
            if (items.isEmpty()) {
                list.addView(TextView(this).apply { text = if (tab == 0) "No folder history" else "No bookmarks"; textSize = 16f; setTextColor(Themes.cur.subtext); setPadding(dp(20), dp(18), dp(20), dp(18)) })
            }
            items.forEach { path ->
                val file = Vfs.file(path)
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(9), dp(16), dp(9)); minimumHeight = dp(60) }
                row.addView(ImageView(this).apply { setImageResource(if (file.isDirectory) R.drawable.ic_folder else R.drawable.ic_file); imageTintList = android.content.res.ColorStateList.valueOf(if (file.isDirectory) Themes.cur.folder else Themes.cur.file); setPadding(dp(6), dp(6), dp(6), dp(6)); background = getDrawable(R.drawable.bg_tile) }, LinearLayout.LayoutParams(dp(44), dp(44)))
                val text = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0) }
                text.addView(TextView(this).apply { this.text = file.name.ifBlank { "Storage Directory" }; textSize=16f; setTextColor(Themes.cur.text); maxLines=1; ellipsize=android.text.TextUtils.TruncateAt.END })
                text.addView(TextView(this).apply { this.text=path; textSize=12f; setTextColor(Themes.cur.subtext); maxLines=1; ellipsize=android.text.TextUtils.TruncateAt.START })
                row.addView(text, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                row.setOnClickListener {
                    val target = if (file.isDirectory) file else file.parentFile
                    if (target == null || !target.exists()) { toast("Location is unavailable"); return@setOnClickListener }
                    left.navigate(target)
                    dialog.dismiss()
                }
                if (tab == 1) {
                    var downX = 0f
                    row.setOnTouchListener { _, event ->
                        when (event.actionMasked) {
                            MotionEvent.ACTION_DOWN -> { downX = event.rawX; true }
                            MotionEvent.ACTION_UP -> {
                                if (downX - event.rawX > dp(56)) {
                                    saveBookmarks(bookmarks().apply { remove(path) })
                                    draw(selectedTab)
                                } else row.performClick()
                                true
                            }
                            MotionEvent.ACTION_CANCEL -> true
                            else -> true
                        }
                    }
                }
                list.addView(row)
            }
        }
        historyTab = TextView(this).apply { text="History"; textSize=16f; setTypeface(null, Typeface.BOLD); setTextColor(Themes.cur.text); setPadding(dp(12), dp(10), dp(18), dp(10)); setOnClickListener { draw(0) } }
        bookmarkTab = TextView(this).apply { text="Bookmarks"; textSize=16f; setTextColor(Themes.cur.text); setPadding(dp(12), dp(10), dp(18), dp(10)); setOnClickListener { draw(1) } }
        historyTab?.let(tabs::addView); bookmarkTab?.let(tabs::addView)
        sheet.addView(tabs); sheet.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        draw(0)
        dialog.setContentView(sheet)
        dialog.setCanceledOnTouchOutside(true)
        dialog.window?.apply { setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT)); setLayout(-1, (resources.displayMetrics.heightPixels * .31f).toInt()); setGravity(Gravity.BOTTOM); addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND); attributes = attributes.apply { dimAmount=.40f } }
        dialog.show()
        Glass.blur(dialog.window)
        dialog.window?.setLayout(-1, (resources.displayMetrics.heightPixels * .31f).toInt())
    }

    private fun showStreamDialog() {
        val input = EditText(this).apply { setSingleLine(true); inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI; imeOptions=EditorInfo.IME_ACTION_GO }
        val holder = FrameLayout(this).apply { setPadding(dp(24), dp(4), dp(24), 0); addView(input, FrameLayout.LayoutParams(-1, -2)) }
        val dialog = AlertDialog.Builder(this).setTitle("Stream").setView(holder).setNegativeButton("Cancel", null).setPositiveButton("Play", null).create()
        fun play() {
            val url = input.text.toString().trim()
            if (url.isNotEmpty()) {
                openMpv(url)
                dialog.dismiss()
            }
        }
        input.setOnEditorActionListener { _, action, _ -> if(action == EditorInfo.IME_ACTION_GO || action == EditorInfo.IME_ACTION_DONE) { play(); true } else false }
        dialog.setOnShowListener { dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { play() }; input.requestFocus(); dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE); input.post { (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).showSoftInput(input, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT) } }
        dialog.show()
    }

    fun onPaneChanged(p: Pane) {
        if (panesReady && p === active) updateHeader()
    }

    private fun otherPane(p: Pane): Pane = if (p === left) right else left

    /** The pane that currently holds a selection (the active one first), or null. Only one pane holds a selection at a time. */
    private fun selPane(): Pane? {
        if (!panesReady) return null
        if (active.selected.isNotEmpty()) return active
        val o = otherPane(active)
        return if (o.selected.isNotEmpty()) o else null
    }

    /** A pane is about to select something: the other pane's selection is dropped (one selection source at a time). */
    fun onSelectionStarting(p: Pane) {
        if (!panesReady) return
        val o = otherPane(p)
        if (o.selected.isNotEmpty()) o.clearSelection()
    }

    fun onSelectionChanged() {
        if (!panesReady) return
        val sel = selPane() != null
        barSel.visibility = if (sel) View.VISIBLE else View.GONE
        barNav.visibility = if (sel) View.GONE else View.VISIBLE
        updateHeader()
    }

    private fun updateHeader() {
        val path = active.displayPath
        pathText.text = if (path.endsWith("/")) path else "$path/"
        // the "N selected" line belongs to the pane that holds the selection; the other pane shows its usual info
        val selCount = if (selPane() === active) active.selected.size else 0
        val prefix = if (selCount > 0) "$selCount selected  " else ""
        infoText.text = prefix + if (active.searching) {
            "Search ${if (active.searchContent) "in files " else ""}\"${active.searchQuery}\": ${active.folders + active.files} found" + (if (active.searchBusy) " · searching…" else "")
        } else if (active.isArchivePreview) {
            "Folders: ${active.folders}  Files: ${active.files}" +
                (if (active.archiveTruncated) "  Preview limited" else "")
        } else {
            // while something is selected the disk figure is left out so the line stays on one row
            "Folders: ${active.folders}  Files: ${active.files}" + (if (selCount > 0) "" else "  Disk: ${disk()}")
        }
    }

    /** Used / total space of the volume the active pane is on (Termux's folder lives on the app data partition). */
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

    // ---------- copy / cut ----------

    /** Selection-bar Copy / Cut buttons. */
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

    /**
     * Cut / Copy: move / copy [f] straight into the folder the OTHER pane is showing (no prompt).
     */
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

    private fun askExtract(pane: Pane, archives: List<File>) {
        if (!panesReady || archives.isEmpty() || archives.any { !isArchiveFile(it) }) return
        val destination = if (pane === left) right.dir else left.dir
        if (destination is SafFile || archives.any { it is SafFile }) {
            toast("Extracting to or from the Termux folder isn't supported. Use shared storage.")
            return
        }
        val what = if (archives.size == 1) archives[0].name else "${archives.size} archives"
        val path = if (destination.path.endsWith("/")) destination.path else destination.path + "/"
        AlertDialog.Builder(this)
            .setTitle("Extract")
            .setMessage("Extract $what into $path?")
            .setPositiveButton("Extract") { _, _ ->
                pane.clearSelection()
                OpService.startExtract(this, archives.map { it.path }, destination.path)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ---------- swipe menus ----------

    /** The swiped row, or the whole selection when that row is part of one. */
    private fun swipeTargets(pane: Pane, e: Entry): List<File> =
        if (pane.selected.contains(e.file.path)) pane.selectedFiles() else listOf(e.file)

    /**
     * Swipe LEFT: information about the swiped file / folder. If the row is part of a multi-selection,
     * shows the combined info of everything selected instead.
     */
    fun showSwipeInfo(pane: Pane, e: Entry) {
        val targets = swipeTargets(pane, e)
        if (targets.size > 1) showMultiInfo(targets) else showInfo(targets[0])
    }

    /** Swipe RIGHT: Cut / Copy / Rename / Delete / File information for the row (or the whole selection it is in). */
    fun showItemMenu(pane: Pane, e: Entry) {
        val targets = swipeTargets(pane, e)
        // Rename only makes sense for one item
        val labels = ArrayList<String>()
        labels.add("Cut")
        labels.add("Copy")
        if (targets.all { isArchiveFile(it) }) labels.add("Extract to")
        labels.add("Add to")
        if (targets.size == 1) labels.add("Rename")
        labels.add("Delete")
        labels.add(if (targets.all { it.path in bookmarks() }) "Remove bookmark" else "Bookmark")
        if (targets.size == 1 && !targets[0].isDirectory) labels.add("Open with")
        showCompactMenu(if (targets.size > 1) "${targets.size} items" else e.displayName, labels) { label ->
            when (label) {
                "Cut" -> askTransfer(targets, true)
                "Copy" -> askTransfer(targets, false)
                "Extract to" -> askExtract(pane, targets)
                "Add to" -> showArchiveFormatDialog(pane, targets)
                "Rename" -> showRenameDialog(targets[0])
                "Delete" -> confirmDelete(targets)
                "Bookmark", "Remove bookmark" -> toggleBookmark(targets)
                "Open with" -> openWithChooser(targets[0])
            }
        }
    }

    /**
     * Dialog with a list of actions whose rows have exactly the same text size and spacing as the rows of the
     * Properties / More dialogs (see [addRow]), so every dialog looks uniform.
     */
    private fun showCompactMenu(title: String, labels: List<String>, onPick: (String) -> Unit) {
        lateinit var dlg: AlertDialog
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), dp(8))
        }
        val tv = android.util.TypedValue()
        theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
        labels.forEach { label ->
            box.addView(TextView(this).apply {
                text = label
                textSize = 16f
                setTextColor(Themes.cur.text)
                setPadding(0, dp(3), 0, dp(3))
                isClickable = true
                setBackgroundResource(tv.resourceId)
                setOnClickListener { dlg.dismiss(); onPick(label) }
            }, LinearLayout.LayoutParams(-1, -2))
        }
        dlg = AlertDialog.Builder(this).setTitle(title).setView(ScrollView(this).apply { addView(box) }).create()
        dlg.show()
    }

    // ---------- rename ----------

    private fun showRenameDialog(f: File) {
        val input = EditText(this).apply {
            setSingleLine(true)
            setText(f.name)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_DONE
            // select the name without its extension (whole name for folders / dotfiles)
            val dot = f.name.lastIndexOf('.')
            setSelection(0, if (!f.isDirectory && dot > 0) dot else f.name.length)
        }
        val box = FrameLayout(this).apply {
            setPadding(dp(24), dp(4), dp(24), 0)
            addView(input, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
        val dlg = AlertDialog.Builder(this)
            .setTitle("Rename " + (if (f.isDirectory) "folder" else "file"))
            .setView(box)
            .setPositiveButton("Rename") { _, _ -> renameEntry(f, input.text.toString()) }
            .setNegativeButton("Cancel", null)
            .create()
        input.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_DONE) {
                dlg.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
                true
            } else false
        }
        dlg.show()
        dlg.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        input.requestFocus()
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
        // a name that differs only by case is the same file on some filesystems: only block real clashes
        if (target.exists() && !name.equals(f.name, ignoreCase = true)) {
            toast("Already exists: $name")
            return
        }
        if (f.renameTo(target)) {
            toast("Renamed to $name")
        } else {
            toast("Can't rename")
        }
        if (panesReady) {
            active.clearSelection()
            left.load()
            right.load()
        }
    }

    private fun confirmDelete(files: List<File>) {
        val what = if (files.size == 1) "\"${files[0].name}\"" else "${files.size} items"
        AlertDialog.Builder(this)
            .setTitle("Delete")
            .setMessage("Delete $what permanently? This cannot be undone.")
            .setPositiveButton("Delete") { _, _ -> deleteFiles(files) }
            .setNegativeButton("Cancel", null)
            .show()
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

    /** Combined properties for a multi-selection: item counts, total size, total files / folders inside. */
    private fun showMultiInfo(items: List<File>) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), dp(8))
        }
        val dirs = items.count { it.isDirectory && !FileOps.isLink(it) }
        val plain = items.size - dirs
        addRow(box, "Selected", "${items.size} items ($plain files, $dirs folders)")
        val parents = items.map { it.parentFile?.path }.distinct()
        val parent = parents.singleOrNull()
        if (parent != null) {
            val shown = if (parent.endsWith("/")) parent else "$parent/"
            addRow(box, "Parent", shown, true, if (parent.length > 1) parent.trimEnd('/') else parent)
        } else {
            addRow(box, "Parent", "Multiple locations")
        }
        val sizeV = addRow(box, "Total size", "calculating…")
        val fileV = addRow(box, "Total files", "…")
        val folderV = addRow(box, "Total folders", "…")
        addRow(box, "Newest", fmtDateFull(items.maxOf { it.lastModified() }))
        addRow(box, "Oldest", fmtDateFull(items.minOf { it.lastModified() }))

        val dlg = AlertDialog.Builder(this)
            .setTitle("Properties - ${items.size} items")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("CLOSE", null)
            .create()
        dlg.show()

        Thread {
            var bytes = 0L
            var files = 0
            var folders = 0
            for (f in items) {
                if (f.isDirectory && !FileOps.isLink(f)) {
                    val st = FileOps.stats(f)
                    bytes += st.bytes
                    files += st.files
                    folders += st.folders + 1 // the selected folder itself counts too
                } else {
                    bytes += f.length()
                    files++
                }
            }
            runOnUiThread {
                if (dlg.isShowing) {
                    sizeV.text = sizeText(bytes)
                    fileV.text = files.toString()
                    folderV.text = folders.toString()
                }
            }
        }.start()
    }

    /** Properties dialog (name, parent, type, size, modified, permissions, owner, group, counts). */
    private fun showInfo(f: File) {
        val isDir = f.isDirectory
        val link = FileOps.isLink(f)
        val st: StructStat? = try {
            Os.lstat(f.path)
        } catch (_: Throwable) {
            null
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), dp(8))
        }
        lateinit var dlg: AlertDialog

        addRow(box, "Name", f.name)
        val parentFile = f.parentFile
        if (parentFile != null) {
            val shown = if (parentFile.path.endsWith("/")) parentFile.path else parentFile.path + "/"
            // tap the parent path -> copy it
            addRow(box, "Parent", shown, true, if (parentFile.path.length > 1) parentFile.path.trimEnd('/') else parentFile.path)
        } else {
            addRow(box, "Parent", "-")
        }
        val type = when {
            link -> "Symlink" + (try {
                " -> " + Os.readlink(f.path)
            } catch (_: Throwable) {
                ""
            })
            isDir -> "Folder"
            else -> {
                val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase())
                if (mime != null) "File ($mime)" else "File"
            }
        }
        addRow(box, "Type", type)
        val sizeV = addRow(box, "Size", if (isDir) "calculating…" else sizeText(f.length()))
        addRow(box, "Modified", fmtDateFull(f.lastModified()))
        addRow(box, "Permissions", if (st != null) permString(st.st_mode) else "?")
        addRow(box, "Owner", if (st != null) uidName(st.st_uid) else "?")
        addRow(box, "Group", if (st != null) gidName(st.st_gid) else "?")
        var fileV: TextView? = null
        var folderV: TextView? = null
        if (isDir) {
            fileV = addRow(box, "File Count", "…")
            folderV = addRow(box, "Folder Count", "…")
        }

        dlg = AlertDialog.Builder(this)
            .setTitle("Properties")
            .setView(ScrollView(this).apply { addView(box) })
            .setNeutralButton("MORE", null)
            .setPositiveButton("CLOSE", null)
            .create()
        dlg.show()
        // keep the dialog open when MORE is pressed
        dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { showMore(f, st) }

        if (isDir) {
            Thread {
                val sts = FileOps.stats(f)
                runOnUiThread {
                    if (dlg.isShowing) {
                        sizeV.text = sizeText(sts.bytes)
                        fileV?.text = sts.files.toString()
                        folderV?.text = sts.folders.toString()
                    }
                }
            }.start()
        }
    }

    /** Second page of the properties dialog: paths, times, link info and (for files) checksums. */
    private fun showMore(f: File, st: StructStat?) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), dp(8))
        }
        addRow(box, "Path", f.path)
        try {
            val canon = f.canonicalPath
            if (canon != f.path) addRow(box, "Real path", canon)
        } catch (_: Throwable) {
        }
        if (FileOps.isLink(f)) {
            try {
                addRow(box, "Link to", Os.readlink(f.path))
            } catch (_: Throwable) {
            }
        }
        if (st != null) {
            addRow(box, "Accessed", fmtDateFull(st.st_atime * 1000))
            addRow(box, "Changed", fmtDateFull(st.st_ctime * 1000))
            addRow(box, "Inode", st.st_ino.toString())
            addRow(box, "Links", st.st_nlink.toString())
        }
        addRow(
            box, "Access",
            (if (f.canRead()) "read" else "no read") + ", " +
                (if (f.canWrite()) "write" else "no write") + ", " +
                (if (f.canExecute()) "execute" else "no execute")
        )
        addRow(box, "Hidden", if (f.name.startsWith(".")) "yes" else "no")

        val stop = AtomicBoolean(false)
        var md5V: TextView? = null
        var sha1V: TextView? = null
        var shaV: TextView? = null
        val hashable = f.isFile && !FileOps.isLink(f)
        if (hashable) {
            md5V = addRow(box, "MD5", "calculating…")
            sha1V = addRow(box, "SHA-1", "calculating…")
            shaV = addRow(box, "SHA-256", "calculating…")
            for (v in listOfNotNull(md5V, sha1V, shaV)) {
                v.textSize = 12f
                v.typeface = Typeface.MONOSPACE
                // tap a checksum -> copy it (only once it has been calculated)
                v.setOnClickListener {
                    val t = v.text.toString()
                    if (t.isNotEmpty() && t != "calculating…" && t != "?") copyText(t)
                }
            }
        }

        val dlg = AlertDialog.Builder(this)
            .setTitle("More")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("CLOSE", null)
            .create()
        dlg.setOnDismissListener { stop.set(true) }
        dlg.show()

        if (hashable) {
            Thread {
                var r1: String? = null
                var r2: String? = null
                var r3: String? = null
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
                        r1 = hex(d1.digest())
                        r2 = hex(d2.digest())
                        r3 = hex(d3.digest())
                    }
                } catch (_: Throwable) {
                    r1 = "?"
                    r2 = "?"
                    r3 = "?"
                }
                runOnUiThread {
                    if (dlg.isShowing && r1 != null) {
                        md5V?.text = r1
                        sha1V?.text = r2
                        shaV?.text = r3
                    }
                }
            }.start()
        }
    }

    /**
     * One "label   value" line. Long-press copies the value, or with [tapCopies] a plain tap copies
     * [copyValue] (default: the shown value) and long-press does nothing.
     */
    private fun addRow(
        box: LinearLayout,
        label: String,
        value: String,
        tapCopies: Boolean = true,
        copyValue: String = value,
    ): TextView {
        val line = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(3), 0, dp(3))
        }
        val l = TextView(this).apply {
            text = label
            textSize = 16f
            setTextColor(Themes.cur.text)
        }
        val v = TextView(this).apply {
            text = value
            textSize = 16f
            setTextColor(Themes.cur.text)
        }
        line.addView(l, LinearLayout.LayoutParams(dp(112), LinearLayout.LayoutParams.WRAP_CONTENT))
        line.addView(v, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        if (tapCopies) {
            v.setOnClickListener { copyText(copyValue) }
        } else {
            v.setOnLongClickListener {
                copyText(v.text.toString())
                true
            }
        }
        box.addView(line)
        return v
    }

    private fun sizeText(b: Long): String = fmtSize(b) + " (" + String.format(java.util.Locale.US, "%,d", b) + ")"

    private fun hex(b: ByteArray): String {
        val sb = StringBuilder(b.size * 2)
        for (x in b) sb.append(String.format(java.util.Locale.US, "%02x", x.toInt() and 0xFF))
        return sb.toString()
    }

    /** ls -l style: drwxrws---(2770). */
    private fun permString(mode: Int): String {
        val t = when (mode and 0xF000) {
            0x4000 -> 'd'
            0xA000 -> 'l'
            0x8000 -> '-'
            0x2000 -> 'c'
            0x6000 -> 'b'
            0x1000 -> 'p'
            0xC000 -> 's'
            else -> '?'
        }
        fun tri(shift: Int, special: Boolean, sc: Char): String {
            val r = if ((mode and (4 shl shift)) != 0) 'r' else '-'
            val w = if ((mode and (2 shl shift)) != 0) 'w' else '-'
            val xOn = (mode and (1 shl shift)) != 0
            val x = if (special) (if (xOn) sc else sc.uppercaseChar()) else (if (xOn) 'x' else '-')
            return "" + r + w + x
        }
        return t + tri(6, (mode and 0x800) != 0, 's') +
            tri(3, (mode and 0x400) != 0, 's') +
            tri(0, (mode and 0x200) != 0, 't') +
            String.format(java.util.Locale.US, "(%04o)", mode and 0xFFF)
    }

    private fun uidName(uid: Int): String = when {
        uid == 0 -> "root"
        uid == 1000 -> "system"
        uid == 2000 -> "shell"
        uid == 1023 -> "media_rw"
        uid == 1013 -> "media"
        uid >= 10000 -> {
            val app = uid % 100000
            val user = uid / 100000
            if (app >= 10000) "u${user}_a${app - 10000}" else uid.toString()
        }
        else -> uid.toString()
    }

    private fun gidName(gid: Int): String = when {
        gid == 0 -> "root"
        gid == 1000 -> "system"
        gid == 2000 -> "shell"
        gid == 1023 -> "media_rw"
        gid == 1015 -> "sdcard_rw"
        gid == 1028 -> "sdcard_r"
        gid == 1078 -> "ext_data_rw"
        gid == 1079 -> "ext_obb_rw"
        gid == 9997 -> "everybody"
        gid == 3003 -> "inet"
        gid in 10000..19999 -> "u0_a${gid - 10000}"
        gid in 20000..29999 -> "u0_a${gid - 20000}_cache"
        gid in 50000..59999 -> "all_a${gid - 50000}"
        else -> gid.toString()
    }

    /** Copy to the clipboard. No toast: Android already shows its own "Copied" confirmation. */
    private fun copyText(t: String) {
        val cm = getSystemService(ClipboardManager::class.java)
        cm.setPrimaryClip(ClipData.newPlainText("lsd", t))
    }

    // ---------- home folder per pane ----------

    private fun homeKey(p: Pane) = if (p === left) "homeLeft" else "homeRight"

    // ---------- themes ----------

    private fun showThemeDialog(onApplied: () -> Unit = {}) {
        val list = android.widget.ListView(this).apply {
            divider = null
            setPadding(0, dp(6), 0, dp(6))
        }
        val adapter = object : android.widget.BaseAdapter() {
            override fun getCount() = Themes.all.size
            override fun getItem(i: Int) = Themes.all[i]
            override fun getItemId(i: Int) = i.toLong()
            override fun getView(i: Int, convert: View?, parent: android.view.ViewGroup): View {
                val th = Themes.all[i]
                val row = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(20), dp(8), dp(20), dp(8))
                }
                val preview = object : View(this@MainActivity) {
                    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
                    override fun onDraw(c: Canvas) {
                        val w = width.toFloat()
                        val h = height.toFloat()
                        val r = dp(8).toFloat()
                        p.style = Paint.Style.FILL
                        p.color = th.header
                        c.drawRoundRect(0f, 0f, w, h, r, r, p)
                        p.color = (th.accent and 0xFFFFFF) or 0x33000000
                        c.drawCircle(w * 0.9f, h * 0.1f, h * 0.7f, p)
                        p.color = (th.panel and 0xFFFFFF) or 0xB3000000.toInt()
                        c.drawRoundRect(0f, 0f, w, h, r, r, p)
                        p.style = Paint.Style.STROKE
                        p.strokeWidth = dp(1).toFloat()
                        p.color = th.selected
                        c.drawRoundRect(0f, 0f, w, h, r, r, p)
                        p.style = Paint.Style.FILL
                        p.color = th.header
                        c.drawRect(dp(1).toFloat(), h - dp(8), w - dp(1), h - dp(1), p)
                        p.color = th.folder
                        c.drawRoundRect(dp(7).toFloat(), dp(8).toFloat(), dp(21).toFloat(), dp(18).toFloat(), dp(2).toFloat(), dp(2).toFloat(), p)
                        p.color = th.text
                        c.drawRoundRect(dp(25).toFloat(), dp(10).toFloat(), w - dp(8), dp(14).toFloat(), dp(2).toFloat(), dp(2).toFloat(), p)
                        p.color = th.accent
                        c.drawCircle(w - dp(12), h - dp(14), dp(4).toFloat(), p)
                        p.color = th.subtext
                        c.drawRoundRect(dp(7).toFloat(), dp(24).toFloat(), w * 0.55f, dp(27).toFloat(), dp(2).toFloat(), dp(2).toFloat(), p)
                    }
                }
                row.addView(preview, LinearLayout.LayoutParams(dp(64), dp(44)))
                row.addView(TextView(this@MainActivity).apply {
                    text = th.name
                    textSize = 16f
                    setTextColor(Themes.cur.text)
                    setPadding(dp(16), 0, dp(8), 0)
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                if (th === Themes.cur) {
                    row.addView(TextView(this@MainActivity).apply {
                        text = "✓"
                        textSize = 18f
                        setTextColor(Themes.cur.accent)
                    })
                }
                return row
            }
        }
        list.adapter = adapter
        val dlg = AlertDialog.Builder(this).setTitle("Themes").setView(list).setNegativeButton("Close", null).create()
        list.setOnItemClickListener { _, _, i, _ ->
            val th = Themes.all[i]
            dlg.dismiss()
            if (th === Themes.cur) return@setOnItemClickListener
            if (panesReady) {
                pendingLeft = left.dir
                pendingRight = right.dir
                pendingActiveRight = active === right
            }
            Themes.select(this, th)
            // the Settings dialog was built with the old colours: close it and
            // re-open a freshly built one (new theme) once the activity is recreated
            onApplied()
            pendingReopenSettings = true
            recreate()
        }
        dlg.show()
        list.setSelection(Themes.all.indexOf(Themes.cur))
    }

    private fun homeOf(isLeft: Boolean): File {
        val saved = getSharedPreferences("lsd", MODE_PRIVATE).getString(if (isLeft) "homeLeft" else "homeRight", null)
        if (saved != null) {
            val f = Vfs.file(saved)
            if (f.isDirectory) return f
        }
        return Environment.getExternalStorageDirectory()
    }

    private fun isHome(p: Pane): Boolean =
        getSharedPreferences("lsd", MODE_PRIVATE).getString(homeKey(p), null) == p.dir.path

    private fun sortKeyPref(p: Pane) = homeKey(p) + "Sort"
    private fun sortRevPref(p: Pane) = homeKey(p) + "SortRev"

    /** Apply the sort order saved with this pane's home (if any); call before the first load. */
    private fun restoreHomeSort(p: Pane) {
        val prefs = getSharedPreferences("lsd", MODE_PRIVATE)
        if (prefs.contains(sortKeyPref(p))) {
            p.restoreSort(prefs.getInt(sortKeyPref(p), FileOps.SORT_NAME), prefs.getBoolean(sortRevPref(p), false))
        }
    }

    /**
     * "Set as Home": the active pane starts in its current folder, with its current sort order,
     * every time the app opens. "Remove home" forgets both.
     */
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

    // ---------- "+" create file / folder ----------

    private fun showCreateDialog() {
        if (!panesReady || active.isArchivePreview) return
        val parent = active.dir
        val input = EditText(this).apply {
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_DONE
        }
        val box = FrameLayout(this).apply {
            setPadding(dp(24), dp(4), dp(24), 0)
            addView(input, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
        val dlg = AlertDialog.Builder(this)
            .setTitle("New in " + (if (parent.name.isEmpty()) "/" else parent.name))
            .setView(box)
            .setPositiveButton("Create") { _, _ -> createEntry(parent, input.text.toString()) }
            .setNegativeButton("Cancel", null)
            .create()
        input.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_DONE) {
                dlg.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
                true
            } else false
        }
        dlg.show()
        dlg.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        input.requestFocus()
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
        if (target.exists()) {
            toast("Already exists: $rel")
            return
        }
        try {
            if (isDir) {
                if (!target.mkdirs()) throw java.io.IOException("mkdirs failed")
            } else {
                target.parentFile?.let { if (!it.isDirectory && !it.mkdirs()) throw java.io.IOException("mkdirs failed") }
                if (!target.createNewFile()) throw java.io.IOException("create failed")
            }
            toast((if (isDir) "Folder created: " else "File created: ") + rel)
        } catch (ex: Exception) {
            toast("Can't create: ${ex.message}")
        }
        left.load()
        right.load()
    }

    /** Bottom-right arrows: the other pane jumps to the folder the active pane is in. */
    /** Long-press "+": ask for a folder path (keyboard opens at once) and show it in the left pane. */
    private fun showGoToFolderDialog() {
        if (!panesReady) return
        // read the pane path first: inside EditText.apply, "left" would mean the view's own left edge (an Int)
        val startPath = this.left.displayPath
        val input = EditText(this).apply {
            hint = "/storage/emulated/0/Music"
            setSingleLine(true)
            setText(startPath)
            selectAll()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO
        }
        val box = FrameLayout(this).apply {
            setPadding(dp(24), dp(4), dp(24), 0)
            addView(input, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
        val dlg = AlertDialog.Builder(this)
            .setTitle("Go to folder")
            .setView(box)
            .setPositiveButton("Go", null)
            .setNegativeButton("Cancel", null)
            .create()
        val go = {
            var p = input.text.toString().trim()
            if (p.isNotEmpty()) {
                if (p == "~" || p.startsWith("~/")) p = rootPath + p.substring(1)
                val f = if (p.startsWith("/")) Vfs.file(p) else Vfs.file(active.dir.path.trimEnd('/') + "/" + p)
                if (f.isDirectory) {
                    dlg.dismiss()
                    left.navigate(f)
                } else toast("No such folder")
            }
        }
        input.setOnEditorActionListener { _, _, _ -> go(); true }
        dlg.show()
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { go() }
        dlg.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        input.requestFocus()
    }

    private fun mirrorToOtherPane() {
        if (!panesReady) return
        val other = if (active === left) right else left
        if (active.searching) other.showSearchOf(active) else other.navigate(active.dir)
    }

    // ---------- sort / search / font ----------

    private fun showSortDialog() {
        if (!panesReady) return
        val pane = active
        val names = arrayOf("by Name", "by Size", "by Date", "by Type")
        val group = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        names.forEachIndexed { i, n ->
            group.addView(RadioButton(this).apply {
                id = RADIO_BASE + i
                text = n
            })
        }
        group.check(RADIO_BASE + pane.sortKey)
        val rev = CheckBox(this).apply {
            text = "Reverse order"
            isChecked = pane.sortReverse
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), 0)
            addView(group)
            addView(rev)
        }
        AlertDialog.Builder(this)
            .setTitle(if (pane === left) "Sort - Left pane" else "Sort - Right pane")
            .setView(box)
            .setPositiveButton("OK") { _, _ ->
                val k = (group.checkedRadioButtonId - RADIO_BASE).coerceIn(0, 3)
                pane.setSort(k, rev.isChecked)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showSearchDialog() {
        if (!panesReady) return
        val pane = active
        val input = EditText(this).apply {
            hint = "Name contains…"
            setSingleLine(true)
            setText(pane.searchQuery ?: "")
            setSelection(text.length)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEARCH
        }
        val modeFile = RadioButton(this).apply { text = "File"; id = View.generateViewId() }
        val modeContent = RadioButton(this).apply { text = "In-file"; id = View.generateViewId() }
        val modes = android.widget.RadioGroup(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(modeFile)
            addView(modeContent, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(24) })
            check(if (pane.searching && pane.searchContent) modeContent.id else modeFile.id)
        }
        input.hint = "Name contains…"
        modes.setOnCheckedChangeListener { _, checked ->
            input.hint = if (checked == modeContent.id) "Text inside files…" else "Name contains…"
        }
        input.hint = if (pane.searching && pane.searchContent) "Text inside files…" else "Name contains…"
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(4), dp(24), 0)
            addView(modes)
            addView(input, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        val b = AlertDialog.Builder(this)
            .setTitle("Search in " + (if (pane.dir.name.isEmpty()) "/" else pane.dir.name))
            .setView(box)
            .setPositiveButton("Search") { _, _ ->
                val q = input.text.toString().trim()
                val inFiles = modes.checkedRadioButtonId == modeContent.id
                if (q.isEmpty()) pane.clearSearch()
                else if (inFiles && pane.dir is SafFile) toast("In-file search isn't available in the Termux folder")
                else pane.startSearch(q, inFiles)
            }
            .setNegativeButton("Cancel", null)
        if (pane.searching) b.setNeutralButton("Clear") { _, _ -> pane.clearSearch() }
        val dlg = b.create()
        input.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_SEARCH) {
                dlg.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
                true
            } else false
        }
        dlg.show()
        dlg.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        input.requestFocus()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    private fun showArchiveFormatDialog(pane: Pane, files: List<File>) {
        val other = if (pane === left) right else left
        if (other.dir is SafFile || files.any { it is SafFile }) {
            toast("Archives can't be created from or into the Termux folder. Use shared storage.")
            return
        }
        showCompactMenu("Create archive", listOf("ZIP", "TAR")) { label ->
            val destination = if (pane === left) right else left
            showArchiveNameDialog(files, destination.dir, if (label == "ZIP") ArchiveOps.ZIP else ArchiveOps.TAR)
        }
    }

    private fun showArchiveNameDialog(files: List<File>, destination: File, format: String) {
        val input = EditText(this).apply {
            setSingleLine(true)
            setText("")
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_DONE
        }
        val box = FrameLayout(this).apply {
            setPadding(dp(24), dp(4), dp(24), 0)
            addView(input, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
        val dlg = AlertDialog.Builder(this)
            .setTitle("Archive name")
            .setView(box)
            .setPositiveButton("Create") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty()) OpService.startArchive(this, files.map { it.path }, destination.path, name, format)
                else toast("Enter an archive name")
            }
            .setNegativeButton("Cancel", null)
            .create()
        input.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_DONE) {
                dlg.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
                true
            } else false
        }
        dlg.show()
        dlg.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        input.requestFocus()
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
                if (f.length() > CodeEditorActivity.MAX_EDIT_BYTES) { openWithSystem(f); return }
                AlertDialog.Builder(this).setTitle(f.name).setMessage("Open this file in the text editor with Shell highlighting?")
                    .setPositiveButton("Open in Text Editor") { _, _ ->
                        startActivity(Intent(this, CodeEditorActivity::class.java).putExtra("path", f.path).putExtra("syntax", "shell"))
                    }.setNegativeButton("Cancel", null).show()
                return
            }
            startActivity(Intent(this, CodeEditorActivity::class.java).putExtra("path", f.path))
            return
        }
        if (f is SafFile) {
            openTermuxFile(f)
            return
        }
        openWithSystem(f)
    }

    private fun openMpv(media: String) {
        // Give the player the memory: the folder thumbnails are rebuilt on demand afterwards.
        Thumbs.clear()
        try {
            startActivity(Intent(this, MpvPlayerActivity::class.java).putExtra("media", media))
        } catch (_: Throwable) {
            toast("Could not open player")
        }
    }

    /** Termux files are not readable by other apps directly: hand over a temporary copy. */
    private fun openTermuxFile(f: SafFile, chooser: Boolean = false) {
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
        if (f is SafFile) openTermuxFile(f, chooser = true) else openWithSystem(f, chooser = true)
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
                        arrayOf(android.content.ComponentName(this, "${packageName}.ViewReceiver"))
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

    // ---------- back ----------

    private fun handleBack() {
        // The Back that just closed the player must not also close the file manager.
        if (android.os.SystemClock.elapsedRealtime() - MpvPlayerActivity.closedAt < 900) return
        if (!panesReady) {
            finish()
            return
        }
        val holder = selPane()
        if (holder != null) {
            holder.clearSelection()
            return
        }
        if (active.searching) {
            active.clearSearch()
            return
        }
        if (active.dir.path != rootPath && active.goUp()) return
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        handleBack()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
