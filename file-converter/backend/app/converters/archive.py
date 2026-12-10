"""Bundle files into one ZIP, keeping original names."""

from __future__ import annotations

import time
import zipfile
from collections.abc import Callable
from pathlib import Path

from ..classify import extension
from ..naming import dedupe_names

# Already compressed: storing them as is is faster and the ZIP is no bigger.
_STORE_AS_IS = {
    "jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "avif",
    "mp4", "mov", "m4v", "mkv", "webm", "avi", "3gp",
    "mp3", "m4a", "aac", "ogg", "opus", "flac",
    "zip", "rar", "7z", "gz", "tgz", "bz2", "xz", "zst",
    "docx", "xlsx", "pptx", "odt", "ods", "odp", "epub", "apk", "jar",
}  # fmt: skip


def build_zip(
    files: list[tuple[Path, str]],
    out: Path,
    on_file: Callable[[int], None] | None = None,
) -> list[str]:
    """Write a ZIP of files given as (path, original name). Returns names used."""
    names = dedupe_names([name for _, name in files])
    now = time.localtime()[:6]
    with zipfile.ZipFile(out, "w", allowZip64=True) as zf:
        for index, ((path, _), arcname) in enumerate(zip(files, names, strict=True)):
            info = zipfile.ZipInfo(arcname, date_time=now)
            info.external_attr = 0o644 << 16
            if extension(arcname) in _STORE_AS_IS:
                info.compress_type = zipfile.ZIP_STORED
            else:
                info.compress_type = zipfile.ZIP_DEFLATED
            big = path.stat().st_size >= zipfile.ZIP64_LIMIT
            with path.open("rb") as src, zf.open(info, "w", force_zip64=big) as dest:
                while chunk := src.read(1024 * 1024):
                    dest.write(chunk)
            if on_file:
                on_file(index)
    return names
