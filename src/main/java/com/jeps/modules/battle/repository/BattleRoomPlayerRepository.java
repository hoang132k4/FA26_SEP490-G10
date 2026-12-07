package com.jeps.modules.battle.repository;
import com.jeps.modules.battle.entity.*;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;
public interface BattleRoomPlayerRepository extends JpaRepository<BattleRoomPlayer,BattleRoomPlayerId> {
    List<BattleRoomPlayer> findByRoomIdAndLeftAtIsNull(Long roomId);
    List<BattleRoomPlayer> findByUserIdAndLeftAtIsNull(Long userId);
    Optional<BattleRoomPlayer> findByRoomIdAndUserId(Long roomId,Long userId);
}
