package com.jeps.modules.battle.entity;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import lombok.*;

import java.time.OffsetDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class BattleAiParticipant {
    private Long aiParticipantId;
    private Long matchId;
    private String aiName;
    private String difficulty;
    private String jlptLevel;
    private Integer score;
    private Integer correctAnswers;
    private Integer wrongAnswers;
    private Integer unansweredQuestions;
    private String participantStatus;
    private Long aiSeed;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
}
