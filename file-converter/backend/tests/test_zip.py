from __future__ import annotations

import zipfile
from datetime import date
from pathlib import Path

import pytest

from app.converters.archive import build_zip
from app.naming import dedupe_names, output_name, safe_name

from . import samples


def test_zip_keeps_names_and_bytes(files_dir: Path) -> None:
    photo = samples.make_jpg(files_dir / "photo.jpg")
    video = samples.make_fake_video(files_dir / "clip.mp4")
    notes = samples.make_txt(files_dir / "notes.txt")
    out = files_dir / "out.zip"

    names = build_zip([(photo, "Beach Day.jpg"), (video, "clip.mp4"), (notes, "notes.txt")], out)

    assert names == ["Beach Day.jpg", "clip.mp4", "notes.txt"]
    with zipfile.ZipFile(out) as zf:
        assert zf.testzip() is None
        assert zf.namelist() == names
        assert zf.read("Beach Day.jpg") == photo.read_bytes()
        assert zf.read("clip.mp4") == video.read_bytes()
        assert zf.read("notes.txt") == notes.read_bytes()
        # Already compressed files are stored, text is compressed.
        assert zf.getinfo("Beach Day.jpg").compress_type == zipfile.ZIP_STORED
        assert zf.getinfo("notes.txt").compress_type == zipfile.ZIP_DEFLATED


def test_zip_renames_duplicates(files_dir: Path) -> None:
    one = files_dir / "1"
    one.write_bytes(b"first")
    two = files_dir / "2"
    two.write_bytes(b"second")
    three = files_dir / "3"
    three.write_bytes(b"third")
    out = files_dir / "out.zip"

    build_zip([(one, "file.jpg"), (two, "file.jpg"), (three, "file.jpg")], out)

    with zipfile.ZipFile(out) as zf:
        assert zf.namelist() == ["file.jpg", "file (1).jpg", "file (2).jpg"]
        assert zf.read("file (2).jpg") == b"third"


def test_zip_keeps_unicode_names(files_dir: Path) -> None:
    src = files_dir / "x"
    src.write_bytes(b"hola")
    out = files_dir / "out.zip"

    build_zip([(src, "Résumé – final.txt")], out)

    with zipfile.ZipFile(out) as zf:
        info = zf.infolist()[0]
        assert info.filename == "Résumé – final.txt"
        assert info.flag_bits & 0x800  # names stored as UTF-8


@pytest.mark.parametrize(
    ("names", "expected"),
    [
        (["a.txt", "b.txt"], ["a.txt", "b.txt"]),
        (["file.jpg", "file.jpg"], ["file.jpg", "file (1).jpg"]),
        (["File.JPG", "file.jpg"], ["File.JPG", "file (1).jpg"]),
        (["README", "README"], ["README", "README (1)"]),
        (["a.tar.gz", "a.tar.gz"], ["a.tar.gz", "a (1).tar.gz"]),
        (["x.jpg", "x (1).jpg", "x.jpg"], ["x.jpg", "x (1).jpg", "x (2).jpg"]),
    ],
)
def test_dedupe_names(names: list[str], expected: list[str]) -> None:
    assert dedupe_names(names) == expected


@pytest.mark.parametrize(
    ("raw", "expected"),
    [
        ("photo.jpg", "photo.jpg"),
        ("folder/sub/photo.jpg", "photo.jpg"),
        ("C:\\Users\\me\\Desktop\\photo.jpg", "photo.jpg"),
        ("../../etc/passwd", "passwd"),
        ("bad\x00name.txt", "badname.txt"),
        ("", "file"),
        (None, "file"),
        ("...", "file"),
    ],
)
def test_safe_name(raw: str | None, expected: str) -> None:
    assert safe_name(raw) == expected


def test_safe_name_shortens_very_long_names() -> None:
    name = safe_name("a" * 400 + ".pdf")
    assert name.endswith(".pdf")
    assert len(name.encode()) <= 200


def test_output_name() -> None:
    assert output_name("zip", "2026-07-04") == "converted-2026-07-04.zip"
    today = date.today().isoformat()
    assert output_name("pdf") == f"converted-{today}.pdf"
    assert output_name("pdf", "not-a-date") == f"converted-{today}.pdf"
    assert output_name("pdf", "2026-13-45") == f"converted-{today}.pdf"
