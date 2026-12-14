# Battle Deployment and Rollback

## Deployment determination

No Railway deployment manifest, workflow, CLI output, or replica configuration was available. The production instance count is **unknown** and has not been guessed.

The existing STOMP simple broker and `BattleConnectionService` reconnect/grace state are process-local. Until deployment topology is confirmed, constrain Battle traffic to one application instance. If multiple replicas are required, approve and implement a shared broker/session design before scaling; Redis/RabbitMQ has not been added.

## Preconditions

1. Run `mvn '-Dtest=*Battle*Test' test`.
2. Run `mvn -Dtest=BattlePostgresIntegrationTest test` with a working Docker Engine; current local evidence is H2 only.
3. Verify actual PostgreSQL/Supabase schema and indexes read-only in an approved environment.
4. Confirm the Railway replica count, WebSocket affinity, and restart/reconnect behavior.
5. Test browser refresh and state recovery against a non-production environment.
6. Preserve the previous deployable artifact and review the existing dirty worktree as a release unit.
7. Do not apply the optional additive index migration without staging verification and explicit approval.

## Current readiness

Do not claim production readiness. Full-suite results remain 56 failures and 54 errors, matching the prior baseline; PostgreSQL/Supabase, deployment topology, and browser-driven reconnect have not been verified. The shared engine is not yet the sole owner of all transitions.

## Application rollback

1. Stop promotion of the new artifact.
2. Redeploy the exact previous known-good artifact through the normal release process.
3. Verify Battle REST state/answer paths, STOMP subscriptions, and general health checks.
4. Preserve logs and database state for investigation. Do not reset, restore, drop, or recreate Battle tables as a rollback shortcut.

## Database rollback

This change performs no schema DDL, so it has no database rollback step. Preserve existing rows and JSONB values. If an optional index migration is independently approved and applied later, remove only indexes proven to have been created by that migration, using PostgreSQL-safe concurrent DDL after review.
