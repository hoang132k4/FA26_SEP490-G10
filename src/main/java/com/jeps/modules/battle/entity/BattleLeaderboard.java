package com.jeps.modules.battle.entity;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDate;
import java.time.OffsetDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
@Entity @Table(name="battle_leaderboards")
public class BattleLeaderboard {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY)
    @Column(name="leaderboard_id") private Long leaderboardId;
    @Column(name="user_id",nullable=false) private Long userId;
    @Column(name="battle_mode",nullable=false) private String battleMode;
    @Column(name="period_type",nullable=false) private String periodType;
    @Column(name="period_start") private LocalDate periodStart;
    @Column(name="period_end") private LocalDate periodEnd;
    @Column(name="matches_played",nullable=false) private Integer matchesPlayed;
    @Column(name="wins",nullable=false) private Integer wins;
    @Column(name="losses",nullable=false) private Integer losses;
    @Column(name="draws",nullable=false) private Integer draws;
    @Column(name="total_score",nullable=false) private Long totalScore;
    @Column(name="total_correct_answers",nullable=false) private Long totalCorrectAnswers;
    @Column(name="updated_at",nullable=false) private OffsetDateTime updatedAt;
}
