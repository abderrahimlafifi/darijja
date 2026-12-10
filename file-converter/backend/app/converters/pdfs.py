"""Check uploaded PDFs and merge PDF parts in order."""

from __future__ import annotations

import logging
from pathlib import Path

from pypdf import PdfReader, PdfWriter
from pypdf.errors import FileNotDecryptedError, PdfReadError

from ..errors import FileProblem, corrupt, password_protected

log = logging.getLogger(__name__)


def open_pdf(path: Path, name: str) -> PdfReader:
    """Open a PDF for merging, or raise a FileProblem with a friendly message.

    PDFs that only carry an owner password (for example "no printing") open
    with an empty password and are merged. PDFs that need a password to open
    are reported as password-protected.
    """
    try:
        reader = PdfReader(path, strict=False)
        if reader.is_encrypted:
            try:
                if not reader.decrypt(""):
                    raise password_protected(name)
            except FileNotDecryptedError:
                raise password_protected(name) from None
            except NotImplementedError:
                # Encryption type that needs extra crypto support.
                raise password_protected(name) from None
        if len(reader.pages) == 0:
            raise corrupt(name)
        return reader
    except FileProblem:
        raise
    except (PdfReadError, OSError, ValueError, KeyError, TypeError, AttributeError):
        raise corrupt(name) from None
    except Exception:
        log.exception("Unexpected error reading %s", name)
        raise corrupt(name) from None


def check_pdf(path: Path, name: str) -> int:
    """Validate an uploaded PDF. Returns its page count."""
    return len(open_pdf(path, name).pages)


def merge_pdfs(parts: list[tuple[Path, str]], out: Path) -> tuple[int, list[FileProblem]]:
    """Merge PDFs in the given order into one file.

    parts holds (path, display name). A part that can't be merged is left out
    and returned as a FileProblem; the rest are still merged. Returns the page
    count and the problems.
    """
    writer = PdfWriter()
    problems: list[FileProblem] = []
    for path, name in parts:
        before = len(writer.pages)
        try:
            writer.append(open_pdf(path, name), import_outline=False)
        except FileProblem as problem:
            problems.append(problem)
        except Exception:
            log.exception("Could not merge %s", name)
            problems.append(corrupt(name))
        else:
            continue
        # Drop any pages a failed part managed to add.
        for index in range(len(writer.pages) - 1, before - 1, -1):
            del writer.pages[index]

    pages = len(writer.pages)
    if pages:
        writer.compress_identical_objects(remove_duplicates=True, remove_unreferenced=True)
        with out.open("wb") as fh:
            writer.write(fh)
    writer.close()
    return pages, problems
