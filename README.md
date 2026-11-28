# KindLink — Community Physical Goods Sharing Platform

**Tagline:** *Give what you can. Find what you need.*

KindLink connects generous individuals who want to donate unused, useful physical goods with verified NGOs, orphanages, old age homes, and community shelters — with **zero money transfers**.

## Tech Stack
- **Backend:** Pure Java 27 (`com.sun.net.httpserver.HttpServer`) with zero external dependencies
- **Security:** `PBKDF2WithHmacSHA256` (120,000 iterations + per-user salt), `HMAC-SHA256` signed `HttpOnly` session cookies, strict RBAC (`DONOR`, `ORGANIZATION`, `ADMIN`), private authenticated verification document endpoint (`/api/docs/{id}`)
- **Persistence & Storage:** Atomic JSON datastore (`data/db.json`), uploaded item images (`data/uploads/images/`), private organization documents (`data/uploads/docs/`)
- **Frontend:** Responsive warm-ivory editorial SPA (`public/index.html`, `public/styles.css`, `public/app.js`, `public/portals.js`)

## Running Locally
Run in PowerShell:
```powershell
.\start.ps1
```
Then open: `http://127.0.0.1:8080`

## Initial Admin Credentials (Local Setup)
- **Email:** `admin@kindlink.org`
- **Password:** `Admin@KindLink2026!` (override with `KINDLINK_ADMIN_PASSWORD` env var before first run)
