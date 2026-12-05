package com.jeps.modules.learningschedule;

import com.jeps.modules.exam.dto.ExamResultResponse;
import com.jeps.modules.exam.service.ExamService;
import com.jeps.modules.learningschedule.dto.LearningScheduleDtos.SkillMetricDto;
import com.jeps.modules.learningschedule.dto.LearningScheduleDtos.SkillProfileDto;
import com.jeps.modules.learningschedule.dto.LearningScheduleDtos.SkillProficiency;
import com.jeps.modules.learningschedule.service.impl.SkillAnalysisServiceImpl;
import com.jeps.modules.quiz.entity.ExerciseResult;
import com.jeps.modules.quiz.repository.ExerciseResultRepository;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.ZonedDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class WeeklyQuizRecalibrationTest {

    @Test
    void weeklyQuizzesBlendWithPlacementBaselineAndUpdateProficiency() {
        ExamService examService = mock(ExamService.class);
        ExerciseResultRepository quizRepo = mock(ExerciseResultRepository.class);

        SkillAnalysisServiceImpl service = new SkillAnalysisServiceImpl(examService);
        ReflectionTestUtils.setField(service, "exerciseResultRepository", quizRepo);

        ExamResultResponse placement = ExamResultResponse.builder()
                .resultId(10L)
                .examTitle("Placement N5")
                .jlptLevel("N5")
                .percentage(BigDecimal.valueOf(50))
                .skillBreakdown(List.of(
                        ExamResultResponse.SkillScoreDto.builder()
                                .skillGroup("VOCABULARY")
                                .totalQuestions(10)
                                .correctCount(4) // 40.0% -> WEAK
                                .status("WEAK")
                                .build()
                ))
                .build();
        when(examService.getHistoricalResult(10L, 1L)).thenReturn(placement);

        ExerciseResult q1 = ExerciseResult.builder().userId(1L).percentage(BigDecimal.valueOf(90)).build();
        ExerciseResult q2 = ExerciseResult.builder().userId(1L).percentage(BigDecimal.valueOf(90)).build();
        when(quizRepo.findWeeklyQuizResultsWithSkill(eq(1L), eq(219L), any(ZonedDateTime.class)))
                .thenReturn(List.of(
                        new Object[]{q1, "VOCABULARY", "Bài 1"},
                        new Object[]{q2, "VOCABULARY", "Bài 2"}
                ));

        SkillProfileDto profile = service.analyzeAndRecalibrateSkills(1L, 219L, "N5", 10L);

        assertTrue(profile.isWeeklyQuizUpdated());
        assertEquals(2, profile.getWeeklyQuizCount());
        assertNotNull(profile.getWeeklyQuizSummary());

        SkillMetricDto vocab = profile.getSkill("VOCABULARY");
        assertNotNull(vocab);
        // 0.4 * 40 + 0.6 * 90 = 70.0 -> STRONG
        assertEquals(0, BigDecimal.valueOf(70.0).compareTo(vocab.getAccuracyPercentage()));
        assertEquals(SkillProficiency.STRONG, vocab.getProficiency());
        assertTrue(vocab.isImproved());
    }
}
