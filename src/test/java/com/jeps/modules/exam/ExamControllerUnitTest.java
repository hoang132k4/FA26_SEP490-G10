package com.jeps.modules.exam;

import com.jeps.common.util.CurrentUserSession;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.dto.ExamRecommendationDto;
import com.jeps.modules.course.dto.RecommendedCourseItem;
import com.jeps.modules.course.repository.CourseRegistrationRepository;
import com.jeps.modules.course.repository.CourseRepository;
import com.jeps.modules.course.service.CourseRecommendationService;
import com.jeps.modules.exam.controller.ExamController;
import com.jeps.modules.exam.dto.ExamCardDto;
import com.jeps.modules.exam.dto.ExamHistoryDto;
import com.jeps.modules.exam.dto.ExamPrerequisiteResult;
import com.jeps.modules.exam.dto.ExamResultResponse;
import com.jeps.modules.exam.dto.ExamTakeResponse;
import com.jeps.modules.exam.entity.Exam;
import com.jeps.modules.exam.repository.ExamRepository;
import com.jeps.modules.exam.service.ExamService;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.ui.ConcurrentModel;
import org.springframework.ui.Model;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

import java.math.BigDecimal;
import java.security.Principal;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Test: ExamController (Center, Mock List, Placement, Milestone, Start, Submit, Result, History)")
class ExamControllerUnitTest {

    @Mock
    private ExamService examService;

    @Mock
    private CurrentUserSession currentUserSession;

    @Mock
    private UserRepository userRepository;

    @Mock
    private CourseRepository courseRepository;

    @Mock
    private CourseRegistrationRepository courseRegistrationRepository;

    @Mock
    private CourseRecommendationService courseRecommendationService;

    @Mock
    private ExamRepository examRepository;

    private ExamController examController;

    private final Principal learnerPrincipal = () -> "learner@jeps.edu.vn";

    @BeforeEach
    void setUp() {
        examController = new ExamController(
                examService,
                currentUserSession,
                userRepository,
                courseRepository,
                courseRegistrationRepository,
                courseRecommendationService,
                examRepository
        );
    }

    private User sampleUser() {
        User u = User.builder().email("learner@jeps.edu.vn").username("learner").targetJlptLevel("N3").currentJlptLevel("N4").build();
        u.setId(10L);
        return u;
    }

    // ==================== examCenterPage ====================

    @Test
    @DisplayName("Abnormal: GET /exams chưa đăng nhập redirect /auth/login?continue=/exams")
    void examCenterPage_unauthenticated_redirectsToLogin() {
        MockHttpSession session = new MockHttpSession();
        when(currentUserSession.isAuthenticated(session)).thenReturn(false);

        String view = examController.examCenterPage(session, new ConcurrentModel(), null);

        assertEquals("redirect:/auth/login?continue=/exams", view);
    }

    @Test
    @DisplayName("Normal: GET /exams đã đăng nhập trả về pages/exam/center")
    void examCenterPage_authenticated_returnsCenterView() {
        Model model = new ConcurrentModel();
        String view = examController.examCenterPage(new MockHttpSession(), model, learnerPrincipal);

        assertEquals("pages/exam/center", view);
        assertEquals("exams", model.getAttribute("activeMenu"));
    }

    // ==================== jlptMockListPage ====================

    @Test
    @DisplayName("Normal: GET /exams/mock?level=n3 chuẩn hóa level=N3 và nạp danh sách đề thi")
    void jlptMockListPage_withLevel_normalizesAndReturnsList() {
        when(examService.getLearnerExams("N3")).thenReturn(List.of(ExamCardDto.builder().examId(1L).examTitle("Mock N3").build()));
        Model model = new ConcurrentModel();

        String view = examController.jlptMockListPage(" n3 ", new MockHttpSession(), model, learnerPrincipal);

        assertEquals("pages/exam/list", view);
        assertEquals("N3", model.getAttribute("activeLevel"));
        assertEquals(1, ((List<?>) model.getAttribute("exams")).size());
    }

    @Test
    @DisplayName("Boundary: GET /exams/mock không truyền level mặc định activeLevel=ALL")
    void jlptMockListPage_nullLevel_defaultsToAll() {
        when(examService.getLearnerExams("ALL")).thenReturn(Collections.emptyList());
        Model model = new ConcurrentModel();

        String view = examController.jlptMockListPage(null, new MockHttpSession(), model, learnerPrincipal);

        assertEquals("pages/exam/list", view);
        assertEquals("ALL", model.getAttribute("activeLevel"));
    }

    // ==================== Placement & Milestone & Start ====================

    @Test
    @DisplayName("Normal: GET /exams/placement trả về pages/exam/placement-intro")
    void startPlacementExam_authenticated_returnsIntro() {
        ExamTakeResponse take = ExamTakeResponse.builder().examId(5L).examTitle("Placement").build();
        when(examService.getPlacementExamForTaking()).thenReturn(take);
        Model model = new ConcurrentModel();

        String view = examController.startPlacementExam(new MockHttpSession(), model, learnerPrincipal);

        assertEquals("pages/exam/placement-intro", view);
        assertSame(take, model.getAttribute("exam"));
    }

    @Test
    @DisplayName("Normal: GET /exams/placement/take lưu thông tin khảo sát vào session và trả về take-exam")
    void takePlacementExam_storesSurveyAttributesAndReturnsTakeView() {
        MockHttpSession session = new MockHttpSession();
        ExamTakeResponse take = ExamTakeResponse.builder().examId(6L).jlptLevel("N4").build();
        when(examService.getPlacementExamForTaking("N4")).thenReturn(take);
        Model model = new ConcurrentModel();

        String view = examController.takePlacementExam("N3", "NO", null, "N4", session, model, learnerPrincipal);

        assertEquals("pages/exam/take-exam", view);
        assertEquals("N3", session.getAttribute("placement_target_level"));
        assertEquals("NO", session.getAttribute("placement_has_studied"));
        assertEquals("N4", session.getAttribute("placement_assigned_level"));
        assertSame(take, model.getAttribute("exam"));
    }

    @Test
    @DisplayName("Normal: GET /exams/milestone/{id} trả về take-exam")
    void startMilestoneExam_authenticated_returnsTakeView() {
        ExamTakeResponse take = ExamTakeResponse.builder().examId(12L).examType("MILESTONE").build();
        when(examService.getMilestoneExamForTaking(12L)).thenReturn(take);
        Model model = new ConcurrentModel();

        String view = examController.startMilestoneExam(12L, new MockHttpSession(), model, learnerPrincipal, new RedirectAttributesModelMap());

        assertEquals("pages/exam/take-exam", view);
        assertSame(take, model.getAttribute("exam"));
    }

    @Test
    @DisplayName("Bài thi cột mốc bị khóa chuyển về danh sách bài học của khóa")
    void startMilestoneExam_locked_redirectsToCourseLessons() {
        when(userRepository.findByEmailIgnoreCase("learner@jeps.edu.vn")).thenReturn(Optional.of(sampleUser()));
        when(examService.checkExamPrerequisites(12L, 10L)).thenReturn(
                ExamPrerequisiteResult.builder().unlocked(false).message("Chưa đủ bài học").build());
        when(examRepository.findById(12L)).thenReturn(Optional.of(
                new Exam(12L, "Cột mốc", "MILESTONE", "N4", 30, 10, 60, "ACTIVE", "", 2L)));
        RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();

        String view = examController.startMilestoneExam(12L, new MockHttpSession(),
                new ConcurrentModel(), learnerPrincipal, redirect);

        assertEquals("redirect:/learning/courses/2/lessons", view);
        assertEquals("Chưa đủ bài học", redirect.getFlashAttributes().get("errorMessage"));
    }

    @Test
    @DisplayName("Normal: GET /exams/milestones trả về pages/exam/milestone-list")
    void milestoneListPage_authenticated_returnsMilestoneList() {
        when(examService.getMilestoneExams(3L)).thenReturn(List.of(ExamCardDto.builder().examId(12L).build()));
        Model model = new ConcurrentModel();

        String view = examController.milestoneListPage(3L, new MockHttpSession(), model, learnerPrincipal);

        assertEquals("pages/exam/milestone-list", view);
        assertEquals(true, model.getAttribute("isMilestone"));
    }

    @Test
    @DisplayName("Normal: GET /exams/{id}/start trả về pages/exam/take-exam")
    void startExam_authenticated_returnsTakeView() {
        ExamTakeResponse take = ExamTakeResponse.builder().examId(8L).build();
        when(examService.getExamForTaking(8L)).thenReturn(take);
        Model model = new ConcurrentModel();

        String view = examController.startExam(8L, new MockHttpSession(), model, learnerPrincipal, new RedirectAttributesModelMap());

        assertEquals("pages/exam/take-exam", view);
        assertSame(take, model.getAttribute("exam"));
    }

    @Test
    @DisplayName("Bài thi bị khóa nhưng chưa gắn khóa học chuyển về danh sách khóa")
    void startExam_lockedWithoutCourse_redirectsToCourses() {
        when(userRepository.findByEmailIgnoreCase("learner@jeps.edu.vn")).thenReturn(Optional.of(sampleUser()));
        when(examService.checkExamPrerequisites(8L, 10L)).thenReturn(
                ExamPrerequisiteResult.builder().unlocked(false).message("Chưa đủ bài học").build());
        when(examRepository.findById(8L)).thenReturn(Optional.empty());

        String view = examController.startExam(8L, new MockHttpSession(), new ConcurrentModel(),
                learnerPrincipal, new RedirectAttributesModelMap());

        assertEquals("redirect:/courses", view);
    }

    // ==================== submitExam ====================

    @Test
    @DisplayName("Abnormal: POST /exams/{id}/submit chưa đăng nhập redirect /auth/login")
    void submitExam_unauthenticated_redirectsToLogin() {
        MockHttpSession session = new MockHttpSession();
        when(currentUserSession.isAuthenticated(session)).thenReturn(false);

        String view = examController.submitExam(8L, Map.of(), 100, session, null);

        assertEquals("redirect:/auth/login", view);
        verify(examService, never()).evaluateAndSaveSubmission(any(), any(), any(), any());
    }

    @Test
    @DisplayName("Normal: POST /exams/{id}/submit có resultId lưu vào session và redirect kèm ?resultId=")
    void submitExam_withResultId_savesToSessionAndRedirectsWithQueryParam() {
        User user = sampleUser();
        when(userRepository.findByEmailIgnoreCase("learner@jeps.edu.vn")).thenReturn(Optional.of(user));
        ExamResultResponse res = ExamResultResponse.builder().resultId(301L).score(140).passed(true).build();
        when(examService.evaluateAndSaveSubmission(eq(8L), eq(10L), anyMap(), eq(1200))).thenReturn(res);
        MockHttpSession session = new MockHttpSession();

        String view = examController.submitExam(8L, Map.of("q_1", "10"), 1200, session, learnerPrincipal);

        assertEquals("redirect:/exams/result/8?resultId=301", view);
        assertSame(res, session.getAttribute("EXAM_RESULT_8"));
    }

    @Test
    @DisplayName("Boundary: POST /exams/{id}/submit với resultId=null redirect /exams/result/{id} không có query param")
    void submitExam_nullResultId_redirectsWithoutQueryParam() {
        User user = sampleUser();
        when(userRepository.findByEmailIgnoreCase("learner@jeps.edu.vn")).thenReturn(Optional.of(user));
        ExamResultResponse res = ExamResultResponse.builder().resultId(null).score(100).build();
        when(examService.evaluateAndSaveSubmission(eq(8L), eq(10L), anyMap(), eq(60))).thenReturn(res);
        MockHttpSession session = new MockHttpSession();

        String view = examController.submitExam(8L, Map.of(), 60, session, learnerPrincipal);

        assertEquals("redirect:/exams/result/8", view);
    }

    @Test
    @DisplayName("Boundary: POST /exams/{id}/submit khi hết giờ tự động khóa và giới hạn timeSpent tối đa bằng thời lượng bài thi")
    void submitExam_timeExpired_clampsTimeSpentToMaxDuration() {
        User user = sampleUser();
        when(userRepository.findByEmailIgnoreCase("learner@jeps.edu.vn")).thenReturn(Optional.of(user));
        ExamResultResponse res = ExamResultResponse.builder().resultId(305L).score(90).build();
        when(examService.evaluateAndSaveSubmission(eq(8L), eq(10L), anyMap(), eq(1800))).thenReturn(res);
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("EXAM_START_TIME_8", System.currentTimeMillis() - 1900_000L);
        session.setAttribute("EXAM_DURATION_SECONDS_8", 1800);

        String view = examController.submitExam(8L, Map.of("q_1", "10", "autoSubmitted", "true"), 1950, session, learnerPrincipal);

        assertEquals("redirect:/exams/result/8?resultId=305", view);
        assertNull(session.getAttribute("EXAM_START_TIME_8"));
        assertNull(session.getAttribute("EXAM_DURATION_SECONDS_8"));
    }

    // ==================== examResultPage ====================

    @Test
    @DisplayName("Abnormal: GET /exams/result/{id} không có kết quả trong session và không có resultId ném 404 NOT_FOUND")
    void examResultPage_noSessionAndNoResultId_throws404() {
        when(userRepository.findByEmailIgnoreCase("learner@jeps.edu.vn")).thenReturn(Optional.of(sampleUser()));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> examController.examResultPage(8L, null, new ConcurrentModel(), new MockHttpSession(), learnerPrincipal));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
    }

    @Test
    @DisplayName("Normal: GET /exams/result/{id} đọc kết quả JLPT_MOCK từ session và trả về pages/exam/result")
    void examResultPage_mockResultInSession_returnsResultView() {
        when(userRepository.findByEmailIgnoreCase("learner@jeps.edu.vn")).thenReturn(Optional.of(sampleUser()));
        MockHttpSession session = new MockHttpSession();
        ExamResultResponse res = ExamResultResponse.builder().examType("JLPT_MOCK").jlptLevel("N3").score(120).passed(true).build();
        session.setAttribute("EXAM_RESULT_8", res);
        Model model = new ConcurrentModel();

        String view = examController.examResultPage(8L, null, model, session, learnerPrincipal);

        assertEquals("pages/exam/result", view);
        assertSame(res, model.getAttribute("result"));
        assertEquals("exams", model.getAttribute("activeMenu"));
    }

    @Test
    @DisplayName("Normal: GET /exams/result/{id} cho bài PLACEMENT_TEST tính toán khuyến nghị khóa học nền tảng khi dưới 60%")
    void examResultPage_placementResultBelow60_recommendsFoundationCourse() {
        User user = sampleUser();
        when(userRepository.findByEmailIgnoreCase("learner@jeps.edu.vn")).thenReturn(Optional.of(user));
        when(userRepository.findById(10L)).thenReturn(Optional.of(user));

        Course n4Course = Course.builder().title("JLPT N4").level("N4").status("PUBLISHED").build();
        n4Course.setId(40L);
        Course n3Course = Course.builder().title("JLPT N3").level("N3").status("PUBLISHED").build();
        n3Course.setId(30L);
        when(courseRepository.findByLevelAndStatus("N3", "PUBLISHED")).thenReturn(List.of(n3Course));
        when(courseRepository.findByLevelAndStatus("N4", "PUBLISHED")).thenReturn(List.of(n4Course));

        MockHttpSession session = new MockHttpSession();
        session.setAttribute("placement_target_level", "N3");
        session.setAttribute("placement_has_studied", "NO");
        session.setAttribute("placement_assigned_level", "N4");
        ExamResultResponse res = ExamResultResponse.builder()
                .examType("PLACEMENT_TEST")
                .jlptLevel("N4")
                .percentage(BigDecimal.valueOf(45.0))
                .build();
        session.setAttribute("EXAM_RESULT_5", res);

        Model model = new ConcurrentModel();
        String view = examController.examResultPage(5L, null, model, session, learnerPrincipal);

        assertEquals("pages/exam/result", view);
        assertEquals("placement", model.getAttribute("activeMenu"));
        assertEquals(false, model.getAttribute("isAssessmentOk"));
        assertSame(n4Course, model.getAttribute("recommendedCourse"));
    }

    @Test
    @DisplayName("Kết quả đầu vào từ lịch sử dùng hồ sơ và khóa học dự phòng khi session đã hết")
    void examResultPage_historicalPlacement_usesProfileAndCourseFallback() {
        User user = sampleUser();
        when(userRepository.findByEmailIgnoreCase("learner@jeps.edu.vn")).thenReturn(Optional.of(user));
        when(userRepository.findById(10L)).thenReturn(Optional.of(user));
        Course foundation = Course.builder().level("N4").status("DRAFT").build();
        foundation.setId(40L);
        Course target = Course.builder().level("N3").status("DRAFT").build();
        target.setId(30L);
        when(courseRepository.findAll()).thenReturn(List.of(foundation, target));
        ExamResultResponse result = ExamResultResponse.builder()
                .examType("PLACEMENT_TEST").jlptLevel("N4").percentage(BigDecimal.valueOf(45)).build();
        when(examService.getHistoricalResult(55L, 10L)).thenReturn(result);
        Model model = new ConcurrentModel();

        String view = examController.examResultPage(5L, 55L, model, new MockHttpSession(), learnerPrincipal);

        assertEquals("pages/exam/result", view);
        assertEquals("N3", model.getAttribute("targetLevel"));
        assertEquals("NO", model.getAttribute("hasStudied"));
        assertSame(foundation, model.getAttribute("recommendedCourse"));
    }

    @Test
    @DisplayName("Kết quả đầu vào vẫn hiển thị khóa học dự phòng khi dịch vụ gợi ý lỗi")
    void examResultPage_recommendationFailure_usesPublishedCourseAndSyncsProfile() {
        User user = User.builder().email("learner@jeps.edu.vn").username("learner")
                .currentJlptLevel("UNKNOWN").build();
        user.setId(10L);
        when(userRepository.findByEmailIgnoreCase("learner@jeps.edu.vn")).thenReturn(Optional.of(user));
        when(userRepository.findById(10L)).thenReturn(Optional.of(user));
        Course fallback = Course.builder().level("N4").status("PUBLISHED").build();
        fallback.setId(30L);
        when(courseRepository.findByStatusOrderByCreatedAtDesc("PUBLISHED")).thenReturn(List.of(fallback));
        ExamResultResponse result = ExamResultResponse.builder()
                .examType("PLACEMENT_TEST").jlptLevel("N5").percentage(BigDecimal.valueOf(75)).build();
        when(courseRecommendationService.getRecommendationsFromExamResult(eq(result), eq(10L),
                eq("N4"), eq("NO"), eq("N5"))).thenThrow(new IllegalStateException("Không có gợi ý"));
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("EXAM_RESULT_5", result);
        Model model = new ConcurrentModel();

        String view = examController.examResultPage(5L, null, model, session, learnerPrincipal);

        assertEquals("pages/exam/result", view);
        assertSame(fallback, model.getAttribute("recommendedCourse"));
        assertEquals("N4", user.getTargetJlptLevel());
        assertEquals("N5", user.getCurrentJlptLevel());
        verify(userRepository).save(user);
    }

    @Test
    @DisplayName("Gợi ý cá nhân hóa ưu tiên khóa học chính và trạng thái đăng ký")
    void examResultPage_recommendationOverridesFallbackCourse() {
        User user = sampleUser();
        when(userRepository.findByEmailIgnoreCase("learner@jeps.edu.vn")).thenReturn(Optional.of(user));
        when(userRepository.findById(10L)).thenReturn(Optional.of(user));
        Course foundation = Course.builder().level("N4").build();
        foundation.setId(40L);
        Course target = Course.builder().level("N3").build();
        target.setId(30L);
        Course recommended = Course.builder().level("N3").build();
        recommended.setId(31L);
        when(courseRepository.findByLevelAndStatus("N3", "PUBLISHED")).thenReturn(List.of(target));
        when(courseRepository.findByLevelAndStatus("N4", "PUBLISHED")).thenReturn(List.of(foundation));
        ExamResultResponse result = ExamResultResponse.builder()
                .examType("PLACEMENT_TEST").jlptLevel("N4").percentage(BigDecimal.valueOf(45)).build();
        when(courseRecommendationService.getRecommendationsFromExamResult(result, 10L, "N3", "NO", "N4"))
                .thenReturn(ExamRecommendationDto.builder().primaryCourse(
                        RecommendedCourseItem.builder().course(recommended).isEnrolled(true).build()).build());
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("placement_target_level", "N3");
        session.setAttribute("placement_has_studied", "NO");
        session.setAttribute("placement_assigned_level", "N4");
        session.setAttribute("EXAM_RESULT_5", result);
        Model model = new ConcurrentModel();

        assertEquals("pages/exam/result",
                examController.examResultPage(5L, null, model, session, learnerPrincipal));
        assertSame(recommended, model.getAttribute("recommendedCourse"));
        assertEquals(true, model.getAttribute("isRecommendedCourseEnrolled"));
    }

    @ParameterizedTest
    @CsvSource({"N5,N4,NO", "N4,N3,NO", "N3,N2,NO", "N2,N1,NO", "N1,N1,YES"})
    @DisplayName("Kết quả đầu vào tự xác định mục tiêu học khi học viên chưa chọn JLPT level")
    void examResultPage_withoutTargetLevel_derivesNextLevel(String assigned, String target, String studied) {
        User user = User.builder().email("learner@jeps.edu.vn").username("learner")
                .targetJlptLevel(null).build();
        user.setId(10L);
        when(userRepository.findByEmailIgnoreCase("learner@jeps.edu.vn")).thenReturn(Optional.of(user));
        when(userRepository.findById(10L)).thenReturn(Optional.of(user));
        ExamResultResponse result = ExamResultResponse.builder()
                .examType("PLACEMENT_TEST").jlptLevel(assigned).percentage(BigDecimal.valueOf(70)).build();
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("EXAM_RESULT_5", result);
        Model model = new ConcurrentModel();

        assertEquals("pages/exam/result",
                examController.examResultPage(5L, null, model, session, learnerPrincipal));
        assertEquals(target, model.getAttribute("targetLevel"));
        assertEquals(studied, model.getAttribute("hasStudied"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Bài đánh giá đầu vào", "Placement assessment"})
    @DisplayName("Kết quả được nhận diện là bài đầu vào từ tiêu đề cũ")
    void examResultPage_legacyPlacementTitle_usesPlacementRecommendations(String title) {
        when(userRepository.findByEmailIgnoreCase("learner@jeps.edu.vn"))
                .thenReturn(Optional.of(sampleUser()));
        ExamResultResponse result = ExamResultResponse.builder()
                .examTitle(title).jlptLevel("N4").percentage(BigDecimal.valueOf(70)).build();
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("EXAM_RESULT_5", result);
        Model model = new ConcurrentModel();

        assertEquals("pages/exam/result",
                examController.examResultPage(5L, null, model, session, learnerPrincipal));
        assertEquals("placement", model.getAttribute("activeMenu"));
    }

    @Test
    @DisplayName("Trang kết quả yêu cầu đăng ký khi chưa xác thực")
    void examResultPage_unauthenticated_redirectsToRegistration() {
        MockHttpSession session = new MockHttpSession();

        assertEquals("redirect:/auth/register?continue=/exams/result/5",
                examController.examResultPage(5L, null, new ConcurrentModel(), session, null));
    }

    // ==================== examHistoryPage & examHistoryDetailPage ====================

    @Test
    @DisplayName("Normal: GET /exams/history trả về danh sách lịch sử thi của học viên")
    void examHistoryPage_authenticated_returnsHistoryList() {
        when(userRepository.findByEmailIgnoreCase("learner@jeps.edu.vn")).thenReturn(Optional.of(sampleUser()));
        when(examService.getLearnerExamHistory(10L)).thenReturn(List.of(ExamHistoryDto.builder().resultId(1L).build()));
        Model model = new ConcurrentModel();

        String view = examController.examHistoryPage(new MockHttpSession(), model, learnerPrincipal);

        assertEquals("pages/exam/history-list", view);
        assertEquals("history", model.getAttribute("activeMenu"));
        assertEquals(1, ((List<?>) model.getAttribute("historyList")).size());
    }

    @Test
    @DisplayName("Abnormal: GET /exams/history/{resultId} không xác định được userId ném 401 UNAUTHORIZED")
    void examHistoryDetailPage_nullUserId_throws401() {
        MockHttpSession session = new MockHttpSession();
        when(currentUserSession.isAuthenticated(session)).thenReturn(true);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> examController.examHistoryDetailPage(301L, session, new ConcurrentModel(), null));
        assertEquals(HttpStatus.UNAUTHORIZED, ex.getStatusCode());
    }

    @Test
    @DisplayName("Normal: GET /exams/history/{resultId} hợp lệ trả về pages/exam/result với isHistoricalView=true")
    void examHistoryDetailPage_valid_returnsHistoricalResult() {
        when(userRepository.findByEmailIgnoreCase("learner@jeps.edu.vn")).thenReturn(Optional.of(sampleUser()));
        ExamResultResponse res = ExamResultResponse.builder().resultId(301L).score(150).build();
        when(examService.getHistoricalResult(301L, 10L)).thenReturn(res);
        Model model = new ConcurrentModel();

        String view = examController.examHistoryDetailPage(301L, new MockHttpSession(), model, learnerPrincipal);

        assertEquals("pages/exam/result", view);
        assertEquals(true, model.getAttribute("isHistoricalView"));
        assertSame(res, model.getAttribute("result"));
    }

    @Test
    @DisplayName("Normal: GET /admin/exams trả về pages/admin/exam/list")
    void adminExamList_returnsAdminView() {
        assertEquals("pages/admin/exam/list", examController.adminExamList());
    }
}
