# Battle Arena Root Cause Report

## Summary

The persistence code had two independent JSONB write/read styles: JPA aggregate updates for human answers and native SQL updates for AI data/configuration. AI recovery also read JSONB columns through a separate native snapshot query. This made it difficult to keep the transaction's managed `BattleMatch` instance authoritative.

During the current persistence refactor, a concrete terminal-state loss was identified: AI finalization sets `match_status`, `ended_at`, and possibly the winner on the managed match, then saves the AI participant. The prior AI participant persistence path refreshed/reloaded the match from the database before updating `ai_participants_data`. That refresh could replace the pending in-memory terminal state with the old persisted `IN_PROGRESS` state. The repository then flushed the refreshed state, while publishing a finish event. This can leave a completed game eligible for later scheduler processing.

## Fix applied

- Human answers, AI answers, AI participant progress, and match config now update the same caller-owned, locked `BattleMatch` aggregate using its JPA JSONB mappings.
- The save APIs require the aggregate instance, check that its match ID matches the value being saved, and flush that aggregate without refreshing a second copy.
- AI state recovery clears the persistence context and reloads the mapped aggregate instead of querying JSONB text separately.
- Removed `BattleJsonColumnUpdater`; no native Battle JSONB writer remains.
- Added an H2 regression that finalizes a completed AI match, updates participant JSON, then verifies from a fresh read that match status, end timestamp, winner, and participant status remain persisted.

## Evidence and limits

- `mvn '-Dtest=*Battle*Test' test`: 66 discovered, 60 passed, 6 PostgreSQL tests skipped, 0 failures/errors.
- The finalization regression passes on H2 and reproduces the transaction/lifecycle hazard at the ORM level.
- The original reported stale-read symptom has **not** been proven against PostgreSQL. All PostgreSQL Testcontainers tests are skipped because Docker Engine is unavailable.
- Actual Supabase data/schema and Railway topology were not accessed. No production SQL or deployment was performed.

## Remaining root-cause questions

- Confirm the original browser stale-state symptom against PostgreSQL with fresh transactions and concurrent clients.
- Verify whether production has any existing JSONB differences, duplicate leaderboard keys, or schema constraints before deployment.
- The separate PvP and AI application services still decide parts of answer validation, finish eligibility, rewards, and event publishing. The domain engine is not yet the single authority for every state transition.
