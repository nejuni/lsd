package com.nejuni.lsd

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.fonts.Font as AndroidPlatformFont
import android.graphics.fonts.FontFamily as AndroidPlatformFontFamily
import android.graphics.fonts.FontStyle as AndroidPlatformFontStyle
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.AndroidFont
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontLoadingStrategy
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.concurrent.ConcurrentHashMap

/** Composite SF Pro variable font family matching umeos typography. */
val LsdFontFamily: FontFamily =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        FontFamily(
            LsdSfProFont(FontWeight.Light),
            LsdSfProFont(FontWeight.Normal),
            LsdSfProFont(FontWeight.Medium),
            LsdSfProFont(FontWeight.SemiBold),
            LsdSfProFont(FontWeight.Bold),
            LsdSfProFont(FontWeight.ExtraBold)
        )
    } else {
        FontFamily.SansSerif
    }

private class LsdSfProFont(
    override val weight: FontWeight,
    override val style: FontStyle = FontStyle.Normal
) : AndroidFont(
    loadingStrategy = FontLoadingStrategy.Blocking,
    typefaceLoader = LsdSfProTypefaceLoader,
    variationSettings = FontVariation.Settings(weight, style)
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is LsdSfProFont) return false
        return weight == other.weight && style == other.style && variationSettings == other.variationSettings
    }

    override fun hashCode(): Int {
        var result = weight.hashCode()
        result = 31 * result + style.hashCode()
        result = 31 * result + variationSettings.hashCode()
        return result
    }
}

private object LsdSfProTypefaceLoader : AndroidFont.TypefaceLoader {
    private val cache = ConcurrentHashMap<Int, Typeface>()

    override fun loadBlocking(context: Context, font: AndroidFont): Typeface? {
        val weight = font.weight.weight
        cache[weight]?.let { return it }
        val typeface = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            LsdSfProTypefaceFactory.create(context, weight)
        } else {
            Typeface.DEFAULT
        } ?: return null
        return cache.putIfAbsent(weight, typeface) ?: typeface
    }

    override suspend fun awaitLoad(context: Context, font: AndroidFont): Typeface? =
        loadBlocking(context, font)
}

@RequiresApi(Build.VERSION_CODES.Q)
private object LsdSfProTypefaceFactory {
    fun create(context: Context, weight: Int): Typeface? = runCatching {
        val font = AndroidPlatformFont.Builder(context.resources, R.font.sf_pro)
            .setWeight(weight)
            .setSlant(AndroidPlatformFontStyle.FONT_SLANT_UPRIGHT)
            .setFontVariationSettings("'wght' $weight")
            .build()
        val family = AndroidPlatformFontFamily.Builder(font).build()
        Typeface.CustomFallbackBuilder(family)
            .setSystemFallback("sans-serif")
            .build()
    }.getOrElse { Typeface.DEFAULT }
}

/**
 * App colour themes (Pure Liquid + Pure Liquid Light defaults, Lsd Gruvbox, and 20 classic palettes).
 * Exposes both Android view colors ([cur] for CodeEditorActivity/MpvPlayerActivity/OpService)
 * and Compose reactive [Palette] via [G.palette].
 */
object Themes {
    private fun c(rgb: Int): Int = 0xFF000000.toInt() or rgb

    class T(
        val id: String, val name: String, val light: Boolean, val style: Int,
        val header: Int, val panel: Int, val text: Int, val subtext: Int, val icon: Int,
        val selected: Int, val accent: Int, val folder: Int, val file: Int, val dialog: Int, val hint: Int,
        val kw: Int, val str: Int, val com: Int, val num: Int, val fn: Int, val op: Int,
    ) {
        val bar get() = header
        val divider get() = header
        val tile get() = header
    }

    val all: List<T> = listOf(
        T("pure_liquid", "Pure Liquid", false, R.style.T_pure_liquid,
            header = c(0x000000), panel = c(0x000000), text = c(0xFFFFFF), subtext = c(0x98989D),
            icon = c(0xFFFFFF), selected = c(0x2C2C2E), accent = c(0x0A84FF), folder = c(0x0A84FF),
            file = c(0xFFFFFF), dialog = c(0x1C1C1E), hint = c(0x6E6E73),
            kw = c(0xBF5AF2), str = c(0x30D158), com = c(0x86868B), num = c(0xFF9F0A), fn = c(0x0A84FF), op = c(0x5AC8FA)),
        T("pure_liquid_light", "Pure Liquid Light", true, R.style.T_pure_liquid_light,
            header = c(0xF5F5F7), panel = c(0xF2F2F7), text = c(0x1D1D1F), subtext = c(0x6E6E73),
            icon = c(0x1D1D1F), selected = c(0xE5E5EA), accent = c(0x007AFF), folder = c(0x007AFF),
            file = c(0x1D1D1F), dialog = c(0xFFFFFF), hint = c(0x86868B),
            kw = c(0xAF52DE), str = c(0x34C759), com = c(0x86868B), num = c(0xFF9500), fn = c(0x007AFF), op = c(0x32ADE6)),
        T("lsd", "Lsd Gruvbox (original)", false, R.style.T_lsd,
            header = c(0x1D2021), panel = c(0x282828), text = c(0xEBDBB2), subtext = c(0xA89984),
            icon = c(0xD5C4A1), selected = c(0x504945), accent = c(0xFABD2F), folder = c(0xFABD2F),
            file = c(0xEBDBB2), dialog = c(0x3C3836), hint = c(0x756C5F),
            kw = c(0xFB4934), str = c(0xB8BB26), com = c(0x928374), num = c(0xD3869B), fn = c(0xFABD2F), op = c(0x8EC07C)),
        T("catppuccin_frappe", "Catppuccin Frappé", false, R.style.T_catppuccin_frappe,
            header = c(0x232634), panel = c(0x303446), text = c(0xB5BFE2), subtext = c(0xA5ADCE),
            icon = c(0xB5BFE2), selected = c(0x51576D), accent = c(0xE5C890), folder = c(0x8CAAEE),
            file = c(0xB5BFE2), dialog = c(0x414559), hint = c(0x767D98),
            kw = c(0xCA9EE6), str = c(0xA6D189), com = c(0x737994), num = c(0xEF9F76), fn = c(0x8CAAEE), op = c(0x99D1DB)),
        T("catppuccin_latte", "Catppuccin Latte", true, R.style.T_catppuccin_latte,
            header = c(0xDCE0E8), panel = c(0xEFF1F5), text = c(0x5C5F77), subtext = c(0x6C6F85),
            icon = c(0x5C5F77), selected = c(0xBCC0CC), accent = c(0xDF8E1D), folder = c(0x1E66F5),
            file = c(0x5C5F77), dialog = c(0xE6E9EF), hint = c(0xA0A3B2),
            kw = c(0x8839EF), str = c(0x40A02B), com = c(0x9CA0B0), num = c(0xFE640B), fn = c(0x1E66F5), op = c(0x04A5E5)),
        T("catppuccin_macchiato", "Catppuccin Macchiato", false, R.style.T_catppuccin_macchiato,
            header = c(0x181926), panel = c(0x24273A), text = c(0xB8C0E0), subtext = c(0xA5ADCB),
            icon = c(0xB8C0E0), selected = c(0x494D64), accent = c(0xEED49F), folder = c(0x8AADF4),
            file = c(0xB8C0E0), dialog = c(0x363A4F), hint = c(0x717791),
            kw = c(0xC6A0F6), str = c(0xA6DA95), com = c(0x6E738D), num = c(0xF5A97F), fn = c(0x8AADF4), op = c(0x91D7E3)),
        T("catppuccin_mocha", "Catppuccin Mocha", false, R.style.T_catppuccin_mocha,
            header = c(0x11111B), panel = c(0x1E1E2E), text = c(0xBAC2DE), subtext = c(0xA6ADC8),
            icon = c(0xBAC2DE), selected = c(0x45475A), accent = c(0xF9E2AF), folder = c(0x89B4FA),
            file = c(0xBAC2DE), dialog = c(0x313244), hint = c(0x70748A),
            kw = c(0xCBA6F7), str = c(0xA6E3A1), com = c(0x6C7086), num = c(0xFAB387), fn = c(0x89B4FA), op = c(0x89DCEB)),
        T("black", "Black (on white)", true, R.style.T_black,
            header = c(0xEEEEEE), panel = c(0xFFFFFF), text = c(0x000000), subtext = c(0x555555),
            icon = c(0x000000), selected = c(0xD4D4D4), accent = c(0x000000), folder = c(0x000000),
            file = c(0x000000), dialog = c(0xF4F4F4), hint = c(0x999999),
            kw = c(0x000000), str = c(0x444444), com = c(0x888888), num = c(0x222222), fn = c(0x000000), op = c(0x666666)),
        T("default", "Default", false, R.style.T_default,
            header = c(0x141414), panel = c(0x1E1E1E), text = c(0xD8D8D8), subtext = c(0x9A9A9A),
            icon = c(0xD8D8D8), selected = c(0x3A3A3A), accent = c(0x5B9BFF), folder = c(0x5B9BFF),
            file = c(0xD8D8D8), dialog = c(0x2B2B2B), hint = c(0x686868),
            kw = c(0xFF7B72), str = c(0x7EE787), com = c(0x8B949E), num = c(0x79C0FF), fn = c(0xD2A8FF), op = c(0xFFA657)),
        T("dracula", "Dracula", false, R.style.T_dracula,
            header = c(0x1E1F29), panel = c(0x282A36), text = c(0xF8F8F2), subtext = c(0x8F9CCB),
            icon = c(0xF8F8F2), selected = c(0x44475A), accent = c(0xFFB86C), folder = c(0x8BE9FD),
            file = c(0xF8F8F2), dialog = c(0x343746), hint = c(0x666E8F),
            kw = c(0xFF79C6), str = c(0xF1FA8C), com = c(0x6272A4), num = c(0xBD93F9), fn = c(0x50FA7B), op = c(0x8BE9FD)),
        T("frosty", "Frosty", false, R.style.T_frosty,
            header = c(0x09191E), panel = c(0x0F2B33), text = c(0xE0F7FA), subtext = c(0x9FD3DA),
            icon = c(0xE0F7FA), selected = c(0x1F4A55), accent = c(0x80DEEA), folder = c(0xFFFFFF),
            file = c(0xE0F7FA), dialog = c(0x173942), hint = c(0x659097),
            kw = c(0x4DD0E1), str = c(0xA7FFEB), com = c(0x5F8A94), num = c(0xB3E5FC), fn = c(0xFFFFFF), op = c(0x80DEEA)),
        T("gruvbox_dark", "Gruvbox Dark", false, R.style.T_gruvbox_dark,
            header = c(0x1D2021), panel = c(0x282828), text = c(0xEBDBB2), subtext = c(0xA89984),
            icon = c(0xEBDBB2), selected = c(0x504945), accent = c(0xFABD2F), folder = c(0x83A598),
            file = c(0xEBDBB2), dialog = c(0x3C3836), hint = c(0x756C5F),
            kw = c(0xFB4934), str = c(0xB8BB26), com = c(0x928374), num = c(0xD3869B), fn = c(0xFABD2F), op = c(0x8EC07C)),
        T("gruvbox_light", "Gruvbox Light", true, R.style.T_gruvbox_light,
            header = c(0xEBDBB2), panel = c(0xFBF1C7), text = c(0x3C3836), subtext = c(0x7C6F64),
            icon = c(0x3C3836), selected = c(0xD5C4A1), accent = c(0xD79921), folder = c(0x076678),
            file = c(0x3C3836), dialog = c(0xF2E5BC), hint = c(0xAFA38C),
            kw = c(0x9D0006), str = c(0x79740E), com = c(0x928374), num = c(0x8F3F71), fn = c(0xB57614), op = c(0x427B58)),
        T("kanagawa_dragon", "Kanagawa Dragon", false, R.style.T_kanagawa_dragon,
            header = c(0x0D0C0C), panel = c(0x181616), text = c(0xC8C093), subtext = c(0x8F9189),
            icon = c(0xC8C093), selected = c(0x393836), accent = c(0xFF9E3B), folder = c(0x8BA4B0),
            file = c(0xC8C093), dialog = c(0x282727), hint = c(0x5F605B),
            kw = c(0xC4746E), str = c(0x87A987), com = c(0x737C73), num = c(0xB6927B), fn = c(0x8BA4B0), op = c(0xC4B28A)),
        T("kanagawa_lotus", "Kanagawa Lotus", true, R.style.T_kanagawa_lotus,
            header = c(0xE5DDB0), panel = c(0xF2ECBC), text = c(0x43436C), subtext = c(0x716E61),
            icon = c(0x43436C), selected = c(0xD5CEA3), accent = c(0xE98A00), folder = c(0x4D699B),
            file = c(0x43436C), dialog = c(0xEAE3B2), hint = c(0xA5A085),
            kw = c(0xC84053), str = c(0x6F894E), com = c(0x8A8980), num = c(0xB35B79), fn = c(0x4D699B), op = c(0x597B75)),
        T("kanagawa_wave", "Kanagawa Wave", false, R.style.T_kanagawa_wave,
            header = c(0x16161D), panel = c(0x1F1F28), text = c(0xC8C093), subtext = c(0x9C9786),
            icon = c(0xC8C093), selected = c(0x363646), accent = c(0xFF9E3B), folder = c(0x7E9CD8),
            file = c(0xC8C093), dialog = c(0x2A2A37), hint = c(0x6A6760),
            kw = c(0x957FB8), str = c(0x98BB6C), com = c(0x727169), num = c(0xD27E99), fn = c(0x7E9CD8), op = c(0xE6C384)),
        T("one_dark", "One Dark", false, R.style.T_one_dark,
            header = c(0x21252B), panel = c(0x282C34), text = c(0xABB2BF), subtext = c(0x7F848E),
            icon = c(0xABB2BF), selected = c(0x3E4451), accent = c(0xE5C07B), folder = c(0x61AFEF),
            file = c(0xABB2BF), dialog = c(0x2C313A), hint = c(0x5C616A),
            kw = c(0xC678DD), str = c(0x98C379), com = c(0x7F848E), num = c(0xD19A66), fn = c(0x61AFEF), op = c(0x56B6C2)),
        T("rose_pine", "Rosé Pine", false, R.style.T_rose_pine,
            header = c(0x12101C), panel = c(0x191724), text = c(0xE0DEF4), subtext = c(0x908CAA),
            icon = c(0xE0DEF4), selected = c(0x403D52), accent = c(0x31748F), folder = c(0x9CCFD8),
            file = c(0xE0DEF4), dialog = c(0x26233A), hint = c(0x605D74),
            kw = c(0x31748F), str = c(0xF6C177), com = c(0x6E6A86), num = c(0xEBBCBA), fn = c(0xC4A7E7), op = c(0x9CCFD8)),
        T("rose_pine_dawn", "Rosé Pine Dawn", true, R.style.T_rose_pine_dawn,
            header = c(0xF2E9E1), panel = c(0xFAF4ED), text = c(0x575279), subtext = c(0x797593),
            icon = c(0x575279), selected = c(0xDFDAD9), accent = c(0x286983), folder = c(0x56949F),
            file = c(0x575279), dialog = c(0xFFFAF3), hint = c(0xADA8B7),
            kw = c(0x286983), str = c(0xEA9D34), com = c(0x9893A5), num = c(0xD7827E), fn = c(0x907AA9), op = c(0x56949F)),
        T("rose_pine_moon", "Rosé Pine Moon", false, R.style.T_rose_pine_moon,
            header = c(0x191726), panel = c(0x232136), text = c(0xE0DEF4), subtext = c(0x908CAA),
            icon = c(0xE0DEF4), selected = c(0x44415A), accent = c(0x3E8FB0), folder = c(0x9CCFD8),
            file = c(0xE0DEF4), dialog = c(0x2A273F), hint = c(0x64617C),
            kw = c(0x3E8FB0), str = c(0xF6C177), com = c(0x6E6A86), num = c(0xEA9A97), fn = c(0xC4A7E7), op = c(0x9CCFD8)),
        T("solarized_dark", "Solarized Dark", false, R.style.T_solarized_dark,
            header = c(0x00212B), panel = c(0x002B36), text = c(0x839496), subtext = c(0x657B83),
            icon = c(0x839496), selected = c(0x0F4A5A), accent = c(0xB58900), folder = c(0x268BD2),
            file = c(0x839496), dialog = c(0x073642), hint = c(0x3D5B64),
            kw = c(0x859900), str = c(0x2AA198), com = c(0x586E75), num = c(0xD33682), fn = c(0x268BD2), op = c(0xB58900)),
        T("tokyonight", "Tokyo Night", false, R.style.T_tokyonight,
            header = c(0x16161E), panel = c(0x1A1B26), text = c(0xC0CAF5), subtext = c(0x737AA2),
            icon = c(0xC0CAF5), selected = c(0x283457), accent = c(0xE0AF68), folder = c(0x7AA2F7),
            file = c(0xC0CAF5), dialog = c(0x1F2335), hint = c(0x4F5470),
            kw = c(0xBB9AF7), str = c(0x9ECE6A), com = c(0x565F89), num = c(0xFF9E64), fn = c(0x7AA2F7), op = c(0x7DCFFF)),
        T("white", "White (on black)", false, R.style.T_white,
            header = c(0x141414), panel = c(0x000000), text = c(0xFFFFFF), subtext = c(0xAAAAAA),
            icon = c(0xFFFFFF), selected = c(0x333333), accent = c(0xFFFFFF), folder = c(0xFFFFFF),
            file = c(0xFFFFFF), dialog = c(0x1C1C1C), hint = c(0x666666),
            kw = c(0xFFFFFF), str = c(0xBBBBBB), com = c(0x777777), num = c(0xDDDDDD), fn = c(0xFFFFFF), op = c(0x999999)),
    )

    @Volatile
    var cur: T = all[0]
        private set

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("lsd", Context.MODE_PRIVATE)

    fun load(ctx: Context) {
        val id = prefs(ctx).getString("theme", all[0].id)
        cur = all.firstOrNull { it.id == id } ?: all[0]
        G.palette = Palette.fromTheme(cur)
    }

    /** Call at the very start of onCreate (before super.onCreate). */
    fun apply(a: Activity) {
        load(a)
        a.setTheme(cur.style)
    }

    fun select(ctx: Context, t: T) {
        prefs(ctx).edit().putString("theme", t.id).apply()
        cur = t
        G.palette = Palette.fromTheme(t)
        setLauncherIcon(ctx, t)
    }

    /** Enables the launcher alias of [t] and disables all the others. */
    private fun setLauncherIcon(ctx: Context, t: T) {
        try {
            val pm = ctx.packageManager
            fun name(x: T) = ComponentName(ctx.packageName, "com.nejuni.lsd.Icon_" + x.id)
            pm.setComponentEnabledSetting(name(t), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
            for (o in all) if (o !== t) {
                val cn = name(o)
                if (pm.getComponentEnabledSetting(cn) != PackageManager.COMPONENT_ENABLED_STATE_DISABLED)
                    pm.setComponentEnabledSetting(cn, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
            }
        } catch (_: Throwable) {
        }
    }
}

/** Reactive Compose palette derived directly from any [Themes.T] theme. */
class Palette(
    val id: String,
    val name: String,
    val light: Boolean,
    val bg0H: Color,
    val bg0: Color,
    val bg1: Color,
    val bg2: Color,
    val bg3: Color,
    val fg: Color,
    val fg4: Color,
    val gray: Color,
    val red: Color,
    val green: Color,
    val yellow: Color,
    val blue: Color,
    val purple: Color,
    val aqua: Color,
    val orange: Color,
    val folderColor: Color,
) {
    val onAccent: Color = if (yellow.luminance() > 0.35f) Color(0xFF1B1B1B) else Color.White
    val sheen: Color = if (light) Color.White else fg
    val isPureLiquid: Boolean get() = id == "pure_liquid" || id == "pure_liquid_light"
    val switchOnTrack: Color get() = if (isPureLiquid) green else yellow
    val switchOffTrack: Color
        get() = when {
            isPureLiquid && light -> Color(0xFFE5E5EA)
            isPureLiquid -> Color(0xFF3A3A3D)
            light -> fg.copy(alpha = 0.16f)
            else -> fg.copy(alpha = 0.22f)
        }
    val dividerInk: Color
        get() = when {
            isPureLiquid && light -> Color(0xFFC6C6C8).copy(alpha = 0.55f)
            isPureLiquid -> Color.White.copy(alpha = 0.12f)
            else -> fg.copy(alpha = 0.12f)
        }
    val titleColor: Color get() = if (isPureLiquid) fg else yellow

    companion object {
        fun fromTheme(t: Themes.T): Palette {
            val isPure = t.id == "pure_liquid" || t.id == "pure_liquid_light"
            return Palette(
                id = t.id,
                name = t.name,
                light = t.light,
                bg0H = Color(t.header),
                bg0 = Color(t.panel),
                bg1 = Color(t.dialog),
                bg2 = Color(t.selected),
                bg3 = Color(t.selected),
                fg = Color(t.text),
                fg4 = Color(t.subtext),
                gray = Color(t.hint),
                red = Color(t.kw),
                green = if (isPure) Color(t.str) else Color(t.str),
                yellow = Color(t.accent),
                blue = Color(t.fn),
                purple = Color(t.num),
                aqua = Color(t.op),
                orange = Color(t.accent),
                folderColor = Color(t.folder),
            )
        }
    }
}

/** Reactive app-wide UI state matching umeos styling, glass, uniform pills, and battery/RAM switches. */
object G {
    var palette by mutableStateOf(Palette.fromTheme(Themes.cur))
    val bg0H get() = palette.bg0H
    val bg0 get() = palette.bg0
    val bg1 get() = palette.bg1
    val bg2 get() = palette.bg2
    val bg3 get() = palette.bg3
    val fg get() = palette.fg
    val fg4 get() = palette.fg4
    val gray get() = palette.gray
    val red get() = palette.red
    val green get() = palette.green
    val yellow get() = palette.yellow
    val blue get() = palette.blue
    val purple get() = palette.purple
    val aqua get() = palette.aqua
    val orange get() = palette.orange
    val folder get() = palette.folderColor
    val onAccent get() = palette.onAccent
    val sheen get() = palette.sheen

    const val GLASS_DEFAULT = 1f
    var glassLevel by mutableFloatStateOf(GLASS_DEFAULT)

    const val PILL_STRENGTH_DEFAULT = 1f
    var pillColorStrength by mutableFloatStateOf(PILL_STRENGTH_DEFAULT)

    var disableAllAnimations by mutableStateOf(false)
    var disableDockAnimation by mutableStateOf(false)
    var disableSwitchAnimation by mutableStateOf(false)
    var disableGlassBlur by mutableStateOf(false)
    var disableTouchBounce by mutableStateOf(false)
    var lowRamMode by mutableStateOf(false)

    const val FILE_FONT_DEFAULT = 15f
    var fileFontSp by mutableFloatStateOf(FILE_FONT_DEFAULT)
    var compactRows by mutableStateOf(false)

    val animDock: Boolean get() = !disableAllAnimations && !disableDockAnimation
    val animSwitch: Boolean get() = !disableAllAnimations && !disableSwitchAnimation
    val animTransitions: Boolean get() = !disableAllAnimations
    val allowBlur: Boolean get() = !disableGlassBlur
    val allowTouchBounce: Boolean get() = !disableAllAnimations && !disableTouchBounce

    fun pillBg(color: Color, active: Boolean = false, enabled: Boolean = true): Color {
        val s = pillColorStrength.coerceIn(0.35f, 1.50f)
        if (!enabled) return bg2.copy(alpha = (0.38f * glassLevel.coerceIn(0.35f, 1.3f)).coerceIn(0.18f, 0.50f))
        val baseAlpha = if (active) 0.20f else 0.11f
        return color.copy(alpha = (baseAlpha * s).coerceIn(0.05f, 0.34f))
    }

    fun pillBorder(color: Color, active: Boolean = false, enabled: Boolean = true): Color {
        val s = pillColorStrength.coerceIn(0.35f, 1.50f)
        if (!enabled) return fg4.copy(alpha = 0.16f)
        val baseAlpha = if (active) 0.56f else 0.28f
        return color.copy(alpha = (baseAlpha * s).coerceIn(0.14f, 0.78f))
    }

    fun pillText(color: Color, active: Boolean = false, enabled: Boolean = true): Color {
        if (!enabled) return fg4.copy(alpha = 0.65f)
        val s = pillColorStrength.coerceIn(0.35f, 1.50f)
        val lift = ((if (active) 0.28f else 0.18f) + (s - 1f) * 0.14f).coerceIn(0.12f, 0.52f)
        return lerp(color, fg, if (palette.light) lift + 0.10f else lift)
    }

    fun badgeBg(color: Color): Color {
        val s = pillColorStrength.coerceIn(0.35f, 1.50f)
        return color.copy(alpha = (0.17f * s).coerceIn(0.07f, 0.30f))
    }
}

object UiPrefs {
    private const val FILE = "lsd_ui"
    private const val KEY_GLASS = "glass_level"
    private const val KEY_PILL_STRENGTH = "pill_color_strength"
    private const val KEY_DISABLE_ALL = "disable_all_anim"
    private const val KEY_DISABLE_DOCK = "disable_dock_anim"
    private const val KEY_DISABLE_SWITCH = "disable_switch_anim"
    private const val KEY_DISABLE_BLUR = "disable_glass_blur"
    private const val KEY_DISABLE_BOUNCE = "disable_touch_bounce"
    private const val KEY_LOW_RAM = "low_ram_mode"
    private const val KEY_FILE_FONT = "file_font_sp"
    private const val KEY_COMPACT_ROWS = "compact_rows"

    fun load(context: Context) {
        Themes.load(context)
        val sp = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        G.glassLevel = sp.getFloat(KEY_GLASS, G.GLASS_DEFAULT).coerceIn(0f, 2f)
        G.pillColorStrength = sp.getFloat(KEY_PILL_STRENGTH, G.PILL_STRENGTH_DEFAULT).coerceIn(0.35f, 1.50f)
        G.disableAllAnimations = sp.getBoolean(KEY_DISABLE_ALL, false)
        G.disableDockAnimation = sp.getBoolean(KEY_DISABLE_DOCK, false)
        G.disableSwitchAnimation = sp.getBoolean(KEY_DISABLE_SWITCH, false)
        G.disableGlassBlur = sp.getBoolean(KEY_DISABLE_BLUR, false)
        G.disableTouchBounce = sp.getBoolean(KEY_DISABLE_BOUNCE, false)
        G.lowRamMode = sp.getBoolean(KEY_LOW_RAM, false)
        G.fileFontSp = sp.getFloat(KEY_FILE_FONT, G.FILE_FONT_DEFAULT).coerceIn(12f, 20f)
        G.compactRows = sp.getBoolean(KEY_COMPACT_ROWS, false)
        Thumbs.setLowMemory(G.lowRamMode)
    }

    fun saveGlass(context: Context, level: Float) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putFloat(KEY_GLASS, level).apply()
    }

    fun savePillStrength(context: Context, strength: Float) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putFloat(KEY_PILL_STRENGTH, strength).apply()
    }

    fun saveDisableAll(context: Context, v: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(KEY_DISABLE_ALL, v).apply()
    }

    fun saveDisableDock(context: Context, v: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(KEY_DISABLE_DOCK, v).apply()
    }

    fun saveDisableSwitch(context: Context, v: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(KEY_DISABLE_SWITCH, v).apply()
    }

    fun saveDisableBlur(context: Context, v: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(KEY_DISABLE_BLUR, v).apply()
    }

    fun saveDisableBounce(context: Context, v: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(KEY_DISABLE_BOUNCE, v).apply()
    }

    fun saveLowRam(context: Context, v: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(KEY_LOW_RAM, v).apply()
        Thumbs.setLowMemory(v)
    }

    fun saveFileFontSp(context: Context, spVal: Float) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putFloat(KEY_FILE_FONT, spVal).apply()
    }

    fun saveCompactRows(context: Context, v: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(KEY_COMPACT_ROWS, v).apply()
    }
}

private val shapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

private val lsdTypography = Typography(
    displayLarge = TextStyle(fontFamily = LsdFontFamily, fontWeight = FontWeight.Bold, fontSize = 34.sp, lineHeight = 40.sp, letterSpacing = (-0.5).sp),
    headlineLarge = TextStyle(fontFamily = LsdFontFamily, fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 36.sp, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontFamily = LsdFontFamily, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 32.sp, letterSpacing = (-0.4).sp),
    headlineSmall = TextStyle(fontFamily = LsdFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 21.sp, lineHeight = 26.sp, letterSpacing = (-0.3).sp),
    titleLarge = TextStyle(fontFamily = LsdFontFamily, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 25.sp, letterSpacing = (-0.3).sp),
    titleMedium = TextStyle(fontFamily = LsdFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 22.sp, letterSpacing = (-0.25).sp),
    titleSmall = TextStyle(fontFamily = LsdFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp, letterSpacing = (-0.15).sp),
    bodyLarge = TextStyle(fontFamily = LsdFontFamily, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontFamily = LsdFontFamily, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = LsdFontFamily, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = LsdFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = LsdFontFamily, fontWeight = FontWeight.Medium, fontSize = 12.5.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontFamily = LsdFontFamily, fontWeight = FontWeight.Medium, fontSize = 11.5.sp, lineHeight = 14.sp)
)

@Composable
fun LsdTheme(content: @Composable () -> Unit) {
    val p = G.palette
    val scheme = remember(p) {
        if (p.light) lightColorScheme(
            primary = p.yellow, onPrimary = p.onAccent, secondary = p.aqua, onSecondary = p.onAccent,
            background = p.bg0, onBackground = p.fg, surface = p.bg1, onSurface = p.fg,
            surfaceVariant = p.bg1, onSurfaceVariant = p.fg4, outline = p.bg3, error = p.red,
            surfaceContainer = p.bg1, surfaceContainerHigh = p.bg2
        ) else darkColorScheme(
            primary = p.yellow, onPrimary = p.onAccent, secondary = p.aqua, onSecondary = p.onAccent,
            background = p.bg0, onBackground = p.fg, surface = p.bg1, onSurface = p.fg,
            surfaceVariant = p.bg1, onSurfaceVariant = p.fg4, outline = p.bg3, error = p.red,
            surfaceContainer = p.bg1, surfaceContainerHigh = p.bg2
        )
    }
    MaterialTheme(colorScheme = scheme, shapes = shapes, typography = lsdTypography) {
        CompositionLocalProvider(
            LocalTextStyle provides LocalTextStyle.current.copy(fontFamily = LsdFontFamily),
            content = content
        )
    }
}
