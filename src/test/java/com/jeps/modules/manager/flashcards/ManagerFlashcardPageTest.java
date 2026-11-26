package com.jeps.modules.manager.flashcards;

import com.jeps.modules.manager.flashcards.service.ManagerFlashcardService;
import com.jeps.modules.manager.flashcards.model.ManagerFlashcard;
import com.jeps.modules.manager.flashcards.model.ManagerFlashcardDeck;
import com.jeps.modules.manager.flashcards.dto.ManagerFlashcardSetForm;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.doReturn;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@SuppressWarnings("null")
class ManagerFlashcardPageTest {

    @Autowired
    private MockMvc mockMvc;

    @SpyBean
    private ManagerFlashcardService flashcardService;

    @Test
    @WithMockUser(username = "manager@jeps.edu.vn", roles = "MANAGER")
    void createPageRendersQuizletStyleSetForm() throws Exception {
        mockMvc.perform(get("/manager/flashcards/new"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Tạo bộ Flashcard")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Thuật ngữ")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Định nghĩa")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Thêm thẻ")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Nhập nhanh bằng văn bản")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Dùng danh sách này")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Phân cách bằng Tab")));
    }

    @Test
    @WithMockUser(username = "manager@jeps.edu.vn", roles = "MANAGER")
    void invalidSetSubmissionReturnsFormWithValidationErrors() throws Exception {
        mockMvc.perform(post("/manager/flashcards/sets")
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Tạo bộ Flashcard")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Vui lòng nhập tên bộ thẻ.")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Vui lòng chọn bài học.")));
    }

    @Test
    @WithMockUser(username = "manager@jeps.edu.vn", roles = "MANAGER")
    void flashcardListRendersCorrectly() throws Exception {
        doReturn(java.util.List.of(new ManagerFlashcardDeck(72L, 1L, "Từ vựng N5", "N5", 9L, true, 2)))
                .when(flashcardService).findFlashcardDecks();

        mockMvc.perform(get("/manager/flashcards"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Quản lý Flashcard")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Tên bộ thẻ")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Số flashcard")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Từ vựng N5")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Mở bộ thẻ")))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("Thuật ngữ"))))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Tạo bộ Flashcard")));
    }

    @Test
    @WithMockUser(username = "manager@jeps.edu.vn", roles = "MANAGER")
    void openingADeckLoadsTheDeckEditorWithItsCards() throws Exception {
        ManagerFlashcard card = new ManagerFlashcard();
        card.setFlashcardId(72L);
        card.setLessonId(1L);
        card.setVocabulary("学生");
        card.setMeaning("học sinh");
        card.setCustomDeckName("Từ vựng N5");
        card.setCustom(true);
        doReturn(java.util.List.of(card)).when(flashcardService).findFlashcardSet(72L);

        mockMvc.perform(get("/manager/flashcards/sets/72/edit"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Chỉnh sửa bộ Flashcard")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Từ vựng N5")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("学生")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "/manager/flashcards/sets/72")));
    }

    @Test
    @WithMockUser(username = "manager@jeps.edu.vn", roles = "MANAGER")
    void savingDeckEditorSubmitsTheWholeSet() throws Exception {
        doReturn(2).when(flashcardService).updateFlashcardSet(eq(72L), any(ManagerFlashcardSetForm.class));

        mockMvc.perform(post("/manager/flashcards/sets/72")
                        .with(csrf())
                        .param("deckName", "Từ vựng N5")
                        .param("lessonId", "1")
                        .param("jlptLevel", "N5")
                        .param("cards[0].flashcardId", "72")
                        .param("cards[0].vocabulary", "学生")
                        .param("cards[0].meaning", "học sinh")
                        .param("cards[1].vocabulary", "日本語")
                        .param("cards[1].meaning", "tiếng Nhật"))
                .andExpect(status().is3xxRedirection())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl(
                        "/manager/flashcards"));
    }
}
