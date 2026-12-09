package com.jeps.modules.battle.entity;

import jakarta.persistence.*;
import lombok.*;
import java.time.OffsetDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
@Entity @Table(name="battle_room_players")
@IdClass(BattleRoomPlayerId.class)
public class BattleRoomPlayer {
    @Id @Column(name="room_id") private Long roomId;
    @Id @Column(name="user_id") private Long userId;
    @Column(name="player_status", nullable=false) private String playerStatus;
    @Column(name="joined_at", nullable=false) private OffsetDateTime joinedAt;
    @Column(name="ready_at") private OffsetDateTime readyAt;
    @Column(name="left_at") private OffsetDateTime leftAt;
}
