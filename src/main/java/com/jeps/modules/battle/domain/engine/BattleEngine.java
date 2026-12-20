package com.jeps.modules.battle.domain.engine;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class BattleEngine {
    public static final int MAX_HEALTH = 100;
    public static final int DAMAGE_PER_CORRECT_ANSWER = 10;

    private BattleEngine() {
    }

    public static AnswerOutcome resolveAnswer(String answerLabel, String correctLabel, int points) {
        boolean correct = answerLabel != null && answerLabel.equalsIgnoreCase(correctLabel);
        return new AnswerOutcome(correct, correct ? points : 0);
    }

    public static int aiDamagePerCorrectAnswer(int questionCount) {
        if (questionCount <= 0) {
            throw new IllegalArgumentException("AI Battle question count must be positive.");
        }
        return (MAX_HEALTH + questionCount - 1) / questionCount;
    }

    public static String aiMatchResult(boolean scoreTiebreak,int humanScore,int aiScore,
                                       int humanHealth,int aiHealth) {
        if(scoreTiebreak && humanScore!=aiScore) {
            return humanScore>aiScore?"WIN":"LOSE";
        }
        if(humanHealth>aiHealth) return "WIN";
        if(humanHealth<aiHealth) return "LOSE";
        return "DRAW";
    }

    public static PlayerProgress applyAnswer(
            Integer score, Integer correctAnswers, Integer wrongAnswers,
            Integer unansweredQuestions, AnswerOutcome outcome) {
        int nextScore = Math.max(0, score == null ? 0 : score) + outcome.pointsAwarded();
        int nextCorrect = Math.max(0, correctAnswers == null ? 0 : correctAnswers)
                + (outcome.correct() ? 1 : 0);
        int nextWrong = Math.max(0, wrongAnswers == null ? 0 : wrongAnswers)
                + (outcome.correct() ? 0 : 1);
        int remaining = Math.max(0, unansweredQuestions == null ? 0 : unansweredQuestions - 1);
        return new PlayerProgress(nextScore, nextCorrect, nextWrong, remaining);
    }

    public static ScoreSummary summarizeAnswers(List<AnswerRecord> answerRecords, int questionCount) {
        if (questionCount < 0) {
            throw new IllegalArgumentException("Question count cannot be negative.");
        }
        Map<Long, AnswerRecord> byQuestion = new LinkedHashMap<>();
        for (AnswerRecord answer : answerRecords == null ? List.<AnswerRecord>of() : answerRecords) {
            if (answer == null || answer.questionId() == null || answer.correct() == null
                    || answer.pointsAwarded() == null || answer.pointsAwarded() < 0) {
                throw new IllegalStateException("Battle answer history contains an invalid score record.");
            }
            if (!answer.correct() && answer.pointsAwarded() != 0) {
                throw new IllegalStateException("An incorrect Battle answer cannot award points.");
            }
            AnswerRecord previous = byQuestion.putIfAbsent(answer.questionId(), answer);
            if (previous != null && (!previous.correct().equals(answer.correct())
                    || !previous.pointsAwarded().equals(answer.pointsAwarded()))) {
                throw new IllegalStateException(
                        "Conflicting Battle answers exist for the same player and question.");
            }
        }
        if (byQuestion.size() > questionCount) {
            throw new IllegalStateException("Battle answer history exceeds the assigned question count.");
        }

        int score = 0;
        int correct = 0;
        int wrong = 0;
        for (AnswerRecord answer : byQuestion.values()) {
            score = Math.addExact(score, answer.pointsAwarded());
            if (answer.correct()) {
                correct++;
            } else {
                wrong++;
            }
        }
        return new ScoreSummary(score, correct, wrong, questionCount - byQuestion.size());
    }

    public static QuestionProgress resolveQuestionProgress(
            List<Long> questionIds, Set<Long> answeredQuestionIds) {
        List<Long> stableQuestionIds = questionIds == null ? List.of() : questionIds;
        Set<Long> answered = answeredQuestionIds == null ? Set.of() : answeredQuestionIds;
        int index = 0;
        while (index < stableQuestionIds.size()
                && answered.contains(stableQuestionIds.get(index))) {
            index++;
        }
        boolean finished = index >= stableQuestionIds.size();
        return new QuestionProgress(
                index,
                finished ? null : stableQuestionIds.get(index),
                finished);
    }

    public static Map<Long, Integer> calculatePvpHealth(
            List<PvpPlayer> players, List<CorrectAnswer> correctAnswers) {
        Map<Long, Set<Long>> correctQuestionsByUser = new HashMap<>();
        for (CorrectAnswer answer : correctAnswers) {
            if (answer.userId() != null && answer.questionId() != null) {
                correctQuestionsByUser.computeIfAbsent(answer.userId(), ignored -> new HashSet<>())
                        .add(answer.questionId());
            }
        }

        Map<Long, Integer> healthByUser = new HashMap<>();
        for (PvpPlayer defender : players) {
            int incomingHits = 0;
            for (PvpPlayer attacker : players) {
                if (sameUser(defender.userId(), attacker.userId())) {
                    continue;
                }
                if (defender.teamId() != null
                        && (attacker.teamId() == null || defender.teamId().equals(attacker.teamId()))) {
                    continue;
                }
                incomingHits += correctQuestionsByUser
                        .getOrDefault(attacker.userId(), Set.of()).size();
            }
            healthByUser.put(defender.userId(),
                    Math.max(0, MAX_HEALTH - incomingHits * DAMAGE_PER_CORRECT_ANSWER));
        }
        return Map.copyOf(healthByUser);
    }

    public static AiCombatOutcome calculateAiCombat(List<AiAttack> attacks) {
        return calculateAiCombat(attacks, MAX_HEALTH, DAMAGE_PER_CORRECT_ANSWER);
    }

    public static AiCombatOutcome calculateAiCombat(
            List<AiAttack> attacks, int maxHealth, int damagePerCorrectAnswer) {
        if (maxHealth <= 0 || damagePerCorrectAnswer <= 0) {
            throw new IllegalArgumentException("AI Battle health and damage must be positive.");
        }
        Map<AttackKey, AiAttack> uniqueAttacks = new LinkedHashMap<>();
        for (AiAttack attack : attacks == null ? List.<AiAttack>of() : attacks) {
            if (attack == null || attack.questionId() == null || attack.attacker() == null
                    || attack.submittedAt() == null) {
                throw new IllegalStateException("AI Battle combat history contains an invalid attack.");
            }
            AttackKey key = new AttackKey(attack.questionId(), attack.attacker());
            AiAttack previous = uniqueAttacks.get(key);
            if (previous == null || attack.submittedAt().isBefore(previous.submittedAt())
                    || attack.submittedAt().isEqual(previous.submittedAt())
                    && compareAnswerIds(attack.answerId(), previous.answerId()) < 0) {
                uniqueAttacks.put(key, attack);
            }
        }
        List<AiAttack> orderedAttacks = new ArrayList<>(uniqueAttacks.values());
        orderedAttacks.sort(Comparator.comparingInt(AiAttack::questionOrder)
                .thenComparing(AiAttack::questionId)
                .thenComparing(AiAttack::attacker)
                .thenComparing(AiAttack::answerId, Comparator.nullsLast(Comparator.naturalOrder())));

        int humanHealth = maxHealth;
        int aiHealth = maxHealth;
        List<AiAttackOutcome> outcomes = new ArrayList<>();
        int index = 0;
        while (index < orderedAttacks.size()) {
            AiAttack firstAttack=orderedAttacks.get(index);
            int groupEnd = index + 1;
            while (groupEnd < orderedAttacks.size()
                    && orderedAttacks.get(groupEnd).questionId().equals(firstAttack.questionId())) {
                groupEnd++;
            }
            OffsetDateTime eventTime=orderedAttacks.subList(index,groupEnd).stream()
                    .map(AiAttack::submittedAt).max(Comparator.naturalOrder())
                    .orElseThrow();
            int humanHealthBefore = humanHealth;
            int aiHealthBefore = aiHealth;
            int playerAttacks = 0;
            int aiAttacks = 0;
            for (int attackIndex = index; attackIndex < groupEnd; attackIndex++) {
                if (orderedAttacks.get(attackIndex).attacker() == Combatant.PLAYER) {
                    playerAttacks++;
                } else {
                    aiAttacks++;
                }
            }
            aiHealth = Math.max(0, aiHealth - playerAttacks * damagePerCorrectAnswer);
            humanHealth = Math.max(0, humanHealth - aiAttacks * damagePerCorrectAnswer);
            for (int attackIndex = index; attackIndex < groupEnd; attackIndex++) {
                AiAttack attack = orderedAttacks.get(attackIndex);
                boolean targetsAi = attack.attacker() == Combatant.PLAYER;
                outcomes.add(new AiAttackOutcome(
                        attack.answerId(), attack.questionId(), attack.questionOrder(),
                        attack.attacker(), eventTime,
                        targetsAi ? aiHealthBefore : humanHealthBefore,
                        targetsAi ? aiHealth : humanHealth,
                        humanHealth, aiHealth, groupEnd - index));
            }
            if (humanHealth == 0 || aiHealth == 0) {
                break;
            }
            index = groupEnd;
        }
        return new AiCombatOutcome(humanHealth, aiHealth,
                humanHealth == 0 || aiHealth == 0, List.copyOf(outcomes));
    }

    private static int compareAnswerIds(Long first, Long second) {
        if (first == null) {
            return second == null ? 0 : 1;
        }
        return second == null ? -1 : first.compareTo(second);
    }

    public static Long determineOneOnOneWinner(
            List<PlayerStanding> players, Map<Long, Integer> healthByUser) {
        boolean knockout = healthByUser.values().stream().anyMatch(health -> health <= 0);
        if (knockout) {
            List<Long> survivors = healthByUser.entrySet().stream()
                    .filter(entry -> entry.getValue() > 0)
                    .map(Map.Entry::getKey)
                    .toList();
            return survivors.size() == 1 ? survivors.get(0) : null;
        }

        List<PlayerStanding> eligible = players.stream()
                .filter(PlayerStanding::eligible)
                .sorted(Comparator.comparingInt(PlayerStanding::score).reversed())
                .toList();
        if (eligible.size() == 1) {
            return eligible.get(0).userId();
        }
        if (eligible.size() >= 2 && eligible.get(0).score() != eligible.get(1).score()) {
            return eligible.get(0).userId();
        }
        return null;
    }

    public static Long determineTeamWinner(Long forfeitWinnerTeamId, List<TeamStanding> teams) {
        if (forfeitWinnerTeamId != null) {
            return forfeitWinnerTeamId;
        }
        if (teams.isEmpty()) {
            return null;
        }
        List<TeamStanding> ranked = teams.stream()
                .sorted(Comparator.comparingInt(TeamStanding::score).reversed())
                .toList();
        if (ranked.size() > 1 && ranked.get(0).score() == ranked.get(1).score()) {
            return null;
        }
        return ranked.get(0).teamId();
    }

    private static boolean sameUser(Long first, Long second) {
        return first == null ? second == null : first.equals(second);
    }

    public record AnswerOutcome(boolean correct, int pointsAwarded) {
    }

    public record PlayerProgress(
            int score, int correctAnswers, int wrongAnswers, int unansweredQuestions) {
    }

    public record AnswerRecord(Long questionId, Boolean correct, Integer pointsAwarded) {
    }

    public record ScoreSummary(int score, int correctAnswers, int wrongAnswers,
                               int unansweredQuestions) {
    }

    public record QuestionProgress(int index, Long currentBattleQuestionId, boolean finished) {
    }

    public record PvpPlayer(Long userId, Long teamId) {
    }

    public record PlayerStanding(Long userId, int score, boolean eligible) {
    }

    public record TeamStanding(Long teamId, int score) {
    }

    public record CorrectAnswer(Long userId, Long questionId) {
    }

    public enum Combatant {
        PLAYER,
        AI
    }

    public record AiAttack(Long answerId, Long questionId, int questionOrder,
                           Combatant attacker, OffsetDateTime submittedAt) {
    }

    public record AiAttackOutcome(
            Long answerId,
            Long questionId,
            int questionOrder,
            Combatant attacker,
            OffsetDateTime eventTime,
            int defenderHealthBefore,
            int defenderHealthAfter,
            int humanHealth,
            int aiHealth,
            int simultaneousAttackCount) {
    }

    public record AiCombatOutcome(
            int humanHealth, int aiHealth, boolean knockout, List<AiAttackOutcome> attacks) {
    }

    private record AttackKey(Long questionId, Combatant attacker) {
    }
}
