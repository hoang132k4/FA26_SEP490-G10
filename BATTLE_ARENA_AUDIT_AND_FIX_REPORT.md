# Battle Arena Production-Hardening Report

## Result

The final hardening addresses concurrent leaderboard updates and unbounded scheduler queries without adding/changing Battle tables or replacing the existing gameplay/realtime contract. The Battle suite passes on H2. PostgreSQL-specific tests are present but were skipped because the local Docker daemon is unavailable, so this is not a claim of verified PostgreSQL, Supabase, or multi-instance production readiness.

### Persistence continuation

The AI and human answer repositories now write JSONB through the same caller-owned, locked `BattleMatch` aggregate. The native JSONB writer and AI-only native snapshot reader were removed. A concrete lifecycle hazard was found: AI participant persistence could refresh the match after finalization had set `FINISHED`, discarding the pending status/end/winner before commit. The repository API now requires the existing aggregate instance, and an H2 regression verifies that a fresh read retains the terminal match and AI participant states. The original stale-read symptom still requires PostgreSQL verification.

## Changes in this hardening

- `src/main/java/com/jeps/modules/battle/repository/BattleLeaderboardRepository.java`
  - Added PostgreSQL transaction-scoped advisory locking directly by user ID; no hash function or `hashCode()` is used.
  - Added list-returning lookups so existing duplicate rows are detected rather than silently selected or overwritten.
- `src/main/java/com/jeps/modules/battle/service/impl/BattleServiceImpl.java`
  - Serializes leaderboard read/modify/write for the same user across modes and periods. The PostgreSQL transaction lock uses the user's ID directly and protects existing and not-yet-created rows across application instances; it does not rely on a hash function or unique constraint.
  - Sorts participant IDs before acquiring multiple locks to keep lock acquisition order stable.
  - Leaves the existing match-row `PESSIMISTIC_WRITE` and `IN_PROGRESS` recheck in place, so retrying finalization of one match does not increment a leaderboard twice.
  - Rejects ambiguous pre-existing duplicate leaderboard rows with an explicit error and rolls back finalization instead of modifying history unpredictably.
- `src/main/java/com/jeps/modules/battle/repository/BattleMatchRepository.java`
  - Timeout candidates are selected in PostgreSQL by persisted `started_at + duration_seconds` deadline and ordered with a bounded `Pageable`.
  - AI candidate IDs use bounded keyset pagination (`match_id > cursor`) rather than loading every roomless match ID.
- `src/main/java/com/jeps/modules/battle/service/BattleTimeoutService.java`
  - Uses a 100-row default batch and a five-second default sweep interval. Candidate rows are still locked and rechecked before finalization.
- `src/main/java/com/jeps/modules/battle/service/impl/AiBattleServiceImpl.java`
  - Processes at most 100 candidates per sweep by default. Each candidate is re-read under its match lock and answer/finalization checks remain inside short per-match transactions. The cursor restarts from the beginning after reaching the end, including after application restart.
  - Includes the AI's current question index in the AI state snapshot so clients can detect when bot combat progress is still pending.
- `src/main/java/com/jeps/modules/battle/domain/engine/BattleEngine.java` (new)
  - Introduces a pure shared domain rules core for answer correctness/points, player progress counters, PvP health, ordered AI combat/damage, PvP winner selection, tie handling, and team-forfeit priority. Both PvP and AI answer paths now use the same answer and progress calculations; combat calculations use the same health/damage constants.
  - This is a staged extraction, not yet a complete authoritative state-transition engine: services still own validation, transaction/persistence orchestration, finalization, reward, and realtime decisions.
- `src/main/java/com/jeps/modules/battle/service/impl/BattleServiceImpl.java`
  - Routes both normal and timeout/forfeit finalization through one winner/rank policy. This removes the prior difference where an immediate 1V1 knockout could use score-based resolution while timeout finalization ignored knockout health. Team forfeit resolution now has the same priority in both paths.
- `src/test/java/com/jeps/modules/battle/domain/engine/BattleEngineTest.java` (new)
  - Covers shared answer/progress behavior, PvP team health and de-duplicated hits, AI attack ordering/simultaneous damage, knockout stopping, winner/tie handling, and team-forfeit priority.
- `src/test/java/com/jeps/modules/battle/BattleConsolidatedPersistenceTest.java`
  - Adds an H2 regression proving an expired 1V1 knockout winner is selected from persisted health even when stored score order disagrees.
- `BATTLE_BACKEND_ARCHITECTURE.md`, `BATTLE_GAMEPLAY_SPECIFICATION.md`, `BATTLE_API_COMPATIBILITY.md`, `BATTLE_DATABASE_COMPATIBILITY.md`, `BATTLE_TEST_REPORT.md`, `BATTLE_DEPLOYMENT_GUIDE.md`, `BATTLE_ROLLBACK_GUIDE.md` (new)
  - Record the verified current contracts, target modular boundaries, schema/deployment unknowns, test evidence, and staged replacement status.
- `src/main/resources/templates/pages/battle/arena.html`
  - Polls AI state every 1.5 seconds only while the bot's question index is behind the human's, recovering combat health and question state if a STOMP event is missed.
- `src/test/java/com/jeps/modules/battle/BattleConsolidatedPersistenceTest.java`
  - Covers the expired-answer/timeout race, AI-vs-human question progress, and damage/health updates when both answer correctly.
- `src/test/java/com/jeps/modules/battle/BattlePostgresIntegrationTest.java` (new)
  - Added PostgreSQL tests for concurrent finalization of different matches sharing a new leaderboard key, duplicate finalization of one match, duplicate legacy rows, deadline query pagination, concurrent AI workers, and concurrent JSONB writes/read-after-commit.
- `src/test/java/com/jeps/modules/battle/service/BattleTimeoutServiceTest.java`
- `src/test/java/com/jeps/modules/battle/service/impl/AiBattleServiceImplTest.java`
- `src/test/java/com/jeps/modules/battle/service/impl/BattleServiceImplMatchmakingTest.java`
  - Updated focused scheduler tests/stubs and database-platform detection setup.
- `src/test/resources/application-postgres-test.yml` (new) and `pom.xml`
  - Added an opt-in disposable PostgreSQL 16 Testcontainers test profile and test-scoped Testcontainers dependencies. No production credentials are used.
- `database/migrations/V20261214__battle_scheduler_leaderboard_indexes.sql` (new)
  - Adds three non-unique concurrent indexes for due-time selection, AI keyset selection, and leaderboard lookups. The script is manual and was not executed.

The previously implemented stable answer `requestId`, match locking, targeted JSONB refresh, after-commit publishing, browser REST fallback, and WebSocket membership authorization were preserved. `application.yml`, Payment/SePay, Coin rules, and Battle table definitions were not changed in this hardening.

## Concurrency and data safety

Leaderboard counters still use the existing period calculations (all-time, Vietnam-local daily, weekly, and monthly). PostgreSQL advisory transaction locks use each participant's existing user ID directly and serialize that user's read/modify/write operations, including first-row creation when no unique index exists. Different users can proceed independently; updates for one user across different modes/periods serialize as well. IDs are locked in ascending order to reduce deadlock risk. Match finalization is in the same transaction, so the match status, counters, and rewards retain their existing transaction boundary.

No unique constraint was assumed or added. The repository contains no authoritative Battle DDL or migration history from which to verify production constraints or existing duplicates. If legacy duplicates exist, the application now reports them and rolls back that match's finalization; it does not delete or merge their data.

Before any production use, inspect the live schema and duplicate keys with read-only checks such as:

```sql
SELECT indexname, indexdef
FROM pg_indexes
WHERE schemaname = current_schema()
  AND tablename IN ('battle_matches', 'battle_leaderboards');

SELECT user_id, battle_mode, period_type, period_start, COUNT(*)
FROM battle_leaderboards
GROUP BY user_id, battle_mode, period_type, period_start
HAVING COUNT(*) > 1;
```

These queries were **not** run against Supabase. Resolve any duplicates through a separately reviewed data-reconciliation procedure before relying on leaderboard finalization.

## Scheduler behavior

- Timeout work queries only due records, with a stable deadline order and a maximum page size. A restarted server re-discovers overdue matches from persisted timestamps; no in-memory timeout cursor is required.
- AI work selects the next bounded keyset page. Every AI turn is checked again after acquiring the match row lock, and the repository checks for an existing answer before storing a turn. Separate workers cannot both commit the same turn after the second worker refreshes the locked match.
- Timeout finalization now delegates expired AI matches to the AI finalizer under the same match transaction/lock; an AI match is not repeatedly selected and ignored by the PvP timeout path.
- No sleeps, unbounded threads, new worker infrastructure, or long transaction spanning a sweep were introduced.

The SQL indexes are optional performance support for these bounded queries; they do not impose uniqueness or modify existing rows.

## PostgreSQL and Supabase evidence

- **H2 verified:** all executed Battle tests pass, including the bounded H2 due-deadline query, answer/timeout race, committed JSONB read, request-id idempotency, and simultaneous player submissions.
- **PostgreSQL verified:** not verified. Six PostgreSQL Testcontainers cases were skipped because Docker CLI is installed but the Docker engine/daemon is unavailable in this environment.
- **Supabase verified:** not verified. No production connection, query, migration, or deployment was made.
- A terminal-state loss risk from refreshing the AI aggregate during finalization was identified by tracing the code path and is guarded by an H2 fresh-read regression.
- The original browser stale-read symptom has not been reproduced against PostgreSQL. PostgreSQL JSONB/locking behavior and the original symptom remain unverified until the Testcontainers suite runs.

Run the PostgreSQL tests when Docker is available:

```powershell
mvn -Dtest=BattlePostgresIntegrationTest test
```

The container uses a disposable PostgreSQL 16 database with Hibernate `create-drop`; it does not require production credentials or modify Supabase. Run the migration only after review, on a non-production environment first. Its `CREATE INDEX CONCURRENTLY` statements must be run outside a transaction; the application does not auto-apply this file.

## Realtime/deployment determination

No Railway deployment manifest/workflow or Railway CLI is present in this workspace, and deployment replica settings were not accessible. Therefore, the deployed instance count is **unknown** and has not been guessed.

The current Spring STOMP simple broker and `BattleConnectionService` session/reconnect-grace maps are process-local. They are suitable only when all Battle traffic is served by one application instance. The browser re-subscribes and reloads the REST snapshot after a successful STOMP connection and uses REST polling as a fallback; persisted match state/deadlines survive a process restart. In-memory disconnect grace timers do not survive restart. No Redis/RabbitMQ dependency or WebSocket contract change was introduced. Confirm the Railway replica count before scaling beyond one instance.

## Regression results and failure classification

- Latest `mvn '-Dtest=*Battle*Test' test`: **66 tests total; 60 passed, 0 failures, 0 errors, 6 PostgreSQL tests skipped** because Docker was unavailable.
- Latest full `mvn test`: **1,998 tests total; 56 failures, 54 errors, 6 skipped**. All executed Battle tests passed.
- `mvn '-Dtest=BattleConsolidatedPersistenceTest,BattleEngineTest,BattleServiceImplMatchmakingTest' test`: **41 passed, 0 failures, 0 errors, 0 skipped**, including the expired-knockout regression.
- `mvn clean -DskipTests test`: clean compilation of 346 main and 131 test sources succeeded.
- Previous full-suite baseline: **1,997 tests total; 56 failures, 54 errors, 6 skipped**. Failure/error counts and affected non-Battle areas are unchanged; one Battle regression test was added.

Full-suite failures are in 27 non-Battle test classes:

| Area | Failures | Errors |
|---|---:|---:|
| Auth | 3 | 0 |
| Course | 9 | 1 |
| Exam | 32 | 21 |
| Flashcard | 4 | 4 |
| Manager course | 0 | 11 |
| Manager flashcards | 0 | 3 |
| Profile | 1 | 0 |
| Question | 3 | 2 |
| Quiz | 2 | 12 |
| Security | 2 | 0 |

Classification: no failure caused by the Battle changes was identified; the failing test classes are outside the source files changed in this hardening. The same 56-failure/54-error counts and the same affected non-Battle areas were present in the earlier full-suite run before this hardening, so these are pre-existing relative to this task. A clean Git-baseline run was not performed, so attribution against an untouched repository remains **unknown**. Some error output identifies test-database/fixture conditions (including missing `EXAM_RESULTS` and repeated unique `course_registrations` setup); the full set was not repaired because those modules are out of scope.

## Deployment and rollback

1. Confirm the live Railway replica count. Keep the current simple broker only under a single-instance constraint; do not scale out on the assumption that STOMP state is shared.
2. Run the PostgreSQL Testcontainers tests with Docker active.
3. Inspect production index definitions and duplicate leaderboard keys using approved read-only queries. Do not execute the provided migration before this check and a staging run.
4. On an approved PostgreSQL environment, run the additive SQL statements outside a transaction, then verify the resulting indexes and their validity. No Battle data is deleted or rewritten by this migration.
5. Deploy the application only after these checks; no deploy was performed in this task.

Rollback the application by redeploying the prior application artifact. The non-unique indexes may safely remain. If removal is required and the indexes were created by this script, drop only those indexes with `DROP INDEX CONCURRENTLY IF EXISTS <index_name>` after confirming they were not pre-existing. No table or Battle data rollback is required.

## Remaining risks

- PostgreSQL Testcontainers and actual Supabase behavior remain unverified until run in an environment with Docker/PostgreSQL and then, separately, through an approved production verification.
- Existing duplicate leaderboard records require reconciliation; the code fails explicitly rather than mutating them.
- Multi-instance STOMP/reconnect remains unsupported until the actual replica count is confirmed and a shared realtime/session design is approved.
- The full project test suite remains red in the same unrelated areas described above.
