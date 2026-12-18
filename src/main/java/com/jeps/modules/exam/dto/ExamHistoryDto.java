package com.jeps.modules.exam.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ExamHistoryDto {
    private Long resultId;
    private Long examId;
    private String examTitle;
    private String examType;
    private String examTypeLabel;
    private String jlptLevel;
    private Integer totalScore;
    private BigDecimal percentage;
    private Boolean passedStatus;
    private String resultStatus;
    private String formattedDate;
    private Integer attemptNumber;

    /** Lịch sử được sắp theo thời gian nộp mới nhất trước. */
    public static Long latestPlacementResultId(List<ExamHistoryDto> history) {
        if (history == null) return null;
        return history.stream()
                .filter(item -> "PLACEMENT_TEST".equalsIgnoreCase(item.getExamType()) && item.getResultId() != null)
                .map(ExamHistoryDto::getResultId)
                .findFirst().orElse(null);
    }
}
