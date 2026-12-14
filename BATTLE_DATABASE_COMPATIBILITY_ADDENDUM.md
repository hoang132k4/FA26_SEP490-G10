# Battle Database Compatibility Addendum

## Scope

This addendum describes the hardening code's compatibility assumptions for the existing JSONB design. It does not replace or overwrite `BATTLE_DATABASE_COMPATIBILITY.md` or other pre-existing database documents.

## Schema and data handling

- The existing `battle_rooms`, `battle_matches`, and `battle_leaderboards` design remains unchanged.
- Match questions, human answers, AI answers, participants, and match configuration continue to be stored through the existing JSONB persistence paths.
- No migration, backfill, SQL write, table recreation, or Supabase/production database operation was performed.
- PostgreSQL Testcontainers are configured for an isolated PostgreSQL 16 instance and `create-drop`; all six tests were skipped because Docker was unavailable.

## Persisted fields now treated as authoritative

1. Validated human answer history supplies human score, correct/wrong counts, and participant progress.
2. Validated AI answer history supplies AI score, correct/wrong counts, and AI progress.
3. `match_config.playerQuestionIds` supplies the stable ordered assignment for TEAM and AI participants and is preserved as written order.
4. `match_config.stateVersion` remains match-wide. Legacy shared cursor fields are removed when the version is initialized or incremented.
5. When a request ID is provided, the answer snapshot includes a `requestResult` object containing the original result fields needed for exact replay.

## Compatibility behavior and cautions

- Legacy non-TEAM, non-AI PvP matches without `playerQuestionIds` may use question snapshot order only when the snapshot count equals configured `questionCount`.
- TEAM and AI matches require valid participant assignment arrays. Missing, duplicate, unresolved, or wrong-count assignment IDs now fail explicitly instead of silently shortening a player's question list.
- Legacy answers that contain a request ID but no saved `requestResult` cannot be replayed exactly and return a conflict. No reconstructed or synthetic result is returned.
- Score/counter aggregates that differ from answer history are logged and normalized from answer history on authoritative service paths. A historical record whose answer JSONB is incomplete may therefore report a lower score than its old aggregate. Inspect existing match data read-only before release; do not assume aggregate-only scores can be safely reconstructed or automatically backfilled.
- Malformed or conflicting answer history is rejected rather than resolved by taking a maximum or silently counting whichever record appears first.

## Safe verification steps

1. Run `mvn -q -Dtest=BattlePostgresIntegrationTest test` with Docker available. The test owns a disposable PostgreSQL container and must not be configured with a production or Supabase URL.
2. Confirm PostgreSQL JSONB fresh-read and concurrent-finalization tests pass before deployment.
3. Separately review read-only counts of matches with missing assignments, missing answer histories, duplicate/conflicting answer rows, and aggregate mismatches. Do not run repair SQL as part of this test.
4. Treat the current H2 results only as H2 verification; no PostgreSQL or Supabase verification has yet occurred.

## Rollback

There are no schema changes to roll back. Roll back only the application code if necessary. Preserve all existing Battle JSONB values; do not truncate, recreate, or delete match data.
