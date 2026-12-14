package com.jeps.modules.battle.repository;

import com.jeps.modules.battle.entity.BattleMatch;
import com.jeps.modules.battle.entity.BattleQuestion;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class BattleQuestionRepository {
    private final BattleMatchRepository matchRepository;

    @Transactional(readOnly = true)
    public List<BattleQuestion> findByMatchIdOrderByQuestionOrderAsc(Long matchId) {
        return matchRepository.findById(matchId)
                .map(BattleMatch::getQuestionsData)
                .orElseGet(List::of)
                .stream()
                .sorted(Comparator.comparing(BattleQuestion::getQuestionOrder))
                .toList();
    }

    @Transactional(readOnly = true)
    public Optional<BattleQuestion> findByMatchIdAndBattleQuestionId(Long matchId, Long questionId) {
        return findByMatchIdOrderByQuestionOrderAsc(matchId).stream()
                .filter(question -> questionId.equals(question.getBattleQuestionId()))
                .findFirst();
    }

    @Transactional
    public BattleQuestion save(BattleQuestion question) {
        return saveAll(List.of(question)).get(0);
    }

    @Transactional
    public List<BattleQuestion> saveAll(List<BattleQuestion> questions) {
        if (questions.isEmpty()) return List.of();
        Long matchId=questions.get(0).getMatchId();
        BattleMatch match = matchRepository.findForUpdateByMatchId(matchId)
                .orElseThrow(() -> new IllegalStateException("Battle match does not exist."));
        List<BattleQuestion> storedQuestions = new ArrayList<>(
                match.getQuestionsData() == null ? List.of() : match.getQuestionsData());
        for(BattleQuestion question:questions) {
            if(!Objects.equals(matchId,question.getMatchId())) {
                throw new IllegalArgumentException("All Battle questions must belong to the same match.");
            }
            if (question.getBattleQuestionId() == null) {
                question.setBattleQuestionId(question.getQuestionOrder().longValue());
            }
            storedQuestions.removeIf(existing ->
                    question.getBattleQuestionId().equals(existing.getBattleQuestionId()));
            storedQuestions.add(question);
        }
        match.setQuestionsData(storedQuestions);
        return questions;
    }
}
