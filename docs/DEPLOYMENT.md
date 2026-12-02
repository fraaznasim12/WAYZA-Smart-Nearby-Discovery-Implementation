# WAYZA (AccessMap) — Production Deployment & Cloud Architecture Guide

This guide details the production deployment architecture and runbook for **WAYZA**, aligned with Stage 1I-A hardening:

- **Frontend:** Cloudflare Pages (global edge CDN, SPA routing via `frontend/public/_redirects`)
- **Backend:** Google Cloud Run in `asia-south1` (Mumbai)
- **Database:** Supabase Pro PostgreSQL 16 + PostGIS in `ap-south-1` (Mumbai)
- **Object Storage:** Cloudflare R2 (S3-compatible object store for EXIF-stripped avatars & evidence photos)
- **Map Tiles:** OpenFreeMap (`https://tiles.openfreemap.org/styles/liberty`, configurable via `VITE_MAP_STYLE_URL`)

---

## 1. Deployment Architecture

```
                        ┌───────────────────────────────┐
                        │   End Users (Mobile / Web)    │
                        └───────────────┬───────────────┘
                                        │ HTTPS
               ┌────────────────────────┴────────────────────────┐
               │                                                 │
               ▼                                                 ▼
 ┌───────────────────────────┐                     ┌───────────────────────────┐
 │     Cloudflare Pages      │                     │       Cloudflare R2       │
 │  React 18 + Vite 6 + TS   │                     │  S3-Compatible Storage    │
 │   (SPA Static / Edge)     │                     │ (Avatars & Report Media)  │
 └─────────────┬─────────────┘                     └─────────────▲─────────────┘
               │ HTTPS API (via Cloudflare Edge + X-Origin-Verify)│
               ▼                                                 │ S3 API
 ┌───────────────────────────┐                                   │
 │    Google Cloud Run       │───────────────────────────────────┘
 │   asia-south1 (Mumbai)    │
 │ Spring Boot 3.3 / Java 21 │
 └─────────────┬─────────────┘
               │ PostgreSQL + TLS (sslmode=require, prepareThreshold=0)
               ▼
 ┌───────────────────────────┐
 │   Supabase Pro (Mumbai)   │
 │ PostgreSQL 16 + PostGIS   │
 │  ap-south-1 (SRID 4326)   │
 └───────────────────────────┘
```

---

## 2. Supabase Pro Database Provisioning (`ap-south-1`)

1. Create a Supabase Pro project in **Asia Pacific (Mumbai) — `ap-south-1`**.
2. Confirm `postgis` and `pgcrypto` extensions are enabled (Flyway `V1__initial_schema.sql` executes `CREATE EXTENSION IF NOT EXISTS postgis;` and `pgcrypto;`).
3. Verify PostGIS:
   ```sql
   SELECT PostGIS_Version();
   ```
4. Use the **Transaction Pooler** (port `6543`, recommended for serverless Cloud Run) with:
   ```text
   jdbc:postgresql://aws-0-ap-south-1.pooler.supabase.com:6543/postgres?sslmode=require&prepareThreshold=0&options=-csearch_path%3Dpublic,extensions
   ```
5. Keep per-instance `DB_POOL_MAX_SIZE=5` and `DB_POOL_MIN_IDLE=1` so Cloud Run horizontal scaling does not exhaust Supabase pooler connections.
6. Ensure **Daily Backups** and **Point-in-Time Recovery (PITR)** are enabled.

---

## 3. Cloudflare R2 Object Storage

1. Create a private R2 bucket (e.g., `accessmap-media`).
2. Create an R2 API token with **Object Read & Write** scoped to `accessmap-media`.
3. Configure `STORAGE_PROVIDER=s3`, `STORAGE_REQUIRE_REMOTE=true`, and your R2 endpoint (`https://<ACCOUNT_ID>.r2.cloudflarestorage.com`).
4. In `prod`, `MediaStorageService` **fails fast at startup** if `STORAGE_PROVIDER` is `local`/`auto` or if credentials are missing or use local dev defaults.

---

## 4. Google Cloud Secret Manager & Cloud Run (`asia-south1`)

Store all secrets in **Google Cloud Secret Manager** (never commit or bake into Docker images):
- `JWT_SECRET` — generate with `openssl rand -base64 48` (validated at startup: $\ge 32$ bytes, non-placeholder).
- `DB_PASSWORD` — Supabase Pro database password.
- `STORAGE_ACCESS_KEY` and `STORAGE_SECRET_KEY` — Cloudflare R2 credentials.
- `ORIGIN_VERIFY_SECRET` — shared secret sent by Cloudflare Transform Rules (`X-Origin-Verify`).
- `RATE_LIMIT_HASH_SECRET` — server-side HMAC-SHA256 secret ($\ge 16$ bytes, e.g. `openssl rand -base64 32`) used to pseudonymize client IPs before storing rate-limit buckets in PostgreSQL. Never expose or commit.
- `AI_API_KEY` — optional; keep `AI_ENABLED=false` until a real OpenAI-compatible provider key is configured (`prod` rejects mock AI responses).

Deploy `backend/Dockerfile` to Google Cloud Run (`asia-south1`):
- `SPRING_PROFILES_ACTIVE=prod`
- `DEMO_DATA_ENABLED=false`
- `CORS_ORIGINS=https://wayza.pages.dev,https://<your-custom-domain>`
- Configure HTTP Startup & Liveness Probes on `/actuator/health/liveness` (port `8080`, initial delay `20s`–`30s` for Flyway validation).
- Only `/actuator/health/**` and `/actuator/info` are publicly permitted; all other `/actuator/**` endpoints require `ROLE_ADMIN`.

---

## 5. Cloudflare Pages Frontend & Edge Origin Protection

1. Connect the repository in **Cloudflare Pages**:
   - **Root directory:** `frontend`
   - **Build command:** `npm ci && npm run build`
   - **Build output directory:** `dist`
2. Set build-time environment variables (**never** put API keys or secrets in `VITE_*` variables):
   - `VITE_API_BASE_URL=https://api.<your-domain>`
   - `VITE_MAP_STYLE_URL=https://tiles.openfreemap.org/styles/liberty`
   - `VITE_MAP_FALLBACK_STYLE_URL=https://tiles.openfreemap.org/styles/bright`
3. `frontend/public/_redirects` (`/* /index.html 200`) handles SPA deep links.
4. **Direct-Origin Bypass Protection:**
   - Create a **Proxied DNS record (Orange Cloud)** for `api.<your-domain>` pointing to your Cloud Run domain/URL.
   - In Cloudflare Rules → **Transform Rules → Modify Request Header**, create a **Set static** rule for `X-Origin-Verify` with value `<ORIGIN_VERIFY_SECRET>` (using **Set static** overwrites any visitor-supplied `X-Origin-Verify` header).
   - Requests hitting the raw `*.run.app` URL directly without `X-Origin-Verify` are rejected with HTTP `403`, while `/actuator/health/**` and `/actuator/info` remain accessible for Cloud Run probes.
   - **Cloud Run Default URL Compatibility:** Disabling Cloud Run's public default `*.run.app` URL via `--ingress=internal-and-cloud-load-balancing` is **not** directly compatible with a Cloudflare CNAME alone (it requires placing a Google Cloud External Application Load Balancer in front of Cloud Run). Keeping Cloud Run ingress set to `all` paired with `REQUIRE_ORIGIN_VERIFY=true` + `X-Origin-Verify` blocks unauthenticated direct-origin traffic at the application edge without additional GCP load balancer cost.
   - Distributed rate limiting (`V16__rate_limit_buckets.sql` via PostgreSQL, storing SHA-256 hashed IPs with automatic 5-minute expiration cleanup) protects `/api/v1/auth/login`, `/api/v1/auth/register`, and `/api/v1/places/discover*` across all Cloud Run instances and fails closed in `prod` on DB errors.

---

## 6. Backup, Restore & Rollback Procedures

### Database Backup & Restore (Supabase Pro)
- **Automated:** Supabase Pro provides daily backups and continuous WAL Point-in-Time Recovery (PITR).
- **Pre-migration safety:** Verify the latest PITR/snapshot status before deploying any new Flyway migration. Flyway `clean-disabled: true` is enforced in `application-prod.yml`.
- **Restore:** Restore via Supabase Dashboard → **Database → Backups** to a new branch/project or point-in-time, verify `SELECT count(*) FROM places;`, and update `DB_URL`/`DB_PASSWORD` in Secret Manager if restoring to a new host.

### Backend Rollback (Cloud Run)
```bash
gcloud run services update-traffic accessmap-backend \
  --region=asia-south1 \
  --to-revisions=<PREVIOUS_REVISION_NAME>=100
```

### Frontend Rollback (Cloudflare Pages)
- In Cloudflare Pages → **Deployments**, select the previous verified deployment and click **Rollback to this deployment**.
