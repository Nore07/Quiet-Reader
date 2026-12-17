package com.nore07.quietreader

import org.junit.Assert.*
import org.junit.Test

class BookDiscoveryTest {
    private fun file(name: String, path: String = "Download", size: Long? = 1200, mime: String? = null) =
        ScanFile("$path/$name", "test://$path/$name", name, path, size, mime)

    private fun candidate(name: String, path: String, size: Long = 1200) = requireNotNull(classify(file(name, path, size)))

    @Test fun singleCombinationAndAllFormatsUseExistingReaderLimits() {
        val inputs = listOf(file("暮光.EPuB"), file("云.TXT"), file("长诗.pdf"), file("照片.jpg"),
            file("未命名", mime = "application/epub+zip"), file("中文.pdf.bak", mime = "application/pdf"))
        assertEquals(listOf("暮光.EPuB", "未命名"), inputs.mapNotNull { classify(it, setOf(ScanFormat.EPUB)) }.map { it.file.name })
        assertEquals(3, inputs.mapNotNull { classify(it, setOf(ScanFormat.TXT, ScanFormat.EPUB)) }.size)
        assertEquals(4, inputs.mapNotNull { classify(it) }.size)
        assertEquals("未命名.epub", classify(inputs[4])!!.importName)
        assertNull(classify(file("空白.txt", size = null))!!.blocked)
        assertNotNull(classify(file("空白.txt", size = 0))!!.blocked)
        assertNull(classify(file("大.pdf", size = Library.MAX_PDF_BYTES.toLong()))!!.blocked)
        assertNotNull(classify(file("大.pdf", size = Library.MAX_PDF_BYTES + 1L))!!.blocked)
        assertNotNull(classify(file("大.epub", size = Library.MAX_BYTES + 1L))!!.blocked)
    }

    @Test fun deliveryChannelOutranksGenericFolderButNeverComesFromTitle() {
        val cases = mapOf(
            "本机/Download/微信/小说" to BookOrigin.WeChat,
            "Android/media/com.tencent.mm/MicroMsg/Download" to BookOrigin.WeChat,
            "tencent/QQfile_recv/Download" to BookOrigin.QQ,
            "Download/QQBrowser" to BookOrigin.Browser,
            "百度网盘/Books" to BookOrigin.Cloud,
            "Download/夸克网盘" to BookOrigin.Cloud,
            "Documents/Telegram/Telegram Documents" to BookOrigin.Chat,
            "Bluetooth" to BookOrigin.Transfer,
            "Download/Books" to BookOrigin.Download,
            "Documents/小说" to BookOrigin.Books,
            "书库/古代" to BookOrigin.Books,
            "Documents" to BookOrigin.Documents,
            "MyQQHistory/未分类" to BookOrigin.Other
        )
        for ((path, expected) in cases) assertEquals(path, expected, candidate("微信使用指南.epub", path).origin)
    }

    @Test fun ranksBooksFirstWithoutHidingSmallOrOfficeFiles() {
        val files = listOf(
            candidate("《运河》全本.txt","电子书",550_000), candidate("秘密.epub","下载"),
            candidate("财务报销发票.pdf","Download",1_400_000), candidate("README.txt","图书",400_000),
            candidate("故障日志.txt","微信",5_000_000), candidate("长文.txt","Download",700_000),
            candidate("纸船.pdf","书库",3_000_000), candidate("小诗.txt","散页",88)
        )
        val groups = scanGroups(files, ScanGrouping.Priority)
        assertEquals(listOf("优先推荐","其他文件"), groups.map { it.title })
        assertEquals(setOf("《运河》全本.txt","秘密.epub","长文.txt","纸船.pdf"),
            groups.first().items.map { it.file.name }.toSet())
        assertEquals(8, groups.sumOf { it.items.size })
        assertTrue(groups.flatMap { it.items }.all { it.reason.isNotBlank() })
        assertEquals(groups, scanGroups(files.reversed(), ScanGrouping.Priority))
    }

    @Test fun groupsKeepSameNameInDifferentLocationsAndSupportCombinedFilters() {
        val a = candidate("河流.epub","Download/QQfile_recv")
        val b = candidate("河流.epub","Download/WeChat")
        val c = candidate("receipt.txt","Download/WeChat")
        val files = listOf(c, b, a)
        assertEquals(2, scanGroups(files, ScanGrouping.Source).size)
        assertEquals(2, scanGroups(files, ScanGrouping.Format).size)
        assertEquals(2, scanGroups(files, ScanGrouping.Folder).size)
        assertEquals(listOf(b), filterFound(files, "微信", ScanFormat.EPUB))
        assertEquals(listOf(a), filterFound(files, "qqFILE", null))
        assertEquals(listOf(b), filterFound(files, "", null, setOf(b.file.key)))
        assertEquals(2, filterFound(files, "河流", null).size)
        assertTrue(filterFound(files,"",null, emptySet()).isEmpty())
    }
}
