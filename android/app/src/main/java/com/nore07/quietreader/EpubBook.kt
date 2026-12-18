package com.nore07.quietreader

import android.graphics.Bitmap
import java.io.File
import java.io.IOException
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

private data class Item(val path: String, val media: String, val properties: Set<String>)
private data class Publication(
    val path: String, val root: Element, val items: Map<String, Item>, val images: Set<String>
)

object EpubBook {
    fun read(file: File): Document = try {
        EpubArchive(file).use(::parse)
    } catch (_: IOException) {
        throw IllegalArgumentException("EPUB 文件不完整或无法解压")
    }

    /** A result row needs the package and the cover only, never chapter bodies or pagination. */
    fun preview(file: File): Bitmap? = try {
        if (file.length() !in 1L..Library.MAX_BYTES.toLong()) null else EpubArchive(file).use { archive ->
            coverPath(archive, publication(archive))?.let { EpubImages.thumbnail(archive.zip, it) }
        }
    } catch (_: Exception) { null }

    private fun publication(archive: EpubArchive): Publication {
        val container = archive.xml("META-INF/container.xml", 128 * 1024)
        val rootPath = container.firstTag("rootfile")?.attr("full-path").orEmpty()
        val opfPath = requireNotNull(bookPath("", rootPath)) { "无法读取 EPUB 根目录" }
        val opf = archive.xml(opfPath)
        val root = requireNotNull(opf.firstTag("package")) { "EPUB 缺少书籍信息" }
        val items = mutableMapOf<String, Item>()
        root.firstTag("manifest")?.descendants("item")?.forEach { item ->
            val path = bookPath(opfPath, item.attr("href")) ?: return@forEach
            val props = item.attr("properties").split(Regex("\\s+")).toSet()
            items[item.id()] = Item(path, item.attr("media-type"), props)
        }
        val images = items.values.asSequence().filter { it.media.startsWith("image/") && archive.has(it.path) }
            .map { it.path }.toSet()
        return Publication(opfPath, root, items, images)
    }

    private fun coverPath(archive: EpubArchive, book: Publication): String? {
        val (path, root, items, images) = book
        val legacyId = root.firstTag("metadata")?.descendants("meta")
            ?.firstOrNull { it.attr("name").equals("cover", true) }?.attr("content")?.trim()
        val guide = root.firstTag("guide")?.descendants("reference")
            ?.firstOrNull { it.attr("type").equals("cover", true) }?.attr("href")?.let { bookPath(path, it) }
        val declared = listOfNotNull(items.values.firstOrNull { "cover-image" in it.properties }?.path,
            items[legacyId]?.path, guide)
        declared.firstOrNull { it in images && !it.endsWith(".svg", true) }?.let { return it }
        // Older books sometimes wrap the cover in a title page with <img> or SVG <image>.
        val conventional = items.filter { (id, item) ->
            id.lowercase() in coverNames || item.path.substringAfterLast('/').substringBeforeLast('.').lowercase() in coverNames
        }.values.map { it.path }
        val candidates = (declared + conventional).distinct()
        for (candidate in candidates.take(8)) {
            if (candidate in images && !candidate.endsWith(".svg", true)) return candidate
            if (!archive.has(candidate)) continue
            val wrapper = try { archive.xml(candidate, 256 * 1024) } catch (_: Exception) { continue }
            for (tag in wrapper.getAllElements()) {
                if (tag.namePart() != "img" && tag.namePart() != "image") continue
                val link = tag.attr("src").ifBlank { tag.attr("xlink:href") }.ifBlank { tag.attr("href") }
                val resolved = bookPath(candidate, link)
                if (resolved in images) return resolved
            }
        }
        return null
    }

    private val coverNames = setOf("cover", "cover-image", "coverimage", "cover_img", "coverpage", "titlepage", "封面")

    private fun parse(archive: EpubArchive): Document {
        val publication = publication(archive)
        val (_, root, items, imagePaths) = publication
        val metadata = root.firstTag("metadata")
        val metas = metadata?.descendants("meta").orEmpty()
        require(metas.none {
            (it.attr("property") == "rendition:layout" && it.text() == "pre-paginated") ||
                (it.attr("name") == "fixed-layout" && it.attr("content") == "true")
        }) { "暂不支持固定版式 EPUB，请使用可重排版本" }
        val spine = requireNotNull(root.firstTag("spine")) { "EPUB 缺少阅读顺序" }
        val refs = spine.descendants("itemref")
        require(refs.size in 1..3000) { "EPUB 章节缺失或数量超限" }
        val fixedCount = refs.count { "layout-pre-paginated" in it.attr("properties") }
        require(fixedCount < refs.size) { "暂不支持全书固定版式，请使用可重排 EPUB" }
        val cover = coverPath(archive, publication).orEmpty()
        val chapters = mutableListOf<Chapter>()
        var length = 0L
        val seen = hashSetOf<String>()
        refs.forEachIndexed { index, ref ->
            val item = requireNotNull(items[ref.attr("idref")]) { "EPUB 章节引用无效" }
            require(item.media in listOf("application/xhtml+xml", "text/html", "application/xml")) { "暂不支持此 EPUB 的正文格式" }
            if (!seen.add(item.path)) return@forEachIndexed
            val xml = archive.xml(item.path)
            val chapter = Extractor(item.path, imagePaths).chapter(xml, index) ?: return@forEachIndexed
            length += chapter.text.length
            require(length <= 10_000_000) { "EPUB 正文字数超过处理上限" }
            chapters += chapter
        }
        val doc = Document(chapters, title = metadata?.firstTag("title")?.text().orEmpty().take(200),
            author = metadata?.descendants("creator").orEmpty().take(4).joinToString("、") { it.text() }.take(160),
            cover = cover, mixedLayout = fixedCount > 0)
        val nav = items.values.firstOrNull { "nav" in it.properties }
            ?: items[spine.attr("toc")] ?: items.values.firstOrNull { it.media == "application/x-dtbncx+xml" }
        if (nav == null || !archive.has(nav.path)) return doc
        val navigation = archive.xml(nav.path)
        val rows = mutableListOf<ContentsEntry>()
        fun append(name: String, href: String, depth: Int) {
            val position = destination(nav.path, href)?.let { doc.follow(it) } ?: return
            if (name.isNotBlank() && rows.size < 6000) rows += ContentsEntry(name.trim().take(160), depth.coerceIn(0, 8), position)
        }
        if (nav.media == "application/x-dtbncx+xml") {
            navigation.descendants("navpoint").forEach { point ->
                val name = point.children().firstOrNull { it.namePart() == "navlabel" }?.text().orEmpty()
                val src = point.children().firstOrNull { it.namePart() == "content" }?.attr("src").orEmpty()
                append(name, src, point.parents().count { it.namePart() == "navpoint" })
            }
        } else {
            val navs = navigation.descendants("nav")
            val toc = navs.firstOrNull { it.attr("epub:type").split(' ').contains("toc") || it.attr("role") == "doc-toc" }
                ?: navs.firstOrNull()
            toc?.descendants("a")?.forEach {
                append(it.text(), it.attr("href"), it.parents().count { parent -> parent.namePart() == "li" } - 1)
            }
        }
        return doc.copy(toc = rows)
    }
}

/** A single normalized text stream gives pagination, touch targets and quotations the same offsets. */
private class Extractor(private val path: String, private val imagePaths: Set<String>) {
    private val text = StringBuilder()
    private val anchors = mutableMapOf<String, Int>()
    private val links = mutableListOf<BookLink>()
    private val pictures = mutableListOf<Illustration>()
    private val headings = mutableListOf<Heading>()
    private var space = false

    companion object {
        val blocks = setOf("address", "article", "aside", "blockquote", "div", "figcaption", "figure", "footer", "header",
            "h1", "h2", "h3", "h4", "h5", "h6", "hr", "li", "p", "pre", "section", "tr", "dt", "dd")
        val omit = setOf("script", "style", "iframe", "object", "head", "noscript", "video", "audio", "form", "template")
        val hidden = Regex("""display\s*:\s*none|visibility\s*:\s*hidden""", RegexOption.IGNORE_CASE)
    }

    private fun newline() {
        if (text.isNotEmpty() && text.last() != '\n') text.append('\n')
        space = false
    }

    private fun visit(node: Node, depth: Int, pre: Boolean = false) {
        require(depth < 96) { "EPUB 段落嵌套过深" }
        if (node is TextNode) {
            val value = node.wholeText
            for (c in value) {
                if (!pre && c in " \t\r\n") {
                    space = text.isNotEmpty() && text.last() != '\n'
                } else {
                    if (space) text.append(' ')
                    space = false
                    if (c != '\r') text.append(c)
                }
            }
            return
        }
        if (node !is Element) return
        val tag = node.namePart()
        if (tag in omit || node.hasAttr("hidden") || hidden.containsMatchIn(node.attr("style"))) return
        if (tag in blocks || tag == "br" || tag == "img" || tag == "image") newline()
        val id = node.id().ifBlank { node.attr("name") }
        if (id.isNotBlank() && id.length <= 256) anchors.putIfAbsent(id, text.length)
        val start = text.length
        when (tag) {
            "img", "image" -> {
                val src = node.attr("src").ifBlank { node.attr("xlink:href") }.ifBlank { node.attr("href") }
                val alt = node.attr("alt").trim().take(100)
                val resolved = bookPath(path, src)
                if (resolved != null && resolved in imagePaths) {
                    pictures += Illustration(start, resolved, alt)
                    text.append('\uFFFC')
                } else if (alt.isNotBlank()) text.append("〔").append(alt).append("〕")
                newline()
                return
            }
            "td", "th" -> if (start != 0 && text.last() != '\n') text.append('　')
        }
        node.childNodes().forEach { visit(it, depth + 1, pre || tag == "pre") }
        if (text.length > start) {
            if (tag == "a") destination(path, node.attr("href"))?.let {
                links += BookLink(start, text.length, it)
            }
            if (tag.length == 2 && tag[0] == 'h' && tag[1] in '1'..'6') {
                headings += Heading(start, text.length, tag[1].digitToInt())
            }
        }
        if (tag in blocks) newline()
    }

    fun chapter(xml: Element, index: Int): Chapter? {
        val body = requireNotNull(xml.firstTag("body")) { "EPUB 章节不含正文" }
        visit(body, 0)
        val value = text.toString().trimEnd()
        if (value.isBlank()) return null
        val title = headings.firstOrNull()?.let { text.substring(it.start, it.end).trim() }.orEmpty()
            .ifBlank { xml.firstTag("title")?.text().orEmpty() }.ifBlank { "第 " + (index + 1) + " 节" }
        return Chapter(title.take(160), value, path, anchors, links, pictures, headings)
    }
}
