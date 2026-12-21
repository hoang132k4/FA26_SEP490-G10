package com.jeps.unittest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.common.constants.RoleEnum;
import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.flashcard.controller.FlashcardController;
import com.jeps.modules.flashcard.dto.FlashcardRequest;
import com.jeps.modules.flashcard.entity.Flashcard;
import com.jeps.modules.flashcard.service.FlashcardService;
import com.jeps.unittest.support.Fx;
import com.jeps.unittest.support.Mvc;
import com.jeps.unittest.support.SecurityRules;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasProperty;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/** Report 5.1 – sheet LearnerFlashcardController (FlashcardController). */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class LearnerFlashcardControllerTest {

    @Mock FlashcardService service;
    @Mock LessonRepository lessons;
    MockMvc mvc;
    final Authentication learner = Fx.auth(10, "learner@jeps.edu.vn", RoleEnum.LEARNER);
    final Flashcard own = card(5, 10L);

    @BeforeEach
    void setUp() {
        mvc = Mvc.of(new FlashcardController(service, lessons, new ObjectMapper().findAndRegisterModules()));
        when(service.getFlashcardById(5L)).thenReturn(own);
        when(service.getFlashcardById(300L)).thenReturn(card(300, null));
        when(service.createFlashcard(any(FlashcardRequest.class), any())).thenAnswer(i -> card(900, 10L));
        when(service.updateFlashcard(anyLong(), any(FlashcardRequest.class), any())).thenAnswer(i -> card(i.getArgument(0), 10L));
        when(service.getPracticeFlashcards(any(), any(), any(), any(), any())).thenReturn(List.of(card(1, null), card(2, null)));
        when(service.getDeckCards(anyString(), any())).thenReturn(List.of(card(1, 10L), card(2, 10L)));
        when(service.updateReviewStatus(anyLong(), any(), any())).thenAnswer(i -> {
            Flashcard f = card(i.getArgument(0), null);
            f.setReviewStatus(i.getArgument(1));
            return f;
        });
    }

    private static Flashcard card(long id, Long creator) {
        return Flashcard.builder().flashcardId(id).creatorId(creator).isCustom(creator != null)
                .customDeckName(creator != null ? "Gói Vocabulary Tự Học" : null)
                .vocabulary("語" + id).meaning("nghĩa " + id).jlptLevel("N5").build();
    }

    private static MockHttpServletRequestBuilder form(MockHttpServletRequestBuilder b, String... kv) {
        b.contentType(MediaType.APPLICATION_FORM_URLENCODED);
        for (int i = 0; i < kv.length; i += 2) b.param(kv[i], kv[i + 1]);
        return b;
    }

    private static final String PAYLOAD = "[{\"vocabulary\":\"猫\",\"reading\":\"ねこ\",\"meaning\":\"Cat\"},"
            + "{\"vocabulary\":\"犬\",\"reading\":\"いぬ\",\"meaning\":\"Dog\"}]";

    // ---------- list ----------

    @Test
    @DisplayName("UTC_LFC_001 list level N5")
    void UTC_LFC_001() throws Exception {
        mvc.perform(get("/flashcards").param("level", "N5").principal(learner))
                .andExpect(status().isOk()).andExpect(model().attribute("selectedLevel", "N5"));
    }

    @Test
    @DisplayName("UTC_LFC_002 anonymous list -> login")
    void UTC_LFC_002() throws Exception {
        SecurityRules.mvc().perform(get("/flashcards")).andExpect(redirectedUrlPattern("**/auth/login**"));
    }

    // ---------- detail / forms ----------

    @Test
    @DisplayName("UTC_LFC_003 create form prefilled with lesson")
    void UTC_LFC_003() throws Exception {
        mvc.perform(get("/flashcards/create").param("lessonId", "12").param("level", "N4").principal(learner))
                .andExpect(view().name("pages/flashcard/form"))
                .andExpect(model().attribute("flashcardRequest", hasProperty("lessonId", is(12L))));
    }

    @Test
    @DisplayName("UTC_LFC_004 anonymous detail -> login")
    void UTC_LFC_004() throws Exception {
        SecurityRules.mvc().perform(get("/flashcards/300")).andExpect(redirectedUrlPattern("**/auth/login**"));
    }

    @Test
    @DisplayName("UTC_LFC_005 detail of own card")
    void UTC_LFC_005() throws Exception {
        mvc.perform(get("/flashcards/5").principal(learner))
                .andExpect(view().name("pages/flashcard/detail")).andExpect(model().attribute("flashcard", own));
    }

    @Test
    @DisplayName("UTC_LFC_006 edit form")
    void UTC_LFC_006() throws Exception {
        mvc.perform(get("/flashcards/5/edit").principal(learner))
                .andExpect(view().name("pages/flashcard/form"))
                .andExpect(model().attribute("isEdit", true))
                .andExpect(model().attribute("flashcardRequest", hasProperty("flashcardId", is(5L))));
    }

    @Test
    @DisplayName("UTC_LFC_007 create form with params")
    void UTC_LFC_007() throws Exception {
        mvc.perform(get("/flashcards/create").param("lessonId", "12").principal(learner))
                .andExpect(view().name("pages/flashcard/form"))
                .andExpect(model().attribute("flashcardRequest", hasProperty("reviewStatus", is("NEW"))));
    }

    @Test
    @DisplayName("UTC_LFC_008 anonymous deck edit -> login")
    void UTC_LFC_008() throws Exception {
        SecurityRules.mvc().perform(get("/flashcards/deck-edit").param("deckName", "Gói Vocabulary Tự Học"))
                .andExpect(redirectedUrlPattern("**/auth/login**"));
    }

    @Test
    @DisplayName("UTC_LFC_009 deck edit page")
    void UTC_LFC_009() throws Exception {
        mvc.perform(get("/flashcards/deck-edit").param("deckName", "N5 Review Deck").param("jlptLevel", "N5").principal(learner))
                .andExpect(view().name("pages/flashcard/deck-edit"))
                .andExpect(model().attributeExists("cards"))
                .andExpect(model().attribute("deckName", "N5 Review Deck"))
                .andExpect(model().attribute("totalCards", 2));
    }

    // ---------- practice / match ----------

    @Test
    @DisplayName("UTC_LFC_010 match mode")
    void UTC_LFC_010() throws Exception {
        mvc.perform(get("/flashcards/match").param("level", "N5").principal(learner))
                .andExpect(view().name("pages/flashcard/practice"))
                .andExpect(model().attribute("currentMode", "match"))
                .andExpect(model().attributeExists("cardsJson"));
        verify(service).getPracticeFlashcards("N5", null, null, 16, 10L);
    }

    @Test
    @DisplayName("UTC_LFC_011 anonymous match -> login")
    void UTC_LFC_011() throws Exception {
        SecurityRules.mvc().perform(get("/flashcards/match")).andExpect(redirectedUrlPattern("**/auth/login**"));
    }

    @Test
    @DisplayName("UTC_LFC_012 practice")
    void UTC_LFC_012() throws Exception {
        mvc.perform(get("/flashcards/practice").principal(learner))
                .andExpect(view().name("pages/flashcard/practice")).andExpect(model().attributeExists("cards"));
    }

    @Test
    @DisplayName("UTC_LFC_013 anonymous practice -> login")
    void UTC_LFC_013() throws Exception {
        SecurityRules.mvc().perform(get("/flashcards/practice")).andExpect(redirectedUrlPattern("**/auth/login**"));
    }

    // ---------- delete / edit / create ----------

    @Test
    @DisplayName("UTC_LFC_014 edit with blank fields")
    void UTC_LFC_014() throws Exception {
        mvc.perform(form(post("/flashcards/5/edit"), "vocabulary", "", "meaning", "").principal(learner))
                .andExpect(view().name("pages/flashcard/form"))
                .andExpect(model().attribute("flashcardId", 5L));
        verify(service, never()).updateFlashcard(anyLong(), any(), any());
    }

    @Test
    @DisplayName("UTC_LFC_015 edit valid")
    void UTC_LFC_015() throws Exception {
        mvc.perform(form(post("/flashcards/5/edit"), "vocabulary", "私", "reading", "わたし", "meaning", "I (first person)",
                        "jlptLevel", "N5").principal(learner))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/flashcards/5"));
    }

    @Test
    @DisplayName("UTC_LFC_016 create blank")
    void UTC_LFC_016() throws Exception {
        mvc.perform(form(post("/flashcards/create"), "vocabulary", "", "meaning", "").principal(learner))
                .andExpect(view().name("pages/flashcard/form"));
        verify(service, never()).createFlashcard(any(FlashcardRequest.class), any());
    }

    // ---------- deck ----------

    @Test
    @DisplayName("UTC_LFC_017 save full deck")
    @SuppressWarnings("unchecked")
    void UTC_LFC_017() throws Exception {
        mvc.perform(form(post("/flashcards/deck-edit"), "oldDeckName", "Gói Vocabulary Tự Học", "newDeckName", "Gói Vocabulary Mới",
                        "jlptLevel", "N5", "cardsPayload", PAYLOAD, "deletedCardIds", "[3,4]").principal(learner))
                .andExpect(redirectedUrl("/flashcards?tab=user"));
        ArgumentCaptor<List<FlashcardRequest>> list = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<List<Long>> deleted = ArgumentCaptor.forClass(List.class);
        verify(service).saveFullDeck(eq("Gói Vocabulary Tự Học"), eq("Gói Vocabulary Mới"), eq("N5"), any(), eq(10L),
                list.capture(), deleted.capture());
        assertThat(list.getValue()).hasSize(2);
        assertThat(deleted.getValue()).containsExactly(3L, 4L);
    }

    // ---------- import ----------

    @Test
    @DisplayName("UTC_LFC_018 bulk import")
    void UTC_LFC_018() throws Exception {
        mvc.perform(form(post("/flashcards/import-bulk"), "customDeckName", "Custom N5 Deck", "jlptLevel", "N5",
                        "payload", PAYLOAD).principal(learner))
                .andExpect(redirectedUrl("/flashcards?tab=user"))
                .andExpect(flash().attribute("successMessage", "Đã nhập thành công 2 thẻ Flashcard!"));
    }

    // ---------- review ----------

    @Test
    @DisplayName("UTC_LFC_019 review without body")
    void UTC_LFC_019() throws Exception {
        mvc.perform(post("/flashcards/practice/review").principal(learner)).andExpect(status().is4xxClientError());
    }

    @Test
    @DisplayName("UTC_LFC_020 review own card")
    void UTC_LFC_020() throws Exception {
        mvc.perform(post("/flashcards/practice/review").principal(learner).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"flashcardId\":5,\"status\":\"MASTERED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.flashcardId").value(5))
                .andExpect(jsonPath("$.reviewStatus").value("MASTERED"));
        verify(service).updateReviewStatus(5L, "MASTERED", 10L);
    }

    @Test
    @DisplayName("UTC_LFC_021 detail of other user's private card")
    void UTC_LFC_021() throws Exception {
        when(service.getFlashcardById(5L)).thenReturn(card(5, 11L));
        mvc.perform(get("/flashcards/5").principal(learner))
                .andExpect(status().isForbidden())
                .andExpect(status().reason("Bạn không có quyền xem thẻ Flashcard riêng tư này."));
    }

    @Test
    @DisplayName("UTC_LFC_022 guest review")
    void UTC_LFC_022() throws Exception {
        mvc.perform(post("/flashcards/practice/review").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"flashcardId\":5,\"status\":\"MASTERED\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Vui lòng đăng nhập."));
    }

    @Test
    @DisplayName("UTC_LFC_023 guest deck edit")
    void UTC_LFC_023() throws Exception {
        mvc.perform(form(post("/flashcards/deck-edit"), "oldDeckName", "A", "newDeckName", "B"))
                .andExpect(redirectedUrl("/auth/login?continue=/flashcards"));
    }

    @Test
    @DisplayName("too long vocabulary, reading and deck name are reported on the form instead of failing in the database")
    void rejectsTooLongFieldsOnForm() throws Exception {
        String tooLong = "a".repeat(256);
        for (String url : List.of("/flashcards/create", "/flashcards/5/edit")) {
            mvc.perform(form(post(url), "vocabulary", tooLong, "reading", tooLong, "customDeckName", tooLong, "meaning", "ok")
                            .principal(learner))
                    .andExpect(view().name("pages/flashcard/form"))
                    .andExpect(model().attributeHasFieldErrors("flashcardRequest", "vocabulary", "reading", "customDeckName"));
        }
        verify(service, never()).createFlashcard(any(), any());
        verify(service, never()).updateFlashcard(anyLong(), any(), any());
        verify(lessons, never()).findAll();
    }

    @Test
    @DisplayName("too long deck name or card is rejected when saving a deck")
    void rejectsTooLongDeck() throws Exception {
        String tooLong = "a".repeat(256);
        mvc.perform(form(post("/flashcards/deck-edit"), "oldDeckName", "A", "newDeckName", tooLong).principal(learner))
                .andExpect(redirectedUrl("/flashcards/deck-edit?deckName=A"))
                .andExpect(flash().attribute("errorMessage", "Tên gói từ vựng không được vượt quá 255 ký tự."));
        mvc.perform(form(post("/flashcards/deck-edit"), "oldDeckName", "A", "newDeckName", "B",
                        "cardsPayload", "[{\"vocabulary\":\"" + tooLong + "\",\"meaning\":\"x\"}]").principal(learner))
                .andExpect(redirectedUrl("/flashcards/deck-edit?deckName=A"))
                .andExpect(flash().attribute("errorMessage", "Từ vựng và cách đọc của mỗi thẻ không được vượt quá 255 ký tự."));
        mvc.perform(form(post("/flashcards/import-bulk"), "payload", PAYLOAD, "customDeckName", tooLong).principal(learner))
                .andExpect(redirectedUrl("/flashcards/create"));
        verify(service, never()).saveFullDeck(any(), any(), any(), any(), any(), any(), any());
        verify(service, never()).updateDeckInfo(any(), any(), any(), any());
        verify(service, never()).createFlashcard(any(), any());
    }
}
