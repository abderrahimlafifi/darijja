"""HTTP API and static frontend."""

from __future__ import annotations

import asyncio
import contextlib
import logging
import shutil
from collections.abc import AsyncIterator
from contextlib import asynccontextmanager
from pathlib import Path
from typing import Literal

from fastapi import FastAPI, HTTPException, Request
from fastapi.responses import FileResponse, JSONResponse
from fastapi.staticfiles import StaticFiles
from starlette.background import BackgroundTask
from starlette.concurrency import run_in_threadpool
from starlette.datastructures import UploadFile
from starlette.types import ASGIApp, Message, Receive, Scope, Send

from .classify import Kind, classify, pdf_rules
from .config import Settings
from .jobs import JobManager, StoredFile
from .naming import output_name, safe_name

log = logging.getLogger("converter")

MEDIA_TYPES = {"pdf": "application/pdf", "zip": "application/zip"}
UPLOAD_PATH_PREFIX = "/api/convert/"
# Room for multipart boundaries and part headers on top of the file bytes.
MULTIPART_OVERHEAD = 2 * 1024 * 1024


def size_text(num_bytes: int) -> str:
    mb = num_bytes / (1024 * 1024)
    return f"{mb:.0f} MB" if mb >= 10 else f"{mb:.1f} MB"


def too_large_message(settings: Settings, actual: int | None = None) -> str:
    limit = f"{settings.max_upload_mb} MB"
    if actual:
        return (
            f"These files add up to {size_text(actual)}, and the limit is {limit}. "
            "Remove a few files and try again."
        )
    return f"These files add up to more than {limit}. Remove a few files and try again."


class _BodyTooLarge(Exception):
    pass


class UploadLimitMiddleware:
    """Reject uploads over the limit while they stream in, before they fill the disk."""

    def __init__(self, app: ASGIApp, settings: Settings) -> None:
        self.app = app
        self.settings = settings
        self.limit = settings.max_upload_bytes + MULTIPART_OVERHEAD

    async def __call__(self, scope: Scope, receive: Receive, send: Send) -> None:
        if scope["type"] != "http" or not scope["path"].startswith(UPLOAD_PATH_PREFIX):
            await self.app(scope, receive, send)
            return

        headers = dict(scope.get("headers") or [])
        length = headers.get(b"content-length")
        if length and length.isdigit() and int(length) > self.limit:
            await self._reject(send)
            return

        received = 0
        started = False

        async def counting_receive() -> Message:
            nonlocal received
            message = await receive()
            if message["type"] == "http.request":
                received += len(message.get("body", b""))
                if received > self.limit:
                    raise _BodyTooLarge
            return message

        async def tracking_send(message: Message) -> None:
            nonlocal started
            if message["type"] == "http.response.start":
                started = True
            await send(message)

        try:
            await self.app(scope, counting_receive, tracking_send)
        except _BodyTooLarge:
            if not started:
                await self._reject(send)

    async def _reject(self, send: Send) -> None:
        response = JSONResponse(
            {"detail": too_large_message(self.settings)},
            status_code=413,
            headers={"Connection": "close"},
        )
        await response({"type": "http"}, _no_receive, send)


async def _no_receive() -> Message:
    return {"type": "http.disconnect"}


class SecurityHeadersMiddleware:
    def __init__(self, app: ASGIApp) -> None:
        self.app = app

    async def __call__(self, scope: Scope, receive: Receive, send: Send) -> None:
        if scope["type"] != "http":
            await self.app(scope, receive, send)
            return

        async def send_with_headers(message: Message) -> None:
            if message["type"] == "http.response.start":
                headers = list(message.get("headers", []))
                headers += [
                    (b"x-content-type-options", b"nosniff"),
                    (b"referrer-policy", b"no-referrer"),
                    (b"x-frame-options", b"DENY"),
                ]
                message["headers"] = headers
            await send(message)

        await self.app(scope, receive, send_with_headers)


class FrontendFiles(StaticFiles):
    """Serve the built frontend. Hashed assets are cached for a year."""

    async def get_response(self, path: str, scope: Scope):
        response = await super().get_response(path, scope)
        if path.startswith("assets/"):
            response.headers["Cache-Control"] = "public, max-age=31536000, immutable"
        else:
            response.headers["Cache-Control"] = "no-cache"
        return response


def _default_static_dir() -> Path | None:
    candidate = Path(__file__).resolve().parents[2] / "frontend" / "dist"
    return candidate if candidate.is_dir() else None


def create_app(settings: Settings | None = None) -> FastAPI:
    settings = settings or Settings.from_env()

    @asynccontextmanager
    async def lifespan(app: FastAPI) -> AsyncIterator[None]:
        manager = JobManager(settings)
        app.state.manager = manager
        manager.cleanup()
        manager.warm_up()

        async def cleanup_loop() -> None:
            while True:
                await asyncio.sleep(settings.cleanup_interval_seconds)
                try:
                    removed = await run_in_threadpool(manager.cleanup)
                    if removed:
                        log.info("Cleanup removed %d old item(s)", removed)
                except Exception:
                    log.exception("Cleanup failed")

        task = asyncio.create_task(cleanup_loop())
        try:
            yield
        finally:
            task.cancel()
            with contextlib.suppress(asyncio.CancelledError):
                await task
            manager.shutdown()

    app = FastAPI(title="PDF & ZIP Converter", lifespan=lifespan, docs_url="/api/docs",
                  openapi_url="/api/openapi.json", redoc_url=None)  # fmt: skip
    app.add_middleware(UploadLimitMiddleware, settings=settings)
    app.add_middleware(SecurityHeadersMiddleware)

    def manager_of(request: Request) -> JobManager:
        return request.app.state.manager

    @app.get("/api/health")
    async def health(request: Request) -> dict:
        return {"ok": True, "libreoffice": manager_of(request).office.available}

    @app.get("/api/config")
    async def config() -> dict:
        return {
            "max_upload_mb": settings.max_upload_mb,
            "max_upload_bytes": settings.max_upload_bytes,
            "max_files": settings.max_files,
            "file_ttl_minutes": settings.file_ttl_minutes,
            "pdf_extensions": pdf_rules(),
        }

    @app.post("/api/convert/{target}", status_code=202)
    async def convert(target: Literal["pdf", "zip"], request: Request) -> dict:
        manager = manager_of(request)
        form = await request.form(max_files=settings.max_files, max_fields=20)
        uploads = [item for item in form.getlist("files") if isinstance(item, UploadFile)]
        if not uploads:
            await form.close()
            raise HTTPException(400, "Add at least one file first.")

        client_date = form.get("client_date")
        job = manager.new_job(
            target, output_name(target, client_date if isinstance(client_date, str) else None)
        )
        try:
            total = 0
            for index, upload in enumerate(uploads):
                name = safe_name(upload.filename)
                dest = manager.stored_path(job, index, name)
                size = await run_in_threadpool(_save_upload, upload, dest)
                total += size
                if total > settings.max_upload_bytes:
                    raise HTTPException(413, too_large_message(settings, _form_total(uploads)))
                job.files.append(StoredFile(index=index, name=name, path=dest, size=size))
        except BaseException:
            manager.discard(job.id)
            raise
        finally:
            await form.close()

        if target == "pdf":
            for item in job.files:
                found = await run_in_threadpool(classify, item.name, item.path)
                item.kind, item.reason = found.kind, found.reason
                if found.kind == Kind.UNSUPPORTED:
                    job.skipped.append({"name": item.name, "reason": found.reason})
            if all(item.kind == Kind.UNSUPPORTED for item in job.files):
                manager.discard(job.id)
                one = len(job.files) == 1
                raise HTTPException(
                    422,
                    ("This file" if one else "None of these files")
                    + " can be shown as pages in a PDF. Videos, audio, archives and apps "
                    "can't be. Use Convert to ZIP instead.",
                )

        manager.start(job)
        return job.public()

    @app.get("/api/jobs/{job_id}")
    async def job_status(job_id: str, request: Request) -> dict:
        job = manager_of(request).get(job_id)
        if not job:
            raise HTTPException(404, "This conversion has expired. Please convert again.")
        return job.public()

    @app.get("/api/jobs/{job_id}/download")
    async def download(job_id: str, request: Request) -> FileResponse:
        manager = manager_of(request)
        job = manager.get(job_id)
        gone = "This file was already downloaded or has expired. Please convert again."
        if not job:
            raise HTTPException(404, gone)
        if job.status == "failed":
            raise HTTPException(404, job.error or gone)
        if job.status != "done":
            raise HTTPException(409, "This file isn't ready yet.")
        if not (job.result and job.result.exists()):
            raise HTTPException(404, gone)
        return FileResponse(
            job.result,
            media_type=MEDIA_TYPES[job.target],
            filename=job.download_name,
            headers={"Cache-Control": "no-store"},
            # Delete the output (and the job) as soon as it has been sent.
            background=BackgroundTask(manager.discard, job.id),
        )

    static_dir = settings.static_dir or _default_static_dir()
    if static_dir and static_dir.is_dir():
        app.mount("/", FrontendFiles(directory=static_dir, html=True), name="frontend")

    return app


def _save_upload(upload: UploadFile, dest: Path) -> int:
    upload.file.seek(0)
    with dest.open("wb") as out:
        shutil.copyfileobj(upload.file, out, length=1024 * 1024)
    return dest.stat().st_size


def _form_total(uploads: list[UploadFile]) -> int:
    return sum(upload.size or 0 for upload in uploads)


logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s: %(message)s")
app = create_app()
