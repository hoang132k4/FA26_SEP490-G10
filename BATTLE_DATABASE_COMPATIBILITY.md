# Battle Database Compatibility

## Required persistence contract

Keep the three consolidated Battle tables as the primary storage:

- `battle_rooms`
- `battle_matches`
- `battle_leaderboards`

Only the first two are aggregate JSONB roots. The leaderboard remains relational. Current JPA mappings exist only for `BattleRoom`, `BattleMatch`, and `BattleLeaderboard`. The player, team, question, answer, AI participant, and AI answer classes are JSON values managed by repository adapters; no child `@Entity` tables are present.

## Current mappings observed in source

### `battle_rooms`

Scalar mappings: `room_id`, `room_code`, `host_user_id`, `battle_mode`, `room_status`, `max_players`, `is_private`, `created_at`, `started_at`, and `closed_at`.

JSONB mappings: `settings`, `participants_data`.

### `battle_matches`

Scalar mappings: `match_id`, `room_id`, `battle_mode`, `match_status`, `question_count`, `duration_seconds`, `started_at`, `ended_at`, `winner_user_id`, `winner_team_id`, and `created_at`.

JSONB mappings: `match_config`, `players_data`, `teams_data`, `team_members_data`, `questions_data`, `answers_data`, `ai_participants_data`, and `ai_answers_data`.

### `battle_leaderboards`

Scalar mappings: `leaderboard_id`, `user_id`, `battle_mode`, `period_type`, `period_start`, `period_end`, `matches_played`, `wins`, `losses`, `draws`, `total_score`, `total_correct_answers`, and `updated_at`.

## Persistence approach for the replacement

- Preserve the JSONB aggregate structure and existing records.
- Keep row locking on the aggregate root for every state transition.
- All Battle JSONB writes now mutate the already-locked `BattleMatch` aggregate through its JPA mapping and flush that same aggregate. Answer and AI repositories require the caller to provide that aggregate; they do not reload/refresh a second copy while the transaction may already contain pending lifecycle changes.
- AI REST recovery now clears the persistence context and reloads the mapped aggregate instead of reading JSONB columns through a separate native snapshot query.
- No Battle native SQL JSONB writer/reader remains. Native SQL is still used for bounded scheduler queries, matchmaking filters, and PostgreSQL-specific locking.
- Keep lobby membership and per-match participants inside their existing JSON arrays.
- Keep leaderboard counters in the existing leaderboard table and use transactions/locking without assuming an unverified unique constraint.
- Do not add old child tables or change application/Supabase connection configuration.

An H2 regression guards against the lifecycle hazard where an AI participant write could refresh a stale match after finalization had set `FINISHED`, discarding the pending terminal status. The write now uses the same locked aggregate; a fresh-read test verifies terminal status, end time, winner, and AI participant status after commit. This verifies the current ORM flow on H2 only.

## Schema verification limitation

The repository contains no complete Battle DDL or migration history. It contains only an additive, manual index script. The column list above is based on current JPA annotations and the user-provided schema description; it has **not** been compared with actual Supabase metadata. No production query, migration, or data write was performed.

Before any shared-database rollout, run approved read-only checks against staging/Supabase for column types, nullability, constraints, indexes, duplicates, JSONB shape, and identity behavior. Do not create indexes or constraints until the existing schema has been inspected.

## Migration status

No table/column migration is part of the backend replacement at this point. The existing optional scheduler/leaderboard index script is not applied. Any future DDL must be additive, justified, tested on PostgreSQL, separately reviewed, and accompanied by rollback instructions.

## Verification status

- H2 aggregate persistence/finalization: verified by the Battle test suite.
- PostgreSQL JSONB/locking behavior: not verified. All six Testcontainers cases are skipped because a Docker Engine is unavailable.
- Actual Supabase schema and behavior: not verified. No production connection, SQL, migration, or credentials were used.
