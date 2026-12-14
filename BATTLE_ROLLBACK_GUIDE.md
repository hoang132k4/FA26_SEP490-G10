# Battle Rollback Guide

## Current state

No backend replacement has been deployed and no production SQL or migration has been executed. The existing three Battle tables and records have not been intentionally modified outside the application/test environment.

## Application rollback

1. Stop promotion of the new application artifact.
2. Redeploy the exact previous known-good application artifact using the normal release process.
3. Verify Battle room/state/answer endpoints, STOMP subscriptions, and non-Battle health checks.
4. Preserve logs and database state for investigation; do not reset or restore the Battle tables as a rollback shortcut.

## Database rollback

No table/column DDL is authorized by this replacement plan. If a reviewed future change adds only non-unique indexes, first confirm they were created by that migration and were not pre-existing; remove only those named indexes using PostgreSQL-safe concurrent DDL. Never drop, truncate, recreate, or restore Battle tables to roll back application code.

## Data safety

Do not reverse JSONB writes by overwriting whole rows from stale snapshots. Any data repair must be separately reviewed, backed up, and based on a verified production snapshot.
