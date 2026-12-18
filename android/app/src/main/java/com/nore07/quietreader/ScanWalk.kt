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

data class ScanProgress(
    val directories: Int = 0, val matches: Int = 0, val skipped: Int = 0,
    val checked: Int = 0, val candidates: Int = 0
)
enum class ScanEnd { Complete, Stopped, Limit }
data class ScanReport(
    val files: List<FoundBook>, val progress: ScanProgress, val end: ScanEnd,
    val hidden: Int = 0, val unverified: Set<String> = emptySet()
)

private class EndWalk(val reason: ScanEnd) : RuntimeException()

private val imageExtensions = setOf("jpg", "jpeg", "png", "webp")

/** Match within one provider directory only. An unrelated cover.jpg must never stand in for every TXT. */
private class TextCovers {
    private val images = mutableMapOf<String, ScanFile>()
    private val texts = mutableListOf<FoundBook>()

    fun consider(file: ScanFile, book: FoundBook?) {
        if (book?.format == ScanFormat.TXT && book.blocked == null) texts.add(book)
        if (book != null || images.size >= 4096 || file.name.substringAfterLast('.', "").lowercase() !in imageExtensions) return
        if (file.size != null && file.size !in 1..EpubImages.MAX_THUMB_SOURCE) return
        val stem = file.name.substringBeforeLast('.').lowercase()
        val existing = images[stem]
        if (existing == null || file.name < existing.name) images[stem] = file
    }

    fun attachTo(found: MutableMap<String, FoundBook>) {
        for (text in texts) {
            val stem = text.file.name.substringBeforeLast('.').lowercase()
            val image = images["$stem.cover"] ?: images[stem] ?: continue
            found[text.file.key] = text.copy(companionImage = image)
        }
    }
}

/** Stream children, including very wide directories. Never open a document while discovering it. */
fun walkBooks(
    roots: List<ScanDirectory>, formats: Set<ScanFormat>,
    stopped: () -> Boolean = { false }, update: (ScanProgress) -> Unit = {},
    maxMatches: Int = 15_000, maxDirectories: Int = 30_000,
    matchCovers: Boolean = true,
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
            val companions = if (matchCovers && ScanFormat.TXT in formats) TextCovers() else null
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
                        val match = classify(file, formats)
                        if (match != null && found.size >= maxMatches) throw EndWalk(ScanEnd.Limit)
                        companions?.consider(file, match)
                        if (match == null) return@read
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
            } finally {
                companions?.attachTo(found)
            }
        }
        checkStop()
        ScanEnd.Complete
    } catch (end: EndWalk) { end.reason }
    return ScanReport(found.values.toList(), progress(), end)
}
