package com.jeps.unittest;

import com.jeps.common.util.CurrentUserSession;
import com.jeps.modules.course.dto.ExamRecommendationDto;
import com.jeps.modules.course.dto.RecommendedCourseItem;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.course.repository.CourseRegistrationRepository;
import com.jeps.modules.course.repository.CourseRepository;
import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.course.service.CourseRecommendationService;
import com.jeps.modules.exam.controller.ExamController;
import com.jeps.modules.exam.dto.AiParaphraseDtos.ExplainAnswerResult;
import com.jeps.modules.exam.dto.ExamPrerequisiteResult;
import com.jeps.modules.exam.dto.ExamResultResponse;
import com.jeps.modules.exam.dto.ExamTakeResponse;
import com.jeps.modules.exam.dto.QuestionDto;
import com.jeps.modules.exam.entity.Exam;
import com.jeps.modules.exam.repository.ExamRepository;
import com.jeps.modules.exam.service.AiQuestionGeneratorClient;
import com.jeps.modules.exam.service.ExamService;
import com.jeps.modules.question.entity.Question;
import com.jeps.modules.question.repository.QuestionRepository;
import com.jeps.modules.user.entity.User;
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
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.security.Principal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * Report 5.1 – sheet ExamController: login checks, locked exams, taking/submitting with server time, result page
 * (placement recommendation, next lesson after a course exam) and AI explanations.
 * Each test carries its report row in the "// @" lines above it.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@org.springframework.test.context.ActiveProfiles("test")
class ExamControllerFlowTest {

    private static final String EMAIL = "learner@jeps.edu.vn";
    private static final String TAKE = "pages/exam/take-exam";
    private static final String RESULT = "pages/exam/result";

    @Mock ExamService examService;
    @Mock CurrentUserSession currentUserSession;
    @Mock UserRepository users;
    @Mock CourseRepository courses;
    @Mock CourseRegistrationRepository registrations;
    @Mock CourseRecommendationService recommendations;
    @Mock ExamRepository exams;
    @Mock QuestionRepository questions;
    @Mock LessonRepository lessons;
    AiQuestionGeneratorClient ai;
    ExamController controller;
    MockMvc mvc;
    User user;
    final Principal learner = Fx.principal(EMAIL);
    final List<Lesson> courseLessons = new ArrayList<>();

    @BeforeEach
    void setUp() {
        controller = new ExamController(examService, currentUserSession, users, courses, registrations, recommendations, exams);
        ai = mock(AiQuestionGeneratorClient.class);
        ReflectionTestUtils.setField(controller, "aiQuestionGeneratorClient", ai);
        ReflectionTestUtils.setField(controller, "questionRepository", questions);
        ReflectionTestUtils.setField(controller, "lessonRepository", lessons);
        mvc = Mvc.of(controller);
        user = Fx.user(20, EMAIL);
        when(users.findByEmailIgnoreCase(anyString())).thenReturn(Optional.empty());
        when(users.findByUsername(anyString())).thenReturn(Optional.empty());
        when(users.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.of(user));
        when(users.findById(20L)).thenReturn(Optional.of(user));
        when(exams.findById(anyLong())).thenReturn(Optional.empty());
        when(courses.findByLevelAndStatus(anyString(), eq("PUBLISHED"))).thenReturn(List.of());
        when(courses.findAll()).thenReturn(List.of());
        when(courses.findByStatusOrderByCreatedAtDesc("PUBLISHED")).thenReturn(List.of());
        when(examService.checkExamPrerequisites(anyLong(), any())).thenReturn(unlocked());
        when(lessons.findByCourseIdOrderByOrderIndexAsc(anyLong())).thenAnswer(i -> List.copyOf(courseLessons));
        when(lessons.findAll()).thenReturn(List.of());
    }

    // ---------- fixtures ----------

    private static ExamPrerequisiteResult unlocked() {
        return ExamPrerequisiteResult.builder().unlocked(true).message("ok").build();
    }

    private static ExamPrerequisiteResult locked() {
        return ExamPrerequisiteResult.builder().unlocked(false).totalRequiredLessons(3).completedRequiredLessons(1)
                .message("Cần hoàn thành 2 bài học trước đó để mở khóa bài thi này (1/3 bài).").build();
    }

    private static ExamTakeResponse take(long id, Integer duration) {
        QuestionDto q = QuestionDto.builder().id(1L).content("<b>問題</b><script>alert(1)</script>").build();
        return ExamTakeResponse.builder().examId(id).examTitle("Exam " + id).durationMinutes(duration)
                .questions(new ArrayList<>(List.of(q))).build();
    }

    private static ExamResultResponse result(long examId, String type, String level, double pct) {
        return ExamResultResponse.builder().examId(examId).examTitle("Exam " + examId).examType(type).jlptLevel(level)
                .percentage(BigDecimal.valueOf(pct)).recommendation("Học thêm").build();
    }

    private Exam courseExam(long id, String type, Long courseId) {
        Exam e = new Exam(id, "Exam " + id, type, "N5", 60, 10, null, "PUBLISHED", null, courseId);
        when(exams.findById(id)).thenReturn(Optional.of(e));
        return e;
    }

    private Lesson lesson(long id, String type, Long examId, String status) {
        Lesson l = Lesson.builder().title("Bài " + id).orderIndex(courseLessons.size() + 1).lessonType(type).examId(examId)
                .status(status).build();
        l.setId(id);
        courseLessons.add(l);
        return l;
    }

    private static Map<String, Object> model(MvcResult r) {
        return r.getModelAndView().getModel();
    }

    private MvcResult resultPage(MockHttpSession session, long examId) throws Exception {
        return mvc.perform(get("/exams/result/" + examId).principal(learner).session(session)).andExpect(view().name(RESULT)).andReturn();
    }

    private MockHttpSession withResult(ExamResultResponse r) {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("EXAM_RESULT_" + r.getExamId(), r);
        return session;
    }

    @SuppressWarnings("unchecked")
    private Map<String, String> submitted() {
        ArgumentCaptor<Map<String, String>> params = ArgumentCaptor.forClass(Map.class);
        verify(examService).evaluateAndSaveSubmission(eq(8L), eq(20L), params.capture(), any());
        return params.getValue();
    }

    private int submittedTime() {
        ArgumentCaptor<Integer> time = ArgumentCaptor.forClass(Integer.class);
        verify(examService).evaluateAndSaveSubmission(eq(8L), any(), any(), time.capture());
        return time.getValue();
    }

    // ---------- login ----------

    // @T Abnormal
    // @P The visitor is not logged in
    @Test
    @DisplayName("UTC_EXAMC_028 exam pages need login")
    void UTC_EXAMC_028() throws Exception {
        mvc.perform(get("/exams/placement")).andExpect(redirectedUrl("/auth/login?continue=/exams/placement"));
        mvc.perform(get("/exams/placement/take")).andExpect(redirectedUrl("/auth/login?continue=/exams/placement/take"));
        mvc.perform(get("/exams/8/start")).andExpect(redirectedUrl("/auth/login?continue=/exams/8/start"));
        mvc.perform(get("/exams/result/8")).andExpect(redirectedUrl("/auth/login?continue=/exams/result/8"));
        mvc.perform(get("/exams/history/301")).andExpect(redirectedUrl("/auth/login?continue=/exams/history/301"));
    }

    // @G getAuthenticatedUserId(HttpSession, Principal) via GET /exams/history
    // @T Normal
    // @P (1) Session login with CURRENT_LEARNER_ID=33; (2) session login with only userId=34
    // @I GET /exams/history without principal, once with each session
    // @E Return: history is read for user #33, then for user #34
    @Test
    @DisplayName("UTC_EXAMC_029 learner id from session")
    void UTC_EXAMC_029() throws Exception {
        when(currentUserSession.isAuthenticated(any())).thenReturn(true);
        MockHttpSession s1 = new MockHttpSession();
        s1.setAttribute("CURRENT_LEARNER_ID", 33L);
        MockHttpSession s2 = new MockHttpSession();
        s2.setAttribute("userId", 34L);
        mvc.perform(get("/exams/history").session(s1)).andExpect(view().name("pages/exam/history-list"));
        mvc.perform(get("/exams/history").session(s2)).andExpect(view().name("pages/exam/history-list"));
        verify(examService).getLearnerExamHistory(33L);
        verify(examService).getLearnerExamHistory(34L);
    }

    // @G getAuthenticatedUserId(HttpSession, Principal) via GET /exams/history
    // @T Normal
    // @P The principal name "learner01" is a username (no user has it as email); user #21 has that username
    // @I GET /exams/history with principal "learner01"
    // @E Return: history is read for user #21
    @Test
    @DisplayName("UTC_EXAMC_030 learner found by username")
    void UTC_EXAMC_030() throws Exception {
        when(users.findByUsername("learner01")).thenReturn(Optional.of(Fx.user(21, "x@jeps.edu.vn")));
        mvc.perform(get("/exams/history").principal(Fx.principal("learner01"))).andExpect(view().name("pages/exam/history-list"));
        verify(examService).getLearnerExamHistory(21L);
    }

    // ---------- placement take ----------

    // @G takePlacementExam(String targetLevel, String hasStudied, String priorStudy, String assignedLevel, HttpSession, Model, Principal)
    // @T Normal
    // @P Placement exam #5 (30 minutes) exists; the server attempt of user #20 started at 2026-12-14T08:00:00Z
    // @I GET /exams/placement/take?targetLevel=N3&hasStudied=NO&assignedLevel=N4
    // @E Return: view take-exam; session keeps the 3 choices, EXAM_START_TIME_5 = server start, EXAM_DURATION_SECONDS_5=1800; examStartTimeMs = server start; pageTitle "Làm bài kiểm tra đầu vào (Placement Test N4) - JEPS"; question HTML has no script
    @Test
    @DisplayName("UTC_EXAMC_031 take placement with server start time")
    void UTC_EXAMC_031() throws Exception {
        Instant start = Instant.parse("2026-12-14T08:00:00Z");
        ExamTakeResponse exam = take(5, 30);
        when(examService.getPlacementExamForTaking("N4")).thenReturn(exam);
        when(examService.startOrGetAttemptStartTime(5L, 20L)).thenReturn(start);
        MockHttpSession session = new MockHttpSession();
        MvcResult r = mvc.perform(get("/exams/placement/take").param("targetLevel", "N3").param("hasStudied", "NO")
                .param("assignedLevel", "N4").principal(learner).session(session)).andExpect(view().name(TAKE)).andReturn();
        assertThat(session.getAttribute("placement_target_level")).isEqualTo("N3");
        assertThat(session.getAttribute("placement_has_studied")).isEqualTo("NO");
        assertThat(session.getAttribute("placement_assigned_level")).isEqualTo("N4");
        assertThat(session.getAttribute("EXAM_START_TIME_5")).isEqualTo(start.toEpochMilli());
        assertThat(session.getAttribute("EXAM_DURATION_SECONDS_5")).isEqualTo(1800);
        assertThat(model(r)).containsEntry("examStartTimeMs", start.toEpochMilli())
                .containsEntry("pageTitle", "Làm bài kiểm tra đầu vào (Placement Test N4) - JEPS");
        assertThat(exam.getQuestions().get(0).getContent()).contains("問題").doesNotContain("script");
    }

    // @G takePlacementExam(String targetLevel, String hasStudied, String priorStudy, String assignedLevel, HttpSession, Model, Principal)
    // @T Boundary
    // @P Placement exam #5 has no duration; the server returns no attempt start time
    // @I GET /exams/placement/take (no parameters)
    // @E Return: view take-exam; pageTitle "Làm bài kiểm tra đầu vào (Placement Test ) - JEPS"; examStartTimeMs = current time; no EXAM_DURATION_SECONDS_5 and no placement choices in session
    @Test
    @DisplayName("UTC_EXAMC_032 take placement without choices")
    void UTC_EXAMC_032() throws Exception {
        when(examService.getPlacementExamForTaking(null)).thenReturn(take(5, null));
        MockHttpSession session = new MockHttpSession();
        long before = System.currentTimeMillis();
        MvcResult r = mvc.perform(get("/exams/placement/take").principal(learner).session(session)).andExpect(view().name(TAKE)).andReturn();
        assertThat(model(r)).containsEntry("pageTitle", "Làm bài kiểm tra đầu vào (Placement Test ) - JEPS");
        assertThat((Long) model(r).get("examStartTimeMs")).isBetween(before, System.currentTimeMillis());
        assertThat(session.getAttribute("EXAM_DURATION_SECONDS_5")).isNull();
        assertThat(session.getAttribute("placement_target_level")).isNull();
    }

    @Test
    void retiredExamRoutesAreNotMapped() throws Exception {
        for (String path : List.of("/exams/milestones", "/exams/milestone/12")) {
            mvc.perform(get(path).principal(learner))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNotFound());
        }
    }

    // ---------- locked exams ----------

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"start", "take"})
    void maintenanceRedirectsToLinkedCourseBeforeOpeningExam(String action) throws Exception {
        when(examService.checkExamPrerequisites(8L, 20L)).thenReturn(ExamPrerequisiteResult.builder()
                .unlocked(false).maintenanceCourseId(3L).message("Khóa học đang được bảo trì.").build());
        mvc.perform(get("/exams/8/" + action).principal(learner)
                        .header("Referer", "http://localhost/learning/lessons/44"))
                .andExpect(redirectedUrl("/courses/3"));
        verify(examService, never()).getExamForTaking(any());
        verify(examService, never()).startOrGetAttemptStartTime(any(), any());
    }

    // @G startExam(Long id, HttpServletRequest, HttpSession, Model, Principal, RedirectAttributes)
    // @T Abnormal
    // @P Exam #8 is locked for user #20
    // @I GET /exams/8/start with Referer "http://localhost/learning/lessons/44"
    // @E Return: redirect:/learning/lessons/44 with flash errorMessage; the exam is not loaded
    @Test
    @DisplayName("UTC_EXAMC_036 locked exam back to lesson")
    void UTC_EXAMC_036() throws Exception {
        when(examService.checkExamPrerequisites(8L, 20L)).thenReturn(locked());
        mvc.perform(get("/exams/8/start").principal(learner).header("Referer", "http://localhost/learning/lessons/44"))
                .andExpect(redirectedUrl("/learning/lessons/44"))
                .andExpect(flash().attribute("errorMessage", "Cần hoàn thành 2 bài học trước đó để mở khóa bài thi này (1/3 bài)."));
        verify(examService, never()).getExamForTaking(any());
    }

    // ---------- submit ----------

    // @G submitExam(Long id, Map allParams, Integer timeSpentSeconds, HttpSession, Principal)
    // @T Normal
    // @P Session: EXAM_START_TIME_8 = 100 s ago, EXAM_DURATION_SECONDS_8=3600, ACTIVE_EXAM_COURSE_ID=3, ACTIVE_EXAM_LESSON_ID=12; service returns result #301
    // @I POST /exams/8/submit: q_1=11, timeSpentSeconds=30, activeExamCourseId=99 (forged)
    // @E Server time is used, client and session lesson identifiers are ignored.
    @Test
    @DisplayName("UTC_EXAMC_006 submit uses server time and ignores stale lesson context")
    void UTC_EXAMC_006() throws Exception {
        ExamResultResponse res = ExamResultResponse.builder().examId(8L).resultId(301L).build();
        when(examService.evaluateAndSaveSubmission(anyLong(), any(), any(), any())).thenReturn(res);
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("EXAM_START_TIME_8", System.currentTimeMillis() - 100_000);
        session.setAttribute("EXAM_DURATION_SECONDS_8", 3600);
        session.setAttribute("ACTIVE_EXAM_COURSE_ID", 3L);
        session.setAttribute("ACTIVE_EXAM_LESSON_ID", 12L);
        mvc.perform(post("/exams/8/submit").param("q_1", "11").param("timeSpentSeconds", "30").param("activeExamCourseId", "99")
                .principal(learner).session(session)).andExpect(redirectedUrl("/exams/result/8?resultId=301"));
        assertThat(submittedTime()).isBetween(99, 102);
        assertThat(submitted()).containsEntry("q_1", "11").doesNotContainKeys("activeExamCourseId", "activeExamLessonId");
        assertThat(session.getAttribute("EXAM_START_TIME_8")).isNull();
        assertThat(session.getAttribute("EXAM_DURATION_SECONDS_8")).isNull();
        assertThat(session.getAttribute("EXAM_RESULT_8")).isSameAs(res);
    }

    // @G submitExam(Long id, Map allParams, Integer timeSpentSeconds, HttpSession, Principal)
    // @T Boundary
    // @P Exam #8 lasts 60 minutes (read from the database, not in session); EXAM_START_TIME_8 = 3605 s ago
    // @I POST /exams/8/submit, timeSpentSeconds=0
    // @E Return: time sent to the service is capped to 3600 s (inside the 15 s grace, treated as auto-submit)
    @Test
    @DisplayName("UTC_EXAMC_007 submit just after the time limit")
    void UTC_EXAMC_007() throws Exception {
        courseExam(8, "JLPT_MOCK", null);
        when(examService.evaluateAndSaveSubmission(anyLong(), any(), any(), any())).thenReturn(ExamResultResponse.builder().examId(8L).build());
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("EXAM_START_TIME_8", System.currentTimeMillis() - 3_605_000);
        mvc.perform(post("/exams/8/submit").param("timeSpentSeconds", "0").principal(learner).session(session))
                .andExpect(redirectedUrl("/exams/result/8"));
        assertThat(submittedTime()).isEqualTo(3600);
    }

    // @G submitExam(Long id, Map allParams, Integer timeSpentSeconds, HttpSession, Principal)
    // @T Boundary
    // @P EXAM_DURATION_SECONDS_8=3600; EXAM_START_TIME_8 = 3700 s ago
    // @I (1) POST /exams/8/submit with autoSubmitted=true; (2) the same without autoSubmitted
    // @E Return: (1) time sent = 3600 (browser auto-submit accepted up to 180 s late); (2) time sent ≈ 3700 (left for the service to reject)
    @Test
    @DisplayName("UTC_EXAMC_008 auto-submit after timeout")
    void UTC_EXAMC_008() throws Exception {
        when(examService.evaluateAndSaveSubmission(anyLong(), any(), any(), any())).thenReturn(ExamResultResponse.builder().examId(8L).build());
        MockHttpSession s1 = new MockHttpSession();
        s1.setAttribute("EXAM_START_TIME_8", System.currentTimeMillis() - 3_700_000);
        s1.setAttribute("EXAM_DURATION_SECONDS_8", 3600);
        mvc.perform(post("/exams/8/submit").param("autoSubmitted", "true").principal(learner).session(s1));
        assertThat(submittedTime()).isEqualTo(3600);
        org.mockito.Mockito.clearInvocations(examService);
        MockHttpSession s2 = new MockHttpSession();
        s2.setAttribute("EXAM_START_TIME_8", System.currentTimeMillis() - 3_700_000);
        s2.setAttribute("EXAM_DURATION_SECONDS_8", 3600);
        mvc.perform(post("/exams/8/submit").principal(learner).session(s2));
        assertThat(submittedTime()).isBetween(3699, 3702);
    }

    // @G submitExam(Long id, Map allParams, Integer timeSpentSeconds, HttpSession, Principal)
    // @T Boundary
    // @P No start time in session; exam #8 is not in the database
    // @I POST /exams/8/submit, timeSpentSeconds=-5
    // @E Return: time sent to the service = 0
    @Test
    @DisplayName("UTC_EXAMC_009 negative time spent")
    void UTC_EXAMC_009() throws Exception {
        when(examService.evaluateAndSaveSubmission(anyLong(), any(), any(), any())).thenReturn(ExamResultResponse.builder().examId(8L).build());
        mvc.perform(post("/exams/8/submit").param("timeSpentSeconds", "-5").principal(learner)).andExpect(redirectedUrl("/exams/result/8"));
        assertThat(submittedTime()).isZero();
    }

    // ---------- result page: course exams ----------

    // @G examResultPage(Long id, Long resultId, Model, HttpSession, Principal) – next lesson after a course exam
    // @T Normal
    // @P Session has MIDTERM result of exam #8 (course #3); course #3 lessons: #10 (exam #8), #11
    // @I GET /exams/result/8
    // @E Return: view result; isCourseExam=true; recommendation cleared; nextLessonUrl="/learning/lessons/11", nextLessonLabel="Tiếp tục bài học tiếp theo"
    @Test
    @DisplayName("UTC_EXAMC_012 next lesson after midterm")
    void UTC_EXAMC_012() throws Exception {
        courseExam(8, "MIDTERM", 3L);
        lesson(10, "EXAM", 8L, "ACTIVE");
        lesson(11, "VIDEO", null, "ACTIVE");
        ExamResultResponse res = result(8, "MIDTERM", "N5", 80);
        MvcResult r = resultPage(withResult(res), 8);
        assertThat(model(r)).containsEntry("isCourseExam", true).containsEntry("nextLessonUrl", "/learning/lessons/11")
                .containsEntry("nextLessonLabel", "Tiếp tục bài học tiếp theo");
        assertThat(res.getRecommendation()).isNull();
    }

    // @G examResultPage(Long id, Long resultId, Model, HttpSession, Principal) – next lesson after a course exam
    // @T Boundary
    // @P FINAL exam #8 of course #3 is the last lesson (#11) of the course
    // @I GET /exams/result/8
    // @E Return: nextLessonUrl="/courses/3", nextLessonLabel="Quay lại danh sách bài học"
    @Test
    @DisplayName("UTC_EXAMC_013 course exam is the last lesson")
    void UTC_EXAMC_013() throws Exception {
        courseExam(8, "FINAL", 3L);
        lesson(10, "VIDEO", null, "ACTIVE");
        lesson(11, "EXAM", 8L, "ACTIVE");
        MvcResult r = resultPage(withResult(result(8, "FINAL", "N5", 90)), 8);
        assertThat(model(r)).containsEntry("nextLessonUrl", "/courses/3").containsEntry("nextLessonLabel", "Quay lại danh sách bài học");
    }

    // @G examResultPage(Long id, Long resultId, Model, HttpSession, Principal) – next lesson after a course exam
    // @T Normal
    // @P MIDTERM exam #8 has no course; session ACTIVE_EXAM_COURSE_ID="3", ACTIVE_EXAM_LESSON_ID="10"; course #3 lessons #10, #11 (INACTIVE), #12
    // @I GET /exams/result/8
    // @E Return: no course link may be inferred from session state.
    @Test
    @DisplayName("UTC_EXAMC_014 no next lesson from stale session")
    void UTC_EXAMC_014() throws Exception {
        courseExam(8, "MIDTERM", null);
        lesson(10, "EXAM", null, "ACTIVE");
        lesson(11, "VIDEO", null, "INACTIVE");
        lesson(12, "VIDEO", null, "ACTIVE");
        MockHttpSession session = withResult(result(8, "MIDTERM", "N5", 80));
        session.setAttribute("ACTIVE_EXAM_COURSE_ID", "3");
        session.setAttribute("ACTIVE_EXAM_LESSON_ID", "10");
        assertThat(model(resultPage(session, 8))).containsEntry("nextLessonUrl", "/learning/courses");
    }

    // @G examResultPage(Long id, Long resultId, Model, HttpSession, Principal) – next lesson after a course exam
    // @T Normal
    // @P MIDTERM exam #8 has no course and no session data; active lesson #20 of course #4 links to exam #8; course #4 lessons #20, #21
    // @I GET /exams/result/8 (session values "x" are not numbers)
    // @E Return: course #4 is found from the linked lesson; nextLessonUrl="/learning/lessons/21"
    @Test
    @DisplayName("UTC_EXAMC_015 next lesson from lesson linked to exam")
    void UTC_EXAMC_015() throws Exception {
        courseExam(8, "MIDTERM", null);
        Lesson inactive = Lesson.builder().examId(8L).status("INACTIVE").build();
        Lesson linked = lesson(20, "EXAM", 8L, "ACTIVE");
        linked.setCourse(Course.builder().id(4L).build());
        lesson(21, "VIDEO", null, "ACTIVE");
        when(lessons.findByExamId(8L)).thenReturn(List.of(inactive, linked));
        MockHttpSession session = withResult(result(8, "MIDTERM", "N5", 80));
        session.setAttribute("ACTIVE_EXAM_COURSE_ID", "x");
        session.setAttribute("ACTIVE_EXAM_LESSON_ID", "x");
        assertThat(model(resultPage(session, 8))).containsEntry("nextLessonUrl", "/learning/lessons/21");
        verify(lessons).findByCourseIdOrderByOrderIndexAsc(4L);
    }

    // @G examResultPage(Long id, Long resultId, Model, HttpSession, Principal) – next lesson after a course exam
    // @T Boundary
    // @P MIDTERM exam #8 is not in the database and no lesson links to it
    // @I GET /exams/result/8
    // @E Return: nextLessonUrl="/learning/courses", nextLessonLabel="Tiếp tục bài học tiếp theo"
    @Test
    @DisplayName("UTC_EXAMC_016 next lesson unknown")
    void UTC_EXAMC_016() throws Exception {
        MvcResult r = resultPage(withResult(result(8, "MIDTERM", "N5", 80)), 8);
        assertThat(model(r)).containsEntry("nextLessonUrl", "/learning/courses").containsEntry("nextLessonLabel", "Tiếp tục bài học tiếp theo");
    }

    // @G examResultPage(Long id, Long resultId, Model, HttpSession, Principal) – next lesson after a course exam
    // @T Normal
    // @P Exams #8 (FINAL) and #9 (MIDTERM) of course #3 are not linked to lessons; course lessons: #1 video, #2 exam, #3 video, #4 exam, #5 video
    // @I GET /exams/result/8, then GET /exams/result/9
    // @E Return: after FINAL nextLessonUrl="/learning/lessons/5" (after the last exam lesson); after MIDTERM "/learning/lessons/3" (after the first exam lesson)
    @Test
    @DisplayName("UTC_EXAMC_017 next lesson by exam type")
    void UTC_EXAMC_017() throws Exception {
        courseExam(8, "FINAL", 3L);
        courseExam(9, "MIDTERM", 3L);
        lesson(1, "VIDEO", null, "ACTIVE"); lesson(2, "EXAM", null, "ACTIVE").setSectionName("Kiểm tra giữa kỳ");
        lesson(3, "VIDEO", null, "ACTIVE"); lesson(4, "EXAM", null, "ACTIVE").setSectionName("Kiểm tra cuối kỳ");
        lesson(5, "VIDEO", null, "ACTIVE");
        assertThat(model(resultPage(withResult(result(8, "FINAL", "N5", 80)), 8))).containsEntry("nextLessonUrl", "/learning/lessons/5");
        assertThat(model(resultPage(withResult(result(9, "MIDTERM", "N5", 80)), 9))).containsEntry("nextLessonUrl", "/learning/lessons/3");
    }

    // @G examHistoryDetailPage(Long resultId, HttpSession, Model, Principal)
    // @T Normal
    // @P Result #301 of user #20 is a MIDTERM result of exam #8 (course #3, lessons #10 exam #8, #11)
    // @I GET /exams/history/301
    // @E Return: view result; isHistoricalView=true, isCourseExam=true, nextLessonUrl="/learning/lessons/11"; recommendation cleared
    @Test
    @DisplayName("UTC_EXAMC_037 historical course exam result")
    void UTC_EXAMC_037() throws Exception {
        courseExam(8, "MIDTERM", 3L);
        lesson(10, "EXAM", 8L, "ACTIVE");
        lesson(11, "VIDEO", null, "ACTIVE");
        ExamResultResponse res = result(8, "MIDTERM", "N5", 70);
        when(examService.getHistoricalResult(301L, 20L)).thenReturn(res);
        MvcResult r = mvc.perform(get("/exams/history/301").principal(learner)).andExpect(view().name(RESULT)).andReturn();
        assertThat(model(r)).containsEntry("isHistoricalView", true).containsEntry("isCourseExam", true)
                .containsEntry("nextLessonUrl", "/learning/lessons/11").containsEntry("activeMenu", "history");
        assertThat(res.getRecommendation()).isNull();
    }

    // ---------- result page: JLPT mock ----------

    // @G examResultPage(Long id, Long resultId, Model, HttpSession, Principal) – JLPT mock recommendation
    // @T Normal
    // @P No result in session; result #301 (JLPT_MOCK, level " n3 ") belongs to user #20; recommendation service returns a recommendation
    // @I GET /exams/result/8?resultId=301
    // @E Return: view result; result read from history; recommendations asked with level "N3", hasStudied "YES", assigned "N3"; recommendationData in model; activeMenu="exams"
    @Test
    @DisplayName("UTC_EXAMC_018 mock exam result from history with recommendation")
    void UTC_EXAMC_018() throws Exception {
        ExamResultResponse res = result(8, "JLPT_MOCK", " n3 ", 70);
        ExamRecommendationDto rec = ExamRecommendationDto.builder().targetLevel("N3").build();
        when(examService.getHistoricalResult(301L, 20L)).thenReturn(res);
        when(recommendations.getRecommendationsFromExamResult(res, 20L, "N3", "YES", "N3")).thenReturn(rec);
        MvcResult r = mvc.perform(get("/exams/result/8").param("resultId", "301").principal(learner)).andExpect(view().name(RESULT)).andReturn();
        assertThat(model(r)).containsEntry("recommendationData", rec).containsEntry("activeMenu", "exams")
                .containsEntry("isCourseExam", false);
    }

    // @G examResultPage(Long id, Long resultId, Model, HttpSession, Principal) – JLPT mock recommendation
    // @T Abnormal
    // @P Session has a JLPT_MOCK result without level; the recommendation service throws RuntimeException
    // @I GET /exams/result/8
    // @E Return: view result without recommendationData; recommendations were asked with level "N4"
    // @E Log Message: "Could not generate recommendations for exam: ai down"
    @Test
    @DisplayName("UTC_EXAMC_019 mock exam recommendation fails")
    void UTC_EXAMC_019() throws Exception {
        ExamResultResponse res = result(8, "JLPT_MOCK", null, 50);
        when(recommendations.getRecommendationsFromExamResult(any(), any(), anyString(), anyString(), anyString()))
                .thenThrow(new RuntimeException("ai down"));
        MvcResult r = resultPage(withResult(res), 8);
        assertThat(model(r)).doesNotContainKey("recommendationData");
        verify(recommendations).getRecommendationsFromExamResult(res, 20L, "N4", "YES", "N4");
    }

    // ---------- result page: placement ----------

    // @G examResultPage(Long id, Long resultId, Model, HttpSession, Principal) – placement recommendation
    // @T Normal
    // @P Result of exam #5 titled "Bài kiểm tra đầu vào" (no type), level N5, 80 %; no placement choices in session; user #20 target level N2, current N4; N2 course #52 exists but is not PUBLISHED-listed; recommendation service returns null
    // @I GET /exams/result/5
    // @E Return: activeMenu="placement"; assignedLevel="N5", targetLevel="N2" (from the user), hasStudied="NO", isAssessmentOk=true, recommendedCourse = course #52 (N2); user saved with current level N5
    @Test
    @DisplayName("UTC_EXAMC_020 placement uses user target level")
    void UTC_EXAMC_020() throws Exception {
        user.setTargetJlptLevel("N2");
        user.setCurrentJlptLevel("N4");
        Course n2 = Fx.course(52, "N2 Course", "N2", "DRAFT");
        when(courses.findAll()).thenReturn(List.of(n2));
        ExamResultResponse res = result(5, null, "N5", 80);
        res.setExamTitle("Bài kiểm tra đầu vào");
        MvcResult r = resultPage(withResult(res), 5);
        assertThat(model(r)).containsEntry("activeMenu", "placement").containsEntry("assignedLevel", "N5").containsEntry("targetLevel", "N2")
                .containsEntry("hasStudied", "NO").containsEntry("isAssessmentOk", true).containsEntry("recommendedCourse", n2)
                .containsEntry("targetCourse", n2);
        assertThat(user.getCurrentJlptLevel()).isEqualTo("N5");
        verify(users).save(user);
    }

    // @G examResultPage(Long id, Long resultId, Model, HttpSession, Principal) – placement recommendation
    // @T Normal
    // @P Placement result of exam #5, 40 %; session placement_has_studied="yes", placement_assigned_level=" n3 "; user has no target level; no N3 course; latest published course #60; user #20 is enrolled in it
    // @I GET /exams/result/5
    // @E Return: assignedLevel="N3", targetLevel="N3" (studied = same level), hasStudied="YES", isAssessmentOk=false, recommendedCourse = course #60, isRecommendedCourseEnrolled=true
    @Test
    @DisplayName("UTC_EXAMC_021 placement for learner who studied")
    void UTC_EXAMC_021() throws Exception {
        user.setTargetJlptLevel(null);
        Course latest = Fx.course(60, "Khóa mới", "N1", "PUBLISHED");
        when(courses.findByStatusOrderByCreatedAtDesc("PUBLISHED")).thenReturn(List.of(latest));
        when(registrations.existsEligibleByUserIdAndCourseId(20L, 60L)).thenReturn(true);
        MockHttpSession session = withResult(result(5, "PLACEMENT_TEST", "N5", 40));
        session.setAttribute("placement_has_studied", "yes");
        session.setAttribute("placement_assigned_level", " n3 ");
        MvcResult r = resultPage(session, 5);
        assertThat(model(r)).containsEntry("assignedLevel", "N3").containsEntry("targetLevel", "N3").containsEntry("hasStudied", "YES")
                .containsEntry("isAssessmentOk", false).containsEntry("recommendedCourse", latest)
                .containsEntry("isRecommendedCourseEnrolled", true);
    }

    // @G examResultPage(Long id, Long resultId, Model, HttpSession, Principal) – placement recommendation
    // @T Normal
    // @P Placement result without level, 65 %; no session choices; user target level null; recommendation service returns primary course #70 (enrolled)
    // @I GET /exams/result/5
    // @E Return: assignedLevel="N4" (default), targetLevel="N3" (next level), hasStudied="NO"; recommendedCourse = course #70 from the service, isRecommendedCourseEnrolled=true, recommendationData in model
    @Test
    @DisplayName("UTC_EXAMC_022 placement recommendation from service")
    void UTC_EXAMC_022() throws Exception {
        user.setTargetJlptLevel(null);
        Course c70 = Fx.course(70, "N3 Course", "N3", "PUBLISHED");
        ExamRecommendationDto rec = ExamRecommendationDto.builder()
                .primaryCourse(RecommendedCourseItem.builder().course(c70).isEnrolled(true).build()).build();
        when(recommendations.getRecommendationsFromExamResult(any(), eq(20L), eq("N3"), eq("NO"), eq("N4"))).thenReturn(rec);
        MvcResult r = resultPage(withResult(result(5, "PLACEMENT_TEST", null, 65)), 5);
        assertThat(model(r)).containsEntry("assignedLevel", "N4").containsEntry("targetLevel", "N3").containsEntry("hasStudied", "NO")
                .containsEntry("recommendedCourse", c70).containsEntry("isRecommendedCourseEnrolled", true)
                .containsEntry("recommendationData", rec);
    }

    // @G examResultPage(Long id, Long resultId, Model, HttpSession, Principal) – placement recommendation
    // @T Abnormal
    // @P Placement result titled "Placement N2" (no type), level N2, 70 %; session placement_target_level=" n1 "; no N1/N2 course; only course #80 (N5) exists; recommendation service throws; saving the user throws
    // @I GET /exams/result/5
    // @E Return: view result; targetLevel="N1", assignedLevel="N2", hasStudied="NO", recommendedCourse = course #80 (any course); page still renders
    // @E Log Message: "Could not generate recommendations from exam result: ai down"; "Could not sync user target level: db down"
    @Test
    @DisplayName("UTC_EXAMC_023 placement with failing services")
    void UTC_EXAMC_023() throws Exception {
        Course any = Fx.course(80, "N5 Course", "N5", "DRAFT");
        when(courses.findAll()).thenReturn(List.of(any));
        when(recommendations.getRecommendationsFromExamResult(any(), any(), anyString(), anyString(), anyString()))
                .thenThrow(new RuntimeException("ai down"));
        when(users.save(any())).thenThrow(new RuntimeException("db down"));
        ExamResultResponse res = result(5, null, "N2", 70);
        res.setExamTitle("Placement N2");
        MockHttpSession session = withResult(res);
        session.setAttribute("placement_target_level", " n1 ");
        MvcResult r = resultPage(session, 5);
        assertThat(model(r)).containsEntry("targetLevel", "N1").containsEntry("assignedLevel", "N2").containsEntry("hasStudied", "NO")
                .containsEntry("recommendedCourse", any);
    }

    // ---------- AI explanation ----------

    // @G explainQuestionWithAi(Map req, HttpSession, Principal)
    // @T Normal
    // @P Question #101 has an English explanation "Because B is polite."; AI returns "[AI] B lịch sự hơn."
    // @I POST /exams/ai-explain {questionId: 101, content, options [A, B], correctAnswer B, no userAnswer, no level/skill}
    // @E Return: JSON ok=true, explanation="[AI] B lịch sự hơn."; question explanation replaced with "[AI] B lịch sự hơn." (no double prefix); AI asked with level N5 and skill VOCABULARY
    @Test
    @DisplayName("UTC_EXAMC_026 AI explanation replaces English one")
    void UTC_EXAMC_026() throws Exception {
        Question q = Fx.mcq(101, "N4", "VOCABULARY");
        q.setExplanation("Because B is polite.");
        when(questions.findById(101L)).thenReturn(Optional.of(q));
        when(ai.explainAnswer(anyString(), anyList(), anyString(), anyString(), anyString()))
                .thenReturn(new ExplainAnswerResult(true, "[AI] B lịch sự hơn.", null));
        mvc.perform(post("/exams/ai-explain").contentType(MediaType.APPLICATION_JSON).principal(learner)
                        .content("{\"questionId\":101,\"content\":\"問題\",\"options\":[\"A\",\"B\"],\"correctAnswer\":\"B\"}"))
                .andExpect(jsonPath("$.ok").value(true)).andExpect(jsonPath("$.explanation").value("[AI] B lịch sự hơn."));
        assertThat(q.getExplanation()).isEqualTo("[AI] B lịch sự hơn.");
        verify(ai).explainAnswer("問題", List.of("A", "B"), "B", "N5", "VOCABULARY");
    }

    // @G explainQuestionWithAi(Map req, HttpSession, Principal)
    // @T Abnormal
    // @P (1) AI returns an error message "Hết hạn mức"; (2) AI answers but questionId is "abc"
    // @I (1) POST /exams/ai-explain {content}; (2) POST /exams/ai-explain {questionId: "abc", content, options: "A"}
    // @E Return: (1) JSON ok=false, message="Hết hạn mức"; (2) JSON ok=true and no question is saved
    @Test
    @DisplayName("UTC_EXAMC_027 AI error message and bad question id")
    void UTC_EXAMC_027() throws Exception {
        when(ai.explainAnswer(any(), anyList(), any(), any(), any()))
                .thenReturn(new ExplainAnswerResult(true, " ", "Hết hạn mức"))
                .thenReturn(new ExplainAnswerResult(true, "Giải thích", null));
        mvc.perform(post("/exams/ai-explain").contentType(MediaType.APPLICATION_JSON).principal(learner).content("{\"content\":\"問題\"}"))
                .andExpect(jsonPath("$.ok").value(false)).andExpect(jsonPath("$.message").value("Hết hạn mức"));
        mvc.perform(post("/exams/ai-explain").contentType(MediaType.APPLICATION_JSON).principal(learner)
                        .content("{\"questionId\":\"abc\",\"content\":\"問題\",\"options\":\"A\"}"))
                .andExpect(jsonPath("$.ok").value(true));
        verify(questions, never()).save(any());
    }

    @Test
    void savedVietnameseExplanationIsReusedWithoutCallingAi() throws Exception {
        Question q = Fx.mcq(101, "N4", "VOCABULARY");
        q.setExplanation("[AI] - Nghĩa câu: Tôi học.\n- Đáp án đúng (B): vì lịch sự.");
        when(questions.findById(101L)).thenReturn(Optional.of(q));
        mvc.perform(post("/exams/ai-explain").contentType(MediaType.APPLICATION_JSON).principal(learner)
                        .content("{\"questionId\":101,\"content\":\"問題\"}"))
                .andExpect(jsonPath("$.ok").value(true)).andExpect(jsonPath("$.cached").value(true))
                .andExpect(jsonPath("$.explanation").value("- Nghĩa câu: Tôi học.\n- Đáp án đúng (B): vì lịch sự."));
        verify(ai, never()).explainAnswer(any(), any(), any(), any(), any());
        verify(questions, never()).save(any());
    }

    @Test
    void unusableAiAnswerIsNotTurnedIntoAnExplanation() {
        var engine = org.mockito.Mockito.mock(com.jeps.modules.exam.service.JavaAiEngineService.class);
        var client = new com.jeps.modules.exam.service.AiQuestionGeneratorClient("http://unused");
        org.springframework.test.util.ReflectionTestUtils.setField(client, "aiEngine", engine);
        when(engine.generateJsonWithLlm(anyString(), org.mockito.ArgumentMatchers.anyDouble(),
                org.mockito.ArgumentMatchers.anyInt())).thenReturn("{\"explanation\": \"- Nghĩa");
        assertThat(client.explainAnswer("問題", List.of("A"), "A", "N5", "GRAMMAR").explanation()).isNull();
        // Lời giải lưu dùng chung nên prompt chỉ được nói về đáp án đúng.
        var prompt = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(engine).generateJsonWithLlm(prompt.capture(), org.mockito.ArgumentMatchers.anyDouble(),
                org.mockito.ArgumentMatchers.anyInt());
        assertThat(prompt.getValue()).contains("Đáp án đúng (A)").doesNotContain("Chưa đúng");
    }

    @Test
    void mockRequiresOneSpecificLevel() throws Exception {
        mvc.perform(get("/exams/mock/random").param("level", "ALL").principal(learner))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isBadRequest());
    }

    @Test
    void randomMockStartsSelectedExam() throws Exception {
        when(examService.getRandomMockExam("N3")).thenReturn(42L);
        mvc.perform(get("/exams/mock/random").param("level", "N3").principal(learner))
                .andExpect(redirectedUrl("/exams/42/start"));
    }

    @Test
    void levelWithoutExamReturnsToLevelChoiceWithMessage() throws Exception {
        var noExam = new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.NOT_FOUND, "x");
        when(examService.getRandomMockExam("N2")).thenThrow(noExam);
        when(examService.getPlacementExamForTaking("N3")).thenThrow(noExam);
        var flash = org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash();
        MockHttpSession session = new MockHttpSession();
        mvc.perform(get("/exams/mock/random").param("level", "n2").principal(learner))
                .andExpect(redirectedUrl("/exams/mock"))
                .andExpect(flash.attribute("noExamMessage", "Bậc N2 hiện chưa có đề thi thử. Vui lòng chọn bậc khác."));
        mvc.perform(get("/exams/placement/take").param("targetLevel", "N3").param("assignedLevel", "N3")
                        .principal(learner).session(session))
                .andExpect(redirectedUrl("/exams/placement"))
                .andExpect(flash.attribute("noExamMessage", "Bậc N3 hiện chưa có đề kiểm tra đầu vào. Vui lòng chọn bậc khác."));
        assertThat(session.getAttribute("placement_assigned_level")).isNull();
        verify(examService, never()).startOrGetAttemptStartTime(any(), any());
    }
}
