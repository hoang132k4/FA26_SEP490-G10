# JEPS Battle Backend Architecture

## Status

This is the target architecture and staged replacement design. Shared domain rules are implemented in `src/main/java/com/jeps/modules/battle/domain/engine/BattleEngine.java`: answer scoring/progression, PvP health, AI combat timeline/damage, and PvP winner selection. Both explicit and timeout/forfeit PvP finalization paths now delegate winner/rank policy through one service method. Application use cases and complete state-transition orchestration are still in the existing services, so the overall replacement is **not complete**. Existing REST/STOMP adapters and the three-table Supabase schema remain compatibility boundaries.

## Why replace the internals

The current implementation is concentrated in large `BattleServiceImpl` and `AiBattleServiceImpl` classes. They mix API orchestration, state validation, JSONB persistence, AI scheduling, combat, finalization, coin rewards, leaderboards, and event publishing. PvP and AI have separate answer/combat flows and separate finalization code. The child repositories are JSON-array adapters, not relational repositories. These patterns make it difficult to prove that all state transitions use the same rules.

## Target modular-monolith boundaries

```text
battle/
  domain/
    model/        immutable match/room/player/question snapshots
    command/      validated player and AI actions
    event/        state-transition events
    engine/       authoritative answer, combat, progression, completion rules
    rules/        existing scoring, damage, timing and winner policies
  application/
    usecase/      room, matchmaking, answer, finish, recovery orchestration
    result/       application results
  infrastructure/
    persistence/  JSONB aggregate adapters and leaderboard repository
    scheduler/    bounded timeout and AI candidate dispatch
    realtime/     compatibility event publisher and reconnect coordination
    ai/           strategy/timing only; never mutates match state
  api/
    rest/         existing Spring MVC adapters
    websocket/    existing STOMP authorization and subscription adapters
    dto/mapper/   compatibility DTO mapping
```

## Authoritative transition

The target is one stateless `BattleEngine` receiving a validated aggregate snapshot and an action (`HumanAnswer`, `AiAnswer`, `Timeout`, `Forfeit`, or `Reconnect`). It should validate status, membership, question/turn, deadline, and idempotency; calculate answer, score, HP, progression, completion and winner; and return a new snapshot plus events. It performs no database or messaging calls.

The application use case owns one database transaction: lock the aggregate row, load/validate the current state, invoke the engine, persist the complete changed snapshot, update leaderboard/reward state when required, commit, and publish compatibility events after commit. AI strategy chooses an action and calls the same use case as a human; it cannot edit the aggregate itself.

Implemented so far: both human and AI answer flows call the same answer/scoring/progression rules. PvP and AI health/damage calculations also delegate to the engine. PvP winner selection is shared by explicit and timeout/forfeit completion. All JSONB writes now use the same locked JPA `BattleMatch` aggregate; the former native JSONB updater and AI-only native snapshot reader have been removed. Existing services still own action validation, lifecycle eligibility, transaction orchestration, leaderboard/reward updates, and event publishing; these must migrate before claiming a single authoritative state-transition engine.

## Persistence and compatibility adapters

- `BattleRoom` and `BattleMatch` remain JSONB aggregate roots.
- `BattleLeaderboard` remains the existing relational projection.
- REST controllers retain existing paths, methods, request forms, response names, and authentication resolution.
- STOMP retains the existing topics and event names; event payloads are mapped by a compatibility publisher.
- Recovery reads the persisted aggregate and returns the same state DTO used by the current arena.

## Replacement sequence

1. Freeze gameplay/API/database specifications and explicitly list unresolved source conflicts.
2. Add immutable domain snapshot/command/result/event types and pure engine tests. The initial answer/combat rules and focused tests are in place.
3. Add a JSONB persistence adapter that maps existing aggregates without changing schema.
4. Move remaining answer validation and idempotency decisions into the engine; preserve current HTTP error mapping and verify stale/concurrent writes.
5. Route AI actions through the same application command path; keep strategy/scheduler separate.
6. Route timeout, forfeit, finish, leaderboard/reward operations through transaction-safe use cases.
7. Keep existing controllers and WebSocket adapters as compatibility facades while migrating call sites.
8. Remove obsolete code only after tests and call-site searches prove it unused.

## Open decisions and constraints

- PvP winner selection is now shared; the finalization entry points still have different eligibility triggers and both require continued integration coverage.
- Preserve per-player question progression and Team assignments unless later evidence disproves that behavior.
- PostgreSQL/Supabase locking and JSONB semantics remain unverified until disposable PostgreSQL integration tests run.
- A simple STOMP broker and disconnect/reconnect maps are process-local. Railway instance count is unknown; do not claim multi-instance readiness.
- The application has uncommitted modifications and deletions. The replacement must preserve them unless each change is explicitly in scope and reviewed.
