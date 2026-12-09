package com.jeps.modules.battle.entity;

import jakarta.persistence.*;
import lombok.*;
import java.time.OffsetDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
@Entity @Table(name="battle_match_players")
@IdClass(BattleMatchPlayerId.class)
public class BattleMatchPlayer {
    @Id @Column(name="match_id") private Long matchId;
    @Id @Column(name="user_id") private Long userId;
    @Column(name="score", nullable=false) private Integer score;
    @Column(name="correct_answers", nullable=false) private Integer correctAnswers;
    @Column(name="wrong_answers", nullable=false) private Integer wrongAnswers;
    @Column(name="unanswered_questions", nullable=false) private Integer unansweredQuestions;
    @Column(name="rank_position") private Integer rankPosition;
    @Column(name="player_status", nullable=false) private String playerStatus;
    @Column(name="joined_at", nullable=false) private OffsetDateTime joinedAt;
    @Column(name="finished_at") private OffsetDateTime finishedAt;
}
