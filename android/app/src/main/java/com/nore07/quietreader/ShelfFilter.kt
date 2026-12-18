package com.nore07.quietreader

import java.util.concurrent.CancellationException

internal fun ScanReport.withoutKeys(keys: Set<String>): ScanReport {
    if (keys.isEmpty()) return this
    val kept = files.filterNot { it.file.key in keys }
    return copy(files = kept, progress = progress.copy(matches = kept.size),
        hidden = hidden + (files.size - kept.size), unverified = unverified - keys)
}

/**
 * Only possible matches are read, and only an exact content match is hidden.
 * A missing grant, a disappearing file or cancellation must not silently discard a new book.
 */
internal fun ScanReport.excludingShelf(
    shelf: Map<String, Long>,
    stopped: () -> Boolean = { false },
    update: (ScanProgress) -> Unit = {},
    fingerprint: (ScanFile, Long) -> String?
): ScanReport {
    val lengths = shelf.values.toHashSet()
    val largest = lengths.maxOrNull() ?: return this
    val candidates = files.filter { it.blocked == null && (it.file.size == null || it.file.size in lengths) }
    if (candidates.isEmpty()) return this
    val matches = mutableSetOf<String>()
    val uncertain = unverified.toMutableSet()
    var checked = 0
    for (item in candidates) {
        if (stopped()) break
        val file = item.file
        if (checked < 10 || checked % 16 == 0 || file.size == null || file.size >= 1024 * 1024) {
            update(progress.copy(checked = checked, candidates = candidates.size))
        }
        try {
            val limit = minOf(file.size ?: largest, item.format.limit.toLong())
            val id = fingerprint(file, limit)
            if (stopped()) break
            if (id != null && id in shelf) matches.add(file.key)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (stopped()) break
            uncertain.add(file.key)
        }
        checked++
    }
    val interrupted = checked < candidates.size
    if (interrupted) {
        for (i in checked until candidates.size) uncertain.add(candidates[i].file.key)
    }
    return copy(end = if (interrupted) ScanEnd.Stopped else end, unverified = uncertain).withoutKeys(matches)
}
