-- Additive, non-unique indexes for bounded Battle sweeps and leaderboard lookups.
-- This file is intentionally not executed by the application or by this change.

CREATE INDEX CONCURRENTLY IF NOT EXISTS idx_battle_matches_due_timeout
    ON battle_matches (
        (started_at + duration_seconds * INTERVAL '1' SECOND),
        match_id
    )
    WHERE match_status = 'IN_PROGRESS'
      AND started_at IS NOT NULL;

CREATE INDEX CONCURRENTLY IF NOT EXISTS idx_battle_matches_ai_sweep
    ON battle_matches (match_id)
    WHERE match_status = 'IN_PROGRESS'
      AND room_id IS NULL;

CREATE INDEX CONCURRENTLY IF NOT EXISTS idx_battle_leaderboards_lookup
    ON battle_leaderboards (user_id, battle_mode, period_type, period_start);
