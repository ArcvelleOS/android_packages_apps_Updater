/*
 * SPDX-FileCopyrightText: ArcvelleOS
 * SPDX-License-Identifier: Apache-2.0
 */

package org.arcvelle.updater.ui.emblem

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/**
 * The shape of the boot animation: two arcs that are a ring when closed and an A when open.
 * Coordinates are relative to the point in the middle. Only the right half is computed, the left
 * one is its mirror image.
 */
internal object EmblemGeometry {
    const val SEGMENTS = 160
    const val POINT_RADIUS = 23f
    const val RING_WIDTH = 17f
    /** Outer x, outer y, inner x and inner y of every step along the line. */
    const val SIZE = (SEGMENTS + 1) * 4

    private const val LENGTH = 452f
    const val RING_RADIUS = LENGTH / PI.toFloat()
    /** Distance from the tip of the open A to its feet. */
    val HEIGHT = (1..SEGMENTS).sumOf { step(it).toDouble() }.toFloat()
    val APEX = 0.69f * HEIGHT

    private fun legAngle(u: Float) = 14f + 21f * u
    private fun step(i: Int) = LENGTH / SEGMENTS *
        cos(radians(legAngle((i - 0.5f) / SEGMENTS)))
    private fun radians(degrees: Float) = degrees * PI.toFloat() / 180f

    /**
     * @param open 0 for the ring, 1 for the A. Springs may overshoot a little.
     * @param wave height of the wave that runs along the line
     * @param phase position of that wave, in radians
     */
    fun line(open: Float, wave: Float, phase: Float, out: FloatArray) {
        fun angle(u: Float) = radians(90f - 180f * u + (legAngle(u) - 90f + 180f * u) * open)
        val apex = RING_RADIUS + (APEX - RING_RADIUS) * open
        var x = 0f
        var y = -apex
        for (i in 0..SEGMENTS) {
            val u = i.toFloat() / SEGMENTS
            if (i > 0) {
                val middle = angle((i - 0.5f) / SEGMENTS)
                x += sin(middle) * LENGTH / SEGMENTS
                y += cos(middle) * LENGTH / SEGMENTS
            }
            val leg = 3f + 26f * sin(PI.toFloat() * u.pow(1.05f))
            val half = max(RING_WIDTH + (leg - RING_WIDTH) * open, 1f) / 2
            val shift = wave * sin(u * 14 * PI.toFloat() - phase)
            val nx = cos(angle(u))
            val ny = -sin(angle(u))
            out[i * 4] = x + nx * (shift + half)
            out[i * 4 + 1] = y + ny * (shift + half)
            out[i * 4 + 2] = x + nx * (shift - half)
            out[i * 4 + 3] = y + ny * (shift - half)
        }
    }
}
