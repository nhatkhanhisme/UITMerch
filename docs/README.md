# Documentation

Start with the current guides below. Source code and migrations define implemented behavior; the SRS is the requirements baseline.

| Document | Purpose |
|---|---|
| [Project README](../README.md) | Overview, quickstart and repository structure |
| [Environment workflows](PROFILE_USAGE.md) | Local debug, Docker for FE, automated tests and production configuration |
| [Backend reference](../backend/README.md) | APIs, configuration and backend tests |
| [Frontend reference](../frontend/README.md) | Frontend setup, routes, API proxy and builds |
| [Database maintenance](DATABASE_MAINTENANCE.md) | Explicit migration validation and guarded recovery |
| [Contributing](../CONTRIBUTING.md) | Development workflow and commit convention |
| [SRS v2.0](../backend/docs/UITMERCH_SRSv2.0.md) | Current requirements baseline; older revisions remain in Git history |
| [Environment verification, 7 October 2026](ENVIRONMENT_REFACTOR_VERIFICATION.md) | Recorded test/build results and integration limits |

[Historical reviews](reviews/README.md) retain implementation findings, benchmark evidence and deployment records. Their old commands, profile names and test counts are not current setup instructions.

Keep environment instructions in `PROFILE_USAGE.md`; API behavior in the backend/frontend READMEs. Remove completed plan/PR drafts once implementation notes cover them. Keep evidence and unresolved findings with their dates. `AGENTS.md`, `CLAUDE.md` and `.claude/skills/` contain tooling instructions, not duplicate user documentation.
