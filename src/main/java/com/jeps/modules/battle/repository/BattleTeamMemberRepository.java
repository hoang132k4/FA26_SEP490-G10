package com.jeps.modules.battle.repository;
import com.jeps.modules.battle.entity.*;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface BattleTeamMemberRepository extends JpaRepository<BattleTeamMember,BattleTeamMemberId> {
    List<BattleTeamMember> findByMatchId(Long matchId);
}
