package com.jeps.unittest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.modules.aisupplementary.entity.AiSupplementaryPath;
import com.jeps.modules.aisupplementary.repository.AiSupplementaryPathRepository;
import com.jeps.modules.aisupplementary.service.impl.LessonProgressServiceImpl;
import com.jeps.unittest.support.LearnerCourseBase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.mockito.Mockito.*;

class CourseProgressDisplayTest extends LearnerCourseBase {
    @ParameterizedTest
    @ValueSource(strings = {"ACTIVE", "COMPLETED", "PENDING_PAYMENT", "NONE"})
    void singleRegistrationReadAndNoSeparateCount(String status) {
        var paths = mock(AiSupplementaryPathRepository.class);
        var service = new LessonProgressServiceImpl(paths, registrations, lessons, registrationService, new ObjectMapper());
        reg.setStatus(status);
        reg.setProgressPercent(50);
        if ("NONE".equals(status)) reg = null;
        l14.setSkillType("EXAM");
        l14.setExamId(null);
        l14.setStatus("INACTIVE");
        l14.setSectionName("Kiểm tra cuối kỳ");
        when(lessons.findByCourseIdOrderByOrderIndexAsc(10L)).thenReturn(List.of(l12, l13, l14));
        boolean eligible = status.equals("ACTIVE") || status.equals("COMPLETED");
        assertThat(service.getCompletedLessonIds(10L, 10L)).isEqualTo(eligible ? Set.of(12L) : Set.of());
        verify(registrations).findByUserIdAndCourseId(10L, 10L);
        verify(lessons, times(eligible ? 1 : 0)).findByCourseIdOrderByOrderIndexAsc(10L);
        verify(lessons, never()).countByCourseId(10L);
        verify(registrationService, never()).isUserEnrolled(10L, 10L);
    }

    @Test
    void viewingRemainingLessonDoesNotCompleteIt() throws Exception {
        reg.setProgressPercent(50);
        when(courseService.getCourseLessons(10L)).thenReturn(List.of(l13));
        mvc.perform(get("/learning/lessons/13").principal(auth))
                .andExpect(model().attribute("completedLessonsCount", 0));
        assertThat(reg.getStatus()).isEqualTo("ACTIVE");
        verify(registrations, never()).saveAndFlush(any());
    }

    @Test
    void detailDoesNotTransferHiddenProgress() throws Exception {
        reg.setProgressPercent(50);
        when(courseService.getCourseLessons(10L)).thenReturn(List.of(l13));
        mvc.perform(get("/courses/10").principal(auth))
                .andExpect(model().attribute("completedCount", 0))
                .andExpect(model().attribute("progressPercent", 0));
    }

    @Test
    void getStillSyncsCompletedVisibleLessonsOnce() throws Exception {
        reg.setProgressPercent(50);
        when(courseService.getCourseLessons(10L)).thenReturn(List.of(l13));
        when(progressService.getCompletedLessonIds(10L, 10L, List.of(l13), reg)).thenReturn(Set.of(13L));
        mvc.perform(get("/learning/lessons/13").principal(auth)).andExpect(model().attribute("progressPercent", 100));
        assertThat(reg.getStatus()).isEqualTo("COMPLETED");
        when(courseService.getCourseLessons(10L)).thenReturn(List.of(l13, l12));
        mvc.perform(get("/learning/lessons/13").principal(auth)).andExpect(model().attribute("progressPercent", 100));
        verify(registrations).saveAndFlush(reg);
    }

    @Test
    void hiddenCompletedIdSurvivesReorderingAndReappearance() {
        var paths = mock(AiSupplementaryPathRepository.class);
        var service = new LessonProgressServiceImpl(paths, registrations, lessons, registrationService, new ObjectMapper());
        reg.setProgressPercent(50);
        var path = AiSupplementaryPath.builder().courseId(10L)
                .lessonProgress("{\"lessons\":{\"12\":{\"status\":\"COMPLETED\"}}}").build();
        when(paths.findFirstByUserIdAndCourseIdOrderByScheduledDateDescIdDesc(10L, 10L)).thenReturn(Optional.of(path));
        l12.setStatus("INACTIVE");
        assertThat(service.getCompletedLessonIds(10L, 10L, List.of(l12), reg)).isEmpty();
        assertThat(service.getCompletedLessonIds(10L, 10L, List.of(l12, l13), reg)).isEmpty();
        l12.setStatus("ACTIVE");
        assertThat(service.getCompletedLessonIds(10L, 10L, List.of(l13, l12), reg)).containsExactly(12L);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Kiểm tra giữa kỳ", "Kiểm tra cuối kỳ"})
    void removedExamDoesNotInflateLegacyProgress(String chapter) {
        var paths = mock(AiSupplementaryPathRepository.class);
        var service = new LessonProgressServiceImpl(paths, registrations, lessons, registrationService, new ObjectMapper());
        reg.setProgressPercent(50);
        l14.setSkillType("EXAM");
        l14.setSectionName(chapter);
        l14.setStatus("INACTIVE");
        assertThat(service.getCompletedLessonIds(10L, 10L, List.of(l12, l14, l13), reg)).containsExactly(12L);
        l14.setSectionName("Chương thường");
        assertThat(service.getCompletedLessonIds(10L, 10L, List.of(l12, l14, l13), reg)).containsExactly(12L, 13L);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ACTIVE", "COMPLETED"})
    void archivedCourseAccessibleThroughBothMyCourseLinks(String registrationStatus) throws Exception {
        course.setStatus("ARCHIVED");
        reg.setStatus(registrationStatus);
        when(catalogService.findCourse(10L)).thenReturn(Optional.empty());
        mvc.perform(get("/learning/courses/10").principal(auth)).andExpect(redirectedUrl("/courses/10"));
        mvc.perform(get("/courses/10").principal(auth)).andExpect(status().isOk())
                .andExpect(view().name("pages/learning/course-detail"))
                .andExpect(model().attribute("course", course))
                .andExpect(model().attribute("isEnrolled", true))
                .andExpect(model().attribute("registration", reg));
    }

    @Test
    void archivedCourseHiddenFromGuestAndPending() throws Exception {
        course.setStatus("ARCHIVED");
        reg.setStatus("PENDING_PAYMENT");
        when(catalogService.findCourse(10L)).thenReturn(Optional.empty());
        mvc.perform(get("/courses/10")).andExpect(status().isNotFound());
        mvc.perform(get("/courses/10").principal(auth)).andExpect(status().isNotFound());
    }

    @Test
    void homeFollowsIdsInVisibleOrder() throws Exception {
        reg.setProgressPercent(50);
        when(registrations.findByUserIdWithCourse(10L)).thenReturn(List.of(reg));
        when(courseService.getCourseLessons(10L)).thenReturn(List.of(l12, l13), List.of(l13, l12));
        when(progressService.getCompletedLessonIds(10L, 10L)).thenReturn(Set.of(13L));
        for (int i = 0; i < 2; i++) {
            mvc.perform(get("/").principal(auth)).andExpect(model().attribute("nextLesson", l12))
                    .andExpect(model().attribute("completedLessons", 1));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"DRAFT", "ARCHIVED", "COMPLETED", "ALL_DONE", "EMPTY"})
    void homeFallsBackToCourse(String scenario) throws Exception {
        if (Set.of("DRAFT", "ARCHIVED").contains(scenario)) course.setStatus(scenario);
        if ("COMPLETED".equals(scenario)) reg.setStatus("COMPLETED");
        if ("EMPTY".equals(scenario)) when(courseService.getCourseLessons(10L)).thenReturn(List.of());
        if ("ALL_DONE".equals(scenario)) when(progressService.getCompletedLessonIds(10L, 10L))
                .thenReturn(Set.of(12L, 13L, 14L));
        when(registrations.findByUserIdWithCourse(10L)).thenReturn(List.of(reg));
        mvc.perform(get("/").principal(auth)).andExpect(model().attribute("activeCourse", course))
                .andExpect(model().attributeDoesNotExist("nextLesson"));
    }
}
