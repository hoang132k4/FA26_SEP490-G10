package com.jeps.modules.battle.service;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiOpponentStrategyTest {
    @Test
    void selectedDifficultyControlsWhetherBotChoosesCorrectAnswer() {
        assertDifficultyThreshold("EASY",0.24,0.26);
        assertDifficultyThreshold("NORMAL",0.44,0.46);
        assertDifficultyThreshold("HARD",0.64,0.66);
        assertDifficultyThreshold("EXPERT",0.81,0.83);
    }

    @Test
    void higherDifficultiesAreMoreAccurateAndRespondFaster() {
        List<String> difficulties=List.of("EASY","NORMAL","HARD","EXPERT");
        for(int index=1;index<difficulties.size();index++) {
            AiOpponentStrategy.AiProfile easier=AiOpponentStrategy.resolve(
                    difficulties.get(index-1));
            AiOpponentStrategy.AiProfile harder=AiOpponentStrategy.resolve(
                    difficulties.get(index));
            assertTrue(easier.accuracy()<harder.accuracy());
            assertTrue(easier.minResponseMs()>harder.minResponseMs());
            assertTrue(easier.maxResponseMs()>harder.maxResponseMs());
        }
    }

    private void assertDifficultyThreshold(String difficulty,double correctRoll,
                                           double incorrectRoll) {
        assertEquals("A",AiOpponentStrategy.chooseAnswerLabel(
                "A",List.of("A","B"),difficulty,new FixedRandom(correctRoll)));
        assertEquals("B",AiOpponentStrategy.chooseAnswerLabel(
                "A",List.of("A","B"),difficulty,new FixedRandom(incorrectRoll)));
    }

    private static final class FixedRandom extends Random {
        private final double value;

        private FixedRandom(double value) {
            this.value=value;
        }

        @Override
        public double nextDouble() {
            return value;
        }

        @Override
        public int nextInt(int bound) {
            return 0;
        }
    }
}
