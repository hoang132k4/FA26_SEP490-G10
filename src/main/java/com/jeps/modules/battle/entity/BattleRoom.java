package com.jeps.modules.battle.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.OffsetDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
@Entity @Table(name = "battle_rooms")
public class BattleRoom {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "room_id") private Long roomId;
    @Column(name = "room_code", nullable=false) private String roomCode;
    @Column(name = "host_user_id", nullable=false) private Long hostUserId;
    @Column(name = "battle_mode", nullable=false) private String battleMode;
    @Column(name = "room_status", nullable=false) private String roomStatus;
    @Column(name = "max_players", nullable=false) private Integer maxPlayers;
    @Column(name = "is_private", nullable=false) private Boolean isPrivate;
    @JdbcTypeCode(SqlTypes.JSON) @Column(name="settings", nullable=false, columnDefinition="jsonb")
    private String settings;
    @Column(name="created_at", nullable=false) private OffsetDateTime createdAt;
    @Column(name="started_at") private OffsetDateTime startedAt;
    @Column(name="closed_at") private OffsetDateTime closedAt;
}
