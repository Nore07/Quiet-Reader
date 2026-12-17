package com.nore07.quietreader

import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class ScanWalkTest {
    private val root = ScanDirectory("root", "local:root", "本机")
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
