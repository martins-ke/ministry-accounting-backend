# Helping Hands Ministry (HHM) - Kenya
## Accounting & Evidence Tracking System

Built by **stackTeck** (Brian Omusugu).

### Project Structure
- `back-end/` — Spring Boot 3 (Java 17+) REST API, MySQL + Flyway, S3 pre-signed URLs, OpenPDF + PDFBox report generator
- `front-end/` — React (Vite) mobile-responsive web client
- `docker-compose.yml` — Local MySQL 8 and MinIO (S3-compatible object storage)

### Quick Start (Local Development)
1. Start MySQL & MinIO:
   ```bash
   docker compose up -d
   ```
   - MinIO Console: `http://localhost:9001` (create private bucket `ministry-evidence`)
2. Run Backend:
   ```bash
   cd back-end
   mvn spring-boot:run
   ```
3. Run Frontend:
   ```bash
   cd front-end
   npm install
   npm run dev
   ```
