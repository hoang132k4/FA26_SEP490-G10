# Battle Test Report

## Current evidence

- Latest `mvn '-Dtest=*Battle*Test' test`: 66 Battle tests discovered, 60 passed, 0 failures, 0 errors, and 6 PostgreSQL Testcontainers tests skipped because Docker Engine was unavailable.
- Latest full `mvn test`: 1,998 tests total, 56 failures, 54 errors, 6 skipped. All executed Battle tests passed; the six skipped tests are PostgreSQL Testcontainers cases.
- The previous full-suite baseline was 1,997 tests with the same 56 failures, 54 errors, and 6 skips. No new non-Battle failures were identified; a pristine Git-baseline run is unavailable because the worktree contains pre-existing modifications and deletions.
- PostgreSQL 16 Testcontainers tests are present for leaderboard concurrency, duplicate finalization, timeout pagination, concurrent AI workers and JSONB visibility. They have not run.
- No Supabase connection, production database query, deployment, or browser-driven game session was performed.

The pure-engine tests cover common answer scoring, shared progression counters, PvP health with duplicate correct-answer facts and team isolation, AI event ordering, simultaneous correct-answer damage, knockout stopping, and consistent winner/tie/forfeit policy. The engine is still not the sole owner of all match transitions.

The H2 persistence test now also verifies that AI finalization and participant persistence retain the terminal match state after a fresh read. It guards the previously unsafe refresh/rewrite interaction on H2; it is not PostgreSQL evidence.

## Existing Battle coverage

The current tests cover room/matchmaking, private/public rooms, readiness, per-player PvP progression, Team question assignments, answer retries, concurrent player writes, timeout-vs-answer races, AI timing/progression/combat, JSONB updates, reconnect/disconnect handling, WebSocket authorization, leaderboard periods, and bounded scheduler behavior.

## Required next verification

1. Run `mvn '-Dtest=*Battle*Test' test` after each engine integration phase.
2. Run `mvn -Dtest=BattlePostgresIntegrationTest test` with a working Docker Engine.
3. Add contract tests for every REST/STOMP adapter and state snapshot.
4. Run `mvn test` and compare failures to the existing baseline.
5. Test browser refresh/reconnect against a local test profile without production credentials.
6. Verify PostgreSQL/Supabase separately; H2 is not PostgreSQL evidence.

This report distinguishes executed tests from unexecuted requirements and must be updated after subsequent implementation.
