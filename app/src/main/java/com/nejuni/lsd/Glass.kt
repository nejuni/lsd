package com.nejuni.lsd

import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager

/**
 * Liquid-glass look, ported from the umeos Compose design (Glass.kt) to plain Android views.
 *
 * It is purely visual and follows the selected theme ([Themes.cur]):
 *  - [Backdrop]  full-screen gradient with soft coloured light blobs for the glass to catch,
 *  - [Panel]     frosted translucent surface: tinted base, soft sheen, specular top line, rim light,
 *  - [blur]      real background blur behind dialogs on Android 12+ (silently ignored elsewhere).
 */
object Glass {

    private fun a(color: Int, alpha: Float): Int =
        (color and 0x00FFFFFF) or ((alpha.coerceIn(0f, 1f) * 255f + 0.5f).toInt() shl 24)

    private fun saturation(color: Int): Float {
        val hsv = FloatArray(3)
        Color.colorToHSV(color, hsv)
        return hsv[1]
    }

    /** The highlight colour: white on light themes, the text colour on dark ones (like umeos `sheen`). */
    fun sheen(t: Themes.T): Int = if (t.light) Color.WHITE else t.text

    /** Colours of the light blobs of a theme. Grey (monochrome) themes get very faint neutral blobs. */
    private fun orbs(t: Themes.T): IntArray {
        val raw = intArrayOf(t.accent, t.op, t.kw, t.fn)
        val alphas = floatArrayOf(0.16f, 0.10f, 0.10f, 0.10f)
        return IntArray(4) { i ->
            val c = raw[i]
            if (saturation(c) < 0.12f) a(t.text, 0.05f) else a(c, alphas[i] * (if (t.light) 1.15f else 1f))
        }
    }

    // ------------------------------------------------------------------ backdrop

    /** Full-screen themed backdrop: vertical gradient header -> panel -> header, plus four soft light blobs. */
    class Backdrop(private val t: Themes.T = Themes.cur) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val orbColors = orbs(t)

        override fun draw(c: Canvas) {
            val b = bounds
            val w = b.width().toFloat()
            val h = b.height().toFloat()
            if (w <= 0f || h <= 0f) return
            val l = b.left.toFloat()
            val tp = b.top.toFloat()

            paint.shader = LinearGradient(
                0f, tp, 0f, tp + h,
                intArrayOf(t.header, t.panel, t.header), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
            )
            c.drawRect(b, paint)

            val centres = arrayOf(
                floatArrayOf(0.05f, 0.10f, 0.85f),
                floatArrayOf(1.00f, 0.38f, 0.80f),
                floatArrayOf(0.15f, 0.78f, 0.85f),
                floatArrayOf(0.95f, 0.98f, 0.75f),
            )
            for (i in 0 until 4) {
                val cx = l + w * centres[i][0]
                val cy = tp + h * centres[i][1]
                val r = w * centres[i][2]
                paint.shader = RadialGradient(cx, cy, r, orbColors[i], Color.TRANSPARENT, Shader.TileMode.CLAMP)
                c.drawCircle(cx, cy, r, paint)
            }
            paint.shader = null
        }

        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(cf: ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.OPAQUE
    }

    // ------------------------------------------------------------------ panel

    /**
     * Frosted translucent panel (umeos `Modifier.glass`): dark tinted base, a soft top-to-bottom sheen,
     * a thin specular highlight along the top edge and a gradient rim.
     *
     * [roundTop] / [roundBottom] let a bar that touches a screen edge keep that side square.
     */
    class Panel(
        private val t: Themes.T = Themes.cur,
        private val radius: Float,
        private val strength: Float = 1f,
        private val roundTop: Boolean = true,
        private val roundBottom: Boolean = true,
        private val tint: Int = t.dialog,
        private val density: Float = 3f,
        private val accentRim: Boolean = false,
        private val roundLeft: Boolean = true,
        private val roundRight: Boolean = true,
        private val fillAlpha: Float? = null,
    ) : Drawable() {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
        private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val path = Path()
        private val rimPath = Path()
        private val rect = RectF()
        private val sheenColor = sheen(t)

        /** top-left, top-right, bottom-right, bottom-left radii (x,y pairs) */
        private fun radii(r: Float): FloatArray {
            val tl = if (roundTop && roundLeft) r else 0f
            val tr = if (roundTop && roundRight) r else 0f
            val br = if (roundBottom && roundRight) r else 0f
            val bl = if (roundBottom && roundLeft) r else 0f
            return floatArrayOf(tl, tl, tr, tr, br, br, bl, bl)
        }

        override fun onBoundsChange(b: android.graphics.Rect) {
            val r = radius
            rect.set(b)
            path.reset()
            path.addRoundRect(rect, radii(r), Path.Direction.CW)

            fill.color = a(tint, fillAlpha ?: (0.34f * strength + 0.22f)) // fillAlpha ~0.96 = overlays that must stay fully readable
            sheenPaint.shader = LinearGradient(
                0f, rect.top, 0f, rect.bottom,
                a(sheenColor, 0.07f * strength), a(sheenColor, 0.015f * strength), Shader.TileMode.CLAMP
            )
            val inset = 18f * density
            if (rect.width() > inset * 2) {
                line.shader = LinearGradient(
                    rect.left + inset, 0f, rect.right - inset, 0f,
                    intArrayOf(Color.TRANSPARENT, a(sheenColor, 0.22f * strength), Color.TRANSPARENT),
                    floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
                )
            } else line.shader = null
            line.strokeWidth = 1.5f * density
            rim.strokeWidth = 1f * density
            val edge = if (accentRim) t.accent else t.text
            rim.shader = LinearGradient(
                rect.left, rect.top, rect.right, rect.bottom,
                intArrayOf(
                    a(edge, if (accentRim) 0.70f else 0.26f),
                    a(edge, if (accentRim) 0.20f else 0.05f),
                    a(edge, if (accentRim) 0.35f else 0.10f)
                ),
                null, Shader.TileMode.CLAMP
            )
        }

        override fun draw(c: Canvas) {
            if (rect.isEmpty) return
            c.drawPath(path, fill)
            c.drawPath(path, sheenPaint)
            if (line.shader != null && roundTop) {
                val y = rect.top + 0.75f * density
                c.drawLine(rect.left + 18f * density, y, rect.right - 18f * density, y, line)
            }
            val half = rim.strokeWidth / 2f
            val inner = RectF(rect.left + half, rect.top + half, rect.right - half, rect.bottom - half)
            val r = (radius - half).coerceAtLeast(0f)
            rimPath.reset()
            rimPath.addRoundRect(inner, radii(r), Path.Direction.CW)
            c.drawPath(rimPath, rim)
        }

        override fun getOutline(outline: Outline) {
            val b = bounds
            val r = radius.toInt()
            // sides that stay square are pushed out of the bounds so only the rounded corners show
            outline.setRoundRect(
                if (roundLeft) b.left else b.left - r,
                if (roundTop) b.top else b.top - r,
                if (roundRight) b.right else b.right + r,
                if (roundBottom) b.bottom else b.bottom + r,
                radius
            )
        }

        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(cf: ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    // ------------------------------------------------------------------ factories

    fun panel(
        radiusDp: Float,
        density: Float,
        strength: Float = 1f,
        roundTop: Boolean = true,
        roundBottom: Boolean = true,
        tint: Int = Themes.cur.dialog,
        accentRim: Boolean = false,
        roundLeft: Boolean = true,
        roundRight: Boolean = true,
        fillAlpha: Float? = null,
    ): Drawable = Panel(Themes.cur, radiusDp * density, strength, roundTop, roundBottom, tint, density, accentRim, roundLeft, roundRight, fillAlpha)

    fun backdrop(): Drawable = Backdrop(Themes.cur)

    /** Soft translucent chip (umeos pill button): faint fill + hairline rim, with a ripple. */
    fun chip(radiusDp: Float, density: Float, active: Boolean = false): Drawable {
        val t = Themes.cur
        val face = GradientDrawable().apply {
            cornerRadius = radiusDp * density
            setColor(a(if (active) t.accent else t.text, if (active) 0.18f else 0.08f))
            setStroke((density + 0.5f).toInt(), a(if (active) t.accent else t.text, if (active) 0.75f else 0.16f))
        }
        val mask = GradientDrawable().apply { cornerRadius = radiusDp * density; setColor(Color.BLACK) }
        return RippleDrawable(ColorStateList.valueOf(a(t.text, 0.16f)), face, mask)
    }

    /** Face-less rounded ripple for rows that sit on a glass panel. */
    fun rowRipple(radiusDp: Float, density: Float): Drawable {
        val mask = GradientDrawable().apply { cornerRadius = radiusDp * density; setColor(Color.BLACK) }
        return RippleDrawable(ColorStateList.valueOf(a(Themes.cur.text, 0.16f)), null, mask)
    }

    /** Solid accent pill (umeos accent button) with a ripple. */
    fun accent(radiusDp: Float, density: Float, color: Int = Themes.cur.folder): Drawable {
        val face = GradientDrawable().apply {
            cornerRadius = radiusDp * density
            setColor(a(color, 0.92f))
        }
        val mask = GradientDrawable().apply { cornerRadius = radiusDp * density; setColor(Color.BLACK) }
        return RippleDrawable(ColorStateList.valueOf(0x33000000), face, mask)
    }

    /** Translucent highlight for a selected list row. */
    fun selectedRow(density: Float): Drawable {
        val t = Themes.cur
        val g = GradientDrawable().apply {
            cornerRadius = 14f * density
            setColor(a(t.accent, 0.20f))
            setStroke(density.toInt().coerceAtLeast(1), a(t.accent, 0.38f))
        }
        val i = (4f * density).toInt()
        return android.graphics.drawable.InsetDrawable(g, i, (1f * density).toInt(), i, (1f * density).toInt())
    }

    // ------------------------------------------------------------------ blur

    /**
     * Frosted-glass blur of the whole screen behind a dialog / sheet (Android 12+ and only where the device
     * allows cross-window blur). Everything behind the translucent panel is blurred, so the panel reads as
     * frosted glass. On older systems this does nothing and the translucent panel is used as it is.
     */
    fun blur(window: Window?, radiusDp: Int = 22) {
        if (window == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        try {
            window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            val lp = window.attributes
            lp.blurBehindRadius = (radiusDp * window.context.resources.displayMetrics.density).toInt()
            window.attributes = lp
        } catch (_: Throwable) {
        }
    }
}

/** Wrapping row layout (chips that flow onto the next line), used for the theme pills in the sidebar. */
class FlowLayout(ctx: Context, private val hGap: Int, private val vGap: Int) : ViewGroup(ctx) {
    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val maxW = MeasureSpec.getSize(wSpec) - paddingLeft - paddingRight
        var x = 0
        var y = 0
        var rowH = 0
        var used = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c.visibility == View.GONE) continue
            c.measure(MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            val w = c.measuredWidth
            val h = c.measuredHeight
            if (x > 0 && x + w > maxW) { x = 0; y += rowH + vGap; rowH = 0 }
            x += w + hGap
            rowH = maxOf(rowH, h)
            used = maxOf(used, x - hGap)
        }
        setMeasuredDimension(
            resolveSize(used + paddingLeft + paddingRight, wSpec),
            resolveSize(y + rowH + paddingTop + paddingBottom, hSpec)
        )
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val maxW = r - l - paddingLeft - paddingRight
        var x = 0
        var y = 0
        var rowH = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c.visibility == View.GONE) continue
            val w = c.measuredWidth
            val h = c.measuredHeight
            if (x > 0 && x + w > maxW) { x = 0; y += rowH + vGap; rowH = 0 }
            c.layout(paddingLeft + x, paddingTop + y, paddingLeft + x + w, paddingTop + y + h)
            x += w + hGap
            rowH = maxOf(rowH, h)
        }
    }
}
