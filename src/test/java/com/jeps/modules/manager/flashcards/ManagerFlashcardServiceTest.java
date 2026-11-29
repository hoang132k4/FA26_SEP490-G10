package com.jeps.modules.manager.flashcards;

import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.manager.flashcards.dto.ManagerFlashcardSetCardForm;
import com.jeps.modules.manager.flashcards.dto.ManagerFlashcardSetForm;
import com.jeps.modules.manager.flashcards.model.ManagerFlashcard;
import com.jeps.modules.manager.flashcards.repository.ManagerFlashcardRepository;
import com.jeps.modules.manager.flashcards.service.ManagerFlashcardService;
import com.jeps.modules.manager.flashcards.dto.ManagerFlashcardForm;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Sort;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ManagerFlashcardServiceTest {

    @Mock
    private ManagerFlashcardRepository flashcardRepository;

    @Mock
    private LessonRepository lessonRepository;

    @InjectMocks
    private ManagerFlashcardService flashcardService;

    @Test
    void utc001_findFlashcardsReturnsRepositoryRows() {
        ManagerFlashcard card = storedCard(3L, "学生", "học sinh");
        when(flashcardRepository.findAll()).thenReturn(List.of(card));

        assertEquals(List.of(card), flashcardService.findFlashcards());
    }

    @Test
    void utc002_findFlashcardsReturnsAnEmptyListWhenTheTableIsEmpty() {
        when(flashcardRepository.findAll()).thenReturn(List.of());

        assertTrue(flashcardService.findFlashcards().isEmpty());
    }

    @Test
    void utc003_findLessonsRequestsAscendingIdOrder() {
        when(lessonRepository.findAll(any(Sort.class))).thenReturn(List.of());

        assertTrue(flashcardService.findLessons().isEmpty());

        verify(lessonRepository).findAll(Sort.by(Sort.Direction.ASC, "id"));
    }

    @Test
    void utc004_findFlashcardReturnsTheMatchingRepositoryRow() {
        ManagerFlashcard card = storedCard(3L, "学生", "học sinh");
        when(flashcardRepository.findById(3L)).thenReturn(Optional.of(card));

        assertEquals(Optional.of(card), flashcardService.findFlashcard(3L));
    }

    @Test
    void utc005_findFlashcardReturnsEmptyForUnknownId() {
        when(flashcardRepository.findById(99L)).thenReturn(Optional.empty());

        assertTrue(flashcardService.findFlashcard(99L).isEmpty());
    }

    @Test
    void utc006_createsAllCardsInQuizletStyleSetWithSharedDeckInformation() {
        ManagerFlashcardSetForm form = validSet();
        form.setDeckName(" N5 Bài 1 ");
        form.setJlptLevel(" N5 ");
        form.getCards().add(card("学生", "がくせい", "học sinh", "学生です。"));
        form.getCards().add(card("先生", null, "giáo viên", " "));
        when(lessonRepository.existsById(12L)).thenReturn(true);
        when(flashcardRepository.insertAll(any()))
                .thenAnswer(invocation -> invocation.getArgument(0));

        var savedCards = flashcardService.createFlashcardSet(form, 34L);

        assertEquals(2, savedCards.size());
        ArgumentCaptor<List<ManagerFlashcard>> captor = ArgumentCaptor.forClass(List.class);
        verify(flashcardRepository).insertAll(captor.capture());
        for (ManagerFlashcard saved : captor.getValue()) {
            assertEquals(12L, saved.getLessonId());
            assertEquals(34L, saved.getCreatorId());
            assertEquals("N5 Bài 1", saved.getCustomDeckName());
            assertEquals("N5", saved.getJlptLevel());
            assertEquals("NEW", saved.getReviewStatus());
            assertEquals(saved.getVocabulary(), saved.getFrontContent());
            assertEquals(saved.getMeaning(), saved.getBackContent());
            assertTrue(saved.isCustom());
        }
        assertEquals("がくせい", savedCards.get(0).getReading());
        assertEquals("学生です。", savedCards.get(0).getExampleSentence());
        assertNull(savedCards.get(1).getExampleSentence());
    }

    @Test
    void utc007_createFlashcardSetStoresBlankJlptLevelAsNull() {
        ManagerFlashcardSetForm form = validSet();
        form.setJlptLevel("  ");
        form.getCards().add(card("水", null, "nước", null));
        when(lessonRepository.existsById(12L)).thenReturn(true);
        when(flashcardRepository.insertAll(any()))
                .thenAnswer(invocation -> invocation.getArgument(0));

        List<ManagerFlashcard> saved = flashcardService.createFlashcardSet(form, 34L);

        assertEquals(1, saved.size());
        assertNull(saved.get(0).getJlptLevel());
    }

    @Test
    void utc008_createFlashcardSetAcceptsOneCard() {
        ManagerFlashcardSetForm form = validSet();
        form.getCards().add(card("水", null, "nước", null));
        when(lessonRepository.existsById(12L)).thenReturn(true);
        when(flashcardRepository.insertAll(any()))
                .thenAnswer(invocation -> invocation.getArgument(0));

        assertEquals(1, flashcardService.createFlashcardSet(form, 34L).size());
        verify(flashcardRepository).insertAll(any());
    }

    @Test
    void utc009_refusesToCreateSetWithoutLessonId() {
        ManagerFlashcardSetForm form = validSet();
        form.setLessonId(null);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> flashcardService.createFlashcardSet(form, 34L));

        assertEquals("Bài học đã chọn không tồn tại. Vui lòng chọn lại.", exception.getMessage());
        verify(flashcardRepository, never()).insertAll(any());
    }

    @Test
    void newSetStartsWithOneRequiredCard() {
        assertEquals(1, new ManagerFlashcardSetForm().getCards().size());
    }

    @Test
    void updatesSetCardsAndDeletesCardsRemovedFromTheForm() {
        ManagerFlashcard existing = storedCard(51L, "学生", "học sinh");
        ManagerFlashcard removed = storedCard(52L, "先生", "giáo viên");
        ManagerFlashcardSetForm form = validSet();
        form.setDeckName("Bộ mới");
        form.getCards().add(card("学生", "がくせい", "học sinh đã sửa", null));
        form.getCards().get(0).setFlashcardId(51L);
        form.getCards().add(card("日本語", null, "tiếng Nhật", null));
        when(flashcardRepository.findDeckCards(51L)).thenReturn(List.of(existing, removed));
        when(lessonRepository.existsById(12L)).thenReturn(true);
        when(flashcardRepository.update(existing)).thenReturn(true);
        when(flashcardRepository.delete(52L)).thenReturn(true);
        when(flashcardRepository.insertAll(any()))
                .thenAnswer(invocation -> invocation.getArgument(0));

        int savedCount = flashcardService.updateFlashcardSet(51L, form);

        assertEquals(2, savedCount);
        assertEquals("học sinh đã sửa", existing.getMeaning());
        assertEquals("Bộ mới", existing.getCustomDeckName());
        verify(flashcardRepository).delete(52L);
        ArgumentCaptor<List<ManagerFlashcard>> newCards = ArgumentCaptor.forClass(List.class);
        verify(flashcardRepository).insertAll(newCards.capture());
        assertEquals(1, newCards.getValue().size());
        assertEquals("日本語", newCards.getValue().get(0).getVocabulary());
    }

    @Test
    void refusesCardIdsThatBelongToAnotherDeck() {
        ManagerFlashcardSetForm form = validSet();
        form.getCards().add(card("単語", null, "meaning", null));
        form.getCards().get(0).setFlashcardId(999L);
        when(lessonRepository.existsById(12L)).thenReturn(true);
        when(flashcardRepository.findDeckCards(51L)).thenReturn(List.of(storedCard(51L, "学生", "học sinh")));

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> flashcardService.updateFlashcardSet(51L, form));

        assertEquals("Flashcard không thuộc bộ thẻ này.", exception.getMessage());
        verify(flashcardRepository, never()).update(any());
        verify(flashcardRepository, never()).delete(51L);
        verify(flashcardRepository, never()).insertAll(any());
    }

    @Test
    void refusesDuplicateIdsWithinAnEditedDeck() {
        ManagerFlashcardSetForm form = validSet();
        form.getCards().add(card("学生", null, "học sinh", null));
        form.getCards().add(card("学校", null, "trường học", null));
        form.getCards().get(0).setFlashcardId(51L);
        form.getCards().get(1).setFlashcardId(51L);
        when(flashcardRepository.findDeckCards(51L)).thenReturn(List.of(storedCard(51L, "学生", "học sinh")));
        when(lessonRepository.existsById(12L)).thenReturn(true);
        when(flashcardRepository.update(any())).thenReturn(true);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> flashcardService.updateFlashcardSet(51L, form));

        assertEquals("Flashcard không thuộc bộ thẻ này.", exception.getMessage());
        verify(flashcardRepository).update(any());
        verify(flashcardRepository, never()).delete(51L);
        verify(flashcardRepository, never()).insertAll(any());
    }

    @Test
    void acceptsExactlyTwoHundredCardsInAnEditedDeck() {
        ManagerFlashcardSetForm form = validSet();
        ManagerFlashcardSetCardForm retained = card("学生", null, "học sinh", null);
        retained.setFlashcardId(51L);
        form.getCards().add(retained);
        for (int i = 1; i < 200; i++) {
            form.getCards().add(card("語彙" + i, null, "meaning" + i, null));
        }
        when(flashcardRepository.findDeckCards(51L)).thenReturn(List.of(storedCard(51L, "学生", "học sinh")));
        when(lessonRepository.existsById(12L)).thenReturn(true);
        when(flashcardRepository.update(any())).thenReturn(true);
        when(flashcardRepository.insertAll(any()))
                .thenAnswer(invocation -> invocation.getArgument(0));

        int savedCount = flashcardService.updateFlashcardSet(51L, form);

        assertEquals(200, savedCount);
        ArgumentCaptor<List<ManagerFlashcard>> newCards = ArgumentCaptor.forClass(List.class);
        verify(flashcardRepository).insertAll(newCards.capture());
        assertEquals(199, newCards.getValue().size());
    }

    @Test
    void rejectsMoreThanTwoHundredCardsBeforeCheckingLessonOrWriting() {
        ManagerFlashcardSetForm form = validSet();
        form.getCards().clear();
        for (int i = 0; i < 201; i++) {
            form.getCards().add(card("語彙" + i, null, "meaning" + i, null));
        }
        when(flashcardRepository.findDeckCards(51L)).thenReturn(List.of(storedCard(51L, "学生", "học sinh")));

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> flashcardService.updateFlashcardSet(51L, form));

        assertEquals("Mỗi bộ thẻ tối đa 200 flashcard.", exception.getMessage());
        verify(lessonRepository, never()).existsById(any());
        verify(flashcardRepository, never()).update(any());
        verify(flashcardRepository, never()).delete(51L);
        verify(flashcardRepository, never()).insertAll(any());
    }

    @Test
    void updateSetRejectsUnknownDeck() {
        when(flashcardRepository.findDeckCards(999L)).thenReturn(List.of());

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> flashcardService.updateFlashcardSet(999L, validSet()));

        assertEquals("Không tìm thấy bộ thẻ cần cập nhật.", exception.getMessage());
        verify(lessonRepository, never()).existsById(any());
        verify(flashcardRepository, never()).update(any());
    }

    @Test
    void updateSetRequiresAtLeastOneCard() {
        ManagerFlashcardSetForm form = validSet();
        form.setCards(List.of());
        when(flashcardRepository.findDeckCards(51L)).thenReturn(List.of(storedCard(51L, "学生", "học sinh")));

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> flashcardService.updateFlashcardSet(51L, form));

        assertEquals("Bộ thẻ cần có ít nhất một thẻ.", exception.getMessage());
        verify(lessonRepository, never()).existsById(any());
        verify(flashcardRepository, never()).update(any());
    }

    @Test
    void updateSetRejectsNullCardEntries() {
        ManagerFlashcardSetForm form = validSet();
        form.getCards().add(null);
        when(flashcardRepository.findDeckCards(51L)).thenReturn(List.of(storedCard(51L, "学生", "học sinh")));
        when(lessonRepository.existsById(12L)).thenReturn(true);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> flashcardService.updateFlashcardSet(51L, form));

        assertEquals("Thông tin flashcard không hợp lệ.", exception.getMessage());
        verify(flashcardRepository, never()).update(any());
        verify(flashcardRepository, never()).delete(51L);
    }

    @Test
    void updateSetRejectsAnExistingCardThatWasDeletedConcurrently() {
        ManagerFlashcardSetForm form = validSet();
        form.getCards().add(card("学生", null, "học sinh", null));
        form.getCards().get(0).setFlashcardId(51L);
        when(flashcardRepository.findDeckCards(51L)).thenReturn(List.of(storedCard(51L, "学生", "học sinh")));
        when(lessonRepository.existsById(12L)).thenReturn(true);
        when(flashcardRepository.update(any())).thenReturn(false);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> flashcardService.updateFlashcardSet(51L, form));

        assertEquals("Flashcard đã bị xóa hoặc không còn tồn tại.", exception.getMessage());
        verify(flashcardRepository, never()).delete(51L);
        verify(flashcardRepository, never()).insertAll(any());
    }

    @Test
    void updateSetRejectsADeletedRemovedCard() {
        ManagerFlashcardSetForm form = validSet();
        form.getCards().add(card("学生", null, "học sinh", null));
        form.getCards().get(0).setFlashcardId(51L);
        when(flashcardRepository.findDeckCards(51L)).thenReturn(List.of(
                storedCard(51L, "学生", "học sinh"), storedCard(52L, "先生", "giáo viên")));
        when(lessonRepository.existsById(12L)).thenReturn(true);
        when(flashcardRepository.update(any())).thenReturn(true);
        when(flashcardRepository.delete(52L)).thenReturn(false);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> flashcardService.updateFlashcardSet(51L, form));

        assertEquals("Flashcard đã bị xóa hoặc không còn tồn tại.", exception.getMessage());
        verify(flashcardRepository).delete(52L);
        verify(flashcardRepository, never()).insertAll(any());
    }

    @Test
    void utc010_refusesToCreateSetForMissingLesson() {
        when(lessonRepository.existsById(12L)).thenReturn(false);

        assertThrows(IllegalArgumentException.class,
                () -> flashcardService.createFlashcardSet(validSet(), 34L));
    }

    @Test
    void utc011_refusesToCreateSetWithBlankDeckName() {
        ManagerFlashcardSetForm form = validSet();
        form.setDeckName(" ");
        when(lessonRepository.existsById(12L)).thenReturn(true);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> flashcardService.createFlashcardSet(form, 34L));

        assertEquals("Tên bộ thẻ không được để trống.", exception.getMessage());
        verify(flashcardRepository, never()).insertAll(any());
    }

    @Test
    void utc012_refusesToCreateSetWithBlankTerm() {
        ManagerFlashcardSetForm form = validSet();
        form.getCards().add(card(" ", null, "nước", null));
        when(lessonRepository.existsById(12L)).thenReturn(true);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> flashcardService.createFlashcardSet(form, 34L));

        assertEquals("Thuật ngữ không được để trống.", exception.getMessage());
        verify(flashcardRepository, never()).insertAll(any());
    }

    @Test
    void utc013_refusesToCreateSetWithMissingDefinition() {
        ManagerFlashcardSetForm form = validSet();
        form.getCards().add(card("水", null, null, null));
        when(lessonRepository.existsById(12L)).thenReturn(true);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> flashcardService.createFlashcardSet(form, 34L));

        assertEquals("Định nghĩa không được để trống.", exception.getMessage());
        verify(flashcardRepository, never()).insertAll(any());
    }

    @Test
    void utc014_invalidLaterCardPreventsTheWholeSetFromBeingInserted() {
        ManagerFlashcardSetForm form = validSet();
        form.getCards().add(card("水", null, "nước", null));
        form.getCards().add(card("", null, "lửa", null));
        when(lessonRepository.existsById(12L)).thenReturn(true);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> flashcardService.createFlashcardSet(form, 34L));

        assertEquals("Thuật ngữ không được để trống.", exception.getMessage());
        verify(flashcardRepository, never()).insertAll(any());
    }

    @Test
    void utc015_updatesAnExistingCardWithTrimmedFields() {
        ManagerFlashcard existing = storedCard(7L, "学校", "trường học");
        ManagerFlashcardForm form = validCardForm();
        form.setLessonId(6L);
        form.setVocabulary(" 学校 ");
        form.setReading(" がっこう ");
        form.setMeaning(" học trường ");
        form.setFrontContent(" Front ");
        form.setBackContent(" Back ");
        form.setExampleSentence(" ");
        form.setJlptLevel(" N4 ");
        form.setReviewStatus(" LEARNING ");
        form.setCustomDeckName(" Deck A ");
        form.setCustom(true);
        when(flashcardRepository.findById(7L)).thenReturn(Optional.of(existing));
        when(lessonRepository.existsById(6L)).thenReturn(true);
        when(flashcardRepository.update(existing)).thenReturn(true);

        ManagerFlashcard updated = flashcardService.updateFlashcard(7L, form);

        assertEquals("学校", updated.getVocabulary());
        assertEquals("がっこう", updated.getReading());
        assertEquals("học trường", updated.getMeaning());
        assertEquals("Front", updated.getFrontContent());
        assertEquals("Back", updated.getBackContent());
        assertTrue(updated.getExampleSentence() == null);
        assertEquals("N4", updated.getJlptLevel());
        assertEquals("LEARNING", updated.getReviewStatus());
        assertEquals("Deck A", updated.getCustomDeckName());
        assertTrue(updated.isCustom());
        assertEquals(6L, updated.getLessonId());
        verify(flashcardRepository).update(existing);
    }

    @Test
    void utc016_updateFlashcardRejectsUnknownFlashcardId() {
        when(flashcardRepository.findById(404L)).thenReturn(Optional.empty());

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> flashcardService.updateFlashcard(404L, validCardForm()));

        assertEquals("Không tìm thấy flashcard cần cập nhật.", exception.getMessage());
        verify(lessonRepository, never()).existsById(any());
        verify(flashcardRepository, never()).update(any());
    }

    @Test
    void utc017_updateFlashcardRejectsMissingLesson() {
        when(flashcardRepository.findById(7L))
                .thenReturn(Optional.of(storedCard(7L, "学校", "trường học")));
        when(lessonRepository.existsById(404L)).thenReturn(false);
        ManagerFlashcardForm form = validCardForm();
        form.setLessonId(404L);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> flashcardService.updateFlashcard(7L, form));

        assertEquals("Bài học đã chọn không tồn tại. Vui lòng chọn lại.", exception.getMessage());
        verify(flashcardRepository, never()).update(any());
    }

    @Test
    void utc018_updateFlashcardRejectsBlankVocabulary() {
        when(flashcardRepository.findById(7L))
                .thenReturn(Optional.of(storedCard(7L, "学校", "trường học")));
        when(lessonRepository.existsById(6L)).thenReturn(true);
        ManagerFlashcardForm form = validCardForm();
        form.setVocabulary(" ");

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> flashcardService.updateFlashcard(7L, form));

        assertEquals("Từ vựng không được để trống.", exception.getMessage());
        verify(flashcardRepository, never()).update(any());
    }

    @Test
    void utc019_updateFlashcardRejectsBlankMeaning() {
        when(flashcardRepository.findById(7L))
                .thenReturn(Optional.of(storedCard(7L, "学校", "trường học")));
        when(lessonRepository.existsById(6L)).thenReturn(true);
        ManagerFlashcardForm form = validCardForm();
        form.setMeaning("");

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> flashcardService.updateFlashcard(7L, form));

        assertEquals("Nghĩa của từ không được để trống.", exception.getMessage());
        verify(flashcardRepository, never()).update(any());
    }

    @Test
    void utc020_updateFlashcardRejectsRepositoryUpdateWhenRowWasDeleted() {
        when(flashcardRepository.findById(7L))
                .thenReturn(Optional.of(storedCard(7L, "学校", "trường học")));
        when(lessonRepository.existsById(6L)).thenReturn(true);
        when(flashcardRepository.update(any())).thenReturn(false);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> flashcardService.updateFlashcard(7L, validCardForm()));

        assertEquals("Flashcard đã bị xóa hoặc không còn tồn tại.", exception.getMessage());
    }

    @Test
    void utc021_updateFlashcardCanClearTheCustomFlag() {
        ManagerFlashcard existing = storedCard(7L, "学校", "trường học");
        ManagerFlashcardForm form = validCardForm();
        form.setCustom(false);
        when(flashcardRepository.findById(7L)).thenReturn(Optional.of(existing));
        when(lessonRepository.existsById(6L)).thenReturn(true);
        when(flashcardRepository.update(existing)).thenReturn(true);

        ManagerFlashcard updated = flashcardService.updateFlashcard(7L, form);

        assertFalse(updated.isCustom());
        verify(flashcardRepository).update(existing);
    }

    private ManagerFlashcardSetForm validSet() {
        ManagerFlashcardSetForm form = new ManagerFlashcardSetForm();
        form.setDeckName(" Từ vựng N5 ");
        form.setLessonId(12L);
        form.setJlptLevel("N5");
        form.setCards(new java.util.ArrayList<>());
        return form;
    }

    private ManagerFlashcardSetCardForm card(String vocabulary, String reading, String meaning, String example) {
        ManagerFlashcardSetCardForm card = new ManagerFlashcardSetCardForm();
        card.setVocabulary(vocabulary);
        card.setReading(reading);
        card.setMeaning(meaning);
        card.setExampleSentence(example);
        return card;
    }

    private ManagerFlashcardForm validCardForm() {
        ManagerFlashcardForm form = new ManagerFlashcardForm();
        form.setLessonId(6L);
        form.setVocabulary("学校");
        form.setReading("がっこう");
        form.setMeaning("trường học");
        form.setFrontContent("学校");
        form.setBackContent("trường học");
        form.setExampleSentence("学校です。");
        form.setJlptLevel("N5");
        form.setReviewStatus("NEW");
        form.setCustomDeckName("Deck");
        form.setCustom(true);
        return form;
    }

    private ManagerFlashcard storedCard(long id, String vocabulary, String meaning) {
        ManagerFlashcard card = new ManagerFlashcard();
        card.setFlashcardId(id);
        card.setLessonId(12L);
        card.setVocabulary(vocabulary);
        card.setMeaning(meaning);
        card.setFrontContent(vocabulary);
        card.setBackContent(meaning);
        card.setJlptLevel("N5");
        card.setReviewStatus("NEW");
        card.setCreatorId(34L);
        card.setCustomDeckName("Từ vựng N5");
        card.setCustom(true);
        return card;
    }
}
