package com.nore07.quietreader

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.net.URLDecoder
import java.util.zip.ZipFile
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser

private val urlScheme = Regex("^[A-Za-z][A-Za-z0-9+.\\-]*:")
private fun unescape(text: String) = runCatching {
    URLDecoder.decode(text.replace("+", "%2B"), "UTF-8")
}.getOrNull()

/** Resolve inside the publication only. ZIP entry names are never passed to the file system. */
fun bookPath(base: String, href: String): String? {
    if (href.length > 2048) return null
    val path = unescape(href.substringBefore('#').substringBefore('?').trim()) ?: return null
    if (path.isEmpty()) return base.ifBlank { null }
    if (path.startsWith('/') || urlScheme.containsMatchIn(path) || '\\' in path || path.any { it < ' ' }) return null
    val parts = base.substringBeforeLast('/', "").split('/').filter { it.isNotEmpty() }.toMutableList()
    for (part in path.split('/')) {
        when (part) {
            "", "." -> Unit
            ".." -> if (parts.isEmpty()) return null else parts.removeAt(parts.lastIndex)
            else -> parts.add(part)
        }
    }
    return parts.joinToString("/").takeIf { it.isNotBlank() }
}

internal fun destination(base: String, href: String): Destination? {
    if (href.isBlank()) return null
    return Destination(bookPath(base, href) ?: return null, unescape(href.substringAfter('#', "")) ?: return null)
}

internal fun Element.namePart() = normalName().substringAfter(':')
internal fun Element.descendants(tag: String) = getAllElements().filter { it.namePart() == tag }
internal fun Element.firstTag(tag: String) = getAllElements().firstOrNull { it.namePart() == tag }

internal class EpubArchive(file: File) : Closeable {
    val zip = ZipFile(file)
    private var remaining = 20 * 1024 * 1024

    init {
        try {
            require(zip.size() in 1..6000) { "EPUB 内部文件数量异常" }
            val names = HashSet<String>()
            var expanded = 0L
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                val name = entry.name.removeSuffix("/")
                require(name.length in 1..1024 && '\\' !in name && ':' !in name && name.none { it < ' ' } &&
                    name.split('/').none { it == "." || it == ".." || it.isEmpty() } && names.add(name)) {
                    "EPUB 含有不安全或重复的路径"
                }
                require(entry.size in 0..(24L * 1024 * 1024) && entry.compressedSize >= 0 &&
                    (entry.size < 1024 * 1024 || entry.size <= 250L * entry.compressedSize)) {
                    "EPUB 内部文件过大或压缩率异常"
                }
                expanded += entry.size
                require(expanded <= 128L * 1024 * 1024) { "EPUB 展开后超过 128 MiB" }
                require(!name.equals("META-INF/encryption.xml", true)) { "暂不支持含加密资源的 EPUB" }
            }
        } catch (error: Exception) {
            zip.close()
            throw error
        }
    }

    fun has(path: String) = zip.getEntry(path)?.isDirectory == false

    fun xml(path: String, limit: Int = 2 * 1024 * 1024): Element {
        val entry = requireNotNull(zip.getEntry(path)) { "EPUB 缺少目录或正文文件" }
        require(entry.size in 1..minOf(limit, remaining).toLong()) { "EPUB 正文为空或超过处理上限" }
        val data = ByteArrayOutputStream(entry.size.toInt())
        zip.getInputStream(entry).use { input ->
            val bytes = ByteArray(16 * 1024)
            while (true) {
                val count = input.read(bytes)
                if (count < 0) break
                require(count + data.size() <= entry.size) { "EPUB 资源长度异常" }
                data.write(bytes, 0, count)
            }
        }
        require(data.size().toLong() == entry.size) { "EPUB 文件内容不完整" }
        remaining -= data.size()
        // jsoup's XML parser does not load remote DTDs or execute scripts.
        val markup = data.toString("UTF-8").removePrefix("\uFEFF")
        require(!markup.contains("<!ENTITY", true) && markup.count { it == '<' } < 70_000) { "EPUB 标记过于复杂" }
        return Jsoup.parse(markup, "", Parser.xmlParser())
    }

    override fun close() = zip.close()
}
