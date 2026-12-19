package com.jeps.unittest;

import com.jeps.common.util.QuestionOptionsCodec;
import com.jeps.modules.coin.service.CoinService;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.quiz.dto.QuizQuestionDto;
import com.jeps.modules.quiz.dto.QuizQuestionReviewDto;
import com.jeps.modules.quiz.dto.QuizResultDto;
import com.jeps.modules.quiz.entity.Question;
import com.jeps.modules.quiz.entity.Quiz;
import com.jeps.modules.quiz.entity.QuizQuestion;
import com.jeps.modules.quiz.entity.QuizResult;
import com.jeps.modules.quiz.entity.QuizResultDetail;
import com.jeps.modules.quiz.repository.QuizQuestionLinkRepository;
import com.jeps.modules.quiz.repository.QuizQuestionRepository;
import com.jeps.modules.quiz.repository.QuizRepository;
import com.jeps.modules.quiz.repository.QuizResultDetailRepository;
import com.jeps.modules.quiz.repository.QuizResultRepository;
import com.jeps.modules.quiz.service.QuizServiceImpl;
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
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Report 5.1 – sheet LearnerQuizService (QuizServiceImpl). */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class LearnerQuizServiceTest {

    @Mock QuizRepository quizzes;
    @Mock QuizQuestionRepository questions;
    @Mock QuizQuestionLinkRepository links;
    @Mock QuizResultRepository results;
    @Mock QuizResultDetailRepository details;
    @Mock LessonRepository lessons;
    @Mock CoinService coinService;
    QuizServiceImpl service;

    final Map<Long, Question> bank = new HashMap<>();
    final Map<Long, List<QuizQuestion>> linksByQuiz = new HashMap<>();
    final AtomicLong ids = new AtomicLong(1000);

    @BeforeEach
    void setUp() {
        service = new QuizServiceImpl(quizzes, questions, links, results, details, lessons);
        when(quizzes.findById(anyLong())).thenReturn(Optional.empty());
        when(quizzes.findByLessonId(anyLong())).thenReturn(Optional.empty());
        when(lessons.findById(anyLong())).thenReturn(Optional.empty());
        when(links.findByQuizIdOrderByQuestionOrderAsc(anyLong()))
                .thenAnswer(i -> linksByQuiz.getOrDefault(i.<Long>getArgument(0), List.of()));
        when(questions.findByIdIn(anyList())).thenAnswer(i -> i.<List<Long>>getArgument(0).stream()
                .filter(bank::containsKey).map(bank::get).toList());
        when(questions.save(any(Question.class))).thenAnswer(i -> {
            Question q = i.getArgument(0);
            q.setId(ids.incrementAndGet());
            return q;
        });
        when(quizzes.save(any(Quiz.class))).thenAnswer(i -> {
            Quiz q = i.getArgument(0);
            if (q.getQuizId() == null) q.setQuizId(ids.incrementAndGet());
            return q;
        });
        when(results.save(any(QuizResult.class))).thenAnswer(i -> {
            QuizResult r = i.getArgument(0);
            r.setQuizResultId(77L);
            return r;
        });
        when(results.countByQuizIdAndUserId(any(), any())).thenReturn(0L);
        when(details.findByQuizResultId(anyLong())).thenReturn(List.of());
    }

    // ---------- fixtures ----------

    @Test
    void onlyPublicSystemPracticeIsRequired() {
        Quiz draft = quiz(1, 100L, 60, 10);
        draft.setStatus("DRAFT");
        Quiz inactive = quiz(2, 100L, 60, 10);
        inactive.setStatus("INACTIVE");
        Quiz personal = quiz(3, 100L, 60, 10);
        personal.setOwnerUserId(5L);
        Quiz published = quiz(4, 100L, 60, 10);
        when(quizzes.findAllByLessonId(100L)).thenReturn(List.of(draft, inactive, personal, published));
        assertThat(service.getRequiredPracticeQuizIds(100L)).containsExactly(4L);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"MISSING", "NONE", "DRAFT", "VALID"})
    void lessonGetNeverCreatesContent(String state) throws Exception {
        var users = org.mockito.Mockito.mock(com.jeps.modules.user.repository.UserRepository.class);
        when(users.findByEmailIgnoreCase("a@test.vn")).thenReturn(Optional.of(Fx.user(5, "a@test.vn")));
        var mvc = com.jeps.unittest.support.Mvc.of(new com.jeps.modules.quiz.controller.QuizController(service, lessons, users));
        if (!state.equals("MISSING")) lesson(100, "Test", "N5");
        if (state.equals("DRAFT") || state.equals("VALID")) {
            Quiz existing = state.equals("DRAFT") ? quiz(1, 100L, 60) : quiz(1, 100L, 60, 10);
            if (state.equals("DRAFT")) existing.setStatus("DRAFT");
            when(quizzes.findAllByLessonId(100L)).thenReturn(List.of(existing));
        }
        var response = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/quiz/do")
                .param("lessonId", "100").principal(Fx.principal("a@test.vn"))).andReturn();
        verify(quizzes, never()).save(any());
        verify(questions, never()).save(any());
        verify(links, never()).save(any());
        if (state.equals("VALID")) assertThat(response.getResponse().getStatus()).isEqualTo(200);
        else {
            assertThat(response.getResponse().getRedirectedUrl()).isEqualTo(state.equals("MISSING") ? "/courses" : "/courses/3");
            assertThat(response.getFlashMap().isEmpty()).isFalse();
        }
    }

    @Test
    void passageProvidesContextWithoutPoints() {
        quiz(1, 100L, 60, 10, 11);
        question(10).setQuestionType("PASSAGE");
        bank.get(11L).setParentId(10L);
        var shown = service.getQuestionsForQuiz(1L);
        assertThat(shown).hasSize(2);
        assertThat(shown.get(0).isPassage()).isTrue();
        assertThat(shown.get(1).getPassageContent()).isEqualTo("Question 10");
        var result = submit(1, Map.of(11L, "A"));
        assertThat(result.getPercentage()).isEqualByComparingTo("100");
        assertThat(result.getTotalQuestions()).isOne();
        assertThat(savedDetails()).extracting(QuizResultDetail::getQuestionId).containsExactly(11L);
    }

    @Test
    void mixedPassagesAndRegularQuestionsWithoutKeys() {
        quiz(1, 100L, 60, 10, 11, 12, 13, 14);
        question(10, "A").setQuestionType("PASSAGE");
        question(12).setQuestionType("PASSAGE");
        question(14);
        var result = submit(1, Map.of(10L, "A", 11L, "A", 13L, "A"));
        assertThat(result.getTotalQuestions()).isEqualTo(3);
        assertThat(result.getCorrectCount()).isEqualTo(2);
    }

    @Test
    void passageOnlyCannotPass() {
        quiz(1, 100L, 0, 10);
        question(10).setQuestionType("PASSAGE");
        var result = submit(1, Map.of());
        assertThat(result.getTotalQuestions()).isZero();
        assertThat(result.isPassed()).isFalse();
    }

    @Test
    void managerCountsOnlyScoredQuestions() {
        var db = new org.springframework.jdbc.core.JdbcTemplate(new org.springframework.jdbc.datasource.DriverManagerDataSource(
                "jdbc:h2:mem:" + java.util.UUID.randomUUID() + ";DB_CLOSE_DELAY=-1"));
        db.batchUpdate("CREATE TABLE quizzes(quiz_id BIGINT, total_questions INT)",
                "CREATE TABLE quiz_questions(quiz_id BIGINT, question_id BIGINT)",
                "CREATE TABLE questions(id BIGINT, question_type VARCHAR)",
                "INSERT INTO quizzes VALUES(1,0)", "INSERT INTO quiz_questions VALUES(1,10),(1,11)",
                "INSERT INTO questions VALUES(10,'PASSAGE'),(11,'MULTI_CHOICE')");
        var manager = new com.jeps.modules.quiz.repository.ManagerQuizRepository(db);
        manager.syncTotalQuestions(1);
        assertThat(db.queryForObject("SELECT total_questions FROM quizzes", Integer.class)).isOne();
        assertThat(manager.countQuizQuestions(1)).isOne();
    }

    /** Question with options A-D (texts "a{id}".."d{id}") and the given answer keys. */
    private Question question(long id, String... correctKeys) {
        Question q = Question.builder().id(id).content("Question " + id).explanation("Explain " + id)
                .category("Từ vựng").jlptLevel("N5")
                .options(QuestionOptionsCodec.toOptionsJson(List.of(
                        new QuestionOptionsCodec.OptionInput("A", "a" + id),
                        new QuestionOptionsCodec.OptionInput("B", "b" + id),
                        new QuestionOptionsCodec.OptionInput("C", "c" + id),
                        new QuestionOptionsCodec.OptionInput("D", "d" + id))))
                .answerKey(QuestionOptionsCodec.toAnswerKeyJson(List.of(correctKeys)))
                .build();
        bank.put(id, q);
        return q;
    }

    private Quiz quiz(long quizId, Long lessonId, Integer passingScore, long... questionIds) {
        Quiz quiz = Quiz.builder().quizId(quizId).lessonId(lessonId).quizTitle("Quiz " + quizId).totalQuestions(questionIds.length)
                .passingScore(passingScore).status("PUBLISHED").build();
        when(quizzes.findById(quizId)).thenReturn(Optional.of(quiz));
        if (lessonId != null) when(quizzes.findByLessonId(lessonId)).thenReturn(Optional.of(quiz));
        List<QuizQuestion> l = new ArrayList<>();
        int order = 1;
        for (long qid : questionIds) {
            if (!bank.containsKey(qid)) question(qid, "A");
            l.add(new QuizQuestion(quizId, qid, order++));
        }
        linksByQuiz.put(quizId, l);
        return quiz;
    }

    private Lesson lesson(long id, String title, String level) {
        Lesson lesson = Fx.lesson(id, title);
        if (level != null) lesson.setCourse(Fx.course(3, "Course", level, "PUBLISHED"));
        when(lessons.findById(id)).thenReturn(Optional.of(lesson));
        return lesson;
    }

    @SuppressWarnings("unchecked")
    private List<QuizResultDetail> savedDetails() {
        ArgumentCaptor<List<QuizResultDetail>> c = ArgumentCaptor.forClass(List.class);
        verify(details).saveAll(c.capture());
        return c.getValue();
    }

    private QuizResult savedResult() {
        ArgumentCaptor<QuizResult> c = ArgumentCaptor.forClass(QuizResult.class);
        verify(results).save(c.capture());
        return c.getValue();
    }

    // ---------- getQuestionsForQuiz ----------

    @Test
    @DisplayName("UTC_LQS_003 explanation")
    void UTC_LQS_003() {
        quiz(1, 100L, 60, 10);
        assertThat(service.getQuestionsForQuiz(1L).get(0).getExplanation()).isEqualTo("Explain 10");
    }

    // ---------- getResult ----------

    private QuizResult stored(long resultId, long quizId, String status, Integer score, QuizResultDetail... ds) {
        QuizResult r = QuizResult.builder().quizResultId(resultId).quizId(quizId).userId(5L).score(score)
                .percentage(score == null ? null : BigDecimal.valueOf(score)).resultStatus(status)
                .feedback("Feedback").submittedDate(ZonedDateTime.now()).build();
        when(results.findById(resultId)).thenReturn(Optional.of(r));
        when(details.findByQuizResultId(resultId)).thenReturn(List.of(ds));
        return r;
    }

    private static QuizResultDetail detail(long resultId, long qid, String selected, boolean correct) {
        return QuizResultDetail.builder().quizResultId(resultId).questionId(qid).selectedOption(selected).isCorrect(correct).build();
    }

    @Test
    @DisplayName("UTC_LQS_004 correctCount from details")
    void UTC_LQS_004() {
        quiz(1, 100L, 60, 10, 11, 12);
        stored(77, 1, "PASSED", 20, detail(77, 10, "A", true), detail(77, 11, "A", true), detail(77, 12, "B", false));
        QuizResultDto r = service.getResult(77L);
        assertThat(r.getCorrectCount()).isEqualTo(2);
        assertThat(r.getTotalQuestions()).isEqualTo(3);
    }

    @Test
    @DisplayName("UTC_LQS_005 result missing")
    void UTC_LQS_005() {
        assertThatThrownBy(() -> service.getResult(99999L)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Không tìm thấy kết quả làm bài ID: 99999");
    }

    // ---------- submitQuiz ----------

    private QuizResultDto submit(long quizId, Map<Long, String> answers) {
        return service.submitQuiz(quizId, 5L, answers);
    }

    @Test
    @DisplayName("UTC_LQS_007 1/2 fails")
    void UTC_LQS_007() {
        quiz(1, 100L, 60, 10, 11);
        QuizResultDto r = submit(1, Map.of(10L, "A", 11L, "B"));
        assertThat(r.getPercentage()).isEqualByComparingTo("50.0");
        assertThat(r.getResultStatus()).isEqualTo("FAILED");
    }

    @Test
    @DisplayName("UTC_LQS_008 partial answers")
    void UTC_LQS_008() {
        quiz(2, 200L, 60, 10, 11, 12);
        QuizResultDto r = submit(2, Map.of(10L, "A", 12L, "C"));
        assertThat(r.getCorrectCount()).isEqualTo(1);
        assertThat(r.getTotalQuestions()).isEqualTo(3);
    }
}
