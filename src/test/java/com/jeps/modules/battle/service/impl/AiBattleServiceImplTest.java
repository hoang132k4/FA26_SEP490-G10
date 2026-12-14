package com.jeps.modules.battle.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.modules.battle.entity.*;
import com.jeps.modules.battle.repository.*;
import com.jeps.modules.coin.service.CoinService;
import com.jeps.modules.question.entity.Question;
import com.jeps.modules.question.repository.QuestionRepository;
import com.jeps.modules.quiz.entity.QuestionOption;
import com.jeps.modules.quiz.repository.QuestionOptionRepository;
import jakarta.persistence.EntityManager;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
    @Mock private SimpMessagingTemplate messagingTemplate;
    @Mock private PlatformTransactionManager transactionManager;
    @Mock private EntityManager entityManager;
    @Spy private ObjectMapper objectMapper = new ObjectMapper();

    @InjectMocks private AiBattleServiceImpl aiBattleService;

    @Test
    void createsAiMatchUsingOneBatchOfOptionsAndSkipsInvalidQuestions() {
        Question first=activeQuestion(1L,"Question 1");
        Question invalid=activeQuestion(2L,"Question 2");
        Question third=activeQuestion(3L,"Question 3");
        third.setOptions("[{\"key\":\"A\",\"text\":\"Third correct\"},{\"key\":\"B\",\"text\":\"Third other\"}]");
        third.setAnswerKey("[\"A\"]");

        when(matchRepository.save(any(BattleMatch.class))).thenAnswer(invocation->{
            BattleMatch match=invocation.getArgument(0);
            match.setMatchId(81L);
            return match;
        });
        when(questionRepository.findByStatusAndJlptLevelIgnoreCaseOrderByIdAsc("ACTIVE","N5"))
                .thenReturn(List.of(first,invalid,third));
        when(optionRepository.findByQuestionIdInOrderByQuestionIdAscLabelAsc(List.of(1L,2L,3L)))
                .thenReturn(List.of(
                        option(1L,"A","First correct",true),
                        option(1L,"B","First other",false),
                        option(2L,"A","Only option",true)));

        Map<String,Object> result=aiBattleService.createAiMatch(12L,"N5","NORMAL",2,null);

        ArgumentCaptor<BattleMatch> matchCaptor=ArgumentCaptor.forClass(BattleMatch.class);
        verify(matchRepository).save(matchCaptor.capture());
        BattleMatch saved=matchCaptor.getValue();
        ArgumentCaptor<List<BattleQuestion>> questionsCaptor=ArgumentCaptor.forClass(List.class);
        verify(battleQuestionRepository).saveAll(questionsCaptor.capture());
        ArgumentCaptor<BattleMatchPlayer> playerCaptor=ArgumentCaptor.forClass(BattleMatchPlayer.class);
        verify(matchPlayerRepository).save(playerCaptor.capture());
        ArgumentCaptor<BattleAiParticipant> aiCaptor=ArgumentCaptor.forClass(BattleAiParticipant.class);
        verify(aiParticipantRepository).save(aiCaptor.capture(),same(saved));
        assertEquals(2,result.get("questionCount"));
        assertEquals(300,saved.getDurationSeconds());
        assertEquals(2,questionsCaptor.getValue().size());
        assertEquals(List.of(1L,3L),questionsCaptor.getValue().stream()
                .map(BattleQuestion::getQuestionId).toList());
        BattleQuestion canonicalQuestion=questionsCaptor.getValue().stream()
                .filter(snapshot->snapshot.getQuestionId().equals(3L)).findFirst().orElseThrow();
        assertEquals(Map.of("label","A"),canonicalQuestion.getCorrectAnswerSnapshot());
        assertEquals(3L,canonicalQuestion.getLegacyQuestionId());
        assertEquals(2,playerCaptor.getValue().getUnansweredQuestions());
        assertEquals(1L,aiCaptor.getValue().getAiParticipantId());
        assertEquals(2,aiCaptor.getValue().getUnansweredQuestions());
        verify(optionRepository).findByQuestionIdInOrderByQuestionIdAscLabelAsc(List.of(1L,2L,3L));
        verify(optionRepository,never()).findByQuestionIdOrderByLabelAsc(anyLong());
    }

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
                .matchConfig(Map.of("mode","AI","playerQuestionIds",Map.of(
                        String.valueOf(userId),List.of(61L,62L),
                        "AI:71",List.of(61L,62L))))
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
        BattleAnswer firstHumanAnswer=humanAnswer(matchId,61L,userId,500);
        firstHumanAnswer.setSubmittedAt(endedAt.minusSeconds(4));
        BattleAnswer secondHumanAnswer=humanAnswer(matchId,62L,userId,1_000);
        secondHumanAnswer.setSubmittedAt(endedAt.minusSeconds(30));
        BattleAiAnswer firstAiAnswer=aiAnswer(matchId,61L,71L,900);
        firstAiAnswer.setSubmittedAt(endedAt.minusSeconds(3));
        BattleAiAnswer secondAiAnswer=aiAnswer(matchId,62L,71L,1_000);
        secondAiAnswer.setSubmittedAt(endedAt.minusSeconds(29));

        when(matchPlayerRepository.findByMatchIdAndUserId(matchId, userId))
                .thenReturn(Optional.of(human));
        when(matchRepository.findById(matchId)).thenReturn(Optional.of(match));
        when(aiParticipantRepository.findByMatchId(matchId)).thenReturn(Optional.of(ai));
        when(battleQuestionRepository.findByMatchIdOrderByQuestionOrderAsc(matchId))
                .thenReturn(List.of(first, second));
        when(answerRepository.findByMatchIdAndUserId(matchId, userId))
                .thenReturn(List.of(firstHumanAnswer,secondHumanAnswer));
        when(aiAnswerRepository.findByMatchIdAndAiParticipantId(matchId, 71L))
                .thenReturn(List.of(firstAiAnswer,secondAiAnswer));

        Map<String, Object> result = aiBattleService.getAiMatchResult(userId, matchId);

        assertEquals("DRAW", result.get("result"));
        assertEquals(80, result.get("humanHealth"));
        assertEquals(80, result.get("aiHealth"));
        Map<?,?> lastAttack=(Map<?,?>)result.get("lastAttack");
        assertEquals("BOTH",lastAttack.get("attacker"));
        assertEquals(62L,lastAttack.get("battleQuestionId"));
        List<?> combatEvents=(List<?>)result.get("combatEvents");
        assertEquals(4,combatEvents.size());
        assertEquals(List.of(
                        "51:answer:PLAYER:61:legacy","51:answer:AI:61:legacy",
                        "51:answer:PLAYER:62:legacy","51:answer:AI:62:legacy"),
                combatEvents.stream().map(event->((Map<?,?>)event).get("eventId")).toList());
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
                .startedAt(endedAt.minusSeconds(30)).endedAt(endedAt)
                .matchConfig(Map.of("mode","AI","playerQuestionIds",Map.of(
                        String.valueOf(userId),List.of(62L),"AI:72",List.of(62L))))
                .build();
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
    void aiAnswerWaitsForConfiguredResponseDelay() {
        Long matchId=81L;
        Long userId=12L;
        Long aiId=71L;
        Long questionId=61L;
        OffsetDateTime startedAt=OffsetDateTime.now(ZoneOffset.UTC).minusNanos(100_000_000);
        BattleAiParticipant ai=BattleAiParticipant.builder()
                .aiParticipantId(aiId).matchId(matchId).difficulty("NORMAL")
                .aiSeed(23L).score(0).correctAnswers(0).wrongAnswers(0)
                .unansweredQuestions(1).build();
        BattleQuestion question=BattleQuestion.builder()
                .matchId(matchId).battleQuestionId(questionId).questionOrder(1).points(1)
                .optionsSnapshot(List.of(Map.of("label","A","text","Correct"),
                        Map.of("label","B","text","Other")))
                .correctAnswerSnapshot(Map.of("label","A")).build();
        BattleMatch match=BattleMatch.builder()
                .matchId(matchId).matchStatus("IN_PROGRESS").battleMode("1V1")
                .questionCount(1).durationSeconds(60).startedAt(startedAt)
                .matchConfig(Map.of("mode","AI","playerQuestionIds",Map.of(
                        String.valueOf(userId),List.of(questionId),"AI:"+aiId,List.of(questionId))))
                .build();
        BattleMatchPlayer human=BattleMatchPlayer.builder()
                .matchId(matchId).userId(userId).unansweredQuestions(1).build();

        when(matchRepository.findAiMatchBatch(eq("IN_PROGRESS"),eq(0L),any()))
                .thenReturn(List.of(matchId));
        when(matchRepository.findById(matchId)).thenReturn(Optional.of(match));
        when(matchRepository.findForUpdateByMatchId(matchId)).thenReturn(Optional.of(match));
        when(aiParticipantRepository.findByMatchId(matchId)).thenReturn(Optional.of(ai));
        when(aiParticipantRepository.findAllByMatchId(matchId)).thenReturn(List.of(ai));
        when(matchPlayerRepository.findByMatchId(matchId)).thenReturn(List.of(human));
        when(battleQuestionRepository.findByMatchIdOrderByQuestionOrderAsc(matchId))
                .thenReturn(List.of(question));
        when(aiAnswerRepository.findByMatchIdAndBattleQuestionIdAndAiParticipantId(
                matchId,questionId,aiId)).thenReturn(Optional.empty());
        when(aiAnswerRepository.save(any(BattleAiAnswer.class),same(match)))
                .thenAnswer(invocation->invocation.getArgument(0));
        when(answerRepository.findByMatchIdAndUserId(matchId,userId)).thenReturn(List.of());
        when(aiAnswerRepository.findByMatchIdAndAiParticipantId(matchId,aiId)).thenReturn(List.of());
        when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenAnswer(invocation->new SimpleTransactionStatus());

        aiBattleService.processAiAnswers();

        verify(aiAnswerRepository,never()).save(
                any(BattleAiAnswer.class),any(BattleMatch.class));
        verify(matchRepository,never()).findForUpdateByMatchId(matchId);
        verifyNoInteractions(transactionManager);

        match.setStartedAt(OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(30));
        aiBattleService.processAiAnswers();

        ArgumentCaptor<BattleAiAnswer> answerCaptor=ArgumentCaptor.forClass(BattleAiAnswer.class);
        verify(aiAnswerRepository).save(answerCaptor.capture(),same(match));
        assertEquals("B",answerCaptor.getValue().getAnswerLabel());
        assertFalse(answerCaptor.getValue().getIsCorrect());
        ArgumentCaptor<Object> eventCaptor=ArgumentCaptor.forClass(Object.class);
        verify(messagingTemplate).convertAndSend(
                eq("/topic/battle/match.81.event"),eventCaptor.capture());
        assertEquals("AI_ANSWER_RESULT",((Map<?,?>)eventCaptor.getValue()).get("type"));
        verify(matchRepository,times(2)).findForUpdateByMatchId(matchId);
        verify(entityManager).refresh(match);
        verify(entityManager).clear();
        verify(transactionManager).commit(any());
    }

    @Test
    void aiMatchStateAdvancesHumanWithoutWaitingForAiAnswer() throws Exception {
        Long matchId=82L;
        Long userId=12L;
        Long aiId=72L;
        OffsetDateTime startedAt=OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(10);
        BattleQuestion first=BattleQuestion.builder()
                .matchId(matchId).battleQuestionId(81L).questionOrder(1).points(1).build();
        BattleQuestion second=BattleQuestion.builder()
                .matchId(matchId).battleQuestionId(82L).questionOrder(2).points(1)
                .promptSnapshot(Map.of("content","Question 2"))
                .optionsSnapshot(List.of(Map.of("label","A","text","Correct"),
                        Map.of("label","B","text","Other")))
                .correctAnswerSnapshot(Map.of("label","A")).build();
        BattleAnswer firstAnswer=humanAnswer(matchId,81L,userId,500);
        BattleAiParticipant ai=BattleAiParticipant.builder()
                .aiParticipantId(aiId).matchId(matchId).aiName("JEPS Challenger")
                .difficulty("NORMAL").jlptLevel("N5").aiSeed(1L).score(0)
                .correctAnswers(0).wrongAnswers(0).unansweredQuestions(2).build();
        BattleMatch match=BattleMatch.builder()
                .matchId(matchId).matchStatus("IN_PROGRESS").battleMode("1V1")
                .questionCount(2).durationSeconds(60).startedAt(startedAt)
                .matchConfig(Map.of("mode","AI","playerQuestionIds",Map.of(
                        String.valueOf(userId),List.of(81L,82L),"AI:"+aiId,List.of(81L,82L))))
                .build();
        BattleMatchPlayer human=BattleMatchPlayer.builder()
                .matchId(matchId).userId(userId).score(1).correctAnswers(1).wrongAnswers(0)
                .unansweredQuestions(1).build();

        when(matchRepository.findById(matchId)).thenReturn(Optional.of(match));
        when(matchPlayerRepository.findByMatchIdAndUserId(matchId,userId))
                .thenReturn(Optional.of(human));
        when(aiParticipantRepository.findByMatchId(matchId)).thenReturn(Optional.of(ai));
        when(battleQuestionRepository.findByMatchIdOrderByQuestionOrderAsc(matchId))
                .thenReturn(List.of(first,second));
        when(answerRepository.findByMatchIdAndUserId(matchId,userId)).thenReturn(List.of(firstAnswer));
        when(aiAnswerRepository.findByMatchIdAndAiParticipantId(matchId,aiId)).thenReturn(List.of());
        Map<String,Object> state=aiBattleService.getAiMatchState(userId,matchId);

        assertEquals(1,state.get("currentQuestionIndex"));
        assertEquals(82L,((Map<?,?>)state.get("question")).get("battleQuestionId"));
        assertEquals(false,state.get("answeredCurrentQuestion"));
        verify(entityManager).clear();
        verify(battleQuestionRepository,times(1)).findByMatchIdOrderByQuestionOrderAsc(matchId);
        verify(aiAnswerRepository).findByMatchIdAndAiParticipantId(matchId,aiId);
    }

    @Test
    void leavingAiMatchAbortsItWithoutAwardingVictory() {
        Long matchId=91L;
        Long userId=12L;
        OffsetDateTime startedAt=OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(10);
        BattleMatch match=BattleMatch.builder()
                .matchId(matchId).matchStatus("IN_PROGRESS").battleMode("1V1")
                .questionCount(1).durationSeconds(60).startedAt(startedAt)
                .matchConfig(Map.of("mode","AI","playerQuestionIds",Map.of(
                        String.valueOf(userId),List.of(1L),"AI:71",List.of(1L)))).build();
        BattleMatchPlayer human=BattleMatchPlayer.builder()
                .matchId(matchId).userId(userId).score(0).build();
        BattleAiParticipant ai=BattleAiParticipant.builder()
                .aiParticipantId(71L).matchId(matchId).score(0).build();
        BattleQuestion question=question(1L,1);

        when(matchPlayerRepository.findByMatchIdAndUserId(matchId,userId))
                .thenReturn(Optional.of(human));
        when(matchRepository.findForUpdateByMatchId(matchId)).thenReturn(Optional.of(match));
        when(matchRepository.findById(matchId)).thenReturn(Optional.of(match));
        when(aiParticipantRepository.findByMatchId(matchId)).thenReturn(Optional.of(ai));
        when(battleQuestionRepository.findByMatchIdOrderByQuestionOrderAsc(matchId))
                .thenReturn(List.of(question));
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

    private static Question activeQuestion(Long id,String content) {
        Question question=new Question();
        question.setId(id);
        question.setStatus("ACTIVE");
        question.setJlptLevel("N5");
        question.setQuestionType("MULTI_CHOICE");
        question.setContent(content);
        return question;
    }

    private static QuestionOption option(Long questionId,String label,String text,boolean correct) {
        return QuestionOption.builder().questionId(questionId).label(label)
                .optionText(text).isCorrect(correct).build();
    }

    private static BattleAnswer humanAnswer(Long matchId, Long questionId, Long userId, int responseTimeMs) {
        return BattleAnswer.builder()
                .matchId(matchId)
                .battleQuestionId(questionId)
                .userId(userId)
                .isCorrect(true)
                .pointsAwarded(1)
                .responseTimeMs(responseTimeMs)
                .submittedAt(OffsetDateTime.now(ZoneOffset.UTC))
                .build();
    }

    private static BattleAiAnswer aiAnswer(Long matchId, Long questionId, Long participantId, int responseTimeMs) {
        return BattleAiAnswer.builder()
                .matchId(matchId)
                .battleQuestionId(questionId)
                .aiParticipantId(participantId)
                .isCorrect(true)
                .pointsAwarded(1)
                .responseTimeMs(responseTimeMs)
                .submittedAt(OffsetDateTime.now(ZoneOffset.UTC))
                .build();
    }
}
