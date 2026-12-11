package com.jeps.modules.quiz;

import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.quiz.dto.QuizQuestionDto;
import com.jeps.modules.quiz.dto.QuizResultDto;
import com.jeps.modules.quiz.entity.*;
import com.jeps.modules.quiz.repository.*;
import com.jeps.modules.quiz.service.QuizServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.ZonedDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class QuizServiceImplTest {

    @Mock private QuizRepository quizRepository;
    @Mock private QuizQuestionRepository questionRepository;
    @Mock private QuizQuestionLinkRepository quizQuestionLinkRepository;
    @Mock private QuizResultRepository quizResultRepository;
    @Mock private QuizResultDetailRepository quizResultDetailRepository;
    @Mock private LessonRepository lessonRepository;

    @InjectMocks
    private QuizServiceImpl quizService;

    private Quiz exercise;

    @BeforeEach
    void setUp() {
        exercise = Quiz.builder()
                .quizId(1L)
                .lessonId(100L)
                .quizTitle("Bài tập trắc nghiệm: Hiragana")
                .totalQuestions(2)
                .passingScore(60)
                .status("PUBLISHED")
                .build();
    }

    // ── getOrCreateQuizForLesson ──

    @Test
    @DisplayName("getOrCreateQuizForLesson - null lessonId ném IllegalArgumentException")
    void getOrCreate_nullLessonId_throws() {
        assertThrows(IllegalArgumentException.class,
                () -> quizService.getOrCreateQuizForLesson(null));
    }

    @Test
    @DisplayName("getOrCreateQuizForLesson - exercise đã tồn tại và có câu hỏi → trả về luôn")
    void getOrCreate_existingWithQuestions_returnsImmediately() {
        when(quizRepository.findByLessonId(100L)).thenReturn(Optional.of(exercise));
        when(quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(1L))
                .thenReturn(List.of(new QuizQuestion(1L, 10L, 1)));

        Quiz result = quizService.getOrCreateQuizForLesson(100L);

        assertEquals(1L, result.getQuizId());
        verify(quizRepository, never()).save(any());
    }

    @Test
    @DisplayName("getOrCreateQuizForLesson - exercise tồn tại nhưng chưa có câu hỏi → seed")
    void getOrCreate_existingWithoutQuestions_seeds() {
        when(quizRepository.findByLessonId(100L)).thenReturn(Optional.of(exercise));
        when(quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(1L))
                .thenReturn(Collections.emptyList());
        // seed calls findByLessonId again internally
        when(lessonRepository.findById(100L)).thenReturn(Optional.empty());
        when(quizRepository.findByLessonId(100L)).thenReturn(Optional.of(exercise));
        // seed finds exercise already exists with no questions, creates seeds
        when(questionRepository.save(any())).thenAnswer(inv -> {
            Question q = inv.getArgument(0);
            q.setId(99L);
            return q;
        });
        when(quizQuestionLinkRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(quizRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Quiz result = quizService.getOrCreateQuizForLesson(100L);

        assertEquals(1L, result.getQuizId());
    }

    // ── getQuiz ──

    @Test
    @DisplayName("getQuiz - id tồn tại → trả về exercise")
    void getQuiz_found() {
        when(quizRepository.findById(1L)).thenReturn(Optional.of(exercise));

        Quiz result = quizService.getQuiz(1L);

        assertEquals("Bài tập trắc nghiệm: Hiragana", result.getQuizTitle());
    }

    @Test
    @DisplayName("getQuiz - id không tồn tại → 404")
    void getQuiz_notFound_throws404() {
        when(quizRepository.findById(999L)).thenReturn(Optional.empty());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> quizService.getQuiz(999L));
        assertEquals(404, ex.getStatusCode().value());
    }

    // ── getQuestionsForQuiz ──

    @Test
    @DisplayName("getQuestionsForQuiz - không có câu hỏi → empty list")
    void getQuestions_empty() {
        when(quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(1L))
                .thenReturn(Collections.emptyList());

        List<QuizQuestionDto> result = quizService.getQuestionsForQuiz(1L);

        assertTrue(result.isEmpty());
    }

    @Test
    @DisplayName("getQuestionsForQuiz - có câu hỏi với option → trả đúng DTO")
    void getQuestions_withQuestionAndOptions() {
        QuizQuestion eq = new QuizQuestion(1L, 10L, 1);
        Question q = Question.builder().id(10L).content("Nội dung?").category("Grammar").jlptLevel("N4")
                .options("[{\"key\":\"A\",\"text\":\"Đáp án A\"}]")
                .answerKey("[\"A\"]")
                .build();

        when(quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(1L)).thenReturn(List.of(eq));
        when(questionRepository.findByIdIn(List.of(10L))).thenReturn(List.of(q));

        List<QuizQuestionDto> result = quizService.getQuestionsForQuiz(1L);

        assertEquals(1, result.size());
        assertEquals("Nội dung?", result.get(0).getContent());
        assertEquals(1, result.get(0).getOptions().size());
        assertEquals("A", result.get(0).getOptions().get(0).getLabel());
    }

    @Test
    @DisplayName("getQuestionsForQuiz - bỏ liên kết nếu không có câu hỏi trong questions")
    void getQuestions_missingCanonicalQuestionIsSkipped() {
        QuizQuestion eq = new QuizQuestion(1L, 10L, 1);

        when(quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(1L)).thenReturn(List.of(eq));
        when(questionRepository.findByIdIn(List.of(10L))).thenReturn(Collections.emptyList());

        List<QuizQuestionDto> result = quizService.getQuestionsForQuiz(1L);

        assertTrue(result.isEmpty());
    }

    // ── submitQuiz ──

    @Test
    @DisplayName("submitQuiz - exercise không tồn tại → ném exception")
    void submitQuiz_exerciseNotFound_throws() {
        when(quizRepository.findById(999L)).thenReturn(Optional.empty());

        assertThrows(IllegalArgumentException.class,
                () -> quizService.submitQuiz(999L, 1L, Map.of()));
    }

    @Test
    @DisplayName("submitQuiz - trả lời đúng hết → passed = true, percentage = 100")
    void submitQuiz_allCorrect_passes() {
        QuizQuestion eq1 = new QuizQuestion(1L, 10L, 1);
        QuizQuestion eq2 = new QuizQuestion(1L, 11L, 2);
        Question q1 = Question.builder().id(10L).content("Q1")
                .options("[{\"key\":\"A\",\"text\":\"Đ1\"}]").answerKey("[\"A\"]").build();
        Question q2 = Question.builder().id(11L).content("Q2")
                .options("[{\"key\":\"B\",\"text\":\"Đ2\"}]").answerKey("[\"B\"]").build();

        when(quizRepository.findById(1L)).thenReturn(Optional.of(exercise));
        when(quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(1L)).thenReturn(List.of(eq1, eq2));
        when(questionRepository.findByIdIn(List.of(10L, 11L))).thenReturn(List.of(q1, q2));
        when(quizResultRepository.countByQuizIdAndUserId(1L, 5L)).thenReturn(0L);
        when(quizResultRepository.save(any())).thenAnswer(inv -> {
            QuizResult r = inv.getArgument(0);
            r.setQuizResultId(77L);
            return r;
        });
        when(lessonRepository.findById(100L)).thenReturn(Optional.of(lesson(100L, "Hiragana")));

        Map<Long, String> answers = Map.of(10L, "A", 11L, "B");
        QuizResultDto result = quizService.submitQuiz(1L, 5L, answers);

        assertTrue(result.isPassed());
        assertEquals(2, result.getCorrectCount());
        assertEquals(new BigDecimal("100.0"), result.getPercentage());
        assertEquals("PASSED", result.getResultStatus());
    }

    @Test
    @DisplayName("submitQuiz - trả lời sai hết → failed, percentage = 0")
    void submitQuiz_allWrong_fails() {
        QuizQuestion eq = new QuizQuestion(1L, 10L, 1);
        Question q = Question.builder().id(10L).content("Q1")
                .options("[{\"key\":\"A\",\"text\":\"Đúng\"},{\"key\":\"B\",\"text\":\"Sai\"}]")
                .answerKey("[\"A\"]").build();

        when(quizRepository.findById(1L)).thenReturn(Optional.of(exercise));
        when(quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(1L)).thenReturn(List.of(eq));
        when(questionRepository.findByIdIn(List.of(10L))).thenReturn(List.of(q));
        when(quizResultRepository.countByQuizIdAndUserId(1L, 5L)).thenReturn(0L);
        when(quizResultRepository.save(any())).thenAnswer(inv -> {
            QuizResult r = inv.getArgument(0);
            r.setQuizResultId(78L);
            return r;
        });
        when(lessonRepository.findById(100L)).thenReturn(Optional.empty());

        QuizResultDto result = quizService.submitQuiz(1L, 5L, Map.of(10L, "B"));

        assertFalse(result.isPassed());
        assertEquals(0, result.getCorrectCount());
        assertEquals("FAILED", result.getResultStatus());
    }

    @Test
    @DisplayName("submitQuiz - null answers map → tất cả unanswered")
    void submitQuiz_nullAnswers_allUnanswered() {
        QuizQuestion eq = new QuizQuestion(1L, 10L, 1);
        Question q = Question.builder().id(10L).content("Q1")
                .options("[{\"key\":\"A\",\"text\":\"Đ1\"}]").answerKey("[\"A\"]").build();

        when(quizRepository.findById(1L)).thenReturn(Optional.of(exercise));
        when(quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(1L)).thenReturn(List.of(eq));
        when(questionRepository.findByIdIn(List.of(10L))).thenReturn(List.of(q));
        when(quizResultRepository.countByQuizIdAndUserId(1L, 5L)).thenReturn(2L);
        when(quizResultRepository.save(any())).thenAnswer(inv -> {
            QuizResult r = inv.getArgument(0);
            r.setQuizResultId(79L);
            return r;
        });
        when(lessonRepository.findById(100L)).thenReturn(Optional.empty());

        QuizResultDto result = quizService.submitQuiz(1L, 5L, null);

        assertEquals(0, result.getCorrectCount());
        assertFalse(result.isPassed());
    }

    // ── getResult ──

    @Test
    @DisplayName("getResult - resultId không tồn tại → ném exception")
    void getResult_notFound_throws() {
        when(quizResultRepository.findById(999L)).thenReturn(Optional.empty());

        assertThrows(IllegalArgumentException.class,
                () -> quizService.getResult(999L));
    }

    @Test
    @DisplayName("getResult - kết quả tồn tại → trả đúng review data")
    void getResult_found_returnsFullDto() {
        QuizResult savedResult = QuizResult.builder()
                .quizResultId(77L)
                .quizId(1L)
                .userId(5L)
                .attemptNumber(1)
                .score(10)
                .percentage(new BigDecimal("100.0"))
                .resultStatus("PASSED")
                .feedback("Xuất sắc!")
                .submittedDate(ZonedDateTime.now())
                .build();

        QuizResultDetail detail = QuizResultDetail.builder()
                .quizResultId(77L)
                .questionId(10L)
                .selectedOption("A")
                .isCorrect(true)
                .build();

        Question q = Question.builder().id(10L).content("Q1").category("Grammar")
                .options("[{\"key\":\"A\",\"text\":\"Đ1\"}]").answerKey("[\"A\"]").build();

        when(quizResultRepository.findById(77L)).thenReturn(Optional.of(savedResult));
        when(quizRepository.findById(1L)).thenReturn(Optional.of(exercise));
        when(lessonRepository.findById(100L)).thenReturn(Optional.of(lesson(100L, "Hiragana")));
        when(quizResultDetailRepository.findByQuizResultId(77L)).thenReturn(List.of(detail));
        when(questionRepository.findByIdIn(List.of(10L))).thenReturn(List.of(q));

        QuizResultDto result = quizService.getResult(77L);

        assertEquals(77L, result.getResultId());
        assertTrue(result.isPassed());
        assertEquals(1, result.getCorrectCount());
        assertEquals("Hiragana", result.getLessonTitle());
        assertEquals(1, result.getQuestions().size());
        assertTrue(result.getQuestions().get(0).isUserCorrect());
    }

    // ── getOrCreateQuizForLesson — new exercise creation ──

    @Test
    @DisplayName("getOrCreateQuizForLesson - không có exercise → tạo mới và seed")
    void getOrCreate_noExistingExercise_createsNewAndSeeds() {
        when(quizRepository.findByLessonId(200L)).thenReturn(Optional.empty());
        when(lessonRepository.findById(200L)).thenReturn(Optional.of(lesson(200L, "Katakana")));
        when(quizRepository.save(any())).thenAnswer(inv -> {
            Quiz e= inv.getArgument(0);
            e.setQuizId(50L);
            return e;
        });
        // seed path: findByLessonId returns the newly saved exercise
        when(quizRepository.findByLessonId(200L)).thenReturn(Optional.empty())
                .thenReturn(Optional.of(Quiz.builder().quizId(50L).lessonId(200L).totalQuestions(5).passingScore(60).status("PUBLISHED").build()));
        // seed internals
        when(quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(50L)).thenReturn(Collections.emptyList());
        when(questionRepository.save(any())).thenAnswer(inv -> {
            Question q = inv.getArgument(0);
            q.setId(99L);
            return q;
        });
        when(quizQuestionLinkRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Quiz result = quizService.getOrCreateQuizForLesson(200L);

        assertNotNull(result);
        verify(quizRepository, atLeastOnce()).save(any());
    }

    @Test
    @DisplayName("getOrCreateQuizForLesson - có lesson → title chứa tên lesson")
    void getOrCreate_noExistingExercise_withLesson_usesLessonTitle() {
        when(quizRepository.findByLessonId(200L)).thenReturn(Optional.empty());
        when(lessonRepository.findById(200L)).thenReturn(Optional.of(lesson(200L, "Katakana")));
        List<Quiz> saved = new ArrayList<>();
        when(quizRepository.save(any())).thenAnswer(inv -> {
            Quiz e= inv.getArgument(0);
            if (e.getQuizId() == null) e.setQuizId(50L);
            saved.add(e);
            return e;
        });
        // seed calls findByLessonId again — returns the newly created exercise
        when(quizRepository.findByLessonId(200L)).thenReturn(Optional.empty());
        lenient().when(quizRepository.findByLessonId(200L)).thenReturn(Optional.empty());
        when(quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(50L)).thenReturn(Collections.emptyList());
        when(questionRepository.save(any())).thenAnswer(inv -> { Question q = inv.getArgument(0); q.setId(99L); return q; });
        when(quizQuestionLinkRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Quiz result = quizService.getOrCreateQuizForLesson(200L);

        assertTrue(result.getQuizTitle().contains("Katakana"));
    }

    @Test
    @DisplayName("getOrCreateQuizForLesson - lesson không tìm thấy → fallback title chứa lessonId")
    void getOrCreate_noExistingExercise_lessonNotFound_usesDefault() {
        when(quizRepository.findByLessonId(300L)).thenReturn(Optional.empty());
        when(lessonRepository.findById(300L)).thenReturn(Optional.empty());
        when(quizRepository.save(any())).thenAnswer(inv -> {
            Quiz e= inv.getArgument(0);
            if (e.getQuizId() == null) e.setQuizId(60L);
            return e;
        });
        when(quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(60L)).thenReturn(Collections.emptyList());
        when(questionRepository.save(any())).thenAnswer(inv -> { Question q = inv.getArgument(0); q.setId(99L); return q; });
        when(quizQuestionLinkRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Quiz result = quizService.getOrCreateQuizForLesson(300L);

        assertTrue(result.getQuizTitle().contains("300"));
    }

    @Test
    @DisplayName("getOrCreateQuizForLesson - exercise mới tạo có đúng defaults (totalQ=5, passingScore=60, PUBLISHED)")
    void getOrCreate_exerciseSavedWithCorrectDefaults() {
        when(quizRepository.findByLessonId(200L)).thenReturn(Optional.empty());
        when(lessonRepository.findById(200L)).thenReturn(Optional.of(lesson(200L, "Test")));
        List<Quiz> captured = new ArrayList<>();
        when(quizRepository.save(any())).thenAnswer(inv -> {
            Quiz e= inv.getArgument(0);
            captured.add(Quiz.builder()
                    .quizId(50L).lessonId(e.getLessonId())
                    .quizTitle(e.getQuizTitle())
                    .totalQuestions(e.getTotalQuestions())
                    .passingScore(e.getPassingScore())
                    .status(e.getStatus()).build());
            if (e.getQuizId() == null) e.setQuizId(50L);
            return e;
        });
        when(quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(50L)).thenReturn(Collections.emptyList());
        when(questionRepository.save(any())).thenAnswer(inv -> { Question q = inv.getArgument(0); q.setId(99L); return q; });
        when(quizQuestionLinkRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        quizService.getOrCreateQuizForLesson(200L);

        Quiz first = captured.get(0);
        assertEquals(5, first.getTotalQuestions());
        assertEquals(60, first.getPassingScore());
        assertEquals("PUBLISHED", first.getStatus());
    }

    // ── getQuestionsForQuiz — additional tests ──

    @Test
    @DisplayName("getQuestionsForQuiz - cả question lẫn bank null → bị skip")
    void getQuestions_bothQuestionAndBankNull_skipped() {
        QuizQuestion eq = new QuizQuestion(1L, 10L, 1);

        when(quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(1L)).thenReturn(List.of(eq));
        when(questionRepository.findByIdIn(List.of(10L))).thenReturn(Collections.emptyList());

        List<QuizQuestionDto> result = quizService.getQuestionsForQuiz(1L);

        assertTrue(result.isEmpty());
    }

    @Test
    @DisplayName("getQuestionsForQuiz - 3 câu hỏi → trả về đúng thứ tự")
    void getQuestions_multipleQuestionsOrdered() {
        QuizQuestion eq1 = new QuizQuestion(1L, 10L, 1);
        QuizQuestion eq2 = new QuizQuestion(1L, 11L, 2);
        QuizQuestion eq3 = new QuizQuestion(1L, 12L, 3);
        Question q1 = Question.builder().id(10L).content("Q1").build();
        Question q2 = Question.builder().id(11L).content("Q2").build();
        Question q3 = Question.builder().id(12L).content("Q3").build();

        when(quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(1L)).thenReturn(List.of(eq1, eq2, eq3));
        when(questionRepository.findByIdIn(List.of(10L, 11L, 12L))).thenReturn(List.of(q1, q2, q3));

        List<QuizQuestionDto> result = quizService.getQuestionsForQuiz(1L);

        assertEquals(3, result.size());
        assertEquals(1, result.get(0).getOrderIndex());
        assertEquals(2, result.get(1).getOrderIndex());
        assertEquals(3, result.get(2).getOrderIndex());
        assertEquals("Q1", result.get(0).getContent());
        assertEquals("Q3", result.get(2).getContent());
    }

    @Test
    @DisplayName("getQuestionsForQuiz - audioUrl lấy từ Question")
    void getQuestions_audioUrlFromQuestion() {
        QuizQuestion eq = new QuizQuestion(1L, 10L, 1);
        Question q = Question.builder().id(10L).content("Q1").audioUrl("/audio/q1.mp3").build();

        when(quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(1L)).thenReturn(List.of(eq));
        when(questionRepository.findByIdIn(List.of(10L))).thenReturn(List.of(q));

        List<QuizQuestionDto> result = quizService.getQuestionsForQuiz(1L);

        assertEquals("/audio/q1.mp3", result.get(0).getAudioUrl());
    }

    @Test
    @DisplayName("getQuestionsForQuiz - không tự bổ sung audio ngoài questions")
    void getQuestions_audioUrlComesOnlyFromQuestion() {
        QuizQuestion eq = new QuizQuestion(1L, 10L, 1);
        Question q = Question.builder().id(10L).content("Q1").audioUrl(null).build();

        when(quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(1L)).thenReturn(List.of(eq));
        when(questionRepository.findByIdIn(List.of(10L))).thenReturn(List.of(q));

        List<QuizQuestionDto> result = quizService.getQuestionsForQuiz(1L);

        assertNull(result.get(0).getAudioUrl());
    }

    @Test
    @DisplayName("getQuestionsForQuiz - options được map đúng label")
    void getQuestions_optionsSortedByLabel() {
        QuizQuestion eq = new QuizQuestion(1L, 10L, 1);
        Question q = Question.builder().id(10L).content("Q1")
                .options("[{\"key\":\"A\",\"text\":\"Opt A\"},{\"key\":\"B\",\"text\":\"Opt B\"},{\"key\":\"C\",\"text\":\"Opt C\"}]")
                .answerKey("[\"A\"]").build();

        when(quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(1L)).thenReturn(List.of(eq));
        when(questionRepository.findByIdIn(List.of(10L))).thenReturn(List.of(q));

        List<QuizQuestionDto> result = quizService.getQuestionsForQuiz(1L);

        assertEquals(3, result.get(0).getOptions().size());
        assertEquals("A", result.get(0).getOptions().get(0).getLabel());
        assertEquals("B", result.get(0).getOptions().get(1).getLabel());
        assertEquals("C", result.get(0).getOptions().get(2).getLabel());
    }

    @Test
    @DisplayName("getQuestionsForQuiz - explanation lấy từ Question")
    void getQuestions_explanationFromQuestion() {
        QuizQuestion eq = new QuizQuestion(1L, 10L, 1);
        Question q = Question.builder().id(10L).content("Q1").explanation("Giải thích từ question").build();

        when(quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(1L)).thenReturn(List.of(eq));
        when(questionRepository.findByIdIn(List.of(10L))).thenReturn(List.of(q));

        List<QuizQuestionDto> result = quizService.getQuestionsForQuiz(1L);

        assertEquals("Giải thích từ question", result.get(0).getExplanation());
    }

    @Test
    @DisplayName("getQuestionsForQuiz - không tự bổ sung giải thích ngoài questions")
    void getQuestions_explanationComesOnlyFromQuestion() {
        QuizQuestion eq = new QuizQuestion(1L, 10L, 1);
        Question q = Question.builder().id(10L).content("Q1").explanation(null).build();

        when(quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(1L)).thenReturn(List.of(eq));
        when(questionRepository.findByIdIn(List.of(10L))).thenReturn(List.of(q));

        List<QuizQuestionDto> result = quizService.getQuestionsForQuiz(1L);

        assertNull(result.get(0).getExplanation());
    }

    // ── submitQuiz — additional tests ──

    @Test
    @DisplayName("submitQuiz - 1/3 đúng (33%) < 60% → FAILED")
    void submitQuiz_partialCorrect_belowThreshold_fails() {
        Quiz ex3 = Quiz.builder().quizId(2L).lessonId(100L).totalQuestions(3).passingScore(60).status("PUBLISHED").build();
        QuizQuestion eq1 = new QuizQuestion(2L, 10L, 1);
        QuizQuestion eq2 = new QuizQuestion(2L, 11L, 2);
        QuizQuestion eq3 = new QuizQuestion(2L, 12L, 3);
        Question q1 = Question.builder().id(10L).content("Q1").options("[{\"key\":\"A\",\"text\":\"Đ1\"}]").answerKey("[\"A\"]").build();
        Question q2 = Question.builder().id(11L).content("Q2").options("[{\"key\":\"B\",\"text\":\"Đ2\"}]").answerKey("[\"B\"]").build();
        Question q3 = Question.builder().id(12L).content("Q3").options("[{\"key\":\"C\",\"text\":\"Đ3\"}]").answerKey("[\"C\"]").build();

        when(quizRepository.findById(2L)).thenReturn(Optional.of(ex3));
        when(quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(2L)).thenReturn(List.of(eq1, eq2, eq3));
        when(questionRepository.findByIdIn(List.of(10L, 11L, 12L))).thenReturn(List.of(q1, q2, q3));
        when(quizResultRepository.countByQuizIdAndUserId(2L, 5L)).thenReturn(0L);
        when(quizResultRepository.save(any())).thenAnswer(inv -> { QuizResult r = inv.getArgument(0); r.setQuizResultId(80L); return r; });
        when(lessonRepository.findById(100L)).thenReturn(Optional.empty());

        QuizResultDto result = quizService.submitQuiz(2L, 5L, Map.of(10L, "A", 11L, "X", 12L, "X"));

        assertFalse(result.isPassed());
        assertEquals(1, result.getCorrectCount());
        assertEquals("FAILED", result.getResultStatus());
    }

    @Test
    @DisplayName("submitQuiz - 2/3 đúng (67%) >= 60% → PASSED")
    void submitQuiz_partialCorrect_aboveThreshold_passes() {
        Quiz ex3 = Quiz.builder().quizId(2L).lessonId(100L).totalQuestions(3).passingScore(60).status("PUBLISHED").build();
        QuizQuestion eq1 = new QuizQuestion(2L, 10L, 1);
        QuizQuestion eq2 = new QuizQuestion(2L, 11L, 2);
        QuizQuestion eq3 = new QuizQuestion(2L, 12L, 3);
        Question q1 = Question.builder().id(10L).content("Q1").options("[{\"key\":\"A\",\"text\":\"Đ1\"}]").answerKey("[\"A\"]").build();
        Question q2 = Question.builder().id(11L).content("Q2").options("[{\"key\":\"B\",\"text\":\"Đ2\"}]").answerKey("[\"B\"]").build();
        Question q3 = Question.builder().id(12L).content("Q3").options("[{\"key\":\"C\",\"text\":\"Đ3\"}]").answerKey("[\"C\"]").build();

        when(quizRepository.findById(2L)).thenReturn(Optional.of(ex3));
        when(quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(2L)).thenReturn(List.of(eq1, eq2, eq3));
        when(questionRepository.findByIdIn(List.of(10L, 11L, 12L))).thenReturn(List.of(q1, q2, q3));
        when(quizResultRepository.countByQuizIdAndUserId(2L, 5L)).thenReturn(0L);
        when(quizResultRepository.save(any())).thenAnswer(inv -> { QuizResult r = inv.getArgument(0); r.setQuizResultId(81L); return r; });
        when(lessonRepository.findById(100L)).thenReturn(Optional.empty());

        QuizResultDto result = quizService.submitQuiz(2L, 5L, Map.of(10L, "A", 11L, "B", 12L, "X"));

        assertTrue(result.isPassed());
        assertEquals(2, result.getCorrectCount());
        assertEquals("PASSED", result.getResultStatus());
    }

    @Test
    @DisplayName("submitQuiz - đúng 60% → PASSED (boundary)")
    void submitQuiz_exactlyAtThreshold_passes() {
        Quiz ex5 = Quiz.builder().quizId(3L).lessonId(100L).totalQuestions(5).passingScore(60).status("PUBLISHED").build();
        List<QuizQuestion> eqs = new ArrayList<>();
        List<Question> qs = new ArrayList<>();
        Map<Long, String> answers = new HashMap<>();
        for (int i = 0; i < 5; i++) {
            long qId = 10L + i;
            eqs.add(new QuizQuestion(3L, qId, i + 1));
            qs.add(Question.builder().id(qId).content("Q" + i)
                    .options("[{\"key\":\"A\",\"text\":\"Đ\"}]").answerKey("[\"A\"]").build());
            if (i < 3) answers.put(qId, "A"); // 3/5 = 60%
        }
        List<Long> qIds = List.of(10L, 11L, 12L, 13L, 14L);

        when(quizRepository.findById(3L)).thenReturn(Optional.of(ex5));
        when(quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(3L)).thenReturn(eqs);
        when(questionRepository.findByIdIn(qIds)).thenReturn(qs);
        when(quizResultRepository.countByQuizIdAndUserId(3L, 5L)).thenReturn(0L);
        when(quizResultRepository.save(any())).thenAnswer(inv -> { QuizResult r = inv.getArgument(0); r.setQuizResultId(82L); return r; });
        when(lessonRepository.findById(100L)).thenReturn(Optional.empty());

        QuizResultDto result = quizService.submitQuiz(3L, 5L, answers);

        assertTrue(result.isPassed());
        assertEquals(3, result.getCorrectCount());
        assertEquals(new BigDecimal("60.0"), result.getPercentage());
    }

    @Test
    @DisplayName("submitQuiz - match bằng optionId → correct")
    void submitQuiz_matchByOptionId_isCorrect() {
        stubSingleQuestionSubmit();

        QuizResultDto result = quizService.submitQuiz(1L, 5L, Map.of(10L, "1001"));

        assertEquals(1, result.getCorrectCount());
        assertTrue(result.isPassed());
    }

    @Test
    @DisplayName("submitQuiz - match bằng optionText → correct")
    void submitQuiz_matchByOptionText_isCorrect() {
        stubSingleQuestionSubmit();

        QuizResultDto result = quizService.submitQuiz(1L, 5L, Map.of(10L, "Đáp án đúng"));

        assertEquals(1, result.getCorrectCount());
    }

    @Test
    @DisplayName("submitQuiz - match case insensitive label ('a' matches 'A')")
    void submitQuiz_matchByCaseInsensitiveLabel() {
        stubSingleQuestionSubmit();

        QuizResultDto result = quizService.submitQuiz(1L, 5L, Map.of(10L, "a"));

        assertEquals(1, result.getCorrectCount());
    }

    @Test
    @DisplayName("submitQuiz - empty string answer → not correct")
    void submitQuiz_emptyAnswerString_notCorrect() {
        stubSingleQuestionSubmit();

        QuizResultDto result = quizService.submitQuiz(1L, 5L, Map.of(10L, ""));

        assertEquals(0, result.getCorrectCount());
    }

    @Test
    @DisplayName("submitQuiz - whitespace-only answer → trimmed to empty → not correct")
    void submitQuiz_whitespaceOnlyAnswer_trimmedToEmpty() {
        stubSingleQuestionSubmit();

        QuizResultDto result = quizService.submitQuiz(1L, 5L, Map.of(10L, "   "));

        assertEquals(0, result.getCorrectCount());
    }

    @Test
    @DisplayName("submitQuiz - 3 câu đúng → score = 30")
    void submitQuiz_scoreIs10PerCorrect() {
        Quiz ex3 = Quiz.builder().quizId(2L).lessonId(100L).totalQuestions(3).passingScore(60).status("PUBLISHED").build();
        QuizQuestion eq1 = new QuizQuestion(2L, 10L, 1);
        QuizQuestion eq2 = new QuizQuestion(2L, 11L, 2);
        QuizQuestion eq3 = new QuizQuestion(2L, 12L, 3);
        Question q1 = Question.builder().id(10L).content("Q1").options("[{\"key\":\"A\",\"text\":\"Đ1\"}]").answerKey("[\"A\"]").build();
        Question q2 = Question.builder().id(11L).content("Q2").options("[{\"key\":\"A\",\"text\":\"Đ2\"}]").answerKey("[\"A\"]").build();
        Question q3 = Question.builder().id(12L).content("Q3").options("[{\"key\":\"A\",\"text\":\"Đ3\"}]").answerKey("[\"A\"]").build();

        when(quizRepository.findById(2L)).thenReturn(Optional.of(ex3));
        when(quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(2L)).thenReturn(List.of(eq1, eq2, eq3));
        when(questionRepository.findByIdIn(List.of(10L, 11L, 12L))).thenReturn(List.of(q1, q2, q3));
        when(quizResultRepository.countByQuizIdAndUserId(2L, 5L)).thenReturn(0L);
        when(quizResultRepository.save(any())).thenAnswer(inv -> { QuizResult r = inv.getArgument(0); r.setQuizResultId(83L); return r; });
        when(lessonRepository.findById(100L)).thenReturn(Optional.empty());

        QuizResultDto result = quizService.submitQuiz(2L, 5L, Map.of(10L, "A", 11L, "A", 12L, "A"));

        assertEquals(30, result.getScore());
    }

    @Test
    @DisplayName("submitQuiz - 1/3 đúng → percentage = 33.3 (HALF_UP)")
    void submitQuiz_percentageRoundedHalfUp() {
        Quiz ex3 = Quiz.builder().quizId(2L).lessonId(100L).totalQuestions(3).passingScore(60).status("PUBLISHED").build();
        QuizQuestion eq1 = new QuizQuestion(2L, 10L, 1);
        QuizQuestion eq2 = new QuizQuestion(2L, 11L, 2);
        QuizQuestion eq3 = new QuizQuestion(2L, 12L, 3);
        Question q1 = Question.builder().id(10L).content("Q1").options("[{\"key\":\"A\",\"text\":\"Đ1\"}]").answerKey("[\"A\"]").build();
        Question q2 = Question.builder().id(11L).content("Q2").options("[{\"key\":\"B\",\"text\":\"Đ2\"}]").answerKey("[\"B\"]").build();
        Question q3 = Question.builder().id(12L).content("Q3").options("[{\"key\":\"C\",\"text\":\"Đ3\"}]").answerKey("[\"C\"]").build();

        when(quizRepository.findById(2L)).thenReturn(Optional.of(ex3));
        when(quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(2L)).thenReturn(List.of(eq1, eq2, eq3));
        when(questionRepository.findByIdIn(List.of(10L, 11L, 12L))).thenReturn(List.of(q1, q2, q3));
        when(quizResultRepository.countByQuizIdAndUserId(2L, 5L)).thenReturn(0L);
        when(quizResultRepository.save(any())).thenAnswer(inv -> { QuizResult r = inv.getArgument(0); r.setQuizResultId(84L); return r; });
        when(lessonRepository.findById(100L)).thenReturn(Optional.empty());

        QuizResultDto result = quizService.submitQuiz(2L, 5L, Map.of(10L, "A", 11L, "X", 12L, "X"));

        assertEquals(new BigDecimal("33.3"), result.getPercentage());
    }

    @Test
    @DisplayName("submitQuiz - failed → feedback chứa threshold percent")
    void submitQuiz_feedbackContainsThresholdWhenFailed() {
        stubSingleQuestionSubmit();

        QuizResultDto result = quizService.submitQuiz(1L, 5L, Map.of(10L, "WRONG"));

        assertFalse(result.isPassed());
        assertTrue(result.getFeedback().contains("60"));
    }

    @Test
    @DisplayName("submitQuiz - passed → feedback tích cực")
    void submitQuiz_feedbackIsPositiveWhenPassed() {
        stubSingleQuestionSubmit();

        QuizResultDto result = quizService.submitQuiz(1L, 5L, Map.of(10L, "A"));

        assertTrue(result.isPassed());
        assertTrue(result.getFeedback().contains("Xuất sắc"));
    }

    @Test
    @DisplayName("submitQuiz - attemptNumber = prior count + 1")
    void submitQuiz_attemptNumberIncrementsFromPriorAttempts() {
        Quiz ex1 = Quiz.builder().quizId(1L).lessonId(100L).totalQuestions(1).passingScore(60).status("PUBLISHED").build();
        QuizQuestion eq = new QuizQuestion(1L, 10L, 1);
        Question q = Question.builder().id(10L).content("Q1").options("[{\"key\":\"A\",\"text\":\"Đ\"}]").answerKey("[\"A\"]").build();

        when(quizRepository.findById(1L)).thenReturn(Optional.of(ex1));
        when(quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(1L)).thenReturn(List.of(eq));
        when(questionRepository.findByIdIn(List.of(10L))).thenReturn(List.of(q));
        when(quizResultRepository.countByQuizIdAndUserId(1L, 5L)).thenReturn(2L);
        when(quizResultRepository.save(any())).thenAnswer(inv -> {
            QuizResult r = inv.getArgument(0);
            assertEquals(3, r.getAttemptNumber());
            r.setQuizResultId(85L);
            return r;
        });
        when(lessonRepository.findById(100L)).thenReturn(Optional.empty());

        quizService.submitQuiz(1L, 5L, Map.of(10L, "A"));
    }

    @Test
    @DisplayName("submitQuiz - không có answer_key hợp lệ → không mặc định 'A' (correctLabel = null)")
    void submitQuiz_noCorrectOptionDefined_neverDefaultsToA() {
        Quiz ex1 = Quiz.builder().quizId(1L).lessonId(100L).totalQuestions(1).passingScore(60).status("PUBLISHED").build();
        QuizQuestion eq = new QuizQuestion(1L, 10L, 1);
        Question q = Question.builder().id(10L).content("Q1")
                .options("[{\"key\":\"A\",\"text\":\"Opt\"}]").answerKey("[]").build();

        when(quizRepository.findById(1L)).thenReturn(Optional.of(exercise));
        when(quizRepository.findById(1L)).thenReturn(Optional.of(ex1));
        when(quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(1L)).thenReturn(List.of(eq));
        when(questionRepository.findByIdIn(List.of(10L))).thenReturn(List.of(q));
        when(quizResultRepository.countByQuizIdAndUserId(1L, 5L)).thenReturn(0L);
        when(quizResultRepository.save(any())).thenAnswer(inv -> { QuizResult r = inv.getArgument(0); r.setQuizResultId(86L); return r; });
        when(lessonRepository.findById(100L)).thenReturn(Optional.empty());

        QuizResultDto result = quizService.submitQuiz(1L, 5L, Map.of(10L, "A"));

        assertNull(result.getQuestions().get(0).getCorrectLabel());
        assertFalse(result.getQuestions().get(0).isUserCorrect());
        assertEquals(0, result.getCorrectCount());
    }

    @Test
    @DisplayName("submitQuiz - unanswered question → review DTO selectedLabel null, detail entity 'NONE'")
    void submitQuiz_unansweredQuestion_detailHasNONE() {
        stubSingleQuestionSubmit();

        QuizResultDto result = quizService.submitQuiz(1L, 5L, Map.of());

        assertNull(result.getQuestions().get(0).getUserSelectedLabel());
        verify(quizResultDetailRepository).saveAll(argThat(details -> {
            List<QuizResultDetail> list = new ArrayList<>();
            details.forEach(list::add);
            return list.size() == 1 && "NONE".equals(list.get(0).getSelectedOption());
        }));
    }

    @Test
    @DisplayName("submitQuiz - lessonId null → lessonTitle = 'Bài học'")
    void submitQuiz_lessonIdNull_lessonTitleDefault() {
        Quiz exNoLesson = Quiz.builder().quizId(4L).lessonId(null).totalQuestions(1).passingScore(60).status("PUBLISHED").build();
        QuizQuestion eq = new QuizQuestion(4L, 10L, 1);
        Question q = Question.builder().id(10L).content("Q1").options("[{\"key\":\"A\",\"text\":\"Đ\"}]").answerKey("[\"A\"]").build();

        when(quizRepository.findById(4L)).thenReturn(Optional.of(exNoLesson));
        when(quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(4L)).thenReturn(List.of(eq));
        when(questionRepository.findByIdIn(List.of(10L))).thenReturn(List.of(q));
        when(quizResultRepository.countByQuizIdAndUserId(4L, 5L)).thenReturn(0L);
        when(quizResultRepository.save(any())).thenAnswer(inv -> { QuizResult r = inv.getArgument(0); r.setQuizResultId(87L); return r; });

        QuizResultDto result = quizService.submitQuiz(4L, 5L, Map.of(10L, "A"));

        assertEquals("Bài học", result.getLessonTitle());
    }

    @Test
    @DisplayName("submitQuiz - 0 câu hỏi → percentage = ZERO")
    void submitQuiz_zeroQuestions_percentageZero() {
        Quiz exEmpty = Quiz.builder().quizId(5L).lessonId(100L).totalQuestions(0).passingScore(60).status("PUBLISHED").build();

        when(quizRepository.findById(5L)).thenReturn(Optional.of(exEmpty));
        when(quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(5L)).thenReturn(Collections.emptyList());
        when(questionRepository.findByIdIn(Collections.emptyList())).thenReturn(Collections.emptyList());
        when(quizResultRepository.countByQuizIdAndUserId(5L, 5L)).thenReturn(0L);
        when(quizResultRepository.save(any())).thenAnswer(inv -> { QuizResult r = inv.getArgument(0); r.setQuizResultId(88L); return r; });
        when(lessonRepository.findById(100L)).thenReturn(Optional.empty());

        QuizResultDto result = quizService.submitQuiz(5L, 5L, Map.of());

        assertEquals(BigDecimal.ZERO, result.getPercentage());
        assertEquals(0, result.getCorrectCount());
    }

    @Test
    @DisplayName("submitQuiz - passingScore null → threshold mặc định 60")
    void submitQuiz_passingScoreNull_defaultsTo60() {
        Quiz exNullScore = Quiz.builder().quizId(6L).lessonId(100L).totalQuestions(1).passingScore(null).status("PUBLISHED").build();
        QuizQuestion eq = new QuizQuestion(6L, 10L, 1);
        Question q = Question.builder().id(10L).content("Q1").options("[{\"key\":\"A\",\"text\":\"Đ\"}]").answerKey("[\"A\"]").build();

        when(quizRepository.findById(6L)).thenReturn(Optional.of(exNullScore));
        when(quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(6L)).thenReturn(List.of(eq));
        when(questionRepository.findByIdIn(List.of(10L))).thenReturn(List.of(q));
        when(quizResultRepository.countByQuizIdAndUserId(6L, 5L)).thenReturn(0L);
        when(quizResultRepository.save(any())).thenAnswer(inv -> { QuizResult r = inv.getArgument(0); r.setQuizResultId(89L); return r; });
        when(lessonRepository.findById(100L)).thenReturn(Optional.empty());

        QuizResultDto result = quizService.submitQuiz(6L, 5L, Map.of(10L, "A"));

        assertTrue(result.isPassed());
        assertTrue(result.getFeedback().contains("Xuất sắc") || result.getFeedback().contains("60"));
    }

    @Test
    @DisplayName("submitQuiz - DTO trả về đầy đủ tất cả các field")
    void submitQuiz_returnedDtoHasAllFields() {
        stubSingleQuestionSubmit();

        QuizResultDto result = quizService.submitQuiz(1L, 5L, Map.of(10L, "A"));

        assertNotNull(result.getResultId());
        assertEquals(1L, result.getQuizId());
        assertEquals(5L, result.getUserId());
        assertNotNull(result.getSubmittedDate());
        assertNotNull(result.getQuestions());
        assertFalse(result.getQuestions().isEmpty());
        assertNotNull(result.getResultStatus());
        assertNotNull(result.getFeedback());
    }

    // ── getResult — additional tests ──

    @Test
    @DisplayName("getResult - exercise null → fallback exerciseTitle và lessonTitle")
    void getResult_exerciseNull_fallbackDefaults() {
        QuizResult savedResult = QuizResult.builder()
                .quizResultId(77L).quizId(999L).userId(5L).attemptNumber(1)
                .score(10).percentage(new BigDecimal("100.0")).resultStatus("PASSED").feedback("OK")
                .submittedDate(ZonedDateTime.now()).build();

        when(quizResultRepository.findById(77L)).thenReturn(Optional.of(savedResult));
        when(quizRepository.findById(999L)).thenReturn(Optional.empty());
        when(quizResultDetailRepository.findByQuizResultId(77L)).thenReturn(Collections.emptyList());
        when(questionRepository.findByIdIn(Collections.emptyList())).thenReturn(Collections.emptyList());

        QuizResultDto result = quizService.getResult(77L);

        assertEquals("Bài tập trắc nghiệm", result.getQuizTitle());
        assertEquals("Bài học", result.getLessonTitle());
    }

    @Test
    @DisplayName("getResult - lesson null → lessonTitle = 'Bài học'")
    void getResult_lessonNull_fallbackTitle() {
        QuizResult savedResult = QuizResult.builder()
                .quizResultId(77L).quizId(1L).userId(5L).attemptNumber(1)
                .score(10).percentage(new BigDecimal("100.0")).resultStatus("PASSED").feedback("OK")
                .submittedDate(ZonedDateTime.now()).build();

        when(quizResultRepository.findById(77L)).thenReturn(Optional.of(savedResult));
        when(quizRepository.findById(1L)).thenReturn(Optional.of(exercise));
        when(lessonRepository.findById(100L)).thenReturn(Optional.empty());
        when(quizResultDetailRepository.findByQuizResultId(77L)).thenReturn(Collections.emptyList());
        when(questionRepository.findByIdIn(Collections.emptyList())).thenReturn(Collections.emptyList());

        QuizResultDto result = quizService.getResult(77L);

        assertEquals("Bài học", result.getLessonTitle());
    }

    @Test
    @DisplayName("getResult - correctCount được tính từ details.isCorrect")
    void getResult_correctCountFromDetails() {
        QuizResult savedResult = QuizResult.builder()
                .quizResultId(77L).quizId(1L).userId(5L).score(20)
                .percentage(new BigDecimal("66.7")).resultStatus("PASSED").feedback("OK")
                .submittedDate(ZonedDateTime.now()).build();
        QuizResultDetail d1 = QuizResultDetail.builder().quizResultId(77L).questionId(10L).selectedOption("A").isCorrect(true).build();
        QuizResultDetail d2 = QuizResultDetail.builder().quizResultId(77L).questionId(11L).selectedOption("B").isCorrect(true).build();
        QuizResultDetail d3 = QuizResultDetail.builder().quizResultId(77L).questionId(12L).selectedOption("C").isCorrect(false).build();
        Question q1 = Question.builder().id(10L).content("Q1").build();
        Question q2 = Question.builder().id(11L).content("Q2").build();
        Question q3 = Question.builder().id(12L).content("Q3").build();

        when(quizResultRepository.findById(77L)).thenReturn(Optional.of(savedResult));
        when(quizRepository.findById(1L)).thenReturn(Optional.of(exercise));
        when(lessonRepository.findById(100L)).thenReturn(Optional.of(lesson(100L, "Bài")));
        when(quizResultDetailRepository.findByQuizResultId(77L)).thenReturn(List.of(d1, d2, d3));
        when(questionRepository.findByIdIn(List.of(10L, 11L, 12L))).thenReturn(List.of(q1, q2, q3));

        QuizResultDto result = quizService.getResult(77L);

        assertEquals(2, result.getCorrectCount());
        assertEquals(3, result.getQuestions().size());
    }

    @Test
    @DisplayName("getResult - PASSED string → passed=true, FAILED → false")
    void getResult_passedStatusFromResultString() {
        QuizResult failedResult = QuizResult.builder()
                .quizResultId(78L).quizId(1L).userId(5L).score(0)
                .percentage(BigDecimal.ZERO).resultStatus("FAILED").feedback("Thử lại")
                .submittedDate(ZonedDateTime.now()).build();

        when(quizResultRepository.findById(78L)).thenReturn(Optional.of(failedResult));
        when(quizRepository.findById(1L)).thenReturn(Optional.of(exercise));
        when(lessonRepository.findById(100L)).thenReturn(Optional.of(lesson(100L, "Bài")));
        when(quizResultDetailRepository.findByQuizResultId(78L)).thenReturn(Collections.emptyList());
        when(questionRepository.findByIdIn(Collections.emptyList())).thenReturn(Collections.emptyList());

        QuizResultDto result = quizService.getResult(78L);

        assertFalse(result.isPassed());
        assertEquals("FAILED", result.getResultStatus());
    }

    // ── seedQuizQuestionsForLesson — additional tests ──

    @Test
    @DisplayName("seed - bài học N2 tạo bộ câu hỏi N2 thay vì bộ mặc định")
    void seed_n2Lesson_usesN2QuestionSet() {
        Lesson n2Lesson = Lesson.builder().title("Ngữ pháp N2").course(Course.builder().level("N2").build()).build();
        n2Lesson.setId(200L);
        when(lessonRepository.findById(200L)).thenReturn(Optional.of(n2Lesson));
        Quiz n2Quiz = Quiz.builder().quizId(70L).lessonId(200L).build();
        when(quizRepository.findByLessonId(200L)).thenReturn(Optional.of(n2Quiz));
        when(quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(70L)).thenReturn(List.of());
        when(questionRepository.save(any())).thenAnswer(invocation -> {
            Question question = invocation.getArgument(0);
            question.setId(99L);
            return question;
        });
        when(quizQuestionLinkRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(quizRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        quizService.seedQuizQuestionsForLesson(200L);

        var questions = org.mockito.ArgumentCaptor.forClass(Question.class);
        verify(questionRepository, times(5)).save(questions.capture());
        assertTrue(questions.getAllValues().get(0).getContent().contains("困難"));
        assertTrue(questions.getAllValues().stream().allMatch(q -> "N2".equals(q.getJlptLevel())));
        assertEquals(5, n2Quiz.getTotalQuestions());
    }

    @Test
    @DisplayName("seed - lesson null → mặc định level N4")
    void seed_lessonNull_defaultsToN4() {
        when(lessonRepository.findById(999L)).thenReturn(Optional.empty());
        Quiz seedQuiz = Quiz.builder().quizId(70L).lessonId(999L).totalQuestions(5).passingScore(60).status("PUBLISHED").build();
        when(quizRepository.findByLessonId(999L)).thenReturn(Optional.of(seedQuiz));
        when(quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(70L)).thenReturn(Collections.emptyList());
        when(questionRepository.save(any())).thenAnswer(inv -> { Question q = inv.getArgument(0); q.setId(99L); assertEquals("N4", q.getJlptLevel()); return q; });
        when(quizQuestionLinkRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(quizRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        quizService.seedQuizQuestionsForLesson(999L);

        verify(questionRepository, times(5)).save(any());
    }

    @Test
    @DisplayName("seed - exercise đã có câu hỏi → return ngay, không seed")
    void seed_exerciseAlreadyHasQuestions_returnsImmediately() {
        when(lessonRepository.findById(100L)).thenReturn(Optional.of(lesson(100L, "Bài")));
        when(quizRepository.findByLessonId(100L)).thenReturn(Optional.of(exercise));
        when(quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(1L))
                .thenReturn(List.of(new QuizQuestion(1L, 10L, 1)));

        quizService.seedQuizQuestionsForLesson(100L);

        verify(questionRepository, never()).save(any());
    }

    @Test
    @DisplayName("seed - không có exercise → tạo mới rồi seed")
    void seed_createsExerciseWhenNoneExists() {
        when(lessonRepository.findById(400L)).thenReturn(Optional.of(lesson(400L, "Bài mới")));
        Quiz newEx = Quiz.builder().quizId(80L).lessonId(400L).totalQuestions(5).passingScore(60).status("PUBLISHED").build();
        when(quizRepository.findByLessonId(400L)).thenReturn(Optional.empty());
        when(quizRepository.save(any())).thenReturn(newEx);
        when(quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(80L)).thenReturn(Collections.emptyList());
        when(questionRepository.save(any())).thenAnswer(inv -> { Question q = inv.getArgument(0); q.setId(99L); return q; });
        when(quizQuestionLinkRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        quizService.seedQuizQuestionsForLesson(400L);

        verify(quizRepository, atLeastOnce()).save(any());
        verify(questionRepository, times(5)).save(any());
    }

    @Test
    @DisplayName("seed - lưu câu hỏi với JSON options và liên kết quiz")
    void seed_savesCanonicalQuestionsAndOptions() {
        when(lessonRepository.findById(100L)).thenReturn(Optional.empty());
        when(quizRepository.findByLessonId(100L)).thenReturn(Optional.of(exercise));
        when(quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(1L)).thenReturn(Collections.emptyList());
        when(questionRepository.save(any())).thenAnswer(inv -> {
            Question q = inv.getArgument(0);
            assertNotNull(q.getOptions());
            assertFalse(q.getOptions().contains("\"text\":\"\""));
            assertNotNull(q.getAnswerKey());
            q.setId(99L);
            return q;
        });
        when(quizQuestionLinkRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(quizRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        quizService.seedQuizQuestionsForLesson(100L);

        verify(questionRepository, times(5)).save(any());
        verify(quizQuestionLinkRepository, times(5)).save(any());
    }

    @Test
    @DisplayName("seed - cập nhật exercise.totalQuestions = seeds.size()")
    void seed_setsExerciseTotalQuestions() {
        when(lessonRepository.findById(100L)).thenReturn(Optional.empty());
        when(quizRepository.findByLessonId(100L)).thenReturn(Optional.of(exercise));
        when(quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(1L)).thenReturn(Collections.emptyList());
        when(questionRepository.save(any())).thenAnswer(inv -> { Question q = inv.getArgument(0); q.setId(99L); return q; });
        when(quizQuestionLinkRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(quizRepository.save(any())).thenAnswer(inv -> {
            Quiz e= inv.getArgument(0);
            assertEquals(5, e.getTotalQuestions());
            return e;
        });

        quizService.seedQuizQuestionsForLesson(100L);

        verify(quizRepository).save(any());
    }

    // ── NEW: additional edge cases ──

    @Test
    @DisplayName("submitQuiz - null userId → result vẫn được lưu với userId null")
    void submitQuiz_nullUserId_savedWithNullUserId() {
        Quiz ex1 = Quiz.builder().quizId(1L).lessonId(100L).totalQuestions(1).passingScore(60).status("PUBLISHED").build();
        QuizQuestion eq = new QuizQuestion(1L, 10L, 1);
        com.jeps.modules.quiz.entity.Question q = com.jeps.modules.quiz.entity.Question.builder().id(10L).content("Q1")
                .options("[{\"key\":\"A\",\"text\":\"Đáp án đúng\"}]").answerKey("[\"A\"]").build();

        when(quizRepository.findById(1L)).thenReturn(Optional.of(ex1));
        when(quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(1L)).thenReturn(List.of(eq));
        when(questionRepository.findByIdIn(List.of(10L))).thenReturn(List.of(q));
        when(quizResultRepository.countByQuizIdAndUserId(1L, null)).thenReturn(0L);
        when(quizResultRepository.save(any())).thenAnswer(inv -> {
            QuizResult r = inv.getArgument(0);
            r.setQuizResultId(90L);
            return r;
        });
        when(lessonRepository.findById(100L)).thenReturn(Optional.of(lesson(100L, "Hiragana")));

        QuizResultDto result = quizService.submitQuiz(1L, null, Map.of(10L, "A"));

        assertNull(result.getUserId());
        verify(quizResultRepository).save(any());
    }

    @Test
    @DisplayName("submitQuiz - nhiều câu hỏi nhưng answers map thiếu → chỉ matched là correct")
    void submitQuiz_partialAnswers_onlyMatchedCounted() {
        Quiz ex= Quiz.builder().quizId(2L).lessonId(100L).totalQuestions(3).passingScore(60).status("PUBLISHED").build();
        QuizQuestion eq1 = new QuizQuestion(2L, 10L, 1);
        QuizQuestion eq2 = new QuizQuestion(2L, 11L, 2);
        QuizQuestion eq3 = new QuizQuestion(2L, 12L, 3);

        com.jeps.modules.quiz.entity.Question q1 = com.jeps.modules.quiz.entity.Question.builder().id(10L).content("Q1")
                .options("[{\"key\":\"A\",\"text\":\"Yes\"}]").answerKey("[\"A\"]").build();
        com.jeps.modules.quiz.entity.Question q2 = com.jeps.modules.quiz.entity.Question.builder().id(11L).content("Q2")
                .options("[{\"key\":\"B\",\"text\":\"No\"}]").answerKey("[\"B\"]").build();
        com.jeps.modules.quiz.entity.Question q3 = com.jeps.modules.quiz.entity.Question.builder().id(12L).content("Q3")
                .options("[{\"key\":\"C\",\"text\":\"Maybe\"}]").answerKey("[\"C\"]").build();

        when(quizRepository.findById(2L)).thenReturn(Optional.of(ex));
        when(quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(2L)).thenReturn(List.of(eq1, eq2, eq3));
        when(questionRepository.findByIdIn(List.of(10L, 11L, 12L))).thenReturn(List.of(q1, q2, q3));
        when(quizResultRepository.countByQuizIdAndUserId(2L, 5L)).thenReturn(0L);
        when(quizResultRepository.save(any())).thenAnswer(inv -> { QuizResult r = inv.getArgument(0); r.setQuizResultId(91L); return r; });
        when(lessonRepository.findById(100L)).thenReturn(Optional.of(lesson(100L, "Test")));

        QuizResultDto result = quizService.submitQuiz(2L, 5L, Map.of(10L, "A"));

        assertEquals(1, result.getCorrectCount());
        assertEquals(3, result.getTotalQuestions());
    }

    @Test
    @DisplayName("getResult - score null → trả 0")
    void getResult_scoreNull_returnsZero() {
        QuizResult er = QuizResult.builder()
                .quizResultId(50L).quizId(1L).userId(5L)
                .score(null).percentage(null).resultStatus("FAILED").build();
        when(quizResultRepository.findById(50L)).thenReturn(Optional.of(er));
        when(quizRepository.findById(1L)).thenReturn(Optional.of(exercise));
        when(quizResultDetailRepository.findByQuizResultId(50L)).thenReturn(Collections.emptyList());
        when(questionRepository.findByIdIn(any())).thenReturn(Collections.emptyList());
        when(lessonRepository.findById(100L)).thenReturn(Optional.of(lesson(100L, "Hiragana")));

        QuizResultDto result = quizService.getResult(50L);

        assertEquals(0, result.getScore());
        assertEquals(BigDecimal.ZERO, result.getPercentage());
    }

    @Test
    @DisplayName("getResult - resultStatus null → passed = false")
    void getResult_statusNull_passedFalse() {
        QuizResult er = QuizResult.builder()
                .quizResultId(51L).quizId(1L).userId(5L)
                .score(50).percentage(BigDecimal.valueOf(50)).resultStatus(null).build();
        when(quizResultRepository.findById(51L)).thenReturn(Optional.of(er));
        when(quizRepository.findById(1L)).thenReturn(Optional.of(exercise));
        when(quizResultDetailRepository.findByQuizResultId(51L)).thenReturn(Collections.emptyList());
        when(questionRepository.findByIdIn(any())).thenReturn(Collections.emptyList());
        when(lessonRepository.findById(100L)).thenReturn(Optional.of(lesson(100L, "Hiragana")));

        QuizResultDto result = quizService.getResult(51L);

        assertFalse(result.isPassed());
    }

    @Test
    @DisplayName("getQuestionsForQuiz - không dùng metadata ngoài questions")
    void getQuestions_missingCanonicalQuestionHasNoMetadata() {
        QuizQuestion eq = new QuizQuestion(1L, 20L, 1);

        when(quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(1L)).thenReturn(List.of(eq));
        when(questionRepository.findByIdIn(List.of(20L))).thenReturn(Collections.emptyList());

        List<QuizQuestionDto> dtos = quizService.getQuestionsForQuiz(1L);

        assertTrue(dtos.isEmpty());
    }

    @Test
    @DisplayName("getOrCreateQuizForLesson - exercise chưa tồn tại → tạo mới")
    void getOrCreate_noExisting_createsNew() {
        when(quizRepository.findByLessonId(200L)).thenReturn(Optional.empty());
        when(lessonRepository.findById(200L)).thenReturn(Optional.of(lesson(200L, "Lesson 2")));
        when(quizRepository.save(any())).thenAnswer(inv -> {
            Quiz e= inv.getArgument(0);
            e.setQuizId(99L);
            return e;
        });
        when(quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(99L)).thenReturn(Collections.emptyList());
        when(questionRepository.save(any())).thenAnswer(inv -> { com.jeps.modules.quiz.entity.Question q = inv.getArgument(0); q.setId(50L); return q; });
        when(quizQuestionLinkRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Quiz result = quizService.getOrCreateQuizForLesson(200L);

        assertEquals(99L, result.getQuizId());
        verify(quizRepository, atLeastOnce()).save(any());
    }

    // ── shared helper for single-question submit tests ──

    private void stubSingleQuestionSubmit() {
        Quiz ex1 = Quiz.builder().quizId(1L).lessonId(100L).totalQuestions(1).passingScore(60).status("PUBLISHED").build();
        QuizQuestion eq = new QuizQuestion(1L, 10L, 1);
        Question q = Question.builder().id(10L).content("Q1")
                .options("[{\"key\":\"A\",\"text\":\"Đáp án đúng\"}]").answerKey("[\"A\"]").build();

        when(quizRepository.findById(1L)).thenReturn(Optional.of(ex1));
        when(quizQuestionLinkRepository.findByQuizIdOrderByQuestionOrderAsc(1L)).thenReturn(List.of(eq));
        when(questionRepository.findByIdIn(List.of(10L))).thenReturn(List.of(q));
        when(quizResultRepository.countByQuizIdAndUserId(1L, 5L)).thenReturn(0L);
        when(quizResultRepository.save(any())).thenAnswer(inv -> {
            QuizResult r = inv.getArgument(0);
            r.setQuizResultId(90L);
            return r;
        });
        when(lessonRepository.findById(100L)).thenReturn(Optional.of(lesson(100L, "Hiragana")));
    }

    // ── helpers ──

    private static Lesson lesson(Long id, String title) {
        Lesson l = Lesson.builder().title(title).build();
        l.setId(id);
        return l;
    }
}
