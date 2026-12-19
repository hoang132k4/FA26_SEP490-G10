package com.jeps.unittest;

import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.manager.flashcards.controller.ManagerFlashcardController;
import com.jeps.modules.manager.flashcards.dto.ManagerFlashcardForm;
import com.jeps.modules.manager.flashcards.dto.ManagerFlashcardSetForm;
import com.jeps.modules.manager.flashcards.model.ManagerFlashcard;
import com.jeps.modules.manager.flashcards.model.ManagerFlashcardDeck;
import com.jeps.modules.manager.flashcards.service.ManagerFlashcardService;
import com.jeps.modules.user.repository.UserRepository;
import com.jeps.unittest.support.Fx;
import com.jeps.unittest.support.Mvc;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.validation.BindingResult;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/** Report 5.1 – sheet ManagerFlashcardController. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ManagerFlashcardControllerTest {

    private static final String LIST_VIEW = "pages/manager/flashcard/manager-flashcards";
    private static final String CREATE_VIEW = "pages/manager/flashcard/manager-flashcard-create";

    @Mock ManagerFlashcardService service;
    @Mock UserRepository users;
    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = Mvc.of(new ManagerFlashcardController(service, users));
        when(users.findByEmailIgnoreCase(anyString())).thenReturn(Optional.empty());
        when(users.findByUsername(anyString())).thenReturn(Optional.empty());
        when(users.findByEmailIgnoreCase("manager@jeps.vn")).thenReturn(Optional.of(Fx.user(21, "manager@jeps.vn")));
        when(users.findByUsername("manager01")).thenReturn(Optional.of(Fx.user(22, "manager01")));
        when(service.findFlashcardDecks()).thenReturn(List.of());
        when(service.findLessons()).thenReturn(List.of());
        when(service.findFlashcard(anyLong())).thenReturn(Optional.empty());
        when(service.findFlashcardSet(anyLong())).thenReturn(List.of());
        when(service.createFlashcardSet(any(), anyLong())).thenAnswer(i -> List.of(new ManagerFlashcard(), new ManagerFlashcard(),
                new ManagerFlashcard()));
    }

    private static ManagerFlashcard card(long id, String vocab) {
        ManagerFlashcard c = new ManagerFlashcard();
        c.setFlashcardId(id);
        c.setLessonId(5L);
        c.setVocabulary(vocab);
        c.setMeaning("nghĩa " + id);
        c.setCustomDeckName("Deck");
        c.setCreatorId(21L);
        c.setCreatorRole("MANAGER");
        c.setJlptLevel("N5");
        c.setCustom(true);
        return c;
    }

    private static MockHttpServletRequestBuilder validSet(MockHttpServletRequestBuilder b, int cards) {
        return validSet(b, " Deck N5 ", cards);
    }

    private static MockHttpServletRequestBuilder validSet(MockHttpServletRequestBuilder b, String deck, int cards) {
        b.param("deckName", deck).param("lessonId", "5").param("jlptLevel", "N5");
        for (int i = 0; i < cards; i++) {
            b.param("cards[" + i + "].vocabulary", "語" + i).param("cards[" + i + "].meaning", "nghĩa " + i);
        }
        return b;
    }

    private static MockHttpServletRequestBuilder validCard(MockHttpServletRequestBuilder b) {
        return b.param("lessonId", "5").param("vocabulary", "水").param("meaning", "nước");
    }

    private static String globalError(MvcResult r, String form) {
        BindingResult br = (BindingResult) r.getModelAndView().getModel().get(BindingResult.MODEL_KEY_PREFIX + form);
        return br.getGlobalError().getDefaultMessage();
    }

    // ---------- list ----------

    @Test
    @DisplayName("UTC_MFC_001 list")
    void UTC_MFC_001() throws Exception {
        when(service.findFlashcardDecks()).thenReturn(List.of(new ManagerFlashcardDeck(1L, 5L, "Deck", "N5", 21L, true, 2, "MANAGER", "Minh")));
        Lesson l5 = Fx.lesson(5, " Bài 1 ");
        Lesson l6 = Fx.lesson(6, null);
        when(service.findLessons()).thenReturn(List.of(l5, l6));
        mvc.perform(get("/manager/flashcards")).andExpect(view().name(LIST_VIEW))
                .andExpect(model().attribute("flashcardCount", 2)).andExpect(model().attribute("flashcardListAvailable", true))
                .andExpect(model().attribute("lessonsAvailable", true))
                .andExpect(model().attribute("lessonTitles", Map.of(5L, "Bài 1", 6L, "Bài học #6")));
    }

    @Test
    @DisplayName("UTC_MFC_002 flashcards table unavailable")
    void UTC_MFC_002() throws Exception {
        when(service.findFlashcardDecks()).thenThrow(new DataAccessResourceFailureException("db"));
        MvcResult r = mvc.perform(get("/manager/flashcards")).andExpect(view().name(LIST_VIEW))
                .andExpect(model().attribute("flashcardSets", hasSize(0))).andExpect(model().attribute("flashcardListAvailable", false))
                .andExpect(model().attribute("flashcardError", org.hamcrest.Matchers.containsString("Không đọc được bảng flashcards")))
                .andReturn();
        assertThat(r.getModelAndView().getModel().get("flashcardCount")).isNull();
    }

    @Test
    @DisplayName("UTC_MFC_003 new set form")
    void UTC_MFC_003() throws Exception {
        MvcResult r = mvc.perform(get("/manager/flashcards/new")).andExpect(view().name(CREATE_VIEW))
                .andExpect(model().attribute("editMode", false)).andReturn();
        ManagerFlashcardSetForm form = (ManagerFlashcardSetForm) r.getModelAndView().getModel().get("flashcardSetForm");
        assertThat(form.getCards()).hasSize(1);
        assertThat(form.getCards().get(0).getVocabulary()).isNull();
    }

    // ---------- create ----------

    @Test
    @DisplayName("UTC_MFC_004 create by email principal")
    void UTC_MFC_004() throws Exception {
        mvc.perform(validSet(post("/manager/flashcards/sets"), 3).principal(Fx.principal("manager@jeps.vn")))
                .andExpect(redirectedUrl("/manager/flashcards"))
                .andExpect(flash().attribute("flashcardSuccess", "Đã tạo bộ thẻ “Deck N5” gồm 3 flashcard."));
        verify(service).createFlashcardSet(any(), eq(21L));
    }

    @Test
    @DisplayName("UTC_MFC_005 no current user")
    void UTC_MFC_005() throws Exception {
        MvcResult r = mvc.perform(validSet(post("/manager/flashcards/sets"), 1)).andExpect(view().name(CREATE_VIEW)).andReturn();
        assertThat(globalError(r, "flashcardSetForm")).isEqualTo("Không xác định được tài khoản quản lý hiện tại.");
        verify(service, never()).createFlashcardSet(any(), anyLong());
    }

    // ---------- edit single flashcard ----------

    @Test
    @DisplayName("UTC_MFC_006 edit form")
    void UTC_MFC_006() throws Exception {
        ManagerFlashcard c = card(7, "水");
        c.setReading("みず");
        when(service.findFlashcard(7L)).thenReturn(Optional.of(c));
        MvcResult r = mvc.perform(get("/manager/flashcards/7/edit")).andExpect(view().name(LIST_VIEW)).andReturn();
        ManagerFlashcardForm f = (ManagerFlashcardForm) r.getModelAndView().getModel().get("flashcardForm");
        assertThat(f.getFlashcardId()).isEqualTo(7L);
        assertThat(f.getVocabulary()).isEqualTo("水");
        assertThat(f.getReading()).isEqualTo("みず");
        assertThat(f.getJlptLevel()).isEqualTo("N5");
        assertThat(f.getCustomDeckName()).isEqualTo("Deck");
        assertThat(f.isCustom()).isTrue();
    }

    @Test
    @DisplayName("UTC_MFC_007 edit missing")
    void UTC_MFC_007() throws Exception {
        mvc.perform(get("/manager/flashcards/404/edit")).andExpect(redirectedUrl("/manager/flashcards"))
                .andExpect(flash().attribute("flashcardError", "Không tìm thấy flashcard cần cập nhật."));
    }

    // ---------- update single flashcard ----------

    @Test
    @DisplayName("UTC_MFC_008 update")
    void UTC_MFC_008() throws Exception {
        mvc.perform(validCard(post("/manager/flashcards/7"))).andExpect(redirectedUrl("/manager/flashcards"))
                .andExpect(flash().attribute("flashcardSuccess", "Đã cập nhật flashcard."));
        verify(service).updateFlashcard(eq(7L), org.mockito.ArgumentMatchers.argThat(f -> f.getFlashcardId() == 7L));
    }

    @Test
    @DisplayName("UTC_MFC_009 blank vocabulary")
    void UTC_MFC_009() throws Exception {
        mvc.perform(post("/manager/flashcards/7").param("lessonId", "5").param("vocabulary", " ").param("meaning", "nước"))
                .andExpect(view().name(LIST_VIEW)).andExpect(model().attributeHasFieldErrorCode("flashcardForm", "vocabulary", "NotBlank"));
        verify(service, never()).updateFlashcard(anyLong(), any());
    }

    // ---------- flashcard sets ----------

    @Test
    @DisplayName("UTC_MFC_010 edit set")
    void UTC_MFC_010() throws Exception {
        when(service.findFlashcardSet(300L)).thenReturn(List.of(card(300, "a"), card(301, "b"), card(302, "c"), card(303, "d"),
                card(304, "e")));
        MvcResult r = mvc.perform(get("/manager/flashcards/sets/300/edit")).andExpect(view().name(CREATE_VIEW))
                .andExpect(model().attribute("editMode", true)).andExpect(model().attribute("representativeId", 300L)).andReturn();
        ManagerFlashcardSetForm f = (ManagerFlashcardSetForm) r.getModelAndView().getModel().get("flashcardSetForm");
        assertThat(f.getCards()).hasSize(5);
        assertThat(f.getDeckName()).isEqualTo("Deck");
    }

    @Test
    @DisplayName("UTC_MFC_011 edit set missing")
    void UTC_MFC_011() throws Exception {
        mvc.perform(get("/manager/flashcards/sets/999/edit")).andExpect(redirectedUrl("/manager/flashcards"))
                .andExpect(flash().attribute("flashcardError", "Không tìm thấy bộ thẻ cần cập nhật."));
    }

    @Test
    @DisplayName("UTC_MFC_012 update set")
    void UTC_MFC_012() throws Exception {
        when(service.updateFlashcardSet(eq(300L), any())).thenReturn(6);
        mvc.perform(validSet(post("/manager/flashcards/sets/300"), "N5 Bài 1", 6)).andExpect(redirectedUrl("/manager/flashcards"))
                .andExpect(flash().attribute("flashcardSuccess", "Đã cập nhật bộ thẻ “N5 Bài 1” gồm 6 flashcard."));
    }

    @Test
    @DisplayName("UTC_MFC_013 card of another deck")
    void UTC_MFC_013() throws Exception {
        when(service.updateFlashcardSet(eq(300L), any())).thenThrow(new IllegalArgumentException("Flashcard không thuộc bộ thẻ này."));
        MvcResult r = mvc.perform(validSet(post("/manager/flashcards/sets/300"), 1).param("cards[0].flashcardId", "500"))
                .andExpect(view().name(CREATE_VIEW)).andExpect(model().attribute("editMode", true)).andReturn();
        assertThat(globalError(r, "flashcardSetForm")).isEqualTo("Flashcard không thuộc bộ thẻ này.");
    }
}
