package com.nore07.quietreader

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset

class TextDecodingError : IllegalArgumentException("未能识别文本编码，请手动选择")

object TextBook {
    val encodings = listOf("auto", "UTF-8", "UTF-16", "UTF-16LE", "UTF-16BE", "GB18030", "GBK")
    private const val NUM = "0-9０-９零〇一二三四五六七八九十百千万亿两壹贰叁肆伍陆柒捌玖拾佰仟"
    private val heading = Regex(
        """[【\[]?(?:(?:正文|VIP卷)?\s*第\s*[$NUM]+\s*[章回节卷部篇集幕话]|卷\s*[$NUM]+|""" +
            """序章|序言|前言|序幕|引子|楔子|尾声|后记|终章|番外(?:篇)?[$NUM]*|大结局)[】\]]?""" +
            """(?:[\s　:：、.\-—·【（《]+.{1,52}|[^\s，。！？；,:;.!?、]{1,18})?"""
    )
    private val englishHeading = Regex(
        """(?i)(?:(?:chapter|part|book|volume)\s+(?:\d+|[ivxlcdm]+|one|two|three|four|five|six|seven|eight|nine|ten)|prologue|epilogue)(?:[\s:.–—-]+.{0,50})?"""
    )

    fun decode(bytes: ByteArray, encoding: String = "auto"): Document {
        require(bytes.isNotEmpty()) { "书中没有正文" }
        require(encoding in encodings) { "不支持该编码" }
        val prefix = String(bytes, 0, minOf(bytes.size, 8), Charsets.ISO_8859_1)
        require(listOf("%PDF-", "PK\u0003\u0004", "\u0089PNG", "GIF8", "\u00ff\u00d8\u00ff").none { prefix.startsWith(it) }) {
            "文件内容不是 TXT 文本"
        }
        val detected = when {
            encoding != "auto" -> listOf(encoding)
            prefix.startsWith("\u00ff\u00fe") || prefix.startsWith("\u00fe\u00ff") -> listOf("UTF-16")
            '\u0000' in prefix && bytes.size % 2 == 0 -> {
                val even = (0 until minOf(bytes.size, 512) step 2).count { bytes[it].toInt() == 0 }
                val odd = (1 until minOf(bytes.size, 512) step 2).count { bytes[it].toInt() == 0 }
                if (odd > even * 2) listOf("UTF-16LE") else if (even > odd * 2) listOf("UTF-16BE") else emptyList()
            }
            else -> listOf("UTF-8", "GB18030", "GBK")
        }
        for (name in detected) {
            val text = try {
                Charset.forName(name).newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
            } catch (_: CharacterCodingException) {
                continue
            }
            if (text.any { it < ' ' && it !in "\t\r\n\u000c" }) continue
            val clean = text.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r','\n').replace('\u000c','\n')
            require(clean.isNotBlank()) { "书中没有正文" }
            return Document(split(clean), encoding = name)
        }
        throw TextDecodingError()
    }

    private fun split(text: String): List<Chapter> {
        val chapters = mutableListOf<Chapter>()
        var start = 0
        var cursor = 0
        var title = "正文"
        while (cursor < text.length) {
            val end = text.indexOf('\n', cursor).let { if (it < 0) text.length else it }
            if (end - cursor in 1..76 && chapters.size < 20_000) {
                val line = text.substring(cursor, end).trim()
                if (line.isNotEmpty() && line.last() !in "。；;！？!?" &&
                    (heading.matches(line) || englishHeading.matches(line))) {
                    if (cursor > start && text.substring(start, cursor).isNotBlank()) {
                        chapters += Chapter(title, text.substring(start, cursor))
                        start = cursor
                    }
                    title = line
                }
            }
            cursor = end + 1
        }
        chapters += Chapter(title, text.substring(start))
        return chapters
    }
}
