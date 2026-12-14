package com.jeps.modules.battle.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.modules.battle.dto.BattleAnswerResult;
import com.jeps.modules.battle.entity.*;
import com.jeps.modules.battle.repository.*;
import com.jeps.modules.battle.service.AiBattleService;
import com.jeps.modules.battle.service.BattleRoundState;
import com.jeps.modules.battle.service.BattleStatus;
import com.jeps.modules.coin.service.CoinService;
import com.jeps.modules.question.entity.Question;
import com.jeps.modules.question.repository.QuestionRepository;
import com.jeps.modules.quiz.entity.QuestionOption;
import com.jeps.modules.quiz.repository.QuestionOptionRepository;
import com.jeps.modules.user.repository.UserRepository;
import jakarta.persistence.EntityManager;
import org.hibernate.Session;
import org.hibernate.jdbc.ReturningWork;
import org.springframework.data.domain.PageRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BattleServiceImplMatchmakingTest {
    @Mock private BattleRoomRepository roomRepository;
    @Mock private BattleRoomPlayerRepository roomPlayerRepository;
    @Mock private BattleMatchRepository matchRepository;
    @Mock private BattleMatchPlayerRepository matchPlayerRepository;
    @Mock private BattleQuestionRepository battleQuestionRepository;
    @Mock private BattleAnswerRepository answerRepository;
    @Mock private BattleTeamRepository teamRepository;
    @Mock private BattleTeamMemberRepository teamMemberRepository;
    @Mock private BattleLeaderboardRepository leaderboardRepository;
    @Mock private BattleAiAnswerRepository aiAnswerRepository;
    @Mock private BattleAiParticipantRepository aiParticipantRepository;
    @Mock private AiBattleService aiBattleService;
    @Mock private QuestionRepository questionRepository;
    @Mock private QuestionOptionRepository optionRepository;
    @Mock private UserRepository userRepository;
    @Mock private CoinService coinService;
    @Spy private ObjectMapper objectMapper = new ObjectMapper();
    @Mock private SimpMessagingTemplate messagingTemplate;
    @Mock private EntityManager entityManager;

    @InjectMocks private BattleServiceImpl battleService;

    @BeforeEach
    void configureH2DatabaseDetection() throws Exception {
        lenient().when(matchRepository.findById(anyLong())).thenAnswer(invocation ->
                matchRepository.findForUpdateByMatchId(invocation.getArgument(0)));
        Session session=mock(Session.class);
        Connection connection=mock(Connection.class);
        DatabaseMetaData metadata=mock(DatabaseMetaData.class);
        lenient().when(entityManager.unwrap(Session.class)).thenReturn(session);
        lenient().when(connection.getMetaData()).thenReturn(metadata);
        lenient().when(metadata.getDatabaseProductName()).thenReturn("H2");
        lenient().when(session.doReturningWork(any())).thenAnswer(invocation->{
            ReturningWork<?> work=invocation.getArgument(0);
            return work.execute(connection);
        });
    }

    @Test
    void dailyLeaderboardUsesVietnamCalendarDay() {
        LocalDate vietnamToday = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));

        battleService.getLeaderboard("1V1", "DAILY");

        verify(leaderboardRepository).findRankingForPeriod("1V1", "DAILY", vietnamToday);
    }

    @Test
    void playerOverviewUsesBoundedHistoryAndLeaderboardQueries() {
        Long userId=12L;
        BattleLeaderboard oneVsOne=BattleLeaderboard.builder()
                .userId(userId).battleMode("1V1").periodType("ALL_TIME")
                .wins(5).totalScore(100L).totalCorrectAnswers(20L)
                .matchesPlayed(7).losses(1).draws(1).build();
        BattleLeaderboard duplicateOneVsOne=BattleLeaderboard.builder()
                .userId(userId).battleMode("1V1").periodType("ALL_TIME")
                .wins(2).totalScore(40L).totalCorrectAnswers(8L)
                .matchesPlayed(3).losses(2).draws(1).build();
        when(leaderboardRepository.findAllByUserIdAndBattleModeAndPeriodType(userId,"1V1","ALL_TIME"))
                .thenReturn(List.of(oneVsOne,duplicateOneVsOne));
        when(leaderboardRepository.findAllByUserIdAndBattleModeAndPeriodType(userId,"TEAM","ALL_TIME"))
                .thenReturn(List.of());
        when(leaderboardRepository.findRanking("1V1","ALL_TIME",PageRequest.of(0,5)))
                .thenReturn(List.of());
        when(leaderboardRepository.countHigherRanked("1V1","ALL_TIME",userId,7,140L,28L))
                .thenReturn(2L);
        when(matchPlayerRepository.findRecentFinishedByUserId(userId,PageRequest.of(0,5)))
                .thenReturn(List.of());

        Map<String,Object> overview=battleService.getPlayerOverview(userId);
        @SuppressWarnings("unchecked")
        Map<String,Object> statistics=(Map<String,Object>)overview.get("statistics");

        assertEquals(3,statistics.get("rank1v1"));
        assertEquals(10L,statistics.get("matchesPlayed"));
        assertEquals(140L,statistics.get("totalScore"));
        assertNull(statistics.get("rankTeam"));
        assertTrue(((List<?>)overview.get("recentBattles")).isEmpty());
        verify(leaderboardRepository).findRanking("1V1","ALL_TIME",PageRequest.of(0,5));
        verify(leaderboardRepository,never()).findRanking("1V1","ALL_TIME");
        verify(leaderboardRepository,never()).findRanking("TEAM","ALL_TIME");
        verify(matchPlayerRepository).findRecentFinishedByUserId(userId,PageRequest.of(0,5));
        verify(matchPlayerRepository,never()).findByUserId(userId);
    }

    @Test
    void matchResultIsUnavailableWhileMatchIsInProgress() {
        Long matchId=40L;
        Long userId=12L;
        BattleMatch match=BattleMatch.builder()
                .matchId(matchId).matchStatus(BattleStatus.Match.IN_PROGRESS).build();
        when(matchPlayerRepository.findByMatchIdAndUserId(matchId,userId))
                .thenReturn(Optional.of(BattleMatchPlayer.builder().matchId(matchId).userId(userId).build()));
        when(matchRepository.findById(matchId)).thenReturn(Optional.of(match));

        ResponseStatusException exception=assertThrows(ResponseStatusException.class,
                ()->battleService.getMatchResult(userId,matchId));

        assertEquals(409,exception.getStatusCode().value());
        verifyNoInteractions(userRepository);
    }

    @Test
    void roomBackedMatchFinalizationLocksRoomBeforeMatch() {
        Long matchId=43L;
        Long roomId=9L;
        BattleMatch match=BattleMatch.builder()
                .matchId(matchId).roomId(roomId)
                .matchStatus(BattleStatus.Match.FINISHED).build();
        when(matchRepository.findById(matchId)).thenReturn(Optional.of(match));
        when(roomRepository.findByRoomIdForUpdate(roomId))
                .thenReturn(Optional.of(BattleRoom.builder().roomId(roomId).build()));
        when(matchRepository.findForUpdateByMatchId(matchId)).thenReturn(Optional.of(match));
        clearInvocations(matchRepository,roomRepository,entityManager);

        battleService.finalizeExpiredMatch(matchId);

        InOrder lockOrder=inOrder(matchRepository,roomRepository,entityManager);
        lockOrder.verify(matchRepository).findById(matchId);
        lockOrder.verify(roomRepository).findByRoomIdForUpdate(roomId);
        lockOrder.verify(matchRepository).findForUpdateByMatchId(matchId);
        lockOrder.verify(entityManager).refresh(match);
    }

    @Test
    void resultCountsTimedOutQuestionsAsUnanswered() {
        Long matchId=41L;
        Long userId=12L;
        BattleMatch match=BattleMatch.builder()
                .matchId(matchId).battleMode("1V1").matchStatus(BattleStatus.Match.FINISHED)
                .questionCount(10).build();
        BattleMatchPlayer player=BattleMatchPlayer.builder()
                .matchId(matchId).userId(userId).score(30).correctAnswers(2).wrongAnswers(1)
                .unansweredQuestions(0).rankPosition(1).playerStatus(BattleStatus.Player.FINISHED).build();
        when(matchPlayerRepository.findByMatchIdAndUserId(matchId,userId))
                .thenReturn(Optional.of(player));
        when(matchRepository.findById(matchId)).thenReturn(Optional.of(match));
        when(matchPlayerRepository.findByMatchId(matchId)).thenReturn(List.of(player));
        when(userRepository.findAllById(any())).thenReturn(List.of());
        when(teamMemberRepository.findByMatchId(matchId)).thenReturn(List.of());
        when(teamRepository.findByMatchIdOrderByTeamNumberAsc(matchId)).thenReturn(List.of());
        List<BattleQuestion> questions=new ArrayList<>();
        for(long questionId=1;questionId<=10;questionId++) {
            questions.add(BattleQuestion.builder().matchId(matchId)
                    .battleQuestionId(questionId).questionOrder((int)questionId).points(15).build());
        }
        when(battleQuestionRepository.findByMatchIdOrderByQuestionOrderAsc(matchId))
                .thenReturn(questions);
        when(answerRepository.findByMatchId(matchId)).thenReturn(List.of(
                BattleAnswer.builder().matchId(matchId).battleQuestionId(1L).userId(userId)
                        .isCorrect(true).pointsAwarded(15).build(),
                BattleAnswer.builder().matchId(matchId).battleQuestionId(2L).userId(userId)
                        .isCorrect(true).pointsAwarded(15).build(),
                BattleAnswer.builder().matchId(matchId).battleQuestionId(3L).userId(userId)
                        .isCorrect(false).pointsAwarded(0).build()));

        Map<?,?> result=(Map<?,?>)battleService.getMatchResult(userId,matchId);
        Map<?,?> playerResult=(Map<?,?>)((List<?>)result.get("players")).get(0);

        assertEquals(7,playerResult.get("unansweredQuestions"));
    }

    @Test
    void firstPlayerEntersPublicMatchmakingQueueAsReady() {
        when(roomPlayerRepository.findByUserIdAndLeftAtIsNull(10L)).thenReturn(List.of());
        when(roomRepository.findWaitingPublicRoomsForMatchmaking(BattleStatus.Room.WAITING, "1V1", 2))
                .thenReturn(List.of());
        when(roomRepository.save(any(BattleRoom.class))).thenAnswer(invocation -> {
            BattleRoom room = invocation.getArgument(0);
            room.setRoomId(41L);
            return room;
        });

        BattleRoom room = battleService.findMatch(10L, "1V1", 2);

        assertFalse(room.getIsPrivate());
        assertTrue(Boolean.TRUE.equals(room.getSettings().get("matchmaking")));
        assertEquals(BattleStatus.Room.WAITING, room.getRoomStatus());
        ArgumentCaptor<BattleRoomPlayer> playerCaptor = ArgumentCaptor.forClass(BattleRoomPlayer.class);
        verify(roomPlayerRepository).save(playerCaptor.capture());
        assertEquals(BattleStatus.RoomPlayer.READY, playerCaptor.getValue().getPlayerStatus());
        assertNotNull(playerCaptor.getValue().getReadyAt());
    }

    @Test
    void privateRoomCreationAlwaysKeepsRoomCodePrivate() {
        when(roomRepository.save(any(BattleRoom.class))).thenAnswer(invocation -> {
            BattleRoom room = invocation.getArgument(0);
            room.setRoomId(42L);
            return room;
        });

        BattleRoom room = battleService.createRoom(11L, "1V1", 2);

        assertTrue(room.getIsPrivate());
        assertTrue(room.getRoomCode().matches("[A-Z0-9]{6}"));
    }

    @Test
    void matchmakingStartsMatchWhenQueueReachesCapacity() {
        BattleRoom room = BattleRoom.builder()
                .roomId(51L)
                .roomCode("ABC234")
                .hostUserId(12L)
                .battleMode("1V1")
                .roomStatus(BattleStatus.Room.WAITING)
                .maxPlayers(2)
                .isPrivate(false)
                .settings(java.util.Map.of("matchmaking", true))
                .build();
        BattleRoomPlayer firstPlayer = BattleRoomPlayer.builder()
                .roomId(51L).userId(12L).playerStatus(BattleStatus.RoomPlayer.READY).build();
        List<BattleRoomPlayer> players = new ArrayList<>(List.of(firstPlayer));
        Question question = new Question();
        question.setId(88L);
        question.setContent("Question");
        question.setQuestionType("MULTI_CHOICE");
        question.setStatus("ACTIVE");
        question.setJlptLevel("N5");
        question.setOptions("[{\"key\":\"A\",\"text\":\"Correct\"},{\"key\":\"B\",\"text\":\"Other\"}]");
        question.setAnswerKey("[\"A\"]");

        when(roomPlayerRepository.findByUserIdAndLeftAtIsNull(13L)).thenReturn(List.of());
        when(roomRepository.findWaitingPublicRoomsForMatchmaking(BattleStatus.Room.WAITING, "1V1", 2))
                .thenReturn(List.of(room));
        when(roomPlayerRepository.findByRoomIdAndLeftAtIsNull(51L)).thenReturn(players);
        when(roomPlayerRepository.findByRoomIdAndUserId(51L, 13L)).thenReturn(Optional.empty());
        when(questionRepository.findByStatusAndJlptLevelIgnoreCaseOrderByIdAsc("ACTIVE","N5"))
                .thenReturn(List.of(question));
        when(optionRepository.findByQuestionIdInOrderByQuestionIdAscLabelAsc(List.of(88L)))
                .thenReturn(List.of());
        when(matchRepository.save(any(BattleMatch.class))).thenAnswer(invocation -> {
            BattleMatch match = invocation.getArgument(0);
            match.setMatchId(61L);
            return match;
        });

        BattleRoom matchedRoom = battleService.findMatch(13L, "1V1", 2);

        assertSame(room, matchedRoom);
        assertEquals(BattleStatus.Room.IN_PROGRESS, room.getRoomStatus());
        verify(matchPlayerRepository).saveAll(anyList());
        ArgumentCaptor<List<BattleQuestion>> questionCaptor=ArgumentCaptor.forClass(List.class);
        verify(battleQuestionRepository).saveAll(questionCaptor.capture());
        assertEquals(88L,questionCaptor.getValue().get(0).getLegacyQuestionId());
        verify(matchRepository).save(any(BattleMatch.class));
    }

    @Test
    void matchStateUsesPersistedAnswerToSelectNextQuestionForRestFallback() {
        Long matchId = 61L;
        Long userId = 12L;
        Long questionId = 101L;
        BattleMatchPlayer player = BattleMatchPlayer.builder()
                .matchId(matchId).userId(userId).score(0).correctAnswers(1).wrongAnswers(0)
                .unansweredQuestions(9).playerStatus(BattleStatus.Player.ACTIVE).build();
        BattleMatch match = BattleMatch.builder()
                .matchId(matchId).battleMode("1V1").matchStatus(BattleStatus.Match.IN_PROGRESS)
                .questionCount(2).durationSeconds(180)
                .startedAt(OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(1))
                .matchConfig(Map.of("jlptLevel", "N5")).build();
        BattleQuestion question = BattleQuestion.builder()
                .matchId(matchId).battleQuestionId(questionId).questionOrder(1)
                .questionType("MULTI_CHOICE").promptSnapshot(Map.of("content", "Question"))
                .optionsSnapshot(List.of(Map.of("label", "A", "text", "Correct")))
                .points(1).build();
        BattleQuestion nextQuestion=BattleQuestion.builder()
                .matchId(matchId).battleQuestionId(102L).questionOrder(2)
                .questionType("MULTI_CHOICE").promptSnapshot(Map.of("content","Next question"))
                .optionsSnapshot(List.of(Map.of("label","A","text","Correct")))
                .points(1).build();
        BattleAnswer answer = BattleAnswer.builder()
                .matchId(matchId).battleQuestionId(questionId).userId(userId)
                .isCorrect(true).pointsAwarded(1).build();

        when(matchPlayerRepository.findByMatchIdAndUserId(matchId, userId))
                .thenReturn(Optional.of(player));
        when(matchRepository.findById(matchId)).thenReturn(Optional.of(match));
        when(battleQuestionRepository.findByMatchIdOrderByQuestionOrderAsc(matchId))
                .thenReturn(List.of(question,nextQuestion));
        when(answerRepository.findByMatchId(matchId)).thenReturn(List.of(answer));
        when(teamMemberRepository.findByMatchId(matchId)).thenReturn(List.of());
        when(teamRepository.findByMatchIdOrderByTeamNumberAsc(matchId)).thenReturn(List.of());
        when(matchPlayerRepository.findByMatchId(matchId)).thenReturn(List.of(player));

        Map<String, Object> state = battleService.getMatchState(userId, matchId);

        assertEquals(1,state.get("currentQuestionIndex"));
        assertEquals(102L,((Map<?,?>)state.get("question")).get("battleQuestionId"));
        assertEquals(Map.of("battleQuestionId",questionId,"isCorrect",true,"pointsAwarded",1),
                state.get("lastAnswer"));
        List<?> scores=(List<?>)state.get("scores");
        assertEquals(1,((Map<?,?>)scores.get(0)).get("score"));
    }

    @Test
    void leavingMatchForfeitsPlayerWithoutEndingTeamsBeforeTheWholeTeamLeaves() {
        Long matchId=91L;
        Long userId=12L;
        BattleMatch match=BattleMatch.builder()
                .matchId(matchId).battleMode("TEAM").matchStatus(BattleStatus.Match.IN_PROGRESS)
                .build();
        BattleMatchPlayer leavingPlayer=BattleMatchPlayer.builder()
                .matchId(matchId).userId(userId).playerStatus(BattleStatus.Player.ACTIVE).build();
        BattleMatchPlayer teammate=BattleMatchPlayer.builder()
                .matchId(matchId).userId(13L).playerStatus(BattleStatus.Player.ACTIVE).build();
        BattleMatchPlayer opponent=BattleMatchPlayer.builder()
                .matchId(matchId).userId(14L).playerStatus(BattleStatus.Player.ACTIVE).build();
        List<BattleMatchPlayer> players=new ArrayList<>(List.of(leavingPlayer,teammate,opponent));
        when(matchRepository.findForUpdateByMatchId(matchId)).thenReturn(Optional.of(match));
        when(matchPlayerRepository.findByMatchIdAndUserId(matchId,userId))
                .thenReturn(Optional.of(leavingPlayer));
        when(matchPlayerRepository.findByMatchId(matchId)).thenReturn(players);
        when(teamMemberRepository.findByMatchId(matchId)).thenReturn(List.of(
                BattleTeamMember.builder().matchId(matchId).teamId(1L).userId(userId).build(),
                BattleTeamMember.builder().matchId(matchId).teamId(1L).userId(13L).build(),
                BattleTeamMember.builder().matchId(matchId).teamId(2L).userId(14L).build()));
        when(matchRepository.findById(matchId)).thenReturn(Optional.of(match));

        Map<String,Object> result=battleService.leaveMatch(userId,matchId);

        assertEquals(BattleStatus.Player.FORFEIT,leavingPlayer.getPlayerStatus());
        assertEquals(BattleStatus.Match.IN_PROGRESS,result.get("matchStatus"));
        verify(matchPlayerRepository).save(leavingPlayer);
        verify(matchRepository,never()).save(match);
    }

    @Test
    void teamPlayersReceiveTheirOwnQuestionFromSeparateQuestionLists() {
        Long matchId=91L;
        Long firstUserId=12L;
        Long secondUserId=13L;
        OffsetDateTime startedAt=OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(1);
        BattleMatch match=BattleMatch.builder()
                .matchId(matchId).battleMode("TEAM").matchStatus(BattleStatus.Match.IN_PROGRESS)
                .questionCount(1).durationSeconds(60).startedAt(startedAt)
                .matchConfig(Map.of("jlptLevel","N5",
                        "playerQuestionIds",Map.of("12",List.of(401L),"13",List.of(402L)),
                        "playerQuestionProgress",Map.of(
                                "12",Map.of("index",0,"startedAt",startedAt.toString()),
                                "13",Map.of("index",0,"startedAt",startedAt.toString()))))
                .build();
        BattleMatchPlayer firstPlayer=BattleMatchPlayer.builder()
                .matchId(matchId).userId(firstUserId).playerStatus(BattleStatus.Player.ACTIVE)
                .unansweredQuestions(1).build();
        BattleMatchPlayer secondPlayer=BattleMatchPlayer.builder()
                .matchId(matchId).userId(secondUserId).playerStatus(BattleStatus.Player.ACTIVE)
                .unansweredQuestions(1).build();
        BattleQuestion firstQuestion=BattleQuestion.builder()
                .matchId(matchId).battleQuestionId(401L).questionOrder(1)
                .promptSnapshot(Map.of("content","Question for player one")).build();
        BattleQuestion secondQuestion=BattleQuestion.builder()
                .matchId(matchId).battleQuestionId(402L).questionOrder(1)
                .promptSnapshot(Map.of("content","Question for player two")).build();

        when(matchRepository.findById(matchId)).thenReturn(Optional.of(match));
        when(battleQuestionRepository.findByMatchIdOrderByQuestionOrderAsc(matchId))
                .thenReturn(List.of(firstQuestion,secondQuestion));
        when(matchPlayerRepository.findByMatchIdAndUserId(matchId,firstUserId))
                .thenReturn(Optional.of(firstPlayer));
        when(matchPlayerRepository.findByMatchIdAndUserId(matchId,secondUserId))
                .thenReturn(Optional.of(secondPlayer));
        when(matchPlayerRepository.findByMatchId(matchId)).thenReturn(List.of(firstPlayer,secondPlayer));
        when(teamMemberRepository.findByMatchId(matchId)).thenReturn(List.of());
        when(teamRepository.findByMatchIdOrderByTeamNumberAsc(matchId)).thenReturn(List.of());

        Map<String,Object> firstState=battleService.getMatchState(firstUserId,matchId);
        Map<String,Object> secondState=battleService.getMatchState(secondUserId,matchId);

        assertEquals(401L,((Map<?,?>)firstState.get("question")).get("battleQuestionId"));
        assertEquals(402L,((Map<?,?>)secondState.get("question")).get("battleQuestionId"));
    }

    @Test
    void leavingAnActiveOneOnOneRoomForfeitsAndFinalizesTheMatch() {
        Long roomId = 71L;
        Long matchId = 72L;
        Long userId = 12L;
        BattleRoom room = BattleRoom.builder()
                .roomId(roomId).hostUserId(userId).roomStatus(BattleStatus.Room.IN_PROGRESS)
                .build();
        BattleRoomPlayer roomPlayer = BattleRoomPlayer.builder()
                .roomId(roomId).userId(userId).playerStatus(BattleStatus.RoomPlayer.READY).build();
        BattleMatch match = BattleMatch.builder()
                .matchId(matchId).roomId(roomId).battleMode("1V1")
                .matchStatus(BattleStatus.Match.IN_PROGRESS).build();
        BattleMatchPlayer matchPlayer = BattleMatchPlayer.builder()
                .matchId(matchId).userId(userId).playerStatus(BattleStatus.Player.ACTIVE).build();
        BattleServiceImpl service = spy(battleService);
        doNothing().when(service).finalizeExpiredMatch(matchId);

        when(roomRepository.findByRoomIdForUpdate(roomId)).thenReturn(Optional.of(room));
        when(roomPlayerRepository.findByRoomIdAndUserId(roomId, userId))
                .thenReturn(Optional.of(roomPlayer));
        when(matchRepository.findFirstByRoomIdAndMatchStatusOrderByCreatedAtDesc(
                roomId, BattleStatus.Match.IN_PROGRESS)).thenReturn(Optional.of(match));
        when(matchPlayerRepository.findByMatchIdAndUserId(matchId, userId))
                .thenReturn(Optional.of(matchPlayer));

        service.leaveRoom(userId, roomId);

        assertEquals(BattleStatus.Player.FORFEIT, matchPlayer.getPlayerStatus());
        assertNotNull(roomPlayer.getLeftAt());
        verify(service).finalizeExpiredMatch(matchId);
    }

    @Test
    void reconnectingPlayerIsNotForfeitedByAnExpiredDisconnectTask() {
        Long matchId = 81L;
        Long userId = 12L;
        BattleMatch match = BattleMatch.builder()
                .matchId(matchId).battleMode("1V1").matchStatus(BattleStatus.Match.IN_PROGRESS).build();
        BattleMatchPlayer player = BattleMatchPlayer.builder()
                .matchId(matchId).userId(userId).playerStatus(BattleStatus.Player.ACTIVE).build();

        when(matchRepository.findForUpdateByMatchId(matchId)).thenReturn(Optional.of(match));
        when(matchPlayerRepository.findByMatchIdAndUserId(matchId, userId))
                .thenReturn(Optional.of(player));

        battleService.forfeitDisconnectedPlayer(matchId, userId);

        verify(matchPlayerRepository, never()).save(any(BattleMatchPlayer.class));
        verify(matchPlayerRepository, never()).findByMatchId(matchId);
    }

    @Test
    void oneOnOneForfeitAwardsTheWinToTheRemainingPlayer() {
        Long matchId = 91L;
        Long leaverId = 12L;
        Long remainingId = 13L;
        BattleMatch match = BattleMatch.builder()
                .matchId(matchId).battleMode("1V1").matchStatus(BattleStatus.Match.IN_PROGRESS).build();
        BattleMatchPlayer leaver = BattleMatchPlayer.builder()
                .matchId(matchId).userId(leaverId).score(10).correctAnswers(1).wrongAnswers(0)
                .playerStatus(BattleStatus.Player.FORFEIT).build();
        BattleMatchPlayer remaining = BattleMatchPlayer.builder()
                .matchId(matchId).userId(remainingId).score(0).correctAnswers(0).wrongAnswers(0)
                .playerStatus(BattleStatus.Player.ACTIVE).build();
        when(matchRepository.findForUpdateByMatchId(matchId)).thenReturn(Optional.of(match));
        when(matchPlayerRepository.findByMatchId(matchId))
                .thenReturn(new ArrayList<>(List.of(leaver, remaining)));

        battleService.finalizeExpiredMatch(matchId);

        assertEquals(remainingId, match.getWinnerUserId());
        assertEquals(BattleStatus.Match.FINISHED, match.getMatchStatus());
        assertEquals(BattleStatus.Player.FORFEIT, leaver.getPlayerStatus());
        assertEquals(BattleStatus.Player.FINISHED, remaining.getPlayerStatus());
    }

    @Test
    void pvpAnswerIsAcceptedWithoutWaitingForOpponentProgress() {
        Long matchId = 101L;
        Long previousQuestionId=200L;
        Long questionId = 201L;
        Long firstUserId = 12L;
        Long secondUserId = 13L;
        OffsetDateTime questionStartedAt = OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(31);
        OffsetDateTime matchStartedAt=questionStartedAt.minusSeconds(30);
        BattleMatch match = BattleMatch.builder()
                .matchId(matchId).battleMode("1V1").matchStatus(BattleStatus.Match.IN_PROGRESS)
                .questionCount(3).durationSeconds(180).startedAt(matchStartedAt)
                .matchConfig(Map.of("jlptLevel", "N5", "roundLifecycle","SHARED_V1",
                        "currentQuestionIndex", 1,"stateVersion",10,
                        "questionStartedAt", matchStartedAt.toString()))
                .build();
        BattleMatchPlayer firstPlayer = BattleMatchPlayer.builder()
                .matchId(matchId).userId(firstUserId).score(1).correctAnswers(1).wrongAnswers(0)
                .unansweredQuestions(1).playerStatus(BattleStatus.Player.ACTIVE).build();
        BattleMatchPlayer secondPlayer = BattleMatchPlayer.builder()
                .matchId(matchId).userId(secondUserId).score(0).correctAnswers(0).wrongAnswers(0)
                .unansweredQuestions(2).playerStatus(BattleStatus.Player.ACTIVE).build();
        BattleQuestion previousQuestion=BattleQuestion.builder()
                .matchId(matchId).battleQuestionId(previousQuestionId).questionOrder(1).points(1).build();
        BattleQuestion question = BattleQuestion.builder()
                .matchId(matchId).battleQuestionId(questionId).questionOrder(2).points(1)
                .optionsSnapshot(List.of(Map.of("label", "A", "text", "Correct"),
                        Map.of("label", "B", "text", "Other")))
                .correctAnswerSnapshot(Map.of("label", "A")).build();
        BattleQuestion finalQuestion=BattleQuestion.builder()
                .matchId(matchId).battleQuestionId(202L).questionOrder(3).points(1).build();
        BattleAnswer previousAnswer=BattleAnswer.builder()
                .matchId(matchId).battleQuestionId(previousQuestionId).userId(firstUserId)
                .isCorrect(true).pointsAwarded(1).build();
        BattleAnswer firstAnswer = BattleAnswer.builder()
                .matchId(matchId).battleQuestionId(questionId).userId(firstUserId)
                .isCorrect(true).pointsAwarded(1).build();
        when(matchRepository.findForUpdateByMatchId(matchId)).thenReturn(Optional.of(match));
        when(matchPlayerRepository.findByMatchIdAndUserId(matchId, firstUserId))
                .thenReturn(Optional.of(firstPlayer));
        when(battleQuestionRepository.findByMatchIdAndBattleQuestionId(matchId, questionId))
                .thenReturn(Optional.of(question));
        when(battleQuestionRepository.findByMatchIdOrderByQuestionOrderAsc(matchId))
                .thenReturn(List.of(previousQuestion,question,finalQuestion));
        when(answerRepository.findByMatchIdAndBattleQuestionIdAndUserId(matchId, questionId, firstUserId))
                .thenReturn(Optional.empty());
        when(answerRepository.findByMatchId(matchId))
                .thenReturn(List.of(previousAnswer),List.of(previousAnswer,firstAnswer));
        when(answerRepository.save(any(BattleAnswer.class),same(match))).thenAnswer(invocation->{
            BattleAnswer answer=invocation.getArgument(0);
            answer.setAnswerId(2L);
            return answer;
        });
        when(matchPlayerRepository.findByMatchId(matchId))
                .thenReturn(List.of(firstPlayer, secondPlayer));

        BattleAnswerResult result=battleService.submitAnswer(firstUserId, matchId, questionId, "A", null);

        assertTrue(result.isCorrect());
        assertEquals(1,result.points());
        assertEquals(2,result.score());
        assertEquals(2,result.correctAnswers());
        assertEquals(100,result.humanHealth());
        assertEquals(80,result.aiHealth());
        assertNull(result.teamScore());
        verify(entityManager).refresh(match);
        assertTrue(objectMapper.valueToTree(result).get("is_correct").asBoolean());
        assertEquals(2,objectMapper.valueToTree(result).get("correct_answers").asInt());
        assertTrue(objectMapper.valueToTree(result).get("team_score").isNull());
        assertFalse(match.getMatchConfig().containsKey("currentQuestionIndex"));
        assertEquals(11L,match.getMatchConfig().get("stateVersion"));
        ArgumentCaptor<Object> eventCaptor=ArgumentCaptor.forClass(Object.class);
        verify(messagingTemplate).convertAndSend(
                eq("/topic/battle/match."+matchId+".event"),eventCaptor.capture());
        assertEquals("ANSWER_RESULT",((Map<?,?>)eventCaptor.getValue()).get("type"));
    }

    @Test
    void aiAnswerSubmissionDoesNotWaitForAiToAnswer() {
        Long matchId = 106L;
        Long questionId = 206L;
        Long userId = 12L;
        OffsetDateTime startedAt = OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(1);
        BattleMatch match = BattleMatch.builder()
                .matchId(matchId).battleMode("1V1").matchStatus(BattleStatus.Match.IN_PROGRESS)
                .questionCount(2).durationSeconds(60).startedAt(startedAt)
                .matchConfig(Map.of("mode", "AI", "jlptLevel", "N5",
                        "playerQuestionIds",Map.of(String.valueOf(userId),List.of(206L,207L))))
                .build();
        BattleMatchPlayer player = BattleMatchPlayer.builder()
                .matchId(matchId).userId(userId).score(0).correctAnswers(0).wrongAnswers(0)
                .unansweredQuestions(2).playerStatus(BattleStatus.Player.DISCONNECTED).build();
        BattleQuestion question = BattleQuestion.builder()
                .matchId(matchId).battleQuestionId(questionId).questionOrder(1).points(1)
                .optionsSnapshot(List.of(Map.of("label", "A", "text", "Correct"),
                        Map.of("label", "B", "text", "Other")))
                .correctAnswerSnapshot(Map.of("label", "A")).build();
        BattleQuestion secondQuestion=BattleQuestion.builder()
                .matchId(matchId).battleQuestionId(207L).questionOrder(2).points(1).build();
        BattleAnswer answer = BattleAnswer.builder().answerId(1L)
                .matchId(matchId).battleQuestionId(questionId).userId(userId)
                .isCorrect(true).pointsAwarded(1).submittedAt(startedAt.plusSeconds(1)).build();
        when(battleQuestionRepository.findByMatchIdOrderByQuestionOrderAsc(matchId))
                .thenReturn(List.of(question,secondQuestion));
        when(answerRepository.findByMatchId(matchId)).thenReturn(List.of(),List.of(answer));
        when(answerRepository.save(any(BattleAnswer.class),same(match))).thenAnswer(invocation->{
            BattleAnswer saved=invocation.getArgument(0);
            saved.setAnswerId(2L);
            return saved;
        });

        when(matchRepository.findForUpdateByMatchId(matchId)).thenReturn(Optional.of(match));
        when(matchPlayerRepository.findByMatchIdAndUserId(matchId, userId))
                .thenReturn(Optional.of(player));
        when(battleQuestionRepository.findByMatchIdAndBattleQuestionId(matchId, questionId))
                .thenReturn(Optional.of(question));
        when(battleQuestionRepository.findByMatchIdOrderByQuestionOrderAsc(matchId))
                .thenReturn(List.of(question,secondQuestion));
        when(answerRepository.findByMatchIdAndBattleQuestionIdAndUserId(matchId, questionId, userId))
                .thenReturn(Optional.empty());
        BattleAnswerResult result=battleService.submitAnswer(userId, matchId, questionId, "A", null);

        assertTrue(result.isCorrect());
        assertEquals(1,result.score());
        assertEquals(BattleStatus.Player.ACTIVE,player.getPlayerStatus());
        assertNull(result.humanHealth());
        assertNull(result.aiHealth());
        verify(aiBattleService,never()).getAiMatchState(userId,matchId);
        assertEquals(1L,BattleRoundState.stateVersion(match));
        verify(answerRepository).save(any(BattleAnswer.class),same(match));
        verify(aiBattleService,never()).finalizeIfRequired(matchId);
        verify(matchRepository,never()).save(match);
        verify(matchRepository,never()).flush();
        verify(matchPlayerRepository).saveAnswerStats(player);
    }

    @Test
    void aiMatchWebSocketDisconnectDoesNotDeactivateOrForfeitPlayer() {
        Long matchId=113L;
        Long userId=12L;
        BattleMatch match=BattleMatch.builder()
                .matchId(matchId).battleMode("1V1").matchStatus(BattleStatus.Match.IN_PROGRESS)
                .matchConfig(Map.of("mode","AI")).build();
        BattleMatchPlayer player=BattleMatchPlayer.builder()
                .matchId(matchId).userId(userId).playerStatus(BattleStatus.Player.DISCONNECTED).build();
        when(matchRepository.findForUpdateByMatchId(matchId)).thenReturn(Optional.of(match));

        battleService.markPlayerDisconnected(matchId,userId);
        battleService.forfeitDisconnectedPlayer(matchId,userId);

        assertEquals(BattleStatus.Player.DISCONNECTED,player.getPlayerStatus());
        verify(matchPlayerRepository,never()).save(any(BattleMatchPlayer.class));
        verify(matchPlayerRepository,never()).findByMatchId(matchId);
    }

    @Test
    void aiMatchAcceptsCurrentQuestionAnswerBeforeWholeMatchDeadline() {
        Long matchId=112L;
        Long userId=12L;
        OffsetDateTime matchStartedAt=OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(100);
        BattleMatch match=BattleMatch.builder()
                .matchId(matchId).battleMode("1V1").matchStatus(BattleStatus.Match.IN_PROGRESS)
                .questionCount(2).durationSeconds(180).startedAt(matchStartedAt)
                .matchConfig(Map.of("mode","AI","jlptLevel","N5","roundLifecycle","SHARED_V1",
                        "currentQuestionIndex",1,"stateVersion",1,
                        "questionStartedAt",matchStartedAt.toString(),
                        "playerQuestionIds",Map.of(String.valueOf(userId),List.of(1L,2L))))
                .build();
        BattleMatchPlayer player=BattleMatchPlayer.builder()
                .matchId(matchId).userId(userId).score(1).correctAnswers(1).wrongAnswers(0)
                .unansweredQuestions(1).playerStatus(BattleStatus.Player.ACTIVE).build();
        BattleQuestion first=BattleQuestion.builder()
                .matchId(matchId).battleQuestionId(1L).questionOrder(1).points(1).build();
        BattleQuestion last=BattleQuestion.builder()
                .matchId(matchId).battleQuestionId(2L).questionOrder(2).points(1)
                .optionsSnapshot(List.of(Map.of("label","A","text","Correct"),
                        Map.of("label","B","text","Other")))
                .correctAnswerSnapshot(Map.of("label","A")).build();
        BattleAnswer firstAnswer=BattleAnswer.builder()
                .matchId(matchId).battleQuestionId(1L).userId(userId)
                .isCorrect(true).pointsAwarded(1).build();
        BattleAnswer secondAnswer=BattleAnswer.builder().answerId(2L)
                .matchId(matchId).battleQuestionId(2L).userId(userId)
                .isCorrect(true).pointsAwarded(1).build();

        when(matchRepository.findForUpdateByMatchId(matchId)).thenReturn(Optional.of(match));
        when(matchPlayerRepository.findByMatchIdAndUserId(matchId,userId)).thenReturn(Optional.of(player));
        when(battleQuestionRepository.findByMatchIdAndBattleQuestionId(matchId,2L))
                .thenReturn(Optional.of(last));
        when(battleQuestionRepository.findByMatchIdOrderByQuestionOrderAsc(matchId))
                .thenReturn(List.of(first,last));
        when(answerRepository.findByMatchIdAndBattleQuestionIdAndUserId(matchId,2L,userId))
                .thenReturn(Optional.empty());
        when(answerRepository.findByMatchId(matchId))
                .thenReturn(List.of(firstAnswer),List.of(firstAnswer,secondAnswer));
        when(answerRepository.save(any(BattleAnswer.class),same(match))).thenAnswer(invocation->{
            BattleAnswer saved=invocation.getArgument(0);
            saved.setAnswerId(2L);
            return saved;
        });
        BattleAnswerResult result=battleService.submitAnswer(userId,matchId,2L,"A",null);

        assertTrue(result.isCorrect());
        assertEquals(2,result.score());
        verify(aiBattleService,never()).getAiMatchState(userId,matchId);
    }

    @Test
    void repeatedSubmissionOfSameAnswerIsRejectedWithoutScoringAgain() {
        Long matchId=109L;
        Long userId=12L;
        Long questionId=301L;
        BattleMatch match=BattleMatch.builder()
                .matchId(matchId).battleMode("1V1").matchStatus(BattleStatus.Match.IN_PROGRESS)
                .questionCount(10).durationSeconds(300)
                .startedAt(OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(10)).build();
        BattleMatchPlayer player=BattleMatchPlayer.builder()
                .matchId(matchId).userId(userId).score(2).correctAnswers(2)
                .unansweredQuestions(8).playerStatus(BattleStatus.Player.ACTIVE).build();
        BattleAnswer recorded=BattleAnswer.builder()
                .matchId(matchId).battleQuestionId(questionId).userId(userId)
                .answerSnapshot(Map.of("label","A")).isCorrect(true).pointsAwarded(1).build();
        when(matchRepository.findForUpdateByMatchId(matchId)).thenReturn(Optional.of(match));
        when(matchPlayerRepository.findByMatchIdAndUserId(matchId,userId)).thenReturn(Optional.of(player));
        when(answerRepository.findByMatchIdAndBattleQuestionIdAndUserId(matchId,questionId,userId))
                .thenReturn(Optional.of(recorded));

        ResponseStatusException duplicate=assertThrows(ResponseStatusException.class,
                ()->battleService.submitAnswer(userId,matchId,questionId,"A",null));

        assertEquals(409,duplicate.getStatusCode().value());
        assertEquals(2,player.getScore());
        assertEquals(2,player.getCorrectAnswers());
        verify(answerRepository,never()).save(any(BattleAnswer.class),any(BattleMatch.class));
        verifyNoInteractions(battleQuestionRepository);
    }

    @Test
    void matchDoesNotTimeoutWhenAnIndividualQuestionWouldHaveExpired() {
        BattleMatch match=BattleMatch.builder()
                .matchStatus(BattleStatus.Match.IN_PROGRESS)
                .questionCount(3).durationSeconds(180)
                .startedAt(OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(70))
                .build();

        assertFalse(battleService.isMatchTimedOut(match));
    }

    @Test
    void matchTimeoutUsesTheSelectedWholeMatchDuration() {
        BattleMatch match=BattleMatch.builder()
                .matchStatus(BattleStatus.Match.IN_PROGRESS)
                .questionCount(3).durationSeconds(180)
                .startedAt(OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(181))
                .build();

        assertTrue(battleService.isMatchTimedOut(match));
    }

    @Test
    void teamForfeitAwardsTheWinWhenAnEntireTeamLeaves() {
        Long matchId = 121L;
        Long forfeitingTeamId = 1L;
        Long remainingTeamId = 2L;
        BattleMatch match = BattleMatch.builder()
                .matchId(matchId).battleMode("TEAM").matchStatus(BattleStatus.Match.IN_PROGRESS)
                .questionCount(1).matchConfig(Map.of("playerQuestionIds",Map.of(
                        "12",List.of(1L),"13",List.of(1L)))).build();
        BattleQuestion question=BattleQuestion.builder().matchId(matchId)
                .battleQuestionId(1L).questionOrder(1).points(100).build();
        BattleTeam forfeitingTeam = BattleTeam.builder()
                .matchId(matchId).teamId(forfeitingTeamId).teamNumber((short) 1)
                .teamName("Team 1").totalScore(100).build();
        BattleTeam remainingTeam = BattleTeam.builder()
                .matchId(matchId).teamId(remainingTeamId).teamNumber((short) 2)
                .teamName("Team 2").totalScore(0).build();
        List<BattleTeamMember> members = List.of(
                BattleTeamMember.builder().matchId(matchId).teamId(forfeitingTeamId).userId(12L).build(),
                BattleTeamMember.builder().matchId(matchId).teamId(remainingTeamId).userId(13L).build());
        List<BattleMatchPlayer> players = new ArrayList<>(List.of(
                BattleMatchPlayer.builder().matchId(matchId).userId(12L).score(100)
                        .correctAnswers(1).wrongAnswers(0).playerStatus(BattleStatus.Player.FORFEIT).build(),
                BattleMatchPlayer.builder().matchId(matchId).userId(13L).score(0)
                        .correctAnswers(0).wrongAnswers(0).playerStatus(BattleStatus.Player.ACTIVE).build()));
        when(matchRepository.findForUpdateByMatchId(matchId)).thenReturn(Optional.of(match));
        when(battleQuestionRepository.findByMatchIdOrderByQuestionOrderAsc(matchId))
                .thenReturn(List.of(question));
        when(answerRepository.findByMatchId(matchId)).thenReturn(List.of(BattleAnswer.builder()
                .matchId(matchId).battleQuestionId(1L).userId(12L)
                .isCorrect(true).pointsAwarded(100).build()));
        when(matchPlayerRepository.findByMatchId(matchId)).thenReturn(players);
        when(teamRepository.findByMatchIdOrderByTeamNumberAsc(matchId))
                .thenReturn(new ArrayList<>(List.of(forfeitingTeam, remainingTeam)));
        when(teamMemberRepository.findByMatchId(matchId)).thenReturn(members);

        battleService.finalizeExpiredMatch(matchId);

        assertEquals(remainingTeamId, match.getWinnerTeamId());
        assertEquals((short) 1, remainingTeam.getRankPosition());
    }
}
