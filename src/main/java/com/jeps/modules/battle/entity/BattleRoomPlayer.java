package com.jeps.modules.battle.entity;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import lombok.*;
import java.time.OffsetDateTime;

// Stored as JSON: without value equality Hibernate rewrites the parent row on every read.
@EqualsAndHashCode
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class BattleRoomPlayer {
    private Long roomId;
    private Long userId;
    private String playerStatus;
    private OffsetDateTime joinedAt;
    private OffsetDateTime readyAt;
    private OffsetDateTime leftAt;
}
