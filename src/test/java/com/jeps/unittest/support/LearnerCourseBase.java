package com.jeps.unittest.support;

import com.jeps.common.constants.RoleEnum;
import com.jeps.common.util.CurrentUserSession;
import com.jeps.modules.aisupplementary.service.LessonProgressService;
import com.jeps.modules.course.controller.LearnerCourseController;
import com.jeps.modules.course.controller.PublicCourseController;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.CourseRegistration;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.course.repository.CourseRegistrationRepository;
import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.course.service.CoursePriceCalculator;
import com.jeps.modules.course.service.CourseRecommendationService;
import com.jeps.modules.course.service.CourseRegistrationService;
import com.jeps.modules.course.service.CourseService;
import com.jeps.modules.course.service.PublicCatalogService;
import com.jeps.modules.exam.service.ExamService;
import com.jeps.modules.flashcard.repository.FlashcardRepository;
import com.jeps.modules.flashcard.service.FlashcardService;
import com.jeps.modules.manager.lessons.service.LessonDetailService;
import com.jeps.modules.manager.lessons.service.LessonService;
import com.jeps.modules.quiz.service.QuizService;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.core.Authentication;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;

/**
 * Shared mocks for LearnerCourseController / PublicCourseController tests:
 * learner 10, paid course 10 (lessons 12, 13, 14 with orderIndex 1-3), ACTIVE registration.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
public abstract class LearnerCourseBase {

    @Mock protected CourseService courseService;
    @Mock protected CoursePriceCalculator priceCalculator;
    @Mock protected CourseRegistrationService registrationService;
    @Mock protected CourseRecommendationService recommendationService;
    @Mock protected UserRepository users;
    @Mock protected LessonRepository lessons;
    @Mock protected CourseRegistrationRepository registrations;
    @Mock protected FlashcardRepository flashcards;
    @Mock protected LessonProgressService progressService;
    @Mock protected ExamService examService;
    @Mock protected LessonDetailService lessonDetailService;
    @Mock protected QuizService quizService;
    @Mock protected LessonService managerLessonService;
    @Mock protected FlashcardService flashcardService;
    @Mock protected PublicCatalogService catalogService;
    @Mock protected CurrentUserSession currentUserSession;

    protected MockMvc mvc;
    protected LearnerCourseController learnerController;
    protected final User learner = Fx.user(10, "learner@jeps.edu.vn", RoleEnum.LEARNER);
    protected final Authentication auth = Fx.auth(10, "learner@jeps.edu.vn", RoleEnum.LEARNER);
    protected Course course;
    protected Lesson l12;
    protected Lesson l13;
    protected Lesson l14;
    protected CourseRegistration reg;

    @BeforeEach
    void setUpLearnerCourse() {
        learnerController = new LearnerCourseController(courseService, priceCalculator, registrationService,
                recommendationService, users, lessons, registrations, flashcards, progressService, examService,
                lessonDetailService, quizService, managerLessonService, flashcardService);
        PublicCourseController publicController = new PublicCourseController(catalogService, courseService, registrations,
                lessons, users, currentUserSession, priceCalculator, examService);
        ReflectionTestUtils.setField(publicController, "managerLessonService", managerLessonService);
        ReflectionTestUtils.setField(publicController, "lessonProgressService", progressService);
        mvc = Mvc.of(learnerController, publicController);

        course = Fx.course(10, "JLPT N5 Foundation", "N5", "PUBLISHED");
        course.setPrice(500000.0);
        l12 = lesson(12, 1, "Bài 1: Chào hỏi");
        l13 = lesson(13, 2, "Bài 2: Số đếm");
        l14 = lesson(14, 3, "Bài 3: Thời gian");
        reg = Fx.registration(learner, course, "ACTIVE");
        reg.setId(500L);

        when(users.findByEmailIgnoreCase("learner@jeps.edu.vn")).thenReturn(Optional.of(learner));
        when(users.findById(10L)).thenReturn(Optional.of(learner));
        when(catalogService.findCourse(10L)).thenAnswer(i -> Optional.of(course));
        when(courseService.getCourseById(10L)).thenAnswer(i -> course);
        when(courseService.getCourseLessons(10L)).thenAnswer(i -> List.of(l12, l13, l14));
        when(courseService.groupLessonsBySection(any())).thenAnswer(i -> {
            Map<String, List<Lesson>> m = new LinkedHashMap<>();
            m.put("Chương 1", i.getArgument(0));
            return m;
        });
        when(lessons.findById(12L)).thenAnswer(i -> Optional.of(l12));
        when(lessons.findById(13L)).thenAnswer(i -> Optional.of(l13));
        when(lessons.findById(14L)).thenAnswer(i -> Optional.of(l14));
        when(priceCalculator.calculateFinalPrice(any(Course.class))).thenAnswer(i -> ((Course) i.getArgument(0)).getPrice() == null
                ? BigDecimal.ZERO : BigDecimal.valueOf(((Course) i.getArgument(0)).getPrice()));
        when(registrationService.getRegistration(10L, 10L)).thenAnswer(i -> reg);
        when(registrationService.isUserEnrolled(10L, 10L)).thenAnswer(i -> reg != null
                && ("ACTIVE".equals(reg.getStatus()) || "COMPLETED".equals(reg.getStatus())));
        when(registrations.existsEligibleByUserIdAndCourseId(10L, 10L)).thenAnswer(i -> reg != null
                && ("ACTIVE".equals(reg.getStatus()) || "COMPLETED".equals(reg.getStatus())));
        when(registrations.findByUserIdAndCourseId(10L, 10L)).thenAnswer(i -> Optional.ofNullable(reg));
        when(registrations.saveAndFlush(any(CourseRegistration.class))).thenAnswer(i -> i.getArgument(0));
        when(progressService.getCompletedLessonIds(anyLong(), anyLong(), any(), any(CourseRegistration.class))).thenReturn(Set.of());
        when(progressService.getCompletedLessonIds(anyLong(), anyLong())).thenReturn(Set.of());
        when(managerLessonService.findLessonKindIds(any())).thenReturn(new com.jeps.modules.manager.lessons.repository.LessonRepository.LessonKindIds(Set.of(), Set.of()));
    }

    protected Lesson lesson(long id, int order, String title) {
        Lesson l = Fx.lesson(id, title);
        l.setOrderIndex(order);
        l.setCourse(course);
        return l;
    }
}
