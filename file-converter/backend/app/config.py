"""Runtime settings, read from environment variables (see .env.example)."""

from __future__ import annotations

import os
import tempfile
from dataclasses import dataclass, field
from pathlib import Path


def _int(name: str, default: int, minimum: int = 1) -> int:
    raw = os.getenv(name, "").strip()
    if not raw:
        return default
    try:
        value = int(raw)
    except ValueError as exc:
        raise ValueError(f"{name} must be a whole number, got {raw!r}") from exc
    if value < minimum:
        raise ValueError(f"{name} must be at least {minimum}, got {value}")
    return value


def _path(name: str, default: Path) -> Path:
    raw = os.getenv(name, "").strip()
    return Path(raw) if raw else default


@dataclass(frozen=True)
class Settings:
    max_upload_mb: int = 100
    max_files: int = 500
    file_ttl_minutes: int = 10
    cleanup_interval_seconds: int = 60
    libreoffice_timeout_seconds: int = 180
    workers: int = 2
    page_size: str = "letter"
    work_dir: Path = field(default_factory=lambda: Path(tempfile.gettempdir()) / "converter-jobs")
    static_dir: Path | None = None

    @property
    def max_upload_bytes(self) -> int:
        return self.max_upload_mb * 1024 * 1024

    @classmethod
    def from_env(cls) -> Settings:
        page_size = os.getenv("PDF_PAGE_SIZE", "letter").strip().lower() or "letter"
        if page_size not in ("letter", "a4"):
            raise ValueError(f"PDF_PAGE_SIZE must be 'letter' or 'a4', got {page_size!r}")
        static_raw = os.getenv("STATIC_DIR", "").strip()
        return cls(
            max_upload_mb=_int("MAX_UPLOAD_MB", 100),
            max_files=_int("MAX_FILES", 500),
            file_ttl_minutes=_int("FILE_TTL_MINUTES", 10),
            cleanup_interval_seconds=_int("CLEANUP_INTERVAL_SECONDS", 60),
            libreoffice_timeout_seconds=_int("LIBREOFFICE_TIMEOUT_SECONDS", 180),
            workers=_int("CONVERSION_WORKERS", 2),
            page_size=page_size,
            work_dir=_path("WORK_DIR", Path(tempfile.gettempdir()) / "converter-jobs"),
            static_dir=Path(static_raw) if static_raw else None,
        )
