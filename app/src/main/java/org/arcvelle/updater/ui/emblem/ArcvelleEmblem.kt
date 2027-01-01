/*
 * SPDX-FileCopyrightText: ArcvelleOS
 * SPDX-License-Identifier: Apache-2.0
 */

package org.arcvelle.updater.ui.emblem

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.progressSemantics
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.NumberFormat
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay
import org.arcvelle.updater.ui.emblem.EmblemGeometry.SEGMENTS

private const val SWEEP_MILLIS = 1_600
private const val SWEEP_PAUSE_MILLIS = 3_800L
private const val CYCLE_MILLIS = 2_900

@Composable
fun ArcvelleEmblem(state: EmblemState, modifier: Modifier = Modifier) {
    when (state.mode) {
        EmblemMode.RESTING, EmblemMode.AVAILABLE, EmblemMode.EMPTY -> Logo(state.mode, modifier)
        else -> Box(modifier, contentAlignment = Alignment.Center) { ProgressRing(state) }
    }
}

@Composable
private fun ProgressRing(state: EmblemState) {
    val mode = state.mode
    val busy = mode == EmblemMode.CHECKING || mode == EmblemMode.BUSY
    val error = mode == EmblemMode.ERROR
    val complete = mode == EmblemMode.COMPLETE || mode == EmblemMode.READY
    val paused = mode == EmblemMode.PAUSED || mode == EmblemMode.INSTALL_PAUSED
    val measured = !busy && !error && !complete
    val colors = MaterialTheme.colorScheme
    val line = if (error) colors.error else colors.primary
    val animated = ValueAnimator.areAnimatorsEnabled()
    val cycle = if (busy && animated) {
        rememberInfiniteTransition(label = "Update activity").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(CYCLE_MILLIS, easing = LinearEasing)),
            label = "Clockwise sweep",
        )
    } else null
    val progress = if (measured && !paused && animated) {
        animateFloatAsState(state.progress, tween(220), label = "Update progress")
    } else null
    val semantics = when {
        busy -> Modifier.progressSemantics()
        measured -> Modifier.progressSemantics(state.progress)
        else -> Modifier.clearAndSetSemantics {}
    }
    Box(Modifier.size(168.dp).then(semantics), contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val diameter = size.minDimension
            val width = minOf(8.dp.toPx(), diameter / 10f)
            val radius = (diameter - width) / 2f
            val stroke = Stroke(width, cap = StrokeCap.Round)
            if (complete || error) {
                drawCircle(line, radius, style = stroke)
                fun segment(start: Offset, end: Offset) {
                    drawLine(line, center + start, center + end, width, StrokeCap.Round)
                }
                if (error) {
                    segment(Offset(0f, -radius * 0.32f), Offset(0f, radius * 0.05f))
                    drawCircle(line, width * 0.6f, center + Offset(0f, radius * 0.28f))
                } else {
                    val joint = Offset(-radius * 0.09f, radius * 0.22f)
                    segment(Offset(-radius * 0.32f, -radius * 0.01f), joint)
                    segment(joint, Offset(radius * 0.34f, -radius * 0.21f))
                }
                return@Canvas
            }

            drawCircle(colors.secondaryContainer, radius, style = stroke)
            // Two revolutions per cycle. Both ends move clockwise, including at the wrap.
            val phase = cycle?.value ?: 0f
            val start = if (busy) -90f + 720f * phase else -90f
            val fraction = if (busy) {
                drawCircle(line, 6.5.dp.toPx())
                0.40f - 0.17f * cos(2 * PI * phase).toFloat()
            } else {
                progress?.value ?: state.progress
            }
            if (fraction >= 1f) {
                drawCircle(line, radius, style = stroke)
            } else if (fraction > 0f) {
                drawArc(
                    color = line,
                    startAngle = start,
                    sweepAngle = 360f * fraction,
                    useCenter = false,
                    topLeft = center - Offset(radius, radius),
                    size = Size(radius * 2, radius * 2),
                    style = stroke,
                )
            }
        }
        if (measured) {
            val locale = LocalConfiguration.current.locales[0]
            val formatter = remember(locale) { NumberFormat.getPercentInstance(locale) }
            Text(
                text = formatter.format(state.progress.toDouble()),
                modifier = Modifier.clearAndSetSemantics {},
                style = MaterialTheme.typography.headlineLarge,
                fontSize = with(LocalDensity.current) { minOf(38.sp.toPx(), 40.dp.toPx()).toSp() },
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun Logo(mode: EmblemMode, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val available = mode == EmblemMode.AVAILABLE
    val point = if (available) colors.tertiary else colors.onSurface
    val sweep = remember { Animatable(0f) }
    val shimmers = mode != EmblemMode.EMPTY && ValueAnimator.areAnimatorsEnabled()
    LaunchedEffect(shimmers, mode) {
        sweep.snapTo(0f)
        while (shimmers) {
            delay(SWEEP_PAUSE_MILLIS)
            sweep.animateTo(1f, tween(SWEEP_MILLIS, easing = LinearEasing))
            sweep.snapTo(0f)
        }
    }
    val path = remember {
        val geometry = FloatArray(EmblemGeometry.SIZE)
        EmblemGeometry.line(1f, 0f, 0f, geometry)
        Path().apply { section(geometry, 0f, SEGMENTS.toFloat()) }
    }
    Canvas(modifier.clearAndSetSemantics {}) {
        val fit = size.minDimension / (EmblemGeometry.HEIGHT * 1.12f)
        withTransform({
            translate(center.x, center.y + (EmblemGeometry.APEX - EmblemGeometry.HEIGHT / 2) * fit)
            scale(fit, pivot = Offset.Zero)
        }) {
            val brush = shimmer(colors.primary, colors.onSurface, sweep.value)
            drawPath(path, brush)
            scale(-1f, 1f, Offset.Zero) { drawPath(path, brush) }
            val pulse = if (available) 1f + 0.16f * sin(PI.toFloat() * sweep.value) else 1f
            drawCircle(point, EmblemGeometry.POINT_RADIUS * pulse, Offset.Zero)
        }
    }
}

/** A highlight that travels from the feet to the tip, like in the boot animation. */
private fun shimmer(
    base: androidx.compose.ui.graphics.Color,
    light: androidx.compose.ui.graphics.Color,
    sweep: Float,
): Brush {
    if (sweep == 0f) return SolidColor(base)
    val middle = 1.35f - 1.7f * sweep
    val edge = 0.28f
    return Brush.verticalGradient(
        0f to if (middle < 0f) lerp(base, light, 0.5f * (1 + middle / edge).coerceAtLeast(0f)) else base,
        (middle - edge).coerceIn(0f, 1f) to base,
        middle.coerceIn(0f, 1f) to lerp(base, light, 0.75f * strength(middle, edge)),
        (middle + edge).coerceIn(0f, 1f) to base,
        startY = -EmblemGeometry.APEX,
        endY = EmblemGeometry.HEIGHT - EmblemGeometry.APEX,
    )
}

private fun strength(middle: Float, edge: Float) = when {
    middle < 0f -> (1 + middle / edge).coerceAtLeast(0f)
    middle > 1f -> (1 - (middle - 1) / edge).coerceAtLeast(0f)
    else -> 1f
}
