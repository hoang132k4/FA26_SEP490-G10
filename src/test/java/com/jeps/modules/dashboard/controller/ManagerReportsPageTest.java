package com.jeps.modules.dashboard.controller;

import com.jeps.modules.admin.entity.AdminUser;
import com.jeps.modules.admin.repository.AdminUserRepository;
import com.jeps.modules.manager.reports.dto.ManagerReportData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ManagerReportsPageTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AdminUserRepository userRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void createExamResultsTableForReportTests() {
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS exam_results (
                    user_id BIGINT, exam_id BIGINT, total_score INTEGER, percentage DECIMAL(5, 2),
                    passed_status BOOLEAN, end_time TIMESTAMP
                )
                """);
    }

    @Test
    @WithMockUser(roles = "MANAGER")
    void managerCanViewAndFilterReports() throws Exception {
        mockMvc.perform(get("/manager/reports")
                        .param("type", "course-enrollments")
                        .param("from", "2026-10-01")
                        .param("to", "2026-10-30"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Xem báo cáo")))
                .andExpect(content().string(containsString("Xuất báo cáo CSV")))
                .andExpect(content().string(containsString("Báo cáo đăng ký khóa học")));
    }

    @Test
    @WithMockUser(roles = "LEARNER")
    void learnerCannotOpenManagerReports() throws Exception {
        mockMvc.perform(get("/manager/reports"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "LEARNER")
    void learnerCannotViewOrExportReports() throws Exception {
        mockMvc.perform(get("/manager/reports"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/manager/reports/export").param("type", "exam-results"))
                .andExpect(status().isForbidden());
    }

    @Test
    void anonymousIsRedirectedToLogin() throws Exception {
        mockMvc.perform(get("/manager/reports"))
                .andExpect(status().is3xxRedirection());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void adminCanViewReports() throws Exception {
        mockMvc.perform(get("/manager/reports"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Xem báo cáo")));
    }

    @Test
    @WithMockUser(roles = "MANAGER")
    void courseEnrollmentReportListsRegistrationsWithinDateRange() throws Exception {
        seedCourseRegistration(97001L, 97001L, "range-in-user", "Range In", "N5 Cơ bản",
                "ACTIVE", 60, LocalDateTime.of(2026, 10, 15, 12, 0));

        MvcResult result = mockMvc.perform(get("/manager/reports")
                        .param("type", "course-enrollments")
                        .param("from", "2026-10-01")
                        .param("to", "2026-10-31"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Báo cáo đăng ký khóa học")))
                .andReturn();

        ManagerReportData report = (ManagerReportData) result.getModelAndView().getModel().get("report");
        assertThat(report.rows()).hasSize(1);
        assertThat(report.rows().get(0)).contains("97001", "Range In", "N5 Cơ bản", "N5", "60", "ACTIVE");
    }

    @Test
    @WithMockUser(roles = "MANAGER")
    void courseEnrollmentReportExcludesRegistrationsOutsideDateRange() throws Exception {
        seedCourseRegistration(97002L, 97002L, "outside-user", "Outside Range", "N4 Course",
                "ACTIVE", 10, LocalDateTime.of(2025, 1, 10, 12, 0));

        MvcResult result = mockMvc.perform(get("/manager/reports")
                        .param("type", "course-enrollments")
                        .param("from", "2026-10-01")
                        .param("to", "2026-10-31"))
                .andExpect(status().isOk())
                .andReturn();

        ManagerReportData report = (ManagerReportData) result.getModelAndView().getModel().get("report");
        assertThat(report.rows()).isEmpty();
    }

    @Test
    @WithMockUser(roles = "MANAGER")
    void reportWithOnlyFromDateIncludesLaterRegistrations() throws Exception {
        seedCourseRegistration(97003L, 97003L, "before-user", "Before Range", "N5",
                "ACTIVE", 20, LocalDateTime.of(2026, 3, 1, 12, 0));
        seedCourseRegistration(97004L, 97004L, "after-user", "After Range", "N4",
                "ACTIVE", 40, LocalDateTime.of(2026, 9, 1, 12, 0));

        MvcResult result = mockMvc.perform(get("/manager/reports")
                        .param("type", "course-enrollments")
                        .param("from", "2026-06-01"))
                .andExpect(status().isOk())
                .andReturn();

        ManagerReportData report = (ManagerReportData) result.getModelAndView().getModel().get("report");
        assertThat(report.rows()).hasSize(1);
        assertThat(report.rows().get(0)).contains("97004", "After Range");
    }

    @Test
    @WithMockUser(roles = "MANAGER")
    void reportRowsAreSortedNewestFirst() throws Exception {
        seedCourseRegistration(97005L, 97005L, "older-user", "Older", "N5",
                "ACTIVE", 10, LocalDateTime.of(2026, 10, 2, 12, 0));
        seedCourseRegistration(97006L, 97006L, "newer-user", "Newer", "N4",
                "ACTIVE", 80, LocalDateTime.of(2026, 10, 20, 12, 0));

        MvcResult result = mockMvc.perform(get("/manager/reports")
                        .param("type", "course-enrollments")
                        .param("from", "2026-10-01")
                        .param("to", "2026-10-31"))
                .andExpect(status().isOk())
                .andReturn();

        ManagerReportData report = (ManagerReportData) result.getModelAndView().getModel().get("report");
        assertThat(report.rows()).extracting(row -> row.get(1)).containsExactly("Newer", "Older");
    }

    @Test
    @WithMockUser(roles = "MANAGER")
    void examResultReportShowsScoreAndPassedLabel() throws Exception {
        seedExamResult(97007L, 97007L, "passed-user", "Passed Learner", "N5 Mock", 120, 66.67, true,
                LocalDateTime.of(2026, 10, 15, 12, 0));

        MvcResult result = mockMvc.perform(get("/manager/reports")
                        .param("type", "exam-results")
                        .param("from", "2026-10-01")
                        .param("to", "2026-10-31"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Báo cáo kết quả thi")))
                .andReturn();

        ManagerReportData report = (ManagerReportData) result.getModelAndView().getModel().get("report");
        assertThat(report.rows()).hasSize(1);
        assertThat(report.rows().get(0)).contains("97007", "Passed Learner", "N5 Mock", "N5", "120", "66.67", "Đạt");
    }

    @Test
    @WithMockUser(roles = "MANAGER")
    void failedExamResultIsLabelledNotPassed() throws Exception {
        seedExamResult(97008L, 97008L, "failed-user", "Failed Learner", "N5 Mock", 40, 22.22, false,
                LocalDateTime.of(2026, 10, 16, 12, 0));

        MvcResult result = mockMvc.perform(get("/manager/reports").param("type", "exam-results"))
                .andExpect(status().isOk())
                .andReturn();

        ManagerReportData report = (ManagerReportData) result.getModelAndView().getModel().get("report");
        assertThat(report.rows()).hasSize(1);
        assertThat(report.rows().get(0)).contains("Chưa đạt");
    }

    @Test
    @WithMockUser(roles = "MANAGER")
    void defaultReportTypeIsExamResults() throws Exception {
        mockMvc.perform(get("/manager/reports"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("selectedType", "exam-results"))
                .andExpect(model().attributeDoesNotExist("reportError"));
    }

    @Test
    @WithMockUser(roles = "MANAGER")
    void invalidReportTypeShowsErrorAndFallsBackToExamResults() throws Exception {
        mockMvc.perform(get("/manager/reports").param("type", "revenue"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("selectedType", "exam-results"))
                .andExpect(model().attributeExists("reportError"));
    }

    @Test
    @WithMockUser(roles = "MANAGER")
    void fromDateAfterToDateShowsErrorAndEmptyReport() throws Exception {
        MvcResult result = mockMvc.perform(get("/manager/reports")
                        .param("type", "course-enrollments")
                        .param("from", "2026-10-31")
                        .param("to", "2026-10-01"))
                .andExpect(status().isOk())
                .andExpect(model().attributeExists("reportError"))
                .andExpect(model().attributeExists("report"))
                .andReturn();
        ManagerReportData report = (ManagerReportData) result.getModelAndView().getModel().get("report");
        assertThat(report.rows()).isEmpty();
    }

    @Test
    @WithMockUser(roles = "MANAGER")
    void malformedDateReturnsBadRequest() throws Exception {
        mockMvc.perform(get("/manager/reports").param("from", "31/10/2026"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(roles = "MANAGER")
    void exportCourseEnrollmentsDownloadsCsvWithRows() throws Exception {
        seedCourseRegistration(97009L, 97009L, "export-user", "Export Learner", "N5 Course",
                "COMPLETED", 100, LocalDateTime.of(2026, 10, 15, 12, 0));

        MvcResult result = mockMvc.perform(get("/manager/reports/export")
                        .param("type", "course-enrollments")
                        .param("from", "2026-10-01")
                        .param("to", "2026-10-31"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"manager-report-course-enrollments.csv\""))
                .andReturn();
        String csv = new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);

        assertThat(result.getResponse().getContentType()).contains("text/csv");
        assertThat(csv).startsWith("\uFEFF");
        assertThat(csv).contains("\"97009\",\"Export Learner\",\"N5 Course\",\"N5\",\"100\",\"COMPLETED\"");
    }

    @Test
    @WithMockUser(roles = "MANAGER")
    void exportProtectsAgainstSpreadsheetFormulaInjection() throws Exception {
        seedCourseRegistration(97010L, 97010L, "formula-user", "=HYPERLINK(\"http://evil\")", "Formula Course",
                "COMPLETED", 100, LocalDateTime.of(2026, 10, 15, 12, 0));

        MvcResult result = mockMvc.perform(get("/manager/reports/export")
                        .param("type", "course-enrollments")
                        .param("from", "2026-10-01")
                        .param("to", "2026-10-31"))
                .andExpect(status().isOk())
                .andReturn();
        String csv = new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);

        assertThat(csv).contains("\"'=HYPERLINK(\"\"http://evil\"\")\"");
    }

    @Test
    @WithMockUser(roles = "MANAGER")
    void exportWithInvalidTypeReturns400() throws Exception {
        mockMvc.perform(get("/manager/reports/export").param("type", "revenue"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(roles = "MANAGER")
    void exportWithReversedDatesReturns400() throws Exception {
        mockMvc.perform(get("/manager/reports/export")
                        .param("from", "2026-10-31")
                        .param("to", "2026-10-01"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(roles = "MANAGER")
    void exportExamResultsUsesExamFileName() throws Exception {
        seedExamResult(97011L, 97011L, "exam-export-user", "Exam Export", "N5 Mock", 100, 55.55, true,
                LocalDateTime.of(2026, 10, 15, 12, 0));

        mockMvc.perform(get("/manager/reports/export").param("type", "exam-results"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"manager-report-exam-results.csv\""));
    }

    private void seedCourseRegistration(
            long userId, long courseId, String username, String fullName, String courseTitle,
            String status, int progress, LocalDateTime registeredAt) {
        userRepository.saveAndFlush(createUser(userId, username, fullName));
        jdbcTemplate.update("""
                INSERT INTO courses (course_id, title, level, price, duration_hours, lesson_count)
                VALUES (?, ?, 'N5', 0, 40, 30)
                """, courseId, courseTitle);
        jdbcTemplate.update("""
                INSERT INTO course_registrations
                    (user_id, course_id, registered_at, status, progress_percent, paid_amount, payment_method)
                VALUES (?, ?, ?, ?, ?, 0, 'FREE')
                """, userId, courseId, registeredAt, status, progress);
    }

    private void seedExamResult(
            long userId, long examId, String username, String fullName, String title,
            int score, double percentage, boolean passed, LocalDateTime completedAt) {
        userRepository.save(createUser(userId, username, fullName));
        jdbcTemplate.update("""
                INSERT INTO exams
                    (exam_id, exam_title, exam_type, jlpt_level, duration_minutes,
                     total_points, total_questions, passing_score, status)
                VALUES (?, ?, 'MOCK', 'N5', 60, 180, 90, 100, 'ACTIVE')
                """, examId, title);
        jdbcTemplate.update("""
                INSERT INTO exam_results
                    (user_id, exam_id, total_score, percentage, passed_status, end_time)
                VALUES (?, ?, ?, ?, ?, ?)
                """, userId, examId, score, percentage, passed, completedAt);
    }

    private AdminUser createUser(long userId, String username, String fullName) {
        AdminUser user = new AdminUser();
        user.setUserId(userId);
        user.setUsername(username);
        user.setFullName(fullName);
        user.setEmail(username + "@example.com");
        user.setPassword("test-password");
        user.setRole("LEARNER");
        user.setAccountStatus("ACTIVE");
        return user;
    }
}
