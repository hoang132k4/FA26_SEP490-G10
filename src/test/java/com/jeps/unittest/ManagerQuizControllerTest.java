package com.jeps.unittest;

import com.jeps.modules.question.entity.Question;
import com.jeps.modules.question.repository.QuestionRepository;
import com.jeps.modules.quiz.controller.ManagerQuizController;
import com.jeps.modules.quiz.dto.ManagerQuizForm;
import com.jeps.modules.quiz.dto.QuizGenerateForm;
import com.jeps.modules.quiz.dto.QuizOption;
import com.jeps.modules.quiz.dto.QuizQuestionForm;
import com.jeps.modules.quiz.dto.QuizQuestionRow;
import com.jeps.modules.quiz.service.ManagerQuizService;
import com.jeps.modules.quiz.service.ManagerQuizService.QuizQuestionOptions;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/** Report 5.1 – sheet ManagerQuizController. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ManagerQuizControllerTest {

    private static final String FORM = "pages/manager/quiz/form";
    private static final String QUESTIONS = "/manager/quizzes/1/questions";

    @Mock ManagerQuizService service;
    @Mock QuestionRepository questions;
    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = Mvc.of(new ManagerQuizController(service, questions));
        QuizOption quiz = new QuizOption(1, 100L, "Bài 1", "Quiz 1", 1, 60, "DRAFT", 1);
        when(service.findById(anyLong())).thenThrow(new IllegalArgumentException("Không tìm thấy quiz."));
        doThrow(new IllegalArgumentException("Không tìm thấy quiz.")).when(service).findById(999L);
        org.mockito.Mockito.doReturn(quiz).when(service).findById(1L);
        org.mockito.Mockito.doReturn(new QuizOption(5, 100L, "Bài 1", "Quiz 5", 1, 60, "DRAFT", 1)).when(service).findById(5L);
        when(service.search(any(), any(), any(), any(), anyInt())).thenReturn(new PageImpl<>(List.of(quiz)));
        when(service.levelSections()).thenReturn(Map.of("N5", List.of("Chương 1")));
        when(service.lessonGroups()).thenReturn(Map.of());
        when(service.statuses()).thenReturn(List.of("DRAFT", "PUBLISHED"));
        when(service.questionFilterOptions()).thenReturn(new QuizQuestionOptions(List.of("N5"), List.of("VOCABULARY")));
        when(service.findAvailableQuestions(anyLong(), anyString(), anyString(), anyInt())).thenReturn(new PageImpl<>(List.of()));
        when(service.toForm(any())).thenAnswer(i -> {
            ManagerQuizForm f = new ManagerQuizForm();
            f.setId(i.<QuizOption>getArgument(0).id());
            return f;
        });
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder quizForm(
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder b, String title) {
        return b.param("lessonId", "100").param("title", title).param("passingScore", "60").param("status", "DRAFT");
    }

    @Test
    @DisplayName("UTC_MZC_001 list")
    void UTC_MZC_001() throws Exception {
        mvc.perform(get("/manager/quizzes")).andExpect(status().isOk()).andExpect(view().name("pages/manager/quiz/list"))
                .andExpect(model().attributeExists("quizzes", "levelSections", "statuses", "quizCount"));
    }

    @Test
    @DisplayName("UTC_MZC_002 create page")
    void UTC_MZC_002() throws Exception {
        mvc.perform(get("/manager/quizzes/new")).andExpect(view().name(FORM))
                .andExpect(model().attributeExists("quizForm", "lessonGroups"))
                .andExpect(model().attribute("isEdit", false));
    }

    @Test
    @DisplayName("UTC_MZC_003 edit page")
    void UTC_MZC_003() throws Exception {
        when(service.countQuizQuestions(1L)).thenReturn(3L);
        mvc.perform(get("/manager/quizzes/1/edit")).andExpect(view().name(FORM))
                .andExpect(model().attributeExists("quizForm"))
                .andExpect(model().attribute("isEdit", true))
                .andExpect(model().attribute("linkedCount", 3L));
    }

    @Test
    @DisplayName("UTC_MZC_004 edit missing quiz")
    void UTC_MZC_004() throws Exception {
        mvc.perform(get("/manager/quizzes/999/edit")).andExpect(redirectedUrl("/manager/quizzes"))
                .andExpect(flash().attribute("quizError", "Không tìm thấy quiz."));
    }

    @Test
    @DisplayName("UTC_MZC_005 create")
    void UTC_MZC_005() throws Exception {
        mvc.perform(quizForm(post("/manager/quizzes"), "New Quiz")).andExpect(redirectedUrl("/manager/quizzes"))
                .andExpect(flash().attribute("quizSuccess", "Đã tạo quiz."));
        ArgumentCaptor<ManagerQuizForm> form = ArgumentCaptor.forClass(ManagerQuizForm.class);
        verify(service).create(form.capture());
        assertThat(form.getValue().getTitle()).isEqualTo("New Quiz");
        assertThat(form.getValue().getLessonId()).isEqualTo(100L);
    }

    @Test
    @DisplayName("UTC_MZC_006 create blank title")
    void UTC_MZC_006() throws Exception {
        mvc.perform(quizForm(post("/manager/quizzes"), "")).andExpect(status().isOk()).andExpect(view().name(FORM))
                .andExpect(model().attributeHasFieldErrors("quizForm", "title"))
                .andExpect(model().attribute("isEdit", false));
        verify(service, never()).create(any());
    }

    @Test
    @DisplayName("UTC_MZC_007 update")
    void UTC_MZC_007() throws Exception {
        mvc.perform(quizForm(post("/manager/quizzes/1"), "Updated")).andExpect(redirectedUrl("/manager/quizzes"))
                .andExpect(flash().attribute("quizSuccess", "Đã cập nhật quiz."));
        verify(service).update(eq(1L), any(ManagerQuizForm.class));
    }

    @Test
    @DisplayName("UTC_MZC_008 update blank title")
    void UTC_MZC_008() throws Exception {
        mvc.perform(quizForm(post("/manager/quizzes/1"), "")).andExpect(view().name(FORM))
                .andExpect(model().attributeHasFieldErrors("quizForm", "title"))
                .andExpect(model().attribute("isEdit", true));
        verify(service, never()).update(anyLong(), any());
    }

    @Test
    @DisplayName("UTC_MZC_009 bulk publish")
    void UTC_MZC_009() throws Exception {
        when(service.bulkUpdateStatus(List.of(1L, 2L), "PUBLISHED")).thenReturn(2);
        mvc.perform(post("/manager/quizzes/bulk-status").param("ids", "1", "2").param("status", "PUBLISHED"))
                .andExpect(redirectedUrl("/manager/quizzes"))
                .andExpect(flash().attribute("quizSuccess", "Đã cập nhật trạng thái 2 quiz sang PUBLISHED."));
    }

    @Test
    @DisplayName("UTC_MZC_010 bulk publish without questions")
    void UTC_MZC_010() throws Exception {
        when(service.bulkUpdateStatus(List.of(1L), "PUBLISHED"))
                .thenThrow(new IllegalArgumentException("Quiz #1 chưa có câu hỏi. Không thể chuyển sang PUBLISHED."));
        mvc.perform(post("/manager/quizzes/bulk-status").param("ids", "1").param("status", "PUBLISHED"))
                .andExpect(redirectedUrl("/manager/quizzes"))
                .andExpect(flash().attribute("quizError", "Quiz #1 chưa có câu hỏi. Không thể chuyển sang PUBLISHED."));
    }

    @Test
    @DisplayName("UTC_MZC_011 questions page")
    void UTC_MZC_011() throws Exception {
        QuizQuestionRow row = new QuizQuestionRow(10, "Q1", "MULTI_CHOICE", "N5", "VOCABULARY", null, null, null, null);
        when(service.getQuizQuestions(1L)).thenReturn(List.of(row));
        mvc.perform(get("/manager/quizzes/1/questions")).andExpect(view().name("pages/manager/quiz/questions"))
                .andExpect(model().attributeExists("quiz", "availableQuestions", "addForm", "jlptLevels", "skillTypes"))
                .andExpect(model().attribute("quizQuestions", List.of(row)));
    }

    @Test
    @DisplayName("UTC_MZC_012 questions of missing quiz")
    void UTC_MZC_012() throws Exception {
        mvc.perform(get("/manager/quizzes/999/questions")).andExpect(redirectedUrl("/manager/quizzes"))
                .andExpect(flash().attribute("quizError", "Không tìm thấy quiz."));
    }

    @Test
    @DisplayName("UTC_MZC_013 add questions")
    void UTC_MZC_013() throws Exception {
        mvc.perform(post("/manager/quizzes/1/questions/add").param("questionIds", "10", "11"))
                .andExpect(redirectedUrl(QUESTIONS)).andExpect(flash().attribute("quizSuccess", "Đã thêm câu hỏi vào quiz."));
        ArgumentCaptor<QuizQuestionForm> form = ArgumentCaptor.forClass(QuizQuestionForm.class);
        verify(service).addQuestionsToQuiz(eq(1L), form.capture());
        assertThat(form.getValue().getQuestionIds()).containsExactly(10L, 11L);
    }

    @Test
    @DisplayName("UTC_MZC_014 add missing question")
    void UTC_MZC_014() throws Exception {
        doThrow(new IllegalArgumentException("Câu hỏi không tồn tại.")).when(service).addQuestionsToQuiz(eq(1L), any());
        mvc.perform(post("/manager/quizzes/1/questions/add").param("questionIds", "999"))
                .andExpect(redirectedUrl(QUESTIONS)).andExpect(flash().attribute("quizError", "Câu hỏi không tồn tại."));
    }

    @Test
    @DisplayName("UTC_MZC_015 generate")
    void UTC_MZC_015() throws Exception {
        when(service.generateQuestions(eq(1L), any(QuizGenerateForm.class))).thenReturn(5);
        mvc.perform(post("/manager/quizzes/1/questions/generate").param("jlptLevel", "N4")
                        .param("counts[VOCABULARY]", "3").param("counts[GRAMMAR]", "2"))
                .andExpect(redirectedUrl(QUESTIONS))
                .andExpect(flash().attribute("quizSuccess", "Đã tự động chọn 5 câu hỏi từ ngân hàng câu hỏi."));
        ArgumentCaptor<QuizGenerateForm> form = ArgumentCaptor.forClass(QuizGenerateForm.class);
        verify(service).generateQuestions(eq(1L), form.capture());
        assertThat(form.getValue().getCounts()).containsEntry("VOCABULARY", 3).containsEntry("GRAMMAR", 2);
    }

    @Test
    @DisplayName("UTC_MZC_016 generate not enough questions")
    void UTC_MZC_016() throws Exception {
        when(service.generateQuestions(eq(1L), any())).thenThrow(new IllegalArgumentException("Không đủ câu hỏi."));
        mvc.perform(post("/manager/quizzes/1/questions/generate").param("jlptLevel", "N4"))
                .andExpect(redirectedUrl(QUESTIONS)).andExpect(flash().attribute("quizError", "Không đủ câu hỏi."));
    }

    @Test
    @DisplayName("UTC_MZC_017 remove question")
    void UTC_MZC_017() throws Exception {
        mvc.perform(post("/manager/quizzes/1/questions/10/remove"))
                .andExpect(redirectedUrl(QUESTIONS)).andExpect(flash().attribute("quizSuccess", "Đã gỡ câu hỏi khỏi quiz."));
        verify(service).removeQuestionFromQuiz(1L, 10L);
    }

    @Test
    @DisplayName("UTC_MZC_018 remove refused")
    void UTC_MZC_018() throws Exception {
        doThrow(new IllegalArgumentException("Không thể gỡ.")).when(service).removeQuestionFromQuiz(1L, 10L);
        mvc.perform(post("/manager/quizzes/1/questions/10/remove"))
                .andExpect(redirectedUrl(QUESTIONS)).andExpect(flash().attribute("quizError", "Không thể gỡ."));
    }

    @Test
    @DisplayName("UTC_MZC_019 passage data of child question")
    @SuppressWarnings("unchecked")
    void UTC_MZC_019() throws Exception {
        when(service.getQuizQuestions(5L)).thenReturn(List.of(
                new QuizQuestionRow(11, "Child", "MULTI_CHOICE", "N5", "READING", "[]", "[\"A\"]", 10L, null)));
        Question passage = Question.builder().content("Đoạn văn").questionType("PASSAGE").options("[]").answerKey("[]").build();
        passage.setId(10L);
        when(questions.findAllById(any())).thenReturn(List.of(passage));
        MvcResult r = mvc.perform(get("/manager/quizzes/5/questions")).andExpect(view().name("pages/manager/quiz/questions")).andReturn();
        Map<Long, Map<String, String>> parentData = (Map<Long, Map<String, String>>) r.getModelAndView().getModel().get("parentData");
        assertThat(parentData).containsKey(10L);
        assertThat(parentData.get(10L)).containsEntry("content", "Đoạn văn").containsEntry("options", "[]").containsEntry("answerKey", "[]");
    }
}
