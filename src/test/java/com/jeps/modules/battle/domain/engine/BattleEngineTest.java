package com.jeps.modules.battle.domain.engine;

import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BattleEngineTest {
    @Test
    void aiDamageScalesToSelectedQuestionCountAndCanKnockOut() {
        assertEquals(10, BattleEngine.aiDamagePerCorrectAnswer(10));
        assertEquals(4, BattleEngine.aiDamagePerCorrectAnswer(30));

        List<BattleEngine.AiAttack> attacks=IntStream.rangeClosed(1,25)
                .mapToObj(questionId->new BattleEngine.AiAttack(
                        (long)questionId,(long)questionId,questionId,
                        BattleEngine.Combatant.PLAYER,
                        OffsetDateTime.parse("2026-01-01T00:00:00Z").plusSeconds(questionId)))
                .toList();

        BattleEngine.AiCombatOutcome outcome=BattleEngine.calculateAiCombat(
                attacks, BattleEngine.MAX_HEALTH,
                BattleEngine.aiDamagePerCorrectAnswer(30));

        assertTrue(outcome.knockout());
        assertEquals(0, outcome.aiHealth());
        assertEquals(25, outcome.attacks().size());
    }

    @Test
    void aiDamageRejectsInvalidQuestionCounts() {
        assertThrows(IllegalArgumentException.class,
                () -> BattleEngine.aiDamagePerCorrectAnswer(0));
    }

    @Test
    void aiScoreBreaksTieOnlyWhenQuestionPoolIsExhausted() {
        assertEquals("WIN",BattleEngine.aiMatchResult(true,12,10,20,80));
        assertEquals("LOSE",BattleEngine.aiMatchResult(true,10,12,80,20));
        assertEquals("WIN",BattleEngine.aiMatchResult(true,10,10,80,20));
        assertEquals("LOSE",BattleEngine.aiMatchResult(false,12,10,20,80));
    }
}
