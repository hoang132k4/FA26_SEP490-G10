package com.jeps.unittest;

import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.course.repository.CourseRegistrationRepository;
import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.quiz.controller.QuizController;
import com.jeps.modules.quiz.dto.QuizQuestionDto;
import com.jeps.modules.quiz.dto.QuizResultDto;
import com.jeps.modules.quiz.entity.Quiz;
import com.jeps.modules.quiz.service.QuizService;
import com.jeps.modules.user.repository.UserRepository;
import com.jeps.unittest.support.Fx;
import com.jeps.unittest.support.Mvc;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/** Report 5.1 – sheet LearnerQuizController (QuizController). */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class LearnerQuizControllerTest {

    private static final String EMAIL_A = "learner_quiz_a@jeps.edu.vn";
    private static final String EMAIL_B = "learner_quiz_b@jeps.edu.vn";

    @Mock QuizService quizService;
    @Mock LessonRepository lessons;
    @Mock UserRepository users;
    @Mock CourseRegistrationRepository registrations;
    QuizController controller;
    MockMvc mvc;
    final Principal learnerA = Fx.principal(EMAIL_A);
    final Principal learnerB = Fx.principal(EMAIL_B);
    Course course;
    Lesson lesson;
    Quiz quiz;

    @BeforeEach
    void setUp() {
        controller = new QuizController(quizService, lessons, users);
        mvc = Mvc.of(controller);
        when(users.findByEmailIgnoreCase(EMAIL_A)).thenReturn(Optional.of(Fx.user(5, EMAIL_A)));
        when(users.findByEmailIgnoreCase(EMAIL_B)).thenReturn(Optional.of(Fx.user(6, EMAIL_B)));
        when(users.findById(5L)).thenReturn(Optional.of(Fx.user(5, EMAIL_A)));
        when(users.findById(6L)).thenReturn(Optional.of(Fx.user(6, EMAIL_B)));
        when(lessons.findById(anyLong())).thenReturn(Optional.empty());

        course = Fx.course(3, "N4 Course", "N4", "PUBLISHED");
        lesson = Fx.lesson(100, "Lesson 100");
        lesson.setCourse(course);
        when(lessons.findById(100L)).thenReturn(Optional.of(lesson));
        quiz = Quiz.builder().quizId(1L).lessonId(100L).quizTitle("Quiz 1").totalQuestions(2).status("PUBLISHED").build();
        when(quizService.getQuiz(1L)).thenReturn(quiz);
        when(quizService.findPracticeQuizForLesson(100L)).thenReturn(Optional.of(quiz));
        when(quizService.getQuestionsForQuiz(anyLong())).thenReturn(new ArrayList<>());
        when(quizService.getQuestionsForQuiz(1L)).thenReturn(new ArrayList<>(List.of(
                QuizQuestionDto.builder().questionId(10L).content("<b>Q10</b><script>x()</script>").build(),
                QuizQuestionDto.builder().questionId(11L).content("Q11").build())));
        when(quizService.submitQuiz(anyLong(), anyLong(), anyMap())).thenReturn(result(77L, 5L));
        when(quizService.getResult(77L)).thenReturn(result(77L, 5L));
    }

    private static QuizResultDto result(long resultId, long userId) {
        return QuizResultDto.builder().resultId(resultId).quizId(1L).lessonId(100L).userId(userId).quizTitle("Quiz 1")
                .totalQuestions(2).correctCount(1).score(50).percentage(BigDecimal.valueOf(50)).passed(false).build();
    }

    /** Enables enrolment checks: course 3 requires an eligible registration. */
    private void enrolmentChecks(boolean eligible) {
        ReflectionTestUtils.setField(controller, "courseRegistrationRepository", registrations);
        when(registrations.existsEligibleByUserIdAndCourseId(anyLong(), eq(3L))).thenReturn(eligible);
    }

    private String json(MvcResult r) throws Exception {
        return r.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    // ---------- GET /quiz/do ----------

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"DRAFT", "INACTIVE", "AI_PRIVATE", "OTHER_OWNER"})
    void bothSubmissionsDenyUnavailableQuiz(String state) throws Exception {
        quiz.setStatus(state.equals("OTHER_OWNER") ? "PUBLISHED" : state);
        if (state.equals("OTHER_OWNER")) quiz.setOwnerUserId(6L);
        mvc.perform(post("/quiz/submit").param("quizId", "1").principal(learnerA)).andExpect(status().isForbidden());
        mvc.perform(post("/quiz/api/submit").principal(learnerA).contentType(MediaType.APPLICATION_JSON)
                .content("{\"quizId\":1}")).andExpect(status().isForbidden());
        verify(quizService, never()).submitQuiz(anyLong(), anyLong(), anyMap());
    }

    @Test
    void ownerCanSubmitPrivateQuiz() throws Exception {
        quiz.setOwnerUserId(5L);
        quiz.setStatus("AI_PRIVATE");
        mvc.perform(post("/quiz/api/submit").principal(learnerA).contentType(MediaType.APPLICATION_JSON)
                .content("{\"quizId\":1}")).andExpect(status().isOk());
    }

    @Test
    void ineligibleRegistrationCanOnlyOpenPublicPreview() throws Exception {
        enrolmentChecks(false);
        lesson.setIsFreePreview(false);
        mvc.perform(get("/quiz/do").param("lessonId", "100").principal(learnerA))
                .andExpect(redirectedUrl("/courses/3"));
        lesson.setIsFreePreview(true);
        mvc.perform(get("/quiz/do").param("lessonId", "100").principal(learnerA))
                .andExpect(status().isOk());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"DRAFT,true,false", "DRAFT,false,true", "ARCHIVED,false,true"})
    void nonPublicCourseRestrictsQuiz(String status, boolean enrolled, boolean preview) throws Exception {
        enrolmentChecks(enrolled);
        course.setStatus(status);
        lesson.setIsFreePreview(preview);
        mvc.perform(get("/quiz/do").param("quizId", "1").principal(learnerA))
                .andExpect(redirectedUrl(enrolled ? "/courses/3" : "/courses"));
    }

    @Test
    void draftBlocksBothQuizSubmissions() throws Exception {
        enrolmentChecks(true);
        course.setStatus("DRAFT");
        mvc.perform(post("/quiz/submit").param("quizId", "1").principal(learnerA))
                .andExpect(status().isForbidden()).andExpect(status().reason("Khóa học đang được bảo trì."));
        mvc.perform(post("/quiz/api/submit").principal(learnerA).contentType(MediaType.APPLICATION_JSON)
                .content("{\"quizId\":1}")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Khóa học đang được bảo trì."));
        verify(quizService, never()).submitQuiz(anyLong(), anyLong(), anyMap());
    }

    @Test
    void archivedCourseStillAllowsEnrolledQuiz() throws Exception {
        enrolmentChecks(true);
        course.setStatus("ARCHIVED");
        mvc.perform(get("/quiz/do").param("quizId", "1").principal(learnerA)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("UTC_LQC_001 quiz by exerciseId")
    void UTC_LQC_001() throws Exception {
        mvc.perform(get("/quiz/do").param("exerciseId", "1").principal(learnerA)).andExpect(status().isOk())
                .andExpect(view().name("pages/quiz/do-quiz")).andExpect(model().attribute("activeMenu", "my-courses"));
    }

    @Test
    @DisplayName("UTC_LQC_002 no parameters")
    void UTC_LQC_002() throws Exception {
        mvc.perform(get("/quiz/do").principal(learnerA)).andExpect(redirectedUrl("/learning/my-courses"));
    }

    // ---------- GET /quiz/result/{resultId} ----------

    @Test
    @DisplayName("UTC_LQC_003 result missing")
    void UTC_LQC_003() throws Exception {
        when(quizService.getResult(999L)).thenThrow(new IllegalArgumentException("Không tìm thấy kết quả."));
        mvc.perform(get("/quiz/result/999").principal(learnerA)).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("UTC_LQC_004 own result")
    void UTC_LQC_004() throws Exception {
        mvc.perform(get("/quiz/result/77").principal(learnerA)).andExpect(view().name("pages/quiz/result"))
                .andExpect(model().attributeExists("result")).andExpect(model().attribute("lesson", lesson))
                .andExpect(model().attribute("course", course));
    }

    @Test
    @DisplayName("UTC_LQC_005 unknown principal")
    void UTC_LQC_005() throws Exception {
        when(users.findByEmailIgnoreCase(anyString())).thenReturn(Optional.empty());
        when(users.findByUsername(anyString())).thenReturn(Optional.empty());
        mvc.perform(get("/quiz/result/77").principal(Fx.principal("ghost@jeps.edu.vn"))).andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/auth/login?continue=/quiz/result/77"));
    }

    @Test
    @DisplayName("UTC_LQC_006 result owned by another user")
    void UTC_LQC_006() throws Exception {
        when(quizService.getResult(77L)).thenReturn(result(77L, 99L));
        mvc.perform(get("/quiz/result/77").principal(learnerA)).andExpect(status().is4xxClientError());
    }

    // ---------- POST /quiz/submit ----------

    @SuppressWarnings("unchecked")
    private Map<Long, String> submittedAnswers() {
        ArgumentCaptor<Map<Long, String>> captor = ArgumentCaptor.forClass(Map.class);
        verify(quizService).submitQuiz(eq(1L), eq(5L), captor.capture());
        return captor.getValue();
    }

    @Test
    @DisplayName("UTC_LQC_007 submit")
    void UTC_LQC_007() throws Exception {
        mvc.perform(post("/quiz/submit").param("exerciseId", "1").param("answer_10", "A").param("answer_11", "B").principal(learnerA))
                .andExpect(redirectedUrl("/quiz/result/77"));
        assertThat(submittedAnswers()).containsEntry(10L, "A").containsEntry(11L, "B");
    }

    @Test
    @DisplayName("UTC_LQC_008 anonymous submit")
    void UTC_LQC_008() throws Exception {
        mvc.perform(post("/quiz/submit").param("exerciseId", "1")).andExpect(redirectedUrl("/auth/login?continue=/quiz/do?quizId=1"));
    }

    // ---------- POST /quiz/api/submit ----------

    @Test
    @DisplayName("UTC_LQC_009 JSON submit")
    void UTC_LQC_009() throws Exception {
        enrolmentChecks(true);
        Quiz q40 = Quiz.builder().quizId(40L).lessonId(100L).totalQuestions(10).status("PUBLISHED").build();
        when(quizService.getQuiz(40L)).thenReturn(q40);
        QuizResultDto res = QuizResultDto.builder().resultId(501L).userId(5L).correctCount(1).totalQuestions(10)
                .percentage(BigDecimal.TEN).passed(false).build();
        when(quizService.submitQuiz(eq(40L), eq(5L), anyMap())).thenReturn(res);
        mvc.perform(post("/quiz/api/submit").principal(learnerA).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quizId\":40,\"answers\":{\"101\":\"A\",\"102\":\" \"}}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.resultId").value(501))
                .andExpect(jsonPath("$.correctCount").value(1)).andExpect(jsonPath("$.totalQuestions").value(10))
                .andExpect(jsonPath("$.percentage").value(10)).andExpect(jsonPath("$.passed").value(false));
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<Long, String>> captor = ArgumentCaptor.forClass(Map.class);
        verify(quizService).submitQuiz(eq(40L), eq(5L), captor.capture());
        assertThat(captor.getValue()).containsOnlyKeys(101L).containsEntry(101L, "A");
    }

    @Test
    @DisplayName("UTC_LQC_010 JSON submit anonymous")
    void UTC_LQC_010() throws Exception {
        MvcResult r = mvc.perform(post("/quiz/api/submit").contentType(MediaType.APPLICATION_JSON).content("{\"quizId\":40}"))
                .andExpect(status().isUnauthorized()).andReturn();
        assertThat(json(r)).contains("Vui lòng đăng nhập để nộp bài.");
    }

    @Test
    @DisplayName("UTC_LQC_011 private AI quiz of another user")
    void UTC_LQC_011() throws Exception {
        when(quizService.getQuiz(40L)).thenReturn(Quiz.builder().quizId(40L).ownerUserId(11L).status("AI_PRIVATE").build());
        MvcResult r = mvc.perform(get("/quiz/do").param("quizId", "40").principal(learnerA)).andExpect(status().isForbidden()).andReturn();
        assertThat(r.getResponse().getErrorMessage()).isEqualTo("Bạn không có quyền truy cập bài tập này.");
    }

    @Test
    @DisplayName("UTC_LQC_012 result of user 11")
    void UTC_LQC_012() throws Exception {
        when(quizService.getResult(77L)).thenReturn(result(77L, 11L));
        MvcResult r = mvc.perform(get("/quiz/result/77").principal(learnerA)).andExpect(status().isForbidden()).andReturn();
        assertThat(r.getResponse().getErrorMessage()).isEqualTo("Bạn không có quyền xem kết quả này.");
    }

    @Test
    @DisplayName("UTC_LQC_013 submit by quizId")
    void UTC_LQC_013() throws Exception {
        mvc.perform(post("/quiz/submit").param("quizId", "1").param("answer_101", "A").param("answer_102", "C").principal(learnerA))
                .andExpect(redirectedUrlPattern("/quiz/result/*"));
        assertThat(submittedAnswers()).containsEntry(101L, "A").containsEntry(102L, "C");
    }
}
