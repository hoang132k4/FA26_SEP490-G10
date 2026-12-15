package com.jeps.modules.battle.repository;
import com.jeps.modules.battle.entity.BattleLeaderboard;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.*;
public interface BattleLeaderboardRepository extends JpaRepository<BattleLeaderboard,Long> {
    @Query("""
        select b from BattleLeaderboard b
        where b.battleMode=:battleMode and b.periodType=:periodType
        order by b.wins desc,b.totalScore desc,b.totalCorrectAnswers desc,b.userId asc
    """)
    List<BattleLeaderboard> findRanking(@Param("battleMode") String battleMode,
                                        @Param("periodType") String periodType);
    @Query("""
        select b from BattleLeaderboard b
        where b.battleMode=:battleMode and b.periodType=:periodType
        order by b.wins desc,b.totalScore desc,b.totalCorrectAnswers desc,b.userId asc
    """)
    List<BattleLeaderboard> findRanking(@Param("battleMode") String battleMode,
                                        @Param("periodType") String periodType,
                                        Pageable pageable);
    @Query("""
        select count(b) from BattleLeaderboard b
        where b.battleMode=:battleMode and b.periodType=:periodType
          and (
            b.wins > :wins
            or (b.wins = :wins and b.totalScore > :totalScore)
            or (b.wins = :wins and b.totalScore = :totalScore
                and b.totalCorrectAnswers > :totalCorrectAnswers)
            or (b.wins = :wins and b.totalScore = :totalScore
                and b.totalCorrectAnswers = :totalCorrectAnswers and b.userId < :userId)
          )
    """)
    long countHigherRanked(@Param("battleMode") String battleMode,
                           @Param("periodType") String periodType,
                           @Param("userId") Long userId,
                           @Param("wins") Integer wins,
                           @Param("totalScore") Long totalScore,
                           @Param("totalCorrectAnswers") Long totalCorrectAnswers);
    Optional<BattleLeaderboard> findByUserIdAndBattleModeAndPeriodType(Long userId,String battleMode,String periodType);
    Optional<BattleLeaderboard> findByUserIdAndBattleModeAndPeriodTypeAndPeriodStart(
            Long userId, String battleMode, String periodType, java.time.LocalDate periodStart);
    List<BattleLeaderboard> findAllByUserIdAndBattleModeAndPeriodType(
            Long userId, String battleMode, String periodType);
    List<BattleLeaderboard> findAllByUserIdAndBattleModeAndPeriodTypeAndPeriodStart(
            Long userId, String battleMode, String periodType, java.time.LocalDate periodStart);
    @Query(value = """
        select 1 from pg_advisory_xact_lock(cast(:userId as bigint))
        """, nativeQuery = true)
    Integer lockLeaderboardUser(@Param("userId") Long userId);
    @Query("""
        select b from BattleLeaderboard b
        where b.battleMode=:battleMode and b.periodType=:periodType
          and (:periodStart is null or b.periodStart=:periodStart)
        order by b.wins desc,b.totalScore desc,b.totalCorrectAnswers desc,b.userId asc
    """)
    List<BattleLeaderboard> findRankingForPeriod(@Param("battleMode") String battleMode,
                                                 @Param("periodType") String periodType,
                                                 @Param("periodStart") java.time.LocalDate periodStart);
}
