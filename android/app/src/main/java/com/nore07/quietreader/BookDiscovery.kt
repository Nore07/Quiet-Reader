package com.nore07.quietreader

import java.util.Locale

enum class ScanFormat(val extension: String, val mime: String, val limit: Int) {
    EPUB("epub", "application/epub+zip", Library.MAX_BYTES),
    TXT("txt", "text/plain", Library.MAX_BYTES),
    PDF("pdf", "application/pdf", Library.MAX_PDF_BYTES);

    companion object {
        val all = entries.toSet()
        fun detect(name: String, mime: String?): ScanFormat? {
            val ext = name.substringAfterLast('.', "")
            if (ext.isNotEmpty()) return entries.find { ext.equals(it.extension, true) }
            return entries.find { mime?.substringBefore(';')?.trim().equals(it.mime, true) }
        }
    }
}

/** Metadata only. Locations and selections stay in memory for the lifetime of the scan. */
data class ScanFile(
    val key: String, val location: String, val name: String, val folder: String,
    val size: Long?, val mime: String? = null, val modified: Long = 0
)

enum class BookOrigin(val label: String, vararg val directoryNames: String) {
    WeChat("微信", "wechat", "weixin", "微信", "微信文件", "micromsg", "com.tencent.mm", "weixinfiles", "wechatfiles"),
    QQ("QQ", "qq", "qqfilerecv", "qqfile", "qq文件", "tim", "timfilerecv", "com.tencent.mobileqq", "com.tencent.tim"),
    Cloud("网盘", "网盘", "百度网盘", "baidunetdisk", "baidunetdiskdownload", "百度云", "baiduyun",
        "quarkpan", "夸克网盘", "阿里云盘", "aliyundrive", "alipan", "迅雷", "onedrive", "坚果云", "dropbox",
        "com.baidu.netdisk", "com.alicloud.databox", "115", "天翼云盘", "中国移动云盘", "华为云空间"),
    Browser("浏览器", "browser", "浏览器", "qqbrowser", "ucdownloads", "ucbrowser", "via", "quark", "chrome",
        "firefox", "qq浏览器", "夸克浏览器", "华为浏览器", "com.android.chrome", "com.tencent.mtt"),
    Chat("其他聊天应用", "telegram", "telegramdocuments", "org.telegram.messenger", "whatsapp",
        "whatsappdocuments", "com.whatsapp", "飞书", "feishu", "dingtalk", "钉钉", "企业微信", "wxwork"),
    Transfer("蓝牙与互传", "bluetooth", "蓝牙", "蓝牙接收", "互传", "quickshare", "huaweishare", "milink",
        "mishare", "shareit", "附近分享", "手机克隆", "nearbyshare"),
    Reading("阅读应用", "ireader", "掌阅", "微信读书", "weread", "kindle", "calibre", "moonreader", "legado",
        "阅读", "静读", "quietreader", "com.tencent.weread", "番茄小说", "多看阅读", "duokan", "阅读器"),
    Download("下载目录", "download", "downloads", "下载", "下载目录"),
    Books("书籍目录", "书籍", "小说", "书库", "电子书", "图书", "books", "ebooks", "ebook", "novels", "epub", "书架"),
    Documents("文档目录", "documents", "document", "文档", "我的文档", "docs"),
    Other("其他位置");

    companion object {
        private val names = entries.flatMap { origin -> origin.directoryNames.map { it to origin } }.toMap()
        private val separators = Regex("""[\s_-]""")
        fun inFolder(folder: String): Set<BookOrigin> = folder.split('/', '\\').mapNotNullTo(mutableSetOf()) {
            names[it.lowercase(Locale.ROOT).replace(separators, "")]
        }
    }
}

enum class ScanGrouping(val label: String) {
    Priority("推荐优先"), Source("按来源"), Format("按格式"), Folder("按文件夹")
}

data class FoundBook(
    val file: ScanFile, val format: ScanFormat, val origin: BookOrigin, val score: Int, val reason: String,
    val blocked: String?, val companionImage: ScanFile? = null
) {
    val importName get() = if (file.name.endsWith("." + format.extension, true)) file.name
        else file.name.trimEnd('.') + "." + format.extension
    val recommended get() = score >= 60 && blocked == null
}

private val bookTitle = Regex("""《[^》]+》|全集|合订本|完整版|完结|全本|修订版|典藏版|电子书|长篇|小说|文集|散文集|第[零〇一二三四五六七八九十百千\d]+[部卷册章回]|[著编译]$|[（(]全[^）)]*册[)）]""")
private val technical = Regex("""(?i)(?:^|[_. -])(?:readme|licen[cs]es?|log|crash|debug|trace|changelog|config|manifest|notice|backup|privacy|dump|error|version)(?:[_. -]|\d|$)|日志|隐私政策|用户协议|更新说明|崩溃记录|错误报告""")
private val office = Regex("""(?i)收据|发票|报销|会议纪要|申请表|对账单|简历|报价单|考勤表|合同|通知单|验证码|invoice|receipt|résumé""")

/** Source is a directory hint, never an assertion about the author or sending app. */
fun classify(file: ScanFile, formats: Set<ScanFormat> = ScanFormat.all): FoundBook? {
    if (file.name.isBlank() || file.name.startsWith('.')) return null
    val type = ScanFormat.detect(file.name, file.mime)?.takeIf { it in formats } ?: return null
    val sources = BookOrigin.inFolder(file.folder)
    val origin = sources.minByOrNull { it.ordinal } ?: BookOrigin.Other
    val inLibrary = BookOrigin.Books in sources || BookOrigin.Reading in sources
    val blocked = when {
        file.size == 0L -> "空文件"
        file.size != null && file.size > type.limit -> "超过 " + type.limit / (1024 * 1024) + " MiB"
        else -> null
    }
    val stem = file.name.substringBeforeLast('.')
    val size = file.size ?: -1L
    val longText = type == ScanFormat.TXT && size >= 128 * 1024
    val substantialPdf = type == ScanFormat.PDF && size >= 512 * 1024
    val hasTitle = bookTitle.containsMatchIn(stem)
    var score = when (type) {
        ScanFormat.EPUB -> 95
        ScanFormat.TXT -> if (longText) 63 else if (size in 1..4095L) 13 else 32
        ScanFormat.PDF -> if (substantialPdf) 46 else 28
    }
    if (hasTitle) score += 47
    if (inLibrary) score += 34
    val reason = when {
        technical.containsMatchIn(stem) && type != ScanFormat.EPUB -> { score = 2; "可能是说明或日志" }
        office.containsMatchIn(stem) && type != ScanFormat.EPUB -> { score = 7; "可能是办公文件" }
        type == ScanFormat.EPUB -> "电子书格式"
        hasTitle -> "文件名含书名或卷册"
        inLibrary -> "位于书籍目录"
        longText -> "较长的文本"
        substantialPdf -> "较大的 PDF"
        type == ScanFormat.TXT && size in 1..4095L -> "短文本"
        else -> "可读文档"
    }
    return FoundBook(file, type, origin, score, reason, blocked)
}

data class ScanGroup(val title: String, val items: List<FoundBook>)

fun filterFound(
    items: List<FoundBook>, keyword: String, format: ScanFormat?, allowed: Set<String>? = null
): List<FoundBook> {
    val query = keyword.trim()
    return items.filter { item ->
        (format == null || item.format == format) && (allowed == null || item.file.key in allowed) &&
            (query.isEmpty() || item.file.name.contains(query, true) || item.file.folder.contains(query, true) ||
                item.origin.label.contains(query, true))
    }
}

private val bestFirst = compareBy<FoundBook> { it.blocked != null }
    .thenByDescending { it.score }.thenByDescending { it.file.modified }
    .thenBy { it.file.name }.thenBy { it.file.key }

fun scanGroups(items: List<FoundBook>, grouping: ScanGrouping): List<ScanGroup> =
    items.sortedWith(bestFirst).groupBy {
        when (grouping) {
            ScanGrouping.Priority -> when {
                it.blocked != null -> "暂不可导入"
                it.recommended -> "优先推荐"
                else -> "其他文件"
            }
            ScanGrouping.Format -> it.format.name
            ScanGrouping.Source -> it.origin.label
            ScanGrouping.Folder -> it.file.folder
        }
    }.map { ScanGroup(it.key, it.value) }
