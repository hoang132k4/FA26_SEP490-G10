package com.jeps.unittest;

import com.jeps.common.constants.LessonStatusEnum;
import com.jeps.modules.manager.courses.dto.CourseOption;
import com.jeps.modules.manager.courses.repository.CourseExamRepository;
import com.jeps.modules.manager.courses.repository.CourseRepository;
import com.jeps.modules.manager.courses.service.CourseService;
import com.jeps.modules.manager.lessons.dto.LessonDtos.LessonInput;
import com.jeps.modules.manager.lessons.dto.LessonDtos.LessonRow;
import com.jeps.modules.manager.lessons.repository.LessonRepository;
import com.jeps.modules.manager.lessons.repository.LessonRepository.ExamLessonLink;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DataAccessResourceFailureException;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Report 5.1 – sheet ManagerCourseService (manager.courses.service.CourseService). */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@org.springframework.test.context.ActiveProfiles("test")
class ManagerCourseServiceTest {

    @Mock CourseRepository courses;
    @Mock LessonRepository lessons;
    @Mock CourseExamRepository courseExams;
    CourseService service;

    @BeforeEach
    void setUp() {
        service = new CourseService(courses);
        when(courses.findStatusById(1L)).thenReturn(Optional.of("DRAFT"));
        service.setLessonRepository(lessons);
        service.setCourseExamRepository(courseExams);
    }

    private static LessonRow row(long id, int order, LessonStatusEnum status) {
        return new LessonRow(id, 1L, order, "Bài " + id, null, null, "Chương", 20, false, status, "VOCABULARY");
    }

    private static CourseOption option(long id) {
        return new CourseOption(id, "Course " + id, "JEPS-N5-000" + id, "N5", "DRAFT", 0, null, null, null, 0.0, null, null, null, false);
    }

    /** Course 1: lesson, midterm, lesson, final; both exams PUBLISHED (valid for publishing). */
    private void validExamStructure() {
        when(lessons.findByCourse(1L)).thenReturn(List.of(row(11, 1, LessonStatusEnum.ACTIVE), row(12, 2, LessonStatusEnum.ACTIVE),
                row(13, 3, LessonStatusEnum.ACTIVE), row(14, 4, LessonStatusEnum.ACTIVE)));
        when(lessons.findExamLessons(1L)).thenReturn(List.of(new ExamLessonLink(12, 501L, "MIDTERM"), new ExamLessonLink(14, 502L, "FINAL")));
        when(courseExams.findLinkedExams(1L)).thenReturn(Map.of(
                501L, new CourseExamRepository.CourseExam(501, "MIDTERM", "Giữa kỳ", "PUBLISHED", 30),
                502L, new CourseExamRepository.CourseExam(502, "FINAL", "Cuối kỳ", "PUBLISHED", 40)));
    }

    @Test
    void createsBothExamLessonsWithFinalLast() {
        when(courses.insert(anyString(), anyString(), anyString(), anyString(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(10L);
        when(courseExams.assignExamToCourse(76L, 10L, "N5", "MIDTERM")).thenReturn(1);
        when(courseExams.assignExamToCourse(77L, 10L, "N5", "FINAL")).thenReturn(1);
        when(lessons.nextOrderIndex(10L)).thenReturn(1, 2);
        service.createCourse("Course", "N5", 0.0, null, null, null, null, null, null, null, 77L, 76L);
        verify(lessons).insertExamLesson(10L, CourseService.examLessonInput("MIDTERM", "N5"), 1, 76L);
        verify(lessons).insertExamLesson(10L, CourseService.examLessonInput("FINAL", "N5"), 2, 77L);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"DRAFT", "HIDDEN"})
    void publishingRejectsUnavailableLinkedExam(String reason) {
        when(courses.findStatusById(1L)).thenReturn(Optional.of("DRAFT"));
        when(courses.transitionStatus(1L, "PUBLISHED")).thenReturn(1);
        when(lessons.findByCourse(1L)).thenReturn(List.of(row(11, 1, LessonStatusEnum.ACTIVE),
                row(12, 2, reason.equals("HIDDEN") ? LessonStatusEnum.INACTIVE : LessonStatusEnum.ACTIVE)));
        when(lessons.findExamLessons(1L)).thenReturn(List.of(new ExamLessonLink(12, 501L, "MIDTERM")));
        when(courseExams.findLinkedExams(1L)).thenReturn(Map.of(501L,
                new CourseExamRepository.CourseExam(501, "MIDTERM", "N5 A",
                        reason.equals("DRAFT") ? "DRAFT" : "PUBLISHED", 30)));
        assertThatThrownBy(() -> service.transitionCourseStatus(1L, "PUBLISHED"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("N5 A");
        verify(courses, never()).transitionStatus(1L, "PUBLISHED");
    }

    @Test
    void publicCourseEditCannotAssignWithoutConsent() {
        when(courses.findStatusById(1L)).thenReturn(Optional.of("PUBLISHED"));
        when(courses.update(eq(1L), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(1);
        when(courseExams.assignExamToCourse(77L, 1L, "N5", "FINAL")).thenReturn(1);
        assertThatThrownBy(() -> service.updateCourse(1L, "Course", "N5", 0.0, null, null, null, null,
                null, null, null, 77L, null, false)).isInstanceOf(IllegalArgumentException.class);
        verify(courses, never()).update(eq(1L), any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void addingMidtermLaterKeepsExistingFinalLast() {
        when(courses.update(eq(1L), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(1);
        when(courseExams.assignExamToCourse(76L, 1L, "N5", "MIDTERM")).thenReturn(1);
        when(lessons.nextOrderIndex(1L)).thenReturn(4);
        when(lessons.findByCourse(1L)).thenReturn(List.of(row(9, 3, LessonStatusEnum.ACTIVE)));
        when(lessons.findExamLessons(1L)).thenReturn(List.of(new LessonRepository.ExamLessonLink(9L, 77L, "FINAL")));
        service.updateCourse(1L, "Course", "N5", 0.0, null, null, null, null, null, null, null, null, 76L, false);
        verify(lessons).updateOrder(9L, 4);
        verify(courses, never()).draftIfPublished(1L);
        verify(lessons).insertExamLesson(1L, CourseService.examLessonInput("MIDTERM", "N5"), 3, 76L);
    }

    @Test
    void noSelectionCreatesNoExamLesson() {
        service.createCourse("Course", "N5", 0.0, null, null, null, null, null, null, null, null, null);
        verify(lessons, never()).insertExamLesson(anyLong(), any(), anyInt(), anyLong());
    }

    @Test
    void unavailableExamRejectsUpdate() {
        when(courses.update(eq(1L), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(1);
        assertThatThrownBy(() -> service.updateCourse(1L, "Course", "N5", 0.0, null, null, null, null,
                null, null, null, 77L, null, false)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Đề cuối kỳ");
    }

    @Test
    @DisplayName("UTC_MCS_001 create course")
    void UTC_MCS_001() {
        when(courses.insert(anyString(), anyString(), anyString(), anyString(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(10L);
        when(courseExams.assignExamToCourse(77L, 10L, "N5", "FINAL")).thenReturn(1);
        when(lessons.nextOrderIndex(10L)).thenReturn(1);
        long id = service.createCourse("N5 Online Course", "N5", 500000.0, null, "Description", null, null, "Objectives", null, null, 77L, null);
        assertThat(id).isEqualTo(10L);
        verify(courses).insert(eq("N5 Online Course"), startsWith("TMP-"), eq("N5"), eq("DRAFT"), eq(500000.0), isNull(),
                eq("Description"), isNull(), isNull(), eq("Objectives"), isNull(), isNull());
        verify(courses).updateCode(10L, "JEPS-N5-0010");
        ArgumentCaptor<LessonInput> input = ArgumentCaptor.forClass(LessonInput.class);
        verify(lessons).insertExamLesson(eq(10L), input.capture(), eq(1), eq(77L));
        assertThat(input.getValue().title()).isEqualTo("Bài thi cuối kỳ");
        assertThat(input.getValue().sectionName()).isEqualTo(CourseService.FINAL_CHAPTER);
    }

    @Test
    @DisplayName("UTC_MCS_002 publish requires at least one active lesson")
    void UTC_MCS_002() {
        when(courses.findStatusById(1L)).thenReturn(Optional.of("DRAFT"));
        when(lessons.findByCourse(1L)).thenReturn(List.of(row(11, 1, LessonStatusEnum.INACTIVE)));
        assertThatThrownBy(() -> service.transitionCourseStatus(1L, "PUBLISHED"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Không thể xuất bản khóa học khi chưa có ít nhất 1 bài học đang hoạt động.");

        when(lessons.findByCourse(1L)).thenReturn(List.of(row(11, 1, LessonStatusEnum.ACTIVE)));
        when(courses.transitionStatus(1L, "PUBLISHED")).thenReturn(1);
        service.transitionCourseStatus(1L, "PUBLISHED");
        verify(courses).transitionStatus(1L, "PUBLISHED");
    }

    @Test
    @DisplayName("UTC_MCS_003 update course")
    void UTC_MCS_003() {
        when(courses.update(eq(1L), anyString(), anyString(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(1);
        service.updateCourse(1L, "N5 Course Updated", "N5", 600000.0, null, "d", null, null, "o", null, null, null, null, false);
        verify(courses).update(eq(1L), eq("N5 Course Updated"), eq("N5"), eq(600000.0), isNull(), eq("d"), isNull(), isNull(),
                eq("o"), isNull(), isNull());
    }

    @Test
    @DisplayName("UTC_MCS_004 update missing course")
    void UTC_MCS_004() {
        when(courses.update(eq(999999L), anyString(), anyString(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(0);
        assertThatThrownBy(() -> service.updateCourse(999999L, "N5 Course", "N5", 600000.0, null, "d", null, null, "o", null, null, null, null, false))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Không tìm thấy khóa học cần sửa.");
    }

    @Test
    @DisplayName("UTC_MCS_005 publish draft course")
    void UTC_MCS_005() {
        when(courses.findStatusById(1L)).thenReturn(Optional.of("DRAFT"));
        validExamStructure();
        when(courses.transitionStatus(1L, "PUBLISHED")).thenReturn(1);
        service.transitionCourseStatus(1L, "PUBLISHED");
        verify(courses).transitionStatus(1L, "PUBLISHED");
    }

    @Test
    @DisplayName("UTC_MCS_006 invalid status")
    void UTC_MCS_006() {
        assertThatThrownBy(() -> service.transitionCourseStatus(1L, "INVALID_STATUS"))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Vui lòng chọn trạng thái khóa học hợp lệ.");
    }

    @Test
    @DisplayName("UTC_MCS_007 code in use")
    void UTC_MCS_007() {
        when(courses.existsByCode("N5_ONLINE", 1L)).thenReturn(true);
        assertThat(service.isCodeInUse("N5_ONLINE", 1L)).isTrue();
    }

    @Test
    @DisplayName("UTC_MCS_008 find all courses")
    void UTC_MCS_008() {
        when(courses.findAll()).thenReturn(List.of(option(1), option(2), option(3)));
        assertThat(service.findCourses()).hasSize(3);
    }

    @Test
    @DisplayName("UTC_MCS_009 find course")
    void UTC_MCS_009() {
        when(courses.findById(1L)).thenReturn(Optional.of(option(1)));
        assertThat(service.findCourse(1L)).hasValueSatisfying(c -> assertThat(c.id()).isEqualTo(1L));
    }

    @Test
    @DisplayName("UTC_MCS_010 course missing")
    void UTC_MCS_010() {
        when(courses.findById(999999L)).thenReturn(Optional.empty());
        assertThat(service.findCourse(999999L)).isEmpty();
    }

    @Test
    @DisplayName("UTC_MCS_011 course details")
    void UTC_MCS_011() {
        Map<String, Object> details = Map.of("course_id", 1L, "title", "N5", "status", "DRAFT");
        when(courses.findDetailsById(1L)).thenReturn(Optional.of(details));
        assertThat(service.findCourseDetails(1L)).contains(details);
    }

    @Test
    @DisplayName("UTC_MCS_012 details missing")
    void UTC_MCS_012() {
        when(courses.findDetailsById(999999L)).thenReturn(Optional.empty());
        assertThat(service.findCourseDetails(999999L)).isEmpty();
    }

    @Test
    @DisplayName("UTC_MCS_013 title in use")
    void UTC_MCS_013() {
        when(courses.existsByTitle("N5 Course", 1L)).thenReturn(true);
        assertThat(service.isTitleInUse("N5 Course", 1L)).isTrue();
    }

    @Test
    void availableExamsAreFilteredAndCannotBeClaimedTwice() {
        var db = new org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder()
                .generateUniqueName(true).setType(org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType.H2)
                .build();
        try {
            var jdbc = new org.springframework.jdbc.core.JdbcTemplate(db);
            jdbc.execute("CREATE TABLE exams (exam_id BIGINT PRIMARY KEY, exam_title VARCHAR, exam_type VARCHAR, "
                    + "jlpt_level VARCHAR, status VARCHAR, course_id BIGINT)");
            jdbc.execute("CREATE TABLE exam_questions (exam_id BIGINT)");
            jdbc.execute("""
                    INSERT INTO exams VALUES
                    (1, 'A', 'FINAL', 'N5', 'PUBLISHED', NULL),
                    (2, 'B', 'FINAL', 'N5', 'DRAFT', NULL),
                    (3, 'C', 'FINAL', 'N3', 'PUBLISHED', NULL),
                    (4, 'D', 'MIDTERM', 'N5', 'PUBLISHED', NULL),
                    (5, 'E', 'FINAL', 'N5', 'PUBLISHED', 20)
                    """);
            var repo = new CourseExamRepository(jdbc);
            assertThat(repo.findAvailableExams("N5", "FINAL"))
                    .extracting(CourseExamRepository.CourseExam::examId).containsExactly(1L, 2L);
            assertThat(repo.assignExamToCourse(2, 12, "N5", "FINAL")).isOne();
            assertThat(repo.assignExamToCourse(1, 12, "N5", "FINAL")).isZero();
            assertThat(repo.assignExamToCourse(3, 10, "N5", "FINAL")).isZero();
            assertThat(repo.assignExamToCourse(4, 10, "N5", "FINAL")).isZero();
            assertThat(repo.assignExamToCourse(1, 10, "N5", "FINAL")).isOne();
            assertThat(repo.assignExamToCourse(1, 11, "N5", "FINAL")).isZero();
            assertThat(repo.findAvailableExams("N5", "FINAL")).isEmpty();
        } finally {
            db.shutdown();
        }
    }
}
