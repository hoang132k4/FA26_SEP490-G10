# Battle Database Compatibility Report

## Schema compatibility

The implementation retains the three existing Battle tables:

- `battle_rooms`
- `battle_matches`
- `battle_leaderboards`

Room and match child data remain in existing JSONB columns. No table, column, constraint, index, or existing record was modified by this code change. No SQL migration was executed, and no production SQL or Supabase connection was used.

## JSONB write/read strategy

- A caller locks and loads the `BattleMatch` row, then passes that same aggregate to the answer/AI persistence adapter.
- The adapter updates the relevant JSON array on that aggregate and calls `saveAndFlush`.
- Repositories reject a child value whose `matchId` does not match the provided aggregate.
- AI REST recovery clears the persistence context and reloads the aggregate through JPA. It no longer reads JSONB text using a separate native query.
- `BattleJsonColumnUpdater` and its native JSONB update path were removed.
- Native SQL remains for non-JSONB operations such as scheduler candidates and PostgreSQL-specific locking/filter queries.

## Verification matrix

| Environment | Result |
|---|---|
| H2 | Battle persistence/finalization tests pass, including the fresh-read terminal-state regression. |
| PostgreSQL Testcontainers | Not verified; all six tests were skipped because Docker Engine is unavailable. |
| Actual Supabase | Not verified; no connection or production query was made. |

H2 results are not presented as PostgreSQL evidence. Run `mvn -Dtest=BattlePostgresIntegrationTest test` with Docker Engine available before relying on PostgreSQL semantics.

## Deployment constraints

The repository does not include complete authoritative production DDL. Verify actual column types, nullability, constraints, indexes, identity behavior, and JSONB shape in an approved staging environment before deployment. Review duplicate leaderboard keys before depending on its concurrency handling. No schema migration is required for this persistence refactor.
