package com.jeps.integrationtest;

import com.jeps.modules.exam.dto.GeneratePreview;
import com.jeps.modules.exam.entity.Exam;
import com.jeps.modules.user.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/** Report 5.2 - sheet ExamManagement (rolled back). ITC_EXM_12/13 are in {@link ExamImportIT52Test}. */
class ExamManagementIT52Test extends IntegrationTestBase {

    private User manager;

    @BeforeEach
    void loginManager() {
        manager = newManager();
    }

    private long exam(String type, String level, String status, int language, int reading, int listening) {
        long id = insertExam(null, type, level, status, 80, 60, 0);
        jdbc.update("update exams set language_questions = ?, reading_questions = ?, listening_questions = ?, "
                + "total_questions = ? where exam_id = ?", language, reading, listening, language + reading + listening, id);
        return id;
    }

    private long activeQuestion(String level, String skill) {
        return insertQuestion(level, skill, "IT52 " + skill + " " + uniq());
    }

    private void link(long examId, long questionId, String section, int order) {
        jdbc.update("insert into exam_questions (exam_id, question_id, section, order_index, points) values (?, ?, ?, ?, 1)",
                examId, questionId, section, order);
    }

    @Test
    @DisplayName("ITC_EXM_01 Verify the exam list search matches the title and filters by type, level and status")
    void ITC_EXM_01() throws Exception {
        long course = insertCourse("IT52 EXM " + uniq(), "N5", "DRAFT", 0);
        String tag = uniq();
        long match = insertExam(course, "MIDTERM", "N5", "DRAFT", 80, 60, 0);
        long matchUpper = insertExam(course, "MIDTERM", "N5", "DRAFT", 80, 60, 0);
        long otherType = insertExam(course, "FINAL", "N5", "DRAFT", 80, 60, 0);
        long otherLevel = insertExam(course, "MIDTERM", "N4", "DRAFT", 80, 60, 0);
        long otherStatus = insertExam(course, "MIDTERM", "N5", "PUBLISHED", 80, 60, 0);
        long otherTitle = insertExam(course, "MIDTERM", "N5", "DRAFT", 80, 60, 0);
        for (long id : List.of(match, otherType, otherLevel, otherStatus)) {
            jdbc.update("update exams set exam_title = ? where exam_id = ?", "Bài thi giữa kỳ - IT52 " + tag + " " + id, id);
        }
        jdbc.update("update exams set exam_title = ? where exam_id = ?", "BÀI THI GIỮA KỲ IT52 " + tag, matchUpper);
        jdbc.update("update exams set exam_title = ? where exam_id = ?", "Bài thi cuối kỳ IT52 " + tag, otherTitle);

        MvcResult r = mockMvc.perform(get("/manager/exams").with(as(manager))
                        .param("search", "giữa kỳ").param("examType", "MIDTERM").param("jlptLevel", "N5").param("status", "DRAFT"))
                .andExpect(status().isOk()).andReturn();
        @SuppressWarnings("unchecked")
        Page<Exam> page = (Page<Exam>) r.getModelAndView().getModel().get("exams");
        List<Long> listed = page.getContent().stream().map(Exam::getExamId).toList();

        List<Long> expected = jdbc.queryForList("""
                select exam_id from exams where lower(exam_title) like lower('%giữa kỳ%')
                  and upper(exam_type) = 'MIDTERM' and upper(jlpt_level) = 'N5' and upper(status) = 'DRAFT'
                order by exam_id desc limit 20
                """, Long.class);
        assertThat(page.getSize()).isEqualTo(20);
        assertThat(listed).isEqualTo(expected).contains(match, matchUpper)
                .doesNotContain(otherType, otherLevel, otherStatus, otherTitle);
        assertThat(listed.indexOf(matchUpper)).isLessThan(listed.indexOf(match));
    }

    @Test
    @DisplayName("ITC_EXM_03 Verify a manager cannot create a MIDTERM or FINAL exam from Exam Management")
    void ITC_EXM_03() throws Exception {
        long before = count("select count(*) from exams");

        mockMvc.perform(post("/manager/exams").with(csrf()).with(as(manager))
                        .param("examTitle", "IT52 giữa kỳ " + uniq()).param("examType", "MIDTERM").param("jlptLevel", "N5")
                        .param("status", "DRAFT").param("languageQuestions", "38").param("readingQuestions", "5")
                        .param("listeningQuestions", "24"))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/manager/exam/form"))
                .andExpect(model().attribute("examError", "Đề giữa kỳ/cuối kỳ được tạo tự động theo khóa học "
                        + "(trang Bài học → “Thêm bài giữa kỳ”; đề cuối kỳ có sẵn khi tạo khóa học)."));
        assertThat(count("select count(*) from exams")).isEqualTo(before);
    }

    @Test
    @DisplayName("ITC_EXM_06 Verify a question of another level cannot be added")
    void ITC_EXM_06() throws Exception {
        long n3Exam = exam("JLPT_MOCK", "N3", "DRAFT", 10, 5, 5);
        long n5Question = activeQuestion("N5", "VOCABULARY");

        mockMvc.perform(post("/manager/exams/{id}/questions/add", n3Exam).with(csrf()).with(as(manager))
                        .param("questionIds", String.valueOf(n5Question)))
                .andExpect(redirectedUrl("/manager/exams/" + n3Exam + "/questions"))
                .andExpect(flash().attribute("examError",
                        "Câu hỏi #" + n5Question + " thuộc cấp N5, không khớp cấp độ đề thi (N3)."));
        assertThat(count("select count(*) from exam_questions where exam_id = ?", n3Exam)).isZero();
    }

    @Test
    @DisplayName("ITC_EXM_08 Verify a question cannot be removed from a PUBLISHED exam")
    void ITC_EXM_08() throws Exception {
        long published = insertExam(null, "JLPT_MOCK", "N5", "PUBLISHED", 80, 60, 2);
        long qid = examQuestionIds(published).get(0);

        mockMvc.perform(post("/manager/exams/{e}/questions/{q}/remove", published, qid).with(csrf()).with(as(manager)))
                .andExpect(redirectedUrl("/manager/exams/" + published + "/questions"))
                .andExpect(flash().attribute("examError",
                        "Không thể gỡ câu hỏi khỏi đề thi đang PUBLISHED. Hãy chuyển đề về DRAFT trước."));
        assertThat(count("select count(*) from exam_questions where exam_id = ? and question_id = ?", published, qid))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("ITC_EXM_10 Verify automatic selection is refused for an exam that is not DRAFT")
    void ITC_EXM_10() throws Exception {
        long published = insertExam(null, "JLPT_MOCK", "N5", "PUBLISHED", 80, 60, 2);

        mockMvc.perform(post("/manager/exams/{id}/questions/generate", published).with(csrf()).with(as(manager)))
                .andExpect(redirectedUrl("/manager/exams/" + published + "/questions"))
                .andExpect(flash().attribute("examError", "Chỉ tự động chọn câu cho đề thi ở trạng thái DRAFT."));
    }

    @Test
    @DisplayName("ITC_EXM_11 Verify automatic selection does not pick questions already in the exam")
    void ITC_EXM_11() throws Exception {
        long draft = exam("JLPT_MOCK", "N3", "DRAFT", 3, 8, 0);
        for (int i = 1; i <= 5; i++) link(draft, activeQuestion("N3", "READING"), "READING", i);
        for (int i = 0; i < 4; i++) {
            activeQuestion("N3", "VOCABULARY");
            activeQuestion("N3", "READING");
        }
        flush();
        Set<Long> inExam = new HashSet<>(examQuestionIds(draft));

        MvcResult r = mockMvc.perform(post("/manager/exams/{id}/questions/generate", draft).with(csrf()).with(as(manager)))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/manager/exam/generate-preview"))
                .andReturn();
        GeneratePreview preview = (GeneratePreview) r.getModelAndView().getModel().get("preview");

        Map<String, Integer> expectedMissing = Map.of("LANGUAGE", 3, "READING", 3, "LISTENING", 0);
        for (var section : preview.sections().entrySet()) {
            assertThat(section.getValue()).hasSize(expectedMissing.get(section.getKey()));
            for (GeneratePreview.PreviewQuestion q : section.getValue()) {
                assertThat(inExam).doesNotContain(q.questionId());
                Map<String, Object> row = jdbc.queryForMap(
                        "select jlpt_level, skill_type, status from questions where id = ?", q.questionId());
                assertThat(row.get("jlpt_level")).isEqualTo("N3");
                assertThat(row.get("status")).isEqualTo("ACTIVE");
                String skill = (String) row.get("skill_type");
                String sectionOfSkill = "READING".equals(skill) || "LISTENING".equals(skill) ? skill : "LANGUAGE";
                assertThat(sectionOfSkill).isEqualTo(section.getKey());
            }
        }
    }

    @Test
    @DisplayName("ITC_EXM_18 Verify exam creation rejects empty required fields")
    void ITC_EXM_18() throws Exception {
        long before = count("select count(*) from exams");

        MvcResult r = mockMvc.perform(post("/manager/exams").with(csrf()).with(as(manager))
                        .param("examTitle", "").param("examType", "").param("jlptLevel", "").param("status", "")
                        .param("languageQuestions", "").param("readingQuestions", "").param("listeningQuestions", ""))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/manager/exam/form"))
                .andReturn();

        BindingResult binding = (BindingResult) r.getModelAndView().getModel()
                .get(BindingResult.MODEL_KEY_PREFIX + "examForm");
        List<String> messages = binding.getFieldErrors().stream().map(FieldError::getDefaultMessage).toList();
        assertThat(messages).contains("Tên đề thi không được để trống.", "Vui lòng chọn loại đề thi.",
                "Vui lòng chọn cấp độ JLPT.", "Vui lòng chọn trạng thái.", "Nhập số câu phần Kiến thức ngôn ngữ.",
                "Nhập số câu phần Đọc hiểu.", "Nhập số câu phần Nghe hiểu.");
        assertThat(count("select count(*) from exams")).isEqualTo(before);
    }

    @Test
    @DisplayName("ITC_EXM_21 Verify an N5 exam gets the N5 duration and passing score")
    void ITC_EXM_21() throws Exception {
        long maxId = count("select coalesce(max(exam_id), 0) from exams");

        mockMvc.perform(post("/manager/exams").with(csrf()).with(as(manager))
                        .param("examTitle", "Mock N5 #1").param("examType", "JLPT_MOCK").param("jlptLevel", "N5")
                        .param("status", "DRAFT").param("languageQuestions", "38").param("readingQuestions", "5")
                        .param("listeningQuestions", "24"))
                .andExpect(redirectedUrl("/manager/exams"))
                .andExpect(flash().attribute("examSuccess", "Đã tạo đề thi."));
        flush();

        Map<String, Object> row = jdbc.queryForMap(
                "select exam_title, duration_minutes, passing_score, total_points from exams where exam_id > ?", maxId);
        assertThat(row.get("exam_title")).isEqualTo("Mock N5 #1");
        assertThat(((Number) row.get("duration_minutes")).intValue()).isEqualTo(90);
        assertThat(((Number) row.get("passing_score")).intValue()).isEqualTo(80);
        assertThat(((Number) row.get("total_points")).intValue()).isEqualTo(180);
    }
}
