package com.jeps.modules.battle.service;

import com.jeps.modules.battle.entity.BattleMatch;
import com.jeps.modules.battle.entity.BattleRoom;
import com.jeps.modules.battle.dto.BattleAnswerResult;

import java.util.Map;
import java.util.List;

public interface BattleService {
    BattleRoom createRoom(Long userId, String battleMode, int maxPlayers, String jlptLevel);
    BattleRoom findMatch(Long userId, String battleMode, int maxPlayers, String jlptLevel);
    BattleRoom joinRoom(Long userId, String roomCode);
    BattleRoom getRoom(Long userId, Long roomId);
    Map<String,Object> getRoomState(Long userId, Long roomId);
    BattleRoom leaveRoom(Long userId, Long roomId);
    Map<String,Object> leaveMatch(Long userId, Long matchId);
    BattleRoom setReady(Long userId, Long roomId, boolean ready);
    BattleMatch startMatch(Long userId, Long roomId);
    BattleMatch getMatch(Long userId, Long matchId);
    Map<String,Object> getActiveQuestions(Long userId, Long matchId);
    BattleAnswerResult submitAnswer(Long userId, Long matchId, Long battleQuestionId,
                                    String answerLabel, Integer responseTimeMs);
    default BattleAnswerResult submitAnswer(Long userId, Long matchId, Long battleQuestionId,
                                             String answerLabel, Integer responseTimeMs,
                                             String requestId) {
        return submitAnswer(userId, matchId, battleQuestionId, answerLabel, responseTimeMs);
    }
    BattleMatch finishMatch(Long userId, Long matchId);
    Object getLeaderboard(String battleMode, String periodType);
    Map<String,Object> getPlayerOverview(Long userId);
    Object getMatchResult(Long userId, Long matchId);
    void finalizeExpiredMatch(Long matchId);
    List<Map<String,Object>> getRoomPlayers(Long userId, Long roomId);
    Map<String,Object> getMatchState(Long userId, Long matchId);
    void markPlayerConnected(Long matchId, Long userId);
    void markPlayerDisconnected(Long matchId, Long userId);
    void forfeitDisconnectedPlayer(Long matchId, Long userId);
    boolean isMatchTimedOut(BattleMatch match);
    boolean isMatchTimedOut(java.time.OffsetDateTime startedAt, Integer durationSeconds);
    void finalizeTimedOutMatch(Long matchId);
}
