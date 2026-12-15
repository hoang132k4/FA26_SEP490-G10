package com.jeps.modules.battle.service;

import com.jeps.common.util.QuestionOptionsCodec;
import com.jeps.modules.question.entity.Question;
import com.jeps.modules.quiz.entity.QuestionOption;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public final class BattleQuestionOptionResolver {
    private BattleQuestionOptionResolver() {
    }

    public static Optional<Snapshot> resolve(Question question,List<QuestionOption> normalizedOptions) {
        List<QuestionOptionsCodec.ParsedOption> canonical=QuestionOptionsCodec.parse(
                question.getId()==null?0L:question.getId(),
                question.getOptions(),question.getAnswerKey());
        if(canonical.size()>=2
                && canonical.stream().anyMatch(QuestionOptionsCodec.ParsedOption::isCorrect)) {
            List<Map<String,Object>> options=canonical.stream()
                    .map(option->Map.<String,Object>of("label",option.label(),"text",option.text()))
                    .toList();
            String correctLabel=canonical.stream()
                    .filter(QuestionOptionsCodec.ParsedOption::isCorrect)
                    .map(QuestionOptionsCodec.ParsedOption::label)
                    .findFirst().orElseThrow();
            return Optional.of(new Snapshot(options,correctLabel));
        }

        List<QuestionOption> usable=normalizedOptions.stream()
                .filter(option->option.getLabel()!=null && !option.getLabel().isBlank()
                        && option.getOptionText()!=null && !option.getOptionText().isBlank())
                .toList();
        if(usable.size()<2) return Optional.empty();
        String correctLabel=usable.stream()
                .filter(option->Boolean.TRUE.equals(option.getIsCorrect()))
                .map(option->option.getLabel().trim())
                .findFirst().orElse(null);
        if(correctLabel==null) return Optional.empty();
        List<Map<String,Object>> options=new ArrayList<>();
        for(QuestionOption option:usable) {
            options.add(Map.of("label",option.getLabel().trim(),"text",option.getOptionText().trim()));
        }
        return Optional.of(new Snapshot(List.copyOf(options),correctLabel));
    }

    public record Snapshot(List<Map<String,Object>> options,String correctLabel) {
    }
}
