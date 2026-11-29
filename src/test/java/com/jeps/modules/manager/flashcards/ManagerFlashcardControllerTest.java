package com.jeps.modules.manager.flashcards;

import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.manager.flashcards.controller.ManagerFlashcardController;
import com.jeps.modules.manager.flashcards.dto.ManagerFlashcardForm;
import com.jeps.modules.manager.flashcards.dto.ManagerFlashcardSetForm;
import com.jeps.modules.manager.flashcards.model.ManagerFlashcard;
import com.jeps.modules.manager.flashcards.model.ManagerFlashcardDeck;
import com.jeps.modules.manager.flashcards.service.ManagerFlashcardService;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.security.Principal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ManagerFlashcardControllerTest {

    @Mock
    private ManagerFlashcardService flashcardService;

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private ManagerFlashcardController controller;

    @Test
    void utc001_listLoadsDeckBasedCardCountAndLessonTitles() {
        Lesson titledLesson = lesson(5L, " Bài 1 ");
        Lesson untitledLesson = lesson(6L, null);
        when(flashcardService.findFlashcardDecks()).thenReturn(List.of(
                new ManagerFlashcardDeck(10L, 5L, "N5", "N5", 21L, true, 2),
                new ManagerFlashcardDeck(12L, 6L, null, null, null, false, 1)));
        when(flashcardService.findLessons()).thenReturn(List.of(titledLesson, untitledLesson));
        ExtendedModelMap model = new ExtendedModelMap();

        String view = controller.list(model);

        assertEquals("pages/manager/flashcard/manager-flashcards", view);
        assertEquals(2, model.getAttribute("flashcardSetCount"));
        assertEquals(3, model.getAttribute("flashcardCount"));
        assertTrue((Boolean) model.getAttribute("flashcardListAvailable"));
        assertTrue((Boolean) model.getAttribute("lessonsAvailable"));
        assertEquals("Bài 1", ((java.util.Map<?, ?>) model.getAttribute("lessonTitles")).get(5L));
        assertEquals("Bài học #6", ((java.util.Map<?, ?>) model.getAttribute("lessonTitles")).get(6L));
        assertEquals(2, ((ManagerFlashcardDeck) ((List<?>) model.getAttribute("flashcardSets")).get(0))
                .cardCount());
    }

    @Test
    void utc002_listShowsZeroCardsForAnEmptyDeckList() {
        when(flashcardService.findFlashcardDecks()).thenReturn(List.of());
        when(flashcardService.findLessons()).thenReturn(List.of());
        ExtendedModelMap model = new ExtendedModelMap();

        controller.list(model);

        assertEquals(0, model.getAttribute("flashcardSetCount"));
        assertEquals(0, model.getAttribute("flashcardCount"));
        assertTrue((Boolean) model.getAttribute("flashcardListAvailable"));
    }

    @Test
    void utc003_listKeepsPageAvailableWhenFlashcardStorageFails() {
        when(flashcardService.findFlashcardDecks())
                .thenThrow(new DataAccessResourceFailureException("flashcards unavailable"));
        when(flashcardService.findLessons()).thenReturn(List.of());
        ExtendedModelMap model = new ExtendedModelMap();

        controller.list(model);

        assertFalse((Boolean) model.getAttribute("flashcardListAvailable"));
        assertNull(model.getAttribute("flashcardCount"));
        assertTrue(((List<?>) model.getAttribute("flashcardSets")).isEmpty());
        assertTrue(((String) model.getAttribute("flashcardError")).contains("Không đọc được bảng flashcards"));
        assertTrue((Boolean) model.getAttribute("lessonsAvailable"));
    }

    @Test
    void utc004_listReportsUnavailableLessonStorageSeparately() {
        when(flashcardService.findFlashcardDecks()).thenReturn(List.of());
        when(flashcardService.findLessons())
                .thenThrow(new DataAccessResourceFailureException("lessons unavailable"));
        ExtendedModelMap model = new ExtendedModelMap();

        controller.list(model);

        assertTrue((Boolean) model.getAttribute("flashcardListAvailable"));
        assertFalse((Boolean) model.getAttribute("lessonsAvailable"));
        assertTrue(((String) model.getAttribute("lessonsError")).contains("Không tải được danh sách bài học"));
    }

    @Test
    void utc005_newSetStartsWithOneBlankCardInTheCurrentForm() {
        Lesson availableLesson = lesson(5L, "Bài 2 - Gia đình");
        when(flashcardService.findLessons()).thenReturn(List.of(availableLesson));
        ExtendedModelMap model = new ExtendedModelMap();

        String view = controller.newFlashcardSet(model);

        assertEquals("pages/manager/flashcard/manager-flashcard-create", view);
        assertEquals(false, model.getAttribute("editMode"));
        ManagerFlashcardSetForm form = (ManagerFlashcardSetForm) model.getAttribute("flashcardSetForm");
        assertEquals(1, form.getCards().size());
        assertNull(form.getCards().get(0).getVocabulary());
        assertTrue((Boolean) model.getAttribute("lessonsAvailable"));
        assertEquals("Bài 2 - Gia đình", ((java.util.Map<?, ?>) model.getAttribute("lessonTitles")).get(5L));
    }

    @Test
    void utc006_createRedirectsWithTrimmedDeckNameAndSavedCount() {
        setCurrentUser(21L);
        when(flashcardService.createFlashcardSet(any(), eq(21L)))
                .thenReturn(List.of(card(1L), card(2L), card(3L)));
        ManagerFlashcardSetForm form = validSet();
        form.setDeckName(" Deck N5 ");
        ExtendedModelMap model = new ExtendedModelMap();
        RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();

        String view = controller.createFlashcardSet(form, bindingResult(form), principal("manager@jeps.vn"),
                new MockHttpSession(), model, redirect);

        assertEquals("redirect:/manager/flashcards", view);
        assertEquals("Đã tạo bộ thẻ “Deck N5” gồm 3 flashcard.",
                redirect.getFlashAttributes().get("flashcardSuccess"));
        verify(flashcardService).createFlashcardSet(form, 21L);
    }

    @Test
    void utc007_createResolvesTheCreatorByUsernameWhenEmailLookupMisses() {
        User user = user(22L);
        when(userRepository.findByEmailIgnoreCase("manager01")).thenReturn(Optional.empty());
        when(userRepository.findByUsername("manager01")).thenReturn(Optional.of(user));
        when(flashcardService.createFlashcardSet(any(), eq(22L))).thenReturn(List.of(card(1L)));
        ManagerFlashcardSetForm form = validSet();

        controller.createFlashcardSet(form, bindingResult(form), principal("manager01"),
                new MockHttpSession(), new ExtendedModelMap(), new RedirectAttributesModelMap());

        verify(flashcardService).createFlashcardSet(form, 22L);
    }

    @Test
    void utc008_createUsesSessionIdentityWhenPrincipalIsUnavailable() {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("CURRENT_LEARNER_ID", 33L);
        ManagerFlashcardSetForm form = validSet();
        when(flashcardService.createFlashcardSet(any(), eq(33L))).thenReturn(List.of(card(1L)));

        String view = controller.createFlashcardSet(form, bindingResult(form), null, session,
                new ExtendedModelMap(), new RedirectAttributesModelMap());

        assertEquals("redirect:/manager/flashcards", view);
        verify(flashcardService).createFlashcardSet(form, 33L);
    }

    @Test
    void utc009_createShowsAnErrorWhenCurrentUserCannotBeResolved() {
        ManagerFlashcardSetForm form = validSet();
        BeanPropertyBindingResult errors = bindingResult(form);

        String view = controller.createFlashcardSet(form, errors, null, new MockHttpSession(),
                new ExtendedModelMap(), new RedirectAttributesModelMap());

        assertEquals("pages/manager/flashcard/manager-flashcard-create", view);
        assertTrue(errors.getGlobalErrors().stream()
                .anyMatch(error -> error.getDefaultMessage().contains("Không xác định được tài khoản")));
        verify(flashcardService, never()).createFlashcardSet(any(), anyLong());
    }

    @Test
    void utc010_createBindingErrorsReturnTheCreateViewWithoutSaving() {
        ManagerFlashcardSetForm form = validSet();
        BeanPropertyBindingResult errors = bindingResult(form);
        errors.reject("form.invalid", "invalid form");

        String view = controller.createFlashcardSet(form, errors, null, new MockHttpSession(),
                new ExtendedModelMap(), new RedirectAttributesModelMap());

        assertEquals("pages/manager/flashcard/manager-flashcard-create", view);
        verify(flashcardService, never()).createFlashcardSet(any(), anyLong());
    }

    @Test
    void utc011_createDisplaysServiceValidationErrors() {
        ManagerFlashcardSetForm form = validSet();
        BeanPropertyBindingResult errors = bindingResult(form);
        when(flashcardService.createFlashcardSet(any(), anyLong()))
                .thenThrow(new IllegalArgumentException("Bài học đã chọn không tồn tại. Vui lòng chọn lại."));
        setCurrentUser(21L);

        String view = controller.createFlashcardSet(form, errors, principal("manager@jeps.vn"),
                new MockHttpSession(), new ExtendedModelMap(), new RedirectAttributesModelMap());

        assertEquals("pages/manager/flashcard/manager-flashcard-create", view);
        assertTrue(errors.getGlobalErrors().stream()
                .anyMatch(error -> error.getDefaultMessage().contains("Bài học đã chọn")));
    }

    @Test
    void utc012_createDisplaysDatabaseErrors() {
        ManagerFlashcardSetForm form = validSet();
        BeanPropertyBindingResult errors = bindingResult(form);
        setCurrentUser(21L);
        when(flashcardService.createFlashcardSet(any(), eq(21L)))
                .thenThrow(new DataAccessResourceFailureException("database unavailable"));

        String view = controller.createFlashcardSet(form, errors, principal("manager@jeps.vn"),
                new MockHttpSession(), new ExtendedModelMap(), new RedirectAttributesModelMap());

        assertEquals("pages/manager/flashcard/manager-flashcard-create", view);
        assertTrue(errors.getGlobalErrors().stream()
                .anyMatch(error -> error.getDefaultMessage().startsWith("Không thể lưu bộ thẻ vào database.")));
    }

    @Test
    void utc013_editFlashcardPrefillsTheLegacySingleCardForm() {
        ManagerFlashcard flashcard = card(7L);
        flashcard.setVocabulary("水");
        flashcard.setReading("みず");
        flashcard.setJlptLevel("N5");
        flashcard.setCustomDeckName("Deck");
        flashcard.setCustom(true);
        when(flashcardService.findFlashcard(7L)).thenReturn(Optional.of(flashcard));
        when(flashcardService.findFlashcardDecks()).thenReturn(List.of());
        when(flashcardService.findLessons()).thenReturn(List.of());
        ExtendedModelMap model = new ExtendedModelMap();

        String view = controller.editFlashcard(7L, model, new RedirectAttributesModelMap());

        assertEquals("pages/manager/flashcard/manager-flashcards", view);
        ManagerFlashcardForm form = (ManagerFlashcardForm) model.getAttribute("flashcardForm");
        assertEquals(7L, form.getFlashcardId());
        assertEquals("水", form.getVocabulary());
        assertEquals("みず", form.getReading());
        assertEquals("N5", form.getJlptLevel());
        assertEquals("Deck", form.getCustomDeckName());
        assertTrue(form.isCustom());
    }

    @Test
    void utc014_editUnknownFlashcardRedirectsWithError() {
        when(flashcardService.findFlashcard(404L)).thenReturn(Optional.empty());
        RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();

        String view = controller.editFlashcard(404L, new ExtendedModelMap(), redirect);

        assertEquals("redirect:/manager/flashcards", view);
        assertEquals("Không tìm thấy flashcard cần cập nhật.", redirect.getFlashAttributes().get("flashcardError"));
    }

    @Test
    void utc015_editFlashcardRedirectsWhenStorageFails() {
        when(flashcardService.findFlashcard(7L))
                .thenThrow(new DataAccessResourceFailureException("database unavailable"));
        RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();

        String view = controller.editFlashcard(7L, new ExtendedModelMap(), redirect);

        assertEquals("redirect:/manager/flashcards", view);
        assertTrue(((String) redirect.getFlashAttributes().get("flashcardError"))
                .startsWith("Không thể đọc flashcard cần sửa từ database."));
    }

    @Test
    void utc016_updateFlashcardRedirectsWithSuccessAndSetsThePathIdOnTheForm() {
        ManagerFlashcardForm form = validCardForm();
        RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();

        String view = controller.updateFlashcard(7L, form, bindingResult(form),
                new ExtendedModelMap(), redirect);

        assertEquals("redirect:/manager/flashcards", view);
        assertEquals(7L, form.getFlashcardId());
        assertEquals("Đã cập nhật flashcard.", redirect.getFlashAttributes().get("flashcardSuccess"));
        verify(flashcardService).updateFlashcard(7L, form);
    }

    @Test
    void utc017_updateBindingErrorsReturnTheListWithoutCallingService() {
        ManagerFlashcardForm form = validCardForm();
        BeanPropertyBindingResult errors = bindingResult(form);
        errors.reject("form.invalid", "invalid form");
        when(flashcardService.findFlashcardDecks()).thenReturn(List.of());
        when(flashcardService.findLessons()).thenReturn(List.of());

        String view = controller.updateFlashcard(7L, form, errors,
                new ExtendedModelMap(), new RedirectAttributesModelMap());

        assertEquals("pages/manager/flashcard/manager-flashcards", view);
        assertEquals(7L, form.getFlashcardId());
        verify(flashcardService, never()).updateFlashcard(anyLong(), any());
    }

    @Test
    void utc018_updateDisplaysServiceValidationErrors() {
        ManagerFlashcardForm form = validCardForm();
        BeanPropertyBindingResult errors = bindingResult(form);
        when(flashcardService.updateFlashcard(eq(7L), any()))
                .thenThrow(new IllegalArgumentException("Flashcard đã bị xóa hoặc không còn tồn tại."));
        when(flashcardService.findFlashcardDecks()).thenReturn(List.of());
        when(flashcardService.findLessons()).thenReturn(List.of());

        String view = controller.updateFlashcard(7L, form, errors,
                new ExtendedModelMap(), new RedirectAttributesModelMap());

        assertEquals("pages/manager/flashcard/manager-flashcards", view);
        assertTrue(errors.getGlobalErrors().stream()
                .anyMatch(error -> error.getDefaultMessage().contains("đã bị xóa")));
    }

    @Test
    void utc019_updateDisplaysDatabaseErrors() {
        ManagerFlashcardForm form = validCardForm();
        BeanPropertyBindingResult errors = bindingResult(form);
        when(flashcardService.updateFlashcard(eq(7L), any()))
                .thenThrow(new DataAccessResourceFailureException("database unavailable"));
        when(flashcardService.findFlashcardDecks()).thenReturn(List.of());
        when(flashcardService.findLessons()).thenReturn(List.of());

        String view = controller.updateFlashcard(7L, form, errors,
                new ExtendedModelMap(), new RedirectAttributesModelMap());

        assertEquals("pages/manager/flashcard/manager-flashcards", view);
        assertTrue(errors.getGlobalErrors().stream()
                .anyMatch(error -> error.getDefaultMessage().startsWith("Không thể cập nhật flashcard")));
    }

    private void setCurrentUser(long id) {
        User currentUser = user(id);
        when(userRepository.findByEmailIgnoreCase("manager@jeps.vn")).thenReturn(Optional.of(currentUser));
    }

    private User user(long id) {
        User user = org.mockito.Mockito.mock(User.class);
        when(user.getId()).thenReturn(id);
        return user;
    }

    private Lesson lesson(long id, String title) {
        Lesson lesson = org.mockito.Mockito.mock(Lesson.class);
        when(lesson.getId()).thenReturn(id);
        when(lesson.getTitle()).thenReturn(title);
        return lesson;
    }

    private Principal principal(String name) {
        return () -> name;
    }

    private ManagerFlashcardSetForm validSet() {
        ManagerFlashcardSetForm form = new ManagerFlashcardSetForm();
        form.setDeckName("Deck");
        form.setLessonId(5L);
        form.setCards(List.of());
        return form;
    }

    private ManagerFlashcardForm validCardForm() {
        ManagerFlashcardForm form = new ManagerFlashcardForm();
        form.setLessonId(5L);
        form.setVocabulary("学校");
        form.setMeaning("trường học");
        return form;
    }

    private ManagerFlashcard card(long id) {
        ManagerFlashcard card = new ManagerFlashcard();
        card.setFlashcardId(id);
        card.setLessonId(5L);
        card.setVocabulary("学校");
        card.setMeaning("trường học");
        card.setFrontContent("学校");
        card.setBackContent("trường học");
        return card;
    }

    private <T> BeanPropertyBindingResult bindingResult(T form) {
        return new BeanPropertyBindingResult(form, "form");
    }
}
