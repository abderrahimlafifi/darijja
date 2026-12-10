from __future__ import annotations

import re
from pathlib import Path

import pytest
from PIL import Image, ImageStat
from pypdf import PdfReader

from app.converters.images import BORDER, PAGE_SIZES, image_to_pdf
from app.errors import FileProblem

from . import samples

LETTER = PAGE_SIZES["letter"]


def page_size(pdf: Path, index: int = 0) -> tuple[float, float]:
    box = PdfReader(pdf).pages[index].mediabox
    return float(box.width), float(box.height)


def placed_image(pdf: Path, index: int = 0) -> tuple[float, float, float, float]:
    """(width, height, x, y) of the image as drawn on the page."""
    content = PdfReader(pdf).pages[index].get_contents().get_data().decode("latin-1")
    match = re.search(r"([\d.]+) 0 0 ([\d.]+) ([\d.]+) ([\d.]+) cm", content)
    assert match, content
    w, h, x, y = (float(v) for v in match.groups())
    return w, h, x, y


def embedded_image(pdf: Path, index: int = 0) -> Image.Image:
    return PdfReader(pdf).pages[index].images[0].image


def brightness(img: Image.Image, box: tuple[int, int, int, int]) -> float:
    return ImageStat.Stat(img.convert("L").crop(box)).mean[0]


def test_upright_jpeg_is_embedded_without_recompression(files_dir: Path) -> None:
    src = samples.make_jpg(files_dir / "photo.jpg")
    out = files_dir / "photo.pdf"

    assert image_to_pdf(src, "photo.jpg", out) == 1

    reader = PdfReader(out)
    xobject = reader.pages[0]["/Resources"]["/XObject"]
    stream = next(iter(xobject.values())).get_object()
    assert stream["/Filter"] == "/DCTDecode"
    assert stream.get_data() == src.read_bytes()


def test_landscape_image_gets_landscape_letter_page_and_fits(files_dir: Path) -> None:
    src = samples.make_jpg(files_dir / "wide.jpg")  # 1200 x 800
    out = files_dir / "wide.pdf"
    image_to_pdf(src, "wide.jpg", out)

    page_w, page_h = page_size(out)
    assert (round(page_w), round(page_h)) == (792, 612)

    w, h, x, y = placed_image(out)
    assert w / h == pytest.approx(1200 / 800, rel=1e-3)
    # Fit inside the page margins, touching at least one pair of them.
    assert x >= BORDER - 0.01 and y >= BORDER - 0.01
    assert x + w <= page_w - BORDER + 0.01 and y + h <= page_h - BORDER + 0.01
    assert w == pytest.approx(page_w - 2 * BORDER) or h == pytest.approx(page_h - 2 * BORDER)
    # Centered.
    assert x == pytest.approx(page_w - x - w, abs=0.5)
    assert y == pytest.approx(page_h - y - h, abs=0.5)


def test_exif_rotation_is_applied(files_dir: Path) -> None:
    # Pixels are stored sideways (800 x 1200); EXIF orientation 6 turns them
    # back into an upright 1200 x 800 landscape picture.
    src = samples.make_jpg(files_dir / "camera.jpg", exif_orientation=6)
    with Image.open(src) as stored:
        assert stored.size == (800, 1200)

    out = files_dir / "camera.pdf"
    image_to_pdf(src, "camera.jpg", out)

    page_w, page_h = page_size(out)
    assert page_w > page_h, "upright picture is landscape"
    img = embedded_image(out)
    assert img.width > img.height
    # The white arrow is at the top of the upright picture.
    w, h = img.size
    top = brightness(img, (0, 0, w, h // 3))
    bottom = brightness(img, (0, 2 * h // 3, w, h))
    assert top > bottom + 5


def test_transparent_png_is_placed_on_white(files_dir: Path) -> None:
    src = samples.make_png(files_dir / "logo.png")
    out = files_dir / "logo.pdf"
    image_to_pdf(src, "logo.png", out)

    assert page_size(out)[1] > page_size(out)[0]  # square image -> portrait page
    img = embedded_image(out).convert("RGB")
    # The transparent band (rows 600-700 of 900) must come out white.
    assert img.getpixel((450, 650)) == (255, 255, 255)
    assert img.getpixel((450, 850)) != (255, 255, 255)


@pytest.mark.parametrize(
    ("fmt", "name"),
    [("GIF", "anim.gif"), ("BMP", "paint.bmp"), ("WEBP", "web.webp"), ("HEIF", "iphone.heic")],
)
def test_other_image_formats(files_dir: Path, fmt: str, name: str) -> None:
    src = samples.make_image(files_dir / name, fmt)
    out = files_dir / f"{name}.pdf"

    assert image_to_pdf(src, name, out) == 1
    assert len(PdfReader(out).pages) == 1


def test_multipage_tiff_becomes_several_pages(files_dir: Path) -> None:
    src = samples.make_multipage_tiff(files_dir / "scan.tiff", pages=3)
    out = files_dir / "scan.pdf"

    assert image_to_pdf(src, "scan.tiff", out) == 3
    assert len(PdfReader(out).pages) == 3


def test_a4_page_size(files_dir: Path) -> None:
    src = samples.make_png(files_dir / "square.png")
    out = files_dir / "square.pdf"
    image_to_pdf(src, "square.png", out, page_size="a4")

    w, h = page_size(out)
    assert (round(w), round(h)) == (595, 842)


def test_corrupt_image_gives_friendly_error(files_dir: Path) -> None:
    src = files_dir / "broken.jpg"
    src.write_bytes(b"\xff\xd8\xff\xe0 definitely not a real jpeg")

    with pytest.raises(FileProblem) as caught:
        image_to_pdf(src, "broken.jpg", files_dir / "broken.pdf")
    assert "broken.jpg" in caught.value.message
    assert "damaged" in caught.value.message
