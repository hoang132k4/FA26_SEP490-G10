package com.jeps.modules.battle.domain.engine;

import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BattleEngineTest {
    @Test
    void resolvesCorrectAndIncorrectAnswersWithOneScoringRule() {
        assertEquals(new BattleEngine.AnswerOutcome(true, 3),
                BattleEngine.resolveAnswer("a", "A", 3));
        assertEquals(new BattleEngine.AnswerOutcome(false, 0),
                BattleEngine.resolveAnswer("B", "A", 3));
        assertEquals(new BattleEngine.AnswerOutcome(false, 0),
                BattleEngine.resolveAnswer(null, "A", 3));
    }

    @Test
    void appliesAnswerProgressWithoutNegativeCounters() {
        BattleEngine.PlayerProgress progress = BattleEngine.applyAnswer(
                -2, 1, 0, 3, new BattleEngine.AnswerOutcome(false, 0));

        assertEquals(new BattleEngine.PlayerProgress(0, 1, 1, 2), progress);
    }

    @Test
    void derivesScoreAndCountersFromUniqueAnswerRecords() {
        BattleEngine.ScoreSummary summary=BattleEngine.summarizeAnswers(List.of(
                new BattleEngine.AnswerRecord(10L,true,2),
                new BattleEngine.AnswerRecord(10L,true,2),
                new BattleEngine.AnswerRecord(11L,false,0)),3);

        assertEquals(new BattleEngine.ScoreSummary(2,1,1,1),summary);
    }

    @Test
    void rejectsConflictingOrInvalidAnswerScoreRecords() {
        assertThrows(IllegalStateException.class,()->BattleEngine.summarizeAnswers(List.of(
                new BattleEngine.AnswerRecord(10L,true,2),
                new BattleEngine.AnswerRecord(10L,false,0)),1));
        assertThrows(IllegalStateException.class,()->BattleEngine.summarizeAnswers(
                List.of(new BattleEngine.AnswerRecord(10L,false,1)),1));
    }

    @Test
    void resolvesCurrentQuestionByStableBattleQuestionId() {
        BattleEngine.QuestionProgress first =
                BattleEngine.resolveQuestionProgress(List.of(1L,2L,3L), Set.of());
        BattleEngine.QuestionProgress second =
                BattleEngine.resolveQuestionProgress(List.of(1L,2L,3L), Set.of(1L));
        BattleEngine.QuestionProgress finished =
                BattleEngine.resolveQuestionProgress(List.of(1L,2L,3L), Set.of(1L,2L,3L));

        assertEquals(new BattleEngine.QuestionProgress(0,1L,false),first);
        assertEquals(new BattleEngine.QuestionProgress(1,2L,false),second);
        assertEquals(new BattleEngine.QuestionProgress(3,null,true),finished);
    }

    @Test
    void pvpCombatCountsEachCorrectQuestionOnceAndDoesNotDamageTeammates() {
        List<BattleEngine.PvpPlayer> players = List.of(
                new BattleEngine.PvpPlayer(1L, 10L),
                new BattleEngine.PvpPlayer(2L, 10L),
                new BattleEngine.PvpPlayer(3L, 20L));
        List<BattleEngine.CorrectAnswer> answers = List.of(
                new BattleEngine.CorrectAnswer(1L, 100L),
                new BattleEngine.CorrectAnswer(1L, 100L),
                new BattleEngine.CorrectAnswer(3L, 101L));

        Map<Long, Integer> health = BattleEngine.calculatePvpHealth(players, answers);

        assertEquals(90, health.get(1L));
        assertEquals(90, health.get(2L));
        assertEquals(90, health.get(3L));
    }

    @Test
    void aiCombatOrdersAttacksAndBothCorrectAnswersDamageBothPlayers() {
        OffsetDateTime started = OffsetDateTime.parse("2025-01-01T00:00:00Z");
        List<BattleEngine.AiAttack> attacks = List.of(
                new BattleEngine.AiAttack(1L,1L,1,BattleEngine.Combatant.PLAYER,
                        started.plusSeconds(2)),
                new BattleEngine.AiAttack(2L,1L,1,BattleEngine.Combatant.AI,
                        started.plusSeconds(1)),
                new BattleEngine.AiAttack(3L,2L,2,BattleEngine.Combatant.PLAYER,
                        started.plusSeconds(3)));

        BattleEngine.AiCombatOutcome outcome =
                BattleEngine.calculateAiCombat(attacks);

        assertEquals(90, outcome.humanHealth());
        assertEquals(80, outcome.aiHealth());
        assertFalse(outcome.knockout());
        assertEquals(List.of(1L,2L,3L),
                outcome.attacks().stream().map(BattleEngine.AiAttackOutcome::answerId).toList());
        BattleEngine.AiAttackOutcome first = outcome.attacks().get(0);
        assertEquals(started.plusSeconds(2), first.eventTime());
        assertEquals(BattleEngine.Combatant.PLAYER,first.attacker());
        assertEquals(100, first.defenderHealthBefore());
        assertEquals(90, first.defenderHealthAfter());
    }

    @Test
    void aiCombatFollowsQuestionOrderWhenAnswerTimestampsAreInterleaved() {
        OffsetDateTime started=OffsetDateTime.parse("2025-01-01T00:00:00Z");
        List<BattleEngine.AiAttack> attacks=List.of(
                new BattleEngine.AiAttack(1L,2L,2,BattleEngine.Combatant.PLAYER,
                        started.plusSeconds(1)),
                new BattleEngine.AiAttack(2L,1L,1,BattleEngine.Combatant.AI,
                        started.plusSeconds(2)));

        BattleEngine.AiCombatOutcome outcome=BattleEngine.calculateAiCombat(attacks);

        assertEquals(List.of(1L,2L),
                outcome.attacks().stream().map(BattleEngine.AiAttackOutcome::questionId).toList());
        assertEquals(90,outcome.humanHealth());
        assertEquals(90,outcome.aiHealth());
        assertEquals(started.plusSeconds(2),outcome.attacks().get(0).eventTime());
        assertEquals(started.plusSeconds(1),outcome.attacks().get(1).eventTime());
    }

    @Test
    void aiCombatStopsAfterKnockout() {
        OffsetDateTime started = OffsetDateTime.parse("2025-01-01T00:00:00Z");
        List<BattleEngine.AiAttack> attacks = new ArrayList<>();
        for (int i = 1; i <= 11; i++) {
            attacks.add(new BattleEngine.AiAttack((long)i,(long)i,i,
                    BattleEngine.Combatant.PLAYER,started.plusSeconds(i)));
        }

        BattleEngine.AiCombatOutcome outcome =
                BattleEngine.calculateAiCombat(attacks);

        assertEquals(100, outcome.humanHealth());
        assertEquals(0, outcome.aiHealth());
        assertTrue(outcome.knockout());
        assertEquals(10, outcome.attacks().size());
    }

    @Test
    void simultaneousLethalAttacksResolveAsADrawAndDuplicateAttacksDealDamageOnce() {
        OffsetDateTime started=OffsetDateTime.parse("2025-01-01T00:00:00Z");
        List<BattleEngine.AiAttack> attacks=new ArrayList<>();
        for(int index=1;index<=9;index++) {
            attacks.add(new BattleEngine.AiAttack((long)index,(long)index,index,
                    BattleEngine.Combatant.PLAYER,started.plusSeconds(index)));
            attacks.add(new BattleEngine.AiAttack((long)(index+20),(long)index,index,
                    BattleEngine.Combatant.AI,started.plusSeconds(index)));
        }
        attacks.add(new BattleEngine.AiAttack(10L,10L,10,
                BattleEngine.Combatant.PLAYER,started.plusSeconds(10)));
        attacks.add(new BattleEngine.AiAttack(30L,10L,10,
                BattleEngine.Combatant.AI,started.plusSeconds(10)));
        attacks.add(new BattleEngine.AiAttack(31L,10L,10,
                BattleEngine.Combatant.AI,started.plusSeconds(10)));

        BattleEngine.AiCombatOutcome outcome=BattleEngine.calculateAiCombat(attacks);

        assertEquals(0,outcome.humanHealth());
        assertEquals(0,outcome.aiHealth());
        assertTrue(outcome.knockout());
        assertEquals(20,outcome.attacks().size());
    }

    @Test
    void oneOnOneWinnerUsesKnockoutBeforeScoreAndLeavesScoreTiesUndecided() {
        List<BattleEngine.PlayerStanding> players = List.of(
                new BattleEngine.PlayerStanding(1L, 20, true),
                new BattleEngine.PlayerStanding(2L, 5, true));

        assertEquals(2L, BattleEngine.determineOneOnOneWinner(
                players, Map.of(1L, 0, 2L, 90)));
        assertEquals(1L, BattleEngine.determineOneOnOneWinner(
                players, Map.of(1L, 80, 2L, 90)));
        assertNull(BattleEngine.determineOneOnOneWinner(
                List.of(new BattleEngine.PlayerStanding(1L, 10, true),
                        new BattleEngine.PlayerStanding(2L, 10, true)),
                Map.of(1L, 100, 2L, 100)));
    }

    @Test
    void teamForfeitWinnerTakesPriorityAndEqualScoresRemainDraws() {
        List<BattleEngine.TeamStanding> teams = List.of(
                new BattleEngine.TeamStanding(1L, 100),
                new BattleEngine.TeamStanding(2L, 0));

        assertEquals(2L, BattleEngine.determineTeamWinner(2L, teams));
        assertNull(BattleEngine.determineTeamWinner(null,
                List.of(new BattleEngine.TeamStanding(1L, 10),
                        new BattleEngine.TeamStanding(2L, 10))));
        assertEquals(1L, BattleEngine.determineTeamWinner(null, teams));
    }
}
