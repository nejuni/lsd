package com.nejuni.lsd

import android.graphics.RuntimeShader
import android.os.Build
import android.os.SystemClock
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.tanh

@Composable
internal fun Modifier.liquidPressScale(
    enabled: Boolean = true,
    target: Float = 0.94f
): Modifier {
    if (!enabled || !G.allowTouchBounce) return this
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pressed) target else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "liquidPressScale"
    )
    return this
        .pointerInput(Unit) {
            try {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Final)
                        pressed = when (event.type) {
                            PointerEventType.Release,
                            PointerEventType.Exit -> false
                            else -> event.changes.any { it.pressed && !it.isConsumed }
                        }
                    }
                }
            } finally {
                pressed = false
            }
        }
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
}

private val SWITCH_TRACK_WIDTH = 60.dp
private val SWITCH_TRACK_HEIGHT = 28.dp
private val SWITCH_THUMB_INSET = 2.5.dp
private val SWITCH_THUMB_REST_W = 35.dp
private val SWITCH_THUMB_REST_H = 23.dp
private val SWITCH_REST_TRAVEL_HALF = 10.dp
private val SWITCH_LIQUID_TRAVEL_HALF = 11.dp
private val SWITCH_LIQUID_EXPANDED_W = 50.dp
private val SWITCH_LIQUID_EXPANDED_H = 40.dp
private val SWITCH_CANVAS_PAD = 20.dp

private const val LIQUID_SWITCH_AGSL = """
    uniform float2 trackCenter;
    uniform float2 trackHalfSize;
    uniform float2 lensCenter;
    uniform float2 lensHalfSize;
    uniform float4 trackColor;
    uniform float4 glassVoidColor;
    uniform float lensProgress;
    uniform float isDark;

    float sdCapsule(float2 p, float2 halfSize) {
        float r = min(halfSize.x, halfSize.y);
        float2 b = max(halfSize - float2(r), float2(0.0));
        float2 q = abs(p) - b;
        return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
    }

    float2 capsuleNormal(float2 p, float2 halfSize) {
        float e = 0.75;
        float dx = sdCapsule(p + float2(e, 0.0), halfSize) - sdCapsule(p - float2(e, 0.0), halfSize);
        float dy = sdCapsule(p + float2(0.0, e), halfSize) - sdCapsule(p - float2(0.0, e), halfSize);
        float2 g = float2(dx, dy);
        float len = length(g);
        return len > 0.0001 ? (g / len) : float2(0.0, -1.0);
    }

    float3 sampleTrackScene(float2 pos, float edgeSoftness) {
        float s = max(edgeSoftness, 0.001);
        float dTrack = sdCapsule(pos - trackCenter, trackHalfSize);
        float outside = smoothstep(-s, s, dTrack);
        return mix(trackColor.rgb, glassVoidColor.rgb, outside);
    }

    half4 main(float2 fragCoord) {
        float aa = 1.15;
        float R = max(lensHalfSize.y, 1.0);

        float dTrackBase = sdCapsule(fragCoord - trackCenter, trackHalfSize);
        float trackAlpha = 1.0 - smoothstep(-aa, aa, dTrackBase);

        float2 lp = fragCoord - lensCenter;
        float dLens = sdCapsule(lp, lensHalfSize);
        float lensAlpha = 1.0 - smoothstep(-aa, aa, dLens);

        float shadowAlpha = (1.0 - smoothstep(0.0, R * 0.26, max(dLens, 0.0)))
            * (isDark > 0.5 ? 0.30 : 0.16) * lensProgress;

        float baseAlpha = clamp(trackAlpha + shadowAlpha * (1.0 - trackAlpha), 0.0, 1.0);
        float3 basePremul = trackColor.rgb * trackAlpha * (1.0 - shadowAlpha);

        if (lensAlpha <= 0.001) {
            return half4(basePremul, baseAlpha);
        }

        float t = clamp(-dLens / R, 0.0, 1.0);
        float2 n = capsuleNormal(lp, lensHalfSize);

        float rimCurve = pow(max(1.0 - t / 0.23, 0.0), 2.05);
        float bodyPhase = clamp((t - 0.10) / 0.68, 0.0, 1.0);
        float bodyPush = sin(bodyPhase * 3.14159265) * 0.165;

        float dispR = (bodyPush - rimCurve * 0.68) * R * lensProgress;
        float dispG = (bodyPush - rimCurve * 0.55) * R * lensProgress;
        float dispB = (bodyPush - rimCurve * 0.42) * R * lensProgress;

        float softness = R * mix(0.028, 0.085, 1.0 - smoothstep(0.0, 0.58, t));

        float rCh = sampleTrackScene(fragCoord + n * dispR, softness).r;
        float gCh = sampleTrackScene(fragCoord + n * dispG, softness).g;
        float bCh = sampleTrackScene(fragCoord + n * dispB, softness).b;
        float3 glassRgb = float3(rCh, gCh, bCh);

        float luma = dot(glassRgb, float3(0.299, 0.587, 0.114));
        float3 boosted = mix(float3(luma), glassRgb, 1.0 + 0.55 * rimCurve * lensProgress);
        glassRgb = clamp(boosted, 0.0, 1.0);

        float edgeSheen = (1.0 - smoothstep(0.0, 0.11, t)) * (0.06 + 0.10 * abs(n.y)) * lensProgress;
        float3 sheenTint = isDark > 0.5 ? float3(0.75, 0.88, 1.0) : float3(1.0, 1.0, 1.0);
        glassRgb = clamp(glassRgb + sheenTint * edgeSheen, 0.0, 1.0);

        float meniscusDepth = (1.0 - smoothstep(0.0, 0.18, t)) * (1.0 - smoothstep(0.0, 0.05, t)) * 0.06 * lensProgress;
        glassRgb *= (1.0 - meniscusDepth);

        float whiteAlpha = clamp(1.0 - (lensProgress - 0.05) / 0.67, 0.0, 1.0);
        float3 thumbRgb = mix(glassRgb, float3(1.0, 1.0, 1.0), whiteAlpha);

        float3 outRgb = mix(basePremul, thumbRgb, lensAlpha);
        float outAlpha = max(baseAlpha, lensAlpha);
        return half4(outRgb, outAlpha);
    }
"""

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun updateSwitchShaderUniforms(
    shader: RuntimeShader,
    trackCenterX: Float,
    trackCenterY: Float,
    trackHalfW: Float,
    trackHalfH: Float,
    lensCenterX: Float,
    lensCenterY: Float,
    lensHalfW: Float,
    lensHalfH: Float,
    trackColor: Color,
    glassVoidColor: Color,
    lensProgress: Float,
    isDark: Boolean
) {
    shader.setFloatUniform("trackCenter", trackCenterX, trackCenterY)
    shader.setFloatUniform("trackHalfSize", trackHalfW, trackHalfH)
    shader.setFloatUniform("lensCenter", lensCenterX, lensCenterY)
    shader.setFloatUniform("lensHalfSize", lensHalfW, lensHalfH)
    shader.setFloatUniform("trackColor", trackColor.red, trackColor.green, trackColor.blue, trackColor.alpha)
    shader.setFloatUniform("glassVoidColor", glassVoidColor.red, glassVoidColor.green, glassVoidColor.blue, glassVoidColor.alpha)
    shader.setFloatUniform("lensProgress", lensProgress)
    shader.setFloatUniform("isDark", if (isDark) 1f else 0f)
}

private fun lerpSwitchFloat(start: Float, stop: Float, fraction: Float): Float =
    start + (stop - start) * fraction

private fun computeSwitchTrackFraction(fraction: Float): Float {
    val clamped = fraction.coerceIn(0f, 1f)
    return ((clamped - 0.2f) / 0.6f).coerceIn(0f, 1f)
}

@Composable
fun LiquidSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    surfaceColor: Color = G.bg1
) {
    val palette = G.palette
    val isDark = !palette.light
    val onColor = palette.switchOnTrack
    val offColor = palette.switchOffTrack

    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val layoutSign = if (isRtl) -1f else 1f
    val scope = rememberCoroutineScope()

    val thumbSpring = remember { spring<Float>(dampingRatio = 0.75f, stiffness = 650f) }
    val lensSpring = remember { spring<Float>(dampingRatio = 0.68f, stiffness = 500f) }
    val stretchSpring = remember { spring<Float>(dampingRatio = 0.64f, stiffness = 420f) }

    val fractionAnim = remember { Animatable(if (checked) 1f else 0f) }
    val overshootAnim = remember { Animatable(0f) }

    var isPressed by remember { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    var tapPulseActive by remember { mutableStateOf(false) }
    var tapPulseJob by remember { mutableStateOf<Job?>(null) }
    var pendingTargetChecked by remember { mutableStateOf<Boolean?>(null) }
    var velocityStretchTarget by remember { mutableFloatStateOf(0f) }
    var lastDragUptimeMs by remember { mutableLongStateOf(0L) }

    val currentChecked by rememberUpdatedState(checked)
    val currentEnabled by rememberUpdatedState(enabled)
    val currentOnCheckedChange by rememberUpdatedState(onCheckedChange)
    val isDarkState = rememberUpdatedState(isDark)
    val enabledState = rememberUpdatedState(enabled)
    val onColorState = rememberUpdatedState(onColor)
    val offColorState = rememberUpdatedState(offColor)
    val surfaceColorState = rememberUpdatedState(surfaceColor)
    val isRtlState = rememberUpdatedState(isRtl)

    val agslShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { RuntimeShader(LIQUID_SWITCH_AGSL) }.getOrNull()
        } else null
    }
    val agslBrush = remember(agslShader) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && agslShader != null) {
            ShaderBrush(agslShader)
        } else null
    }

    LaunchedEffect(checked, isDragging, G.animSwitch) {
        if (!isDragging) {
            if (!G.animSwitch) {
                pendingTargetChecked = null
                fractionAnim.snapTo(if (checked) 1f else 0f)
            } else {
                if (pendingTargetChecked != null && pendingTargetChecked != checked) {
                    delay(48L)
                }
                pendingTargetChecked = null
                fractionAnim.animateTo(if (checked) 1f else 0f, animationSpec = thumbSpring)
            }
        }
    }

    LaunchedEffect(isDragging, G.animSwitch) {
        if (!isDragging) {
            velocityStretchTarget = 0f
            if (!G.animSwitch) overshootAnim.snapTo(0f) else overshootAnim.animateTo(0f, stretchSpring)
            return@LaunchedEffect
        }
        while (isDragging) {
            delay(16L)
            if (SystemClock.uptimeMillis() - lastDragUptimeMs > 28L && abs(velocityStretchTarget) > 0.02f) {
                velocityStretchTarget *= 0.70f
                if (abs(velocityStretchTarget) <= 0.02f) velocityStretchTarget = 0f
            }
        }
    }

    val useLens = G.animSwitch && G.allowBlur && G.glassLevel > 0.05f
    val lensProgressState = animateFloatAsState(
        targetValue = if (useLens && (isPressed || isDragging || tapPulseActive) && enabled) 1f else 0f,
        animationSpec = if (useLens) lensSpring else snap(),
        label = "liquidSwitchLens"
    )
    val stretchState = animateFloatAsState(
        targetValue = if (G.animSwitch && enabled) velocityStretchTarget else 0f,
        animationSpec = if (G.animSwitch) stretchSpring else snap(),
        label = "liquidSwitchStretch"
    )

    val trackWPx = with(density) { SWITCH_TRACK_WIDTH.toPx() }
    val trackHPx = with(density) { SWITCH_TRACK_HEIGHT.toPx() }
    val padPx = with(density) { SWITCH_CANVAS_PAD.toPx() }
    val insetPx = with(density) { SWITCH_THUMB_INSET.toPx() }
    val restWPx = with(density) { SWITCH_THUMB_REST_W.toPx() }
    val restHPx = with(density) { SWITCH_THUMB_REST_H.toPx() }
    val restTravelHalfPx = with(density) { SWITCH_REST_TRAVEL_HALF.toPx() }
    val liquidTravelHalfPx = with(density) { SWITCH_LIQUID_TRAVEL_HALF.toPx() }
    val liquidExpandedWPx = with(density) { SWITCH_LIQUID_EXPANDED_W.toPx() }
    val liquidExpandedHPx = with(density) { SWITCH_LIQUID_EXPANDED_H.toPx() }
    val travelPx = (restTravelHalfPx * 2f).coerceAtLeast(1f)
    val maxOvershootPx = with(density) { 3.5.dp.toPx() }

    Box(
        modifier = modifier
            .size(width = SWITCH_TRACK_WIDTH, height = SWITCH_TRACK_HEIGHT)
            .graphicsLayer { clip = false }
            .semantics(mergeDescendants = true) {
                role = Role.Switch
                toggleableState = if (checked) ToggleableState.On else ToggleableState.Off
            }
            .pointerInput(enabled, travelPx, isRtl) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = true)
                    isPressed = true
                    val downPos = down.position
                    val startFraction = fractionAnim.value
                    var hasDragged = false
                    var cancelled = false
                    var lastEventUptimeMs = SystemClock.uptimeMillis()
                    lastDragUptimeMs = lastEventUptimeMs
                    val dragThreshold = viewConfiguration.touchSlop * 0.45f

                    try {
                        var lastUpChange: androidx.compose.ui.input.pointer.PointerInputChange? = null
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                            if (change == null || !change.pressed) {
                                lastUpChange = change
                                break
                            }
                            if (change.isConsumed) {
                                cancelled = true
                                break
                            }

                            val totalDx = change.position.x - downPos.x
                            val totalDy = change.position.y - downPos.y

                            if (!hasDragged) {
                                if (abs(totalDy) > viewConfiguration.touchSlop && abs(totalDy) > abs(totalDx) * 1.15f) {
                                    cancelled = true
                                    break
                                }
                                if (abs(totalDx) > dragThreshold) {
                                    hasDragged = true
                                    isDragging = true
                                }
                            }

                            if (hasDragged) {
                                change.consume()
                                val stepDx = (change.position.x - change.previousPosition.x) * layoutSign
                                val signedTotalDx = totalDx * layoutSign
                                val now = SystemClock.uptimeMillis()
                                val dtMs = (now - lastEventUptimeMs).coerceAtLeast(1L)
                                val instantVx = stepDx / (dtMs / 1000f)
                                velocityStretchTarget = (instantVx / 1100f).coerceIn(-0.9f, 0.9f)
                                lastEventUptimeMs = now
                                lastDragUptimeMs = now

                                val rawFraction = startFraction + signedTotalDx / travelPx
                                val prevFraction = fractionAnim.value
                                val clampedFraction = rawFraction.coerceIn(0f, 1f)
                                val excess = when {
                                    rawFraction < 0f -> rawFraction
                                    rawFraction > 1f -> rawFraction - 1f
                                    else -> 0f
                                }
                                val rubberOvershoot = if (excess != 0f) tanh((excess * 2.2f).toDouble()).toFloat() else 0f

                                if ((prevFraction < 0.5f && clampedFraction >= 0.5f) || (prevFraction >= 0.5f && clampedFraction < 0.5f)) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                    fractionAnim.snapTo(clampedFraction)
                                    overshootAnim.snapTo(rubberOvershoot)
                                }
                            }
                        }

                        if (!cancelled && currentEnabled) {
                            lastUpChange?.consume()
                            if (!hasDragged) {
                                val targetChecked = !currentChecked
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                pendingTargetChecked = targetChecked
                                currentOnCheckedChange(targetChecked)
                                if (G.animSwitch && G.allowBlur && G.glassLevel > 0.1f) {
                                    tapPulseJob?.cancel()
                                    tapPulseActive = true
                                    tapPulseJob = scope.launch {
                                        delay(240L)
                                        tapPulseActive = false
                                    }
                                }
                                scope.launch {
                                    if (!G.animSwitch) fractionAnim.snapTo(if (targetChecked) 1f else 0f)
                                    else fractionAnim.animateTo(if (targetChecked) 1f else 0f, animationSpec = thumbSpring)
                                }
                            } else {
                                val finalChecked = fractionAnim.value >= 0.5f
                                pendingTargetChecked = finalChecked
                                if (finalChecked != currentChecked) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    currentOnCheckedChange(finalChecked)
                                }
                                scope.launch {
                                    if (!G.animSwitch) fractionAnim.snapTo(if (finalChecked) 1f else 0f)
                                    else fractionAnim.animateTo(if (finalChecked) 1f else 0f, animationSpec = thumbSpring)
                                }
                            }
                        } else if (hasDragged) {
                            scope.launch {
                                if (!G.animSwitch) fractionAnim.snapTo(if (currentChecked) 1f else 0f)
                                else fractionAnim.animateTo(if (currentChecked) 1f else 0f, animationSpec = thumbSpring)
                            }
                        }
                    } finally {
                        isDragging = false
                        isPressed = false
                        velocityStretchTarget = 0f
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .layout { measurable, _ ->
                    val w = trackWPx.roundToInt().coerceAtLeast(1)
                    val h = trackHPx.roundToInt().coerceAtLeast(1)
                    val pad = padPx.roundToInt()
                    val placeable = measurable.measure(Constraints.fixed(w + pad * 2, h + pad * 2))
                    layout(w, h) { placeable.place(-pad, -pad) }
                }
                .graphicsLayer {
                    clip = false
                    alpha = if (enabledState.value) 1f else 0.48f
                }
        ) {
            val dark = isDarkState.value
            val rtl = isRtlState.value
            val lp = if (G.animSwitch && G.allowBlur && G.glassLevel > 0.05f) lensProgressState.value.coerceIn(0f, 1f) else 0f
            val liveThumbFraction = computeSwitchTrackFraction(fractionAnim.value)
            val visualFrac = if (rtl) (1f - liveThumbFraction) else liveThumbFraction

            val trackColor = lerp(offColorState.value, onColorState.value, liveThumbFraction)
            val backdropColor = surfaceColorState.value
            val trackCenterX = padPx + trackWPx * 0.5f
            val trackCenterY = padPx + trackHPx * 0.5f
            val overshootPx = overshootAnim.value * maxOvershootPx * (if (rtl) -1f else 1f)
            val elasticStretch = (abs(stretchState.value) * 0.08f + abs(overshootAnim.value) * 0.10f).coerceIn(0f, 0.18f)

            if (lp > 0.001f && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && agslShader != null && agslBrush != null) {
                val signedVisual = visualFrac * 2f - 1f
                val travelHalf = lerpSwitchFloat(restTravelHalfPx, liquidTravelHalfPx, lp)
                val lensCenterX = trackCenterX + signedVisual * travelHalf + overshootPx
                val lensW = lerpSwitchFloat(restWPx, liquidExpandedWPx, lp) * (1f + elasticStretch * 0.55f)
                val lensH = lerpSwitchFloat(restHPx, liquidExpandedHPx, lp) * (1f - elasticStretch * 0.25f)

                updateSwitchShaderUniforms(
                    shader = agslShader,
                    trackCenterX = trackCenterX,
                    trackCenterY = trackCenterY,
                    trackHalfW = trackWPx * 0.5f,
                    trackHalfH = trackHPx * 0.5f,
                    lensCenterX = lensCenterX,
                    lensCenterY = trackCenterY,
                    lensHalfW = lensW * 0.5f,
                    lensHalfH = lensH * 0.5f,
                    trackColor = trackColor,
                    glassVoidColor = backdropColor,
                    lensProgress = lp,
                    isDark = dark
                )
                drawRect(brush = agslBrush)
                return@Canvas
            }

            drawSwitchTrack(padPx, padPx, trackWPx, trackHPx, trackColor, dark)

            if (lp <= 0.001f) {
                val restCenterX = padPx + insetPx + restWPx * 0.5f + travelPx * visualFrac
                drawOpaqueWhiteThumb(restCenterX, trackCenterY, restWPx, restHPx)
                return@Canvas
            }

            val thumbCenterX = padPx + insetPx + restWPx * 0.5f + travelPx * visualFrac + overshootPx
            val glassW = lerpSwitchFloat(restWPx, liquidExpandedWPx, lp) * (1f + elasticStretch)
            val glassH = lerpSwitchFloat(restHPx, liquidExpandedHPx, lp) * (1f - elasticStretch * 0.35f)
            drawFallbackLiquidThumb(thumbCenterX, trackCenterY, glassW, glassH, lp, trackColor, backdropColor, dark)
        }
    }
}

private fun DrawScope.drawSwitchTrack(
    left: Float,
    top: Float,
    width: Float,
    height: Float,
    trackColor: Color,
    isDark: Boolean
) {
    val corner = CornerRadius(height * 0.5f, height * 0.5f)
    drawRoundRect(trackColor, Offset(left, top), Size(width, height), corner)
    drawRoundRect(
        brush = Brush.verticalGradient(
            listOf(
                Color.Black.copy(alpha = if (isDark) 0.14f else 0.05f),
                Color.Transparent,
                Color.White.copy(alpha = if (isDark) 0.08f else 0.25f)
            ),
            startY = top,
            endY = top + height
        ),
        topLeft = Offset(left, top),
        size = Size(width, height),
        cornerRadius = corner
    )
}

private fun DrawScope.drawOpaqueWhiteThumb(centerX: Float, centerY: Float, width: Float, height: Float) {
    val left = centerX - width * 0.5f
    val top = centerY - height * 0.5f
    val radius = minOf(width, height) * 0.5f
    val corner = CornerRadius(radius, radius)
    drawRoundRect(Color.Black.copy(alpha = 0.18f), Offset(left, top + 1.5.dp.toPx()), Size(width, height), corner)
    drawRoundRect(Color.White, Offset(left, top), Size(width, height), corner)
}

private fun DrawScope.drawFallbackLiquidThumb(
    centerX: Float,
    centerY: Float,
    width: Float,
    height: Float,
    lensProgress: Float,
    trackColor: Color,
    backdropColor: Color,
    isDark: Boolean
) {
    val left = centerX - width * 0.5f
    val top = centerY - height * 0.5f
    val radius = minOf(width, height) * 0.5f
    val corner = CornerRadius(radius, radius)
    val whiteAlpha = (1f - ((lensProgress - 0.05f) / 0.67f).coerceIn(0f, 1f))

    drawRoundRect(Color.Black.copy(alpha = 0.22f * lensProgress), Offset(left, top + 2.5.dp.toPx()), Size(width, height), corner)
    drawRoundRect(
        brush = Brush.radialGradient(
            colorStops = arrayOf(
                0.00f to Color.Transparent,
                0.56f to Color.Transparent,
                0.80f to backdropColor.copy(alpha = (if (isDark) 0.72f else 0.28f) * lensProgress),
                0.95f to trackColor.copy(alpha = 0.52f * lensProgress),
                1.00f to Color.White.copy(alpha = 0.42f * lensProgress)
            ),
            center = Offset(centerX, centerY),
            radius = maxOf(width, height) * 0.52f
        ),
        topLeft = Offset(left, top),
        size = Size(width, height),
        cornerRadius = corner
    )
    if (whiteAlpha > 0.005f) {
        drawRoundRect(Color.White.copy(alpha = whiteAlpha), Offset(left, top), Size(width, height), corner)
    }
    val strokePx = 1.25.dp.toPx()
    drawRoundRect(
        brush = Brush.linearGradient(
            colorStops = arrayOf(
                0.00f to Color.White.copy(alpha = 0.80f * lensProgress),
                0.35f to Color.White.copy(alpha = 0.14f * lensProgress),
                0.70f to Color.White.copy(alpha = 0.12f * lensProgress),
                1.00f to Color.White.copy(alpha = 0.50f * lensProgress)
            ),
            start = Offset(left, top),
            end = Offset(left + width, top + height)
        ),
        topLeft = Offset(left + strokePx * 0.5f, top + strokePx * 0.5f),
        size = Size((width - strokePx).coerceAtLeast(1f), (height - strokePx).coerceAtLeast(1f)),
        cornerRadius = CornerRadius((radius - strokePx * 0.5f).coerceAtLeast(0f), (radius - strokePx * 0.5f).coerceAtLeast(0f)),
        style = Stroke(width = strokePx)
    )
}

@Composable
fun LiquidSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    onValueChangeFinished: (() -> Unit)? = null
) {
    val palette = G.palette
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val scope = rememberCoroutineScope()

    val currentOnChange by rememberUpdatedState(onValueChange)
    val currentOnFinish by rememberUpdatedState(onValueChangeFinished)
    val rangeSpan = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.0001f)
    val fraction = ((value - valueRange.start) / rangeSpan).coerceIn(0f, 1f)

    var pressed by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    var containerWidthPx by remember { mutableFloatStateOf(1f) }
    val thumbRestW = with(density) { 36.dp.toPx() }
    val thumbRestH = with(density) { 22.dp.toPx() }
    val trackH = with(density) { 6.dp.toPx() }

    val allowSliderAnim = G.animTransitions && G.allowTouchBounce
    val lensScale by animateFloatAsState(
        targetValue = if (allowSliderAnim && (pressed || dragging)) 1f else 0f,
        animationSpec = if (allowSliderAnim) spring(dampingRatio = 0.68f, stiffness = 480f) else snap(),
        label = "sliderLensScale"
    )
    val animatedFrac = remember { Animatable(fraction) }
    LaunchedEffect(fraction, dragging, G.animTransitions) {
        if (!dragging) {
            if (!G.animTransitions) animatedFrac.snapTo(fraction)
            else animatedFrac.animateTo(fraction, spring(dampingRatio = 0.85f, stiffness = 700f))
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(38.dp)
            .onSizeChanged { containerWidthPx = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(valueRange, isRtl) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = true)
                    pressed = true
                    var lastBucket = (fraction * 20).roundToInt()
                    fun fractionForX(x: Float): Float {
                        val halfThumb = thumbRestW * 0.5f
                        val usable = (containerWidthPx - thumbRestW).coerceAtLeast(1f)
                        val raw = ((x - halfThumb) / usable).coerceIn(0f, 1f)
                        return if (isRtl) 1f - raw else raw
                    }
                    try {
                        var lastUpChange: androidx.compose.ui.input.pointer.PointerInputChange? = null
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                            if (change == null || !change.pressed) {
                                lastUpChange = change
                                break
                            }
                            if (abs(change.position.x - down.position.x) > viewConfiguration.touchSlop * 0.3f) {
                                dragging = true
                            }
                            if (dragging) {
                                change.consume()
                                val f = fractionForX(change.position.x)
                                val bucket = (f * 20).roundToInt()
                                if (bucket != lastBucket) {
                                    lastBucket = bucket
                                    if (bucket == 0 || bucket == 10 || bucket == 20) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                }
                                scope.launch(start = CoroutineStart.UNDISPATCHED) { animatedFrac.snapTo(f) }
                                currentOnChange(valueRange.start + f * rangeSpan)
                            }
                        }
                        if (!dragging) {
                            val f = fractionForX(down.position.x)
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch {
                                if (!G.animTransitions) animatedFrac.snapTo(f)
                                else animatedFrac.animateTo(f, spring(dampingRatio = 0.78f, stiffness = 620f))
                            }
                            currentOnChange(valueRange.start + f * rangeSpan)
                        }
                        currentOnFinish?.invoke()
                    } finally {
                        pressed = false
                        dragging = false
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val cy = size.height * 0.5f
            val visualF = if (isRtl) 1f - animatedFrac.value else animatedFrac.value
            val usableW = (size.width - thumbRestW).coerceAtLeast(1f)
            val thumbCx = thumbRestW * 0.5f + visualF * usableW
            val trackTop = cy - trackH * 0.5f
            val trackCorner = CornerRadius(trackH * 0.5f, trackH * 0.5f)

            drawRoundRect(
                color = palette.fg.copy(alpha = if (palette.light) 0.14f else 0.20f),
                topLeft = Offset(0f, trackTop),
                size = Size(size.width, trackH),
                cornerRadius = trackCorner
            )
            if (isRtl) {
                drawRoundRect(
                    color = palette.yellow,
                    topLeft = Offset(thumbCx, trackTop),
                    size = Size((size.width - thumbCx).coerceAtLeast(0f), trackH),
                    cornerRadius = trackCorner
                )
            } else {
                drawRoundRect(
                    color = palette.yellow,
                    topLeft = Offset(0f, trackTop),
                    size = Size(thumbCx.coerceAtLeast(trackH), trackH),
                    cornerRadius = trackCorner
                )
            }

            val curW = lerpSwitchFloat(thumbRestW, 48.dp.toPx(), lensScale)
            val curH = lerpSwitchFloat(thumbRestH, 32.dp.toPx(), lensScale)
            val left = thumbCx - curW * 0.5f
            val top = cy - curH * 0.5f
            val r = minOf(curW, curH) * 0.5f
            val corner = CornerRadius(r, r)

            drawRoundRect(Color.Black.copy(alpha = 0.20f), Offset(left, top + 2.dp.toPx()), Size(curW, curH), corner)
            if (lensScale > 0.05f && G.glassLevel > 0.05f) {
                drawRoundRect(Color.White.copy(alpha = 1f - 0.58f * lensScale), Offset(left, top), Size(curW, curH), corner)
                drawRoundRect(
                    brush = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.85f), Color.White.copy(alpha = 0.25f))),
                    topLeft = Offset(left, top),
                    size = Size(curW, curH),
                    cornerRadius = corner,
                    style = Stroke(width = 1.25.dp.toPx())
                )
            } else {
                drawRoundRect(Color.White, Offset(left, top), Size(curW, curH), corner)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LiquidCircleButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    size: Dp = 38.dp,
    iconSize: Dp = 20.dp,
    iconTint: Color = G.fg,
    surfaceTint: Color? = null,
    badgeCount: Int = 0,
    badgeAnchorBg: Color = G.bg0H,
    enabled: Boolean = true
) {
    val palette = G.palette
    val isDark = !palette.light
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val currentOnClick by rememberUpdatedState(onClick)
    val currentOnLongClick by rememberUpdatedState(onLongClick)

    val glassAlpha = (0.70f * G.glassLevel).coerceIn(0.15f, 0.94f)
    val resolvedBg = surfaceTint ?: when {
        palette.isPureLiquid && isDark -> Color(0xFF2C2C2E).copy(alpha = (0.68f * glassAlpha).coerceIn(0.28f, 0.92f))
        palette.isPureLiquid -> Color.White.copy(alpha = (0.86f * glassAlpha).coerceIn(0.45f, 0.96f))
        else -> palette.bg1.copy(alpha = (0.62f * G.glassLevel).coerceIn(0.24f, 0.92f))
    }
    val rimBrush = remember(palette.id, G.glassLevel) {
        Brush.verticalGradient(
            if (isDark) listOf(Color.White.copy(alpha = 0.36f), Color.White.copy(alpha = 0.06f), Color.White.copy(alpha = 0.16f))
            else listOf(Color.White, Color.Black.copy(alpha = 0.08f))
        )
    }
    val sheenBrush = remember(palette.id, isDark) {
        Brush.verticalGradient(listOf(palette.sheen.copy(alpha = if (isDark) 0.12f else 0.35f), Color.Transparent))
    }

    val scaleAnim = remember { Animatable(1f) }
    val dragXAnim = remember { Animatable(0f) }
    val dragYAnim = remember { Animatable(0f) }
    val glowAnim = remember { Animatable(0f) }
    val maxDragPx = with(density) { 8.dp.toPx() }
    val springSpec = remember { spring<Float>(dampingRatio = 0.62f, stiffness = 420f) }
    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .size(size)
            .semantics(mergeDescendants = true) {
                this.contentDescription = contentDescription
            }
            .graphicsLayer {
                translationX = dragXAnim.value
                translationY = dragYAnim.value
                scaleX = scaleAnim.value
                scaleY = scaleAnim.value
                alpha = if (enabled) 1f else 0.45f
            }
            .combinedClickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClickLabel = contentDescription,
                onLongClick = if (currentOnLongClick != null) {
                    {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        currentOnLongClick?.invoke()
                    }
                } else null,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    currentOnClick()
                }
            )
            .pointerInput(enabled, G.allowTouchBounce) {
                if (!enabled || !G.allowTouchBounce) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    scope.launch(start = CoroutineStart.UNDISPATCHED) { scaleAnim.animateTo(1.12f, springSpec) }
                    scope.launch(start = CoroutineStart.UNDISPATCHED) { glowAnim.animateTo(1f, springSpec) }
                    try {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                            if (change == null || !change.pressed) break
                            val dx = change.position.x - down.position.x
                            val dy = change.position.y - down.position.y
                            val tx = (maxDragPx * tanh((dx / (maxDragPx * 2.5f)).toDouble())).toFloat()
                            val ty = (maxDragPx * tanh((dy / (maxDragPx * 2.5f)).toDouble())).toFloat()
                            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                dragXAnim.snapTo(tx)
                                dragYAnim.snapTo(ty)
                            }
                        }
                    } finally {
                        scope.launch { scaleAnim.animateTo(1f, springSpec) }
                        scope.launch { dragXAnim.animateTo(0f, springSpec) }
                        scope.launch { dragYAnim.animateTo(0f, springSpec) }
                        scope.launch { glowAnim.animateTo(0f, springSpec) }
                    }
                }
            }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .shadow(elevation = if (isDark) 6.dp else 4.dp, shape = CircleShape, clip = false, ambientColor = Color.Black.copy(alpha = 0.25f), spotColor = Color.Black.copy(alpha = 0.25f))
                .clip(CircleShape)
                .background(resolvedBg)
                .background(sheenBrush)
                .border(0.85.dp, rimBrush, CircleShape)
                .drawWithContent {
                    drawContent()
                    val g = glowAnim.value.coerceIn(0f, 1f)
                    if (g > 0.01f) {
                        drawCircle(color = Color.White.copy(alpha = (if (isDark) 0.14f else 0.24f) * g))
                        drawCircle(color = Color.White.copy(alpha = 0.45f * g), style = Stroke(width = 1.dp.toPx()))
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(iconSize)
            )
        }

        if (badgeCount > 0) {
            val badgeText = if (badgeCount > 99) "99+" else badgeCount.toString()
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 4.dp, y = (-3).dp)
                    .defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
                    .clip(CircleShape)
                    .background(if (palette.isPureLiquid) Color(0xFFFF3B30) else palette.red)
                    .border(1.5.dp, badgeAnchorBg, CircleShape)
                    .padding(horizontal = 5.dp, vertical = 1.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = badgeText,
                    color = Color.White,
                    fontSize = 10.5.sp,
                    lineHeight = 12.sp,
                    fontWeight = FontWeight.Bold,
                    style = TextStyle(fontFamily = LsdFontFamily, fontFeatureSettings = "tnum"),
                    maxLines = 1
                )
            }
        }
    }
}

private val GroupedCardShape = RoundedCornerShape(22.dp)

@Composable
internal fun LiquidSectionTitle(
    text: String,
    modifier: Modifier = Modifier,
    trailing: String? = null,
    trailingColor: Color = G.yellow
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 12.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text.uppercase(),
            color = G.fg4,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.45.sp,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (!trailing.isNullOrBlank()) {
            Text(
                text = trailing,
                color = trailingColor,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}

@Composable
internal fun LiquidSectionFooter(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = G.gray,
        fontSize = 12.5.sp,
        lineHeight = 17.sp,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
    )
}

@Composable
internal fun LiquidSettingsCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = G.palette
    val isDark = !palette.light
    val cardBg = when {
        palette.isPureLiquid && isDark -> Color(0xFF1C1C1E)
        palette.isPureLiquid -> Color.White
        else -> palette.bg1.copy(alpha = (0.48f + 0.24f * G.glassLevel).coerceIn(0.45f, 0.94f))
    }
    val borderColor = if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.06f)
    val sheenBrush = remember(palette.id, isDark) {
        Brush.verticalGradient(listOf(palette.sheen.copy(alpha = if (isDark) 0.045f else 0.18f), Color.Transparent))
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(GroupedCardShape)
            .background(cardBg)
            .background(sheenBrush)
            .border(0.6.dp, borderColor, GroupedCardShape),
        content = content
    )
}

@Composable
internal fun LiquidSettingsDivider(indented: Boolean = false) {
    HorizontalDivider(
        modifier = Modifier.padding(start = if (indented) 52.dp else 16.dp),
        thickness = 0.5.dp,
        color = G.palette.dividerInk
    )
}

@Composable
internal fun LiquidSettingsChevron(rotated: Boolean = false) {
    Icon(
        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
        contentDescription = null,
        tint = G.gray.copy(alpha = 0.72f),
        modifier = Modifier
            .size(20.dp)
            .graphicsLayer { rotationZ = if (rotated) 90f else 0f }
    )
}

@Composable
internal fun LiquidSettingsRow(
    title: String,
    subtitle: String? = null,
    trailingText: String? = null,
    titleColor: Color = G.fg,
    icon: ImageVector? = null,
    iconTint: Color = G.yellow,
    showChevron: Boolean = false,
    expanded: Boolean? = null,
    showCheckmark: Boolean = false,
    onClick: (() -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = if (subtitle != null) 11.dp else 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(G.badgeBg(iconTint)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = G.pillText(iconTint, active = true), modifier = Modifier.size(16.dp))
            }
            Spacer(Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = titleColor,
                fontSize = 15.5.sp,
                fontWeight = if (showCheckmark) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(1.dp))
                Text(
                    text = subtitle,
                    color = G.fg4,
                    fontSize = 12.5.sp,
                    lineHeight = 16.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (trailingContent != null) {
            trailingContent()
        }
        if (!trailingText.isNullOrBlank()) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = trailingText,
                color = G.fg4,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (showCheckmark) {
            Spacer(Modifier.width(8.dp))
            Icon(Icons.Rounded.Check, contentDescription = "Selected", tint = G.yellow, modifier = Modifier.size(18.dp))
        }
        if (showChevron || expanded != null) {
            Spacer(Modifier.width(4.dp))
            LiquidSettingsChevron(rotated = expanded == true)
        }
    }
}

@Composable
internal fun LiquidSettingsSwitchRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    surfaceColor: Color = if (G.palette.isPureLiquid && !G.palette.light) Color(0xFF1C1C1E) else G.bg1
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { clip = false }
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = if (subtitle != null) 10.dp else 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                color = if (enabled) G.fg else G.gray,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Normal
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    color = G.fg4,
                    fontSize = 12.5.sp,
                    lineHeight = 16.sp
                )
            }
        }
        LiquidSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            surfaceColor = surfaceColor
        )
    }
}

/* ========================================================================== *
 * Floating Liquid Glass Bottom Dock + Detached '+' Action Droplet (lsd)
 * ========================================================================== */

@Composable
internal fun LsdBottomDock(
    selectionActive: Boolean,
    placesOpen: Boolean,
    onStream: () -> Unit,
    onPlaces: () -> Unit,
    onSwap: () -> Unit,
    onUp: () -> Unit,
    onNewItem: () -> Unit,
    onGoToFolder: () -> Unit,
    onCopy: () -> Unit,
    onCut: () -> Unit,
    onSelectAll: () -> Unit,
    onCancelSelection: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = G.palette
    val isDark = !palette.light
    val density = LocalDensity.current

    val capsuleBg = when {
        palette.isPureLiquid && isDark -> Color(0xFF1C1C1E).copy(alpha = (0.76f * G.glassLevel).coerceIn(0.32f, 0.94f))
        palette.isPureLiquid -> Color.White.copy(alpha = (0.86f * G.glassLevel).coerceIn(0.42f, 0.96f))
        else -> palette.bg1.copy(alpha = (0.64f * G.glassLevel).coerceIn(0.28f, 0.94f))
    }
    val rimBrush = remember(palette.id, isDark) {
        Brush.verticalGradient(
            if (isDark) listOf(Color.White.copy(alpha = 0.34f), Color.White.copy(alpha = 0.06f), Color.White.copy(alpha = 0.16f))
            else listOf(Color.White, Color.Black.copy(alpha = 0.08f))
        )
    }
    val dockSheenBrush = remember(palette.id, isDark) {
        Brush.verticalGradient(listOf(palette.sheen.copy(alpha = if (isDark) 0.10f else 0.35f), Color.Transparent))
    }
    val lensBg = if (palette.isPureLiquid) {
        if (isDark) Color.White.copy(alpha = 0.13f) else Color.Black.copy(alpha = 0.07f)
    } else {
        G.pillBg(palette.yellow, active = true)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (selectionActive) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(60.dp)
                    .shadow(
                        elevation = if (isDark) 14.dp else 10.dp,
                        shape = CircleShape,
                        clip = false,
                        ambientColor = Color.Black.copy(alpha = 0.28f),
                        spotColor = Color.Black.copy(alpha = 0.28f)
                    )
                    .clip(CircleShape)
                    .background(capsuleBg)
                    .background(dockSheenBrush)
                    .border(0.9.dp, rimBrush, CircleShape)
            ) {
                Row(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    DockTabItem(Icons.Rounded.ContentCopy, "Copy", selected = false, onClick = onCopy)
                    DockTabItem(Icons.Rounded.ContentCut, "Cut", selected = false, onClick = onCut)
                    DockTabItem(Icons.Rounded.SelectAll, "All", selected = false, onClick = onSelectAll)
                    DockTabItem(Icons.Rounded.Close, "Cancel", selected = true, accentTint = palette.red, onClick = onCancelSelection)
                }
            }
        } else {
            var lastTappedSlot by remember { mutableStateOf<Int?>(null) }
            LaunchedEffect(lastTappedSlot, placesOpen) {
                if (lastTappedSlot != null && !placesOpen) {
                    delay(260L)
                    lastTappedSlot = null
                }
            }
            val activeSlot = when {
                placesOpen -> 1
                lastTappedSlot != null -> lastTappedSlot
                else -> null
            }

            var pillWidthPx by remember { mutableFloatStateOf(0f) }
            val slotCount = 4
            val padDp = 4.dp
            val padPx = with(density) { padDp.toPx() }
            val slotWidthPx = ((pillWidthPx - padPx * 2f) / slotCount).coerceAtLeast(1f)
            val slotWidthDp = with(density) { slotWidthPx.toDp() }
            val targetLensDp = with(density) { (padPx + (activeSlot ?: 0) * slotWidthPx).toDp() }
            val lensOffsetDp by animateDpAsState(
                targetValue = targetLensDp,
                animationSpec = if (G.animDock) spring(dampingRatio = 0.72f, stiffness = 460f) else snap(),
                label = "lsdDockLensOffset"
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(58.dp)
                    .shadow(
                        elevation = if (isDark) 14.dp else 10.dp,
                        shape = CircleShape,
                        clip = false,
                        ambientColor = Color.Black.copy(alpha = 0.28f),
                        spotColor = Color.Black.copy(alpha = 0.28f)
                    )
                    .clip(CircleShape)
                    .background(capsuleBg)
                    .background(dockSheenBrush)
                    .border(0.9.dp, rimBrush, CircleShape)
                    .onSizeChanged { pillWidthPx = it.width.toFloat() }
            ) {
                if (pillWidthPx > 10f && activeSlot != null) {
                    Box(
                        modifier = Modifier
                            .offset(x = lensOffsetDp, y = padDp)
                            .width(slotWidthDp)
                            .height(58.dp - padDp * 2)
                            .clip(CircleShape)
                            .background(lensBg)
                            .border(0.65.dp, palette.sheen.copy(alpha = if (isDark) 0.22f else 0.55f), CircleShape)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxSize().padding(horizontal = padDp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    DockTabItem(Icons.Rounded.PlayCircleOutline, "Stream", selected = activeSlot == 0) {
                        lastTappedSlot = 0
                        onStream()
                    }
                    DockTabItem(Icons.Rounded.Bookmarks, "Places", selected = activeSlot == 1) {
                        lastTappedSlot = 1
                        onPlaces()
                    }
                    DockTabItem(Icons.Rounded.SwapHoriz, "Mirror", selected = activeSlot == 2) {
                        lastTappedSlot = 2
                        onSwap()
                    }
                    DockTabItem(Icons.Rounded.ArrowUpward, "Up", selected = activeSlot == 3) {
                        lastTappedSlot = 3
                        onUp()
                    }
                }
            }

            Spacer(Modifier.width(10.dp))

            LiquidCircleButton(
                icon = Icons.Rounded.Add,
                contentDescription = "New item (long press: Go to folder)",
                onClick = onNewItem,
                onLongClick = onGoToFolder,
                size = 56.dp,
                iconSize = 26.dp,
                iconTint = if (palette.isPureLiquid) palette.fg else palette.yellow,
                surfaceTint = capsuleBg
            )
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.DockTabItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    enabled: Boolean = true,
    accentTint: Color = G.palette.yellow,
    onClick: () -> Unit
) {
    val palette = G.palette
    val tint = when {
        !enabled -> palette.gray.copy(alpha = 0.40f)
        selected -> accentTint
        else -> palette.fg
    }
    Column(
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .liquidPressScale(enabled = enabled, target = 0.92f)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            color = tint,
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.1).sp,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}
