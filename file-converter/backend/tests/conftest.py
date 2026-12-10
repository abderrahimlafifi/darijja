from __future__ import annotations

import time
from collections.abc import Iterator
from pathlib import Path

import pytest
from fastapi.testclient import TestClient

from app.config import Settings
from app.converters.documents import LibreOffice, find_soffice
from app.main import create_app

needs_libreoffice = pytest.mark.skipif(
    find_soffice() is None, reason="LibreOffice (soffice) is not installed"
)


@pytest.fixture
def files_dir(tmp_path: Path) -> Path:
    path = tmp_path / "files"
    path.mkdir()
    return path


@pytest.fixture(scope="session")
def office(tmp_path_factory: pytest.TempPathFactory) -> LibreOffice:
    """One LibreOffice profile shared by the document tests (startup is slow)."""
    return LibreOffice(tmp_path_factory.mktemp("lo-profiles"), slots=1, timeout=120)


@pytest.fixture
def settings(tmp_path: Path) -> Settings:
    return Settings(
        max_upload_mb=5,
        file_ttl_minutes=10,
        cleanup_interval_seconds=3600,
        workers=1,
        work_dir=tmp_path / "jobs",
        static_dir=tmp_path / "no-frontend",
    )


@pytest.fixture
def client(settings: Settings) -> Iterator[TestClient]:
    with TestClient(create_app(settings)) as test_client:
        yield test_client


def wait_for_job(client: TestClient, job_id: str, timeout: float = 120) -> dict:
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        response = client.get(f"/api/jobs/{job_id}")
        assert response.status_code == 200, response.text
        job = response.json()
        if job["status"] in ("done", "failed"):
            return job
        time.sleep(0.1)
    raise AssertionError(f"job {job_id} did not finish in {timeout}s")
