package com.jeps.modules.question;

import com.jeps.modules.exam.entity.Exam;
import com.jeps.modules.exam.entity.ExamQuestion;
import com.jeps.modules.exam.entity.ExamQuestionId;
import com.jeps.modules.exam.repository.ExamQuestionRepository;
import com.jeps.modules.exam.repository.ExamRepository;
import com.jeps.modules.question.dto.ManagerQuestionForm;
import com.jeps.modules.question.dto.QuestionListRow;
import com.jeps.modules.question.entity.Question;
import com.jeps.modules.question.repository.QuestionRepository;
import com.jeps.support.QuestionExcel;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
@WithMockUser(username = "manager@jeps.edu.vn", roles = "MANAGER")
class ManagerQuestionIntegrationTest {

    private static final String MARK = "IT-QUESTION ";

    @Test
    void importRejectsQuestionAlreadyInBank() throws Exception {
        Question existing = saveChoice("Câu đã có trước import", "DRAFT");
        var file = QuestionExcel.xlsx(
                List.of("content", "jlpt_level", "skill_type", "option_a", "option_b", "answer"),
                List.of(List.of(existing.getContent(), "", "", "A", "B", "A")));
        long before = questionRepository.count();
        mockMvc.perform(multipart("/manager/questions/import").file(file).with(csrf()))
                .andExpect(flash().attributeExists("importErrors"));
        assertEquals(before, questionRepository.count());
    }

    @Autowired private MockMvc mockMvc;
    @Autowired private QuestionRepository questionRepository;
    @Autowired private ExamRepository examRepository;
    @Autowired private ExamQuestionRepository examQuestionRepository;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private EntityManager entityManager;

    @Test
    void detailReturnsFullChoiceAndHandlesMissingQuestions() throws Exception {
        Question question = saveChoice("校長\n" + "日本語".repeat(100), "DRAFT");
        mockMvc.perform(get("/manager/questions/{id}/detail", question.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value(question.getContent()))
                .andExpect(jsonPath("$.questionType").value("MULTI_CHOICE"))
                .andExpect(jsonPath("$.answerKey").value(question.getAnswerKey()))
                .andExpect(jsonPath("$.options").value(question.getOptions()))
                .andExpect(jsonPath("$.children").isEmpty());
        mockMvc.perform(get("/manager/questions/-1/detail")).andExpect(status().isNotFound());
    }

    @Test
    void passageWithoutOptionsHasDetailButtonAndOrderedChildren() throws Exception {
        Question parent = savePassage("Hội thoại\n駅で会いましょう。");
        parent.setAudioUrl("/audio/meeting.mp3");
        Question first = saveChoice("何時ですか。", "ACTIVE");
        first.setParentId(parent.getId());
        first.setExplanation("Giờ hẹn");
        Question second = saveChoice("どこですか。", "DRAFT");
        second.setParentId(parent.getId());
        entityManager.flush();

        mockMvc.perform(get("/manager/questions").param("search", "Hội thoại"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-detail-url=\"/manager/questions/" + parent.getId() + "/detail\"")));
        mockMvc.perform(get("/manager/questions/{id}/detail", parent.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.questionType").value("PASSAGE"))
                .andExpect(jsonPath("$.audioUrl").value(parent.getAudioUrl()))
                .andExpect(jsonPath("$.children", hasSize(2)))
                .andExpect(jsonPath("$.children[0].content").value(first.getContent()))
                .andExpect(jsonPath("$.children[0].explanation").value(first.getExplanation()))
                .andExpect(jsonPath("$.children[1].content").value(second.getContent()))
                .andExpect(jsonPath("$.children[1].answerKey").value(second.getAnswerKey()));
    }

    @Test
    void editListeningQuestionShowsLinkedChildrenEvenForOlderQuestionType() throws Exception {
        Question parent = questionRepository.save(Question.builder()
                .questionType("MULTI_CHOICE")
                .content("Bài nghe cũ")
                .audioUrl("/audio/listening.mp3")
                .jlptLevel("N2")
                .skillType("LISTENING")
                .status("ACTIVE")
                .options("[{\"key\":\"A\",\"text\":\"はい\"},{\"key\":\"B\",\"text\":\"いいえ\"}]")
                .answerKey("[\"A\"]")
                .build());
        Question child = questionRepository.save(Question.builder()
                .questionType("MULTI_CHOICE")
                .content(MARK + "Câu nghe con")
                .parentId(parent.getId())
                .jlptLevel("N2")
                .skillType("LISTENING")
                .status("ACTIVE")
                .options("[{\"key\":\"A\",\"text\":\"はい\"},{\"key\":\"B\",\"text\":\"いいえ\"}]")
                .answerKey("[\"A\"]")
                .build());

        mockMvc.perform(get("/manager/questions/{id}/edit", parent.getId()))
                .andExpect(status().isOk())
                .andExpect(model().attributeExists("children"))
                .andExpect(content().string(containsString(MARK + "Câu nghe con")))
                .andExpect(content().string(containsString("/manager/questions/" + child.getId() + "/edit")));
    }

    @Test
    @WithMockUser(username = "learner@jeps.edu.vn", roles = "LEARNER")
    void learnerIsForbiddenFromQuestionBank() throws Exception {
        mockMvc.perform(get("/manager/questions")).andExpect(status().isForbidden());
        mockMvc.perform(get("/manager/questions/1/detail")).andExpect(status().isForbidden());
    }

    @Test
    void listShowsQuestionWithExamUsageCount() throws Exception {
        Question q = saveChoice("Câu dùng trong đề", "ACTIVE");
        linkToExam(q, "DRAFT");

        MvcResult result = mockMvc.perform(get("/manager/questions").param("search", MARK + "Câu dùng trong đề"))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/manager/question/list"))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("Đến trang"))))
                .andReturn();

        @SuppressWarnings("unchecked")
        List<QuestionListRow> rows = ((org.springframework.data.domain.Page<QuestionListRow>) result.getModelAndView().getModel().get("questions")).getContent();
        assertEquals(1, rows.size());
        assertEquals(q.getId(), rows.get(0).id());
        assertEquals(1L, rows.get(0).examCount());
        assertEquals(0L, rows.get(0).quizCount());
    }

    @Test
    @SuppressWarnings("unchecked")
    void listIsPaginatedAndPageLinksKeepTheFilter() throws Exception {
        for (int i = 0; i < 21; i++) saveChoice("Câu phân trang " + i, "ACTIVE");
        String search = MARK + "Câu phân trang";

        var first = mockMvc.perform(get("/manager/questions").param("search", search))
                .andExpect(content().string(containsString("page=1")))
                .andReturn();
        var firstPage = (org.springframework.data.domain.Page<QuestionListRow>) first.getModelAndView().getModel().get("questions");
        assertEquals(20, firstPage.getContent().size());
        assertEquals(21, firstPage.getTotalElements());
        String html = first.getResponse().getContentAsString();
        assertTrue(html.contains("search=") && html.contains("page=1"), "page link should keep the search filter");
        assertTrue(html.contains("Đến trang") && html.contains("data-total=\"2\""), "page jump box should be shown");

        var second = (org.springframework.data.domain.Page<QuestionListRow>) mockMvc
                .perform(get("/manager/questions").param("search", search).param("page", "1"))
                .andReturn().getModelAndView().getModel().get("questions");
        assertEquals(1, second.getContent().size());
    }

    @Test
    void createSingleChoiceQuestionAndReopenItForEditing() throws Exception {
        mockMvc.perform(post("/manager/questions").with(csrf())
                        .param("questionType", "MULTI_CHOICE")
                        .param("content", MARK + "今日は何曜日ですか。")
                        .param("jlptLevel", "N5")
                        .param("skillType", "VOCABULARY")
                        .param("status", "ACTIVE")
                        .param("optionA", "月曜日")
                        .param("optionB", "火曜日")
                        .param("optionC", "水曜日")
                        .param("answerKeys", "B"))
                .andExpect(redirectedUrl("/manager/questions"))
                .andExpect(flash().attribute("questionSuccess", "Đã thêm câu hỏi."));

        Question saved = findByContent(MARK + "今日は何曜日ですか。");
        MvcResult edit = mockMvc.perform(get("/manager/questions/{id}/edit", saved.getId()))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/manager/question/form"))
                .andReturn();
        ManagerQuestionForm form = (ManagerQuestionForm) edit.getModelAndView().getModel().get("questionForm");
        assertEquals("月曜日", form.getOptionA());
        assertEquals("火曜日", form.getOptionB());
        assertEquals("水曜日", form.getOptionC());
        assertNull(form.getOptionD());
        assertEquals(List.of("B"), form.getAnswerKeys());
    }

    @Test
    void createWithoutContentRedisplaysFormWithValidationError() throws Exception {
        long before = questionRepository.count();

        mockMvc.perform(post("/manager/questions").with(csrf())
                        .param("questionType", "MULTI_CHOICE")
                        .param("content", "")
                        .param("status", "DRAFT")
                        .param("optionA", "A").param("optionB", "B").param("answerKeys", "A"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("questionError", "Nội dung câu hỏi không được để trống."));

        assertEquals(before, questionRepository.count());
    }

    @Test
    void createSingleChoiceWithTwoCorrectAnswersIsRejected() throws Exception {
        long before = questionRepository.count();

        mockMvc.perform(post("/manager/questions").with(csrf())
                        .param("questionType", "MULTI_CHOICE")
                        .param("content", MARK + "Câu hai đáp án")
                        .param("status", "DRAFT")
                        .param("optionA", "A").param("optionB", "B")
                        .param("answerKeys", "A", "B"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("questionError", "Câu hỏi trắc nghiệm chỉ được chọn 1 đáp án đúng."));

        assertEquals(before, questionRepository.count());
    }

    @Test
    void createChildQuestionUnderPassage() throws Exception {
        Question passage = savePassage("Đoạn văn");

        mockMvc.perform(get("/manager/questions/new").param("parentId", String.valueOf(passage.getId())))
                .andExpect(status().isOk());
        mockMvc.perform(post("/manager/questions").with(csrf())
                        .param("questionType", "MULTI_CHOICE")
                        .param("content", MARK + "Câu con")
                        .param("status", "DRAFT")
                        .param("parentId", String.valueOf(passage.getId()))
                        .param("optionA", "A").param("optionB", "B").param("answerKeys", "A"))
                .andExpect(flash().attribute("questionSuccess", "Đã thêm câu hỏi."));

        assertEquals(passage.getId(), findByContent(MARK + "Câu con").getParentId());
    }

    @Test
    void editPageOfMissingQuestionRedirectsWithError() throws Exception {
        mockMvc.perform(get("/manager/questions/{id}/edit", 999_999L))
                .andExpect(redirectedUrl("/manager/questions"))
                .andExpect(flash().attribute("questionError", "Không tìm thấy câu hỏi."));
    }

    @Test
    void archivingQuestionUsedInPublishedExamIsBlocked() throws Exception {
        Question q = saveChoice("Câu trong đề đang mở", "ACTIVE");
        linkToExam(q, "PUBLISHED");

        mockMvc.perform(update(q, "ARCHIVED"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("questionError", containsString("1 đề thi đang hoạt động")));

        assertEquals("ACTIVE", statusOf(q));
    }

    @Test
    void archivingQuestionUsedOnlyInDraftExamIsAllowed() throws Exception {
        Question q = saveChoice("Câu trong đề nháp", "ACTIVE");
        linkToExam(q, "DRAFT");

        mockMvc.perform(update(q, "ARCHIVED"))
                .andExpect(redirectedUrl("/manager/questions"))
                .andExpect(flash().attribute("questionSuccess", "Đã cập nhật câu hỏi."));

        assertEquals("ARCHIVED", statusOf(q));
    }

    @Test
    void deleteUnusedQuestion() throws Exception {
        Question q = saveChoice("Câu xóa được", "DRAFT");

        mockMvc.perform(post("/manager/questions/{id}/delete", q.getId()).with(csrf()))
                .andExpect(flash().attribute("questionSuccess", "Đã xóa câu hỏi."));

        assertFalse(questionRepository.existsById(q.getId()));
    }

    @Test
    void deleteQuestionUsedInExamIsBlocked() throws Exception {
        Question q = saveChoice("Câu đang dùng", "ACTIVE");
        linkToExam(q, "DRAFT");

        mockMvc.perform(post("/manager/questions/{id}/delete", q.getId()).with(csrf()))
                .andExpect(flash().attribute("questionError", containsString("Không thể xóa câu hỏi đang được sử dụng")));

        assertEquals(true, questionRepository.existsById(q.getId()));
    }

    @Test
    void deletePassageAlsoDeletesItsChildren() throws Exception {
        Question passage = savePassage("Đoạn văn có câu con");
        Question child = saveChoice("Câu con của đoạn", "DRAFT");
        child.setParentId(passage.getId());
        questionRepository.save(child);

        mockMvc.perform(post("/manager/questions/{id}/delete", passage.getId()).with(csrf()))
                .andExpect(flash().attribute("questionSuccess", "Đã xóa câu hỏi."));

        assertFalse(questionRepository.existsById(passage.getId()));
        assertFalse(questionRepository.existsById(child.getId()));
    }

    @Test
    void importTemplateIsDownloadedAsExcelFile() throws Exception {
        mockMvc.perform(get("/manager/questions/import/template"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString(".xlsx")));
    }

    @Test
    void importCreatesPassageWithChildrenAndStandaloneQuestion() throws Exception {
        var file = QuestionExcel.xlsx(
                List.of("group", "question_type", "content", "jlpt_level", "skill_type", "option_a", "option_b", "answer", "status"),
                List.of(
                        List.of("", "MULTI_CHOICE", MARK + "Câu đơn import", "N5", "VOCABULARY", "A", "B", "A", "ACTIVE"),
                        List.of("1", "PASSAGE", MARK + "Đoạn văn import", "N5", "READING", "", "", "", ""),
                        List.of("1", "MULTI_CHOICE", MARK + "Câu con import", "N5", "READING", "A", "B", "B", "")));

        mockMvc.perform(multipart("/manager/questions/import").file(file).with(csrf()))
                .andExpect(redirectedUrl("/manager/questions"))
                .andExpect(flash().attribute("questionSuccess", "Đã import 3 câu hỏi vào ngân hàng."));

        Question multi = findByContent(MARK + "Câu đơn import");
        Question passage = findByContent(MARK + "Đoạn văn import");
        Question child = findByContent(MARK + "Câu con import");
        assertEquals("ACTIVE", multi.getStatus());
        assertEquals("DRAFT", child.getStatus());
        assertEquals(passage.getId(), child.getParentId());
        assertEquals(List.of("A", "B"), jdbc.queryForList(
                "SELECT label FROM question_options WHERE question_id=? ORDER BY label", String.class, child.getId()));
        assertEquals("B", jdbc.queryForObject(
                "SELECT label FROM question_options WHERE question_id=? AND is_correct", String.class, child.getId()));
        assertEquals("A", jdbc.queryForObject(
                "SELECT label FROM question_options WHERE question_id=? AND is_correct", String.class, multi.getId()));
    }

    @Test
    void importChecksExistingContentWithLevelAndSkill() throws Exception {
        var header = List.of("content", "jlpt_level", "skill_type", "option_a", "option_b", "answer");
        String text = MARK + "Duplicate check";
        var file = QuestionExcel.xlsx(header, List.of(List.of(text, "N5", "GRAMMAR", "A", "B", "A")));
        mockMvc.perform(multipart("/manager/questions/import").file(file).with(csrf()))
                .andExpect(flash().attributeExists("questionSuccess"));

        var other = QuestionExcel.xlsx(header, List.of(
                List.of(text, "N4", "GRAMMAR", "A", "B", "A"),
                List.of(text, "N5", "VOCABULARY", "A", "B", "A")));
        mockMvc.perform(multipart("/manager/questions/import").file(other).with(csrf()))
                .andExpect(flash().attributeExists("questionSuccess"));

        var duplicate = QuestionExcel.xlsx(header, List.of(
                List.of("  " + text.toUpperCase(java.util.Locale.ROOT) + "  ", "N5", "GRAMMAR", "A", "B", "A")));
        mockMvc.perform(multipart("/manager/questions/import").file(duplicate).with(csrf()))
                .andExpect(flash().attribute("importErrors", hasSize(1)));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void importWithInvalidRowSavesNothing() throws Exception {
        try {
            var file = QuestionExcel.xlsx(
                    List.of("question_type", "content", "option_a", "option_b", "answer"),
                    List.of(
                            List.of("MULTI_CHOICE", MARK + "Câu đúng", "A", "B", "A"),
                            List.of("MULTI_CHOICE", MARK + "Câu thiếu đáp án", "A", "B", "")));

            mockMvc.perform(multipart("/manager/questions/import").file(file).with(csrf()))
                    .andExpect(flash().attribute("questionError", containsString("Import thất bại")))
                    .andExpect(flash().attribute("importErrors", hasSize(1)));

            assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM questions WHERE content LIKE ?", Long.class, MARK + "%"));
        } finally {
            jdbc.update("DELETE FROM questions WHERE content LIKE ?", MARK + "%");
        }
    }

    @Test
    void draftingQuestionUsedInPublishedExamIsBlocked() throws Exception {
        Question q = saveChoice("Câu trong đề đã đăng", "ACTIVE");
        linkToExam(q, "PUBLISHED");

        mockMvc.perform(update(q, "DRAFT"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("questionError", containsString("Không thể chuyển sang DRAFT")));

        assertEquals("ACTIVE", statusOf(q));
    }

    @Test
    void activeListeningPassageWithoutAudioIsRejected() throws Exception {
        long before = questionRepository.count();

        mockMvc.perform(post("/manager/questions").with(csrf())
                        .param("questionType", "PASSAGE")
                        .param("content", "")
                        .param("jlptLevel", "N5")
                        .param("skillType", "LISTENING")
                        .param("status", "ACTIVE"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("questionError", "Bài nghe ACTIVE phải có file audio."));

        assertEquals(before, questionRepository.count());
    }

    @Test
    void passageCannotBecomeActiveWhileAChildIsIncomplete() throws Exception {
        Question passage = questionRepository.save(Question.builder().content(MARK + "Đoạn văn nháp").questionType("PASSAGE")
                .jlptLevel("N5").skillType("READING").status("DRAFT").build());
        Question child = questionRepository.save(Question.builder().content(MARK + "Câu con thiếu kỹ năng").questionType("MULTI_CHOICE")
                .parentId(passage.getId()).jlptLevel("N5")
                .options("[{\"key\":\"A\",\"text\":\"A\"},{\"key\":\"B\",\"text\":\"B\"}]").answerKey("[\"A\"]")
                .status("DRAFT").build());
        entityManager.flush();

        mockMvc.perform(post("/manager/questions/{id}", passage.getId()).with(csrf())
                        .param("questionType", "PASSAGE")
                        .param("content", passage.getContent())
                        .param("jlptLevel", "N5")
                        .param("skillType", "READING")
                        .param("status", "ACTIVE"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("questionError", "Câu hỏi con #" + child.getId()
                        + " chưa đủ cấp độ, kỹ năng hoặc đáp án nên không thể chuyển sang ACTIVE."));

        assertEquals("DRAFT", statusOf(passage));
        assertEquals("DRAFT", statusOf(child));
    }

    @Test
    void addingAudioToListeningPassageCopiesItToChildren() throws Exception {
        Question passage = questionRepository.save(Question.builder().content("").questionType("PASSAGE")
                .jlptLevel("N5").skillType("LISTENING").status("DRAFT").build());
        Question child = questionRepository.save(Question.builder().content(MARK + "Câu con bài nghe").questionType("MULTI_CHOICE")
                .parentId(passage.getId()).jlptLevel("N5").skillType("LISTENING")
                .options("[{\"key\":\"A\",\"text\":\"A\"},{\"key\":\"B\",\"text\":\"B\"}]").answerKey("[\"A\"]")
                .status("DRAFT").build());
        entityManager.flush();

        mockMvc.perform(post("/manager/questions/{id}", passage.getId()).with(csrf())
                        .param("questionType", "PASSAGE")
                        .param("content", "")
                        .param("jlptLevel", "N5")
                        .param("skillType", "LISTENING")
                        .param("status", "DRAFT")
                        .param("audioUrl", "/uploads/questions/audio/listening.mp3"))
                .andExpect(redirectedUrl("/manager/questions"));

        entityManager.flush();
        assertEquals("/uploads/questions/audio/listening.mp3",
                jdbc.queryForObject("SELECT audio_url FROM questions WHERE id = ?", String.class, child.getId()));
    }

    @Test
    void levelOfQuestionUsedInExamCannotBeChanged() throws Exception {
        Question q = saveChoice("Câu N5 trong đề", "ACTIVE");
        q.setJlptLevel("N5");
        q.setSkillType("VOCABULARY");
        questionRepository.save(q);
        linkToExam(q, "DRAFT");

        mockMvc.perform(post("/manager/questions/{id}", q.getId()).with(csrf())
                        .param("questionType", "MULTI_CHOICE")
                        .param("content", q.getContent())
                        .param("jlptLevel", "N1")
                        .param("skillType", "VOCABULARY")
                        .param("status", "ACTIVE")
                        .param("optionA", "A").param("optionB", "B").param("answerKeys", "A"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("questionError", containsString("không đổi được cấp độ")));

        entityManager.flush();
        assertEquals("N5", jdbc.queryForObject("SELECT jlpt_level FROM questions WHERE id = ?", String.class, q.getId()));
    }

    @Test
    void newChildPageWithUnknownParentRedirectsToList() throws Exception {
        mockMvc.perform(get("/manager/questions/new").param("parentId", "999999999"))
                .andExpect(redirectedUrl("/manager/questions"))
                .andExpect(flash().attribute("questionError", "Không tìm thấy câu hỏi."));
    }

    @Test
    void bulkActivateUpdatesCompleteQuestionsAndSkipsIncompleteOnes() throws Exception {
        Question complete = saveComplete(saveChoice("Bulk đủ thông tin", "DRAFT"));
        Question missingLevel = saveChoice("Bulk thiếu cấp độ", "DRAFT");

        mockMvc.perform(post("/manager/questions/bulk-status").with(csrf())
                        .param("ids", complete.getId().toString(), missingLevel.getId().toString())
                        .param("status", "ACTIVE")
                        .param("returnTo", "/manager/questions?page=1"))
                .andExpect(redirectedUrl("/manager/questions?page=1"))
                .andExpect(flash().attribute("questionSuccess",
                        "Đã cập nhật trạng thái 1 câu hỏi sang ACTIVE. Bỏ qua 1 câu chưa đủ điều kiện."));

        assertEquals("ACTIVE", statusOf(complete));
        assertEquals("DRAFT", statusOf(missingLevel));
    }

    @Test
    void bulkActivatePassageAlsoActivatesItsChildren() throws Exception {
        Question passage = savePassage("Bulk đoạn văn");
        passage.setStatus("DRAFT");
        passage.setJlptLevel("N5");
        passage.setSkillType("READING");
        questionRepository.save(passage);
        Question child = saveChoice("Bulk câu con", "DRAFT");
        child.setParentId(passage.getId());
        saveComplete(child);

        mockMvc.perform(post("/manager/questions/bulk-status").with(csrf())
                        .param("ids", passage.getId().toString())
                        .param("status", "ACTIVE"))
                .andExpect(redirectedUrl("/manager/questions"))
                .andExpect(flash().attribute("questionSuccess", "Đã cập nhật trạng thái 1 câu hỏi sang ACTIVE."));

        assertEquals("ACTIVE", statusOf(passage));
        assertEquals("ACTIVE", statusOf(child));
    }

    @Test
    void bulkArchiveIsBlockedWhenAChildIsUsedInPublishedExam() throws Exception {
        Question passage = savePassage("Bulk đoạn văn đang dùng");
        Question child = saveChoice("Bulk câu con đang dùng", "ACTIVE");
        child.setParentId(passage.getId());
        questionRepository.save(child);
        linkToExam(child, "PUBLISHED");

        mockMvc.perform(post("/manager/questions/bulk-status").with(csrf())
                        .param("ids", passage.getId().toString())
                        .param("status", "ARCHIVED")
                        .param("returnTo", "https://example.com/manager/questions"))
                .andExpect(redirectedUrl("/manager/questions"))
                .andExpect(flash().attribute("questionError", "Câu hỏi #" + child.getId()
                        + " đang được sử dụng trong đề thi/quiz đang hoạt động. Không thể chuyển sang ARCHIVED."));

        assertEquals("ACTIVE", statusOf(passage));
        assertEquals("ACTIVE", statusOf(child));
    }

    @Test
    void allIdsReturnsEveryMatchingTopLevelQuestionAcrossPages() throws Exception {
        Question passage = savePassage("Chọn tất cả đoạn văn");
        for (int i = 0; i < 21; i++) saveChoice("Chọn tất cả " + i, "DRAFT");
        Question child = saveChoice("Chọn tất cả câu con", "DRAFT");
        child.setParentId(passage.getId());
        questionRepository.save(child);
        entityManager.flush();

        mockMvc.perform(get("/manager/questions/all-ids").param("search", MARK + "Chọn tất cả").param("status", "DRAFT"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$", hasSize(21)))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$",
                        org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem(child.getId().intValue()))));
    }

    // ── helpers ──

    private Question saveComplete(Question q) {
        q.setJlptLevel("N5");
        q.setSkillType("VOCABULARY");
        return questionRepository.save(q);
    }

    private Question saveChoice(String content, String status) {
        return questionRepository.save(Question.builder()
                .content(MARK + content)
                .questionType("MULTI_CHOICE")
                .options("[{\"key\":\"A\",\"text\":\"A\"},{\"key\":\"B\",\"text\":\"B\"}]")
                .answerKey("[\"A\"]")
                .status(status)
                .build());
    }

    private Question savePassage(String content) {
        return questionRepository.save(Question.builder()
                .content(MARK + content).questionType("PASSAGE").status("ACTIVE").build());
    }

    private void linkToExam(Question q, String examStatus) {
        Exam exam = examRepository.save(new Exam(null, MARK + "Đề", "JLPT_MOCK", "N5", 105, 10, 80, examStatus, null));
        examQuestionRepository.save(ExamQuestion.builder()
                .id(new ExamQuestionId(exam.getExamId(), q.getId()))
                .exam(exam).question(q).section("LANGUAGE").orderIndex(1).points(1)
                .build());
        entityManager.flush();
    }

    private org.springframework.test.web.servlet.RequestBuilder update(Question q, String status) {
        return post("/manager/questions/{id}", q.getId()).with(csrf())
                .param("questionType", q.getQuestionType())
                .param("content", q.getContent())
                .param("status", status)
                .param("optionA", "A").param("optionB", "B").param("answerKeys", "A");
    }

    private Question findByContent(String content) {
        entityManager.flush();
        Long id = jdbc.queryForObject("SELECT id FROM questions WHERE content = ?", Long.class, content);
        entityManager.clear();
        return questionRepository.findById(id).orElseThrow();
    }

    private String statusOf(Question q) {
        entityManager.flush();
        return jdbc.queryForObject("SELECT status FROM questions WHERE id = ?", String.class, q.getId());
    }
}
