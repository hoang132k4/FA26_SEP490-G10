package com.jeps.modules.battle.service;

import com.jeps.modules.question.entity.Question;
import com.jeps.modules.quiz.entity.QuestionOption;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BattleQuestionOptionResolverTest {
    @Test
    void resolvesCanonicalSupabaseQuestionOptionsAndAnswerKey() {
        Question question=new Question();
        question.setId(44L);
        question.setOptions("[{\"key\":\"A\",\"text\":\"First\"},{\"key\":\"B\",\"text\":\"Second\"}]");
        question.setAnswerKey("[\"B\"]");

        BattleQuestionOptionResolver.Snapshot snapshot=BattleQuestionOptionResolver
                .resolve(question,List.of()).orElseThrow();

        assertEquals(List.of(
                Map.of("label","A","text","First"),
                Map.of("label","B","text","Second")),snapshot.options());
        assertEquals("B",snapshot.correctLabel());
    }

    @Test
    void fallsBackToNormalizedOptionsWhenCanonicalAnswerKeyIsUnavailable() {
        Question question=new Question();
        question.setId(45L);
        List<QuestionOption> normalizedOptions=List.of(
                QuestionOption.builder().label("A").optionText("First").isCorrect(false).build(),
                QuestionOption.builder().label("B").optionText("Second").isCorrect(true).build());

        BattleQuestionOptionResolver.Snapshot snapshot=BattleQuestionOptionResolver
                .resolve(question,normalizedOptions).orElseThrow();

        assertEquals(List.of(
                Map.of("label","A","text","First"),
                Map.of("label","B","text","Second")),snapshot.options());
        assertEquals("B",snapshot.correctLabel());
    }
}
