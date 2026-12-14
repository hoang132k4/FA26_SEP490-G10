package com.jeps.modules.battle.repository;

import com.jeps.modules.battle.entity.BattleAnswer;
import com.jeps.modules.battle.entity.BattleAiAnswer;
import com.jeps.modules.battle.entity.BattleAiParticipant;
import com.jeps.modules.battle.entity.BattleMatch;
import com.jeps.modules.battle.entity.BattleMatchPlayer;
import com.jeps.modules.battle.entity.BattleQuestion;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BattleAnswerRepositoryTest {
    @Mock private BattleMatchRepository matchRepository;
    @Mock private BattleMatchPlayerRepository playerRepository;
    @Mock private BattleAiParticipantRepository participantRepository;
    @Mock private BattleQuestionRepository questionRepository;
    @Mock private EntityManager entityManager;
    @Mock private TypedQuery<BattleAnswer> answerQuery;
    @Mock private TypedQuery<BattleAiAnswer> aiAnswerQuery;
    @Mock private TypedQuery<Long> legacyIdQuery;

    @InjectMocks private BattleAnswerRepository answerRepository;
    @InjectMocks private BattleAiAnswerRepository aiAnswerRepository;

    @Test
    void persistsAnswerRowWithNextMatchScopedLegacyId() {
        BattleMatch match=BattleMatch.builder().matchId(12L).build();
        BattleAnswer answer=BattleAnswer.builder()
                .matchId(12L).userId(31L).battleQuestionId(8L).build();
        when(matchRepository.findForUpdateByMatchId(12L)).thenReturn(Optional.of(match));
        when(playerRepository.findByMatchIdAndUserId(12L,31L))
                .thenReturn(Optional.of(BattleMatchPlayer.builder().matchId(12L).userId(31L).build()));
        when(questionRepository.findByMatchIdAndBattleQuestionId(12L,8L))
                .thenReturn(Optional.of(BattleQuestion.builder().matchId(12L)
                        .battleQuestionId(8L).legacyQuestionId(80L).build()));
        when(entityManager.createQuery(anyString(),eq(BattleAnswer.class))).thenReturn(answerQuery);
        when(answerQuery.setParameter(anyString(),any())).thenReturn(answerQuery);
        when(answerQuery.getResultStream()).thenReturn(Stream.empty());
        when(entityManager.createQuery(anyString(),eq(Long.class))).thenReturn(legacyIdQuery);
        when(legacyIdQuery.setParameter("matchId",12L)).thenReturn(legacyIdQuery);
        when(legacyIdQuery.getSingleResult()).thenReturn(3L);

        assertSame(answer,answerRepository.save(answer,match));

        assertEquals(4L,answer.getAnswerId());
        verify(matchRepository).findForUpdateByMatchId(12L);
        verify(entityManager).persist(answer);
        verify(entityManager).flush();
    }

    @Test
    void persistsAiAnswerRowWithNextMatchScopedLegacyId() {
        BattleMatch match=BattleMatch.builder().matchId(12L).build();
        BattleAiAnswer answer=BattleAiAnswer.builder()
                .matchId(12L).aiParticipantId(1L).battleQuestionId(8L).build();
        when(matchRepository.findForUpdateByMatchId(12L)).thenReturn(Optional.of(match));
        when(participantRepository.findByMatchIdAndLegacyAiParticipantId(12L,1L))
                .thenReturn(Optional.of(BattleAiParticipant.builder().matchId(12L)
                        .aiParticipantId(1L).build()));
        when(questionRepository.findByMatchIdAndBattleQuestionId(12L,8L))
                .thenReturn(Optional.of(BattleQuestion.builder().matchId(12L)
                        .battleQuestionId(8L).legacyQuestionId(80L).build()));
        when(entityManager.createQuery(anyString(),eq(BattleAiAnswer.class))).thenReturn(aiAnswerQuery);
        when(aiAnswerQuery.setParameter(anyString(),any())).thenReturn(aiAnswerQuery);
        when(aiAnswerQuery.getResultStream()).thenReturn(Stream.empty());
        when(entityManager.createQuery(anyString(),eq(Long.class))).thenReturn(legacyIdQuery);
        when(legacyIdQuery.setParameter("matchId",12L)).thenReturn(legacyIdQuery);
        when(legacyIdQuery.getSingleResult()).thenReturn(9L);

        assertSame(answer,aiAnswerRepository.save(answer,match));

        assertEquals(10L,answer.getAiAnswerId());
        verify(entityManager).persist(answer);
        verify(entityManager).flush();
    }
}
