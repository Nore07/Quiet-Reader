"""Bounded local imports. No extraction, script execution or network access."""

from __future__ import annotations

import math
import posixpath
import re
import unicodedata
import zipfile
from hashlib import file_digest, sha256
from html.entities import name2codepoint as _HTML_NAMED_ENTITIES
from html.parser import HTMLParser
from pathlib import Path, PurePosixPath
from urllib.parse import unquote, urlsplit
from xml.parsers.expat import errors as xml_errors

from charset_normalizer import from_bytes
from defusedxml import ElementTree as ET
from PySide6.QtCore import QBuffer, QEventLoop, QIODevice, QSize, QTimer
from PySide6.QtGui import QColor, QImage, QPainter
try:
    from PySide6.QtPdf import QPdfDocument
except ImportError:
    QPdfDocument = None

from quietreader.domain.models import Book, EPUBFormatRange, EPUBLink, NavigationEntry, Section

MAX_FILE = 64 * 1024 * 1024
MAX_EXPANDED = 128 * 1024 * 1024
MAX_EPUB_TITLE_LENGTH = 300
CHUNK_SIZE = 24000
MAX_EPUB_ANCHORS = 100000
MAX_EPUB_LINKS = 50000
MAX_EPUB_NAV_ENTRIES = 20000
MAX_EPUB_FORMAT_RANGES = 50000
MAX_EPUB_IMAGE_REFERENCES = 4096
MAX_PDF_PAGES = 4096
MAX_PDF_RENDER_EDGE = 2000
MAX_PDF_RENDER_PIXELS = 16_000_000
MAX_PDF_OUTPUT = MAX_EXPANDED
PDF_LOAD_TIMEOUT_MS = 120_000
PDF_IMAGE_QUALITY = 90
ENCODINGS = ("auto", "utf-8", "utf-8-sig", "utf-16", "utf-16-le", "utf-16-be", "gb18030", "gbk")

_ASCII_CTRL_CODES = (*range(0, 9), *range(14, 32), 127)
_ALL_CTRL_CODES = (*_ASCII_CTRL_CODES, *range(128, 160))
_ASCII_CTRL_CHARS = tuple(chr(i) for i in _ASCII_CTRL_CODES)
_C1_CTRL_CHARS = tuple(chr(i) for i in range(128, 160))
_STR_STRIP_TABLE = str.maketrans({"\x0b": "\n", **{i: None for i in _ALL_CTRL_CODES}})
_BYTE_NORM_TABLE = bytes.maketrans(b"\x0b", b"\n")
_BYTE_DELETE_CTRLS = bytes(_ASCII_CTRL_CODES)
_BYTE_DELETE_CRLF_CTRLS = bytes((*_ASCII_CTRL_CODES, 13))
_BINARY_SIGNATURES = (
    b"%PDF-",
    b"\x89PNG\r\n\x1a\n",
    b"PK\x03\x04",
    b"PK\x05\x06",
    b"PK\x07\x08",
    b"\x7fELF",
    b"\x1f\x8b\x08",
    b"Rar!\x1a\x07",
    b"7z\xbc\xaf\x27\x1c",
    b"\xff\xd8\xff",
    b"SQLite format 3\x00",
    b"\x00asm",
    b"\xca\xfe\xba\xbe",
    b"\xff\xfe\x00\x00",
    b"\x00\x00\xfe\xff",
)
_CJK_RE = re.compile(r"[\u3400-\u9fff]")
_PUA_RE = re.compile(r"[\ue000-\uf8ff]")
_UTF16_AUTO_RE = re.compile(r"[\t\n -~\u2000-\u206f\u3000-\u303f\u3400-\u9fff\uff00-\uffef]")
_MULTI_NL_RE = re.compile(r"\n{2,}")
_TRAIL_WS_RE = re.compile(r"[ \t\f\u3000]+(?=\n)")

_CN_NUM = r"零〇一二三四五六七八九十百千万两壹贰叁肆伍陆柒捌玖拾佰仟廿卅\d"
_EN_NUM_WORD = (
    r"(?:one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|thirteen|fourteen|fifteen|"
    r"sixteen|seventeen|eighteen|nineteen|twenty|thirty|forty|fifty|sixty|seventy|eighty|ninety|"
    r"hundred|first|second|third|fourth|fifth|sixth|seventh|eighth|ninth|tenth|eleventh|twelfth)"
    r"(?:[\s\-]+(?:one|two|three|four|five|six|seven|eight|nine))?"
)
_EN_PROSE_GLUE = r"(?:of|in|on|at|to|for|from|with|by|as|is|was|were|had|has|have|that|which|who|when|where|and|or|but|bought|said|came|went|made|took)\b"
_STAGE1_HEADING_RE = re.compile(
    r"\n[ \t\u3000]{0,32}+(?:[第卷正序前引楔尾后完上大终番【\[0-9０-９]|[CcPpBbVvEe][A-Za-z])[^\n。；;]{0,75}+(?=\n)"
)
_HEADING_RE = re.compile(
    rf"^(?:"
    rf"(?:[【\[])?(?:正文(?:卷|篇|部)?\s*|VIP卷\s*|(?:第\s*[{_CN_NUM}]+\s*[卷部篇集]|卷\s*[{_CN_NUM}]+)(?:[\s:：、.\-—·]+\S.{{0,22}}|[^\s第\n]{{0,22}})?\s+)?"
    rf"第\s*[{_CN_NUM}]+\s*[章回节卷部篇集幕话](?:[】\]])?(?:$|(?:[\s:：、.\-—·【\[（(「『《]+\S.{{0,60}}|[^\s，。！？；,:;.!?、\]】][^，。！？；,:;.!?、]{{0,20}}))"
    rf"|(?:[【\[])?(?:序章|序言|序幕|前言|引子|楔子|尾声|后记|完本感言|上架感言|大结局|终章|终幕)(?:[】\]])?(?:$|[\s:：、.\-—·]+\S.{{0,50}})"
    rf"|(?:[【\[])?番外(?:篇)?(?:\s*[{_CN_NUM}]+|[（(][{_CN_NUM}]+[)）])?(?:[】\]])?(?:$|[\s:：、.\-—·]+\S.{{0,50}})"
    rf"|卷\s*[{_CN_NUM}]+(?:$|[\s:：、.\-—·]+\S.{{0,50}})"
    rf"|(?:chapter|part|book|volume)\s+(?:\d+\.?|(?:[ivxlcdm]+|{_EN_NUM_WORD})\.?)(?:$|[\s:：.\-—–]+\S.{{0,60}})"
    rf"|(?:prologue|epilogue)(?:\s+(?:\d+|[ivxlcdm]+)\.?)?(?:$|[\s:：.\-—–]+\S.{{0,60}})"
    rf")$",
    re.I,
)
_EN_BARE_SPACE_RE = re.compile(
    rf"^(?:chapter|part|book|volume)\s+(?:[ivxlcdm]+|{_EN_NUM_WORD})\s+(.+)$",
    re.I,
)
_NUMBERED_HEADING_RE = re.compile(
    r"^\d{1,4}(?:\.\s+|(?<!\d)\.(?=[^\d\s.])|．\s+|(?<!\d)．(?=[^\d\s.．])|、\s*)[^\s\"'“‘「『].{0,44}$"
)


class ImportError(ValueError):
    def __init__(self, message: str, encoding_choice=False):
        super().__init__(message)
        self.encoding_choice = encoding_choice


def _is_binary_payload(data: bytes) -> bool:
    if data.startswith(_BINARY_SIGNATURES) or b"\x00" * 16 in data:
        return True
    if data.startswith((b"GIF87a", b"GIF89a")):
        return any(b < 9 or (13 < b < 32) or b == 127 for b in data[:256])
    if len(data) >= 64 and data.startswith(b"MZ") and data[:64].count(0) >= 16:
        return True
    return False


def _check_text_quality(cleaned: str, controls: int, total_len: int) -> str:
    head_strip = cleaned[:4096].strip()
    if head_strip:
        stripped_len = len(cleaned) if len(cleaned) > 4096 else len(head_strip)
        probe = cleaned[:200000]
    else:
        stripped = cleaned.strip()
        if not stripped:
            if controls > 0:
                raise ImportError("文件含有异常字符，请手动指定编码或检查文件。", True)
            raise ImportError("这本书没有可阅读的文字。")
        stripped_len = len(stripped)
        probe = stripped[:200000]
    limit = max(min(8, stripped_len), min(64, stripped_len // 4), total_len // 200)
    if controls > limit:
        raise ImportError("文件含有异常字符，请手动指定编码或检查文件。", True)
    if "\ufffd" in probe and probe.count("\ufffd") > max(16, len(probe) // 50):
        raise ImportError("文件含有异常字符，请手动指定编码或检查文件。", True)
    if len(probe) >= 16 and _PUA_RE.search(probe):
        if len(_PUA_RE.findall(probe)) > max(8, len(probe) // 10):
            raise ImportError("文件含有异常字符，请手动指定编码或检查文件。", True)
    return cleaned


def _valid_text(text: str) -> str:
    if "\x00" * 16 in text:
        raise ImportError("文件含有异常字符，请手动指定编码或检查文件。", True)
    norm = text.lstrip("\ufeff")
    if "\r" in norm:
        norm = norm.replace("\r\n", "\n").replace("\r", "\n")
    total_len = len(norm)
    if total_len <= 262144:
        cleaned = norm.translate(_STR_STRIP_TABLE)
        controls = total_len - len(cleaned)
    else:
        if "\x0b" in norm:
            norm = norm.replace("\x0b", "\n")
            total_len = len(norm)
        cleaned = norm
        for ch in _ASCII_CTRL_CHARS:
            if ch in cleaned:
                cleaned = cleaned.replace(ch, "")
        for ch in _C1_CTRL_CHARS:
            if ch in cleaned:
                cleaned = cleaned.replace(ch, "")
        controls = total_len - len(cleaned)
    return _check_text_quality(cleaned, controls, total_len)


def _decode_byte_oriented(data: bytes, codec: str) -> str:
    cr_count = data.count(b"\r")
    if cr_count == 0:
        clean_b = data.translate(_BYTE_NORM_TABLE, delete=_BYTE_DELETE_CTRLS)
        controls = len(data) - len(clean_b)
    elif cr_count == data.count(b"\r\n"):
        clean_b = data.translate(_BYTE_NORM_TABLE, delete=_BYTE_DELETE_CRLF_CTRLS)
        controls = (len(data) - cr_count) - len(clean_b)
    else:
        no_cr = data.replace(b"\r\n", "\n".encode("ascii")).replace(b"\r", b"\n")
        clean_b = no_cr.translate(_BYTE_NORM_TABLE, delete=_BYTE_DELETE_CTRLS)
        controls = len(no_cr) - len(clean_b)
    text = clean_b.decode(codec, errors="strict").lstrip("\ufeff")
    if (codec.startswith("utf-8") and b"\xc2" in clean_b) or (codec in ("gb18030", "gbk") and b"\x810" in clean_b):
        before_c1 = len(text)
        for ch in _C1_CTRL_CHARS:
            if ch in text:
                text = text.replace(ch, "")
        controls += before_c1 - len(text)
    return _check_text_quality(text, controls, len(text) + controls)


def _decode_utf16(data: bytes, codec: str, require_cohesive: bool = False) -> str:
    if require_cohesive:
        # Quick precheck on up to 16 KiB so large non-UTF16 files fail fast.
        head = data[:16384].decode(codec, errors="strict")
        head_clean = head.translate(_STR_STRIP_TABLE).lstrip("\ufeff")
        if not head_clean.strip():
            raise UnicodeError("empty utf-16 head")
        if len(_UTF16_AUTO_RE.findall(head_clean)) / len(head_clean) < 0.85:
            raise UnicodeError("non-cohesive utf-16 head")
    text = data.decode(codec, errors="strict")
    cleaned = _valid_text(text)
    probe = cleaned[:4096]
    if len(probe) >= 8:
        bad_cat = sum(unicodedata.category(c) in ("Cn", "Co") for c in probe)
        if bad_cat > max(4, len(probe) // 10):
            raise ImportError("文件含有异常字符，请手动指定编码或检查文件。", True)
    if require_cohesive:
        sample = cleaned[:200000]
        readable = len(_UTF16_AUTO_RE.findall(sample))
        if readable / max(1, len(sample)) < 0.85:
            raise UnicodeError("ambiguous utf-16")
    return cleaned


def _quick_utf8_prefix_ok(data: bytes) -> bool:
    if len(data) <= 8192:
        return True
    head = data[:4096].translate(_BYTE_NORM_TABLE, delete=_BYTE_DELETE_CRLF_CTRLS)
    # Trim up to 3 trailing bytes in case 4096 split a valid multi-byte UTF-8 sequence.
    idx = len(head)
    while idx > 0 and len(head) - idx < 4 and head[idx - 1] >= 0x80:
        b_val = head[idx - 1]
        idx -= 1
        if b_val >= 0xC0:
            break
    try:
        head[:idx].decode("utf-8", errors="strict")
        return True
    except UnicodeError:
        return False


def _looks_like_bomless_utf16(probe_b: bytes, codec: str) -> bool:
    half = len(probe_b) // 2
    if half < 2:
        return False
    even_nulls = probe_b[0::2].count(0)
    odd_nulls = probe_b[1::2].count(0)
    if codec == "utf-16-le":
        if odd_nulls >= max(2, half // 4) and even_nulls <= max(2, half // 50):
            return True
        return any(tok in probe_b for tok in (b"\n\x00", b"\r\x00", b" \x00", b"\x00\x30", b"\x0c\xff", b"\x02\x30"))
    if even_nulls >= max(2, half // 4) and odd_nulls <= max(2, half // 50):
        return True
    return any(tok in probe_b for tok in (b"\x00\n", b"\x00\r", b"\x00 ", b"\x30\x00", b"\xff\x0c", b"\x30\x02"))


def decode_text(data: bytes, encoding="auto") -> tuple[str, str]:
    if encoding not in ENCODINGS:
        raise ImportError("不支持这个编码选项。", True)
    if not data:
        raise ImportError("这个文件是空的。")
    if data.startswith(b"%PDF-"):
        raise ImportError("检测到 PDF 文件内容，请将扩展名改为 .pdf 后重新导入。")
    if _is_binary_payload(data):
        raise ImportError("文件含有异常字符，请手动指定编码或检查文件。", True)
    if encoding != "auto":
        try:
            if encoding in ("utf-8", "utf-8-sig", "gb18030", "gbk"):
                return _decode_byte_oriented(data, encoding), encoding
            return _decode_utf16(data, encoding), encoding
        except UnicodeError:
            raise ImportError("所选编码无法读取这个文件，请尝试其他编码。", True) from None
    for bom, codec in [(b"\xef\xbb\xbf", "utf-8-sig"), (b"\xff\xfe", "utf-16"), (b"\xfe\xff", "utf-16")]:
        if data.startswith(bom):
            return decode_text(data, codec)
    if len(data) >= 4 and len(data) % 2 == 0:
        probe_b = data[:8192]
        half = len(probe_b) // 2
        even_nulls = probe_b[0::2].count(0)
        odd_nulls = probe_b[1::2].count(0)
        utf16_lane = (
            "utf-16-le" if odd_nulls >= max(2, half // 4) and even_nulls <= max(2, half // 50)
            else "utf-16-be" if even_nulls >= max(2, half // 4) and odd_nulls <= max(2, half // 50)
            else ""
        )
        if utf16_lane:
            try:
                return _decode_utf16(data, utf16_lane, require_cohesive=True), utf16_lane
            except (UnicodeError, ImportError):
                pass
    if _quick_utf8_prefix_ok(data):
        try:
            return _decode_byte_oriented(data, "utf-8"), "utf-8"
        except UnicodeError:
            pass
    if len(data) >= 4 and len(data) % 2 == 0:
        probe_b = data[:8192]
        for codec in ("utf-16-le", "utf-16-be"):
            if _looks_like_bomless_utf16(probe_b, codec):
                try:
                    return _decode_utf16(data, codec, require_cohesive=True), codec
                except (UnicodeError, ImportError):
                    pass
    raw_sample = data[:24576]
    clean_sample = raw_sample.translate(_BYTE_NORM_TABLE, delete=_BYTE_DELETE_CTRLS)
    if len(data) > 24576:
        last_nl = clean_sample.rfind(b"\n")
        if last_nl >= 8192:
            clean_sample = clean_sample[:last_nl]
    guess = from_bytes(clean_sample).best()
    gb_encodings = {"gb18030", "gb2312", "gbk", "cp936"}
    if guess is None or guess.encoding in gb_encodings or (len(clean_sample) < 64 and guess.encoding == "cp949"):
        try:
            text = _decode_byte_oriented(data, "gb18030")
            probe = text[:200000]
            cjk_list = _CJK_RE.findall(probe)
            if len(cjk_list) / max(1, len(probe)) > 0.15:
                if guess is not None and guess.encoding in gb_encodings and guess.chaos < 0.08:
                    return text, "gb18030"
                cjk_str = "".join(cjk_list)
                gb2312_ratio = (len(cjk_str.encode("gb2312", errors="ignore")) // 2) / len(cjk_str)
                if gb2312_ratio >= 0.80 and not _PUA_RE.search(probe):
                    return text, "gb18030"
        except UnicodeError:
            pass
    raise ImportError("无法可靠识别文字编码，请选择 GB18030、UTF-16 或其他编码重试。", True)


def split_section(key: str, title: str, text: str) -> list[Section]:
    parts = []
    start = 0
    while start < len(text):
        end = min(len(text), start + CHUNK_SIZE)
        if end < len(text):
            boundary = text.rfind("\n", start + CHUNK_SIZE // 2, end)
            if boundary >= 0:
                end = boundary + 1
        count = len(parts)
        parts.append(Section(f"{key}:{count}", title if not count else f"{title} · 续 {count}", text[start:end]))
        start = end
    return parts


def _is_valid_heading_line(line: str) -> tuple[bool, bool]:
    """Return (is_heading, is_numbered) for a stripped candidate line."""
    if not line or len(line) > 70 or line[-1] in "。；;":
        return False, False
    if _HEADING_RE.fullmatch(line):
        if line[0] in "第卷" and " " not in line and "\u3000" not in line and "\t" not in line:
            if line[-1] in "！？!?" and not any(sep in line for sep in ":：、.-—·】]"):
                return False, False
        en_bare = _EN_BARE_SPACE_RE.fullmatch(line)
        if en_bare:
            rest = en_bare.group(1)
            if rest.endswith(".") or re.match(_EN_PROSE_GLUE, rest, re.I) or line[0].islower():
                return False, False
        elif line[0].isascii() and line[0].isalpha() and line.endswith("."):
            if not re.fullmatch(r"(?:chapter|part|book|volume|prologue|epilogue)\s+(?:\d+|[ivxlcdm]+)\.", line, re.I):
                return False, False
        return True, False
    if len(line) <= 48 and _NUMBERED_HEADING_RE.fullmatch(line):
        if line[-1] in "！？，、：:.,．!?;…\"'”’」』":
            return False, False
        if any(ch in line for ch in "。！？；") or ("，" in line and len(line) > 24):
            return False, False
        return True, True
    return False, False


def _collapse_blank_lines(text: str) -> str:
    if any(tok in text for tok in (" \n", "\t\n", "\f\n", "\u3000\n")):
        text = _TRAIL_WS_RE.sub("", text)
    for _ in range(3):
        if "\n\n" not in text:
            break
        text = text.replace("\n\n", "\n")
    if "\n\n" in text:
        text = _MULTI_NL_RE.sub("\n", text)
    return text


def _parse_validated_txt(text: str) -> list[Section]:
    cleaned = _collapse_blank_lines(text)
    c_start = 0
    c_end = len(cleaned)
    while c_start < c_end and cleaned[c_start] == "\n":
        c_start += 1
    while c_end > c_start and cleaned[c_end - 1] == "\n":
        c_end -= 1
    raw_candidates = []
    first_nl = cleaned.find("\n", c_start, c_end)
    first_end = c_end if first_nl < 0 else first_nl
    if first_end - c_start <= 108:
        first_stripped = cleaned[c_start:first_end].strip()
        ok, is_num = _is_valid_heading_line(first_stripped)
        if ok:
            raw_candidates.append((c_start, first_end, first_stripped, is_num))
    if first_nl >= 0:
        for match in _STAGE1_HEADING_RE.finditer(cleaned, c_start, c_end):
            line_start = match.start() + 1
            line_end = match.end()
            stripped = cleaned[line_start:line_end].strip()
            ok, is_num = _is_valid_heading_line(stripped)
            if ok:
                raw_candidates.append((line_start, line_end, stripped, is_num))
        last_nl = cleaned.rfind("\n", c_start, c_end)
        if last_nl >= 0 and c_end - (last_nl + 1) <= 108:
            last_start = last_nl + 1
            if not raw_candidates or raw_candidates[-1][0] != last_start:
                last_stripped = cleaned[last_start:c_end].strip()
                ok, is_num = _is_valid_heading_line(last_stripped)
                if ok:
                    raw_candidates.append((last_start, c_end, last_stripped, is_num))
    headings = []
    for idx, (h_start, h_end, h_title, is_num) in enumerate(raw_candidates):
        if is_num:
            # Reject consecutive numbered list items (`1. a\n2. b`) with no body lines between them.
            if idx > 0 and raw_candidates[idx - 1][3] and raw_candidates[idx - 1][1] + 1 >= h_start:
                continue
            if idx + 1 < len(raw_candidates) and raw_candidates[idx + 1][3] and h_end + 1 >= raw_candidates[idx + 1][0]:
                continue
            # Reject numbered lines introduced by a colon or unclosed quote on the previous line, or trailing at EOF.
            if h_end >= c_end or not cleaned[h_end:c_end].strip():
                continue
            if h_start > c_start:
                prev_nl = cleaned.rfind("\n", c_start, h_start - 1)
                prev_start = c_start if prev_nl < 0 else prev_nl + 1
                prev_line = cleaned[prev_start:h_start - 1].strip()
                if prev_line.endswith(("：", ":")) or prev_line.count("“") > prev_line.count("”"):
                    continue
        headings.append((h_start, h_end, h_title))
    sections = []
    title = "正文"
    number = 0
    pos = c_start
    for h_start, h_end, h_title in headings:
        body = cleaned[pos:h_start].strip()
        if body:
            sections.extend(split_section(f"txt:{number}", title, body))
            number += 1
        title = h_title
        pos = h_end + 1
    body = cleaned[pos:c_end].strip()
    if body:
        sections.extend(split_section(f"txt:{number}", title, body))
    if not sections:
        sections = split_section("txt:0", title, cleaned[c_start:c_end].strip() or text.strip())
    return sections


def parse_txt(text: str) -> list[Section]:
    return _parse_validated_txt(_valid_text(text))


class TextExtractor(HTMLParser):
    """Retain text only; no widget ever receives book HTML."""
    FORMAT_TAGS = {
        "h1": ("heading", "1"), "h2": ("heading", "2"), "h3": ("heading", "3"),
        "h4": ("heading", "4"), "h5": ("heading", "5"), "h6": ("heading", "6"),
        "strong": ("bold", ""), "b": ("bold", ""), "em": ("italic", ""), "i": ("italic", ""),
        "cite": ("italic", ""), "dfn": ("italic", ""), "del": ("strike", ""),
        "s": ("strike", ""), "strike": ("strike", ""), "code": ("code", ""),
        "tt": ("code", ""), "kbd": ("code", ""), "samp": ("code", ""),
        "sup": ("superscript", ""), "sub": ("subscript", ""), "u": ("underline", ""),
        "ins": ("underline", ""), "mark": ("highlight", ""), "blockquote": ("quote", ""),
    }

    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.parts = []
        self.length = 0
        self.blocked = 0
        self.heading_depth = 0
        self.heading = []
        self._heading_found = False
        self._capture_heading = False
        self.anchors = {}
        self.links = []
        self.formats = []
        self.pagebreaks = []
        self._open_links = []
        self._open_formats = []
        self._lists = []

    def _append(self, value):
        if value:
            self.parts.append(value)
            self.length += len(value)

    def _begin_format(self, tag, kind, value=""):
        if len(self.formats) + len(self._open_formats) >= MAX_EPUB_FORMAT_RANGES:
            raise ImportError("EPUB 文本格式标记数量超过当前支持范围。")
        self._open_formats.append((tag, self.length, kind, value))

    def _end_format(self, tag):
        for index in range(len(self._open_formats) - 1, -1, -1):
            open_tag, start, kind, value = self._open_formats[index]
            if open_tag == tag:
                del self._open_formats[index]
                if self.length > start:
                    self.formats.append(EPUBFormatRange(start, self.length, kind, value))
                break

    def _close_open_formats(self):
        while self._open_formats:
            tag, _start, _kind, _value = self._open_formats[-1]
            self._end_format(tag)

    def handle_starttag(self, tag, attrs):
        if tag in ("script", "style", "head", "svg", "math", "iframe", "object"):
            self.blocked += 1
        if self.blocked:
            return
        values = {key.rsplit(":", 1)[-1].rsplit("}", 1)[-1].lower(): value for key, value in attrs if key}
        anchor = values.get("id") or (values.get("name") if tag == "a" else "")
        if anchor:
            if anchor not in self.anchors and len(self.anchors) >= MAX_EPUB_ANCHORS:
                raise ImportError("EPUB 锚点数量超过当前支持范围。")
            self.anchors.setdefault(anchor, self.length)
        semantic = (values.get("type", "") + " " + values.get("role", "")).lower().split()
        if "pagebreak" in semantic or "doc-pagebreak" in semantic:
            self.pagebreaks.append({"offset": self.length, "fragment": anchor or "", "label": values.get("title") or values.get("aria-label") or anchor or ""})
        if tag in ("a", "area") and values.get("href"):
            if len(self.links) + len(self._open_links) >= MAX_EPUB_LINKS:
                raise ImportError("EPUB 内部链接数量超过当前支持范围。")
            self._open_links.append((self.length, values["href"]))
        if tag in ("h1", "h2", "h3", "h4", "h5", "h6"):
            self.heading_depth += 1
            if self.heading_depth == 1 and not self._heading_found:
                self._heading_found = True
                self._capture_heading = True
        if tag in ("ol", "ul"):
            try:
                start = max(1, min(1000000, int(values.get("start", "1"))))
            except (TypeError, ValueError):
                start = 1
            self._lists.append({"tag": tag, "next": start})
        is_list_item = tag == "li"
        if is_list_item:
            depth = min(32, max(0, len(self._lists) - 1))
            marker = "•"
            if self._lists and self._lists[-1]["tag"] == "ol":
                try:
                    number = max(1, min(1000000, int(values.get("value", self._lists[-1]["next"]))))
                except (TypeError, ValueError):
                    number = self._lists[-1]["next"]
                marker = f"{number}."
                self._lists[-1]["next"] = min(1000001, number + 1)
            self._append("\n" + "  " * depth + marker + " ")
            self._begin_format(tag, "list_item", str(depth))
        elif tag in ("p", "div", "br", "h1", "h2", "h3", "h4", "h5", "h6", "section", "tr", "blockquote"):
            self._append("\n")
        if tag == "hr":
            self._append("\n")
            self._begin_format(tag, "rule")
            self._append("────────────────")
            self._end_format(tag)
            self._append("\n")
        elif tag in self.FORMAT_TAGS:
            kind, value = self.FORMAT_TAGS[tag]
            self._begin_format(tag, kind, value)

    def handle_endtag(self, tag):
        if tag in ("script", "style", "head", "svg", "math", "iframe", "object"):
            self.blocked = max(0, self.blocked - 1)
            return
        if self.blocked:
            return
        if tag in self.FORMAT_TAGS or tag == "li":
            self._end_format(tag)
        if tag in ("a", "area") and self._open_links:
            start, href = self._open_links.pop()
            self.links.append((start, self.length, href))
        if tag in ("h1", "h2", "h3", "h4", "h5", "h6"):
            self.heading_depth = max(0, self.heading_depth - 1)
            if self.heading_depth == 0:
                self._capture_heading = False
        if tag in ("p", "div", "li", "h1", "h2", "h3", "h4", "h5", "h6", "section", "tr", "blockquote"):
            self._append("\n")
        if tag in ("ol", "ul"):
            for index in range(len(self._lists) - 1, -1, -1):
                if self._lists[index]["tag"] == tag:
                    del self._lists[index:]
                    break

    def handle_data(self, data):
        if not self.blocked:
            self._append(data)
            if self._capture_heading:
                self.heading.append(data)

    def close(self):
        super().close()
        while self._open_links:
            start, href = self._open_links.pop()
            self.links.append((start, self.length, href))
        self._close_open_formats()


def _normalize_with_positions(text, positions):
    """Apply the text cleanup while keeping source offsets in the cleaned text."""
    wanted = sorted(set(max(0, min(len(text), value)) for value in positions))
    mapped = {}
    output = []
    output_length = 0
    event = 0

    def exact(start, end):
        nonlocal event, output_length
        while event < len(wanted) and wanted[event] < end:
            mapped[wanted[event]] = output_length + wanted[event] - start
            event += 1
        output.append(text[start:end])
        output_length += end - start

    cursor = 0
    for match in re.finditer(r"\s+", text):
        exact(cursor, match.start())
        whitespace = match.group()
        replacement = "\n" if whitespace.count("\n") >= 2 else re.sub(r"[ \t]+", " ", whitespace)
        while event < len(wanted) and wanted[event] < match.end():
            mapped[wanted[event]] = output_length + (len(replacement) if wanted[event] > match.start() else 0)
            event += 1
        output.append(replacement)
        output_length += len(replacement)
        cursor = match.end()
    exact(cursor, len(text))
    while event < len(wanted):
        mapped[wanted[event]] = output_length
        event += 1
    intermediate = "".join(output)
    left_trim = len(intermediate) - len(intermediate.lstrip())
    cleaned = intermediate.strip()
    result = {position: max(0, min(len(cleaned), offset - left_trim)) for position, offset in mapped.items()}
    return cleaned, result


def _attribute(element, name):
    for key, value in element.attrib.items():
        if key.rsplit(":", 1)[-1].rsplit("}", 1)[-1].lower() == name:
            return value
    return ""


def _navigation_target(document_path, href):
    try:
        parsed = urlsplit(href)
        if parsed.scheme or parsed.netloc or "\\" in href:
            return None
        path = _zip_path(posixpath.dirname(document_path), parsed.path) if parsed.path else document_path
        return path, unquote(parsed.fragment)
    except (ImportError, ValueError):
        return None


def _xhtml_navigation_items(parent, document_path):
    def parse_item(node):
        label_node = next((child for child in node if _tag(child) in ("a", "span")), None)
        if label_node is None:
            return None
        label = "".join(label_node.itertext()).strip()
        target = _navigation_target(document_path, label_node.get("href", "")) if label_node.get("href") else None
        children = []
        for child in node:
            if _tag(child) == "ol":
                children.extend(parse_item(value) for value in child if _tag(value) == "li")
        children = [child for child in children if child is not None]
        if not label or (target is None and not children):
            return None
        path, fragment = target if target else ("", "")
        return NavigationEntry(label, path, fragment, children, _attribute(label_node, "type"))

    lists = [child for child in parent if _tag(child) == "ol"]
    if lists:
        return [entry for ordered in lists for entry in (parse_item(item) for item in ordered if _tag(item) == "li") if entry]
    return [
        NavigationEntry("".join(node.itertext()).strip(), *(_navigation_target(document_path, node.get("href")) or ("", "")), semantic_type=_attribute(node, "type"))
        for node in parent.iter() if _tag(node) == "a" and node.get("href") and "".join(node.itertext()).strip()
    ]


def _parse_epub3_navigation(root, document_path):
    result = {"toc": [], "page_list": [], "landmarks": []}
    has_toc = False
    for nav in (element for element in root.iter() if _tag(element) == "nav"):
        kinds = _attribute(nav, "type").split()
        kind = next((value for value in kinds if value in result), "")
        if not kind and not has_toc:
            kind = "toc"  # Compatibility with older EPUB3 files that omit epub:type.
        if not kind:
            continue
        entries = _xhtml_navigation_items(nav, document_path)
        if entries and not result[kind]:
            result[kind] = entries
        if kind == "toc":
            has_toc = True
    return result


def _parse_ncx_navigation(root, document_path):
    result = {"toc": [], "page_list": [], "landmarks": []}

    def point(node, element_name):
        label_node = next((child for child in node if _tag(child) in ("navLabel", "pageLabel")), None)
        content = next((child for child in node if _tag(child) in ("content", "navTarget")), None)
        label = "".join(label_node.itertext()).strip() if label_node is not None else ""
        target = _navigation_target(document_path, content.get("src", "")) if content is not None else None
        children = [point(child, element_name) for child in node if _tag(child) == element_name]
        children = [child for child in children if child is not None]
        if not label or target is None:
            return None
        path, fragment = target
        return NavigationEntry(label, path, fragment, children, _attribute(node, "type"))

    for node in root.iter():
        if _tag(node) == "navMap":
            result["toc"] = [entry for entry in (point(child, "navPoint") for child in node if _tag(child) == "navPoint") if entry]
        elif _tag(node) == "pageList":
            result["page_list"] = [entry for entry in (point(child, "pageTarget") for child in node if _tag(child) == "pageTarget") if entry]
        elif _tag(node) == "navList" and _attribute(node, "type").lower() == "landmarks":
            result["landmarks"] = [entry for entry in (point(child, "navTarget") for child in node if _tag(child) == "navTarget") if entry]
    return result


def _walk_navigation(entry):
    yield entry
    for child in entry.children:
        yield from _walk_navigation(child)


def _tag(element):
    return element.tag.rsplit("}", 1)[-1]


def _zip_path(base: str, href: str) -> str:
    parsed = urlsplit(href)
    if parsed.scheme or parsed.netloc or "\\" in href:
        raise ImportError("EPUB 含有不支持的外部或异常资源路径。")
    path = unquote(parsed.path)
    joined = posixpath.normpath(posixpath.join(base, path))
    if joined.startswith(("../", "/")) or joined == ".." or "\x00" in joined:
        raise ImportError("EPUB 含有不安全的资源路径。")
    return joined


def _safe_vector(payload):
    probe = payload.lstrip()
    if not probe.startswith((b"<", b"\xef\xbb\xbf", b"\xff\xfe", b"\xfe\xff", b"\x00\x00\xfe\xff")):
        return False
    vector = ET.fromstring(payload)
    if _tag(vector) != "svg":
        raise ImportError("EPUB 插图损坏或格式不受支持。")
    for part in vector.iter():
        if _tag(part) in ("script", "foreignObject", "image", "animate", "set", "animateTransform"):
            raise ImportError("EPUB SVG 插图包含不支持的活动或外部内容。")
        for key, value in list(part.attrib.items()) + [("style", part.text or "")]:
            if key.rsplit("}", 1)[-1] == "href" and not value.startswith("#"):
                raise ImportError("EPUB SVG 插图包含不支持的活动或外部内容。")
            if "@import" in value.lower() or any(not ref.strip().strip("'\"").startswith("#") for ref in re.findall(r"url\((.*?)\)", value, re.I)):
                raise ImportError("EPUB SVG 插图包含不支持的活动或外部内容。")
    return True


def _validate_image_payload(payload):
    if len(payload) > 8 * 1024 * 1024:
        raise ImportError("EPUB 插图超过 8 MiB，无法安全读取。")
    from PySide6.QtCore import QByteArray, QBuffer, QIODevice, Qt
    from PySide6.QtGui import QImageReader
    safe_vector = _safe_vector(payload)
    buffer = QBuffer()
    buffer.setData(QByteArray(payload))
    buffer.open(QIODevice.OpenModeFlag.ReadOnly)
    decoder = QImageReader(buffer)
    if bytes(decoder.format()).lower() in (b"svg", b"svgz") and not safe_vector:
        raise ImportError("EPUB 插图损坏或格式不受支持。")
    size = decoder.size()
    if not size.isValid() or size.width() * size.height() > 16000000:
        raise ImportError("EPUB 插图尺寸过大或格式不受支持。")
    decoder.setScaledSize(size.scaled(2000, 2000, Qt.AspectRatioMode.KeepAspectRatio))
    if decoder.read().isNull():
        raise ImportError("EPUB 插图损坏或格式不受支持。")
    return payload


_XML_PREDEFINED_ENTITIES = frozenset({"amp", "lt", "gt", "quot", "apos"})
_XML_DECLARATION_ENCODING = re.compile(rb'^\s*<\?xml\b[^?>]{0,256}\bencoding\s*=\s*["\']([A-Za-z0-9._-]+)["\']')
_XML_LITERAL_START = re.compile(r"<!--|<!\[CDATA\[|<\?|<!DOCTYPE\b")
_HTML_ENTITY = re.compile(r"&([A-Za-z][A-Za-z0-9]{0,31});")
_INVALID_TOKEN = xml_errors.codes[xml_errors.XML_ERROR_INVALID_TOKEN]
_UNDEFINED_ENTITY = xml_errors.codes[xml_errors.XML_ERROR_UNDEFINED_ENTITY]
# Only complete start tags qualify. A quoted attribute may contain '>', and a
# literal '<' cannot occur inside an XML attribute. Never cross into another tag.
_XHTML_START_TAG = re.compile(
    r"""<(?:[a-zA-Z_][\w.-]*:)?(?P<tag>img|b|strong|i|em|span)(?=\s)"""
    r"""(?:[^'"<>]++|"[^"<]*"|'[^'<]*')*+>"""
)
# Consume quoted values as whole tokens before looking for bare attributes.
_XHTML_ATTRIBUTE = re.compile(
    r"""
    "[^"]*" | '[^']*' |
    (?<=\s) (?:
        (?P<alt>alt) (?= \s* /?> | \s+ [\w:.-]+ \s* = )
      | (?P<empty_size>font-size: \s* = \s* (?:"" | '')) (?=[\s/>])
    )
    """,
    re.VERBOSE,
)


def _decode_xml_bytes(payload: bytes) -> str:
    if payload.startswith((b"\xff\xfe\x00\x00", b"\x00\x00\xfe\xff")):
        return payload.decode("utf-32")
    if payload.startswith(b"\xef\xbb\xbf"):
        return payload.decode("utf-8-sig")
    if payload.startswith((b"\xff\xfe", b"\xfe\xff")):
        return payload.decode("utf-16")
    match = _XML_DECLARATION_ENCODING.match(payload[:300])
    encoding = match.group(1).decode("ascii") if match else "utf-8"
    return payload.decode(encoding).lstrip("\ufeff")


def _find_doctype_end(text: str, start: int) -> int:
    length = len(text)
    index = start
    quote = ""
    in_subset = False
    while index < length:
        char = text[index]
        if quote:
            if char == quote:
                quote = ""
        elif char in ('"', "'"):
            quote = char
        elif in_subset:
            if char == "]":
                in_subset = False
        elif char == "[":
            in_subset = True
        elif char == ">":
            return index + 1
        index += 1
    return -1


def _repair_xhtml_tag(tag: re.Match) -> str:
    image = tag["tag"] == "img"

    def attribute(token):
        if image and token["alt"]:
            return 'alt=""'
        if not image and token["empty_size"]:
            return ""
        return token[0]

    return _XHTML_ATTRIBUTE.sub(attribute, tag[0])


def _repair_epub_markup(text: str, *, xhtml: bool) -> str:
    """Retry known conversion defects without changing XML literal sections."""
    def entity(match):
        name = match[1]
        codepoint = _HTML_NAMED_ENTITIES.get(name)
        if name in _XML_PREDEFINED_ENTITIES or codepoint is None:
            return match[0]
        return f"&#{codepoint};"

    def repair(fragment):
        fragment = _HTML_ENTITY.sub(entity, fragment)
        return _XHTML_START_TAG.sub(_repair_xhtml_tag, fragment) if xhtml else fragment

    parts: list[str] = []
    pos = 0
    length = len(text)
    while pos < length:
        match = _XML_LITERAL_START.search(text, pos)
        if match is None:
            parts.append(repair(text[pos:]))
            break
        start, end = match.span()
        parts.append(repair(text[pos:start]))
        token = match.group(0)
        if token == "<!--":
            close = text.find("-->", end)
            if close < 0:
                parts.append(text[start:])
                break
            close += 3
        elif token == "<![CDATA[":
            close = text.find("]]>", end)
            if close < 0:
                parts.append(text[start:])
                break
            close += 3
        elif token == "<?":
            close = text.find("?>", end)
            if close < 0:
                parts.append(text[start:])
                break
            close += 2
        else:
            close = _find_doctype_end(text, end)
            if close < 0:
                parts.append(text[start:])
                break
        parts.append(text[start:close])
        pos = close
    return "".join(parts)


def _parse_epub_xml(payload: bytes, *, xhtml=False):
    """Prefer the original bytes. Retry at most once with the same XML parser."""
    try:
        return ET.fromstring(payload)
    except ET.ParseError as error:
        if error.code != _UNDEFINED_ENTITY and not (xhtml and error.code == _INVALID_TOKEN):
            raise
        decoded = _decode_xml_bytes(payload)
        rewritten = _repair_epub_markup(decoded, xhtml=xhtml)
        if rewritten == decoded:
            raise
        return ET.fromstring(rewritten)


def _read_epub_package(archive):
    infos = archive.infolist()
    if len(infos) > 4096 or sum(item.file_size for item in infos) > MAX_EXPANDED:
        raise ImportError("EPUB 解压后过大或资源过多，当前版本不支持。")
    for info in infos:
        if info.flag_bits & 1 or info.file_size > MAX_FILE or info.file_size > max(1, info.compress_size) * 500:
            raise ImportError("EPUB 加密或压缩比例异常，无法安全读取。")
        if ".." in PurePosixPath(info.filename).parts or info.filename.startswith("/") or "\\" in info.filename:
            raise ImportError("EPUB 含有不安全的资源路径。")
    names = set(archive.namelist())
    if len(names) != len(infos):
        raise ImportError("EPUB 存在重复资源，无法可靠读取。")
    if "META-INF/encryption.xml" in names:
        raise ImportError("此 EPUB 包含加密资源（可能是 DRM 或字体混淆），当前版本不支持。")
    if archive.read("mimetype").strip() != b"application/epub+zip":
        raise ImportError("这不是有效的 EPUB 文件。")
    container = ET.fromstring(archive.read("META-INF/container.xml"))
    rootfile = next(element for element in container.iter() if _tag(element) == "rootfile")
    opf_path = _zip_path("", rootfile.attrib["full-path"])
    opf = ET.fromstring(archive.read(opf_path))
    base = posixpath.dirname(opf_path)
    metadata = next((element for element in opf.iter() if _tag(element) == "metadata"), opf)
    return opf, base, metadata


def _epub_metadata_values(metadata, name):
    values = []
    for node in metadata.iter():
        if _tag(node) != name:
            continue
        value = " ".join(" ".join(node.itertext()).split())
        if value:
            values.append(value[:4000])
    return values


def _extract_epub_cover(archive, opf, base, metadata) -> bytes:
    manifest = {e.attrib["id"]: e.attrib for e in opf.iter() if _tag(e) == "item" and "id" in e.attrib}
    cover_id = next((item["id"] for item in manifest.values() if "cover-image" in item.get("properties", "").split()), "")
    if not cover_id:
        cover_id = next((e.get("content", "") for e in metadata.iter() if _tag(e) == "meta" and e.get("name", "").lower() == "cover"), "")
    cover_item = manifest.get(cover_id)
    if cover_item and cover_item.get("href"):
        try:
            cover_path = _zip_path(base, cover_item["href"])
            cover_info = archive.getinfo(cover_path)
            if cover_info.file_size <= 8 * 1024 * 1024:
                return _validate_image_payload(archive.read(cover_path))
        except (ImportError, KeyError, OSError, ValueError, ET.ParseError):
            return b""
    return b""


def read_epub_cover(file: str | Path) -> bytes:
    """Read only the validated EPUB cover image bytes, or empty bytes if unavailable."""
    path = Path(file)
    if path.suffix.lower() != ".epub":
        return b""
    try:
        if not path.is_file() or path.stat().st_size > MAX_FILE:
            return b""
        with zipfile.ZipFile(path) as archive:
            opf, base, metadata = _read_epub_package(archive)
            return _extract_epub_cover(archive, opf, base, metadata)
    except Exception:
        return b""


def read_epub_title(file: str | Path) -> str | None:
    """Read only the EPUB package title, without parsing its chapters."""
    path = Path(file)
    if path.suffix.lower() != ".epub":
        return None
    try:
        if not path.is_file():
            raise ImportError("文件不存在或无法访问，请重新定位文件。")
        if path.stat().st_size > MAX_FILE:
            raise ImportError("文件超过 64 MiB，当前版本暂不支持。")
        with zipfile.ZipFile(path) as archive:
            _opf, _base, metadata = _read_epub_package(archive)
            title = next(iter(_epub_metadata_values(metadata, "title")), None)
            return title[:MAX_EPUB_TITLE_LENGTH] if title else None
    except ImportError:
        raise
    except Exception:
        raise ImportError("EPUB 结构损坏、内容缺失或 XML 不受支持，无法读取。") from None


def _load_epub(path: Path) -> tuple[str, str, list[Section]]:
    try:
        with zipfile.ZipFile(path) as archive:
            opf, base, metadata = _read_epub_package(archive)

            title = next(iter(_epub_metadata_values(metadata, "title")), path.stem)
            title = title[:MAX_EPUB_TITLE_LENGTH]
            authors = _epub_metadata_values(metadata, "creator")
            author = " · ".join(authors[:20])
            language = next(iter(_epub_metadata_values(metadata, "language")), "")[:100]
            identifiers = [node for node in metadata.iter() if _tag(node) == "identifier" and " ".join(" ".join(node.itertext()).split())]
            unique_id = opf.get("unique-identifier", "")
            identifier_node = next((node for node in identifiers if node.get("id") == unique_id), identifiers[0] if identifiers else None)
            identifier = " ".join(" ".join(identifier_node.itertext()).split())[:500] if identifier_node is not None else ""
            publisher = next(iter(_epub_metadata_values(metadata, "publisher")), "")[:500]
            publication_date = next(iter(_epub_metadata_values(metadata, "date")), "")[:100]
            description = next(iter(_epub_metadata_values(metadata, "description")), "")[:4000]
            manifest = {e.attrib["id"]: e.attrib for e in opf.iter() if _tag(e) == "item" and "id" in e.attrib}
            cover = _extract_epub_cover(archive, opf, base, metadata)
            navigation = {"toc": [], "page_list": [], "landmarks": []}
            for item in manifest.values():
                media_type = item.get("media-type")
                is_ncx = media_type == "application/x-dtbncx+xml"
                if "nav" in item.get("properties", "").split() or is_ncx:
                    nav_path = _zip_path(base, item["href"])
                    nav = _parse_epub_xml(archive.read(nav_path), xhtml=not is_ncx)
                    parsed = _parse_ncx_navigation(nav, nav_path) if is_ncx else _parse_epub3_navigation(nav, nav_path)
                    pending = list(entry for entries in parsed.values() for entry in entries)
                    nav_count = 0
                    while pending:
                        current = pending.pop()
                        nav_count += 1
                        pending.extend(current.children)
                    if nav_count > MAX_EPUB_NAV_ENTRIES:
                        raise ImportError("EPUB 目录项目数量超过当前支持范围。")
                    for kind, entries in parsed.items():
                        if entries and (is_ncx is False or not navigation[kind]):
                            navigation[kind] = entries
            sections = []
            content_pages = []
            image_cache = {}
            image_count = 0
            for ref in (e for e in opf.iter() if _tag(e) == "itemref" and e.get("linear", "yes") != "no"):
                item = manifest[ref.attrib["idref"]]
                if item.get("media-type") not in ("application/xhtml+xml", "text/html"):
                    raise ImportError("EPUB 的阅读顺序包含不支持的内容类型。")
                item_path = _zip_path(base, item["href"])
                # XML decoding respects the document's declared encoding and rejects custom entities.
                element = _parse_epub_xml(archive.read(item_path), xhtml=True)
                # Strip XML namespaces before the text-only HTML parser sees tags.
                for node in element.iter():
                    node.tag = _tag(node)
                pictures = []
                for node in element.iter():
                    source = None
                    if node.tag == "img":
                        source = node.get("src")
                    elif node.tag == "svg":
                        embedded = next((child for child in node.iter() if child.tag == "image"), None)
                        if embedded is not None:
                            source = embedded.get("href") or embedded.get("{http://www.w3.org/1999/xlink}href")
                    if source:
                        image_path = _zip_path(posixpath.dirname(item_path), source)
                        image_count += 1
                        if image_count > MAX_EPUB_IMAGE_REFERENCES:
                            raise ImportError("EPUB 插图数量超过当前支持范围。")
                        payload = image_cache.get(image_path)
                        if payload is None:
                            payload = _validate_image_payload(archive.read(image_path))
                            image_cache[image_path] = payload
                        pictures.append(payload)
                        tail = node.tail
                        attributes = dict(node.attrib)
                        node.clear()
                        node.tag = "div"
                        node.attrib.update(attributes)
                        node.text, node.tail = "\ufffc", tail
                parser = TextExtractor()
                parser.feed(ET.tostring(element, encoding="unicode"))
                parser.close()
                raw_text = "".join(parser.parts)
                source_offsets = list(parser.anchors.values())
                for start, end, _ in parser.links:
                    source_offsets.extend((start, end))
                for item in parser.formats:
                    source_offsets.extend((item.start, item.end))
                source_offsets.extend(page["offset"] for page in parser.pagebreaks)
                text, normalized = _normalize_with_positions(raw_text, source_offsets)
                if text:
                    nav_titles = (entry for root_entry in navigation["toc"] for entry in _walk_navigation(root_entry))
                    chapter_title = next((entry.label for entry in nav_titles if entry.path == item_path and entry.label), "".join(parser.heading).strip()) or f"章节 {len(sections) + 1}"
                    positions = [i for i, char in enumerate(text) if char == "\ufffc"]
                    if len(positions) != len(pictures):
                        raise ImportError("EPUB 插图结构不受支持。")
                    images = dict(zip(positions, pictures))
                    anchors = {name: normalized[offset] for name, offset in parser.anchors.items()}
                    links = []
                    for start, end, href in parser.links:
                        target = _navigation_target(item_path, href)
                        if target and normalized[end] > normalized[start]:
                            links.append(EPUBLink(normalized[start], normalized[end], *target))
                    formats = [
                        EPUBFormatRange(normalized[item.start], normalized[item.end], item.kind, item.value)
                        for item in parser.formats if normalized[item.end] > normalized[item.start]
                    ]
                    for number, page in enumerate(parser.pagebreaks, 1):
                        content_pages.append(NavigationEntry(
                            page["label"] or f"{number}", item_path, page["fragment"], source_offset=normalized[page["offset"]]
                        ))
                    chunks = split_section("epub:" + item_path, chapter_title[:160], text)
                    start = 0
                    for chunk_index, chunk in enumerate(chunks):
                        end = start + len(chunk.text)
                        chunk.images = {offset - start: data for offset, data in images.items() if start <= offset < start + len(chunk.text)}
                        chunk.source_path = item_path
                        chunk.anchors = {
                            name: offset - start for name, offset in anchors.items()
                            if start <= offset < end or chunk_index == len(chunks) - 1 and offset == end
                        }
                        chunk.links = [
                            EPUBLink(max(start, link.start) - start, min(end, link.end) - start, link.path, link.fragment)
                            for link in links if link.start < end and link.end > start
                        ]
                        chunk.formats = [
                            EPUBFormatRange(max(start, item.start) - start, min(end, item.end) - start, item.kind, item.value)
                            for item in formats if item.start < end and item.end > start
                        ]
                        start = end
                    sections.extend(chunks)
            if not sections:
                raise ImportError("EPUB 中没有可阅读的文字章节。")
            if not navigation["page_list"]:
                navigation["page_list"] = content_pages
            book_metadata = {"language": language, "identifier": identifier, "publisher": publisher, "publication_date": publication_date, "description": description, "cover": cover}
            return title[:300], author[:300], sections, navigation, book_metadata
    except ImportError:
        raise
    except Exception:
        raise ImportError("EPUB 结构损坏、内容缺失或 XML 不受支持，无法读取。") from None


def _wait_for_pdf_document(document: QPdfDocument) -> None:
    if document.status() != QPdfDocument.Status.Loading:
        return

    event_loop = QEventLoop()
    timeout = QTimer()
    timeout.setSingleShot(True)

    def finish_loading(*_):
        if document.status() != QPdfDocument.Status.Loading:
            event_loop.quit()

    document.statusChanged.connect(finish_loading)
    timeout.timeout.connect(event_loop.quit)
    timeout.start(PDF_LOAD_TIMEOUT_MS)
    if document.status() == QPdfDocument.Status.Loading:
        event_loop.exec()
    timeout.stop()
    document.statusChanged.disconnect(finish_loading)
    if document.status() == QPdfDocument.Status.Loading:
        raise ImportError("读取 PDF 超时，请检查文件后重试。")


def _pdf_error(error) -> ImportError:
    if error == QPdfDocument.Error.IncorrectPassword:
        return ImportError("PDF 受密码保护，当前版本暂不支持。")
    if error == QPdfDocument.Error.UnsupportedSecurityScheme:
        return ImportError("PDF 使用了当前版本不支持的加密方式。")
    return ImportError("这不是有效或可读取的 PDF 文件。")


def _pdf_metadata(document: QPdfDocument, field, limit: int) -> str:
    try:
        value = document.metaData(field)
    except (RuntimeError, TypeError, ValueError):
        return ""
    if not isinstance(value, str):
        return ""
    return value.strip()[:limit]


def _render_pdf_page(document: QPdfDocument, page_index: int) -> bytes:
    page_size = document.pagePointSize(page_index)
    width_pt, height_pt = float(page_size.width()), float(page_size.height())
    if not (math.isfinite(width_pt) and math.isfinite(height_pt) and width_pt > 0 and height_pt > 0):
        raise ImportError("PDF 页面尺寸无效，无法渲染。")

    page_area = width_pt * height_pt
    if not math.isfinite(page_area) or page_area <= 0:
        raise ImportError("PDF 页面尺寸无效，无法渲染。")
    scale = min(
        2.0,
        MAX_PDF_RENDER_EDGE / max(width_pt, height_pt),
        (MAX_PDF_RENDER_PIXELS / page_area) ** 0.5,
    )
    target_size = QSize(max(1, round(width_pt * scale)), max(1, round(height_pt * scale)))
    image = document.render(page_index, target_size)
    if image.isNull():
        raise ImportError("PDF 页面无法渲染，请检查文件。")

    canvas = QImage(image.size(), QImage.Format.Format_RGB32)
    canvas.fill(QColor("white"))
    painter = QPainter(canvas)
    if not painter.isActive():
        raise ImportError("无法准备 PDF 页面图像。")
    painter.drawImage(0, 0, image)
    painter.end()

    buffer = QBuffer()
    if not buffer.open(QIODevice.OpenModeFlag.WriteOnly):
        raise ImportError("无法编码 PDF 页面图像。")
    saved = canvas.save(buffer, "JPEG", PDF_IMAGE_QUALITY)
    payload = bytes(buffer.data())
    buffer.close()
    if not saved or not payload:
        raise ImportError("无法编码 PDF 页面图像。")
    return payload


def _load_pdf(path: Path) -> tuple[str, str, list[Section], list[NavigationEntry], dict[str, str]]:
    if QPdfDocument is None:
        raise ImportError("PDF 组件不可用，请重新安装阅读器或补装匹配的 PySide6-Pdf。")
    document = QPdfDocument()
    try:
        error = document.load(str(path))
        if error != QPdfDocument.Error.None_:
            raise _pdf_error(error)
        _wait_for_pdf_document(document)
        if document.status() != QPdfDocument.Status.Ready:
            raise _pdf_error(document.error())

        page_count = document.pageCount()
        if page_count <= 0:
            raise ImportError("PDF 中没有可阅读的页面。")
        if page_count > MAX_PDF_PAGES:
            raise ImportError("PDF 页数超过当前支持上限（4096 页）。")

        title = _pdf_metadata(document, QPdfDocument.MetaDataField.Title, 300) or path.stem
        author = _pdf_metadata(document, QPdfDocument.MetaDataField.Author, 300)
        description = _pdf_metadata(document, QPdfDocument.MetaDataField.Subject, 4000)
        sections = []
        page_list = []
        output_size = 0

        for page_index in range(page_count):
            page_label = document.pageLabel(page_index).strip() or str(page_index + 1)
            page_title = f"第 {page_label} 页"[:160]
            source_path = f"pdf:{page_index + 1}"
            page_list.append(NavigationEntry(page_title, source_path, source_offset=0))

            try:
                text = _valid_text(document.getAllText(page_index).text())
            except Exception:
                text = ""
            text = text.replace("\r\n", "\n").replace("\r", "\n").strip()

            if text:
                output_size += len(text.encode("utf-8"))
                if output_size > MAX_PDF_OUTPUT:
                    raise ImportError("PDF 提取的文字或页面图像过大，当前版本无法安全读取。")
                page_sections = split_section(f"pdf:{page_index + 1}", page_title, text)
                for section in page_sections:
                    section.source_path = source_path
                sections.extend(page_sections)
            else:
                payload = _render_pdf_page(document, page_index)
                output_size += len(payload)
                sections.append(Section(
                    f"pdf:{page_index + 1}:0",
                    page_title,
                    "\ufffc",
                    images={0: payload},
                    source_path=source_path,
                ))

            if output_size > MAX_PDF_OUTPUT:
                raise ImportError("PDF 提取的文字或页面图像过大，当前版本无法安全读取。")

        metadata = {"description": description}
        return title, author, sections, page_list, metadata
    except ImportError:
        raise
    except Exception:
        raise ImportError("PDF 结构损坏或页面内容不受支持，无法读取。") from None
    finally:
        document.close()


def load_book(file: str | Path, encoding="auto") -> Book:
    path = Path(file)
    try:
        if path.suffix.lower() not in (".txt", ".epub", ".pdf"):
            raise ImportError("请选择 TXT、EPUB 或 PDF 文件。")
        if not path.is_file():
            raise ImportError("文件不存在或无法访问，请重新定位文件。")
        size = path.stat().st_size
        if size > MAX_FILE:
            raise ImportError("文件超过 64 MiB，当前版本暂不支持。")
        if size == 0:
            raise ImportError("这个文件是空的。")
        path = path.resolve()
        book_id = sha256(str(path).casefold().encode("utf-8")).hexdigest()[:24]
        if path.suffix.lower() == ".txt":
            with path.open("rb") as stream:
                data = stream.read(MAX_FILE + 1)
            if len(data) > MAX_FILE:
                raise ImportError("文件超过 64 MiB，当前版本暂不支持。")
            text, detected = decode_text(data, encoding)
            return Book(book_id, str(path), path.stem, sections=_parse_validated_txt(text), encoding=detected, digest=sha256(data).hexdigest())
        with path.open("rb") as stream:
            digest = file_digest(stream, "sha256").hexdigest()
        if path.suffix.lower() == ".pdf":
            title, author, sections, page_list, metadata = _load_pdf(path)
            return Book(book_id, str(path), title, author, sections, "PDF", page_list=page_list, digest=digest, **metadata)
        title, author, sections, navigation, metadata = _load_epub(path)
        return Book(book_id, str(path), title, author, sections, "EPUB", navigation["toc"], navigation["page_list"], navigation["landmarks"], digest=digest, **metadata)
    except ImportError:
        raise
    except (OSError, ValueError):
        raise ImportError("读取文件失败，请检查权限，或重新定位文件。") from None
