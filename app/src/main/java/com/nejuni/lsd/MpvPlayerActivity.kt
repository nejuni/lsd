package com.nejuni.lsd

import android.app.Activity
import android.app.AlertDialog
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Rational
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.io.File
import `is`.xyz.mpv.BaseMPVView
import `is`.xyz.mpv.MPVLib
import kotlin.math.abs
import kotlin.math.roundToInt

/** MPV-backed media player with track menus and touch gestures, styled for lsd. */
class MpvPlayerActivity : Activity(), MPVLib.EventObserver {
    private lateinit var player: PlayerSurface
    private lateinit var title: TextView
    private lateinit var playButton: ImageView
    private lateinit var decoderButton: TextView
    private lateinit var speedButton: TextView
    private lateinit var seek: SeekBar
    private lateinit var elapsedLabel: TextView
    private lateinit var remainingLabel: TextView
    private lateinit var controls: LinearLayout
    private lateinit var topButtons: LinearLayout
    private lateinit var gestureText: TextView
    private lateinit var unlockButton: ImageView
    private lateinit var rotateButton: ImageView
    private lateinit var chapterChip: TextView
    private var chapters: List<ChapterItem> = emptyList()

    private val handler = Handler(Looper.getMainLooper())
    private val audioManager by lazy { getSystemService(AUDIO_SERVICE) as AudioManager }
    private var durationSeconds = 0.0
    private var scrubbing = false
    private var controlsLocked = false
    private var fileLoaded = false
    private var lastTapAt = 0L
    private var lastTapZone = 1
    private var downX = 0f
    private var downY = 0f
    private var startTime = 0.0
    private var startVolume = 0
    private var maxVolume = 0
    private var startBrightness = 0.5f
    private var lastSeekAt = 0L
    private var pendingSeek = -1.0
    private var gestureAxis = 0 // 0 undecided, 1 horizontal seek, 2 vertical control
    private var streamUrl = false
    private var mpvApiReady = false
    private var mpvInitialized = false
    private var observerRegistered = false
    private var leaving = false
    private var closed = false
    private var backCallback: OnBackInvokedCallback? = null
    private val hideControls = Runnable { if (!controlsLocked && !isFinishing) setControlsVisible(false) }
    private val hideGestureText = Runnable { if (::gestureText.isInitialized) gestureText.visibility = View.GONE }
    private val pendingSingleTap = Runnable { toggleControls() }
    private val hideUnlock = Runnable { if (::unlockButton.isInitialized) unlockButton.visibility = View.GONE }

    /** The phone's current brightness setting (0..1). */
    private fun systemBrightness(): Float = try {
        android.provider.Settings.System.getInt(contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS) / 255f
    } catch (_: Throwable) {
        0.5f
    }

    /** Keeps Android's own brightness setting in sync with the swipe (needs the "Modify system settings" permission). */
    private fun saveSystemBrightness(b: Float) {
        try {
            if (android.provider.Settings.System.canWrite(this)) {
                android.provider.Settings.System.putInt(
                    contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS, (b * 255).roundToInt().coerceIn(1, 255)
                )
            } else {
                val prefs = getSharedPreferences("lsd", MODE_PRIVATE)
                if (!prefs.getBoolean("askedWriteSettings", false)) {
                    prefs.edit().putBoolean("askedWriteSettings", true).apply()
                    android.widget.Toast.makeText(this, "Allow \"Modify system settings\" to sync brightness with Android", android.widget.Toast.LENGTH_LONG).show()
                    startActivity(
                        Intent(android.provider.Settings.ACTION_MANAGE_WRITE_SETTINGS, android.net.Uri.parse("package:$packageName"))
                    )
                }
            }
        } catch (_: Throwable) {
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Themes.apply(this)
        UiPrefs.load(this)
        super.onCreate(savedInstanceState)
        window.navigationBarColor = Themes.cur.header
        registerBackHandler()

        val rawMedia = intent.getStringExtra("media") ?: run { finish(); return }
        val media = normalizeMedia(rawMedia)
        streamUrl = media.contains("://") && !media.startsWith("fd://") && !media.startsWith("file://")
        copyMpvAssets()

        val root = FrameLayout(this).apply { setBackgroundColor(Themes.cur.panel) }
        player = PlayerSurface(this)
        player.playFile(media)
        root.addView(player, FrameLayout.LayoutParams(-1, -1))

        val isDark = !Themes.cur.light
        controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = liquidGlassSurface(radiusDp = 24f, strong = false)
            elevation = dp(8).toFloat()
            clipToOutline = true
        }
        title = TextView(this).apply {
            text = intent.getStringExtra("title")?.takeIf { it.isNotBlank() }
                ?: media.substringAfterLast('/').substringBefore('?').ifBlank { media }
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Themes.cur.text)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
            setPadding(dp(6), dp(1), dp(6), dp(2))
        }
        val seekLine = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        elapsedLabel = TextView(this).apply {
            text = "00:00"
            textSize = 11.5f
            setTextColor(Themes.cur.subtext)
            setPadding(dp(6), 0, dp(8), 0)
        }
        seek = SeekBar(this).apply {
            max = 1000
            splitTrack = false
            progressDrawable = liquidSeekTrack()
            thumb = liquidSeekThumb()
            thumbOffset = dp(7)
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }
        remainingLabel = TextView(this).apply {
            text = "--:--"
            textSize = 11.5f
            setTextColor(Themes.cur.subtext)
            setPadding(dp(8), 0, dp(6), 0)
        }
        seekLine.addView(elapsedLabel)
        seekLine.addView(seek, LinearLayout.LayoutParams(0, dp(28), 1f))
        seekLine.addView(remainingLabel)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onStartTrackingTouch(bar: SeekBar) { scrubbing = true; handler.removeCallbacks(hideControls) }
            override fun onStopTrackingTouch(bar: SeekBar) {
                if (durationSeconds > 0) MPVLib.setPropertyDouble("time-pos", durationSeconds * bar.progress / 1000.0)
                scrubbing = false
                scheduleHideControls()
            }
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser && durationSeconds > 0) {
                    val pos = durationSeconds * progress / 1000.0
                    elapsedLabel.text = timeText(pos)
                    remainingLabel.text = "-" + timeText((durationSeconds - pos).coerceAtLeast(0.0))
                }
            }
        })

        val buttonLine = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(2), 0, dp(1))
        }
        fun control(label: String, description: String, click: () -> Unit): TextView = TextView(this).apply {
            text = label
            contentDescription = description
            textSize = if (label.length > 2) 12f else 17f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Themes.cur.icon)
            gravity = Gravity.CENTER
            background = liquidControlChipBg(Themes.cur.accent, isPill = true)
            setPadding(dp(11), dp(5), dp(11), dp(5))
            layoutParams = LinearLayout.LayoutParams(-2, dp(32)).apply {
                marginStart = dp(3)
                marginEnd = dp(3)
            }
            setOnClickListener { click() }
        }
        fun iconControl(icon: Int, description: String, click: () -> Unit, compact: Boolean = false): ImageView = ImageView(this).apply {
            setImageResource(icon)
            imageTintList = ColorStateList.valueOf(Themes.cur.icon)
            contentDescription = description
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            background = liquidControlChipBg(Themes.cur.accent, isPill = false)
            if (compact) {
                setPadding(dp(7), dp(5), dp(7), dp(5))
                layoutParams = LinearLayout.LayoutParams(dp(40), dp(32)).apply {
                    marginStart = dp(2)
                    marginEnd = dp(2)
                }
            } else {
                setPadding(dp(11), dp(11), dp(11), dp(11))
                layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { click() }
        }
        val audioButton = iconControl(R.drawable.ic_player_audio, "Audio track", ::showAudioTracks, true)
        audioButton.setOnLongClickListener { cycleTrack("audio"); true }
        val subtitleButton = iconControl(R.drawable.ic_player_subtitles, "Subtitle track", ::showSubtitleTracks, true)
        subtitleButton.setOnLongClickListener { chooseExternalTrack(REQ_SUBTITLE); true }
        playButton = iconControl(R.drawable.ic_player_pause, "Play or pause", ::togglePlayback, true)
        decoderButton = control("HW+", "Hardware decoder", ::chooseDecoder)
        decoderButton.setOnLongClickListener { cycleDecoder(); true }
        speedButton = control("1.00×", "Playback speed", ::cycleSpeed)
        speedButton.setOnLongClickListener { chooseSpeed(); true }
        rotateButton = iconControl(R.drawable.ic_player_rotate, "Rotate to landscape", ::toggleOrientation, true)
        listOf(audioButton, subtitleButton, playButton, decoderButton, speedButton, rotateButton).forEach(buttonLine::addView)
        chapterChip = TextView(this).apply {
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Themes.cur.accent)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL
            background = liquidControlChipBg(Themes.cur.accent, isPill = true)
            setPadding(dp(10), dp(3), dp(10), dp(3))
            visibility = View.GONE
            contentDescription = "Chapters"
            setOnClickListener { showChapters() }
        }
        val titleRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        titleRow.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        titleRow.addView(chapterChip, LinearLayout.LayoutParams(-2, dp(26)).apply { marginStart = dp(6) })
        controls.addView(titleRow)
        controls.addView(seekLine)
        controls.addView(buttonLine)
        root.addView(controls, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
            leftMargin = dp(12); rightMargin = dp(12); bottomMargin = dp(10)
        })

        gestureText = TextView(this).apply {
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setTextColor(if (isDark) Color.WHITE else Themes.cur.text)
            gravity = Gravity.CENTER
            background = liquidGlassSurface(radiusDp = 20f, strong = true)
            setPadding(dp(18), dp(10), dp(18), dp(10))
            elevation = dp(6).toFloat()
            visibility = View.GONE
            isClickable = false
        }
        root.addView(gestureText, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))

        topButtons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(4), dp(6), dp(4))
            background = liquidGlassSurface(radiusDp = 24f, strong = false)
            elevation = dp(6).toFloat()
        }
        topButtons.addView(iconControl(R.drawable.ic_player_lock, "Lock controls", ::toggleLock))
        topButtons.addView(iconControl(R.drawable.ic_player_pip, "Picture in picture", ::enterPip))
        topButtons.addView(iconControl(R.drawable.ic_player_settings, "Player settings", ::showSettings))
        root.addView(topButtons, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply {
            topMargin = dp(8); rightMargin = dp(10)
        })
        unlockButton = iconControl(R.drawable.ic_player_unlock, "Unlock controls", ::toggleLock).apply {
            visibility = View.GONE
            background = liquidGlassSurface(radiusDp = 22f, strong = false)
            elevation = dp(6).toFloat()
        }
        root.addView(unlockButton, FrameLayout.LayoutParams(dp(44), dp(44), Gravity.TOP or Gravity.END).apply {
            topMargin = dp(8); rightMargin = dp(10)
        })

        player.setOnTouchListener { _, event -> handleSurfaceTouch(event) }
        setContentView(root)
        // Edge-to-edge window: float controls cleanly above gesture bar and cutouts
        root.setOnApplyWindowInsetsListener { _, ins ->
            val b = ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val clp = controls.layoutParams as FrameLayout.LayoutParams
            clp.leftMargin = dp(12) + b.left
            clp.rightMargin = dp(12) + b.right
            clp.bottomMargin = dp(10) + b.bottom
            controls.layoutParams = clp
            for (v in listOf<View>(topButtons, unlockButton)) {
                val lp = v.layoutParams as FrameLayout.LayoutParams
                lp.topMargin = dp(10) + b.top
                lp.rightMargin = dp(12) + b.right
                v.layoutParams = lp
            }
            ins
        }
        root.requestApplyInsets()
        // Android creates the Window's DecorView as part of setContentView(). Accessing
        // insetsController before that point can crash activity startup on some devices.
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.apply {
                hide(WindowInsets.Type.statusBars())
                systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }
        setControlsVisible(true)

        setupFontConfig()
        try {
            // A previous player may still be shutting down in the background; mpv is a single instance.
            teardown?.join()
            MPVLib.addObserver(this)
            observerRegistered = true
            mpvApiReady = true
            player.initialize(filesDir.path, cacheDir.path)
            val audioSessionId = audioManager.generateAudioSessionId()
            if (audioSessionId != AudioManager.ERROR) {
                MPVLib.setPropertyInt("audiotrack-session-id", audioSessionId)
                MPVLib.setPropertyInt("aaudio-session-id", audioSessionId)
            }
            mpvInitialized = true
        } catch (_: Throwable) {
            AlertDialog.Builder(this)
                .setTitle("Player could not start")
                .setMessage("The media engine failed to start.")
                .setPositiveButton("CLOSE") { _, _ -> finish() }
                .setOnCancelListener { finish() }
                .show()
        }
    }

    private fun normalizeMedia(raw: String): String {
        val value = raw.trim()
        if (value.contains("://") || value.matches(Regex("^(content|file|rtsp|rtmp|udp|tcp|ftp|smb|magnet):.*", RegexOption.IGNORE_CASE))) return value
        // Dotted local paths are common; only normalize host-like strings as URLs.
        if (value.startsWith("/") || value.startsWith("./") || value.startsWith("../") || File(value).exists()) return value
        if (value.matches(Regex("^(?:www\\.)?[^/\\\\\\s.]+(?:\\.[^/\\\\\\s.]+)+(?:/[^\\s]*)?(?:\\?[^\\s]*)?(?:#[^\\s]*)?$"))) return "https://$value"
        return value
    }

    /**
     * Subtitle rendering (libass + fontconfig) scans the system fonts the first time a subtitle track is
     * switched on, which stalls the video. Without a config, fontconfig also has no persistent cache and
     * repeats that scan in every session. Point it at the real Android font folders and a cache that
     * survives between sessions, so the scan happens once and later switches are instant.
     */
    private fun setupFontConfig() {
        try {
            val dir = File(filesDir, "fontconfig").apply { mkdirs() }
            val cache = File(dir, "cache").apply { mkdirs() }
            val conf = File(dir, "fonts.conf")
            val xml = "<?xml version=\"1.0\"?>\n<fontconfig>\n" +
                "  <dir>/system/fonts</dir>\n  <dir>/system_ext/fonts</dir>\n  <dir>/product/fonts</dir>\n" +
                "  <cachedir>${cache.absolutePath}</cachedir>\n</fontconfig>\n"
            if (!conf.exists() || conf.readText() != xml) conf.writeText(xml)
            android.system.Os.setenv("FONTCONFIG_FILE", conf.absolutePath, true)
            android.system.Os.setenv("FONTCONFIG_PATH", dir.absolutePath, true)
            android.system.Os.setenv("XDG_CACHE_HOME", cache.absolutePath, true)
        } catch (_: Throwable) { }
    }

    private fun copyMpvAssets() {
        try {
            val cert = File(filesDir, "cacert.pem")
            assets.open("cacert.pem").use { input ->
                // Already copied by an earlier stream: nothing to do.
                if (cert.length() == input.available().toLong() && cert.length() > 0) return
                cert.outputStream().use { input.copyTo(it, 32 * 1024) }
            }
        } catch (_: Throwable) { }
    }

    private fun handleSurfaceTouch(event: MotionEvent): Boolean {
        if (controlsLocked) {
            // Locked: the unlock button stays hidden and only peeks out for a moment after a touch.
            if (event.actionMasked == MotionEvent.ACTION_DOWN && !isInPictureInPictureMode) {
                unlockButton.visibility = View.VISIBLE
                handler.removeCallbacks(hideUnlock)
                handler.postDelayed(hideUnlock, 2500)
            }
            return true
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                handler.removeCallbacks(pendingSingleTap)
                downX = event.x
                downY = event.y
                startTime = MPVLib.getPropertyDouble("time-pos") ?: 0.0
                startVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                pendingSeek = -1.0
                lastSeekAt = 0L
                startBrightness = window.attributes.screenBrightness.takeIf { it >= 0f } ?: systemBrightness()
                gestureAxis = 0
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - downX
                val dy = event.y - downY
                val trigger = dp(18).toFloat()
                if (gestureAxis == 0 && maxOf(abs(dx), abs(dy)) > trigger) {
                    gestureAxis = if (abs(dx) > abs(dy)) 1 else 2
                    handler.removeCallbacks(pendingSingleTap)
                    handler.removeCallbacks(hideControls)
                    showGestureText("")
                }
                if (gestureAxis == 1) {
                    val dur = durationSeconds
                    if (dur > 0) {
                        val target = (startTime + dx / player.width.coerceAtLeast(1) * 150.0).coerceIn(0.0, dur)
                        // While dragging, jump to keyframes (cheap) and at most ~12 times a second;
                        // the exact position is applied once when the finger lifts.
                        pendingSeek = target
                        val now = SystemClock.uptimeMillis()
                        if (now - lastSeekAt >= 80) {
                            lastSeekAt = now
                            seekAbsolute(target, "absolute+keyframes")
                        }
                        showGestureText("${timeText(target)}   ${if (dx >= 0) "+" else "−"}${timeText(abs(target - startTime))}")
                    }
                } else if (gestureAxis == 2) {
                    val amount = -dy / player.height.coerceAtLeast(1) * 1.5f
                    if (downX < player.width / 2f) {
                        val brightness = (startBrightness + amount).coerceIn(0.02f, 1f)
                        window.attributes = window.attributes.apply { screenBrightness = brightness }
                        saveSystemBrightness(brightness)
                        showGestureText("Brightness ${((brightness * 100).roundToInt())}%")
                    } else if (maxVolume > 0) {
                        val volume = (startVolume + amount * maxVolume).roundToInt().coerceIn(0, maxVolume)
                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, volume, 0)
                        showGestureText("Volume ${volume * 100 / maxVolume}%")
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (gestureAxis != 0) {
                    if (gestureAxis == 1 && pendingSeek >= 0 && event.actionMasked == MotionEvent.ACTION_UP) {
                        seekAbsolute(pendingSeek, "absolute+exact")
                    }
                    pendingSeek = -1.0
                    // Keep feedback visible while adjusting, then clear immediately on
                    // release for seeking, volume, and brightness alike.
                    handler.removeCallbacks(hideGestureText)
                    gestureText.visibility = View.GONE
                    scheduleHideControls()
                } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                    handleTap(event.x)
                }
                return true
            }
        }
        return true
    }

    private fun handleTap(x: Float) {
        val now = SystemClock.elapsedRealtime()
        val zone = when { x < player.width * 0.28f -> 0; x > player.width * 0.72f -> 2; else -> 1 }
        if (now - lastTapAt < 300 && zone == lastTapZone) {
            handler.removeCallbacks(pendingSingleTap)
            lastTapAt = 0
            if (zone == 1) {
                // Center double-tap only toggles playback; keep the player's own icon
                // as the feedback instead of drawing a transient text label.
                handler.removeCallbacks(hideGestureText)
                gestureText.visibility = View.GONE
                togglePlayback()
            } else {
                MPVLib.command(arrayOf("seek", if (zone == 0) "-10" else "10", "relative"))
                handler.removeCallbacks(hideGestureText)
                gestureText.visibility = View.GONE
            }
        } else {
            lastTapAt = now
            lastTapZone = zone
            handler.postDelayed(pendingSingleTap, 300)
        }
    }

    private fun toggleControls() {
        if (controlsLocked) return
        setControlsVisible(controls.visibility != View.VISIBLE)
    }

    private fun setControlsVisible(visible: Boolean) {
        val show = visible && !isInPictureInPictureMode
        controls.visibility = if (show && !controlsLocked) View.VISIBLE else View.GONE
        topButtons.visibility = if (show && !controlsLocked) View.VISIBLE else View.GONE
        // The unlock button is never shown permanently; a touch on the screen reveals it briefly.
        handler.removeCallbacks(hideUnlock)
        unlockButton.visibility = View.GONE
        if (show && !controlsLocked) scheduleHideControls() else handler.removeCallbacks(hideControls)
    }

    private fun scheduleHideControls() {
        handler.removeCallbacks(hideControls)
        if (!controlsLocked && !scrubbing) handler.postDelayed(hideControls, 4000)
    }

    private fun showGestureText(value: String) {
        gestureText.text = value
        gestureText.visibility = View.VISIBLE
        handler.removeCallbacks(hideGestureText)
    }

    private fun scheduleHideGestureText() {
        handler.removeCallbacks(hideGestureText)
        handler.postDelayed(hideGestureText, 900)
    }

    private fun seekAbsolute(seconds: Double, flags: String) {
        MPVLib.command(arrayOf("seek", String.format(java.util.Locale.US, "%.3f", seconds), flags))
    }

    private fun togglePlayback() {
        MPVLib.command(arrayOf("cycle", "pause"))
    }

    private fun toggleOrientation() {
        val landscape = resources.configuration.orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE
        // Sensor variants keep the chosen mode but let the phone flip to either side of it
        // (both landscapes / both portraits), even when system auto-rotate is off.
        requestedOrientation = if (landscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        rotateButton.contentDescription = if (landscape) "Rotate to portrait" else "Rotate to landscape"
    }

    private fun showAudioTracks() = showTrackPicker("audio", "Audio tracks", "aid", REQ_AUDIO)
    private fun showSubtitleTracks() = showTrackPicker("sub", "Subtitles", "sid", REQ_SUBTITLE)

    private fun cycleTrack(type: String) {
        val property = if (type == "audio") "aid" else "sid"
        val tracks = readTracks(type)
        if (tracks.isEmpty()) return
        val current = MPVLib.getPropertyString(property)?.toIntOrNull() ?: -1
        val next = tracks[(tracks.indexOfFirst { it.id == current } + 1).mod(tracks.size)]
        if (next.id < 0) MPVLib.setPropertyString(property, "no") else MPVLib.setPropertyInt(property, next.id)
        toast(if (next.id < 0) "${type.replaceFirstChar { it.uppercase() }} off" else next.label)
    }

    private data class TrackChoice(val id: Int, val label: String)

    private fun readTracks(type: String): List<TrackChoice> {
        val tracks = mutableListOf(TrackChoice(-1, "Off"))
        val count = MPVLib.getPropertyInt("track-list/count") ?: 0
        for (index in 0 until count) {
            if (MPVLib.getPropertyString("track-list/$index/type") != type) continue
            val id = MPVLib.getPropertyInt("track-list/$index/id") ?: continue
            val language = MPVLib.getPropertyString("track-list/$index/lang").orEmpty()
            val name = MPVLib.getPropertyString("track-list/$index/title").orEmpty()
            val codec = MPVLib.getPropertyString("track-list/$index/codec-desc").orEmpty()
            val parts = listOf(name, language, codec).filter { it.isNotBlank() }.distinct()
            tracks.add(TrackChoice(id, "Track $id" + if (parts.isEmpty()) "" else " — ${parts.joinToString(" · ")}"))
        }
        return tracks
    }

    private fun showTrackPicker(type: String, heading: String, property: String, requestCode: Int) {
        val choices = readTracks(type)
        val selected = MPVLib.getPropertyString(property)?.toIntOrNull() ?: -1
        val selectedIndex = choices.indexOfFirst { it.id == selected }.coerceAtLeast(0)
        val builder = AlertDialog.Builder(this)
            .setTitle(heading)
            .setSingleChoiceItems(choices.map { it.label }.toTypedArray(), selectedIndex) { dialog, which ->
                val track = choices[which]
                if (track.id < 0) MPVLib.setPropertyString(property, "no") else MPVLib.setPropertyInt(property, track.id)
                dialog.dismiss()
            }
            .setNegativeButton("CLOSE", null)
        builder.setNeutralButton(if (type == "sub") "ADD SUBTITLE" else "ADD AUDIO") { _, _ -> chooseExternalTrack(requestCode) }
        showLiquidDialog(builder.create())
    }

    private fun chooseExternalTrack(requestCode: Int) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = if (requestCode == REQ_AUDIO) "audio/*" else "*/*"
            if (requestCode == REQ_SUBTITLE) putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("text/plain", "application/x-subrip", "application/x-ass", "text/vtt", "application/octet-stream"))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try { startActivityForResult(intent, requestCode) } catch (_: Throwable) { toast("File picker is unavailable") }
    }

    @Deprecated("Deprecated in Android API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || requestCode !in REQ_AUDIO..REQ_SUBTITLE) return
        val uri = data?.data ?: return
        val command = if (requestCode == REQ_AUDIO) "audio-add" else "sub-add"
        val selection = if (requestCode == REQ_AUDIO) "select" else "select"
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Throwable) { }
        MPVLib.command(arrayOf(command, uri.toString(), selection))
    }

    // ---- Chapters (timestamps embedded in the video/audio/stream) ----
    private data class ChapterItem(val index: Int, val title: String, val time: Double)

    private fun readChapters(): List<ChapterItem> {
        val count = MPVLib.getPropertyInt("chapter-list/count") ?: 0
        val list = ArrayList<ChapterItem>(count)
        for (i in 0 until count) {
            val time = MPVLib.getPropertyDouble("chapter-list/$i/time") ?: continue
            val name = MPVLib.getPropertyString("chapter-list/$i/title").orEmpty().trim()
            list.add(ChapterItem(i, name.ifBlank { "Chapter ${i + 1}" }, time))
        }
        return list
    }

    private fun loadChapters() {
        if (!::chapterChip.isInitialized || !mpvInitialized) return
        chapters = try { readChapters() } catch (_: Throwable) { emptyList() }
        updateChapterChip()
    }

    private fun updateChapterChip() {
        if (!::chapterChip.isInitialized) return
        if (chapters.isEmpty()) { chapterChip.visibility = View.GONE; return }
        val cur = try { MPVLib.getPropertyInt("chapter") ?: -1 } catch (_: Throwable) { -1 }
        val item = chapters.getOrNull(cur) ?: chapters.first()
        chapterChip.text = "${timeText(item.time)} • ${item.title}"
        chapterChip.maxWidth = (resources.displayMetrics.widthPixels * 0.55f).roundToInt()
        chapterChip.visibility = View.VISIBLE
    }

    private fun showChapters() {
        if (chapters.isEmpty()) loadChapters()
        val items = chapters
        if (items.isEmpty()) { toast("No chapters in this media"); return }
        handler.removeCallbacks(hideControls)
        val current = MPVLib.getPropertyInt("chapter") ?: -1
        val th = Themes.cur
        val adapter = object : android.widget.BaseAdapter() {
            override fun getCount() = items.size
            override fun getItem(position: Int) = items[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: android.view.ViewGroup?): View {
                val item = items[position]
                val active = position == current
                val row = LinearLayout(this@MpvPlayerActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(20), dp(13), dp(20), dp(13))
                }
                val name = TextView(this@MpvPlayerActivity).apply {
                    text = item.title
                    textSize = 15f
                    setTextColor(if (active) th.accent else th.text)
                    setTypeface(null, if (active) Typeface.BOLD_ITALIC else Typeface.NORMAL)
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                }
                val time = TextView(this@MpvPlayerActivity).apply {
                    text = timeText(item.time)
                    textSize = 14f
                    setTextColor(if (active) th.accent else th.subtext)
                    setTypeface(null, if (active) Typeface.BOLD_ITALIC else Typeface.NORMAL)
                    setPadding(dp(12), 0, 0, 0)
                }
                row.addView(name, LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(time, LinearLayout.LayoutParams(-2, -2))
                return row
            }
        }
        val dlg = AlertDialog.Builder(this).setTitle("Chapters")
            .setAdapter(adapter) { _, which ->
                seekAbsolute(items[which].time, "absolute+exact")
                scheduleHideControls()
            }
            .setNegativeButton("CLOSE", null)
            .setOnDismissListener { scheduleHideControls() }
            .create()
        showLiquidDialog(dlg)
        dlg.listView?.apply {
            divider = null
            setSelectionFromTop((current - 2).coerceAtLeast(0).coerceAtMost(items.size - 1), 0)
        }
    }

    private fun showSettings() {
        val options = arrayOf("Audio track", "Subtitle track", "Add audio file", "Add subtitle file", "Audio delay", "Subtitle delay", "Playback speed", "Hardware decoder", "Chapters")
        val dlg = AlertDialog.Builder(this).setTitle("Player settings").setItems(options) { _, which ->
            when (which) {
                0 -> showAudioTracks()
                1 -> showSubtitleTracks()
                2 -> chooseExternalTrack(REQ_AUDIO)
                3 -> chooseExternalTrack(REQ_SUBTITLE)
                4 -> showDelayPicker("Audio delay", "audio-delay")
                5 -> showDelayPicker("Subtitle delay", "sub-delay")
                6 -> chooseSpeed()
                7 -> chooseDecoder()
                8 -> showChapters()
            }
        }.create()
        showLiquidDialog(dlg)
    }

    private fun showDelayPicker(label: String, property: String) {
        val initial = MPVLib.getPropertyDouble(property) ?: 0.0
        val text = TextView(this).apply { textSize = 18f; gravity = Gravity.CENTER; setTextColor(Themes.cur.text); setPadding(dp(24), dp(8), dp(24), dp(8)) }
        val slider = SeekBar(this).apply {
            max = 400
            progress = ((initial + 10.0) * 20).roundToInt().coerceIn(0, 400)
            splitTrack = false
            progressDrawable = liquidSeekTrack()
            thumb = liquidSeekThumb()
        }
        fun update() { text.text = String.format(java.util.Locale.US, "%+.1f s", slider.progress / 20.0 - 10.0) }
        slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) { update() }
            override fun onStartTrackingTouch(bar: SeekBar) { }
            override fun onStopTrackingTouch(bar: SeekBar) { }
        })
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(8), dp(24), 0); addView(text); addView(slider) }
        update()
        val dlg = AlertDialog.Builder(this).setTitle(label).setView(box)
            .setPositiveButton("APPLY") { _, _ -> MPVLib.setPropertyDouble(property, slider.progress / 20.0 - 10.0) }
            .setNegativeButton("CANCEL", null).create()
        showLiquidDialog(dlg)
    }

    private fun chooseSpeed() {
        val speeds = doubleArrayOf(0.25, 0.5, 0.75, 1.0, 1.25, 1.5, 1.75, 2.0, 2.5, 3.0)
        val current = MPVLib.getPropertyDouble("speed") ?: 1.0
        val selected = speeds.indexOfFirst { abs(it - current) < 0.01 }.coerceAtLeast(0)
        val dlg = AlertDialog.Builder(this).setTitle("Playback speed")
            .setSingleChoiceItems(speeds.map { String.format(java.util.Locale.US, "%.2f×", it) }.toTypedArray(), selected) { dialog, which ->
                MPVLib.setPropertyDouble("speed", speeds[which]); updateSpeedButton(); dialog.dismiss()
            }.setNegativeButton("CLOSE", null).create()
        showLiquidDialog(dlg)
    }

    private fun cycleSpeed() {
        val speeds = doubleArrayOf(0.5, 0.75, 1.0, 1.25, 1.5, 1.75, 2.0)
        val current = MPVLib.getPropertyDouble("speed") ?: 1.0
        val index = speeds.indexOfFirst { it > current }
        MPVLib.setPropertyDouble("speed", speeds[if (index < 0) 0 else index])
        updateSpeedButton()
    }

    private fun updateSpeedButton() { if (::speedButton.isInitialized) speedButton.text = String.format(java.util.Locale.US, "%.2f×", MPVLib.getPropertyDouble("speed") ?: 1.0) }

    private fun decoderValues(): List<Pair<String, String>> = listOf(
        "HW+ (MediaCodec)" to "mediacodec,mediacodec-copy",
        "HW (MediaCodec copy)" to "mediacodec-copy",
        "Automatic safe" to "auto-safe",
        "Software" to "no"
    )

    private fun chooseDecoder() {
        val options = decoderValues()
        val current = MPVLib.getPropertyString("hwdec") ?: "auto-safe"
        val selected = options.indexOfFirst { it.second == current }.coerceAtLeast(0)
        val dlg = AlertDialog.Builder(this).setTitle("Hardware decoder")
            .setSingleChoiceItems(options.map { it.first }.toTypedArray(), selected) { dialog, which ->
                MPVLib.setPropertyString("hwdec", options[which].second)
                updateDecoderButton(options[which].second)
                dialog.dismiss()
            }.setNegativeButton("CLOSE", null).create()
        showLiquidDialog(dlg)
    }

    private fun cycleDecoder() {
        val options = decoderValues()
        val current = MPVLib.getPropertyString("hwdec") ?: "auto-safe"
        val index = options.indexOfFirst { it.second == current }
        val next = options[(index + 1).mod(options.size)]
        MPVLib.setPropertyString("hwdec", next.second)
        updateDecoderButton(next.second)
    }

    private fun updateDecoderButton(value: String = MPVLib.getPropertyString("hwdec") ?: "auto-safe") {
        if (::decoderButton.isInitialized) decoderButton.text = when {
            value == "no" -> "SW"
            value == "mediacodec-copy" -> "HW"
            value.startsWith("mediacodec") -> "HW+"
            else -> "HW"
        }
    }

    private fun toggleLock() {
        controlsLocked = !controlsLocked
        setControlsVisible(!controlsLocked)
    }

    private fun enterPip() {
        try { enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build()) }
        catch (_: Throwable) { toast("Picture-in-picture is unavailable") }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        setControlsVisible(!isInPictureInPictureMode)
    }

    /**
     * Back / swipe-back handling shared by video, audio and stream playback (they all run in this
     * activity). Same mechanism as the file manager: an explicit OnBackInvokedCallback, so the system
     * delivers exactly one back event to this window and never converts it into a KEYCODE_BACK that
     * could also reach MainActivity once it resumes.
     */
    private fun registerBackHandler() {
        if (android.os.Build.VERSION.SDK_INT >= 33 && backCallback == null) {
            val callback = OnBackInvokedCallback { leavePlayer() }
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback)
            backCallback = callback
        }
    }

    private fun unregisterBackHandler() {
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            backCallback?.let { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it) }
        }
        backCallback = null
    }

    /** Close the player and fall back to whatever is beneath it (the file manager). Runs once. */
    private fun leavePlayer() {
        if (leaving) return
        leaving = true
        closedAt = SystemClock.elapsedRealtime()
        handler.removeCallbacksAndMessages(null)
        // Silence playback immediately; full teardown still happens in onDestroy.
        if (mpvInitialized) try { MPVLib.command(arrayOf("stop")) } catch (_: Throwable) { }
        // The file manager is already below us in the task, so simply finishing returns to it.
        // Only if we somehow are the task root do we need to start it.
        if (isTaskRoot) startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    // Pre-Android 13 devices (and any path that still reaches the legacy callback).
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        leavePlayer()
    }

    override fun eventProperty(property: String) {
        if (property == "track-list") ui { updateDecoderButton() }
        if (property == "chapter-list") ui { loadChapters() }
    }
    override fun eventProperty(property: String, value: Long) {
        if (property == "chapter") ui { updateChapterChip() }
        if (property == "time-pos") ui {
            if (durationSeconds > 0) {
                if (!scrubbing) seek.progress = (value * 1000 / durationSeconds).roundToInt().coerceIn(0, 1000)
                elapsedLabel.text = timeText(value.toDouble())
                remainingLabel.text = "-${timeText((durationSeconds - value.toDouble()).coerceAtLeast(0.0))}"
            }
        }
    }
    override fun eventProperty(property: String, value: Double) {
        if (property == "time-pos") ui {
            if (!scrubbing && durationSeconds > 0) seek.progress = (value * 1000 / durationSeconds).roundToInt().coerceIn(0, 1000)
        }
        if (property == "duration/full") ui {
            durationSeconds = value.coerceAtLeast(0.0)
            seek.isEnabled = durationSeconds > 0
            remainingLabel.text = if (durationSeconds > 0) "-${timeText(durationSeconds)}" else "--:--"
        }
        if (property == "speed") ui { updateSpeedButton() }
    }
    override fun eventProperty(property: String, value: Boolean) {
        if (property == "pause") ui {
            if (::playButton.isInitialized) playButton.setImageResource(if (value) R.drawable.ic_player_play else R.drawable.ic_player_pause)
        }
        if (property == "paused-for-cache" && streamUrl) ui {
            if (value) showGestureText("Buffering…")
            else if (gestureText.text == "Buffering…") gestureText.visibility = View.GONE
        }
    }
    override fun eventProperty(property: String, value: String) {
        if (property == "media-title") ui { title.text = value }
        if (property == "hwdec-current") ui { updateDecoderButton(value) }
    }

    override fun event(eventId: Int) {
        when (eventId) {
            MPVLib.MpvEvent.MPV_EVENT_START_FILE -> { fileLoaded = false; ui { chapters = emptyList(); updateChapterChip() } }
            MPVLib.MpvEvent.MPV_EVENT_FILE_LOADED -> {
                fileLoaded = true
                ui { gestureText.visibility = View.GONE; loadChapters() }
            }
            MPVLib.MpvEvent.MPV_EVENT_END_FILE -> if (!fileLoaded && !leaving) ui {
                val message = if (streamUrl) "Could not open this stream." else "Could not play this file."
                gestureText.text = message
                gestureText.visibility = View.VISIBLE
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onDestroy() {
        closed = true
        closedAt = SystemClock.elapsedRealtime()
        unregisterBackHandler()
        handler.removeCallbacksAndMessages(null)
        if (mpvApiReady) {
            if (observerRegistered) MPVLib.removeObserver(this)
            if (mpvInitialized) {
                // Tearing mpv down can take a while; do it off the UI thread so closing is instant
                // and the file manager underneath stays responsive.
                val view = player
                teardown = Thread { try { view.destroy() } catch (_: Throwable) { } }.also { it.start() }
            }
        }
        super.onDestroy()
    }

    private fun liquidGlassSurface(radiusDp: Float, strong: Boolean): GradientDrawable {
        val th = Themes.cur
        val isDark = !th.light
        val baseRgb = if (th.id == "pure_liquid") 0x18181B else if (th.id == "pure_liquid_light") 0xF5F5F7 else (th.dialog and 0xFFFFFF)
        val alpha = if (strong) (if (isDark) 0xE6 else 0xF2) else {
            val scale = (0.68f + 0.22f * G.glassLevel).coerceIn(0.55f, 0.94f)
            (scale * 255f).roundToInt().coerceIn(130, 245)
        }
        val borderColor = if (isDark) Color.argb(0x36, 0xFF, 0xFF, 0xFF) else Color.argb(0x24, 0x00, 0x00, 0x00)
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp.roundToInt()).toFloat()
            setColor((alpha shl 24) or baseRgb)
            setStroke(dp(1), borderColor)
        }
    }

    private fun liquidControlChipBg(accentColor: Int, isPill: Boolean): Drawable {
        val isDark = !Themes.cur.light
        val fillColor = if (isDark) Color.argb(0x1E, 0xFF, 0xFF, 0xFF) else Color.argb(0x12, 0x00, 0x00, 0x00)
        val strokeColor = if (isDark) Color.argb(0x28, 0xFF, 0xFF, 0xFF) else Color.argb(0x1A, 0x00, 0x00, 0x00)
        val radius = dp(if (isPill) 16 else 18).toFloat()
        val base = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(fillColor)
            setStroke(1, strokeColor)
        }
        val mask = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(Color.WHITE)
        }
        val rippleColor = Color.argb(0x40, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
        return RippleDrawable(ColorStateList.valueOf(rippleColor), base, mask)
    }

    private fun liquidSeekTrack(): Drawable {
        val th = Themes.cur
        val trackBgColor = if (!th.light) Color.argb(0x38, 0xFF, 0xFF, 0xFF) else Color.argb(0x28, 0x00, 0x00, 0x00)
        val trackRadius = dp(3).toFloat()
        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = trackRadius
            setColor(trackBgColor)
            setSize(-1, dp(5))
        }
        val fgShape = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = trackRadius
            setColor(th.accent)
            setSize(-1, dp(5))
        }
        val progress = ClipDrawable(fgShape, Gravity.START, ClipDrawable.HORIZONTAL)
        return LayerDrawable(arrayOf(bg, progress)).apply {
            setId(0, android.R.id.background)
            setId(1, android.R.id.progress)
        }
    }

    private fun liquidSeekThumb(): Drawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setSize(dp(15), dp(15))
        setColor(Color.WHITE)
        setStroke(dp(2), Themes.cur.accent)
    }

    private fun showLiquidDialog(dialog: AlertDialog) {
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(liquidGlassSurface(radiusDp = 24f, strong = true))
            setDimAmount(if (G.allowBlur) 0.58f else 0.72f)
        }
        val accent = Themes.cur.accent
        val subtle = Themes.cur.subtext
        listOf(AlertDialog.BUTTON_POSITIVE to accent, AlertDialog.BUTTON_NEUTRAL to accent, AlertDialog.BUTTON_NEGATIVE to subtle)
            .forEach { (btn, color) -> dialog.getButton(btn)?.setTextColor(color) }
    }

    private fun timeText(seconds: Double): String {
        val value = seconds.toInt().coerceAtLeast(0)
        val hours = value / 3600
        val minutes = (value % 3600) / 60
        val remainder = value % 60
        return if (hours > 0) String.format(java.util.Locale.US, "%d:%02d:%02d", hours, minutes, remainder)
        else String.format(java.util.Locale.US, "%02d:%02d", minutes, remainder)
    }

    /** Posts to the UI thread, but never once the player is closing: mpv may already be gone then. */
    private fun ui(block: () -> Unit) {
        runOnUiThread { if (!closed && !leaving) block() }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

    private class PlayerSurface(context: Activity) : BaseMPVView(context, null) {
        override fun initOptions() {
            // Core options matched to mpv-android (MPVView.kt) for uniform local and stream playback.
            MPVLib.setOptionString("config", "no")
            MPVLib.setOptionString("profile", "fast")
            setVo("gpu")
            val refreshRate = androidx.core.content.ContextCompat.getDisplayOrDefault(context).mode.refreshRate
            MPVLib.setOptionString("display-fps-override", refreshRate.toString())
            MPVLib.setOptionString("video-sync", "audio")
            MPVLib.setOptionString("gpu-context", "android")
            MPVLib.setOptionString("opengl-es", "yes")
            MPVLib.setOptionString("hwdec", "mediacodec,mediacodec-copy")
            MPVLib.setOptionString("hwdec-codecs", "h264,hevc,mpeg4,mpeg2video,vp8,vp9,av1")
            MPVLib.setOptionString("ao", "audiotrack,opensles")
            MPVLib.setOptionString("audio-set-media-role", "yes")
            MPVLib.setOptionString("tls-verify", "yes")
            MPVLib.setOptionString("tls-ca-file", "${context.filesDir.path}/cacert.pem")
            MPVLib.setOptionString("flatten-editions", "yes")
            val cacheMegs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) 64 else 32
            MPVLib.setOptionString("demuxer-max-bytes", "${cacheMegs * 1024 * 1024}")
            MPVLib.setOptionString("demuxer-max-back-bytes", "${cacheMegs * 1024 * 1024}")
            // The app draws its own controls: nothing for mpv to render, script or bind.
            MPVLib.setOptionString("osc", "no")
            MPVLib.setOptionString("osd-level", "0")
            MPVLib.setOptionString("load-scripts", "no")
            MPVLib.setOptionString("ytdl", "no")
            MPVLib.setOptionString("input-default-bindings", "no")
        }
        override fun postInitOptions() {
            MPVLib.setOptionString("save-position-on-quit", "no")
        }
        override fun observeProperties() {
            // Match the observer format used by mpv-android and the first working player build.
            MPVLib.observeProperty("time-pos", MPVLib.MpvFormat.MPV_FORMAT_INT64)
            MPVLib.observeProperty("duration/full", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
            MPVLib.observeProperty("pause", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
            MPVLib.observeProperty("paused-for-cache", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
            MPVLib.observeProperty("media-title", MPVLib.MpvFormat.MPV_FORMAT_STRING)
            MPVLib.observeProperty("track-list", MPVLib.MpvFormat.MPV_FORMAT_NONE)
            MPVLib.observeProperty("chapter-list", MPVLib.MpvFormat.MPV_FORMAT_NONE)
            MPVLib.observeProperty("chapter", MPVLib.MpvFormat.MPV_FORMAT_INT64)
            MPVLib.observeProperty("speed", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
            MPVLib.observeProperty("hwdec-current", MPVLib.MpvFormat.MPV_FORMAT_STRING)
        }
    }

    companion object {
        /** When the player last closed (elapsedRealtime); the file manager uses it to ignore a stray second Back. */
        @Volatile var closedAt = 0L
        @Volatile private var teardown: Thread? = null
        private const val REQ_AUDIO = 7101
        private const val REQ_SUBTITLE = 7102
    }
}
