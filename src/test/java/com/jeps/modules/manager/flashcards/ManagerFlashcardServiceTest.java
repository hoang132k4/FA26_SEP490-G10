package com.jeps.modules.manager.flashcards;

import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.manager.flashcards.dto.ManagerFlashcardSetCardForm;
import com.jeps.modules.manager.flashcards.dto.ManagerFlashcardSetForm;
import com.jeps.modules.manager.flashcards.model.ManagerFlashcard;
import com.jeps.modules.manager.flashcards.repository.ManagerFlashcardRepository;
import com.jeps.modules.manager.flashcards.service.ManagerFlashcardService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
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
    void createsAllCardsInQuizletStyleSetWithSharedDeckInformation() {
        ManagerFlashcardSetForm form = validSet();
        form.getCards().add(card("学生", "がくせい", "học sinh", null));
        form.getCards().add(card("先生", "せんせい", "giáo viên", "先生です。"));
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
            assertEquals("Từ vựng N5", saved.getCustomDeckName());
            assertEquals("N5", saved.getJlptLevel());
            assertEquals("NEW", saved.getReviewStatus());
            assertEquals(saved.getVocabulary(), saved.getFrontContent());
            assertEquals(saved.getMeaning(), saved.getBackContent());
            assertEquals(true, saved.isCustom());
        }
        assertEquals("がくせい", savedCards.get(0).getReading());
        assertEquals("先生です。", savedCards.get(1).getExampleSentence());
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
    void refusesToCreateSetForMissingLesson() {
        when(lessonRepository.existsById(12L)).thenReturn(false);

        assertThrows(IllegalArgumentException.class,
                () -> flashcardService.createFlashcardSet(validSet(), 34L));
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
