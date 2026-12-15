package com.jeps.modules.battle.entity;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
@Entity
@Table(name = "battle_match_questions",
        uniqueConstraints = @UniqueConstraint(columnNames = {"match_id", "battle_question_id"}))
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class BattleQuestion {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;
    @Column(name = "legacy_question_id", nullable = false)
    private Long legacyQuestionId;
    @Column(name = "match_id", nullable = false)
    private Long matchId;
    @Column(name = "battle_question_id", nullable = false)
    private Long battleQuestionId;
    @Column(name = "question_id")
    private Long questionId;
    @Column(name = "question_order", nullable = false)
    private Integer questionOrder;
    @Column(name = "question_type")
    private String questionType;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "prompt_snapshot", columnDefinition = "jsonb")
    private Map<String, Object> promptSnapshot;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "options_snapshot", columnDefinition = "jsonb")
    private List<Map<String, Object>> optionsSnapshot;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "correct_answer_snapshot", columnDefinition = "jsonb")
    private Map<String, Object> correctAnswerSnapshot;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "explanation_snapshot", columnDefinition = "jsonb")
    private JsonNode explanationSnapshot;
    @Column(name = "points")
    private Integer points;
    @Column(name = "created_at")
    private OffsetDateTime createdAt;
}
