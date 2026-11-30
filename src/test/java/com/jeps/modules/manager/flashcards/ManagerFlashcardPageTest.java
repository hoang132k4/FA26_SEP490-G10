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
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.mock.web.MockHttpSession;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.eq;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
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
    void itc006_createPageRendersQuizletStyleSetForm() throws Exception {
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
    @WithMockUser(username = "learner@jeps.edu.vn", roles = "LEARNER")
    void itc001_learnerCannotOpenManagerFlashcardPages() throws Exception {
        mockMvc.perform(get("/manager/flashcards")).andExpect(status().isForbidden());
        mockMvc.perform(get("/manager/flashcards/new")).andExpect(status().isForbidden());
    }

    @Test
    void itc002_anonymousUserIsRedirectedToLoginForManagerFlashcards() throws Exception {
        mockMvc.perform(get("/manager/flashcards"))
                .andExpect(status().is3xxRedirection())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .redirectedUrlPattern("**/login"));
    }

    @Test
    @WithMockUser(username = "admin@jeps.edu.vn", roles = "ADMIN")
    void itc004_adminCanOpenManagerFlashcardList() throws Exception {
        doReturn(java.util.List.of()).when(flashcardService).findFlashcardDecks();

        mockMvc.perform(get("/manager/flashcards"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Quản lý Flashcard")));
    }

    @Test
    @WithMockUser(username = "manager@jeps.edu.vn", roles = "MANAGER")
    void itc008_invalidSetSubmissionReturnsFormWithValidationErrors() throws Exception {
        mockMvc.perform(post("/manager/flashcards/sets")
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Tạo bộ Flashcard")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Vui lòng nhập tên bộ thẻ.")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Vui lòng chọn bài học.")));
    }

    @Test
    @WithMockUser(username = "manager@jeps.edu.vn", roles = "MANAGER")
    void itc003_flashcardListRendersCorrectlyByDeck() throws Exception {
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

        verify(flashcardService).findFlashcardDecks();
        verify(flashcardService, never()).findFlashcards();
    }

    @Test
    @WithMockUser(username = "manager@jeps.edu.vn", roles = "MANAGER")
    void itc005_flashcardListCountsAllCardsAcrossDeckRows() throws Exception {
        doReturn(java.util.List.of(
                new ManagerFlashcardDeck(72L, 1L, "Bộ A", "N5", 9L, true, 2),
                new ManagerFlashcardDeck(81L, 2L, "Bộ B", "N4", 9L, true, 3)))
                .when(flashcardService).findFlashcardDecks();

        mockMvc.perform(get("/manager/flashcards"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .model().attribute("flashcardSetCount", 2))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .model().attribute("flashcardCount", 5));
    }

    @Test
    @WithMockUser(username = "session-manager-7", roles = "MANAGER")
    void itc007_creatingTwoCardsPersistsTheWholeSetAndUsesSessionCreatorId() throws Exception {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("CURRENT_LEARNER_ID", 33L);
        doReturn(java.util.List.of(new ManagerFlashcard(), new ManagerFlashcard()))
                .when(flashcardService).createFlashcardSet(any(ManagerFlashcardSetForm.class), eq(33L));

        mockMvc.perform(post("/manager/flashcards/sets")
                        .session(session)
                        .with(csrf())
                        .param("deckName", "Deck mới")
                        .param("lessonId", "1")
                        .param("jlptLevel", "N5")
                        .param("cards[0].vocabulary", "猫")
                        .param("cards[0].reading", "ねこ")
                        .param("cards[0].meaning", "con mèo")
                        .param("cards[0].exampleSentence", "猫がいます。")
                        .param("cards[1].vocabulary", "犬")
                        .param("cards[1].meaning", "con chó"))
                .andExpect(status().is3xxRedirection())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .redirectedUrl("/manager/flashcards"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .flash().attribute("flashcardSuccess",
                                "Đã tạo bộ thẻ “Deck mới” gồm 2 flashcard."));

        org.mockito.ArgumentCaptor<ManagerFlashcardSetForm> captor =
                org.mockito.ArgumentCaptor.forClass(ManagerFlashcardSetForm.class);
        verify(flashcardService).createFlashcardSet(captor.capture(), eq(33L));
        org.junit.jupiter.api.Assertions.assertEquals(2, captor.getValue().getCards().size());
        org.junit.jupiter.api.Assertions.assertEquals("ねこ", captor.getValue().getCards().get(0).getReading());
        org.junit.jupiter.api.Assertions.assertEquals("con chó", captor.getValue().getCards().get(1).getMeaning());
    }

    @Test
    @WithMockUser(username = "manager@jeps.edu.vn", roles = "MANAGER")
    void itc009_blankTermIsRejectedWithoutSaving() throws Exception {
        mockMvc.perform(post("/manager/flashcards/sets")
                        .with(csrf())
                        .param("deckName", "Deck")
                        .param("lessonId", "1")
                        .param("cards[0].vocabulary", " ")
                        .param("cards[0].meaning", "meaning"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Vui lòng nhập thuật ngữ.")));

        verify(flashcardService, never()).createFlashcardSet(any(), anyLong());
    }

    @Test
    @WithMockUser(username = "manager@jeps.edu.vn", roles = "MANAGER")
    void itc010_blankDefinitionIsRejectedWithoutSaving() throws Exception {
        mockMvc.perform(post("/manager/flashcards/sets")
                        .with(csrf())
                        .param("deckName", "Deck")
                        .param("lessonId", "1")
                        .param("cards[0].vocabulary", "term")
                        .param("cards[0].meaning", " "))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Vui lòng nhập định nghĩa.")));

        verify(flashcardService, never()).createFlashcardSet(any(), anyLong());
    }

    @Test
    @WithMockUser(username = "manager@jeps.edu.vn", roles = "MANAGER")
    void itc011_deletedLessonIsRejectedBySetService() throws Exception {
        doThrow(new IllegalArgumentException("Bài học đã chọn không tồn tại. Vui lòng chọn lại."))
                .when(flashcardService).createFlashcardSet(any(ManagerFlashcardSetForm.class), anyLong());
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("CURRENT_LEARNER_ID", 33L);

        mockMvc.perform(post("/manager/flashcards/sets")
                        .session(session)
                        .with(csrf())
                        .param("deckName", "Deck")
                        .param("lessonId", "987654321")
                        .param("cards[0].vocabulary", "term")
                        .param("cards[0].meaning", "definition"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "Bài học đã chọn không tồn tại. Vui lòng chọn lại.")));
    }

    @Test
    @WithMockUser(username = "manager@jeps.edu.vn", roles = "MANAGER")
    void itc012_negativeLessonIdFailsFormValidation() throws Exception {
        mockMvc.perform(post("/manager/flashcards/sets")
                        .with(csrf())
                        .param("deckName", "Deck")
                        .param("lessonId", "-1")
                        .param("cards[0].vocabulary", "term")
                        .param("cards[0].meaning", "definition"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Bài học không hợp lệ.")));

        verify(flashcardService, never()).createFlashcardSet(any(), anyLong());
    }

    @Test
    @WithMockUser(username = "session-manager-13", roles = "MANAGER")
    void itc013_exactlyTwoHundredCardsAreAcceptedAndSentTogether() throws Exception {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("CURRENT_LEARNER_ID", 33L);
        doReturn(java.util.Collections.nCopies(200, new ManagerFlashcard()))
                .when(flashcardService).createFlashcardSet(any(ManagerFlashcardSetForm.class), eq(33L));
        MockHttpServletRequestBuilder request = post("/manager/flashcards/sets")
                .session(session)
                .with(csrf())
                .param("deckName", "Large deck")
                .param("lessonId", "1");
        for (int i = 0; i < 200; i++) {
            request.param("cards[" + i + "].vocabulary", "term" + i);
            request.param("cards[" + i + "].meaning", "meaning" + i);
        }

        mockMvc.perform(request)
                .andExpect(status().is3xxRedirection())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash()
                        .attribute("flashcardSuccess", "Đã tạo bộ thẻ “Large deck” gồm 200 flashcard."));

        org.mockito.ArgumentCaptor<ManagerFlashcardSetForm> captor =
                org.mockito.ArgumentCaptor.forClass(ManagerFlashcardSetForm.class);
        verify(flashcardService).createFlashcardSet(captor.capture(), eq(33L));
        org.junit.jupiter.api.Assertions.assertEquals(200, captor.getValue().getCards().size());
    }

    @Test
    @WithMockUser(username = "manager@jeps.edu.vn", roles = "MANAGER")
    void itc014_moreThanTwoHundredCardsAreRejectedBeforeSaving() throws Exception {
        MockHttpServletRequestBuilder request = post("/manager/flashcards/sets")
                .with(csrf())
                .param("deckName", "Too large")
                .param("lessonId", "1");
        for (int i = 0; i < 201; i++) {
            request.param("cards[" + i + "].vocabulary", "term" + i);
            request.param("cards[" + i + "].meaning", "meaning" + i);
        }

        mockMvc.perform(request)
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "Mỗi bộ thẻ tối đa 200 flashcard.")));

        verify(flashcardService, never()).createFlashcardSet(any(), anyLong());
    }

    @Test
    @WithMockUser(username = "missing-manager@jeps.edu.vn", roles = "MANAGER")
    void itc015_validCreateRequestWithoutDatabaseOrSessionIdentityShowsCreatorError() throws Exception {
        mockMvc.perform(post("/manager/flashcards/sets")
                        .with(csrf())
                        .param("deckName", "Deck")
                        .param("lessonId", "1")
                        .param("cards[0].vocabulary", "term")
                        .param("cards[0].meaning", "definition"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "Không xác định được tài khoản quản lý hiện tại.")));

        verify(flashcardService, never()).createFlashcardSet(any(), anyLong());
    }

    @Test
    @WithMockUser(username = "manager@jeps.edu.vn", roles = "MANAGER")
    void itc016_creatingASetWithoutCsrfIsForbidden() throws Exception {
        mockMvc.perform(post("/manager/flashcards/sets"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "manager@jeps.edu.vn", roles = "MANAGER")
    void itc017_openingADeckLoadsTheDeckEditorWithItsCards() throws Exception {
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
    void itc018_openingAnUnknownDeckRedirectsToTheDeckList() throws Exception {
        doReturn(java.util.List.of()).when(flashcardService).findFlashcardSet(999L);

        mockMvc.perform(get("/manager/flashcards/sets/999/edit"))
                .andExpect(status().is3xxRedirection())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl(
                        "/manager/flashcards"));
    }

    @Test
    @WithMockUser(username = "manager@jeps.edu.vn", roles = "MANAGER")
    void itc019_savingDeckEditorSubmitsTheWholeSet() throws Exception {
        doReturn(2).when(flashcardService).updateFlashcardSet(eq(72L), any(ManagerFlashcardSetForm.class));

        mockMvc.perform(post("/manager/flashcards/sets/72")
                        .with(csrf())
                        .param("deckName", "Từ vựng N5")
                        .param("lessonId", "1")
                        .param("jlptLevel", "N5")
                        .param("cards[0].flashcardId", "72")
                        .param("cards[0].vocabulary", "学生")
                        .param("cards[0].reading", "がくせい")
                        .param("cards[0].meaning", "học sinh")
                        .param("cards[0].exampleSentence", "学生です。")
                        .param("cards[1].vocabulary", "日本語")
                        .param("cards[1].reading", "にほんご")
                        .param("cards[1].meaning", "tiếng Nhật"))
                .andExpect(status().is3xxRedirection())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl(
                        "/manager/flashcards"));

        org.mockito.ArgumentCaptor<ManagerFlashcardSetForm> captor =
                org.mockito.ArgumentCaptor.forClass(ManagerFlashcardSetForm.class);
        verify(flashcardService).updateFlashcardSet(eq(72L), captor.capture());
        org.junit.jupiter.api.Assertions.assertEquals(2, captor.getValue().getCards().size());
        org.junit.jupiter.api.Assertions.assertEquals(72L,
                captor.getValue().getCards().get(0).getFlashcardId());
        org.junit.jupiter.api.Assertions.assertEquals("がくせい",
                captor.getValue().getCards().get(0).getReading());
        org.junit.jupiter.api.Assertions.assertEquals("日本語",
                captor.getValue().getCards().get(1).getVocabulary());
    }

    @Test
    @WithMockUser(username = "manager@jeps.edu.vn", roles = "MANAGER")
    void itc020_setUpdateRejectsBlankTermBeforeCallingService() throws Exception {
        mockMvc.perform(post("/manager/flashcards/sets/72")
                        .with(csrf())
                        .param("deckName", "Deck")
                        .param("lessonId", "1")
                        .param("cards[0].flashcardId", "72")
                        .param("cards[0].vocabulary", " ")
                        .param("cards[0].meaning", "definition"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Vui lòng nhập thuật ngữ.")));

        verify(flashcardService, never()).updateFlashcardSet(eq(72L), any(ManagerFlashcardSetForm.class));
    }

    @Test
    @WithMockUser(username = "manager@jeps.edu.vn", roles = "MANAGER")
    void itc021_setUpdateRejectsBlankDefinitionBeforeCallingService() throws Exception {
        mockMvc.perform(post("/manager/flashcards/sets/72")
                        .with(csrf())
                        .param("deckName", "Deck")
                        .param("lessonId", "1")
                        .param("cards[0].flashcardId", "72")
                        .param("cards[0].vocabulary", "term")
                        .param("cards[0].meaning", " "))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Vui lòng nhập định nghĩa.")));

        verify(flashcardService, never()).updateFlashcardSet(eq(72L), any(ManagerFlashcardSetForm.class));
    }

    @Test
    @WithMockUser(username = "manager@jeps.edu.vn", roles = "MANAGER")
    void itc022_setUpdateRequiresALesson() throws Exception {
        mockMvc.perform(post("/manager/flashcards/sets/72")
                        .with(csrf())
                        .param("deckName", "Deck")
                        .param("cards[0].flashcardId", "72")
                        .param("cards[0].vocabulary", "term")
                        .param("cards[0].meaning", "definition"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Vui lòng chọn bài học.")));

        verify(flashcardService, never()).updateFlashcardSet(eq(72L), any(ManagerFlashcardSetForm.class));
    }

    @Test
    @WithMockUser(username = "manager@jeps.edu.vn", roles = "MANAGER")
    void itc023_setUpdateDisplaysDeletedLessonError() throws Exception {
        doThrow(new IllegalArgumentException("Bài học đã chọn không tồn tại. Vui lòng chọn lại."))
                .when(flashcardService).updateFlashcardSet(eq(72L), any(ManagerFlashcardSetForm.class));

        mockMvc.perform(post("/manager/flashcards/sets/72")
                        .with(csrf())
                        .param("deckName", "Deck")
                        .param("lessonId", "987654321")
                        .param("cards[0].flashcardId", "72")
                        .param("cards[0].vocabulary", "term")
                        .param("cards[0].meaning", "definition"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "Bài học đã chọn không tồn tại. Vui lòng chọn lại.")));
    }

    @Test
    @WithMockUser(username = "manager@jeps.edu.vn", roles = "MANAGER")
    void itc024_updatingUnknownSetShowsTheNotFoundError() throws Exception {
        doThrow(new IllegalArgumentException("Không tìm thấy bộ thẻ cần cập nhật."))
                .when(flashcardService).updateFlashcardSet(eq(999L), any(ManagerFlashcardSetForm.class));

        mockMvc.perform(post("/manager/flashcards/sets/999")
                        .with(csrf())
                        .param("deckName", "Deck")
                        .param("lessonId", "1")
                        .param("cards[0].vocabulary", "term")
                        .param("cards[0].meaning", "definition"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "Không tìm thấy bộ thẻ cần cập nhật.")));
    }

    @Test
    @WithMockUser(username = "manager@jeps.edu.vn", roles = "MANAGER")
    void itc025_legacySingleCardUpdateWithRequiredFieldsClearsOptionalCustomValues() throws Exception {
        doReturn(new ManagerFlashcard()).when(flashcardService)
                .updateFlashcard(eq(72L), any(com.jeps.modules.manager.flashcards.dto.ManagerFlashcardForm.class));

        mockMvc.perform(post("/manager/flashcards/72")
                        .with(csrf())
                        .param("lessonId", "1")
                        .param("vocabulary", "学校")
                        .param("meaning", "trường học"))
                .andExpect(status().is3xxRedirection())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl(
                        "/manager/flashcards"));

        org.mockito.ArgumentCaptor<com.jeps.modules.manager.flashcards.dto.ManagerFlashcardForm> captor =
                org.mockito.ArgumentCaptor.forClass(
                        com.jeps.modules.manager.flashcards.dto.ManagerFlashcardForm.class);
        verify(flashcardService).updateFlashcard(eq(72L), captor.capture());
        org.junit.jupiter.api.Assertions.assertFalse(captor.getValue().isCustom());
        org.junit.jupiter.api.Assertions.assertNull(captor.getValue().getReading());
        org.junit.jupiter.api.Assertions.assertNull(captor.getValue().getCustomDeckName());
    }
}
