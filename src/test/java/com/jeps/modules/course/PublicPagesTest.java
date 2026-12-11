package com.jeps.modules.course;

import com.jeps.common.util.CurrentUserSession;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.CourseRegistration;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.course.controller.PublicCourseController;
import com.jeps.modules.course.repository.CourseRegistrationRepository;
import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.course.service.CoursePriceCalculator;
import com.jeps.modules.course.service.CourseService;
import com.jeps.modules.course.service.PublicCatalogService;
import com.jeps.modules.exam.dto.ExamPrerequisiteResult;
import com.jeps.modules.exam.entity.Exam;
import com.jeps.modules.exam.service.ExamService;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(MockitoExtension.class)
class PublicPagesTest {

    @Mock
    private PublicCatalogService catalogService;
    @Mock
    private CourseService courseService;
    @Mock
    private CourseRegistrationRepository courseRegistrationRepository;
    @Mock
    private LessonRepository lessonRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private CurrentUserSession currentUserSession;
    @Mock
    private CoursePriceCalculator priceCalculator;
    @Mock
    private ExamService examService;

    private PublicCourseController controller;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        controller = new PublicCourseController(
                catalogService,
                courseService,
                courseRegistrationRepository,
                lessonRepository,
                userRepository,
                currentUserSession,
                priceCalculator,
                examService);
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    void courseListForGuestNormalizesFiltersAndReturnsPublicCatalogModel() throws Exception {
        Course course = course(11L, "JLPT N4 Grammar", "N4", "PUBLISHED");
        when(catalogService.findCourses("N4", "grammar")).thenReturn(List.of(course));

        mockMvc.perform(get("/courses")
                        .param("level", " n4 ")
                        .param("q", " grammar "))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/public/public-courses"))
                .andExpect(model().attribute("courses", List.of(course)))
                .andExpect(model().attribute("selectedLevel", "N4"))
                .andExpect(model().attribute("searchQuery", "grammar"))
                .andExpect(model().attribute("courseCount", 1))
                .andExpect(model().attribute("enrolledCourseIds", java.util.Set.of()))
                .andExpect(model().attributeDoesNotExist("learner", "registeredCourseCount"));

        verify(catalogService).populateRegisteredLearnerCounts(List.of(course));
        verify(courseRegistrationRepository, never()).findByUserIdWithCourse(anyLong());
    }

    @Test
    void courseListForLearnerIncludesOnlyAccessEligibleEnrollments() throws Exception {
        User learner = learner(7L);
        Course activeCourse = course(21L, "Active course", "N4", "PUBLISHED");
        Course completedCourse = course(22L, "Completed course", "N5", "ACTIVE");
        Course pendingCourse = course(23L, "Pending course", "N3", "PUBLIC");
        MockHttpSession session = sessionWith(learner);
        when(catalogService.findCourses("", "")).thenReturn(List.of(activeCourse, completedCourse, pendingCourse));
        when(courseRegistrationRepository.findByUserIdWithCourse(7L)).thenReturn(List.of(
                registration(learner, activeCourse, CourseRegistration.STATUS_ACTIVE),
                registration(learner, completedCourse, CourseRegistration.STATUS_COMPLETED),
                registration(learner, pendingCourse, CourseRegistration.STATUS_PENDING_PAYMENT)));
        when(currentUserSession.isAuthenticated(session)).thenReturn(true);

        mockMvc.perform(get("/courses").session(session))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/public/public-courses"))
                .andExpect(model().attribute("currentRole", "LEARNER"))
                .andExpect(model().attribute("isAuthenticated", true))
                .andExpect(model().attribute("learner", learner))
                .andExpect(model().attribute("registeredCourseCount", 2))
                .andExpect(model().attribute("enrolledCourseIds", java.util.Set.of(21L, 22L)))
                .andExpect(model().attribute("courseCount", 3));
    }

    @Test
    void homeForGuestShowsFeaturedCoursesWithoutLearnerDashboard() throws Exception {
        List<Course> featuredCourses = List.of(course(31L, "Featured", "N5", "PUBLISHED"));
        when(catalogService.getFeaturedCourses()).thenReturn(featuredCourses);

        mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/public/public-home"))
                .andExpect(model().attribute("featuredCourses", featuredCourses))
                .andExpect(model().attributeDoesNotExist("learner", "registrations", "activeCourse"));
    }

    @Test
    void homeForLearnerShowsEligibleRegistrationAndProgress() throws Exception {
        User learner = learner(8L);
        Course activeCourse = course(41L, "Active course", "N4", "PUBLISHED");
        CourseRegistration activeRegistration = registration(
                learner, activeCourse, CourseRegistration.STATUS_ACTIVE);
        List<Lesson> lessons = List.of(
                Lesson.builder().title("Lesson 1").orderIndex(1).build(),
                Lesson.builder().title("Lesson 2").orderIndex(2).build());
        when(catalogService.getFeaturedCourses()).thenReturn(List.of());
        when(courseRegistrationRepository.findByUserIdWithCourse(8L)).thenReturn(List.of(
                activeRegistration,
                registration(learner, course(42L, "Pending course", "N3", "PUBLISHED"),
                        CourseRegistration.STATUS_PENDING_PAYMENT)));
        when(lessonRepository.findByCourseIdOrderByOrderIndexAsc(41L)).thenReturn(lessons);
        activeRegistration.setProgressPercent(50);
        MockHttpSession session = sessionWith(learner);
        when(currentUserSession.isAuthenticated(session)).thenReturn(true);

        mockMvc.perform(get("/").session(session))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/public/public-home"))
                .andExpect(model().attribute("currentRole", "LEARNER"))
                .andExpect(model().attribute("isAuthenticated", true))
                .andExpect(model().attribute("learner", learner))
                .andExpect(model().attribute("registrations", List.of(activeRegistration)))
                .andExpect(model().attribute("registeredCourseCount", 1))
                .andExpect(model().attribute("activeRegistration", activeRegistration))
                .andExpect(model().attribute("activeCourse", activeCourse))
                .andExpect(model().attribute("nextLesson", lessons.get(1)))
                .andExpect(model().attribute("completedLessons", 1))
                .andExpect(model().attribute("totalLessons", 2))
                .andExpect(model().attribute("enrolledCourseIds", java.util.Set.of(41L)));
    }

    @Test
    void currentRole_returnsStringSessionRole() {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("role", "LEARNER");

        assertThat(controller.currentRole(session)).isEqualTo("LEARNER");
    }

    @Test
    void currentRole_withoutRoleDefaultsToGuest() {
        assertThat(controller.currentRole(new MockHttpSession())).isEqualTo("GUEST");
    }

    @Test
    void currentRole_nonStringRoleDefaultsToGuest() {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("role", 1);

        assertThat(controller.currentRole(session)).isEqualTo("GUEST");
    }

    @Test
    void isAuthenticatedDelegatesToCurrentUserSession() {
        MockHttpSession session = new MockHttpSession();
        when(currentUserSession.isAuthenticated(session)).thenReturn(true);

        assertThat(controller.isAuthenticated(session)).isTrue();
        verify(currentUserSession).isAuthenticated(session);
    }

    @Test
    void homeIgnoresPendingPaymentRegistrations() throws Exception {
        User learner = learner(9L);
        MockHttpSession session = sessionWith(learner);
        when(catalogService.getFeaturedCourses()).thenReturn(List.of());
        when(courseRegistrationRepository.findByUserIdWithCourse(9L)).thenReturn(List.of(
                registration(learner, course(91L, "Pending", "N4", "PUBLISHED"),
                        CourseRegistration.STATUS_PENDING_PAYMENT)));
        when(currentUserSession.isAuthenticated(session)).thenReturn(true);

        mockMvc.perform(get("/").session(session))
                .andExpect(status().isOk())
                .andExpect(model().attribute("registeredCourseCount", 0))
                .andExpect(model().attribute("registrations", List.of()))
                .andExpect(model().attribute("activeRegistration", (Object) null))
                .andExpect(model().attribute("activeCourse", (Object) null))
                .andExpect(model().attribute("nextLesson", (Object) null))
                .andExpect(model().attribute("totalLessons", 0))
                .andExpect(model().attribute("enrolledCourseIds", Set.of()));

        verify(lessonRepository, never()).findByCourseIdOrderByOrderIndexAsc(anyLong());
    }

    @Test
    void homePrefersActiveRegistrationOverEarlierCompletedRegistration() throws Exception {
        User learner = learner(10L);
        Course completed = course(101L, "Completed", "N5", "PUBLISHED");
        Course active = course(102L, "Active", "N4", "PUBLISHED");
        MockHttpSession session = sessionWith(learner);
        when(catalogService.getFeaturedCourses()).thenReturn(List.of());
        when(courseRegistrationRepository.findByUserIdWithCourse(10L)).thenReturn(List.of(
                registration(learner, completed, CourseRegistration.STATUS_COMPLETED),
                registration(learner, active, CourseRegistration.STATUS_ACTIVE)));
        when(lessonRepository.findByCourseIdOrderByOrderIndexAsc(102L)).thenReturn(List.of());
        when(currentUserSession.isAuthenticated(session)).thenReturn(true);

        mockMvc.perform(get("/").session(session))
                .andExpect(status().isOk())
                .andExpect(model().attribute("registeredCourseCount", 2))
                .andExpect(model().attribute("activeCourse", active))
                .andExpect(model().attribute("enrolledCourseIds", Set.of(101L, 102L)));
    }

    @Test
    void homeCapsNextLessonAtLastLessonForFullyCompletedCourse() throws Exception {
        User learner = learner(11L);
        Course course = course(111L, "Completed", "N4", "PUBLISHED");
        CourseRegistration registration = registration(learner, course, CourseRegistration.STATUS_COMPLETED);
        registration.setProgressPercent(100);
        List<Lesson> lessons = List.of(
                Lesson.builder().title("Lesson 1").orderIndex(1).build(),
                Lesson.builder().title("Lesson 2").orderIndex(2).build());
        MockHttpSession session = sessionWith(learner);
        when(catalogService.getFeaturedCourses()).thenReturn(List.of());
        when(courseRegistrationRepository.findByUserIdWithCourse(11L)).thenReturn(List.of(registration));
        when(lessonRepository.findByCourseIdOrderByOrderIndexAsc(111L)).thenReturn(lessons);
        when(currentUserSession.isAuthenticated(session)).thenReturn(true);

        mockMvc.perform(get("/").session(session))
                .andExpect(status().isOk())
                .andExpect(model().attribute("completedLessons", 2))
                .andExpect(model().attribute("nextLesson", lessons.get(1)));
    }

    @Test
    void homeNullProgressStartsAtFirstLesson() throws Exception {
        User learner = learner(12L);
        Course course = course(121L, "Active", "N4", "PUBLISHED");
        List<Lesson> lessons = List.of(
                Lesson.builder().title("Lesson 1").orderIndex(1).build(),
                Lesson.builder().title("Lesson 2").orderIndex(2).build());
        MockHttpSession session = sessionWith(learner);
        when(catalogService.getFeaturedCourses()).thenReturn(List.of());
        when(courseRegistrationRepository.findByUserIdWithCourse(12L)).thenReturn(List.of(
                registration(learner, course, CourseRegistration.STATUS_ACTIVE)));
        when(lessonRepository.findByCourseIdOrderByOrderIndexAsc(121L)).thenReturn(lessons);
        when(currentUserSession.isAuthenticated(session)).thenReturn(true);

        mockMvc.perform(get("/").session(session))
                .andExpect(status().isOk())
                .andExpect(model().attribute("completedLessons", 0))
                .andExpect(model().attribute("nextLesson", lessons.get(0)));
    }

    @Test
    void homeActiveCourseWithoutLessonsHasNoNextLesson() throws Exception {
        User learner = learner(13L);
        Course course = course(131L, "Active", "N4", "PUBLISHED");
        MockHttpSession session = sessionWith(learner);
        when(catalogService.getFeaturedCourses()).thenReturn(List.of());
        when(courseRegistrationRepository.findByUserIdWithCourse(13L)).thenReturn(List.of(
                registration(learner, course, CourseRegistration.STATUS_ACTIVE)));
        when(lessonRepository.findByCourseIdOrderByOrderIndexAsc(131L)).thenReturn(List.of());
        when(currentUserSession.isAuthenticated(session)).thenReturn(true);

        mockMvc.perform(get("/").session(session))
                .andExpect(status().isOk())
                .andExpect(model().attribute("totalLessons", 0))
                .andExpect(model().attribute("completedLessons", 0))
                .andExpect(model().attribute("nextLesson", (Object) null));
    }

    @Test
    void aboutShowsFeaturedCourses() throws Exception {
        List<Course> featured = List.of(course(141L, "Featured", "N5", "PUBLISHED"));
        when(catalogService.getFeaturedCourses()).thenReturn(featured);

        mockMvc.perform(get("/about"))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/public/public-about"))
                .andExpect(model().attribute("featuredCourses", featured))
                .andExpect(model().attribute("activeMenu", "about"));
    }

    @Test
    void courseListNullFiltersUseEmptyStrings() throws Exception {
        when(catalogService.findCourses("", "")).thenReturn(List.of());

        mockMvc.perform(get("/courses"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("selectedLevel", ""))
                .andExpect(model().attribute("searchQuery", ""))
                .andExpect(model().attribute("courseCount", 0));

        verify(catalogService).findCourses("", "");
    }

    @Test
    void courseDetailUnknownCourseReturnsNotFound() throws Exception {
        when(catalogService.findCourse(404L)).thenReturn(Optional.empty());

        mockMvc.perform(get("/courses/404"))
                .andExpect(status().isNotFound());

        verifyNoInteractions(priceCalculator, courseService);
    }

    @Test
    void courseDetailGuestShowsPriceLessonsAndRelatedCourses() throws Exception {
        Course course = course(150L, "N4 course", "N4", "PUBLISHED");
        Course related = course(151L, "Related N4", "N4", "PUBLISHED");
        List<Lesson> lessons = List.of(Lesson.builder().title("Grammar").sectionName("Chapter 1").build());
        stubCourseDetail(course, lessons, new java.math.BigDecimal("399000"));
        when(courseService.getOtherCourses(150L, "N4", 3)).thenReturn(List.of(related));
        when(courseService.groupLessonsBySection(lessons)).thenReturn(Map.of("Chapter 1", lessons));

        mockMvc.perform(get("/courses/150"))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/learning/course-detail"))
                .andExpect(model().attribute("finalCoursePrice", new java.math.BigDecimal("399000")))
                .andExpect(model().attribute("isFreeCourse", false))
                .andExpect(model().attribute("lessonCount", 1))
                .andExpect(model().attribute("lessons", lessons))
                .andExpect(model().attribute("groupedLessons", Map.of("Chapter 1", lessons)))
                .andExpect(model().attribute("relatedCourses", List.of(related)))
                .andExpect(model().attribute("isEnrolled", false))
                .andExpect(model().attribute("registration", (Object) null));

        verify(courseRegistrationRepository, never()).existsEligibleByUserIdAndCourseId(anyLong(), anyLong());
    }

    @Test
    void courseDetailFreeCourseIsMarkedFree() throws Exception {
        Course course = course(160L, "Free course", "N5", "PUBLISHED");
        course.setPrice(0.0);
        stubCourseDetail(course, List.of(), java.math.BigDecimal.ZERO);
        when(courseService.getOtherCourses(160L, "N5", 3)).thenReturn(List.of());
        when(courseService.groupLessonsBySection(List.of())).thenReturn(Map.of());

        mockMvc.perform(get("/courses/160"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("isFreeCourse", true))
                .andExpect(model().attribute("finalCoursePrice", java.math.BigDecimal.ZERO))
                .andExpect(model().attribute("lessonCount", 0));
    }

    @Test
    void courseDetailEnrolledLearnerGetsRegistrationAndExamPrerequisites() throws Exception {
        User learner = learner(17L);
        Course course = course(170L, "Enrolled course", "N4", "PUBLISHED");
        CourseRegistration registration = registration(learner, course, CourseRegistration.STATUS_ACTIVE);
        Lesson examLesson = Lesson.builder().title("Exam lesson").lessonType("EXAM").examId(30L).build();
        List<Lesson> lessons = List.of(examLesson);
        stubCourseDetail(course, lessons, new java.math.BigDecimal("399000"));
        when(courseService.getOtherCourses(170L, "N4", 3)).thenReturn(List.of());
        when(courseService.groupLessonsBySection(lessons)).thenReturn(Map.of("Exams", lessons));
        when(courseRegistrationRepository.existsEligibleByUserIdAndCourseId(17L, 170L)).thenReturn(true);
        when(courseRegistrationRepository.findByUserIdAndCourseId(17L, 170L))
                .thenReturn(Optional.of(registration));
        Exam midterm = new Exam(10L, "Midterm", "MIDTERM", "N4", 60, 10, 6, "PUBLISHED", null);
        Exam finalExam = new Exam(20L, "Final", "FINAL", "N4", 60, 10, 6, "PUBLISHED", null);
        when(examService.getCourseExamsByType(170L, "MIDTERM")).thenReturn(List.of(midterm));
        when(examService.getCourseExamsByType(170L, "FINAL")).thenReturn(List.of(finalExam));
        when(examService.checkExamPrerequisites(30L, 17L))
                .thenReturn(ExamPrerequisiteResult.builder().unlocked(true).build());
        when(examService.checkExamPrerequisites(10L, 17L))
                .thenReturn(ExamPrerequisiteResult.builder().unlocked(true).build());
        when(examService.checkExamPrerequisites(20L, 17L))
                .thenReturn(ExamPrerequisiteResult.builder().unlocked(false).build());
        MockHttpSession session = sessionWith(learner);
        when(currentUserSession.isAuthenticated(session)).thenReturn(true);

        mockMvc.perform(get("/courses/170").session(session))
                .andExpect(status().isOk())
                .andExpect(model().attribute("isEnrolled", true))
                .andExpect(model().attribute("registration", registration))
                .andExpect(model().attribute("learner", learner))
                .andExpect(model().attribute("currentUser", learner))
                .andExpect(model().attribute("unlockedExamIds", Set.of(30L, 10L)))
                .andExpect(model().attributeExists("examPrereqMap"));
    }

    @Test
    void courseDetailLearnerWithoutEnrollmentHasNoRegistration() throws Exception {
        User learner = learner(18L);
        Course course = course(180L, "Not enrolled", "N4", "PUBLISHED");
        stubCourseDetail(course, List.of(), new java.math.BigDecimal("450000"));
        when(courseService.getOtherCourses(180L, "N4", 3)).thenReturn(List.of());
        when(courseService.groupLessonsBySection(List.of())).thenReturn(Map.of());
        when(courseRegistrationRepository.existsEligibleByUserIdAndCourseId(18L, 180L)).thenReturn(false);
        when(courseRegistrationRepository.findByUserIdAndCourseId(18L, 180L)).thenReturn(Optional.empty());
        MockHttpSession session = sessionWith(learner);
        when(currentUserSession.isAuthenticated(session)).thenReturn(true);

        mockMvc.perform(get("/courses/180").session(session))
                .andExpect(status().isOk())
                .andExpect(model().attribute("isEnrolled", false))
                .andExpect(model().attribute("registration", (Object) null))
                .andExpect(model().attribute("learner", learner));
    }

    @Test
    void mockExamIntroListsJlptMockExams() throws Exception {
        Exam exam = new Exam(1L, "Mock N5", "JLPT_MOCK", "N5", 120, 100, 60, "PUBLISHED", null);
        when(catalogService.getJlptMockExams()).thenReturn(List.of(exam));

        mockMvc.perform(get("/mock-exam"))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/public/public-JLPT-mock-exam"))
                .andExpect(model().attribute("mockExams", List.of(exam)))
                .andExpect(model().attribute("activeMenu", "mock-exam"));
    }

    @Test
    void mockExamDetailsShowsExistingExam() throws Exception {
        Exam exam = new Exam(2L, "Mock N4", "JLPT_MOCK", "N4", 120, 100, 60, "PUBLISHED", null);
        when(catalogService.findJlptMockExam(2L)).thenReturn(Optional.of(exam));

        mockMvc.perform(get("/mock-exam/2"))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/public/public-JLPT-mock-exam"))
                .andExpect(model().attribute("exam", exam));
    }

    @Test
    void mockExamDetailsUnknownExamReturnsNotFound() throws Exception {
        when(catalogService.findJlptMockExam(404L)).thenReturn(Optional.empty());

        mockMvc.perform(get("/mock-exam/404"))
                .andExpect(status().isNotFound());
    }

    private void stubCourseDetail(Course course, List<Lesson> lessons, java.math.BigDecimal price) {
        when(catalogService.findCourse(course.getId())).thenReturn(Optional.of(course));
        when(priceCalculator.calculateFinalPrice(course)).thenReturn(price);
        when(courseService.getCourseLessons(course.getId())).thenReturn(lessons);
        when(examService.getCourseExamsByType(course.getId(), "MIDTERM")).thenReturn(List.of());
        when(examService.getCourseExamsByType(course.getId(), "FINAL")).thenReturn(List.of());
    }

    private static Course course(Long id, String title, String level, String status) {
        Course course = Course.builder()
                .title(title)
                .level(level)
                .status(status)
                .build();
        course.setId(id);
        return course;
    }

    private static User learner(Long id) {
        User user = new User();
        user.setId(id);
        user.setEmail("learner" + id + "@jeps.test");
        return user;
    }

    private static CourseRegistration registration(User learner, Course course, String status) {
        return CourseRegistration.builder()
                .user(learner)
                .course(course)
                .status(status)
                .build();
    }

    private static MockHttpSession sessionWith(User learner) {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("role", "LEARNER");
        session.setAttribute("CACHED_RESOLVED_USER", learner);
        return session;
    }
}
