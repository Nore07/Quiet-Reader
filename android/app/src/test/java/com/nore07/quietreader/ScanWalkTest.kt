package com.nore07.quietreader

import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class ScanWalkTest {
    private val root = ScanDirectory("root", "local:root", "本机")
    @Test fun matchesOnlyNamedTxtCompanionsWithinTheSameDirectoryRegardlessOfOrder() {
        fun discover(enabled: Boolean) = walkBooks(listOf(root), ScanFormat.all, matchCovers = enabled) { dir, send ->
            if (dir == root) {
                send(item("photo", "小城.JPG"))
                send(item("small", "小城.txt"))
                send(item("other", "北风.txt"))
                send(item("ordinary", "cover.png"))
                send(item("ocean", "海边.txt"))
                send(item("art", "海边.cover.webp"))
                send(item("new", "新的书.epub"))
                send(item("child", "子目录", true))
            } else {
                send(item("foreign", "北风.png"))
                send(item("same", "小城.txt"))
                send(item("sameCover", "小城.jpeg"))
            }
        }
        val results = discover(true).files.associate { it.file.key to it.companionImage?.key }
        assertEquals(mapOf("small" to "photo", "other" to null, "ocean" to "art",
            "new" to null, "same" to "sameCover"), results)
        assertTrue(discover(false).files.all { it.companionImage == null })
    }
    private fun item(id: String, name: String = id, folder: Boolean = false) =
        ScanEntry(id, "local:$id", name, folder, 2048)

    @Test fun overlappingTreesAreVisitedOnceAndUnreadableFoldersDoNotHideSiblings() {
        val visited = mutableListOf<String>()
        val report = walkBooks(listOf(root, ScanDirectory("wx", "other:wx", "本机/微信")), ScanFormat.all) { dir, send ->
            visited += dir.key
            when (dir.key) {
                "root" -> {
                    send(item("wx", "微信", true))
                    send(item("private", folder = true))
                    send(item("download", "Download", true))
                    send(item(".cache", folder = true))
                    send(item("image.jpg"))
                    send(item("note.txt"))
                }
                "wx" -> {
                    send(item("root", folder = true))
                    send(item("wxFile", "甲.epub"))
                    send(item("wxFile", "甲.epub"))
                }
                "private" -> throw IOException("unreadable")
                "download" -> send(item("dlFile", "甲.epub"))
                else -> fail("unexpected directory")
            }
        }
        assertEquals(listOf("root", "wx", "private", "download"), visited)
        assertEquals(1, report.progress.skipped)
        assertEquals(4, report.progress.directories)
        assertEquals(3, report.files.size)
        assertEquals(setOf(BookOrigin.WeChat, BookOrigin.Download, BookOrigin.Other), report.files.map { it.origin }.toSet())
        assertEquals(ScanEnd.Complete, report.end)
    }

    @Test fun stopDuringLargeDirectoryKeepsAlreadyFoundMatchesAndDoesNotReadOn() {
        var stop = false
        var seen = 0
        val report = walkBooks(listOf(root), setOf(ScanFormat.TXT), stopped = { stop }) { _, send ->
            send(item("别的.epub"))
            repeat(1000) {
                seen++
                if (it == 5) stop = true
                send(item("$it.txt"))
            }
        }
        assertEquals(ScanEnd.Stopped, report.end)
        assertEquals(6, seen)
        assertEquals(5, report.files.size)
        assertEquals(5, report.progress.matches)
    }

    @Test fun excludesRestrictedAppAreasButIncludesSharedMediaAndMarksTruncation() {
        val result = walkBooks(listOf(root), ScanFormat.all, maxMatches = 3) { dir, send ->
            when (dir.key) {
                "root" -> send(item("android", "Android", true))
                "android" -> listOf("data","OBB","media").forEach { send(item(it, folder = true)) }
                "media" -> repeat(4) { send(item("卷$it.txt")) }
                else -> fail("private")
            }
        }
        assertEquals(3, result.files.size)
        assertEquals(ScanEnd.Limit, result.end)
        assertTrue(result.files.all { it.file.folder == "本机/Android/media" })
    }
}
