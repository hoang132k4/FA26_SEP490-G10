package com.jeps.modules.battle.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.modules.battle.entity.*;
import com.jeps.modules.battle.repository.*;
import com.jeps.modules.coin.service.CoinService;
import com.jeps.modules.question.repository.QuestionRepository;
import com.jeps.modules.quiz.repository.QuestionOptionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AiBattleServiceImplTest {
    @Mock private BattleMatchRepository matchRepository;
    @Mock private BattleMatchPlayerRepository matchPlayerRepository;
    @Mock private BattleQuestionRepository battleQuestionRepository;
    @Mock private BattleAnswerRepository answerRepository;
    @Mock private BattleAiParticipantRepository aiParticipantRepository;
    @Mock private BattleAiAnswerRepository aiAnswerRepository;
    @Mock private QuestionRepository questionRepository;
    @Mock private QuestionOptionRepository optionRepository;
    @Mock private CoinService coinService;
    @Spy private ObjectMapper objectMapper = new ObjectMapper();

    @InjectMocks private AiBattleServiceImpl aiBattleService;

    @Test
    void everyCorrectAnswerCausesAnAttackRegardlessOfResponseTime() {
        Long matchId = 51L;
        Long userId = 12L;
        OffsetDateTime endedAt = OffsetDateTime.now(ZoneOffset.UTC);
        BattleMatch match = BattleMatch.builder()
                .matchId(matchId)
                .battleMode("1V1")
                .matchStatus("FINISHED")
                .questionCount(2)
                .durationSeconds(60)
                .startedAt(endedAt.minusSeconds(90))
                .endedAt(endedAt)
                .build();
        BattleMatchPlayer human = BattleMatchPlayer.builder()
                .matchId(matchId)
                .userId(userId)
                .score(2)
                .correctAnswers(2)
                .wrongAnswers(0)
                .unansweredQuestions(0)
                .build();
        BattleAiParticipant ai = BattleAiParticipant.builder()
                .aiParticipantId(71L)
                .matchId(matchId)
                .aiName("JEPS Challenger")
                .difficulty("NORMAL")
                .jlptLevel("N5")
                .score(2)
                .correctAnswers(2)
                .wrongAnswers(0)
                .unansweredQuestions(0)
                .build();
        BattleQuestion first = question(61L, 1);
        BattleQuestion second = question(62L, 2);

        when(matchPlayerRepository.findByMatchIdAndUserId(matchId, userId))
                .thenReturn(Optional.of(human));
        when(matchRepository.findById(matchId)).thenReturn(Optional.of(match));
        when(aiParticipantRepository.findByMatchId(matchId)).thenReturn(Optional.of(ai));
        when(battleQuestionRepository.findByMatchIdOrderByQuestionOrderAsc(matchId))
                .thenReturn(List.of(first, second));
        when(answerRepository.findByMatchIdAndUserId(matchId, userId))
                .thenReturn(List.of(
                        humanAnswer(matchId, 61L, userId, 500),
                        humanAnswer(matchId, 62L, userId, 1_000)));
        when(aiAnswerRepository.findByMatchIdAndAiParticipantId(matchId, 71L))
                .thenReturn(List.of(
                        aiAnswer(matchId, 61L, 71L, 900),
                        aiAnswer(matchId, 62L, 71L, 1_000)));

        Map<String, Object> result = aiBattleService.getAiMatchResult(userId, matchId);

        assertEquals("DRAW", result.get("result"));
        assertEquals(80, result.get("humanHealth"));
        assertEquals(80, result.get("aiHealth"));
        assertEquals("BOTH", ((Map<?, ?>) result.get("lastAttack")).get("attacker"));
    }

    @Test
    void finalResultUsesPersistedHealthAndScoresWhenOnlyHumanAnswersCorrectly() {
        Long matchId=52L;
        Long userId=12L;
        Long aiId=72L;
        OffsetDateTime endedAt=OffsetDateTime.now(ZoneOffset.UTC);
        BattleMatch match=BattleMatch.builder()
                .matchId(matchId).battleMode("1V1").matchStatus("FINISHED")
                .questionCount(1).durationSeconds(60)
                .startedAt(endedAt.minusSeconds(30)).endedAt(endedAt).build();
        BattleMatchPlayer human=BattleMatchPlayer.builder()
                .matchId(matchId).userId(userId).score(1).correctAnswers(0)
                .wrongAnswers(1).unansweredQuestions(1).build();
        BattleAiParticipant ai=BattleAiParticipant.builder()
                .aiParticipantId(aiId).matchId(matchId).aiName("JEPS Challenger")
                .score(0).correctAnswers(0).wrongAnswers(1).unansweredQuestions(0).build();
        BattleQuestion question=question(62L,1);
        BattleAnswer humanAnswer=humanAnswer(matchId,62L,userId,500);
        BattleAiAnswer aiAnswer=BattleAiAnswer.builder()
                .matchId(matchId).battleQuestionId(62L).aiParticipantId(aiId)
                .isCorrect(false).pointsAwarded(0).build();

        when(matchPlayerRepository.findByMatchIdAndUserId(matchId,userId))
                .thenReturn(Optional.of(human));
        when(matchRepository.findById(matchId)).thenReturn(Optional.of(match));
        when(aiParticipantRepository.findByMatchId(matchId)).thenReturn(Optional.of(ai));
        when(battleQuestionRepository.findByMatchIdOrderByQuestionOrderAsc(matchId))
                .thenReturn(List.of(question));
        when(answerRepository.findByMatchIdAndUserId(matchId,userId)).thenReturn(List.of(humanAnswer));
        when(aiAnswerRepository.findByMatchIdAndAiParticipantId(matchId,aiId)).thenReturn(List.of(aiAnswer));

        Map<String,Object> result=aiBattleService.getAiMatchResult(userId,matchId);

        assertEquals("WIN",result.get("result"));
        assertEquals(1,result.get("humanScore"));
        assertEquals(1,result.get("humanCorrect"));
        assertEquals(0,result.get("humanWrong"));
        assertEquals(0,result.get("humanUnanswered"));
        assertEquals(0,result.get("aiScore"));
        assertEquals(100,result.get("humanHealth"));
        assertEquals(90,result.get("aiHealth"));
    }

    @Test
    void humanAnswerImmediatelyResolvesAndStoresAnAiAnswer() {
        Long matchId=81L;
        Long userId=12L;
        Long aiId=71L;
        Long questionId=61L;
        OffsetDateTime now=OffsetDateTime.now(ZoneOffset.UTC);
        BattleMatch match=BattleMatch.builder()
                .matchId(matchId).matchStatus("IN_PROGRESS").battleMode("1V1")
                .questionCount(1).durationSeconds(60)
                .matchConfig(Map.of("playerQuestionProgress",Map.of(
                        "AI:"+aiId,Map.of("index",0,"startedAt",now.toString()))))
                .build();
        BattleMatchPlayer human=BattleMatchPlayer.builder()
                .matchId(matchId).userId(userId).build();
        BattleAiParticipant ai=BattleAiParticipant.builder()
                .aiParticipantId(aiId).matchId(matchId).aiName("JEPS Challenger")
                .difficulty("NORMAL").aiSeed(23L).score(0).correctAnswers(0)
                .wrongAnswers(0).unansweredQuestions(1).build();
        BattleQuestion question=BattleQuestion.builder()
                .matchId(matchId).battleQuestionId(questionId).questionOrder(1).points(1)
                .optionsSnapshot(List.of(Map.of("label","A","text","Correct"),
                        Map.of("label","B","text","Other")))
                .correctAnswerSnapshot(Map.of("label","A")).build();

        when(matchPlayerRepository.findByMatchIdAndUserId(matchId,userId))
                .thenReturn(Optional.of(human));
        when(matchRepository.findForUpdateByMatchId(matchId)).thenReturn(Optional.of(match));
        when(aiParticipantRepository.findByMatchId(matchId)).thenReturn(Optional.of(ai));
        when(aiAnswerRepository.findByMatchIdAndBattleQuestionIdAndAiParticipantId(
                matchId,questionId,aiId)).thenReturn(Optional.empty());
        when(battleQuestionRepository.findByMatchIdAndBattleQuestionId(matchId,questionId))
                .thenReturn(Optional.of(question));

        aiBattleService.resolveHumanAnswer(userId,matchId,questionId);

        ArgumentCaptor<BattleAiAnswer> answerCaptor=ArgumentCaptor.forClass(BattleAiAnswer.class);
        verify(aiAnswerRepository).save(answerCaptor.capture());
        assertTrue(List.of("A","B").contains(answerCaptor.getValue().getAnswerLabel()));
        assertEquals(0,answerCaptor.getValue().getResponseTimeMs());
        assertEquals(0,ai.getUnansweredQuestions());
        assertEquals(1,ai.getCorrectAnswers()+ai.getWrongAnswers());
        verify(aiParticipantRepository).save(ai);
        verify(matchRepository).save(match);
    }

    @Test
    void leavingAiMatchAbortsItWithoutAwardingVictory() {
        Long matchId=91L;
        Long userId=12L;
        OffsetDateTime startedAt=OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(10);
        BattleMatch match=BattleMatch.builder()
                .matchId(matchId).matchStatus("IN_PROGRESS").battleMode("1V1")
                .questionCount(1).durationSeconds(60).startedAt(startedAt).build();
        BattleMatchPlayer human=BattleMatchPlayer.builder()
                .matchId(matchId).userId(userId).score(0).build();
        BattleAiParticipant ai=BattleAiParticipant.builder()
                .aiParticipantId(71L).matchId(matchId).score(0).build();

        when(matchPlayerRepository.findByMatchIdAndUserId(matchId,userId))
                .thenReturn(Optional.of(human));
        when(matchRepository.findForUpdateByMatchId(matchId)).thenReturn(Optional.of(match));
        when(matchRepository.findById(matchId)).thenReturn(Optional.of(match));
        when(aiParticipantRepository.findByMatchId(matchId)).thenReturn(Optional.of(ai));
        when(battleQuestionRepository.findByMatchIdOrderByQuestionOrderAsc(matchId))
                .thenReturn(List.of());
        when(answerRepository.findByMatchIdAndUserId(matchId,userId)).thenReturn(List.of());
        when(aiAnswerRepository.findByMatchIdAndAiParticipantId(matchId,71L)).thenReturn(List.of());

        Map<String,Object> leaveResult=aiBattleService.leaveAiMatch(userId,matchId);
        Map<String,Object> matchResult=aiBattleService.getAiMatchResult(userId,matchId);

        assertEquals("ABORTED",leaveResult.get("matchStatus"));
        assertEquals("FORFEIT",human.getPlayerStatus());
        assertEquals("FORFEIT",ai.getParticipantStatus());
        assertEquals("ABORTED",match.getMatchStatus());
        assertEquals("CANCELLED",matchResult.get("result"));
        verify(coinService,never()).processVerifiedRewardByActivity(
                anyLong(),anyString(),anyString(),anyString(),any());
    }

    private static BattleQuestion question(Long questionId, int order) {
        return BattleQuestion.builder()
                .matchId(51L)
                .battleQuestionId(questionId)
                .questionOrder(order)
                .build();
    }

    private static BattleAnswer humanAnswer(Long matchId, Long questionId, Long userId, int responseTimeMs) {
        return BattleAnswer.builder()
                .matchId(matchId)
                .battleQuestionId(questionId)
                .userId(userId)
                .isCorrect(true)
                .pointsAwarded(1)
                .responseTimeMs(responseTimeMs)
                .build();
    }

    private static BattleAiAnswer aiAnswer(Long matchId, Long questionId, Long participantId, int responseTimeMs) {
        return BattleAiAnswer.builder()
                .matchId(matchId)
                .battleQuestionId(questionId)
                .aiParticipantId(participantId)
                .isCorrect(true)
                .responseTimeMs(responseTimeMs)
                .build();
    }
}
