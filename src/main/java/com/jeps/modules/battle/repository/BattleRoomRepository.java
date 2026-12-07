package com.jeps.modules.battle.repository;
import com.jeps.modules.battle.entity.BattleRoom;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Optional;
import java.util.List;
public interface BattleRoomRepository extends JpaRepository<BattleRoom,Long> {
    Optional<BattleRoom> findByRoomCode(String roomCode);
    boolean existsByRoomCode(String roomCode);

    @Query(value = "select pg_advisory_xact_lock(1246114899) is null", nativeQuery = true)
    boolean lockMatchmakingQueue();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from BattleRoom r where r.roomStatus = :roomStatus "
            + "and r.isPrivate = false and r.battleMode = :battleMode order by r.createdAt asc")
    List<BattleRoom> findWaitingPublicRoomsForMatchmaking(
            @Param("roomStatus") String roomStatus, @Param("battleMode") String battleMode);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from BattleRoom r where r.roomId = :roomId")
    Optional<BattleRoom> findByRoomIdForUpdate(@Param("roomId") Long roomId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from BattleRoom r where r.roomCode = :roomCode")
    Optional<BattleRoom> findByRoomCodeForUpdate(@Param("roomCode") String roomCode);
}
