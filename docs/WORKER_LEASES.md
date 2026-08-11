# Worker Ownership Leases

## Problem

An atomic `QUEUED -> RUNNING` claim prevents two workers from starting the same queued task, but it does not identify the worker that owns an in-flight task. Blindly requeuing every `RUNNING` or `WAITING_*` task can therefore steal healthy long-running work and create duplicate model or tool calls.

## Implemented protocol

Flyway V2 adds `owner_id` and `lease_until` to `agent_task`.

1. A worker claims a queued task with one conditional update and records its instance ID and lease deadline.
2. The worker tracks its active task IDs and renews their leases on a scheduled heartbeat.
3. Every state transition is owner-fenced: the update succeeds only when the caller still owns an unexpired lease.
4. After a model or tool call returns, the worker synchronously renews the lease before persisting its audit or result.
5. Recovery scans only non-terminal tasks whose lease is absent or expired, clears the old owner, requeues them and writes a new Outbox event.
6. A stale worker that returns after failover receives `TaskLeaseLostException` and stops without overwriting the new owner.

The key database predicate is conceptually:

```sql
UPDATE agent_task
SET ...
WHERE task_id = :taskId
  AND owner_id = :ownerId
  AND lease_until > :checkedAt;
```

## Verification evidence

- an unexpired lease cannot be recovered or claimed by another owner;
- an expired lease is recovered and can be claimed by a new owner;
- the previous owner is fenced from later state writes;
- with a 300 ms lease, an 800 ms model call and recovery scans every 50 ms, heartbeats keep the task healthy: one model call, zero retries, successful completion;
- all 56 automated tests pass on Java 21, including PostgreSQL 17 Testcontainers migration paths.

## Honest boundary

This is database-backed task ownership, not full end-to-end exactly-once execution. A side-effecting external tool may finish during a network partition before the worker learns that its lease expired. Production tools still need idempotency keys or a transactional side-effect protocol. The current local wake-up queue should also be replaced by RocketMQ/Kafka for cross-instance delivery, backpressure and dead-letter handling. Kubernetes manifests remain single-replica until that transport path is implemented and validated.

## Interview wording

> Atomic claim solved duplicate starts but not ownership during a long model call. I added a database lease with a unique worker ID, heartbeat renewal, expired-only recovery and owner-fenced writes. I tested the dangerous case where recovery scans several times during a slow model call, plus failover fencing after expiration. I would not call this exactly-once: external side effects still require idempotency, and the local wake-up queue remains the next productionization step.
