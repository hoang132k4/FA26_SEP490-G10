package com.jeps.integrationtest;

import com.jeps.modules.user.entity.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/** Report 5.2 - sheet LearnerQuiz. */
class LearnerQuizIT52Test extends IntegrationTestBase {

    private long insertQuiz(long lessonId, int passingScore, int questionCount) {
        long quiz = jdbc.queryForObject("""
                insert into quizzes (lesson_id, quiz_title, total_questions, passing_score, status)
                values (?, ?, ?, ?, 'PUBLISHED') returning quiz_id
                """, Long.class, lessonId, "IT52 quiz " + uniq(), questionCount, passingScore);
        for (int i = 1; i <= questionCount; i++) {
            long q = insertQuestion("N5", "VOCABULARY", "IT52 quiz câu " + i + " " + uniq());
            jdbc.update("insert into quiz_questions (quiz_id, question_id, question_order) values (?, ?, ?)", quiz, q, i);
        }
        return quiz;
    }

    private List<Long> quizQuestionIds(long quizId) {
        return jdbc.queryForList("select question_id from quiz_questions where quiz_id = ? order by question_order",
                Long.class, quizId);
    }

    /** Submits answering the first {@code correct} questions with A (right) and the rest with B (wrong). */
    private MockHttpServletRequestBuilder submit(User u, long quizId, int correct) {
        MockHttpServletRequestBuilder req = post("/quiz/submit").with(csrf()).with(as(u))
                .param("quizId", String.valueOf(quizId));
        List<Long> qs = quizQuestionIds(quizId);
        for (int i = 0; i < qs.size(); i++) {
            req.param("answer_" + qs.get(i), i < correct ? "A" : "B");
        }
        return req;
    }

    private long[] registeredLesson(User u) {
        long c = insertCourse("IT52 Quiz course " + uniq(), "N5", "PUBLISHED", 200000);
        long lesson = insertLesson(c, 1, "Chương 1", "Luyện tập: Từ vựng IT52");
        insertRegistration(u.getId(), c, "ACTIVE", "SEPAY", 200000);
        return new long[] {c, lesson};
    }

    @Test
    @DisplayName("ITC_LQZ_01 Verify the quiz page for a lesson without quiz creates one from seed data")
    void ITC_LQZ_01() throws Exception {
        User l = newLearner();
        long lesson = registeredLesson(l)[1];
        assertThat(count("select count(*) from quizzes where lesson_id = ?", lesson)).isZero();

        mockMvc.perform(get("/quiz/do").param("lessonId", String.valueOf(lesson)).with(as(l)))
                .andExpect(status().isOk()).andExpect(view().name("pages/quiz/do-quiz"))
                .andExpect(r -> assertThat((List<?>) r.getModelAndView().getModel().get("questions")).isNotEmpty());
        flush();

        Long quizId = jdbc.queryForObject("select quiz_id from quizzes where lesson_id = ?", Long.class, lesson);
        assertThat(quizId).isNotNull();
        assertThat(count("select count(*) from quiz_questions where quiz_id = ?", quizId)).isPositive();
    }

    @Test
    @DisplayName("ITC_LQZ_05 Verify an unknown result id shows an error")
    void ITC_LQZ_05() throws Exception {
        User l = newLearner();
        assertThat(count("select count(*) from quiz_results where quiz_result_id = 999999")).isZero();

        MvcResult r = mockMvc.perform(get("/quiz/result/999999").with(as(l)))
                .andExpect(status().isNotFound()).andReturn();
        assertThat(r.getResponse().getErrorMessage()).isEqualTo("Không tìm thấy kết quả làm bài ID: 999999");
    }

    @Test
    @DisplayName("ITC_LQZ_08 Verify submitting a quiz saves the result and its answers")
    void ITC_LQZ_08() throws Exception {
        User l = newLearner();
        long lesson = registeredLesson(l)[1];
        long quiz = insertQuiz(lesson, 60, 3);
        mockMvc.perform(get("/quiz/do").param("lessonId", String.valueOf(lesson)).with(as(l)))
                .andExpect(status().isOk());

        String redirect = mockMvc.perform(submit(l, quiz, 3)).andExpect(status().is3xxRedirection())
                .andReturn().getResponse().getRedirectedUrl();
        flush();

        assertThat(redirect).matches("/quiz/result/\\d+");
        long resultId = Long.parseLong(redirect.substring("/quiz/result/".length()));
        Map<String, Object> row = jdbc.queryForMap(
                "select user_id, quiz_id, score, percentage, result_status from quiz_results where quiz_result_id = ?", resultId);
        assertThat(((Number) row.get("user_id")).longValue()).isEqualTo(l.getId());
        assertThat(((Number) row.get("quiz_id")).longValue()).isEqualTo(quiz);
        assertThat(row.get("score")).isEqualTo(30);
        assertThat((BigDecimal) row.get("percentage")).isEqualByComparingTo("100.0");
        assertThat(row.get("result_status")).isEqualTo("PASSED");
        assertThat(count("select count(*) from quiz_result_details where quiz_result_id = ?", resultId)).isEqualTo(3);
        mockMvc.perform(get(redirect).with(as(l))).andExpect(status().isOk()).andExpect(view().name("pages/quiz/result"));
    }

    @Test
    @DisplayName("ITC_LQZ_10 Verify a percentage equal to the passing score is PASSED")
    void ITC_LQZ_10() throws Exception {
        User l = newLearner();
        long lesson = registeredLesson(l)[1];
        long quiz = insertQuiz(lesson, 80, 10);

        String redirect = mockMvc.perform(submit(l, quiz, 8)).andExpect(status().is3xxRedirection())
                .andReturn().getResponse().getRedirectedUrl();
        flush();

        long resultId = Long.parseLong(redirect.substring("/quiz/result/".length()));
        Map<String, Object> row = jdbc.queryForMap(
                "select percentage, result_status from quiz_results where quiz_result_id = ?", resultId);
        assertThat((BigDecimal) row.get("percentage")).isEqualByComparingTo("80.0");
        assertThat(row.get("result_status")).isEqualTo("PASSED");
    }

    @Test
    @DisplayName("ITC_LQZ_12 Verify a learner who did not buy the course cannot submit the quiz")
    void ITC_LQZ_12() throws Exception {
        User l = newLearner();
        long c = insertCourse("IT52 Paid quiz " + uniq(), "N5", "PUBLISHED", 200000);
        long lesson = insertLesson(c, 1, "Chương 1", "Luyện tập IT52");
        long quiz = insertQuiz(lesson, 60, 2);

        MvcResult r = mockMvc.perform(submit(l, quiz, 2)).andExpect(status().isForbidden()).andReturn();
        flush();

        assertThat(r.getResponse().getErrorMessage())
                .isEqualTo("Bạn cần đăng ký và thanh toán hoàn tất khóa học để nộp bài tập này.");
        assertThat(count("select count(*) from quiz_results where user_id = ?", l.getId())).isZero();
    }

    @Test
    @DisplayName("ITC_LQZ_15 Verify a quiz score one point below the passing score is FAILED")
    void ITC_LQZ_15() throws Exception {
        User l = newLearner();
        long lesson = registeredLesson(l)[1];
        long quiz = insertQuiz(lesson, 80, 100);

        String redirect = mockMvc.perform(submit(l, quiz, 79)).andExpect(status().is3xxRedirection())
                .andReturn().getResponse().getRedirectedUrl();
        flush();

        long resultId = Long.parseLong(redirect.substring("/quiz/result/".length()));
        Map<String, Object> row = jdbc.queryForMap(
                "select percentage, result_status, feedback from quiz_results where quiz_result_id = ?", resultId);
        assertThat((BigDecimal) row.get("percentage")).isEqualByComparingTo("79.0");
        assertThat(row.get("result_status")).isEqualTo("FAILED");
        assertThat((String) row.get("feedback")).startsWith("Bạn chưa đạt điểm chuẩn tối thiểu (80%).");
    }

    @Test
    @DisplayName("ITC_LQZ_16 Verify a learner cannot open the quiz result of another learner")
    void ITC_LQZ_16() throws Exception {
        User a = newLearner();
        User b = newLearner();
        long lesson = registeredLesson(a)[1];
        long quiz = insertQuiz(lesson, 60, 5);
        String redirect = mockMvc.perform(submit(a, quiz, 5)).andExpect(status().is3xxRedirection())
                .andReturn().getResponse().getRedirectedUrl();
        flush();

        org.springframework.test.web.servlet.MvcResult r = mockMvc.perform(get(redirect).with(as(b)))
                .andExpect(status().isForbidden()).andReturn();
        assertThat(r.getResponse().getErrorMessage()).isEqualTo("Bạn không có quyền xem kết quả này.");
        mockMvc.perform(get(redirect).with(as(a))).andExpect(status().isOk());
    }
}
