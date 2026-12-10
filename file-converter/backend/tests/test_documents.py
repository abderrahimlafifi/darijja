from __future__ import annotations

from pathlib import Path

import pytest
from pypdf import PdfReader

from app.classify import Kind, classify
from app.converters.documents import LibreOffice, is_encrypted
from app.errors import FileProblem

from . import samples
from .conftest import needs_libreoffice


def text_of(pdf: Path) -> str:
    return "\n".join(page.extract_text() or "" for page in PdfReader(pdf).pages)


def convert(office: LibreOffice, src: Path) -> Path:
    return office.convert(src, src.name, src.parent / "out", src.parent / "tmp")


@needs_libreoffice
def test_docx_keeps_pages_and_text(office: LibreOffice, files_dir: Path) -> None:
    src = samples.make_docx(files_dir / "letter.docx", title="Quarterly report")
    pdf = convert(office, src)

    assert len(PdfReader(pdf).pages) == 2  # the document has a page break
    text = text_of(pdf)
    assert "Quarterly report" in text
    assert "Coffee" in text and "$3.50" in text
    assert "Second page of the Word document." in text


@needs_libreoffice
def test_xlsx(office: LibreOffice, files_dir: Path) -> None:
    pdf = convert(office, samples.make_xlsx(files_dir / "budget.xlsx"))
    text = text_of(pdf)
    assert "Monthly budget" in text
    assert "Groceries" in text and "420.75" in text


@needs_libreoffice
@pytest.mark.parametrize("encoding", ["utf-8", "cp1252"])
def test_txt_in_any_common_encoding(office: LibreOffice, files_dir: Path, encoding: str) -> None:
    src = samples.make_txt(files_dir / "notes.txt", "Notes from the café\nLine two\n", encoding)
    text = text_of(convert(office, src))
    assert "Notes from the café" in text
    assert "Line two" in text


@needs_libreoffice
def test_csv_reads_quoted_commas(office: LibreOffice, files_dir: Path) -> None:
    text = text_of(convert(office, samples.make_csv(files_dir / "people.csv")))
    assert "Austin, TX" in text
    assert "Carol" in text


@needs_libreoffice
def test_html(office: LibreOffice, files_dir: Path) -> None:
    src = files_dir / "page.html"
    src.write_text("<html><body><h1>Hello from HTML</h1><p>A paragraph.</p></body></html>")
    text = text_of(convert(office, src))
    assert "Hello from HTML" in text


@needs_libreoffice
def test_password_protected_docx(office: LibreOffice, files_dir: Path) -> None:
    src = samples.make_encrypted_docx(files_dir / "private.docx")
    with pytest.raises(FileProblem) as caught:
        convert(office, src)
    assert "password-protected" in caught.value.message
    assert caught.value.name == "private.docx"


@needs_libreoffice
def test_corrupt_docx(office: LibreOffice, files_dir: Path) -> None:
    src = files_dir / "broken.docx"
    src.write_bytes(b"PK\x03\x04 this zip is cut short")
    with pytest.raises(FileProblem) as caught:
        convert(office, src)
    assert "damaged" in caught.value.message


def test_encryption_detection(files_dir: Path) -> None:
    assert is_encrypted(samples.make_encrypted_docx(files_dir / "locked.docx"))
    assert not is_encrypted(samples.make_docx(files_dir / "open.docx"))
    assert not is_encrypted(samples.make_txt(files_dir / "plain.txt"))


@pytest.mark.parametrize(
    ("name", "kind"),
    [
        ("report.docx", Kind.DOCUMENT),
        ("sheet.XLSX", Kind.DOCUMENT),
        ("notes.txt", Kind.DOCUMENT),
        ("deck.pptx", Kind.DOCUMENT),
        ("photo.HEIC", Kind.IMAGE),
        ("scan.pdf", Kind.PDF),
        ("movie.mp4", Kind.UNSUPPORTED),
        ("song.mp3", Kind.UNSUPPORTED),
        ("backup.zip", Kind.UNSUPPORTED),
        ("setup.exe", Kind.UNSUPPORTED),
    ],
)
def test_classify_by_extension(files_dir: Path, name: str, kind: Kind) -> None:
    path = files_dir / name
    path.write_bytes(b"x")
    assert classify(name, path).kind == kind


def test_classify_by_content_when_extension_is_missing(files_dir: Path) -> None:
    pdf = samples.make_pdf(files_dir / "download")
    image = samples.make_png(files_dir / "image-without-extension")
    other = files_dir / "mystery.xyz"
    other.write_bytes(b"\x00\x01\x02")

    assert classify("download", pdf).kind == Kind.PDF
    assert classify("image-without-extension", image).kind == Kind.IMAGE
    found = classify("mystery.xyz", other)
    assert found.kind == Kind.UNSUPPORTED
    assert "can't be shown as pages" in found.reason
