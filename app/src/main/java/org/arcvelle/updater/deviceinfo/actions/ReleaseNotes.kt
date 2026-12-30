// SPDX-License-Identifier: Apache-2.0
package org.arcvelle.updater.deviceinfo.actions

internal data class Note(val text: String, val heading: Boolean = false, val bullet: Boolean = false)

// A heading can name the only build type its section is for, such as "## [Vanilla] Add-ons".
private val flavorTag = Regex("""^\[(gapps|vanilla)]\s*""", RegexOption.IGNORE_CASE)

// A heading without # is below all others.
private const val PLAIN_LEVEL = 7

// Accept plain text changelogs and simple Markdown without interpreting links or HTML.
internal fun parseNotes(text: String, flavor: String): List<Note> = buildList {
    var newSection = true
    // Level of the heading whose section is left out, 0 if none is. Fewer # is a higher level.
    var skipping = 0
    for (line in text.lineSequence()) {
        val value = line.trim()
        if (value.isEmpty()) {
            newSection = true
            continue
        }
        val label = value.trimStart('#').trimStart()
        val bullet = value.length > 2 && value.first() in "-*•–" && value[1].isWhitespace()
        val tag = if (bullet) null else flavorTag.find(label)
        val heading = !bullet && label.isNotEmpty() &&
            (value.startsWith('#') || value.endsWith(':') || tag != null ||
                (newSection && value.length <= 64 && value.last().isDigit()))
        newSection = false
        if (heading) {
            val level = value.takeWhile { it == '#' }.length.let { if (it == 0) PLAIN_LEVEL else it }
            if (tag != null) {
                skipping = if (tag.groupValues[1].equals(flavor, ignoreCase = true)) 0 else level
            } else if (level <= skipping) {
                skipping = 0
            }
        }
        if (skipping > 0) continue
        add(
            when {
                bullet -> Note(value.drop(2).trimStart(), bullet = true)
                heading -> {
                    val title = label.removePrefix(tag?.value.orEmpty())
                    Note(title.removeSuffix(":").ifEmpty { title }, heading = true)
                }
                else -> Note(value)
            }
        )
    }
}

/** The first sections, for a one line preview. A title above the first section is left out. */
internal fun previewOf(notes: List<Note>): String =
    notes.filterIndexed { i, note -> note.heading && notes.getOrNull(i + 1)?.heading == false }
        .take(3).joinToString { it.text }
