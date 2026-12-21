package com.jeps.modules.battle.service;

import com.jeps.modules.question.entity.Question;
import com.jeps.modules.question.repository.QuestionRepository;
import com.jeps.modules.quiz.entity.QuestionOption;
import com.jeps.modules.quiz.repository.QuestionOptionRepository;
import java.security.SecureRandom;
import java.util.*;
import java.util.stream.Collectors;

public final class BattleQuestionSelector {
    static final int BATCH_SIZE = 64;
    private static final SecureRandom RANDOM = new SecureRandom();

    private BattleQuestionSelector() {}

    public record Selected(Question question, BattleQuestionOptionResolver.Snapshot options) {}

    public static List<Selected> select(QuestionRepository questions, QuestionOptionRepository options,
                                        String level, int limit, Set<Long> used) {
        if (limit <= 0) return List.of();
        List<Long> ids = new ArrayList<>(questions.findBattleCandidateIds(level));
        ids.removeIf(used::contains);
        Collections.shuffle(ids, RANDOM);
        List<Selected> result = new ArrayList<>();
        for (int start = 0; start < ids.size(); start += BATCH_SIZE) {
            List<Long> batch = ids.subList(start, Math.min(start + BATCH_SIZE, ids.size()));
            Map<Long, Question> byId = questions.findAllById(batch).stream()
                    .filter(q -> q.getContent() != null && !q.getContent().isBlank())
                    .collect(Collectors.toMap(Question::getId, q -> q));
            if (byId.isEmpty()) continue;
            var byQuestion = options.findByQuestionIdInOrderByQuestionIdAscLabelAsc(new ArrayList<>(byId.keySet()))
                    .stream().collect(Collectors.groupingBy(QuestionOption::getQuestionId));
            // IN does not preserve the random order.
            for (Long id : batch) {
                Question question = byId.get(id);
                if (question == null) continue;
                BattleQuestionOptionResolver.resolve(question, byQuestion.getOrDefault(id, List.of()))
                        .ifPresent(snapshot -> result.add(new Selected(question, snapshot)));
                if (result.size() == limit) return result;
            }
        }
        return result;
    }
}
