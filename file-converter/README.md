# PDF & ZIP Converter

Upload any photos, documents, or other files and get them back as **one PDF** or **one ZIP**, depending on which button you press.

- Drag and drop, or tap to pick files. Phones also get **Photo library** and **Take a photo** buttons.
- Reorder the list by dragging (mouse, touch, or keyboard). PDF pages follow the list order.
- A progress bar covers upload, conversion, and download. The file then downloads automatically as `converted-YYYY-MM-DD.pdf` or `converted-YYYY-MM-DD.zip`.
- Light and dark mode (follows the device, or pick one).
- Files are deleted right after the download. A cleanup job also removes anything older than 10 minutes.

| Button | What happens |
| --- | --- |
| **Convert to PDF** | Everything is merged into one PDF, in list order. **Images** (JPG, PNG, WebP, HEIC, GIF, BMP, TIFF, AVIF) get one image per page, fit to a Letter page, with EXIF rotation applied. **PDFs** are merged as they are. **Documents** (DOC, DOCX, XLS, XLSX, PPT, PPTX, ODT, ODS, ODP, RTF, TXT, CSV, HTML, SVG and more) are converted with LibreOffice, keeping their layout. **Videos, audio, archives, and apps** are skipped, with a message suggesting ZIP. |
| **Convert to ZIP** | Every file is kept exactly as it is, with its original name. Duplicates are renamed `file.jpg`, `file (1).jpg`, `file (2).jpg`. |

Password-protected and damaged files are left out with a clear message, and the rest of the PDF is still made.

## Run it locally with Docker

You need [Docker](https://docs.docker.com/get-docker/) with Compose.

```bash
cd file-converter
docker compose up --build
```

Open http://localhost:8000. The first build takes a few minutes because it installs LibreOffice.

To change settings, copy `.env.example` to `.env`, edit it, and run `docker compose up --build` again. Without a `.env` file the defaults below are used.

| Setting | Default | What it does |
| --- | --- | --- |
| `APP_PORT` | `8000` | Port the app is served on |
| `MAX_UPLOAD_MB` | `100` | Largest upload in MB, for all files in one conversion together |
| `MAX_FILES` | `500` | Most files in one conversion |
| `FILE_TTL_MINUTES` | `10` | Files that are never downloaded are deleted after this many minutes |
| `PDF_PAGE_SIZE` | `letter` | Page size for images in PDFs: `letter` or `a4` |
| `CONVERSION_WORKERS` | `2` | Conversions that run at the same time. Use `1` with 512 MB of RAM |
| `LIBREOFFICE_TIMEOUT_SECONDS` | `180` | Give up on one Office document after this long |

## Deploy on a VPS

Any Linux server with 1 GB of RAM or more works (Ubuntu, Debian, and so on).

1. Install Docker: `curl -fsSL https://get.docker.com | sh`
2. Get the code onto the server and start the app:

   ```bash
   git clone https://github.com/abderrahimlafifi/darijja.git
   cd darijja/file-converter
   cp .env.example .env        # then edit if needed
   docker compose up -d --build
   ```

   The container restarts automatically after a reboot (`restart: unless-stopped`).

3. Put HTTPS in front of it. [Caddy](https://caddyserver.com/docs/install) is the simplest option because it gets certificates automatically. Point your domain's DNS at the server, then use this `/etc/caddy/Caddyfile`:

   ```
   convert.example.com {
       request_body {
           max_size 110MB
       }
       reverse_proxy 127.0.0.1:8000
   }
   ```

   Then run `sudo systemctl reload caddy`. To keep the app reachable only through Caddy, change the port line in `docker-compose.yml` to `"127.0.0.1:${APP_PORT:-8000}:8000"`.

   If you use **Nginx** instead, raise its upload limit (the default is 1 MB) and timeouts, and add HTTPS with Certbot:

   ```nginx
   server {
       server_name convert.example.com;
       client_max_body_size 110m;
       proxy_request_buffering off;
       proxy_read_timeout 300s;
       proxy_send_timeout 300s;

       location / {
           proxy_pass http://127.0.0.1:8000;
           proxy_set_header Host $host;
           proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
           proxy_set_header X-Forwarded-Proto $scheme;
       }
   }
   ```

To update the app later: `git pull && docker compose up -d --build`.

## Deploy on Render

The repository includes a Blueprint, [`render.yaml`](../render.yaml), at its root.

1. Push the repository to GitHub and sign in to [Render](https://render.com).
2. Choose **New > Blueprint**, pick the repository, and click **Apply**.
3. Render builds the Docker image and gives you a `https://….onrender.com` address.

To set it up by hand instead, choose **New > Web Service**, pick the repository, and set:

- **Language:** Docker
- **Root Directory:** `file-converter`
- **Health Check Path:** `/api/health`
- **Environment variables:** any from the table above. Use `CONVERSION_WORKERS=1` on 512 MB instances.

Render sets `PORT` itself and the container listens on it. Instances with 512 MB of RAM handle everyday use. Pick a larger instance if you expect big Office files or many users at once. Free instances sleep when idle, so the first visit after a while takes longer.

## Develop without Docker

You need Python 3.11+, Node 20+, and LibreOffice (`soffice` on your `PATH`; on macOS, `brew install --cask libreoffice`).

```bash
# API on http://localhost:8000
cd file-converter/backend
python -m venv .venv && source .venv/bin/activate
pip install -r requirements-dev.txt
uvicorn app.main:app --reload

# Frontend on http://localhost:5173 (sends /api to the API above)
cd file-converter/frontend
npm install
npm run dev
```

### Tests, lint, and build

```bash
cd file-converter/backend
pytest                      # image, document, PDF merge, ZIP, and full API flow tests
ruff check . && ruff format --check .

cd ../frontend
npm run lint                # oxlint and TypeScript
npm run build               # production build in frontend/dist
```

Document tests are skipped when LibreOffice isn't installed.

### Sample files

`samples/` has files to try: `photo.jpg` (stored sideways with EXIF rotation), `logo.png` (transparent), `document.pdf`, `letter.docx`, `budget.xlsx`, `notes.txt`, plus `iphone-photo.heic`, `people.csv`, `password-protected.pdf`, `damaged.pdf`, and `video.mp4` for the edge cases. Regenerate them with `python scripts/make_samples.py` (needs the dev requirements).

## How it works

```
Browser                               FastAPI (one container)
───────                               ───────────────────────
POST /api/convert/pdf|zip  ─ upload ─▶ saves files, starts a job in a worker thread
GET  /api/jobs/{id}        ◀─ poll ── progress: "Converting letter.docx (2 of 5)"
GET  /api/jobs/{id}/download ◀─────── the PDF or ZIP, then deletes the job's files
```

- `backend/app/converters/images.py`: Pillow, pillow-heif, and img2pdf. Upright JPEGs are embedded without recompression.
- `backend/app/converters/documents.py`: LibreOffice headless. Uses one private profile per worker, with macros and network access turned off.
- `backend/app/converters/pdfs.py`: pypdf merging. PDFs that only restrict printing or copying are merged. PDFs that need a password to open are reported.
- `backend/app/converters/archive.py`: Python `zipfile`. Already-compressed files are stored as is.
- `frontend/src`: React, TypeScript, Tailwind CSS, and dnd-kit for touch and keyboard reordering.

Uploaded files are deleted as soon as the conversion finishes, and the result is deleted right after it is downloaded. Jobs are tracked in memory, so the app runs as a single process (conversions still run in parallel threads). If you deploy behind other services, keep the container on its own network: it opens untrusted documents.
