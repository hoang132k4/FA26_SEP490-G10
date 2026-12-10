package com.jeps.modules.battle.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.modules.battle.entity.*;
import com.jeps.modules.battle.repository.*;
import com.jeps.modules.battle.service.AiBattleService;
import com.jeps.modules.battle.service.BattleStatus;
import com.jeps.modules.coin.service.CoinService;
import com.jeps.modules.question.entity.Question;
import com.jeps.modules.question.repository.QuestionRepository;
import com.jeps.modules.quiz.entity.QuestionOption;
import com.jeps.modules.quiz.repository.QuestionOptionRepository;
import com.jeps.modules.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.time.OffsetDateTime;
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
    @Mock private BattleAiParticipantRepository aiParticipantRepository;
    @Mock private AiBattleService aiBattleService;
    @Mock private QuestionRepository questionRepository;
    @Mock private QuestionOptionRepository optionRepository;
    @Mock private UserRepository userRepository;
    @Mock private CoinService coinService;
    @Spy private ObjectMapper objectMapper = new ObjectMapper();
    @Mock private SimpMessagingTemplate messagingTemplate;

    @InjectMocks private BattleServiceImpl battleService;

    @Test
    void firstPlayerEntersPublicMatchmakingQueueAsReady() {
        when(roomPlayerRepository.findByUserIdAndLeftAtIsNull(10L)).thenReturn(List.of());
        when(roomRepository.findWaitingPublicRoomsForMatchmaking(BattleStatus.Room.WAITING, "1V1"))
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
        List<QuestionOption> options = List.of(
                QuestionOption.builder().label("A").optionText("Correct").isCorrect(true).build(),
                QuestionOption.builder().label("B").optionText("Other").isCorrect(false).build());

        when(roomPlayerRepository.findByUserIdAndLeftAtIsNull(13L)).thenReturn(List.of());
        when(roomRepository.findWaitingPublicRoomsForMatchmaking(BattleStatus.Room.WAITING, "1V1"))
                .thenReturn(List.of(room));
        when(roomPlayerRepository.findByRoomIdAndLeftAtIsNull(51L)).thenReturn(players);
        when(roomPlayerRepository.findByRoomIdAndUserId(51L, 13L)).thenReturn(Optional.empty());
        when(questionRepository.findByStatusOrderByIdAsc("ACTIVE")).thenReturn(List.of(question));
        when(optionRepository.findByQuestionIdOrderByLabelAsc(88L)).thenReturn(options);
        when(matchRepository.save(any(BattleMatch.class))).thenAnswer(invocation -> {
            BattleMatch match = invocation.getArgument(0);
            match.setMatchId(61L);
            return match;
        });

        BattleRoom matchedRoom = battleService.findMatch(13L, "1V1", 2);

        assertSame(room, matchedRoom);
        assertEquals(BattleStatus.Room.IN_PROGRESS, room.getRoomStatus());
        verify(matchPlayerRepository, times(2)).save(any(BattleMatchPlayer.class));
        verify(battleQuestionRepository).save(any(BattleQuestion.class));
        verify(matchRepository, times(2)).save(any(BattleMatch.class));
    }

    @Test
    void matchStateIncludesOwnAnswerResultForRestFallback() {
        Long matchId = 61L;
        Long userId = 12L;
        Long questionId = 101L;
        BattleMatchPlayer player = BattleMatchPlayer.builder()
                .matchId(matchId).userId(userId).score(1).correctAnswers(1).wrongAnswers(0)
                .unansweredQuestions(9).playerStatus(BattleStatus.Player.ACTIVE).build();
        BattleMatch match = BattleMatch.builder()
                .matchId(matchId).battleMode("1V1").matchStatus(BattleStatus.Match.IN_PROGRESS)
                .questionCount(10).durationSeconds(180)
                .startedAt(OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(1))
                .matchConfig(Map.of("jlptLevel", "N5")).build();
        BattleQuestion question = BattleQuestion.builder()
                .matchId(matchId).battleQuestionId(questionId).questionOrder(1)
                .questionType("MULTI_CHOICE").promptSnapshot(Map.of("content", "Question"))
                .optionsSnapshot(List.of(Map.of("label", "A", "text", "Correct")))
                .points(1).build();
        BattleAnswer answer = BattleAnswer.builder()
                .matchId(matchId).battleQuestionId(questionId).userId(userId)
                .isCorrect(true).pointsAwarded(1).build();

        when(matchPlayerRepository.findByMatchIdAndUserId(matchId, userId))
                .thenReturn(Optional.of(player));
        when(matchRepository.findById(matchId)).thenReturn(Optional.of(match));
        when(battleQuestionRepository.findByMatchIdOrderByQuestionOrderAsc(matchId))
                .thenReturn(List.of(question));
        when(answerRepository.findByMatchIdAndBattleQuestionIdAndUserId(matchId, questionId, userId))
                .thenReturn(Optional.of(answer));
        when(answerRepository.findByMatchIdAndBattleQuestionId(matchId, questionId))
                .thenReturn(List.of(answer));
        when(teamMemberRepository.findByMatchId(matchId)).thenReturn(List.of());
        when(teamRepository.findByMatchIdOrderByTeamNumberAsc(matchId)).thenReturn(List.of());
        when(matchPlayerRepository.findByMatchId(matchId)).thenReturn(List.of(player));

        Map<String, Object> state = battleService.getMatchState(userId, matchId);

        assertEquals(true, state.get("answeredCurrentQuestion"));
        assertEquals(Map.of("isCorrect", true, "pointsAwarded", 1), state.get("myAnswer"));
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
    void pvpAdvancesImmediatelyWhenEveryActivePlayerAnswers() {
        Long matchId = 101L;
        Long questionId = 201L;
        Long firstUserId = 12L;
        Long secondUserId = 13L;
        OffsetDateTime questionStartedAt = OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(1);
        BattleMatch match = BattleMatch.builder()
                .matchId(matchId).battleMode("1V1").matchStatus(BattleStatus.Match.IN_PROGRESS)
                .questionCount(2).durationSeconds(60).startedAt(questionStartedAt)
                .matchConfig(Map.of("jlptLevel", "N5", "currentQuestionIndex", 0,
                        "questionStartedAt", questionStartedAt.toString())).build();
        BattleMatchPlayer firstPlayer = BattleMatchPlayer.builder()
                .matchId(matchId).userId(firstUserId).score(0).correctAnswers(0).wrongAnswers(0)
                .unansweredQuestions(2).playerStatus(BattleStatus.Player.ACTIVE).build();
        BattleMatchPlayer secondPlayer = BattleMatchPlayer.builder()
                .matchId(matchId).userId(secondUserId).score(0).correctAnswers(0).wrongAnswers(0)
                .unansweredQuestions(2).playerStatus(BattleStatus.Player.ACTIVE).build();
        BattleQuestion question = BattleQuestion.builder()
                .matchId(matchId).battleQuestionId(questionId).questionOrder(1).points(1)
                .optionsSnapshot(List.of(Map.of("label", "A", "text", "Correct"),
                        Map.of("label", "B", "text", "Other")))
                .correctAnswerSnapshot(Map.of("label", "A")).build();
        BattleAnswer firstAnswer = BattleAnswer.builder()
                .matchId(matchId).battleQuestionId(questionId).userId(firstUserId)
                .isCorrect(true).pointsAwarded(1).build();
        BattleAnswer secondAnswer = BattleAnswer.builder()
                .matchId(matchId).battleQuestionId(questionId).userId(secondUserId)
                .isCorrect(false).pointsAwarded(0).build();

        when(matchRepository.findForUpdateByMatchId(matchId)).thenReturn(Optional.of(match));
        when(matchPlayerRepository.findByMatchIdAndUserId(matchId, firstUserId))
                .thenReturn(Optional.of(firstPlayer));
        when(battleQuestionRepository.findByMatchIdAndBattleQuestionId(matchId, questionId))
                .thenReturn(Optional.of(question));
        when(answerRepository.findByMatchIdAndBattleQuestionIdAndUserId(matchId, questionId, firstUserId))
                .thenReturn(Optional.empty(), Optional.of(firstAnswer));
        when(answerRepository.findByMatchIdAndBattleQuestionIdAndUserId(matchId, questionId, secondUserId))
                .thenReturn(Optional.of(secondAnswer));
        when(matchPlayerRepository.findByMatchId(matchId))
                .thenReturn(List.of(firstPlayer, secondPlayer));

        battleService.submitAnswer(firstUserId, matchId, questionId, "A", null);

        assertEquals(1, ((Number) match.getMatchConfig().get("currentQuestionIndex")).intValue());
        assertTrue(OffsetDateTime.parse((String) match.getMatchConfig().get("questionStartedAt"))
                .isAfter(questionStartedAt));
    }

    @Test
    void timedOutQuestionAdvancesFromPersistedProgress() {
        Long matchId = 111L;
        OffsetDateTime matchStartedAt = OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(70);
        OffsetDateTime questionStartedAt = matchStartedAt.plusSeconds(1);
        BattleMatch match = BattleMatch.builder()
                .matchId(matchId).battleMode("1V1").matchStatus(BattleStatus.Match.IN_PROGRESS)
                .questionCount(3).durationSeconds(180).startedAt(matchStartedAt)
                .matchConfig(Map.of("currentQuestionIndex", 0,
                        "questionStartedAt", questionStartedAt.toString())).build();
        when(matchRepository.findForUpdateByMatchId(matchId)).thenReturn(Optional.of(match));

        battleService.advanceTimedOutQuestion(matchId);

        assertEquals(1, ((Number) match.getMatchConfig().get("currentQuestionIndex")).intValue());
    }

    @Test
    void teamForfeitAwardsTheWinWhenAnEntireTeamLeaves() {
        Long matchId = 121L;
        Long forfeitingTeamId = 1L;
        Long remainingTeamId = 2L;
        BattleMatch match = BattleMatch.builder()
                .matchId(matchId).battleMode("TEAM").matchStatus(BattleStatus.Match.IN_PROGRESS).build();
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
        when(matchPlayerRepository.findByMatchId(matchId)).thenReturn(players);
        when(teamRepository.findByMatchIdOrderByTeamNumberAsc(matchId))
                .thenReturn(new ArrayList<>(List.of(forfeitingTeam, remainingTeam)));
        when(teamMemberRepository.findByMatchId(matchId)).thenReturn(members);

        battleService.finalizeExpiredMatch(matchId);

        assertEquals(remainingTeamId, match.getWinnerTeamId());
        assertEquals((short) 1, remainingTeam.getRankPosition());
    }
}
