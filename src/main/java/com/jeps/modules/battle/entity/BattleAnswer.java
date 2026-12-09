package com.jeps.modules.battle.entity;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import lombok.*;
import java.time.OffsetDateTime;
import java.util.Map;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class BattleAnswer {
    private Long answerId;
    private Long matchId;
    private Long battleQuestionId;
    private Long userId;
    private Map<String, Object> answerSnapshot;
    private Boolean isCorrect;
    private Integer pointsAwarded;
    private Integer responseTimeMs;
    private OffsetDateTime submittedAt;
}
