"""Office documents, text and HTML to PDF with LibreOffice headless."""

from __future__ import annotations

import logging
import os
import queue
import shutil
import signal
import subprocess
import zipfile
from contextlib import contextmanager
from pathlib import Path

from pypdf import PdfReader

from ..classify import TEXT_EXTENSIONS, extension
from ..errors import FileProblem, corrupt, needs_libreoffice, password_protected, too_slow

log = logging.getLogger(__name__)

_OLE_MAGIC = b"\xd0\xcf\x11\xe0\xa1\xb1\x1a\xe1"

# Read CSV as comma separated, double quoted, UTF-8 (the US default).
_INFILTERS = {
    "csv": "CSV:44,34,76,1",
    "tsv": "CSV:9,34,76,1",
    "txt": "Text (encoded):UTF8,LF,,,",
}

# Each LibreOffice profile starts with network fetches pointed at a dead proxy
# and macros disabled, so uploaded documents can't reach out or run code.
_PROFILE_SETTINGS = """<?xml version="1.0" encoding="UTF-8"?>
<oor:items xmlns:oor="http://openoffice.org/2001/registry" \
xmlns:xs="http://www.w3.org/2001/XMLSchema" \
xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance">
{items}
</oor:items>
"""
_SETTINGS = [
    ("/org.openoffice.Inet/Settings", "ooInetProxyType", "1"),
    ("/org.openoffice.Inet/Settings", "ooInetHTTPProxyName", "127.0.0.1"),
    ("/org.openoffice.Inet/Settings", "ooInetHTTPProxyPort", "9"),
    ("/org.openoffice.Inet/Settings", "ooInetHTTPSProxyName", "127.0.0.1"),
    ("/org.openoffice.Inet/Settings", "ooInetHTTPSProxyPort", "9"),
    ("/org.openoffice.Inet/Settings", "ooInetFTPProxyName", "127.0.0.1"),
    ("/org.openoffice.Inet/Settings", "ooInetFTPProxyPort", "9"),
    ("/org.openoffice.Inet/Settings", "ooInetNoProxy", ""),
    ("/org.openoffice.Office.Common/Security/Scripting", "MacroSecurityLevel", "3"),
    ("/org.openoffice.Office.Common/Security/Scripting", "DisableMacrosExecution", "true"),
    ("/org.openoffice.Office.Common/Misc", "UseLocking", "false"),
]


def find_soffice() -> str | None:
    return shutil.which("soffice") or shutil.which("libreoffice")


def is_encrypted(path: Path) -> bool:
    """True for password-protected Word, Excel, PowerPoint and OpenDocument files."""
    try:
        with path.open("rb") as fh:
            head = fh.read(8)
    except OSError:
        return False

    if head.startswith(_OLE_MAGIC):
        # Legacy .doc/.xls/.ppt, or a modern Office file wrapped in encryption.
        try:
            import msoffcrypto

            with path.open("rb") as fh:
                return bool(msoffcrypto.OfficeFile(fh).is_encrypted())
        except Exception:
            return False

    if head.startswith(b"PK"):
        # OpenDocument files list encrypted parts in their manifest.
        try:
            with zipfile.ZipFile(path) as zf:
                if "META-INF/manifest.xml" in zf.namelist():
                    manifest = zf.read("META-INF/manifest.xml")
                    return b"encryption-data" in manifest
        except (zipfile.BadZipFile, OSError, KeyError):
            return False
    return False


def _normalize_text(src: Path, dest: Path) -> None:
    """Copy a text file as UTF-8, whatever encoding it was saved in."""
    raw = src.read_bytes()
    for encoding in ("utf-8-sig", "utf-16"):
        try:
            if encoding == "utf-16" and not raw.startswith((b"\xff\xfe", b"\xfe\xff")):
                continue
            text = raw.decode(encoding)
            break
        except UnicodeDecodeError:
            continue
    else:
        text = raw.decode("cp1252", errors="replace")
    dest.write_text(text.replace("\r\n", "\n").replace("\r", "\n"), encoding="utf-8")


class LibreOffice:
    """Runs soffice with one private profile per concurrent conversion.

    LibreOffice can't share a profile between running instances, so a small
    pool of profiles is handed out to worker threads.
    """

    def __init__(self, profiles_dir: Path, slots: int, timeout: int) -> None:
        self.binary = find_soffice()
        self.timeout = timeout
        self._profiles: queue.Queue[Path] = queue.Queue()
        for index in range(slots):
            profile = profiles_dir / f"profile-{index}"
            self._prepare_profile(profile)
            self._profiles.put(profile)

    @staticmethod
    def _prepare_profile(profile: Path) -> None:
        settings = profile / "user" / "registrymodifications.xcu"
        if settings.exists():
            return
        settings.parent.mkdir(parents=True, exist_ok=True)
        items = "\n".join(
            f'<item oor:path="{path}"><prop oor:name="{name}" oor:op="fuse">'
            f"<value>{value}</value></prop></item>"
            for path, name, value in _SETTINGS
        )
        settings.write_text(_PROFILE_SETTINGS.format(items=items), encoding="utf-8")

    @property
    def available(self) -> bool:
        return self.binary is not None

    @contextmanager
    def _profile(self):
        profile = self._profiles.get()
        try:
            yield profile
        finally:
            self._profiles.put(profile)

    def _run(self, src: Path, out_dir: Path, scratch: Path, infilter: str | None) -> None:
        assert self.binary
        with self._profile() as profile:
            cmd = [
                self.binary,
                f"-env:UserInstallation={profile.resolve().as_uri()}",
                "--headless",
                "--invisible",
                "--nologo",
                "--nodefault",
                "--nolockcheck",
                "--norestore",
                "--nofirststartwizard",
            ]
            if infilter:
                cmd.append(f"--infilter={infilter}")
            cmd += ["--convert-to", "pdf", "--outdir", str(out_dir), str(src)]
            env = {
                "PATH": os.environ.get("PATH", "/usr/bin:/bin"),
                "HOME": str(profile),
                "TMPDIR": str(scratch),
                "LANG": "en_US.UTF-8",
                "SAL_USE_VCLPLUGIN": "svp",
            }
            proc = subprocess.Popen(
                cmd,
                stdout=subprocess.PIPE,
                stderr=subprocess.STDOUT,
                env=env,
                start_new_session=True,
            )
            try:
                output, _ = proc.communicate(timeout=self.timeout)
            except subprocess.TimeoutExpired:
                os.killpg(proc.pid, signal.SIGKILL)
                proc.communicate()
                raise
            if proc.returncode != 0:
                log.info("soffice exited %s: %s", proc.returncode, output[-500:])

    def convert(self, src: Path, name: str, out_dir: Path, scratch: Path) -> Path:
        """Convert one document to PDF and return the PDF's path."""
        if not self.available:
            raise needs_libreoffice(name)
        if is_encrypted(src):
            raise password_protected(name)

        ext = extension(name)
        work = out_dir / f"{src.stem}-work"
        work.mkdir(parents=True, exist_ok=True)
        scratch.mkdir(parents=True, exist_ok=True)
        if ext in TEXT_EXTENSIONS:
            source = work / f"{src.stem}.txt"
            _normalize_text(src, source)
            infilter = _INFILTERS["txt"]
        else:
            source = work / f"{src.stem}.{ext}"
            shutil.copyfile(src, source)
            infilter = _INFILTERS.get(ext)

        try:
            self._run(source, work, scratch, infilter)
        except subprocess.TimeoutExpired:
            raise too_slow(name) from None

        produced = work / f"{source.stem}.pdf"
        if not produced.exists() or produced.stat().st_size == 0:
            raise corrupt(name)
        try:
            if len(PdfReader(produced).pages) == 0:
                raise corrupt(name)
        except FileProblem:
            raise
        except Exception:
            raise corrupt(name) from None
        result = out_dir / f"{src.stem}.pdf"
        produced.replace(result)
        shutil.rmtree(work, ignore_errors=True)
        return result

    def warm_up(self, scratch: Path) -> None:
        """Run one tiny conversion per profile so the first real one is fast."""
        if not self.available:
            return
        scratch.mkdir(parents=True, exist_ok=True)
        sample = scratch / "warmup.txt"
        sample.write_text("warm up\n", encoding="utf-8")
        for _ in range(self._profiles.qsize()):
            try:
                self._run(sample, scratch, scratch, _INFILTERS["txt"])
            except Exception as exc:  # warm up is best effort
                log.warning("LibreOffice warm up failed: %s", exc)
                break
        shutil.rmtree(scratch, ignore_errors=True)
