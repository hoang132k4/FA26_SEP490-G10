# JEPS Battle Arena Hardening Report

## Outcome

The post-repair code findings around score authority, answer retries, participant question order, AI combat ordering, and realtime recovery have been addressed in the current working tree. This is a targeted hardening pass; it does not rewrite the three-table JSONB persistence design or alter the coin rules.

The code is **ready for an isolated PostgreSQL integration run**, but PostgreSQL behavior is **not verified** in this environment. Testcontainers skipped all six PostgreSQL tests because Docker was unavailable. No Supabase or production database was accessed.

## Changes and rationale

| Area | Implementation | Root cause addressed |
|---|---|---|
| Score/counters | Human PvP/TEAM/AI and AI scores, answer counts, team totals, final results, and finalization are recalculated from validated answer history. Aggregate fields are synchronized from that source instead of using `max(aggregate, derived)`. | `max()` preserved inflated or stale aggregates, allowing state, winners, and results to disagree. |
| Request replay | The answer JSONB record stores the original immutable `BattleAnswerResult` values when a request ID is supplied. Retry lookup happens before rejecting a finished match and requires matching match/player/question/request ID and answer label. Legacy records without a stored result fail explicitly rather than fabricating one. | Retries could fail after finalization or return a result reconstructed from newer match state. |
| Question order | Progress is derived from each participant's ordered `playerQuestionIds`. Assignment IDs are resolved and validated; malformed or incomplete TEAM/AI assignments are rejected. The ambiguous shared cursor fields are removed while `stateVersion` remains match-wide. | A match-global cursor and silent omission of missing snapshot IDs could misrepresent an individual participant's progress. |
| AI combat | Each correct answer attacks once. Combat resolves in question order, and correct answers by both sides on the same question resolve as simultaneous attacks. Timestamp order does not reorder question rounds; timestamps only describe the grouped event. Duplicate attacks are deduplicated and ties are deterministic. | Timestamp sorting could place a later question before an earlier unanswered AI question, contrary to the recorded gameplay specification. |
| Realtime recovery | The arena deduplicates events, rejects lower versions, requests REST recovery on version gaps, and periodically reconciles match state even while connected. PvP animation no longer has a second competing trigger. | A lost score event could leave a connected browser stale until another event or manual refresh. |
| PostgreSQL fixtures | Integration fixtures now seed valid ordered question snapshots and answer histories whose values match the aggregates used by concurrency/finalization tests. | Aggregate-only fixtures no longer represent the answer-history authority exercised by the service. |

No database migration, table, column, production SQL, Supabase access, or coin business-rule change was introduced by this hardening pass.

## Relevant files

- `src/main/java/com/jeps/modules/battle/domain/engine/BattleEngine.java`
- `src/main/java/com/jeps/modules/battle/service/BattleRoundState.java`
- `src/main/java/com/jeps/modules/battle/service/impl/BattleServiceImpl.java`
- `src/main/java/com/jeps/modules/battle/service/impl/AiBattleServiceImpl.java`
- `src/main/resources/templates/pages/battle/arena.html`
- `src/test/java/com/jeps/modules/battle/domain/engine/BattleEngineTest.java`
- `src/test/java/com/jeps/modules/battle/service/BattleRoundStateTest.java`
- `src/test/java/com/jeps/modules/battle/BattleConsolidatedPersistenceTest.java`
- `src/test/java/com/jeps/modules/battle/service/impl/BattleServiceImplMatchmakingTest.java`
- `src/test/java/com/jeps/modules/battle/service/impl/AiBattleServiceImplTest.java`
- `src/test/java/com/jeps/modules/battle/BattlePostgresIntegrationTest.java`

The repository already contained unrelated dirty changes and untracked reports before this work. Those files were preserved and are not represented as changes from this hardening pass.

## Verification

| Check | Result | Evidence/limit |
|---|---|---|
| Battle unit, service, and integration-test selection | **PASS** | `mvn -q '-Dtest=*Battle*Test,*Battle*IntegrationTest' test`; 72 tests reported, 0 failures, 0 errors, 6 PostgreSQL tests skipped. |
| Inline arena JavaScript syntax | **PASS** | Extracted the Thymeleaf inline script and ran `node --check`. This does not replace browser/WebSocket behavior testing. |
| Full Maven test suite | **FAIL, unchanged failure counts** | 2,003 tests; 56 failures and 54 errors. The earlier recorded suite had 1,982 tests with the same 56 failures and 54 errors. Failures are in Authentication, Course, Exam, Flashcard, Manager Course/Flashcard, Profile, Question, Quiz, and Security tests; no Battle test failure was reported. |
| PostgreSQL Testcontainers | **NOT RUN** | The test class reports all six tests skipped because Docker is unavailable. H2 results are not PostgreSQL verification. |
| Actual Supabase / production runtime | **NOT VERIFIED** | No credentials, connection, or production database was used. |
| Live browser, STOMP reconnect, and dropped-event recovery | **NOT RUN** | No browser session was available in this verification. |

## Remaining risks and required follow-up

1. Run `mvn -q -Dtest=BattlePostgresIntegrationTest test` on a machine with Docker enabled. This test uses an isolated PostgreSQL 16 Testcontainer with `create-drop`; it must not be pointed at Supabase or production.
2. Execute browser scenarios for a dropped `SCORE_UPDATE`, duplicate/reordered events, reconnect, refresh, PvP damage, and AI completion. The JavaScript syntax check does not demonstrate runtime behavior.
3. Before release, inspect existing finished and active match JSONB for aggregate/answer-history mismatches and invalid participant assignment maps using a read-only procedure. The new source of truth is answer history; finalization normalizes aggregates to it. Do not silently backfill or overwrite old data without reviewing affected records.
4. Legacy request records without a stored `requestResult` cannot provide exact retry replay and return a conflict. They are intentionally not given a success-shaped fallback.
5. The full-suite failures remain outside the Battle scope and were not altered to make the suite pass.

## Deployment and rollback

- There are no new environment variables, schema changes, or migration steps.
- Deploy the application code normally after the isolated PostgreSQL suite and browser acceptance scenarios pass.
- Rollback is an application-code rollback only. No database rollback is needed because this change adds no schema objects. Preserve existing rows during rollback; do not delete or rewrite Battle JSONB data.

## Final verdict

**READY FOR ISOLATED POSTGRESQL TEST.** This does not mean PostgreSQL, Supabase, realtime multi-instance behavior, or production readiness has been verified.
