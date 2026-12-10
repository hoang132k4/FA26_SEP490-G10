package com.jeps.modules.battle.service;

import java.util.Map;

public interface AiBattleService {
    Map<String,Object> createAiMatch(Long userId, String jlptLevel, String difficulty,
                                     Integer questionCount, Integer durationSeconds);
    Map<String,Object> getAiMatchState(Long userId, Long matchId);
    Map<String,Object> getAiMatchResult(Long userId, Long matchId);
    void resolveHumanAnswer(Long userId, Long matchId, Long battleQuestionId);
    Map<String,Object> leaveAiMatch(Long userId, Long matchId);
}
