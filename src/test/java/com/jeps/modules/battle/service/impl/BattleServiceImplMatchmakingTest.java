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
import java.util.Optional;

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
}
