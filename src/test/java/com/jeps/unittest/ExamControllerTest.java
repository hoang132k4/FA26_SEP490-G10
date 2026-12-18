package com.jeps.unittest;

import com.jeps.common.util.CurrentUserSession;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.repository.CourseRegistrationRepository;
import com.jeps.modules.course.repository.CourseRepository;
import com.jeps.modules.course.service.CourseRecommendationService;
import com.jeps.modules.exam.controller.ExamController;
import com.jeps.modules.exam.dto.AiParaphraseDtos.ExplainAnswerResult;
import com.jeps.modules.exam.dto.ExamCardDto;
import com.jeps.modules.exam.dto.ExamHistoryDto;
import com.jeps.modules.exam.dto.ExamResultResponse;
import com.jeps.modules.exam.dto.ExamTakeResponse;
import com.jeps.modules.exam.repository.ExamRepository;
import com.jeps.modules.exam.service.AiQuestionGeneratorClient;
import com.jeps.modules.exam.service.ExamService;
import com.jeps.modules.question.entity.Question;
import com.jeps.modules.question.repository.QuestionRepository;
import com.jeps.modules.user.repository.UserRepository;
import com.jeps.unittest.support.Fx;
import com.jeps.unittest.support.Mvc;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/** Report 5.1 – sheet ExamController. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@org.springframework.test.context.ActiveProfiles("test")
class ExamControllerTest {

    private static final String EMAIL = "learner@jeps.edu.vn";
    @Mock ExamService examService;
    @Mock CurrentUserSession currentUserSession;
    @Mock UserRepository users;
    @Mock CourseRepository courses;
    @Mock CourseRegistrationRepository registrations;
    @Mock CourseRecommendationService recommendations;
    @Mock ExamRepository exams;
    @Mock QuestionRepository questions;
    AiQuestionGeneratorClient ai;
    ExamController controller;
    MockMvc mvc;
    final Principal learner = Fx.principal(EMAIL);

    @BeforeEach
    void setUp() {
        controller = new ExamController(examService, currentUserSession, users, courses, registrations, recommendations, exams);
        ai = mock(AiQuestionGeneratorClient.class);
        ReflectionTestUtils.setField(controller, "aiQuestionGeneratorClient", ai);
        ReflectionTestUtils.setField(controller, "questionRepository", questions);
        mvc = Mvc.of(controller);
        when(users.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.of(Fx.user(20, EMAIL)));
        when(users.findById(20L)).thenReturn(Optional.of(Fx.user(20, EMAIL)));
        when(exams.findById(anyLong())).thenReturn(Optional.empty());
        when(courses.findByLevelAndStatus(anyString(), eq("PUBLISHED"))).thenReturn(List.of());
        when(courses.findAll()).thenReturn(List.of());
    }

    private static ExamTakeResponse take(long id) {
        return ExamTakeResponse.builder().examId(id).examTitle("Exam " + id).durationMinutes(30).build();
    }

    private static ExamResultResponse result(long examId, String type, double pct) {
        return ExamResultResponse.builder().examId(examId).examTitle("Exam " + examId).examType(type).jlptLevel("N4")
                .percentage(BigDecimal.valueOf(pct)).build();
    }

    @Test
    @DisplayName("UTC_EXAMC_001 anonymous exam list")
    void UTC_EXAMC_001() throws Exception {
        mvc.perform(get("/exams/mock")).andExpect(redirectedUrl("/auth/login?continue=/exams/mock"));
        verify(examService, never()).getLearnerExams(any());
    }

    @Test
    @DisplayName("UTC_EXAMC_002 mock level selection")
    void UTC_EXAMC_002() throws Exception {
        mvc.perform(get("/exams/mock").principal(learner)).andExpect(view().name("pages/exam/list"))
                .andExpect(model().attribute("activeMenu", "exams"))
                .andExpect(model().attribute("levels", List.of("N5", "N4", "N3", "N2", "N1")))
                .andExpect(model().attributeDoesNotExist("exams"));
        verify(examService, never()).getLearnerExams(any());
    }

    @Test
    @DisplayName("UTC_EXAMC_003 placement intro")
    void UTC_EXAMC_003() throws Exception {
        mvc.perform(get("/exams/placement").principal(learner)).andExpect(view().name("pages/exam/placement-intro"))
                .andExpect(model().attributeDoesNotExist("exam", "placementExamsByLevel"));
        verify(examService, never()).getPlacementExamForTaking();
    }

    @Test
    @DisplayName("UTC_EXAMC_004 anonymous submit")
    void UTC_EXAMC_004() throws Exception {
        mvc.perform(post("/exams/8/submit")).andExpect(redirectedUrl("/auth/login"));
        verify(examService, never()).evaluateAndSaveSubmission(anyLong(), any(), anyMap(), anyInt());
    }

    @Test
    @DisplayName("UTC_EXAMC_005 submit")
    void UTC_EXAMC_005() throws Exception {
        ExamResultResponse r = result(8, "JLPT_MOCK", 80);
        r.setResultId(301L);
        when(examService.evaluateAndSaveSubmission(eq(8L), eq(20L), anyMap(), anyInt())).thenReturn(r);
        MockHttpSession session = new MockHttpSession();
        mvc.perform(post("/exams/8/submit").param("q_1", "10").param("timeSpentSeconds", "1200").principal(learner).session(session))
                .andExpect(redirectedUrl("/exams/result/8?resultId=301"));
        assertThat(session.getAttribute("EXAM_RESULT_8")).isSameAs(r);
    }

    @Test
    @DisplayName("UTC_EXAMC_010 no result")
    void UTC_EXAMC_010() throws Exception {
        mvc.perform(get("/exams/result/8").principal(learner)).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("UTC_EXAMC_011 cached result")
    void UTC_EXAMC_011() throws Exception {
        ExamResultResponse r = result(8, "JLPT_MOCK", 80);
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("EXAM_RESULT_8", r);
        mvc.perform(get("/exams/result/8").principal(learner).session(session)).andExpect(view().name("pages/exam/result"))
                .andExpect(model().attribute("result", r)).andExpect(model().attribute("activeMenu", "exams"));
    }

    private static final String AI_BODY = "{\"questionId\":101,\"content\":\"彼は___に行きました。\",\"options\":[\"A\",\"B\",\"C\",\"D\"],"
            + "\"correctAnswer\":\"B\",\"userAnswer\":\"A\"}";

    private org.springframework.test.web.servlet.ResultActions explain(boolean authenticated) throws Exception {
        var b = post("/exams/ai-explain").contentType(MediaType.APPLICATION_JSON).content(AI_BODY);
        if (authenticated) b.principal(learner);
        return mvc.perform(b);
    }

    @Test
    @DisplayName("UTC_EXAMC_024 AI explanation cached")
    void UTC_EXAMC_024() throws Exception {
        Question q = Fx.mcq(101, "N4", "VOCABULARY");
        q.setExplanation(null);
        when(questions.findById(101L)).thenReturn(Optional.of(q));
        when(ai.explainAnswer(anyString(), anyList(), eq("B"), eq("A"), anyString(), anyString()))
                .thenReturn(new ExplainAnswerResult(true, "Đáp án B đúng vì ...", null));
        explain(true).andExpect(jsonPath("$.ok").value(true)).andExpect(jsonPath("$.explanation").value("Đáp án B đúng vì ..."))
                .andExpect(jsonPath("$.aiGenerated").value(true));
        assertThat(q.getExplanation()).isEqualTo("[AI] Đáp án B đúng vì ...");
        verify(questions).save(q);
    }

    @Test
    @DisplayName("UTC_EXAMC_025 AI not configured")
    void UTC_EXAMC_025() throws Exception {
        ReflectionTestUtils.setField(controller, "aiQuestionGeneratorClient", null);
        explain(true).andExpect(jsonPath("$.ok").value(false)).andExpect(jsonPath("$.message").value("Dịch vụ AI chưa được cấu hình."));
    }

    @SuppressWarnings("unused")
    private static final Map<String, String> NONE = Map.of();
}
