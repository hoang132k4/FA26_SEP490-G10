package com.jeps.modules.battle.entity;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import jakarta.persistence.*;
import lombok.*;

import java.time.OffsetDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
@Entity
@Table(name = "battle_ai_answers",
        uniqueConstraints = @UniqueConstraint(columnNames = {"match_id", "legacy_ai_answer_id"}))
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class BattleAiAnswer {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;
    @Column(name = "legacy_ai_answer_id")
    private Long aiAnswerId;
    @Column(name = "legacy_ai_participant_id", nullable = false)
    private Long aiParticipantId;
    @Column(name = "match_id", nullable = false)
    private Long matchId;
    @Column(name = "battle_question_id", nullable = false)
    private Long battleQuestionId;
    @Column(name = "answer_label")
    private String answerLabel;
    @Column(name = "is_correct")
    private Boolean isCorrect;
    @Column(name = "points_awarded")
    private Integer pointsAwarded;
    @Column(name = "response_time_ms")
    private Integer responseTimeMs;
    @Column(name = "submitted_at")
    private OffsetDateTime submittedAt;
}
