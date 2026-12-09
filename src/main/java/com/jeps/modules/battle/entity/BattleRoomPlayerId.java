package com.jeps.modules.battle.entity;

import lombok.*;
import java.io.Serializable;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @EqualsAndHashCode
public class BattleRoomPlayerId implements Serializable {
    private Long roomId;
    private Long userId;
}
