package com.jeps.modules.battle.repository;
import com.jeps.modules.battle.entity.BattleQuestion;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface BattleQuestionRepository extends JpaRepository<BattleQuestion,Long> {
    List<BattleQuestion> findByMatchIdOrderByQuestionOrderAsc(Long matchId);
}
