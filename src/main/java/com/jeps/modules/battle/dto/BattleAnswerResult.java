package com.jeps.modules.battle.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record BattleAnswerResult(
        Long matchId,
        Long battleQuestionId,
        boolean isCorrect,
        int points,
        int score,
        int correctAnswers,
        Integer teamScore,
        Integer humanHealth,
        Integer aiHealth,
        long stateVersion
) {}
