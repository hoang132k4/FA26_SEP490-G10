package com.jeps.integrationtest;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.modules.question.dto.QuestionListRow;
import com.jeps.modules.user.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/** Report 5.2 - sheet QuestionBank. */
class QuestionBankIT52Test extends IntegrationTestBase {

    private static final String OPTIONS =
            "[{\"key\":\"A\",\"text\":\"một\"},{\"key\":\"B\",\"text\":\"hai\"},{\"key\":\"C\",\"text\":\"ba\"}]";

    @Autowired
    private ObjectMapper objectMapper;

    private User manager;

    @BeforeEach
    void loginManager() {
        manager = newManager();
    }

    private long question(String type, Long parentId, String content, String status, String answerKey) {
        return jdbc.queryForObject("""
                insert into questions (content, question_type, jlpt_level, skill_type, difficulty, status,
                    options, answer_key, parent_id, points, created_at, updated_at)
                values (?, ?, 'N5', 'READING', 'EASY', ?, ?::jsonb, ?::jsonb, ?, 1, now(), now()) returning id
                """, Long.class, content, type, status,
                "PASSAGE".equals(type) ? null : OPTIONS, "PASSAGE".equals(type) ? null : answerKey, parentId);
    }

    private MockHttpServletRequestBuilder createQuestion(String type, String status, String level, String skill) {
        return post("/manager/questions").with(csrf()).with(as(manager))
                .param("questionType", type)
                .param("content", "IT52 nội dung " + uniq())
                .param("status", status)
                .param("jlptLevel", level)
                .param("skillType", skill);
    }

    private long questionCount() {
        return count("select count(*) from questions");
    }

    @Test
    @DisplayName("ITC_QB_01 Verify the question list search matches the content and hides child questions")
    void ITC_QB_01() throws Exception {
        String word = "itword" + uniq();
        long passage = question("PASSAGE", null, "Bài đọc " + word.toUpperCase(), "DRAFT", null);
        long child = question("MULTI_CHOICE", passage, "Câu con " + word, "DRAFT", "[\"A\"]");
        long single = question("MULTI_CHOICE", null, "Câu đơn " + word, "DRAFT", "[\"A\"]");
        question("MULTI_CHOICE", null, "Câu khác không chứa từ khóa " + uniq(), "DRAFT", "[\"A\"]");
        flush();

        MvcResult r = mockMvc.perform(get("/manager/questions").param("search", word).with(as(manager)))
                .andExpect(status().isOk()).andReturn();
        @SuppressWarnings("unchecked")
        Page<QuestionListRow> page = (Page<QuestionListRow>) r.getModelAndView().getModel().get("questions");
        List<Long> ids = page.getContent().stream().map(QuestionListRow::id).toList();

        List<Long> expected = jdbc.queryForList(
                "select id from questions where parent_id is null and lower(content) like lower(?) order by id desc",
                Long.class, "%" + word + "%");
        assertThat(ids).isEqualTo(expected).containsExactly(single, passage).doesNotContain(child);
    }

    @Test
    @DisplayName("ITC_QB_07 Verify a multiple choice question needs at least options A and B")
    void ITC_QB_07() throws Exception {
        long before = questionCount();

        mockMvc.perform(createQuestion("MULTI_CHOICE", "DRAFT", "N5", "VOCABULARY")
                        .param("optionA", "một").param("answerKeys", "A"))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/manager/question/form"))
                .andExpect(model().attribute("questionError", "Cần ít nhất đáp án A và B."));
        assertThat(questionCount()).isEqualTo(before);
    }

    @Test
    @DisplayName("ITC_QB_10 Verify an ACTIVE question needs a JLPT level and a skill")
    void ITC_QB_10() throws Exception {
        long before = questionCount();

        mockMvc.perform(createQuestion("MULTI_CHOICE", "ACTIVE", "", "VOCABULARY")
                        .param("optionA", "một").param("optionB", "hai").param("answerKeys", "A"))
                .andExpect(view().name("pages/manager/question/form"))
                .andExpect(model().attribute("questionError", "Câu hỏi ACTIVE phải có cấp độ JLPT."));
        mockMvc.perform(createQuestion("MULTI_CHOICE", "ACTIVE", "N5", "")
                        .param("optionA", "một").param("optionB", "hai").param("answerKeys", "A"))
                .andExpect(view().name("pages/manager/question/form"))
                .andExpect(model().attribute("questionError", "Câu hỏi ACTIVE phải có loại kỹ năng."));
        assertThat(questionCount()).isEqualTo(before);
    }

    @Test
    @DisplayName("ITC_QB_14 Verify a passage cannot be ACTIVE without a child question")
    void ITC_QB_14() throws Exception {
        long before = questionCount();

        mockMvc.perform(createQuestion("PASSAGE", "ACTIVE", "N5", "READING"))
                .andExpect(view().name("pages/manager/question/form"))
                .andExpect(model().attribute("questionError",
                        "Bài đọc/nghe phải có ít nhất một câu hỏi con trước khi chuyển sang ACTIVE."));
        assertThat(questionCount()).isEqualTo(before);
    }

    @Test
    @DisplayName("ITC_QB_17 Verify a question used in an exam or quiz cannot be deleted")
    void ITC_QB_17() throws Exception {
        long c = insertCourse("IT52 QB " + uniq(), "N5", "DRAFT", 0);
        long lesson = insertLesson(c, 1, "Chương 1", "Bài 1");
        long quiz = jdbc.queryForObject("insert into quizzes (lesson_id, quiz_title, total_questions, passing_score, status) "
                + "values (?, ?, 1, 50, 'DRAFT') returning quiz_id", Long.class, lesson, "IT52 quiz " + uniq());
        long q = question("MULTI_CHOICE", null, "IT52 câu trong quiz " + uniq(), "ACTIVE", "[\"A\"]");
        jdbc.update("insert into quiz_questions (quiz_id, question_id, question_order) values (?, ?, 1)", quiz, q);

        mockMvc.perform(post("/manager/questions/{id}/delete", q).with(csrf()).with(as(manager)))
                .andExpect(redirectedUrl("/manager/questions"))
                .andExpect(flash().attribute("questionError", "Không thể xóa câu hỏi đang được sử dụng trong đề thi hoặc quiz. "
                        + "Hãy gỡ câu hỏi khỏi tất cả đề thi/quiz trước."));
        assertThat(count("select count(*) from questions where id = ?", q)).isEqualTo(1);
    }

    @Test
    @DisplayName("ITC_QB_20 Verify bulk ACTIVE skips questions that are not ready")
    void ITC_QB_20() throws Exception {
        long ready1 = question("MULTI_CHOICE", null, "IT52 sẵn sàng 1 " + uniq(), "DRAFT", "[\"A\"]");
        long ready2 = question("MULTI_CHOICE", null, "IT52 sẵn sàng 2 " + uniq(), "DRAFT", "[\"B\"]");
        long noAnswer = question("MULTI_CHOICE", null, "IT52 thiếu đáp án " + uniq(), "DRAFT", "[]");

        mockMvc.perform(post("/manager/questions/bulk-status").with(csrf()).with(as(manager))
                        .param("ids", String.valueOf(ready1), String.valueOf(ready2), String.valueOf(noAnswer))
                        .param("status", "ACTIVE"))
                .andExpect(redirectedUrl("/manager/questions"))
                .andExpect(flash().attribute("questionSuccess",
                        "Đã cập nhật trạng thái 2 câu hỏi sang ACTIVE. Bỏ qua 1 câu chưa đủ điều kiện."));
        flush();
        assertThat(jdbc.queryForObject("select status from questions where id = ?", String.class, ready1)).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("select status from questions where id = ?", String.class, ready2)).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("select status from questions where id = ?", String.class, noAnswer)).isEqualTo("DRAFT");
    }

    @Test
    @DisplayName("ITC_QB_21 Verify bulk ACTIVE with no ready question shows an error")
    void ITC_QB_21() throws Exception {
        long noAnswer = question("MULTI_CHOICE", null, "IT52 thiếu đáp án " + uniq(), "DRAFT", "[]");
        long emptyPassage = question("PASSAGE", null, "IT52 bài đọc rỗng " + uniq(), "DRAFT", null);

        mockMvc.perform(post("/manager/questions/bulk-status").with(csrf()).with(as(manager))
                        .param("ids", String.valueOf(noAnswer), String.valueOf(emptyPassage))
                        .param("status", "ACTIVE"))
                .andExpect(redirectedUrl("/manager/questions"))
                .andExpect(flash().attribute("questionError", "Không có câu hỏi nào đủ điều kiện để chuyển sang ACTIVE "
                        + "(thiếu cấp độ JLPT, kỹ năng, đáp án, audio hoặc câu hỏi con)."));
        assertThat(count("select count(*) from questions where id in (?, ?) and status = 'DRAFT'", noAnswer, emptyPassage))
                .isEqualTo(2);
    }

    @Test
    @DisplayName("ITC_QB_23 Verify the question detail API returns a PASSAGE with its children")
    void ITC_QB_23() throws Exception {
        long passage = question("PASSAGE", null, "IT52 bài đọc " + uniq(), "DRAFT", null);
        long c1 = question("MULTI_CHOICE", passage, "IT52 câu con 1 " + uniq(), "DRAFT", "[\"A\"]");
        long c2 = question("MULTI_CHOICE", passage, "IT52 câu con 2 " + uniq(), "DRAFT", "[\"C\"]");

        String body = mockMvc.perform(get("/manager/questions/{id}/detail", passage).with(as(manager)))
                .andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        JsonNode json = objectMapper.readTree(body);

        assertThat(json.get("id").asLong()).isEqualTo(passage);
        assertThat(json.get("questionType").asText()).isEqualTo("PASSAGE");
        assertThat(json.has("content")).isTrue();
        assertThat(json.has("options")).isTrue();
        assertThat(json.has("answerKey")).isTrue();
        assertThat(json.has("audioUrl")).isTrue();
        List<Map<String, Object>> dbChildren = jdbc.queryForList(
                "select id, content, answer_key::text as answer_key from questions where parent_id = ? order by id", passage);
        List<Long> apiIds = new ArrayList<>();
        for (int i = 0; i < json.get("children").size(); i++) {
            JsonNode child = json.get("children").get(i);
            apiIds.add(child.get("id").asLong());
            assertThat(child.get("content").asText()).isEqualTo(dbChildren.get(i).get("content"));
            assertThat(objectMapper.readTree(child.get("answerKey").asText()))
                    .isEqualTo(objectMapper.readTree((String) dbChildren.get(i).get("answer_key")));
        }
        assertThat(apiIds).containsExactly(c1, c2);
    }
}
