package com.jeps.modules.battle.service;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;

public final class AiOpponentStrategy {
    private AiOpponentStrategy() {}

    public static final Map<String, AiProfile> PROFILES = Map.of(
            "EASY", new AiProfile(0.25, 2_500, 4_500),
            "NORMAL", new AiProfile(0.45, 1_700, 3_200),
            "HARD", new AiProfile(0.65, 1_000, 2_200),
            "EXPERT", new AiProfile(0.82, 600, 1_400)
    );

    public record AiProfile(double accuracy, int minResponseMs, int maxResponseMs) {}

    public static AiProfile resolve(String difficulty) {
        return PROFILES.getOrDefault(difficulty == null ? "NORMAL" : difficulty.toUpperCase(), PROFILES.get("NORMAL"));
    }

    public static String chooseAnswerLabel(String correctLabel, List<String> optionLabels,
                                           String difficulty, Random random) {
        Objects.requireNonNull(correctLabel);
        Objects.requireNonNull(optionLabels);
        Objects.requireNonNull(random);
        List<String> incorrectLabels=optionLabels.stream()
                .filter(label->!label.equalsIgnoreCase(correctLabel))
                .toList();
        if(incorrectLabels.isEmpty() || random.nextDouble()<resolve(difficulty).accuracy()) {
            return correctLabel;
        }
        return incorrectLabels.get(random.nextInt(incorrectLabels.size()));
    }
}
