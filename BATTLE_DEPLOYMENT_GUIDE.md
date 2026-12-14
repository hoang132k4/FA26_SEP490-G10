# Battle Deployment Guide

## Current deployment status

No deployment was performed. No Railway manifest/workflow, CLI, or replica settings were available in the repository/environment. The actual replica count is unknown.

The current STOMP simple broker and `BattleConnectionService` grace/session maps are process-local. Until shared coordination is explicitly designed and approved, use one application instance for Battle traffic. Do not assume multi-instance delivery or reconnect behavior.

## Before deployment

1. Review the current code and uncommitted changes as one release unit; do not overwrite unrelated user changes.
2. Run Battle tests and full regression; run PostgreSQL Testcontainers with Docker available.
3. Verify the actual schema, JSONB shapes, indexes, constraints and duplicate leaderboard keys in an approved non-production database.
4. Confirm Railway instance count and websocket affinity behavior.
5. Validate authentication, room/match subscriptions, browser refresh and reconnect.
6. Confirm the previous application artifact is available for rollback.
7. Do not apply the optional additive index script without staging verification and approval.

## Local test/run

Use the existing project Spring Boot/Maven setup and the user's local environment variables. Do not place credentials in this document or source control. For integration tests use the disposable PostgreSQL Testcontainers profile; it does not need Supabase credentials.

## Readiness statement

The backend replacement is not yet complete or production-ready. PostgreSQL/Supabase behavior, Railway topology, and post-replacement regression results must be verified before deployment.
