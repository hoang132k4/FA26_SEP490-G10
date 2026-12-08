package com.jeps.modules.battle;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.modules.battle.entity.*;
import com.jeps.modules.battle.repository.*;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class BattleConsolidatedPersistenceTest {
    @Autowired private BattleRoomRepository roomRepository;
    @Autowired private BattleRoomPlayerRepository roomPlayerRepository;
    @Autowired private BattleMatchRepository matchRepository;
    @Autowired private BattleMatchPlayerRepository matchPlayerRepository;
    @Autowired private BattleQuestionRepository questionRepository;
    @Autowired private BattleAnswerRepository answerRepository;
    @Autowired private BattleTeamRepository teamRepository;
    @Autowired private BattleTeamMemberRepository teamMemberRepository;
    @Autowired private BattleAiParticipantRepository aiParticipantRepository;
    @Autowired private BattleAiAnswerRepository aiAnswerRepository;
    @Autowired private EntityManager entityManager;
    @Autowired private ObjectMapper objectMapper;

    @Test
    void storesRoomAndMatchChildrenInTheirJsonArrays() {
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
                .questionId(501L)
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
                .build());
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
                .build());
        aiAnswerRepository.save(BattleAiAnswer.builder()
                .matchId(match.getMatchId())
                .aiParticipantId(participant.getAiParticipantId())
                .battleQuestionId(question.getBattleQuestionId())
                .answerLabel("A")
                .isCorrect(true)
                .pointsAwarded(1)
                .responseTimeMs(1500)
                .submittedAt(now)
                .build());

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

        BattleMatch storedMatch = matchRepository.findById(match.getMatchId()).orElseThrow();
        assertEquals("N5", storedMatch.getMatchConfig().get("jlptLevel"));
        assertEquals(101L, storedMatch.getPlayersData().get(0).getUserId());
        assertEquals(question.getBattleQuestionId(),
                storedMatch.getQuestionsData().get(0).getBattleQuestionId());
        assertEquals("A", storedMatch.getAnswersData().get(0).getAnswerSnapshot().get("label"));
        assertEquals(team.getTeamId(), storedMatch.getTeamMembersData().get(0).getTeamId());
        assertEquals(1L, storedMatch.getAiParticipantsData().get(0).getAiParticipantId());
        assertEquals("A", storedMatch.getAiAnswersData().get(0).getAnswerLabel());
        matchPlayerRepository.findByMatchId(match.getMatchId())
                .sort(java.util.Comparator.comparing(BattleMatchPlayer::getUserId));
        teamRepository.findByMatchIdOrderByTeamNumberAsc(match.getMatchId())
                .sort(java.util.Comparator.comparing(BattleTeam::getTeamNumber));
        JsonNode responseJson = objectMapper.valueToTree(storedMatch);
        assertFalse(responseJson.has("answersData"));
        assertFalse(responseJson.has("answers_data"));
    }
}
