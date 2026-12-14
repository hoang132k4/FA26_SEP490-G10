package com.jeps.modules.battle.repository;

import com.jeps.modules.battle.entity.BattleAiAnswer;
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
public class BattleAiAnswerRepository {
    private final BattleMatchRepository matchRepository;

    @Transactional(readOnly = true)
    public Optional<BattleAiAnswer> findByMatchIdAndBattleQuestionIdAndAiParticipantId(
            Long matchId, Long questionId, Long aiParticipantId) {
        return answers(matchId).stream()
                .filter(answer -> questionId.equals(answer.getBattleQuestionId())
                        && aiParticipantId.equals(answer.getAiParticipantId()))
                .findFirst();
    }

    @Transactional(readOnly = true)
    public List<BattleAiAnswer> findByMatchIdAndAiParticipantId(Long matchId, Long aiParticipantId) {
        return answers(matchId).stream()
                .filter(answer -> aiParticipantId.equals(answer.getAiParticipantId()))
                .toList();
    }

    @Transactional
    public BattleAiAnswer save(BattleAiAnswer answer, BattleMatch match) {
        if (!Objects.equals(answer.getMatchId(), match.getMatchId())) {
            throw new IllegalArgumentException("AI answer and Battle match IDs must match.");
        }
        List<BattleAiAnswer> answers = new ArrayList<>(
                match.getAiAnswersData() == null ? List.of() : match.getAiAnswersData());
        BattleAiAnswer existing = answers.stream()
                .filter(item -> answer.getBattleQuestionId().equals(item.getBattleQuestionId())
                        && answer.getAiParticipantId().equals(item.getAiParticipantId()))
                .findFirst()
                .orElse(null);
        if (answer.getAiAnswerId() == null) {
            answer.setAiAnswerId(existing != null && existing.getAiAnswerId() != null
                    ? existing.getAiAnswerId()
                    : answers.stream().map(BattleAiAnswer::getAiAnswerId).filter(Objects::nonNull)
                            .mapToLong(Long::longValue).max().orElse(0L) + 1L);
        }
        answers.removeIf(item -> Objects.equals(answer.getBattleQuestionId(), item.getBattleQuestionId())
                && Objects.equals(answer.getAiParticipantId(), item.getAiParticipantId()));
        answers.add(answer);
        match.setAiAnswersData(answers);
        matchRepository.saveAndFlush(match);
        return answer;
    }

    private List<BattleAiAnswer> answers(Long matchId) {
        return matchRepository.findById(matchId)
                .map(BattleMatch::getAiAnswersData)
                .orElseGet(List::of);
    }
}
