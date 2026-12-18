# LogiFlow – API Documentation

> **Current Coverage:** Documents all endpoints currently implemented across Stages 2, 3, and 4 (`HealthController`, Spring Boot Actuator health, `AuthController`, `PartnerController`, `UploadController`, `ShipmentController`, and `DashboardController`). Frontend pages, optional AWS S3 storage, and optional ML anomaly detection are planned for later stages and are not implemented yet.

---

## 1. Base URL & Transport

- **Local Base URL:** `http://localhost:8080` (configurable via `SERVER_PORT`)
- **Format:** JSON (`application/json`)
- **Timestamps:** UTC ISO-8601 strings (e.g., `2026-12-18T10:15:30Z`)

---

## 2. Authentication & Security Overview

LogiFlow uses **stateless JWT Bearer authentication** with **Spring Security**:

- **Password Hashing:** User passwords are stored in MySQL as BCrypt hashes (`BCryptPasswordEncoder`). Plain-text passwords are never stored, logged, or returned.
- **Token Format:** HS256-signed JWT issued on `POST /api/auth/login`.
  - Signing secret is supplied via `JWT_SECRET` (must be at least **32 bytes**).
  - Token lifetime is configured via `JWT_EXPIRATION_MS` (default `3600000` ms / `3600` seconds).
- **Protected Requests:** Send the token in the `Authorization` header:
  ```text
  Authorization: Bearer <access_token>
  ```
- **Active-User & Claim Validation:** On every request carrying a Bearer token, `JwtAuthenticationFilter` verifies the HS256 signature, expiration, required claims (`sub`, `userId`, `role`, `iat`, `exp`, and `partnerId` consistency), and checks that the user account is still active in the database (`existsByIdAndActiveTrue`).
- **No Public Registration:** There is no public registration endpoint. Initial platform admin creation uses the environment-based bootstrap (`BOOTSTRAP_ADMIN_EMAIL`, `BOOTSTRAP_ADMIN_PASSWORD`, `BOOTSTRAP_ADMIN_NAME`).

---

## 3. Standard Error Response (`ApiErrorResponse`)

All error responses (`400`, `401`, `403`, `404`, `409`, `500`) use a consistent JSON structure:

```json
{
  "timestamp": "2026-12-18T10:15:30Z",
  "status": 400,
  "error": "Bad Request",
  "message": "Request validation failed.",
  "path": "/api/partners",
  "fieldErrors": [
    {
      "field": "contactEmail",
      "message": "contactEmail must be a valid email address"
    }
  ]
}
```

- `fieldErrors` is omitted when empty (`@JsonInclude(JsonInclude.Include.NON_EMPTY)`).
- `500 Internal Server Error` always returns `"An unexpected internal error occurred."` without stack traces or internal details.

---

## 4. Health Endpoints

### `GET /api/health`
Public application health check.

- **Access:** Public (`permitAll`)
- **Response (`200 OK`):**
  ```json
  {
    "status": "UP",
    "service": "logiflow-backend",
    "timestamp": "2026-12-18T10:15:30Z"
  }
  ```

### `GET /actuator/health`
Spring Boot Actuator health endpoint (`show-details: never`, `show-components: never`).

- **Access:** Public (`permitAll`)
- **Response (`200 OK`):**
  ```json
  {
    "status": "UP"
  }
  ```

---

## 5. Authentication Endpoints (`/api/auth`)

### `POST /api/auth/login`
Authenticates a user by email and password and returns a JWT access token.

- **Access:** Public (`permitAll`)
- **Request Body (`LoginRequest`):**
  | Field | Type | Validation |
  | --- | --- | --- |
  | `email` | string | Required (`@NotBlank`), valid email format (`@Email`) |
  | `password` | string | Required (`@NotBlank`) |
  ```json
  {
    "email": "admin@example.com",
    "password": "replace-with-user-password"
  }
  ```
- **Success Response (`200 OK` – `LoginResponse`):**
  ```json
  {
    "accessToken": "<jwt-access-token>",
    "tokenType": "Bearer",
    "expiresInSeconds": 3600,
    "user": {
      "id": 1,
      "email": "admin@example.com",
      "role": "PLATFORM_ADMIN",
      "partnerId": null
    }
  }
  ```
- **Error Responses:**
  - `400 Bad Request` — missing or invalid `email`/`password` fields.
  - `401 Unauthorized` — unknown email, incorrect password, or inactive user (`active = false`).

---

### `GET /api/auth/me`
Returns safe profile details for the currently authenticated user.

- **Access:** Authenticated (`PLATFORM_ADMIN`, `PARTNER_ADMIN`, `PARTNER_USER`)
- **Headers:** `Authorization: Bearer <access_token>`
- **Success Response (`200 OK` – `AuthenticatedUserResponse`):**
  ```json
  {
    "id": 1,
    "email": "admin@example.com",
    "role": "PLATFORM_ADMIN",
    "partnerId": null
  }
  ```
- **Error Responses:**
  - `401 Unauthorized` — missing token, malformed/tampered token, expired token, or deactivated user account.

---

## 6. Partner Management Endpoints (`/api/partners`)

### `POST /api/partners`
Creates a new logistics partner and generates a unique `partnerCode` on the backend.

- **Access:** `PLATFORM_ADMIN` only
- **Headers:** `Authorization: Bearer <access_token>`
- **Request Body (`CreatePartnerRequest`):**
  | Field | Type | Validation |
  | --- | --- | --- |
  | `name` | string | Required (`@NotBlank`), max 150 characters |
  | `contactEmail` | string | Required (`@NotBlank`), valid email (`@Email`), max 255 characters |
  ```json
  {
    "name": "Acme Freight",
    "contactEmail": "ops@acme.example"
  }
  ```
  *(Note: `partnerCode` is always generated server-side from the partner name plus a random suffix; client-supplied `id` or `partnerCode` values are not accepted.)*
- **Success Response (`201 Created` – `PartnerResponse`):**
  ```json
  {
    "id": 1,
    "name": "Acme Freight",
    "partnerCode": "ACME_FREIGHT_A1B2C3",
    "contactEmail": "ops@acme.example",
    "active": true,
    "createdAt": "2026-12-18T10:20:00Z",
    "updatedAt": "2026-12-18T10:20:00Z"
  }
  ```
- **Error Responses:**
  - `400 Bad Request` — invalid or missing `name` or `contactEmail`.
  - `401 Unauthorized` — missing/invalid/expired JWT or inactive user.
  - `403 Forbidden` — caller is `PARTNER_ADMIN` or `PARTNER_USER`.
  - `409 Conflict` — duplicate `partnerCode` collision.

---

### `GET /api/partners`
Lists all logistics partners ordered by `createdAt` descending.

- **Access:** `PLATFORM_ADMIN` only
- **Headers:** `Authorization: Bearer <access_token>`
- **Success Response (`200 OK` – `List<PartnerResponse>`):**
  ```json
  [
    {
      "id": 1,
      "name": "Acme Freight",
      "partnerCode": "ACME_FREIGHT_A1B2C3",
      "contactEmail": "ops@acme.example",
      "active": true,
      "createdAt": "2026-12-18T10:20:00Z",
      "updatedAt": "2026-12-18T10:20:00Z"
    }
  ]
  ```
- **Error Responses:**
  - `401 Unauthorized` — unauthenticated.
  - `403 Forbidden` — caller is `PARTNER_ADMIN` or `PARTNER_USER`.

---

### `GET /api/partners/{id}`
Retrieves a single logistics partner by ID.

- **Access:**
  - `PLATFORM_ADMIN`: any partner ID
  - `PARTNER_ADMIN` / `PARTNER_USER`: **own `partnerId` only**
- **Headers:** `Authorization: Bearer <access_token>`
- **Success Response (`200 OK` – `PartnerResponse`):**
  ```json
  {
    "id": 1,
    "name": "Acme Freight",
    "partnerCode": "ACME_FREIGHT_A1B2C3",
    "contactEmail": "ops@acme.example",
    "active": true,
    "createdAt": "2026-12-18T10:20:00Z",
    "updatedAt": "2026-12-18T10:20:00Z"
  }
  ```
- **Error Responses:**
  - `401 Unauthorized` — unauthenticated.
  - `403 Forbidden` — `PARTNER_ADMIN` or `PARTNER_USER` requesting any partner ID other than their own `partnerId` (checked before querying the database).
  - `404 Not Found` — `PLATFORM_ADMIN` querying a partner ID that does not exist.

---

## 7. CSV Upload, Processing, History & Rejection Endpoints (`/api/uploads`)

> **Tenant Isolation Rule:** All `/api/uploads/**` endpoints allow **only** `PARTNER_ADMIN` and `PARTNER_USER`, and derive the partner exclusively from the authenticated JWT principal. `PLATFORM_ADMIN` receives `403 Forbidden`. Unauthenticated requests receive `401 Unauthorized`.

### `POST /api/uploads`
Uploads a CSV file (`.csv` / `.CSV`, max 10 MB default), stores it safely outside static resources using a server-generated path, and creates a `QUEUED` upload job.

- **Access:** `PARTNER_ADMIN`, `PARTNER_USER`
- **Request:** `multipart/form-data` with field `file`
- **Success Response (`201 Created` – `UploadJobResponse`):**
  ```json
  {
    "id": 101,
    "partnerId": 5,
    "originalFilename": "daily_shipments.csv",
    "fileStatus": "QUEUED",
    "totalRecords": 0,
    "validRecords": 0,
    "rejectedRecords": 0,
    "duplicateRecords": 0,
    "createdAt": "2026-12-18T10:00:00Z"
  }
  ```
- **Error Responses:** `400 Bad Request` (missing/empty/invalid CSV extension or filename), `401 Unauthorized`, `403 Forbidden`, `413 Payload Too Large` (oversized file), `500 Internal Server Error` (storage failure).

---

### `POST /api/uploads/{uploadJobId}/parse`
Streams and validates CSV headers (`shipment_id`, `origin`, `destination`, `weight`, `shipment_date`, `status`) and row structure for a `QUEUED` upload job.

- **Access:** `PARTNER_ADMIN`, `PARTNER_USER` (own upload jobs only)
- **Success Response (`200 OK` – `CsvParseSummaryResponse`):**
  ```json
  {
    "uploadJobId": 101,
    "originalFilename": "daily_shipments.csv",
    "parsingStatus": "PARSED",
    "detectedHeaders": [
      "shipment_id",
      "origin",
      "destination",
      "weight",
      "shipment_date",
      "status"
    ],
    "totalParsedRows": 4,
    "malformedRows": 0,
    "validationMessages": []
  }
  ```
- **Error Responses:** `400 Bad Request`, `401 Unauthorized`, `403 Forbidden`, `404 Not Found`, `409 Conflict`.

---

### `POST /api/uploads/{uploadJobId}/process`
Validates shipment rows, enforces partner-level duplicate detection on `(partner_id, shipment_id)`, persists valid shipments, records `validation_errors` and `processing_logs`, and finalizes the upload job status (`COMPLETED` or `COMPLETED_WITH_ERRORS`, or `FAILED` on failure).

- **Access:** `PARTNER_ADMIN`, `PARTNER_USER` (own upload jobs only)
- **Success Response (`200 OK` – `UploadProcessingResponse`):**
  ```json
  {
    "uploadJobId": 101,
    "fileStatus": "COMPLETED_WITH_ERRORS",
    "totalRecords": 4,
    "validRecords": 2,
    "rejectedRecords": 2,
    "duplicateRecords": 1,
    "message": "Processed 4 rows: 2 valid shipments saved, 2 rows rejected (1 duplicate)."
  }
  ```
- **Error Responses:** `400 Bad Request` (invalid CSV structure), `401 Unauthorized`, `403 Forbidden`, `404 Not Found`, `409 Conflict` (job already processed or not in `QUEUED` status).

---

### `GET /api/uploads`
Lists upload jobs belonging strictly to the authenticated partner, ordered newest first (`createdAt DESC, id DESC`).

- **Access:** `PARTNER_ADMIN`, `PARTNER_USER`
- **Headers:** `Authorization: Bearer <access_token>`
- **Success Response (`200 OK` – `List<UploadJobSummaryResponse>`):**
  ```json
  [
    {
      "id": 101,
      "partnerId": 5,
      "originalFilename": "daily_shipments.csv",
      "fileStatus": "COMPLETED_WITH_ERRORS",
      "totalRecords": 4,
      "validRecords": 2,
      "rejectedRecords": 2,
      "duplicateRecords": 1,
      "createdAt": "2026-12-18T10:00:00Z",
      "completedAt": "2026-12-18T10:01:00Z"
    }
  ]
  ```
- **Error Responses:** `401 Unauthorized`, `403 Forbidden` (`PLATFORM_ADMIN`).

---

### `GET /api/uploads/{uploadJobId}`
Returns upload job details, human-readable processing summary, and `processing_logs` entries for an upload job owned by the authenticated partner.

- **Access:** `PARTNER_ADMIN`, `PARTNER_USER` (own upload jobs only)
- **Headers:** `Authorization: Bearer <access_token>`
- **Success Response (`200 OK` – `UploadJobDetailResponse`):**
  ```json
  {
    "id": 101,
    "partnerId": 5,
    "originalFilename": "daily_shipments.csv",
    "fileStatus": "COMPLETED_WITH_ERRORS",
    "totalRecords": 4,
    "validRecords": 2,
    "rejectedRecords": 2,
    "duplicateRecords": 1,
    "createdAt": "2026-12-18T10:00:00Z",
    "completedAt": "2026-12-18T10:01:00Z",
    "summaryMessage": "Processed 4 records: 2 persisted, 2 rejected (1 duplicates).",
    "processingLogs": [
      {
        "id": 1,
        "logLevel": "INFO",
        "message": "Processing started for upload job 101.",
        "createdAt": "2026-12-18T10:00:10Z"
      }
    ]
  }
  ```
- **Error Responses:**
  - `401 Unauthorized` — unauthenticated.
  - `403 Forbidden` — `PLATFORM_ADMIN`.
  - `404 Not Found` — upload job does not exist or belongs to another partner (returns `404` consistently so cross-partner resource existence is never disclosed).

---

### `GET /api/uploads/{uploadJobId}/rejections`
Returns rejected CSV rows recorded in `validation_errors` for the specified upload job, ordered by `rowNumber ASC, id ASC`.

- **Access:** `PARTNER_ADMIN`, `PARTNER_USER` (own upload jobs only)
- **Headers:** `Authorization: Bearer <access_token>`
- **Success Response (`200 OK` – `List<UploadRejectionResponse>`):**
  ```json
  [
    {
      "id": 11,
      "uploadJobId": 101,
      "rowNumber": 3,
      "shipmentId": "SHIP_BAD",
      "errorReason": "weight must be greater than 0.",
      "createdAt": "2026-12-18T10:00:20Z"
    },
    {
      "id": 12,
      "uploadJobId": 101,
      "rowNumber": 4,
      "shipmentId": "SHIP001",
      "errorReason": "Duplicate shipment_id in CSV upload.",
      "createdAt": "2026-12-18T10:00:21Z"
    }
  ]
  ```
- **Error Responses:**
  - `401 Unauthorized` — unauthenticated.
  - `403 Forbidden` — `PLATFORM_ADMIN`.
  - `404 Not Found` — upload job does not exist or belongs to another partner.

---

## 8. Shipment Query Endpoints (`/api/shipments`)

### `GET /api/shipments`
Lists shipments belonging strictly to the authenticated partner, ordered newest first (`createdAt DESC, id DESC`). Client-supplied `partnerId` parameters are never used.

- **Access:** `PARTNER_ADMIN`, `PARTNER_USER`
- **Headers:** `Authorization: Bearer <access_token>`
- **Optional Query Parameters:**
  | Parameter | Type | Matching / Validation |
  | --- | --- | --- |
  | `shipmentId` | string | Trimmed, max 100 chars; **case-insensitive partial substring match** |
  | `status` | string | Case-insensitive enum match (`CREATED`, `IN_TRANSIT`, `DELIVERED`, `CANCELLED`) |
  | `origin` | string | Trimmed, max 120 chars; case-insensitive partial substring match |
  | `destination` | string | Trimmed, max 120 chars; case-insensitive partial substring match |
  | `dateFrom` | `yyyy-MM-dd` | Inclusive lower bound on `shipmentDate` |
  | `dateTo` | `yyyy-MM-dd` | Inclusive upper bound on `shipmentDate` (must not precede `dateFrom`) |
- **Success Response (`200 OK` – `List<ShipmentResponse>`):**
  ```json
  [
    {
      "id": 10,
      "partnerId": 5,
      "uploadJobId": 101,
      "shipmentId": "SHIP001",
      "origin": "DEL",
      "destination": "BOM",
      "weight": 12.500,
      "shipmentDate": "2026-12-18",
      "status": "CREATED",
      "createdAt": "2026-12-18T10:00:30Z",
      "updatedAt": "2026-12-18T10:00:30Z"
    }
  ]
  ```
- **Error Responses:**
  - `400 Bad Request` — invalid `status`, malformed ISO date for `dateFrom`/`dateTo`, `dateFrom > dateTo`, or oversized text filter.
  - `401 Unauthorized` — unauthenticated.
  - `403 Forbidden` — `PLATFORM_ADMIN`.

---

### `GET /api/shipments/{id}`
Retrieves a single shipment by database ID, scoped to the authenticated partner.

- **Access:** `PARTNER_ADMIN`, `PARTNER_USER` (own partner shipments only)
- **Headers:** `Authorization: Bearer <access_token>`
- **Success Response (`200 OK` – `ShipmentResponse`):** Single shipment object matching the schema above.
- **Error Responses:**
  - `401 Unauthorized` — unauthenticated.
  - `403 Forbidden` — `PLATFORM_ADMIN`.
  - `404 Not Found` — shipment does not exist or belongs to another partner.

---

## 9. Dashboard Reporting Endpoint (`/api/dashboard`)

### `GET /api/dashboard/summary`
Returns live partner-scoped shipment and upload-job metrics aggregated directly in MySQL, plus up to 5 recent upload jobs ordered newest first.

- **Access:** `PARTNER_ADMIN`, `PARTNER_USER`
- **Headers:** `Authorization: Bearer <access_token>`
- **Success Response (`200 OK` – `DashboardSummaryResponse`):**
  ```json
  {
    "totalShipments": 3,
    "shipmentsByStatus": {
      "CREATED": 1,
      "IN_TRANSIT": 1,
      "DELIVERED": 1,
      "CANCELLED": 0
    },
    "totalUploadJobs": 3,
    "completedUploadJobs": 1,
    "completedWithErrorsUploadJobs": 1,
    "failedUploadJobs": 1,
    "totalRejectedRecords": 2,
    "recentUploadActivity": [
      {
        "id": 103,
        "partnerId": 5,
        "originalFilename": "latest.csv",
        "fileStatus": "COMPLETED",
        "totalRecords": 2,
        "validRecords": 2,
        "rejectedRecords": 0,
        "duplicateRecords": 0,
        "createdAt": "2026-12-18T11:00:00Z",
        "completedAt": "2026-12-18T11:00:05Z"
      }
    ]
  }
  ```
- **Error Responses:**
  - `401 Unauthorized` — unauthenticated.
  - `403 Forbidden` — `PLATFORM_ADMIN`.
