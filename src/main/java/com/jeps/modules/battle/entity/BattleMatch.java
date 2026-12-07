package com.jeps.modules.battle.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.OffsetDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
@Entity @Table(name = "battle_matches")
public class BattleMatch {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name="match_id") private Long matchId;
    @Column(name="room_id") private Long roomId;
    @Column(name="battle_mode", nullable=false) private String battleMode;
    @Column(name="match_status", nullable=false) private String matchStatus;
    @Column(name="question_count", nullable=false) private Integer questionCount;
    @Column(name="duration_seconds", nullable=false) private Integer durationSeconds;
    @Column(name="started_at") private OffsetDateTime startedAt;
    @Column(name="ended_at") private OffsetDateTime endedAt;
    @Column(name="winner_user_id") private Long winnerUserId;
    @Column(name="winner_team_id") private Long winnerTeamId;
    @JdbcTypeCode(SqlTypes.JSON) @Column(name="match_config", nullable=false, columnDefinition="jsonb")
    private String matchConfig;
    @Column(name="created_at", nullable=false) private OffsetDateTime createdAt;
}
