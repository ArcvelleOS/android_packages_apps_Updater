// SPDX-License-Identifier: Apache-2.0
package org.arcvelle.updater.deviceinfo.actions

internal data class Note(val text: String, val heading: Boolean = false, val bullet: Boolean = false)

// Accept plain text changelogs and simple Markdown without interpreting links or HTML.
internal fun parseNotes(text: String): List<Note> = buildList {
    var newSection = true
    for (line in text.lineSequence()) {
        val value = line.trim()
        if (value.isEmpty()) {
            newSection = true
            continue
        }
        val label = value.trimStart('#').trimStart()
        val bullet = value.length > 2 && value.first() in "-*•–" && value[1].isWhitespace()
        val heading = !bullet && label.isNotEmpty() &&
            (value.startsWith('#') || value.endsWith(':') ||
                (newSection && value.length <= 64 && value.last().isDigit()))
        add(
            when {
                bullet -> Note(value.drop(2).trimStart(), bullet = true)
                heading -> Note(label.removeSuffix(":").ifEmpty { label }, heading = true)
                else -> Note(value)
            }
        )
        newSection = false
    }
}
