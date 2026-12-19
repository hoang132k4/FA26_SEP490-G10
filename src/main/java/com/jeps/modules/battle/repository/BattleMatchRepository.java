package com.jeps.modules.battle.repository;

import com.jeps.modules.battle.entity.BattleMatch;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

public interface BattleMatchRepository extends JpaRepository<BattleMatch,Long> {
    Optional<BattleMatch> findFirstByRoomIdAndMatchStatusOrderByCreatedAtDesc(Long roomId,String matchStatus);
    List<BattleMatch> findByMatchStatus(String matchStatus);
    List<BattleMatch> findByMatchStatusAndRoomIdIsNull(String matchStatus);
    @Query("""
        select m.matchId from BattleMatch m
        where m.matchStatus = :matchStatus
          and m.roomId is null
          and m.matchId > :afterMatchId
        order by m.matchId
        """)
    List<Long> findAiMatchBatch(
            @Param("matchStatus") String matchStatus,
            @Param("afterMatchId") Long afterMatchId,
            Pageable pageable);
    @Query(value = """
        select match_id as "matchId",
               started_at as "startedAt",
               duration_seconds as "durationSeconds"
        from battle_matches
        where match_status = :matchStatus
          and started_at is not null
          and duration_seconds is not null
          and coalesce(match_config ->> 'knockoutOnly', 'false') <> 'true'
          and started_at + duration_seconds * interval '1' second <= :now
        order by started_at + duration_seconds * interval '1' second, match_id
        """, nativeQuery = true)
    List<MatchDeadlineCandidate> findDueMatchCandidatesByStatus(
            @Param("matchStatus") String matchStatus,
            @Param("now") OffsetDateTime now,
            Pageable pageable);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from BattleMatch m where m.matchId = :matchId")
    Optional<BattleMatch> findForUpdateByMatchId(@Param("matchId") Long matchId);

    interface MatchDeadlineCandidate {
        Long getMatchId();
        OffsetDateTime getStartedAt();
        Integer getDurationSeconds();
    }
}
