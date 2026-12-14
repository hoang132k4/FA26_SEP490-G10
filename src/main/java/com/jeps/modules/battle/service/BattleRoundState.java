package com.jeps.modules.battle.service;

import com.jeps.modules.battle.entity.BattleMatch;

import java.util.LinkedHashMap;
import java.util.Map;

public final class BattleRoundState {
    private BattleRoundState() {
    }

    public static long stateVersion(BattleMatch match) {
        Object value = config(match).get("stateVersion");
        return value instanceof Number number ? Math.max(0L, number.longValue()) : 0L;
    }

    public static long initialize(BattleMatch match) {
        Map<String, Object> config = config(match);
        removeSharedCursor(config);
        config.put("stateVersion", 1L);
        match.setMatchConfig(config);
        return 1L;
    }

    public static long incrementVersion(BattleMatch match) {
        Map<String, Object> config = config(match);
        removeSharedCursor(config);
        long version = stateVersion(match) + 1;
        config.put("stateVersion", version);
        match.setMatchConfig(config);
        return version;
    }

    private static void removeSharedCursor(Map<String, Object> config) {
        config.remove("roundLifecycle");
        config.remove("currentQuestionIndex");
        config.remove("questionStartedAt");
    }

    private static Map<String, Object> config(BattleMatch match) {
        return new LinkedHashMap<>(match.getMatchConfig() == null ? Map.of() : match.getMatchConfig());
    }
}
