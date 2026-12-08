package com.nejuni.lsd

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.Editable
import android.text.InputType
import android.text.Layout
import android.text.Spannable
import android.text.TextUtils
import android.text.TextPaint
import android.text.TextWatcher
import android.text.style.BackgroundColorSpan
import android.text.style.CharacterStyle
import android.text.style.UpdateAppearance
import android.view.ScaleGestureDetector
import android.util.TypedValue
import android.view.ActionMode
import android.view.Gravity
import android.view.MotionEvent
import android.view.KeyEvent
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.Executors
import java.util.regex.Matcher
import java.util.regex.Pattern

/**
 * Lightweight local text/code editor: toolbar (menu, undo, redo, save, edit, jump start/end, more), a file / cursor
 * info row, line numbers with wrap markers, a current-line band, an extra-keys row and Gruvbox highlighting.
 * Files open in read-only "view" mode; the keyboard only appears after tapping the pencil icon.
 */
class CodeEditorActivity : Activity() {
    private lateinit var file: File
    private data class EditorTab(
        var path: String,
        var title: String,
        var cursor: Int = 0,
        var draft: Boolean = false,
        var originDir: String = "",
        var bufferPath: String = "",
    )
    private val tabs = ArrayList<EditorTab>()
    private var activeTab = 0
    private var loadGeneration = 0
    private var tabSwitchPending = false
    private lateinit var editor: CodeEditText
    private lateinit var scroll: ScrollView
    private lateinit var nameView: TextView
    private lateinit var posView: TextView
    private lateinit var undoBtn: ImageButton
    private lateinit var redoBtn: ImageButton
    private lateinit var saveBtn: ImageButton
    private lateinit var editBtn: ImageButton
    private lateinit var jumpBtn: ImageButton
    private lateinit var newTabBtn: ImageButton
    private lateinit var tabsRow: LinearLayout
    private var activeTabLabel: TextView? = null
    private lateinit var keyBar: View
    private lateinit var findBar: View
    private lateinit var findInput: EditText
    private lateinit var replaceInput: EditText
    private lateinit var replaceRow: View
    private lateinit var findCount: TextView
    private var matchSpan: BackgroundColorSpan? = null
    private var findCase = false
    private var downX = 0f
    private var downY = 0f
    private var scaling = false
    private var fontSp = 14f

    private var savedText = ""
    private var loaded = false
    private var editMode = false
    private var highlighting = false
    private var lastDirty = false
    private var jumpAtEnd = false
    private var jumpShown: Boolean? = null
    private var softWrap = true
    private var languageOverride: String? = null
    private val positionHistory = ArrayList<Int>()
    private var positionHistoryIndex = -1
    private var lastTapAt = 0L

    // ---- undo / redo ----
    private class Edit(var start: Int, var removed: String, var added: String)
    private data class PaletteAction(val label: String, val shortcut: String = "", val enabled: () -> Boolean = { true }, val run: () -> Unit)

    private val undoStack = ArrayList<Edit>()
    private val redoStack = ArrayList<Edit>()
    private var pendingRemoved: String? = null
    private var historyBusy = false
    private var lastEditTime = 0L
    private val cacheHandler = Handler(Looper.getMainLooper())
    private var cacheRunnable: Runnable? = null

    private val highlightHandler = Handler(Looper.getMainLooper())
    private val highlightTask = Runnable { if (loaded) highlight(editor.text) }

    private val language: String get() = languageOverride ?: if (tabs.getOrNull(activeTab)?.draft == true) "text" else languageFor(file)
    private val baseTitle: String get() = tabs.getOrNull(activeTab)?.let {
        if (it.draft || !hasNoExtension(it.title)) it.title else it.title + " (.sh)"
    } ?: file.name

    private val cComment by lazy { Themes.cur.com }
    private val cString by lazy { Themes.cur.str }
    private val cKeyword by lazy { Themes.cur.kw }
    private val cNumber by lazy { Themes.cur.num }
    private val cFunction by lazy { Themes.cur.fn }
    private val cOperator by lazy { Themes.cur.op }

    private val keywords = mapOf(
        "python" to "and as assert async await break class continue def del elif else except False finally for from global if import in is lambda None nonlocal not or pass raise return True try while with yield match case",
        "shell" to "case coproc do done elif else esac fi for function if in select then time until while",
        "js" to "async await break case catch class const continue debugger default delete do else export extends false finally for from function if import in instanceof let new null return static super switch this throw true try typeof var void while with yield",
        "java" to "abstract assert boolean break byte case catch char class const continue default do double else enum extends final finally float for if implements import instanceof int interface long native new package private protected public return short static strictfp super switch synchronized this throw throws transient try void volatile while",
        "kotlin" to "as break class continue do else false for fun if in interface is null object package return super this throw true try typealias typeof val var when while",
        "c" to "auto break case char const continue default do double else enum extern float for goto if inline int long register restrict return short signed sizeof static struct switch typedef union unsigned void volatile while",
        "rust" to "as async await break const continue crate dyn else enum extern false fn for if impl in let loop match mod move mut pub ref return self Self static struct super trait true type unsafe use where while",
        "cpp" to "alignas alignof asm auto bool break case catch char class const constexpr continue default delete do double else enum explicit export extern false float for friend goto if inline int long namespace new nullptr operator private protected public register return short signed sizeof static struct switch template this throw try typedef typename union unsigned using virtual void volatile while",
        "go" to "break case chan const continue default defer else fallthrough for func go goto if import interface map package range return select struct switch type var",
        "sql" to "select from where insert into values update set delete create table alter drop join left right inner outer on as and or not null primary key foreign references group by order having limit offset",
        "json" to "true false null",
        "ruby" to "alias and begin BEGIN break case class def defined do else elsif end END ensure false for if in module next nil not or redo rescue retry return self super then true undef unless until when while yield",
        "php" to "abstract and array as break callable case catch class clone const continue declare default do else elseif empty endfor endforeach endif endswitch endwhile eval exit extends final finally for foreach function global goto if implements include include_once instanceof interface isset list namespace new or print private protected public require require_once return static switch throw trait try unset use var while xor yield",
        "powershell" to "begin break catch class continue data define do dynamicparam else elseif end enum exit filter finally for foreach from function if in param process return switch throw trap try until using var while workflow",
        "lua" to "and break do else elseif end false for function goto if in local nil not or repeat return then true until while",
        "csharp" to "abstract as base bool break byte case catch char checked class const continue decimal default delegate do double else enum event explicit extern false finally fixed float for foreach goto if implicit in int interface internal is lock long namespace new null object operator out override params private protected public readonly ref return sbyte sealed short sizeof stackalloc static string struct switch this throw true try typeof uint ulong unchecked unsafe ushort using virtual void volatile while",
        "dart" to "abstract as assert async await break case catch class const continue default deferred do dynamic else enum export extends external factory false final finally for Function get if implements import in is library new null on operator part rethrow return set static super switch sync this throw true try typedef var void while with yield",
        "typescript" to "any as async await boolean break case catch class const continue debugger declare default delete do else enum export extends false finally for from function get if implements import in instanceof interface keyof let module namespace never new null number object package private protected public readonly require return set static string super switch symbol this throw true try type typeof var void while with yield",
        "tsx" to "any as async await boolean break case catch class const continue debugger declare default delete do else enum export extends false finally for from function get if implements import in instanceof interface keyof let module namespace never new null number object package private protected public readonly require return set static string super switch symbol this throw true try type typeof var void while with yield",
        "swift" to "associatedtype class deinit enum extension fileprivate func import init inout internal let open operator private protocol public rethrows static struct subscript typealias var break case continue default defer do else fallthrough for guard if repeat return switch where while as false is nil self Self super throw throws true try",
        "groovy" to "as assert break case catch class const continue def default do else enum extends false finally for goto if implements import in instanceof interface new null package return super switch this throw throws trait true try while",
        "vb" to "addhandler and as boolean byref byte byval call case catch class const continue date decimal declare default delegate dim do double each else elseif end enum erase error event exit false finally for friend function get global gosub goto handles if implements imports in inherits integer interface is let lib like long loop me module mustinherit mustoverride mybase myclass namespace new next not nothing object on operator option optional or overloads overrides paramarray partial private property protected public raiseevent read redim removehandler resume return sbyte select set shadows shared short single static step stop string structure sub synclock then throw to true try typeof uinteger ulong ushort using variant wend when while with withevents writeonly xor",
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        Themes.apply(this)
        super.onCreate(savedInstanceState)
        Vfs.init(this)
        // Edge-to-edge window (always the case on Android 15+): the toolbar must not sit under the status bar.
        window.setDecorFitsSystemWindows(false)
        window.isNavigationBarContrastEnforced = false
        val path = intent.getStringExtra("path")
        if (path == null) {
            finish()
            return
        }
        restoreTabs(path)
        file = Vfs.file(tabs[activeTab].path)
        languageOverride = intent.getStringExtra("syntax") ?: getSharedPreferences("editor", MODE_PRIVATE).getString("syntax:${file.absolutePath}", null)
        softWrap = getSharedPreferences("editor", MODE_PRIVATE).getBoolean("softWrap", true)
        if (file !is PrivilegedFile && (!file.isFile || file.length() > MAX_EDIT_BYTES)) {
            Toast.makeText(this, "File is missing or larger than 1 MB", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        buildUi()
        loadFile()
    }

    private fun restoreTabs(incomingPath: String) {
        val prefs = getSharedPreferences("editor_session", MODE_PRIVATE)
        val draftRoot = File(cacheDir, "shared").absolutePath.trimEnd('/') + "/"
        val stored = prefs.getString("tabs", null)
        if (stored != null) try {
            val array = JSONArray(stored)
            for (i in 0 until minOf(array.length(), 20)) {
                val item = array.optJSONObject(i) ?: continue
                val path = item.optString("path")
                if (path.isBlank() || tabs.any { it.path == path }) continue
                val draft = item.optBoolean("draft")
                if (draft && (!path.startsWith(draftRoot) || !File(path).isFile)) continue
                val restoredFile = if (draft) null else runCatching { Vfs.file(path) }.getOrNull()
                if (!draft && restoredFile !is PrivilegedFile && !runCatching { restoredFile?.isFile == true }.getOrDefault(false)) continue
                val buffer = item.optString("bufferPath").ifBlank { if (draft) path else cachePathFor(path) }
                tabs.add(EditorTab(path, item.optString("title", File(path).name), item.optInt("cursor", 0), draft, item.optString("originDir"), buffer))
            }
        } catch (_: Throwable) {
            tabs.clear()
        }
        val existing = tabs.indexOfFirst { it.path == incomingPath }
        if (existing >= 0) activeTab = existing
        else {
            val incoming = Vfs.file(incomingPath)
            val draft = intent.getBooleanExtra("draft", false)
            tabs.add(0, EditorTab(incomingPath, if (draft) "Untitled" else incoming.name, 0, draft, intent.getStringExtra("originDir") ?: incoming.parent.orEmpty(), if (draft) incomingPath else cachePathFor(incomingPath)))
            activeTab = 0
        }
        if (tabs.isEmpty()) {
            val incoming = Vfs.file(incomingPath)
            tabs.add(EditorTab(incomingPath, incoming.name, 0, false, incoming.parent ?: "", cachePathFor(incomingPath)))
            activeTab = 0
        }
        persistTabs()
    }

    private fun persistTabs() {
        val array = JSONArray()
        tabs.forEach { tab ->
            array.put(JSONObject().put("path", tab.path).put("title", tab.title).put("cursor", tab.cursor)
                .put("draft", tab.draft).put("originDir", tab.originDir).put("bufferPath", tab.bufferPath))
        }
        getSharedPreferences("editor_session", MODE_PRIVATE).edit()
            .putString("tabs", array.toString()).putInt("active", activeTab).apply()
    }

    private fun renderTabs() {
        if (!::tabsRow.isInitialized) return
        activeTabLabel = null
        tabsRow.removeAllViews()
        tabs.forEachIndexed { index, tab ->
            val isActive = index == activeTab
            val title = if (tab.draft) tab.title else tab.title + if (hasNoExtension(tab.title)) " (.sh)" else ""
            val label = TextView(this).apply {
                text = (if (isActive && isDirty()) "• " else "") + title
                textSize = 14f
                setTextColor(if (isActive) Themes.cur.text else Themes.cur.subtext)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.MIDDLE
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), 0, dp(3), 0)
                isClickable = true
                background = selectableBg()
                setOnClickListener { selectTab(index) }
                setOnLongClickListener { closeTab(index); true }
            }
            if (isActive) activeTabLabel = label
            val close = TextView(this).apply {
                text = "×"
                textSize = 19f
                gravity = Gravity.CENTER
                setTextColor(if (isActive) Themes.cur.icon else Themes.cur.hint)
                minWidth = dp(34)
                isClickable = true
                background = selectableBg()
                contentDescription = "Close ${tab.title}"
                setOnClickListener { closeTab(index) }
            }
            val line = View(this).apply { setBackgroundColor(if (isActive) Themes.cur.accent else Themes.cur.header) }
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(if (isActive) Themes.cur.panel else Themes.cur.header)
                addView(LinearLayout(this@CodeEditorActivity).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(label, LinearLayout.LayoutParams(dp(118), dp(40)))
                    addView(close, LinearLayout.LayoutParams(dp(34), dp(40)))
                })
                addView(line, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(2)))
            }
            tabsRow.addView(item, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(42)))
        }
        val add = TextView(this).apply {
            text = "+"
            textSize = 24f
            gravity = Gravity.CENTER
            setTextColor(Themes.cur.icon)
            contentDescription = "New tab"
            background = selectableBg()
            setOnClickListener { createTab() }
        }
        tabsRow.addView(add, LinearLayout.LayoutParams(dp(48), dp(42)))
    }

    private fun createTab() {
        if (tabs.size >= 20 || tabSwitchPending) return
        tabSwitchPending = true
        autoSaveCurrent { ok ->
            if (!ok) { tabSwitchPending = false; return@autoSaveCurrent }
            val dir = tabs.getOrNull(activeTab)?.let { if (it.draft) it.originDir else file.parent }.orEmpty()
            val number = (tabs.mapNotNull { Regex("^Untitled-(\\d+)$").matchEntire(it.title)?.groupValues?.get(1)?.toIntOrNull() }.maxOrNull() ?: 0) + 1
            val draft = File(File(cacheDir, "shared").apply { mkdirs() }, "Untitled-$number-${System.currentTimeMillis()}.txt")
            try {
                draft.writeText("")
                tabs.add(EditorTab(draft.absolutePath, "Untitled-$number", 0, true, dir, draft.absolutePath))
                activateTab(tabs.lastIndex)
            } catch (_: Throwable) {
                tabSwitchPending = false
                Toast.makeText(this, "Couldn't create a new tab", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun selectTab(index: Int) {
        if (index !in tabs.indices || index == activeTab || tabSwitchPending) return
        tabSwitchPending = true
        autoSaveCurrent { ok ->
            if (ok) activateTab(index) else tabSwitchPending = false
        }
    }

    private fun activateTab(index: Int, captureCurrent: Boolean = true) {
        if (index !in tabs.indices) return
        tabSwitchPending = true
        val oldTab = tabs.getOrNull(activeTab)
        if (captureCurrent && oldTab != null && ::editor.isInitialized) oldTab.cursor = editor.selectionEnd.coerceAtLeast(0)
        if (::editor.isInitialized) {
            getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(editor.windowToken, 0)
            editMode = false
            editor.editing = false
            editor.setShowSoftInputOnFocus(false)
            if (::editBtn.isInitialized) {
                editBtn.setImageResource(R.drawable.ic_player_lock)
                editBtn.setColorFilter(Themes.cur.icon)
            }
            editor.clearFocus()
            highlighting = true
            editor.setText("")
            highlighting = false
        }
        activeTab = index
        file = Vfs.file(tabs[index].path)
        languageOverride = getSharedPreferences("editor", MODE_PRIVATE).getString("syntax:${file.absolutePath}", null)
        savedText = ""
        loaded = false
        undoStack.clear()
        redoStack.clear()
        positionHistory.clear()
        positionHistoryIndex = -1
        updateHistoryButtons()
        persistTabs()
        renderTabs()
        if (::nameView.isInitialized) nameView.text = baseTitle
        if (::editBtn.isInitialized) editBtn.setColorFilter(Themes.cur.icon)
        loadFile()
        tabSwitchPending = false
    }

    private fun autoSaveCurrent(done: (Boolean) -> Unit) {
        if (!loaded) { done(true); return }
        cacheRunnable?.let(cacheHandler::removeCallbacks)
        cacheRunnable = null
        val content = editor.text.toString()
        val savingPath = tabs[activeTab].bufferPath.ifBlank { cachePathFor(tabs[activeTab].path) }
        tabs[activeTab].bufferPath = savingPath
        io.execute {
            val ok = try {
                File(savingPath).apply { parentFile?.mkdirs() }.writeText(content, Charsets.UTF_8)
                true
            } catch (_: Throwable) { false }
            runOnUiThread {
                if (!ok) Toast.makeText(this, "Couldn't cache editor changes", Toast.LENGTH_LONG).show()
                persistTabs(); updateDirty(); renderTabs()
                done(ok)
            }
        }
    }

    private fun closeTab(index: Int) {
        if (index !in tabs.indices || tabSwitchPending) return
        if (index != activeTab) {
            val removed = tabs.removeAt(index)
            File(removed.bufferPath).delete()
            if (removed.draft) File(removed.path).delete()
            if (index < activeTab) activeTab--
            persistTabs(); renderTabs()
            return
        }
        tabSwitchPending = true
        autoSaveCurrent { ok ->
            if (!ok) { tabSwitchPending = false; return@autoSaveCurrent }
            tabs[index].cursor = editor.selectionEnd.coerceAtLeast(0)
            val removed = tabs.removeAt(index)
            File(removed.bufferPath).delete()
            if (removed.draft) File(removed.path).delete()
            if (tabs.isEmpty()) {
                activeTab = 0
                persistTabs()
                finish()
                return@autoSaveCurrent
            }
            activeTab = (index - 1).coerceAtLeast(0)
            activateTab(activeTab, captureCurrent = false)
        }
    }

    private fun saveAs() {
        if (!loaded) return
        val input = EditText(this).apply {
            setText(if (tabs[activeTab].draft) tabs[activeTab].title + ".txt" else tabs[activeTab].title)
            setSelection(length())
            setSingleLine(true)
            setTextColor(Themes.cur.text)
            setHintTextColor(Themes.cur.hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        val parent = FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(input) }
        val dialog = AlertDialog.Builder(this).setTitle("Save As").setView(parent)
            .setPositiveButton("Save", null).setNegativeButton("Cancel", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = input.text.toString().trim()
                val dir = Vfs.file(tabs[activeTab].originDir.ifBlank { file.parent.orEmpty() })
                if (name.isBlank() || name in setOf(".", "..") || name.contains('/') || name.contains('\\')) {
                    Toast.makeText(this, "Enter a valid filename", Toast.LENGTH_SHORT).show(); return@setOnClickListener
                }
                val target = Vfs.child(dir, name)
                val content = editor.text.toString()
                tabSwitchPending = true
                io.execute {
                    val invalidDir = !dir.isDirectory
                    val exists = !invalidDir && target.exists()
                    val ok = if (invalidDir || exists) false else try {
                        Vfs.openOut(target).bufferedWriter(Charsets.UTF_8).use { it.write(content) }; true
                    } catch (_: Throwable) { false }
                    runOnUiThread {
                        if (invalidDir) {
                            Toast.makeText(this, "Target folder unavailable", Toast.LENGTH_SHORT).show()
                            tabSwitchPending = false
                            return@runOnUiThread
                        }
                        if (exists) {
                            Toast.makeText(this, "File already exists", Toast.LENGTH_SHORT).show()
                            tabSwitchPending = false
                            return@runOnUiThread
                        }
                        if (ok) {
                            val tab = tabs[activeTab]
                            if (tab.draft) File(tab.path).delete()
                            tab.path = target.path; tab.title = target.name; tab.draft = false
                            tab.originDir = target.parent ?: tab.originDir
                            file = target; savedText = content
                            tab.bufferPath = cachePathFor(target.path)
                            runCatching { File(tab.bufferPath).apply { parentFile?.mkdirs() }.writeText(content, Charsets.UTF_8) }
                            val syntaxPrefs = getSharedPreferences("editor", MODE_PRIVATE).edit()
                            if (languageOverride == null) syntaxPrefs.remove("syntax:${target.absolutePath}")
                            else syntaxPrefs.putString("syntax:${target.absolutePath}", languageOverride)
                            syntaxPrefs.apply()
                            persistTabs(); renderTabs(); updateDirty(); dialog.dismiss()
                        } else Toast.makeText(this, "Couldn't save file", Toast.LENGTH_LONG).show()
                        tabSwitchPending = false
                    }
                }
            }
            input.requestFocus()
            dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
            input.post { getSystemService(InputMethodManager::class.java).showSoftInput(input, InputMethodManager.SHOW_IMPLICIT) }
        }
        dialog.show()
    }

    // ------------------------------------------------------------------ UI

    private fun buildUi() {
        val match = LinearLayout.LayoutParams.MATCH_PARENT
        val wrap = LinearLayout.LayoutParams.WRAP_CONTENT

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            // shows behind the status / navigation bars, so it uses the toolbar colour
            setBackgroundColor(Themes.cur.header)
        }

        // ---- top toolbar: menu | undo redo save edit jump more ----
        val toolbar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), 0, dp(4), 0)
            setBackgroundColor(Themes.cur.header)
        }
        val menuBtn = iconButton(R.drawable.ic_menu, "Menu") { showFileMenu(it) }
        val minimizeBtn = iconButton(R.drawable.ic_minimize, "Minimize editor") { requestClose() }
        undoBtn = iconButton(R.drawable.ic_undo, "Undo") { undo() }
        redoBtn = iconButton(R.drawable.ic_redo, "Redo") { redo() }
        saveBtn = iconButton(R.drawable.ic_save, "Save") { saveFile() }
        editBtn = iconButton(R.drawable.ic_player_lock, "Edit file") { setEditing(!editMode) }
        jumpBtn = iconButton(R.drawable.ic_jump_end, "Go to end of file") { jump() }
        val moreBtn = iconButton(R.drawable.ic_more, "More") { showMoreMenu(it) }
        toolbar.addView(menuBtn)
        toolbar.addView(minimizeBtn)
        toolbar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        toolbar.addView(undoBtn)
        toolbar.addView(redoBtn)
        toolbar.addView(saveBtn)
        newTabBtn = iconButton(R.drawable.ic_add, "New tab") { createTab() }
        toolbar.addView(newTabBtn)
        toolbar.addView(editBtn)
        toolbar.addView(moreBtn)
        root.addView(toolbar, LinearLayout.LayoutParams(match, dp(52)))

        val tabsScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            setBackgroundColor(Themes.cur.header)
        }
        tabsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM }
        tabsScroll.addView(tabsRow, FrameLayout.LayoutParams(wrap, dp(42)))
        root.addView(tabsScroll, LinearLayout.LayoutParams(match, dp(42)))
        renderTabs()

        // ---- info row: file name | line:col  UTF-8 ----
        val info = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), 0, dp(16), 0)
            setBackgroundColor(Themes.cur.header)
        }
        nameView = TextView(this).apply {
            setTextColor(Themes.cur.text)
            textSize = 15f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MIDDLE
            text = baseTitle
        }
        posView = TextView(this).apply {
            setTextColor(Themes.cur.subtext)
            textSize = 14f
            maxLines = 1
            text = "1:1  UTF-8"
        }
        info.addView(nameView, LinearLayout.LayoutParams(0, wrap, 1f))
        info.addView(posView, LinearLayout.LayoutParams(wrap, wrap))
        // File names live in the tab strip; keep the editor viewport close to the reference layout.
        root.addView(
            View(this).apply { setBackgroundColor(Themes.cur.selected) },
            LinearLayout.LayoutParams(match, 1)
        )

        // ---- find & replace bar (hidden until opened from the menu) ----
        findBar = buildFindBar().also { it.visibility = View.GONE }
        root.addView(findBar, LinearLayout.LayoutParams(match, wrap))

        // ---- editor ----
        scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(Themes.cur.panel)
            isVerticalScrollBarEnabled = true
            isScrollbarFadingEnabled = true
            overScrollMode = View.OVER_SCROLL_NEVER
            verticalScrollbarThumbDrawable = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(2).toFloat()
                setColor((Themes.cur.subtext and 0xFFFFFF) or 0x99000000.toInt())
                setSize(dp(4), dp(48))
            }
        }
        editor = CodeEditText(this).apply {
            typeface = Typeface.MONOSPACE
            fontSp = getSharedPreferences("editor", MODE_PRIVATE).getFloat("fontSp", 14f).coerceIn(8f, 32f)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSp)
            setLineSpacing(0f, 1.12f)
            gravity = Gravity.TOP or Gravity.START
            highlightColor = (Themes.cur.accent and 0xFFFFFF) or 0x55000000
            setTextColor(Themes.cur.text)
            setHintTextColor(Themes.cur.hint)
            setBackgroundColor(Themes.cur.panel)
            setPadding(dp(8), dp(8), dp(20), dp(24))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            isSingleLine = false
            setHorizontallyScrolling(!softWrap) // wrap long lines by default, like the reference editor
            editing = false
        }
        val scaler = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(d: ScaleGestureDetector): Boolean {
                scaling = true
                return true
            }

            override fun onScale(d: ScaleGestureDetector): Boolean {
                fontSp = (fontSp * d.scaleFactor).coerceIn(8f, 32f)
                editor.setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSp)
                editor.refreshGutter()
                return true
            }

            override fun onScaleEnd(d: ScaleGestureDetector) {
                scaling = false
                getSharedPreferences("editor", MODE_PRIVATE).edit().putFloat("fontSp", fontSp).apply()
            }
        })
        editor.setOnTouchListener { _, event ->
            scaler.onTouchEvent(event)
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                downX = event.x
                downY = event.y
            }
            if (scaling || event.pointerCount > 1) {
                scroll.requestDisallowInterceptTouchEvent(true)
                return@setOnTouchListener true
            }
            if (event.actionMasked == MotionEvent.ACTION_UP) {
                if (lastTapAt != 0L && event.eventTime - lastTapAt <= 350L && !editMode) {
                    lastTapAt = 0L
                    setEditing(true)
                } else lastTapAt = event.eventTime
            }
            false
        }
        editor.setOnLongClickListener { view ->
            // hold to select (view AND edit mode): make sure the word under the finger really gets selected
            editor.post {
                if (!editor.hasSelection()) selectWordAt(editor.getOffsetForPosition(downX, downY))
            }
            false
        }
        // view mode: tapping the text never opens the keyboard (only the pencil icon does)
        editor.setShowSoftInputOnFocus(false)
        editor.onLineActions = { showLineActions(editor) }
        editor.refreshGutter()
        scroll.addView(editor, FrameLayout.LayoutParams(match, wrap))
        root.addView(scroll, LinearLayout.LayoutParams(match, 0, 1f))

        // ---- extra keys (only while the keyboard is up) ----
        keyBar = buildKeyBar().also { it.visibility = View.GONE }
        root.addView(keyBar, LinearLayout.LayoutParams(match, dp(44)))

        setContentView(root)

        // Keep everything clear of the status bar, display cutout, navigation bar and the keyboard.
        root.setOnApplyWindowInsetsListener { v, ins ->
            val b = ins.getInsets(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime()
            )
            v.setPadding(b.left, b.top, b.right, b.bottom)
            val imeUp = ins.isVisible(WindowInsets.Type.ime())
            keyBar.visibility = if (imeUp && editMode) View.VISIBLE else View.GONE
            ins
        }
        root.requestApplyInsets()

        scroll.setOnScrollChangeListener { _, _, _, _, _ ->
            updateJumpIcon()
            scheduleWindowHighlight()
        }
        editor.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateJumpIcon() }
        editor.onCaretMoved = {
            updatePos()
            updateJumpIcon()
            rememberPosition()
        }
        editor.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {
                if (historyBusy || !loaded || s == null) return
                pendingRemoved = if (count > 0) s.subSequence(start, start + count).toString() else ""
            }

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                invalidateMatches()
                if (historyBusy || !loaded || s == null) return
                val removed = pendingRemoved ?: return
                pendingRemoved = null
                val added = if (count > 0) s.subSequence(start, start + count).toString() else ""
                recordEdit(start, removed, added)
            }

            override fun afterTextChanged(s: Editable?) {
                if (highlighting || s == null) return
                editor.refreshGutter()
                highlightHandler.removeCallbacks(highlightTask)
                highlightHandler.postDelayed(highlightTask, 120)
                updateDirty()
                updateHistoryButtons()
                updatePos()
                cacheRunnable?.let(cacheHandler::removeCallbacks)
                val tabIndex = activeTab
                val targetCache = tabs.getOrNull(tabIndex)?.bufferPath.orEmpty()
                cacheRunnable = Runnable {
                    if (loaded && tabIndex == activeTab && targetCache.isNotBlank()) {
                        // snapshot once per pause in typing, not once per keystroke (a 1 MB copy each time froze the UI)
                        val textSnapshot = editor.text.toString()
                        io.execute {
                            runCatching { File(targetCache).apply { parentFile?.mkdirs() }.writeText(textSnapshot, Charsets.UTF_8) }
                            persistTabs()
                        }
                    }
                }
                cacheHandler.postDelayed(cacheRunnable!!, 600)
            }
        })

        window.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
            WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN
        )
        updateHistoryButtons()
        updateDirty()
    }

    private fun selectableBg(): Drawable? {
        val tv = TypedValue()
        theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)
        return if (tv.resourceId != 0) getDrawable(tv.resourceId) else null
    }

    private fun iconButton(res: Int, desc: String, action: (View) -> Unit): ImageButton = ImageButton(this).apply {
        setImageResource(res)
        setColorFilter(Themes.cur.icon)
        contentDescription = desc
        scaleType = ImageView.ScaleType.CENTER
        background = selectableBg()
        setOnClickListener { action(it) }
        layoutParams = LinearLayout.LayoutParams(dp(44), dp(48))
    }

    private fun buildKeyBar(): View {
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), 0, dp(4), 0)
        }
        val navigation = listOf(
            "⌘" to "\u0000COMMAND", "⇥" to "\t", "⇧" to "\u0000SELECTLINE",
            "‹" to "\u0000LEFT", "⌃" to "\u0000HOME", "›" to "\u0000RIGHT", "⌄" to "\u0000END",
            "(" to "(", ")" to ")",
        )
        navigation.forEach { (label, action) -> row.addView(keyView(label, action)) }
        // label to inserted text; the arrow inserts a real tab
        val keys = listOf(
            "→" to "\t", "/" to "/", "+" to "+", "-" to "-", "*" to "*", "=" to "=", "<" to "<", ">" to ">",
            "(" to "(", ")" to ")", "[" to "[", "]" to "]", "{" to "{", "}" to "}", "\"" to "\"", "'" to "'",
            "#" to "#", "$" to "$", "&" to "&", "|" to "|", "\\" to "\\", ";" to ";", ":" to ":", "_" to "_",
            "~" to "~", "!" to "!", "?" to "?", "%" to "%", "@" to "@", "^" to "^", "`" to "`", "," to ",", "." to ".",
        )
        for (key in keys) row.addView(keyView(key.first, key.second))
        return HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            setBackgroundColor(Themes.cur.header)
            addView(row, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }
    }

    private fun keyView(label: String, insert: String): TextView = TextView(this).apply {
        text = label
        textSize = 18f
        typeface = Typeface.MONOSPACE
        gravity = Gravity.CENTER
        setTextColor(Themes.cur.icon)
        minWidth = dp(44)
        setPadding(dp(6), 0, dp(6), 0)
        background = selectableBg()
        isClickable = true // never takes focus, so the keyboard stays up
        setOnClickListener {
            when (insert) {
                "\u0000COMMAND" -> openCommandPalette()
                "\u0000SELECTLINE" -> {
                    val p = editor.selectionEnd.coerceAtLeast(0)
                    val start = editor.text.lastIndexOf('\n', (p - 1).coerceAtLeast(0)).let { if (it < 0) 0 else it + 1 }
                    editor.setSelection(start, p)
                }
                "\u0000LEFT" -> editor.setSelection((editor.selectionStart - 1).coerceAtLeast(0))
                "\u0000RIGHT" -> editor.setSelection((editor.selectionEnd + 1).coerceAtMost(editor.length()))
                "\u0000HOME" -> editor.setSelection(editor.text.lastIndexOf('\n', (editor.selectionStart - 1).coerceAtLeast(0)).let { if (it < 0) 0 else it + 1 })
                "\u0000END" -> editor.setSelection(editor.text.indexOf('\n', editor.selectionEnd).let { if (it < 0) editor.length() else it })
                else -> insertText(insert)
            }
        }
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT)
    }

    private fun insertText(s: String) {
        if (!editMode || !loaded) return
        val a = minOf(editor.selectionStart, editor.selectionEnd).coerceAtLeast(0)
        val b = maxOf(editor.selectionStart, editor.selectionEnd).coerceAtLeast(0)
        editor.text.replace(a, b, s)
        editor.setSelection(a + s.length)
    }

    // ------------------------------------------------------------------ menus

    private fun openCommandPalette() {
        if (!loaded) return
        val c = Themes.cur
        val dialog = Dialog(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply { setColor(c.dialog); cornerRadius = dp(16).toFloat() }
        }
        val query = EditText(this).apply {
            hint = "Type command"
            setSingleLine(true)
            textSize = 17f
            setTextColor(c.text)
            setHintTextColor(c.hint)
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            background = GradientDrawable().apply { setColor(c.dialog); setStroke(dp(1), c.accent) }
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        content.addView(query, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)))
        val items = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(items)
        }
        content.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        val actions = listOf(
            PaletteAction("Command palette", "Ctrl-Shift-P") { openCommandPalette() },
            PaletteAction("Copy", "Ctrl-C") { copySelection(false) },
            PaletteAction("Cut", "Ctrl-X", { editMode && editor.hasSelection() }) { editor.onTextContextMenuItem(android.R.id.cut) },
            PaletteAction("Duplicate line", "Ctrl-D", { editMode }) { applyLineAction(6) },
            PaletteAction("Find", "Ctrl-F") { openFind() },
            PaletteAction("Go to line", "Ctrl-G") { showGoToLine() },
            PaletteAction("New file", "Ctrl-N") { createTab() },
            PaletteAction("Paste", "Ctrl-V", { editMode }) { editor.onTextContextMenuItem(android.R.id.paste) },
            PaletteAction(if (editMode) "Read-only mode" else "Edit mode", "Ctrl-E") { setEditing(!editMode) },
            PaletteAction("Redo", "Ctrl-Y", { redoStack.isNotEmpty() }) { redo() },
            PaletteAction("Replace", "Ctrl-H") { openFind(); replaceRow.visibility = View.VISIBLE },
            PaletteAction("Save", "Ctrl-S", { loaded && editor.text.toString() != savedText }) { saveFile() },
            PaletteAction("Save as", "Ctrl-Shift-S") { saveAs() },
            PaletteAction("Select all", "Ctrl-A") { editor.requestFocus(); editor.selectAll() },
            PaletteAction("Syntax: ${syntaxLabel(language)}") { showSyntaxPicker() },
            PaletteAction(if (softWrap) "Soft wrap: On" else "Soft wrap: Off") { setSoftWrap(!softWrap) },
            PaletteAction("Undo", "Ctrl-Z", { undoStack.isNotEmpty() }) { undo() },
            PaletteAction("Line actions") { showLineActions(editor) },
            PaletteAction("Jump to ${if (jumpAtEnd) "start" else "end"}") { jump() },
        )
        fun render(filter: String) {
            items.removeAllViews()
            actions.filter { it.label.contains(filter, ignoreCase = true) }.forEach { action ->
                val row = LinearLayout(this).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(8), 0, dp(8), 0)
                    background = selectableBg()
                    isClickable = true
                    isEnabled = action.enabled()
                    alpha = if (isEnabled) 1f else 0.42f
                    setOnClickListener {
                        dialog.dismiss()
                        action.run()
                    }
                }
                val label = TextView(this).apply {
                    text = action.label
                    textSize = 16f
                    setTextColor(c.text)
                    gravity = Gravity.CENTER_VERTICAL
                    text = "⌘   ${action.label}"
                    setTextColor(c.text)
                }
                row.addView(label, LinearLayout.LayoutParams(0, dp(48), 1f))
                if (action.shortcut.isNotEmpty()) row.addView(TextView(this).apply {
                    text = action.shortcut
                    textSize = 12f
                    setTextColor(c.subtext)
                    gravity = Gravity.CENTER_VERTICAL
                })
                items.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)))
            }
        }
        render("")
        query.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, st: Int, before: Int, count: Int) = render(s?.toString().orEmpty())
            override fun afterTextChanged(s: Editable?) = Unit
        })
        dialog.setContentView(content)
        dialog.setOnShowListener {
            val w = dialog.window ?: return@setOnShowListener
            w.setBackgroundDrawableResource(android.R.color.transparent)
            w.setLayout(minOf(resources.displayMetrics.widthPixels - dp(40), dp(460)), (resources.displayMetrics.heightPixels * 0.78f).toInt())
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            query.requestFocus()
            query.post { getSystemService(InputMethodManager::class.java).showSoftInput(query, InputMethodManager.SHOW_IMPLICIT) }
        }
        dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setLayout(minOf(resources.displayMetrics.widthPixels - dp(40), dp(460)), (resources.displayMetrics.heightPixels * 0.78f).toInt())
    }

    private fun copySelection(cut: Boolean) {
        if (cut && !editMode) return
        val start = editor.selectionStart.coerceAtLeast(0)
        val end = editor.selectionEnd.coerceAtLeast(0)
        if (start == end && cut) return
        val text = if (start == end) editor.text.toString() else editor.text.substring(minOf(start, end), maxOf(start, end))
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("text", text))
        if (cut && start != end) editor.text.delete(minOf(start, end), maxOf(start, end))
    }

    private fun showFileMenu(anchor: View) {
        PopupMenu(this, anchor).apply {
            menu.add(0, 9, 0, "Command palette")
            menu.add(0, 1, 1, "Go to line…")
            menu.add(0, 8, 2, "Find & replace")
            menu.add(0, 2, 3, "Syntax: ${syntaxLabel(language)}")
            menu.add(0, 3, 4, "Previous position")
            menu.add(0, 4, 5, "Next position")
            menu.add(0, 5, 6, "Soft wrap").apply { isCheckable = true; isChecked = softWrap }
            menu.add(0, 6, 7, if (editMode) "Read-only mode" else "Edit mode")
            menu.add(0, 7, 8, "Close tab")
            setOnMenuItemClickListener {
                when (it.itemId) {
                    1 -> showGoToLine()
                    8 -> openFind()
                    2 -> showSyntaxPicker()
                    3 -> movePosition(-1)
                    4 -> movePosition(1)
                    5 -> setSoftWrap(!softWrap)
                    6 -> setEditing(!editMode)
                    7 -> closeTab(activeTab)
                    9 -> openCommandPalette()
                }
                true
            }
            show()
        }
    }

    private fun showSyntaxPicker() {
        val modes = listOf(
            "text" to "Text", "abnf" to "ABNF", "asm" to "Asm", "shell" to "Shell", "batch" to "Batch",
            "brainfuck" to "Brainfuck", "c" to "C", "csharp" to "C#", "cpp" to "C++", "css" to "CSS",
            "csv" to "CSV", "dts" to "DTS", "dart" to "Dart", "diff" to "Diff", "elixir" to "Elixir", "erlang" to "Erlang", "fsharp" to "F#", "glsl" to "GLSL",
            "go" to "Golang", "groovy" to "Groovy", "haskell" to "Haskell", "hlsl" to "HLSL", "xml" to "HTML / XML", "json" to "JSON",
            "java" to "Java", "jasm" to "Jasm", "js" to "JavaScript", "kotlin" to "Kotlin", "latex" to "LaTeX", "lua" to "Lua", "lyrics" to "Lyrics",
            "markdown" to "Markdown", "mhtml" to "MHTML", "nix" to "Nix", "objectivec" to "Objective-C", "perl" to "Perl", "php" to "PHP", "prop" to "Prop", "powershell" to "PowerShell",
            "python" to "Python", "rust" to "Rust", "scala" to "Scala", "sql" to "SQL", "smali" to "Smali", "svg" to "SVG",
            "swift" to "Swift", "toml" to "TOML", "typescript" to "TypeScript", "tsx" to "TypeScript JSX",
            "vb" to "Visual Basic", "vue" to "Vue", "svelte" to "Svelte", "graphql" to "GraphQL", "hcl" to "HCL", "yaml" to "YAML", "zig" to "Zig"
        )
        val checked = modes.indexOfFirst { it.first == language }.coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("Syntax")
            .setSingleChoiceItems(modes.map { it.second }.toTypedArray(), checked) { dialog, which ->
                languageOverride = modes[which].first
                getSharedPreferences("editor", MODE_PRIVATE).edit()
                    .putString("syntax:${file.absolutePath}", languageOverride).apply()
                highlight(editor.text)
                dialog.dismiss()
            }
            .setNeutralButton("Manage") { _, _ ->
                languageOverride = null
                getSharedPreferences("editor", MODE_PRIVATE).edit().remove("syntax:${file.absolutePath}").apply()
                highlight(editor.text)
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun syntaxLabel(mode: String): String = when (mode) {
        "js" -> "JavaScript"
        "go" -> "Golang"
        "text", "none" -> "Text"
        else -> mode.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }
    }

    private fun setSoftWrap(enabled: Boolean) {
        softWrap = enabled
        getSharedPreferences("editor", MODE_PRIVATE).edit().putBoolean("softWrap", enabled).apply()
        editor.setHorizontallyScrolling(!enabled)
        editor.refreshGutter()
        editor.requestLayout()
        editor.invalidate()
    }

    private fun rememberPosition() {
        if (!loaded) return
        val p = editor.selectionEnd.coerceAtLeast(0)
        if (positionHistoryIndex >= 0 && positionHistory.getOrNull(positionHistoryIndex) == p) return
        while (positionHistory.lastIndex > positionHistoryIndex) positionHistory.removeAt(positionHistory.lastIndex)
        positionHistory.add(p)
        if (positionHistory.size > 100) positionHistory.removeAt(0)
        positionHistoryIndex = positionHistory.lastIndex
    }

    private fun movePosition(direction: Int) {
        if (positionHistory.isEmpty()) return
        positionHistoryIndex = (positionHistoryIndex + direction).coerceIn(0, positionHistory.lastIndex)
        val offset = positionHistory[positionHistoryIndex].coerceIn(0, editor.length())
        editor.setSelection(offset)
        revealOffset(offset)
    }

    private fun showLineActions(anchor: View): Boolean {
        val actions = listOf("Copy line", "Cut line", "Delete line", "Empty line", "Replace line…", "Duplicate line",
            "Convert to uppercase", "Convert to lowercase", "Increase indent", "Decrease indent", "Toggle comment")
        PopupMenu(this, anchor).apply {
            actions.forEachIndexed { index, label -> menu.add(0, index + 1, index, label) }
            setOnMenuItemClickListener { item -> applyLineAction(item.itemId); true }
            show()
        }
        return true
    }

    private fun applyLineAction(action: Int) {
        val text = editor.text
        val caret = editor.selectionStart.coerceAtLeast(0)
        val start = text.lastIndexOf('\n', (caret - 1).coerceAtLeast(0)).let { if (it < 0) 0 else it + 1 }
        val next = text.indexOf('\n', caret)
        val end = if (next < 0) text.length else next
        val line = text.subSequence(start, end).toString()
        when (action) {
            1 -> getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("line", line))
            2 -> {
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("line", line))
                text.delete(start, if (next < 0) end else end + 1)
            }
            3 -> text.delete(start, if (next < 0) end else end + 1)
            4 -> text.replace(start, end, "")
            5 -> {
                val input = EditText(this).apply { setText(line); setSelection(length()) }
                AlertDialog.Builder(this).setTitle("Replace line").setView(input)
                    .setPositiveButton("Replace") { _, _ -> text.replace(start, end, input.text) }
                    .setNegativeButton("Cancel", null).show()
            }
            6 -> text.insert(end, "\n$line")
            7 -> text.replace(start, end, line.uppercase(Locale.ROOT))
            8 -> text.replace(start, end, line.lowercase(Locale.ROOT))
            9 -> text.insert(start, "    ")
            10 -> when {
                line.startsWith("    ") -> text.delete(start, start + 4)
                line.startsWith("\t") -> text.delete(start, start + 1)
            }
            11 -> {
                val prefix = if (language in setOf("shell", "python", "yaml", "toml", "ini")) "#" else "//"
                val trimmed = line.trimStart()
                if (trimmed.startsWith(prefix)) {
                    val p = start + line.indexOf(prefix)
                    val cut = prefix.length + if (line.getOrNull(p - start + prefix.length) == ' ') 1 else 0
                    text.delete(p, p + cut)
                } else text.insert(start, "$prefix ")
            }
        }
    }

    private fun showMoreMenu(anchor: View) {
        PopupMenu(this, anchor).apply {
            menu.add(0, 6, 0, "Command palette")
            menu.add(0, 1, 0, "Select all")
            menu.add(0, 2, 1, if (editor.hasSelection()) "Copy selection" else "Copy all")
            menu.add(0, 3, 2, "Find & replace")
            if (editMode) {
                menu.add(0, 4, 3, "Paste")
                menu.add(0, 5, 4, "Line actions…")
            }
            setOnMenuItemClickListener {
                when (it.itemId) {
                    6 -> openCommandPalette()
                    1 -> {
                        editor.requestFocus()
                        editor.selectAll()
                    }
                    2 -> {
                        val s = editor.selectionStart
                        val e = editor.selectionEnd
                        val txt = if (s != e) editor.text.substring(minOf(s, e), maxOf(s, e)) else editor.text.toString()
                        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("text", txt))
                        Toast.makeText(this@CodeEditorActivity, "Copied", Toast.LENGTH_SHORT).show()
                    }
                    3 -> openFind()
                    4 -> editor.onTextContextMenuItem(android.R.id.paste)
                    5 -> showLineActions(editor)
                }
                true
            }
            show()
        }
    }

    private fun showGoToLine() {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            hint = "1 - ${editor.logicalLineCount()}"
            setSingleLine()
        }
        val holder = FrameLayout(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(input)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Go to line")
            .setView(holder)
            .setPositiveButton("Go") { _, _ ->
                input.text.toString().toIntOrNull()?.let { goToLine(it) }
            }
            .setNegativeButton("Cancel", null)
            .create()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        input.requestFocus()
    }

    private fun goToLine(n: Int) {
        val off = editor.offsetOfLine(n)
        editor.requestFocus()
        editor.setSelection(off)
        scroll.post { revealOffset(off) }
    }

    private fun revealOffset(off: Int) {
        val l = editor.layout ?: return
        val y = l.getLineTop(l.getLineForOffset(off)) + editor.totalPaddingTop
        scroll.scrollTo(0, maxOf(0, y - scroll.height / 3))
    }

    // ------------------------------------------------------------------ edit mode / keyboard

    private fun setEditing(on: Boolean) {
        if (!loaded) return
        editMode = on
        editor.editing = on
        editor.setShowSoftInputOnFocus(on)
        editBtn.setImageResource(if (on) R.drawable.ic_player_unlock else R.drawable.ic_player_lock)
        editBtn.contentDescription = if (on) "Switch to read-only mode" else "Edit file"
        editBtn.setColorFilter(if (on) Themes.cur.accent else Themes.cur.icon)
        if (::replaceRow.isInitialized) replaceRow.visibility = if (on) View.VISIBLE else View.GONE
        val imm = getSystemService(InputMethodManager::class.java)
        if (on) {
            editor.requestFocus()
            imm.restartInput(editor)
            editor.post { imm.showSoftInput(editor, 0) }
        } else {
            imm.hideSoftInputFromWindow(editor.windowToken, 0)
            imm.restartInput(editor)
            keyBar.visibility = View.GONE
        }
    }


    // ------------------------------------------------------------------ select word / find & replace

    private fun isWordChar(c: Char) = c.isLetterOrDigit() || c == '_'

    private fun selectWordAt(offset: Int) {
        val text = editor.text
        if (text.isEmpty()) return
        var s = offset.coerceIn(0, text.length)
        var e = s
        if (s == text.length || !isWordChar(text[s])) { if (s > 0 && isWordChar(text[s - 1])) { s--; e = s } }
        if (s < text.length && isWordChar(text[s])) {
            while (s > 0 && isWordChar(text[s - 1])) s--
            e = s
            while (e < text.length && isWordChar(text[e])) e++
        } else if (s < text.length) {
            e = s + 1
        }
        if (e > s) editor.setSelection(s, e)
    }

    private fun buildFindBar(): View {
        val c = Themes.cur
        fun field(hint: String) = EditText(this).apply {
            this.hint = hint
            textSize = 14f
            setSingleLine(true)
            setTextColor(c.text)
            setHintTextColor(c.hint)
            setPadding(dp(8), 0, dp(8), 0)
            background = GradientDrawable().apply { setColor(c.panel); cornerRadius = dp(6).toFloat(); setStroke(dp(1), c.selected) }
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEARCH
        }
        fun btn(label: String, action: () -> Unit) = TextView(this).apply {
            text = label
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(c.icon)
            minWidth = dp(40)
            setPadding(dp(8), 0, dp(8), 0)
            background = selectableBg()
            isClickable = true
            setOnClickListener { action() }
        }
        findInput = field("Find")
        findCount = TextView(this).apply { textSize = 12f; setTextColor(c.subtext); setPadding(dp(6), 0, dp(6), 0) }
        replaceInput = field("Replace with")
        val h = dp(38)
        val row1 = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(findInput, LinearLayout.LayoutParams(0, h, 1f))
            addView(findCount)
            addView(btn("Aa") {}.also { b ->
                b.setOnClickListener {
                    findCase = !findCase
                    b.setTextColor(if (findCase) c.accent else c.icon)
                    runFind(true, false)
                }
            })
            addView(btn("▲") { findStep(false) }, LinearLayout.LayoutParams(dp(40), h))
            addView(btn("▼") { findStep(true) }, LinearLayout.LayoutParams(dp(40), h))
            addView(btn("✕") { closeFind() }, LinearLayout.LayoutParams(dp(40), h))
        }
        replaceRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(replaceInput, LinearLayout.LayoutParams(0, h, 1f))
            addView(btn("Replace") { replaceOne() }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, h))
            addView(btn("All") { replaceAll() }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, h))
        }
        findInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, cnt: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, cnt: Int) {}
            override fun afterTextChanged(s: Editable?) {
                highlightHandler.removeCallbacks(findTask)
                highlightHandler.postDelayed(findTask, 160)
            }
        })
        findInput.setOnEditorActionListener { _, _, _ -> findStep(true); true }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(c.header)
            setPadding(dp(8), dp(4), dp(4), dp(4))
            addView(row1)
            addView(replaceRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })
        }
    }

    private fun openFind() {
        if (!loaded) return
        findBar.visibility = View.VISIBLE
        replaceRow.visibility = if (editMode) View.VISIBLE else View.GONE
        val s = editor.selectionStart
        val e = editor.selectionEnd
        if (s != e && e - s < 200 && !editor.text.substring(minOf(s, e), maxOf(s, e)).contains('\n')) {
            findInput.setText(editor.text.substring(minOf(s, e), maxOf(s, e)))
        }
        findInput.requestFocus()
        findInput.setSelection(findInput.text.length)
        getSystemService(InputMethodManager::class.java).showSoftInput(findInput, 0)
        runFind(true, true)
    }

    private fun closeFind() {
        findBar.visibility = View.GONE
        clearMatchSpan()
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(findInput.windowToken, 0)
        editor.requestFocus()
    }

    private fun clearMatchSpan() {
        matchSpan?.let { editor.text.removeSpan(it) }
        matchSpan = null
    }

    private var matchCache: List<Int>? = null
    private var matchCapped = false
    private val findTask = Runnable { runFind(true, true) }

    private fun invalidateMatches() {
        matchCache = null
    }

    /** All match offsets (cached until the text, the query or the case option changes; capped at 5000). */
    private fun matchList(): List<Int> {
        matchCache?.let { return it }
        val q = findInput.text.toString()
        val out = ArrayList<Int>()
        matchCapped = false
        if (q.isNotEmpty()) {
            val hay = editor.text.toString()
            var i = 0
            while (true) {
                val at = hay.indexOf(q, i, ignoreCase = !findCase)
                if (at < 0) break
                if (out.size >= MAX_MATCHES) { matchCapped = true; break }
                out.add(at)
                i = at + maxOf(1, q.length)
            }
        }
        matchCache = out
        return out
    }

    private fun lowerBound(all: List<Int>, v: Int): Int {
        var lo = 0
        var hi = all.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (all[mid] < v) lo = mid + 1 else hi = mid
        }
        return lo
    }

    private fun countText(idx: Int, size: Int) = "${idx + 1}/$size${if (matchCapped) "+" else ""}"

    /** Re-count the matches; [jump] moves to the first match at / after the caret. */
    private fun runFind(jump: Boolean, fromTyping: Boolean) {
        invalidateMatches()
        val all = matchList()
        val q = findInput.text.length
        if (all.isEmpty()) {
            clearMatchSpan()
            findCount.text = if (q == 0) "" else "0/0"
            return
        }
        val caret = minOf(editor.selectionStart, editor.selectionEnd)
        showMatch(all, lowerBound(all, caret).let { if (it >= all.size) 0 else it }, q)
    }

    private fun showMatch(all: List<Int>, idx: Int, len: Int) {
        val at = all[idx]
        clearMatchSpan()
        matchSpan = BackgroundColorSpan((Themes.cur.accent and 0xFFFFFF) or 0x66000000).also {
            editor.text.setSpan(it, at, at + len, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        editor.setSelection(at, at + len)
        findCount.text = countText(idx, all.size)
        scroll.post { revealOffset(at) }
    }

    private fun findStep(forward: Boolean) {
        val all = matchList()
        val len = findInput.text.length
        if (all.isEmpty()) {
            findCount.text = "0/0"
            return
        }
        val c = minOf(editor.selectionStart, editor.selectionEnd)
        val idx = if (forward) lowerBound(all, if (editor.hasSelection()) c + 1 else c).let { if (it >= all.size) 0 else it }
        else (lowerBound(all, c) - 1).let { if (it < 0) all.size - 1 else it }
        showMatch(all, idx, len)
    }

    private fun replaceOne() {
        if (!editMode) return
        val q = findInput.text.toString()
        if (q.isEmpty()) return
        val s = minOf(editor.selectionStart, editor.selectionEnd)
        val e = maxOf(editor.selectionStart, editor.selectionEnd)
        if (e - s == q.length && editor.text.substring(s, e).equals(q, ignoreCase = !findCase)) {
            clearMatchSpan()
            editor.text.replace(s, e, replaceInput.text.toString())
            editor.setSelection(s + replaceInput.text.length)
        }
        findStep(true)
    }

    private fun replaceAll() {
        if (!editMode) return
        val all = matchList()
        if (all.isEmpty()) return
        clearMatchSpan()
        val q = findInput.text.length
        val rep = replaceInput.text.toString()
        val src = editor.text.toString()
        val sb = StringBuilder(src.length)
        var last = 0
        for (at in all) {
            sb.append(src, last, at).append(rep)
            last = at + q
        }
        sb.append(src, last, src.length)
        editor.text.replace(0, editor.text.length, sb)
        invalidateMatches()
        findCount.text = "Replaced ${all.size}"
    }

    // ------------------------------------------------------------------ jump start / end

    private fun updateJumpIcon() {
        if (!::jumpBtn.isInitialized || !::scroll.isInitialized) return
        val content = editor.height
        val scrollable = content > scroll.height
        val atEnd = if (scrollable) {
            scroll.scrollY + scroll.height >= content - dp(8)
        } else {
            editor.length() > 0 && editor.selectionEnd >= editor.length()
        }
        jumpAtEnd = atEnd
        if (jumpShown == atEnd) return
        jumpShown = atEnd
        jumpBtn.setImageResource(if (atEnd) R.drawable.ic_jump_start else R.drawable.ic_jump_end)
        jumpBtn.contentDescription = if (atEnd) "Go to start of file" else "Go to end of file"
    }

    private fun jump() {
        if (!loaded) return
        if (jumpAtEnd) {
            editor.setSelection(0)
            scroll.scrollTo(0, 0)
        } else {
            editor.setSelection(editor.length())
            scroll.scrollTo(0, editor.height)
            scroll.post { scroll.scrollTo(0, editor.height) }
        }
        updateJumpIcon()
    }

    // ------------------------------------------------------------------ status

    private fun updatePos() {
        if (!::posView.isInitialized) return
        val lc = editor.caretLineCol()
        posView.text = "${lc.first}:${lc.second}  UTF-8"
    }

    private fun updateDirty() {
        val dirty = loaded && (editor.length() != savedText.length || editor.text.toString() != savedText)
        saveBtn.alpha = if (dirty) 1f else 0.45f
        activeTabLabel?.text = (if (dirty) "• " else "") + baseTitle
        if (dirty != lastDirty || nameView.text.isNullOrEmpty()) {
            lastDirty = dirty
            nameView.text = baseTitle + if (dirty) " •" else ""
        }
    }

    private fun isDirty(): Boolean = loaded && (editor.length() != savedText.length || editor.text.toString() != savedText)

    private fun updateHistoryButtons() {
        undoBtn.isEnabled = undoStack.isNotEmpty()
        undoBtn.alpha = if (undoStack.isNotEmpty()) 1f else 0.35f
        redoBtn.isEnabled = redoStack.isNotEmpty()
        redoBtn.alpha = if (redoStack.isNotEmpty()) 1f else 0.35f
    }

    // ------------------------------------------------------------------ undo / redo

    private fun recordEdit(start: Int, removed: String, added: String) {
        if (removed.isEmpty() && added.isEmpty()) return
        val now = SystemClock.uptimeMillis()
        redoStack.clear()
        val prev = undoStack.lastOrNull()
        if (prev != null && now - lastEditTime < 1200 && mergeEdit(prev, start, removed, added)) {
            lastEditTime = now
            return
        }
        undoStack.add(Edit(start, removed, added))
        if (undoStack.size > 400) undoStack.removeAt(0)
        lastEditTime = now
    }

    /** Folds typing / deleting runs into one undo step. Every rule keeps the net effect exact. */
    private fun mergeEdit(prev: Edit, start: Int, removed: String, added: String): Boolean {
        // composing text growing in place
        if (added.isNotEmpty() && start == prev.start && removed == prev.added && !added.contains('\n')) {
            prev.added = added
            return true
        }
        // typing forward
        if (removed.isEmpty() && added.isNotEmpty() && start == prev.start + prev.added.length &&
            !added.contains('\n') && !prev.added.contains('\n') && prev.added.length < 80
        ) {
            prev.added += added
            return true
        }
        // backspace run
        if (added.isEmpty() && prev.added.isEmpty() && start + removed.length == prev.start) {
            prev.start = start
            prev.removed = removed + prev.removed
            return true
        }
        // forward-delete run
        if (added.isEmpty() && prev.added.isEmpty() && start == prev.start) {
            prev.removed += removed
            return true
        }
        return false
    }

    private fun applyHistory(start: Int, replaceLen: Int, text: String) {
        historyBusy = true
        try {
            editor.text.replace(start, start + replaceLen, text)
            editor.setSelection(start + text.length)
        } catch (_: Throwable) {
            undoStack.clear()
            redoStack.clear()
        } finally {
            historyBusy = false
        }
    }

    private fun undo() {
        if (!loaded || undoStack.isEmpty()) return
        val e = undoStack.removeAt(undoStack.lastIndex)
        applyHistory(e.start, e.added.length, e.removed)
        redoStack.add(e)
        lastEditTime = 0L
        updateHistoryButtons()
        updateDirty()
    }

    private fun redo() {
        if (!loaded || redoStack.isEmpty()) return
        val e = redoStack.removeAt(redoStack.lastIndex)
        applyHistory(e.start, e.removed.length, e.added)
        undoStack.add(e)
        lastEditTime = 0L
        updateHistoryButtons()
        updateDirty()
    }

    // ------------------------------------------------------------------ load / save

    private fun loadFile() {
        val generation = ++loadGeneration
        val loadingFile = file
        val loadingTab = tabs[activeTab]
        val cacheFile = File(loadingTab.bufferPath.ifBlank { cachePathFor(loadingTab.path) })
        loadingTab.bufferPath = cacheFile.absolutePath
        io.execute {
            val result = try {
                if (!loadingFile.isFile || loadingFile.length() > MAX_EDIT_BYTES) throw java.io.IOException("Too large or missing")
                val source = Vfs.openIn(loadingFile).use { it.readBytes().toString(Charsets.UTF_8) }
                val working = if (cacheFile.isFile) cacheFile.readText(Charsets.UTF_8) else source
                Pair(source, working)
            } catch (_: Throwable) { null }
            runOnUiThread {
                if (generation != loadGeneration || isFinishing) return@runOnUiThread
                if (result == null) {
                    Toast.makeText(this, "Can't read this text file", Toast.LENGTH_LONG).show()
                    finish()
                } else {
                    savedText = result.first
                    highlighting = true
                    editor.setText("")
                    appendLoadedChunk(generation, result.second, 0)
                }
            }
        }
    }

    private fun appendLoadedChunk(generation: Int, content: String, offset: Int) {
        if (generation != loadGeneration || isFinishing) { highlighting = false; return }
        // Appending to one enormous paragraph re-wraps it every time (quadratic), so such files go in at once.
        val end = if (offset == 0 && hasHugeLine(content)) content.length else minOf(offset + LOAD_CHUNK_CHARS, content.length)
        if (offset == 0) editor.setText(content.substring(0, end))
        else editor.text?.append(content, offset, end)
        if (end < content.length) {
            editor.postDelayed({ appendLoadedChunk(generation, content, end) }, 1L)
            return
        }
        editor.setSelection(tabs.getOrNull(activeTab)?.cursor?.coerceIn(0, editor.length()) ?: 0)
        editor.refreshGutter()
        highlight(editor.text)
        highlighting = false
        undoStack.clear()
        redoStack.clear()
        loaded = true
        lastDirty = false
        updateDirty()
        updateHistoryButtons()
        updatePos()
        updateJumpIcon()
        renderTabs()
        // no keyboard here: it only opens when the pencil icon is tapped
    }

    private fun saveFile() {
        if (!loaded || tabSwitchPending) return
        if (tabs[activeTab].draft) { saveAs(); return }
        val content = editor.text.toString()
        val savingFile = file
        tabSwitchPending = true
        saveBtn.isEnabled = false
        io.execute {
            val ok = try {
                Vfs.openOut(savingFile).bufferedWriter(Charsets.UTF_8).use { it.write(content) }
                true
            } catch (_: Throwable) { false }
            runOnUiThread {
                tabSwitchPending = false
                saveBtn.isEnabled = true
                if (ok) {
                    if (file.path == savingFile.path) {
                        savedText = content
                        val cache = File(tabs[activeTab].bufferPath)
                        runCatching { cache.parentFile?.mkdirs(); cache.writeText(content, Charsets.UTF_8) }
                        updateDirty()
                        renderTabs()
                    }
                    Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show()
                } else Toast.makeText(this, "Couldn't save file", Toast.LENGTH_LONG).show()
            }
        }
    }

    // ------------------------------------------------------------------ syntax highlighting

    private class Rules(val comment: String, val string: String, val escape: String = "(?!)")

    private class Styled(val m: Matcher, val color: Int, val bold: Boolean)

    private val rules: Rules get() = when (language) {
            "text", "csv", "none" -> Rules(NEVER, NEVER)
            "shell" -> Rules(HASH_WORD, SH_DQ + "|" + SH_SQ + "|" + BACKTICK, SH_ESC)
            "python" -> Rules(HASH_ANY, TRIPLE_DQ + "|" + TRIPLE_SQ + "|" + DQ + "|" + SQ)
            "yaml", "toml", "ini" -> Rules(HASH_WORD, DQ + "|" + SQ)
            "prop" -> Rules("(?m)^[\\t ]*[#!][^\\n]*", DQ + "|" + SQ)
            "jasm" -> Rules("(?m);[^\\n]*", DQ + "|" + SQ)
            "mhtml" -> Rules(HTML_COMMENT + "|" + BLOCK, DQ + "|" + SQ)
            "ruby", "powershell" -> Rules(HASH_ANY, DQ + "|" + SQ)
            "sql" -> Rules(DASH + "|" + BLOCK, SQL_SQ + "|" + DQ)
            "lua" -> Rules(LUA_BLOCK + "|" + DASH, DQ + "|" + SQ)
            "xml", "css" -> Rules(HTML_COMMENT + "|" + BLOCK, DQ + "|" + SQ)
            "kotlin", "java" -> Rules(LINE_SLASH + "|" + BLOCK, TRIPLE_DQ + "|" + DQ + "|" + SQ)
            "php" -> Rules(LINE_SLASH + "|" + BLOCK + "|" + HASH_ANY, DQ + "|" + SQ)
            else -> Rules(LINE_SLASH + "|" + BLOCK, DQ + "|" + SQ + "|" + BACKTICK)
    }

    /** group 1 = comment, group 2 = string, group 3 = escape (left unstyled). Leftmost match wins, so
     *  a '#' inside a string or a quote inside a comment can never start the wrong token. */
    private val skipPattern: Pattern
        get() = Pattern.compile("(" + rules.comment + ")|(" + rules.string + ")|(" + rules.escape + ")")

    private val keywordPattern: Pattern?
        get() = keywords[language]?.let { words ->
            val flags = if (language in setOf("sql", "vb")) Pattern.CASE_INSENSITIVE else 0
            Pattern.compile("\\b(?:" + words.split(' ').joinToString("|") { Pattern.quote(it) } + ")\\b", flags)
        }

    /** Offset added to every span position while a window of a big file is being highlighted. */
    private var hlBase = 0

    private fun hasHugeLine(text: String): Boolean {
        var run = 0
        for (c in text) {
            if (c == '\n') run = 0 else if (++run > HUGE_LINE_CHARS) return true
        }
        return false
    }

    /** Big files: only the part of the text around the viewport is coloured; this re-runs while scrolling. */
    private fun scheduleWindowHighlight() {
        if (!loaded || !::editor.isInitialized || editor.length() <= FULL_HIGHLIGHT_CHARS) return
        if (!highlightHandler.hasCallbacks(highlightTask)) highlightHandler.postDelayed(highlightTask, 80)
    }

    private fun clearSyntaxSpans(editable: Editable, keepFrom: Int, keepTo: Int) {
        for (sp in editable.getSpans(0, editable.length, SyntaxSpan::class.java)) {
            val st = editable.getSpanStart(sp)
            val en = editable.getSpanEnd(sp)
            // drop spans inside the window (they are redone) and spans far away from it (keeps the span count small)
            if (en > keepFrom && st < keepTo) editable.removeSpan(sp)
            else if (en < keepFrom - HIGHLIGHT_MARGIN || st > keepTo + HIGHLIGHT_MARGIN) editable.removeSpan(sp)
        }
    }

    private fun highlight(editable: Editable) {
        val wasHighlighting = highlighting
        highlighting = true
        hlBase = 0
        try {
            val len = editable.length
            val lang = language
            if (lang == "text" || lang == "csv" || lang == "none") {
                clearSyntaxSpans(editable, 0, len)
                return
            }
            var from = 0
            var to = len
            if (len > FULL_HIGHLIGHT_CHARS) {
                val layout = if (::scroll.isInitialized) editor.layout else null
                if (layout != null && layout.lineCount > 0) {
                    val top = (scroll.scrollY - editor.totalPaddingTop).coerceAtLeast(0)
                    val bottom = top + scroll.height
                    from = layout.getLineStart(layout.getLineForVertical(top))
                    to = layout.getLineEnd(layout.getLineForVertical(bottom))
                } else {
                    to = minOf(len, HIGHLIGHT_MARGIN)
                }
                from = (from - HIGHLIGHT_MARGIN).coerceAtLeast(0)
                to = (to + HIGHLIGHT_MARGIN).coerceAtMost(len)
                while (from > 0 && editable[from - 1] != '\n') from--
                while (to < len && editable[to] != '\n') to++
            }
            clearSyntaxSpans(editable, from, to)
            if (to <= from) return
            val chars = CharArray(to - from)
            editable.getChars(from, to, chars, 0)
            val text = String(chars)
            hlBase = from
            try {
                when (lang) {
                    "markdown" -> highlightMarkdown(editable, text)
                    "diff" -> highlightDiff(editable, text)
                    "lyrics" -> highlightLyrics(editable, text)
                    else -> highlightCode(editable, text)
                }
            } catch (_: StackOverflowError) {
                // a pathological regex run on odd input: leave this part uncoloured instead of crashing
            }
        } finally {
            hlBase = 0
            highlighting = wasHighlighting
        }
    }

    private fun highlightMarkdown(editable: Editable, text: String) {
        applyRegex(editable, text, "<!--[\\s\\S]*?-->", cComment)
        applyRegex(editable, text, "(?m)^#{1,6}\\s+.*$", cKeyword, bold = true)
        applyRegex(editable, text, "(```[\\s\\S]*?```|`[^`]*`)", cString)
        applyRegex(editable, text, "(\\*\\*[^*]+\\*\\*|__[^_]+__)", cNumber, bold = true)
        applyRegex(editable, text, "(?m)^\\s*[-*+]\\s+", cOperator)
    }

    private fun highlightDiff(editable: Editable, text: String) {
        applyRegex(editable, text, "(?m)^\\+[^\\n]*", Themes.cur.str)
        applyRegex(editable, text, "(?m)^-[^\\n]*", Themes.cur.kw)
        applyRegex(editable, text, "(?m)^@@[^\\n]*", Themes.cur.fn)
    }

    private fun highlightLyrics(editable: Editable, text: String) {
        applyRegex(editable, text, "(?m)^\\[[0-9]{1,2}:[0-9]{2}(?:\\.[0-9]+)?\\]", cNumber)
        applyRegex(editable, text, "(?m)^\\[[A-Za-z]+:[^\\]]*\\]", cKeyword)
        applyRegex(editable, text, "(?m)^#[^\\n]*", cComment)
    }

    private var patternLang: String? = null
    private var cachedSkip: Pattern? = null
    private var cachedKeywords: Pattern? = null

    private fun highlightCode(editable: Editable, text: String) {
        val lang = language
        if (patternLang != lang) {
            cachedSkip = skipPattern
            cachedKeywords = keywordPattern
            patternLang = lang
        }
        val styled = ArrayList<Styled>(4)
        styled.add(Styled(prepared(functionPattern, text), cFunction, false))
        styled.add(Styled(prepared(numberPattern, text), cNumber, false))
        cachedKeywords?.let { styled.add(Styled(prepared(it, text), cKeyword, true)) } // after function: keywords win
        styled.add(Styled(prepared(operatorPattern, text), cOperator, false))

        val skip = cachedSkip!!.matcher(text)
        var pos = 0
        while (skip.find()) {
            val s = skip.start()
            val e = skip.end()
            if (e <= s) continue
            codeRun(editable, styled, pos, s)
            if (skip.start(1) >= 0) paint(editable, s, e, cComment, false, italic = true)
            else if (skip.start(2) >= 0) paint(editable, s, e, cString, false)
            pos = e
        }
        codeRun(editable, styled, pos, text.length)
    }

    private fun prepared(p: Pattern, text: String): Matcher =
        p.matcher(text).useTransparentBounds(true).useAnchoringBounds(false)

    /** Styles only the plain-code stretch [from, to) between comments / strings. */
    private fun codeRun(editable: Editable, styled: List<Styled>, from: Int, to: Int) {
        if (to <= from) return
        for (st in styled) {
            st.m.region(from, to)
            while (st.m.find()) paint(editable, st.m.start(), st.m.end(), st.color, st.bold)
        }
    }

    private fun applyRegex(editable: Editable, text: String, regex: String, color: Int, bold: Boolean = false) {
        val m = Pattern.compile(regex).matcher(text)
        while (m.find()) paint(editable, m.start(), m.end(), color, bold)
    }

    private fun paint(editable: Editable, start: Int, end: Int, color: Int, bold: Boolean, italic: Boolean = false) {
        if (end <= start) return
        editable.setSpan(SyntaxSpan(color, bold, italic), start + hlBase, end + hlBase, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private fun languageFor(file: File): String {
        val name = file.name.lowercase(Locale.ROOT)
        if (name in SHELL_FILENAMES) return "shell"
        if (name in TEXT_FILENAMES) return "text"
        if (hasNoExtension(name)) return "shell"
        return when (file.extension.lowercase(Locale.ROOT)) {
            "md", "markdown", "mdown", "mkd" -> "markdown"
            "txt", "text", "log", "csv", "tsv", "rst", "adoc", "asciidoc", "readme", "todo", "license" -> "text"
            "py", "pyw" -> "python"
            "sh", "bash", "zsh", "ksh", "fish", "csh", "tcsh", "ash", "bats", "command", "rc" -> "shell"
            "js", "jsx", "mjs", "cjs" -> "js"
            "ts" -> "typescript"
            "tsx" -> "tsx"
            "cs" -> "csharp"
            "fs", "fsi", "fsx" -> "fsharp"
            "hs", "lhs" -> "haskell"
            "pl", "pm" -> "perl"
            "ex", "exs" -> "elixir"
            "erl", "hrl" -> "erlang"
            "clj", "cljs", "cljc", "edn" -> "clojure"
            "scala", "sc" -> "scala"
            "vue" -> "vue"
            "svelte" -> "svelte"
            "ipynb" -> "json"
            "tex", "latex", "sty", "cls" -> "latex"
            "asm", "s", "S" -> "asm"
            "m", "mm" -> "objectivec"
            "plsql", "psql" -> "sql"
            "prisma" -> "graphql"
            "graphql", "gql" -> "graphql"
            "mhtml" -> "mhtml"
            "jasm" -> "jasm"
            "lrc", "lyrics" -> "lyrics"
            "prop" -> "prop"
            "tf", "tfvars" -> "hcl"
            "dockerfile" -> "shell"
            "conf" -> "shell"
            "config", "cfg", "ini", "properties", "prop", "service", "socket", "timer", "target", "mount", "automount", "path", "slice", "scope", "desktop", "directory", "gitconfig", "gitmodules", "editorconfig", "npmrc", "yarnrc", "curlrc" -> "ini"
            "dart" -> "dart"
            "swift" -> "swift"
            "groovy", "gvy", "gy", "gradle" -> "groovy"
            "vb", "vbs" -> "vb"
            "diff", "patch" -> "diff"
            "java" -> "java"
            "kt", "kts" -> "kotlin"
            "c", "h" -> "c"
            "cc", "cpp", "cxx", "hpp", "hh", "hxx" -> "cpp"
            "rs" -> "rust"
            "go" -> "go"
            "sql" -> "sql"
            "rb" -> "ruby"
            "php" -> "php"
            "ps1", "psm1" -> "powershell"
            "lua" -> "lua"
            "bat", "cmd" -> "shell"
            "html", "htm", "xml", "svg" -> "xml"
            "css", "scss", "sass", "less" -> "css"
            "json", "jsonc" -> "json"
            "yaml", "yml" -> "yaml"
            "toml" -> "toml"
            "env" -> "ini"
            else -> "none"
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()

    // ------------------------------------------------------------------ closing

    private fun requestClose() {
        if (tabSwitchPending) return
        tabSwitchPending = true
        autoSaveCurrent { ok ->
            if (ok) {
                persistTabs()
                finish()
            } else tabSwitchPending = false
        }
    }

    override fun onBackPressed() {
        if (::findBar.isInitialized && findBar.visibility == View.VISIBLE) closeFind() else requestClose()
    }

    override fun onKeyShortcut(keyCode: Int, event: KeyEvent): Boolean {
        if (event.isCtrlPressed) {
            when (keyCode) {
                KeyEvent.KEYCODE_P -> if (event.isShiftPressed) { openCommandPalette(); return true }
                KeyEvent.KEYCODE_S -> { if (event.isShiftPressed) saveAs() else saveFile(); return true }
                KeyEvent.KEYCODE_N -> { createTab(); return true }
                KeyEvent.KEYCODE_Z -> { undo(); return true }
                KeyEvent.KEYCODE_Y -> { redo(); return true }
                KeyEvent.KEYCODE_F -> { openFind(); return true }
                KeyEvent.KEYCODE_H -> { openFind(); replaceRow.visibility = View.VISIBLE; return true }
                KeyEvent.KEYCODE_G -> { showGoToLine(); return true }
                KeyEvent.KEYCODE_A -> { editor.selectAll(); return true }
                KeyEvent.KEYCODE_E -> { setEditing(!editMode); return true }
                KeyEvent.KEYCODE_D -> if (editMode) { applyLineAction(6); return true }
                KeyEvent.KEYCODE_C -> { copySelection(false); return true }
                KeyEvent.KEYCODE_X -> { copySelection(true); return true }
                KeyEvent.KEYCODE_V -> if (editMode) { editor.onTextContextMenuItem(android.R.id.paste); return true }
            }
        }
        return super.onKeyShortcut(keyCode, event)
    }

    override fun onStop() {
        persistTabs()
        if (loaded && isDirty() && !tabSwitchPending) autoSaveCurrent { persistTabs() }
        super.onStop()
    }

    override fun onDestroy() {
        highlightHandler.removeCallbacks(highlightTask)
        super.onDestroy()
    }

    companion object {
        private const val MAX_MATCHES = 5000
        const val MAX_EDIT_BYTES = 1L * 1024 * 1024
        private const val LOAD_CHUNK_CHARS = 16 * 1024
        private const val FULL_HIGHLIGHT_CHARS = 60_000
        private const val HIGHLIGHT_MARGIN = 20_000
        private const val HUGE_LINE_CHARS = 20_000
        private val io = Executors.newSingleThreadExecutor()
        private val SHELL_FILENAMES = setOf(
            ".bash_history", ".bash_aliases", ".bash_functions", ".bash_logout", ".bash_profile", ".bashrc",
            ".profile", ".bash_login", ".zlogin", ".zlogout", ".zprofile", ".zshenv", ".zshrc", ".zsh_history",
            ".kshrc", ".cshrc", ".tcshrc", ".envrc", ".env", ".flaskenv", ".shellcheckrc", ".rc",
            "bash_history", "bash_aliases", "bash_functions", "bash_logout", "bash_profile", "bashrc",
            "profile", "bash_login", "zlogin", "zlogout", "zprofile", "zshenv", "zshrc", "kshrc", "cshrc",
            "tcshrc", "pkgbuild", "apkbuild", "brewfile", "procfile", "justfile", "taskfile",
        ).map { it.lowercase(Locale.ROOT) }.toSet()
        private val TEXT_FILENAMES = setOf(
            "readme", "license", "copying", "authors", "contributors", "changelog", "changes", "news",
            "todo", "install", "notice", "credits", "history", "makefile", "gnumakefile", "dockerfile",
            "containerfile", "gemfile", "rakefile", "guardfile", "podfile", "fastfile", "appfile", "matchfile",
            ".vimrc", ".gvimrc", ".inputrc", ".netrc", ".curlrc", ".wgetrc", ".gitconfig", ".tmux.conf",
            ".npmrc", ".yarnrc", ".editorconfig", ".gitignore", ".gitattributes", ".gitmodules", ".htaccess",
            ".htpasswd", ".browserslistrc", ".prettierrc", ".babelrc", ".eslintrc", ".stylelintrc",
            ".python_history", ".sqlite_history", ".psql_history", ".lesshst", ".node_repl_history",
        ).map { it.lowercase(Locale.ROOT) }.toSet()

        // ---- regex building blocks (comments / strings), written out as plain regex ----
        private const val NEVER = "(?!)"
        private const val HASH_ANY = "#[^\\n]*"
        private const val HASH_WORD = "(?<![^\\s;&|(])#[^\\n]*" // '#' only at a word start, so $# and ${#x} are not comments
        private const val LINE_SLASH = "//[^\\n]*"
        private const val DASH = "--[^\\n]*"
        private const val BLOCK = "/\\*[\\s\\S]*?\\*/"
        private const val LUA_BLOCK = "--\\[\\[[\\s\\S]*?\\]\\]"
        private const val HTML_COMMENT = "<!--[\\s\\S]*?-->"
        private const val DQ = "\"[^\"\\\\\\n]*(?:\\\\.[^\"\\\\\\n]*)*\""
        private const val SQ = "'[^'\\\\\\n]*(?:\\\\.[^'\\\\\\n]*)*'"
        private const val SQL_SQ = "'[^']*(?:''[^']*)*'"
        private const val SH_DQ = "\"[^\"\\\\]*(?:\\\\[\\s\\S][^\"\\\\]*)*\""
        private const val SH_SQ = "'[^']*'"
        private const val SH_ESC = "\\\\[\\s\\S]"
        private const val BACKTICK = "`[^`\\\\]*(?:\\\\[\\s\\S][^`\\\\]*)*`"
        private const val TRIPLE_DQ = "\"\"\"[\\s\\S]*?\"\"\""
        private const val TRIPLE_SQ = "'''[\\s\\S]*?'''"

        private val numberPattern: Pattern = Pattern.compile("\\b(?:0[xX][0-9a-fA-F]+|\\d+(?:\\.\\d+)?)\\b")
        private val functionPattern: Pattern = Pattern.compile("\\b[A-Za-z_][A-Za-z0-9_]*(?=\\s*\\()")
        private val operatorPattern: Pattern = Pattern.compile("[{}()\\[\\].,:;=+*/%<>!&|?-]")

        private fun hasNoExtension(name: String): Boolean = name.lastIndexOf('.') < 0

        private val KNOWN_EXTENSIONS = setOf(
                "txt", "text", "log", "md", "markdown", "mdown", "mkd", "rst", "adoc", "asciidoc", "org", "lrc", "lyrics",
                "sh", "bash", "zsh", "ksh", "fish", "csh", "tcsh", "ash", "bats", "command",
                "py", "pyw", "pyi", "ipynb", "js", "jsx", "mjs", "cjs", "ts", "tsx", "java", "kt", "kts",
                "ktm", "scala", "sc", "groovy", "gvy", "gy", "clj", "cljs", "cljc", "edn", "ex", "exs",
                "erl", "hrl", "hs", "lhs", "fs", "fsi", "fsx", "pl", "pm", "r", "rmd", "jl", "nim", "zig",
                "c", "h", "cc", "cpp", "cxx", "hpp", "hh", "hxx", "cs", "vb", "vbs", "fs", "fsi", "fsx",
                "rs", "go", "dart", "swift", "m", "mm", "asm", "s", "sql", "plsql", "psql", "rb", "php",
                "phtml", "lua", "ps1", "psm1", "psd1", "bat", "cmd", "html", "htm", "xhtml", "xml", "svg",
                "css", "scss", "sass", "less", "json", "jsonc", "json5", "yaml", "yml", "toml", "ini", "cfg",
                "conf", "config", "properties", "prop", "env", "dotenv", "tf", "tfvars", "hcl", "nix", "proto",
                "graphql", "gql", "prisma", "vue", "svelte", "astro", "ejs", "pug", "jade", "handlebars", "hbs",
                "mustache", "twig", "erb", "jsp", "jspx", "asp", "aspx", "razor", "cshtml", "mhtml", "jasm", "gradle", "gradle.kts",
                "cmake", "mk", "make", "meson", "bazel", "bzl", "star", "dockerfile", "containerfile", "tex",
                "latex", "sty", "cls", "bib", "csv", "tsv", "diff", "patch", "gitignore", "gitattributes",
                "gitmodules", "editorconfig", "prettierrc", "babelrc", "npmrc", "yarnrc", "lock", "sum", "mod",
                "xmls", "xsd", "xsl", "xslt", "dtd", "plist", "desktop", "service", "socket", "timer", "target",
                "mount", "automount", "path", "slice", "scope", "crontab", "awk", "sed", "tcl", "expect", "spec",
                "feature", "robot", "rbt", "sol", "vy", "cob", "cbl", "adb", "ads", "f", "f90", "for", "pas",
                "pp", "d", "di", "elm", "purs", "idr", "lean", "v", "sv", "vh", "vhd", "vhdl", "psl",
            )

        fun isGenericTextCandidate(file: File): Boolean {
            if (!file.isFile) return false
            val name = file.name.lowercase(Locale.ROOT)
            if (name in SHELL_FILENAMES || name in TEXT_FILENAMES) return false
            return hasNoExtension(file.name) || file.extension.lowercase(Locale.ROOT) !in KNOWN_EXTENSIONS
        }

        fun supports(file: File): Boolean {
            if (!file.isFile || file.length() > MAX_EDIT_BYTES) return false
            return true
        }

        fun openDraft(context: Context, originDir: String) {
            val root = File(context.cacheDir, "shared").apply { mkdirs() }
            val draft = File(root, "Untitled-${System.currentTimeMillis()}.txt")
            draft.createNewFile()
            context.startActivity(Intent(context, CodeEditorActivity::class.java)
                .putExtra("path", draft.absolutePath).putExtra("draft", true).putExtra("originDir", originDir))
        }
    }

    private fun cachePathFor(path: String): String {
        val key = MessageDigest.getInstance("SHA-256").digest(path.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return File(File(cacheDir, "shared"), "file-$key.txt").absolutePath
    }
}

/**
 * EditText that draws its own line numbers (logical lines only), wrap markers and a current-line band, and that can
 * be switched between read-only "view" mode (no keyboard, no cut / paste) and edit mode.
 */
private class CodeEditText(context: Context) : EditText(context) {
    /** false = view mode: no soft keyboard, no typing, no cut / paste. */
    var editing = false
    var onCaretMoved: (() -> Unit)? = null
    var onLineActions: (() -> Unit)? = null

    private lateinit var newlines: IntArray
    private var newlineCount = 0
    private var linesDirty = true
    private var gutterLeft = -1

    private val density = context.resources.displayMetrics.density
    private val numColor = Themes.cur.hint
    private val curNumColor = Themes.cur.subtext
    private val numberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE
        textAlign = Paint.Align.RIGHT
    }
    private val bandPaint = Paint().apply { color = Themes.cur.dialog }
    private companion object {
        const val ID_LINE = 0x4C494E45
    }

    init {
        // EditText may call onTextChanged from its own constructor, before this init block runs.
        newlines = IntArray(256)
        val callback = object : ActionMode.Callback {
            override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
                trimMenu(menu)
                return true
            }

            override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean {
                trimMenu(menu)
                return true
            }

            override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
                if (item.itemId == ID_LINE) {
                    mode.finish()
                    onLineActions?.invoke()
                    return true
                }
                return false
            }
            override fun onDestroyActionMode(mode: ActionMode) {}
        }
        customSelectionActionModeCallback = callback
        customInsertionActionModeCallback = callback
    }

    private fun trimMenu(menu: Menu) {
        if (editing && menu.findItem(ID_LINE) == null) menu.add(0, ID_LINE, 100, "Line…")
        if (!editing) {
            menu.removeItem(android.R.id.cut)
            menu.removeItem(android.R.id.paste)
            menu.removeItem(android.R.id.pasteAsPlainText)
        }
    }

    // ---- view mode guards ----

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? =
        if (editing) super.onCreateInputConnection(outAttrs) else null

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (!editing && !event.isCtrlPressed && (
                event.isPrintingKey || keyCode == KeyEvent.KEYCODE_DEL || keyCode == KeyEvent.KEYCODE_FORWARD_DEL ||
                    keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_TAB
                )
        ) return true
        return super.onKeyDown(keyCode, event)
    }

    override fun onTextContextMenuItem(id: Int): Boolean {
        if (!editing && (id == android.R.id.cut || id == android.R.id.paste ||
                id == android.R.id.pasteAsPlainText || id == android.R.id.undo || id == android.R.id.redo)
        ) return true
        return super.onTextContextMenuItem(id)
    }

    // ---- change tracking ----

    override fun onTextChanged(text: CharSequence?, start: Int, lengthBefore: Int, lengthAfter: Int) {
        super.onTextChanged(text, start, lengthBefore, lengthAfter)
        if (!::newlines.isInitialized || linesDirty || text == null) {
            linesDirty = true
            return
        }
        updateLineIndex(text, start, lengthBefore, lengthAfter)
    }

    override fun onSelectionChanged(selStart: Int, selEnd: Int) {
        super.onSelectionChanged(selStart, selEnd)
        onCaretMoved?.invoke()
        invalidate()
    }

    // ---- logical-line bookkeeping (positions of '\n') ----

    private fun ensureLines() {
        if (!linesDirty) return
        val t = text
        val n = t.length
        var arr = newlines
        var c = 0
        for (i in 0 until n) {
            if (t[i] == '\n') {
                if (c == arr.size) arr = arr.copyOf(arr.size * 2)
                arr[c++] = i
            }
        }
        newlines = arr
        newlineCount = c
        linesDirty = false
    }

    /** Update known newline offsets from EditText's change callback instead of rescanning the whole file. */
    private fun updateLineIndex(t: CharSequence, start: Int, removed: Int, inserted: Int) {
        val from = start.coerceIn(0, t.length)
        val oldEnd = (start + removed).coerceAtLeast(start)
        fun lowerBound(value: Int): Int {
            var lo = 0
            var hi = newlineCount
            while (lo < hi) {
                val mid = (lo + hi) ushr 1
                if (newlines[mid] < value) lo = mid + 1 else hi = mid
            }
            return lo
        }
        val first = lowerBound(from)
        val after = lowerBound(oldEnd)
        val insertedEnd = (from + inserted).coerceAtMost(t.length)
        var added = 0
        for (i in from until insertedEnd) if (t[i] == '\n') added++
        val delta = inserted - removed
        val newCount = first + added + (newlineCount - after)
        if (newCount > newlines.size) {
            var cap = newlines.size
            while (cap < newCount) cap = maxOf(cap * 2, 16)
            newlines = newlines.copyOf(cap)
        }
        System.arraycopy(newlines, after, newlines, first + added, newlineCount - after)
        val tailEnd = newCount
        for (i in first + added until tailEnd) newlines[i] += delta
        var dst = first
        for (i in from until insertedEnd) if (t[i] == '\n') newlines[dst++] = i
        newlineCount = newCount
        linesDirty = false
    }

    /** Number of '\n' characters strictly before [offset]. */
    private fun newlinesBefore(offset: Int): Int {
        var lo = 0
        var hi = newlineCount
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (newlines[mid] < offset) lo = mid + 1 else hi = mid
        }
        return lo
    }

    fun logicalLineCount(): Int {
        ensureLines()
        return newlineCount + 1
    }

    /** Text offset where logical line [n] (1-based, clamped) starts. */
    fun offsetOfLine(n: Int): Int {
        ensureLines()
        val line = n.coerceIn(1, newlineCount + 1)
        return if (line == 1) 0 else newlines[line - 2] + 1
    }

    /** (line, column), both 1-based, of the caret. */
    fun caretLineCol(): Pair<Int, Int> {
        ensureLines()
        val sel = maxOf(0, selectionEnd)
        val idx = newlinesBefore(sel)
        val lineStart = if (idx == 0) 0 else newlines[idx - 1] + 1
        return Pair(idx + 1, sel - lineStart + 1)
    }

    /** Re-measures the gutter (grows with the digit count of the last line number). */
    fun refreshGutter() {
        ensureLines()
        val digits = maxOf(2, (newlineCount + 1).toString().length)
        numberPaint.textSize = textSize
        val left = (numberPaint.measureText("0") * digits + density * 18f).toInt()
        if (left != gutterLeft) {
            gutterLeft = left
            setPadding(left, paddingTop, paddingRight, paddingBottom)
        }
    }

    // ---- drawing ----

    override fun onDraw(canvas: Canvas) {
        val l = layout
        if (l != null && l.lineCount > 0 && width > 0) drawDecor(canvas, l)
        super.onDraw(canvas)
    }

    private fun drawDecor(canvas: Canvas, l: Layout) {
        ensureLines()
        val buf = text
        val top = totalPaddingTop
        val clip = canvas.clipBounds
        val first = l.getLineForVertical(maxOf(0, clip.top - top))
        val last = l.getLineForVertical(maxOf(0, clip.bottom - top))

        // current-line band: every wrapped row of the caret's logical line
        var curA = -1
        var curB = -1
        val sel = selectionStart
        if (isFocused && sel >= 0 && sel == selectionEnd) {
            val idx = newlinesBefore(sel)
            val startOff = if (idx == 0) 0 else newlines[idx - 1] + 1
            val endOff = if (idx < newlineCount) newlines[idx] else buf.length
            curA = l.getLineForOffset(startOff)
            curB = l.getLineForOffset(endOff)
            canvas.drawRect(
                0f, (l.getLineTop(curA) + top).toFloat(),
                width.toFloat(), (l.getLineBottom(curB) + top).toFloat(), bandPaint
            )
        }

        numberPaint.textSize = textSize
        val numRight = compoundPaddingLeft - density * 10f
        for (row in first..last) {
            val start = l.getLineStart(row)
            val baseline = (l.getLineBaseline(row) + top).toFloat()
            val continuation = row > 0 && start > 0 && buf[start - 1] != '\n'
            if (!continuation) {
                numberPaint.color = if (row in curA..curB) curNumColor else numColor
                canvas.drawText((newlinesBefore(start) + 1).toString(), numRight, baseline, numberPaint)
            }
        }
    }
}

/**
 * One colour/bold/italic span. It only changes how text is drawn (UpdateAppearance), so adding thousands of them
 * never forces the layout to re-wrap the text, unlike StyleSpan.
 */
private class SyntaxSpan(private val color: Int, private val bold: Boolean, private val italic: Boolean) :
    CharacterStyle(), UpdateAppearance {
    override fun updateDrawState(tp: TextPaint) {
        tp.color = color
        if (bold) tp.isFakeBoldText = true
        if (italic) tp.textSkewX = -0.25f
    }
}
