package com.jeps.modules.battle.repository;
import com.jeps.modules.battle.entity.BattleMatch;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
public interface BattleMatchRepository extends JpaRepository<BattleMatch,Long> {
    Optional<BattleMatch> findFirstByRoomIdAndMatchStatusOrderByCreatedAtDesc(Long roomId,String matchStatus);
    List<BattleMatch> findByMatchStatus(String matchStatus);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select m from BattleMatch m where m.matchId = :matchId")
    java.util.Optional<BattleMatch> findForUpdateByMatchId(@org.springframework.data.repository.query.Param("matchId") Long matchId);
}
