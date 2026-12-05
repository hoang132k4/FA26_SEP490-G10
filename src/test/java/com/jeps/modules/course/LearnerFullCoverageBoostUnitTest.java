package com.jeps.modules.course;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.modules.course.controller.LearnerCourseController;
import com.jeps.modules.course.dto.CourseRegistrationRequest;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.CourseRegistration;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.course.repository.CourseRegistrationRepository;
import com.jeps.modules.course.repository.CourseRepository;
import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.course.service.CoursePriceCalculator;
import com.jeps.modules.course.service.CourseRecommendationService;
import com.jeps.modules.course.service.CourseRegistrationService;
import com.jeps.modules.course.service.CourseService;
import com.jeps.modules.course.service.StudyMaterialService;
import com.jeps.modules.course.service.impl.CourseRecommendationServiceImpl;
import com.jeps.modules.course.service.impl.CourseRegistrationServiceImpl;
import com.jeps.modules.course.service.impl.CourseServiceImpl;
import com.jeps.modules.exam.dto.ExamPrerequisiteResult;
import com.jeps.modules.exam.dto.ExamResultResponse;
import com.jeps.modules.exam.service.ExamService;
import com.jeps.modules.flashcard.controller.FlashcardController;
import com.jeps.modules.flashcard.dto.FlashcardRequest;
import com.jeps.modules.flashcard.entity.Flashcard;
import com.jeps.modules.flashcard.repository.FlashcardRepository;
import com.jeps.modules.flashcard.service.FlashcardServiceImpl;
import com.jeps.modules.learningschedule.entity.LearningSchedule;
import com.jeps.modules.learningschedule.repository.LearningScheduleRepository;
import com.jeps.modules.learningschedule.service.LessonProgressService;
import com.jeps.modules.learningschedule.service.impl.LessonProgressServiceImpl;
import com.jeps.modules.manager.lessons.service.LessonDetailService;
import com.jeps.modules.quiz.controller.QuizController;
import com.jeps.modules.quiz.entity.Exercise;
import com.jeps.modules.quiz.entity.ExerciseQuestion;
import com.jeps.modules.quiz.entity.Question;
import com.jeps.modules.quiz.repository.*;
import com.jeps.modules.quiz.service.QuizService;
import com.jeps.modules.quiz.service.QuizServiceImpl;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

import java.math.BigDecimal;
import java.security.Principal;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class LearnerFullCoverageBoostUnitTest {

    @Mock private CourseRepository courseRepository;
    @Mock private CourseRegistrationRepository registrationRepository;
    @Mock private LessonRepository lessonRepository;
    @Mock private UserRepository userRepository;
    @Mock private LearningScheduleRepository LearningScheduleRepository;
    @Mock private FlashcardRepository flashcardRepository;
    @Mock private StudyMaterialService studyMaterialService;
    @Mock private LessonProgressService lessonProgressService;
    @Mock private ExamService examService;
    @Mock private LessonDetailService lessonDetailService;
    @Mock private CourseService courseService;
    @Mock private CourseRegistrationService registrationService;
    @Mock private CourseRecommendationService recommendationService;
    @Mock private QuizService quizService;
    @Mock private ExerciseRepository exerciseRepository;
    @Mock private QuizQuestionRepository quizQuestionRepository;
    @Mock private ExerciseQuestionRepository exerciseQuestionRepository;
    @Mock private ExerciseResultRepository exerciseResultRepository;
    @Mock private ExerciseResultDetailRepository exerciseResultDetailRepository;
    @Mock private QuestionBankRepository questionBankRepository;

    @Test
    void coursePriceCalculator_andCourseServiceImpl_remainingBranches() {
        CoursePriceCalculator calc = new CoursePriceCalculator();
        assertThatThrownBy(() -> calc.calculateFinalPrice(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> calc.calculateFinalPrice(0.0, 100.0)).isInstanceOf(IllegalArgumentException.class);
        assertThat(calc.isFree(0.0, null)).isTrue();
        assertThat(calc.isFree(100.0, null)).isFalse();

        CourseServiceImpl svc = new CourseServiceImpl(courseRepository, lessonRepository);
        assertThat(svc.getCourseLessons(null)).isEmpty();
        Lesson blankSection = Lesson.builder().title("L1").sectionName("  ").build();
        assertThat(svc.groupLessonsBySection(List.of(blankSection))).containsKey("Chương 1: Bài học căn bản");
        assertThat(svc.groupLessonsBySection(null)).isEmpty();
    }

    @Test
    void courseRegistrationServiceImpl_remainingBranches() {
        CoursePriceCalculator calc = new CoursePriceCalculator();
        CourseRegistrationServiceImpl svc = new CourseRegistrationServiceImpl(registrationRepository, courseRepository, userRepository, calc, null);
        try {
            var f = CourseRegistrationServiceImpl.class.getDeclaredField("LearningScheduleRepository");
            f.setAccessible(true);
            f.set(svc, LearningScheduleRepository);
        } catch (Exception ignored) {}

        User u = User.builder().email("u@jeps.edu.vn").currentJlptLevel("N5").build(); u.setId(1L);
        Course c = Course.builder().id(10L).title("N4").level("N4").status("PUBLISHED").price(200000.0).enrollmentCount(0).build();
        CourseRegistration pending = CourseRegistration.builder().user(u).course(c).status(CourseRegistration.STATUS_PENDING_PAYMENT).build();
        pending.setId(5L);

        assertThat(svc.isUserEnrolled(null, 10L)).isFalse();
        assertThat(svc.isUserEnrolled(1L, null)).isFalse();
        when(registrationRepository.findByUserIdAndCourseId(1L, 10L)).thenReturn(Optional.of(pending));
        assertThat(svc.getRegistration(1L, 10L)).isEqualTo(pending);

        assertThatThrownBy(() -> svc.completePaidRegistration(1L, 10L, 5L, BigDecimal.ZERO, "SEPAY"))
                .isInstanceOf(IllegalArgumentException.class);

        when(registrationRepository.findForUpdateByIdAndUserIdAndCourseId(5L, 1L, 10L)).thenReturn(Optional.of(pending));
        when(registrationRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        when(LearningScheduleRepository.findFirstByUserIdAndCourseIdOrderByScheduledDateDescIdDesc(1L, 10L))
                .thenThrow(new RuntimeException("lp fail"));
        CourseRegistration activated = svc.completePaidRegistration(1L, 10L, 5L, BigDecimal.valueOf(200000), "SEPAY");
        assertThat(activated.getStatus()).isEqualTo(CourseRegistration.STATUS_ACTIVE);

        pending.setStatus("CANCELLED");
        assertThatThrownBy(() -> svc.completePaidRegistration(1L, 10L, 5L, BigDecimal.valueOf(200000), "SEPAY"))
                .isInstanceOf(IllegalStateException.class);

        assertThat(svc.ensureFreeRegistrationForAccess(null, 10L)).isEmpty();
    }

    @Test
    void courseRecommendationServiceImpl_allScoreTiersAndSkills() {
        CourseRecommendationServiceImpl svc = new CourseRecommendationServiceImpl(courseRepository, registrationRepository, userRepository);
        Course n5All = Course.builder().id(1L).title("JLPT N5 Toàn diện").level("N5").status("PUBLISHED").featured(true).build();
        Course n4Kanji = Course.builder().id(2L).title("Chuyên sâu Hán tự Kanji N4").level("N4").status("PUBLISHED").build();
        Course n4Vocab = Course.builder().id(3L).title("Từ vựng N4").level("N4").status("PUBLISHED").build();
        Course n4Grammar = Course.builder().id(4L).title("Ngữ pháp N4").level("N4").status("PUBLISHED").build();
        Course n4Read = Course.builder().id(5L).title("Đọc hiểu N4").level("N4").status("PUBLISHED").build();
        Course n4Listen = Course.builder().id(6L).title("Nghe hiểu N4").level("N4").status("PUBLISHED").build();
        Course n3Mock = Course.builder().id(7L).title("Luyện đề thực chiến N3").level("N3").status("PUBLISHED").build();
        Course n4Mock = Course.builder().id(8L).title("Luyện giải đề format N4").level("N4").status("PUBLISHED").build();

        when(courseRepository.findByStatusOrderByCreatedAtDesc("PUBLISHED"))
                .thenReturn(List.of(n5All, n4Kanji, n4Vocab, n4Grammar, n4Read, n4Listen, n3Mock, n4Mock));

        assertThat(svc.getRecommendationsFromExamResult(null, 1L, "N4", "NO", "N5")).isNull();

        List<ExamResultResponse.SkillScoreDto> skills = List.of(
                ExamResultResponse.SkillScoreDto.builder().skillName("Kanji").totalQuestions(5).percentage(BigDecimal.valueOf(20)).belowMinimum(true).build(),
                ExamResultResponse.SkillScoreDto.builder().skillName("Từ vựng").totalQuestions(5).percentage(BigDecimal.valueOf(30)).build(),
                ExamResultResponse.SkillScoreDto.builder().skillName("Ngữ pháp").totalQuestions(5).percentage(BigDecimal.valueOf(40)).build(),
                ExamResultResponse.SkillScoreDto.builder().skillName("Đọc hiểu").totalQuestions(5).percentage(BigDecimal.valueOf(50)).build(),
                ExamResultResponse.SkillScoreDto.builder().skillName("Nghe hiểu").totalQuestions(5).percentage(BigDecimal.valueOf(55)).build()
        );

        // Tier < 40%
        var low = svc.getRecommendationsFromExamResult(
                ExamResultResponse.builder().percentage(BigDecimal.valueOf(25)).jlptLevel("N5").skillBreakdown(skills).build(),
                1L, null, "NO", null);
        assertThat(low.getAllRecommendations()).isNotEmpty();

        // Tier 40-59%
        var midLow = svc.getRecommendationsFromExamResult(
                ExamResultResponse.builder().percentage(BigDecimal.valueOf(50)).jlptLevel("N4").canonicalSkills(skills).build(),
                1L, null, "YES", "N4");
        assertThat(midLow.isAssessmentOk()).isFalse();

        // Tier 60-79%
        var ok = svc.getRecommendationsFromExamResult(
                ExamResultResponse.builder().percentage(BigDecimal.valueOf(65)).jlptLevel("N4").build(),
                1L, "N4", "NO", "N5");
        assertThat(ok.isAssessmentOk()).isTrue();

        // Tier >= 80% with N4 -> N3 progression
        var high = svc.getRecommendationsFromExamResult(
                ExamResultResponse.builder().percentage(BigDecimal.valueOf(90)).jlptLevel("N4").build(),
                1L, "N4", "NO", "N4");
        assertThat(high.getAllRecommendations().size()).isGreaterThanOrEqualTo(2);
    }

    @Test
    void lessonProgressServiceImpl_allJsonAndLegacyBranches() {
        CourseRegistrationService regSvc = mock(CourseRegistrationService.class);
        LessonProgressServiceImpl svc = new LessonProgressServiceImpl(
                LearningScheduleRepository, registrationRepository, lessonRepository, regSvc, new ObjectMapper());
        try {
            var uf = LessonProgressServiceImpl.class.getDeclaredField("userRepository"); uf.setAccessible(true); uf.set(svc, userRepository);
            var cf = LessonProgressServiceImpl.class.getDeclaredField("courseRepository"); cf.setAccessible(true); cf.set(svc, courseRepository);
        } catch (Exception ignored) {}

        assertThat(svc.getLessonProgress(null, 10L).getLessons()).isEmpty();
        assertThat(svc.getCompletedLessonIds(null, 10L)).isEmpty();
        assertThat(svc.getCompletedLessonIds(null, 10L, List.of(), 0)).isEmpty();

        Course c = Course.builder().id(10L).title("Khóa N3 đặc biệt").status("PUBLISHED").price(0.0).build();
        Lesson l1 = Lesson.builder().course(c).title("L1").orderIndex(1).build(); l1.setId(101L);
        Lesson l2 = Lesson.builder().course(c).title("L2").orderIndex(0).build(); l2.setId(102L);
        User u = User.builder().email("u@jeps.edu.vn").build(); u.setId(1L);

        // Auto-enroll public free course + auto-provision LearningSchedule + array JSONB parse
        when(registrationRepository.findForUpdateByUserIdAndCourseId(1L, 10L)).thenReturn(Optional.empty());
        when(registrationRepository.findByUserIdAndCourseId(1L, 10L)).thenReturn(Optional.empty());
        when(regSvc.ensureFreeRegistrationForAccess(1L, 10L)).thenReturn(Optional.of(
                CourseRegistration.builder().user(u).course(c).status(CourseRegistration.STATUS_ACTIVE).build()));
        when(LearningScheduleRepository.findForUpdateByUserIdAndCourseId(1L, 10L)).thenReturn(List.of());
        when(lessonRepository.findById(101L)).thenReturn(Optional.of(l1));
        when(LearningScheduleRepository.findFirstByUserIdAndCourseIdOrderByScheduledDateDescIdDesc(1L, 10L)).thenReturn(Optional.empty());
        when(LearningScheduleRepository.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
        when(lessonRepository.findByCourseIdOrderByOrderIndexAsc(10L)).thenReturn(List.of(l1, l2));

        assertThat(svc.markLessonCompleted(1L, 10L, 101L)).isTrue();

        // Double-encoded JSON & Array JSON & Invalid JSON
        LearningSchedule lpArray = LearningSchedule.builder().id(2L).userId(1L).courseId(10L)
                .lessonProgress("[{\"lessonId\":101,\"completedAt\":\"2026-01-01T00:00:00Z\"}]").build();
        when(LearningScheduleRepository.findFirstByUserIdAndCourseIdOrderByScheduledDateDescIdDesc(1L, 10L))
                .thenReturn(Optional.of(lpArray));
        when(registrationRepository.findByUserIdAndCourseId(1L, 10L))
                .thenReturn(Optional.of(CourseRegistration.builder().progressPercent(50).build()));
        when(regSvc.isUserEnrolled(1L, 10L)).thenReturn(true);
        assertThat(svc.getCompletedLessonIds(1L, 10L, List.of(l1, l2), 50)).contains(101L);
        assertThat(svc.isLessonCompleted(1L, 10L, 101L, 1, 2, 50)).isTrue();
        assertThat(svc.isLessonCompleted(1L, 10L, 102L, 0, 2, 50)).isFalse();

        LearningSchedule lpInvalid = LearningSchedule.builder().id(3L).userId(1L).courseId(10L).lessonProgress("not-json").build();
        when(LearningScheduleRepository.findFirstByUserIdAndCourseIdOrderByScheduledDateDescIdDesc(1L, 10L))
                .thenReturn(Optional.of(lpInvalid));
        when(lessonRepository.countByCourseId(10L)).thenReturn(2);
        assertThat(svc.getLessonProgress(1L, 10L).getLegacyInferredCount()).isEqualTo(1);
    }

    @Test
    void learnerCourseController_milestoneExamAndEdgeBranches() {
        LearnerCourseController ctrl = new LearnerCourseController(
                courseService, new CoursePriceCalculator(), registrationService, recommendationService, userRepository,
                lessonRepository, registrationRepository, studyMaterialService, flashcardRepository,
                lessonProgressService, examService, lessonDetailService);
        User u = User.builder().email("u@jeps.edu.vn").build(); u.setId(1L);
        Principal p = () -> "u@jeps.edu.vn";
        MockHttpSession session = new MockHttpSession();
        Course c = Course.builder().id(10L).title("N4").level("N4").status("PUBLISHED").price(100000.0).build();
        when(userRepository.findByEmailIgnoreCase("u@jeps.edu.vn")).thenReturn(Optional.of(u));
        when(courseService.getCourseById(10L)).thenReturn(c);
        when(registrationService.isUserEnrolled(1L, 10L)).thenReturn(true);

        Lesson m1 = Lesson.builder().course(c).title("Milestone 1").lessonType("MILESTONE").status("ACTIVE").build(); m1.setId(201L);
        Lesson l2 = Lesson.builder().course(c).title("L2").lessonType("VIDEO").status("ACTIVE").build(); l2.setId(202L);
        when(lessonRepository.findById(202L)).thenReturn(Optional.of(l2));
        when(courseService.getCourseLessons(10L)).thenReturn(List.of(m1, l2));
        when(lessonProgressService.getCompletedLessonIds(1L, 10L)).thenReturn(Set.of());
        when(examService.resolveMilestoneExamUrl(10L, "N4", 201L)).thenReturn("/exams/milestones?courseId=10");

        assertThat(ctrl.studyLesson(202L, null, p, session, new ExtendedModelMap(), new RedirectAttributesModelMap()))
                .isEqualTo("redirect:/exams/milestones?courseId=10");

        // Lesson itself is EXAM with examId unlocked -> redirect /exams/55/start
        Lesson examL = Lesson.builder().course(c).title("Mid").lessonType("EXAM").examId(55L).status("ACTIVE").build(); examL.setId(203L);
        when(lessonRepository.findById(203L)).thenReturn(Optional.of(examL));
        when(courseService.getCourseLessons(10L)).thenReturn(List.of(examL));
        when(examService.checkExamPrerequisites(55L, 1L)).thenReturn(ExamPrerequisiteResult.builder().unlocked(true).build());
        assertThat(ctrl.studyLesson(203L, null, p, session, new ExtendedModelMap(), new RedirectAttributesModelMap()))
                .isEqualTo("redirect:/exams/55/start");

        // Complete last lesson -> redirect lesson list
        when(lessonRepository.findById(202L)).thenReturn(Optional.of(l2));
        when(courseService.getCourseLessons(10L)).thenReturn(List.of(l2));
        when(lessonProgressService.markLessonCompleted(1L, 10L, 202L)).thenReturn(true);
        assertThat(ctrl.completeLesson(202L, p, session, new RedirectAttributesModelMap()))
                .isEqualTo("redirect:/learning/courses/10/lessons");

        // Paid course checkout redirect
        CourseRegistrationRequest req = CourseRegistrationRequest.builder().courseId(10L).fullName("U").email("u@jeps.edu.vn").termsAccepted(true).build();
        CourseRegistration paidReg = CourseRegistration.builder().build();
        paidReg.setId(88L);
        when(registrationService.createPendingRegistration(eq(1L), any())).thenReturn(paidReg);
        assertThat(ctrl.handleRegisterCourse(10L, req, new BeanPropertyBindingResult(req, "registrationRequest"), p, session, new ExtendedModelMap(), new RedirectAttributesModelMap()))
                .isEqualTo("redirect:/checkout/10?registrationId=88");
    }

    @Test
    void quizController_andFlashcardController_remainingEdgeBranches() throws Exception {
        QuizController quizCtrl = new QuizController(quizService, lessonRepository, userRepository);
        var f = QuizController.class.getDeclaredField("courseRegistrationRepository");
        f.setAccessible(true);
        f.set(quizCtrl, registrationRepository);

        User u = User.builder().email("u@jeps.edu.vn").build(); u.setId(1L);
        Principal p = () -> "u@jeps.edu.vn";
        MockHttpSession session = new MockHttpSession();
        when(userRepository.findByEmailIgnoreCase("u@jeps.edu.vn")).thenReturn(Optional.of(u));

        Course c = Course.builder().id(10L).build();
        Lesson inactive = Lesson.builder().course(c).status("INACTIVE").build(); inactive.setId(5L);
        when(lessonRepository.findById(5L)).thenReturn(Optional.of(inactive));
        assertThat(quizCtrl.doQuiz(5L, null, null, p, session, new ExtendedModelMap())).isEqualTo("redirect:/courses/10");

        Lesson freeL = Lesson.builder().course(c).status("ACTIVE").isFreePreview(true).build(); freeL.setId(6L);
        Exercise ex = Exercise.builder().exerciseId(1L).lessonId(6L).build();
        when(lessonRepository.findById(6L)).thenReturn(Optional.of(freeL));
        when(quizService.getOrCreateExerciseForLesson(6L)).thenReturn(ex);
        when(quizService.getQuestionsForExercise(1L)).thenReturn(List.of());
        assertThat(quizCtrl.doQuiz(6L, null, null, p, session, new ExtendedModelMap())).isEqualTo("pages/quiz/do-quiz");

        // NumberFormatException in answer_ param
        when(quizService.getExercise(1L)).thenReturn(ex);
        when(quizService.submitQuiz(eq(1L), eq(1L), anyMap()))
                .thenReturn(com.jeps.modules.quiz.dto.QuizResultDto.builder().resultId(9L).build());
        assertThat(quizCtrl.submitQuiz(1L, Map.of("answer_notanumber", "A"), null, p, session))
                .isEqualTo("redirect:/quiz/result/9");

        // FlashcardServiceImpl 1-arg create & FlashcardController JsonProcessingException / deckEditSubmit invalid JSON
        FlashcardServiceImpl fcSvc = new FlashcardServiceImpl(flashcardRepository, lessonRepository);
        when(flashcardRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        assertThat(fcSvc.createFlashcard(FlashcardRequest.builder().vocabulary("V").meaning("M").build()).getIsCustom()).isFalse();

        ObjectMapper brokenMapper = mock(ObjectMapper.class);
        when(brokenMapper.writeValueAsString(any())).thenThrow(new JsonProcessingException("err") {});
        FlashcardController fcCtrl = new FlashcardController(fcSvc, lessonRepository, brokenMapper);
        assertThat(fcCtrl.practice(null, null, null, "flashcard", 10, new ExtendedModelMap())).isEqualTo("pages/flashcard/practice");

        // QuizServiceImpl seedQuizQuestionsForLesson with missing/broken options
        QuizServiceImpl qSvc = new QuizServiceImpl(exerciseRepository, quizQuestionRepository, exerciseQuestionRepository,
                exerciseResultRepository, exerciseResultDetailRepository, lessonRepository, questionBankRepository);
        ExerciseQuestion eq1 = ExerciseQuestion.builder().exerciseId(1L).questionId(10L).questionOrder(1).build();
        Question q = Question.builder().id(10L).content("Q").options("[]").answerKey("[]").build();
        when(exerciseQuestionRepository.findByExerciseIdOrderByQuestionOrderAsc(1L)).thenReturn(List.of(eq1));
        when(quizQuestionRepository.findByIdIn(List.of(10L))).thenReturn(List.of(q));
        when(questionBankRepository.findByQuestionIdIn(List.of(10L))).thenReturn(List.of());
        assertThat(qSvc.getQuestionsForExercise(1L)).hasSize(1);

        // QuizServiceImpl N2 seeding (lines 402, 449-501)
        Course n2Course = Course.builder().id(20L).level("N2").title("Khóa N2").build();
        Lesson n2Lesson = Lesson.builder().course(n2Course).title("Bài N2").build(); n2Lesson.setId(200L);
        when(lessonRepository.findById(200L)).thenReturn(Optional.of(n2Lesson));
        when(exerciseRepository.findByLessonId(200L)).thenReturn(Optional.empty());
        when(exerciseRepository.save(any())).thenAnswer(i -> {
            Exercise saved = i.getArgument(0);
            if (saved.getExerciseId() == null) saved.setExerciseId(200L);
            return saved;
        });
        when(exerciseQuestionRepository.findByExerciseIdOrderByQuestionOrderAsc(200L)).thenReturn(List.of());
        when(quizQuestionRepository.save(any())).thenAnswer(i -> {
            Question sq = i.getArgument(0);
            sq.setId(500L);
            return sq;
        });
        assertThat(qSvc.getOrCreateExerciseForLesson(200L).getExerciseId()).isEqualTo(200L);

        // QuizController unauthenticated with exerciseId (lines 69-70)
        assertThat(quizCtrl.doQuiz(null, 1L, null, null, new MockHttpSession(), new ExtendedModelMap()))
                .isEqualTo("redirect:/auth/login?continue=/quiz/do?exerciseId=1");

        // CoursePriceCalculator edge case (line 30)
        CoursePriceCalculator calc = new CoursePriceCalculator();
        assertThatThrownBy(() -> calc.calculateFinalPrice(Course.builder().price(100000.0).discountPrice(-10.0).build()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> calc.calculateFinalPrice(Course.builder().price(100000.0).discountPrice(150000.0).build()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void lessonProgressAndFlashcard_finalCoverage() throws Exception {
        CourseRegistrationService regSvc = mock(CourseRegistrationService.class);
        LessonProgressServiceImpl lpSvc = new LessonProgressServiceImpl(
                LearningScheduleRepository, registrationRepository, lessonRepository, regSvc, new ObjectMapper());
        Course c = Course.builder().id(10L).title("N4").status("PUBLISHED").build();
        User u = User.builder().email("u@jeps.edu.vn").build(); u.setId(1L);
        Lesson l1 = Lesson.builder().course(c).title("L1").orderIndex(1).build(); l1.setId(101L);
        Lesson l2 = Lesson.builder().course(c).title("L2").orderIndex(2).build(); l2.setId(102L);

        // Null params & wrong-course lesson
        assertThat(lpSvc.markLessonCompleted(null, 10L, 101L)).isFalse();
        when(registrationRepository.findForUpdateByUserIdAndCourseId(1L, 10L))
                .thenReturn(Optional.of(CourseRegistration.builder().user(u).course(c).status(CourseRegistration.STATUS_ACTIVE).build()));
        when(lessonRepository.findById(999L)).thenReturn(Optional.empty());
        assertThat(lpSvc.markLessonCompleted(1L, 10L, 999L)).isFalse();

        // Complete all lessons -> status COMPLETED & progress 100%
        LearningSchedule lp = LearningSchedule.builder().id(1L).userId(1L).courseId(10L)
                .lessonProgress("\"{\\\"lessons\\\":[{\\\"lessonId\\\":101}]}\"").build();
        when(lessonRepository.findById(102L)).thenReturn(Optional.of(l2));
        when(LearningScheduleRepository.findForUpdateByUserIdAndCourseId(1L, 10L)).thenReturn(List.of(lp));
        when(lessonRepository.findByCourseIdOrderByOrderIndexAsc(10L)).thenReturn(List.of(l1, l2));
        when(LearningScheduleRepository.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
        when(registrationRepository.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
        assertThat(lpSvc.markLessonCompleted(1L, 10L, 102L)).isTrue();

        // Legacy rank fallback (orderIndex == null / <= 0) & empty courseLessons
        when(LearningScheduleRepository.findFirstByUserIdAndCourseIdOrderByScheduledDateDescIdDesc(1L, 10L))
                .thenReturn(Optional.of(LearningSchedule.builder().id(2L).userId(1L).courseId(10L).lessonProgress(null).build()));
        when(registrationRepository.findByUserIdAndCourseId(1L, 10L))
                .thenReturn(Optional.of(CourseRegistration.builder().progressPercent(50).build()));
        when(lessonRepository.countByCourseId(10L)).thenReturn(2);
        when(regSvc.isUserEnrolled(1L, 10L)).thenReturn(true);
        assertThat(lpSvc.isLessonCompleted(1L, 10L, 101L, 0, 2, 50)).isTrue();

        when(regSvc.isUserEnrolled(1L, 99L)).thenReturn(true);
        when(lessonRepository.findByCourseIdOrderByOrderIndexAsc(99L)).thenReturn(List.of());
        assertThat(lpSvc.getCompletedLessonIds(1L, 99L)).isEmpty();

        // CourseRegistrationServiceImpl registerCourse & edge branches
        CourseRegistrationServiceImpl regImpl = new CourseRegistrationServiceImpl(
                registrationRepository, courseRepository, userRepository, new CoursePriceCalculator(), null);
        assertThatThrownBy(() -> regImpl.registerCourse(1L, CourseRegistrationRequest.builder().courseId(999L).build()))
                .isInstanceOf(java.util.NoSuchElementException.class);
        when(userRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(u));
        when(courseRepository.findById(10L)).thenReturn(Optional.of(c));
        when(registrationRepository.existsByUserIdAndCourseId(1L, 10L)).thenReturn(true);
        assertThatThrownBy(() -> regImpl.registerCourse(1L, CourseRegistrationRequest.builder().courseId(10L).build()))
                .isInstanceOf(IllegalStateException.class);
        when(registrationRepository.existsByUserIdAndCourseId(1L, 10L)).thenReturn(false);
        when(registrationRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        c.setPrice(0.0);
        assertThat(regImpl.registerCourse(1L, CourseRegistrationRequest.builder().courseId(10L).fullName("U").email("u@jeps.edu.vn").build())
                .getStatus()).isEqualTo(CourseRegistration.STATUS_ACTIVE);
        assertThatThrownBy(() -> regImpl.createPendingRegistration(1L, CourseRegistrationRequest.builder().courseId(10L).build()))
                .isInstanceOf(IllegalStateException.class);

        // FlashcardServiceImpl edge cases
        FlashcardServiceImpl fcSvc = new FlashcardServiceImpl(flashcardRepository, lessonRepository);
        when(flashcardRepository.findById(999L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> fcSvc.getFlashcardById(999L)).isInstanceOf(RuntimeException.class);
        assertThat(fcSvc.getStatistics()).containsKeys("total", "new", "reviewing", "mastered");
        assertThat(fcSvc.updateDeckInfo(" ", "New", "N5", 1L)).isZero();
        assertThat(fcSvc.deleteDeck(" ", 1L)).isZero();
    }
}
