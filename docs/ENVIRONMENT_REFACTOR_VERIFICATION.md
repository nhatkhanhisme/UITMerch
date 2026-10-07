# Environment refactor verification — 2026-10-07

## Findings and final architecture

Previously the loader selected `.env.default`, `.env.dev`, `.env.docker`, `.env.test`, `.env.staging` or `.env.production` (also alias `prod`). Compose ran only the API and required a separately configured database/mail/storage. Local `dev` already used isolated H2 and existing AI/storage/mail substitutes. PostgreSQL supplies durable rate limiting and background jobs; Caffeine supplies in-process caching. No Redis client or Redis-dependent integration was found.

Runtime environments now are `local` (host Java/debug), `docker` (self-contained FE/integration stack) and `production` (runtime secrets). `test` belongs to test resources only. Missing/invalid/mixed profiles fail with an actionable message, including when dotenv loading is disabled. Production safety checks remain enabled.

Only `local` loads optional `.env.local`. CLI properties take precedence over process variables, which override the local file; isolated H2 datasource properties intentionally cannot be replaced by exported production datasource credentials. Docker and production ignore all dotenv files. Compose supplies development settings explicitly and binds API/Mailpit to loopback. Production has no development database credential fallback.

## Changed files

- `compose.yaml`, `backend/docker-compose.yml`: root/backend entry points use the same Compose project; backend, PostgreSQL pgvector, Mailpit, persistence and readiness checks.
- `backend/.env.example`, `.gitignore`, `.dockerignore`, `pom.xml`: one local template plus production variable reference, private-file exclusion, explicit dotenv loader dependency.
- `backend/src/main/resources/application.yaml`, `application-local.yaml`, `application-docker.yaml`, `application-production.yaml`, `logback-spring.xml`, `META-INF/spring.factories`: profile config, safe defaults and logging/loader registration. Existing Dockerfile is reused unchanged.
- `ProfileDotenvEnvironmentPostProcessor`, `DevDatasourceEnvironmentPostProcessor`, `ProductionSafetyRunListener`, `ServerPortApplicationRunListener`: environment selection, local isolation, production guards and port precedence.
- Profile selectors in AI services, storage configuration/services, `DevEmailService`, `DevOtpController`, `DevDataInitializer`, `SecurityConfig`, `SecurityAuditStore`: replace `dev` with `local`, provide test substitutes, preserve production behavior.
- `backend/src/test/resources/application.properties`, `application-test.yaml`, profile/loading/startup/security/H2/PostgreSQL test classes: isolated fixtures and explicit test environment. Existing auth, checkout, migration and integration coverage retained.
- `backend/scripts/FlywayMaintenance.java`, `seed-feature-demo.py`: require explicit `UITMERCH_ENV_FILE` for configured maintenance rather than selecting an old file implicitly.
- Root/backend/frontend READMEs, both CLAUDE guides, CONTRIBUTING, `docs/PROFILE_USAGE.md`: updated commands and environment explanations.

`application-dev.yaml` became `application-local.yaml`; the uncommitted `application-staging.yaml` and six old profile templates were removed. The subsequent requested cleanup removed backend `.env`, `.env.default`, `.env.dev`, `.env.docker`, `.env.test`, `.env.staging`, `.env.production`. Frontend `.env` settings were consolidated into `.env.local` while preserving local overrides. Each application retains only `.env.local` and its `.env.example` template. The logo-upload utility now reads process environment variables. No real env file is committed.

Earlier authorized Boot 4, cache/job startup fixes, FE proxy and visual-search improvements are committed separately from this environment refactor. Unrelated payment/security notes and generated GitNexus changes remain outside those commits.

## Workflows

See [PROFILE_USAGE.md](PROFILE_USAGE.md) for full commands and production variables.

- Backend: `cd backend` then `./mvnw spring-boot:run -Dspring-boot.run.profiles=local`; IntelliJ uses profile `local`, working directory `backend`.
- FE: `docker compose up -d --build` at root, then `cd frontend && npm ci && npm run dev`. Recommended Vite configuration is empty `VITE_API_BASE_URL` and `API_PROXY_TARGET=http://localhost:8080`; direct base URL also passes CORS.
- Automated tests: `./mvnw test`; for complete PostgreSQL coverage, `./scripts/test-postgres.sh` creates a disposable database and deletes its container afterwards. No developer dotenv files are used.
- Production: `SPRING_PROFILES_ACTIVE=production`, explicit database/JWT/SMTP/storage/HTTPS-CORS secrets in the hosting runtime, then run the JAR or image. Do not deploy the development Compose stack.

## Verification performed

Commands actually run from backend unless stated otherwise:

```bash
./mvnw -q -DskipTests package
./mvnw -q test
./mvnw -q clean test
./scripts/test-postgres.sh
./mvnw -q -Dtest=ProfileLoadingRegressionTest,DevDatasourceEnvironmentRegressionTest,ProductionSafetyTest,ServerPortEnvironmentRegressionTest test
docker compose config --quiet
# At repository root:
docker compose up -d --build
docker compose up -d --build --wait
docker compose ps
docker compose exec -T postgres psql -U uitmerch -d uitmerch \
  -c 'select count(*), bool_and(success) from flyway_schema_history;'
docker run --rm uitmerch-backend
docker run --rm uitmerch-backend --spring.profiles.active=production
# From frontend:
npm test
npm run build
```

Additional checks: Python HTTP requests for public events, FE Origin/CORS preflight, registration, Mailpit inbox; SQL inspection of the `vector` extension; startup log inspection; `git diff --check`, ignored-secret-file checks, and full GitNexus `detect_changes(scope: all)` before each commit (no partial/truncated result).

- Final Docker image builds and all three services become healthy. Public API returns 200, all 50 Flyway migrations succeed, `vector` is installed. Backend connects to PostgreSQL.
- FE origin `http://localhost:5173` and CORS preflight both return 200. Registration returns 201, and its OTP email arrives in Mailpit.
- Final Docker startup/runtime log contains no WARN or ERROR lines at verification time.
- Missing runtime profile exits with the profile-selection error. Production without secrets refuses startup on missing `APP_JWT_SECRET`.
- Local/production/Docker startup tests eagerly initialize beans and make HTTP requests against H2 or the disposable PostgreSQL fixture. No production infrastructure was contacted.
- `./mvnw -q clean test` succeeds without developer env files; PostgreSQL-only cases are skipped when no harness URL is provided.
- Final complete PostgreSQL harness: **343 tests, 0 failures, 0 errors, 1 skipped**. The skipped `ApiPerformanceAuditTest.auditAllRoutes` requires explicit `UITMERCH_PERFORMANCE_AUDIT`; this pre-existing opt-in remains unchanged. Reports: `/tmp/uitmerch-backend-test.kyRMll/target/surefire-reports/`.
- Final focused profile/port/safety tests: 32 tests, no failures/errors.
- FE: 70 tests pass; production build succeeds with the existing chunk-size warning (>500 kB).

## Trade-offs and remaining limitations

H2 provides quick local debugging but does not prove PostgreSQL semantics; use Compose plus the PostgreSQL test harness. Docker uses the existing mock AI and placeholder storage implementation, so it does not verify real Gemini inference or real file persistence. Real production SMTP/storage require credentials; Gemini credentials are optional for boot but required for AI search. FE's direct Supabase upload feature also needs its public project configuration to exercise that integration.

Redis health/connectivity checks are not applicable because the app does not use Redis; no unused Redis service was introduced. No staging environment was added. Production external-service connectivity is not tested against private deployed services in this refactor. Names such as `Dev*` and `app.dev.*` remain compatibility names, not an additional runtime profile.

A new negative test initially passed duplicate Boolean command-line arguments; its fixture was corrected without relaxing the assertion, and the tests were rerun. Negative startup tests intentionally emit application-failure logs when asserting guards. These are separate from successful runtime startup logs.
