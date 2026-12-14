# JEPS Battle Arena — Complete Repair Report

## 1. Baseline and repository state

- Repository: `FA26_SEP490-G10`
- Branch: `develop`
- Commit at inspection: `3af38f52310b7cb77e5b74bfd21086d4b9fcbba4`
- Initial status: dirty worktree with existing modified/deleted/untracked files; no reset, checkout, stash, clean, pull, merge, or force operation was used.
- Initial `git diff --check`: no whitespace errors.
- Initial worktree preserved, including existing Battle reports, tests, source changes, and unrelated deleted tests.
- No Supabase/production data mutation was performed.
- PostgreSQL access in this task was read-only and only used for metadata plus match 143 identity inspection.

## 2. Confirmed root causes

### 2.1 Question identity mismatch

Confirmed against local runtime evidence:

- Match `143`, mode `AI`, status `FINISHED`.
- The request submitted snapshot ID `3` to `POST /api/battle/matches/143/answers`.
- Backend returned HTTP 409 `Câu hỏi không phải câu hiện tại.`.
- Read-only Supabase inspection showed:
  - `battleQuestionId`/`battle_question_id` values for match 143: `1..10`.
  - Source question IDs: `64,69,70,71,72,73,74,1133,1134,1135`.
  - Human answers: snapshot ID `1`.
  - AI answers: snapshot IDs `1..10`.
  - Player question assignment: IDs `1..10`.
- The backend therefore computed the human player's current snapshot ID as `2`, while the frontend could retain/submit stale snapshot ID `3`.
- This proves that array position, source question ID, and snapshot ID must not be interchanged.

The code-level root cause was that frontend and backend progression logic was consistent in concept but not centralized, and stale frontend state could remain visible/requested after an answer or event race.

### 2.2 Match configuration as a mirror

`match_config.currentQuestionIndex` was not consistently advanced in every answer path and could not be treated as the authoritative question ID. Answer records are the authoritative answer set used to derive current progress. `match_config` is now kept as a progress mirror through `BattleRoundState.advance`.

### 2.3 Animation and HP were separate events

The frontend already had separate `ANSWER_RESULT` and `SCORE_UPDATE` flows. Animation did not prove committed damage. The backend now enriches answer events with stable event IDs and the current question index, while retaining the snapshot score/health event.

The separate event design remains in place because it does not require a broad WebSocket contract rewrite. Authoritative score/HP remains derived and sent with `SCORE_UPDATE`/REST state.

### 2.4 Idempotent retry did not return full combat state

The same-requestId retry could return persisted score/correct answers but did not consistently restore PvP HP and team score. This has been corrected.

## 3. Root causes that could not be reproduced

- Browser-level recreation of the match 143 UI race was not performed in this session.
- PostgreSQL JSONB/lock/concurrency behavior was not verified in isolated PostgreSQL because Docker daemon was unavailable.
- H2 tests cannot prove PostgreSQL or Supabase behavior.
- No two-browser live match was executed against the running local backend.
- Railway replica count and real multi-instance STOMP behavior remain unverified.
- The exact local JVM startup profile/class provenance was not revalidated after the fix.

## 4. Implemented changes

### 4.1 Stable question progression domain rule

File: [BattleEngine.java](./src/main/java/com/jeps/modules/battle/domain/engine/BattleEngine.java)

Added `BattleEngine.resolveQuestionProgress`:

- Accepts stable battle snapshot question IDs.
- Accepts the set of answered snapshot IDs.
- Returns:
  - zero-based array index,
  - current snapshot ID,
  - finished state.
- It does not assume that a snapshot ID equals source question ID or array index.

### 4.2 PvP and TEAM progression

File: [BattleServiceImpl.java](./src/main/java/com/jeps/modules/battle/service/impl/BattleServiceImpl.java)

Changed PvP/TEAM current-question calculation to use the centralized stable-ID progression rule.

After a valid human answer:

- Validates the submitted snapshot ID against the player's current answer-derived position.
- Persists the answer once.
- Updates player counters once.
- Advances `match_config.currentQuestionIndex` and `questionStartedAt` as a mirror.
- Increments `stateVersion`.
- Publishes answer event and score/health snapshot after the transaction commit callback.

### 4.3 AI progression

File: [AiBattleServiceImpl.java](./src/main/java/com/jeps/modules/battle/service/impl/AiBattleServiceImpl.java)

Changed AI and human AI-state progression calculations to use the centralized stable-ID rule.

After a valid AI answer:

- Advances AI progress in `match_config`.
- Keeps answer-derived AI progression as the recovery authority.
- Adds event ID and current question index to `AI_ANSWER_RESULT`.

### 4.4 Idempotent answer retry

File: [BattleServiceImpl.java](./src/main/java/com/jeps/modules/battle/service/impl/BattleServiceImpl.java)

Same `requestId` retry now restores:

- Original correctness.
- Original points.
- Persisted score.
- Correct answer count.
- PvP/TEAM health where applicable.
- Team score where applicable.
- Existing state version.

Different `requestId` for an already answered snapshot remains a 409 conflict.

### 4.5 Event contract

Files:

- [BattleServiceImpl.java](./src/main/java/com/jeps/modules/battle/service/impl/BattleServiceImpl.java)
- [AiBattleServiceImpl.java](./src/main/java/com/jeps/modules/battle/service/impl/AiBattleServiceImpl.java)

Added or retained:

- `eventId`
- `matchId`
- `battleQuestionId`
- `questionOrder`
- `currentQuestionIndex`
- `stateVersion`

to answer/finalization events where applicable.

`ANSWER_RESULT` and `SCORE_UPDATE` remain separate. `SCORE_UPDATE` remains the authoritative HP/score snapshot event; animation never updates HP.

### 4.6 Frontend event reconciliation

File: [arena.html](./src/main/resources/templates/pages/battle/arena.html)

- PvP answer animation now uses the backend event ID when present.
- Existing state-version rejection remains.
- Existing stale-question reconciliation fetches `/state` and resynchronizes the rendered snapshot.
- Visual combat dedupe remains separate from authoritative score/HP state updates.

No Three.js model or arena visual redesign was made.

### 4.7 Tests

Files:

- [BattleEngineTest.java](./src/test/java/com/jeps/modules/battle/domain/engine/BattleEngineTest.java)
- [BattleConsolidatedPersistenceTest.java](./src/test/java/com/jeps/modules/battle/BattleConsolidatedPersistenceTest.java)
- [BattleServiceImplMatchmakingTest.java](./src/test/java/com/jeps/modules/battle/service/impl/BattleServiceImplMatchmakingTest.java)

Added/updated:

- Stable snapshot-ID progression test.
- H2 stale snapshot-ID rejection test.
- State mirror progression expectation updated to the next stable index.

## 5. Question ID/progression contract

The following IDs are now explicitly distinguished:

| Identity | Meaning |
|---|---|
| `questionId` | Source JEPS question database ID |
| `battleQuestionId` | Stable snapshot ID inside one Battle match |
| `questionOrder` | Display order in the match question snapshot |
| `currentQuestionIndex` | Zero-based index into the player's stable snapshot-ID list |

Authoritative current-question rules:

- Build the player's ordered snapshot-ID list.
- Derive answered snapshot IDs from answer JSONB data.
- Skip each consecutive answered snapshot ID.
- The first unanswered snapshot ID is current.
- The first match not answered in sequence is stale and rejected.
- End state is reached after the stable list is exhausted.

The frontend must submit `battleQuestionId`, not source `questionId`, array index, or display order.

## 6. Score and HP contract

### Score

- Backend `BattleEngine` calculates correctness and points.
- Player JSONB counters are updated once under match-row locking.
- Answer JSONB records remain the independent persisted answer authority.
- State reads derive score as the maximum of player aggregate and answer-derived sum until consistency is normalized.

### PvP/TEAM HP

- HP is derived from persisted correct answers.
- Duplicate correct answers for the same snapshot ID do not create duplicate damage.
- Team members do not damage their own team.
- The frontend only renders HP snapshots received from backend/REST.

### AI HP

- AI human combat is derived from human and AI answer records ordered by submission time and question order.
- The engine uses the same 100 HP and 10 damage constants.
- An attack event only describes a committed combat outcome.

## 7. JSONB transaction and persistence design

Existing design remains consolidated in the three Battle tables:

- `battle_rooms`
- `battle_matches`
- `battle_leaderboards`

Answer, player, team, question, and AI JSONB arrays remain in `battle_matches`.

Preserved protections:

- Pessimistic match lock for conflicting state transitions.
- Aggregate refresh after lock acquisition.
- One caller-owned managed `BattleMatch` aggregate.
- JSONB updates in the transaction.
- `saveAndFlush` at answer/write points.
- After-commit event publication.

No legacy physical Battle child table was added.
No existing Battle table was modified or recreated.
No coin/payment/course module behavior was changed.

## 8. WebSocket and frontend state

Implemented in source:

- Event IDs for answer/AI/finalization events.
- State-version fields on answer/score events.
- Stable snapshot IDs in answer events.
- Frontend use of backend event IDs for PvP animation.
- Three.js animation remains visual-only.

Not verified:

- Live SockJS/STOMP delivery.
- Browser handling of missed/reordered events.
- Real browser refresh/reconnect.
- Real multi-tab behavior.
- Railway replica topology.

## 9. AI/PvP/TEAM behavior

### AI

- Centralized stable-ID progression.
- AI answer is persisted once per AI participant/snapshot pair.
- AI state derives progress and combat from persisted JSONB.
- AI/finalization events include state/version identifiers.

### PvP

- Match-row locking serializes answer updates.
- A valid answer advances only that player's answer-derived position.
- Same requestId is idempotent.
- A different requestId for the same snapshot is rejected.

### TEAM

- Existing team membership mapping remains.
- Team score remains part of answer result and score event.
- Team HP mapping remains driven by team membership and persisted correct answers.

## 10. Tests executed

### Focused tests

Command:

```powershell
mvn '-Dtest=BattleEngineTest,BattleConsolidatedPersistenceTest' test
```

Result:

- 24 tests
- 24 passed
- 0 failed
- 0 errors
- H2 only

### Complete Battle suite

Command:

```powershell
mvn '-Dtest=*Battle*Test' test
```

Result:

- 68 tests
- 62 executed and passed
- 6 PostgreSQL Testcontainers tests skipped
- 0 failures
- 0 errors

The 6 skipped tests could not start because Docker daemon is unavailable.

### Full project regression

Command:

```powershell
mvn test
```

Result:

- 2,000 tests
- 56 failures
- 54 errors
- 6 skipped

No new Battle test failure was found in this run.

The failure counts match the historical baseline:

- 56 failures
- 54 errors
- 6 skipped

The added/updated tests increased the total test count from 1,998 to 2,000.

Known unrelated baseline examples include Authentication, Course/Exam/Quiz/Flashcard/Security fixture/database issues. Those modules were not modified to force the suite green.

## 11. PostgreSQL verification status

### H2

Verified:

- Consolidated JSONB test behavior.
- Idempotent request test.
- Stale snapshot rejection.
- State mirror progression.
- Existing battle domain/race tests.

### PostgreSQL read-only metadata

Verified:

- PostgreSQL `17.11`.
- Database `postgres`.
- Schema `public`.
- Existing Battle table names:
  - `battle_rooms`
  - `battle_matches`
  - `battle_leaderboards`
- Match 143 JSONB snapshot-ID/answer-ID structure.

No database write was executed.

### Isolated PostgreSQL

NOT VERIFIED:

- Docker daemon was unavailable.
- PostgreSQL Testcontainers integration tests were skipped.
- No claim is made that JSONB locking and commit behavior are verified on PostgreSQL.

## 12. Browser verification status

NOT VERIFIED:

- Live two-player answer submission.
- Live 409 stale-ID recovery.
- Live refresh/reconnect.
- Live STOMP event/score reconciliation.
- Live Three.js animation and HP rendering.
- Live AI/browser answer progression.

The browser code was inspected and adjusted to preserve authoritative REST recovery, but no browser click-through or screenshot test was run.

## 13. Acceptance criteria

| ID | Criterion | Status | Evidence/limit |
|---|---|---|---|
| Q1 | First stable snapshot ID loads | IMPLEMENTED / H2 PASS | Domain and stale/answer tests |
| Q2 | Valid answer accepted exactly once | H2 PASS | Idempotency test |
| Q3 | Correct answer advances | H2 PASS | State mirror and consolidated tests |
| Q4 | Incorrect answer advances | CODE-REVIEWED | Existing progress engine applies same sequence |
| Q5 | Old snapshot ID rejected | H2 PASS | Added stale-question test |
| Q6 | Frontend/backend stable ID agree | IMPLEMENTED / BROWSER NOT TESTED | Frontend submits rendered `battleQuestionId` |
| S1 | Score authoritative | H2 PASS | Domain/consolidated tests |
| S2 | Score persists | H2 PASS | Fresh state/read test |
| S3 | Both PvP clients identical | NOT TESTED | Requires live browser/PostgreSQL |
| H1 | Correct answer damage | H2 PASS | BattleEngine combat tests |
| H2 | HP consistent with committed state | IMPLEMENTED / POSTGRESQL NOT TESTED | Answer-derived health code |
| H3 | Refresh restores HP | CODE-REVIEWED / BROWSER NOT TESTED | REST snapshot exists |
| AI1 | AI no duplicate answer | H2 PASS | Existing AI unit/tests |
| AI2 | Human/AI progress synchronized | IMPLEMENTED / LIVE NOT TESTED | Stable answer-derived index |
| P1 | Concurrent PvP answers | IMPLEMENTED / ISOLATED PG NOT TESTED | Existing H2 concurrent test |
| T1 | Team score/damage | H2/DOMAIN PARTIAL | Team tests; live browser not tested |
| W1 | WebSocket authoritative state | IMPLEMENTED / LIVE NOT TESTED | After-commit event code |
| W2 | Old events cannot overwrite state | IMPLEMENTED / LIVE NOT TESTED | State-version and event IDs |
| R1 | Refresh restores state | IMPLEMENTED / LIVE NOT TESTED | REST state endpoints |
| R2 | Reconnect restores state | IMPLEMENTED / LIVE NOT TESTED | Reconnect REST resync |
| F1 | Timeout/answer race safe | CODE-REVIEWED | Match lock/finalization code |
| F2 | Finalization once | H2/UNIT PARTIAL | Existing status and finalization tests |
| F3 | Winner/leaderboard correct | H2/UNIT PARTIAL | Existing leaderboard tests |

## 14. WHAT WAS ACTUAL FIXED VS CODE-REVIEWED

### Implemented and H2-tested

- Stable question progress domain rule.
- PvP/AI code reuse of the stable-ID question rule.
- Stale snapshot-ID rejection test.
- Match config progression mirror after accepted answer.
- Answer and finalization event IDs.
- Idempotent retry HP/team state result.
- Updated stale progression test expectation.

### Implemented but browser/PostgreSQL-not-tested

- Frontend stale-state resynchronization behavior.
- PVP `ANSWER_RESULT` event ID animation dedupe.
- AI/PvP/TEAM answer events and REST snapshot compatibility.
- Concurrent JSONB answer correctness under PostgreSQL.
- Browser refresh/reconnect recovery.

### Verified in isolated PostgreSQL

- None in this environment.

### Verified in browser

- None in this environment.

### Not verified

- Docker/Testcontainers.
- Live local match 143 or other match with two browsers.
- Actual PostgreSQL concurrent answer/lock behavior.
- Supabase commit/read-after-commit.
- Railway replicas and shared STOMP broker.

## 15. Deployment risks

- Do not deploy while PostgreSQL behavior remains unverified if a local process can write Supabase.
- Confirm the actual Spring active profile and loaded build before local verification.
- Confirm Railway replica count; one-process STOMP assumptions are not safe for multi-instance deployment.
- The existing simple broker and in-memory reconnect tracking are process-local.
- Existing full-suite failures are unrelated but must not be ignored or hidden.

## 16. Rollback instructions

Roll back only these source/test/report changes, preserving all pre-existing work:

1. [BattleEngine.java](./src/main/java/com/jeps/modules/battle/domain/engine/BattleEngine.java)
2. [BattleServiceImpl.java](./src/main/java/com/jeps/modules/battle/service/impl/BattleServiceImpl.java)
3. [AiBattleServiceImpl.java](./src/main/java/com/jeps/modules/battle/service/impl/AiBattleServiceImpl.java)
4. [arena.html](./src/main/resources/templates/pages/battle/arena.html)
5. [BattleEngineTest.java](./src/test/java/com/jeps/modules/battle/domain/engine/BattleEngineTest.java)
6. [BattleConsolidatedPersistenceTest.java](./src/test/java/com/jeps/modules/battle/BattleConsolidatedPersistenceTest.java)
7. [BattleServiceImplMatchmakingTest.java](./src/test/java/com/jeps/modules/battle/service/impl/BattleServiceImplMatchmakingTest.java)

Do not use `git reset`, `git checkout`, `git clean`, or `git stash`.

Rollback should be performed by a targeted patch/revert of these files only after confirming no later user edits overlap the same hunks. No database rollback is required because no migration or gameplay data mutation was performed.

## 17. Remaining limitations

- Docker/PostgreSQL verification remains blocked.
- Live browser verification remains blocked.
- Supabase remains production data and was not used for writes.
- Full suite remains red with the historical 56 failures/54 errors/6 skips.
- Railway topology remains unknown.
- No deploy or production configuration change was made.

## 18. Final conclusion

The confirmed question 409 mechanism was that a stale frontend snapshot ID could be submitted while backend answer-derived progress expected the next snapshot ID. The implementation now centralizes stable snapshot-ID progression, advances the match mirror after accepted answers, strengthens idempotent retries, and attaches event IDs/stateVersion to answer and finalization events.

The complete system is **not claimed as fully verified**. Battle H2/domain tests pass, but isolated PostgreSQL and live browser/two-player verification remain critical and unperformed.
