"""File name helpers: safe names, duplicate renaming, output names."""

from __future__ import annotations

import contextlib
import re
import unicodedata
from datetime import date
from pathlib import PurePosixPath

_CONTROL = re.compile(r"[\x00-\x1f\x7f]")
_DATE = re.compile(r"^\d{4}-\d{2}-\d{2}$")


def safe_name(raw: str | None) -> str:
    """Return a file name with no folder parts or control characters.

    Browsers usually send a bare name, but some send a relative path
    (folder uploads) or a Windows path. Keep only the last part.
    """
    name = unicodedata.normalize("NFC", raw or "")
    name = name.replace("\\", "/")
    name = PurePosixPath(name).name if "/" in name else name
    name = _CONTROL.sub("", name).strip().strip(".").strip()
    if not name:
        return "file"
    # Keep names well under common file system limits (255 bytes).
    if len(name.encode("utf-8")) > 200:
        stem, dot, ext = name.rpartition(".")
        if not dot or len(ext) > 10:
            stem, ext = name, ""
        while len(stem.encode("utf-8")) > 200 - len(ext) - 1:
            stem = stem[:-1]
        name = f"{stem}.{ext}" if ext else stem
    return name


def _split(name: str) -> tuple[str, str]:
    """Split "photo.tar.gz" style names into ("photo", ".tar.gz")."""
    lower = name.lower()
    for double in (".tar.gz", ".tar.bz2", ".tar.xz", ".tar.zst"):
        if lower.endswith(double) and len(name) > len(double):
            return name[: -len(double)], name[-len(double) :]
    stem, dot, ext = name.rpartition(".")
    if not dot or not stem:
        return name, ""
    return stem, f".{ext}"


def dedupe_names(names: list[str]) -> list[str]:
    """Rename duplicates as "file.jpg", "file (1).jpg", "file (2).jpg".

    Comparison ignores case, because Windows and macOS treat "File.jpg" and
    "file.jpg" as the same file when the ZIP is extracted.
    """
    taken: set[str] = set()
    result: list[str] = []
    for name in names:
        candidate = name
        if candidate.lower() in taken:
            stem, ext = _split(name)
            n = 1
            while f"{stem} ({n}){ext}".lower() in taken:
                n += 1
            candidate = f"{stem} ({n}){ext}"
        taken.add(candidate.lower())
        result.append(candidate)
    return result


def output_name(extension: str, client_date: str | None = None) -> str:
    """converted-YYYY-MM-DD.pdf, using the user's local date when sent."""
    day = date.today().isoformat()
    if client_date and _DATE.match(client_date):
        with contextlib.suppress(ValueError):  # e.g. 2026-13-45
            day = date.fromisoformat(client_date).isoformat()
    return f"converted-{day}.{extension}"
