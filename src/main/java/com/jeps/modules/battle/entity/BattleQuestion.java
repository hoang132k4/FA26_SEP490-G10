package com.jeps.modules.battle.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.OffsetDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
@Entity @Table(name="battle_questions")
public class BattleQuestion {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY)
    @Column(name="battle_question_id") private Long battleQuestionId;
    @Column(name="match_id",nullable=false) private Long matchId;
    @Column(name="question_id") private Long questionId;
    @Column(name="question_order",nullable=false) private Integer questionOrder;
    @Column(name="question_type") private String questionType;
    @JdbcTypeCode(SqlTypes.JSON) @Column(name="prompt_snapshot",nullable=false,columnDefinition="jsonb") private String promptSnapshot;
    @JdbcTypeCode(SqlTypes.JSON) @Column(name="options_snapshot",nullable=false,columnDefinition="jsonb") private String optionsSnapshot;
    @JdbcTypeCode(SqlTypes.JSON) @Column(name="correct_answer_snapshot",nullable=false,columnDefinition="jsonb") private String correctAnswerSnapshot;
    @Column(name="explanation_snapshot") private String explanationSnapshot;
    @Column(name="points",nullable=false) private Integer points;
    @Column(name="created_at",nullable=false) private OffsetDateTime createdAt;
}
