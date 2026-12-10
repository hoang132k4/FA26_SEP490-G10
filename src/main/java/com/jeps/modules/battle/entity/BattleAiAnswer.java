package com.jeps.modules.battle.entity;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import lombok.*;

import java.time.OffsetDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class BattleAiAnswer {
    private Long aiAnswerId;
    private Long aiParticipantId;
    private Long matchId;
    private Long battleQuestionId;
    private String answerLabel;
    private Boolean isCorrect;
    private Integer pointsAwarded;
    private Integer responseTimeMs;
    private OffsetDateTime submittedAt;
}
