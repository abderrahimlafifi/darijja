"""Generate sample files for tests and for trying the app by hand.

Every function writes one file and returns its path. Nothing here is needed
at runtime; python-docx and openpyxl are dev dependencies.
"""

from __future__ import annotations

from pathlib import Path

from PIL import Image, ImageDraw, ImageFont
from pypdf import PdfWriter
from pypdf.generic import (
    DecodedStreamObject,
    DictionaryObject,
    NameObject,
)


def _font(size: int) -> ImageFont.ImageFont:
    try:
        return ImageFont.load_default(size=size)
    except TypeError:  # very old Pillow
        return ImageFont.load_default()


def _picture(size: tuple[int, int], label: str, color: str, mode: str = "RGB") -> Image.Image:
    """A picture with an arrow and the word TOP, so rotation mistakes are obvious."""
    w, h = size
    img = Image.new(mode, size, color)
    draw = ImageDraw.Draw(img)
    arrow = [(w // 2, h // 10), (w // 2 - w // 8, h // 3), (w // 2 + w // 8, h // 3)]
    draw.polygon(arrow, fill="white")
    draw.text((w // 2, h // 10 + 10), "TOP", fill="black", anchor="mt", font=_font(h // 20))
    draw.text((w // 2, h // 2), label, fill="white", anchor="mm", font=_font(max(14, h // 12)))
    return img


def make_jpg(path: Path, label: str = "JPG photo", exif_orientation: int | None = None) -> Path:
    """A 1200x800 JPEG. With exif_orientation=6 viewers show it rotated to portrait."""
    img = _picture((1200, 800), label, "#2563eb")
    if exif_orientation:
        # Store the pixels as a camera would (sideways) and let EXIF say how to
        # turn them upright. Orientation 6 means "rotate 90 degrees clockwise".
        img = img.transpose(Image.Transpose.ROTATE_90)
        exif = Image.Exif()
        exif[0x0112] = exif_orientation
        img.save(path, "JPEG", quality=90, exif=exif.tobytes())
    else:
        img.save(path, "JPEG", quality=90)
    return path


def make_png(path: Path, label: str = "PNG with transparency") -> Path:
    img = _picture((900, 900), label, "#16a34a", mode="RGBA")
    # Clear a band across the middle to make it transparent.
    draw = ImageDraw.Draw(img)
    draw.rectangle([0, 600, 900, 700], fill=(0, 0, 0, 0))
    img.save(path, "PNG")
    return path


def make_image(path: Path, fmt: str, label: str | None = None) -> Path:
    """GIF, BMP, WEBP, TIFF or HEIF image."""
    img = _picture((800, 600), label or f"{fmt} image", "#9333ea")
    if fmt == "HEIF":
        from pillow_heif import register_heif_opener

        register_heif_opener()
    if fmt == "GIF":
        img = img.convert("P")
    img.save(path, fmt)
    return path


def make_multipage_tiff(path: Path, pages: int = 3) -> Path:
    frames = [_picture((600, 800), f"TIFF page {i + 1}", "#ea580c") for i in range(pages)]
    frames[0].save(path, "TIFF", save_all=True, append_images=frames[1:])
    return path


def _text_page(writer: PdfWriter, text: str) -> None:
    page = writer.add_blank_page(width=612, height=792)
    font = DictionaryObject(
        {
            NameObject("/Type"): NameObject("/Font"),
            NameObject("/Subtype"): NameObject("/Type1"),
            NameObject("/BaseFont"): NameObject("/Helvetica"),
        }
    )
    page[NameObject("/Resources")] = DictionaryObject(
        {NameObject("/Font"): DictionaryObject({NameObject("/F1"): writer._add_object(font)})}
    )
    safe = text.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)")
    stream = DecodedStreamObject()
    stream.set_data(f"BT /F1 28 Tf 72 700 Td ({safe}) Tj ET".encode("latin-1"))
    page[NameObject("/Contents")] = writer._add_object(stream)


def make_pdf(
    path: Path,
    texts: list[str] | None = None,
    user_password: str | None = None,
    owner_password: str | None = None,
) -> Path:
    """A PDF with one line of text per page, optionally encrypted."""
    writer = PdfWriter()
    for text in texts or ["PDF page 1", "PDF page 2"]:
        _text_page(writer, text)
    if user_password is not None or owner_password is not None:
        writer.encrypt(
            user_password=user_password or "",
            owner_password=owner_password,
            algorithm="AES-256",
        )
    with path.open("wb") as fh:
        writer.write(fh)
    return path


def make_corrupt_pdf(path: Path) -> Path:
    path.write_bytes(b"%PDF-1.7\n1 0 obj << /Type /Catalog >>\nthis is not really a pdf\n")
    return path


def make_docx(path: Path, title: str = "Sample Word document") -> Path:
    from docx import Document
    from docx.shared import Pt

    doc = Document()
    doc.add_heading(title, level=1)
    para = doc.add_paragraph("This paragraph has ")
    para.add_run("bold").bold = True
    para.add_run(" and ")
    para.add_run("italic").italic = True
    para.add_run(" text.")
    for item in ("First bullet", "Second bullet"):
        doc.add_paragraph(item, style="List Bullet")
    table = doc.add_table(rows=3, cols=2)
    table.style = "Table Grid"
    for row, (a, b) in enumerate([("Item", "Price"), ("Coffee", "$3.50"), ("Bagel", "$2.25")]):
        table.cell(row, 0).text = a
        table.cell(row, 1).text = b
    doc.add_page_break()
    end = doc.add_paragraph("Second page of the Word document.")
    end.runs[0].font.size = Pt(14)
    doc.save(path)
    return path


def make_encrypted_docx(path: Path, password: str = "secret") -> Path:
    from msoffcrypto.format.ooxml import OOXMLFile

    plain = path.with_name(f"{path.stem}-plain.docx")
    make_docx(plain)
    with plain.open("rb") as src, path.open("wb") as out:
        OOXMLFile(src).encrypt(password, out)
    plain.unlink()
    return path


def make_xlsx(path: Path, title: str = "Monthly budget") -> Path:
    from openpyxl import Workbook
    from openpyxl.styles import Font

    wb = Workbook()
    ws = wb.active
    ws.title = "Budget"
    ws["A1"] = title
    ws["A1"].font = Font(bold=True, size=14)
    rows = [("Category", "Amount"), ("Rent", 1500), ("Groceries", 420.75), ("Utilities", 180)]
    for r, (a, b) in enumerate(rows, start=3):
        ws.cell(row=r, column=1, value=a)
        ws.cell(row=r, column=2, value=b)
    ws.cell(row=7, column=1, value="Total").font = Font(bold=True)
    ws.cell(row=7, column=2, value="=SUM(B4:B6)")
    ws.column_dimensions["A"].width = 18
    wb.save(path)
    return path


def make_txt(path: Path, text: str | None = None, encoding: str = "utf-8") -> Path:
    body = text or (
        "Sample text file\n\n"
        "Plain text becomes a PDF page with the same lines.\n"
        "Special characters work too: café, naïve, “quotes”, and $100.\n"
    )
    path.write_bytes(body.encode(encoding))
    return path


def make_csv(path: Path) -> Path:
    path.write_text(
        'name,city,amount\nAlice,"Austin, TX",12.50\nBob,Denver,7\nCarol,Boston,19.99\n',
        encoding="utf-8",
    )
    return path


def make_fake_video(path: Path) -> Path:
    """Bytes that start like an MP4. Enough to test that videos are skipped."""
    path.write_bytes(b"\x00\x00\x00\x18ftypmp42\x00\x00\x00\x00mp42isom" + b"\x00" * 2048)
    return path
