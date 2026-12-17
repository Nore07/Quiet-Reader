"""XHTML compatibility with synthetic EPUBs only. Never edit the source archive."""
from hashlib import sha256
from zipfile import ZipFile

import pytest
from PySide6.QtCore import QBuffer, QIODevice
from PySide6.QtGui import QImage

from quietreader.content import local


def image_bytes():
    image = QImage(4, 3, QImage.Format.Format_RGB32)
    image.fill(0x527D95)
    out = QBuffer()
    assert out.open(QIODevice.OpenModeFlag.WriteOnly) and image.save(out, "PNG")
    return bytes(out.data())


def epub(path, body, *, nav=None, encoding="utf-8"):
    xml = f'<?xml version="1.0" encoding="{encoding}"?>'
    html = f'<html xmlns="http://www.w3.org/1999/xhtml"><body>{body}</body></html>'
    toc = '<item id="n" href="contents.xhtml" media-type="application/xhtml+xml" properties="nav"/>' if nav else ''
    with ZipFile(path, "w") as archive:
        archive.writestr("mimetype", "application/epub+zip")
        archive.writestr("META-INF/container.xml",
                         '<container><rootfiles><rootfile full-path="book.opf"/></rootfiles></container>')
        archive.writestr("book.opf", f'<package><manifest>{toc}'
                         '<item id="a" href="one.xhtml" media-type="application/xhtml+xml"/>'
                         '<item id="b" href="two.xhtml" media-type="application/xhtml+xml"/>'
                         '<item id="img" href="scene.png" media-type="image/png"/>'
                         '</manifest><spine><itemref idref="a"/><itemref idref="b"/></spine></package>')
        archive.writestr("one.xhtml", (xml + html).encode(encoding))
        archive.writestr("scene.png", image_bytes())
        archive.writestr("two.xhtml", "<html><body><p>第二章仍可读。</p></body></html>")
        if nav:
            archive.writestr("contents.xhtml", f"<html><body><nav>{nav}</nav></body></html>")
    return path


@pytest.mark.parametrize("encoding", ["utf-8", "utf-16"])
def test_bare_alt_keeps_both_images_anchors_and_following_chapter(tmp_path, encoding):
    path = epub(tmp_path / "插图.epub",
                '<p>山前</p><p><img src="scene.png" class="art" alt /></p>'
                '<p id="lake">湖边</p><img alt src="scene.png"/><p>山后</p>', encoding=encoding)
    original = path.read_bytes()
    book = local.load_book(path)
    assert path.read_bytes() == original and book.digest == sha256(original).hexdigest()
    first, second = book.sections
    assert first.text.split() == ["山前", "\ufffc", "湖边", "\ufffc", "山后"]
    assert first.anchors["lake"] == first.text.index("湖边")
    assert list(first.images) == [i for i, char in enumerate(first.text) if char == "\ufffc"]
    assert list(first.images.values()) == [image_bytes(), image_bytes()]
    assert second.text == "第二章仍可读。"


def test_empty_css_attribute_preserves_bold_and_link(tmp_path):
    path = epub(tmp_path / "格式.epub",
                '<p>前文<b font-size:="">重点文字</b><a href="two.xhtml">下章</a>后文</p>')
    before = path.read_bytes()
    first = local.load_book(path).sections[0]
    assert path.read_bytes() == before
    assert first.text == "前文重点文字下章后文"
    assert [(r.kind, first.text[r.start:r.end]) for r in first.formats] == [("bold", "重点文字")]
    assert len(first.links) == 1
    link = first.links[0]
    assert first.text[link.start:link.end] == "下章" and link.path == "two.xhtml"


@pytest.mark.parametrize("first", ["&nbsp;", '<b font-size:="">正文</b>'])
def test_markup_and_html_entities_can_be_combined(tmp_path, first):
    book = local.load_book(epub(tmp_path / "混排.epub",
                                f'<p>{first}<img alt src="scene.png" /> &copy;'
                                '<b font-size:="">结束</b></p>',
                                nav='<a href="one.xhtml"><b font-size:="">第一章</b></a>'))
    assert book.sections[0].title == "第一章"
    assert "©" in book.sections[0].text and book.sections[0].text.endswith("结束")
    assert len(book.sections[0].images) == 1


@pytest.mark.parametrize("body", [
    '<img src="scene.png" title />',
    '<img src="scene.png" alt alt="second" />',
    '<b font-size:="unexpected">文字</b>',
    '<b font-size:="">文字</i>',
    '<p>&unknown;</p><img src="scene.png" alt/>',
    '<p>文字</p><img src="missing.png" alt/>',
])
def test_unrelated_errors_are_not_silently_dropped(tmp_path, body):
    path = epub(tmp_path / "不完整.epub", body)
    original = path.read_bytes()
    with pytest.raises(local.ImportError):
        local.load_book(path)
    assert path.read_bytes() == original


def test_repair_preserves_attribute_names_values_and_xml_literals():
    markup = """<?xml version="1.0"?>
    <!DOCTYPE html>
    <html xmlns:x="http://www.w3.org/1999/xhtml">
      <!-- <img alt/> &copy; -->
      <?note <img alt/> &copy; ?>
      <p><![CDATA[<img alt/> &copy; <b font-size:="">]]></p>
      <x:img alt-text="same" altitude="12" alt = "rock > land" title="a alt /> &copy;"/>
      <b title='literal font-size:=""' font-size: = ''>甲乙</b>
      <img src="scene.png" title="&gt; alt &amp; alt" alt />
    </html>"""
    root = local._parse_epub_xml(markup.encode(), xhtml=True)
    assert root[0].text == '<img alt/> &copy; <b font-size:="">'
    assert root[1].attrib == {"alt-text": "same", "altitude": "12",
                               "alt": "rock > land", "title": "a alt /> ©"}
    assert root[2].attrib == {"title": 'literal font-size:=""'}
    assert root[2].text == "甲乙"
    assert root[3].attrib == {"alt": "", "src": "scene.png", "title": "> alt & alt"}


def test_well_formed_bytes_are_always_parsed_first(monkeypatch):
    def unexpected(*args, **kwargs):
        pytest.fail("well-formed chapters do not need a compatibility pass")

    monkeypatch.setattr(local, "_repair_epub_markup", unexpected)
    xml = b'<html><img src="a" alt="caption"/><b style="font-size: 20px">A &amp; B</b></html>'
    root = local._parse_epub_xml(xml, xhtml=True)
    assert root[0].get("alt") == "caption" and root[1].text == "A & B"


def test_attribute_repair_is_only_available_for_xhtml():
    with pytest.raises(local.ET.ParseError):
        local._parse_epub_xml(b'<ncx><img alt /></ncx>')
    assert local._parse_epub_xml(b"<ncx>&copy;</ncx>").text == "©"


def test_markup_repair_never_discards_a_broken_chapter(tmp_path):
    path = epub(tmp_path / "章.epub", '<b font-size:="">前文</b><img alt src="scene.png"/><p>没有结束')
    with pytest.raises(local.ImportError):
        local.load_book(path)
