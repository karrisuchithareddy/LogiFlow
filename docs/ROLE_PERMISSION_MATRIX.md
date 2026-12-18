# LogiFlow – Role & Permission Matrix

This document reflects the roles, security rules, and tenant isolation logic implemented in `UserRole`, `SecurityConfig`, `JwtAuthenticationFilter`, `TenantAuthorizationService`, `AuthController`, `PartnerController`, `UploadController`, `ShipmentController`, and `DashboardController`.

---

## 1. User Roles (`UserRole`)

| Role | Scope | `partner_id` Requirement | Description |
| --- | --- | --- | --- |
| `PLATFORM_ADMIN` | Platform-wide | Must be `NULL` | Internal platform administrator who can onboard and view all logistics partners. |
| `PARTNER_ADMIN` | Single Partner | Required (`> 0`) | Administrative user belonging to a single logistics partner. Restricted strictly to their own partner's data. |
| `PARTNER_USER` | Single Partner | Required (`> 0`) | Standard logistics partner user. Restricted strictly to their own partner's data. |

> **Consistency Guard:** Both `LogiFlowUserDetails` and `TenantAuthorizationService` reject principals whose `partnerId` violates their role invariant (`PLATFORM_ADMIN` with a non-null `partnerId`, or a partner role with a `null`/non-positive `partnerId`).

---

## 2. Endpoint Access Matrix (Implemented)

| Endpoint | Method | Unauthenticated | `PLATFORM_ADMIN` | `PARTNER_ADMIN` | `PARTNER_USER` |
| --- | --- | --- | --- | --- | --- |
| `/api/health` | `GET` | `200 OK` | `200 OK` | `200 OK` | `200 OK` |
| `/actuator/health` | `GET` | `200 OK` | `200 OK` | `200 OK` | `200 OK` |
| `/api/auth/login` | `POST` | `200 OK` / `401` | `200 OK` / `401` | `200 OK` / `401` | `200 OK` / `401` |
| `/api/auth/me` | `GET` | `401 Unauthorized` | `200 OK` | `200 OK` | `200 OK` |
| `/api/partners` | `POST` | `401 Unauthorized` | `201 Created` | `403 Forbidden` | `403 Forbidden` |
| `/api/partners` | `GET` | `401 Unauthorized` | `200 OK` (all) | `403 Forbidden` | `403 Forbidden` |
| `/api/partners/{id}` | `GET` | `401 Unauthorized` | `200 OK` / `404` | `200 OK` (own ID) / `403` (other ID) | `200 OK` (own ID) / `403` (other ID) |
| `/api/uploads` | `POST` | `401 Unauthorized` | `403 Forbidden` | `201 Created` (own partner) | `201 Created` (own partner) |
| `/api/uploads/{uploadJobId}/parse` | `POST` | `401 Unauthorized` | `403 Forbidden` | `200 OK` (own job) / `403` (other partner) / `404` | `200 OK` (own job) / `403` (other partner) / `404` |
| `/api/uploads/{uploadJobId}/process` | `POST` | `401 Unauthorized` | `403 Forbidden` | `200 OK` (own job) / `403` (other partner) / `404` | `200 OK` (own job) / `403` (other partner) / `404` |
| `/api/uploads` | `GET` | `401 Unauthorized` | `403 Forbidden` | `200 OK` (own partner) | `200 OK` (own partner) |
| `/api/uploads/{uploadJobId}` | `GET` | `401 Unauthorized` | `403 Forbidden` | `200 OK` (own job) / `404` (missing or other partner) | `200 OK` (own job) / `404` (missing or other partner) |
| `/api/uploads/{uploadJobId}/rejections` | `GET` | `401 Unauthorized` | `403 Forbidden` | `200 OK` (own job) / `404` (missing or other partner) | `200 OK` (own job) / `404` (missing or other partner) |
| `/api/shipments` | `GET` | `401 Unauthorized` | `403 Forbidden` | `200 OK` (own partner) | `200 OK` (own partner) |
| `/api/shipments/{id}` | `GET` | `401 Unauthorized` | `403 Forbidden` | `200 OK` (own shipment) / `404` (missing or other partner) | `200 OK` (own shipment) / `404` (missing or other partner) |
| `/api/dashboard/summary` | `GET` | `401 Unauthorized` | `403 Forbidden` | `200 OK` (own partner) | `200 OK` (own partner) |
| Any other `/api/**` | `*` | `401 Unauthorized` | Requires auth & matching handler | Requires auth & matching handler | Requires auth & matching handler |

*(Note: User-management endpoints and React UI routes are planned for future stages and are not yet implemented.)*

---

## 3. Authentication & Active-User Rules

1. **Login Check (`POST /api/auth/login`):**
   - `CustomUserDetailsService` loads the user by email (`findByEmailIgnoreCase`).
   - `DaoAuthenticationProvider` verifies the password against the stored BCrypt hash (`BCryptPasswordEncoder`) and checks `isEnabled()` (`user.active == true`).
   - Unknown email, bad password, or inactive user all return `401 Unauthorized` without disclosing which condition failed.
2. **Request-Level Check (`JwtAuthenticationFilter`):**
   - Every Bearer token is verified via `JwtService.parseAndValidateToken` (HS256 signature, expiration, `sub`, `userId`, `role`, and role-consistent `partnerId`).
   - `CustomUserDetailsService.isActiveUser(userId)` verifies the user is still active in MySQL. If deactivated after token issuance, the request is rejected with `401 Unauthorized`.

---

## 4. Service-Layer Tenant Isolation (`TenantAuthorizationService`)

Security is enforced in **both** controllers (`@PreAuthorize`) and the service layer (`TenantAuthorizationService`):

- **Trusted Principal Only:** `TenantAuthorizationService.getCurrentPrincipal()` reads `LogiFlowUserDetails` exclusively from Spring Security's `SecurityContextHolder`.
- **No Client Partner-ID Spoofing:** `PartnerService` and `TenantAuthorizationService` never trust client-supplied `partnerId` fields in request bodies, query parameters, or path variables:
  - `requirePlatformAdmin()` ensures only `PLATFORM_ADMIN` can call `createPartner` and `listPartners`.
  - `requirePartnerAccess(targetPartnerId)` runs **before** database lookup in `PartnerService.getPartnerById(id)`. Partner users requesting any ID other than their own `principal.getPartnerId()` immediately receive `403 Forbidden` (preventing cross-partner ID enumeration).
  - `requirePartnerMember()` ensures only `PARTNER_ADMIN` and `PARTNER_USER` can invoke upload, shipment query, rejection reporting, and dashboard services, always returning `principal.getPartnerId()` directly from the trusted JWT principal (ignoring any client-supplied `partnerId` parameters).
  - Partner-scoped read lookups (`ShipmentRepository.findProjectedByIdAndPartnerId`, `UploadJobRepository.findSummaryByIdAndPartnerId`) filter by both resource `id` and `partnerId` in a single query, returning `404 Not Found` for both non-existent resources and cross-partner resources so callers cannot enumerate another partner's IDs.
  - `resolveAuthorizedPartnerId(requestedPartnerId)` throws `AccessDeniedException` (`403`) if a partner user supplies a mismatched `requestedPartnerId`, and otherwise always resolves to `principal.getPartnerId()`.
