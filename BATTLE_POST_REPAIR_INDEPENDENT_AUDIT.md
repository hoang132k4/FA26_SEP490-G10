# JEPS Battle — Post-Repair Independent Code Audit

## Scope and evidence boundary

- Reviewed the current working tree at `develop`, HEAD `3af38f52310b7cb77e5b74bfd21086d4b9fcbba4`, six commits behind `origin/develop`.
- The worktree was already substantially dirty: Battle source/repository/controller/test files were modified, several files were deleted, and many reports/migrations were untracked. Those changes were preserved. `git diff --check` was clean at audit start.
- This is a source-and-test audit, not a live reproduction. No application was launched, no browser/WS session was exercised, no tests were run, and no database was queried or changed during this audit.
- The only file created for this request is this report. No existing report, source, test, database record, branch, index, or commit was changed.
- Line numbers below refer to the current working-tree files.

## A. Verified correct implementations

### Progression and question identity

1. **Progress is participant-scoped in the answer-derived paths, not a match-global cursor.**
   - PvP/TEAM state and submission use `currentQuestionIndexForPlayer`, which builds the participant's assigned snapshot-ID list and filters answers by `userId`: `BattleServiceImpl.java:419-422, 660-670, 815-875`.
   - AI state filters human answers by human `userId` and AI answers by `aiParticipantId` before deriving each index: `AiBattleServiceImpl.java:123-165, 229-295`.
   - Consequently, a human answer does not advance another human's derived cursor; an AI answer does not count as a human answer, and vice versa, on the normal service paths.
2. `questionsForPlayer` walks the configured ID list in its stored order and resolves each ID to its snapshot. It does not sort IDs numerically. Snapshot ID gaps/non-sequential IDs therefore do not themselves alter order: `BattleServiceImpl.java:846-862`; AI counterpart `AiBattleServiceImpl.java:229-246`.
3. `resolveQuestionProgress` advances only over a contiguous answered prefix. A later answered ID cannot skip an unanswered earlier ID: `BattleEngine.java:36-49`. Normal submission also rejects a non-current snapshot ID: `BattleServiceImpl.java:660-672`.
4. TEAM uses per-member assignment/progress, not one shared team cursor. `createQuestionSnapshots` creates separate assigned snapshot lists for team members; the match only completes when all active players' `unansweredQuestions` reach zero (unless timeout/knockout/forfeit finalizes it): `BattleServiceImpl.java:1469-1539, 762-768`. Thus “completed question” means that particular player answered their next assigned question; there is no cross-member round barrier.
5. The general `/api/battle/matches/{matchId}/answers` endpoint is used for human submissions in both PvP/TEAM and AI matches. The UI renders and submits `battleQuestionId` rather than source `questionId`: `BattleController.java:106-116`; `arena.html:2391-2393, 3146-3175`.

### Locking, persistence, combat, and events

- The answer path runs in a transaction, obtains `PESSIMISTIC_WRITE` on the `battle_matches` row, then refreshes the managed match before reading mutable state: `BattleServiceImpl.java:580-600`; repository lock: `BattleMatchRepository.java:46-48`.
- Human answer, player aggregate, and JSONB updates use that match transaction. Repository methods replace the corresponding JSON array and `saveAndFlush`; `BattleMatch` uses `@DynamicUpdate` and JSONB mappings: `BattleAnswerRepository.java:46-70`, `BattleMatchPlayerRepository.java:43-60`, `BattleMatch.java:13-49`.
- AI scheduling uses bounded pages and rechecks under the same match-row lock inside a `TransactionTemplate`; the AI answer existence check occurs after lock acquisition: `AiBattleServiceImpl.java:430-473, 529-545`. A JVM-level `synchronized` is present, but duplicate protection across instances comes from the row lock/recheck, not that modifier.
- PvP/TEAM HP is **derived**, not persisted as a separate HP field. Correct answers are deduplicated by `(userId, battleQuestionId)` before damage is counted, and teammates are excluded: `BattleServiceImpl.java:535-572`; `BattleEngine.java:52-82`.
- Answer, score, AI-answer, and match-finished messages are registered for `afterCommit` on the normal transactional path: `BattleServiceImpl.java:751-761, 1728-1740`; `AiBattleServiceImpl.java:593-608, 919-933`.
- `stateVersion` is a match-level monotonic counter on answer/AI-answer/finalization transitions. The browser rejects strictly lower versions, and accepts equal versions: `BattleRoundState.java:31-58`; `arena.html:2352-2359`.
- Refresh/reconnect obtains a REST snapshot after a successful STOMP connection: `arena.html:1700-1733, 2474-2494, 2714-2741`. This is a real recovery path, but it does not cover every missed-event case while a socket remains connected (Finding B4).

## B. Remaining defects

### B1. Score has no single authority; `max()` can preserve a wrong score — **HIGH**

**Confirmed code behavior; actual corrupted rows were not reproduced in this audit.**

- PvP/TEAM state returns `max(players_data.score, sum(answer points))`: `BattleServiceImpl.java:488-493`. Same-request retry does the same: `:608-642`.
- AI state/result similarly return `max(human aggregate, answer sum)` and `max(AI aggregate, AI answer sum)`: `AiBattleServiceImpl.java:205-206, 715-730, 383-384`.
- An inflated aggregate therefore wins over a lower, answer-derived total. Conversely, finalization/winner selection, match results, team totals, leaderboard totals and rewards read aggregates directly: `BattleServiceImpl.java:918-964, 1284-1334, 1400-1424, 1554-1574, 1608-1615`; AI finalization also stores `max()` into the human aggregate: `AiBattleServiceImpl.java:650-680`.
- PvP scoreboard `correctAnswers`/`wrongAnswers` are aggregate values while score may be answer-derived/max, so the response can be internally inconsistent. Team score is recomputed from player aggregates, not answer records.
- `max()` is not reconciliation: it cannot detect which side is wrong and can preserve an inflated value through refresh, result, leaderboard and reward paths.

**Minimal correction:** define one authoritative score source per mode, normalize or reject aggregate/answer mismatches under the locked match transaction, and use that same source for state, result, winner, team totals, rewards and leaderboard updates. Add mismatch/rollback cases before changing behavior.

### B2. Same-request retry is only conditionally idempotent and does not return the original result — **HIGH**

- `submitAnswer` checks `matchStatus == IN_PROGRESS` before looking up an existing answer: `BattleServiceImpl.java:595-602`. A retry after finalization returns 409 instead of the committed result.
- When active, the same request ID returns the stored correctness/points but reconstructs score, health, team score and `stateVersion` from *current* state: `:603-642`. These values can differ from the original response after other submissions or finalization. No original full result/version/combat snapshot is persisted with the answer.
- Duplicate scope is effectively `(matchId, battleQuestionId, userId)` with `requestId` compared inside that answer snapshot. A different request ID for an already answered tuple is rejected; the answer repository replaces rather than appends a duplicate for that tuple: `:601-644`; `BattleAnswerRepository.java:46-70`.
- The existing H2 test checks one answer, score/points equality and rejection with a different ID; it does not assert exact full-result equality, retry after match progression/finalization, or combat outcome equality: `BattleConsolidatedPersistenceTest.java:71-122`.

**Minimal correction:** look up the idempotency record before rejecting terminal status, and persist the immutable original response fields (or a canonical result reference) alongside the answer. Test same ID after progression, finalization, and a lost-response retry; test a different ID for the same answer tuple.

### B3. AI combat ordering is not a strict ordering of individual attacks — **HIGH**

- `calculateAiCombat` chooses the **later** of the human and AI submission timestamps for a question (`latestAttackTime`), then applies both correct attacks from that question together at that later time: `BattleEngine.java:85-135, 167-177`.
- If two attacks on the same question straddle another question's attack, grouping them at the later timestamp can reorder the first attack relative to the intervening one. Since combat stops at knockout, the event order can affect which later attacks appear in the outcome.
- Sort ties use only `questionOrder`, with no final stable key. Equal timestamps plus duplicate/null-equivalent order data can therefore depend on input ordering. Postgres timestamp precision can also collapse close timestamps; no collision/tie test exists.
- REST `combatEvents`/HP are recalculated from those records (`AiBattleServiceImpl.java:741-815`), while `AI_ANSWER_RESULT` carries correctness/points/index/version but no committed HP/combat outcome (`:597-608`). The event stream is therefore not a persisted replay of the exact combat result.
- Existing `aiCombatOrdersAttacksAndBothCorrectAnswersDamageBothPlayers` tests a single same-question simultaneous round and one later round; it does not cover interleaved answers, timestamp collisions, duplicate order values, or parity between event snapshots and later REST state: `BattleEngineTest.java:68-91`.

**Minimal correction:** define the game rule for separate human/AI answer times. If attacks are individual events, calculate and persist/order each attack independently with a deterministic tie-breaker; if a question is intentionally simultaneous, explicitly model that round outcome and ensure all clients consume the committed result. Add interleaving, collision, knockout-boundary, and refresh-parity tests.

### B4. A missed score event is not always recovered while realtime appears connected — **MEDIUM**

- The browser polls `/state` while disconnected or after the local player has answered and is waiting. When realtime is connected and the local player has not answered, it clears `statePoll`: `arena.html:2853-2863`.
- `SCORE_UPDATE` applies the incoming user's score/health only. `ANSWER_RESULT` marks/animates an answer but does not refresh the whole score/HP snapshot: `:2108-2157, 2163-2195`.
- Thus if a `.scores` message is missed while the STOMP socket still reports connected, an active player who has not submitted their own answer may retain stale scoreboard/HP until another event, state refresh, or browser refresh. The REST snapshot can recover it, but no guaranteed polling/sequence-gap trigger runs in that state.
- `acceptStateVersion` rejects `< current` but accepts `== current`; it cannot detect a missing intermediate event from version gaps, and `eventId` is not a recovery mechanism.

**Minimal correction:** make each authoritative event carry a complete versioned state delta/snapshot, detect version gaps, or periodically reconcile REST state even when STOMP is connected. Test dropped `SCORE_UPDATE`, reordered `.event`/`.scores`, equal-version duplicate, reconnect, and refresh.

### B5. `match_config.currentQuestionIndex` is a last-writer mirror, not a match-wide truth — **MEDIUM**

- Every participant calls `BattleRoundState.advance` with their own `currentIndex + 1`; the same top-level `currentQuestionIndex` is overwritten by whichever human or AI answer commits last: `BattleServiceImpl.java:707-710`; `AiBattleServiceImpl.java:589-590`; `BattleRoundState.java:38-44`.
- The actual REST progress paths correctly derive a participant-specific index from answer records, so this global value is not the authoritative cursor there. However, the stored config can contradict another participant's progress and the repair report describes it too broadly as a progress mirror.
- The AI UI also receives separate `currentQuestionIndex` and `aiCurrentQuestionIndex`, while answer events publish the acting participant's index. Any generic consumer of the top-level config value would be ambiguous.

**Minimal correction:** remove the unused global mirror or store per-participant progress under explicit user/AI keys. Keep `stateVersion` match-wide. Test a human and AI at different indices and two PvP players answering at different speeds.

## C. Potential defects requiring reproduction

1. **Realtime reconnect after abrupt transport loss — MEDIUM, UNCONFIRMED.** `connectRealtime` retries through the STOMP error callback and refreshes state after a successful connection (`arena.html:1683-1745`). No explicit transport-close handler is visible in this path. Verify actual SockJS/STOMP behavior on browser refresh, network drop, and server restart; capture whether the error callback fires and whether REST state is fetched after resubscription.
2. **Old/equal-version events and animations — MEDIUM, HIGH CONFIDENCE.** Lower versions are ignored, but equal versions are accepted (`arena.html:2352-2359`). A duplicate same-version `ANSWER_RESULT` can reach the animation branch unless the scene's event-ID dedupe handles that exact path. Verify duplicate/reordered delivery against actual scene dedupe and match advancement. `eventId` alone does not establish order.
3. **Malformed question assignment/snapshot data — LOW, UNCONFIRMED.** `questionsForPlayer` silently omits assigned IDs absent from the question map (`BattleServiceImpl.java:846-862`). That can shorten a player's order and make the index appear finished early. Normal creation writes matching lists; no corruption/partial-JSONB case was reproduced.
4. **PostgreSQL locking and JSONB behavior — UNVERIFIED.** Source uses a pessimistic row lock, refresh, managed JSONB aggregate writes and flushes; the Testcontainers suite is configured for PostgreSQL 16, but the prior repair report records its six PostgreSQL tests as skipped because Docker was unavailable. No PostgreSQL evidence was produced in this audit.

## D. Incorrect or overstated assumptions in `BATTLE_COMPLETE_REPAIR_REPORT.md`

1. **“The code-level root cause” was the frontend retaining stale ID 3.** Prior read-only DB evidence (as recorded by that report) supports that ID 3 was submitted while the human's next snapshot was ID 2. It does **not** establish why the browser sent ID 3 or prove a frontend race; no browser timeline was captured. That causal explanation should remain suspected, not confirmed.
2. **“Same-requestId retry is idempotent” is too broad.** It only succeeds while the match remains `IN_PROGRESS`, and its response is reconstructed from current state rather than reproducing the original full committed result (`BattleServiceImpl.java:595-642`).
3. **“Answer records remain the independent persisted answer authority” conflicts with `max()`.** State reads let an inflated aggregate override the answer-derived sum, while results/winner/leaderboards use aggregate values. There is no single enforced authority (`BattleServiceImpl.java:488-493, 1284-1334, 1608-1615`; `AiBattleServiceImpl.java:205-206, 715-730`).
4. **“AI HP ... ordered by submission time and question order” is incomplete.** Both sides' answers for one question are grouped at the later timestamp, and ordering has no final tie-breaker (`BattleEngine.java:85-135, 167-177`).
5. **Event IDs/state versions do not prove complete event consistency or recovery.** The client accepts equal versions, has separate event and score subscriptions, and does not continuously fetch REST state for an active unanswered PvP client when realtime reports connected (`arena.html:2108-2165, 2352-2359, 2853-2863`).
6. **H2 persistence tests are useful but do not verify PostgreSQL.** The report correctly discloses this limitation; the Postgres test class is configured to create/drop an isolated container database but was not executed in the previous reported run.

## E. Exact code references and call-path summary

| Concern | Current path / references |
|---|---|
| Human answer | UI `submitAnswer` → `POST /api/battle/matches/{id}/answers` (`arena.html:3146-3175`) → `BattleController.submitAnswer` (`BattleController.java:106-116`) → `BattleServiceImpl.submitAnswer` (`BattleServiceImpl.java:581-773`) → row lock/refresh, participant-scoped stable ID validation, answer/player JSONB writes, version increment → after-commit `ANSWER_RESULT` and `SCORE_UPDATE`. |
| PvP/TEAM state | `BattleController.getMatchState` → `BattleServiceImpl.getMatchState` (`BattleServiceImpl.java:382-456`) → assigned snapshot list and user-filtered answer-derived index (`:815-875`) → score/health DTO (`:461-534`). |
| AI answer | Human uses the same Battle answer endpoint; AI scheduler (`AiBattleServiceImpl.java:430-473`) → locked `processAiAnswerForMatch` (`:455-478`) → participant-scoped progress and `processAiForMatch` (`:529-608`) → JSONB writes → after-commit `AI_ANSWER_RESULT`. |
| AI state/result | `AiBattleController.state/result` → `AiBattleServiceImpl.getAiMatchState/getAiMatchResult` (`AiBattleServiceImpl.java:123-225, 353-402`) → human and AI answer lists filtered separately → answer-derived progress and recalculated combat. |
| Timeout/finalization | `BattleTimeoutService` selects a bounded due batch (`BattleTimeoutService.java:22-31`) → `BattleServiceImpl.finalizeTimedOutMatch/finalizeExpiredMatch` (`BattleServiceImpl.java:798-809, 1353-1393`) or AI finalizer (`AiBattleServiceImpl.java:622-687`) → status/leaderboard/reward updates → after-commit finish event. |
| JSONB mapping | All match children remain JSONB on `battle_matches` (`BattleMatch.java:13-49`). The audit found no evidence in source of old child tables being used by these paths. |
| Combat/animation | PvP damage derives from correct answer records (`BattleEngine.java:52-82`); browser animation is driven by `ANSWER_RESULT` (`arena.html:2163-2195`). Authoritative HP arrives in `.scores` or REST state, not from the animation. AI combat/REST is recalculated from answer timestamps (`AiBattleServiceImpl.java:741-815`). |
| Reconnect/REST fallback | `connectRealtime` subscribes then calls the relevant state endpoint (`arena.html:1700-1733`); fallback polling is conditional (`:1685-1690, 1736-1744, 2853-2863`). |

## F. Risk classification

| Finding | Severity | Confidence |
|---|---|---|
| B1 — divergent score authority and `max()` preserving inflated values | HIGH | Confirmed code path; live bad aggregate not reproduced |
| B2 — retry after finalization rejected; retry response not original snapshot | HIGH | Confirmed code path |
| B3 — AI attacks grouped/reordered and incomplete tie-break | HIGH | Confirmed algorithm; gameplay impact needs scenario reproduction |
| B4 — missing score snapshot not always reconciled while connected | MEDIUM | Confirmed recovery gap in control flow |
| B5 — top-level config cursor overwritten across participants | MEDIUM | Confirmed code path; current REST progress does not rely on it |
| C1 — abrupt disconnect reconnect behavior | MEDIUM | Unconfirmed |
| C2 — equal-version duplicate event animation | MEDIUM | Potential; needs browser/scene verification |
| C3 — malformed assignment omission | LOW | Potential only |
| PostgreSQL transaction/JSONB runtime behavior | HIGH verification risk | Not verified; H2 is not evidence of PostgreSQL behavior |

## G. Recommended minimal corrective changes

1. Establish one score authority and use it in live state, final result, winner selection, team aggregation, rewards, and leaderboard writes. Add explicit mismatch handling rather than `max()`.
2. Make idempotency replay the immutable committed answer result before terminal-state rejection; persist only the result fields required for exact replay.
3. Specify AI combat ordering as a game rule and compute/record attack events consistently, with deterministic tie-breaking.
4. Make missed score/HP updates recoverable through version-gap detection or periodic REST reconciliation; test disconnect and event reordering.
5. Replace the shared config cursor with per-participant progress or remove it if it is only a mirror; do not make it an authority.
6. Run the existing isolated Testcontainers suite only against its disposable PostgreSQL container, never Supabase. Preserve `create-drop` isolation; do not run production SQL.

## H. Test-quality audit

### Newly added/introduced test methods

The tests below were inspected in source. “Not run” means this independent audit did not execute them. The prior repair report says the Battle run had 62 executed passes and six PostgreSQL tests skipped; that is historical evidence, not a result of this audit.

| Test(s) | Harness and what it proves | What it does not prove |
|---|---|---|
| `BattleEngineTest.resolvesCorrectAndIncorrectAnswersWithOneScoringRule`; `appliesAnswerProgressWithoutNegativeCounters` | Pure JUnit/domain helper tests; answer scoring/counter arithmetic only. | Service path, transaction, duplicate requests, persistence. |
| `BattleEngineTest.resolvesCurrentQuestionByStableBattleQuestionId` | Pure helper; contiguous ID progression for sequential IDs. | Sparse/non-numeric IDs, assignment corruption, per-user service filtering. |
| `BattleEngineTest.pvpCombatCountsEachCorrectQuestionOnceAndDoesNotDamageTeammates` | Pure helper; duplicate `(user, question)` damage is deduped and same-team damage excluded. | Service persistence, transaction, post-commit state. |
| `BattleEngineTest.aiCombatOrdersAttacksAndBothCorrectAnswersDamageBothPlayers`; `aiCombatStopsAfterKnockout` | Pure helper; one timestamp/order example, simultaneous same-question hit, knockout truncation. | Interleaved same-question attacks, timestamp collisions, tie-break determinism, event/REST parity. |
| `BattleEngineTest.oneOnOneWinnerUsesKnockoutBeforeScoreAndLeavesScoreTiesUndecided`; `teamForfeitWinnerTakesPriorityAndEqualScoresRemainDraws` | Pure winner helper rules. | Whether the service supplies authoritative score/health or commits finalization once. |
| `BattleRoundStateTest.roundAdvanceKeepsTheAnswerTransactionVersion` | Pure helper; advancing preserves the version supplied by the answer transaction. | Multi-participant cursor correctness, persistence, concurrency, event ordering. |
| `BattleQuestionOptionResolverTest.resolvesCanonicalSupabaseQuestionOptionsAndAnswerKey`; `fallsBackToNormalizedOptionsWhenCanonicalAnswerKeyIsUnavailable` | Pure option resolver behavior. | Progression, score, HP, persistence, Postgres. |
| `BattleTimeoutServiceTest.onlyRequestsAndProcessesOneBoundedBatchOfDatabaseSelectedExpiredMatches` | Mockito; asks repository for a page of 100 and invokes finalizer for returned candidates. | SQL deadline selection, index use, real scheduler concurrency, transaction or Postgres. |
| `BattleWebSocketAuthorizationInterceptorTest.allowsAuthenticatedMatchMemberToSubscribe`; `rejectsNonMemberAndUnknownBattleDestinations`; `rejectsAnonymousConnectAndClientSend` | Mockito/interceptor unit tests for auth/subscription guards. | Broker delivery, after-commit ordering, event loss, reconnect, real STOMP. |
| `BattleConsolidatedPersistenceTest.committedAiAnswerIsVisibleToFreshStateReadAndDuplicateRequestIsIdempotent` | SpringBootTest with test profile/H2; calls service, performs duplicate request, then reads state without an enclosing test transaction. | Exact whole-response replay, retry after finalization, Postgres locks. |
| `rejectsStaleBattleQuestionIdInsteadOfAcceptingALaterSnapshot` | H2 service integration; stale ID gets 409 and no answer persisted. | Browser cause of stale ID or Postgres semantics. |
| `concurrentPlayersCanSubmitWithoutOverwritingEachOthersJsonAnswers` | H2, two service calls from separate threads; checks both answers and player scores survive. | PostgreSQL lock semantics or contention across actual app instances. |
| `schedulerUsesBoundedAiBatchesAndSelectsOnlyExpiredDeadlines` | H2 repository query/page behavior and bounded size. | Production index/query plan or PostgreSQL native query behavior. |
| `consecutiveAiAnswersPersistAndIncreasePlayerScore` | H2 service path; consecutive accepted answers and aggregate persistence. | Duplicate retry, score mismatch repair, rollback. Uses `Thread.sleep`, so not a deterministic concurrency test. |
| `pvpMovesEachPlayerForwardImmediatelyAfterAnyAnswer` | H2 service/state path for player progress. | Full TEAM synchronization semantics or PostgreSQL. |
| `pvpFinishesImmediatelyWhenOpponentHealthReachesZero`; `expiredFinalizationUsesKnockoutWinnerBeforePersistedScore` | H2 finalization/combat/winner examples. | Stale score authority, concurrent finalization on PostgreSQL. |
| `aiStateTracksHumanAnswersAndCombatDamageAcrossQuestions`; `aiMatchFinalizesAfterBothSidesFinishTheirQuestions` | H2 AI state/finalization paths. | Combat timestamp interleaving/tie behavior or PostgreSQL. |
| `humanAnswerSurvivesAiProgressPersistenceAndNewStateRequest` | H2 service/repository path with a fresh state request; verifies human and AI records both remain. | Simultaneous multi-instance/Postgres behavior. |
| `aiJsonUpdateFromStaleMatchEntityCannotEraseHumanAnswers` | H2 with separate manually-created EntityManagers/transactions and a fresh verifier; tests distinct JSONB columns with `@DynamicUpdate`. | The actual locked repository service path, PostgreSQL JSONB/locking behavior, same-column stale overwrite. |
| `aiFinalizationKeepsTerminalMatchStateWhenSavingParticipantProgress` | H2 service finalization and post-clear read. | Concurrent finalization and PostgreSQL. |
| `expiredAnswerAndTimeoutFinalizationCannotBothCommit` | H2, concurrent service calls; rejects expired answer while timeout finalizes. | PostgreSQL lock behavior. |
| `jpaAggregateFlushPersistsJsonbAndPreservesUnrelatedConfig` | H2 managed entity flush and clear. | Fresh read after transaction commit (test class transaction remains active), PostgreSQL. |
| `BattleServiceImplMatchmakingTest.matchStateUsesPersistedAnswerToSelectNextQuestionForRestFallback` | Mockito service test; state index/question selected from mocked answer data. | JPA, real transaction, concurrent requests, H2/Postgres. |
| `teamPlayersReceiveTheirOwnQuestionFromSeparateQuestionLists` | Mockito; TEAM player gets their own assignment. | Full team completion across members or persistence/concurrency. |
| `pvpAnswerIsAcceptedWithoutWaitingForOpponentProgress`; `aiAnswerSubmissionDoesNotWaitForAiToAnswer` | Mockito service behavior tests; independent participant answer acceptance. | Database locks, committed state, Postgres. |
| `aiMatchWebSocketDisconnectDoesNotDeactivateOrForfeitPlayer` | Mockito service-level disconnect behavior. | Actual browser reconnect or broker state. |
| `aiMatchAcceptsCurrentQuestionAnswerBeforeWholeMatchDeadline`; `matchDoesNotTimeoutWhenAnIndividualQuestionWouldHaveExpired`; `matchTimeoutUsesTheSelectedWholeMatchDuration` | Mockito deadline/timeout rules. | Scheduler database query/index or concurrent timeout workers. |
| `BattlePostgresIntegrationTest.concurrentFinalizationSerializesNewLeaderboardRowsAndIsIdempotent` | Testcontainers PostgreSQL 16; concurrent real service finalizations, including distinct matches for one user and duplicate finalization. | Was skipped in the previous reported run; cannot be counted as verified. |
| `concurrentJpaAggregateJsonbUpdatesRemainVisibleAfterCommit` | Testcontainers PostgreSQL; concurrent locked JSONB writes and a fresh committed read. | Full `submitAnswer`/AI service transaction or same JSONB column race. Skipped previously. |
| `postgresTimeoutCandidateQueryUsesPersistedDeadlinesAndHonorsLimit` | Testcontainers PostgreSQL native deadline query and page limit. | Production-scale query plan/index effectiveness. Skipped previously. |
| `duplicateLegacyLeaderboardRowsAreReportedWithoutOverwritingThem` | Testcontainers PostgreSQL; duplicate rows cause failure without mutating those rows. | Normal concurrent creation/increment; skipped previously. |
| `concurrentTimeoutWorkersFinalizeOneMatchOnlyOnce` | Testcontainers PostgreSQL; concurrent timeout service calls and one leaderboard update. | Browser/WS event behavior; skipped previously. |
| `separateAiWorkersCannotAnswerTheSameTurnTwice` | Testcontainers PostgreSQL; two service instances run the scheduler path and only one answer is stored. | Multi-host deployment/broker behavior; skipped previously. |

### Test gaps requiring focused coverage

- Score aggregate larger/smaller than answer-derived sum, inconsistent correct/wrong counters, TEAM totals, final winner/reward/leaderboard consistency, and rollback.
- Same-request retry after another player's answer, after match finalization, and after lost HTTP response; assert exact original result fields and no repeated damage.
- Participant-specific AI/PvP/TEAM progression with sparse IDs, a later answer stored across an unanswered earlier ID, and divergent human/AI/team-member indices.
- AI combat interleaving, timestamp collision, deterministic tie-break, and identical committed combat state across answer event, REST refresh, and result.
- Dropped/reordered/duplicate WebSocket events; missing `.scores` recovery while a player is still selecting; browser refresh and reconnect after server restart.
- Execute the existing Testcontainers tests in an isolated Docker-backed environment. Do not treat H2 or mocked tests as PostgreSQL evidence.

## I. Final verdict

# NOT READY FOR ISOLATED POSTGRESQL TEST

This verdict is about acceptance readiness of the current implementation, not whether the repository contains a disposable Testcontainers profile. That profile exists and is configured with PostgreSQL 16 and `create-drop`, but it was not run in this audit; the prior report records Docker as unavailable and the tests as skipped. Before treating PostgreSQL results as acceptance evidence, resolve or explicitly bound the score-authority, idempotent-replay, and AI combat-ordering findings, then run the isolated suite and add the missing cases above. No production/Supabase verification is claimed.
