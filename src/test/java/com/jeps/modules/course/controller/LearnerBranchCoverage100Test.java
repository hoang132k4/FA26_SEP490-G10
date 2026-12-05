package com.jeps.modules.course.controller;

import com.jeps.modules.course.dto.CourseRegistrationRequest;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.CourseRegistration;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.course.entity.StudyMaterial;
import com.jeps.modules.course.repository.CourseRegistrationRepository;
import com.jeps.modules.course.repository.CourseRepository;
import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.course.repository.StudyMaterialRepository;
import com.jeps.modules.course.service.CoursePriceCalculator;
import com.jeps.modules.course.service.StudyMaterialService;
import com.jeps.modules.course.service.impl.CourseRegistrationServiceImpl;
import com.jeps.modules.course.service.impl.CourseServiceImpl;
import com.jeps.modules.exam.dto.ExamPrerequisiteResult;
import com.jeps.modules.exam.service.ExamService;
import com.jeps.modules.learningschedule.entity.LearningSchedule;
import com.jeps.modules.learningschedule.repository.LearningScheduleRepository;
import com.jeps.modules.quiz.controller.QuizController;
import com.jeps.modules.quiz.dto.QuizQuestionDto;
import com.jeps.modules.quiz.dto.QuizResultDto;
import com.jeps.modules.quiz.entity.Exercise;
import com.jeps.modules.quiz.entity.ExerciseQuestion;
import com.jeps.modules.quiz.entity.ExerciseResult;
import com.jeps.modules.quiz.entity.ExerciseResultDetail;
import com.jeps.modules.quiz.entity.Question;
import com.jeps.modules.quiz.entity.QuestionBank;
import com.jeps.modules.quiz.repository.ExerciseQuestionRepository;
import com.jeps.modules.quiz.repository.ExerciseRepository;
import com.jeps.modules.quiz.repository.ExerciseResultDetailRepository;
import com.jeps.modules.quiz.repository.ExerciseResultRepository;
import com.jeps.modules.quiz.repository.QuestionBankRepository;
import com.jeps.modules.quiz.repository.QuizQuestionRepository;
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

import java.math.BigDecimal;
import java.security.Principal;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class LearnerBranchCoverage100Test {

    @Mock private CourseRepository courseRepository;
    @Mock private LessonRepository lessonRepository;
    @Mock private StudyMaterialRepository studyMaterialRepository;
    @Mock private CourseRegistrationRepository registrationRepository;
    @Mock private UserRepository userRepository;
    @Mock private LearningScheduleRepository LearningScheduleRepository;
    @Mock private ExamService examService;
    @Mock private QuizService quizService;
    @Mock private ExerciseRepository exerciseRepository;
    @Mock private QuizQuestionRepository quizQuestionRepository;
    @Mock private ExerciseQuestionRepository exerciseQuestionRepository;
    @Mock private ExerciseResultRepository exerciseResultRepository;
    @Mock private ExerciseResultDetailRepository exerciseResultDetailRepository;
    @Mock private QuestionBankRepository questionBankRepository;

    @Test
    void courseViewHelper_studyMaterial_courseService_allBranches() {
        // CourseViewHelper all branches
        Set<Long> unlocked = new HashSet<>();
        Map<Long, ExamPrerequisiteResult> prereqMap = new HashMap<>();
        CourseViewHelper.populateExamPrerequisites(null, 1L, List.of(), null, null, unlocked, prereqMap);
        Lesson examNoId = Lesson.builder().lessonType("EXAM").examId(null).build();
        Lesson examWithId = Lesson.builder().lessonType("EXAM").examId(55L).build();
        when(examService.checkExamPrerequisites(55L, 1L)).thenReturn(null);
        CourseViewHelper.populateExamPrerequisites(examService, 1L, List.of(examNoId, examWithId), null, null, unlocked, prereqMap);
        assertThat(unlocked).isEmpty();
        assertThat(prereqMap).containsKey(55L);

        // StudyMaterialService all branches
        StudyMaterialService matSvc = new StudyMaterialService(studyMaterialRepository, lessonRepository);
        when(studyMaterialRepository.searchMaterials(any(), any(), any(), any())).thenReturn(List.of());
        matSvc.searchMaterials(null, null, null, null);
        matSvc.searchMaterials("  ", "  ", "  ", "  ");
        matSvc.searchMaterials("ALL", "ALL", "ALL", "kanji");
        matSvc.searchMaterials("n5", "vocab", "pdf", " ");
        when(studyMaterialRepository.findById(99L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> matSvc.getMaterialById(99L)).isInstanceOf(IllegalArgumentException.class);
        StudyMaterial sm = new StudyMaterial();
        when(studyMaterialRepository.findById(1L)).thenReturn(Optional.of(sm));
        assertThat(matSvc.getMaterialById(1L)).isSameAs(sm);

        // CourseServiceImpl all branches
        Course c1 = Course.builder().id(1L).title("C1").build();
        Course c2 = Course.builder().id(2L).title("C2").build();
        Course c3 = Course.builder().id(3L).title("C3").build();
        CourseServiceImpl courseSvc = new CourseServiceImpl(courseRepository, lessonRepository);
        when(courseRepository.findTop3ByLevelAndStatusAndIdNot("N5", "PUBLISHED", 1L))
                .thenReturn(new ArrayList<>(List.of(c2, c3)));
        assertThat(courseSvc.getOtherCourses(1L, "N5", 2)).hasSize(2);

        when(courseRepository.findTop3ByLevelAndStatusAndIdNot("N5", "PUBLISHED", 1L))
                .thenReturn(new ArrayList<>(List.of(c2)));
        when(courseRepository.findByStatusOrderByCreatedAtDesc("PUBLISHED"))
                .thenReturn(List.of(c1, c2, c3));
        assertThat(courseSvc.getOtherCourses(1L, "N5", 10)).containsExactly(c2, c3);
        assertThat(courseSvc.getOtherCourses(1L, "N5", 2)).containsExactly(c2, c3);

        CourseServiceImpl noLessonRepoSvc = new CourseServiceImpl(courseRepository, null);
        assertThat(noLessonRepoSvc.getCourseLessons(1L)).isEmpty();

        Lesson lBlank = Lesson.builder().sectionName("   ").build();
        Lesson lNull = Lesson.builder().sectionName(null).build();
        Lesson lSec = Lesson.builder().sectionName("Sec A").build();
        Map<String, List<Lesson>> grouped = courseSvc.groupLessonsBySection(List.of(lBlank, lNull, lSec));
        assertThat(grouped).containsKeys("Chương 1: Bài học căn bản", "Sec A");
    }

    @Test
    void quizController_andQuizServiceImpl_allRemainingBranches() {
        // QuizController without courseRegistrationRepository & null course
        QuizController ctrlNoRepo = new QuizController(quizService, lessonRepository, userRepository);
        User u = User.builder().email("u@jeps.edu.vn").build(); u.setId(1L);
        Principal p = () -> "u@jeps.edu.vn";
        MockHttpSession session = new MockHttpSession();
        when(userRepository.findByEmailIgnoreCase("u@jeps.edu.vn")).thenReturn(Optional.of(u));

        Lesson noCourseLesson = Lesson.builder().course(null).status("ACTIVE").build(); noCourseLesson.setId(7L);
        Exercise ex = Exercise.builder().exerciseId(1L).lessonId(7L).build();
        when(lessonRepository.findById(7L)).thenReturn(Optional.of(noCourseLesson));
        when(quizService.getOrCreateExerciseForLesson(7L)).thenReturn(ex);
        when(quizService.getQuestionsForExercise(1L)).thenReturn(List.of());
        assertThat(ctrlNoRepo.doQuiz(7L, null, null, p, session, new ExtendedModelMap())).isEqualTo("pages/quiz/do-quiz");
        when(quizService.submitQuiz(anyLong(), eq(1L), anyMap())).thenReturn(QuizResultDto.builder().resultId(5L).build());
        assertThat(ctrlNoRepo.submitQuiz(1L, Map.of(), null, p, session)).isEqualTo("redirect:/quiz/result/5");

        // QuizController with repo: ex == null, ex.getLessonId() == null, lesson missing
        QuizController ctrlWithRepo = new QuizController(quizService, lessonRepository, userRepository);
        try {
            var f = QuizController.class.getDeclaredField("courseRegistrationRepository");
            f.setAccessible(true);
            f.set(ctrlWithRepo, registrationRepository);
        } catch (Exception ignored) {}
        when(quizService.getExercise(99L)).thenReturn(null);
        assertThat(ctrlWithRepo.submitQuiz(99L, Map.of(), null, p, session)).isEqualTo("redirect:/quiz/result/5");
        when(quizService.getExercise(98L)).thenReturn(Exercise.builder().exerciseId(98L).lessonId(null).build());
        assertThat(ctrlWithRepo.submitQuiz(98L, Map.of(), null, p, session)).isEqualTo("redirect:/quiz/result/5");
        when(quizService.getExercise(97L)).thenReturn(Exercise.builder().exerciseId(97L).lessonId(999L).build());
        when(lessonRepository.findById(999L)).thenReturn(Optional.empty());
        assertThat(ctrlWithRepo.submitQuiz(97L, Map.of(), null, p, session)).isEqualTo("redirect:/quiz/result/5");

        // QuizServiceImpl missing q & qb in submitQuiz & getQuizResult + id/text match + level null
        QuizServiceImpl qSvc = new QuizServiceImpl(exerciseRepository, quizQuestionRepository, exerciseQuestionRepository,
                exerciseResultRepository, exerciseResultDetailRepository, lessonRepository, questionBankRepository);
        when(exerciseRepository.findById(1L)).thenReturn(Optional.of(ex));
        ExerciseQuestion eqValid = ExerciseQuestion.builder().exerciseId(1L).questionId(10L).questionOrder(1).build();
        ExerciseQuestion eqGhost = ExerciseQuestion.builder().exerciseId(1L).questionId(999L).questionOrder(2).build();
        Question q10 = Question.builder().id(10L).content(null).explanation(null).category(null).jlptLevel(null).audioUrl(null)
                .options("[{\"key\":\"A\",\"text\":\"Alpha\"}]")
                .answerKey("[\"A\"]").build();
        when(exerciseQuestionRepository.findByExerciseIdOrderByQuestionOrderAsc(1L)).thenReturn(List.of(eqValid, eqGhost));
        when(quizQuestionRepository.findByIdIn(List.of(10L, 999L))).thenReturn(List.of(q10));
        when(questionBankRepository.findByQuestionIdIn(List.of(10L, 999L))).thenReturn(List.of());
        when(exerciseResultRepository.save(any())).thenAnswer(i -> {
            ExerciseResult r = i.getArgument(0);
            r.setId(77L);
            return r;
        });
        // Match by optionText ("Alpha")
        assertThat(qSvc.submitQuiz(1L, 1L, Map.of(10L, "Alpha")).getCorrectCount()).isEqualTo(1);

        // getResult with missing q & qb in detail
        ExerciseResult er = ExerciseResult.builder().exerciseId(1L).userId(1L).score(100).build();
        er.setId(77L);
        when(exerciseResultRepository.findById(77L)).thenReturn(Optional.of(er));
        ExerciseResultDetail dValid = ExerciseResultDetail.builder().exerciseResultId(77L).questionId(10L).isCorrect(true).build();
        ExerciseResultDetail dGhost = ExerciseResultDetail.builder().exerciseResultId(77L).questionId(999L).isCorrect(false).build();
        when(exerciseResultDetailRepository.findByExerciseResultId(77L)).thenReturn(List.of(dValid, dGhost));
        assertThat(qSvc.getResult(77L)).isNotNull();

        // seedQuizQuestionsForLesson with course.level == null and lesson.title containing N2
        Course nullLevelCourse = Course.builder().id(30L).level(null).build();
        Lesson n2TitleLesson = Lesson.builder().course(nullLevelCourse).title("Ôn tập N2").build(); n2TitleLesson.setId(301L);
        when(lessonRepository.findById(301L)).thenReturn(Optional.of(n2TitleLesson));
        when(exerciseRepository.findByLessonId(301L)).thenReturn(Optional.empty());
        when(exerciseRepository.save(any())).thenAnswer(i -> {
            Exercise saved = i.getArgument(0);
            if (saved.getExerciseId() == null) saved.setExerciseId(301L);
            return saved;
        });
        when(quizQuestionRepository.save(any())).thenAnswer(i -> {
            Question sq = i.getArgument(0);
            sq.setId(600L);
            return sq;
        });
        qSvc.seedQuizQuestionsForLesson(301L);

        // Lesson with null title & N4 level
        Course n4Course = Course.builder().id(31L).level("N4").build();
        Lesson nullTitleLesson = Lesson.builder().course(n4Course).title(null).build(); nullTitleLesson.setId(302L);
        when(lessonRepository.findById(302L)).thenReturn(Optional.of(nullTitleLesson));
        when(exerciseRepository.findByLessonId(302L)).thenReturn(Optional.empty());
        qSvc.seedQuizQuestionsForLesson(302L);
    }

    @Test
    void courseRegistrationServiceImpl_allRemainingBranches() {
        CourseRegistrationServiceImpl regSvc = new CourseRegistrationServiceImpl(
                registrationRepository, courseRepository, userRepository, new CoursePriceCalculator(), null);
        try {
            var f = CourseRegistrationServiceImpl.class.getDeclaredField("learningScheduleRepository");
            f.setAccessible(true);
            f.set(regSvc, learningScheduleRepository);
        } catch (Exception ignored) {}

        User u = User.builder().email("u@jeps.edu.vn").currentJlptLevel(null).build(); u.setId(1L);
        Course c = Course.builder().id(10L).level(null).status("ACTIVE").price(100000.0).enrollmentCount(null).build();

        assertThatThrownBy(() -> regSvc.registerCourse(1L, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> regSvc.registerCourse(1L, new CourseRegistrationRequest())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> regSvc.createPendingRegistration(1L, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> regSvc.createPendingRegistration(1L, new CourseRegistrationRequest())).isInstanceOf(IllegalArgumentException.class);

        when(userRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(u));
        when(courseRepository.findById(10L)).thenReturn(Optional.of(c));
        CourseRegistration pending = CourseRegistration.builder().user(u).course(c).status(CourseRegistration.STATUS_PENDING_PAYMENT).build();
        pending.setId(5L);
        when(registrationRepository.findForUpdateByUserIdAndCourseId(1L, 10L)).thenReturn(Optional.of(pending));
        assertThat(regSvc.createPendingRegistration(1L, CourseRegistrationRequest.builder().courseId(10L).build())).isSameAs(pending);

        assertThat(regSvc.getRegistrationById(null, 5L)).isNull();
        assertThat(regSvc.getRegistrationById(1L, null)).isNull();
        when(registrationRepository.findByIdAndUserIdWithCourse(5L, 1L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> regSvc.getPendingRegistrationForUpdate(1L, 5L)).isInstanceOf(SecurityException.class);

        when(registrationRepository.findByIdAndUserIdWithCourse(5L, 1L)).thenReturn(Optional.of(pending));
        when(registrationRepository.findForUpdateByIdAndUserIdAndCourseId(5L, 1L, 10L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> regSvc.getPendingRegistrationForUpdate(1L, 5L)).isInstanceOf(SecurityException.class);

        CourseRegistration active = CourseRegistration.builder().user(u).course(c).status(CourseRegistration.STATUS_ACTIVE).build();
        when(registrationRepository.findForUpdateByIdAndUserIdAndCourseId(5L, 1L, 10L)).thenReturn(Optional.of(active));
        assertThatThrownBy(() -> regSvc.getPendingRegistrationForUpdate(1L, 5L)).isInstanceOf(IllegalStateException.class);

        when(registrationRepository.findForUpdateByIdAndUserIdAndCourseId(5L, 1L, 10L)).thenReturn(Optional.of(pending));
        assertThat(regSvc.getPendingRegistrationForUpdate(1L, 5L)).isSameAs(pending);

        // completePaidRegistration edge cases
        assertThatThrownBy(() -> regSvc.completePaidRegistration(1L, 10L, 5L, null, "SEPAY"))
                .isInstanceOf(IllegalArgumentException.class);
        when(registrationRepository.findForUpdateByIdAndUserIdAndCourseId(99L, 1L, 10L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> regSvc.completePaidRegistration(1L, 10L, 99L, BigDecimal.TEN, "SEPAY"))
                .isInstanceOf(SecurityException.class);

        CourseRegistration nullStatus = CourseRegistration.builder().user(u).course(c).status(null).build();
        when(registrationRepository.findForUpdateByIdAndUserIdAndCourseId(6L, 1L, 10L)).thenReturn(Optional.of(nullStatus));
        assertThatThrownBy(() -> regSvc.completePaidRegistration(1L, 10L, 6L, BigDecimal.TEN, "SEPAY"))
                .isInstanceOf(IllegalStateException.class);

        CourseRegistration completed = CourseRegistration.builder().user(u).course(c).status(CourseRegistration.STATUS_COMPLETED).build();
        when(registrationRepository.findForUpdateByIdAndUserIdAndCourseId(7L, 1L, 10L)).thenReturn(Optional.of(completed));
        assertThat(regSvc.completePaidRegistration(1L, 10L, 7L, BigDecimal.TEN, "SEPAY")).isSameAs(completed);

        // completePaidRegistration activating pending with null course level, null enrollmentCount, existing LP
        when(LearningScheduleRepository.findFirstByUserIdAndCourseIdOrderByScheduledDateDescIdDesc(1L, 10L))
                .thenReturn(Optional.of(LearningSchedule.builder().id(1L).build()));
        when(registrationRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        when(courseRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        assertThat(regSvc.completePaidRegistration(1L, 10L, 5L, BigDecimal.valueOf(100000), "SEPAY").getStatus())
                .isEqualTo(CourseRegistration.STATUS_ACTIVE);

        // ensureFreeRegistrationForAccess null & missing user
        assertThat(regSvc.ensureFreeRegistrationForAccess(null, 10L)).isEmpty();
        assertThat(regSvc.ensureFreeRegistrationForAccess(1L, null)).isEmpty();
        when(userRepository.findByIdForUpdate(2L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> regSvc.ensureFreeRegistrationForAccess(2L, 10L)).isInstanceOf(NoSuchElementException.class);

        // isPublicCourse with status PUBLIC and null
        Course pubCourse = Course.builder().id(11L).status("PUBLIC").price(0.0).build();
        when(courseRepository.findById(11L)).thenReturn(Optional.of(pubCourse));
        when(registrationRepository.findByUserIdAndCourseId(1L, 11L)).thenReturn(Optional.empty());
        when(LearningScheduleRepository.findFirstByUserIdAndCourseIdOrderByScheduledDateDescIdDesc(1L, 11L))
                .thenReturn(Optional.empty());
        assertThat(regSvc.ensureFreeRegistrationForAccess(1L, 11L)).isPresent();

        Course nullStatusCourse = Course.builder().id(12L).status(null).price(0.0).build();
        when(courseRepository.findById(12L)).thenReturn(Optional.of(nullStatusCourse));
        assertThat(regSvc.ensureFreeRegistrationForAccess(1L, 12L)).isEmpty();
    }

    @Test
    void flashcardController_andLessonProgress_remainingBranches() throws Exception {
        var fcService = mock(com.jeps.modules.flashcard.service.FlashcardService.class);
        var fcCtrl = new com.jeps.modules.flashcard.controller.FlashcardController(
                fcService, lessonRepository, new com.fasterxml.jackson.databind.ObjectMapper());
        User u = User.builder().email("u@jeps.edu.vn").build(); u.setId(1L);
        var auth = new org.springframework.security.authentication.TestingAuthenticationToken("u@jeps.edu.vn", null);
        var fcUserRepoField = com.jeps.modules.flashcard.controller.FlashcardController.class.getDeclaredField("userRepository");
        fcUserRepoField.setAccessible(true);
        fcUserRepoField.set(fcCtrl, userRepository);
        when(userRepository.findByEmailIgnoreCase("u@jeps.edu.vn")).thenReturn(Optional.of(u));

        // list with tab=null, detail with lessonId=null, createForm with blank level & null deckName
        when(fcService.getSystemFlashcardDecks(any(), any())).thenReturn(List.of());
        when(fcService.getUserFlashcardDecks(any(), any(), eq(1L))).thenReturn(List.of());
        when(fcService.getStatistics(1L)).thenReturn(Map.of());
        assertThat(fcCtrl.list(null, null, null, auth, new ExtendedModelMap())).isEqualTo("pages/flashcard/list");

        var cardNoLesson = com.jeps.modules.flashcard.entity.Flashcard.builder().flashcardId(1L).lessonId(null).vocabulary("V").meaning("M").build();
        when(fcService.getFlashcardById(1L)).thenReturn(cardNoLesson);
        assertThat(fcCtrl.detail(1L, new ExtendedModelMap())).isEqualTo("pages/flashcard/detail");
        when(lessonRepository.findAll()).thenReturn(List.of());
        assertThat(fcCtrl.createForm(null, " ", null, new ExtendedModelMap())).isEqualTo("pages/flashcard/form");

        // review null id
        assertThat(fcCtrl.updateReviewStatus(new com.jeps.modules.flashcard.dto.FlashcardReviewRequest(null, "MASTERED")).getStatusCode().value())
                .isEqualTo(400);

        // importBulk blank payload & mixed valid/invalid lines with blank deckName
        var ra = new org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap();
        assertThat(fcCtrl.importBulk(" ", "N5", " ", null, auth, ra)).isEqualTo("redirect:/flashcards/create");
        assertThat(fcCtrl.importBulk("[{\"vocabulary\":\"\",\"meaning\":\"M\"},{\"vocabulary\":\"Valid\",\"meaning\":\"M\"}]", " ", "N5", null, auth, ra))
                .isEqualTo("redirect:/flashcards?tab=user");

        // deckEditForm with blank jlptLevel & card having N3 level
        var deckCard = com.jeps.modules.flashcard.entity.Flashcard.builder().flashcardId(2L).jlptLevel("N3").build();
        when(fcService.getDeckCards("Deck", 1L)).thenReturn(List.of(deckCard));
        assertThat(fcCtrl.deckEditForm("Deck", "", auth, new ExtendedModelMap())).isEqualTo("pages/flashcard/deck-edit");

        // deckEditSubmit with deletedCardIdsStr containing valid + empty + non-numeric, and empty cardsPayload
        assertThat(fcCtrl.deckEditSubmit("Deck", "NewDeck", "N5", null, "[]", "10, ,bad", auth, ra))
                .isEqualTo("redirect:/flashcards?tab=user");
        assertThat(fcCtrl.deckEditSubmit("Deck", "NewDeck", "N5", null, " ", null, auth, ra))
                .isEqualTo("redirect:/flashcards?tab=user");

        // LessonProgressServiceImpl remaining branches
        var regSvc = mock(com.jeps.modules.course.service.CourseRegistrationService.class);
        var lpSvc = new com.jeps.modules.learningschedule.service.impl.LessonProgressServiceImpl(
                LearningScheduleRepository, registrationRepository, lessonRepository, regSvc, new com.fasterxml.jackson.databind.ObjectMapper());
        Course c = Course.builder().id(10L).title("N4").build();
        Lesson l1 = Lesson.builder().course(c).title("L1").orderIndex(1).build(); l1.setId(101L);
        Lesson l2 = Lesson.builder().course(c).title("L2").orderIndex(2).build(); l2.setId(102L);
        CourseRegistration regNoCourse = CourseRegistration.builder().user(u).course(null).status(CourseRegistration.STATUS_ACTIVE).progressPercent(null).build();
        when(registrationRepository.findForUpdateByUserIdAndCourseId(1L, 10L)).thenReturn(Optional.of(regNoCourse));
        when(lessonRepository.findById(102L)).thenReturn(Optional.of(l2));
        when(LearningScheduleRepository.findForUpdateByUserIdAndCourseId(1L, 10L)).thenReturn(List.of());
        when(LearningScheduleRepository.findFirstByUserIdAndCourseIdOrderByScheduledDateDescIdDesc(1L, 10L)).thenReturn(Optional.empty());
        when(LearningScheduleRepository.findFirstByUserIdOrderByScheduledDateDescIdDesc(1L)).thenReturn(Optional.empty());
        when(LearningScheduleRepository.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
        when(lessonRepository.findByCourseIdOrderByOrderIndexAsc(10L)).thenReturn(List.of(l1, l2));
        when(registrationRepository.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
        assertThat(lpSvc.markLessonCompleted(1L, 10L, 102L)).isTrue();

        // markLessonCompleted when LP already has lesson with status != COMPLETED and completedAt == null, plus legacyInferredCount > 0
        LearningSchedule existingLp = LearningSchedule.builder().id(5L).userId(1L).courseId(10L)
                .lessonProgress("{\"legacyInferredCount\":1,\"lessons\":[{\"lessonId\":101,\"status\":\"IN_PROGRESS\"}]}").build();
        when(LearningScheduleRepository.findForUpdateByUserIdAndCourseId(1L, 10L)).thenReturn(List.of(existingLp));
        when(lessonRepository.findById(101L)).thenReturn(Optional.of(l1));
        assertThat(lpSvc.markLessonCompleted(1L, 10L, 101L)).isTrue();

        // getCompletedLessonIds(4-arg) with null/empty list & legacyInferredCount < inferredFromPercent & numeric JSON
        assertThat(lpSvc.getCompletedLessonIds(1L, 10L, null, 50)).isEmpty();
        when(regSvc.isUserEnrolled(1L, 10L)).thenReturn(true);
        LearningSchedule lpNum = LearningSchedule.builder().id(6L).userId(1L).courseId(10L).lessonProgress("123").build();
        when(LearningScheduleRepository.findFirstByUserIdAndCourseIdOrderByScheduledDateDescIdDesc(1L, 10L)).thenReturn(Optional.of(lpNum));
        when(registrationRepository.findByUserIdAndCourseId(1L, 10L)).thenReturn(Optional.of(CourseRegistration.builder().progressPercent(50).build()));
        when(lessonRepository.countByCourseId(10L)).thenReturn(2);
        assertThat(lpSvc.getCompletedLessonIds(1L, 10L, List.of(l1, l2), 50)).contains(101L);

        LearningSchedule lpLowLegacy = LearningSchedule.builder().id(7L).userId(1L).courseId(10L)
                .lessonProgress("{\"legacyInferredCount\":0,\"lessons\":[]}").build();
        when(LearningScheduleRepository.findFirstByUserIdAndCourseIdOrderByScheduledDateDescIdDesc(1L, 10L)).thenReturn(Optional.of(lpLowLegacy));
        assertThat(lpSvc.getLessonProgress(1L, 10L).getLegacyInferredCount()).isEqualTo(1);
    }

    @Test
    void courseRecommendation_andFlashcardService_branchBoost() {
        // CourseRecommendationServiceImpl switch & null branches
        var recSvc = new com.jeps.modules.course.service.impl.CourseRecommendationServiceImpl(
                courseRepository, registrationRepository, userRepository);
        Course cN5 = Course.builder().id(1L).level("N5").status("PUBLISHED").price(0.0).enrollmentCount(10).build();
        Course cN4 = Course.builder().id(2L).level("N4").status("PUBLISHED").price(100000.0).enrollmentCount(5).build();
        Course cN3 = Course.builder().id(3L).level("N3").status("PUBLISHED").price(200000.0).enrollmentCount(3).build();
        Course cN2 = Course.builder().id(4L).level("N2").status("PUBLISHED").price(300000.0).enrollmentCount(2).build();
        Course cN1 = Course.builder().id(5L).level("N1").status("PUBLISHED").price(400000.0).enrollmentCount(1).build();
        when(courseRepository.findByStatusOrderByCreatedAtDesc("PUBLISHED")).thenReturn(List.of(cN5, cN4, cN3, cN2, cN1));

        for (String lvl : List.of("N5", "N4", "N3", "N2", "N1", "OTHER")) {
            var res = com.jeps.modules.exam.dto.ExamResultResponse.builder()
                    .jlptLevel(lvl)
                    .percentage(null)
                    .weakestSkill("Kanji")
                    .strongestSkill("Reading")
                    .build();
            assertThat(recSvc.getRecommendationsFromExamResult(res, null, null, "NO", null)).isNotNull();
            assertThat(recSvc.getRecommendationsFromExamResult(res, 1L, lvl, "YES", lvl)).isNotNull();
        }
        // Empty examResult jlptLevel & blank assignedLevel
        var emptyRes = com.jeps.modules.exam.dto.ExamResultResponse.builder().jlptLevel(" ").percentage(BigDecimal.valueOf(40)).build();
        assertThat(recSvc.getRecommendationsFromExamResult(emptyRes, null, " ", "NO", " ")).isNotNull();

        // FlashcardServiceImpl system decks: all JLPT levels + withoutLesson + lesson with description
        var fcRepo = mock(com.jeps.modules.flashcard.repository.FlashcardRepository.class);
        var fcSvc = new com.jeps.modules.flashcard.service.FlashcardServiceImpl(fcRepo, lessonRepository);
        Lesson lDesc = Lesson.builder().title("LDesc").description("Has desc").sectionName("Sec").course(cN3).build(); lDesc.setId(30L);
        Lesson lNoCourse = Lesson.builder().title("LNoCourse").description(" ").sectionName(null).course(null).build(); lNoCourse.setId(31L);
        when(lessonRepository.findAllById(any())).thenReturn(List.of(lDesc, lNoCourse));

        var fc1 = com.jeps.modules.flashcard.entity.Flashcard.builder().flashcardId(1L).lessonId(30L).jlptLevel("N3").vocabulary("A").reading("a").meaning("m").reviewStatus("NEW").isCustom(false).build();
        var fc2 = com.jeps.modules.flashcard.entity.Flashcard.builder().flashcardId(2L).lessonId(31L).jlptLevel("N2").vocabulary("B").reading("b").meaning("m").reviewStatus("REVIEWING").isCustom(false).build();
        var fc3 = com.jeps.modules.flashcard.entity.Flashcard.builder().flashcardId(3L).lessonId(99L).jlptLevel("N1").vocabulary("C").reading("c").meaning("m").reviewStatus("MASTERED").isCustom(false).build();
        var fc4 = com.jeps.modules.flashcard.entity.Flashcard.builder().flashcardId(4L).lessonId(98L).jlptLevel("XYZ").vocabulary("D").reading("d").meaning("m").reviewStatus("NEW").isCustom(false).build();
        var fcNoLesson = com.jeps.modules.flashcard.entity.Flashcard.builder().flashcardId(5L).lessonId(null).jlptLevel("N5").vocabulary("E").reading("e").meaning("m").reviewStatus("NEW").isCustom(false).build();
        when(fcRepo.findAll()).thenReturn(List.of(fc1, fc2, fc3, fc4, fcNoLesson));
        assertThat(fcSvc.getSystemFlashcardDecks(null, null)).hasSize(5);

        // updateDeckInfo & deleteDeck with non-blank names
        var fcCustom = com.jeps.modules.flashcard.entity.Flashcard.builder().flashcardId(6L).creatorId(1L).isCustom(true).customDeckName("Old").build();
        when(fcRepo.findByCustomDeckName("Old")).thenReturn(List.of(fcCustom));
        when(fcRepo.findByCustomDeckNameIgnoreCase("New")).thenReturn(List.of(fcCustom));
        when(fcRepo.saveAll(any())).thenAnswer(i -> i.getArgument(0));
        assertThat(fcSvc.updateDeckInfo("Old", "New", "N4", 1L)).isEqualTo(1);
        assertThat(fcSvc.deleteDeck("New", 1L)).isEqualTo(1);
    }

    @Test
    void smallClasses_andCourseRecommendation_branch100() {
        // CourseViewHelper line 52 (unlocked == false)
        Set<Long> unlocked = new HashSet<>();
        Map<Long, ExamPrerequisiteResult> prereqMap = new HashMap<>();
        Lesson examWithId = Lesson.builder().lessonType("EXAM").examId(56L).build();
        when(examService.checkExamPrerequisites(56L, 1L)).thenReturn(
                ExamPrerequisiteResult.builder().unlocked(false).build());
        CourseViewHelper.populateExamPrerequisites(examService, 1L, List.of(examWithId), null, null, unlocked, prereqMap);
        assertThat(unlocked).isEmpty();

        // CourseServiceImpl line 50 (false branch: list.size() < limit)
        Course c1 = Course.builder().id(1L).title("C1").build();
        Course c2 = Course.builder().id(2L).title("C2").build();
        Course c3 = Course.builder().id(3L).title("C3").build();
        CourseServiceImpl courseSvc = new CourseServiceImpl(courseRepository, lessonRepository);
        when(courseRepository.findTop3ByLevelAndStatusAndIdNot("N5", "PUBLISHED", 1L))
                .thenReturn(new ArrayList<>(List.of(c2)));
        when(courseRepository.findByStatusOrderByCreatedAtDesc("PUBLISHED"))
                .thenReturn(List.of(c3, c1));
        assertThat(courseSvc.getOtherCourses(1L, "N5", 3)).containsExactly(c2, c3);

        // CourseRegistrationServiceImpl lines 230, 232, 252, 265
        CourseRegistrationServiceImpl regSvc = new CourseRegistrationServiceImpl(
                registrationRepository, courseRepository, userRepository, new CoursePriceCalculator(), null);
        try {
            var f = CourseRegistrationServiceImpl.class.getDeclaredField("learningScheduleRepository");
            f.setAccessible(true);
            f.set(regSvc, learningScheduleRepository);
        } catch (Exception ignored) {}
        User blankLevelUser = User.builder().email("b@jeps.edu.vn").currentJlptLevel("   ").build(); blankLevelUser.setId(2L);
        Course blankLevelCourse = Course.builder().id(20L).level("   ").status("PUBLISHED").price(0.0).build();
        Course draftCourse = Course.builder().id(21L).level("N5").status("DRAFT").price(0.0).build();
        when(userRepository.findByIdForUpdate(2L)).thenReturn(Optional.of(blankLevelUser));
        when(courseRepository.findById(20L)).thenReturn(Optional.of(blankLevelCourse));
        when(courseRepository.findById(21L)).thenReturn(Optional.of(draftCourse));
        when(registrationRepository.findByUserIdAndCourseId(2L, 20L)).thenReturn(Optional.empty());
        when(LearningScheduleRepository.findFirstByUserIdAndCourseIdOrderByScheduledDateDescIdDesc(2L, 20L)).thenReturn(Optional.empty());
        when(registrationRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        when(courseRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        assertThat(regSvc.ensureFreeRegistrationForAccess(2L, 20L)).isPresent();
        assertThat(regSvc.ensureFreeRegistrationForAccess(2L, 21L)).isEmpty();

        // CourseRecommendationServiceImpl exhaustive branch coverage
        var recSvc = new com.jeps.modules.course.service.impl.CourseRecommendationServiceImpl(
                courseRepository, registrationRepository, userRepository);
        assertThat(recSvc.getRecommendationsForLearner(null)).isNotNull();
        when(userRepository.findById(99L)).thenReturn(Optional.empty());
        assertThat(recSvc.getRecommendationsForLearner(99L)).isNotNull();

        User uBlank = User.builder().currentJlptLevel("  ").targetJlptLevel("  ").build(); uBlank.setId(3L);
        when(userRepository.findById(3L)).thenReturn(Optional.of(uBlank));
        Course cComp = Course.builder().id(101L).level("N5").featured(false)
                .title("Khóa N5 tổng hợp").shortDescription("luyện đề").coveredSkills("kanji,vocab").status("PUBLISHED").enrollmentCount(10).build();
        Course cFeat = Course.builder().id(102L).level("N5").featured(true)
                .title("Khóa Kanji N5").shortDescription("thực chiến").coveredSkills("hán tự").status("PUBLISHED").enrollmentCount(20).build();
        Course cRead = Course.builder().id(103L).level("N4").featured(false)
                .title("Khóa đọc hiểu format JLPT").shortDescription(null).coveredSkills(null).status("PUBLISHED").enrollmentCount(5).build();
        Course cListen = Course.builder().id(104L).level("N4").featured(false)
                .title("Khóa nghe listening N4").shortDescription("").coveredSkills("").status("PUBLISHED").enrollmentCount(1).build();
        CourseRegistration regCompleted = CourseRegistration.builder().course(cComp).status(CourseRegistration.STATUS_COMPLETED).build();
        CourseRegistration regCancelled = CourseRegistration.builder().course(cFeat).status(CourseRegistration.STATUS_CANCELLED).build();
        CourseRegistration regNullCourse = CourseRegistration.builder().course(null).status(CourseRegistration.STATUS_ACTIVE).build();
        when(registrationRepository.findByUserIdWithCourse(3L))
                .thenReturn(List.of(regCompleted, regCancelled, regNullCourse));
        when(courseRepository.findByStatusOrderByCreatedAtDesc("PUBLISHED"))
                .thenReturn(List.of(cComp, cFeat, cRead, cListen));
        assertThat(recSvc.getRecommendationsForLearner(3L)).isNotEmpty();

        // SkillScoreDto branches (canonicalSkills + skillBreakdown)
        var sNotAssessed = com.jeps.modules.exam.dto.ExamResultResponse.SkillScoreDto.builder().totalQuestions(0).status("NOT_ASSESSED").build();
        var sNotAssessed2 = com.jeps.modules.exam.dto.ExamResultResponse.SkillScoreDto.builder().totalQuestions(5).status("NOT_ASSESSED").build();
        var sBelowMin = com.jeps.modules.exam.dto.ExamResultResponse.SkillScoreDto.builder().totalQuestions(5).status("WEAK")
                .belowMinimum(true).percentage(null).skillName(" ").skillGroup("Hán tự").build();
        var sLowPct = com.jeps.modules.exam.dto.ExamResultResponse.SkillScoreDto.builder().totalQuestions(5).status("WEAK")
                .belowMinimum(false).percentage(BigDecimal.valueOf(40)).skillName("Ngữ pháp").skillGroup("Grammar").build();
        var sOk = com.jeps.modules.exam.dto.ExamResultResponse.SkillScoreDto.builder().totalQuestions(5).status("GOOD")
                .belowMinimum(false).percentage(BigDecimal.valueOf(85)).skillName("Đọc hiểu").build();
        when(registrationRepository.existsEligibleByUserIdAndCourseId(eq(3L), anyLong())).thenReturn(true);

        var resCanonical = com.jeps.modules.exam.dto.ExamResultResponse.builder()
                .jlptLevel("N5").percentage(BigDecimal.valueOf(70))
                .canonicalSkills(List.of(sNotAssessed, sNotAssessed2, sBelowMin, sLowPct, sOk))
                .build();
        assertThat(recSvc.getRecommendationsFromExamResult(resCanonical, 3L, "N5", "YES", "N5")).isNotNull();

        var resBreakdown = com.jeps.modules.exam.dto.ExamResultResponse.builder()
                .jlptLevel("N5").percentage(BigDecimal.valueOf(70))
                .canonicalSkills(List.of())
                .skillBreakdown(List.of(sLowPct, sOk))
                .build();
        for (String wSkill : List.of("chữ hán", "từ vựng", "vocab", "grammar", "đọc", "reading", "nghe", "listening", "other")) {
            resBreakdown.setWeakestSkill(wSkill);
            assertThat(recSvc.getRecommendationsFromExamResult(resBreakdown, 3L, "N5", "NO", "N4")).isNotNull();
        }
    }

    @Test
    void flashcardServiceImpl_branch100() {
        var fcRepo = mock(com.jeps.modules.flashcard.repository.FlashcardRepository.class);
        var fcSvc = new com.jeps.modules.flashcard.service.FlashcardServiceImpl(fcRepo, lessonRepository);
        when(fcRepo.save(any())).thenAnswer(i -> i.getArgument(0));
        lenient().when(fcRepo.saveAll(any())).thenAnswer(i -> i.getArgument(0));

        // createFlashcard null/blank fields + non-blank fields
        fcSvc.createFlashcard(com.jeps.modules.flashcard.dto.FlashcardRequest.builder()
                .vocabulary(null).meaning(null).frontContent(" ").backContent(" ").jlptLevel(" ").reviewStatus(" ").customDeckName(" ").build(), null);
        fcSvc.createFlashcard(com.jeps.modules.flashcard.dto.FlashcardRequest.builder()
                .vocabulary("V").meaning("M").frontContent("F").backContent("B").jlptLevel("N3").reviewStatus("MASTERED").customDeckName("Deck1").build(), 1L);

        // updateFlashcard null/blank vs non-blank
        var existing = com.jeps.modules.flashcard.entity.Flashcard.builder().flashcardId(1L).creatorId(1L).build();
        when(fcRepo.findById(1L)).thenReturn(Optional.of(existing));
        fcSvc.updateFlashcard(1L, com.jeps.modules.flashcard.dto.FlashcardRequest.builder()
                .vocabulary("V2").meaning("M2").frontContent(null).backContent(null).jlptLevel(" ").reviewStatus(" ").build());
        fcSvc.updateFlashcard(1L, com.jeps.modules.flashcard.dto.FlashcardRequest.builder()
                .vocabulary("V2").meaning("M2").frontContent("F").backContent("B").jlptLevel("N2").reviewStatus("REVIEWING").build());

        // updateReviewStatus null & getPracticeFlashcards deckName + limit + level=ALL + null status
        fcSvc.updateReviewStatus(1L, null);
        var cardNullStatus = com.jeps.modules.flashcard.entity.Flashcard.builder()
                .flashcardId(2L).vocabulary("Kanji").reading(null).meaning(null).jlptLevel(null).reviewStatus(null).isCustom(false).build();
        var cardMastered = com.jeps.modules.flashcard.entity.Flashcard.builder()
                .flashcardId(3L).vocabulary("V").reading("r").meaning("m").jlptLevel("N5").reviewStatus("MASTERED").isCustom(true).creatorId(1L).customDeckName("D1").build();
        when(fcRepo.findByCustomDeckName("D1")).thenReturn(List.of(cardMastered));
        assertThat(fcSvc.getPracticeFlashcards("ALL", null, "D1", 1)).hasSize(1);
        when(fcRepo.findAll()).thenReturn(List.of(cardNullStatus, cardMastered));
        assertThat(fcSvc.getPracticeFlashcards("N5", null, " ", 0)).isNotNull();

        // getStatistics with user + getUserFlashcardDecks with customDeckName=null, lessonId!=null, lessonId==null, keyword filter
        when(lessonRepository.findAllById(any())).thenReturn(List.of());
        var userLessonCard = com.jeps.modules.flashcard.entity.Flashcard.builder()
                .flashcardId(4L).lessonId(88L).creatorId(1L).isCustom(true).customDeckName(" ").jlptLevel(null).vocabulary("Sakura").reading("sakura").meaning("Hoa").reviewStatus("NEW").build();
        var userFreeCard = com.jeps.modules.flashcard.entity.Flashcard.builder()
                .flashcardId(5L).lessonId(null).creatorId(1L).isCustom(true).customDeckName(null).jlptLevel(null).vocabulary(null).reading(null).meaning(null).reviewStatus("REVIEWING").build();
        var otherUserCard = com.jeps.modules.flashcard.entity.Flashcard.builder()
                .flashcardId(6L).lessonId(null).creatorId(2L).isCustom(true).customDeckName("Other").jlptLevel("N5").vocabulary("X").meaning("Y").reviewStatus("MASTERED").build();
        when(fcRepo.findAll()).thenReturn(List.of(cardNullStatus, cardMastered, userLessonCard, userFreeCard, otherUserCard));
        assertThat(fcSvc.getStatistics(1L)).containsKey("total");
        assertThat(fcSvc.getUserFlashcardDecks("sakura", "ALL", 1L)).isNotEmpty();
        assertThat(fcSvc.getUserFlashcardDecks("hoa", "N4", 1L)).isNotEmpty();
        assertThat(fcSvc.getUserFlashcardDecks("nomatch", null, null)).isEmpty();

        // saveFullDeck edge branches (null deletedCardIds, non-null delId, blank vocab, existing card owned by another user, same deckName)
        lenient().when(fcRepo.findByCustomDeckName("Same")).thenReturn(List.of());
        when(fcRepo.findById(6L)).thenReturn(Optional.of(otherUserCard));
        fcSvc.saveFullDeck("Same", " ", " ", null, 1L,
                List.of(
                        com.jeps.modules.flashcard.dto.FlashcardRequest.builder().vocabulary(null).meaning("M").build(),
                        com.jeps.modules.flashcard.dto.FlashcardRequest.builder().vocabulary("V").meaning(null).build(),
                        com.jeps.modules.flashcard.dto.FlashcardRequest.builder().flashcardId(6L).vocabulary("V").meaning("M").build()
                ),
                Arrays.asList(null, 6L));
        fcSvc.saveFullDeck(null, "NewD", "N5", null, null, null, List.of());

        // deleteDeck null deckName & null creatorId
        assertThat(fcSvc.deleteDeck(null, 1L)).isZero();
        when(fcRepo.findByCustomDeckNameIgnoreCase("Other")).thenReturn(List.of(otherUserCard));
        assertThat(fcSvc.deleteDeck("Other", null)).isEqualTo(1);
    }

    @Test
    void controllers_branch100() throws Exception {
        // QuizController remaining reachable branches: line 42 (lesson==null?), 69 (lessonId!=null, userId==null)
        QuizController quizCtrl = new QuizController(quizService, lessonRepository, userRepository);
        assertThat(quizCtrl.doQuiz(5L, null, null, null, new MockHttpSession(), new ExtendedModelMap()))
                .isEqualTo("redirect:/auth/login?continue=/quiz/do?lessonId=5");

        // QuizServiceImpl remaining reachable branches: q==null && qb!=null in submitQuiz & getResult
        QuizServiceImpl qSvc = new QuizServiceImpl(exerciseRepository, quizQuestionRepository, exerciseQuestionRepository,
                exerciseResultRepository, exerciseResultDetailRepository, lessonRepository, questionBankRepository);
        Exercise ex = Exercise.builder().exerciseId(1L).lessonId(7L).build();
        when(exerciseRepository.findById(1L)).thenReturn(Optional.of(ex));
        ExerciseQuestion eqQbOnly = ExerciseQuestion.builder().exerciseId(1L).questionId(11L).questionOrder(1).build();
        QuestionBank qbOnly = QuestionBank.builder().questionId(11L).questionText("QB").explanation("Exp").category("Cat").jlptLevel("N5").audioUrl("a.mp3").build();
        when(exerciseQuestionRepository.findByExerciseIdOrderByQuestionOrderAsc(1L)).thenReturn(List.of(eqQbOnly));
        when(quizQuestionRepository.findByIdIn(List.of(11L))).thenReturn(List.of());
        when(questionBankRepository.findByQuestionIdIn(List.of(11L))).thenReturn(List.of(qbOnly));
        when(exerciseResultRepository.save(any())).thenAnswer(i -> { ExerciseResult r = i.getArgument(0); r.setId(88L); return r; });
        assertThat(qSvc.submitQuiz(1L, 1L, Map.of(11L, "A")).getCorrectCount()).isZero();
        ExerciseResult er = ExerciseResult.builder().exerciseId(1L).userId(1L).score(0).build(); er.setId(88L);
        when(exerciseResultRepository.findById(88L)).thenReturn(Optional.of(er));
        when(exerciseResultDetailRepository.findByExerciseResultId(88L))
                .thenReturn(List.of(ExerciseResultDetail.builder().exerciseResultId(88L).questionId(11L).isCorrect(false).build()));
        assertThat(qSvc.getResult(88L)).isNotNull();

        // FlashcardController remaining reachable branches
        var fcService = mock(com.jeps.modules.flashcard.service.FlashcardService.class);
        var fcCtrl = new com.jeps.modules.flashcard.controller.FlashcardController(
                fcService, lessonRepository, new com.fasterxml.jackson.databind.ObjectMapper());
        User u = User.builder().email("u@jeps.edu.vn").build(); u.setId(1L);
        var auth = new org.springframework.security.authentication.TestingAuthenticationToken("u@jeps.edu.vn", null);
        var fcUserRepoField = com.jeps.modules.flashcard.controller.FlashcardController.class.getDeclaredField("userRepository");
        fcUserRepoField.setAccessible(true);
        fcUserRepoField.set(fcCtrl, userRepository);
        when(userRepository.findByEmailIgnoreCase("u@jeps.edu.vn")).thenReturn(Optional.of(u));
        when(lessonRepository.findAll()).thenReturn(List.of());
        assertThat(fcCtrl.createForm(null, null, "MyDeck", new ExtendedModelMap())).isEqualTo("pages/flashcard/form");
        assertThat(fcCtrl.updateReviewStatus(null).getStatusCode().value()).isEqualTo(400);
        var ra = new org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap();
        assertThat(fcCtrl.importBulk(null, "D", "N5", null, auth, ra)).isEqualTo("redirect:/flashcards/create");
        assertThat(fcCtrl.importBulk("[{\"vocabulary\":\"Valid\",\"meaning\":\"\"}]", null, "N5", null, auth, ra))
                .isEqualTo("redirect:/flashcards?tab=user");
        assertThat(fcCtrl.importBulk("[{\"vocabulary\":\"Valid\",\"meaning\":\"M\"}]", null, "N5", null, auth, ra))
                .isEqualTo("redirect:/flashcards?tab=user");
        when(fcService.getDeckCards("Deck", 1L)).thenReturn(List.of(
                com.jeps.modules.flashcard.entity.Flashcard.builder().flashcardId(2L).jlptLevel(null).build(),
                com.jeps.modules.flashcard.entity.Flashcard.builder().flashcardId(3L).jlptLevel(" ").build()));
        assertThat(fcCtrl.deckEditForm("Deck", "", auth, new ExtendedModelMap())).isEqualTo("pages/flashcard/deck-edit");
        assertThat(fcCtrl.deckEditSubmit("Deck", "NewDeck", "N5", null, "[]", "  ", auth, ra))
                .isEqualTo("redirect:/flashcards?tab=user");

        // LearnerCourseController remaining branches
        var courseSvc = mock(com.jeps.modules.course.service.CourseService.class);
        var regSvc = mock(com.jeps.modules.course.service.CourseRegistrationService.class);
        var recSvc = mock(com.jeps.modules.course.service.CourseRecommendationService.class);
        var matSvc = mock(StudyMaterialService.class);
        var fcRepo = mock(com.jeps.modules.flashcard.repository.FlashcardRepository.class);
        var lpSvc = mock(com.jeps.modules.learningschedule.service.LessonProgressService.class);
        var ldsSvc = mock(com.jeps.modules.manager.lessons.service.LessonDetailService.class);
        LearnerCourseController ctrl = new LearnerCourseController(
                courseSvc, new CoursePriceCalculator(), regSvc, recSvc, userRepository,
                lessonRepository, registrationRepository, matSvc, fcRepo, lpSvc, examService, ldsSvc);
        Principal p = () -> "u@jeps.edu.vn";
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("currentUser", u);

        Course pubCourse = Course.builder().id(10L).title("N5").status("PUBLISHED").price(100000.0).build();
        Course activeCourse = Course.builder().id(11L).title("N4").status("ACTIVE").price(0.0).build();
        Course draftCourse = Course.builder().id(12L).title("Draft").status("DRAFT").price(100000.0).build();
        Course nullStatusCourse = Course.builder().id(13L).title("Null").status(null).price(0.0).build();
        when(courseSvc.getCourseById(10L)).thenReturn(pubCourse);
        when(courseSvc.getCourseById(11L)).thenReturn(activeCourse);
        when(courseSvc.getCourseById(12L)).thenReturn(draftCourse);
        when(courseSvc.getCourseById(13L)).thenReturn(nullStatusCourse);

        // viewLessonList with PENDING_PAYMENT redirect, null progressPercent, 100% progress, null course in reg
        CourseRegistration pendingReg = CourseRegistration.builder().user(u).course(pubCourse).status(CourseRegistration.STATUS_PENDING_PAYMENT).progressPercent(null).build();
        pendingReg.setId(50L);
        CourseRegistration nullCourseReg = CourseRegistration.builder().user(u).course(null).status(CourseRegistration.STATUS_ACTIVE).progressPercent(null).build();
        CourseRegistration doneReg = CourseRegistration.builder().user(u).course(activeCourse).status(CourseRegistration.STATUS_ACTIVE).progressPercent(100).build();
        when(regSvc.isUserEnrolled(1L, 10L)).thenReturn(false);
        when(regSvc.getRegistration(1L, 10L)).thenReturn(pendingReg);
        when(regSvc.getUserRegistrations(1L)).thenReturn(List.of(nullCourseReg, pendingReg));
        when(courseSvc.getCourseLessons(10L)).thenReturn(List.of());
        when(courseSvc.groupLessonsBySection(any())).thenReturn(Map.of());
        lenient().when(lpSvc.getCompletedLessonIds(anyLong(), anyLong())).thenReturn(Set.of());
        lenient().when(lpSvc.getCompletedLessonIds(anyLong(), anyLong(), any(), anyInt())).thenReturn(Set.of());
        assertThat(ctrl.viewLessonList(10L, p, session, new ExtendedModelMap(), ra))
                .isEqualTo("redirect:/learning/courses/10/register");

        when(regSvc.isUserEnrolled(1L, 11L)).thenReturn(true);
        when(regSvc.getUserRegistrations(1L)).thenReturn(List.of(doneReg));
        when(courseSvc.getCourseLessons(11L)).thenReturn(List.of());
        assertThat(ctrl.viewLessonList(11L, p, session, new ExtendedModelMap(), ra)).isEqualTo("pages/learning/lesson-list");

        // viewStudyMaterials with access denied, DOCS/SLIDE/VIDEO, inactive/draft/freePreview lessons
        when(regSvc.isUserEnrolled(1L, 12L)).thenReturn(false);
        assertThat(ctrl.viewStudyMaterials(12L, null, null, null, null, p, session, new ExtendedModelMap(), ra))
                .isEqualTo("redirect:/courses/12");

        Lesson lDocs = Lesson.builder().course(activeCourse).status("ACTIVE").build(); lDocs.setId(1L);
        Lesson lInactive = Lesson.builder().course(activeCourse).status("INACTIVE").build(); lInactive.setId(2L);
        Lesson lDraftFree = Lesson.builder().course(draftCourse).status("ACTIVE").isFreePreview(true).build(); lDraftFree.setId(3L);
        Lesson lNullCourse = Lesson.builder().course(null).status("ACTIVE").build(); lNullCourse.setId(4L);
        StudyMaterial m1 = new StudyMaterial(); m1.setLessonId(1L); m1.setMaterialType("DOCS");
        StudyMaterial m2 = new StudyMaterial(); m2.setLessonId(2L); m2.setMaterialType("SLIDE");
        StudyMaterial m3 = new StudyMaterial(); m3.setLessonId(3L); m3.setMaterialType("VIDEO");
        StudyMaterial m4 = new StudyMaterial(); m4.setLessonId(4L); m4.setMaterialType("DOCS");
        when(matSvc.searchMaterials(any(), any(), any(), any())).thenReturn(List.of(m1, m2, m3, m4));
        when(lessonRepository.findAllById(any())).thenReturn(List.of(lDocs, lInactive, lDraftFree, lNullCourse));
        when(regSvc.getUserRegistrations(1L)).thenReturn(List.of(nullCourseReg, doneReg));
        assertThat(ctrl.viewStudyMaterials(null, null, null, null, null, p, session, new ExtendedModelMap(), ra))
                .isEqualTo("pages/learning/materials");

        // studyLesson with courseId=null, mismatched courseId, PENDING_PAYMENT, INACTIVE lesson, last lesson, milestone exam
        Lesson lMilestone = Lesson.builder().course(pubCourse).status("ACTIVE").lessonType("EXAM").examId(null).build(); lMilestone.setId(20L);
        Lesson lFirst = Lesson.builder().course(pubCourse).status("ACTIVE").orderIndex(1).build(); lFirst.setId(19L);
        when(lessonRepository.findById(20L)).thenReturn(Optional.of(lMilestone));
        when(regSvc.getUserRegistrations(1L)).thenReturn(List.of(pendingReg));
        assertThat(ctrl.studyLesson(20L, null, p, session, new ExtendedModelMap(), ra))
                .isEqualTo("redirect:/learning/courses/10/register");

        when(regSvc.isUserEnrolled(1L, 10L)).thenReturn(true);
        when(courseSvc.getCourseLessons(10L)).thenReturn(List.of(lFirst, lInactive, lMilestone));
        lenient().when(lpSvc.getCompletedLessonIds(anyLong(), anyLong())).thenReturn(Set.of());
        lenient().when(lpSvc.getCompletedLessonIds(anyLong(), anyLong(), any(), anyInt())).thenReturn(Set.of());
        assertThatThrownBy(() -> ctrl.studyLesson(20L, 999L, p, session, new ExtendedModelMap(), ra))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        assertThat(ctrl.studyLesson(20L, 10L, p, session, new ExtendedModelMap(), ra))
                .startsWith("redirect:");
        Lesson lNormal = Lesson.builder().course(pubCourse).status("ACTIVE").lessonType("VIDEO").orderIndex(2).build(); lNormal.setId(21L);
        when(lessonRepository.findById(21L)).thenReturn(Optional.of(lNormal));
        when(courseSvc.getCourseLessons(10L)).thenReturn(List.of(lFirst, lInactive, lNormal, lMilestone));
        lenient().when(lpSvc.getCompletedLessonIds(anyLong(), anyLong())).thenReturn(Set.of(19L));
        lenient().when(lpSvc.getCompletedLessonIds(anyLong(), anyLong(), any(), anyInt())).thenReturn(Set.of(19L));
        assertThat(ctrl.studyLesson(21L, 10L, p, session, new ExtendedModelMap(), ra))
                .isEqualTo("pages/learning/lesson-study");

        // completeLesson with PENDING_PAYMENT & un-enrolled free/paid
        when(regSvc.isUserEnrolled(1L, 10L)).thenReturn(false);
        assertThat(ctrl.completeLesson(20L, p, session, ra)).isEqualTo("redirect:/learning/courses/10/register");
        when(regSvc.getRegistration(1L, 10L)).thenReturn(null);
        lenient().when(regSvc.getUserRegistrations(1L)).thenReturn(List.of());
        assertThat(ctrl.completeLesson(20L, p, session, ra)).isEqualTo("redirect:/courses/10");

        // viewRecommendedCourses with null history, null examRecommendation
        when(examService.getLearnerExamHistory(1L)).thenReturn(null);
        lenient().when(recSvc.getRecommendationsFromExamResult(any(), any(), any(), any(), any())).thenReturn(null);
        assertThat(ctrl.viewRecommendedCourses(p, session, new ExtendedModelMap())).isEqualTo("pages/learning/recommended-courses");

        // registerCoursePage with existing ACTIVE vs PENDING_PAYMENT + pre-populated model + handleRegisterCourse DRAFT error
        when(regSvc.getRegistration(1L, 10L)).thenReturn(doneReg);
        assertThat(ctrl.registerCoursePage(10L, p, session, new ExtendedModelMap(), ra)).isEqualTo("redirect:/courses/10");
        when(regSvc.getRegistration(1L, 10L)).thenReturn(pendingReg);
        ExtendedModelMap preModel = new ExtendedModelMap();
        preModel.addAttribute("registrationRequest", new CourseRegistrationRequest());
        assertThat(ctrl.registerCoursePage(10L, p, session, preModel, ra)).isEqualTo("pages/learning/register-course");
        assertThat(ctrl.registerCoursePage(13L, p, session, new ExtendedModelMap(), ra)).isEqualTo("redirect:/courses");
        assertThat(ctrl.handleRegisterCourse(12L, CourseRegistrationRequest.builder().termsAccepted(true).build(),
                new org.springframework.validation.BeanPropertyBindingResult(new CourseRegistrationRequest(), "registrationRequest"),
                p, session, new ExtendedModelMap(), ra)).isEqualTo("pages/learning/register-course");
    }
}
