package com.jeps.modules.course;

import com.jeps.modules.course.controller.LearnerCourseController;
import com.jeps.modules.course.dto.CourseRegistrationRequest;
import com.jeps.modules.course.dto.ExamRecommendationDto;
import com.jeps.modules.course.dto.RecommendedCourseItem;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.CourseRegistration;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.course.entity.StudyMaterial;
import com.jeps.modules.course.repository.CourseRegistrationRepository;
import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.course.repository.StudyMaterialRepository;
import com.jeps.modules.course.service.CoursePriceCalculator;
import com.jeps.modules.course.service.CourseRecommendationService;
import com.jeps.modules.course.service.CourseRegistrationService;
import com.jeps.modules.course.service.CourseService;
import com.jeps.modules.course.service.StudyMaterialService;
import com.jeps.modules.exam.dto.ExamHistoryDto;
import com.jeps.modules.exam.dto.ExamPrerequisiteResult;
import com.jeps.modules.exam.dto.ExamResultResponse;
import com.jeps.modules.exam.entity.Exam;
import com.jeps.modules.exam.service.ExamService;
import com.jeps.modules.flashcard.repository.FlashcardRepository;
import com.jeps.modules.learningschedule.service.LessonProgressService;
import com.jeps.modules.manager.lessons.service.LessonDetailService;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.ui.Model;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.BindingResult;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

import java.security.Principal;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class LearnerCourseControllerAndMaterialUnitTest {

    @Mock private CourseService courseService;
    private final CoursePriceCalculator coursePriceCalculator = new CoursePriceCalculator();
    @Mock private CourseRegistrationService registrationService;
    @Mock private CourseRecommendationService recommendationService;
    @Mock private UserRepository userRepository;
    @Mock private LessonRepository lessonRepository;
    @Mock private CourseRegistrationRepository courseRegistrationRepository;
    @Mock private StudyMaterialService studyMaterialService;
    @Mock private FlashcardRepository flashcardRepository;
    @Mock private LessonProgressService lessonProgressService;
    @Mock private ExamService examService;
    @Mock private LessonDetailService lessonDetailService;
    @Mock private StudyMaterialRepository studyMaterialRepository;

    private LearnerCourseController controller;
    private StudyMaterialService realStudyMaterialService;
    private User learner;
    private Principal principal;
    private MockHttpSession session;
    private Course publishedCourse;

    @BeforeEach
    void setUp() {
        controller = new LearnerCourseController(
                courseService, coursePriceCalculator, registrationService, recommendationService, userRepository,
                lessonRepository, courseRegistrationRepository, studyMaterialService,
                flashcardRepository, lessonProgressService, examService, lessonDetailService);
        realStudyMaterialService = new StudyMaterialService(studyMaterialRepository, lessonRepository);

        learner = User.builder().email("learner@jeps.edu.vn").fullName("Learner").phone("0901234567").build();
        learner.setId(1L);
        principal = () -> "learner@jeps.edu.vn";
        session = new MockHttpSession();
        lenient().when(userRepository.findByEmailIgnoreCase("learner@jeps.edu.vn")).thenReturn(Optional.of(learner));

        publishedCourse = Course.builder().id(10L).title("N4 Master").level("N4").status("PUBLISHED").price(100000.0).build();
    }

    @Test
    void unauthenticated_throws401() {
        assertThatThrownBy(() -> controller.myCourses(null, new MockHttpSession(), new ExtendedModelMap()))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void viewLessonList_emptyRegistrations_redirectsToCourses() {
        when(registrationService.getUserRegistrations(1L)).thenReturn(List.of());
        var ra = new RedirectAttributesModelMap();
        assertThat(controller.viewLessonList(null, principal, session, new ExtendedModelMap(), ra))
                .isEqualTo("redirect:/learning/courses");
    }

    @Test
    void viewLessonList_notEnrolled_redirectsToCourseDetail() {
        when(registrationService.getUserRegistrations(1L)).thenReturn(List.of());
        when(courseService.getCourseById(10L)).thenReturn(publishedCourse);
        when(registrationService.isUserEnrolled(1L, 10L)).thenReturn(false);
        var ra = new RedirectAttributesModelMap();
        assertThat(controller.viewLessonList(10L, principal, session, new ExtendedModelMap(), ra))
                .isEqualTo("redirect:/courses/10");
    }

    @Test
    void viewLessonList_enrolled_filtersInactiveAndPopulatesModel() {
        Lesson l1 = Lesson.builder().course(publishedCourse).title("L1").orderIndex(1).status("ACTIVE").build();
        l1.setId(101L);
        Lesson l2 = Lesson.builder().course(publishedCourse).title("L2").orderIndex(2).status("INACTIVE").build();
        l2.setId(102L);
        Lesson l3 = Lesson.builder().course(publishedCourse).title("Mid").orderIndex(3).lessonType("EXAM").examId(50L).status("ACTIVE").build();
        l3.setId(103L);
        CourseRegistration reg = CourseRegistration.builder().user(learner).course(publishedCourse).progressPercent(0).build();
        Exam mid = new Exam(50L, "Midterm", "MIDTERM", "N4", 35, 0, 50, "PUBLISHED", "", 10L);
        Exam fin = new Exam(51L, "Final", "FINAL", "N4", 60, 0, 50, "PUBLISHED", "", 10L);

        when(registrationService.getUserRegistrations(1L)).thenReturn(List.of(reg));
        when(registrationService.isUserEnrolled(1L, 10L)).thenReturn(true);
        when(courseService.getCourseById(10L)).thenReturn(publishedCourse);
        when(courseService.getCourseLessons(10L)).thenReturn(List.of(l1, l2, l3));
        when(courseService.groupLessonsBySection(anyList())).thenReturn(Map.of("Ch1", List.of(l1, l3)));
        when(lessonProgressService.getCompletedLessonIds(1L, 10L)).thenReturn(Set.of(101L));
        when(examService.getCourseExamsByType(10L, "MIDTERM")).thenReturn(List.of(mid));
        when(examService.getCourseExamsByType(10L, "FINAL")).thenReturn(List.of(fin));
        when(examService.checkExamPrerequisites(anyLong(), eq(1L)))
                .thenReturn(ExamPrerequisiteResult.builder().unlocked(true).build());

        Model model = new ExtendedModelMap();
        String view = controller.viewLessonList(null, principal, session, model, new RedirectAttributesModelMap());
        assertThat(view).isEqualTo("pages/learning/lesson-list");
        assertThat(model.getAttribute("totalCount")).isEqualTo(2);
    }

    @Test
    void viewStudyMaterials_withAndWithoutCourseId() {
        when(registrationService.isUserEnrolled(1L, 10L)).thenReturn(false);
        assertThat(controller.viewStudyMaterials(10L, "ALL", "ALL", "ALL", null, principal, session, new ExtendedModelMap(), new RedirectAttributesModelMap()))
                .isEqualTo("redirect:/courses/10");

        StudyMaterial audio = StudyMaterial.builder().materialId(1L).materialType("AUDIO").lessonId(null).build();
        StudyMaterial pdf = StudyMaterial.builder().materialId(2L).materialType("PDF").lessonId(101L).build();
        StudyMaterial hidden = StudyMaterial.builder().materialId(3L).materialType("DOCS").lessonId(102L).build();
        Lesson activeL = Lesson.builder().course(publishedCourse).status("ACTIVE").isFreePreview(true).build();
        activeL.setId(101L);
        Lesson inactiveL = Lesson.builder().course(publishedCourse).status("INACTIVE").build();
        inactiveL.setId(102L);

        when(studyMaterialService.searchMaterials("ALL", "ALL", "ALL", null)).thenReturn(List.of(audio, pdf, hidden));
        when(lessonRepository.findAllById(any())).thenReturn(List.of(activeL, inactiveL));
        when(registrationService.getUserRegistrations(1L)).thenReturn(List.of());

        Model model = new ExtendedModelMap();
        String view = controller.viewStudyMaterials(null, "ALL", "ALL", "ALL", null, principal, session, model, new RedirectAttributesModelMap());
        assertThat(view).isEqualTo("pages/learning/materials");
        assertThat(model.getAttribute("totalCount")).isEqualTo(2);
    }

    @Test
    void studyLesson_coversGuardsAndNormalFlow() {
        Lesson orphan = Lesson.builder().title("Orphan").build(); orphan.setId(99L);
        when(lessonRepository.findById(99L)).thenReturn(Optional.of(orphan));
        assertThatThrownBy(() -> controller.studyLesson(99L, null, principal, session, new ExtendedModelMap(), new RedirectAttributesModelMap()))
                .isInstanceOf(ResponseStatusException.class);

        Lesson inactive = Lesson.builder().course(publishedCourse).status("INACTIVE").build(); inactive.setId(98L);
        when(lessonRepository.findById(98L)).thenReturn(Optional.of(inactive));
        when(courseService.getCourseById(10L)).thenReturn(publishedCourse);
        assertThat(controller.studyLesson(98L, null, principal, session, new ExtendedModelMap(), new RedirectAttributesModelMap()))
                .isEqualTo("redirect:/learning/courses/10/lessons");

        Lesson paidLesson = Lesson.builder().course(publishedCourse).status("ACTIVE").isFreePreview(false).build();
        paidLesson.setId(101L);
        when(lessonRepository.findById(101L)).thenReturn(Optional.of(paidLesson));
        when(courseService.getCourseById(10L)).thenReturn(publishedCourse);
        when(registrationService.isUserEnrolled(1L, 10L)).thenReturn(true);
        when(courseService.getCourseLessons(10L)).thenReturn(List.of(paidLesson));
        when(lessonDetailService.buildLessonStudyView(101L)).thenThrow(new RuntimeException("optional"));
        assertThat(controller.studyLesson(101L, 10L, principal, session, new ExtendedModelMap(), new RedirectAttributesModelMap()))
                .isEqualTo("pages/learning/lesson-study");
    }

    @Test
    void completeLesson_enrolledAndNotEnrolled() {
        Lesson l1 = Lesson.builder().course(publishedCourse).title("L1").build(); l1.setId(101L);
        Lesson l2 = Lesson.builder().course(publishedCourse).title("L2").build(); l2.setId(102L);
        when(lessonRepository.findById(101L)).thenReturn(Optional.of(l1));
        when(courseService.getCourseById(10L)).thenReturn(publishedCourse);
        when(registrationService.isUserEnrolled(1L, 10L)).thenReturn(false);
        assertThat(controller.completeLesson(101L, principal, session, new RedirectAttributesModelMap()))
                .isEqualTo("redirect:/courses/10");

        when(registrationService.isUserEnrolled(1L, 10L)).thenReturn(true);
        when(courseService.getCourseLessons(10L)).thenReturn(List.of(l1, l2));
        when(lessonProgressService.markLessonCompleted(1L, 10L, 101L)).thenReturn(true);
        assertThat(controller.completeLesson(101L, principal, session, new RedirectAttributesModelMap()))
                .isEqualTo("redirect:/learning/lessons/102");
    }

    @Test
    void learnerCourseRedirects_andRecommendedCourses() {
        assertThat(controller.learnerCourseList("N4", "kanji")).isEqualTo("redirect:/courses?level=N4&q=kanji");
        assertThat(controller.learnerCourseList("N4", "")).isEqualTo("redirect:/courses?level=N4");
        assertThat(controller.learnerCourseList("ALL", "abc")).isEqualTo("redirect:/courses?q=abc");
        assertThat(controller.learnerCourseList(null, null)).isEqualTo("redirect:/courses");
        assertThat(controller.learnerCourseDetail(5L)).isEqualTo("redirect:/courses/5");

        ExamHistoryDto hist = ExamHistoryDto.builder().examType("PLACEMENT_TEST").resultId(77L).build();
        ExamResultResponse res = ExamResultResponse.builder().jlptLevel("N5").build();
        RecommendedCourseItem rec = RecommendedCourseItem.builder().course(publishedCourse).build();
        ExamRecommendationDto dto = ExamRecommendationDto.builder().allRecommendations(List.of(rec)).build();
        when(examService.getLearnerExamHistory(1L)).thenReturn(List.of(hist));
        when(examService.getHistoricalResult(77L, 1L)).thenReturn(res);
        when(recommendationService.getRecommendationsFromExamResult(any(), eq(1L), any(), eq("NO"), eq("N5"))).thenReturn(dto);

        Model model = new ExtendedModelMap();
        assertThat(controller.viewRecommendedCourses(principal, session, model)).isEqualTo("pages/learning/recommended-courses");
        assertThat(model.getAttribute("recommendedItems")).isEqualTo(List.of(rec));
    }

    @Test
    void registerCoursePage_andHandleRegisterCourse_allBranches() {
        when(courseService.getCourseById(999L)).thenThrow(new NoSuchElementException("missing"));
        assertThat(controller.registerCoursePage(999L, principal, session, new ExtendedModelMap(), new RedirectAttributesModelMap()))
                .isEqualTo("redirect:/courses");

        Course draft = Course.builder().id(11L).status("DRAFT").build();
        when(courseService.getCourseById(11L)).thenReturn(draft);
        assertThat(controller.registerCoursePage(11L, principal, session, new ExtendedModelMap(), new RedirectAttributesModelMap()))
                .isEqualTo("redirect:/courses");

        Course freeCourse = Course.builder().id(10L).title("N4 Free").level("N4").status("PUBLISHED").price(0.0).build();
        when(courseService.getCourseById(10L)).thenReturn(freeCourse);
        when(registrationService.isUserEnrolled(1L, 10L)).thenReturn(false);
        assertThat(controller.registerCoursePage(10L, principal, session, new ExtendedModelMap(), new RedirectAttributesModelMap()))
                .isEqualTo("pages/learning/register-course");

        CourseRegistrationRequest req = CourseRegistrationRequest.builder().courseId(10L).fullName("A").email("a@b.com").termsAccepted(true).build();
        BindingResult okResult = new BeanPropertyBindingResult(req, "registrationRequest");
        assertThat(controller.handleRegisterCourse(10L, req, okResult, principal, session, new ExtendedModelMap(), new RedirectAttributesModelMap()))
                .isEqualTo("redirect:/courses/10");

        BindingResult errResult = new BeanPropertyBindingResult(req, "registrationRequest");
        errResult.reject("err");
        assertThat(controller.handleRegisterCourse(10L, req, errResult, principal, session, new ExtendedModelMap(), new RedirectAttributesModelMap()))
                .isEqualTo("pages/learning/register-course");

        when(registrationService.registerCourse(eq(1L), any())).thenThrow(new IllegalStateException("dup"));
        assertThat(controller.handleRegisterCourse(10L, req, okResult, principal, session, new ExtendedModelMap(), new RedirectAttributesModelMap()))
                .isEqualTo("redirect:/courses/10");

        when(registrationService.registerCourse(eq(1L), any())).thenThrow(new RuntimeException("db"));
        assertThat(controller.handleRegisterCourse(10L, req, okResult, principal, session, new ExtendedModelMap(), new RedirectAttributesModelMap()))
                .isEqualTo("pages/learning/register-course");
    }

    @Test
    void studyMaterialService_allMethods() {
        when(studyMaterialRepository.searchMaterials("N4", null, "AUDIO", "kaiwa")).thenReturn(List.of());
        assertThat(realStudyMaterialService.searchMaterials(" n4 ", "ALL", "audio", " kaiwa ")).isEmpty();
        assertThat(realStudyMaterialService.getMaterialsByLessonId(null)).isEmpty();
        when(studyMaterialRepository.findByLessonId(1L)).thenReturn(List.of());
        assertThat(realStudyMaterialService.getMaterialsByLessonId(1L)).isEmpty();
        assertThat(realStudyMaterialService.getMaterialsByCourseId(null)).isEmpty();
        when(lessonRepository.findByCourseIdOrderByOrderIndexAsc(10L)).thenReturn(List.of());
        assertThat(realStudyMaterialService.getMaterialsByCourseId(10L)).isEmpty();
        when(studyMaterialRepository.findById(99L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> realStudyMaterialService.getMaterialById(99L))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
