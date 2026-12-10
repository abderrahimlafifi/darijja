"""Conversion jobs: store uploads, convert in worker threads, report progress."""

from __future__ import annotations

import logging
import secrets
import shutil
import threading
import time
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass, field
from pathlib import Path
from typing import Literal

from .classify import Kind, extension
from .config import Settings
from .converters.archive import build_zip
from .converters.documents import LibreOffice
from .converters.images import image_to_pdf
from .converters.pdfs import check_pdf, merge_pdfs
from .errors import FileProblem

log = logging.getLogger(__name__)

Target = Literal["pdf", "zip"]
Status = Literal["queued", "working", "done", "failed"]

PROFILES_DIRNAME = "_libreoffice"
GENERIC_ERROR = "Something went wrong while converting. Please try again."


@dataclass
class StoredFile:
    index: int
    name: str
    path: Path
    size: int
    kind: Kind = Kind.UNSUPPORTED
    reason: str = ""


@dataclass
class Job:
    id: str
    target: Target
    dir: Path
    download_name: str
    files: list[StoredFile] = field(default_factory=list)
    created_at: float = field(default_factory=time.time)
    status: Status = "queued"
    progress: float = 0.0
    message: str = "Waiting to start…"
    skipped: list[dict[str, str]] = field(default_factory=list)
    error: str | None = None
    result: Path | None = None
    result_size: int = 0
    pages: int | None = None
    finished_at: float | None = None

    @property
    def uploads_dir(self) -> Path:
        return self.dir / "uploads"

    def public(self) -> dict:
        return {
            "id": self.id,
            "target": self.target,
            "status": self.status,
            "progress": round(self.progress, 3),
            "message": self.message,
            "skipped": self.skipped,
            "error": self.error,
            "file_count": len(self.files),
            "pages": self.pages,
            "size": self.result_size,
            "download_name": self.download_name,
        }


class JobManager:
    def __init__(self, settings: Settings) -> None:
        self.settings = settings
        self.root = settings.work_dir
        self.root.mkdir(parents=True, exist_ok=True)
        self._jobs: dict[str, Job] = {}
        self._lock = threading.Lock()
        self._pool = ThreadPoolExecutor(max_workers=settings.workers, thread_name_prefix="convert")
        self.office = LibreOffice(
            self.root / PROFILES_DIRNAME,
            slots=settings.workers,
            timeout=settings.libreoffice_timeout_seconds,
        )

    # -- lifecycle ---------------------------------------------------------

    def warm_up(self) -> None:
        self._pool.submit(self.office.warm_up, self.root / f"{PROFILES_DIRNAME}-warmup")

    def shutdown(self) -> None:
        self._pool.shutdown(wait=False, cancel_futures=True)

    # -- jobs ----------------------------------------------------------------

    def new_job(self, target: Target, download_name: str) -> Job:
        job_id = secrets.token_urlsafe(18)
        job = Job(id=job_id, target=target, dir=self.root / job_id, download_name=download_name)
        job.uploads_dir.mkdir(parents=True)
        with self._lock:
            self._jobs[job_id] = job
        return job

    def stored_path(self, job: Job, index: int, name: str) -> Path:
        ext = extension(name)
        safe_ext = ext if ext.isalnum() and len(ext) <= 10 else "bin"
        return job.uploads_dir / f"{index:04d}.{safe_ext}"

    def get(self, job_id: str) -> Job | None:
        with self._lock:
            return self._jobs.get(job_id)

    def start(self, job: Job) -> None:
        self._pool.submit(self._run, job)

    def discard(self, job_id: str) -> None:
        """Delete a job and every file it owns."""
        with self._lock:
            job = self._jobs.pop(job_id, None)
        target = job.dir if job else self.root / job_id
        shutil.rmtree(target, ignore_errors=True)

    def cleanup(self, now: float | None = None) -> int:
        """Delete finished jobs and stray folders older than the time limit."""
        now = time.time() if now is None else now
        ttl = self.settings.file_ttl_minutes * 60
        removed = 0
        with self._lock:
            jobs = list(self._jobs.values())
        for job in jobs:
            # Jobs still converting are left alone; they finish or time out.
            finished = job.status in ("done", "failed")
            if finished and now - (job.finished_at or job.created_at) > ttl:
                self.discard(job.id)
                removed += 1
        known = {job.id for job in jobs}
        for entry in self.root.iterdir():
            if entry.name.startswith(PROFILES_DIRNAME) or entry.name in known:
                continue
            try:
                age = now - entry.stat().st_mtime
            except FileNotFoundError:
                continue
            if age > ttl:
                if entry.is_dir():
                    shutil.rmtree(entry, ignore_errors=True)
                else:
                    entry.unlink(missing_ok=True)
                removed += 1
        return removed

    # -- conversion ------------------------------------------------------------

    def _run(self, job: Job) -> None:
        job.status = "working"
        try:
            if job.target == "pdf":
                self._make_pdf(job)
            else:
                self._make_zip(job)
            job.progress = 1.0
            job.status = "done"
            job.message = "Ready"
        except FileProblem as problem:
            self._fail(job, problem.message)
        except Exception:
            log.exception("Job %s failed", job.id)
            self._fail(job, GENERIC_ERROR)
        finally:
            job.finished_at = time.time()
            if job.status == "failed":
                # Nothing to download: delete everything now, keep only the status.
                shutil.rmtree(job.dir, ignore_errors=True)
            else:
                # Uploaded files are no longer needed once the output exists.
                for leftover in (job.uploads_dir, job.dir / "parts", job.dir / "tmp"):
                    shutil.rmtree(leftover, ignore_errors=True)

    def _fail(self, job: Job, message: str) -> None:
        job.status = "failed"
        job.error = message
        job.message = message
        if job.result:
            job.result.unlink(missing_ok=True)
            job.result = None

    def _make_pdf(self, job: Job) -> None:
        todo = [f for f in job.files if f.kind != Kind.UNSUPPORTED]
        parts_dir = job.dir / "parts"
        parts_dir.mkdir(exist_ok=True)
        steps = len(todo) + 1  # one more step for merging
        parts: list[tuple[Path, str]] = []

        for done, item in enumerate(todo):
            job.message = f"Converting {item.name} ({done + 1} of {len(todo)})"
            try:
                parts.append((self._to_pdf(job, item, parts_dir), item.name))
            except FileProblem as problem:
                job.skipped.append({"name": problem.name or item.name, "reason": problem.message})
            job.progress = (done + 1) / steps

        if not parts:
            raise FileProblem("None of your files could be turned into a PDF.")

        job.message = "Combining everything into one PDF…"
        out = job.dir / "result.pdf"
        pages, problems = merge_pdfs(parts, out)
        for problem in problems:
            job.skipped.append({"name": problem.name, "reason": problem.message})
        if not pages:
            raise FileProblem("None of your files could be turned into a PDF.")
        job.pages = pages
        job.result = out
        job.result_size = out.stat().st_size

    def _to_pdf(self, job: Job, item: StoredFile, parts_dir: Path) -> Path:
        if item.kind == Kind.IMAGE:
            out = parts_dir / f"{item.index:04d}.pdf"
            image_to_pdf(item.path, item.name, out, self.settings.page_size)
            return out
        if item.kind == Kind.PDF:
            check_pdf(item.path, item.name)
            return item.path
        return self.office.convert(item.path, item.name, parts_dir, job.dir / "tmp")

    def _make_zip(self, job: Job) -> None:
        total = len(job.files)

        def advance(index: int) -> None:
            job.progress = (index + 1) / total
            if index + 1 < total:
                job.message = f"Adding {job.files[index + 1].name} ({index + 2} of {total})"

        job.message = f"Adding {job.files[0].name} (1 of {total})"
        out = job.dir / "result.zip"
        build_zip([(f.path, f.name) for f in job.files], out, on_file=advance)
        job.result = out
        job.result_size = out.stat().st_size
