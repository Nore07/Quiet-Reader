package com.nore07.quietreader

import org.junit.Assert.*
import org.junit.Test

class TermTest {
    private val person = Term("a", "陆行舟", "渡口的船夫", listOf("阿舟", "小舟"))

    @Test fun primaryAliasAndNoteResolveToOneEntryAndRenameStopsOldMatches() {
        val terms = listOf(person, Term("a", "灯塔", "陆行舟常去的地方"))
        assertEquals(person, filterTerms(terms, "小舟").first())
        assertEquals(person, filterTerms(terms, "船夫").single())
        assertEquals(person, filterTerms(terms.reversed(), "陆行").first())
        val changed = person.copy(name = "陆舟", note = "更新")
        val marks = TermIndex(listOf(changed)).matches("陆行舟遇到陆舟，小舟看着阿舟。")
        assertEquals(listOf("陆舟", "小舟", "阿舟"), marks.map { it.name })
        assertTrue(marks.all { it.term.note == "更新" })
    }

    @Test fun longestLiteralVariantsAreCaseInsensitiveAndNeverOverlap() {
        val names = listOf(Term("a", "长安"), Term("a", "长安城", aliases = listOf("A+B", "Luke")))
        val text = "在长安城看长安，A+B，aab，lUkE。"
        val marks = TermIndex(names).matches(text)
        assertEquals(listOf("长安城", "长安", "A+B", "Luke"), marks.map { it.name })
        assertEquals("长安城", text.substring(marks.first().start, marks.first().end))
        assertThrows(IllegalArgumentException::class.java) {
            validateTerm(names.first().copy(aliases = listOf("luke")), names)
        }
        assertThrows(IllegalArgumentException::class.java) { validateTerm(person.copy(name = "小舟"), listOf(person)) }
        assertEquals(listOf("甲", "乙", "丙"), parseAliases("甲；乙\n丙"))
    }

    @Test fun inheritConflictsIncludeBothNamesAndAliases() {
        val incoming = listOf(person, Term("a", "白帆", aliases = listOf("Luke")), Term("a", "渡口"))
        val current = listOf(Term("b", "商人", aliases = listOf("luke")))
        val plan = planInheritance(incoming, current)
        assertEquals(listOf("陆行舟", "渡口"), plan.accepted.map { it.name })
        assertEquals("白帆", plan.skipped.single().name)
    }

    @Test fun undoOnlyAppliesToSameVisitAndUnchangedRecord() {
        val copy = person.copy(aliases = person.aliases + "阿陆", revision = person.revision + 1)
        val undo = AliasUndo(4, 7, person, copy)
        assertTrue(undo.allowed(4, 7, copy))
        assertFalse(undo.allowed(5, 7, copy))
        assertFalse(undo.allowed(4, 8, copy))
        assertFalse(undo.allowed(4, 7, copy.copy(note = "已改")))
        assertFalse(undo.allowed(4, 7, copy.copy(bookId = "b")))
    }
}
