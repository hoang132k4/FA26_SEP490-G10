package com.jeps.modules.battle;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.modules.battle.entity.BattleAiAnswer;
import com.jeps.modules.battle.entity.BattleAnswer;
import com.jeps.modules.battle.entity.BattleLeaderboard;
import com.jeps.modules.battle.entity.BattleMatch;
import com.jeps.modules.battle.entity.BattleMatchPlayer;
import com.jeps.modules.battle.entity.BattleAiParticipant;
import com.jeps.modules.battle.entity.BattleQuestion;
import com.jeps.modules.battle.repository.BattleAiAnswerRepository;
import com.jeps.modules.battle.repository.BattleAiParticipantRepository;
import com.jeps.modules.battle.repository.BattleAnswerRepository;
import com.jeps.modules.battle.repository.BattleLeaderboardRepository;
import com.jeps.modules.battle.repository.BattleMatchPlayerRepository;
import com.jeps.modules.battle.repository.BattleMatchRepository;
import com.jeps.modules.battle.repository.BattleQuestionRepository;
import com.jeps.modules.battle.service.BattleStatus;
import com.jeps.modules.question.repository.QuestionRepository;
import com.jeps.modules.quiz.repository.QuestionOptionRepository;
import com.jeps.modules.battle.service.impl.AiBattleServiceImpl;
import com.jeps.modules.battle.service.BattleService;
import com.jeps.modules.coin.service.CoinService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.data.domain.PageRequest;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest
@ActiveProfiles({"test","postgres-test"})
@Testcontainers(disabledWithoutDocker = true)
class BattlePostgresIntegrationTest {
    @Container
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("jeps_battle_test")
                    .withUsername("test")
                    .withPassword("test");

    @DynamicPropertySource
    static void postgresProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username",POSTGRES::getUsername);
        registry.add("spring.datasource.password",POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name",()->"org.postgresql.Driver");
        registry.add("spring.jpa.database-platform",
                ()->"org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.jpa.hibernate.ddl-auto",()->"create-drop");
        registry.add("spring.sql.init.mode",()->"never");
    }

    @Autowired private BattleMatchRepository matchRepository;
    @Autowired private BattleMatchPlayerRepository matchPlayerRepository;
    @Autowired private BattleQuestionRepository questionRepository;
    @Autowired private BattleAnswerRepository answerRepository;
    @Autowired private BattleAiParticipantRepository aiParticipantRepository;
    @Autowired private BattleAiAnswerRepository aiAnswerRepository;
    @Autowired private QuestionOptionRepository optionRepository;
    @Autowired private QuestionRepository questionContentRepository;
    @Autowired private BattleLeaderboardRepository leaderboardRepository;
    @Autowired private BattleService battleService;
    @Autowired private EntityManager entityManager;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private SimpMessagingTemplate messagingTemplate;
    @MockBean private CoinService coinService;

    @Test
    void concurrentFinalizationSerializesNewLeaderboardRowsAndIsIdempotent() throws Exception {
        long sharedUserId=System.nanoTime();
        OffsetDateTime startedAt=OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(10);
        Long firstMatchId=createMatch(startedAt,List.of(
                player(sharedUserId,10,2,0),
                player(sharedUserId+1,5,1,1)));
        Long secondMatchId=createMatch(startedAt,List.of(
                player(sharedUserId,2,1,1),
                player(sharedUserId+2,8,2,0)));

        ExecutorService executor=Executors.newFixedThreadPool(3);
        CountDownLatch ready=new CountDownLatch(3);
        CountDownLatch start=new CountDownLatch(1);
        try {
            Future<?> first=submitFinalization(executor,ready,start,firstMatchId);
            Future<?> duplicate=submitFinalization(executor,ready,start,firstMatchId);
            Future<?> second=submitFinalization(executor,ready,start,secondMatchId);
            org.junit.jupiter.api.Assertions.assertTrue(ready.await(10,TimeUnit.SECONDS));
            start.countDown();
            first.get(30,TimeUnit.SECONDS);
            duplicate.get(30,TimeUnit.SECONDS);
            second.get(30,TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        assertLeaderboard(sharedUserId,"ALL_TIME",null,2,1,1,0,12,3);
        OffsetDateTime now=OffsetDateTime.now(ZoneOffset.UTC);
        var vietnamToday=now.atZoneSameInstant(java.time.ZoneId.of("Asia/Ho_Chi_Minh"))
                .toLocalDate();
        assertLeaderboard(sharedUserId,"DAILY",vietnamToday,2,1,1,0,12,3);
        assertLeaderboard(sharedUserId,"WEEKLY",
                vietnamToday.minusDays(vietnamToday.getDayOfWeek().getValue()-1L),
                2,1,1,0,12,3);
        assertLeaderboard(sharedUserId,"MONTHLY",vietnamToday.withDayOfMonth(1),
                2,1,1,0,12,3);
    }

    @Test
    void concurrentRelationalAnswerUpdatesRemainVisibleAfterCommit() throws Exception {
        OffsetDateTime now=OffsetDateTime.now(ZoneOffset.UTC);
        BattleMatch match=matchRepository.saveAndFlush(BattleMatch.builder()
                .battleMode("1V1").matchStatus("IN_PROGRESS").questionCount(1)
                .durationSeconds(60).matchConfig(Map.of("stateVersion",1))
                .createdAt(now).startedAt(now).build());
        Long matchId=match.getMatchId();
        matchPlayerRepository.save(BattleMatchPlayer.builder()
                .matchId(matchId).userId(7001L).joinedAt(now).build());
        aiParticipantRepository.save(BattleAiParticipant.builder()
                .aiParticipantId(1L).matchId(matchId).createdAt(now).updatedAt(now).build(),match);
        questionRepository.save(BattleQuestion.builder()
                .matchId(matchId).battleQuestionId(1L).legacyQuestionId(1L)
                .questionOrder(1).createdAt(now).build());
        BattleAnswer answer=BattleAnswer.builder()
                .matchId(matchId).battleQuestionId(1L).userId(7001L)
                .answerSnapshot(Map.of("label","A")).isCorrect(true).pointsAwarded(1)
                .responseTimeMs(100).submittedAt(now).build();
        BattleAiAnswer aiAnswer=BattleAiAnswer.builder()
                .matchId(matchId).aiParticipantId(1L).battleQuestionId(1L)
                .answerLabel("B").isCorrect(false).pointsAwarded(0).responseTimeMs(200)
                .submittedAt(now).build();

        ExecutorService executor=Executors.newFixedThreadPool(2);
        CountDownLatch ready=new CountDownLatch(2);
        CountDownLatch start=new CountDownLatch(1);
        try {
            Future<?> humanUpdate=submitJsonUpdate(executor,ready,start,matchId,
                    lockedMatch->answerRepository.save(answer,lockedMatch));
            Future<?> aiUpdate=submitJsonUpdate(executor,ready,start,matchId,
                    lockedMatch->aiAnswerRepository.save(aiAnswer,lockedMatch));
            org.junit.jupiter.api.Assertions.assertTrue(ready.await(10,TimeUnit.SECONDS));
            start.countDown();
            humanUpdate.get(30,TimeUnit.SECONDS);
            aiUpdate.get(30,TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        assertEquals(1,answerRepository.findByMatchId(matchId).size());
        assertEquals(1,aiAnswerRepository.findByMatchId(matchId).size());
        assertNotNull(answerRepository.findByMatchId(matchId).get(0).getSubmittedAt());

        new TransactionTemplate(transactionManager).executeWithoutResult(status->{
            BattleMatch locked=matchRepository.findForUpdateByMatchId(matchId).orElseThrow();
            locked.setMatchConfig(Map.of("stateVersion",3));
            matchRepository.saveAndFlush(locked);
        });
        entityManager.clear();
        BattleMatch fresh=matchRepository.findById(matchId).orElseThrow();
        assertEquals(3,((Number)fresh
                .getMatchConfig().get("stateVersion")).intValue());
    }

    @Test
    void postgresTimeoutCandidateQueryUsesPersistedDeadlinesAndHonorsLimit() {
        OffsetDateTime now=OffsetDateTime.now(ZoneOffset.UTC);
        BattleMatch expired=matchRepository.saveAndFlush(BattleMatch.builder()
                .battleMode("1V1").matchStatus("IN_PROGRESS").questionCount(1)
                .durationSeconds(5).matchConfig(Map.of("mode","PVP"))
                .createdAt(now.minusSeconds(20)).startedAt(now.minusSeconds(20)).build());
        matchRepository.saveAndFlush(BattleMatch.builder()
                .battleMode("1V1").matchStatus("IN_PROGRESS").questionCount(1)
                .durationSeconds(300).matchConfig(Map.of("mode","PVP"))
                .createdAt(now.minusSeconds(20)).startedAt(now.minusSeconds(20)).build());

        var due=matchRepository.findDueMatchCandidatesByStatus(
                "IN_PROGRESS",now,PageRequest.of(0,1));

        assertEquals(1,due.size());
        assertEquals(expired.getMatchId(),due.get(0).getMatchId());
    }

    @Test
    void duplicateLegacyLeaderboardRowsAreReportedWithoutOverwritingThem() {
        long userId=System.nanoTime();
        OffsetDateTime now=OffsetDateTime.now(ZoneOffset.UTC);
        leaderboardRepository.saveAllAndFlush(List.of(
                leaderboardRow(userId,4,30),
                leaderboardRow(userId,7,50)));
        Long matchId=createMatch(now.minusSeconds(10),List.of(
                player(userId,10,1,0),player(userId+1,2,0,1)));

        assertThrows(IllegalStateException.class,()->battleService.finalizeExpiredMatch(matchId));

        List<BattleLeaderboard> rows=leaderboardRepository
                .findAllByUserIdAndBattleModeAndPeriodType(userId,"1V1","ALL_TIME");
        assertEquals(2,rows.size());
        assertEquals(List.of(4,7),rows.stream().map(BattleLeaderboard::getMatchesPlayed).sorted().toList());
        assertEquals(BattleStatus.Match.IN_PROGRESS,
                matchRepository.findById(matchId).orElseThrow().getMatchStatus());
    }

    @Test
    void concurrentTimeoutWorkersFinalizeOneMatchOnlyOnce() throws Exception {
        long userId=System.nanoTime();
        OffsetDateTime startedAt=OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(20);
        Long matchId=createMatch(startedAt,5,List.of(
                player(userId,10,1,0),player(userId+1,2,0,1)));
        ExecutorService executor=Executors.newFixedThreadPool(2);
        CountDownLatch ready=new CountDownLatch(2);
        CountDownLatch start=new CountDownLatch(1);
        try {
            Future<?> first=submitTimeout(executor,ready,start,matchId);
            Future<?> second=submitTimeout(executor,ready,start,matchId);
            org.junit.jupiter.api.Assertions.assertTrue(ready.await(10,TimeUnit.SECONDS));
            start.countDown();
            first.get(30,TimeUnit.SECONDS);
            second.get(30,TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        assertLeaderboard(userId,"ALL_TIME",null,1,1,0,0,10,1);
    }

    @Test
    void separateAiWorkersCannotAnswerTheSameTurnTwice() throws Exception {
        OffsetDateTime startedAt=OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(30);
        BattleQuestion question=BattleQuestion.builder()
                .matchId(1L).battleQuestionId(1L).legacyQuestionId(1L)
                .questionOrder(1).points(1)
                .optionsSnapshot(List.of(Map.of("label","A","text","Correct"),
                        Map.of("label","B","text","Other")))
                .correctAnswerSnapshot(Map.of("label","A")).build();
        BattleAiParticipant ai=BattleAiParticipant.builder()
                .aiParticipantId(1L).aiName("Test AI").difficulty("EASY").jlptLevel("N5")
                .score(0).correctAnswers(0).wrongAnswers(0).unansweredQuestions(1)
                .participantStatus("ACTIVE").aiSeed(27L)
                .createdAt(startedAt).updatedAt(startedAt).build();
        long userId=System.nanoTime();
        BattleMatch match=matchRepository.saveAndFlush(BattleMatch.builder()
                .battleMode("1V1").matchStatus("IN_PROGRESS").questionCount(1)
                .durationSeconds(300).startedAt(startedAt).createdAt(startedAt)
                .matchConfig(Map.of("mode","AI","playerQuestionIds",Map.of(
                        String.valueOf(userId),List.of(1L),"AI:1",List.of(1L)))).build());
        question.setMatchId(match.getMatchId());
        ai.setMatchId(match.getMatchId());
        matchRepository.saveAndFlush(match);
        matchPlayerRepository.save(BattleMatchPlayer.builder()
                .matchId(match.getMatchId()).userId(userId).score(0)
                .correctAnswers(0).wrongAnswers(0).unansweredQuestions(1)
                .playerStatus("ACTIVE").joinedAt(startedAt).build());
        questionRepository.save(question);
        aiParticipantRepository.save(ai,match);

        AiBattleServiceImpl firstWorker=newAiWorker();
        AiBattleServiceImpl secondWorker=newAiWorker();
        ExecutorService executor=Executors.newFixedThreadPool(2);
        CountDownLatch ready=new CountDownLatch(2);
        CountDownLatch start=new CountDownLatch(1);
        try {
            Future<?> first=submitAiSweep(executor,ready,start,firstWorker);
            Future<?> second=submitAiSweep(executor,ready,start,secondWorker);
            org.junit.jupiter.api.Assertions.assertTrue(ready.await(10,TimeUnit.SECONDS));
            start.countDown();
            first.get(30,TimeUnit.SECONDS);
            second.get(30,TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        assertEquals(1,aiAnswerRepository.findByMatchIdAndAiParticipantId(
                match.getMatchId(),1L).size());
    }

    private Long createMatch(OffsetDateTime startedAt,List<BattleMatchPlayer> players) {
        return createMatch(startedAt,300,players);
    }

    private Long createMatch(
            OffsetDateTime startedAt,int durationSeconds,List<BattleMatchPlayer> players) {
        int questionCount=Math.max(1,players.stream().mapToInt(player->
                (player.getCorrectAnswers()==null?0:player.getCorrectAnswers())
                        +(player.getWrongAnswers()==null?0:player.getWrongAnswers()))
                .max().orElse(0));
        List<Long> questionIds=java.util.stream.LongStream.rangeClosed(1,questionCount)
                .boxed().toList();
        Map<String,Object> assignments=new java.util.LinkedHashMap<>();
        players.forEach(player->assignments.put(
                String.valueOf(player.getUserId()),questionIds));
        BattleMatch match=matchRepository.saveAndFlush(BattleMatch.builder()
                .battleMode("1V1").matchStatus("IN_PROGRESS").questionCount(questionCount)
                .durationSeconds(durationSeconds)
                .matchConfig(Map.of("mode","PVP","playerQuestionIds",assignments))
                .createdAt(startedAt).startedAt(startedAt).build());
        questionRepository.saveAll(questionIds.stream().map(questionId->BattleQuestion.builder()
                .matchId(match.getMatchId()).battleQuestionId(questionId)
                .legacyQuestionId(questionId)
                .questionOrder(Math.toIntExact(questionId)).points(1).build()).toList());
        long answerId=1L;
        for(BattleMatchPlayer player:players) {
            player.setMatchId(match.getMatchId());
            player.setJoinedAt(startedAt);
            player.setPlayerStatus("ACTIVE");
            player.setUnansweredQuestions(questionCount
                    -(player.getCorrectAnswers()==null?0:player.getCorrectAnswers())
                    -(player.getWrongAnswers()==null?0:player.getWrongAnswers()));
            matchPlayerRepository.save(player);
            int correct=player.getCorrectAnswers()==null?0:player.getCorrectAnswers();
            int wrong=player.getWrongAnswers()==null?0:player.getWrongAnswers();
            int score=player.getScore()==null?0:player.getScore();
            int basePoints=correct==0?0:score/correct;
            int remainder=correct==0?0:score%correct;
            for(int index=0;index<correct+wrong;index++) {
                boolean isCorrect=index<correct;
                int points=isCorrect?basePoints+(index<remainder?1:0):0;
                answerRepository.save(BattleAnswer.builder().answerId(answerId++)
                        .matchId(match.getMatchId()).battleQuestionId(questionIds.get(index))
                        .userId(player.getUserId()).isCorrect(isCorrect).pointsAwarded(points)
                        .answerSnapshot(Map.of("label",isCorrect?"A":"B"))
                        .submittedAt(startedAt.plusSeconds(index+1L)).build(),match);
            }
        }
        matchRepository.saveAndFlush(match);
        return match.getMatchId();
    }

    private BattleMatchPlayer player(long userId,int score,int correct,int wrong) {
        return BattleMatchPlayer.builder().userId(userId).score(score)
                .correctAnswers(correct).wrongAnswers(wrong).build();
    }

    private BattleLeaderboard leaderboardRow(long userId,int matches,long score) {
        OffsetDateTime now=OffsetDateTime.now(ZoneOffset.UTC);
        return BattleLeaderboard.builder().userId(userId).battleMode("1V1")
                .periodType("ALL_TIME").matchesPlayed(matches).wins(1).losses(0).draws(0)
                .totalScore(score).totalCorrectAnswers(1L).updatedAt(now).build();
    }

    private Future<?> submitFinalization(
            ExecutorService executor,CountDownLatch ready,CountDownLatch start,Long matchId) {
        return executor.submit(()->{
            ready.countDown();
            start.await();
            battleService.finalizeExpiredMatch(matchId);
            return null;
        });
    }

    private Future<?> submitTimeout(
            ExecutorService executor,CountDownLatch ready,CountDownLatch start,Long matchId) {
        return executor.submit(()->{
            ready.countDown();
            start.await();
            battleService.finalizeTimedOutMatch(matchId);
            return null;
        });
    }

    private Future<?> submitJsonUpdate(
            ExecutorService executor,CountDownLatch ready,CountDownLatch start,Long matchId,
            Consumer<BattleMatch> update) {
        return executor.submit(()->{
            ready.countDown();
            start.await();
            new TransactionTemplate(transactionManager).executeWithoutResult(status->{
                BattleMatch lockedMatch=matchRepository.findForUpdateByMatchId(matchId).orElseThrow();
                update.accept(lockedMatch);
            });
            return null;
        });
    }

    private AiBattleServiceImpl newAiWorker() {
        return new AiBattleServiceImpl(matchRepository,matchPlayerRepository,questionRepository,
                answerRepository,aiParticipantRepository,aiAnswerRepository,questionContentRepository,
                optionRepository,objectMapper,coinService,messagingTemplate,transactionManager,
                entityManager);
    }

    private Future<?> submitAiSweep(
            ExecutorService executor,CountDownLatch ready,CountDownLatch start,
            AiBattleServiceImpl service) {
        return executor.submit(()->{
            ready.countDown();
            start.await();
            service.processAiAnswers();
            return null;
        });
    }

    private void assertLeaderboard(
            long userId,String periodType,java.time.LocalDate periodStart,
            int matches,int wins,int losses,int draws,long score,long correct) {
        List<BattleLeaderboard> rows=periodStart==null
                ?leaderboardRepository.findAllByUserIdAndBattleModeAndPeriodType(
                        userId,"1V1",periodType)
                :leaderboardRepository.findAllByUserIdAndBattleModeAndPeriodTypeAndPeriodStart(
                        userId,"1V1",periodType,periodStart);
        assertEquals(1,rows.size());
        BattleLeaderboard row=rows.get(0);
        assertEquals(matches,row.getMatchesPlayed());
        assertEquals(wins,row.getWins());
        assertEquals(losses,row.getLosses());
        assertEquals(draws,row.getDraws());
        assertEquals(score,row.getTotalScore());
        assertEquals(correct,row.getTotalCorrectAnswers());
    }
}
