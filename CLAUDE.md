# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

**Organizer-flow refactor in progress: read `docs/refactor/STATUS.md` and `docs/refactor/organizer-flow.md` before making changes.** (Both documents are currently written in Vietnamese.)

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
- Automated tests use isolated test resources. Profiles, test commands and production requirements are summarized in the [backend Quick Start](backend/README.md#quick-start).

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

**Never bypass git hooks.** Do not use `--no-verify`, `-n`, `core.hooksPath` (including `-c core.hooksPath=...`), `HUSKY=0`, or any other way to skip or disable a hook, on `git commit`, `git push`, `git merge`, `git rebase` or any other command. If a hook fails, fix the cause it reports, or stop and ask the maintainer. A failing hook is never a reason to skip it.

### GitHub content: language and format

Everything that lives on GitHub is written in **English**. The working conversation with the maintainer may stay in Vietnamese; only the text that is published to the repository changes language. This rule does not apply to text the application shows to end users (the UI stays Vietnamese).

- **Commit messages:** Conventional Commits, English, imperative mood (`fix(cache): restore Redis caching with typed serializers`). Subject up to 72 characters; use the body to explain why.
- **Pull request title:** Conventional Commits style, imperative, up to 72 characters, with a scope when one fits, for example `fix(cache): restore Redis caching with typed serializers`.
- **Pull request description:** use these sections, in this order, and drop a section only when it does not apply (`Context / Root cause` is for fixes):
  1. `## Summary`
  2. `## Context / Root cause`
  3. `## Changes`
  4. `## Testing`
  5. `## Deployment notes / Checklist`
  6. `## Risks & rollback`

  Link related issues and pull requests with `#<number>`. Put the numbers from the test run in `## Testing` (what ran, how many tests, what was not run).
- **Review comments, issues, release notes and CI/workflow messages:** English.
- **Flyway migrations are exempt from translation.** Never edit a migration that has already been applied, not even to translate or fix a comment: Flyway validates each file's checksum at startup, so any change makes the application refuse to start. Existing Vietnamese comments in `backend/src/main/resources/db/migration/` stay as they are; write new migrations in English.

## Dev credentials (local only)

| Email | Password | Role |
|---|---|---|
| `admin@uit.edu.vn` | `Admin123` | ADMIN |
| `org1@uit.edu.vn` | `Org12345` | ORGANIZER |
| `cust1@uit.edu.vn` | `Cust1234` | CUSTOMER |

<!-- gitnexus:start -->
# GitNexus — Code Intelligence

This project is indexed by GitNexus as **UITMerch** (6833 symbols, 16731 relationships, 569 execution flows).

> Index stale? Run `node .gitnexus/run.cjs analyze --index-only` from the project root — it auto-selects an available runner. No `.gitnexus/run.cjs` yet? Bootstrap with `npx`, `bunx`, or `pnpm dlx` — e.g. `bunx gitnexus@latest analyze` (npm 11 npx crash; #1939).

## Always Do

- **MUST run impact analysis before editing.** Use `impact({target: "symbolName", direction: "upstream"})` (MCP) or `node .gitnexus/run.cjs impact "symbolName" --direction upstream --repo .` (CLI fallback); report callers, processes, and risk. Never substitute grep for graph analysis.
- **MUST analyze graph changes before committing.** Use `detect_changes({scope: "all"})` (MCP) or `node .gitnexus/run.cjs detect-changes --scope all --repo .` (CLI fallback). `partial: true` or `truncated: true` is not a clean check — a zero means unseen, not unaffected; re-run it. For regression review: `detect_changes({scope: "compare", base_ref: "main"})` or `node .gitnexus/run.cjs detect-changes --scope compare --base-ref "main" --repo .`.
- **MUST warn the user** if impact analysis returns HIGH or CRITICAL risk before proceeding with edits.
- **MUST treat `risk: UNKNOWN` as unresolved, not as low.** An empty caller set is not evidence the symbol is unused — it can also mean the callers are not resolvable by the index (plain-object property access, dynamic dispatch, cross-language calls). `impact` pairs `UNKNOWN` with a `riskNote` saying so. Confirm with a text search before treating the symbol as safe to change or delete; do not proceed on the strength of a zero.
- When exploring unfamiliar code, use `query({search_query: "concept"})` to find execution flows instead of grepping. It returns process-grouped results ranked by relevance.
- When you need full context on a specific symbol — callers, callees, which execution flows it participates in — use `context({name: "symbolName"})`.
- For security review, `explain({target: "fileOrSymbol"})` lists taint findings (source→sink flows; needs `analyze --pdg`).

## Never Do

- NEVER edit a function, class, or method before MCP/CLI impact analysis.
- NEVER ignore HIGH or CRITICAL risk warnings from impact analysis, and never read `UNKNOWN` as an all-clear — it means the walk could not answer, which is the one verdict that requires confirming by other means.
- NEVER rename symbols with find-and-replace — use `rename` which understands the call graph.
- NEVER commit before MCP/CLI graph change analysis.

## Resources

| Resource | Use for |
| --- | --- |
| `gitnexus://repo/UITMerch/context` | Codebase overview, check index freshness |
| `gitnexus://repo/UITMerch/clusters` | All functional areas |
| `gitnexus://repo/UITMerch/processes` | All execution flows |
| `gitnexus://repo/UITMerch/process/{name}` | Step-by-step execution trace |

## CLI

| Task | Read this skill file |
| --- | --- |
| Understand architecture / "How does X work?" | `.claude/skills/gitnexus-exploring/SKILL.md` |
| Blast radius / "What breaks if I change X?" | `.claude/skills/gitnexus-impact-analysis/SKILL.md` |
| Trace bugs / "Why is X failing?" | `.claude/skills/gitnexus-debugging/SKILL.md` |
| Rename / extract / split / refactor | `.claude/skills/gitnexus-refactoring/SKILL.md` |
| Tools, resources, schema reference | `.claude/skills/gitnexus-guide/SKILL.md` |
| Index, status, clean, wiki CLI commands | `.claude/skills/gitnexus-cli/SKILL.md` |

<!-- gitnexus:end -->
