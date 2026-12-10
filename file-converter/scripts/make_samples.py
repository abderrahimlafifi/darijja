"""Write sample files to try the converter with.

Usage (from file-converter/):
    python scripts/make_samples.py            # writes to samples/
    python scripts/make_samples.py some/dir   # writes somewhere else

Needs the backend dev requirements (pip install -r backend/requirements-dev.txt).
"""

from __future__ import annotations

import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "backend"))

from tests import samples  # noqa: E402


def main() -> None:
    out = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "samples"
    out.mkdir(parents=True, exist_ok=True)
    made = [
        # The six everyday formats.
        samples.make_jpg(out / "photo.jpg", "Rotated phone photo", exif_orientation=6),
        samples.make_png(out / "logo.png"),
        samples.make_pdf(out / "document.pdf", ["Sample PDF, page 1", "Sample PDF, page 2"]),
        samples.make_docx(out / "letter.docx"),
        samples.make_xlsx(out / "budget.xlsx"),
        samples.make_txt(out / "notes.txt"),
        # Extras for trying the edge cases.
        samples.make_image(out / "iphone-photo.heic", "HEIF", "HEIC photo"),
        samples.make_csv(out / "people.csv"),
        samples.make_pdf(out / "password-protected.pdf", ["Secret"], user_password="1234"),
        samples.make_corrupt_pdf(out / "damaged.pdf"),
        samples.make_fake_video(out / "video.mp4"),
    ]
    for path in made:
        print(f"{path.relative_to(out.parent) if out.parent in path.parents else path}"
              f"  {path.stat().st_size:,} bytes")  # fmt: skip


if __name__ == "__main__":
    main()
