package com.jeps.modules.battle.entity;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import lombok.*;
import java.time.OffsetDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class BattleMatchPlayer {
    private Long matchId;
    private Long userId;
    private Integer score;
    private Integer correctAnswers;
    private Integer wrongAnswers;
    private Integer unansweredQuestions;
    private Integer rankPosition;
    private String playerStatus;
    private OffsetDateTime joinedAt;
    private OffsetDateTime finishedAt;
}
