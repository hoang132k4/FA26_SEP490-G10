package com.jeps.modules.battle.entity;
import lombok.*;
import java.io.Serializable;
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @EqualsAndHashCode
public class BattleTeamMemberId implements Serializable {
    private Long matchId;
    private Long teamId;
    private Long userId;
}
