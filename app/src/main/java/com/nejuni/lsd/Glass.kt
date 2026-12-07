package com.nejuni.lsd

import android.os.Build
import android.view.WindowManager
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider

/** Liquid-glass design tokens, adapting dynamically to Pure Liquid and every palette in [Themes]. */
object Glass {
    val card = RoundedCornerShape(22.dp)
    val small = RoundedCornerShape(14.dp)
    val bar = RoundedCornerShape(28.dp)
    val pill = RoundedCornerShape(50)

    val edge: Brush
        get() = if (G.palette.isPureLiquid) {
            if (G.palette.light) {
                Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.85f), Color.Black.copy(alpha = 0.08f))
                )
            } else {
                Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.34f), Color.White.copy(alpha = 0.06f), Color.White.copy(alpha = 0.14f))
                )
            }
        } else {
            Brush.verticalGradient(
                listOf(G.fg.copy(alpha = 0.28f), G.fg.copy(alpha = 0.05f), G.fg.copy(alpha = 0.12f))
            )
        }

    val border: BorderStroke get() = BorderStroke(0.85.dp, edge)
}

fun Modifier.glass(
    shape: Shape = Glass.card,
    tint: Color = G.bg1,
    strength: Float = 1f
): Modifier = glassScaled(shape, tint, strength * G.glassLevel)

private fun Modifier.glassScaled(shape: Shape, tint: Color, strength: Float): Modifier {
    val pure = G.palette.isPureLiquid
    val light = G.palette.light
    val fillAlpha = when {
        pure && light -> (0.72f * strength).coerceIn(0.18f, 0.94f)
        pure -> (0.58f * strength).coerceIn(0.14f, 0.92f)
        else -> (0.36f * strength).coerceIn(0.08f, 0.92f)
    }
    val topSheenAlpha = when {
        pure && light -> (0.38f * strength).coerceIn(0f, 0.6f)
        pure -> (0.10f * strength).coerceIn(0f, 0.25f)
        else -> (0.08f * strength).coerceIn(0f, 0.25f)
    }
    val rimGlowAlpha = when {
        pure && light -> (0.65f * strength).coerceIn(0f, 0.85f)
        pure -> (0.34f * strength).coerceIn(0f, 0.55f)
        else -> (0.24f * strength).coerceIn(0f, 0.45f)
    }
    val resolvedTint = if (pure && !light && tint == G.bg1) Color(0xFF1C1C1E) else tint

    return this
        .clip(shape)
        .background(resolvedTint.copy(alpha = fillAlpha))
        .background(
            Brush.verticalGradient(
                listOf(
                    G.sheen.copy(alpha = topSheenAlpha),
                    Color.Transparent
                )
            )
        )
        .drawBehind {
            val inset = 16.dp.toPx()
            if (size.width > inset * 2 && rimGlowAlpha > 0.01f) {
                drawLine(
                    brush = Brush.horizontalGradient(
                        listOf(Color.Transparent, G.sheen.copy(alpha = rimGlowAlpha), Color.Transparent),
                        startX = inset,
                        endX = size.width - inset
                    ),
                    start = Offset(inset, 0.75.dp.toPx()),
                    end = Offset(size.width - inset, 0.75.dp.toPx()),
                    strokeWidth = 1.25.dp.toPx()
                )
            }
        }
        .border(0.85.dp, Glass.edge, shape)
}

/** Full-screen backdrop adapted to the active theme, skipping radial glow orbs when blur/FX are disabled. */
@Composable
fun GlassBackdrop(content: @Composable BoxScope.() -> Unit) {
    val palette = G.palette
    val drawOrbs = G.allowBlur && !G.lowRamMode
    val bgBrush = remember(palette.id) {
        if (palette.isPureLiquid) Brush.verticalGradient(listOf(palette.bg0H, palette.bg0))
        else Brush.verticalGradient(listOf(palette.bg0H, palette.bg0, palette.bg0H))
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(bgBrush)
            .then(
                if (drawOrbs) {
                    Modifier.drawBehind {
                        val w = size.width
                        val h = size.height
                        if (palette.isPureLiquid) {
                            val softHighlight = if (palette.light) Color.White.copy(alpha = 0.65f) else Color(0xFF1D2432).copy(alpha = 0.22f)
                            val subtleBlue = palette.blue.copy(alpha = if (palette.light) 0.05f else 0.06f)
                            drawCircle(
                                brush = Brush.radialGradient(listOf(softHighlight, Color.Transparent), center = Offset(w * 0.22f, h * 0.14f), radius = w * 0.78f),
                                radius = w * 0.78f,
                                center = Offset(w * 0.22f, h * 0.14f)
                            )
                            drawCircle(
                                brush = Brush.radialGradient(listOf(subtleBlue, Color.Transparent), center = Offset(w * 0.85f, h * 0.82f), radius = w * 0.72f),
                                radius = w * 0.72f,
                                center = Offset(w * 0.85f, h * 0.82f)
                            )
                        } else {
                            val orbs = listOf(
                                Triple(palette.yellow.copy(alpha = 0.14f), Offset(w * 0.05f, h * 0.10f), w * 0.85f),
                                Triple(palette.aqua.copy(alpha = 0.09f), Offset(w * 1.00f, h * 0.38f), w * 0.80f),
                                Triple(palette.purple.copy(alpha = 0.09f), Offset(w * 0.15f, h * 0.78f), w * 0.85f),
                                Triple(palette.blue.copy(alpha = 0.09f), Offset(w * 0.95f, h * 0.98f), w * 0.75f)
                            )
                            for ((color, center, radius) in orbs) {
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        listOf(color, Color.Transparent), center = center, radius = radius
                                    ),
                                    radius = radius,
                                    center = center
                                )
                            }
                        }
                    }
                } else Modifier
            ),
        content = content
    )
}

@Composable
fun glassFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedTextColor = G.fg,
    unfocusedTextColor = G.fg,
    focusedContainerColor = if (G.palette.isPureLiquid) G.bg1.copy(alpha = 0.85f) else G.fg.copy(alpha = 0.08f),
    unfocusedContainerColor = if (G.palette.isPureLiquid) G.bg1.copy(alpha = 0.65f) else G.fg.copy(alpha = 0.05f),
    focusedBorderColor = G.yellow.copy(alpha = 0.90f),
    unfocusedBorderColor = G.fg.copy(alpha = 0.16f),
    focusedLabelColor = G.yellow,
    unfocusedLabelColor = G.fg4,
    focusedPlaceholderColor = G.gray,
    unfocusedPlaceholderColor = G.gray,
    cursorColor = G.yellow,
    focusedLeadingIconColor = G.yellow,
    unfocusedLeadingIconColor = G.fg4,
    focusedTrailingIconColor = G.fg,
    unfocusedTrailingIconColor = G.fg4
)

@Composable
private fun DialogWindowGlass(autoKeyboard: Boolean = false) {
    val view = LocalView.current
    val blurEnabled = G.allowBlur
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        window.setDimAmount(if (blurEnabled) 0.68f else 0.76f)
        if (autoKeyboard) {
            @Suppress("DEPRECATION")
            window.setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or
                    WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (blurEnabled) {
                window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                val attrs = window.attributes
                attrs.blurBehindRadius = 32
                window.attributes = attrs
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                val attrs = window.attributes
                attrs.blurBehindRadius = 0
                window.attributes = attrs
            }
        }
    }
}

@Composable
fun GlassDialog(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    properties: DialogProperties = DialogProperties(),
    autoKeyboard: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    Dialog(onDismissRequest = onDismissRequest, properties = properties) {
        DialogWindowGlass(autoKeyboard = autoKeyboard)
        val baseColor = if (G.palette.isPureLiquid) {
            if (G.palette.light) Color(0xFFFFFFFF).copy(alpha = 0.96f) else Color(0xFF1C1C1E).copy(alpha = 0.96f)
        } else {
            G.bg0H.copy(alpha = 0.94f)
        }
        Column(
            modifier.fillMaxWidth()
                .clip(RoundedCornerShape(26.dp))
                .background(baseColor)
                .glass(RoundedCornerShape(26.dp), tint = G.bg1, strength = 1.15f)
                .padding(20.dp),
            content = content
        )
    }
}

@Composable
fun GlassPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = G.fg,
    tint: Color = color,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    height: Dp = 40.dp
) {
    val palette = G.palette
    val isDark = !palette.light
    val isAccentTinted = tint == color && color != G.fg
    val baseFill = when {
        isAccentTinted -> palette.bg2.copy(alpha = if (isDark) 0.78f else 0.90f)
        palette.isPureLiquid -> tint.copy(alpha = if (isDark) 0.84f else 0.92f)
        else -> tint.copy(alpha = 0.72f)
    }
    val tintWash = if (isAccentTinted) {
        G.pillBg(tint, active = enabled, enabled = enabled)
    } else Color.Transparent
    val borderBrush = Brush.verticalGradient(
        if (isAccentTinted) {
            val edge = G.pillBorder(tint, active = enabled, enabled = enabled)
            listOf(edge, edge.copy(alpha = edge.alpha * 0.55f))
        } else {
            listOf(
                palette.sheen.copy(alpha = if (isDark) 0.28f else 0.75f),
                palette.fg.copy(alpha = 0.14f)
            )
        }
    )
    val content = if (!enabled) {
        G.pillText(color, active = false, enabled = false)
    } else if (isAccentTinted) {
        G.pillText(color, active = true, enabled = true)
    } else {
        color
    }
    Row(
        modifier.height(height)
            .liquidPressScale(enabled = enabled)
            .clip(Glass.pill)
            .background(baseFill)
            .background(tintWash)
            .background(Brush.verticalGradient(listOf(palette.sheen.copy(alpha = if (isDark) 0.07f else 0.26f), Color.Transparent)))
            .border(0.9.dp, borderBrush, Glass.pill)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = if (icon != null) 14.dp else 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (icon != null) {
            Icon(icon, null, tint = content, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, color = content, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
fun GlassAlert(
    title: String,
    message: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dismissText: String = "Cancel",
    destructive: Boolean = false,
    confirmEnabled: Boolean = true
) {
    GlassDialog(onDismissRequest = onDismiss) {
        Text(title, color = G.fg, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(10.dp))
        Text(message, color = G.fg.copy(alpha = 0.82f), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(22.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
            if (dismissText.isNotBlank()) {
                GlassPillButton(dismissText, onDismiss, color = G.fg, tint = G.bg3)
            }
            GlassPillButton(
                confirmText, onConfirm,
                color = if (destructive) G.red else G.yellow,
                enabled = confirmEnabled
            )
        }
    }
}

@Composable
internal fun SheetRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    tint: Color = G.yellow,
    onClick: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().clip(Glass.small).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(38.dp)
                .clip(Glass.pill)
                .background(G.badgeBg(tint))
                .border(0.85.dp, G.pillBorder(tint, active = true), Glass.pill),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, tint = G.pillText(tint, active = true), modifier = Modifier.size(19.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, color = G.fg, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, color = G.fg4, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
fun LiquidProgress(fraction: Float, indeterminate: Boolean, modifier: Modifier = Modifier) {
    val animated by animateFloatAsState(
        targetValue = fraction.coerceIn(0f, 1f),
        animationSpec = if (G.animTransitions) tween(260) else snap(),
        label = "progress"
    )
    val transition = rememberInfiniteTransition(label = "liquid")
    val phase by transition.animateFloat(
        0f, 1f, infiniteRepeatable(tween(if (G.animTransitions) 1500 else 3000, easing = LinearEasing), RepeatMode.Restart), label = "phase"
    )
    Box(
        modifier.height(10.dp).clip(Glass.pill)
            .background(G.bg0H.copy(alpha = 0.28f))
            .border(0.8.dp, Glass.edge, Glass.pill)
            .drawBehind {
                val w = size.width
                val h = size.height
                val fillW = if (indeterminate) w * 0.35f else w * animated
                val start = if (indeterminate) (w + fillW) * phase - fillW else 0f
                val x0 = start.coerceAtLeast(0f)
                val x1 = (start + fillW).coerceAtMost(w)
                if (x1 - x0 > 1f) {
                    val corner = CornerRadius(h / 2f)
                    drawRoundRect(
                        color = G.yellow.copy(alpha = 0.78f),
                        topLeft = Offset(x0, 0f), size = Size(x1 - x0, h), cornerRadius = corner
                    )
                    if (G.animTransitions) {
                        val sx = x0 + (x1 - x0) * phase
                        drawRoundRect(
                            brush = Brush.horizontalGradient(
                                listOf(Color.Transparent, Color.White.copy(alpha = 0.35f), Color.Transparent),
                                startX = sx - h * 2f, endX = sx + h * 2f
                            ),
                            topLeft = Offset(x0, 0f), size = Size(x1 - x0, h), cornerRadius = corner
                        )
                    }
                }
            }
    )
}
