package com.jeps.modules.battle.repository;

import com.jeps.modules.battle.entity.BattleAiAnswer;
import com.jeps.modules.battle.entity.BattleAnswer;
import com.jeps.modules.battle.entity.BattleMatch;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BattleAnswerRepositoryTest {
    @Mock private BattleMatchRepository matchRepository;
    @InjectMocks private BattleAnswerRepository answerRepository;
    @InjectMocks private BattleAiAnswerRepository aiAnswerRepository;

    @Test
    void addingHumanAnswerWithSparseIdsKeepsAllPreviousAnswers() {
        BattleMatch match=BattleMatch.builder()
                .matchId(1L)
                .answersData(new ArrayList<>(List.of(
                        BattleAnswer.builder().answerId(1L).matchId(1L)
                                .battleQuestionId(10L).userId(20L).build(),
                        BattleAnswer.builder().answerId(3L).matchId(1L)
                                .battleQuestionId(11L).userId(20L).build())))
                .build();
        when(matchRepository.findForUpdateByMatchId(1L)).thenReturn(Optional.of(match));

        answerRepository.save(BattleAnswer.builder()
                .matchId(1L).battleQuestionId(12L).userId(20L).build());

        assertEquals(List.of(1L,3L,4L),match.getAnswersData().stream()
                .map(BattleAnswer::getAnswerId).sorted().toList());
        assertEquals(3,match.getAnswersData().size());
    }

    @Test
    void addingAiAnswerWithSparseIdsKeepsAllPreviousAnswers() {
        BattleMatch match=BattleMatch.builder()
                .matchId(2L)
                .aiAnswersData(new ArrayList<>(List.of(
                        BattleAiAnswer.builder().aiAnswerId(1L).matchId(2L)
                                .battleQuestionId(10L).aiParticipantId(30L).build(),
                        BattleAiAnswer.builder().aiAnswerId(3L).matchId(2L)
                                .battleQuestionId(11L).aiParticipantId(30L).build())))
                .build();
        when(matchRepository.findForUpdateByMatchId(2L)).thenReturn(Optional.of(match));

        aiAnswerRepository.save(BattleAiAnswer.builder()
                .matchId(2L).battleQuestionId(12L).aiParticipantId(30L).build());

        assertEquals(List.of(1L,3L,4L),match.getAiAnswersData().stream()
                .map(BattleAiAnswer::getAiAnswerId).sorted().toList());
        assertEquals(3,match.getAiAnswersData().size());
    }
}
