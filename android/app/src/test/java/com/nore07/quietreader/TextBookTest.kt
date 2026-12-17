package com.nore07.quietreader

import org.junit.Assert.*
import org.junit.Test

class TextBookTest {
    @Test fun chineseEncodingsAndHeadings() {
        val content = "前言\r\n第一章 启程\r\n提到第十二章的事。\r\n第二章 归来\r\n小舟。"
        for (charset in listOf("UTF-8","UTF-16","GBK","GB18030")) {
            val doc = TextBook.decode(content.toByteArray(charset(charset)))
            assertEquals(listOf("前言", "第一章 启程", "第二章 归来"), doc.chapters.map { it.title })
            assertEquals(content.replace("\r\n","\n"), doc.chapters.joinToString("") { it.text })
        }
    }

    @Test fun preservesTextWhenThereIsNoHeading() {
        val content = "没有章节的长文。𠀀\n".repeat(4500)
        val doc = TextBook.decode(content.toByteArray())
        assertEquals(1, doc.chapters.size)
        assertEquals("正文",doc.chapters[0].title)
        assertEquals(content,doc.chapters[0].text)
    }

    @Test fun malformedPayloadDoesNotProduceAnEmptyBook() {
        listOf(byteArrayOf(), byteArrayOf(0,1,2,3,0,0), "  \r\n ".toByteArray(), "%PDF-1.4".toByteArray()).forEach {
            assertThrows(IllegalArgumentException::class.java) { TextBook.decode(it) }
        }
    }

    @Test fun manualEncodingAndBom() {
        assertEquals("静读", TextBook.decode("\uFEFF静读".toByteArray()).chapters.single().text)
        assertEquals("𠀀雨",TextBook.decode("𠀀雨".toByteArray(charset("GB18030")),"GB18030").chapters.single().text)
        // GBK 华 starts with 0xbb, a UTF-8 continuation byte without a leading byte.
        val gbk = byteArrayOf(0xbb.toByte(), 0xaa.toByte())
        assertEquals("华", TextBook.decode(gbk, "GBK").chapters.single().text)
        assertThrows(IllegalArgumentException::class.java) { TextBook.decode(gbk, "UTF-8") }
    }
}
