"""Images to PDF pages: one image per page, fit to the page, EXIF rotation applied."""

from __future__ import annotations

import io
import threading
from pathlib import Path

import img2pdf
from PIL import Image, ImageOps, UnidentifiedImageError

from ..errors import corrupt, image_too_large

# Largest image we place on a page (about 11000 x 11000). Pillow itself refuses
# anything above twice its own limit, which we align with ours.
MAX_PIXELS = 120_000_000
Image.MAX_IMAGE_PIXELS = MAX_PIXELS

PAGE_SIZES = {
    "letter": (img2pdf.in_to_pt(8.5), img2pdf.in_to_pt(11)),
    "a4": (img2pdf.mm_to_pt(210), img2pdf.mm_to_pt(297)),
}
BORDER = img2pdf.in_to_pt(0.25)

# Formats that hold photos; re-encoded as high quality JPEG. Others as PNG.
_PHOTO_FORMATS = {"JPEG", "MPO", "HEIF", "AVIF", "WEBP"}
_EXIF_ORIENTATION = 0x0112

_plugins_lock = threading.Lock()
_plugins_ready = False


def register_image_plugins() -> None:
    """Teach Pillow to open HEIC/HEIF (iPhone photos)."""
    global _plugins_ready
    with _plugins_lock:
        if _plugins_ready:
            return
        from pillow_heif import register_heif_opener

        register_heif_opener()
        _plugins_ready = True


def _flatten(img: Image.Image) -> Image.Image:
    """Return an RGB or L image; transparent areas become white."""
    if img.mode in ("I;16", "I;16B", "I;16L", "I;16N", "I"):
        img = img.convert("I").point(lambda v: v * (1 / 256)).convert("L")
    elif img.mode == "F":
        img = img.convert("L")

    if img.mode == "P":
        img = img.convert("RGBA" if "transparency" in img.info else "RGB")
    if img.mode in ("LA", "La", "PA"):
        img = img.convert("RGBA")
    if img.mode in ("RGBA", "RGBa"):
        background = Image.new("RGB", img.size, "white")
        background.paste(img, mask=img.getchannel("A"))
        return background
    if img.mode in ("1", "L", "RGB"):
        return img
    return img.convert("RGB")


def _encode(img: Image.Image, photo: bool) -> bytes:
    buf = io.BytesIO()
    if photo:
        img.save(buf, format="JPEG", quality=92, optimize=True, subsampling="4:2:0")
    else:
        img.save(buf, format="PNG", optimize=False, compress_level=6)
    return buf.getvalue()


def _frames(img: Image.Image) -> list[Image.Image]:
    """Multi-page TIFFs become several pages; animations use the first frame."""
    if img.format != "TIFF":
        return [img]
    frames = []
    for index in range(getattr(img, "n_frames", 1)):
        img.seek(index)
        frames.append(img.copy())
    return frames


def _page_images(src: Path, name: str) -> list[bytes]:
    register_image_plugins()
    try:
        with Image.open(src) as img:
            if img.width * img.height > MAX_PIXELS:
                raise image_too_large(name)
            fmt = img.format or ""
            orientation = img.getexif().get(_EXIF_ORIENTATION, 1)
            if fmt == "JPEG" and orientation in (0, 1) and img.mode in ("L", "RGB"):
                # Upright JPEG: embed the original bytes, no quality loss.
                img.load()
                return [src.read_bytes()]
            photo = fmt in _PHOTO_FORMATS
            pages = []
            for frame in _frames(img):
                frame.load()
                upright = ImageOps.exif_transpose(frame) or frame
                pages.append(_encode(_flatten(upright), photo))
            return pages
    except Image.DecompressionBombError:
        raise image_too_large(name) from None
    except (UnidentifiedImageError, OSError, ValueError, SyntaxError, EOFError):
        raise corrupt(name) from None


def image_to_pdf(src: Path, name: str, out: Path, page_size: str = "letter") -> int:
    """Write a PDF with one page per image frame. Returns the page count."""
    pages = _page_images(src, name)
    layout = img2pdf.get_layout_fun(
        pagesize=PAGE_SIZES[page_size],
        border=(BORDER, BORDER),
        fit=img2pdf.FitMode.into,
        auto_orient=True,
    )
    try:
        pdf = img2pdf.convert(pages, layout_fun=layout, rotation=img2pdf.Rotation.ifvalid)
    except Exception as exc:  # img2pdf raises many types for odd images
        raise corrupt(name) from exc
    out.write_bytes(pdf)
    return len(pages)
