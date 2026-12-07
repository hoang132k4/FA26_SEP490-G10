package com.jeps.modules.battle.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.OffsetDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
@Entity @Table(name="battle_ai_participants")
public class BattleAiParticipant {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY)
    @Column(name="ai_participant_id") private Long aiParticipantId;
    @Column(name="match_id",nullable=false) private Long matchId;
    @Column(name="ai_name",nullable=false) private String aiName;
    @Column(name="difficulty",nullable=false) private String difficulty;
    @Column(name="jlpt_level",nullable=false) private String jlptLevel;
    @Column(name="score",nullable=false) private Integer score;
    @Column(name="correct_answers",nullable=false) private Integer correctAnswers;
    @Column(name="wrong_answers",nullable=false) private Integer wrongAnswers;
    @Column(name="unanswered_questions",nullable=false) private Integer unansweredQuestions;
    @Column(name="participant_status",nullable=false) private String participantStatus;
    @Column(name="ai_seed",nullable=false) private Long aiSeed;
    @Column(name="created_at",nullable=false) private OffsetDateTime createdAt;
    @Column(name="updated_at",nullable=false) private OffsetDateTime updatedAt;
}
