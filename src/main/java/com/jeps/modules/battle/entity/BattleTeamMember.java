package com.jeps.modules.battle.entity;

import jakarta.persistence.*;
import lombok.*;
import java.time.OffsetDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
@Entity @Table(name="battle_team_members")
@IdClass(BattleTeamMemberId.class)
public class BattleTeamMember {
    @Id @Column(name="match_id") private Long matchId;
    @Id @Column(name="team_id") private Long teamId;
    @Id @Column(name="user_id") private Long userId;
    @Column(name="joined_at",nullable=false) private OffsetDateTime joinedAt;
}
