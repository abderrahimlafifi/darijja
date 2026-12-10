from __future__ import annotations

from pathlib import Path

import pytest
from pypdf import PdfReader

from app.converters.images import image_to_pdf
from app.converters.pdfs import check_pdf, merge_pdfs
from app.errors import FileProblem

from . import samples


def page_texts(pdf: Path) -> list[str]:
    return [(page.extract_text() or "").strip() for page in PdfReader(pdf).pages]


def test_merges_in_the_given_order(files_dir: Path) -> None:
    a = samples.make_pdf(files_dir / "a.pdf", ["A1", "A2"])
    b = samples.make_pdf(files_dir / "b.pdf", ["B1"])
    c = samples.make_pdf(files_dir / "c.pdf", ["C1", "C2", "C3"])
    out = files_dir / "merged.pdf"

    pages, problems = merge_pdfs([(c, "c.pdf"), (a, "a.pdf"), (b, "b.pdf")], out)

    assert problems == []
    assert pages == 6
    assert page_texts(out) == ["C1", "C2", "C3", "A1", "A2", "B1"]


def test_mixes_images_and_pdfs(files_dir: Path) -> None:
    photo = image_to_pdf(samples.make_jpg(files_dir / "p.jpg"), "p.jpg", files_dir / "p.pdf")
    assert photo == 1
    doc = samples.make_pdf(files_dir / "doc.pdf", ["Doc page"])
    out = files_dir / "merged.pdf"

    pages, _ = merge_pdfs([(files_dir / "p.pdf", "p.jpg"), (doc, "doc.pdf")], out)

    assert pages == 2
    assert page_texts(out)[1] == "Doc page"
    assert PdfReader(out).pages[0].images, "first page is the photo"


def test_pdf_with_only_an_owner_password_is_merged(files_dir: Path) -> None:
    locked = samples.make_pdf(files_dir / "no-print.pdf", ["Restricted"], owner_password="owner")
    assert PdfReader(locked).is_encrypted
    out = files_dir / "merged.pdf"

    pages, problems = merge_pdfs([(locked, "no-print.pdf")], out)

    assert (pages, problems) == (1, [])
    assert page_texts(out) == ["Restricted"]
    assert not PdfReader(out).is_encrypted


def test_password_protected_pdf_is_reported(files_dir: Path) -> None:
    locked = samples.make_pdf(files_dir / "bank.pdf", ["Secret"], user_password="1234")

    with pytest.raises(FileProblem) as caught:
        check_pdf(locked, "bank.pdf")
    assert caught.value.message.startswith("“bank.pdf” is password-protected")


def test_corrupt_pdf_is_skipped_and_the_rest_merged(files_dir: Path) -> None:
    good = samples.make_pdf(files_dir / "good.pdf", ["Good"])
    bad = samples.make_corrupt_pdf(files_dir / "bad.pdf")
    out = files_dir / "merged.pdf"

    pages, problems = merge_pdfs([(bad, "bad.pdf"), (good, "good.pdf")], out)

    assert pages == 1
    assert page_texts(out) == ["Good"]
    assert [p.name for p in problems] == ["bad.pdf"]
    assert "damaged" in problems[0].message


def test_nothing_mergeable_writes_nothing(files_dir: Path) -> None:
    bad = samples.make_corrupt_pdf(files_dir / "bad.pdf")
    out = files_dir / "merged.pdf"

    pages, problems = merge_pdfs([(bad, "bad.pdf")], out)

    assert pages == 0
    assert len(problems) == 1
    assert not out.exists()
