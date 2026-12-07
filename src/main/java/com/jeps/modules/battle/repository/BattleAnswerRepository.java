package com.jeps.modules.battle.repository;
import com.jeps.modules.battle.entity.BattleAnswer;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
public interface BattleAnswerRepository extends JpaRepository<BattleAnswer,Long> {
    Optional<BattleAnswer> findByMatchIdAndBattleQuestionIdAndUserId(Long matchId,Long questionId,Long userId);
    java.util.List<BattleAnswer> findByMatchIdAndBattleQuestionId(Long matchId,Long questionId);
    java.util.List<BattleAnswer> findByMatchIdAndUserId(Long matchId,Long userId);
}
