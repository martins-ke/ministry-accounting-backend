# Software Requirements Specification (SRS)
## Ministry Accounting & Evidence Tracking System — Helping Hands Ministry (HHM) - Kenya

**Version:** 1.0  
**Date:** December 16, 2026  
**Backend Workspace:** `C:\Users\HP\projects\back-end\ministry-accounting`  
**Frontend Workspace:** `C:\Users\HP\projects\front-end\ministry-accounting`  
**Currency:** `KES` (Kenyan Shilling)

---

## 1. Introduction

### 1.1 Purpose
A secure, mobile-responsive web application enabling **Helping Hands Ministry (HHM) - Kenya** to record financial transactions (`INCOME` and `EXPENDITURE` in `KES`), attach photographic or PDF proof (receipts, invoices, general event photos), maintain an accurate carry-over running balance, and export print-ready monthly PDF reports containing both the ledger and all supporting evidence.

### 1.2 User Roles
| Role | Capabilities |
| :--- | :--- |
| **RECORDER** | Create, edit, and soft-delete transactions; upload evidence at creation or later; upload general event photos; run the guided 4-step Monthly Report Export wizard; view audit log (API); change own password. |
| **VIEWER** | Read-only access to all transactions, attachments, and running balances; select any month and download its monthly PDF report; change own password. |

> Public self-registration is disabled. Initial `RECORDER` and `VIEWER` accounts are seeded via startup configuration / environment variables.

### 1.3 Scope & Phased Delivery
- **Phase 1 (MVP):** Authentication & RBAC, Transaction Ledger (`KES`), Optional Free-Text Categories, Carry-Over Running Balance, authenticated Cloudinary storage for transaction evidence, 4-Step Guided Monthly PDF Export (with appended PDF pages & embedded photos), Viewer Monthly Report Download, Append-Only Audit Log, Backups & Restore Runbook.
- **Phase 2:** Monthly report reminders, Excel export, Audit Log UI, Dashboard charts/analytics.
- **Phase 3:** Additional roles/multi-stage approvals, multi-branch support, advanced reporting.

---

## 2. Technology Stack & Architecture

- **Backend:** Spring Boot 3 (Java 17+), Spring Security, Spring Data JPA, Flyway (DB migrations), Bean Validation, Bucket4j (rate limiting).
- **Frontend:** React (Vite), mobile-responsive UI (optimized for smartphone receipt capture).
- **Database:** MySQL 8 (`DECIMAL(15,2)` for `KES` monetary values).
- **Object Storage:** Cloudinary authenticated assets. The backend keeps Cloudinary credentials private and proxies all attachment reads; temporary signed Cloudinary download URLs are never returned to the frontend.
- **PDF Generation:** OpenPDF (report layout & image embedding) + Apache PDFBox (rendering/appending uploaded PDF attachment pages with captions).

---

## 3. Functional Requirements

### 3.1 Authentication & User Lifecycle
- **FR-1:** Users authenticate with `username` + `password` (BCrypt/Argon2 hashed).
- **FR-2:** Role-based access control enforcing `RECORDER` and `VIEWER` permissions on every endpoint.
- **FR-3:** Short-lived JWT access tokens paired with DB-backed refresh tokens (supporting rotation and revocation).
- **FR-4:** Session expiry, explicit logout (revoking refresh token server-side), and self-service password change.
- **FR-5:** Account lockout after repeated failed login attempts (e.g., 5 failed attempts locks account for 15 minutes).
- **FR-6:** Soft deletes (`deleted_at`) across all core entities (`users`, `transactions`, `attachments`); no permanent deletion via the application.

### 3.2 Transactions (Ledger) & Carry-Over Running Balance
- **FR-7:** A transaction entry consists of:
  - `tx_date` (required, transaction date)
  - `description` (required)
  - `type` (required: `INCOME` | `EXPENDITURE`)
  - `amount` (required, positive `DECIMAL(15,2)` in `KES`)
  - `category` (optional free-text, with UI autocomplete suggestions from previously used categories)
  - `reference_no` (optional, e.g. M-Pesa transaction code)
  - `recorded_by`, `created_at`, `updated_at`, `deleted_at`
- **FR-8:** During creation, the `RECORDER` can upload one or more evidence files (`JPG`, `PNG`, `PDF`) with captions. If evidence is not yet available, the transaction **may still be saved**, is flagged in the UI as **"Missing Evidence"**, and evidence can be uploaded later (FR-20).
- **FR-9:** `RECORDER` only may edit or soft-delete transactions; every edit/delete records before/after state in `audit_log`.
- **FR-10 (Carry-Over Running Balance):** Running balance is computed chronologically across all non-deleted transactions ordered deterministically by `(tx_date ASC, created_at ASC, id ASC)`:
  - `Running Balance[i] = Opening Balance + sum(Income <= i) - sum(Expenditure <= i)`
  - For any given month, **Opening Balance** is the net balance carried over from all non-deleted transactions strictly prior to the 1st of that month.
- **FR-11:** Running balances are **never persisted** in the database; always calculated dynamically from ledger records.
- **FR-12:** Filter transactions by date range, type (`INCOME`/`EXPENDITURE`), category, evidence status, and keyword search (`description` / `reference_no`).
- **FR-13:** Server-side pagination for transaction lists.

### 3.3 Attachments (Transaction Evidence & General Event Photos)
- **FR-14:** Supported formats: `JPG`, `PNG`, `PDF` (max 10 MB per file). Attachments may be:
  - **Linked to a transaction** (`transaction_id` set) — belongs to that transaction's month regardless of when uploaded.
  - **General event photos** (`transaction_id = NULL`) — matched to monthly reports by **`uploaded_at`** (the upload date).
- **FR-15:** Metadata stored per attachment: `storage_key` (server-generated UUID), `storage_provider`, `original_filename`, `mime_type`, `file_size_bytes`, `caption`, `status` (`PENDING` | `CONFIRMED`), `uploaded_by`, `uploaded_at`, `deleted_at`.
- **FR-16 (Authenticated Upload):** `POST /api/transactions/{transactionId}/attachments` and `POST /api/attachments` accept multipart transaction evidence and general event photos from an authenticated `RECORDER`. The backend enforces the 10 MB limit and persists metadata only after Cloudinary accepts the file.
- **FR-17 (Private Read Access):** `GET /api/attachments/{id}` and `GET /api/attachments/{id}/download` stream files through the authenticated backend. Any short-lived Cloudinary private-download URL remains server-side and is never sent to the browser.
- **FR-18 (File Validation):** Before storage, the backend validates the extension, declared MIME type, and file signature (`FF D8 FF` for JPEG, `89 50 4E 47` for PNG, `%PDF-` for PDF). Unsupported or mismatched files are rejected.
- **FR-19:** Objects use server-generated random UUID storage keys and authenticated Cloudinary delivery; original filenames are metadata only.
- **FR-20 (Transaction Detail & Upload-Later Flow):** The transaction creation form may accept evidence alongside the transaction; evidence may also be uploaded later from its Detail View. `RECORDER` can upload or soft-delete evidence; both roles can view and download it.
- **FR-21:** Support multiple attachments per transaction and a dedicated paginated General Event Photos view. `GET /api/attachments/monthly?year=&month=` returns transaction evidence by transaction date and general event photos by upload date for monthly-report consumers.

### 3.4 Monthly Report & Guided Export Flow
- **FR-22:** Reports can be generated for any chosen `year` & `month` at any time (including mid-month), covering all non-deleted transactions whose `tx_date` falls in that month, their linked evidence, and all general event photos whose `uploaded_at` falls in that month.
- **FR-23 (`RECORDER` Guided Export Wizard):** Clicking **"Export PDF"** opens a 4-step flow:
  1. **Preview:** Displays Opening Balance, Month Income, Month Expenditure, Closing Balance, Transactions table with running balance, warning badge if any transactions lack evidence, optional category filter/grouping, and all supporting documents with captions below the table.
  2. **Summary:** Text field for overview notes and closing remarks.
  3. **Sign-off:** Three fields — **Reported by**, **Signed by**, **Approved by**.
  4. **Confirm Export:** Saves report metadata (`monthly_reports`), logs export to `audit_log`, and downloads the generated PDF.
- **FR-24:** `RECORDER` can navigate freely Back/Next across steps 1–3 before confirming export.
- **FR-25 (`VIEWER` Report Download):** `VIEWER` can select any `year` & `month`, preview the live report summary, and download the PDF. If the `RECORDER` has already exported/signed off that month, the saved summary and sign-off names are included automatically alongside the latest ledger data.
- **FR-26 (PDF Structure & Page Appending):** Print-friendly PDF layout in strict order:
  1. Header (Ministry Name, Report Period, Generated Timestamp, Currency `KES`)
  2. Financial Summary (Opening Balance, Total Income, Total Expenditure, Closing Balance)
  3. Transactions Table (Date, Description, Category, Reference, Type, Amount, Running Balance)
  4. Supporting Evidence & General Event Photos (JPG/PNG images embedded with captions; **uploaded PDF files have their pages rendered/appended directly inside the report with their captions**)
  5. Summary Notes / Remarks
  6. Sign-off Block (`Reported by`, `Signed by`, `Approved by`)
- **FR-27:** Optional grouping/filtering by category on preview/export.
- **FR-28:** Re-exporting a month always pulls the latest ledger records and attachments (including late-uploaded evidence).

---

## 4. Core Data Model

| Table | Key Columns |
| :--- | :--- |
| `users` | `id`, `username` (unique), `full_name`, `password_hash`, `role` (`RECORDER` \| `VIEWER`), `failed_login_attempts`, `locked_until`, `created_at`, `last_login`, `deleted_at` |
| `refresh_tokens` | `id`, `user_id` (FK), `token_hash` (unique), `expires_at`, `revoked_at`, `created_at` |
| `transactions` | `id`, `tx_date`, `description`, `type` (`INCOME` \| `EXPENDITURE`), `amount` (`DECIMAL(15,2)`), `category` (nullable), `reference_no` (nullable), `recorded_by` (FK), `created_at`, `updated_at`, `deleted_at` |
| `attachments` | `id`, `transaction_id` (nullable FK), `storage_key` (UUID), `storage_provider`, `original_filename`, `mime_type`, `file_size_bytes`, `caption`, `status` (`PENDING` \| `CONFIRMED`), `uploaded_by` (FK), `uploaded_at`, `deleted_at` |
| `monthly_reports` | `id`, `report_year`, `report_month` (unique pair), `summary_notes`, `reported_by`, `signed_by`, `approved_by`, `exported_by` (FK), `exported_at` |
| `audit_log` | `id`, `user_id`, `action`, `entity`, `entity_id`, `details` (JSON), `ip_address`, `created_at` |

---

## 5. Indicative API Surface

- **Auth:** `POST /api/auth/login`, `POST /api/auth/refresh`, `POST /api/auth/logout`, `POST /api/auth/change-password`, `GET /api/auth/me`
- **Transactions:** `GET /api/transactions` (paginated + filtered + computed running balance), `POST /api/transactions`, `GET /api/transactions/{id}`, `PUT /api/transactions/{id}`, `DELETE /api/transactions/{id}`, `GET /api/transactions/categories` (autocomplete)
- **Attachments:** `POST /api/transactions/{transactionId}/attachments` and `POST /api/attachments` (multipart upload + validation), `GET /api/attachments` (general evidence pagination), `GET /api/attachments/monthly` (report-period evidence selection), `GET /api/attachments/{id}` (authenticated inline stream), `GET /api/attachments/{id}/download` (authenticated download stream), `DELETE /api/attachments/{id}` (soft delete)
- **Reports:** `GET /api/reports/monthly/preview?year=&month=&category=`, `POST /api/reports/monthly` (`RECORDER` — saves sign-off & streams PDF), `GET /api/reports/monthly/download?year=&month=&category=` (`VIEWER` & `RECORDER` — streams PDF)
- **Audit:** `GET /api/audit-log` (`RECORDER` only)

---

## 6. Non-Functional Requirements

- **NFR-1 – NFR-5 (Data Safety — Top Priority):** Daily automated DB backups + PITR (where supported); nightly encrypted `mysqldump` pushed to independent offsite storage; S3 bucket versioning enabled; documented & tested restore runbook; soft deletes & immutable audit trail everywhere.
- **NFR-6 – NFR-14 (Security):** HTTPS/HSTS; secrets strictly in environment variables/secrets manager; least-privilege DB user and Cloudinary credentials; Bean Validation on all DTOs; JPA parameterized queries only; rate limiting on sensitive endpoints; strict CORS to React origin; CSRF protection if cookies are used.
- **NFR-15 – NFR-16 (Auditability):** Append-only `audit_log` capturing `user_id`, `action`, `entity`, `entity_id`, JSON diff/details, IP address, and timestamp; never modifiable or deletable via the app.
- **NFR-17 – NFR-21 (Usability & Performance):** Mobile-responsive UI; `< 3s` page load; supports 5+ concurrent users; friendly error messages with zero exposed stack traces; 4-step export wizard usable by non-technical staff.
- **NFR-22 – NFR-23 (Integrity):** Reproducible financial reports matching live ledger state.
