# LogiFlow – System Architecture

## 1. High-Level Architecture

LogiFlow is built as a **Modular Monolith** using Java 21 and Spring Boot 3.4.3. It is a single deployable backend application with a single MySQL 8 database, organized internally into clean layered packages.

### Current Implementation Scope vs. Planned Components

- **Implemented (Stages 2–3):** Spring Web REST APIs, Spring Data JPA + Flyway (`V1__create_initial_schema.sql`), Spring Security stateless JWT authentication (`JwtService`, `JwtAuthenticationFilter`, `CustomUserDetailsService`), BCrypt password hashing (`PasswordConfig`), environment-based `PLATFORM_ADMIN` bootstrap, partner management (`PartnerController`, `PartnerService`), service-layer tenant isolation (`TenantAuthorizationService`), health endpoints, and `@RestControllerAdvice` global error handling.
- **Planned (Stages 4–8, Not Yet Implemented):** CSV upload and parsing (Spring Batch + Apache Commons CSV), optional AWS S3 private file storage, shipment validation & duplicate detection pipeline, reporting APIs, Swagger/OpenAPI, and the React + TypeScript frontend.

### Architecture Diagram

```mermaid
flowchart LR
    Client["API Client / Future React UI"]
    SEC["Spring Security Filter Chain + JwtAuthenticationFilter"]
    CTRL["Controllers (HealthController, AuthController, PartnerController)"]
    SVC["Services (AuthService, PartnerService, TenantAuthorizationService, Bootstrap)"]
    REPO["Spring Data JPA Repositories"]
    DB[("MySQL 8 Database (Flyway V1)")]

    Client -->|"HTTP REST JSON + Bearer JWT"| SEC
    SEC --> CTRL
    CTRL --> SVC
    SVC --> REPO
    REPO -->|"JPA / Hibernate validate"| DB

    subgraph Planned["Planned in Stages 4–7 (Not Yet Implemented)"]
        S3[("Optional AWS S3 Private Bucket")]
        BATCH["Spring Batch + Apache Commons CSV"]
        FE["React + TypeScript + Vite Frontend"]
    end
```

---

## 2. Backend Package & Layered Architecture

Inside `D:\LogiFlow\backend\src\main\java\com\logiflow`, responsibilities are separated across clear packages:

- **`config`:**
  - `SecurityConfig` — stateless `SecurityFilterChain`, `DaoAuthenticationProvider`, `AuthenticationManager`, `@EnableMethodSecurity`.
  - `PasswordConfig` — `BCryptPasswordEncoder` bean.
  - `TimeConfig` — UTC `Clock` bean.
  - `JwtProperties`, `BootstrapAdminProperties`, `PlatformAdminBootstrapRunner`.
- **`controller`:**
  - `HealthController` (`GET /api/health`)
  - `AuthController` (`POST /api/auth/login`, `GET /api/auth/me`)
  - `PartnerController` (`POST /api/partners`, `GET /api/partners`, `GET /api/partners/{id}`)
- **`dto`:** Java records for validated request payloads and safe responses (`LoginRequest`, `LoginResponse`, `AuthenticatedUserResponse`, `CreatePartnerRequest`, `PartnerResponse`, `HealthResponse`, `ApiErrorResponse`, `FieldValidationError`).
- **`service`:** Business logic and transactional orchestration (`AuthService`, `PartnerService`, `PartnerCodeGenerator`, `PlatformAdminBootstrapService`, `HealthService`).
- **`security`:** Authentication and tenant isolation (`JwtService`, `JwtClaims`, `InvalidJwtException`, `LogiFlowUserDetails`, `CustomUserDetailsService`, `JwtAuthenticationFilter`, `TenantAuthorizationService`, `RestAuthenticationEntryPoint`, `RestAccessDeniedHandler`).
- **`entity`:** JPA entities and enums mapped to the 6 Flyway V1 tables (`Partner`, `User`, `UploadJob`, `Shipment`, `ValidationError`, `ProcessingLog`, `UserRole`, `FileStatus`, `ShipmentStatus`, `LogLevel`).
- **`repository`:** Spring Data JPA interfaces (`PartnerRepository`, `UserRepository`, `UploadJobRepository`, `ShipmentRepository`, `ValidationErrorRepository`, `ProcessingLogRepository`).
- **`exception`:** `GlobalExceptionHandler` (`@RestControllerAdvice`), `ResourceNotFoundException`, `DuplicateResourceException`.

---

## 3. Authentication & Authorization Flow (Implemented)

### A. Initial `PLATFORM_ADMIN` Bootstrap
- At startup, `PlatformAdminBootstrapRunner` invokes `PlatformAdminBootstrapService.bootstrapIfConfigured()`.
- Reads `BOOTSTRAP_ADMIN_EMAIL`, `BOOTSTRAP_ADMIN_PASSWORD`, and optional `BOOTSTRAP_ADMIN_NAME` (`application.yml` -> `app.bootstrap.admin`).
- If both email and password are unset, bootstrap skips cleanly. If only one is set or invalid, startup fails fast without logging secrets.
- If a `PLATFORM_ADMIN` already exists (`existsByRole(UserRole.PLATFORM_ADMIN)`), bootstrap skips without overwriting or duplicating the administrator.
- When creating the initial admin, passwords are hashed via `BCryptPasswordEncoder`, `role` is `PLATFORM_ADMIN`, and `partner` is `null`.

### B. Login (`POST /api/auth/login`)
1. `LoginRequest` validates non-blank email/password (`LoginRequest.toString()` masks password).
2. `AuthService` delegates to Spring Security's `AuthenticationManager` (`DaoAuthenticationProvider`).
3. `CustomUserDetailsService` loads the user via `UserRepository.findByEmailIgnoreCase` (eagerly fetching `partner`) and constructs `LogiFlowUserDetails`.
4. `DaoAuthenticationProvider` verifies the BCrypt password and confirms `isEnabled()` (`active == true`). Unknown emails, wrong passwords, and inactive accounts all fail with `401 Unauthorized`.
5. `JwtService` issues an HS256 JWT signed with `JWT_SECRET` (validated at startup to be **>= 32 bytes**) containing `sub` (email), `userId`, `role`, `partnerId` (present only for partner roles), `iat`, and `exp` (`JWT_EXPIRATION_MS`, default `3600000` ms).

### C. Protected Requests (`JwtAuthenticationFilter` + `SecurityConfig`)
1. `SecurityConfig` configures `SessionCreationPolicy.STATELESS`, disables CSRF, HTTP Basic, and form login, permits `POST /api/auth/login`, `GET /api/health`, and `GET /actuator/health`, and requires authentication for all other endpoints (preventing filter-chain conflicts with Actuator `ManagementWebSecurityAutoConfiguration`).
2. `JwtAuthenticationFilter` reads `Authorization: Bearer <token>`.
3. `JwtService.parseAndValidateToken` verifies the HS256 signature, expiration against UTC `Clock`, required claims (`sub`, `iat`, `exp`, `userId`, `role`), and role/partner consistency.
4. `CustomUserDetailsService.isActiveUser(claims.userId())` confirms the user is still active in MySQL (`existsByIdAndActiveTrue`).
5. `SecurityContextHolder` is populated with `LogiFlowUserDetails` derived from the verified JWT claims.
6. Invalid/expired/missing tokens or inactive users receive `401 Unauthorized` (`RestAuthenticationEntryPoint`); insufficient permissions receive `403 Forbidden` (`RestAccessDeniedHandler` or `GlobalExceptionHandler`).

---

## 4. Service-Layer Tenant Isolation (Implemented)

Partner isolation is enforced in **both** controller `@PreAuthorize` guards and the service layer via `TenantAuthorizationService`:

- **Trusted Principal Only:** `TenantAuthorizationService.getCurrentPrincipal()` reads `LogiFlowUserDetails` exclusively from `SecurityContextHolder`. It verifies active status and role/partner consistency (`PLATFORM_ADMIN` has `partnerId == null`; `PARTNER_ADMIN` and `PARTNER_USER` have a non-null positive `partnerId`).
- **Spoofing Prevention:** Client-supplied `partnerId` or `partnerCode` values in request bodies, query strings, or URLs can never override the authenticated user's partner:
  - `PartnerService.createPartner` and `PartnerService.listPartners` call `requirePlatformAdmin()` inside the service method, and `partnerCode` is generated server-side by `PartnerCodeGenerator`.
  - `PartnerService.getPartnerById(id)` calls `requirePartnerAccess(id)` **before** querying `PartnerRepository.findById(id)`. Partner users requesting any ID other than their own `partnerId` receive `403 Forbidden` without probing whether another partner exists.
  - `TenantAuthorizationService.resolveAuthorizedPartnerId(requestedPartnerId)` is ready for upcoming shipment and upload APIs so partner users cannot spoof another partner ID in request payloads.

---

## 5. Database Responsibility (MySQL 8 & Flyway)

MySQL 8 is the source of truth for structured state:
- **Flyway** owns schema creation and versioning (`V1__create_initial_schema.sql`).
- **Hibernate** validates entities against the database (`spring.jpa.hibernate.ddl-auto=validate`) using UTC (`hibernate.jdbc.time_zone=UTC`).
- The 6 existing tables (`partners`, `users`, `upload_jobs`, `shipments`, `validation_errors`, `processing_logs`) enforce foreign keys and per-partner shipment uniqueness (`UNIQUE (partner_id, shipment_id)`).

---

## 6. Error Handling Approach

Handled centrally via `GlobalExceptionHandler` (`@RestControllerAdvice`) and Spring Security `RestAuthenticationEntryPoint` / `RestAccessDeniedHandler`, returning standardized `ApiErrorResponse` JSON:
- `400 Bad Request` — DTO Bean Validation (`fieldErrors`), constraint violations, malformed JSON/parameters.
- `401 Unauthorized` — missing/invalid/expired JWT, bad login credentials, or inactive account.
- `403 Forbidden` — role restriction or cross-partner tenant violation.
- `404 Not Found` — missing resource (`ResourceNotFoundException`) or unknown route (`NoResourceFoundException`).
- `409 Conflict` — duplicate resource (`DuplicateResourceException`, e.g., duplicate `partner_code`).
- `500 Internal Server Error` — logs error server-side and returns a generic message without leaking stack traces, passwords, tokens, or SQL details.

---

## 7. Planned Pipeline Architecture (Stages 4–7, Not Yet Implemented)

In upcoming stages, LogiFlow will add:
1. **CSV Upload & Optional AWS S3 Storage (Stage 4):** Multipart CSV upload endpoints creating `upload_jobs` records and optionally archiving raw files privately in AWS S3 (credentials via environment variables/IAM, never hardcoded).
2. **Batch Processing & Validation (Stage 5):** Streaming CSV parsing with Apache Commons CSV inside Spring Batch chunks, validating shipment fields, preventing per-partner duplicates (`(partner_id, shipment_id)`), writing valid rows to `shipments`, and writing rejected rows to `validation_errors` and `processing_logs`.
3. **Reporting APIs & React Dashboard (Stages 6–7):** Query APIs for jobs, shipments, errors, and logs, Swagger/OpenAPI docs, and the React + TypeScript + Vite + Tailwind UI.
