package com.jeps.unittest;

import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.manager.flashcards.dto.ManagerFlashcardForm;
import com.jeps.modules.manager.flashcards.dto.ManagerFlashcardSetCardForm;
import com.jeps.modules.manager.flashcards.dto.ManagerFlashcardSetForm;
import com.jeps.modules.manager.flashcards.model.ManagerFlashcard;
import com.jeps.modules.manager.flashcards.repository.ManagerFlashcardRepository;
import com.jeps.modules.manager.flashcards.service.ManagerFlashcardService;
import com.jeps.unittest.support.Fx;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.Sort;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Report 5.1 – sheet ManagerFlashcardService. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ManagerFlashcardServiceTest {

    @Mock ManagerFlashcardRepository repo;
    @Mock LessonRepository lessons;
    ManagerFlashcardService service;

    @BeforeEach
    void setUp() {
        service = new ManagerFlashcardService(repo, lessons);
        Lesson sampleLesson = Lesson.builder()
                .title("Bài 5")
                .sectionName("Chương 1")
                .skillType("VOCABULARY")
                .orderIndex(1)
                .durationMinutes(20)
                .status("ACTIVE")
                .build();
        sampleLesson.setId(5L);
        when(lessons.existsById(5L)).thenReturn(true);
        when(lessons.existsById(6L)).thenReturn(true);
        when(lessons.findById(5L)).thenReturn(Optional.of(sampleLesson));
        when(lessons.save(any(Lesson.class))).thenAnswer(inv -> {
            Lesson l = inv.getArgument(0);
            l.setId(50L);
            return l;
        });
        when(repo.findById(anyLong())).thenReturn(Optional.empty());
        when(repo.findDeckCards(anyLong())).thenReturn(List.of());
        when(repo.insertAll(any())).thenAnswer(i -> i.getArgument(0));
        when(repo.update(any())).thenReturn(true);
        when(repo.delete(anyLong())).thenReturn(true);
    }

    private static ManagerFlashcard card(long id, String vocab, String meaning) {
        ManagerFlashcard c = new ManagerFlashcard();
        c.setFlashcardId(id);
        c.setLessonId(5L);
        c.setVocabulary(vocab);
        c.setMeaning(meaning);
        c.setCreatorId(11L);
        c.setCreatorRole("MANAGER");
        c.setCustom(true);
        return c;
    }

    private static ManagerFlashcardSetCardForm cardForm(Long id, String term, String reading, String definition, String example) {
        ManagerFlashcardSetCardForm f = new ManagerFlashcardSetCardForm();
        f.setFlashcardId(id);
        f.setVocabulary(term);
        f.setReading(reading);
        f.setMeaning(definition);
        f.setExampleSentence(example);
        return f;
    }

    private static ManagerFlashcardSetForm setForm(String deck, Long lessonId, String level, ManagerFlashcardSetCardForm... cards) {
        ManagerFlashcardSetForm f = new ManagerFlashcardSetForm();
        f.setDeckName(deck);
        f.setLessonId(lessonId);
        f.setJlptLevel(level);
        f.setCards(new ArrayList<>(List.of(cards)));
        return f;
    }

    private static ManagerFlashcardForm form(Long lessonId, String vocab, String meaning) {
        ManagerFlashcardForm f = new ManagerFlashcardForm();
        f.setLessonId(lessonId);
        f.setVocabulary(vocab);
        f.setMeaning(meaning);
        return f;
    }

    @SuppressWarnings("unchecked")
    private List<ManagerFlashcard> inserted() {
        ArgumentCaptor<List<ManagerFlashcard>> c = ArgumentCaptor.forClass(List.class);
        verify(repo).insertAll(c.capture());
        return c.getValue();
    }

    // ---------- reads ----------

    @Test
    @DisplayName("UTC_MFS_001 list flashcards")
    void UTC_MFS_001() {
        ManagerFlashcard c = card(1, "学生", "học sinh");
        when(repo.findAll()).thenReturn(List.of(c));
        assertThat(service.findFlashcards()).containsExactly(c);
    }

    @Test
    @DisplayName("UTC_MFS_002 lessons sorted")
    void UTC_MFS_002() {
        Lesson l = Fx.lesson(5, "Bài 1");
        when(lessons.findAll(Sort.by(Sort.Direction.ASC, "id"))).thenReturn(List.of(l));
        assertThat(service.findLessons()).containsExactly(l);
        verify(lessons).findAll(Sort.by(Sort.Direction.ASC, "id"));
    }

    @Test
    @DisplayName("UTC_MFS_003 find by id")
    void UTC_MFS_003() {
        ManagerFlashcard c = card(3, "水", "nước");
        when(repo.findById(3L)).thenReturn(Optional.of(c));
        assertThat(service.findFlashcard(3L)).contains(c);
    }

    @Test
    @DisplayName("UTC_MFS_004 not found")
    void UTC_MFS_004() {
        assertThat(service.findFlashcard(99L)).isEmpty();
    }

    // ---------- createFlashcardSet ----------

    @Test
    @DisplayName("UTC_MFS_005 create set")
    void UTC_MFS_005() {
        service.createFlashcardSet(setForm(" N5 Bài 1 ", 5L, " N5 ",
                cardForm(null, "学生", "がくせい", "học sinh", "学生です。"),
                cardForm(null, "先生", null, "giáo viên", " ")), 11L);
        List<ManagerFlashcard> cards = inserted();
        assertThat(cards).hasSize(2);
        ManagerFlashcard first = cards.get(0);
        assertThat(first.getFrontContent()).isEqualTo("学生");
        assertThat(first.getBackContent()).isEqualTo("học sinh");
        assertThat(first.getReading()).isEqualTo("がくせい");
        assertThat(first.getJlptLevel()).isEqualTo("N5");
        assertThat(first.getReviewStatus()).isEqualTo("NEW");
        assertThat(first.getCreatorId()).isEqualTo(11L);
        assertThat(first.getCustomDeckName()).isEqualTo("N5 Bài 1");
        assertThat(first.getLessonId()).isEqualTo(50L);
        assertThat(first.isCustom()).isTrue();
        ArgumentCaptor<Lesson> lessonCaptor = ArgumentCaptor.forClass(Lesson.class);
        verify(lessons).save(lessonCaptor.capture());
        assertThat(lessonCaptor.getValue().getTitle()).isEqualTo("Flashcard: N5 Bài 1");
        assertThat(lessonCaptor.getValue().getSectionName()).isEqualTo("Chương 1");
        assertThat(lessonCaptor.getValue().getSkillType()).isEqualTo("VOCABULARY");
        assertThat(cards.get(1).getExampleSentence()).isNull();
        assertThat(cards.get(1).getReading()).isNull();
    }

    @Test
    @DisplayName("UTC_MFS_006 lesson null")
    void UTC_MFS_006() {
        assertThatThrownBy(() -> service.createFlashcardSet(setForm("Deck", null, "N5", cardForm(null, "水", null, "nước", null)), 11L))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Bài học đã chọn không tồn tại. Vui lòng chọn lại.");
        verify(repo, never()).insertAll(any());
    }

    // ---------- updateFlashcard ----------

    @Test
    @DisplayName("UTC_MFS_007 update trims")
    void UTC_MFS_007() {
        when(repo.findById(7L)).thenReturn(Optional.of(card(7, "水", "nước")));
        ManagerFlashcardForm f = form(6L, " 学校 ", " học trường ");
        f.setReading(" がっこう ");
        f.setFrontContent(" 学校 ");
        f.setBackContent(" trường học ");
        f.setExampleSentence(" ");
        f.setJlptLevel(" N4 ");
        f.setReviewStatus(" LEARNING ");
        f.setCustomDeckName(" Deck A ");
        f.setCustom(true);
        ManagerFlashcard r = service.updateFlashcard(7L, f);
        assertThat(r.getLessonId()).isEqualTo(6L);
        assertThat(r.getVocabulary()).isEqualTo("学校");
        assertThat(r.getMeaning()).isEqualTo("học trường");
        assertThat(r.getReading()).isEqualTo("がっこう");
        assertThat(r.getFrontContent()).isEqualTo("学校");
        assertThat(r.getBackContent()).isEqualTo("trường học");
        assertThat(r.getExampleSentence()).isNull();
        assertThat(r.getJlptLevel()).isEqualTo("N4");
        assertThat(r.getReviewStatus()).isEqualTo("LEARNING");
        assertThat(r.getCustomDeckName()).isEqualTo("Deck A");
        verify(repo).update(r);
    }

    @Test
    @DisplayName("UTC_MFS_008 flashcard missing")
    void UTC_MFS_008() {
        assertThatThrownBy(() -> service.updateFlashcard(404L, form(6L, "水", "nước"))).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Không tìm thấy flashcard cần cập nhật.");
        verify(repo, never()).update(any());
    }

    // ---------- flashcard sets ----------

    @Test
    @DisplayName("UTC_MFS_009 find set")
    void UTC_MFS_009() {
        List<ManagerFlashcard> deck = List.of(card(300, "a", "a"), card(301, "b", "b"), card(302, "c", "c"),
                card(303, "d", "d"), card(304, "e", "e"));
        when(repo.findDeckCards(300L)).thenReturn(deck);
        assertThat(service.findFlashcardSet(300L)).hasSize(5).isEqualTo(deck);
    }

    @Test
    @DisplayName("UTC_MFS_010 set missing")
    void UTC_MFS_010() {
        assertThatThrownBy(() -> service.updateFlashcardSet(999L, setForm("Deck", 5L, "N5", cardForm(null, "水", null, "nước", null))))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Không tìm thấy bộ thẻ cần cập nhật.");
    }
}
