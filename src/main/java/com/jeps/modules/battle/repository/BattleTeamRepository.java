package com.jeps.modules.battle.repository;
import com.jeps.modules.battle.entity.BattleTeam;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface BattleTeamRepository extends JpaRepository<BattleTeam,Long> {
    List<BattleTeam> findByMatchIdOrderByTeamNumberAsc(Long matchId);
}
