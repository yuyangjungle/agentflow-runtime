# PostgreSQL Runtime Validation

## Verified scope

The runtime now supports both the default H2 mode and PostgreSQL 17 through the same repository contract and Flyway-managed schema. A real PostgreSQL container test verifies:

- schema initialization on PostgreSQL;
- idempotent task creation using `ON CONFLICT DO NOTHING`;
- Transactional Outbox dispatch and consumption;
- bounded weather → calculator Agent execution;
- tool steps, model-call audit and evaluation persistence;
- timestamp round trips through the PostgreSQL JDBC driver.

The initial real-database test found that PostgreSQL JDBC does not infer a SQL type for bare `java.time.Instant` parameters. The fix keeps `Instant` in the domain and converts only at the JDBC boundary using `java.sql.Timestamp`. This is preferable to leaking driver-specific time types through the domain model.

The pre-Flyway retained volume was subsequently baselined at version 0 and migrated to V1 without losing the task evidence below; see [FLYWAY_MIGRATIONS.md](FLYWAY_MIGRATIONS.md).

## Compose persistence experiment

Run:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\postgres-smoke.ps1
```

The script builds the app, starts `compose.postgres.yaml`, submits a Unicode-safe compound task, verifies 2 tool steps and 3 model decisions, recreates only the application container, and queries the same task again. It also checks that the PostgreSQL container start timestamp did not change.

Verified local result on 2026-08-11:

```text
taskId=b6833b70-7e4a-45f4-af87-33b73ec45884
before: SUCCEEDED, currentStep=2, steps=2, modelCalls=3
after app recreate: SUCCEEDED, currentStep=2, steps=2, modelCalls=3
PostgreSQL container startedAt remained 2026-08-11T02:44:03.733839096Z
```

## Exact boundary

PostgreSQL removes process-local database storage, but this increment does **not** make the runtime safe to scale horizontally. The wake-up queue remains local, startup recovery has no owner lease, and Relay selection is not yet a multi-instance `SKIP LOCKED` claim. Keep one Worker replica until distributed ownership and external messaging are implemented.

Interview-safe wording:

> I ported the complete repository contract from H2 to a shared PostgreSQL 17 database and verified it with Testcontainers and a Compose application-recreation experiment. The real driver exposed an Instant binding incompatibility, which I fixed at the JDBC boundary. Task, Outbox, tool trace and model-call audit survived application replacement. I still keep one Worker replica because shared storage alone does not solve distributed ownership or local-queue delivery.
