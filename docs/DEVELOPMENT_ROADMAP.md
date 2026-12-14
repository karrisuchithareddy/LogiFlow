# LogiFlow – Development Roadmap

This roadmap breaks LogiFlow v1 into clear, incremental stages. Each stage builds cleanly on the previous one so that the codebase stays testable and easy to understand.

---

## Stage 1: Project Initialization & Architecture Planning *(Completed)*

- Inspect local development environment (Java 21, Maven, Node.js, npm, Git).
- Initialize `D:\LogiFlow` directory structure (`backend/`, `frontend/`, `docs/`).
- Initialize Git repository with a comprehensive `.gitignore` (protecting secrets and build artifacts).
- Author foundational documentation:
  - `PROJECT_OVERVIEW.md`
  - `SYSTEM_ARCHITECTURE.md`
  - `DATABASE_DESIGN.md`
  - `DEVELOPMENT_ROADMAP.md`
  - Root `README.md`

---

## Stage 2: Backend Foundation & Database Setup *(Completed)*

**Goal:** Bootstrap the Spring Boot 3.x modular monolith and prepare MySQL 8 + Flyway schema foundations.

- Initialize the Maven project inside `backend/` with Java 21 and Spring Boot 3.4.3.
- Configure layered package structure (`config`, `controller`, `service`, `repository`, `entity`, `dto`, `exception`).
- Configure environment-based configuration (`application.yml` referencing `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USERNAME`, `DB_PASSWORD`, zero hardcoded secrets, plus `backend/.env.example`).
- Create Flyway migration `V1__create_initial_schema.sql` for the initial 6 core tables (`partners`, `users`, `upload_jobs`, `shipments` with unique `(partner_id, shipment_id)`, `validation_errors`, `processing_logs`) and JPA entities/repositories validated with `spring.jpa.hibernate.ddl-auto=validate`.
- Implement global exception handling (`@RestControllerAdvice`), DTO validation foundation, `GET /api/health`, Actuator health endpoint, and unit/WebMvc tests (plus conditional MySQL integration test).
- *(Note: `partner_mappings` and `validation_rules` migrations and live MySQL execution will follow as database credentials are configured and subsequent stages begin.)*

---

## Stage 3: Security, Authentication & Partner Isolation

**Goal:** Secure all APIs with JWT authentication and enforce strict partner-level data boundaries.

- Implement `User` and `Partner` domain entities and repositories.
- Configure Spring Security with stateless JWT authentication (`POST /api/auth/login`, password hashing with BCrypt).
- Implement role-based access control (`ADMIN`, `OPS_USER`, `PARTNER_USER`).
- Implement partner-ownership checks in the service layer so partner users can only access their own partner's data.
- Build admin APIs for managing partners, partner users, column mappings (`partner_mappings`), and `validation_rules`.

---

## Stage 4: Private AWS S3 Integration & Upload Job API

**Goal:** Accept CSV uploads, archive them privately in AWS S3, and create trackable upload jobs.

- Integrate AWS SDK for S3 using environment-injected credentials and private bucket policies.
- Implement `POST /api/uploads` to validate file metadata, compute SHA-256 checksums, store raw CSV files privately in S3, and create `upload_jobs` + `processing_logs` entries.
- Implement `GET /api/uploads` and `GET /api/uploads/{jobId}` with partner-scoped filtering.

---

## Stage 5: Spring Batch CSV Processing & Validation Engine

**Goal:** Process CSV files reliably in chunks, validate rows, prevent duplicates, and support safe retries.

- Configure Spring Batch job and chunk-oriented step inside the monolith.
- Implement streaming CSV `ItemReader` using Apache Commons CSV reading from the private S3 object.
- Apply `partner_mappings` to normalize partner CSV headers into canonical shipment fields.
- Implement `ItemProcessor` for rule-based validation (`validation_rules`) and per-partner duplicate detection (within-file + database lookup).
- Implement transactional `ItemWriter` persisting valid rows to `shipments` and rejected rows to `validation_errors`.
- Update `upload_jobs` counters/statuses and emit `processing_logs`.
- Add safe retry endpoint (`POST /api/uploads/{jobId}/retry`) for failed jobs.

---

## Stage 6: Query, Reporting & API Documentation

**Goal:** Expose clean APIs for viewing valid shipments, inspecting errors, and exploring the API contract.

- Build paginated, partner-isolated endpoints for:
  - `GET /api/shipments` (search/filter valid shipments)
  - `GET /api/uploads/{jobId}/errors` (inspect validation errors per job)
  - `GET /api/uploads/{jobId}/logs` (inspect processing logs per job)
  - Optional CSV export of rejected rows with error reasons.
- Configure Swagger / OpenAPI (`springdoc-openapi`) with JWT bearer auth support for interactive API testing.

---

## Stage 7: Frontend Dashboard (React + TypeScript + Vite + Tailwind CSS)

**Goal:** Build a clean, responsive dashboard for partners and operations teams.

- Initialize Vite + React + TypeScript + Tailwind CSS project inside `frontend/`.
- Implement authentication state, protected routes, and login page.
- Build core views:
  - **Dashboard Overview:** Summary metrics (jobs processed, valid vs. rejected rates).
  - **CSV Upload Page:** Drag-and-drop or file picker upload with progress and job status polling.
  - **Upload Jobs & Error Inspector:** Job list, status badges, processing logs timeline, and paginated validation error table.
  - **Shipments View:** Searchable, partner-scoped table of validated shipments.
  - **Admin Configuration:** Partner management, CSV column mapping editor, and validation rules management.

---

## Stage 8: Automated Testing, Verification & Hardening

**Goal:** Ensure reliability, security, and maintainability before v1 release.

- **Unit Tests (JUnit 5 + Mockito):** Validation rules, column mapping logic, duplicate checks, security/isolation guards, and service layer edge cases.
- **Integration Tests (Testcontainers + MySQL 8):** End-to-end Spring Batch CSV ingestion tests (valid rows, invalid rows, duplicate shipment IDs, retry behavior) against a real MySQL container.
- **Frontend Verification:** TypeScript type checks, build verification, and UI flow testing.
- **Security & Documentation Review:** Verify no secrets exist in repository history, verify S3 private-access assumptions, and finalize `README.md` run instructions.
