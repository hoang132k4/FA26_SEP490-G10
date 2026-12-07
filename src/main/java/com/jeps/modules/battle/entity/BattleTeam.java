package com.jeps.modules.battle.entity;

import jakarta.persistence.*;
import lombok.*;
import java.time.OffsetDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
@Entity @Table(name="battle_teams")
public class BattleTeam {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY)
    @Column(name="team_id") private Long teamId;
    @Column(name="match_id",nullable=false) private Long matchId;
    @Column(name="team_number",nullable=false) private Short teamNumber;
    @Column(name="team_name") private String teamName;
    @Column(name="total_score",nullable=false) private Integer totalScore;
    @Column(name="rank_position") private Short rankPosition;
    @Column(name="created_at",nullable=false) private OffsetDateTime createdAt;
}
