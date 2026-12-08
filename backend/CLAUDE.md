# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Stack

Spring Boot 4.1.1 · Java 21 · PostgreSQL · Flyway (V1–V65) · JWT (JJWT 0.12.3) · springdoc-openapi 3.1.1 · Maven · logstash-logback-encoder 8.0

## Package root

`com.uitmerch.backend`

## Exception handling

All exception classes live in `common/exception/`. Read them before writing service code.

| Class | HTTP | When to use |
|---|---|---|
| `ResourceNotFoundException` | 404 | Entity not found by ID |
| `ConflictException` | 409 | Duplicate resource or violated business rule |
| `ForbiddenException` | 403 | Authenticated but not permitted |
| `AuthenticationException` | 401 | Bad credentials / invalid token |
| `ValidationException` | 400 | Semantic validation failure |
| `InvalidOtpException` | 400 | Wrong or expired OTP |
| `UnverifiedEmailException` | 403 | Email not verified yet |
| `UserAlreadyExistsException` | 409 | Registration with existing email |
| `StorageException` | 500 | File upload/delete failure |

All extend `AppException(message, httpStatus, errorCode)`. Add a new class only if none of the above fits semantically — new classes must be handled in `GlobalExceptionHandler`.

Throw only from Service — never from Controller.

## Response shape

Every response uses `BaseResponse<T>`:

```json
{
  "success": true,
  "message": "Human-readable string",
  "data": {},
  "meta": { "page": 0, "size": 10, "total": 100 },
  "traceId": "uuid"
}
```

- `meta` is `null` for non-paginated responses.
- `traceId` comes from `TraceIdInterceptor` (MDC) — never pass manually.
- Use the static factory methods: `BaseResponse.success(message, data)` / `BaseResponse.success(message, data, meta)` / `BaseResponse.error(message)`.

## HTTP status semantics

| Status | When |
|---|---|
| 200 OK | Successful GET, PATCH |
| 201 Created | Successful POST that creates a resource |
| 204 No Content | Successful DELETE |
| 400 Bad Request | Validation failure, malformed request |
| 401 Unauthorized | Missing or invalid JWT |
| 403 Forbidden | Authenticated but not allowed |
| 404 Not Found | Resource does not exist |
| 409 Conflict | Duplicate resource, business rule violation |
| 422 Unprocessable | Semantically invalid (e.g. insufficient stock) |

`@Valid` failures return field-level errors in `data`:

```json
{ "success": false, "message": "Validation failed", "data": { "email": "Email must be valid" } }
```

## Conventions

- Zero business logic in Controller.
- `@PreAuthorize("hasRole('...')")` at method level — not in `SecurityConfig`.
- UUID PK with `@UuidGenerator`.
- `@Enumerated(EnumType.STRING)` for all enums. Shared enums live in `common/model/`.
- `@CreationTimestamp` / `@UpdateTimestamp` for audit fields.
- No bidirectional JPA relationships.
- All endpoints prefixed `/api/v1/`.
- Paginated endpoints accept `?page=0&size=10&sort=createdAt,desc`. Return `PaginationMeta.from(page)` in the `meta` field.
- Controllers read `userId`/`email`/`role` from `@RequestAttribute` — set by `JwtAuthenticationFilter`.
- `@Valid` is required on every `@RequestBody` parameter — bean validation constraints are silently skipped without it.

## Module structure (per domain)

```
entity/ → repository/ → dto/ → service/ → controller/
```

## Swagger

Tag groups (order defined in `common/config/OpenApiConfig.java`):

**Admin → Auth → Public → Organizer → Customer**

Every controller must have `@Tag`, `@Operation`, `@ApiResponse` on every endpoint, and `@SecurityRequirement(name = "bearerAuth")` on protected controllers. The tag `name` must exactly match one of the five groups above so the endpoint appears in the right Swagger section.

Swagger is disabled in production by default (`springdoc.swagger-ui.enabled: ${SWAGGER_ENABLED:false}`). The security rule in `SecurityConfig` mirrors this flag — swagger paths are only opened when `SWAGGER_ENABLED=true`.

## Profiles

- **`local`** — H2 in-memory, Flyway disabled, Hibernate `create-drop`, log-only mail and placeholder storage. Optional `.env.local`; OTP/seed explicitly opt-in.
- **`docker`** — PostgreSQL + pgvector and Mailpit from Compose; mock AI/storage, no real credentials needed.
- **`production`** — PostgreSQL + Supabase Storage + SMTP; runtime secrets only. No default profile or dotenv fallback.
- Automated tests are separate; profiles, test commands and production requirements are summarized in the [Quick Start](README.md#quick-start).

## Security

### JWT tokens

- Access and refresh tokens are distinguished by a `type` claim (`"access"` / `"refresh"`).
- `JwtTokenProvider.validateAsRefreshToken()` checks both signature and type — use it in any flow that accepts a refresh token.
- The JWT secret must be ≥ 32 characters. A `@PostConstruct` in `JwtTokenProvider` throws `IllegalStateException` at startup if it is too short.
- Blacklisted tokens are stored in the `invalidated_tokens` table (SHA-256 hash, `expires_at`). `TokenBlacklistService` caches them in memory and pre-loads from DB at startup so logout state survives restarts.

### Rate limiting

`RateLimiterService` implements a per-key sliding-window counter (`ConcurrentHashMap<String, Deque<Instant>>`). Apply it at the Controller level using `IpUtil.extractClientIp(HttpServletRequest)` as the key suffix. Only trust `X-Forwarded-For` when `APP_TRUSTED_PROXY_IPS` is configured and the connecting IP is in the list.

Current limits: login 10/15 min · guest checkout 20/hr · register, resend-OTP and forgot-password 5/hr **per client IP and, separately, per mailbox** (`register:ip|email`, `otp-resend:ip|email`, `forgot-password:ip|email`; both register endpoints share one bucket) · OTP submission 10/15 min per mailbox and 30/15 min per IP. Mailbox keys always come from `EmailNormalizer.rateLimitKey` (SHA-256 of the canonical email).

### Registration

- One path: `AuthService.register(request, role)`; `POST /auth/register` (CUSTOMER) and the deprecated `POST /auth/register/organizer` (ORGANIZER, `Deprecation` header, counter `uitmerch.deprecated.endpoint`) both answer **202** with the same message and `data.registrationId` whatever the state of the email: new account, unverified active CUSTOMER/ORGANIZER account (overwritten: password, name, phone, address, role, new `registration_id`, `auth_version` + 1, new OTP) or anything else (verified, deactivated, ADMIN: untouched, its owner gets `sendRegistrationAttemptNotice`, the caller gets a random id that matches nothing). The password is hashed once before the branch is known. Never add a 409 or a different shape for an existing email: that is an enumeration oracle.
- `users.registration_id` ties the OTP to the registration that created it. `verify-email` and `resend-otp` take an optional `registrationId`: a value that does not match is the generic "Invalid email or OTP code" and **does not count as an OTP attempt** (otherwise wrong ids could lock a victim's code); resend with a wrong id is a silent no-op. Verifying clears the id. `login` of an unverified account answers 403 with `data.registrationId` only after the password was correct (accounts from before V60 get their id there).
- Requests without a `registrationId` are the legacy path: allowed while `app.auth.accept-legacy-verify` is true (default), counted by `uitmerch.auth.legacy_verify` and `uitmerch.auth.legacy_resend`; the flag goes off in P6 once both stay at 0 for 7 days.

### Emails and passwords

- Every email lookup, uniqueness check, OTP flow and rate-limit key goes through `common/util/EmailNormalizer` (trim + `toLowerCase(Locale.ROOT)`). `users.email` is stored lower-case and `uq_users_email_lower` (V51) is unique.
- Passwords are validated by `@StrongPassword` (8–128 characters, upper + lower + digit) as bean validation, so a weak password is a field-level 400 before any account lookup. Do not re-add service-level password checks.

### Organizations

- Only an `ACTIVE` organization is visible to the public or can sell; every other `organization_status` (`PENDING`, `INACTIVE` (legacy), `REJECTED`, `SUSPENDED`, `ARCHIVED`) hides it. Code must compare against `ACTIVE`, never enumerate the hidden values. `OrganizationNotActiveInvariantFeatureTest` enforces this for every enum value.
- `Organization.status`, `statusReason` and `statusChangedAt` change only through `Organization.changeStatus(...)`, which returns the `OrganizationStatusHistory` row to save in the SAME transaction (history is append-only). The transition table lives in `OrganizationStatus.canMoveTo`: `PENDING→{ACTIVE,REJECTED}`, `REJECTED→{PENDING,ARCHIVED}`, `ACTIVE→{SUSPENDED}`, `SUSPENDED→{ACTIVE,ARCHIVED}`, `ARCHIVED` and the legacy `INACTIVE` are terminal; a wrong pair is a 409, a missing reason on reject/suspend/archive is a 400 (validation runs first). Use the action methods (`approve`, `reject`, `suspend`, `reactivate`, `resubmit`, `archive`); endpoints are `POST /admin/organizations/{id}/{approve|reject|suspend|reactivate|archive}`, `POST /organizations/{id}/resubmit` and `GET /admin/organizations/{id}/status-history`. Every action locks the organization row (`findLockedById`) and evicts `popular-merch`. ARCHIVED needs `REJECTED`, or `SUSPENDED` for `app.organization.archive-min-suspended-minutes` (default 10), and no order that is not terminal. Suspending does not touch merch; visibility comes only from `organizations.status`. `PATCH /admin/organizations/{id}/status` is a deprecated adapter (4 pairs, default Vietnamese reasons, source `LEGACY_API`, `Deprecation` header, counter `uitmerch.deprecated.endpoint`). Deactivating an owner suspends their ACTIVE organizations in the same transaction (source `SYSTEM`, audit action `ORGANIZATION_SUSPENDED_OWNER_DEACTIVATED`); reactivating the user does not undo it.
- `Organization` has `@Version`: a lost-update race surfaces as HTTP 409 (`GlobalExceptionHandler`). Keep load-modify-save inside one transaction; fixtures must reload an entity before changing it again.
- `organization_members` (V56) holds one `OWNER` row per organization, equal to `organizations.owner_id`; write both in the same transaction (`OrganizationService.createOrganization`, `DevDataInitializer`, test fixtures via `BackendFeatureTest.ownedOrganization`). `OrgAccess` (`organization/access`) is the gate: `require(userId, orgId, permission)` and `requireMember(userId, orgId)`; 404 for a non-member (also ADMIN and unknown ids), 403 for a member without the permission; the membership is cached per HTTP request. Every organizer route uses it (analytics, campaign, pickup, order history, merch, event, order and pickup schedules, profile edit/resubmit, uploads, `GET /organizations/mine` with `myRole`). Write paths on the organization itself use the gate only for the permission, then reload the row with `findLockedById` (the gate hands out a detached snapshot). `owner_id` is still written (dual write) and used by the P1b ban rule until P5. Order notices go to every member with `ORDER_MANAGE`; the cancel email goes to the OWNER only. The invariant `owner_id` = OWNER member is tested in `OrganizationMembershipFeatureTest`.
- Organization names: `NameNormalizer` (`common/util`) is the single definition of "the same name" (no diacritics, `đ`=`d`, case and whitespace ignored). One ACTIVE or SUSPENDED organization per normalized name; PENDING, REJECTED and ARCHIVED hold no name. Create, resubmit and rename to a taken name are 409 (`OrganizationService.requireNameFree`); approve/reactivate map only the named unique index (`OrganizationConstraints`) to 409. `slug` comes from `SlugGenerator` (`-2`, `-3` on collisions across all statuses), is stored only and is not changed by a rename. `name_normalized` is kept by `Organization` (`@PrePersist/@PreUpdate`); fixtures need unique names.
- Quota (`OrganizationQuota`): per user at most 5 owned organizations in PENDING/ACTIVE/SUSPENDED, 1 PENDING, and 5 submissions (create or resubmit) per rolling 24 h, counted from `organization_status_history`; a refusal is a 409 (limits in `app.organization.quota.*`), existing organizations are never touched. A submission first locks the user row (`UserRepository.findLockedById`), then any organization row; keep that order.
- `OrganizationResponse` is the PUBLIC shape and must never carry `statusReason`, `contactEmail` or `evidenceUrls`; owners and admins get `OrganizationManageResponse` (it also has `type`).
- `POST /organizations` is `isAuthenticated() and !hasRole('ADMIN')`: a CUSTOMER or ORGANIZER creates, an ADMIN gets 403; the caller becomes OWNER whatever the stored role (the organizer screens follow `/organizations/mine`, not the role). Body: `name`, `description`, optional `type` (`OrganizationType`, default `OTHER`; `OFFICIAL_STORE` is a field error on `type` for users, enforced by `@UserAssignableType`), optional `contactEmail` (default the account email), optional `evidenceUrls` (at most 5 https links of at most 500 characters, duplicates dropped). A body with none of the three is the deprecated shape: it works, answers `Deprecation: true` and counts `uitmerch.deprecated.endpoint`. The owner may edit `type`, `contactEmail` and `evidenceUrls` through `PATCH /organizations/{id}` but cannot move an `OFFICIAL_STORE` away (403); only an admin assigns it, at `approve` (optional body `{type}`) or with `PATCH /admin/organizations/{id}/type`, both written to `admin_audit_log` as `ORGANIZATION_TYPE_CHANGED` (before and after).
- Cart and wishlist only accept/return merch that `MerchItemRepository.findPublicByIds` returns (PUBLISHED and organization ACTIVE). A cart line that stops being public stays stored with `available=false` and is left out of the total.
- Whether a shop can sell is decided by `organizations.status` alone, never by the owner's login account. `CheckoutSecurityService.availableProducts` uses `MerchItemRepository.findPublicByIds`, the same definition as the public catalog and the cart, so what is shown is what can be bought. V46 disables seed accounts that still carry the public seed password (`UIT@2025`); those accounts must stay unable to sign in while their organizations keep selling (`CheckoutSecurityFeatureTest` covers both). Do not add `users.is_active`/`is_verified` conditions to checkout; to stop a banned organizer's shop from selling, suspend the organization (planned for P1b, see `docs/refactor/organizer-flow.md`).

### Administrators

- `AdminUserService` forbids self role change and self deactivation (403) and refuses to demote or deactivate the last active admin (409). Every admin-changing operation first locks all active admins in id order (`UserRepository#lockActiveAdmins`), then the target row.
- Role and activation changes, and the bootstrap promotion, are appended to `admin_audit_log` (V52) by `AdminAuditService` in the same transaction; a failed audit insert rolls the change back. The log has no update/delete path.
- `APP_BOOTSTRAP_ADMIN_EMAIL` (`app.bootstrap.admin-email`) promotes that verified account to ADMIN at startup **only while no active administrator exists**. Remove it after first use; the address is never logged.

### Dev endpoint

`/api/v1/dev/**` is only opened in `SecurityConfig` when the `local` or `docker` profile is active (`Environment.acceptsProfiles`). `DevOtpController` itself is also `@Profile("local | docker | test")`.

## Schema migrations

Flyway runs on startup (production/docker profiles). Migration files: `src/main/resources/db/migration/VN__description.sql`.

Never edit existing migration files. Always add a new `VN+1__description.sql` for schema changes.

Current highest: **V65**: V63 adds the six `ORG_*` notification types, V64 `background_jobs` (`ORG_NOTICE` kind, `dedupe_key` unique index, `last_error`), V65 `notifications.status_history_id` with `UNIQUE (status_history_id, user_id)`; all additive. V62 is `organization_uploads`. V61 is (`organizations.type varchar(30) NOT NULL DEFAULT 'OTHER'`, `contact_email`, `evidence_urls jsonb`, additive). V60 is `users.registration_id uuid NULL`. V57 adds `organizations.slug` and `name_normalized`; **V58 is the first Java migration** (`src/main/java/db/migration`, plain JDBC only, constant `getChecksum()`; it backfills with `NameNormalizer`/`SlugGenerator` and aborts when two ACTIVE/SUSPENDED organizations share a normalized name; never edit it, a changed normalizer needs a new backfill migration); V59 makes both NOT NULL, adds `uq_organizations_slug` and `uq_organizations_name_normalized_live` (ACTIVE/SUSPENDED only) and a fallback trigger for older images. `scripts/FlywayMaintenance.java` reads `classpath:db/migration` (it needs `target/classes`). V56 (`organization_members`: native enum `organization_member_role`, one OWNER row per organization copied from `owner_id`; organization creation writes both in one transaction and nothing reads the table yet). V55 (moves every legacy `INACTIVE` organization to `SUSPENDED` when it has any order or merch, otherwise `REJECTED`; idempotent; runbook SQL in `src/main/resources/db/runbooks/`). V54 is `organization_status_history` (V53 adds the `REJECTED`/`SUSPENDED`/`ARCHIVED` organization statuses). V52 is `admin_audit_log`. V51 normalizes `users.email` to lower-case and adds `uq_users_email_lower`; it aborts and lists the colliding addresses if two accounts differ only by case/whitespace.

| Migration | Contents |
|---|---|
| V25 | Rename `order_status` enum values: `READY_FOR_PICKUP → READY`, `SUCCESS → COMPLETED` |
| V26 | Add cancel fields to `orders`: `cancelled_by`, `cancel_reason`, `cancel_reason_note`, `cancelled_at` |
| V27 | `pickup_schedules` table + FK from `orders.pickup_schedule_id` |
| V28 | `notifications` table + `notification_type` PostgreSQL enum for in-app notifications |
| V29 | `merch_embeddings` table + `vector` extension (AI visual search) |
| V30 | Add `ORDER_PLACED` to `notification_type` enum |
| V31 | Add `NEW_ORDER` to `notification_type` enum (organizer notifications) |

## Storage

`StorageService` interface — two implementations selected by `@Profile`:

- `DevStorageService` — returns a fake URL, no-op delete. Active on `local` and `docker`.
- `SupabaseStorageServiceImpl` — S3-compatible Supabase Storage. Active on production.

Organization image uploads (`POST /uploads/organizations/{id}/{logo|cover|merch|events}`) go through `OrganizationUploadLedger`: a slot is reserved in `organization_uploads` under the organization row lock BEFORE the storage call, confirmed with the URL after it, released if storage fails; a reservation older than 10 minutes stops counting. An organization that is not ACTIVE may hold at most `app.storage.pending-org.max-files` (10) files and `max-total-bytes` (20 MB) in total across all kinds (409), an ARCHIVED one none (409); an ACTIVE one is only recorded (plus the 20 per hour rate limit). Deleting an image gives no quota back. Never persist images as Base64 or BLOB in the database. Maximum 10 images per merch item (`@Size(max=10)` on `imageUrls`). Each URL must be a valid HTTP/HTTPS URL (`@URL` constraint).

## Email

Mail never leaves the request thread. `OutboxEmailService` (`background/`, `@Primary`) implements `EmailService` by queueing an `EMAIL` row in `background_jobs` (template name plus arguments, in the caller's transaction); `BackgroundJobDispatcher` claims the job and calls the real transport (`@Qualifier("mailTransport")`: `JavaMailEmailService` over SMTP, `DevEmailService` log-only on local/test; Docker uses SMTP through Mailpit). So an email is queued only if the change that caused it commits, a failed send is retried (5 attempts, growing pause) and never fails the caller. The transport methods are not `@Async` any more.

`EmailService` methods: `sendAnnouncement`, `sendOtp`, `sendPasswordReset`, `sendRegistrationAttemptNotice`, `sendOrderPlacedConfirmation`, `sendOrderStatusUpdate`, `sendPickupScheduleNotification`, `sendOrderCancelledNotification`, `sendOrganizationStatusUpdate`. A new method needs: the interface, `OutboxEmailService`, `DevEmailService`, `JavaMailEmailService` and a `case` in `BackgroundJobDispatcher.sendMail`. OTP, reset and pickup-receipt mails older than 15 minutes are dropped instead of sent.

### Background jobs (`background_jobs`)

- Kinds: `EMAIL`, `EMBEDDING`, `ANNOUNCEMENT`, `ORG_NOTICE`. States `PENDING` → `PROCESSING` → `DONE` or, after 5 failed attempts, `DEAD` (the payload is cleared).
- `dedupe_key` (unique when set): use `BackgroundJobService.enqueueEmailOnce(key, template, recipient, args...)` for anything that can run twice; a second call with the same key adds nothing.
- `last_error` holds the class name of the last exception only, never its message (it may carry an address or a credential).
- `BackgroundJobClaimService.cleanup()` runs hourly and once at startup (the instance may be asleep at any fixed hour): DEAD jobs are removed after `app.delivery.dead-retention-days` (14), DONE jobs after 30 days. `created_at` is a `LocalDateTime`: pass `LocalDateTime` cutoffs, an `Instant` makes the query throw.
- `ORG_NOTICE` (payload = an `organization_status_history` id, key `ORG_NOTICE:<id>`) is queued by `OrganizationService.createOrganization/resubmit` and `AdminOrgService` (every action, the deprecated adapter and the owner-ban suspension) **in the same transaction as the status change**. `OrganizationNoticeService.deliver(historyId)` writes the in-app notices (unique per `(status_history_id, user_id)`) and queues one `ORG_STATUS` mail per recipient under the key `ORG_NOTICE:<history>:<user>`, so a retry never duplicates either. Submit/resubmit: in-app to every active ADMIN, confirmation mail to the submitter, no mail to admins. Approve, reject, suspend, reactivate, archive: in-app to the OWNER and MANAGERs, mail to the OWNER only; deactivated accounts get nothing.

### Email call sites in `OrderService`

| Trigger | Method called | Recipient |
|---|---|---|
| Customer or organizer places order | `sendOrderPlacedConfirmation` | Customer |
| Organizer confirms / marks ready / completes order | `sendOrderStatusUpdate` | Customer |
| Organizer creates pickup schedule | `sendPickupScheduleNotification` | Customer |
| Customer cancels order | `sendOrderCancelledNotification` | Customer + org owner |
| Organizer cancels order | `sendOrderCancelledNotification` | Customer |

`sendOrderStatusUpdate` is **not** called for `CANCELLED` status — `sendOrderCancelledNotification` covers that case and is richer.

## Caching

`@EnableCaching` is on the cache configuration of the active profile. Caches: `users-by-id` (`UserSecurityContext`, 60 s, security hot path), `category-responses` (`List<CategoryResponse>`, 300 s) and `popular-merch` (`List<MerchResponse>`, 60 s).

| Profile | Manager | Notes |
|---|---|---|
| `local`, tests | `CacheConfig`: Caffeine, 60 s, in-process | |
| `docker`, `production` | `RedisCacheConfig`: Redis | see rules below |

Rules for the Redis caches (`RedisCacheConfig`):
- **Each cache has one fixed value type** (`JacksonJsonRedisSerializer` with a `JavaType`, Jackson 3). Do not re-enable Jackson default typing: it stores final classes and records without a type id, so they cannot be read back. A new cache must be declared in `RedisCacheConfig`; undeclared cache names are refused.
- **Cache DTOs/records, never JPA entities**, and never put two different value types under one cache name.
- Keys are prefixed `uitmerch:v2:`. If the stored format of any cache changes incompatibly, bump the prefix (`v3`) so old entries are never read.
- Writes are immediate (`immediateWrites`); Spring Data Redis 4 defaults to asynchronous puts, which makes a read right after a put miss and hides write errors from the error handler.
- `LenientCacheErrorHandler`: a cache that cannot be read or reached is a miss, never a failed request. Evict failures are logged at ERROR (the entry may stay stale until its TTL).
- Everything runs behind `TransactionAwareCacheManagerProxy`: puts and evictions inside a transaction apply only after it commits.
- `RedisCacheTypesIntegrationTest` runs these caches against a real Redis (Testcontainers, needs Docker). Extend it when you add a cache.

| Cache | Eviction |
|---|---|
| `users-by-id` | `UserCacheService.evict` on role/activation/password changes |
| `category-responses` | `@CacheEvict` on every `CategoryRepository` write method |
| `popular-merch` | `@CacheEvict` on `MerchService.createMerch`/`updateMerch` and `AdminOrgService.updateOrganizationStatus` |

`getPopularMerch` caps candidates at 500 most-recent published items to avoid a full-table scan on large catalogs.

## @Modifying queries

All `@Modifying` JPQL queries in `MerchItemRepository` use `clearAutomatically = true`. Without this, Hibernate's L1 (first-level) cache returns stale entity state after a bulk UPDATE — `findById` would return the pre-update value within the same transaction. Always add `clearAutomatically = true` to any new `@Modifying` query that updates entity state.

## Order stock deduction

Stock is deducted with an atomic SQL update:

```sql
UPDATE merch_items SET stock = stock - :qty WHERE id = :id AND stock >= :qty
```

This returns 1 on success or 0 if stock was already insufficient (concurrent order won the race). `OrderService` checks the return value and throws `ValidationException` on 0. Never read stock then write it in two steps — this creates a race condition.

When an order is cancelled (`PENDING → CANCELLED` or `CONFIRMED → CANCELLED`), `restoreStock` is called for each order item.

## Logging

Production logging uses `LogstashEncoder` (logstash-logback-encoder 8.0) outputting JSON to stdout. Every log line includes `traceId` from MDC (set by `TraceIdInterceptor`). `RequestLoggingInterceptor` logs `METHOD URI → STATUS (Xms) [traceId]` for every `/api/**` request.

Local/docker profiles use human-readable console output; production uses JSON.

## Validation constraints on DTOs

All request DTOs must have:
- `@NotBlank` / `@NotNull` on required fields
- `@Size(max=N)` on all string fields (prevents unbounded DB writes)
- `@URL` on any URL field
- Container-element constraints are supported: `List<@URL String> imageUrls`

The controller method must have `@Valid` on `@RequestBody` or constraints are silently ignored.

## Notifications

### NotificationService

Two write paths exist — choose carefully:

| Method | DB write | SSE push | When to use |
|---|---|---|---|
| `push(userId, title, message, type, relatedOrderId)` | ✓ | ✓ (after TX commit) | Customer notifications where SSE and DB must stay in sync |
| `saveOnly(userId, title, message, type, relatedOrderId)` | ✓ | ✗ | Organizer notifications — caller (`notifyOrganizer`) manages SSE separately with a richer payload |

Both methods are `@Transactional`. `push` defers the SSE send until after the outer transaction commits via `TransactionSynchronizationManager`.

### SseEmitterManager

Stores per-user `CopyOnWriteArrayList<SseEmitter>` in a `ConcurrentHashMap`.

- **`add(userId)`** — creates emitter (30-min timeout), registers cleanup on completion/timeout/error, sends initial `connect` event.
- **`send(userId, data)`** — if called inside a `@Transactional`, defers the actual push to `afterCommit`; otherwise sends immediately.
- **`sendHeartbeat()`** — `@Scheduled(fixedDelay = 25_000)` sends an SSE comment to every connected client every 25 seconds. Prevents reverse proxies and load balancers (AWS ALB default: 60 s idle timeout) from closing idle connections.

> **Production Nginx:** SSE location blocks must include `proxy_buffering off; proxy_cache off; proxy_http_version 1.1; proxy_set_header Connection ''; chunked_transfer_encoding on;` — without these, Nginx buffers events and real-time delivery is broken.

> **Multi-instance deployments:** `SseEmitterManager` is in-memory. Events fired by instance A will not reach browsers connected to instance B. Use sticky sessions or replace with a pub/sub broker (Redis Pub/Sub, etc.) if scaling horizontally.

### notification_type enum

Stored in PostgreSQL as a native `ENUM` type. Adding a new value requires a migration — never rely on Hibernate's `EnumType.STRING` DDL auto-update.

Current values: `NEW_ORDER` · `ORDER_PLACED` · `ORDER_CONFIRMED` · `ORDER_READY` · `ORDER_COMPLETED` · `ORDER_CANCELLED` · `PICKUP_SCHEDULED` · `MERCH_RESTOCKED` · `MERCH_PUBLISHED` · `EVENT_PUBLISHED` · `ORG_SUBMITTED` · `ORG_APPROVED` · `ORG_REJECTED` · `ORG_SUSPENDED` · `ORG_REACTIVATED` · `ORG_ARCHIVED` (V63; a release older than F1 cannot read the `ORG_*` rows, see `db/runbooks/p3f-rollback-notifications.sql`)

### Notification endpoints

One API for every signed-in user whatever the stored role (`UnifiedNotificationController`, `isAuthenticated()`): `GET /api/v1/notifications` (paginated, newest first, one merged list of buyer notices, order notices of the user's organizations and `ORG_*` notices) · `GET /api/v1/notifications/unread-count` · `GET /api/v1/notifications/stream` (SSE, Authorization header only) · `PATCH /api/v1/notifications/{id}/read` · `PATCH /api/v1/notifications/read-all`. Everything is scoped to the caller's id; another user's notification is a 404.

`/api/v1/customer/notifications` (still `hasRole('CUSTOMER')`) and `/api/v1/organizer/notifications` (now `isAuthenticated()`) are **deprecated aliases** that call the same `NotificationService` methods; `DeprecatedNotificationRoutesInterceptor` adds `Deprecation: true` and `Link: </api/v1/notifications>; rel="successor-version"` and counts `uitmerch.deprecated.endpoint{endpoint=...}`. They are removed in P6 once the counter stays at 0. No controller uses `hasRole('ORGANIZER')` any more (`UnifiedNotificationsFeatureTest` scans the sources for it). Organizer order notices are still written with `saveOnly()` and pushed with their own SSE payload by `notifyOrganizer`; both reach the same per-user emitter.

## Testing

Run `./mvnw test` for isolated tests and `./scripts/test-postgres.sh` for full PostgreSQL integration coverage. Test resources disable dotenv; H2 tests exercise local, PostgreSQL tests use test profile and a disposable database.

### @DataJpaTest notes

- `@Modifying` queries need `clearAutomatically = true` to avoid reading stale L1-cached entities in the same transaction.
- Concurrent tests must commit test data before spawning threads. Use `TransactionTemplate` to explicitly commit in a separate transaction; `@Transactional(propagation = NOT_SUPPORTED)` alone is insufficient because `@BeforeEach` data is not visible across connections without a commit.
- Tests never read developer dotenv files. Profile-loader tests explicitly use temporary fixture directories.
