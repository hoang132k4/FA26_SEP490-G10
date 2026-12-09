package com.jeps.modules.battle.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.OffsetDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
@Entity @Table(name="battle_ai_answers")
public class BattleAiAnswer {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY)
    @Column(name="ai_answer_id") private Long aiAnswerId;
    @Column(name="ai_participant_id",nullable=false) private Long aiParticipantId;
    @Column(name="match_id",nullable=false) private Long matchId;
    @Column(name="battle_question_id",nullable=false) private Long battleQuestionId;
    @Column(name="answer_label",nullable=false) private String answerLabel;
    @Column(name="is_correct",nullable=false) private Boolean isCorrect;
    @Column(name="points_awarded",nullable=false) private Integer pointsAwarded;
    @Column(name="response_time_ms",nullable=false) private Integer responseTimeMs;
    @Column(name="submitted_at",nullable=false) private OffsetDateTime submittedAt;
}
