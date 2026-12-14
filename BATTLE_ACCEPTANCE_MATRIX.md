# Battle Arena Hardening Acceptance Matrix

| Scenario | Expected invariant | Test/evidence | Status |
|---|---|---|---|
| Correct/incorrect answer scoring | One validated answer per assigned question contributes its awarded points and answer count. | `BattleEngineTest` score-summary validation; `BattleConsolidatedPersistenceTest` submission/state tests. | PASS — H2/unit |
| Duplicate answer history | Identical duplicate rows count once; conflicting rows or invalid points fail explicitly. | `BattleEngineTest.rejectsConflictingOrInvalidAnswerScoreRecords`; duplicate repository/service cases. | PASS — H2/unit |
| Stale or inflated aggregate | Read and finalization paths use answer-derived score, not the larger stored aggregate. | `BattleConsolidatedPersistenceTest` intentionally seeds incorrect player/AI aggregates and asserts corrected results. | PASS — H2 |
| Same request ID retry | The same match/player/question/request ID and answer returns the saved result, including after finalization; different answer or ID does not create another answer. | `BattleConsolidatedPersistenceTest.committedAiAnswerIsVisibleToFreshStateReadAndDuplicateRequestIsIdempotent`. | PASS — H2 |
| Participant question progress | One participant's answers do not move another's cursor; assigned IDs retain configured order; malformed assignments are rejected. | `BattleServiceImplMatchmakingTest`, `AiBattleServiceImplTest`, and ordered-ID engine cases. | PASS — H2/unit |
| AI answer completion | AI progress is derived separately; human and AI answers do not advance each other's assignment. | `AiBattleServiceImplTest` and consolidated AI persistence cases. | PASS — H2/unit |
| PvP/TEAM health | Each correct question contributes damage once; TEAM members do not damage one another. | `BattleEngineTest.pvpCombatCountsEachCorrectQuestionOnceAndDoesNotDamageTeammates`; service tests. | PASS — H2/unit |
| AI same-question combat | When both sides answer one question correctly, both attacks resolve as one simultaneous question event. | `BattleEngineTest.aiCombatOrdersAttacksAndBothCorrectAnswersDamageBothPlayers`; AI result event tests. | PASS — H2/unit |
| AI out-of-time-order submissions | Combat still follows question order; timestamps cannot reorder question rounds. | `BattleEngineTest.aiCombatFollowsQuestionOrderWhenAnswerTimestampsAreInterleaved`; result-state event ordering test. | PASS — H2/unit |
| Concurrent JSONB answer writes | Concurrent participants preserve each other's persisted answers and fresh reads see committed state. | `BattleConsolidatedPersistenceTest.concurrentPlayersCanSubmitWithoutOverwritingEachOthersJsonAnswers`. | PASS — H2 |
| Leaderboard concurrent finalization | Concurrent matches for one user produce accumulated counters and one update per match. | `BattlePostgresIntegrationTest.concurrentFinalizationSerializesNewLeaderboardRowsAndIsIdempotent`. | NOT VERIFIED — PostgreSQL test skipped without Docker |
| Concurrent AI scheduler execution | Two scheduler workers cannot create duplicate AI answers for one turn. | `BattlePostgresIntegrationTest.separateAiWorkersCannotAnswerSameTurnTwice`. | NOT VERIFIED — PostgreSQL test skipped without Docker |
| Timeout and finalization locking | Timeout and answer/finalization paths serialize; finished matches are not processed again. | H2 timeout/service tests; PostgreSQL finalization tests. | H2 PASS; PostgreSQL NOT VERIFIED |
| Event version gap | Lower-version events are ignored; a gap schedules REST recovery; state reconciles periodically. | Inline script syntax check only; no browser test exercises transport delivery. | PARTIAL — browser behavior NOT RUN |
| Reconnect and browser refresh | REST state after reconnect/refresh restores the latest authoritative scores, progress, and health. | Source path and periodic reconciliation inspected; no browser session executed. | NOT RUN |
| PostgreSQL JSONB and row locking | Native/JPA writes, locking, and fresh-connection reads behave correctly on PostgreSQL. | Isolated Testcontainers suite configured for PostgreSQL 16. | NOT VERIFIED — Docker unavailable |
| Supabase / production behavior | Live deployment behavior matches the isolated tests. | No external database access was performed. | NOT VERIFIED |
| Full project regression | No new failures outside this targeted Battle change. | Full Maven suite: 2,003 tests, 56 failures, 54 errors; previous recorded suite: 1,982 tests, same failure/error counts. No Battle test failure reported. | Existing unrelated failures remain |

## Release gate

Do not treat H2 or JavaScript syntax checks as PostgreSQL or browser verification. Run the PostgreSQL 16 Testcontainers suite and the live browser/reconnect scenarios before production deployment.
