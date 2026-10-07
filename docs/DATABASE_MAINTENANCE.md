# Database maintenance

The current migration set is **V1–V50** in [backend/src/main/resources/db/migration](../backend/src/main/resources/db/migration). Docker development and production use Flyway. Local H2 uses disposable Hibernate schema generation and must not be used to validate PostgreSQL migrations.

For normal development, use [Docker Compose and the isolated PostgreSQL test harness](PROFILE_USAGE.md). No manual database setup or repair is needed for a fresh Compose volume.

## Explicit maintenance configuration

Run from `backend/`. Maintenance does not choose `.env`, `.env.local` or a production file automatically. Supply an explicit private file containing `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, and `SPRING_DATASOURCE_PASSWORD`; process variables override matching file values.

```bash
export UITMERCH_ENV_FILE=/absolute/path/to/private-database-config
./scripts/flyway-maintenance.sh validate
```

The file belongs outside the repository or must remain ignored. Validation is read-only; `migrate` and `repair-v16` modify the selected database. Check the selected database and retain a backup before either operation. Never disable Flyway validation or edit an already-applied migration to bypass a mismatch.

## Migration recovery

The historical hosted database used V33 for guest-address removal and V34 for OTP purpose. Those scripts are preserved; authentication/delivery/features occupy V35–V43. An environment that applied a conflicting V33/V34 lineage needs separate reconciliation.

The maintenance utility supports only the known V16 missing-semicolon checksum repair:

```bash
# Only after validate identifies the known V16 checksum mismatch:
./scripts/flyway-maintenance.sh repair-v16
./scripts/flyway-maintenance.sh migrate
```

It refuses unknown original checksums, unexpected resolved V16 content, other validation failures and conflicting migration lineage. It backs up schema history before repair. `UITMERCH_MIGRATION_BACKUP_DIR` selects a private persistent backup location; the default is `/tmp`. Run recovery while competing deployments are stopped. This repair never runs during normal application startup.

V44/V45 create concurrent indexes outside a transaction. Migration connections need session semantics for Flyway's configured session advisory locks; if runtime uses transaction pooling, configure `SPRING_FLYWAY_URL`, `SPRING_FLYWAY_USER` and `SPRING_FLYWAY_PASSWORD` for a direct/session connection separately. Keep extension creation available to the migration role.

V46 disables accounts that still have published seed password hashes and revokes their sessions. Provision a verified administrator with a unique password before applying that migration to an existing database. Historical demo credentials are not production login instructions.

V49 moves `vector` and `pg_trgm` to `extensions` without dropping data or rebuilding indexes. V50 creates private `security_audit.events`. Audit retention is controlled by `APP_AUDIT_RETENTION_DAYS` (default 90, range 1–365); scheduled cleanup deletes at most 5,000 expired rows per run. The database owner retains administrative access, so this is not immutable external audit storage.

Historical migration/security evidence remains in [reviews](reviews/README.md). Current runtime configuration is documented in [PROFILE_USAGE.md](PROFILE_USAGE.md).
