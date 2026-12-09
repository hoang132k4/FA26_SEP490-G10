package com.jeps.modules.battle.service;

import java.util.Map;

public final class AiOpponentStrategy {
    private AiOpponentStrategy() {}

    public static final Map<String, AiProfile> PROFILES = Map.of(
            "EASY", new AiProfile(0.45, 12_000, 35_000),
            "NORMAL", new AiProfile(0.60, 8_000, 20_000),
            "HARD", new AiProfile(0.78, 5_000, 12_000),
            "EXPERT", new AiProfile(0.88, 3_000, 8_000)
    );

    public record AiProfile(double accuracy, int minResponseMs, int maxResponseMs) {}

    public static AiProfile resolve(String difficulty) {
        return PROFILES.getOrDefault(difficulty == null ? "NORMAL" : difficulty.toUpperCase(), PROFILES.get("NORMAL"));
    }
}
