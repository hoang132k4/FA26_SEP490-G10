package com.jeps.modules.battle.repository;

import com.jeps.modules.battle.entity.BattleAiAnswer;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface BattleAiAnswerRepository extends JpaRepository<BattleAiAnswer,Long> {
    Optional<BattleAiAnswer> findByBattleQuestionIdAndAiParticipantId(Long battleQuestionId,Long aiParticipantId);
    java.util.List<BattleAiAnswer> findByMatchIdAndAiParticipantId(Long matchId,Long aiParticipantId);
}
