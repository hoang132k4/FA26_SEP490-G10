package com.jeps.modules.battle.repository;

import com.jeps.modules.battle.entity.BattleAiParticipant;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface BattleAiParticipantRepository extends JpaRepository<BattleAiParticipant,Long> {
    Optional<BattleAiParticipant> findByMatchId(Long matchId);
}
