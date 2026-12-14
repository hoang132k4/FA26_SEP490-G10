# Battle API Compatibility

## Compatibility requirement

Keep the existing `/api/battle` and `/api/battle/ai` REST URLs, HTTP methods, form-urlencoded request bodies, authentication principal behavior, snake_case answer-result DTO, and STOMP topics. Existing arena UI contracts are the compatibility boundary; do not redesign the frontend.

## REST endpoints

| Method | Path | Inputs | Current use |
|---|---|---|---|
| POST | `/api/battle/rooms` | `mode`, `maxPlayers` | Create private room |
| POST | `/api/battle/matchmaking` | `mode`, `maxPlayers` | Join/create public matchmaking room |
| POST | `/api/battle/rooms/{roomCode}/join` | path `roomCode` | Join private room |
| GET | `/api/battle/rooms/{roomId}` | path | Read room, member only |
| GET | `/api/battle/rooms/{roomId}/state` | path | Room/player snapshot; may contain `matchId` |
| POST | `/api/battle/rooms/{roomId}/leave` | path | Leave room |
| POST | `/api/battle/rooms/{roomId}/ready` | `ready` | Change readiness |
| POST | `/api/battle/rooms/{roomId}/start` | path | Host starts match |
| GET | `/api/battle/rooms/{roomId}/players` | path | Room player display data |
| GET | `/api/battle/matches/{matchId}` | path | Read match |
| POST | `/api/battle/matches/{matchId}/leave` | path | Leave/forfeit active match |
| GET | `/api/battle/matches/{matchId}/result` | path | Completed PvP result |
| GET | `/api/battle/matches/{matchId}/questions` | path | Compatibility alias for state |
| GET | `/api/battle/matches/{matchId}/state` | path | Authoritative PvP state; no-store |
| POST | `/api/battle/matches/{matchId}/timeout` | path | Request server timeout finalization |
| POST | `/api/battle/matches/{matchId}/answers` | `battleQuestionId`, `answer`, optional `responseTimeMs`, `requestId` | Submit human action |
| POST | `/api/battle/matches/{matchId}/finish` | path | Request eligible PvP completion |
| GET | `/api/battle/leaderboard` | optional `mode`, `period` | Read leaderboard |
| GET | `/api/battle/me/overview` | authenticated principal | PvP stats, recent matches, preview |
| GET | `/api/battle/ai/difficulties` | none | AI difficulty profiles |
| POST | `/api/battle/ai/matches` | `jlptLevel`, optional `difficulty`, `questionCount`, `durationSeconds` | Create AI match |
| GET | `/api/battle/ai/matches/{matchId}/state` | path | AI snapshot; no-store |
| GET | `/api/battle/ai/matches/{matchId}/result` | path | Completed AI result |
| POST | `/api/battle/ai/matches/{matchId}/leave` | path | Leave/abort AI match |

Authenticated user IDs are derived from `@AuthenticationPrincipal` using `AuthenticatedUserIdResolver`, not accepted from request parameters.

Human answers in AI matches still use `POST /api/battle/matches/{matchId}/answers`; there is no separate AI-human answer route. The AI answer itself is an internal scheduled action and is not submitted by the browser.

## Important response shapes

- Room responses expose `roomId`, `roomCode`, `hostUserId`, `battleMode`, `roomStatus`, `maxPlayers`, and JSON-backed `participantsData` on direct entity responses. Room state exposes display-ready `players`, `matchmaking`, and optional `matchId`.
- PvP state exposes `matchStatus`, `battleMode`, `questionCount`, `currentQuestionIndex`, `stateVersion`, `playerFinished`, `question`, `answeredCurrentQuestion`, `myAnswer`, `scores`, `matchDeadline`, `matchRemainingMs`, and current timing fields.
- AI state exposes the current human question and progress, `humanScore`, `aiScore`, `humanHealth`, `aiHealth`, `maxHealth`, `combatEvents`, `lastAttack`, `stateVersion`, and timer fields. `aiCurrentQuestionIndex` is an additive recovery field.
- `BattleAnswerResult` uses snake_case JSON names, including `match_id`, `battle_question_id`, `is_correct`, `correct_answers`, `team_score`, `human_health`, `ai_health`, and `state_version`.
- Result endpoints return maps with match status, winner IDs, timestamps, scores, ranks, teams, and duration fields as appropriate.

## STOMP contract

- SockJS endpoint: `/ws/battle`.
- Simple broker prefixes: `/topic`, `/queue`; application prefix: `/app`; user prefix: `/user`.
- Room topic: `/topic/battle/room.{roomId}.event`.
- Match event topic: `/topic/battle/match.{matchId}.event`.
- Match score topic: `/topic/battle/match.{matchId}.scores`.
- Existing event names include `ROOM_PLAYER_JOINED`, `ROOM_PLAYER_LEFT`, `ROOM_READY_CHANGED`, `MATCH_STARTED`, `QUESTION_STARTED`, `ANSWER_RESULT`, `SCORE_UPDATE`, `AI_ANSWER_RESULT`, and `MATCH_FINISHED`. The arena also handles `QUESTION_TIMEOUT` and `QUESTION_CHANGED` for compatibility.
- Match event payloads carry `matchId`; state-changing match events carry `stateVersion`. Scores carry `userId`, score/stat values and `healthByUser`.
- Events are published after transaction commit. The interceptor rejects client SENDs and authorizes room/match subscriptions by persisted membership.

## Verification state

The source and arena template were inspected. No new API contract is authorized by the backend replacement. A contract test suite and browser-level compatibility check remain required before declaring the replacement complete.
