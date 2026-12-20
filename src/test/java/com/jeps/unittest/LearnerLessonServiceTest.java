package com.jeps.unittest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.modules.aisupplementary.dto.AiSupplementaryDtos.LessonProgressMapDto;
import com.jeps.modules.aisupplementary.entity.AiSupplementaryPath;
import com.jeps.modules.aisupplementary.repository.AiSupplementaryPathRepository;
import com.jeps.modules.aisupplementary.service.impl.LessonProgressServiceImpl;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.CourseRegistration;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.course.repository.CourseRegistrationRepository;
import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.course.service.CourseRegistrationService;
import com.jeps.unittest.support.Fx;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Report 5.1 – sheet LearnerLessonService (LessonProgressServiceImpl). */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class LearnerLessonServiceTest {

    @Mock AiSupplementaryPathRepository paths;
    @Mock CourseRegistrationRepository registrations;
    @Mock LessonRepository lessons;
    @Mock CourseRegistrationService registrationService;
    LessonProgressServiceImpl service;

    final Course course = Fx.course(10, "JLPT N5", "N5", "PUBLISHED");
    Lesson lesson1;
    Lesson lesson2;
    CourseRegistration reg;
    AiSupplementaryPath path;

    @BeforeEach
    void setUp() {
        service = new LessonProgressServiceImpl(paths, registrations, lessons, registrationService, new ObjectMapper());
        lesson1 = lesson(12, 1, course);
        lesson2 = lesson(13, 2, course);
        reg = Fx.registration(Fx.user(10, "learner@jeps.edu.vn"), course, "ACTIVE");
        path = AiSupplementaryPath.builder().userId(10L).courseId(10L).pathStatus("ACTIVE").build();
        path.setId(70L);

        when(registrationService.isUserEnrolled(10L, 10L)).thenReturn(true);
        when(registrations.findForUpdateByUserIdAndCourseId(10L, 10L)).thenAnswer(i -> Optional.ofNullable(reg));
        when(registrations.findByUserIdAndCourseId(10L, 10L)).thenAnswer(i -> Optional.ofNullable(reg));
        when(registrations.saveAndFlush(any(CourseRegistration.class))).thenAnswer(i -> i.getArgument(0));
        when(lessons.findById(12L)).thenAnswer(i -> Optional.of(lesson1));
        when(lessons.findById(13L)).thenAnswer(i -> Optional.of(lesson2));
        when(lessons.findByCourseIdOrderByOrderIndexAsc(10L)).thenAnswer(i -> List.of(lesson1, lesson2));
        when(lessons.countByCourseId(10L)).thenReturn(2);
        when(paths.findForUpdateByUserIdAndCourseId(10L, 10L)).thenAnswer(i -> path == null ? List.of() : List.of(path));
        when(paths.findFirstByUserIdAndCourseIdOrderByScheduledDateDescIdDesc(10L, 10L)).thenAnswer(i -> Optional.ofNullable(path));
        when(paths.findFirstByUserIdOrderByScheduledDateDescIdDesc(10L)).thenAnswer(i -> Optional.ofNullable(path));
        when(paths.saveAndFlush(any(AiSupplementaryPath.class))).thenAnswer(i -> i.getArgument(0));
    }

    private static Lesson lesson(long id, int order, Course c) {
        Lesson l = Fx.lesson(id, "Bài " + id);
        l.setOrderIndex(order);
        l.setCourse(c);
        return l;
    }

    private static String json(long... completed) {
        StringBuilder sb = new StringBuilder("{\"version\":1,\"lessons\":{");
        for (int i = 0; i < completed.length; i++) {
            if (i > 0) sb.append(',');
            sb.append('"').append(completed[i]).append("\":{\"status\":\"COMPLETED\",\"completedAt\":\"2026-12-01T00:00:00Z\"}");
        }
        return sb.append("}}").toString();
    }

    @Test
    @DisplayName("UTC_LLS_001 getCompletedLessonIds from JSON")
    void UTC_LLS_001() {
        path.setLessonProgress(json(12));
        assertThat(service.getCompletedLessonIds(10L, 10L)).containsExactly(12L);
    }

    @Test
    @DisplayName("UTC_LLS_002 not enrolled -> empty progress, mark false")
    void UTC_LLS_002() {
        when(registrationService.isUserEnrolled(10L, 10L)).thenReturn(false);
        reg.setStatus("PENDING_PAYMENT");
        path.setLessonProgress(json(13));
        assertThat(service.getLessonProgress(10L, 10L).getLessons()).isEmpty();
        assertThat(service.markLessonCompleted(10L, 10L, 12L)).isFalse();
        assertThat(path.getLessonProgress()).isEqualTo(json(13));
        verify(paths, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("UTC_LLS_003 isLessonCompleted from JSON")
    void UTC_LLS_003() {
        path.setLessonProgress(json(12));
        assertThat(service.isLessonCompleted(10L, 10L, 12L, 1, 2, 0)).isTrue();
    }

    @Test
    @DisplayName("UTC_LLS_004 not enrolled -> empty")
    void UTC_LLS_004() {
        when(registrationService.isUserEnrolled(10L, 10L)).thenReturn(false);
        assertThat(service.getCompletedLessonIds(10L, 10L, List.of(lesson1, lesson2), 50)).isEmpty();
    }

    @Test
    @DisplayName("UTC_LLS_005 idempotent mark")
    void UTC_LLS_005() throws Exception {
        path.setLessonProgress(json(12));
        reg.setProgressPercent(50);
        assertThat(service.markLessonCompleted(10L, 10L, 12L)).isTrue();
        LessonProgressMapDto dto = new ObjectMapper().readValue(path.getLessonProgress(), LessonProgressMapDto.class);
        assertThat(dto.getLessons()).hasSize(1);
        assertThat(dto.getLessonProgress(12L).getCompletedAt()).isEqualTo("2026-12-01T00:00:00Z");
        assertThat(reg.getProgressPercent()).isEqualTo(50);
    }

    @Test
    @DisplayName("UTC_LLS_006 not enrolled -> no progress")
    void UTC_LLS_006() {
        reg = null;
        when(registrationService.ensureFreeRegistrationForAccess(10L, 10L)).thenReturn(Optional.empty());
        assertThat(service.markLessonCompleted(10L, 10L, 12L)).isFalse();
        verify(paths, never()).saveAndFlush(any());
        verify(registrations, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("UTC_LLS_007 userId null")
    void UTC_LLS_007() {
        assertThat(service.markLessonCompleted(null, 10L, 12L)).isFalse();
        verifyNoInteractions(registrations, paths, lessons);
    }

    @Test
    @DisplayName("UTC_LLS_008 free course auto registration")
    void UTC_LLS_008() {
        reg = null;
        path = null;
        CourseRegistration fresh = Fx.registration(Fx.user(10, "learner@jeps.edu.vn"), course, "ACTIVE");
        when(registrationService.ensureFreeRegistrationForAccess(10L, 10L)).thenReturn(Optional.of(fresh));
        assertThat(service.markLessonCompleted(10L, 10L, 12L)).isTrue();
        ArgumentCaptor<AiSupplementaryPath> saved = ArgumentCaptor.forClass(AiSupplementaryPath.class);
        verify(paths, atLeastOnce()).saveAndFlush(saved.capture());
        List<AiSupplementaryPath> all = new ArrayList<>(saved.getAllValues());
        assertThat(all.get(all.size() - 1).getLessonProgress()).contains("\"12\"").contains("COMPLETED");
        assertThat(fresh.getProgressPercent()).isEqualTo(50);
    }

    private Lesson removedExam(long id, String chapter) {
        Lesson l = lesson(id, (int) id, course);
        l.setSkillType("EXAM");
        l.setSectionName(chapter);
        l.setStatus("INACTIVE");
        when(lessons.findById(id)).thenReturn(Optional.of(l));
        return l;
    }

    @Test
    void passingRemovedMidtermMarksOnlyMidtermWhileCourseHasLessonsLeft() throws Exception {
        course.setStatus("DRAFT");
        Lesson midterm = removedExam(14, "Kiểm tra giữa kỳ");
        when(lessons.findByCourseIdOrderByOrderIndexAsc(10L)).thenReturn(List.of(lesson1, midterm, lesson2));
        path.setLessonProgress(json(12));
        assertThat(service.markLessonCompleted(10L, 10L, 14L)).isTrue();
        LessonProgressMapDto dto = new ObjectMapper().readValue(path.getLessonProgress(), LessonProgressMapDto.class);
        assertThat(dto.getLessons()).containsOnlyKeys("12", "14");
        assertThat(reg.getProgressPercent()).isEqualTo(50);
        assertThat(reg.getStatus()).isEqualTo("ACTIVE");
    }

    @Test
    void passingRemovedMidtermDoesNotCompleteCourseWhenFinalIsAlsoRemoved() {
        course.setStatus("DRAFT");
        Lesson midterm = removedExam(14, "Kiểm tra giữa kỳ");
        Lesson finalExam = removedExam(15, "Kiểm tra cuối kỳ");
        when(lessons.findByCourseIdOrderByOrderIndexAsc(10L)).thenReturn(List.of(lesson1, lesson2, midterm, finalExam));
        path.setLessonProgress(json(12, 13));
        assertThat(service.markLessonCompleted(10L, 10L, 14L)).isTrue();
        assertThat(reg.getProgressPercent()).isEqualTo(99);
        assertThat(reg.getStatus()).isEqualTo("ACTIVE");
        assertThat(service.markLessonCompleted(10L, 10L, 15L)).isTrue();
        assertThat(reg.getStatus()).isEqualTo("COMPLETED");
    }
}
