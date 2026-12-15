package com.jeps.modules.battle.entity;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.OffsetDateTime;
import java.util.Map;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
@Entity
@Table(name = "battle_answers",
        uniqueConstraints = @UniqueConstraint(columnNames = {"match_id", "legacy_answer_id"}))
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class BattleAnswer {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;
    @Column(name = "legacy_answer_id")
    private Long answerId;
    @Column(name = "match_id", nullable = false)
    private Long matchId;
    @Column(name = "battle_question_id", nullable = false)
    private Long battleQuestionId;
    @Column(name = "user_id", nullable = false)
    private Long userId;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "answer_snapshot", columnDefinition = "jsonb")
    private Map<String, Object> answerSnapshot;
    @Column(name = "is_correct")
    private Boolean isCorrect;
    @Column(name = "points_awarded")
    private Integer pointsAwarded;
    @Column(name = "response_time_ms")
    private Integer responseTimeMs;
    @Column(name = "submitted_at")
    private OffsetDateTime submittedAt;
}
