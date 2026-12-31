# Ministry Accounting App — Refined Engineering Roadmap
**Project:** Helping Hands Ministry (HHM) - Kenya (`KES`)  
**Reference Spec:** `docs/SRS-v1.md`

This roadmap is updated to reflect what is already scaffolded, decisions locked in `SRS-v1.md`, and the removal of user-coordination/UAT overhead (handled separately).

---

## Current Baseline (Already Completed)
- [x] Finalized `SRS-v1.md` (`KES`, carry-over balance, optional free-text categories, Missing Evidence + upload-later flow, general event photos by `uploaded_at`, OpenPDF + PDFBox page appending, Viewer report downloads)
- [x] Initial Flyway ERD & MySQL schema (`V1__init_schema.sql`: `users`, `refresh_tokens`, `transactions`, `attachments`, `monthly_reports`, `audit_log`)
- [x] Project skeletons in `C:\Users\HP\projects\back-end\ministry-accounting` (Spring Boot 3.4.1, Java 17+) and `C:\Users\HP\projects\front-end\ministry-accounting` (React 18 + Vite 6)
- [x] Local infrastructure `docker-compose.yml` (MySQL 8 + MinIO) and `.env.example` files
- [x] Baseline build & smoke tests verified (`mvn test` and `vite build` passing)

---

## Step 1 — Remaining Design & Tooling (1–2 days)

| Deliverable | Purpose |
|---|---|
| **OpenAPI Spec (`docs/openapi.yaml`)** | **Done** — Locked exact request/response DTOs, error envelope, and pagination contracts |
| **Architecture & Flow Notes** | Document JWT + refresh rotation, authenticated Cloudinary storage/proxy streaming, and carry-over balance query |
| **4-Step Export & Detail View Prototype** | Clickable React UI state for Export Wizard + Transaction Detail ("Add photo / document") before wiring PDF generation |
| **Backup/Restore Script Design** | Encrypted nightly `mysqldump` → offsite S3/bucket + restore runbook (NFR-1 / NFR-2) |
| **CI Workflow (GitHub Actions)** | Run `mvn test` and `npm run build` on every push/PR |

---

## Step 2 — Build MVP in Vertical Slices (DB → API → UI, each shippable)

1. **Slice 1 — Auth, RBAC & Audit Foundation**
   - Login, JWT access + DB-backed refresh token rotation, logout revocation, password change, account lockout (5 attempts / 15 min)
   - Rate limiting (Bucket4j on login & presign) and append-only `AuditLogService` (with IP capture)
   - Frontend auth context, protected routes, and `RECORDER` / `VIEWER` UI guards

2. **Slice 2 — Transactions Ledger & Carry-Over Running Balance**
   - `POST/GET/PUT/DELETE /api/transactions` (soft deletes, optional free-text category + autocomplete endpoint)
   - Deterministic carry-over balance computation (`tx_date ASC, created_at ASC, id ASC`) and filtering/pagination
   - Mobile-responsive Ledger UI, Create/Edit modal, and **"Missing Evidence"** indicators

3. **Slice 3 — Backup Job & Restore Drill** *(done right after schema stabilizes in Slice 2)*
   - Nightly encrypted `mysqldump` script pushing to offsite S3-compatible bucket + S3 versioning enabled
   - Documented restore procedure tested against a clean MySQL + MinIO container

4. **Slice 4 — Cloudinary Evidence & General Event Photos** *(implemented)*
   - Authenticated multipart upload (10 MB limit) with extension, MIME type, and magic-byte validation
   - Private Cloudinary storage, backend-only private-download URL generation, and authenticated file streaming
   - Transaction create/detail upload, view, download, recorder-only soft delete, and audit events
   - Paginated General Event Photos and report-period evidence selection by transaction/upload date

5. **Slice 5 — Guided Monthly PDF Export & Viewer Download**
   - `GET /api/reports/monthly/preview` (carry-over Opening Balance, month totals, category grouping/filter, Missing Evidence check, transaction evidence + general event photos)
   - `POST /api/reports/monthly` (`RECORDER` saves `monthly_reports` metadata + streams PDF) & `GET /api/reports/monthly/download` (`VIEWER` & `RECORDER`)
   - OpenPDF + Apache PDFBox generator (transactions table, embedded `JPG`/`PNG` images, rendered/appended uploaded `PDF` pages with captions, summary notes, `Reported by / Signed by / Approved by` block)
   - 4-Step Guided Export Wizard UI (with Back navigation) + Viewer Monthly Report selector

---

## Step 3 — Pre-Launch Hardening & Go-Live

- [ ] **Security Pass:** Enforce HTTPS/HSTS, strict production CORS origin, Bean Validation coverage, least-privilege MySQL app user and Cloudinary credentials, zero stack traces in error responses
- [ ] **Full Restore Drill:** Restore production backup and Cloudinary evidence into a clean environment and verify ledger totals & PDF export match
- [ ] **End-to-End Staging Verification:** Full monthly cycle check (log income/expenditure in `KES`, upload late evidence + PDF invoice + general event photo, run 4-step export, download as `VIEWER`)
- [ ] **Production Deployment:** Configure Cloudinary and offsite backup storage via environment variables

---

## Decisions Already Locked (vs. Open TBD)

| Decision | Status / Value |
|---|---|
| Currency & Categories | **Locked:** `KES` (`DECIMAL(15,2)`); optional free-text categories with autocomplete |
| Carry-Over Balance | **Locked:** Computed dynamically from prior months (`tx_date ASC, created_at ASC, id ASC`) |
| Evidence Timing & Event Photos | **Locked:** Transactions can save with *Missing Evidence* badge + upload later; unlinked event photos matched by `uploaded_at` |
| Evidence Storage | **Locked:** Authenticated Cloudinary assets; backend validates file signatures and proxies all reads without exposing signed URLs |
| PDF Library & Attachments | **Locked:** OpenPDF + Apache PDFBox (appends uploaded PDF pages with captions) |
| Audit Log & Soft Deletes | **Locked:** Append-only audit on all writes/exports; soft deletes excluded from totals/PDFs |
| Viewer Reports | **Locked:** `VIEWER` can select any month and download its PDF (includes saved sign-offs if exported) |
| Production Hosting & Object Storage | **TBD (for Go-Live):** Configure Cloudinary account credentials and offsite backup destination via environment variables |

---

## Immediate Next Action
Continue with the General Event Photos slice and monthly report export integration; the transaction-linked evidence upload, access, and management slice is implemented.
