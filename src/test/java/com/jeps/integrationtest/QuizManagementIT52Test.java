package com.jeps.integrationtest;

import com.jeps.modules.quiz.dto.QuizOption;
import com.jeps.modules.user.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.test.web.servlet.MvcResult;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/** Report 5.2 - sheet QuizManagement. */
class QuizManagementIT52Test extends IntegrationTestBase {

    private User manager;

    @BeforeEach
    void loginManager() {
        manager = newManager();
    }

    private long lesson(String level, String section) {
        long c = insertCourse("IT52 QZM " + uniq(), level, "DRAFT", 0);
        return insertLesson(c, 1, section, "IT52 bài " + uniq());
    }

    private long quiz(long lessonId, String title, String status) {
        return jdbc.queryForObject("insert into quizzes (lesson_id, quiz_title, total_questions, passing_score, status) "
                + "values (?, ?, 0, 60, ?) returning quiz_id", Long.class, lessonId, title, status);
    }

    private void link(long quizId, long questionId, int order) {
        jdbc.update("insert into quiz_questions (quiz_id, question_id, question_order) values (?, ?, ?)", quizId, questionId, order);
    }

    private List<Long> linked(long quizId) {
        return jdbc.queryForList("select question_id from quiz_questions where quiz_id = ?", Long.class, quizId);
    }

    @Test
    @DisplayName("ITC_QZM_01 Verify the quiz list search matches the title and filters by course level and section")
    void ITC_QZM_01() throws Exception {
        String section = "IT52 chương " + uniq();
        long n5Lesson = lesson("N5", section);
        long n5OtherSection = lesson("N5", "IT52 chương khác " + uniq());
        long n4Lesson = lesson("N4", section);
        long match = quiz(n5Lesson, "Quiz bài 1 " + uniq(), "DRAFT");
        long matchUpper = quiz(lesson("N5", section), "QUIZ BÀI 1 " + uniq(), "DRAFT");
        long otherTitle = quiz(lesson("N5", section), "Quiz bài 2 " + uniq(), "DRAFT");
        long otherLevel = quiz(n4Lesson, "Quiz bài 1 " + uniq(), "DRAFT");
        long otherSection = quiz(n5OtherSection, "Quiz bài 1 " + uniq(), "DRAFT");

        MvcResult r = mockMvc.perform(get("/manager/quizzes").with(as(manager))
                        .param("search", "bài 1").param("level", "N5").param("section", section))
                .andExpect(status().isOk()).andReturn();
        @SuppressWarnings("unchecked")
        Page<QuizOption> page = (Page<QuizOption>) r.getModelAndView().getModel().get("quizzes");
        List<Long> listed = page.getContent().stream().map(QuizOption::id).toList();

        List<Long> expected = jdbc.queryForList("""
                select q.quiz_id from quizzes q join lessons l on l.lesson_id = q.lesson_id
                join courses c on c.course_id = l.course_id
                where lower(q.quiz_title) like lower('%bài 1%') and c.level = 'N5' and l.section_name = ?
                order by q.quiz_id desc
                """, Long.class, section);
        assertThat(listed).isEqualTo(expected).containsExactly(matchUpper, match)
                .doesNotContain(otherTitle, otherLevel, otherSection);
    }

    @Test
    @DisplayName("ITC_QZM_02 Verify a quiz cannot be created as PUBLISHED")
    void ITC_QZM_02() throws Exception {
        long l = lesson("N5", "Chương 1");

        mockMvc.perform(post("/manager/quizzes").with(csrf()).with(as(manager))
                        .param("lessonId", String.valueOf(l)).param("title", "IT52 quiz " + uniq())
                        .param("passingScore", "60").param("status", "PUBLISHED"))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/manager/quiz/form"))
                .andExpect(model().attribute("quizError", "Không thể tạo quiz với trạng thái PUBLISHED. "
                        + "Hãy tạo ở trạng thái DRAFT trước, gắn câu hỏi, rồi chuyển trạng thái."));
        assertThat(count("select count(*) from quizzes where lesson_id = ?", l)).isZero();
    }

    @Test
    @DisplayName("ITC_QZM_03 Verify a quiz without questions cannot be published")
    void ITC_QZM_03() throws Exception {
        long l = lesson("N5", "Chương 1");
        String title = "IT52 quiz rỗng " + uniq();
        mockMvc.perform(post("/manager/quizzes").with(csrf()).with(as(manager))
                        .param("lessonId", String.valueOf(l)).param("title", title)
                        .param("passingScore", "60").param("status", "DRAFT"))
                .andExpect(redirectedUrl("/manager/quizzes"))
                .andExpect(flash().attribute("quizSuccess", "Đã tạo quiz."));
        long quizId = jdbc.queryForObject("select quiz_id from quizzes where lesson_id = ?", Long.class, l);

        mockMvc.perform(post("/manager/quizzes/{id}", quizId).with(csrf()).with(as(manager))
                        .param("lessonId", String.valueOf(l)).param("title", title)
                        .param("passingScore", "60").param("status", "PUBLISHED"))
                .andExpect(view().name("pages/manager/quiz/form"))
                .andExpect(model().attribute("quizError", "Không thể chuyển sang PUBLISHED: quiz chưa có câu hỏi nào. "
                        + "Hãy gắn câu hỏi vào quiz trước."));
        assertThat(jdbc.queryForObject("select status from quizzes where quiz_id = ?", String.class, quizId)).isEqualTo("DRAFT");
    }

    @Test
    @DisplayName("ITC_QZM_06 Verify the last question of a PUBLISHED quiz cannot be removed")
    void ITC_QZM_06() throws Exception {
        long quizId = quiz(lesson("N5", "Chương 1"), "IT52 quiz 1 câu " + uniq(), "DRAFT");
        long q = insertQuestion("N5", "VOCABULARY", "IT52 câu quiz " + uniq());
        link(quizId, q, 1);
        jdbc.update("update quizzes set status = 'PUBLISHED', total_questions = 1 where quiz_id = ?", quizId);

        mockMvc.perform(post("/manager/quizzes/{id}/questions/{q}/remove", quizId, q).with(csrf()).with(as(manager)))
                .andExpect(redirectedUrl("/manager/quizzes/" + quizId + "/questions"))
                .andExpect(flash().attribute("quizError",
                        "Không thể gỡ câu hỏi cuối cùng của quiz đang PUBLISHED. Hãy chuyển quiz về DRAFT trước."));
        assertThat(linked(quizId)).containsExactly(q);
    }

    @Test
    @DisplayName("ITC_QZM_10 Verify auto select needs a JLPT level")
    void ITC_QZM_10() throws Exception {
        long quizId = quiz(lesson("N5", "Chương 1"), "IT52 quiz " + uniq(), "DRAFT");

        mockMvc.perform(post("/manager/quizzes/{id}/questions/generate", quizId).with(csrf()).with(as(manager))
                        .param("jlptLevel", "").param("counts[VOCABULARY]", "5"))
                .andExpect(redirectedUrl("/manager/quizzes/" + quizId + "/questions"))
                .andExpect(flash().attribute("quizError", "Vui lòng chọn cấp độ JLPT."));
        assertThat(linked(quizId)).isEmpty();
    }

    @Test
    @DisplayName("ITC_QZM_13 Verify auto select does not pick questions already in the quiz")
    void ITC_QZM_13() throws Exception {
        long quizId = quiz(lesson("N4", "Chương 1"), "IT52 quiz N4 " + uniq(), "DRAFT");
        List<Long> own = new ArrayList<>();
        for (int i = 0; i < 10; i++) own.add(insertQuestion("N4", "VOCABULARY", "IT52 N4 từ vựng " + i + " " + uniq()));

        mockMvc.perform(post("/manager/quizzes/{id}/questions/add", quizId).with(csrf()).with(as(manager))
                        .param("questionIds", own.subList(0, 5).stream().map(String::valueOf).toArray(String[]::new)))
                .andExpect(flash().attribute("quizSuccess", "Đã thêm câu hỏi vào quiz."));
        mockMvc.perform(post("/manager/quizzes/{id}/questions/generate", quizId).with(csrf()).with(as(manager))
                        .param("jlptLevel", "N4").param("counts[VOCABULARY]", "5"))
                .andExpect(flash().attribute("quizSuccess", "Đã tự động chọn 5 câu hỏi từ ngân hàng câu hỏi."));

        List<Long> ids = linked(quizId);
        assertThat(ids).hasSize(10);
        assertThat(new HashSet<>(ids)).hasSize(10).containsAll(own.subList(0, 5));
        assertThat(count("select count(*) from questions where id in (select question_id from quiz_questions where quiz_id = ?) "
                + "and jlpt_level = 'N4' and skill_type = 'VOCABULARY' and status = 'ACTIVE'", quizId)).isEqualTo(10);
        assertThat(jdbc.queryForObject("select total_questions from quizzes where quiz_id = ?", Integer.class, quizId))
                .isEqualTo(10);
    }
}
