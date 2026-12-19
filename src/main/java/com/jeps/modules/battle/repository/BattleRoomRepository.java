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

    @Query(value = """
            select r.*
            from battle_rooms r
            where r.room_status in ('WAITING', 'IN_PROGRESS')
              and exists (
                  select 1
                  from jsonb_array_elements(r.participants_data) participant
                  where participant ->> 'user_id' = cast(:userId as text)
                    and participant ->> 'left_at' is null
              )
            """, nativeQuery = true)
    List<BattleRoom> findActiveRoomsForParticipant(@Param("userId") Long userId);

    @Query(value = """
            select r.*
            from battle_rooms r
            where r.room_status = :roomStatus
              and r.is_private = false
              and r.battle_mode = :battleMode
              and r.max_players = :maxPlayers
              and upper(coalesce(r.settings ->> 'jlptLevel', 'N5')) = :jlptLevel
              and r.settings @> '{"matchmaking": true}'::jsonb
            order by r.created_at asc
            for update
            """, nativeQuery = true)
    List<BattleRoom> findWaitingPublicRoomsForMatchmaking(
            @Param("roomStatus") String roomStatus,
            @Param("battleMode") String battleMode,
            @Param("maxPlayers") Integer maxPlayers,
            @Param("jlptLevel") String jlptLevel);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from BattleRoom r where r.roomId = :roomId")
    Optional<BattleRoom> findByRoomIdForUpdate(@Param("roomId") Long roomId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from BattleRoom r where r.roomCode = :roomCode")
    Optional<BattleRoom> findByRoomCodeForUpdate(@Param("roomCode") String roomCode);
}
