package com.nore07.quietreader

import android.content.Context
import android.os.CancellationSignal
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SharedTraversalTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val storage = ScanStorage(context)
    private val signal = CancellationSignal()

    @Test fun sharedTraversalIgnoresHiddenEntriesAndDoesNotFollowFileOrDirectoryLinks() {
        check(context.packageName.endsWith(".qa"))
        val root = Files.createTempDirectory(context.cacheDir.toPath(), "discovery").toFile()
        try {
            val books = File(root, "Download/QQfile_recv").apply { mkdirs() }
            val original = File(books, "《白塔》.TXT").apply { writeText("这里是白塔") }
            File(root, ".cache").mkdir()
            File(root, ".cache/不应出现.txt").writeText("隐藏")
            File(root, "相册.png").writeText("图片")
            Files.createSymbolicLink(File(root, "环路").toPath(), root.toPath())
            Files.createSymbolicLink(File(root, "链接.txt").toPath(), original.toPath())
            val roots = listOf(storage.volume(root, "本机"), storage.volume(books, "本机/Download/QQfile_recv"))
            val result = storage.scan(roots, ScanFormat.all, signal) {}
            val match = result.files.single()
            assertEquals(BookOrigin.QQ, match.origin)
            assertEquals("这里是白塔", storage.open(match.file).bufferedReader().use { it.readText() })
            assertTrue(storage.scan(roots, setOf(ScanFormat.PDF), signal) {}.files.isEmpty())
            assertEquals(ScanEnd.Stopped, storage.scan(roots, ScanFormat.all, signal.apply { cancel() }) {}.end)
            assertTrue(original.isFile)
            assertTrue(original.delete())
            Files.createSymbolicLink(original.toPath(), File(root, "相册.png").toPath())
            assertThrows(Exception::class.java) { storage.open(match.file).close() }
        } finally {
            // Only this test's private QA fixtures, including a circular symlink.
            Files.walk(root.toPath()).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach { Files.delete(it) } }
        }
    }
}
