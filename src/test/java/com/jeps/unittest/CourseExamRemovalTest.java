package com.jeps.unittest;

import com.jeps.common.config.CacheConfig;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.modules.aisupplementary.entity.AiSupplementaryPath;
import com.jeps.modules.aisupplementary.repository.AiSupplementaryPathRepository;
import com.jeps.modules.aisupplementary.service.impl.LessonProgressServiceImpl;
import com.jeps.modules.course.entity.CourseRegistration;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.exam.service.ExamService;
import com.jeps.modules.exam.service.impl.ExamServiceImpl;
import com.jeps.common.constants.LessonStatusEnum;
import com.jeps.modules.exam.entity.Exam;
import com.jeps.modules.exam.repository.ExamRepository;
import com.jeps.modules.exam.service.ManagerExamService;
import com.jeps.modules.manager.courses.repository.CourseExamRepository;
import com.jeps.modules.manager.courses.repository.CourseRepository;
import com.jeps.modules.manager.courses.service.CourseService;
import com.jeps.modules.manager.lessons.repository.LessonRepository;
import com.jeps.modules.manager.lessons.service.LessonService;
import com.jeps.modules.notification.service.NotificationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import javax.sql.DataSource;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@ActiveProfiles("test")
@SpringJUnitConfig({CourseExamRemovalTest.Config.class, CacheConfig.class, CourseService.class,
        LessonService.class, CourseRepository.class, LessonRepository.class, CourseExamRepository.class})
class CourseExamRemovalTest {
    @Configuration
    @EnableTransactionManagement
    static class Config {
        @Bean DataSource dataSource() {
            return new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID()
                    + ";DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        }
        @Bean JdbcTemplate jdbc(DataSource db) { return new JdbcTemplate(db); }
        @Bean ExamService learnerExams(ExamRepository exams) {
            return new ExamServiceImpl(exams, null, null, null);
        }
        @Bean DataSourceTransactionManager transactions(DataSource db) { return new DataSourceTransactionManager(db); }
        @Bean ManagerExamService examService(ExamRepository exams) {
            return new ManagerExamService(exams, null, null, null, null, null);
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired CourseService service;
    @Autowired CourseRepository courses;
    @Autowired CourseExamRepository exams;
    @Autowired LessonRepository lessons;
    @Autowired LessonService lessonService;
    @Autowired ManagerExamService examService;
    @Autowired CacheManager caches;
    @MockBean NotificationService notifications;
    @MockBean ExamRepository examRepo;
    @MockBean com.jeps.modules.course.repository.CourseRepository learnerCourses;
    @Autowired ExamService learnerExams;

    @BeforeEach
    void setup() {
        jdbc.batchUpdate("DROP ALL OBJECTS",
                "CREATE TABLE courses(course_id BIGINT PRIMARY KEY, title VARCHAR, level VARCHAR, status VARCHAR)",
                "CREATE TABLE course_registrations(course_id BIGINT, user_id BIGINT, status VARCHAR)",
                "CREATE TABLE exams(exam_id BIGINT PRIMARY KEY, course_id BIGINT, exam_type VARCHAR, "
                        + "exam_title VARCHAR, status VARCHAR, jlpt_level VARCHAR)",
                "CREATE TABLE lessons(lesson_id BIGINT PRIMARY KEY, course_id BIGINT, exam_id BIGINT, "
                        + "title VARCHAR, skill_type VARCHAR, lesson_type VARCHAR, order_index INT, description VARCHAR, "
                        + "content VARCHAR, section_name VARCHAR, duration_minutes INT, is_free_preview BOOLEAN, "
                        + "status VARCHAR DEFAULT 'ACTIVE', updated_at TIMESTAMP)",
                "CREATE TABLE exam_questions(exam_id BIGINT)",
                "CREATE TABLE exam_results(exam_id BIGINT REFERENCES exams, score INT)",
                "INSERT INTO courses VALUES (10,'JLPT N5','N5','DRAFT'), (20,'JLPT N4','N4','DRAFT')",
                "INSERT INTO course_registrations VALUES (10,5,'ACTIVE'), (10,6,'COMPLETED'), "
                        + "(10,7,'CANCELLED'), (20,8,'ACTIVE')",
                "INSERT INTO exams VALUES (1,10,'MIDTERM','A','PUBLISHED','N5'), (2,NULL,'MIDTERM','B','DRAFT','N5'), "
                        + "(3,10,'FINAL','C','PUBLISHED','N5'), (4,NULL,'FINAL','D','PUBLISHED','N5')",
                "INSERT INTO lessons(lesson_id,course_id,exam_id,order_index,skill_type,section_name) VALUES "
                        + "(11,10,NULL,1,NULL,'A'), (12,10,1,2,'EXAM','Kiểm tra giữa kỳ'), "
                        + "(13,10,NULL,3,NULL,'B'), (14,10,3,4,'EXAM','Kiểm tra cuối kỳ'), (21,20,NULL,1,NULL,'C')",
                "INSERT INTO exam_results VALUES (1,95)");
        caches.getCacheNames().forEach(name -> caches.getCache(name).clear());
    }

    @ParameterizedTest
    @CsvSource({"MIDTERM,12,1", "MIDTERM,12,2", "FINAL,14,3", "FINAL,14,4"})
    void reusesOnlyTheSameExamLesson(String type, long lessonId, long replacement) {
        long original = type.equals("MIDTERM") ? 1L : 3L;
        service.removeExamFromCourse(10, type, false);
        assertThat(jdbc.queryForObject("SELECT status FROM lessons WHERE lesson_id = ?", String.class, lessonId))
                .isEqualTo("INACTIVE");
        assertThat(lessons.findById(lessonId)).isEmpty();
        assertThat(lessons.findIdsInOrder(10, "EXAM")).doesNotContain(lessonId);
        assertThat(lessons.findByCourse(10)).extracting(r -> r.order()).containsExactly(1, 2, 3);
        assertThat(service.findAvailableExams("N5", type)).extracting(CourseExamRepository.CourseExam::examId)
                .contains(original, replacement);
        service.assignExamToCourse(10, type, replacement, false);
        assertThat(lessons.findByCourse(10)).extracting(r -> r.id()).containsExactly(11L,12L,13L,14L);
        assertThat(lessons.findById(lessonId).orElseThrow().isVisible()).isTrue();
        assertThat(lessons.findExamLessons(10)).anyMatch(l -> l.lessonId() == lessonId && l.examId() == replacement);
        var paths = mock(AiSupplementaryPathRepository.class);
        var progress = new LessonProgressServiceImpl(paths, null, null, null, new ObjectMapper());
        var passed = AiSupplementaryPath.builder().courseId(10L)
                .lessonProgress("{\"lessons\":{\"" + lessonId + "\":{\"status\":\"COMPLETED\"}}}").build();
        when(paths.findFirstByUserIdAndCourseIdOrderByScheduledDateDescIdDesc(5L, 10L))
                .thenReturn(java.util.Optional.of(passed));
        var registration = CourseRegistration.builder().status("ACTIVE").progressPercent(0).build();
        var restored = Lesson.builder().examId(replacement).build();
        restored.setId(lessons.findExamLessons(10).stream().filter(l -> l.examId() == replacement)
                .findFirst().orElseThrow().lessonId());
        assertThat(progress.getCompletedLessonIds(5L, 10L, List.of(restored), registration)).containsExactly(lessonId);
        assertThat(progress.getCompletedLessonIds(6L, 10L, List.of(restored), registration)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT score FROM exam_results WHERE exam_id=1", Integer.class)).isEqualTo(95);
        verifyNoInteractions(notifications);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PUBLISHED", "PUBLIC", "ACTIVE"})
    void requiresConsentBeforeRemovingFromPublicCourse(String status) {
        jdbc.update("UPDATE courses SET status = ? WHERE course_id=10", status);
        assertThatThrownBy(() -> service.removeExamFromCourse(10,"MIDTERM", false)).isInstanceOf(IllegalArgumentException.class);
        assertThat(exams.findExamId(10,"MIDTERM")).contains(1L);
        assertThat(courses.findStatusById(10)).contains(status);
        verifyNoInteractions(notifications);
        service.removeExamFromCourse(10, "MIDTERM", true);
        verifyMaintenance();
    }

    private void verifyMaintenance() {
        assertThat(courses.findStatusById(10)).contains("DRAFT");
        for (long id : new long[]{5, 6}) {
            verify(notifications).createUserNotification(eq(id), anyString(), anyString(), eq("COURSE"),
                    anyString(), anyString(), eq("/courses/10"));
        }
        verifyNoMoreInteractions(notifications);
    }

    @ParameterizedTest
    @CsvSource({"PUBLISHED,true", "ACTIVE,true", "PUBLIC,true", "DRAFT,false", "ARCHIVED,false"})
    void recognizesAllPublicStatuses(String status, boolean changes) {
        jdbc.update("UPDATE courses SET status = ? WHERE course_id=10", status);
        assertThat(courses.draftIfPublished(10)).isEqualTo(changes);
        assertThat(courses.findStatusById(10)).contains(changes ? "DRAFT" : status);
    }

    @Test
    void hidingPublicExamNeedsConsent() {
        jdbc.update("UPDATE courses SET status='PUBLIC' WHERE course_id=10");
        assertThatThrownBy(() -> lessonService.changeStatus(12, LessonStatusEnum.INACTIVE, false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(lessons.findById(12).orElseThrow().isVisible()).isTrue();
        lessonService.changeStatus(12, LessonStatusEnum.INACTIVE, true);
        assertThat(lessons.findById(12).orElseThrow().isVisible()).isFalse();
        verifyMaintenance();
    }

    @Test
    void bulkDemotionListsBothCoursesAndRollsBackOnSaveFailure() {
        jdbc.update("UPDATE courses SET status='PUBLIC'");
        jdbc.update("UPDATE exams SET course_id=20, jlpt_level='N4' WHERE exam_id=4");
        var ids = List.of(1L, 4L);
        when(examRepo.findAllById(ids)).thenReturn(List.of(
                new Exam(1L, "A", "MIDTERM", "N5", 60, 10, null, "PUBLISHED", null, 10L),
                new Exam(4L, "D", "FINAL", "N4", 60, 10, null, "PUBLISHED", null, 20L)));
        assertThat(examService.maintenanceCourses(ids, "DRAFT"))
                .containsExactlyInAnyOrder("JLPT N5 (#10)", "JLPT N4 (#20)");
        when(examRepo.saveAll(any())).thenThrow(new IllegalStateException("save failed"));
        assertThatThrownBy(() -> examService.bulkUpdateStatus(ids, "DRAFT", true)).hasMessage("save failed");
        assertThat(courses.findStatusById(10)).contains("PUBLIC");
        assertThat(courses.findStatusById(20)).contains("PUBLIC");
    }

    @Test
    void bulkDemotionRequiresConsentBeforeAnyChange() {
        jdbc.update("UPDATE courses SET status='PUBLISHED' WHERE course_id=10");
        var batch = List.of(new Exam(1L,"A","MIDTERM","N5",60,10,null,"PUBLISHED",null,10L),
                new Exam(3L,"C","FINAL","N5",60,10,null,"PUBLISHED",null,10L));
        var ids = List.of(1L,3L);
        when(examRepo.findAllById(ids)).thenReturn(batch);
        assertThatThrownBy(() -> examService.bulkUpdateStatus(ids,"DRAFT", false)).isInstanceOf(IllegalArgumentException.class);
        assertThat(batch).extracting(Exam::getStatus).containsOnly("PUBLISHED");
        verify(examRepo, never()).saveAll(any());
        assertThat(examService.maintenanceCourses(ids, "DRAFT")).containsExactly("JLPT N5 (#10)");
        assertThat(examService.bulkUpdateStatus(ids, "DRAFT", true)).isEqualTo(2);
        verifyMaintenance();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void assignFromBothFormsRequiresConsentAndClearsCache(boolean edit) {
        service.removeExamFromCourse(10, "MIDTERM", false);
        jdbc.update("UPDATE courses SET status='ACTIVE' WHERE course_id=10");
        assertThatThrownBy(() -> assign(edit, false)).isInstanceOf(IllegalArgumentException.class);
        assertThat(service.hasExam(10, "MIDTERM")).isFalse();
        verifyNoInteractions(notifications);
        caches.getCacheNames().forEach(n -> caches.getCache(n).put("10_MIDTERM", List.of(1L)));
        assign(edit, true);
        assertThat(exams.findExamId(10,"MIDTERM")).contains(2L);
        caches.getCacheNames().forEach(n -> assertThat(caches.getCache(n).get("10_MIDTERM")).isNull());
        verifyMaintenance();
    }

    private void assign(boolean edit, boolean consent) {
        if (edit) service.updateCourse(10, "JLPT N5", "N5", 0.0, null, null, null, null, null, null, null, null, 2L, consent);
        else service.assignExamToCourse(10, "MIDTERM", 2L, consent);
    }

    @Test
    void failedAssignmentRollsBackMaintenance() {
        jdbc.update("UPDATE courses SET status='PUBLISHED' WHERE course_id=10");
        assertThatThrownBy(() -> service.assignExamToCourse(10, "MIDTERM", 2L, true))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(courses.findStatusById(10)).contains("PUBLISHED");
        assertThat(exams.findExamId(10,"MIDTERM")).contains(1L);
    }

    @Test
    void restoredMidtermDoesNotSplitChapterOrFollowFinal() {
        service.removeExamFromCourse(10,"MIDTERM",false);
        jdbc.update("UPDATE lessons SET section_name='A' WHERE lesson_id=13");
        service.assignExamToCourse(10,"MIDTERM",2L,true);
        assertThat(lessons.findByCourse(10)).extracting(r -> r.id()).containsExactly(11L,13L,12L,14L);
    }

    @Test
    void learnerReadsFreshExamAfterRemovalAndReplacement() {
        when(examRepo.findByCourseIdAndExamTypeIgnoreCase(10L, "MIDTERM")).thenAnswer(i ->
                jdbc.query("SELECT exam_id, exam_title, status FROM exams WHERE course_id=10 AND exam_type='MIDTERM'",
                        (rs, row) -> new Exam(rs.getLong(1), rs.getString(2), "MIDTERM", "N5",
                                60, 10, null, rs.getString(3), null, 10L)));
        for (int i = 0; i < 2; i++) {
            assertThat(learnerExams.getCourseExamsByType(10L, "MIDTERM")).extracting(Exam::getExamId).containsExactly(1L);
        }
        verify(examRepo).findByCourseIdAndExamTypeIgnoreCase(10L, "MIDTERM");
        service.removeExamFromCourse(10, "MIDTERM", false);
        assertThat(learnerExams.getCourseExamsByType(10L, "MIDTERM")).isEmpty();
        service.assignExamToCourse(10, "MIDTERM", 2L, false);
        assertThat(learnerExams.getCourseExamsByType(10L, "MIDTERM")).extracting(Exam::getExamId).containsExactly(2L);
    }

    @Test
    void activeLegacyExamIsNotAReservedRow() {
        jdbc.update("UPDATE lessons SET exam_id=NULL WHERE lesson_id=12");
        assertThat(lessons.findByCourse(10)).extracting(r -> r.id()).contains(12L);
        assertThat(lessons.findById(12)).isPresent();
        assertThat(service.findExamProblems(10)).isEmpty();
        assertThatThrownBy(() -> lessonService.delete(12)).hasMessageContaining("Gỡ đề");
        service.removeExamFromCourse(10, "MIDTERM", false);
        service.assignExamToCourse(10, "MIDTERM", 2L, false);
        assertThat(lessons.findExamLessons(10)).anyMatch(l -> l.lessonId() == 12 && l.examId() == 2);
    }

    @Test
    void hidingLegacyExamKeepsItLinkedUntilRemoval() {
        jdbc.update("UPDATE lessons SET exam_id=NULL WHERE lesson_id=12");
        lessonService.changeStatus(12, LessonStatusEnum.INACTIVE, false);
        assertThat(lessons.findById(12)).isPresent();
        assertThat(service.findExamProblems(10)).anyMatch(problem -> problem.contains("đang bị ẩn"));
        lessonService.changeStatus(12, LessonStatusEnum.ACTIVE, false);
        assertThat(service.findExamProblems(10)).isEmpty();
    }

    @Test
    void missingLessonBlocksPublicationUntilExplicitRemoval() {
        jdbc.update("DELETE FROM lessons WHERE lesson_id=12");
        assertThatThrownBy(() -> service.transitionCourseStatus(10, "PUBLISHED"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("A");
        service.removeExamFromCourse(10, "MIDTERM", false);
        service.transitionCourseStatus(10, "PUBLISHED");
        assertThat(courses.findStatusById(10)).contains("PUBLISHED");
    }

    @Test
    void releaseOrphanAndEvictExamCache() {
        jdbc.update("DELETE FROM lessons WHERE lesson_id=12");
        assertThat(service.hasExam(10,"MIDTERM")).isTrue();
        assertThatThrownBy(() -> service.assignExamToCourse(10,"MIDTERM",2L, false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(exams.findExamId(10,"MIDTERM")).contains(1L);
        var cache = caches.getCache("exams");
        cache.put("10_MIDTERM", List.of(1L));
        service.removeExamFromCourse(10,"MIDTERM", false);
        assertThat(cache.get("10_MIDTERM")).isNull();
        assertThat(service.hasExam(10,"MIDTERM")).isFalse();
        assertThat(service.findAvailableExams("N5","MIDTERM")).extracting(CourseExamRepository.CourseExam::examId)
                .containsExactly(1L,2L);
    }
}
