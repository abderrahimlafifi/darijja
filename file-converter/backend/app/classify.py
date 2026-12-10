"""Decide how each uploaded file can go into a PDF."""

from __future__ import annotations

from dataclasses import dataclass
from enum import StrEnum
from pathlib import Path

from PIL import Image

from .converters.images import register_image_plugins


class Kind(StrEnum):
    IMAGE = "image"
    PDF = "pdf"
    DOCUMENT = "document"
    UNSUPPORTED = "unsupported"


IMAGE_EXTENSIONS = frozenset(
    {
        "jpg", "jpeg", "jpe", "jfif", "png", "webp", "heic", "heif", "avif",
        "gif", "bmp", "dib", "tif", "tiff",
    }
)  # fmt: skip

# Converted with LibreOffice. Plain text formats are read as text.
DOCUMENT_EXTENSIONS = frozenset(
    {
        "doc", "docx", "docm", "dot", "dotx", "odt", "ott", "rtf",
        "xls", "xlsx", "xlsm", "xlsb", "ods", "ots", "csv", "tsv",
        "ppt", "pptx", "pptm", "pps", "ppsx", "odp", "otp",
        "odg", "svg", "vsd", "vsdx",
        "txt", "text", "log", "md", "markdown",
        "htm", "html", "xhtml",
    }
)  # fmt: skip

TEXT_EXTENSIONS = frozenset({"txt", "text", "log", "md", "markdown"})

# Files that can never be shown as pages, grouped for the message users see.
CANT_BE_PAGES: dict[str, frozenset[str]] = {
    "Videos": frozenset(
        {"mp4", "mov", "m4v", "avi", "mkv", "webm", "wmv", "flv", "3gp", "mpg", "mpeg", "ts"}
    ),
    "Audio files": frozenset(
        {"mp3", "wav", "m4a", "aac", "flac", "ogg", "oga", "opus", "wma", "aiff", "aif", "amr"}
    ),
    "Archives": frozenset(
        {"zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "zst", "iso", "dmg", "cab"}
    ),
    "Apps and programs": frozenset(
        {"exe", "msi", "apk", "app", "dll", "so", "bin", "sh", "bat", "cmd", "jar", "deb", "rpm"}
    ),
}
_NEVER = frozenset().union(*CANT_BE_PAGES.values())


@dataclass(frozen=True)
class Classified:
    kind: Kind
    reason: str = ""


def extension(name: str) -> str:
    suffix = Path(name).suffix
    return suffix[1:].lower() if suffix else ""


def skip_reason(name: str) -> str:
    """Why a file can't become PDF pages, in plain words."""
    ext = extension(name)
    for label, extensions in CANT_BE_PAGES.items():
        if ext in extensions:
            return f"{label} can't be shown as pages."
    return "This type of file can't be shown as pages."


def _looks_like_pdf(head: bytes) -> bool:
    # The PDF header may be preceded by a little junk; readers allow 1 KB.
    return b"%PDF-" in head[:1024]


def _looks_like_image(path: Path) -> bool:
    register_image_plugins()
    try:
        with Image.open(path) as img:
            img.verify()
        return True
    except Exception:
        return False


def classify(name: str, path: Path) -> Classified:
    """Classify by extension first, then by content for unknown extensions."""
    ext = extension(name)
    if ext == "pdf":
        return Classified(Kind.PDF)
    if ext in IMAGE_EXTENSIONS:
        return Classified(Kind.IMAGE)
    if ext in DOCUMENT_EXTENSIONS:
        return Classified(Kind.DOCUMENT)
    if ext in _NEVER:
        return Classified(Kind.UNSUPPORTED, skip_reason(name))

    # Unknown or missing extension: look at the content.
    try:
        with path.open("rb") as fh:
            head = fh.read(1024)
    except OSError:
        head = b""
    if _looks_like_pdf(head):
        return Classified(Kind.PDF)
    if _looks_like_image(path):
        return Classified(Kind.IMAGE)
    return Classified(Kind.UNSUPPORTED, skip_reason(name))


def pdf_rules() -> dict:
    """Extension lists the frontend uses to warn before uploading."""
    return {
        "image": sorted(IMAGE_EXTENSIONS),
        "pdf": ["pdf"],
        "document": sorted(DOCUMENT_EXTENSIONS),
        "never": {label: sorted(exts) for label, exts in CANT_BE_PAGES.items()},
    }
