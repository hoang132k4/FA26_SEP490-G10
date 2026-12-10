package com.jeps.modules.battle.repository;

import com.jeps.modules.battle.entity.BattleMatch;
import com.jeps.modules.battle.entity.BattleQuestion;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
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
        BattleMatch match = matchRepository.findForUpdateByMatchId(question.getMatchId())
                .orElseThrow(() -> new IllegalStateException("Battle match does not exist."));
        if (question.getBattleQuestionId() == null) {
            question.setBattleQuestionId(question.getQuestionOrder().longValue());
        }
        List<BattleQuestion> questions = new ArrayList<>(
                match.getQuestionsData() == null ? List.of() : match.getQuestionsData());
        questions.removeIf(existing ->
                question.getBattleQuestionId().equals(existing.getBattleQuestionId()));
        questions.add(question);
        match.setQuestionsData(questions);
        matchRepository.save(match);
        return question;
    }
}
