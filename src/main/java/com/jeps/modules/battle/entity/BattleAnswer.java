package com.jeps.modules.battle.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.OffsetDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
@Entity @Table(name="battle_answers")
public class BattleAnswer {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY)
    @Column(name="answer_id") private Long answerId;
    @Column(name="match_id",nullable=false) private Long matchId;
    @Column(name="battle_question_id",nullable=false) private Long battleQuestionId;
    @Column(name="user_id",nullable=false) private Long userId;
    @JdbcTypeCode(SqlTypes.JSON) @Column(name="answer_snapshot",nullable=false,columnDefinition="jsonb") private String answerSnapshot;
    @Column(name="is_correct",nullable=false) private Boolean isCorrect;
    @Column(name="points_awarded",nullable=false) private Integer pointsAwarded;
    @Column(name="response_time_ms") private Integer responseTimeMs;
    @Column(name="submitted_at",nullable=false) private OffsetDateTime submittedAt;
}
