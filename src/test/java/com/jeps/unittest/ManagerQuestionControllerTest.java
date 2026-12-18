package com.jeps.unittest;

import com.jeps.modules.question.controller.ManagerQuestionController;
import com.jeps.modules.question.controller.QuestionAudioController;
import com.jeps.modules.question.dto.ManagerQuestionForm;
import com.jeps.modules.question.dto.QuestionImportException;
import com.jeps.modules.question.dto.QuestionUsageStats;
import com.jeps.modules.question.entity.Question;
import com.jeps.modules.question.entity.QuestionAudioFile;
import com.jeps.modules.question.repository.QuestionAudioFileRepository;
import com.jeps.modules.question.service.ManagerQuestionService;
import com.jeps.modules.question.service.ManagerQuestionService.BulkUpdateResult;
import com.jeps.modules.question.service.ManagerQuestionService.ManagerQuestionOptions;
import com.jeps.modules.question.service.QuestionAudioStorageService;
import com.jeps.modules.question.service.QuestionImportService;
import com.jeps.modules.question.service.QuestionImportService.ImportedRow;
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
import org.springframework.data.domain.PageImpl;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/** Report 5.1 – sheet ManagerQuestionController (includes QuestionAudioController). */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ManagerQuestionControllerTest {

    private static final String FORM = "pages/manager/question/form";
    private static final String LIST = "/manager/questions";

    @Mock ManagerQuestionService service;
    @Mock QuestionImportService importer;
    @Mock QuestionAudioStorageService audio;
    @Mock com.jeps.modules.question.service.QuestionAudioDatabaseService audioDatabaseService;
    @Mock com.jeps.modules.question.service.QuestionAudioGeneratorService audioGeneratorService;
    @Mock QuestionAudioFileRepository audioFiles;
    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = Mvc.of(new ManagerQuestionController(service, importer, audio, audioDatabaseService, audioGeneratorService),
                new QuestionAudioController(audioFiles));
        when(service.options()).thenReturn(new ManagerQuestionOptions(List.of("MULTI_CHOICE", "PASSAGE"),
                List.of("N5"), List.of("VOCABULARY"), List.of("DRAFT", "ACTIVE", "ARCHIVED")));
        when(service.search(any(), any(), any(), any(), any(), anyInt())).thenReturn(new PageImpl<>(List.of()));
        when(service.findById(anyLong())).thenThrow(new IllegalArgumentException("Không tìm thấy câu hỏi."));
        when(audioFiles.findById(anyString())).thenReturn(Optional.empty());
    }

    private Question stored(long id, String type) {
        Question q = Question.builder().questionType(type).content("Câu hỏi").options("[]").answerKey("[\"A\"]")
                .explanation("Giải thích").build();
        q.setId(id);
        org.mockito.Mockito.doReturn(q).when(service).findById(id);
        return q;
    }

    @Test
    @DisplayName("UTC_MQC_001 empty list")
    void UTC_MQC_001() throws Exception {
        mvc.perform(get(LIST)).andExpect(status().isOk()).andExpect(view().name("pages/manager/question/list"))
                .andExpect(model().attributeExists("questions", "options", "questionCount"));
    }

    @Test
    @DisplayName("UTC_MQC_002 all ids")
    void UTC_MQC_002() throws Exception {
        when(service.searchAllIds("kanji", "", "N5", "", "DRAFT")).thenReturn(List.of(3L, 4L));
        mvc.perform(get("/manager/questions/all-ids").param("search", "kanji").param("jlptLevel", "N5").param("status", "DRAFT"))
                .andExpect(status().isOk()).andExpect(content().json("[3,4]"));
    }

    @Test
    @DisplayName("UTC_MQC_003 create page")
    void UTC_MQC_003() throws Exception {
        mvc.perform(get("/manager/questions/new")).andExpect(view().name(FORM))
                .andExpect(model().attributeExists("questionForm", "options"))
                .andExpect(model().attribute("isEdit", false));
    }

    @Test
    @DisplayName("UTC_MQC_004 create child of missing parent")
    void UTC_MQC_004() throws Exception {
        mvc.perform(get("/manager/questions/new").param("parentId", "999"))
                .andExpect(redirectedUrl(LIST)).andExpect(flash().attribute("questionError", "Không tìm thấy câu hỏi."));
    }

    @Test
    @DisplayName("UTC_MQC_005 edit page")
    void UTC_MQC_005() throws Exception {
        Question q = stored(1, "MULTI_CHOICE");
        when(service.toForm(q)).thenReturn(new ManagerQuestionForm());
        QuestionUsageStats stats = new QuestionUsageStats(2, 3, 1, 1);
        when(service.getUsageStats(1L)).thenReturn(stats);
        mvc.perform(get("/manager/questions/1/edit")).andExpect(view().name(FORM))
                .andExpect(model().attributeExists("questionForm"))
                .andExpect(model().attribute("isEdit", true))
                .andExpect(model().attribute("usageStats", stats));
    }

    @Test
    @DisplayName("UTC_MQC_006 edit missing question")
    void UTC_MQC_006() throws Exception {
        mvc.perform(get("/manager/questions/999/edit"))
                .andExpect(redirectedUrl(LIST)).andExpect(flash().attribute("questionError", "Không tìm thấy câu hỏi."));
    }

    @Test
    @DisplayName("UTC_MQC_007 create")
    void UTC_MQC_007() throws Exception {
        mvc.perform(post(LIST).param("questionType", "MULTI_CHOICE").param("content", "Câu hỏi mới")
                        .param("optionA", "A").param("optionB", "B").param("status", "DRAFT"))
                .andExpect(redirectedUrl(LIST)).andExpect(flash().attribute("questionSuccess", "Đã thêm câu hỏi."));
        ArgumentCaptor<ManagerQuestionForm> form = ArgumentCaptor.forClass(ManagerQuestionForm.class);
        verify(service).create(form.capture());
        assertThat(form.getValue().getContent()).isEqualTo("Câu hỏi mới");
    }

    @Test
    @DisplayName("UTC_MQC_008 create with blank type")
    void UTC_MQC_008() throws Exception {
        mvc.perform(post(LIST).param("questionType", "").param("content", ""))
                .andExpect(status().isOk()).andExpect(view().name(FORM))
                .andExpect(model().attributeHasFieldErrors("questionForm", "questionType"))
                .andExpect(model().attribute("isEdit", false));
        verify(service, never()).create(any());
    }

    @Test
    @DisplayName("UTC_MQC_009 update")
    void UTC_MQC_009() throws Exception {
        mvc.perform(post("/manager/questions/1").param("questionType", "MULTI_CHOICE").param("content", "Cập nhật").param("status", "ACTIVE"))
                .andExpect(redirectedUrl(LIST)).andExpect(flash().attribute("questionSuccess", "Đã cập nhật câu hỏi."));
        ArgumentCaptor<ManagerQuestionForm> form = ArgumentCaptor.forClass(ManagerQuestionForm.class);
        verify(service).update(eq(1L), form.capture());
        assertThat(form.getValue().getId()).isEqualTo(1L);
    }

    @Test
    @DisplayName("UTC_MQC_010 update with blank type")
    void UTC_MQC_010() throws Exception {
        mvc.perform(post("/manager/questions/1").param("questionType", "").param("content", ""))
                .andExpect(view().name(FORM))
                .andExpect(model().attributeHasFieldErrors("questionForm", "questionType"))
                .andExpect(model().attribute("isEdit", true));
        verify(service, never()).update(anyLong(), any());
    }

    @Test
    @DisplayName("UTC_MQC_011 bulk ACTIVE")
    void UTC_MQC_011() throws Exception {
        when(service.bulkUpdateStatus(List.of(1L, 2L), "ACTIVE")).thenReturn(new BulkUpdateResult(2, 0));
        mvc.perform(post("/manager/questions/bulk-status").param("ids", "1", "2").param("status", "ACTIVE"))
                .andExpect(redirectedUrl(LIST))
                .andExpect(flash().attribute("questionSuccess", "Đã cập nhật trạng thái 2 câu hỏi sang ACTIVE."));
    }

    @Test
    @DisplayName("UTC_MQC_012 bulk ARCHIVED blocked; external returnTo ignored")
    void UTC_MQC_012() throws Exception {
        String msg = "Câu hỏi #1 đang được sử dụng trong đề thi/quiz đang hoạt động. Không thể chuyển sang ARCHIVED.";
        when(service.bulkUpdateStatus(List.of(1L), "ARCHIVED")).thenThrow(new IllegalArgumentException(msg));
        mvc.perform(post("/manager/questions/bulk-status").param("ids", "1").param("status", "ARCHIVED")
                        .param("returnTo", "https://example.com/manager/"))
                .andExpect(redirectedUrl(LIST)).andExpect(flash().attribute("questionError", msg));
    }

    @Test
    @DisplayName("UTC_MQC_013 delete")
    void UTC_MQC_013() throws Exception {
        mvc.perform(post("/manager/questions/1/delete"))
                .andExpect(redirectedUrl(LIST)).andExpect(flash().attribute("questionSuccess", "Đã xóa câu hỏi."));
        verify(service).delete(1L);
    }

    @Test
    @DisplayName("UTC_MQC_014 delete used question")
    void UTC_MQC_014() throws Exception {
        doThrow(new IllegalArgumentException("Câu hỏi đang được sử dụng.")).when(service).delete(1L);
        mvc.perform(post("/manager/questions/1/delete"))
                .andExpect(redirectedUrl(LIST)).andExpect(flash().attribute("questionError", "Câu hỏi đang được sử dụng."));
    }

    @Test
    @DisplayName("UTC_MQC_015 import template")
    void UTC_MQC_015() throws Exception {
        when(importer.buildTemplate(false)).thenReturn(new byte[]{1, 2, 3});
        mvc.perform(get("/manager/questions/import/template")).andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"mau-import-cau-hoi.xlsx\""))
                .andExpect(content().bytes(new byte[]{1, 2, 3}));
    }

    private static MockMultipartFile xlsx() {
        return new MockMultipartFile("file", "q.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", new byte[]{1});
    }

    @Test
    @DisplayName("UTC_MQC_016 import file")
    void UTC_MQC_016() throws Exception {
        when(importer.importFile(any(), isNull())).thenReturn(List.of(new ImportedRow(2, new Question(), Map.of())));
        mvc.perform(multipart("/manager/questions/import").file(xlsx()))
                .andExpect(redirectedUrl(LIST))
                .andExpect(flash().attribute("questionSuccess", "Đã import 1 câu hỏi vào ngân hàng."));
    }

    @Test
    @DisplayName("UTC_MQC_017 import errors")
    void UTC_MQC_017() throws Exception {
        when(importer.importFile(any(), isNull())).thenThrow(new QuestionImportException(List.of("Dòng 2: thiếu content")));
        mvc.perform(multipart("/manager/questions/import").file(xlsx()))
                .andExpect(redirectedUrl(LIST))
                .andExpect(flash().attribute("questionError", "Import thất bại, chưa có câu hỏi nào được lưu. Sửa các lỗi sau rồi thử lại:"))
                .andExpect(flash().attribute("importErrors", List.of("Dòng 2: thiếu content")));
    }

    @Test
    @DisplayName("UTC_MQC_018 stored audio")
    void UTC_MQC_018() throws Exception {
        String id = "1f0e2d3c-4b5a-6978-8a9b-0c1d2e3f4a5b";
        when(audioFiles.findById(id)).thenReturn(Optional.of(new QuestionAudioFile(id, "audio/mpeg", new byte[2048])));
        mvc.perform(get("/audio/questions/" + id)).andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "audio/mpeg"))
                .andExpect(header().string(HttpHeaders.CONTENT_LENGTH, "2048"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "max-age=604800"));
    }

    @Test
    @DisplayName("UTC_MQC_019 missing audio")
    void UTC_MQC_019() throws Exception {
        mvc.perform(get("/audio/questions/" + UUID.randomUUID())).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("UTC_MQC_020 detail JSON")
    void UTC_MQC_020() throws Exception {
        stored(5, "MULTI_CHOICE");
        mvc.perform(get("/manager/questions/5/detail")).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(5))
                .andExpect(jsonPath("$.content").value("Câu hỏi"))
                .andExpect(jsonPath("$.questionType").value("MULTI_CHOICE"))
                .andExpect(jsonPath("$.answerKey").value("[\"A\"]"))
                .andExpect(jsonPath("$.explanation").value("Giải thích"))
                .andExpect(jsonPath("$.children", hasSize(0)));
        verify(service, never()).findChildren(anyLong());
    }

    @Test
    @DisplayName("UTC_MQC_021 detail of missing question")
    void UTC_MQC_021() throws Exception {
        mvc.perform(get("/manager/questions/999/detail")).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("UTC_MQC_022 question counter")
    void UTC_MQC_022() throws Exception {
        when(service.count()).thenReturn(125L);
        mvc.perform(get(LIST)).andExpect(view().name("pages/manager/question/list"))
                .andExpect(model().attribute("questionCount", 125L));
    }
}
