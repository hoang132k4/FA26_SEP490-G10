package com.jeps.modules.flashcard;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.common.constants.RoleEnum;
import com.jeps.modules.flashcard.dto.FlashcardReviewRequest;
import com.jeps.modules.flashcard.entity.Flashcard;
import com.jeps.modules.flashcard.repository.FlashcardRepository;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class FlashcardOwnershipSecurityTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private FlashcardRepository flashcardRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private ObjectMapper objectMapper;

    private User ensureLearner(String username, String email) {
        return userRepository.findByEmailIgnoreCase(email).orElseGet(() -> userRepository.save(User.builder()
                .username(username).email(email).fullName(username)
                .password(passwordEncoder.encode("Pass1234!"))
                .role(RoleEnum.LEARNER).status("ACTIVE").build()));
    }

    @Test
    @DisplayName("FIX-NFR-006: Private custom cards/decks block cross-learner read & review mutation while keeping system cards accessible")
    void privateFlashcardsEnforceOwnershipAndPreserveSystemCards() throws Exception {
        User owner = ensureLearner("fc_owner_a", "fc_owner_a@jeps.test");
        ensureLearner("fc_other_b", "fc_other_b@jeps.test");

        Flashcard privateCard = flashcardRepository.saveAndFlush(Flashcard.builder()
                .creatorId(owner.getId())
                .isCustom(true)
                .customDeckName("Private Secret Deck A")
                .vocabulary("秘匿漢字")
                .reading("ひとく")
                .meaning("Private Secret Meaning")
                .jlptLevel("N3")
                .reviewStatus("NEW")
                .build());

        Flashcard systemCard = flashcardRepository.saveAndFlush(Flashcard.builder()
                .creatorId(null)
                .isCustom(false)
                .vocabulary("公開漢字")
                .reading("こうかい")
                .meaning("Public System Word")
                .jlptLevel("N3")
                .reviewStatus("NEW")
                .build());

        // Cross-learner read on detail, practice deck, and general practice leak check
        mockMvc.perform(get("/flashcards/" + privateCard.getFlashcardId()).with(user("fc_other_b@jeps.test").roles("LEARNER")))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/flashcards/practice").param("deckName", "Private Secret Deck A")
                        .with(user("fc_other_b@jeps.test").roles("LEARNER")))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/flashcards/practice").with(user("fc_other_b@jeps.test").roles("LEARNER")))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("秘匿漢字"))))
                .andExpect(content().string(containsString("公開漢字")));

        // Cross-learner review mutation blocked and DB unchanged
        mockMvc.perform(post("/flashcards/practice/review")
                        .with(user("fc_other_b@jeps.test").roles("LEARNER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new FlashcardReviewRequest(privateCard.getFlashcardId(), "MASTERED"))))
                .andExpect(status().isForbidden());
        assertThat(flashcardRepository.findById(privateCard.getFlashcardId()).orElseThrow().getReviewStatus()).isEqualTo("NEW");

        // Owner access and system card review allowed
        mockMvc.perform(get("/flashcards/" + privateCard.getFlashcardId()).with(user("fc_owner_a@jeps.test").roles("LEARNER")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("秘匿漢字")));

        mockMvc.perform(get("/flashcards/practice").param("deckName", "Private Secret Deck A")
                        .with(user("fc_owner_a@jeps.test").roles("LEARNER")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("秘匿漢字")));

        mockMvc.perform(post("/flashcards/practice/review")
                        .with(user("fc_owner_a@jeps.test").roles("LEARNER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new FlashcardReviewRequest(privateCard.getFlashcardId(), "MASTERED"))))
                .andExpect(status().isOk());
        assertThat(flashcardRepository.findById(privateCard.getFlashcardId()).orElseThrow().getReviewStatus()).isEqualTo("MASTERED");

        mockMvc.perform(get("/flashcards/" + systemCard.getFlashcardId()).with(user("fc_other_b@jeps.test").roles("LEARNER")))
                .andExpect(status().isOk());
    }
}
