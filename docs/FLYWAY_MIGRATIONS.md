# Flyway Migration Strategy

## Why this was required

`schema.sql` with `CREATE TABLE IF NOT EXISTS` is sufficient for a fresh demo, but it cannot safely evolve an existing database when owner leases, dead-letter metadata or indexes need new columns. The runtime now uses Flyway and keeps the portable initial schema as `V1__initial_schema.sql`.

Configuration:

- Spring SQL initialization is disabled;
- Flyway migration location is `classpath:db/migration`;
- `baselineOnMigrate=true` with baseline version `0` supports databases created by the pre-Flyway release;
- an empty database applies V1 directly;
- a non-empty database without history receives baseline 0, then the idempotent V1 migration.

## Verification

Automated tests cover both paths on PostgreSQL 17:

1. an empty Testcontainers database migrates through V2 and runs the full Agent task contract;
2. a Testcontainers database preloaded with the legacy schema is baselined at 0, applies V1 and V2, verifies the lease columns, and executes a task;
3. a retained Compose PostgreSQL volume containing real task data was upgraded in place.

Verified retained-volume history:

```text
installed_rank  version  description           type      success
1               0        << Flyway Baseline >>  BASELINE  true
2               1        initial schema         SQL       true
3               2        worker owner lease     SQL       true
```

After the upgrade, task `a5d57018-5b39-4e51-ac42-61a64bbf5a8c` remained `SUCCEEDED` with 2 tool steps and 3 model calls.

## Operational boundary

Automatic baseline is intentionally enabled to bridge this prototype's pre-Flyway release. A production rollout should first verify the existing schema fingerprint, back up the database, run `flyway validate`, and remove broad automatic baselining after every environment has a schema history table. Future changes must be append-only versioned migrations; never edit an already released migration.

Interview-safe wording:

> Before adding distributed lease columns, I replaced ad-hoc schema initialization with Flyway. I tested both an empty PostgreSQL database and a legacy non-empty database without Flyway history. I also upgraded the retained Compose volume and verified the same task, tool trace and model-call audit survived. This gives later multi-instance changes an auditable migration path.
