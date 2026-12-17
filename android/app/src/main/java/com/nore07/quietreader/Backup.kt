package com.nore07.quietreader

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.Callable
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

private const val BACKUP_LIMIT = 12 * 1024 * 1024
private const val FORMAT = "quietreader.offline"
private const val BAD_BACKUP = "备份不完整、已损坏或版本不受支持"
private const val TOO_LARGE = "备份过大，请选择 12 MiB 以内的文件"

data class SavedMark(val position: Position, val note: String)
data class SavedReading(
    val id: String, val encoding: String, val position: Position,
    val atEnd: Boolean, val notes: List<SavedMark>, val terms: List<Term>
)

data class BackupPreview(
    val books: List<SavedReading>, val unmatched: Int, val withLocalNotes: Int, val appearance: Appearance
) {
    val matches get() = books.size
    val bookmarks get() = books.sumOf { it.notes.size }
    val terms get() = books.sumOf { it.terms.size }
}

private fun sha256(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) }

private fun JSONObject.point(chapter: Int, offset: Int) = put("chapter", chapter).put("offset", offset)
private fun JSONObject.int(key: String) = get(key) as? Int ?: error(BAD_BACKUP)
private fun JSONObject.string(key: String, max: Int) = (get(key) as String).also { require(it.length <= max) }
private fun JSONObject.position() = Position(int("chapter"), int("offset")).also {
    require(it.chapter in 0..20000 && it.offset in 0..Library.MAX_BYTES)
}

private fun JSONArray.indices(max: Int): IntRange {
    require(length() <= max)
    return 0 until length()
}

fun Library.exportBackup(style: Appearance): ByteArray {
    val settings = JSONObject().put("paper", style.paper.name).put("font", style.font.name)
        .put("size", style.size).put("leading", style.leading).put("spacing", style.spacing)
        .put("paragraph", style.paragraph).put("margin", style.margin)
    val records = db.books().records()
    require(records.size <= 5000) { TOO_LARGE }
    val data = StringBuilder()
    data.append("{\"appearance\":").append(settings).append(",\"books\":[")
    var itemCount = 0
    for ((index, book) in records.withIndex()) {
        val notes = JSONArray()
        // Quotes, chapter titles and book filenames are reconstructed from the matching local file.
        for (mark in db.notes().list(book.id)) {
            notes.put(JSONObject().point(mark.chapter, mark.offset).put("note", mark.note))
        }
        val terms = JSONArray()
        for (term in db.terms().list(book.id)) {
            terms.put(JSONObject().put("name", term.name).put("note", term.note)
                .put("aliases", JSONArray(term.aliases)))
        }
        itemCount += notes.length() + terms.length()
        require(itemCount <= 30_000) { TOO_LARGE }
        val record = JSONObject().put("id", book.id).put("encoding", book.encoding).point(book.chapter, book.offset)
            .put("finished", book.progress >= 1f).put("marks", notes).put("terms", terms)
        if (index > 0) data.append(',')
        data.append(record)
        require(data.length <= BACKUP_LIMIT) { TOO_LARGE }
    }
    val payload = data.append("]}").toString()
    val packed = JSONObject().put("format", FORMAT).put("version", 1)
        .put("sha256", sha256(payload.toByteArray())).put("payload", payload).toString().toByteArray()
    require(packed.size <= BACKUP_LIMIT) { TOO_LARGE }
    return packed
}

private fun readLimited(input: InputStream): String = input.use {
    val data = ByteArrayOutputStream()
    val bytes = ByteArray(32_768)
    while (true) {
        val n = input.read(bytes)
        if (n < 0) break
        require(data.size() + n <= BACKUP_LIMIT) { TOO_LARGE }
        data.write(bytes, 0, n)
    }
    data.toString("UTF-8")
}

private fun strictObject(raw: String): JSONObject {
    var depth = 0
    var quoted = false
    var escape = false
    var separators = 0
    for (c in raw) {
        if (escape) { escape = false; continue }
        if (quoted && c == '\\') { escape = true; continue }
        if (c == '"') quoted = !quoted
        if (!quoted) {
            if (c == '[' || c == '{') depth++
            if (c == ']' || c == '}') depth--
            if (c == ',') separators++
            require(depth in 0..12 && separators <= 300_000 && c != '\'' && c != '/' && c != '#')
        }
    }
    require(!quoted && depth == 0)
    val tokenizer = JSONTokener(raw)
    val parsed = tokenizer.nextValue() as JSONObject
    require(tokenizer.nextClean() == '\u0000')
    return parsed
}

fun Library.previewBackup(input: InputStream): BackupPreview {
    val text = readLimited(input)
    val matched = mutableListOf<SavedReading>()
    val existing = db.books().records().associateBy { it.id }
    var withLocal = 0
    try {
        val envelope = strictObject(text)
        require(envelope.string("format", 32) == FORMAT && envelope.int("version") == 1)
        val payload = envelope.string("payload", BACKUP_LIMIT)
        require(sha256(payload.toByteArray()) == envelope.string("sha256", 64))
        val data = strictObject(payload)
        val appearance = data.getJSONObject("appearance").run {
            Appearance(Paper.valueOf(string("paper", 32)), int("size"), BookFont.valueOf(string("font", 32)),
                int("leading"), int("spacing"), int("paragraph"), int("margin"))
        }
        require(appearance == appearance.normalized())
        val books = data.getJSONArray("books")
        val seen = mutableSetOf<String>()
        var count = 0
        for (i in books.indices(5000)) {
            val record = books.getJSONObject(i)
            val id = record.string("id", 64)
            require(id.matches(Regex("[a-f0-9]{64}")) && seen.add(id))
            val encoding = record.string("encoding", 16)
            require(encoding.isEmpty() || encoding in TextBook.encodings)
            val noteArray = record.getJSONArray("marks")
            val termArray = record.getJSONArray("terms")
            count += noteArray.length() + termArray.length()
            require(count <= 30_000)
            val notes = noteArray.indices(Bookmark.LIMIT).map { n ->
                val mark = noteArray.getJSONObject(n)
                SavedMark(mark.position(), mark.string("note", Bookmark.NOTE_LIMIT))
            }
            val terms = mutableListOf<Term>()
            val names = hashSetOf<String>()
            for (n in termArray.indices(Term.LIMIT)) {
                val term = termArray.getJSONObject(n)
                val array = term.getJSONArray("aliases")
                val aliases = array.indices(Term.MAX_ALIASES).map { array.get(it) as String }
                val value = Term(id, term.string("name", Term.MAX_NAME), term.string("note", Term.MAX_NOTE), aliases, revision = 1)
                validateTerm(value, emptyList())
                require(value.names().all { names.add(it.lowercase()) })
                terms += value
            }
            val saved = SavedReading(id, encoding, record.position(), record.get("finished") as Boolean, notes, terms)
            val book = existing[id]
            if (book == null || book.removed || !file(id).isFile) continue
            require((book.format == "TXT") == encoding.isNotEmpty())
            require(book.format != "PDF" || terms.isEmpty())
            if (db.notes().list(id).isNotEmpty() || db.terms().list(id).isNotEmpty()) withLocal++
            matched += saved
        }
        return BackupPreview(matched, books.length() - matched.size, withLocal, appearance)
    } catch (_: Exception) {
        throw IllegalArgumentException(BAD_BACKUP)
    }
}

/** One transaction for all affected books and the optional style. No original files are changed. */
fun Library.restoreBackup(preview: BackupPreview, includeStyle: Boolean) = db.runInTransaction(Callable {
    require(preview.matches > 0 || includeStyle) { "请先导入内容相同的原书" }
    if (includeStyle) db.styles().put(preview.appearance.row())
    for (record in preview.books) {
        val book = requireNotNull(db.books().find(record.id)) { BAD_BACKUP }
        require(!book.removed && file(book.id).isFile) { "书库有变动，请重新预览" }
        val source = file(book.id)
        val digest = MessageDigest.getInstance("SHA-256")
        source.inputStream().use { stream ->
            val bytes = ByteArray(64 * 1024)
            while (true) {
                val n = stream.read(bytes)
                if (n < 0) break
                digest.update(bytes, 0, n)
            }
        }
        require(digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) } == book.id) {
            "本地副本有变动，请重新导入原书"
        }
        val doc = parse(source, book.format, record.encoding)
        val loaded = Loaded(book, doc, source)
        val pos = record.position
        require(doc.clamp(pos) == pos) { BAD_BACKUP }
        require(!record.atEnd || pos.chapter == doc.chapters.lastIndex) { BAD_BACKUP }
        val chapter = doc.chapters[pos.chapter]
        db.books().put(book.copy(encoding = record.encoding, chapter = pos.chapter, offset = pos.offset,
            resource = chapter.resource, quote = doc.quoteAt(pos), chapterTitle = chapter.title,
            progress = doc.totalProgress(pos, record.atEnd)))
        db.notes().clear(book.id)
        db.notes().clearJumps(book.id)
        db.terms().clear(book.id)
        for (mark in record.notes) {
            require(doc.clamp(mark.position) == mark.position) { BAD_BACKUP }
            db.notes().put(Bookmark.at(loaded, mark.position).copy(note = mark.note))
        }
        for (term in record.terms) db.terms().put(term)
    }
    Unit
})
