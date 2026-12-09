package com.jeps.modules.battle.entity;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import lombok.*;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class BattleQuestion {
    private Long battleQuestionId;
    private Long matchId;
    private Long questionId;
    private Integer questionOrder;
    private String questionType;
    private Map<String, Object> promptSnapshot;
    private List<Map<String, Object>> optionsSnapshot;
    private Map<String, Object> correctAnswerSnapshot;
    private String explanationSnapshot;
    private Integer points;
    private OffsetDateTime createdAt;
}
