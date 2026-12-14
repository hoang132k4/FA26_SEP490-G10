# JEPS Battle Gameplay Specification

## Evidence and status

This specification reconstructs behavior from the current Battle services, state models, arena integration, and tests. It records current behavior; it is not permission to change gameplay. The Supabase schema and live deployment were not accessed. When source paths disagree, the discrepancy is listed instead of silently choosing a new rule.

## Modes and initialization

- PvP room modes are `1V1` and `TEAM`.
- `1V1` always has capacity two. Private Team rooms accept 2-8 players; matchmaking Team rooms require an even capacity from 2-8.
- A private room starts `WAITING`, with the creator as host. Its room code is six characters from `ABCDEFGHJKLMNPQRSTUVWXYZ23456789`.
- Matchmaking uses public rooms marked by `settings.matchmaking=true`; queued players are automatically ready. A room starts a match when its capacity is reached.
- PvP match initialization uses 10 questions and a 300-second match duration. Actual question count is capped by available valid questions.
- AI match requests accept 1-30 questions and 30-900 seconds; defaults are 10 questions and 300 seconds. Difficulty values are `EASY`, `NORMAL`, `HARD`, and `EXPERT`.
- PvP selects active JLPT questions with valid options, shuffles the candidates, snapshots prompts/options/answer keys, and uses the configured JLPT level (currently defaults to N5).
- For 1V1, both participants receive the same question IDs and snapshots. Team mode allocates distinct source questions to each participant. AI mode selects valid questions in question-bank ID order and gives the same question IDs to the human and AI.
- Question snapshots remain fixed for the duration of a match. Correct-answer snapshots are server-side state and must never be exposed by state endpoints.

## Answer and progression behavior

- The server checks match membership/status, question membership and sequence, answer option validity, and the whole-match deadline.
- The client sends a stable `requestId`. A retry with the same ID returns the stored result; a different request for an already answered question is rejected.
- PvP players advance independently as soon as they answer; they do not wait for the other player. Team players have their own assigned question sequence.
- Human AI-match progression also advances immediately after the human answers. The AI answer is asynchronous and is selected later by the scheduler.
- There is no per-question hard timeout in the current rules. The authoritative deadline is `startedAt + durationSeconds`.
- AI response timing is selected from difficulty profiles:

| Difficulty | Accuracy | Min response | Max response |
|---|---:|---:|---:|
| EASY | 45% | 1,500 ms | 3,000 ms |
| NORMAL | 60% | 1,000 ms | 2,500 ms |
| HARD | 78% | 750 ms | 1,750 ms |
| EXPERT | 88% | 500 ms | 1,250 ms |

## Score and combat

- A correct answer awards the question's snapshotted points; current match creation assigns one point per question.
- Maximum health is 100; each correct attack deals 10 damage.
- PvP health is derived from answer history: each correct answer damages opposing participants, excluding the player's own team in Team mode.
- AI combat is derived from human and AI answer history in question order. If both answer correctly on one question, each loses 10 HP; if one answers correctly, only the opponent loses 10 HP. Incorrect answers deal no damage.
- Score and health are distinct: a correct answer scores even when the combat event is resolved later by the AI action.

## Completion, result, reward, and leaderboard

- PvP can finish after all active players answer all questions, on knockout, on whole-match timeout, or when forfeits determine an outcome.
- AI finishes after both sides complete, on knockout, on whole-match timeout, or on leave/abort handling.
- PvP winners receive the existing `BATTLE_WIN` coin activity through `CoinService`; the reward idempotency key is based on match and user. AI participants never receive rewards; an AI human win uses the existing coin path.
- AI matches are excluded from PvP leaderboard updates. PvP leaderboard periods are all-time, Vietnam-local daily, weekly, and monthly.

## Remaining source differences to preserve

1. `BattleRoundState` stores a shared `currentQuestionIndex`, while actual state endpoints calculate each player's progress from their own persisted answers.
2. AI matches use a different question-selection strategy from PvP.
3. Private Team room sizes may be odd, while Team matchmaking sizes must be even.

The PvP winner policy is now shared by the explicit and timeout/forfeit finalization paths. Entry eligibility still differs by path and is not changed by the shared engine rules.

Do not normalize these differences during the engine replacement without evidence from the intended existing game rules and tests.
