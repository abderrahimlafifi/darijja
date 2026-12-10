"""The whole flow over HTTP: upload, progress, download, cleanup."""

from __future__ import annotations

import io
import time
import zipfile
from pathlib import Path

from fastapi.testclient import TestClient
from pypdf import PdfReader

from app.config import Settings

from . import samples
from .conftest import needs_libreoffice, wait_for_job


def upload(client: TestClient, target: str, paths: list[Path], names: list[str] | None = None):
    names = names or [p.name for p in paths]
    files = [("files", (name, p.read_bytes())) for p, name in zip(paths, names, strict=True)]
    return client.post(f"/api/convert/{target}", files=files, data={"client_date": "2026-07-04"})


def job_dirs(settings: Settings) -> list[Path]:
    return [p for p in settings.work_dir.iterdir() if not p.name.startswith("_")]


def test_health_and_config(client: TestClient) -> None:
    assert client.get("/api/health").json()["ok"] is True
    config = client.get("/api/config").json()
    assert config["max_upload_mb"] == 5
    assert "heic" in config["pdf_extensions"]["image"]
    assert "docx" in config["pdf_extensions"]["document"]


@needs_libreoffice
def test_pdf_flow_end_to_end(client: TestClient, settings: Settings, files_dir: Path) -> None:
    paths = [
        samples.make_jpg(files_dir / "photo.jpg", exif_orientation=6),
        samples.make_png(files_dir / "logo.png"),
        samples.make_pdf(files_dir / "contract.pdf", ["Contract 1", "Contract 2"]),
        samples.make_docx(files_dir / "letter.docx"),
        samples.make_xlsx(files_dir / "budget.xlsx"),
        samples.make_txt(files_dir / "notes.txt"),
        samples.make_fake_video(files_dir / "party.mp4"),
    ]
    response = upload(client, "pdf", paths)
    assert response.status_code == 202, response.text
    job = response.json()
    assert job["file_count"] == 7
    assert [s["name"] for s in job["skipped"]] == ["party.mp4"]
    assert "Videos can't be shown as pages" in job["skipped"][0]["reason"]

    job = wait_for_job(client, job["id"])
    assert job["status"] == "done", job
    # 1 photo + 1 png + 2 pdf + 2 docx + 1 xlsx + 1 txt
    assert job["pages"] == 8
    # Uploaded files are deleted as soon as the PDF is made.
    assert not (settings.work_dir / job["id"] / "uploads").exists()

    download = client.get(f"/api/jobs/{job['id']}/download")
    assert download.status_code == 200
    assert download.headers["content-type"] == "application/pdf"
    assert 'filename="converted-2026-07-04.pdf"' in download.headers["content-disposition"]
    reader = PdfReader(io.BytesIO(download.content))
    texts = [page.extract_text() or "" for page in reader.pages]
    assert len(texts) == 8
    assert texts[2].strip() == "Contract 1"  # list order is kept
    assert "Sample Word document" in texts[4]
    assert "Monthly budget" in texts[6]
    assert "Sample text file" in texts[7]

    # Everything is gone after the download.
    assert job_dirs(settings) == []
    again = client.get(f"/api/jobs/{job['id']}/download")
    assert again.status_code == 404
    assert "already downloaded" in again.json()["detail"]


def test_pdf_flow_reports_protected_and_damaged_files(client: TestClient, files_dir: Path) -> None:
    paths = [
        samples.make_pdf(files_dir / "ok.pdf", ["Fine"]),
        samples.make_pdf(files_dir / "locked.pdf", ["Secret"], user_password="pw"),
        samples.make_corrupt_pdf(files_dir / "broken.pdf"),
    ]
    job = upload(client, "pdf", paths).json()
    job = wait_for_job(client, job["id"])

    assert job["status"] == "done"
    assert job["pages"] == 1
    reasons = {s["name"]: s["reason"] for s in job["skipped"]}
    assert "password-protected" in reasons["locked.pdf"]
    assert "damaged" in reasons["broken.pdf"]


def test_pdf_flow_fails_cleanly_when_nothing_converts(
    client: TestClient, settings: Settings, files_dir: Path
) -> None:
    paths = [samples.make_pdf(files_dir / "locked.pdf", ["x"], user_password="pw")]
    job = wait_for_job(client, upload(client, "pdf", paths).json()["id"])

    assert job["status"] == "failed"
    assert job["error"] == "None of your files could be turned into a PDF."
    assert "password-protected" in job["skipped"][0]["reason"]
    assert job_dirs(settings) == []
    assert client.get(f"/api/jobs/{job['id']}/download").status_code == 404


def test_pdf_with_only_unsupported_files_suggests_zip(
    client: TestClient, settings: Settings, files_dir: Path
) -> None:
    video = samples.make_fake_video(files_dir / "clip.mp4")
    response = upload(client, "pdf", [video])

    assert response.status_code == 422
    assert "Use Convert to ZIP instead" in response.json()["detail"]
    assert job_dirs(settings) == []


def test_zip_flow_end_to_end(client: TestClient, settings: Settings, files_dir: Path) -> None:
    a = samples.make_jpg(files_dir / "a.jpg")
    b = samples.make_jpg(files_dir / "b.jpg", label="second")
    video = samples.make_fake_video(files_dir / "clip.mp4")
    response = upload(client, "zip", [a, b, video], names=["photo.jpg", "photo.jpg", "clip.mp4"])
    assert response.status_code == 202
    assert response.json()["skipped"] == []

    job = wait_for_job(client, response.json()["id"])
    assert job["status"] == "done"

    download = client.get(f"/api/jobs/{job['id']}/download")
    assert download.status_code == 200
    assert download.headers["content-type"] == "application/zip"
    assert 'filename="converted-2026-07-04.zip"' in download.headers["content-disposition"]
    with zipfile.ZipFile(io.BytesIO(download.content)) as zf:
        assert zf.namelist() == ["photo.jpg", "photo (1).jpg", "clip.mp4"]
        assert zf.read("photo (1).jpg") == b.read_bytes()
    assert job_dirs(settings) == []


def test_upload_over_the_limit_is_rejected(
    client: TestClient, settings: Settings, files_dir: Path
) -> None:
    big = files_dir / "big.bin"
    big.write_bytes(b"\0" * (settings.max_upload_bytes + 1024))

    response = upload(client, "zip", [big])

    assert response.status_code == 413
    assert "5 MB" in response.json()["detail"]
    assert job_dirs(settings) == []


def test_several_files_over_the_limit_are_rejected(
    client: TestClient, settings: Settings, files_dir: Path
) -> None:
    part = files_dir / "part.bin"
    part.write_bytes(b"\0" * (settings.max_upload_bytes // 2 + 1024))

    response = upload(client, "zip", [part, part], names=["one.bin", "two.bin"])

    assert response.status_code == 413
    assert "Remove a few files" in response.json()["detail"]
    assert job_dirs(settings) == []


def test_no_files(client: TestClient) -> None:
    response = client.post("/api/convert/zip", data={"client_date": "2026-07-04"})
    assert response.status_code == 400
    assert response.json()["detail"] == "Add at least one file first."


def test_unknown_job(client: TestClient) -> None:
    assert client.get("/api/jobs/nope").status_code == 404
    assert client.get("/api/jobs/nope/download").status_code == 404


def test_cleanup_removes_files_older_than_the_limit(
    client: TestClient, settings: Settings, files_dir: Path
) -> None:
    notes = samples.make_txt(files_dir / "notes.txt")
    job = wait_for_job(client, upload(client, "zip", [notes]).json()["id"])
    assert job["status"] == "done"
    stray = settings.work_dir / "left-over-from-a-restart"
    stray.mkdir()

    manager = client.app.state.manager
    assert manager.cleanup(now=time.time() + 60) == 0  # not old yet
    assert manager.cleanup(now=time.time() + settings.file_ttl_minutes * 60 + 5) == 2

    assert job_dirs(settings) == []
    assert client.get(f"/api/jobs/{job['id']}").status_code == 404


def test_huge_declared_upload_is_refused_before_reading_it(
    client: TestClient, settings: Settings, files_dir: Path
) -> None:
    huge = files_dir / "huge.bin"
    huge.write_bytes(b"\0" * (settings.max_upload_bytes * 2))

    response = upload(client, "zip", [huge])

    assert response.status_code == 413
    assert "more than 5 MB" in response.json()["detail"]
    assert job_dirs(settings) == []


def test_streamed_upload_without_length_is_cut_off(client: TestClient, settings: Settings) -> None:
    def body():
        yield b'--x\r\nContent-Disposition: form-data; name="files"; filename="a.bin"\r\n\r\n'
        for _ in range(settings.max_upload_mb + 4):
            yield b"\0" * 1024 * 1024
        yield b"\r\n--x--\r\n"

    response = client.post(
        "/api/convert/zip",
        content=body(),
        headers={"content-type": "multipart/form-data; boundary=x"},
    )

    assert response.status_code == 413
    assert job_dirs(settings) == []
