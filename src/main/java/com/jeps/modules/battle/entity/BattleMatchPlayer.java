package com.jeps.modules.battle.entity;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import jakarta.persistence.*;
import lombok.*;
import java.time.OffsetDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
@Entity
@Table(name = "battle_match_players",
        uniqueConstraints = @UniqueConstraint(columnNames = {"match_id", "user_id"}))
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class BattleMatchPlayer {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;
    @Column(name = "match_id", nullable = false)
    private Long matchId;
    @Column(name = "user_id", nullable = false)
    private Long userId;
    @Column(name = "score")
    private Integer score;
    @Column(name = "correct_answers")
    private Integer correctAnswers;
    @Column(name = "wrong_answers")
    private Integer wrongAnswers;
    @Column(name = "unanswered_questions")
    private Integer unansweredQuestions;
    @Column(name = "rank_position")
    private Integer rankPosition;
    @Column(name = "player_status")
    private String playerStatus;
    @Column(name = "joined_at")
    private OffsetDateTime joinedAt;
    @Column(name = "finished_at")
    private OffsetDateTime finishedAt;
}
