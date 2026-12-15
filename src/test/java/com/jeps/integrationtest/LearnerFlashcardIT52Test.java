package com.jeps.integrationtest;

import com.jeps.modules.flashcard.dto.FlashcardDeckDto;
import com.jeps.modules.flashcard.entity.Flashcard;
import com.jeps.modules.user.entity.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Report 5.2 - sheet LearnerFlashcard. */
class LearnerFlashcardIT52Test extends IntegrationTestBase {

    @SuppressWarnings("unchecked")
    private List<FlashcardDeckDto> userDecks(User u) throws Exception {
        MvcResult r = mockMvc.perform(get("/flashcards").param("tab", "user").with(as(u)))
                .andExpect(status().isOk()).andReturn();
        return (List<FlashcardDeckDto>) r.getModelAndView().getModel().get("userDecks");
    }

    private FlashcardDeckDto deck(List<FlashcardDeckDto> decks, String title) {
        return decks.stream().filter(d -> title.equals(d.getTitle())).findFirst().orElseThrow();
    }

    @Test
    @DisplayName("ITC_LFC_01 Verify a learner can create a personal card linked to a deck name")
    void ITC_LFC_01() throws Exception {
        User l = newLearner();

        mockMvc.perform(post("/flashcards/create").with(csrf()).with(as(l))
                        .param("vocabulary", "会う")
                        .param("reading", "あう")
                        .param("meaning", "gặp gỡ")
                        .param("jlptLevel", "N5")
                        .param("customDeckName", "Deck A"))
                .andExpect(redirectedUrl("/flashcards?tab=user"));
        flush();

        assertThat(jdbc.queryForList("select custom_deck_name from flashcards where creator_id = ?", String.class, l.getId()))
                .containsExactly("Deck A");
        FlashcardDeckDto deckA = deck(userDecks(l), "Deck A");
        assertThat(deckA.getTotalCards()).isEqualTo(1);
        assertThat(deckA.getCreatorId()).isEqualTo(l.getId());
    }

    @Test
    @DisplayName("ITC_LFC_04 Verify opening a card id that does not exist shows an error")
    void ITC_LFC_04() throws Exception {
        User l = newLearner();
        assertThat(count("select count(*) from flashcards where flashcard_id = 999999")).isZero();

        MvcResult r = mockMvc.perform(get("/flashcards/999999").with(as(l)))
                .andExpect(status().isNotFound()).andReturn();
        assertThat(r.getResolvedException()).hasMessage("Không tìm thấy thẻ Flashcard với ID: 999999");
    }

    @Test
    @DisplayName("ITC_LFC_05 Verify bulk import saves all valid cards into one deck")
    void ITC_LFC_05() throws Exception {
        User l = newLearner();
        String payload = """
                [{"vocabulary":"学校","reading":"がっこう","meaning":"trường học"},
                 {"vocabulary":"先生","reading":"せんせい","meaning":"giáo viên"},
                 {"vocabulary":"学生","reading":"がくせい","meaning":"học sinh"}]
                """;

        mockMvc.perform(post("/flashcards/import-bulk").with(csrf()).with(as(l))
                        .param("payload", payload)
                        .param("customDeckName", "Deck B")
                        .param("jlptLevel", "N5"))
                .andExpect(status().is3xxRedirection());
        flush();

        assertThat(count("select count(*) from flashcards where creator_id = ? and custom_deck_name = 'Deck B'", l.getId()))
                .isEqualTo(3);
        assertThat(deck(userDecks(l), "Deck B").getTotalCards()).isEqualTo(3);
    }

    @Test
    @DisplayName("ITC_LFC_06 Verify bulk import with an empty payload shows an error")
    void ITC_LFC_06() throws Exception {
        User l = newLearner();

        mockMvc.perform(post("/flashcards/import-bulk").with(csrf()).with(as(l))
                        .param("payload", "")
                        .param("customDeckName", "Deck C"))
                .andExpect(redirectedUrl("/flashcards/create"))
                .andExpect(flash().attribute("errorMessage", "Không có dữ liệu để nhập. Hãy thử lại."));
        flush();
        assertThat(count("select count(*) from flashcards where creator_id = ?", l.getId())).isZero();
    }

    /**
     * Review mode is implemented for the cards of a course (courseId + reviewOnly=true): the learner first
     * marks the cards in practice through POST /flashcards/practice/review, like the practice page does.
     */
    @Test
    @Tag("known-defect")
    @DisplayName("ITC_LFC_11 Verify review mode returns only cards that need review")
    void ITC_LFC_11() throws Exception {
        User l = newLearner();
        String deck = "IT52 Deck A " + uniq();
        List<Long> cards = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            cards.add(jdbc.queryForObject("""
                    insert into flashcards (front_content, back_content, vocabulary, reading, meaning, jlpt_level,
                        review_status, creator_id, custom_deck_name, is_custom)
                    values (?, ?, ?, 'よみ', ?, 'N5', 'NEW', ?, ?, true) returning flashcard_id
                    """, Long.class, "IT52語" + i, "nghĩa " + i, "IT52語" + i, "nghĩa " + i, l.getId(), deck));
        }
        for (int i = 0; i < 5; i++) {
            String status = i < 2 ? "MASTERED" : "REVIEWING";
            mockMvc.perform(post("/flashcards/practice/review").with(csrf()).with(as(l))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"flashcardId\":" + cards.get(i) + ",\"status\":\"" + status + "\"}"))
                    .andExpect(status().isOk());
        }
        flush();

        MvcResult r = mockMvc.perform(get("/flashcards/practice").with(as(l))
                        .param("deckName", deck).param("reviewOnly", "true"))
                .andExpect(status().isOk()).andReturn();
        @SuppressWarnings("unchecked")
        List<Flashcard> returned = (List<Flashcard>) r.getModelAndView().getModel().get("cards");

        assertThat(returned).extracting(Flashcard::getFlashcardId)
                .containsExactlyInAnyOrder(cards.get(2), cards.get(3), cards.get(4));
    }
}
