/*
 * SPDX-FileCopyrightText: ArcvelleOS
 * SPDX-License-Identifier: Apache-2.0
 */

package org.arcvelle.updater.ui.emblem

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.util.lerp
import org.arcvelle.updater.ui.emblem.EmblemGeometry.SEGMENTS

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
internal fun FloatArray.end(position: Float): Pair<Offset, Float> {
    val outer = edge(position, 0)
    val inner = edge(position, 2)
    return (outer + inner) / 2f to (outer - inner).getDistance() / 2
}

/** Outlines the line between two positions. */
internal fun Path.section(points: FloatArray, from: Float, to: Float) {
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
