package com.jeps.unittest;

import com.jeps.modules.aisupplementary.controller.AiSupplementaryController;
import com.jeps.modules.aisupplementary.service.AiSupplementaryService;
import com.jeps.modules.course.repository.CourseRepository;
import com.jeps.modules.exam.dto.ExamHistoryDto;
import com.jeps.modules.exam.dto.ExamResultResponse;
import com.jeps.unittest.support.LearnerCourseBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;

@ActiveProfiles("test")
class PlacementRoadmapTest extends LearnerCourseBase {
    private final AiSupplementaryController roadmap =
            new AiSupplementaryController(mock(AiSupplementaryService.class));

    @BeforeEach
    void setupRoadmap() {
        ReflectionTestUtils.setField(roadmap, "courseRepository", mock(CourseRepository.class));
        ReflectionTestUtils.setField(roadmap, "userRepository", users);
        ReflectionTestUtils.setField(roadmap, "examService", examService);
        when(users.save(learner)).thenReturn(learner);
    }

    private ExamHistoryDto entry(long id, String type) {
        return ExamHistoryDto.builder().resultId(id).examType(type).examTitle("Placement N5").build();
    }

    @Test
    void pageAndRoadmapUseSameLatestPlacementAndExactSkillPercentage() throws Exception {
        when(examService.getLearnerExamHistory(10L)).thenReturn(List.of(
                entry(4, "JLPT_MOCK"), entry(3, "FINAL"), entry(2, "PLACEMENT_TEST"), entry(1, "PLACEMENT_TEST")));
        var language = ExamResultResponse.SkillScoreDto.builder().skillName("Kiến thức ngôn ngữ")
                .percentage(new BigDecimal("2.6")).correctCount(1).totalQuestions(38).build();
        var placement = ExamResultResponse.builder().resultId(2L).examType("PLACEMENT_TEST").jlptLevel("N5")
                .percentage(new BigDecimal("12.5")).canonicalSkills(List.of(language)).build();
        when(examService.getHistoricalResult(2L, 10L)).thenReturn(placement);
        learner.setAiRoadmapJson("{\"ok\":true,\"placementLevel\":\"N5\"}");
        mvc.perform(get("/learning/courses/recommended").principal(auth))
                .andExpect(model().attribute("canGenerateRoadmap", true))
                .andExpect(model().attributeDoesNotExist("savedRoadmapJson"));
        verify(recommendationService).getRecommendationsFromExamResult(same(placement), eq(10L), any(), eq("NO"), eq("N5"));

        var payload = roadmap.generateAiRoadmap(auth, null, Map.of());
        assertThat(payload).containsEntry("ok", true).containsEntry("placementResultId", 2L);
        assertThat(payload.get("skillDiagnosis")).isEqualTo(List.of(Map.of("skillName", "Kiến thức ngôn ngữ",
                "percentage", language.getPercentage(), "tier", "WEAK")));
        verify(examService, times(2)).getHistoricalResult(2L, 10L);
        verify(examService, never()).getHistoricalResult(4L, 10L);

        mvc.perform(get("/learning/courses/recommended").principal(auth))
                .andExpect(model().attribute("savedRoadmapJson", learner.getAiRoadmapJson()));
    }

    @Test
    void courseProgressStillAllowsRoadmapWithoutPlacement() throws Exception {
        reg.setProgressPercent(25);
        when(registrationService.getUserRegistrations(10L)).thenReturn(List.of(reg));
        when(examService.getLearnerExamHistory(10L)).thenReturn(List.of(entry(4, "JLPT_MOCK")));
        learner.setAiRoadmapJson("{\"ok\":true,\"placementLevel\":null}");
        mvc.perform(get("/learning/courses/recommended").principal(auth))
                .andExpect(model().attribute("canGenerateRoadmap", true))
                .andExpect(model().attribute("savedRoadmapJson", learner.getAiRoadmapJson()));
        verify(examService, never()).getHistoricalResult(anyLong(), anyLong());
    }

    @Test
    void mockAloneDoesNotQualifyEvenWithPlacementInTitle() throws Exception {
        when(examService.getLearnerExamHistory(10L)).thenReturn(List.of(entry(4, "JLPT_MOCK")));
        mvc.perform(get("/learning/courses/recommended").principal(auth))
                .andExpect(model().attribute("canGenerateRoadmap", false));
        assertThat(roadmap.generateAiRoadmap(auth, null, Map.of())).containsEntry("requirePlacement", true);
        verify(examService, never()).getHistoricalResult(anyLong(), anyLong());
    }
}
