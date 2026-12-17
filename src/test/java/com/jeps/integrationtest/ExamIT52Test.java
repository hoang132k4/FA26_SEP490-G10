package com.jeps.integrationtest;

import com.jeps.modules.aisupplementary.service.LessonProgressService;
import com.jeps.modules.course.dto.ExamRecommendationDto;
import com.jeps.modules.exam.dto.ExamCardDto;
import com.jeps.modules.exam.dto.ExamHistoryDto;
import com.jeps.modules.exam.dto.ExamResultResponse;
import com.jeps.modules.exam.dto.ExamTakeResponse;
import com.jeps.modules.user.entity.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/** Report 5.2 - sheet Exam (learner side). */
class ExamIT52Test extends IntegrationTestBase {

    @Autowired
    private LessonProgressService lessonProgressService;

    /** Hides the placement exams of the seed for this test only (rolled back). */
    private void hideSeedPlacementExams() {
        jdbc.update("update exams set exam_type = 'JLPT_MOCK' where upper(exam_type) = 'PLACEMENT_TEST'");
    }

    private MvcResult start(User u, MockHttpSession s, String url) throws Exception {
        return mockMvc.perform(get(url).with(as(u)).session(s)).andExpect(status().isOk()).andReturn();
    }

    /** Submits the exam answering the first {@code correct} questions right (option A) and the rest wrong (option B). */
    private String submit(User u, MockHttpSession s, long examId, int correct) throws Exception {
        List<Long> qs = examQuestionIds(examId);
        MockHttpServletRequestBuilder req = post("/exams/{id}/submit", examId).with(csrf()).with(as(u)).session(s)
                .param("timeSpentSeconds", "60");
        for (int i = 0; i < qs.size(); i++) {
            long q = qs.get(i);
            req.param("answer_" + q, String.valueOf(q * 100 + (i < correct ? 1 : 2)));
        }
        return mockMvc.perform(req).andExpect(status().is3xxRedirection()).andReturn()
                .getResponse().getRedirectedUrl();
    }

    private static long resultIdOf(String redirect) {
        return Long.parseLong(redirect.substring(redirect.indexOf("resultId=") + 9));
    }

    @Test
    @DisplayName("ITC_EXAM_01 Verify opening an exam creates one IN_PROGRESS attempt")
    void ITC_EXAM_01() throws Exception {
        User l = newLearner();
        long exam = insertExam(null, "JLPT_MOCK", "N5", "PUBLISHED", 80, 30, 3);

        start(l, new MockHttpSession(), "/exams/" + exam + "/start");
        flush();

        List<Map<String, Object>> attempts = jdbc.queryForList(
                "select status, started_at from attempts where user_id = ? and exam_id = ?", l.getId(), exam);
        assertThat(attempts).hasSize(1);
        assertThat(attempts.get(0).get("status")).isEqualTo("IN_PROGRESS");
        assertThat(attempts.get(0).get("started_at")).isNotNull();
    }

    @Test
    @DisplayName("ITC_EXAM_03 Verify submitting closes the attempt and links it to the result")
    void ITC_EXAM_03() throws Exception {
        User l = newLearner();
        long exam = insertExam(null, "JLPT_MOCK", "N5", "PUBLISHED", 80, 30, 4);
        MockHttpSession s = new MockHttpSession();
        start(l, s, "/exams/" + exam + "/start");

        String redirect = submit(l, s, exam, 3);
        flush();

        assertThat(redirect).startsWith("/exams/result/" + exam + "?resultId=");
        Map<String, Object> attempt = jdbc.queryForMap(
                "select status, score, submitted_at, grading_snapshot::text as snap from attempts where user_id = ? and exam_id = ?",
                l.getId(), exam);
        assertThat(attempt.get("status")).isNotEqualTo("IN_PROGRESS").isEqualTo("SUBMITTED");
        assertThat(attempt.get("score")).isNotNull();
        assertThat(attempt.get("submitted_at")).isNotNull();
        assertThat((String) attempt.get("snap")).contains("\"correctCount\": 3");
        assertThat(count("select count(*) from exam_results where user_id = ? and exam_id = ?", l.getId(), exam)).isEqualTo(1);
        assertThat(count("select count(*) from exam_results where result_id = ?", resultIdOf(redirect))).isEqualTo(1);
    }

    @Test
    @DisplayName("ITC_EXAM_05 Verify the exam history lists only the learner's results, newest first")
    void ITC_EXAM_05() throws Exception {
        User a = newLearner();
        User b = newLearner();
        long e1 = insertExam(null, "JLPT_MOCK", "N5", "PUBLISHED", 80, 30, 2);
        long e2 = insertExam(null, "JLPT_MOCK", "N5", "PUBLISHED", 80, 30, 2);
        MockHttpSession sa = new MockHttpSession();
        start(a, sa, "/exams/" + e1 + "/start");
        long first = resultIdOf(submit(a, sa, e1, 1));
        Thread.sleep(20);
        start(a, sa, "/exams/" + e2 + "/start");
        long second = resultIdOf(submit(a, sa, e2, 2));
        MockHttpSession sb = new MockHttpSession();
        start(b, sb, "/exams/" + e1 + "/start");
        long ofB = resultIdOf(submit(b, sb, e1, 2));
        flush();

        MvcResult r = mockMvc.perform(get("/exams/history").with(as(a)))
                .andExpect(status().isOk()).andExpect(view().name("pages/exam/history-list")).andReturn();
        @SuppressWarnings("unchecked")
        List<ExamHistoryDto> history = (List<ExamHistoryDto>) r.getModelAndView().getModel().get("historyList");

        assertThat(history).extracting(ExamHistoryDto::getResultId).containsExactly(second, first).doesNotContain(ofB);
        assertThat(history).allSatisfy(h -> {
            assertThat(h.getTotalScore()).isNotNull();
            assertThat(h.getFormattedDate()).isNotBlank();
        });
    }

    @Test
    @Tag("known-defect")
    @DisplayName("ITC_EXAM_07 Verify the milestone list shows exams of registered courses only")
    void ITC_EXAM_07() throws Exception {
        User l = newLearner();
        long c = insertCourse("IT52 C " + uniq(), "N5", "PUBLISHED", 200000);
        long midC = insertExam(c, "MIDTERM", "N5", "PUBLISHED", 60, 30, 2);
        long finC = insertExam(c, "FINAL", "N5", "PUBLISHED", 60, 30, 2);
        long d = insertCourse("IT52 D " + uniq(), "N5", "PUBLISHED", 200000);
        long midD = insertExam(d, "MIDTERM", "N5", "PUBLISHED", 60, 30, 2);
        insertRegistration(l.getId(), c, "ACTIVE", "SEPAY", 200000);

        // SRS: a learner needs an eligible enrollment before accessing a milestone exam, so the list of L
        // has the Midterm and Final of C and nothing of D.
        MvcResult all = mockMvc.perform(get("/exams/milestones").with(as(l)))
                .andExpect(status().isOk()).andExpect(view().name("pages/exam/milestone-list")).andReturn();
        MvcResult ofD = mockMvc.perform(get("/exams/milestones").param("courseId", String.valueOf(d)).with(as(l)))
                .andExpect(status().isOk()).andReturn();

        org.assertj.core.api.SoftAssertions soft = new org.assertj.core.api.SoftAssertions();
        soft.assertThat(examIds(all)).as("/exams/milestones").contains(midC, finC).doesNotContain(midD);
        soft.assertThat(examIds(ofD)).as("/exams/milestones?courseId=D").doesNotContain(midD);
        soft.assertAll();
    }

    @SuppressWarnings("unchecked")
    private static List<Long> examIds(MvcResult r) {
        List<ExamCardDto> exams = (List<ExamCardDto>) r.getModelAndView().getModel().get("exams");
        return exams == null ? List.of() : exams.stream().map(ExamCardDto::getExamId).toList();
    }

    @Test
    @Tag("known-defect")
    @DisplayName("ITC_EXAM_13 Verify placement take without a chosen level opens the first PUBLISHED placement exam")
    void ITC_EXAM_13() throws Exception {
        hideSeedPlacementExams();
        long n5 = insertExam(null, "PLACEMENT_TEST", "N5", "PUBLISHED", 0, 30, 3);
        long n4 = insertExam(null, "PLACEMENT_TEST", "N4", "PUBLISHED", 0, 30, 3);
        // A normal edit of the N5 exam (e.g. by the manager) after N4 was created.
        jdbc.update("update exams set exam_title = exam_title || ' (sửa)' where exam_id = ?", n5);
        User l = newLearner();

        MvcResult r = mockMvc.perform(get("/exams/placement/take").param("targetLevel", "N3").with(as(l)))
                .andExpect(status().isOk()).andExpect(view().name("pages/exam/take-exam")).andReturn();
        flush();

        ExamTakeResponse exam = (ExamTakeResponse) r.getModelAndView().getModel().get("exam");
        // "First" = the placement exam created first (lowest exam_id), whatever edits were made later.
        assertThat(exam.getExamId()).isEqualTo(n5).isLessThan(n4);
        assertThat(count("select count(*) from attempts where user_id = ? and exam_id = ? and status = 'IN_PROGRESS'",
                l.getId(), n5)).isEqualTo(1);
    }

    @Test
    @DisplayName("ITC_EXAM_15 Verify placement take returns 404 when no placement exam exists")
    void ITC_EXAM_15() throws Exception {
        hideSeedPlacementExams();
        User l = newLearner();

        MvcResult r = mockMvc.perform(get("/exams/placement/take").param("assignedLevel", "N4").with(as(l)))
                .andExpect(status().isNotFound()).andReturn();
        flush();

        assertThat(r.getResponse().getErrorMessage()).isEqualTo("Hiện chưa có bài đánh giá đầu vào nào trong hệ thống.");
        assertThat(count("select count(*) from attempts where user_id = ?", l.getId())).isZero();
    }

    @Test
    @DisplayName("ITC_EXAM_20 Verify a placement score of 60% or more recommends a course of the target level")
    void ITC_EXAM_20() throws Exception {
        hideSeedPlacementExams();
        long p = insertExam(null, "PLACEMENT_TEST", "N4", "PUBLISHED", 0, 30, 8);
        User l = newLearner();
        MockHttpSession s = new MockHttpSession();
        start(l, s, "/exams/placement/take?targetLevel=N4&hasStudied=YES&assignedLevel=N4");

        String redirect = submit(l, s, p, 5);
        MvcResult r = mockMvc.perform(get(redirect).with(as(l)).session(s))
                .andExpect(status().isOk()).andExpect(view().name("pages/exam/result")).andReturn();

        ExamResultResponse result = (ExamResultResponse) r.getModelAndView().getModel().get("result");
        assertThat(result.getPercentage()).isEqualByComparingTo("62.5");
        ExamRecommendationDto rec = (ExamRecommendationDto) r.getModelAndView().getModel().get("recommendationData");
        assertThat(rec.getAssessmentBadgeText()).startsWith("Đạt chuẩn cơ bản");
        assertThat(rec.getPrimaryCourse().getCourse().getLevel()).isEqualTo("N4");
        assertThat(rec.getPrimaryCourse().getCourse().getStatus()).isEqualTo("PUBLISHED");
        assertThat(rec.getPrimaryCourse().getMatchReason())
                .isEqualTo("Khóa học mục tiêu trọng tâm giúp bạn chinh phục JLPT N4 theo lộ trình chuẩn.");
    }

    @Test
    @DisplayName("ITC_EXAM_23 Verify a learner without registration cannot open the Midterm")
    void ITC_EXAM_23() throws Exception {
        User l = newLearner();
        long c = insertCourse("IT52 C " + uniq(), "N5", "PUBLISHED", 200000);
        insertLesson(c, 1, "Chương 1", "Bài 1");
        long mid = insertExam(c, "MIDTERM", "N5", "PUBLISHED", 60, 30, 2);
        insertLesson(c, 2, "Kiểm tra giữa kỳ", "Bài thi giữa kỳ", "ACTIVE", "EXAM", mid);

        mockMvc.perform(get("/exams/milestone/{id}", mid).with(as(l)))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("errorMessage", "Bạn cần đăng ký khóa học này trước khi làm bài thi."));
        flush();
        assertThat(count("select count(*) from attempts where user_id = ? and exam_id = ?", l.getId(), mid)).isZero();
    }

    @Test
    @DisplayName("ITC_EXAM_25 Verify a Midterm score equal to the passing score is PASSED")
    void ITC_EXAM_25() throws Exception {
        User l = newLearner();
        long c = insertCourse("IT52 C " + uniq(), "N5", "PUBLISHED", 200000);
        long l1 = insertLesson(c, 1, "Chương 1", "Bài 1");
        long l2 = insertLesson(c, 2, "Chương 1", "Bài 2");
        long mid = insertExam(c, "MIDTERM", "N5", "PUBLISHED", 80, 30, 5);
        insertLesson(c, 3, "Kiểm tra giữa kỳ", "Bài thi giữa kỳ", "ACTIVE", "EXAM", mid);
        insertRegistration(l.getId(), c, "ACTIVE", "SEPAY", 200000);
        assertThat(lessonProgressService.markLessonCompleted(l.getId(), c, l1)).isTrue();
        assertThat(lessonProgressService.markLessonCompleted(l.getId(), c, l2)).isTrue();
        MockHttpSession s = new MockHttpSession();
        start(l, s, "/exams/milestone/" + mid);

        String redirect = submit(l, s, mid, 4);
        MvcResult r = mockMvc.perform(get(redirect).with(as(l)).session(s))
                .andExpect(status().isOk()).andExpect(view().name("pages/exam/result")).andReturn();
        flush();

        ExamResultResponse result = (ExamResultResponse) r.getModelAndView().getModel().get("result");
        assertThat(result.getScore()).isEqualTo(80);
        assertThat(result.getPassed()).isTrue();
        assertThat(r.getResponse().getContentAsString()).contains("ĐẠT (PASSED)");
        assertThat(jdbc.queryForObject("select result_status from exam_results where result_id = ?", String.class,
                resultIdOf(redirect))).isEqualTo("PASSED");
    }

    @Test
    @DisplayName("ITC_EXAM_27 Verify a Midterm score one point below the passing score is FAILED")
    void ITC_EXAM_27() throws Exception {
        User l = newLearner();
        long c = insertCourse("IT52 C " + uniq(), "N5", "PUBLISHED", 200000);
        long l1 = insertLesson(c, 1, "Chương 1", "Bài 1");
        long mid = insertExam(c, "MIDTERM", "N5", "PUBLISHED", 80, 60, 100);
        insertLesson(c, 2, "Kiểm tra giữa kỳ", "Bài thi giữa kỳ", "ACTIVE", "EXAM", mid);
        insertRegistration(l.getId(), c, "ACTIVE", "SEPAY", 200000);
        assertThat(lessonProgressService.markLessonCompleted(l.getId(), c, l1)).isTrue();
        MockHttpSession s = new MockHttpSession();
        start(l, s, "/exams/milestone/" + mid);

        String redirect = submit(l, s, mid, 79);
        MvcResult r = mockMvc.perform(get(redirect).with(as(l)).session(s))
                .andExpect(status().isOk()).andExpect(view().name("pages/exam/result")).andReturn();
        flush();

        ExamResultResponse result = (ExamResultResponse) r.getModelAndView().getModel().get("result");
        assertThat(result.getScore()).isEqualTo(79);
        assertThat(result.getPassed()).isFalse();
        assertThat(r.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8))
                .contains("CHƯA ĐẠT (NOT PASSED)").doesNotContain("ĐẠT (PASSED)");
        assertThat(jdbc.queryForObject("select result_status from exam_results where result_id = ?", String.class,
                resultIdOf(redirect))).isEqualTo("FAILED");
    }

    @Test
    @DisplayName("ITC_EXAM_28 Verify a learner cannot open the exam result of another learner")
    void ITC_EXAM_28() throws Exception {
        User a = newLearner();
        User b = newLearner();
        long c = insertCourse("IT52 C " + uniq(), "N5", "PUBLISHED", 200000);
        long mid = insertExam(c, "MIDTERM", "N5", "PUBLISHED", 60, 30, 3);
        insertLesson(c, 1, "Kiểm tra giữa kỳ", "Bài thi giữa kỳ", "ACTIVE", "EXAM", mid);
        insertRegistration(a.getId(), c, "ACTIVE", "SEPAY", 200000);
        MockHttpSession sa = new MockHttpSession();
        start(a, sa, "/exams/milestone/" + mid);
        long resultOfA = resultIdOf(submit(a, sa, mid, 3));
        flush();

        MvcResult r = mockMvc.perform(get("/exams/result/{id}", mid).param("resultId", String.valueOf(resultOfA))
                        .with(as(b)).session(new MockHttpSession()))
                .andExpect(status().isForbidden()).andReturn();

        assertThat(r.getResponse().getErrorMessage()).isEqualTo("Bạn không có quyền truy cập kết quả bài thi này.");
        assertThat(r.getModelAndView() == null || r.getModelAndView().getModel().get("result") == null).isTrue();
    }
}
