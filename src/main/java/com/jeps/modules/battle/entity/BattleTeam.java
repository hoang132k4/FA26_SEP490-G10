package com.jeps.modules.battle.entity;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import lombok.*;
import java.time.OffsetDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class BattleTeam {
    private Long teamId;
    private Long matchId;
    private Short teamNumber;
    private String teamName;
    private Integer totalScore;
    private Short rankPosition;
    private OffsetDateTime createdAt;
}
