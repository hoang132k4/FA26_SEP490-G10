# Battle Backend Reengineering Report

## Scope and compatibility

This is a targeted hardening/refactoring of the existing Battle implementation, not a rewrite. It preserves current gameplay rules, REST/STOMP boundaries, and the existing `battle_rooms`, `battle_matches`, and `battle_leaderboards` schema. No child tables, schema migration, production SQL, credentials, or deployment changes were added.

## Completed implementation

- Shared answer scoring/progress, PvP health, AI combat ordering/damage, and PvP winner-selection rules live in `BattleEngine`.
- AI and human answer paths use the same answer and progress calculations.
- AI and PvP JSONB writes now use the same locked `BattleMatch` JPA aggregate. Repository write methods receive that aggregate and do not refresh it mid-transition.
- Removed `BattleJsonColumnUpdater` and the AI-specific native JSONB state snapshot reader.
- AI finalization now keeps pending match lifecycle fields when the AI participant JSON is saved.
- Existing row locks, after-commit publishing, bounded scheduler queries, and API/WebSocket contracts are retained.
- Added/updated H2 persistence regressions and retained optional PostgreSQL Testcontainers concurrency tests.

## Persistence root cause addressed

The prior native/JPA split allowed a refreshed AI aggregate to discard pending terminal fields during finalization. The new path updates and flushes the same locked aggregate instance. See [BATTLE_ROOT_CAUSE_REPORT.md](./BATTLE_ROOT_CAUSE_REPORT.md).

## Not yet a complete authoritative engine

`BattleEngine` is still a shared deterministic rules core, not the sole owner of all commands and transitions. `BattleServiceImpl` and `AiBattleServiceImpl` still own parts of request validation, turn/deadline eligibility, persistence orchestration, finalization eligibility, reward/leaderboard coordination, and event construction. They have not yet been reduced to thin adapters around one command application service. Production readiness or complete architectural replacement must not be claimed.

## Verification

- Battle suite: 66 discovered, 60 passed, 6 PostgreSQL Testcontainers tests skipped due to missing Docker Engine.
- Full suite: 1,998 tests; 56 failures, 54 errors, 6 skipped. The failure/error counts match the earlier 1,997-test baseline; all executed Battle tests pass.
- PostgreSQL/Supabase behavior, live Railway replica count, browser refresh/reconnect, and deployment remain unverified.

## Changed persistence/test files in this continuation

- `src/main/java/com/jeps/modules/battle/repository/BattleAnswerRepository.java`
- `src/main/java/com/jeps/modules/battle/repository/BattleAiAnswerRepository.java`
- `src/main/java/com/jeps/modules/battle/repository/BattleAiParticipantRepository.java`
- `src/main/java/com/jeps/modules/battle/service/impl/BattleServiceImpl.java`
- `src/main/java/com/jeps/modules/battle/service/impl/AiBattleServiceImpl.java`
- `src/main/java/com/jeps/modules/battle/repository/BattleJsonColumnUpdater.java` (removed)
- `src/test/java/com/jeps/modules/battle/BattleConsolidatedPersistenceTest.java`
- `src/test/java/com/jeps/modules/battle/BattlePostgresIntegrationTest.java`
- Related Battle repository/service tests and the Battle database/test/architecture reports.
