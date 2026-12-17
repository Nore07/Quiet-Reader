package com.nore07.quietreader

import java.io.IOException
import java.util.ArrayDeque
import java.util.concurrent.CancellationException

/** A document ID identifies a node even if two different grants can reach it. */
data class ScanDirectory(val key: String, val location: String, val folder: String)
data class ScanEntry(
    val key: String, val location: String, val name: String, val directory: Boolean,
    val size: Long? = null, val mime: String? = null, val modified: Long = 0
)

data class ScanProgress(val directories: Int = 0, val matches: Int = 0, val skipped: Int = 0)
enum class ScanEnd { Complete, Stopped, Limit }
data class ScanReport(val files: List<FoundBook>, val progress: ScanProgress, val end: ScanEnd)

private class EndWalk(val reason: ScanEnd) : RuntimeException()

/** Stream children, including very wide directories. Never open a document while discovering it. */
fun walkBooks(
    roots: List<ScanDirectory>, formats: Set<ScanFormat>,
    stopped: () -> Boolean = { false }, update: (ScanProgress) -> Unit = {},
    maxMatches: Int = 15_000, maxDirectories: Int = 30_000,
    read: (ScanDirectory, (ScanEntry) -> Unit) -> Unit
): ScanReport {
    val queue = ArrayDeque<ScanDirectory>()
    val visited = HashSet<String>()
    val found = linkedMapOf<String, FoundBook>()
    var skipped = 0
    var directories = 0
    var processed = 0
    fun progress() = ScanProgress(directories, found.size, skipped)
    fun checkStop() {
        if (stopped()) throw EndWalk(ScanEnd.Stopped)
    }
    fun enqueue(dir: ScanDirectory) {
        if (!visited.add(dir.key)) return
        if (visited.size > maxDirectories) throw EndWalk(ScanEnd.Limit)
        if (dir.folder.length > 4096) skipped++ else queue.addLast(dir)
    }
    val end = try {
        roots.forEach(::enqueue)
        while (queue.isNotEmpty()) {
            checkStop()
            val current = queue.removeFirst()
            directories++
            if (directories == 1 || directories % 32 == 0) update(progress())
            try {
                read(current) { child ->
                    checkStop()
                    if (++processed % 256 == 0) update(progress())
                    val name = child.name
                    if (name.isBlank() || name.startsWith('.')) return@read
                    if (child.directory) {
                        if (current.folder.substringAfterLast('/').equals("Android", true) &&
                            (name.equals("data", true) || name.equals("obb", true))) return@read
                        enqueue(ScanDirectory(child.key, child.location, current.folder + "/" + name))
                    } else if (child.key !in found) {
                        val file = ScanFile(child.key, child.location, name, current.folder,
                            child.size?.takeIf { it >= 0 }, child.mime, child.modified)
                        val match = classify(file, formats) ?: return@read
                        if (found.size >= maxMatches) throw EndWalk(ScanEnd.Limit)
                        found[child.key] = match
                    }
                }
            } catch (end: EndWalk) {
                throw end
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: IOException) {
                checkStop()
                skipped++
            } catch (_: RuntimeException) {
                // Providers may disappear, deny access, or fail when moving a cursor.
                checkStop()
                skipped++
            }
        }
        checkStop()
        ScanEnd.Complete
    } catch (end: EndWalk) { end.reason }
    return ScanReport(found.values.toList(), progress(), end)
}
