package com.jeps.integrationtest;

import com.jeps.modules.manager.flashcards.dto.ManagerFlashcardSetCardForm;
import com.jeps.modules.manager.flashcards.dto.ManagerFlashcardSetForm;
import com.jeps.modules.manager.flashcards.model.ManagerFlashcardDeck;
import com.jeps.modules.user.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.DefaultMessageSourceResolvable;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.validation.BindingResult;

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

/** Report 5.2 - sheet FlashcardManagement. */
class FlashcardManagementIT52Test extends IntegrationTestBase {

    private static final String FORM_VIEW = "pages/manager/flashcard/manager-flashcard-create";

    private User manager;

    @BeforeEach
    void loginManager() {
        manager = newManager();
    }

    private long lesson() {
        long c = insertCourse("IT52 MFC " + uniq(), "N5", "DRAFT", 0);
        return insertLesson(c, 1, "Chương 1", "IT52 bài thẻ " + uniq());
    }

    /** Inserts a manager deck of {@code size} cards; returns the card ids, the first one is the representative id. */
    private List<Long> deck(long lessonId, String name, int size) {
        List<Long> ids = new ArrayList<>();
        for (int i = 1; i <= size; i++) {
            ids.add(jdbc.queryForObject("""
                    insert into flashcards (lesson_id, front_content, back_content, vocabulary, reading, meaning,
                        jlpt_level, review_status, creator_id, custom_deck_name, is_custom)
                    values (?, ?, ?, ?, ?, ?, 'N5', 'NEW', ?, ?, true) returning flashcard_id
                    """, Long.class, lessonId, "語" + i, "nghĩa " + i, "語" + i, "ご" + i, "nghĩa " + i,
                    manager.getId(), name));
        }
        return ids;
    }

    private MockHttpServletRequestBuilder setRequest(String url, String name, long lessonId, List<String[]> cards) {
        MockHttpServletRequestBuilder req = post(url).with(csrf()).with(as(manager))
                .param("deckName", name).param("lessonId", String.valueOf(lessonId)).param("jlptLevel", "N5");
        for (int i = 0; i < cards.size(); i++) {
            String[] c = cards.get(i);
            if (c[0] != null) req.param("cards[" + i + "].flashcardId", c[0]);
            req.param("cards[" + i + "].vocabulary", c[1]).param("cards[" + i + "].meaning", c[2]);
        }
        return req;
    }

    private static List<String> errors(MvcResult r) {
        BindingResult binding = (BindingResult) r.getModelAndView().getModel()
                .get(BindingResult.MODEL_KEY_PREFIX + "flashcardSetForm");
        return binding.getAllErrors().stream().map(DefaultMessageSourceResolvable::getDefaultMessage).toList();
    }

    @Test
    @DisplayName("ITC_MFC_01 Verify the flashcard list groups cards into decks")
    void ITC_MFC_01() throws Exception {
        long lessonA = lesson();
        long lessonB = lesson();
        String nameA = "IT52 bộ A " + uniq();
        String nameB = "IT52 bộ B " + uniq();
        for (Object[] d : new Object[][] {{nameA, lessonA}, {nameB, lessonB}}) {
            List<String[]> cards = new ArrayList<>();
            for (int i = 1; i <= 5; i++) cards.add(new String[] {null, "単語" + i, "từ " + i});
            mockMvc.perform(setRequest("/manager/flashcards/sets", (String) d[0], (Long) d[1], cards))
                    .andExpect(redirectedUrl("/manager/flashcards"))
                    .andExpect(flash().attribute("flashcardSuccess", "Đã tạo bộ thẻ “" + d[0] + "” gồm 5 flashcard."));
        }

        MvcResult r = mockMvc.perform(get("/manager/flashcards").with(as(manager))).andExpect(status().isOk()).andReturn();
        @SuppressWarnings("unchecked")
        List<ManagerFlashcardDeck> decks = (List<ManagerFlashcardDeck>) r.getModelAndView().getModel().get("flashcardSets");
        ManagerFlashcardDeck a = decks.stream().filter(d -> nameA.equals(d.deckName())).findFirst().orElseThrow();
        ManagerFlashcardDeck b = decks.stream().filter(d -> nameB.equals(d.deckName())).findFirst().orElseThrow();
        assertThat(decks.stream().filter(d -> nameA.equals(d.deckName()) || nameB.equals(d.deckName()))).hasSize(2);
        assertThat(a.cardCount()).isEqualTo(5);
        assertThat(b.cardCount()).isEqualTo(5);
        assertThat(a.lessonId()).isEqualTo(lessonA);
        assertThat(b.lessonId()).isEqualTo(lessonB);
        assertThat(r.getResponse().getContentAsString()).contains(nameA, nameB);
    }

    @Test
    @Tag("known-defect")
    @DisplayName("ITC_MFC_02 Verify a deck needs at least one card")
    void ITC_MFC_02() throws Exception {
        long l = lesson();
        String name = "IT52 bộ rỗng " + uniq();

        // No cards[i].* parameter at all: the deck is submitted without any card.
        MvcResult r = mockMvc.perform(post("/manager/flashcards/sets").with(csrf()).with(as(manager))
                        .param("deckName", name).param("lessonId", String.valueOf(l)).param("jlptLevel", "N5"))
                .andExpect(status().isOk())
                .andExpect(view().name(FORM_VIEW))
                .andReturn();

        assertThat(count("select count(*) from flashcards where custom_deck_name = ?", name)).isZero();
        assertThat(count("select count(*) from flashcards where lesson_id = ?", l)).isZero();
        assertThat(errors(r)).contains("Bộ thẻ cần có ít nhất một thẻ.");
    }

    @Test
    @DisplayName("ITC_MFC_05 Verify a card from another deck cannot be updated through this deck")
    void ITC_MFC_05() throws Exception {
        long l = lesson();
        String nameA = "IT52 bộ A " + uniq();
        String nameB = "IT52 bộ B " + uniq();
        List<Long> deckA = deck(l, nameA, 2);
        List<Long> deckB = deck(l, nameB, 2);
        List<Map<String, Object>> deckBBefore = jdbc.queryForList(
                "select * from flashcards where custom_deck_name = ? order by flashcard_id", nameB);

        MvcResult r = mockMvc.perform(setRequest("/manager/flashcards/sets/" + deckA.get(0), nameA, l, List.of(
                        new String[] {String.valueOf(deckA.get(0)), "語1", "nghĩa 1"},
                        new String[] {String.valueOf(deckB.get(0)), "đổi từ deck B", "đổi nghĩa"})))
                .andExpect(status().isOk())
                .andExpect(view().name(FORM_VIEW))
                .andReturn();

        assertThat(errors(r)).contains("Flashcard không thuộc bộ thẻ này.");
        assertThat(jdbc.queryForList("select * from flashcards where custom_deck_name = ? order by flashcard_id", nameB))
                .isEqualTo(deckBBefore);
    }

    @Test
    @DisplayName("ITC_MFC_10 Verify the deck edit page loads all cards of the deck")
    void ITC_MFC_10() throws Exception {
        long l = lesson();
        String name = "IT52 bộ sửa " + uniq();
        List<Long> ids = deck(l, name, 4);

        MvcResult r = mockMvc.perform(get("/manager/flashcards/sets/{id}/edit", ids.get(0)).with(as(manager)))
                .andExpect(status().isOk())
                .andExpect(view().name(FORM_VIEW))
                .andExpect(model().attribute("editMode", true))
                .andExpect(model().attribute("representativeId", ids.get(0)))
                .andReturn();

        ManagerFlashcardSetForm form = (ManagerFlashcardSetForm) r.getModelAndView().getModel().get("flashcardSetForm");
        assertThat(form.getDeckName()).isEqualTo(name);
        assertThat(form.getJlptLevel()).isEqualTo("N5");
        assertThat(form.getLessonId()).isEqualTo(l);
        assertThat(form.getCards()).extracting(ManagerFlashcardSetCardForm::getFlashcardId).containsExactlyElementsOf(ids);
        assertThat(form.getCards()).extracting(ManagerFlashcardSetCardForm::getVocabulary)
                .containsExactly("語1", "語2", "語3", "語4");
    }

    @Test
    @DisplayName("ITC_MFC_11 Verify a successful deck update shows the card count")
    void ITC_MFC_11() throws Exception {
        long l = lesson();
        String name = "IT52 bộ thêm thẻ " + uniq();
        List<Long> ids = deck(l, name, 3);
        List<String[]> cards = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) cards.add(new String[] {String.valueOf(ids.get(i)), "語" + (i + 1), "nghĩa " + (i + 1)});
        cards.add(new String[] {null, "新しい", "mới"});

        mockMvc.perform(setRequest("/manager/flashcards/sets/" + ids.get(0), name, l, cards))
                .andExpect(redirectedUrl("/manager/flashcards"))
                .andExpect(flash().attribute("flashcardSuccess", "Đã cập nhật bộ thẻ “" + name + "” gồm 4 flashcard."));
        flush();
        assertThat(count("select count(*) from flashcards where custom_deck_name = ? and lesson_id = ?", name, l)).isEqualTo(4);
        assertThat(count("select count(*) from flashcards where custom_deck_name = ? and vocabulary = '新しい'", name)).isEqualTo(1);
    }
}
