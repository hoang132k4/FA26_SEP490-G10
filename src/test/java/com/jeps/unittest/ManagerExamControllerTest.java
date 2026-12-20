package com.jeps.unittest;

import com.jeps.modules.exam.controller.ManagerExamController;
import com.jeps.modules.exam.controller.ManagerExamPreviewController;
import com.jeps.modules.exam.controller.ManagerExamPreviewController.PreviewQuestion;
import com.jeps.modules.exam.controller.ManagerExamPreviewController.PreviewSection;
import com.jeps.modules.exam.dto.AiParaphraseDtos.AiParaphraseBatchPreview;
import com.jeps.modules.exam.dto.AiParaphraseDtos.AiParaphrasePreview;
import com.jeps.modules.exam.dto.ExamQuestionForm;
import com.jeps.modules.exam.dto.ExamQuestionRow;
import com.jeps.modules.exam.dto.GeneratePreview;
import com.jeps.modules.exam.dto.ManagerExamForm;
import com.jeps.modules.exam.dto.QuestionDto;
import com.jeps.modules.exam.entity.Exam;
import com.jeps.modules.exam.reader.LearnerQuestionReader;
import com.jeps.modules.exam.service.ManagerExamService;
import com.jeps.modules.exam.service.ManagerExamService.ManagerExamOptions;
import com.jeps.modules.question.dto.QuestionImportException;
import com.jeps.modules.question.entity.Question;
import com.jeps.modules.question.repository.QuestionRepository;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/** Report 5.1 – sheet ManagerExamController (includes ManagerExamPreviewController). */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ManagerExamControllerTest {

    private static final String DB_ERROR = "Không lưu được dữ liệu. Vui lòng thử lại hoặc báo quản trị viên.";
    private static final String FORM = "pages/manager/exam/form";
    private static final String QUESTIONS = "/manager/exams/1/questions";

    @Mock ManagerExamService service;
    @Mock QuestionRepository questions;
    @Mock LearnerQuestionReader reader;
    MockMvc mvc;
    ManagerExamController controller;
    Exam exam;

    @BeforeEach
    void setUp() {
        controller = new ManagerExamController(service, questions);
        mvc = Mvc.of(controller, new ManagerExamPreviewController(service, reader));
        exam = new Exam(1L, "Đề thi thử N5", "JLPT_MOCK", "N5", 105, 66, 80, "DRAFT", null);
        when(service.findById(1L)).thenReturn(exam);
        when(service.findById(999L)).thenThrow(new IllegalArgumentException("Không tìm thấy đề thi."));
        when(service.options()).thenReturn(new ManagerExamOptions(List.of("JLPT_MOCK"), List.of("N5"), List.of("DRAFT")));
        when(service.countsByType()).thenReturn(Map.of());
        when(service.search(anyString(), anyString(), anyString(), anyString(), anyInt())).thenReturn(Page.empty());
        when(service.sectionProgress(anyLong())).thenReturn(List.of());
        when(service.sectionProgress(any(Exam.class))).thenReturn(List.of());
        when(service.getExamQuestions(anyLong())).thenReturn(List.of());
        when(service.findAvailableQuestions(anyLong(), any(), any(), anyInt())).thenReturn(Page.empty());
    }

    private static MockHttpServletRequestBuilder validForm(MockHttpServletRequestBuilder b) {
        return b.param("examTitle", "Đề thi thử N5").param("examType", "JLPT_MOCK").param("jlptLevel", "N5")
                .param("languageQuestions", "2").param("readingQuestions", "1").param("status", "DRAFT");
    }

    private static MockHttpServletRequestBuilder withListening(MockHttpServletRequestBuilder b, String listening) {
        return validForm(b).param("listeningQuestions", listening);
    }

    private static GeneratePreview preview() {
        return new GeneratePreview(1L, "N5", Map.of());
    }

    // ---------- list / pages ----------

    @Test
    @DisplayName("UTC_MEC_001 list")
    void UTC_MEC_001() throws Exception {
        when(service.search("", "", "", "", 0)).thenReturn(new PageImpl<>(List.of(exam)));
        when(service.countsByType()).thenReturn(Map.of("JLPT_MOCK", 3L, "PLACEMENT_TEST", 1L));
        mvc.perform(get("/manager/exams")).andExpect(view().name("pages/manager/exam/list"))
                .andExpect(model().attributeExists("exams", "options", "pageUrl")).andExpect(model().attribute("mockCount", 3L))
                .andExpect(model().attribute("placementCount", 1L));
    }

    @Test
    @DisplayName("UTC_MEC_002 create page")
    void UTC_MEC_002() throws Exception {
        ManagerExamForm form = new ManagerExamForm();
        form.setJlptLevel("N5");
        when(service.newForm()).thenReturn(form);
        mvc.perform(get("/manager/exams/new")).andExpect(view().name(FORM)).andExpect(model().attribute("isEdit", false))
                .andExpect(model().attributeExists("jlptStructures")).andExpect(model().attributeDoesNotExist("sectionProgress"));
    }

    @Test
    @DisplayName("UTC_MEC_003 edit page")
    void UTC_MEC_003() throws Exception {
        when(service.toForm(exam)).thenReturn(new ManagerExamForm());
        mvc.perform(get("/manager/exams/1/edit")).andExpect(view().name(FORM)).andExpect(model().attribute("isEdit", true))
                .andExpect(model().attributeExists("examForm", "sectionProgress"));
    }

    @Test
    @DisplayName("UTC_MEC_004 edit missing")
    void UTC_MEC_004() throws Exception {
        mvc.perform(get("/manager/exams/999/edit")).andExpect(redirectedUrl("/manager/exams"))
                .andExpect(flash().attribute("examError", "Không tìm thấy đề thi."));
    }

    // ---------- create / update ----------

    @Test
    @DisplayName("UTC_MEC_005 create")
    void UTC_MEC_005() throws Exception {
        mvc.perform(withListening(post("/manager/exams"), "1")).andExpect(redirectedUrl("/manager/exams"))
                .andExpect(flash().attribute("examSuccess", "Đã tạo đề thi."));
        ArgumentCaptor<ManagerExamForm> form = ArgumentCaptor.forClass(ManagerExamForm.class);
        verify(service).create(form.capture());
        assertThat(form.getValue().getExamTitle()).isEqualTo("Đề thi thử N5");
        assertThat(form.getValue().getLanguageQuestions()).isEqualTo(2);
    }

    @Test
    @DisplayName("UTC_MEC_006 blank title")
    void UTC_MEC_006() throws Exception {
        mvc.perform(post("/manager/exams").param("examTitle", " ").param("examType", "JLPT_MOCK").param("jlptLevel", "N5")
                        .param("languageQuestions", "2").param("readingQuestions", "1").param("listeningQuestions", "1")
                        .param("status", "DRAFT")).andExpect(view().name(FORM))
                .andExpect(model().attributeHasFieldErrors("examForm", "examTitle")).andExpect(model().attribute("isEdit", false));
        verify(service, never()).create(any());
    }

    @Test
    @DisplayName("UTC_MEC_007 update")
    void UTC_MEC_007() throws Exception {
        mvc.perform(withListening(post("/manager/exams/1"), "1").param("examId", "999")).andExpect(redirectedUrl("/manager/exams"))
                .andExpect(flash().attribute("examSuccess", "Đã cập nhật đề thi."));
        ArgumentCaptor<ManagerExamForm> form = ArgumentCaptor.forClass(ManagerExamForm.class);
        verify(service).update(eq(1L), form.capture());
        assertThat(form.getValue().getExamId()).isEqualTo(1L);
    }

    @Test
    @DisplayName("UTC_MEC_008 blank status")
    void UTC_MEC_008() throws Exception {
        mvc.perform(post("/manager/exams/1").param("examTitle", "Đề thi thử N5").param("examType", "JLPT_MOCK").param("jlptLevel", "N5")
                        .param("languageQuestions", "2").param("readingQuestions", "1").param("listeningQuestions", "1")
                        .param("status", "")).andExpect(view().name(FORM))
                .andExpect(model().attributeHasFieldErrors("examForm", "status")).andExpect(model().attribute("isEdit", true))
                .andExpect(model().attributeExists("sectionProgress"));
        verify(service, never()).update(anyLong(), any());
    }

    // ---------- bulk status ----------

    @Test
    @DisplayName("UTC_MEC_009 bulk archive")
    void UTC_MEC_009() throws Exception {
        when(service.bulkUpdateStatus(List.of(1L, 2L), "ARCHIVED", false)).thenReturn(2);
        mvc.perform(post("/manager/exams/bulk-status").param("ids", "1,2").param("status", "ARCHIVED"))
                .andExpect(redirectedUrl("/manager/exams"))
                .andExpect(flash().attribute("examSuccess", "Đã cập nhật trạng thái 2 đề thi sang ARCHIVED."));
    }

    @Test
    @DisplayName("UTC_MEC_010 bulk publish mismatch")
    void UTC_MEC_010() throws Exception {
        String message = "Đề thi #1: số câu chưa khớp cấu trúc. Không thể chuyển sang PUBLISHED.";
        when(service.bulkUpdateStatus(List.of(1L), "PUBLISHED", false)).thenThrow(new IllegalArgumentException(message));
        mvc.perform(post("/manager/exams/bulk-status").param("ids", "1").param("status", "PUBLISHED"))
                .andExpect(redirectedUrl("/manager/exams")).andExpect(flash().attribute("examError", message))
                .andExpect(flash().attributeCount(1));
    }

    @Test
    void legacyFilterSelectsPublished() throws Exception {
        mvc.perform(get("/manager/exams").param("status", "ACTIVE"))
                .andExpect(model().attribute("status", "PUBLISHED"));
        verify(service).search("", "", "", "PUBLISHED", 0);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"PUBLISHED", "ACTIVE", "DRAFT"})
    void questionPageKeepsDetailsAndCloneButLocksPublishedContent(String status) throws Exception {
        exam.setStatus(status);
        when(service.sectionProgress(exam)).thenReturn(List.of(
                new com.jeps.modules.exam.dto.SectionProgress("LANGUAGE", "Ngôn ngữ", 1, 1)));
        when(service.getExamQuestions(1L)).thenReturn(List.of(new ExamQuestionRow(10L, "Câu mẫu", "MULTI_CHOICE",
                "N5", "GRAMMAR", "LANGUAGE", 1, "[]", "A", null)));
        var result = mvc.perform(get(QUESTIONS)).andReturn();
        var resolver = new org.thymeleaf.templateresolver.ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setCharacterEncoding("UTF-8");
        var engine = new org.thymeleaf.spring6.SpringTemplateEngine();
        engine.setTemplateResolver(resolver);
        var exchange = org.thymeleaf.web.servlet.JakartaServletWebApplication
                .buildApplication(result.getRequest().getServletContext())
                .buildExchange(result.getRequest(), result.getResponse());
        var context = new org.thymeleaf.context.WebContext(exchange);
        context.setVariables(result.getModelAndView().getModel());
        String html = engine.process("pages/manager/exam/questions", java.util.Set.of("#mainContent"), context);
        assertThat(html).contains("Câu mẫu", "Xem chi tiết câu hỏi", "id=\"batchParaphraseForm\"");
        String[] edits = {"id=\"examImportFile\"", "id=\"selectAll\"", "Gỡ khỏi đề", "id=\"reorderForm\"",
                "Kéo để đổi thứ tự", "Sortable.min.js"};
        if (status.equals("DRAFT")) assertThat(html).contains(edits);
        else assertThat(html).doesNotContain(edits).contains("Đề thi đang PUBLISHED. Hãy chuyển đề về DRAFT để sửa câu hỏi.");
    }

    // ---------- questions page ----------

    @Test
    @DisplayName("UTC_MEC_011 questions page")
    void UTC_MEC_011() throws Exception {
        when(service.getExamQuestions(1L)).thenReturn(List.of(new ExamQuestionRow(10L, "Câu 1", "MCQ", "N5", "GRAMMAR",
                "LANGUAGE", 1, "[]", "A", null)));
        mvc.perform(get(QUESTIONS).param("jlptLevel", "N3").param("skillType", "GRAMMAR").param("page", "1"))
                .andExpect(view().name("pages/manager/exam/questions")).andExpect(model().attribute("examQuestions", hasSize(1)));
        verify(service).findAvailableQuestions(1L, "N5", "GRAMMAR", 1);
    }

    @Test
    @DisplayName("UTC_MEC_012 questions of missing exam")
    void UTC_MEC_012() throws Exception {
        mvc.perform(get("/manager/exams/999/questions")).andExpect(redirectedUrl("/manager/exams"))
                .andExpect(flash().attribute("examError", "Không tìm thấy đề thi."));
    }

    @Test
    @DisplayName("UTC_MEC_013 add questions")
    void UTC_MEC_013() throws Exception {
        mvc.perform(post("/manager/exams/1/questions/add").param("questionIds", "10", "11").param("section", "READING"))
                .andExpect(redirectedUrl(QUESTIONS)).andExpect(flash().attribute("examSuccess", "Đã thêm câu hỏi vào đề thi."));
        ArgumentCaptor<ExamQuestionForm> form = ArgumentCaptor.forClass(ExamQuestionForm.class);
        verify(service).addQuestionsToExam(eq(1L), form.capture());
        assertThat(form.getValue().getQuestionIds()).containsExactly(10L, 11L);
        assertThat(form.getValue().getSection()).isEqualTo("READING");
    }

    @Test
    @DisplayName("UTC_MEC_014 not enough room")
    void UTC_MEC_014() throws Exception {
        doThrow(new IllegalArgumentException("Phần Đọc hiểu chỉ còn 1 chỗ trống.")).when(service).addQuestionsToExam(eq(1L), any());
        mvc.perform(post("/manager/exams/1/questions/add").param("questionIds", "10", "11").param("section", "READING"))
                .andExpect(redirectedUrl(QUESTIONS)).andExpect(flash().attribute("examError", "Phần Đọc hiểu chỉ còn 1 chỗ trống."));
    }

    // ---------- generate ----------

    @Test
    @DisplayName("UTC_MEC_015 preview generate")
    void UTC_MEC_015() throws Exception {
        GeneratePreview preview = preview();
        when(service.previewQuestions(1L)).thenReturn(preview);
        MvcResult r = mvc.perform(post("/manager/exams/1/questions/generate"))
                .andExpect(view().name("pages/manager/exam/generate-preview")).andReturn();
        assertThat(r.getRequest().getSession().getAttribute("generatePreview_1")).isSameAs(preview);
    }

    @Test
    @DisplayName("UTC_MEC_016 bank lacks questions")
    void UTC_MEC_016() throws Exception {
        when(service.previewQuestions(1L)).thenThrow(new IllegalArgumentException("Ngân hàng không đủ câu cho phần Nghe hiểu."));
        MvcResult r = mvc.perform(post("/manager/exams/1/questions/generate")).andExpect(redirectedUrl(QUESTIONS))
                .andExpect(flash().attribute("examError", "Ngân hàng không đủ câu cho phần Nghe hiểu.")).andReturn();
        assertThat(r.getRequest().getSession().getAttribute("generatePreview_1")).isNull();
    }

    private static final String EXPIRED = "Phiên preview đã hết hạn. Hãy bấm lại nút Tự động chọn câu.";

    @Test
    @DisplayName("UTC_MEC_017 regenerate without preview")
    void UTC_MEC_017() throws Exception {
        mvc.perform(post("/manager/exams/1/questions/generate/regenerate").param("section", "READING"))
                .andExpect(redirectedUrl(QUESTIONS)).andExpect(flash().attribute("examError", EXPIRED));
        verify(service, never()).regenerateSection(anyLong(), anyString(), any());
    }

    @Test
    @DisplayName("UTC_MEC_018 regenerate")
    void UTC_MEC_018() throws Exception {
        MockHttpSession session = new MockHttpSession();
        GeneratePreview old = preview();
        GeneratePreview fresh = new GeneratePreview(1L, "N5", Map.of("READING", List.of()));
        session.setAttribute("generatePreview_1", old);
        when(service.regenerateSection(1L, "READING", old)).thenReturn(fresh);
        mvc.perform(post("/manager/exams/1/questions/generate/regenerate").param("section", "READING").session(session))
                .andExpect(view().name("pages/manager/exam/generate-preview")).andExpect(model().attribute("preview", fresh))
                .andExpect(model().attribute("examSuccess", "Đã chọn lại phần Đọc hiểu."));
        assertThat(session.getAttribute("generatePreview_1")).isSameAs(fresh);
    }

    @Test
    @DisplayName("UTC_MEC_019 confirm without preview")
    void UTC_MEC_019() throws Exception {
        mvc.perform(post("/manager/exams/1/questions/generate/confirm")).andExpect(redirectedUrl(QUESTIONS))
                .andExpect(flash().attribute("examError", EXPIRED));
        verify(service, never()).confirmGenerate(anyLong(), any());
    }

    @Test
    @DisplayName("UTC_MEC_020 confirm")
    void UTC_MEC_020() throws Exception {
        MockHttpSession session = new MockHttpSession();
        GeneratePreview p = preview();
        session.setAttribute("generatePreview_1", p);
        when(service.confirmGenerate(1L, p)).thenReturn(4);
        mvc.perform(post("/manager/exams/1/questions/generate/confirm").session(session)).andExpect(redirectedUrl(QUESTIONS))
                .andExpect(flash().attribute("examSuccess", "Đã xác nhận và gắn 4 câu hỏi vào đề thi. Hãy xem lại trước khi đăng đề."));
        assertThat(session.getAttribute("generatePreview_1")).isNull();
    }

    // ---------- reorder / remove ----------

    @Test
    @DisplayName("UTC_MEC_021 reorder stale list")
    void UTC_MEC_021() throws Exception {
        doThrow(new IllegalArgumentException("Danh sách câu hỏi đã thay đổi. Hãy tải lại trang."))
                .when(service).reorderSection(eq(1L), eq("LANGUAGE"), anyList());
        MvcResult r = mvc.perform(post("/manager/exams/1/questions/reorder").param("section", "LANGUAGE").param("questionIds", "10"))
                .andExpect(status().isBadRequest()).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
        assertThat(controller.reorderQuestions(1L, "LANGUAGE", List.of(10L)).getBody())
                .isEqualTo("Danh sách câu hỏi đã thay đổi. Hãy tải lại trang.");
    }

    @Test
    @DisplayName("UTC_MEC_022 remove question")
    void UTC_MEC_022() throws Exception {
        mvc.perform(post("/manager/exams/1/questions/10/remove")).andExpect(redirectedUrl(QUESTIONS))
                .andExpect(flash().attribute("examSuccess", "Đã gỡ câu hỏi khỏi đề thi."));
        verify(service).removeQuestionFromExam(1L, 10L);
    }

    @Test
    @DisplayName("UTC_MEC_023 remove from published")
    void UTC_MEC_023() throws Exception {
        doThrow(new IllegalArgumentException("Không thể gỡ câu hỏi khỏi đề thi đã đăng.")).when(service).removeQuestionFromExam(1L, 10L);
        mvc.perform(post("/manager/exams/1/questions/10/remove")).andExpect(redirectedUrl(QUESTIONS))
                .andExpect(flash().attribute("examError", "Không thể gỡ câu hỏi khỏi đề thi đã đăng."));
    }

    // ---------- import ----------

    @Test
    @DisplayName("UTC_MEC_024 import template")
    void UTC_MEC_024() throws Exception {
        byte[] bytes = {1, 2, 3};
        when(service.importTemplate()).thenReturn(bytes);
        mvc.perform(get("/manager/exams/import/template")).andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"mau-import-de-thi.xlsx\""))
                .andExpect(content().bytes(bytes));
    }

    private static MockMultipartFile xlsx() {
        return new MockMultipartFile("file", "de-thi.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", new byte[]{1});
    }

    @Test
    @DisplayName("UTC_MEC_025 import")
    void UTC_MEC_025() throws Exception {
        when(service.importQuestions(eq(1L), any(org.springframework.web.multipart.MultipartFile.class))).thenReturn(5);
        mvc.perform(multipart("/manager/exams/1/import").file(xlsx())).andExpect(redirectedUrl(QUESTIONS))
                .andExpect(flash().attribute("examSuccess", "Đã import và gắn 5 câu hỏi vào đề thi."));
    }

    @Test
    @DisplayName("UTC_MEC_026 import row errors")
    void UTC_MEC_026() throws Exception {
        List<String> errors = List.of("Dòng 3: thiếu nội dung câu hỏi.", "Dòng 5: đáp án không hợp lệ.");
        when(service.importQuestions(eq(1L), any(org.springframework.web.multipart.MultipartFile.class)))
                .thenThrow(new QuestionImportException(errors));
        mvc.perform(multipart("/manager/exams/1/import").file(xlsx())).andExpect(redirectedUrl(QUESTIONS))
                .andExpect(flash().attribute("examError", "Import thất bại, chưa có dữ liệu nào được lưu. Sửa các lỗi sau rồi thử lại:"))
                .andExpect(flash().attribute("importErrors", errors));
    }

    // ---------- AI paraphrase ----------

    private static AiParaphrasePreview aiPreview() {
        return new AiParaphrasePreview(8L, 101L, "Câu gốc", "N5", "GRAMMAR", "LANGUAGE", List.of(), List.of());
    }

    @Test
    @DisplayName("UTC_MEC_027 ai paraphrase preview")
    void UTC_MEC_027() throws Exception {
        AiParaphrasePreview p = aiPreview();
        when(service.findById(8L)).thenReturn(exam);
        when(service.previewAiParaphrase(8L, 101L, 2)).thenReturn(p);
        MvcResult r = mvc.perform(post("/manager/exams/8/questions/ai-paraphrase").param("sourceQuestionId", "101"))
                .andExpect(view().name("pages/manager/exam/ai-paraphrase-preview")).andReturn();
        assertThat(r.getRequest().getSession().getAttribute("aiParaphrasePreview_8")).isSameAs(p);
        verify(service).previewAiParaphrase(8L, 101L, 2);
    }

    @Test
    @DisplayName("UTC_MEC_028 ai not configured")
    void UTC_MEC_028() throws Exception {
        when(service.previewAiParaphrase(8L, 101L, 2)).thenThrow(new IllegalArgumentException("AI Question Generator chưa được cấu hình."));
        mvc.perform(post("/manager/exams/8/questions/ai-paraphrase").param("sourceQuestionId", "101"))
                .andExpect(redirectedUrl("/manager/exams/8/questions"))
                .andExpect(flash().attribute("examError", "AI Question Generator chưa được cấu hình."));
    }

    @Test
    @DisplayName("UTC_MEC_029 ai confirm")
    void UTC_MEC_029() throws Exception {
        MockHttpSession session = new MockHttpSession();
        AiParaphrasePreview p = aiPreview();
        session.setAttribute("aiParaphrasePreview_8", p);
        when(service.confirmAiParaphrase(8L, p, List.of(0, 1), false)).thenReturn(2);
        mvc.perform(post("/manager/exams/8/questions/ai-paraphrase/confirm").param("selectedIndices", "0", "1").session(session))
                .andExpect(redirectedUrl("/manager/exams/8/questions")).andExpect(flash().attribute("examSuccess",
                        "Đã lưu 2 câu hỏi mới từ AI Paraphrase vào đề thi."));
        assertThat(session.getAttribute("aiParaphrasePreview_8")).isNull();
    }

    @Test
    @DisplayName("UTC_MEC_030 ai confirm expired")
    void UTC_MEC_030() throws Exception {
        mvc.perform(post("/manager/exams/8/questions/ai-paraphrase/confirm")).andExpect(redirectedUrl("/manager/exams/8/questions"))
                .andExpect(flash().attribute("examError", "Phiên xem trước AI Paraphrase đã hết hạn. Hãy thử lại."));
    }

    @Test
    @DisplayName("UTC_MEC_031 batch preview")
    void UTC_MEC_031() throws Exception {
        AiParaphraseBatchPreview p = new AiParaphraseBatchPreview(8L, "Đề 8", "Đề 8 (AI)", true, List.of());
        when(service.findById(8L)).thenReturn(exam);
        when(service.previewBatchAiParaphrase(8L, List.of(101L, 102L), null, true)).thenReturn(p);
        MvcResult r = mvc.perform(post("/manager/exams/8/questions/ai-paraphrase/batch").param("sourceQuestionIds", "101", "102")
                        .param("cloneToNewExam", "true")).andExpect(view().name("pages/manager/exam/ai-paraphrase-batch-preview"))
                .andReturn();
        assertThat(r.getRequest().getSession().getAttribute("aiParaphraseBatchPreview_8")).isSameAs(p);
    }

    @Test
    @DisplayName("UTC_MEC_032 batch without sources")
    void UTC_MEC_032() throws Exception {
        when(service.previewBatchAiParaphrase(eq(8L), any(), any(), anyBoolean()))
                .thenThrow(new IllegalArgumentException("Hãy chọn ít nhất 1 câu trắc nghiệm trong đề để Paraphrase."));
        mvc.perform(post("/manager/exams/8/questions/ai-paraphrase/batch")).andExpect(redirectedUrl("/manager/exams/8/questions"))
                .andExpect(flash().attribute("examError", "Hãy chọn ít nhất 1 câu trắc nghiệm trong đề để Paraphrase."));
    }

    // ---------- preview controller ----------

    private static QuestionDto q(long id, String section, String passage) {
        return QuestionDto.builder().id(id).section(section).content("Câu " + id).passageContent(passage).build();
    }

    @SuppressWarnings("unchecked")
    private static List<PreviewSection> sections(MvcResult r) {
        return (List<PreviewSection>) r.getModelAndView().getModel().get("sections");
    }

    @Test
    @DisplayName("UTC_MEC_033 exam preview")
    void UTC_MEC_033() throws Exception {
        Exam published = new Exam(8L, "Đề 8", "JLPT_MOCK", "N5", 105, 3, 80, "PUBLISHED", null);
        when(service.findById(8L)).thenReturn(published);
        when(reader.findQuestionsForEvaluation(8L)).thenReturn(List.of(q(1, "LANGUAGE", null), q(2, "LANGUAGE", null), q(3, "READING", null)));
        MvcResult r = mvc.perform(get("/manager/exams/8/preview")).andExpect(view().name("pages/manager/exam/preview :: preview"))
                .andExpect(model().attribute("statusLabel", "PUBLISHED")).andExpect(model().attribute("published", true))
                .andExpect(model().attribute("questionCount", 3)).andReturn();
        List<PreviewSection> sections = sections(r);
        assertThat(sections).hasSize(2);
        assertThat(sections.stream().flatMap(s -> s.questions().stream()).map(PreviewQuestion::number)).containsExactly(1, 2, 3);
    }

    @Test
    @DisplayName("UTC_MEC_034 preview missing exam")
    void UTC_MEC_034() throws Exception {
        mvc.perform(get("/manager/exams/999/preview")).andExpect(status().isNotFound());
        verify(questions, never()).findAllById(any());
    }
}
