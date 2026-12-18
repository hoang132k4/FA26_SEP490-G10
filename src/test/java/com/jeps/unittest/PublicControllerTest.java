package com.jeps.unittest;

import com.jeps.common.util.CurrentUserSession;
import com.jeps.modules.aisupplementary.service.LessonProgressService;
import com.jeps.modules.course.controller.PublicCourseController;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.CourseRegistration;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.course.repository.CourseRegistrationRepository;
import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.course.service.CoursePriceCalculator;
import com.jeps.modules.course.service.CourseService;
import com.jeps.modules.course.service.PublicCatalogService;
import com.jeps.modules.exam.dto.ExamPrerequisiteResult;
import com.jeps.modules.exam.entity.Exam;
import com.jeps.modules.exam.service.ExamService;
import com.jeps.modules.manager.lessons.service.LessonService;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import com.jeps.unittest.support.Fx;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.security.Principal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Report 5.1 – sheet PublicController (PublicCourseController, direct calls). */
@ExtendWith(MockitoExtension.class)
@org.springframework.test.context.ActiveProfiles("test")
@MockitoSettings(strictness = Strictness.LENIENT)
class PublicControllerTest {

    @Mock PublicCatalogService catalog;
    @Mock CourseService courseService;
    @Mock CourseRegistrationRepository registrations;
    @Mock LessonRepository lessons;
    @Mock UserRepository users;
    @Mock CurrentUserSession currentUserSession;
    @Mock CoursePriceCalculator price;
    @Mock ExamService exams;
    @Mock LessonService managerLessonService;
    @Mock LessonProgressService progress;

    PublicCourseController controller;
    final ExtendedModelMap model = new ExtendedModelMap();
    final MockHttpSession session = new MockHttpSession();
    final User learner = Fx.user(10, "learner@jeps.vn");
    final Principal principal = Fx.principal("learner@jeps.vn");

    @BeforeEach
    void setUp() {
        controller = new PublicCourseController(catalog, courseService, registrations, lessons, users, currentUserSession, price, exams);
        ReflectionTestUtils.setField(controller, "managerLessonService", managerLessonService);
        ReflectionTestUtils.setField(controller, "lessonProgressService", progress);
        when(users.findByEmailIgnoreCase("learner@jeps.vn")).thenReturn(Optional.of(learner));
        when(managerLessonService.findLessonKindIds(any()))
                .thenReturn(new com.jeps.modules.manager.lessons.repository.LessonRepository.LessonKindIds(Set.of(), Set.of()));
        when(courseService.groupLessonsBySection(any())).thenAnswer(i -> {
            Map<String, List<Lesson>> m = new LinkedHashMap<>();
            m.put("Chương 1", i.getArgument(0));
            return m;
        });
        when(price.calculateFinalPrice(any(Course.class))).thenReturn(new BigDecimal("399000"));
    }

    private static List<Lesson> lessonsOf(Course c, int n) {
        List<Lesson> list = new ArrayList<>();
        for (int i = 1; i <= n; i++) {
            Lesson l = Fx.lesson(c.getId() * 10 + i, "Bài " + i);
            l.setOrderIndex(i);
            l.setCourse(c);
            list.add(l);
        }
        return list;
    }

    @Test
    void onlyEnrolledLearnersSeeDraftMaintenancePage() {
        Course draft = Fx.course(100, "N4", "N4", "DRAFT");
        when(registrations.findByUserIdAndCourseId(10L, 100L))
                .thenReturn(Optional.of(reg(draft, "ACTIVE", 20)))
                .thenReturn(Optional.of(reg(draft, "CANCELLED", 20)));
        assertThat(controller.courseDetail(100L, principal, session, model))
                .isEqualTo("pages/learning/course-maintenance");
        assertThatThrownBy(() -> controller.courseDetail(100L, principal, session, model))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
    }

    private CourseRegistration reg(Course c, String status, Integer pct) {
        CourseRegistration r = Fx.registration(learner, c, status);
        r.setProgressPercent(pct);
        return r;
    }

    private static Exam exam(long id) {
        return new Exam(id, "Exam " + id, "JLPT_MOCK", "N4", 105, 0, 90, "PUBLISHED", null);
    }

    private static ExamPrerequisiteResult prereq(boolean unlocked) {
        return ExamPrerequisiteResult.builder().unlocked(unlocked).message(unlocked ? "ok" : "locked").build();
    }

    // ---------- model attributes ----------

    @Test
    @DisplayName("UTC_PUBC_001 role LEARNER")
    void UTC_PUBC_001() {
        session.setAttribute("role", "LEARNER");
        assertThat(controller.currentRole(session)).isEqualTo("LEARNER");
    }

    @Test
    @DisplayName("UTC_PUBC_002 role not a string")
    void UTC_PUBC_002() {
        session.setAttribute("role", 1);
        assertThat(controller.currentRole(session)).isEqualTo("GUEST");
    }

    @Test
    @DisplayName("UTC_PUBC_003 authenticated")
    void UTC_PUBC_003() {
        when(currentUserSession.isAuthenticated(session)).thenReturn(true);
        assertThat(controller.isAuthenticated(session)).isTrue();
    }

    // ---------- home ----------

    @Test
    @DisplayName("UTC_PUBC_004 home guest")
    void UTC_PUBC_004() {
        List<Course> featured = List.of(Fx.course(1, "N5", "N5", "PUBLISHED"));
        when(catalog.getFeaturedCourses()).thenReturn(featured);
        assertThat(controller.home(null, session, model, null)).isEqualTo("pages/public/public-home");
        assertThat(model.get("featuredCourses")).isEqualTo(featured);
        assertThat(model.get("activeMenu")).isEqualTo("home");
        assertThat(model).doesNotContainKeys("learner", "enrolledCourseIds");
        verify(registrations, never()).findByUserIdWithCourse(anyLong());
    }

    @Test
    @DisplayName("UTC_PUBC_005 home only pending")
    void UTC_PUBC_005() {
        Course c = Fx.course(100, "N4", "N4", "PUBLISHED");
        when(registrations.findByUserIdWithCourse(10L)).thenReturn(List.of(reg(c, "PENDING_PAYMENT", 0)));
        controller.home(principal, session, model, null);
        assertThat(model.get("registeredCourseCount")).isEqualTo(0);
        assertThat(model.get("activeRegistration")).isNull();
        assertThat(model.get("activeCourse")).isNull();
        assertThat(model.get("nextLesson")).isNull();
        assertThat(model.get("totalLessons")).isEqualTo(0);
        assertThat((Set<?>) model.get("enrolledCourseIds")).isEmpty();
        verify(courseService, never()).getCourseLessons(anyLong());
    }

    @Test
    @DisplayName("UTC_PUBC_006 about")
    void UTC_PUBC_006() {
        List<Course> featured = List.of(Fx.course(1, "N5", "N5", "PUBLISHED"));
        when(catalog.getFeaturedCourses()).thenReturn(featured);
        assertThat(controller.about(model)).isEqualTo("pages/public/public-about");
        assertThat(model.get("featuredCourses")).isEqualTo(featured);
        assertThat(model.get("activeMenu")).isEqualTo("about");
    }

    // ---------- course list ----------

    @Test
    @DisplayName("UTC_PUBC_007 course list normalized filters")
    void UTC_PUBC_007() {
        when(catalog.findCourses("N4", "kanji")).thenReturn(List.of(Fx.course(1, "Kanji N4", "N4", "PUBLISHED"),
                Fx.course(2, "Kanji N4 B", "N4", "PUBLISHED")));
        assertThat(controller.courseList(" n4 ", " kanji ", null, session, model)).isEqualTo("pages/public/public-courses");
        verify(catalog).findCourses("N4", "kanji");
        assertThat(model.get("selectedLevel")).isEqualTo("N4");
        assertThat(model.get("searchQuery")).isEqualTo("kanji");
        assertThat(model.get("courseCount")).isEqualTo(2);
        assertThat((Set<?>) model.get("enrolledCourseIds")).isEmpty();
        assertThat(model.get("activeMenu")).isEqualTo("courses");
        assertThat(model).doesNotContainKey("learner");
    }

    // ---------- course detail ----------

    @Test
    @DisplayName("UTC_PUBC_008 course not found")
    void UTC_PUBC_008() {
        when(catalog.findCourse(404L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> controller.courseDetail(404L, null, session, model))
                .isInstanceOfSatisfying(ResponseStatusException.class, e -> {
                    assertThat(e.getStatusCode().value()).isEqualTo(404);
                    assertThat(e.getReason()).isEqualTo("Không tìm thấy khóa học");
                });
    }

    @Test
    @DisplayName("UTC_PUBC_009 course detail guest")
    void UTC_PUBC_009() {
        Course c = Fx.course(100, "N4", "N4", "PUBLISHED");
        List<Course> related = List.of(Fx.course(101, "N4 B", "N4", "PUBLISHED"));
        when(catalog.findCourse(100L)).thenReturn(Optional.of(c));
        when(courseService.getCourseLessons(100L)).thenReturn(lessonsOf(c, 2));
        when(courseService.getOtherCourses(100L, "N4", 3)).thenReturn(related);
        assertThat(controller.courseDetail(100L, null, session, model)).isEqualTo("pages/learning/course-detail");
        assertThat(model.get("finalCoursePrice")).isEqualTo(new BigDecimal("399000"));
        assertThat(model.get("isFreeCourse")).isEqualTo(false);
        assertThat(model).containsKeys("lessons", "groupedLessons");
        assertThat(model.get("lessonCount")).isEqualTo(2);
        assertThat(model.get("relatedCourses")).isEqualTo(related);
        assertThat(model.get("isEnrolled")).isEqualTo(false);
        assertThat(model.get("registration")).isNull();
        assertThat(model.get("midtermExam")).isNull();
        assertThat(model.get("finalExam")).isNull();
        assertThat(model.get("activeMenu")).isEqualTo("courses");
        verify(exams, never()).checkExamPrerequisites(any(), any());
    }

    // ---------- mock exams ----------

    @Test
    @DisplayName("UTC_PUBC_010 mock exam list")
    void UTC_PUBC_010() {
        List<Exam> list = List.of(exam(1));
        when(catalog.getJlptMockExams("ALL")).thenReturn(list);
        assertThat(controller.mockExamIntro(null, 1, model)).isEqualTo("pages/public/public-JLPT-mock-exam");
        assertThat(model.get("mockExams")).isEqualTo(list);
        assertThat(model.get("activeMenu")).isEqualTo("mock-exam");
    }

    @Test
    @DisplayName("UTC_PUBC_011 mock exam detail")
    void UTC_PUBC_011() {
        Exam e = exam(1);
        when(catalog.findJlptMockExam(1L)).thenReturn(Optional.of(e));
        assertThat(controller.mockExamDetails(1L, model)).isEqualTo("pages/public/public-JLPT-mock-exam");
        assertThat(model.get("exam")).isEqualTo(e);
    }

    @Test
    @DisplayName("UTC_PUBC_012 mock exam not found")
    void UTC_PUBC_012() {
        when(catalog.findJlptMockExam(404L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> controller.mockExamDetails(404L, model))
                .isInstanceOfSatisfying(ResponseStatusException.class, e -> {
                    assertThat(e.getStatusCode().value()).isEqualTo(404);
                    assertThat(e.getReason()).isEqualTo("Không tìm thấy đề thi thử JLPT");
                });
    }
}
