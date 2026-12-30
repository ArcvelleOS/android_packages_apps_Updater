/*
 * SPDX-FileCopyrightText: ArcvelleOS
 * SPDX-License-Identifier: Apache-2.0
 */

package org.arcvelle.updater.ui.emblem

import android.animation.ValueAnimator
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.delay
import org.arcvelle.updater.ui.emblem.EmblemGeometry.SEGMENTS
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

private const val WAVE_HEIGHT = 6f
private const val PARTICLES = 48
private const val SWEEP_MILLIS = 1_600
private const val SWEEP_PAUSE_MILLIS = 3_800L
// Stands in for the running clock when animations are turned off.
private const val STILL_SECONDS = 1.3f

/**
 * The logo as a progress indicator. Purely decorative, the same information is always written next
 * to it. The frame clock stops with the window, so nothing runs in the background.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ArcvelleEmblem(state: EmblemState, modifier: Modifier = Modifier) {
    val mode = state.mode
    val colors = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val animated = remember { ValueAnimator.areAnimatorsEnabled() }

    val open by animateFloatAsState(mode.open, motion.slowSpatialSpec(), label = "open")
    val progress by animateFloatAsState(
        targetValue = if (mode == EmblemMode.COMPLETE) 1f else state.progress,
        animationSpec = motion.defaultEffectsSpec(),
        label = "progress",
    )
    val moving = mode == EmblemMode.DOWNLOADING || mode == EmblemMode.INSTALLING
    val wave by animateFloatAsState(
        if (moving) WAVE_HEIGHT else 0f, motion.slowEffectsSpec(), label = "wave",
    )
    val line by animateColorAsState(
        when (mode) {
            EmblemMode.ERROR -> colors.error
            EmblemMode.INSTALLING, EmblemMode.INSTALL_PAUSED -> colors.tertiary
            else -> colors.primary
        },
        motion.defaultEffectsSpec(), label = "line",
    )
    val point by animateColorAsState(
        when (mode) {
            EmblemMode.ERROR -> colors.error
            EmblemMode.AVAILABLE, EmblemMode.READY -> colors.tertiary
            else -> colors.onSurface
        },
        motion.defaultEffectsSpec(), label = "point",
    )
    val track = colors.secondaryContainer
    val light = colors.onSurface

    // Runs only while something is happening.
    var seconds by remember { mutableFloatStateOf(STILL_SECONDS) }
    val running = animated && (moving || mode == EmblemMode.CHECKING || mode == EmblemMode.BUSY)
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        val start = withFrameNanos { it } - (seconds * 1e9f).toLong()
        while (true) withFrameNanos { seconds = (it - start) / 1e9f }
    }
    // A short shimmer with a long rest, to let the display idle in between.
    val sweep = remember { Animatable(0f) }
    val shimmers = animated && mode.open == 1f && mode != EmblemMode.EMPTY
    LaunchedEffect(shimmers, mode) {
        sweep.snapTo(0f)
        while (shimmers) {
            delay(SWEEP_PAUSE_MILLIS)
            sweep.animateTo(1f, tween(SWEEP_MILLIS, easing = LinearEasing))
            sweep.snapTo(0f)
        }
    }

    val geometry = remember { FloatArray(EmblemGeometry.SIZE) }
    val path = remember { Path() }
    Canvas(modifier.clearAndSetSemantics {}) {
        val fit = size.minDimension / (EmblemGeometry.HEIGHT * 1.12f)
        withTransform({
            // Keep both the ring and the taller A centered. The ring is drawn larger.
            translate(center.x, center.y + (EmblemGeometry.APEX - EmblemGeometry.HEIGHT / 2) * open * fit)
            scale(fit * lerp(1.25f, 1f, open), pivot = Offset.Zero)
        }) {
            fun arcs(from: Float, to: Float, brush: Brush, waveHeight: Float) {
                EmblemGeometry.line(open, waveHeight, seconds * 3f, geometry)
                path.section(geometry, from * SEGMENTS, to * SEGMENTS)
                drawPath(path, brush)
                scale(-1f, 1f, Offset.Zero) { drawPath(path, brush) }
            }

            when (mode) {
                EmblemMode.CHECKING -> {
                    arcs(0f, 1f, SolidColor(track), 0f)
                    particles(seconds, line, point)
                }
                EmblemMode.BUSY -> {
                    arcs(0f, 1f, SolidColor(track), 0f)
                    val head = (seconds * 0.55f) % 1.3f
                    arcs((head - 0.3f).coerceIn(0f, 1f), head.coerceAtMost(1f), SolidColor(line), 0f)
                }
                EmblemMode.DOWNLOADING, EmblemMode.PAUSED, EmblemMode.COMPLETE,
                EmblemMode.INSTALLING, EmblemMode.INSTALL_PAUSED -> {
                    arcs(0f, 1f, SolidColor(track), 0f)
                    arcs(0f, progress, SolidColor(line), wave)
                    if (progress > 0f) {
                        val (end, radius) = geometry.end(progress * SEGMENTS)
                        drawCircle(line, radius, end)
                        drawCircle(line, radius, Offset(-end.x, end.y))
                    }
                }
                else -> arcs(0f, 1f, shimmer(line, light, sweep.value), 0f)
            }
            val pulse = if (mode == EmblemMode.AVAILABLE || mode == EmblemMode.READY) {
                1f + 0.16f * sin(PI.toFloat() * sweep.value)
            } else {
                1f
            }
            drawCircle(point, EmblemGeometry.POINT_RADIUS * pulse, Offset.Zero)
        }
    }
}

/** The outer (0) or inner (2) edge at a position, which may lie between two steps. */
private fun FloatArray.edge(position: Float, side: Int): Offset {
    val i = position.toInt().coerceIn(0, SEGMENTS - 1)
    val part = position - i
    return Offset(
        lerp(this[i * 4 + side], this[i * 4 + 4 + side], part),
        lerp(this[i * 4 + 1 + side], this[i * 4 + 5 + side], part),
    )
}

/** Center and radius of the round end of the line. */
private fun FloatArray.end(position: Float): Pair<Offset, Float> {
    val outer = edge(position, 0)
    val inner = edge(position, 2)
    return (outer + inner) / 2f to (outer - inner).getDistance() / 2
}

/** Outlines the line between two positions. */
private fun Path.section(points: FloatArray, from: Float, to: Float) {
    reset()
    if (to <= from) return
    fun at(position: Float, side: Int) = points.edge(position, side)
    val steps = (from.toInt() + 1)..(if (to == to.toInt().toFloat()) to.toInt() - 1 else to.toInt())
    if (from == 0f) {
        // Extend the outer edge to the middle, or the halves leave a notch while the ring opens.
        val slope = (points[5] - points[1]) / (points[4] - points[0])
        moveTo(0f, points[1] - points[0] * slope)
        lineTo(points[0], points[1])
    } else {
        at(from, 0).let { moveTo(it.x, it.y) }
    }
    for (i in steps) lineTo(points[i * 4], points[i * 4 + 1])
    at(to, 0).let { lineTo(it.x, it.y) }
    at(to, 2).let { lineTo(it.x, it.y) }
    for (i in steps.reversed()) lineTo(points[i * 4 + 2], points[i * 4 + 3])
    at(from, 2).let { lineTo(it.x, it.y) }
    close()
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

/** Matter that spirals into the point. */
private fun DrawScope.particles(
    seconds: Float,
    color: androidx.compose.ui.graphics.Color,
    accent: androidx.compose.ui.graphics.Color,
) {
    for (i in 0 until PARTICLES) {
        val life = (i * 0.618f + seconds * 0.35f) % 1f
        val radius = 122f * (1 - life).pow(0.8f) + 6f
        val angle = i * 2.4f + life * 5f
        drawCircle(
            color = if (i % 5 == 0) accent else color,
            radius = 2.8f,
            center = Offset(radius * cos(angle), radius * sin(angle)),
            alpha = (life * 2.2f).coerceAtMost(1f),
        )
    }
}
