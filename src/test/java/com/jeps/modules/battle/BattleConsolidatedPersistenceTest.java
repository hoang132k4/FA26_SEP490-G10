package com.jeps.modules.battle;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.modules.battle.entity.*;
import com.jeps.modules.battle.repository.*;
import com.jeps.modules.battle.dto.BattleAnswerResult;
import com.jeps.modules.battle.service.AiBattleService;
import com.jeps.modules.battle.service.BattleService;
import com.jeps.modules.battle.service.BattleRoundState;
import com.jeps.modules.battle.service.BattleStatus;
import com.jeps.modules.coin.service.CoinService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.EntityTransaction;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.dao.DataAccessException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@ActiveProfiles("test")
@TestPropertySource(properties = "battle.ai-sweep-ms=60000")
@Transactional
class BattleConsolidatedPersistenceTest {
    @Autowired private BattleRoomRepository roomRepository;
    @Autowired private BattleRoomPlayerRepository roomPlayerRepository;
    @Autowired private BattleMatchRepository matchRepository;
    @Autowired private BattleMatchPlayerRepository matchPlayerRepository;
    @Autowired private BattleLeaderboardRepository leaderboardRepository;
    @Autowired private BattleQuestionRepository questionRepository;
    @Autowired private BattleAnswerRepository answerRepository;
    @Autowired private BattleTeamRepository teamRepository;
    @Autowired private BattleTeamMemberRepository teamMemberRepository;
    @Autowired private BattleAiParticipantRepository aiParticipantRepository;
    @Autowired private BattleAiAnswerRepository aiAnswerRepository;
    @Autowired private BattleService battleService;
    @Autowired private AiBattleService aiBattleService;
    @Autowired private EntityManager entityManager;
    @Autowired private EntityManagerFactory entityManagerFactory;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private ObjectMapper objectMapper;
    @MockBean private CoinService coinService;

    @Test
    void overviewQueriesLimitHistoryAndLeaderboardRowsInTheDatabase() {
        Long userId=98401L;
        OffsetDateTime now=OffsetDateTime.now(ZoneOffset.UTC);
        List<Long> expectedRecentMatchIds=new ArrayList<>();
        for(int index=0;index<7;index++) {
            OffsetDateTime endedAt=now.minusSeconds(index+1L);
            BattleMatch match=matchRepository.saveAndFlush(BattleMatch.builder()
                    .battleMode("1V1").matchStatus(BattleStatus.Match.FINISHED)
                    .questionCount(1).durationSeconds(60).matchConfig(Map.of())
                    .createdAt(endedAt.minusMinutes(1)).startedAt(endedAt.minusMinutes(1))
                    .endedAt(endedAt).build());
            matchPlayerRepository.save(BattleMatchPlayer.builder()
                    .matchId(match.getMatchId()).userId(userId).joinedAt(endedAt.minusMinutes(1)).build());
            expectedRecentMatchIds.add(match.getMatchId());

            leaderboardRepository.save(BattleLeaderboard.builder()
                    .userId(userId+index).battleMode("1V1").periodType("ALL_TIME")
                    .matchesPlayed(10).wins(index).losses(0).draws(0)
                    .totalScore(index*100L).totalCorrectAnswers(index*10L)
                    .updatedAt(now).build());
        }

        List<BattleMatchPlayer> recent=matchPlayerRepository.findRecentFinishedByUserId(
                userId,PageRequest.of(0,5));
        List<BattleLeaderboard> top=leaderboardRepository.findRanking(
                "1V1","ALL_TIME",PageRequest.of(0,5));

        assertEquals(expectedRecentMatchIds.subList(0,5),
                recent.stream().map(BattleMatchPlayer::getMatchId).toList());
        assertEquals(5,top.size());
        assertEquals(List.of(userId+6,userId+5,userId+4,userId+3,userId+2),
                top.stream().map(BattleLeaderboard::getUserId).toList());
        assertEquals(3,leaderboardRepository.countHigherRanked(
                "1V1","ALL_TIME",userId+3,3,300L,30L));
    }

    @Test
    void overviewBuildsAiHistoryFromBatchedBattleRecords() {
        Long userId=98402L;
        OffsetDateTime startedAt=OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(2);
        BattleMatch match=matchRepository.saveAndFlush(BattleMatch.builder()
                .battleMode("1V1").matchStatus(BattleStatus.Match.FINISHED)
                .questionCount(1).durationSeconds(60)
                .matchConfig(Map.of("mode","AI","playerQuestionIds",
                        Map.of(String.valueOf(userId),List.of(1L),"AI:1",List.of(1L))))
                .winnerUserId(userId).createdAt(startedAt).startedAt(startedAt)
                .endedAt(startedAt.plusSeconds(60)).build());
        matchPlayerRepository.save(BattleMatchPlayer.builder()
                .matchId(match.getMatchId()).userId(userId).score(2).correctAnswers(1)
                .wrongAnswers(0).unansweredQuestions(0).playerStatus("FINISHED")
                .joinedAt(startedAt).finishedAt(match.getEndedAt()).build());
        BattleAiParticipant ai=BattleAiParticipant.builder()
                .aiParticipantId(1L).matchId(match.getMatchId()).aiName("JEPS Rookie")
                .difficulty("EASY").jlptLevel("N5").score(0).correctAnswers(0)
                .wrongAnswers(1).unansweredQuestions(0).participantStatus("FINISHED")
                .aiSeed(1L).createdAt(startedAt).updatedAt(match.getEndedAt()).build();
        aiParticipantRepository.save(ai,match);
        questionRepository.save(answerableQuestion(match.getMatchId(),1L,1));
        answerRepository.save(BattleAnswer.builder()
                .matchId(match.getMatchId()).battleQuestionId(1L).userId(userId)
                .answerSnapshot(Map.of("label","A")).isCorrect(true).pointsAwarded(2)
                .submittedAt(startedAt.plusSeconds(5)).build(),match);
        aiAnswerRepository.save(BattleAiAnswer.builder()
                .matchId(match.getMatchId()).aiParticipantId(ai.getAiParticipantId())
                .battleQuestionId(1L).answerLabel("B").isCorrect(false).pointsAwarded(0)
                .submittedAt(startedAt.plusSeconds(6)).build(),match);

        Map<String,Object> overview=battleService.getPlayerOverview(userId);
        @SuppressWarnings("unchecked")
        List<Map<String,Object>> recentBattles=(List<Map<String,Object>>)overview.get("recentBattles");

        assertEquals(1,recentBattles.size());
        assertEquals("AI",recentBattles.get(0).get("gameType"));
        assertEquals("WIN",recentBattles.get(0).get("result"));
        assertEquals(2,recentBattles.get(0).get("score"));
    }

    @Test
    @Transactional(propagation=Propagation.NOT_SUPPORTED)
    void committedAiAnswerIsVisibleToFreshStateReadAndDuplicateRequestIsIdempotent() {
        OffsetDateTime startedAt=OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(1);
        Long userId=98101L;
        List<Long> questionIds=List.of(1L,2L);
        BattleMatch match=matchRepository.save(BattleMatch.builder()
                .battleMode("1V1").matchStatus("IN_PROGRESS").questionCount(2)
                .durationSeconds(300)
                .matchConfig(Map.of(
                        "mode","AI",
                        "jlptLevel","N5",
                        "roundLifecycle","SHARED_V1",
                        "currentQuestionIndex",0,
                        "stateVersion",1,
                        "playerQuestionIds",Map.of(
                                String.valueOf(userId),questionIds,
                                "AI:1",questionIds),
                        "playerQuestionProgress",Map.of(
                                String.valueOf(userId),Map.of(
                                        "index",0,"startedAt",startedAt.toString()),
                                "AI:1",Map.of(
                                        "index",0,"startedAt",startedAt.toString()))))
                .createdAt(startedAt).startedAt(startedAt).build());
        matchPlayerRepository.save(BattleMatchPlayer.builder()
                .matchId(match.getMatchId()).userId(userId).score(99).correctAnswers(99)
                .wrongAnswers(99).unansweredQuestions(0).playerStatus("ACTIVE")
                .joinedAt(startedAt).build());
        aiParticipantRepository.save(BattleAiParticipant.builder()
                .aiParticipantId(1L).matchId(match.getMatchId()).aiName("JEPS Rookie")
                .difficulty("EASY").jlptLevel("N5").score(77).correctAnswers(77).wrongAnswers(0)
                .unansweredQuestions(2).participantStatus("ACTIVE").aiSeed(1L)
                .createdAt(startedAt).updatedAt(startedAt).build(),lockedMatch(match.getMatchId()));
        questionRepository.saveAll(List.of(
                answerableQuestion(match.getMatchId(),1L,1),
                answerableQuestion(match.getMatchId(),2L,2)));

        BattleAnswerResult first=battleService.submitAnswer(
                userId,match.getMatchId(),1L,"A",null,"human-answer-1");
        BattleAnswerResult retry=battleService.submitAnswer(
                userId,match.getMatchId(),1L,"A",null,"human-answer-1");
        Map<String,Object> state=aiBattleService.getAiMatchState(userId,match.getMatchId());

        assertEquals(1,first.score());
        assertEquals(first,retry);
        assertEquals(1,answerRepository.findByMatchIdAndUserId(
                match.getMatchId(),userId).size());
        assertEquals(1,state.get("humanScore"));
        assertEquals(0,state.get("aiScore"));
        assertEquals(1,state.get("currentQuestionIndex"));
        assertEquals(false,state.get("answeredCurrentQuestion"));
        assertEquals(1,matchPlayerRepository.findByMatchIdAndUserId(
                match.getMatchId(),userId).orElseThrow().getScore());
        assertThrows(ResponseStatusException.class,()->battleService.submitAnswer(
                userId,match.getMatchId(),1L,"A",null,"different-request"));
        assertThrows(ResponseStatusException.class,()->battleService.submitAnswer(
                userId,match.getMatchId(),1L,"B",null,"human-answer-1"));

        new TransactionTemplate(transactionManager).executeWithoutResult(status->{
            BattleMatch locked=matchRepository.findForUpdateByMatchId(match.getMatchId())
                    .orElseThrow();
            locked.setMatchStatus("FINISHED");
            matchRepository.saveAndFlush(locked);
        });
        assertEquals(first,battleService.submitAnswer(
                userId,match.getMatchId(),1L,"A",null,"human-answer-1"));
    }

    @Test
    void rejectsStaleBattleQuestionIdInsteadOfAcceptingALaterSnapshot() {
        OffsetDateTime startedAt=OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(1);
        Long userId=98102L;
        BattleMatch match=matchRepository.save(BattleMatch.builder()
                .battleMode("1V1").matchStatus("IN_PROGRESS").questionCount(2)
                .durationSeconds(300)
                .matchConfig(Map.of(
                        "mode","AI",
                        "jlptLevel","N5",
                        "roundLifecycle","SHARED_V1",
                        "currentQuestionIndex",0,
                        "stateVersion",1,
                        "playerQuestionIds",Map.of(
                                String.valueOf(userId),List.of(1L,2L),
                                "AI:1",List.of(1L,2L))))
                .createdAt(startedAt).startedAt(startedAt).build());
        matchPlayerRepository.save(BattleMatchPlayer.builder()
                .matchId(match.getMatchId()).userId(userId).score(0).correctAnswers(0)
                .wrongAnswers(0).unansweredQuestions(2).playerStatus("ACTIVE")
                .joinedAt(startedAt).build());
        aiParticipantRepository.save(BattleAiParticipant.builder()
                .aiParticipantId(1L).matchId(match.getMatchId()).aiName("JEPS Rookie")
                .difficulty("EASY").jlptLevel("N5").score(0).correctAnswers(0).wrongAnswers(0)
                .unansweredQuestions(2).participantStatus("ACTIVE").aiSeed(1L)
                .createdAt(startedAt).updatedAt(startedAt).build(),lockedMatch(match.getMatchId()));
        questionRepository.saveAll(List.of(
                answerableQuestion(match.getMatchId(),1L,1),
                answerableQuestion(match.getMatchId(),2L,2)));

        ResponseStatusException exception=assertThrows(ResponseStatusException.class,
                ()->battleService.submitAnswer(
                        userId,match.getMatchId(),2L,"A",null,"stale-question"));

        assertEquals(409,exception.getStatusCode().value());
        assertTrue(exception.getReason().contains("câu hiện tại"));
        assertTrue(answerRepository.findByMatchId(match.getMatchId()).isEmpty());
    }

    @Test
    @Transactional(propagation=Propagation.NOT_SUPPORTED)
    void concurrentPlayersCanSubmitWithoutOverwritingEachOthersJsonAnswers() throws Exception {
        OffsetDateTime startedAt=OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(1);
        Long firstUserId=98201L;
        Long secondUserId=98202L;
        BattleMatch match=matchRepository.save(BattleMatch.builder()
                .battleMode("1V1").matchStatus("IN_PROGRESS").questionCount(1)
                .durationSeconds(300).matchConfig(Map.of("jlptLevel","N5"))
                .createdAt(startedAt).startedAt(startedAt).build());
        matchPlayerRepository.save(BattleMatchPlayer.builder()
                .matchId(match.getMatchId()).userId(firstUserId).score(0).correctAnswers(0)
                .wrongAnswers(0).unansweredQuestions(1).playerStatus("ACTIVE")
                .joinedAt(startedAt).build());
        matchPlayerRepository.save(BattleMatchPlayer.builder()
                .matchId(match.getMatchId()).userId(secondUserId).score(0).correctAnswers(0)
                .wrongAnswers(0).unansweredQuestions(1).playerStatus("ACTIVE")
                .joinedAt(startedAt).build());
        questionRepository.save(answerableQuestion(match.getMatchId(),1L,1));

        ExecutorService executor=Executors.newFixedThreadPool(2);
        CountDownLatch ready=new CountDownLatch(2);
        CountDownLatch start=new CountDownLatch(1);
        try {
            Future<BattleAnswerResult> first=executor.submit(()->{
                ready.countDown();
                start.await();
                return battleService.submitAnswer(
                        firstUserId,match.getMatchId(),1L,"A",null,"pvp-first");
            });
            Future<BattleAnswerResult> second=executor.submit(()->{
                ready.countDown();
                start.await();
                return battleService.submitAnswer(
                        secondUserId,match.getMatchId(),1L,"A",null,"pvp-second");
            });
            assertTrue(ready.await(5,TimeUnit.SECONDS));
            start.countDown();
            assertEquals(1,first.get(10,TimeUnit.SECONDS).score());
            assertEquals(1,second.get(10,TimeUnit.SECONDS).score());
        } finally {
            executor.shutdownNow();
        }

        assertEquals(2,answerRepository.findByMatchId(match.getMatchId()).size());
        assertEquals(1,matchPlayerRepository.findByMatchIdAndUserId(
                match.getMatchId(),firstUserId).orElseThrow().getScore());
        assertEquals(1,matchPlayerRepository.findByMatchIdAndUserId(
                match.getMatchId(),secondUserId).orElseThrow().getScore());
    }

    @Test
    void storesRoomParticipantsAndRelationalMatchChildren() {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        BattleRoom room = roomRepository.save(BattleRoom.builder()
                .roomCode("ROOM01")
                .hostUserId(101L)
                .battleMode("TEAM")
                .roomStatus("WAITING")
                .maxPlayers(2)
                .isPrivate(true)
                .settings(Map.of("matchmaking", false))
                .createdAt(now)
                .build());
        roomPlayerRepository.save(BattleRoomPlayer.builder()
                .roomId(room.getRoomId())
                .userId(101L)
                .playerStatus("READY")
                .joinedAt(now)
                .readyAt(now)
                .build());

        BattleMatch match = matchRepository.save(BattleMatch.builder()
                .roomId(room.getRoomId())
                .battleMode("TEAM")
                .matchStatus("IN_PROGRESS")
                .questionCount(1)
                .durationSeconds(60)
                .matchConfig(Map.of("jlptLevel", "N5"))
                .createdAt(now)
                .startedAt(now)
                .build());
        matchPlayerRepository.save(BattleMatchPlayer.builder()
                .matchId(match.getMatchId())
                .userId(101L)
                .score(1)
                .correctAnswers(1)
                .wrongAnswers(0)
                .unansweredQuestions(0)
                .playerStatus("ACTIVE")
                .joinedAt(now)
                .build());
        BattleQuestion question = questionRepository.save(BattleQuestion.builder()
                .matchId(match.getMatchId())
                .battleQuestionId(1L)
                .questionId(501L)
                .legacyQuestionId(501L)
                .questionOrder(1)
                .questionType("MULTI_CHOICE")
                .promptSnapshot(Map.of("content", "Prompt"))
                .optionsSnapshot(List.of(Map.of("label", "A", "text", "Answer")))
                .correctAnswerSnapshot(Map.of("label", "A"))
                .points(1)
                .createdAt(now)
                .build());
        answerRepository.save(BattleAnswer.builder()
                .matchId(match.getMatchId())
                .battleQuestionId(question.getBattleQuestionId())
                .userId(101L)
                .answerSnapshot(Map.of("label", "A"))
                .isCorrect(true)
                .pointsAwarded(1)
                .responseTimeMs(1200)
                .submittedAt(now)
                .build(),match);
        BattleTeam team = teamRepository.save(BattleTeam.builder()
                .matchId(match.getMatchId())
                .teamNumber((short) 1)
                .teamName("Team 1")
                .totalScore(1)
                .createdAt(now)
                .build());
        teamMemberRepository.save(BattleTeamMember.builder()
                .matchId(match.getMatchId())
                .teamId(team.getTeamId())
                .userId(101L)
                .joinedAt(now)
                .build());
        BattleAiParticipant participant = aiParticipantRepository.save(BattleAiParticipant.builder()
                .matchId(match.getMatchId())
                .aiParticipantId(1L)
                .aiName("JEPS Challenger")
                .difficulty("NORMAL")
                .jlptLevel("N5")
                .score(0)
                .correctAnswers(0)
                .wrongAnswers(0)
                .unansweredQuestions(1)
                .participantStatus("ACTIVE")
                .aiSeed(42L)
                .createdAt(now)
                .updatedAt(now)
                .build(),match);
        aiAnswerRepository.save(BattleAiAnswer.builder()
                .matchId(match.getMatchId())
                .aiParticipantId(participant.getAiParticipantId())
                .battleQuestionId(question.getBattleQuestionId())
                .answerLabel("A")
                .isCorrect(true)
                .pointsAwarded(1)
                .responseTimeMs(1500)
                .submittedAt(now)
                .build(),match);

        entityManager.flush();
        entityManager.clear();

        BattleRoom storedRoom = roomRepository.findById(room.getRoomId()).orElseThrow();
        assertEquals(101L, storedRoom.getParticipantsData().get(0).getUserId());
        assertEquals("READY", storedRoom.getParticipantsData().get(0).getPlayerStatus());
        assertEquals(Boolean.FALSE, storedRoom.getSettings().get("matchmaking"));
        List<BattleRoomPlayer> activeRoomPlayers =
                roomPlayerRepository.findByRoomIdAndLeftAtIsNull(room.getRoomId());
        BattleRoomPlayer secondRoomPlayer = BattleRoomPlayer.builder()
                .roomId(room.getRoomId())
                .userId(102L)
                .playerStatus("READY")
                .joinedAt(now)
                .build();
        activeRoomPlayers.add(secondRoomPlayer);
        roomPlayerRepository.save(secondRoomPlayer);
        assertEquals(2, roomRepository.findById(room.getRoomId()).orElseThrow()
                .getParticipantsData().size());

        questionRepository.saveAll(List.of(
                BattleQuestion.builder().matchId(match.getMatchId()).battleQuestionId(2L)
                        .legacyQuestionId(2L).questionOrder(2)
                        .promptSnapshot(Map.of("content", "Second prompt")).build(),
                BattleQuestion.builder().matchId(match.getMatchId()).battleQuestionId(3L)
                        .legacyQuestionId(3L).questionOrder(3)
                        .promptSnapshot(Map.of("content", "Third prompt")).build()));
        matchPlayerRepository.saveAll(List.of(
                BattleMatchPlayer.builder().matchId(match.getMatchId()).userId(102L)
                        .score(0).correctAnswers(0).wrongAnswers(0).unansweredQuestions(1).build(),
                BattleMatchPlayer.builder().matchId(match.getMatchId()).userId(103L)
                        .score(0).correctAnswers(0).wrongAnswers(0).unansweredQuestions(1).build()));

        BattleMatch storedMatch = matchRepository.findById(match.getMatchId()).orElseThrow();
        assertEquals("N5", storedMatch.getMatchConfig().get("jlptLevel"));
        assertTrue(matchPlayerRepository.findByMatchId(match.getMatchId()).stream()
                .anyMatch(player -> player.getUserId().equals(101L)));
        List<BattleQuestion> storedQuestions =
                questionRepository.findByMatchIdOrderByQuestionOrderAsc(match.getMatchId());
        assertEquals(question.getBattleQuestionId(),
                storedQuestions.get(0).getBattleQuestionId());
        assertEquals(3,storedQuestions.size());
        assertEquals("A", answerRepository.findByMatchId(match.getMatchId()).get(0)
                .getAnswerSnapshot().get("label"));
        assertEquals(team.getTeamId(), storedMatch.getTeamMembersData().get(0).getTeamId());
        assertEquals(1L, aiParticipantRepository.findByMatchId(match.getMatchId())
                .orElseThrow().getAiParticipantId());
        assertEquals("A", aiAnswerRepository.findByMatchId(match.getMatchId()).get(0).getAnswerLabel());
        assertEquals(List.of(101L,102L,103L),matchPlayerRepository.findByMatchId(match.getMatchId())
                .stream().map(BattleMatchPlayer::getUserId).sorted().toList());
        teamRepository.findByMatchIdOrderByTeamNumberAsc(match.getMatchId())
                .sort(java.util.Comparator.comparing(BattleTeam::getTeamNumber));
        JsonNode responseJson = objectMapper.valueToTree(storedMatch);
        assertFalse(responseJson.has("answersData"));
        assertFalse(responseJson.has("answers_data"));
    }

    @Test
    void relationalChildrenPreserveQuestionSnapshotsAndRejectCrossMatchAnswers() {
        OffsetDateTime createdAt=OffsetDateTime.now(ZoneOffset.UTC);
        BattleMatch match=matchRepository.saveAndFlush(BattleMatch.builder()
                .battleMode("1V1").matchStatus("IN_PROGRESS").questionCount(2)
                .durationSeconds(60).matchConfig(Map.of()).createdAt(createdAt)
                .startedAt(createdAt).build());
        matchPlayerRepository.save(BattleMatchPlayer.builder()
                .matchId(match.getMatchId()).userId(81101L).score(0).joinedAt(createdAt).build());
        BattleAiParticipant ai=aiParticipantRepository.save(BattleAiParticipant.builder()
                .matchId(match.getMatchId()).aiParticipantId(71L).aiName("Test AI")
                .createdAt(createdAt).updatedAt(createdAt).build(),match);

        BattleQuestion canonical=BattleQuestion.builder()
                .matchId(match.getMatchId()).battleQuestionId(901L).questionId(55L).legacyQuestionId(55L)
                .questionOrder(1).promptSnapshot(Map.of("content","Canonical snapshot"))
                .createdAt(createdAt).build();
        BattleQuestion historical=BattleQuestion.builder()
                .matchId(match.getMatchId()).battleQuestionId(902L).questionId(null)
                .legacyQuestionId(24L).questionOrder(2).questionType("SINGLE_CHOICE")
                .promptSnapshot(Map.of("content","Historical question"))
                .optionsSnapshot(List.of(Map.of("label","A","text","Choice")))
                .correctAnswerSnapshot(Map.of("label","A"))
                .explanationSnapshot(objectMapper.valueToTree("Historical explanation"))
                .points(2).createdAt(createdAt).build();
        questionRepository.saveAll(List.of(historical,canonical));

        List<BattleQuestion> orderedQuestions=
                questionRepository.findByMatchIdOrderByQuestionOrderAsc(match.getMatchId());
        assertEquals(List.of(901L,902L),orderedQuestions.stream()
                .map(BattleQuestion::getBattleQuestionId).toList());
        assertNotNull(orderedQuestions.get(0).getId());
        assertEquals(24L,orderedQuestions.get(1).getLegacyQuestionId());
        assertEquals("Historical question",
                orderedQuestions.get(1).getPromptSnapshot().get("content"));
        assertEquals("Historical explanation",
                orderedQuestions.get(1).getExplanationSnapshot().textValue());
        assertEquals(Map.of("label","A"),orderedQuestions.get(1).getCorrectAnswerSnapshot());

        BattleAnswer answer=BattleAnswer.builder().matchId(match.getMatchId())
                .battleQuestionId(901L).userId(81101L).answerSnapshot(Map.of("label","A"))
                .isCorrect(true).pointsAwarded(1).submittedAt(createdAt).build();
        answerRepository.save(answer,match);
        answerRepository.save(answer,match);
        List<BattleAnswer> savedAnswers=answerRepository.findByMatchId(match.getMatchId());
        assertEquals(1,savedAnswers.size());
        assertNotNull(savedAnswers.get(0).getId());
        assertNotNull(savedAnswers.get(0).getAnswerId());
        assertThrows(DataAccessException.class,()->answerRepository.save(
                BattleAnswer.builder().matchId(match.getMatchId()).battleQuestionId(901L)
                        .userId(99999L).submittedAt(createdAt).build(),match));

        BattleAiAnswer aiAnswer=aiAnswerRepository.save(BattleAiAnswer.builder()
                .matchId(match.getMatchId())
                .aiParticipantId(71L).battleQuestionId(902L).answerLabel("A")
                .isCorrect(true).pointsAwarded(2).submittedAt(createdAt).build(),match);
        assertEquals(1,aiAnswerRepository.findByMatchId(match.getMatchId()).size());
        assertNotNull(ai.getId());
        assertNotNull(aiAnswer.getId());
        assertNotNull(aiAnswer.getAiAnswerId());
        assertThrows(DataAccessException.class,()->aiAnswerRepository.save(
                BattleAiAnswer.builder().matchId(match.getMatchId()).aiParticipantId(72L)
                        .battleQuestionId(902L).submittedAt(createdAt).build(),match));

        BattleMatch otherMatch=matchRepository.saveAndFlush(BattleMatch.builder()
                .battleMode("1V1").matchStatus("IN_PROGRESS").questionCount(1)
                .durationSeconds(60).matchConfig(Map.of()).createdAt(createdAt)
                .startedAt(createdAt).build());
        matchPlayerRepository.save(BattleMatchPlayer.builder()
                .matchId(otherMatch.getMatchId()).userId(81101L).joinedAt(createdAt).build());
        aiParticipantRepository.save(BattleAiParticipant.builder()
                .matchId(otherMatch.getMatchId()).aiParticipantId(71L).createdAt(createdAt)
                .updatedAt(createdAt).build(),otherMatch);
        questionRepository.save(BattleQuestion.builder().matchId(otherMatch.getMatchId())
                .battleQuestionId(903L).legacyQuestionId(903L)
                .questionOrder(1).createdAt(createdAt).build());
        assertThrows(DataAccessException.class,()->answerRepository.save(
                BattleAnswer.builder().matchId(otherMatch.getMatchId())
                        .battleQuestionId(901L).userId(81101L).submittedAt(createdAt).build(),otherMatch));
        assertThrows(DataAccessException.class,()->aiAnswerRepository.save(
                BattleAiAnswer.builder().matchId(otherMatch.getMatchId()).aiParticipantId(71L)
                        .battleQuestionId(901L).submittedAt(createdAt).build(),otherMatch));
    }

    @Test
    void schedulerUsesBoundedAiBatchesAndSelectsOnlyExpiredDeadlines() {
        OffsetDateTime startedAt=OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(120);
        BattleRoom room=roomRepository.save(BattleRoom.builder()
                .roomCode("ROOM02").hostUserId(101L).battleMode("1V1")
                .roomStatus("IN_PROGRESS").maxPlayers(2).isPrivate(true)
                .settings(Map.of()).createdAt(startedAt).build());
        BattleMatch aiMatch=matchRepository.save(BattleMatch.builder()
                .roomId(null).battleMode("1V1").matchStatus("IN_PROGRESS")
                .questionCount(1).durationSeconds(60).matchConfig(Map.of("mode","AI"))
                .createdAt(startedAt).startedAt(startedAt).build());
        matchRepository.save(BattleMatch.builder()
                .roomId(room.getRoomId()).battleMode("1V1").matchStatus("IN_PROGRESS")
                .questionCount(1).durationSeconds(60).matchConfig(Map.of())
                .createdAt(startedAt).startedAt(startedAt).build());
        BattleMatch expiredMatch=matchRepository.save(BattleMatch.builder()
                .roomId(room.getRoomId()).battleMode("1V1").matchStatus("IN_PROGRESS")
                .questionCount(1).durationSeconds(5).matchConfig(Map.of())
                .createdAt(startedAt).startedAt(startedAt).build());

        List<Long> aiCandidates=matchRepository.findAiMatchBatch(
                "IN_PROGRESS",0L,PageRequest.of(0,10));
        assertTrue(aiCandidates.contains(aiMatch.getMatchId()));
        assertEquals(1,matchRepository.findAiMatchBatch(
                "IN_PROGRESS",0L,PageRequest.of(0,1)).size());
        List<BattleMatchRepository.MatchDeadlineCandidate> dueMatches=
                matchRepository.findDueMatchCandidatesByStatus("IN_PROGRESS",
                        OffsetDateTime.now(ZoneOffset.UTC),PageRequest.of(0,10));
        assertTrue(dueMatches.stream().anyMatch(candidate->
                candidate.getMatchId().equals(expiredMatch.getMatchId())));
        assertEquals(1,matchRepository.findDueMatchCandidatesByStatus(
                "IN_PROGRESS",OffsetDateTime.now(ZoneOffset.UTC),PageRequest.of(0,1)).size());
    }

    @Test
    void consecutiveAiAnswersPersistAndIncreasePlayerScore() throws InterruptedException {
        OffsetDateTime startedAt=OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(2);
        BattleMatch match=matchRepository.save(BattleMatch.builder()
                .battleMode("1V1").matchStatus("IN_PROGRESS").questionCount(2)
                .durationSeconds(300).matchConfig(Map.of("mode","AI","playerQuestionIds",
                        Map.of("7001",List.of(1L,2L))))
                .createdAt(startedAt).startedAt(startedAt).build());
        BattleMatchPlayer player=matchPlayerRepository.save(BattleMatchPlayer.builder()
                .matchId(match.getMatchId()).userId(7001L).score(0).correctAnswers(0)
                .wrongAnswers(0).unansweredQuestions(2).playerStatus("ACTIVE").joinedAt(startedAt).build());
        List<BattleQuestion> questions=List.of(
                answerableQuestion(match.getMatchId(),1L,1),
                answerableQuestion(match.getMatchId(),2L,2));
        questionRepository.saveAll(questions);
        matchRepository.save(match);

        BattleAnswerResult first=battleService.submitAnswer(
                player.getUserId(),match.getMatchId(),1L,"A",null);
        assertEquals(1,first.score());

        Thread.sleep(1600);
        BattleAnswerResult second=battleService.submitAnswer(
                player.getUserId(),match.getMatchId(),2L,"A",null);

        assertEquals(1,second.points());
        assertEquals(2,second.score());
        entityManager.flush();
        entityManager.clear();
        assertEquals(2,answerRepository.findByMatchIdAndUserId(match.getMatchId(),player.getUserId()).size());
        assertEquals(2,matchPlayerRepository.findByMatchIdAndUserId(match.getMatchId(),player.getUserId())
                .orElseThrow().getScore());
    }

    @Test
    void pvpMovesEachPlayerForwardImmediatelyAfterAnyAnswer() {
        OffsetDateTime startedAt=OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(10);
        Long userId=7101L;
        BattleMatch match=matchRepository.save(BattleMatch.builder()
                .battleMode("1V1").matchStatus("IN_PROGRESS").questionCount(2)
                .durationSeconds(300)
                .matchConfig(Map.of("jlptLevel","N5","playerQuestionProgress",Map.of(
                        String.valueOf(userId),Map.of("index",0,"startedAt",startedAt.toString()))))
                .createdAt(startedAt).startedAt(startedAt).build());
        matchPlayerRepository.save(BattleMatchPlayer.builder()
                .matchId(match.getMatchId()).userId(userId).score(0).correctAnswers(0)
                .wrongAnswers(0).unansweredQuestions(2).playerStatus("ACTIVE")
                .joinedAt(startedAt).build());
        matchPlayerRepository.save(BattleMatchPlayer.builder()
                .matchId(match.getMatchId()).userId(userId+1).score(0).correctAnswers(0)
                .wrongAnswers(0).unansweredQuestions(2).playerStatus("ACTIVE")
                .joinedAt(startedAt).build());
        questionRepository.saveAll(List.of(
                answerableQuestion(match.getMatchId(),1L,1),
                answerableQuestion(match.getMatchId(),2L,2)));

        Map<String,Object> firstState=battleService.getMatchState(userId,match.getMatchId());
        assertEquals(0,firstState.get("currentQuestionIndex"));
        assertEquals(1L,((Map<?,?>)firstState.get("question")).get("battleQuestionId"));

        BattleAnswerResult first=battleService.submitAnswer(
                userId,match.getMatchId(),1L,"B",null);
        assertFalse(first.isCorrect());
        assertEquals(0,first.score());

        Map<String,Object> nextState=battleService.getMatchState(userId,match.getMatchId());
        assertEquals(1,nextState.get("currentQuestionIndex"));
        assertEquals(2L,((Map<?,?>)nextState.get("question")).get("battleQuestionId"));
        assertEquals(false,nextState.get("answeredCurrentQuestion"));

        battleService.submitAnswer(userId+1,match.getMatchId(),1L,"A",null);
        Map<String,Object> secondState=battleService.getMatchState(userId,match.getMatchId());
        assertEquals(1,secondState.get("currentQuestionIndex"));
        assertEquals(2L,((Map<?,?>)secondState.get("question")).get("battleQuestionId"));

        BattleAnswerResult second=battleService.submitAnswer(
                userId,match.getMatchId(),2L,"A",null);
        assertTrue(second.isCorrect());
        assertEquals(1,second.score());
        Map<String,Object> secondWaitingState=battleService.getMatchState(userId,match.getMatchId());
        assertEquals(2,secondWaitingState.get("currentQuestionIndex"));
        assertEquals(true,secondWaitingState.get("playerFinished"));
        BattleAnswerResult opponentSecond=battleService.submitAnswer(
                userId+1,match.getMatchId(),2L,"A",null);
        assertEquals(2,opponentSecond.score());
        entityManager.flush();
        entityManager.clear();
        assertEquals(2,answerRepository.findByMatchIdAndUserId(match.getMatchId(),userId).size());
        assertEquals(1,matchPlayerRepository.findByMatchIdAndUserId(match.getMatchId(),userId)
                .orElseThrow().getScore());
        assertEquals("FINISHED",matchRepository.findById(match.getMatchId()).orElseThrow()
                .getMatchStatus());
    }

    @Test
    void pvpFinishesImmediatelyWhenOpponentHealthReachesZero() {
        OffsetDateTime startedAt=OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(10);
        Long attackerId=7105L;
        Long defenderId=7106L;
        BattleMatch match=matchRepository.save(BattleMatch.builder()
                .battleMode("1V1").matchStatus("IN_PROGRESS").questionCount(10)
                .durationSeconds(300).matchConfig(Map.of("jlptLevel","N5"))
                .createdAt(startedAt).startedAt(startedAt).build());
        matchPlayerRepository.save(BattleMatchPlayer.builder()
                .matchId(match.getMatchId()).userId(attackerId).score(0).correctAnswers(0)
                .wrongAnswers(0).unansweredQuestions(10).playerStatus("ACTIVE")
                .joinedAt(startedAt).build());
        matchPlayerRepository.save(BattleMatchPlayer.builder()
                .matchId(match.getMatchId()).userId(defenderId).score(0).correctAnswers(0)
                .wrongAnswers(0).unansweredQuestions(10).playerStatus("ACTIVE")
                .joinedAt(startedAt).build());
        List<BattleQuestion> questions=new ArrayList<>();
        for(int i=1;i<=10;i++) {
            questions.add(answerableQuestion(match.getMatchId(),(long)i,i));
        }
        questionRepository.saveAll(questions);

        BattleAnswerResult finalAnswer=null;
        for(int i=1;i<=10;i++) {
            finalAnswer=battleService.submitAnswer(
                    attackerId,match.getMatchId(),(long)i,"A",null);
        }

        assertNotNull(finalAnswer);
        assertEquals(100,finalAnswer.humanHealth());
        assertEquals(0,finalAnswer.aiHealth());
        entityManager.flush();
        entityManager.clear();
        BattleMatch finished=matchRepository.findById(match.getMatchId()).orElseThrow();
        assertEquals(BattleStatus.Match.FINISHED,finished.getMatchStatus());
        assertEquals(attackerId,finished.getWinnerUserId());
    }

    @Test
    void expiredFinalizationUsesKnockoutWinnerBeforePersistedScore() {
        OffsetDateTime startedAt=OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(600);
        Long attackerId=7115L;
        Long defenderId=7116L;
        BattleMatch match=matchRepository.save(BattleMatch.builder()
                .battleMode("1V1").matchStatus("IN_PROGRESS").questionCount(10)
                .durationSeconds(300).matchConfig(Map.of("jlptLevel","N5"))
                .createdAt(startedAt).startedAt(startedAt).build());
        matchPlayerRepository.save(BattleMatchPlayer.builder()
                .matchId(match.getMatchId()).userId(attackerId).score(0).correctAnswers(0)
                .wrongAnswers(0).unansweredQuestions(0).playerStatus("ACTIVE")
                .joinedAt(startedAt).build());
        matchPlayerRepository.save(BattleMatchPlayer.builder()
                .matchId(match.getMatchId()).userId(defenderId).score(100).correctAnswers(10)
                .wrongAnswers(0).unansweredQuestions(0).playerStatus("ACTIVE")
                .joinedAt(startedAt).build());
        for(int i=1;i<=10;i++) {
            long questionId=i;
            questionRepository.save(answerableQuestion(match.getMatchId(),questionId,i));
            answerRepository.save(BattleAnswer.builder()
                    .matchId(match.getMatchId()).battleQuestionId(questionId).userId(attackerId)
                    .answerSnapshot(Map.of("label","A")).isCorrect(true).pointsAwarded(1)
                    .submittedAt(startedAt.plusSeconds(i)).build(),match);
        }

        battleService.finalizeExpiredMatch(match.getMatchId());

        entityManager.flush();
        entityManager.clear();
        BattleMatch finished=matchRepository.findById(match.getMatchId()).orElseThrow();
        assertEquals(BattleStatus.Match.FINISHED,finished.getMatchStatus());
        assertEquals(attackerId,finished.getWinnerUserId());
    }

    @Test
    void aiStateTracksHumanAnswersAndCombatDamageAcrossQuestions() {
        OffsetDateTime startedAt=OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(1);
        Long userId=7201L;
        List<Long> questionIds=List.of(1L,2L,3L);
        BattleMatch match=matchRepository.save(BattleMatch.builder()
                .battleMode("1V1").matchStatus("IN_PROGRESS").questionCount(3)
                .durationSeconds(300)
                .matchConfig(Map.of(
                        "mode","AI",
                        "jlptLevel","N5",
                        "difficulty","EASY",
                        "roundLifecycle","SHARED_V1",
                        "currentQuestionIndex",0,
                        "playerQuestionIds",Map.of(
                                String.valueOf(userId),questionIds,
                                "AI:1",questionIds),
                        "playerQuestionProgress",Map.of(
                                String.valueOf(userId),Map.of("index",0,"startedAt",startedAt.toString()),
                                "AI:1",Map.of("index",0,"startedAt",startedAt.toString()))))
                .createdAt(startedAt).startedAt(startedAt).build());
        matchPlayerRepository.save(BattleMatchPlayer.builder()
                .matchId(match.getMatchId()).userId(userId).score(0).correctAnswers(0)
                .wrongAnswers(0).unansweredQuestions(3).playerStatus("ACTIVE")
                .joinedAt(startedAt).build());
        aiParticipantRepository.save(BattleAiParticipant.builder()
                .aiParticipantId(1L).matchId(match.getMatchId()).aiName("JEPS Rookie")
                .difficulty("EASY").jlptLevel("N5").score(0).correctAnswers(0).wrongAnswers(0)
                .unansweredQuestions(3).participantStatus("ACTIVE").aiSeed(1L)
                .createdAt(startedAt).updatedAt(startedAt).build(),match);
        questionRepository.saveAll(List.of(
                answerableQuestion(match.getMatchId(),1L,1),
                answerableQuestion(match.getMatchId(),2L,2),
                answerableQuestion(match.getMatchId(),3L,3)));
        entityManager.flush();

        Map<String,Object> firstState=aiBattleService.getAiMatchState(userId,match.getMatchId());
        assertEquals(0,firstState.get("currentQuestionIndex"));
        assertEquals(0,firstState.get("aiCurrentQuestionIndex"));
        assertEquals(1L,((Map<?,?>)firstState.get("question")).get("battleQuestionId"));
        assertEquals(100,firstState.get("humanHealth"));
        assertEquals(100,firstState.get("aiHealth"));

        BattleAnswerResult first=battleService.submitAnswer(
                userId,match.getMatchId(),1L,"B",null);
        assertFalse(first.isCorrect());
        assertEquals(0,first.score());

        Map<String,Object> nextQuestion=aiBattleService.getAiMatchState(userId,match.getMatchId());
        assertEquals(1,nextQuestion.get("currentQuestionIndex"),nextQuestion.toString());
        assertEquals(0,nextQuestion.get("aiCurrentQuestionIndex"));
        assertEquals(2L,((Map<?,?>)nextQuestion.get("question")).get("battleQuestionId"));
        assertEquals(false,nextQuestion.get("answeredCurrentQuestion"));
        assertEquals(100,nextQuestion.get("aiHealth"));

        recordAiWrongAnswer(match.getMatchId(),1L,1L);
        Map<String,Object> secondState=aiBattleService.getAiMatchState(userId,match.getMatchId());
        assertEquals(1,secondState.get("currentQuestionIndex"));
        assertEquals(1,secondState.get("aiCurrentQuestionIndex"));
        assertEquals(2L,((Map<?,?>)secondState.get("question")).get("battleQuestionId"));
        assertEquals(100,secondState.get("humanHealth"));
        assertEquals(100,secondState.get("aiHealth"));

        BattleAnswerResult second=battleService.submitAnswer(
                userId,match.getMatchId(),2L,"A",null);
        assertTrue(second.isCorrect());
        assertEquals(1,second.score());
        Map<String,Object> secondWaitingState=aiBattleService.getAiMatchState(
                userId,match.getMatchId());
        assertEquals(2,secondWaitingState.get("currentQuestionIndex"));
        assertEquals(3L,((Map<?,?>)secondWaitingState.get("question")).get("battleQuestionId"));
        recordAiWrongAnswer(match.getMatchId(),1L,2L);
        Map<String,Object> thirdState=aiBattleService.getAiMatchState(userId,match.getMatchId());
        assertEquals(2,thirdState.get("currentQuestionIndex"));
        assertEquals(3L,((Map<?,?>)thirdState.get("question")).get("battleQuestionId"));
        assertEquals(1,thirdState.get("humanScore"));
        assertEquals(90,thirdState.get("aiHealth"));

        BattleAnswerResult third=battleService.submitAnswer(
                userId,match.getMatchId(),3L,"A",null);
        assertTrue(third.isCorrect());
        assertEquals(2,third.score());
        recordAiCorrectAnswer(match.getMatchId(),1L,3L);
        Map<String,Object> finalState=aiBattleService.getAiMatchState(userId,match.getMatchId());
        assertEquals(3,finalState.get("currentQuestionIndex"));
        assertEquals(3,finalState.get("aiCurrentQuestionIndex"));
        assertEquals(true,finalState.get("playerFinished"));
        assertEquals(2,finalState.get("humanScore"));
        assertEquals(1,finalState.get("aiScore"));
        assertEquals(90,finalState.get("humanHealth"));
        assertEquals(80,finalState.get("aiHealth"));
        entityManager.flush();
        entityManager.clear();
        assertEquals(3,answerRepository.findByMatchIdAndUserId(match.getMatchId(),userId).size());
        assertEquals(2,matchPlayerRepository.findByMatchIdAndUserId(match.getMatchId(),userId)
                .orElseThrow().getScore());
    }

    @Test
    void aiMatchFinalizesAfterBothSidesFinishTheirQuestions() {
        OffsetDateTime startedAt=OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(5);
        Long userId=7204L;
        BattleMatch match=matchRepository.save(BattleMatch.builder()
                .battleMode("1V1").matchStatus("IN_PROGRESS").questionCount(1)
                .durationSeconds(300).matchConfig(Map.of("mode","AI","playerQuestionIds",
                        Map.of(String.valueOf(userId),List.of(1L),"AI:1",List.of(1L))))
                .createdAt(startedAt).startedAt(startedAt).build());
        BattleMatchPlayer human=matchPlayerRepository.save(BattleMatchPlayer.builder()
                .matchId(match.getMatchId()).userId(userId).score(1).correctAnswers(1)
                .wrongAnswers(0).unansweredQuestions(0).playerStatus("ACTIVE")
                .joinedAt(startedAt).build());
        BattleAiParticipant ai=aiParticipantRepository.save(BattleAiParticipant.builder()
                .aiParticipantId(1L).matchId(match.getMatchId()).aiName("JEPS Rookie")
                .difficulty("EASY").jlptLevel("N5").score(0).correctAnswers(0).wrongAnswers(1)
                .unansweredQuestions(0).participantStatus("ACTIVE").aiSeed(1L)
                .createdAt(startedAt).updatedAt(startedAt).build(),match);
        BattleQuestion question=answerableQuestion(match.getMatchId(),1L,1);
        questionRepository.save(question);
        questionRepository.save(question);
        BattleRoundState.initialize(match);
        matchRepository.save(match);
        answerRepository.save(BattleAnswer.builder()
                .matchId(match.getMatchId()).battleQuestionId(1L).userId(userId)
                .answerSnapshot(Map.of("label","A")).isCorrect(true).pointsAwarded(1)
                .submittedAt(startedAt.plusSeconds(1)).build(),match);
        aiAnswerRepository.save(BattleAiAnswer.builder()
                .matchId(match.getMatchId()).aiParticipantId(ai.getAiParticipantId())
                .battleQuestionId(1L).answerLabel("B").isCorrect(false).pointsAwarded(0)
                .submittedAt(startedAt.plusSeconds(2)).build(),match);

        aiBattleService.finalizeIfRequired(match.getMatchId());

        entityManager.flush();
        entityManager.clear();
        BattleMatch finished=matchRepository.findById(match.getMatchId()).orElseThrow();
        assertEquals("FINISHED",finished.getMatchStatus());
        assertEquals(2L,BattleRoundState.stateVersion(finished));
        assertEquals("FINISHED",matchPlayerRepository.findByMatchIdAndUserId(
                match.getMatchId(),human.getUserId()).orElseThrow().getPlayerStatus());
    }

    private void recordAiWrongAnswer(Long matchId,Long aiParticipantId,Long questionId) {
        BattleMatch match=matchRepository.findForUpdateByMatchId(matchId).orElseThrow();
        aiAnswerRepository.save(BattleAiAnswer.builder()
                .matchId(matchId).aiParticipantId(aiParticipantId).battleQuestionId(questionId)
                .answerLabel("B").isCorrect(false).pointsAwarded(0).responseTimeMs(800)
                .submittedAt(OffsetDateTime.now(ZoneOffset.UTC)).build(),match);
    }

    private void recordAiCorrectAnswer(Long matchId,Long aiParticipantId,Long questionId) {
        BattleMatch match=matchRepository.findForUpdateByMatchId(matchId).orElseThrow();
        aiAnswerRepository.save(BattleAiAnswer.builder()
                .matchId(matchId).aiParticipantId(aiParticipantId).battleQuestionId(questionId)
                .answerLabel("A").isCorrect(true).pointsAwarded(1).responseTimeMs(800)
                .submittedAt(OffsetDateTime.now(ZoneOffset.UTC)).build(),match);
    }

    @Test
    @Transactional(propagation=Propagation.NOT_SUPPORTED)
    void humanAnswerSurvivesAiProgressPersistenceAndNewStateRequest() {
        OffsetDateTime startedAt=OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(1);
        Long userId=7202L;
        BattleMatch match=matchRepository.save(BattleMatch.builder()
                .battleMode("1V1").matchStatus("IN_PROGRESS").questionCount(2)
                .durationSeconds(300).matchConfig(Map.of(
                        "mode","AI",
                        "jlptLevel","N5",
                        "playerQuestionIds",Map.of(
                                String.valueOf(userId),List.of(1L,2L),
                                "AI:1",List.of(1L,2L)),
                        "playerQuestionProgress",Map.of(
                                String.valueOf(userId),Map.of("index",0,"startedAt",startedAt.toString()),
                                "AI:1",Map.of("index",0,"startedAt",startedAt.toString()))))
                .createdAt(startedAt).startedAt(startedAt).build());
        matchPlayerRepository.save(BattleMatchPlayer.builder()
                .matchId(match.getMatchId()).userId(userId).score(0).correctAnswers(0)
                .wrongAnswers(0).unansweredQuestions(2).playerStatus("ACTIVE")
                .joinedAt(startedAt).build());
        BattleAiParticipant ai=BattleAiParticipant.builder()
                .aiParticipantId(1L).matchId(match.getMatchId()).aiName("JEPS Rookie")
                .difficulty("EXPERT").jlptLevel("N5").score(0).correctAnswers(0).wrongAnswers(0)
                .unansweredQuestions(2).participantStatus("ACTIVE").aiSeed(1L)
                .createdAt(startedAt).updatedAt(startedAt).build();
        aiParticipantRepository.save(ai,lockedMatch(match.getMatchId()));
        questionRepository.saveAll(List.of(
                answerableQuestion(match.getMatchId(),1L,1),
                answerableQuestion(match.getMatchId(),2L,2)));

        BattleAnswerResult answer=battleService.submitAnswer(userId,match.getMatchId(),1L,"A",null);
        aiAnswerRepository.save(BattleAiAnswer.builder()
                .aiParticipantId(ai.getAiParticipantId()).matchId(match.getMatchId())
                .battleQuestionId(1L).answerLabel("A").isCorrect(true).pointsAwarded(1)
                .responseTimeMs(800).submittedAt(OffsetDateTime.now(ZoneOffset.UTC)).build(),
                lockedMatch(match.getMatchId()));
        ai.setScore(0);
        ai.setCorrectAnswers(1);
        ai.setUnansweredQuestions(1);
        ai.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC));
        aiParticipantRepository.saveAnswerProgress(ai,lockedMatch(match.getMatchId()));
        Map<String,Object> state=aiBattleService.getAiMatchState(userId,match.getMatchId());
        List<BattleAnswer> savedAnswers=answerRepository.findByMatchId(match.getMatchId());
        List<BattleAiAnswer> savedAiAnswers=aiAnswerRepository.findByMatchIdAndAiParticipantId(
                match.getMatchId(),ai.getAiParticipantId());

        assertEquals(1,answer.score());
        assertEquals(1,state.get("humanScore"));
        assertEquals(1,state.get("aiScore"));
        assertEquals(1,state.get("currentQuestionIndex"));
        assertEquals(2L,((Map<?,?>)state.get("question")).get("battleQuestionId"));
        assertEquals(1,savedAnswers.size(),savedAnswers.toString());
        assertEquals(userId,savedAnswers.get(0).getUserId());
        assertEquals(1,savedAiAnswers.size(),savedAiAnswers.toString());
        assertEquals(false,state.get("answeredCurrentQuestion"));
    }

    @Test
    @Transactional(propagation=Propagation.NOT_SUPPORTED)
    void answersRemainIndependentOfStaleMatchEntityUpdates() {
        OffsetDateTime startedAt=OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(1);
        BattleMatch created=matchRepository.save(BattleMatch.builder()
                .battleMode("1V1").matchStatus("IN_PROGRESS").questionCount(1)
                .durationSeconds(60).matchConfig(Map.of("mode","AI"))
                .createdAt(startedAt).startedAt(startedAt).build());
        matchPlayerRepository.save(BattleMatchPlayer.builder()
                .matchId(created.getMatchId()).userId(7203L).build());
        aiParticipantRepository.save(BattleAiParticipant.builder()
                .aiParticipantId(1L).matchId(created.getMatchId()).build(),created);
        questionRepository.save(BattleQuestion.builder()
                .matchId(created.getMatchId()).battleQuestionId(1L)
                .legacyQuestionId(1L).questionOrder(1).build());

        EntityManager staleEntityManager=entityManagerFactory.createEntityManager();
        EntityManager writerEntityManager=entityManagerFactory.createEntityManager();
        EntityManager verifyEntityManager=entityManagerFactory.createEntityManager();
        EntityTransaction staleTransaction=staleEntityManager.getTransaction();
        EntityTransaction writerTransaction=writerEntityManager.getTransaction();
        try {
            staleTransaction.begin();
            BattleMatch staleMatch=staleEntityManager.find(BattleMatch.class,created.getMatchId());

            writerTransaction.begin();
            writerEntityManager.persist(BattleAnswer.builder()
                    .matchId(created.getMatchId()).battleQuestionId(1L)
                    .userId(7203L).isCorrect(true).pointsAwarded(1).build());
            writerTransaction.commit();

            staleMatch.setMatchConfig(Map.of("mode","AI","stateVersion",2));
            staleTransaction.commit();

            assertEquals(1,answerRepository.findByMatchId(created.getMatchId()).size());
            assertEquals(2,((Number)matchRepository.findById(created.getMatchId()).orElseThrow()
                    .getMatchConfig().get("stateVersion")).intValue());
        } finally {
            if(staleTransaction.isActive()) staleTransaction.rollback();
            if(writerTransaction.isActive()) writerTransaction.rollback();
            staleEntityManager.close();
            writerEntityManager.close();
            verifyEntityManager.close();
        }
    }

    @Test
    @Transactional(propagation=Propagation.NOT_SUPPORTED)
    void aiFinalizationKeepsTerminalMatchStateWhenSavingParticipantProgress() {
        OffsetDateTime startedAt=OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(120);
        Long userId=98302L;
        BattleMatch match=matchRepository.saveAndFlush(BattleMatch.builder()
                .battleMode("1V1").matchStatus("IN_PROGRESS").questionCount(1)
                .durationSeconds(60).matchConfig(Map.of("mode","AI","playerQuestionIds",
                        Map.of(String.valueOf(userId),List.of(1L),"AI:1",List.of(1L))))
                .createdAt(startedAt).startedAt(startedAt).build());
        matchPlayerRepository.save(BattleMatchPlayer.builder()
                .matchId(match.getMatchId()).userId(userId).score(1).correctAnswers(1)
                .wrongAnswers(0).unansweredQuestions(0).playerStatus("ACTIVE")
                .joinedAt(startedAt).build());
        BattleAiParticipant ai=BattleAiParticipant.builder()
                .aiParticipantId(1L).matchId(match.getMatchId()).aiName("JEPS Rookie")
                .difficulty("EASY").jlptLevel("N5").score(0).correctAnswers(0)
                .wrongAnswers(1).unansweredQuestions(0).participantStatus("ACTIVE")
                .aiSeed(1L).createdAt(startedAt).updatedAt(startedAt).build();
        aiParticipantRepository.save(ai,lockedMatch(match.getMatchId()));
        questionRepository.save(answerableQuestion(match.getMatchId(),1L,1));
        answerRepository.save(BattleAnswer.builder()
                .matchId(match.getMatchId()).battleQuestionId(1L).userId(userId)
                .answerSnapshot(Map.of("label","A")).isCorrect(true).pointsAwarded(1)
                .submittedAt(startedAt.plusSeconds(1)).build(),lockedMatch(match.getMatchId()));
        aiAnswerRepository.save(BattleAiAnswer.builder()
                .matchId(match.getMatchId()).aiParticipantId(ai.getAiParticipantId())
                .battleQuestionId(1L).answerLabel("B").isCorrect(false).pointsAwarded(0)
                .submittedAt(startedAt.plusSeconds(2)).build(),lockedMatch(match.getMatchId()));

        aiBattleService.finalizeIfRequired(match.getMatchId());

        entityManager.clear();
        BattleMatch persisted=matchRepository.findById(match.getMatchId()).orElseThrow();
        assertEquals(BattleStatus.Match.FINISHED,persisted.getMatchStatus());
        assertNotNull(persisted.getEndedAt());
        assertEquals(userId,persisted.getWinnerUserId());
        assertEquals(BattleStatus.Player.FINISHED,
                aiParticipantRepository.findByMatchId(match.getMatchId()).orElseThrow()
                        .getParticipantStatus());
    }

    @Test
    @Transactional(propagation=Propagation.NOT_SUPPORTED)
    void expiredAnswerAndTimeoutFinalizationCannotBothCommit() throws Exception {
        OffsetDateTime startedAt=OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(20);
        Long userId=98301L;
        BattleMatch match=matchRepository.saveAndFlush(BattleMatch.builder()
                .battleMode("1V1").matchStatus("IN_PROGRESS").questionCount(1)
                .durationSeconds(5)
                .matchConfig(Map.of("mode","PVP","playerQuestionIds",
                        Map.of(String.valueOf(userId),List.of(1L))))
                .createdAt(startedAt).startedAt(startedAt).build());
        matchPlayerRepository.save(BattleMatchPlayer.builder()
                .matchId(match.getMatchId()).userId(userId).score(0).correctAnswers(0)
                .wrongAnswers(0).unansweredQuestions(1).playerStatus("ACTIVE")
                .joinedAt(startedAt).build());
        questionRepository.save(answerableQuestion(match.getMatchId(),1L,1));

        ExecutorService executor=Executors.newFixedThreadPool(2);
        CountDownLatch ready=new CountDownLatch(2);
        CountDownLatch start=new CountDownLatch(1);
        try {
            Future<?> answer=executor.submit(()->{
                ready.countDown();
                start.await();
                assertThrows(ResponseStatusException.class,()->battleService.submitAnswer(
                        userId,match.getMatchId(),1L,"A",null,"expired-answer"));
                return null;
            });
            Future<?> timeout=executor.submit(()->{
                ready.countDown();
                start.await();
                battleService.finalizeTimedOutMatch(match.getMatchId());
                return null;
            });
            assertTrue(ready.await(10,TimeUnit.SECONDS));
            start.countDown();
            answer.get(30,TimeUnit.SECONDS);
            timeout.get(30,TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        assertTrue(answerRepository.findByMatchIdAndUserId(match.getMatchId(),userId).isEmpty());
        assertEquals(BattleStatus.Match.FINISHED,
                matchRepository.findById(match.getMatchId()).orElseThrow().getMatchStatus());
    }

    @Test
    void relationalAnswersPersistWithoutChangingMatchConfig() {
        OffsetDateTime startedAt=OffsetDateTime.now(ZoneOffset.UTC);
        BattleMatch created=matchRepository.saveAndFlush(BattleMatch.builder()
                .battleMode("1V1").matchStatus("IN_PROGRESS").questionCount(1)
                .durationSeconds(60).matchConfig(Map.of("stateVersion",1,"jlptLevel","N5"))
                .createdAt(startedAt).startedAt(startedAt).build());
        BattleMatch managed=matchRepository.findForUpdateByMatchId(created.getMatchId()).orElseThrow();
        managed.setMatchConfig(Map.of("stateVersion",2,"jlptLevel","N5"));
        matchRepository.saveAndFlush(managed);
        matchPlayerRepository.save(BattleMatchPlayer.builder()
                .matchId(created.getMatchId()).userId(7001L).build());
        questionRepository.save(BattleQuestion.builder()
                .matchId(created.getMatchId()).battleQuestionId(1L)
                .legacyQuestionId(1L).questionOrder(1).build());
        answerRepository.save(BattleAnswer.builder()
                .matchId(created.getMatchId()).battleQuestionId(1L).userId(7001L)
                .answerSnapshot(Map.of("label","A")).isCorrect(true).pointsAwarded(1)
                .submittedAt(startedAt).build(),managed);
        entityManager.clear();
        BattleMatch persisted=matchRepository.findById(created.getMatchId()).orElseThrow();
        assertEquals(2,((Number)persisted.getMatchConfig().get("stateVersion")).intValue());
        assertEquals("N5",persisted.getMatchConfig().get("jlptLevel"));
        assertEquals(1,answerRepository.findByMatchId(created.getMatchId()).size());
    }

    private static BattleQuestion answerableQuestion(Long matchId,Long questionId,int order) {
        return BattleQuestion.builder()
                .matchId(matchId).battleQuestionId(questionId).questionId(questionId)
                .legacyQuestionId(questionId)
                .questionOrder(order).questionType("MULTI_CHOICE")
                .promptSnapshot(Map.of("content","Question "+order))
                .optionsSnapshot(List.of(Map.of("label","A","text","Correct"),
                        Map.of("label","B","text","Other")))
                .correctAnswerSnapshot(Map.of("label","A")).points(1).build();
    }

    private BattleMatch lockedMatch(Long matchId) {
        return new TransactionTemplate(transactionManager).execute(status ->
                matchRepository.findForUpdateByMatchId(matchId).orElseThrow());
    }
}
