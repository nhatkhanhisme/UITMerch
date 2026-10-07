# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Repository layout

```
UITMerch/
├── backend/    Spring Boot 4.1 · Java 21 · PostgreSQL · Flyway · JWT
└── frontend/   React 18 · TypeScript · Vite · Tailwind · Zustand · React Query
```

## Commands

### Backend (run from `backend/`)

| Command | Purpose |
|---|---|
| `./mvnw spring-boot:run -Dspring-boot.run.profiles=local` | Run with H2 in-memory DB — no env vars needed |
| `./mvnw spring-boot:run -Dspring-boot.run.profiles=production` | Production with explicit runtime secrets |
| `docker compose up --build` | Docker (PostgreSQL + Mailpit, no private env vars) |
| `./mvnw test` | Run isolated tests; use scripts/test-postgres.sh for PostgreSQL coverage |
| `./mvnw clean package` | Build artifact |

On Windows replace `./mvnw` with `.\mvnw.cmd`.

API: `http://localhost:8080` | Swagger: `http://localhost:8080/swagger-ui.html`

### Frontend (run from `frontend/`)

| Command | Purpose |
|---|---|
| `npm run dev` | Vite dev server (`http://localhost:5173`) |
| `npm run build` | Type-check + production bundle |
| `npm run preview` | Preview production build |

## Backend architecture

See `backend/CLAUDE.md` for the authoritative backend conventions.

### Profiles

- **`local`** — H2 in-memory, Flyway disabled, Hibernate `create-drop`, mock AI/storage and log-only mail. Optional `.env.local`. Development OTP/seed require explicit opt-in.
- **`docker`** — Self-contained PostgreSQL + Mailpit via Compose, mock AI/storage. No private dotenv file.
- **`production`** — PostgreSQL + Supabase Storage + SMTP. Runtime secrets only; no dotenv.
- Automated tests use isolated test resources. See [profile usage](docs/PROFILE_USAGE.md).

### Domain modules

`auth` · `user` · `organization` · `merch` · `cart` · `order` · `wishlist` · `event` · `notification` · `admin` · `common`

Each follows: `entity/ → repository/ → dto/ → service/ → controller/`

### Dual-implementation services

Both swap automatically via `@Profile`:

- **`StorageService`** — `DevStorageService` (local/docker/test, no-op) vs `SupabaseStorageServiceImpl` (production S3-compatible). Never store images as Base64/BLOB in the DB.
- **`EmailService`** — `DevEmailService` (dev/docker, logs to console) vs `JavaMailEmailService` (production SMTP, all methods `@Async`). Six methods: `sendOtp`, `sendPasswordReset`, `sendOrderPlacedConfirmation`, `sendOrderStatusUpdate`, `sendPickupScheduleNotification`, `sendOrderCancelledNotification`. Failures are logged as WARN and never propagate to the caller.
- **`NotificationService`** — writes in-app `Notification` records and pushes SSE for both CUSTOMER and ORGANIZER users. Two write paths: `push()` (DB + SSE) used for customers; `saveOnly()` (DB only) used for organizers where `notifyOrganizer` manages the SSE payload separately. Customer API: `GET /api/v1/customer/notifications`; Organizer API: `GET /api/v1/organizer/notifications`. Both support unread-count and mark-read.
- **`SseEmitterManager`** — holds per-user SSE emitter lists; defers pushes until after the active transaction commits. A `@Scheduled` heartbeat fires every 25 s to keep connections alive through reverse-proxy idle-timeout.

### Security

`JwtAuthenticationFilter` validates the `Authorization: Bearer <token>` header on every request, sets Spring Security context, and stores `userId`, `email`, `role` as request attributes — controllers read these via `@RequestAttribute`.

`TokenBlacklistService` persists blacklisted tokens to the `invalidated_tokens` PostgreSQL table (SHA-256 hash) so logout state survives server restarts. An in-memory cache provides O(1) lookup on every request; the cache is pre-populated from DB at startup via `@PostConstruct`.

JWT tokens carry a `type` claim (`"access"` or `"refresh"`). `JwtTokenProvider.validateAsRefreshToken()` checks both signature and type — always use it when accepting a refresh token. The JWT secret is validated at startup (`@PostConstruct`) and must be ≥ 32 characters.

URL-level rules in `SecurityConfig`: `/api/v1/auth/**`, `/api/v1/public/**`, `/api/v1/categories/**` are open; `/api/v1/dev/**` is open only when the `local` or `docker` profile is active; Swagger paths are open only when `SWAGGER_ENABLED=true`. Everything else requires authentication. Role enforcement is done with `@PreAuthorize` at method level.

`RateLimiterService` provides per-IP sliding-window rate limiting (no external dependencies). `IpUtil` extracts the real client IP and only trusts `X-Forwarded-For` when the connecting IP is in `APP_TRUSTED_PROXY_IPS`.

## Frontend architecture

- **State** — Zustand stores in `src/stores/` (`authStore`, `cartStore`).
- **Data fetching** — React Query (`@tanstack/react-query`) wrapping Axios calls in `src/api/`.
- **API client** — `src/api/client.ts` creates an Axios instance pointed at `VITE_API_BASE_URL`.
- **Routing** — React Router v6; route-level pages in `src/pages/`.
- **3D** — Three.js via `@react-three/fiber` and `@react-three/drei` (used on the landing page).

## Git / commit convention

Branch naming: `feature/<scope>-<desc>` · `bugfix/<scope>-<desc>` · `hotfix/<scope>-<desc>` · `docs/<desc>`

Conventional commits: `feat` · `fix` · `refactor` · `docs` · `test` · `chore`  
Format: `type(scope): short summary` — e.g. `feat(backend): add order cancellation endpoint`

Schema changes require a new Flyway migration (`VN__description.sql`). Never edit existing migration files.

## Dev credentials (local only)

| Email | Password | Role |
|---|---|---|
| `admin@uit.edu.vn` | `Admin123` | ADMIN |
| `org1@uit.edu.vn` | `Org12345` | ORGANIZER |
| `cust1@uit.edu.vn` | `Cust1234` | CUSTOMER |

<!-- gitnexus:start -->
# GitNexus — Code Intelligence

This project is indexed by GitNexus as **UITMerch** (3792 symbols, 9052 relationships, 300 execution flows). Use the GitNexus MCP tools to understand code, assess impact, and navigate safely.

> If any GitNexus tool warns the index is stale, run `npx gitnexus analyze` in terminal first.

## Always Do

- **MUST run impact analysis before editing any symbol.** Before modifying a function, class, or method, run `gitnexus_impact({target: "symbolName", direction: "upstream"})` and report the blast radius (direct callers, affected processes, risk level) to the user.
- **MUST run `gitnexus_detect_changes()` before committing** to verify your changes only affect expected symbols and execution flows.
- **MUST warn the user** if impact analysis returns HIGH or CRITICAL risk before proceeding with edits.
- When exploring unfamiliar code, use `gitnexus_query({query: "concept"})` to find execution flows instead of grepping. It returns process-grouped results ranked by relevance.
- When you need full context on a specific symbol — callers, callees, which execution flows it participates in — use `gitnexus_context({name: "symbolName"})`.

## Never Do

- NEVER edit a function, class, or method without first running `gitnexus_impact` on it.
- NEVER ignore HIGH or CRITICAL risk warnings from impact analysis.
- NEVER rename symbols with find-and-replace — use `gitnexus_rename` which understands the call graph.
- NEVER commit changes without running `gitnexus_detect_changes()` to check affected scope.

## Resources

| Resource | Use for |
|----------|---------|
| `gitnexus://repo/UITMerch/context` | Codebase overview, check index freshness |
| `gitnexus://repo/UITMerch/clusters` | All functional areas |
| `gitnexus://repo/UITMerch/processes` | All execution flows |
| `gitnexus://repo/UITMerch/process/{name}` | Step-by-step execution trace |

## CLI

| Task | Read this skill file |
|------|---------------------|
| Understand architecture / "How does X work?" | `.claude/skills/gitnexus/gitnexus-exploring/SKILL.md` |
| Blast radius / "What breaks if I change X?" | `.claude/skills/gitnexus/gitnexus-impact-analysis/SKILL.md` |
| Trace bugs / "Why is X failing?" | `.claude/skills/gitnexus/gitnexus-debugging/SKILL.md` |
| Rename / extract / split / refactor | `.claude/skills/gitnexus/gitnexus-refactoring/SKILL.md` |
| Tools, resources, schema reference | `.claude/skills/gitnexus/gitnexus-guide/SKILL.md` |
| Index, status, clean, wiki CLI commands | `.claude/skills/gitnexus/gitnexus-cli/SKILL.md` |

<!-- gitnexus:end -->
