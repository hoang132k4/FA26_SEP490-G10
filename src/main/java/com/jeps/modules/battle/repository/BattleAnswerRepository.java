package com.jeps.modules.battle.repository;

import com.jeps.modules.battle.entity.BattleAnswer;
import com.jeps.modules.battle.entity.BattleMatch;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class BattleAnswerRepository {
    private final BattleMatchRepository matchRepository;

    @Transactional(readOnly = true)
    public Optional<BattleAnswer> findByMatchIdAndBattleQuestionIdAndUserId(
            Long matchId, Long questionId, Long userId) {
        return findByMatchIdAndBattleQuestionId(matchId, questionId).stream()
                .filter(answer -> userId.equals(answer.getUserId()))
                .findFirst();
    }

    @Transactional(readOnly = true)
    public List<BattleAnswer> findByMatchIdAndBattleQuestionId(Long matchId, Long questionId) {
        return answers(matchId).stream()
                .filter(answer -> questionId.equals(answer.getBattleQuestionId()))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<BattleAnswer> findByMatchIdAndUserId(Long matchId, Long userId) {
        return answers(matchId).stream()
                .filter(answer -> userId.equals(answer.getUserId()))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<BattleAnswer> findByMatchId(Long matchId) {
        return answers(matchId);
    }

    @Transactional
    public BattleAnswer save(BattleAnswer answer, BattleMatch match) {
        if (!Objects.equals(answer.getMatchId(), match.getMatchId())) {
            throw new IllegalArgumentException("Answer and Battle match IDs must match.");
        }
        List<BattleAnswer> answers = new ArrayList<>(
                match.getAnswersData() == null ? List.of() : match.getAnswersData());
        BattleAnswer existing = answers.stream()
                .filter(item -> answer.getBattleQuestionId().equals(item.getBattleQuestionId())
                        && answer.getUserId().equals(item.getUserId()))
                .findFirst()
                .orElse(null);
        if (answer.getAnswerId() == null) {
            answer.setAnswerId(existing != null && existing.getAnswerId() != null
                    ? existing.getAnswerId()
                    : answers.stream().map(BattleAnswer::getAnswerId).filter(Objects::nonNull)
                            .mapToLong(Long::longValue).max().orElse(0L) + 1L);
        }
        answers.removeIf(item -> Objects.equals(answer.getBattleQuestionId(), item.getBattleQuestionId())
                && Objects.equals(answer.getUserId(), item.getUserId()));
        answers.add(answer);
        match.setAnswersData(answers);
        matchRepository.saveAndFlush(match);
        return answer;
    }

    private List<BattleAnswer> answers(Long matchId) {
        return matchRepository.findById(matchId)
                .map(BattleMatch::getAnswersData)
                .orElseGet(List::of);
    }
}
