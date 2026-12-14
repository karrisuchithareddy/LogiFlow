# LogiFlow – System Architecture

## 1. High-Level Architecture

LogiFlow is built as a **Modular Monolith**. This means the backend is a single Spring Boot application (one codebase, one deployment unit, one database), but internally it is strictly divided into focused business modules with clear boundaries.

Why a modular monolith?
- **Simpler to develop and debug:** No network calls between internal services.
- **Stronger data consistency:** Database transactions work naturally across modules.
- **Future-ready:** Because modules communicate through well-defined service interfaces, any heavy module (like batch processing) could be extracted later only if real scale demands it.

### Architecture Diagram

```mermaid
flowchart LR
    User["Partner / Operations User (Browser)"]
    FE["Frontend (React + TypeScript + Vite + Tailwind)"]
    API["Backend API (Spring Boot Modular Monolith)"]
    SEC["Spring Security + JWT Filter"]
    MOD["Domain Services (Auth, Partner, Upload, Validation, Shipment)"]
    BATCH["Spring Batch + Apache Commons CSV"]
    DB[("MySQL 8 Database")]
    S3[("AWS S3 Private Bucket")]

    User -->|"HTTPS UI Interaction"| FE
    FE -->|"REST JSON + Multipart CSV (Bearer JWT)"| SEC
    SEC --> API
    API --> MOD
    MOD -->|"Store / Read Private Raw CSV"| S3
    MOD -->|"Trigger & Track Jobs"| BATCH
    BATCH -->|"Stream CSV"| S3
    MOD -->|"JPA / Transactions"| DB
    BATCH -->|"Batch Reads/Writes & Job Metadata"| DB
```

---

## 2. Frontend / Backend Communication

- **Protocol:** Standard HTTP/HTTPS REST APIs using JSON for request and response bodies, and `multipart/form-data` for CSV file uploads.
- **Stateless Requests:** Every protected API request includes a JWT token in the header: `Authorization: Bearer <token>`. The backend does not store HTTP sessions.
- **CORS Configuration:** Spring Security explicitly allows requests only from the configured React frontend origin (e.g., `http://localhost:5173` during local development).
- **Status Polling:** After a CSV is uploaded, the backend responds quickly with an `upload_jobs` ID and initial status. The React dashboard polls the job status endpoint periodically until the job reaches a terminal state (`COMPLETED`, `COMPLETED_WITH_ERRORS`, or `FAILED`).
- **API Contract:** Documented automatically via Swagger / OpenAPI so the frontend TypeScript types stay aligned with backend DTOs.

---

## 3. Backend Layered Architecture

Inside the Spring Boot modular monolith, every feature module follows a strict four-layer design. Dependencies only flow **downward** (Controller -> Service -> Domain / Repository):

1. **Controller Layer (`controller` / REST endpoints):**
   - Handles HTTP requests, path/query parameters, multipart uploads, and request DTO validation (`@Valid`).
   - Maps domain results into response DTOs.
   - **Never** contains business logic or direct database queries.
2. **Service Layer (`service`):**
   - Orchestrates business use cases, enforces authorization/partner-ownership rules, manages database transactions (`@Transactional`), and coordinates with AWS S3 or Spring Batch.
3. **Domain Layer (`domain` / `model`):**
   - Contains core JPA entities, enums, domain exceptions, and core validation logic.
   - Keeps business invariants close to the data they protect.
4. **Repository Layer (`repository`):**
   - Spring Data JPA interfaces responsible purely for reading from and writing to MySQL 8.

Supporting cross-cutting packages:
- **`config`:** Spring Security, JWT, S3 client, Spring Batch, and OpenAPI configuration.
- **`batch`:** Spring Batch job, step, `ItemReader`, `ItemProcessor`, `ItemWriter`, and skip/retry listeners.
- **`exception`:** Global `@RestControllerAdvice` translating exceptions into consistent JSON error payloads.

---

## 4. Database Responsibility (MySQL 8)

MySQL 8 is the **single source of truth** for all structured system state:

- **Identity & Tenancy:** Users, roles, and partners (`users`, `partners`).
- **Configuration:** Partner CSV column mappings and validation rules (`partner_mappings`, `validation_rules`).
- **Ingestion Tracking:** Every file upload attempt, checksum, status, and row counts (`upload_jobs`), plus audit events (`processing_logs`).
- **Validated Output:** Clean, deduplicated shipment records (`shipments`), protected by a composite unique constraint on `(partner_id, shipment_id)`.
- **Error Diagnostics:** Rejected CSV rows with row number, column name, and human-readable failure reason (`validation_errors`).
- **Batch Engine State:** Standard Spring Batch metadata tables (`BATCH_JOB_INSTANCE`, `BATCH_JOB_EXECUTION`, `BATCH_STEP_EXECUTION`, etc.) used by Spring Batch to support restartability and safe retries.

> **Important:** Raw CSV file contents are **not** stored inside MySQL. Large binary/text blobs belong in AWS S3.

---

## 5. AWS S3 Responsibility

AWS S3 acts as the **private, durable object store** for uploaded CSV files:

- **Private Access Only:** The S3 bucket blocks all public access (`BlockPublicAcls`, `IgnorePublicAcls`, `BlockPublicPolicy`, `RestrictPublicBuckets`). No file ever gets a public URL.
- **Structured Key Naming:** Files are stored under a partner-isolated prefix, for example:
  `partners/{partnerId}/uploads/{jobId}/{originalFilename}`
- **Server-Side Encryption:** Objects are encrypted at rest (SSE-S3 / AES-256 or KMS).
- **Zero Hardcoded Secrets:** AWS credentials (`AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY`, `AWS_REGION`, `S3_BUCKET_NAME`) are injected via environment variables locally or IAM roles in cloud environments—never committed to Git or placed in `application.yml` as plain secrets.
- **Why Store in S3 Before Processing?**
  1. The original partner submission is preserved untouched for auditing.
  2. If a batch job fails mid-way due to a temporary outage, the backend can re-read the exact file from S3 during a retry without asking the partner to upload again.

---

## 6. CSV Processing Flow

The CSV processing pipeline is designed for **large files**, **clarity**, and **safe retries**:

1. **Upload Request:** User uploads a CSV file via `POST /api/uploads`.
2. **Pre-Checks & Idempotency:**
   - Verify authenticated user belongs to (or has admin rights for) the target `partner_id`.
   - Validate file extension/MIME type, non-empty content, and size limits.
   - Compute a SHA-256 checksum of the file. If an identical file is already `PROCESSING` or `COMPLETED` for that partner (unless explicitly retried/forced according to policy), reject or flag duplicate submission early.
3. **Private Archival:** Upload the raw file stream to AWS S3 under the partner's private key prefix.
4. **Job Creation:** Create an `upload_jobs` row with status `QUEUED` (or `PENDING`) and record an entry in `processing_logs`.
5. **Spring Batch Execution:**
   - **Reader (`ItemReader`):** Streams the CSV file directly from S3 using **Apache Commons CSV** line by line (constant memory usage, even for hundreds of thousands of rows).
   - **Column Mapping:** Uses `partner_mappings` to translate the partner's CSV column headers into LogiFlow's canonical shipment fields.
   - **Processor (`ItemProcessor`):**
     - Applies active `validation_rules` (required fields, numeric/date parsing, allowed formats/ranges).
     - Checks for duplicates both *within the current file* and *against existing `shipments` for that `partner_id`*.
     - Routes each row to either a valid shipment object or a `validation_errors` record.
   - **Writer (`ItemWriter`):** Writes records in configurable chunks (e.g., 100 or 500 rows per database transaction). Valid rows go to `shipments`; invalid rows go to `validation_errors`.
6. **Finalization:** Update `upload_jobs` counters (`total_rows`, `valid_rows`, `error_rows`), set final status (`COMPLETED`, `COMPLETED_WITH_ERRORS`, or `FAILED`), and append a completion record to `processing_logs`.
7. **Safe Retries:**
   - Each chunk is transactional, and `shipments` has a database-level unique constraint per partner.
   - If a job fails due to an infrastructure error and is retried, Spring Batch resumes or safely skips already-persisted shipments without creating duplicates.

---

## 7. Authentication and Authorization Flow

1. **Login:** User submits email and password to `POST /api/auth/login`.
2. **Credential Verification:** Spring Security verifies the BCrypt-hashed password against the `users` table and checks that the user account is active.
3. **JWT Issuance:** Backend signs a short-lived JWT containing `userId`, `role`, and `partnerId` (null for platform-wide admins, set for partner users). The JWT signing secret is supplied via environment variable.
4. **Request Filtering:** On every API call, a `JwtAuthenticationFilter` validates the token signature and expiration and populates Spring Security's `SecurityContext`.
5. **Authorization & Partner Isolation:**
   - **Endpoint-level RBAC:** Role checks (e.g., `@PreAuthorize("hasRole('ADMIN')")`) restrict administrative endpoints like creating partners or editing global rules.
   - **Data-level Tenant Isolation:** Service methods always extract the caller's `partnerId` from the authenticated security context. For `PARTNER_USER`, queries always filter by `partner_id = currentUser.partnerId`, and accessing another partner's job/shipment/error ID returns `403 Forbidden` or `404 Not Found` (avoiding data leakage).

---

## 8. Error Handling Approach

LogiFlow separates **API/System Errors** from **CSV Data Validation Errors**:

### A. API & System Errors (HTTP Responses)
Handled centrally via a `@RestControllerAdvice` global exception handler returning a standardized JSON structure:
```json
{
  "timestamp": "2026-01-15T10:30:00Z",
  "status": 400,
  "error": "Bad Request",
  "message": "Invalid CSV file format: missing header row.",
  "path": "/api/uploads"
}
```
- **Validation failures (`400`):** Missing request parameters, malformed JSON, unsupported file type.
- **Auth failures (`401` / `403`):** Missing/expired JWT (`401`), or attempting to access another partner's resources (`403`).
- **Missing resources (`404`):** Unknown job ID or shipment ID.
- **Conflict / Duplicate file (`409`):** Re-uploading an already processed identical file when duplicate prevention triggers.
- **Unexpected errors (`500`):** Logged with a correlation/trace ID on the server; returns a safe generic message to the client without leaking stack traces or internal secrets.

### B. Row-Level CSV Validation Errors (Persisted Data)
A bad row in a partner's CSV file should **not** crash the entire upload if other rows are valid:
- Invalid rows are caught inside the batch processor/writer, saved to `validation_errors` with row number, field name, raw value, and an understandable message (e.g., `"Row 42: weight_kg must be greater than 0"`), and counted in `upload_jobs.error_rows`.
- Only systemic failures (e.g., unreadable/corrupt file structure, S3 outage, or database outage) mark the job itself as `FAILED` and record technical diagnostics in `processing_logs`.
