package com.jeps.modules.battle.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.modules.battle.entity.*;
import com.jeps.modules.battle.repository.*;
import com.jeps.modules.battle.service.impl.BattleServiceImpl;
import com.jeps.modules.question.entity.Question;
import com.jeps.modules.question.repository.QuestionRepository;
import com.jeps.modules.quiz.repository.QuestionOptionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.OffsetDateTime;
import java.util.Optional;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import com.jeps.modules.user.repository.UserRepository;
import com.jeps.modules.coin.service.CoinService;
import org.springframework.web.server.ResponseStatusException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@ActiveProfiles("test")
@ExtendWith(MockitoExtension.class)
class BattleMatchmakingTest {
    @Mock EntityManager entityManager;
    @Mock UserRepository users;
    @Mock CoinService coins;
    @Mock BattleLeaderboardRepository leaderboard;
    @Mock BattleRoomRepository rooms;
    @Mock BattleRoomPlayerRepository members;
    @Mock BattleMatchRepository matches;
    @Mock BattleMatchPlayerRepository players;
    @Mock BattleTeamRepository teams;
    @Mock BattleTeamMemberRepository teamMembers;
    @Mock BattleQuestionRepository snapshots;
    @Mock QuestionRepository questions;
    @Mock QuestionOptionRepository options;
    @Mock SimpMessagingTemplate messaging;
    @Spy ObjectMapper mapper = new ObjectMapper();
    @InjectMocks BattleServiceImpl service;
    @Captor ArgumentCaptor<List<BattleQuestion>> savedQuestions;
    @Captor ArgumentCaptor<List<BattleMatchPlayer>> savedPlayers;

    @Test
    void secondQuickSearchStartsOneMatchWithSharedQuestions() {
        when(rooms.save(any())).thenAnswer(call -> {
            BattleRoom room = call.getArgument(0);
            room.setRoomId(7L);
            return room;
        });
        BattleRoom waiting = service.findMatch(11L, "1V1", 2, "N5");
        assertThat(waiting.getRoomStatus()).isEqualTo("WAITING");
        verifyNoInteractions(matches);

        when(rooms.findWaitingPublicRoomsForMatchmaking("WAITING", "1V1", 2, "N5"))
                .thenReturn(List.of(waiting));
        when(members.findByRoomIdAndLeftAtIsNull(7L)).thenReturn(new ArrayList<>(List.of(
                BattleRoomPlayer.builder().roomId(7L).userId(11L).playerStatus("READY").build())));
        when(matches.save(any())).thenAnswer(call -> {
            BattleMatch created = call.getArgument(0);
            created.setMatchId(9L);
            return created;
        });
        when(questions.findBattleCandidateIds("N5")).thenReturn(List.of(41L, 42L));
        when(questions.findAllById(any()))
                .thenReturn(List.of(question(41L), question(42L)));

        assertThat(service.findMatch(22L, "1V1", 2, "N5")).isSameAs(waiting);
        verify(snapshots).saveAll(savedQuestions.capture());
        assertThat(savedQuestions.getValue()).extracting(BattleQuestion::getBattleQuestionId)
                .containsExactly(1L, 2L);
        verify(players).saveAll(savedPlayers.capture());
        assertThat(savedPlayers.getValue()).extracting(BattleMatchPlayer::getUserId)
                .containsExactlyInAnyOrder(11L, 22L);
        ArgumentCaptor<BattleMatch> created = ArgumentCaptor.forClass(BattleMatch.class);
        verify(matches).save(created.capture());
        BattleMatch match = created.getValue();
        assertThat(waiting.getRoomStatus()).isEqualTo("IN_PROGRESS");
        assertThat(match.getMatchStatus()).isEqualTo("IN_PROGRESS");
        assertThat(match.getMatchConfig().get("playerQuestionIds"))
                .isEqualTo(Map.of("11", List.of(1L, 2L), "22", List.of(1L, 2L)));
    }

    @Test
    void teamSplitsScarceQuestionsWithoutRepeats() {
        var room = BattleRoom.builder().roomId(7L).hostUserId(11L).roomStatus("WAITING").battleMode("TEAM").build();
        when(rooms.findByRoomIdForUpdate(7L)).thenReturn(java.util.Optional.of(room));
        when(members.findByRoomIdAndLeftAtIsNull(7L)).thenReturn(List.of(
                BattleRoomPlayer.builder().userId(11L).playerStatus("READY").build(),
                BattleRoomPlayer.builder().userId(22L).playerStatus("READY").build()));
        when(matches.save(any())).thenAnswer(call -> {
            BattleMatch match = call.getArgument(0);
            match.setMatchId(9L);
            return match;
        });
        when(teams.save(any())).thenAnswer(call -> call.getArgument(0));
        when(questions.findBattleCandidateIds("N5")).thenReturn(List.of(1L, 2L, 3L));
        when(questions.findAllById(any())).thenReturn(List.of(question(1), question(2), question(3)));
        var match = service.startMatch(11L, 7L);
        assertThat(match.getQuestionCount()).isEqualTo(1);
        verify(snapshots).saveAll(savedQuestions.capture());
        assertThat(savedQuestions.getValue()).extracting(BattleQuestion::getQuestionId).hasSize(2).doesNotHaveDuplicates();
        assertThat(match.getMatchConfig().get("playerQuestionIds"))
                .isEqualTo(Map.of("11", List.of(1L), "22", List.of(2L)));
    }

    @Test
    void stopsAfterFirstSufficientBatchAndRestoresShuffledOrder() {
        when(questions.findBattleCandidateIds("N5")).thenReturn(
                java.util.stream.LongStream.rangeClosed(1, 1000).boxed().toList());
        List<Long> fetched = new ArrayList<>();
        when(questions.findAllById(any())).thenAnswer(call -> {
            fetched.addAll(call.getArgument(0));
            return fetched.stream().sorted(java.util.Comparator.reverseOrder()).map(this::question).toList();
        });
        var selected = BattleQuestionSelector.select(questions, options, "N5", 10, java.util.Set.of(1L));
        assertThat(fetched).hasSize(BattleQuestionSelector.BATCH_SIZE).doesNotContain(1L);
        assertThat(selected).extracting(q -> q.question().getId()).containsExactlyElementsOf(fetched.subList(0, 10));
        verify(questions).findAllById(any());
        verify(options).findByQuestionIdInOrderByQuestionIdAscLabelAsc(any());
    }

    @Test
    void skipsInvalidBatchAndAcceptsNormalizedOptionsWithNullType() {
        when(questions.findBattleCandidateIds("N5")).thenReturn(
                java.util.stream.LongStream.rangeClosed(1, BattleQuestionSelector.BATCH_SIZE + 1).boxed().toList());
        when(questions.findAllById(any())).thenAnswer(call -> {
            List<Long> ids = call.getArgument(0);
            return ids.stream().map(id -> {
                Question q = question(id);
                q.setQuestionType(null);
                q.setOptions(null);
                q.setAnswerKey(null);
                if (ids.size() > 1) q.setContent(" ");
                return q;
            }).toList();
        });
        when(options.findByQuestionIdInOrderByQuestionIdAscLabelAsc(any())).thenAnswer(call -> {
            Long id = call.<List<Long>>getArgument(0).get(0);
            return List.of("A", "B").stream().map(label -> com.jeps.modules.quiz.entity.QuestionOption.builder()
                    .questionId(id).label(label).optionText(label).isCorrect("A".equals(label)).build()).toList();
        });
        var selected = BattleQuestionSelector.select(questions, options, "N5", 1, java.util.Set.of());
        assertThat(selected).hasSize(1);
        assertThat(selected.get(0).options().correctLabel()).isEqualTo("A");
        verify(questions, times(2)).findAllById(any());
        verify(options).findByQuestionIdInOrderByQuestionIdAscLabelAsc(any());
    }

    @Test
    void exhaustedPoolNeedsNoFullRows() {
        when(questions.findBattleCandidateIds("N5")).thenReturn(List.of(1L));
        assertThat(BattleQuestionSelector.select(questions, options, "N5", 10, java.util.Set.of(1L))).isEmpty();
        verify(questions, never()).findAllById(any());
        verifyNoInteractions(options);
    }

    private BattleRoom room(boolean queue) {
        return BattleRoom.builder().roomId(7L).hostUserId(11L).battleMode("1V1").maxPlayers(2)
                .roomStatus("WAITING").settings(Map.of("matchmaking", queue, "jlptLevel", "N5")).build();
    }

    private BattleRoomPlayer member(long userId, int secondsAgo) {
        var time = OffsetDateTime.now().minusSeconds(secondsAgo);
        return BattleRoomPlayer.builder().userId(userId).roomId(7L).joinedAt(time).readyAt(time)
                .playerStatus("READY").build();
    }

    private void existing(BattleRoom room, BattleRoomPlayer member) {
        when(members.findByUserIdAndLeftAtIsNull(11L)).thenReturn(List.of(member));
        when(rooms.findById(7L)).thenReturn(Optional.of(room));
    }

    private void newRoom() {
        when(rooms.save(any())).thenAnswer(call -> {
            BattleRoom r = call.getArgument(0);
            if (r.getRoomId() == null) r.setRoomId(8L);
            return r;
        });
    }

    private BattleMatch running(BattleRoom room, int minutes, String status) {
        room.setRoomStatus("IN_PROGRESS");
        existing(room, member(11, 1));
        var match = BattleMatch.builder().matchId(9L).roomId(7L).matchStatus("IN_PROGRESS")
                .startedAt(OffsetDateTime.now().minusMinutes(minutes)).build();
        when(matches.findFirstByRoomIdAndMatchStatusOrderByCreatedAtDesc(7L, "IN_PROGRESS"))
                .thenReturn(Optional.of(match));
        when(players.findByMatchIdAndUserId(9L, 11L)).thenReturn(Optional.of(
                BattleMatchPlayer.builder().playerStatus(status).build()));
        return match;
    }

    @Test
    void resumesRecentMatchEvenForDifferentSearchLevel() {
        var room = room(true);
        running(room, 29, "ACTIVE");
        assertThat(service.findMatch(11L, "1V1", 2, "N4")).isSameAs(room);
        verify(matches, never()).save(any());
    }

    @Test
    void abortsOldMatchBeforeClosingRoomWithoutRewards() {
        var room = room(true);
        var match = running(room, 31, "ACTIVE");
        newRoom();
        assertThat(service.findMatch(11L, "1V1", 2, "N5").getRoomId()).isEqualTo(8L);
        var locks = inOrder(entityManager);
        locks.verify(entityManager).refresh(match, LockModeType.PESSIMISTIC_WRITE);
        locks.verify(entityManager).refresh(room, LockModeType.PESSIMISTIC_WRITE);
        assertThat(match.getMatchStatus()).isEqualTo("ABORTED");
        assertThat(match.getEndedAt()).isNotNull();
        assertThat(room.getRoomStatus()).isEqualTo("FINISHED");
        assertThat(room.getClosedAt()).isEqualTo(match.getEndedAt());
        verifyNoInteractions(coins, leaderboard);
    }

    @Test
    void doesNotAbortAMatchThatFinishedWhileWaitingForLock() {
        var room = room(true);
        var match = running(room, 31, "ACTIVE");
        doAnswer(call -> { match.setMatchStatus("FINISHED"); return null; })
                .when(entityManager).refresh(match, LockModeType.PESSIMISTIC_WRITE);
        newRoom();
        service.findMatch(11L, "1V1", 2, "N5");
        assertThat(match.getMatchStatus()).isEqualTo("FINISHED");
        verifyNoInteractions(coins, leaderboard);
    }

    @Test
    void forfeitedPlayerDoesNotRejoinOrAbortMatch() {
        var room = room(true);
        var match = running(room, 31, "FORFEIT");
        newRoom();
        assertThat(service.findMatch(11L, "1V1", 2, "N5").getRoomId()).isEqualTo(8L);
        assertThat(match.getMatchStatus()).isEqualTo("IN_PROGRESS");
        verifyNoInteractions(entityManager, coins, leaderboard);
    }

    @Test
    void closesOrphanedRoom() {
        var room = room(true);
        room.setRoomStatus("IN_PROGRESS");
        existing(room, member(11, 1));
        newRoom();
        assertThat(service.findMatch(11L, "1V1", 2, "N5").getRoomId()).isEqualTo(8L);
        assertThat(room.getRoomStatus()).isEqualTo("FINISHED");
        assertThat(room.getClosedAt()).isNotNull();
    }

    @Test
    void staleWaitingPlayerCannotBeMatched() {
        var room = room(true);
        var stale = member(11, 91);
        newRoom();
        when(rooms.findWaitingPublicRoomsForMatchmaking("WAITING", "1V1", 2, "N5")).thenReturn(List.of(room));
        when(rooms.findByRoomIdForUpdate(7L)).thenReturn(Optional.of(room));
        when(members.findByRoomIdAndUserId(7L, 11L)).thenReturn(Optional.of(stale));
        when(members.findByRoomIdAndLeftAtIsNull(7L)).thenAnswer(call ->
                stale.getLeftAt() == null ? new ArrayList<>(List.of(stale)) : new ArrayList<>());
        assertThat(service.findMatch(22L, "1V1", 2, "N5").getRoomId()).isEqualTo(8L);
        assertThat(stale.getPlayerStatus()).isEqualTo("LEFT");
        assertThat(room.getRoomStatus()).isEqualTo("CANCELLED");
        verify(matches, never()).save(any());
    }

    @Test
    void replacesStaleHostWithoutRemovingActiveTeammate() {
        var room = room(true);
        room.setBattleMode("TEAM");
        room.setMaxPlayers(4);
        var stale = member(11, 95);
        var active = member(33, 60);
        newRoom();
        when(rooms.findWaitingPublicRoomsForMatchmaking("WAITING", "TEAM", 4, "N5")).thenReturn(List.of(room));
        when(rooms.findByRoomIdForUpdate(7L)).thenReturn(Optional.of(room));
        when(members.findByRoomIdAndUserId(7L, 11L)).thenReturn(Optional.of(stale));
        when(members.findByRoomIdAndLeftAtIsNull(7L)).thenAnswer(call ->
                new ArrayList<>(stale.getLeftAt() == null ? List.of(stale, active) : List.of(active)));
        assertThat(service.findMatch(22L, "TEAM", 4, "N5")).isSameAs(room);
        assertThat(room.getHostUserId()).isEqualTo(33L);
        assertThat(room.getRoomStatus()).isEqualTo("WAITING");
        assertThat(active.getLeftAt()).isNull();
        verify(matches, never()).save(any());
    }

    @Test
    void sameQueueRefreshesActivity() {
        var room = room(true);
        var p = member(11, 50);
        room.setParticipantsData(List.of(p, member(22, 1)));
        existing(room, p);
        when(members.findByRoomIdAndUserId(7L, 11L)).thenReturn(Optional.of(p));
        assertThat(service.findMatch(11L, "1V1", 2, "N5")).isSameAs(room);
        assertThat(room.getParticipantsData()).extracting(BattleRoomPlayer::getUserId).containsExactly(11L, 22L);
        assertThat(room.getParticipantsData().get(0).getReadyAt()).isAfter(p.getReadyAt());
        verify(rooms).save(room);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
    void leavesDifferentLevelOrSoloPrivateRoom(boolean queue) {
        var room = room(queue);
        var p = member(11, 1);
        existing(room, p);
        when(members.findByRoomIdAndUserId(7L, 11L)).thenReturn(Optional.of(p));
        when(rooms.findByRoomIdForUpdate(7L)).thenReturn(Optional.of(room));
        when(members.findByRoomIdAndLeftAtIsNull(7L)).thenAnswer(call ->
                p.getLeftAt() == null ? List.of(p) : List.of());
        newRoom();
        var next = service.findMatch(11L, "1V1", 2, "N4");
        assertThat(next.getSettings()).containsEntry("jlptLevel", "N4");
        assertThat(p.getPlayerStatus()).isEqualTo("LEFT");
        assertThat(room.getRoomStatus()).isEqualTo("CANCELLED");
    }

    @Test
    void cannotAbandonSharedPrivateRoomViaQuickSearch() {
        var room = room(false);
        var p = member(11, 1);
        existing(room, p);
        when(members.findByRoomIdAndUserId(7L, 11L)).thenReturn(Optional.of(p));
        when(members.findByRoomIdAndLeftAtIsNull(7L)).thenReturn(List.of(p, member(22, 1)));
        var error = org.junit.jupiter.api.Assertions.assertThrows(ResponseStatusException.class,
                () -> service.findMatch(11L, "1V1", 2, "N4"));
        assertThat(error.getStatusCode().value()).isEqualTo(409);
        assertThat(p.getLeftAt()).isNull();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"due", "fresh", "private", "started", "race"})
    void stateRefreshesOnlyDueQueueHeartbeat(String scenario) {
        var room = room(!scenario.equals("private"));
        var p = member(11, scenario.equals("fresh") ? 10 : 21);
        room.setParticipantsData(List.of(p));
        if (scenario.equals("started")) room.setRoomStatus("IN_PROGRESS");
        if (scenario.equals("race")) {
            doAnswer(call -> { room.setRoomStatus("IN_PROGRESS"); return null; })
                    .when(entityManager).refresh(room, LockModeType.PESSIMISTIC_WRITE);
        }
        when(rooms.findById(7L)).thenReturn(Optional.of(room));
        when(members.findByRoomIdAndUserId(7L, 11L)).thenReturn(Optional.of(p));
        when(members.findByRoomIdAndLeftAtIsNull(7L)).thenReturn(List.of(p));
        service.getRoomState(11L, 7L);
        verify(rooms, times(scenario.equals("due") ? 1 : 0)).save(room);
        if (scenario.equals("fresh")) verifyNoInteractions(entityManager);
    }

    private Question question(long id) {
        Question question = Question.builder().content("Câu " + id).questionType("MULTI_CHOICE")
                .options("""
                        [{"key":"A","text":"あ"},{"key":"B","text":"い"}]
                        """).answerKey("[\"A\"]").build();
        question.setId(id);
        return question;
    }
}
