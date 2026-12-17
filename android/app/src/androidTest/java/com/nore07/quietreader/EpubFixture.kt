package com.nore07.quietreader

import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Small original EPUB 2/3 fixtures. No external books or network are used in tests. */
object EpubFixture {
    const val sentence = "每一盏灯都要等一个归人。"
    fun create(
        version: Int,
        extra: Map<String, ByteArray> = emptyMap(),
        metadata: String = "",
        body: String? = null,
        picture: ByteArray? = null,
        mixed: Boolean = false
    ): ByteArray {
        val buffer = ByteArrayOutputStream()
        val title = if (version == 2) "潮声入夜" else "云间邮局"
        val layout = if (mixed) """properties="rendition:layout-pre-paginated"""" else ""
        val text = body ?: buildString {
            append("""<h1 id="start">第一章 夜航</h1><p id="first">$sentence</p>""")
            repeat(26) { append("<p>第" + (it + 1) + "段。小舟把信放在木桌上，风吹过海岸，远处的渡轮正靠岸。阿舟说，等天亮再出发吧。</p>") }
            append("""<h2 id="pier">水边的灯</h2><p id="second">$sentence</p>""")
            append("""<p><img src="../images/light.png" alt="远处的灯"/></p>""")
            append("""<p>陆行舟望着灯影。<a href="note.xhtml#n1">注一</a></p>""")
            repeat(10) { append("<p>清晨的雾离开海面，风从桅杆边掠过，天际出现了几缕淡紫色的云。</p>") }
        }
        fun xhtml(name: String, inner: String) = """<?xml version="1.0" encoding="UTF-8"?>
            <html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops">
            <head><title>$name</title></head><body>$inner</body></html>"""
        ZipOutputStream(buffer).use { zip ->
            fun entry(name: String, data: ByteArray) {
                val e = ZipEntry(name)
                if (name == "mimetype") {
                    e.method = ZipEntry.STORED
                    e.size = data.size.toLong()
                    e.crc = CRC32().apply { update(data) }.value
                }
                zip.putNextEntry(e)
                zip.write(data)
                zip.closeEntry()
            }
            fun put(name: String, data: String) = entry(name, data.trimIndent().toByteArray())
            put("mimetype", "application/epub+zip")
            put("META-INF/container.xml", """<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                <rootfiles><rootfile full-path="OPS/book.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""")
            val navItem = if (version == 2) """<item id="nav" href="toc.ncx" media-type="application/x-dtbncx+xml"/>"""
                else """<item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>"""
            val imageAttr = if (version == 3) """properties="cover-image"""" else ""
            val toc = if (version == 2) """toc="nav"""" else ""
            put("OPS/book.opf", """<package unique-identifier="uid" xmlns="http://www.idpf.org/2007/opf" version="$version.0">
                <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                <dc:identifier id="uid">urn:quietreader:fixture-$version</dc:identifier><dc:language>zh-CN</dc:language>
                <dc:title>$title</dc:title><dc:creator>云渡</dc:creator><meta name="cover" content="lamp"/>$metadata</metadata>
                <manifest>$navItem
                <item id="c" href="text/main.xhtml" media-type="application/xhtml+xml"/>
                <item id="n" href="text/note.xhtml" media-type="application/xhtml+xml"/>
                <item id="lamp" href="images/light.png" $imageAttr media-type="image/png"/></manifest>
                <spine $toc><itemref idref="c" $layout/><itemref idref="n"/></spine></package>""")
            if (version == 2) put("OPS/toc.ncx", """<ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1">
                <head/><docTitle><text>$title</text></docTitle><navMap>
                <navPoint id="a" playOrder="1"><navLabel><text>第一章 夜航</text></navLabel><content src="text/main.xhtml#start"/>
                <navPoint id="b" playOrder="2"><navLabel><text>水边的灯</text></navLabel><content src="text/main.xhtml#pier"/></navPoint></navPoint>
                <navPoint id="c" playOrder="3"><navLabel><text>尾注</text></navLabel><content src="text/note.xhtml"/></navPoint>
                </navMap></ncx>""")
            else put("OPS/nav.xhtml", xhtml("目录", """<nav epub:type="toc"><ol>
                <li><a href="text/main.xhtml#start">第一章 夜航</a><ol><li><a href="text/main.xhtml#pier">水边的灯</a></li></ol></li>
                <li><a href="text/note.xhtml">尾注</a></li></ol></nav>"""))
            put("OPS/text/main.xhtml", xhtml("第一章 夜航", text))
            put("OPS/text/note.xhtml", xhtml("尾注", """<h1>尾注</h1><p id="n1">注一，渡口的旧名。<a href="main.xhtml#second">回到原文</a></p>"""))
            entry("OPS/images/light.png", picture ?: Base64.getDecoder().decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII="))
            extra.forEach { (key, data) -> entry(key, data) }
        }
        return buffer.toByteArray()
    }
}
