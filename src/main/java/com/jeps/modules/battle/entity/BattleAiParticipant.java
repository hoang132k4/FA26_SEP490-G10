package com.jeps.modules.battle.entity;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import jakarta.persistence.*;
import lombok.*;

import java.time.OffsetDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
@Entity
@Table(name = "battle_ai_participants",
        uniqueConstraints = @UniqueConstraint(columnNames = {"match_id", "legacy_ai_participant_id"}))
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class BattleAiParticipant {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;
    @Column(name = "legacy_ai_participant_id", nullable = false)
    private Long aiParticipantId;
    @Column(name = "match_id", nullable = false)
    private Long matchId;
    @Column(name = "ai_name")
    private String aiName;
    @Column(name = "difficulty")
    private String difficulty;
    @Column(name = "jlpt_level")
    private String jlptLevel;
    @Column(name = "score")
    private Integer score;
    @Column(name = "correct_answers")
    private Integer correctAnswers;
    @Column(name = "wrong_answers")
    private Integer wrongAnswers;
    @Column(name = "unanswered_questions")
    private Integer unansweredQuestions;
    @Column(name = "participant_status")
    private String participantStatus;
    @Column(name = "ai_seed")
    private Long aiSeed;
    @Column(name = "created_at")
    private OffsetDateTime createdAt;
    @Column(name = "updated_at")
    private OffsetDateTime updatedAt;
}
