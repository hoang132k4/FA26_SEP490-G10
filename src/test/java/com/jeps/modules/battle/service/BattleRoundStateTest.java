package com.jeps.modules.battle.service;

import com.jeps.modules.battle.entity.BattleMatch;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class BattleRoundStateTest {
    @Test
    void stateVersionIsIndependentOfThePlayerQuestionCursor() {
        BattleMatch match=BattleMatch.builder()
                .matchConfig(Map.of("mode","AI","roundLifecycle","SHARED_V1",
                        "currentQuestionIndex",2,"questionStartedAt","2025-01-01T00:00:00Z"))
                .build();

        assertEquals(1L,BattleRoundState.initialize(match));
        assertEquals(2L,BattleRoundState.incrementVersion(match));
        assertEquals(2L,BattleRoundState.stateVersion(match));
        assertFalse(match.getMatchConfig().containsKey("currentQuestionIndex"));
        assertFalse(match.getMatchConfig().containsKey("questionStartedAt"));
        assertFalse(match.getMatchConfig().containsKey("roundLifecycle"));
    }
}
