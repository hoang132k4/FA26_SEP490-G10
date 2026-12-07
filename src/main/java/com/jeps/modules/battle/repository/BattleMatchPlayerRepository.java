package com.jeps.modules.battle.repository;
import com.jeps.modules.battle.entity.*;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;
public interface BattleMatchPlayerRepository extends JpaRepository<BattleMatchPlayer,BattleMatchPlayerId> {
    List<BattleMatchPlayer> findByMatchId(Long matchId);
    List<BattleMatchPlayer> findByMatchIdIn(java.util.Collection<Long> matchIds);
    Optional<BattleMatchPlayer> findByMatchIdAndUserId(Long matchId,Long userId);
    List<BattleMatchPlayer> findByUserId(Long userId);
}
