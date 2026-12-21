package com.jeps.unittest;

import com.jeps.common.exception.ResourceNotFoundException;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.course.repository.CourseRegistrationRepository;
import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.flashcard.dto.FlashcardRequest;
import com.jeps.modules.flashcard.entity.Flashcard;
import com.jeps.modules.flashcard.entity.UserFlashcardProgress;
import com.jeps.modules.flashcard.repository.FlashcardRepository;
import com.jeps.modules.flashcard.repository.UserFlashcardProgressRepository;
import com.jeps.modules.flashcard.service.FlashcardServiceImpl;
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
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Report 5.1 – sheet LearnerFlashcardService (FlashcardServiceImpl). */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class LearnerFlashcardServiceTest {

    @Mock FlashcardRepository cards;
    @Mock LessonRepository lessons;
    @Mock UserFlashcardProgressRepository progress;
    @Mock CourseRegistrationRepository registrations;
    FlashcardServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new FlashcardServiceImpl(cards, lessons, progress);
        when(cards.save(any(Flashcard.class))).thenAnswer(i -> {
            Flashcard f = i.getArgument(0);
            if (f.getFlashcardId() == null) f.setFlashcardId(900L);
            return f;
        });
    }

    private static Flashcard card(long id, Long creator, String deck, Long lessonId) {
        return Flashcard.builder().flashcardId(id).creatorId(creator).customDeckName(deck).lessonId(lessonId)
                .isCustom(creator != null).vocabulary("語" + id).meaning("nghĩa " + id).jlptLevel("N5").build();
    }

    private static UserFlashcardProgress row(long userId, long cardId, String status) {
        UserFlashcardProgress p = new UserFlashcardProgress();
        p.setUserId(userId);
        p.setFlashcardId(cardId);
        p.setReviewStatus(status);
        return p;
    }

    private static FlashcardRequest req(Long id, String vocab, String meaning, String reading) {
        return FlashcardRequest.builder().flashcardId(id).vocabulary(vocab).meaning(meaning).reading(reading).build();
    }

    @Test
    @DisplayName("UTC_LFS_001 create custom card with defaults")
    void UTC_LFS_001() {
        FlashcardRequest r = FlashcardRequest.builder().vocabulary(" 食べる ").meaning("ăn").frontContent(" ").backContent("")
                .jlptLevel(" ").build();
        Flashcard f = service.createFlashcard(r, 10L);
        assertThat(f.getIsCustom()).isTrue();
        assertThat(f.getCreatorId()).isEqualTo(10L);
        assertThat(f.getFrontContent()).isEqualTo("食べる");
        assertThat(f.getBackContent()).isEqualTo("ăn");
        assertThat(f.getJlptLevel()).isEqualTo("N4");
        assertThat(f.getReviewStatus()).isEqualTo("NEW");
    }

    @Test
    @DisplayName("UTC_LFS_002 create with status DONE")
    void UTC_LFS_002() {
        Flashcard f = service.createFlashcard(FlashcardRequest.builder().vocabulary("飲む").meaning("uống")
                .reviewStatus("DONE").build(), 10L);
        assertThat(f.getReviewStatus()).isEqualTo("NEW");
        verify(progress, never()).upsertStatus(anyLong(), anyLong(), anyString());
    }

    @Test
    @DisplayName("UTC_LFS_003 update card 300")
    void UTC_LFS_003() {
        when(cards.findById(300L)).thenReturn(Optional.of(card(300, 10L, "Deck A", null)));
        Flashcard f = service.updateFlashcard(300L, FlashcardRequest.builder().vocabulary("飲む").meaning(" uống ")
                .reviewStatus("REVIEWING").build(), 10L);
        assertThat(f.getMeaning()).isEqualTo("uống");
        assertThat(f.getReviewStatus()).isEqualTo("REVIEWING");
        verify(progress).upsertStatus(10L, 300L, "REVIEWING");
    }

    @Test
    @DisplayName("UTC_LFS_004 update missing card")
    void UTC_LFS_004() {
        when(cards.findById(999L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.updateFlashcard(999L, new FlashcardRequest(), 10L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Không tìm thấy thẻ Flashcard với ID: 999");
    }

    @Test
    @DisplayName("UTC_LFS_005 private deck of another user")
    void UTC_LFS_005() {
        when(cards.findByCustomDeckName("Deck A")).thenReturn(List.of(card(1, 11L, "Deck A", null)));
        assertThatThrownBy(() -> service.getPracticeFlashcards(null, null, "Deck A", null, 10L))
                .isInstanceOfSatisfying(ResponseStatusException.class, e -> {
                    assertThat(e.getStatusCode().value()).isEqualTo(403);
                    assertThat(e.getReason()).isEqualTo("Bạn không có quyền truy cập bộ thẻ riêng tư này.");
                });
    }

    @Test
    @DisplayName("UTC_LFS_006 enrolled lessons + own cards")
    void UTC_LFS_006() {
        ReflectionTestUtils.setField(service, "courseRegistrationRepository", registrations);
        Course c1 = Fx.course(1, "N5", "N5", "PUBLISHED");
        Course c2 = Fx.course(2, "N4", "N4", "PUBLISHED");
        when(registrations.findByUserIdWithCourse(10L)).thenReturn(List.of(Fx.registration(Fx.user(10, "l@jeps.vn"), c1, "ACTIVE")));
        Lesson l12 = Fx.lesson(12, "Bài 12");
        l12.setCourse(c1);
        Lesson l13 = Fx.lesson(13, "Bài 13");
        l13.setCourse(c2);
        when(lessons.findWithCourseByCourseIds(any())).thenReturn(List.of(l12, l13));
        when(cards.searchFlashcards(null, null, null)).thenReturn(List.of(
                card(1, null, null, 12L), card(2, null, null, 13L), card(3, 10L, "Mine", null), card(4, 11L, "Other", null)));
        assertThat(service.getPracticeFlashcards("ALL", null, null, null, 10L))
                .extracting(Flashcard::getFlashcardId).containsExactlyInAnyOrder(1L, 3L);
    }

    @Test
    @DisplayName("UTC_LFS_007 review status mastered")
    void UTC_LFS_007() {
        when(cards.findById(300L)).thenReturn(Optional.of(card(300, null, null, 12L)));
        assertThat(service.updateReviewStatus(300L, "mastered", 10L).getReviewStatus()).isEqualTo("MASTERED");
        verify(progress).upsertStatus(10L, 300L, "MASTERED");
    }

    @Test
    @DisplayName("UTC_LFS_008 not logged in")
    void UTC_LFS_008() {
        assertThatThrownBy(() -> service.updateReviewStatus(300L, "MASTERED", null))
                .isInstanceOfSatisfying(ResponseStatusException.class, e -> {
                    assertThat(e.getStatusCode().value()).isEqualTo(401);
                    assertThat(e.getReason()).isEqualTo("Vui lòng đăng nhập để lưu tiến độ ôn tập.");
                });
    }

    @Test
    @DisplayName("UTC_LFS_009 statistics")
    void UTC_LFS_009() {
        List<Flashcard> all = new ArrayList<>();
        for (long i = 1; i <= 6; i++) all.add(card(i, 10L, "Mine", null));
        all.add(card(7, 11L, "Other", null));
        when(cards.findAll()).thenReturn(all);
        when(progress.findByUserIdAndFlashcardIdIn(eq(10L), any())).thenReturn(List.of(
                row(10, 4, "REVIEWING"), row(10, 5, "REVIEWING"), row(10, 6, "MASTERED")));
        assertThat(service.getStatistics(10L)).containsExactlyInAnyOrderEntriesOf(
                Map.of("total", 6L, "new", 3L, "reviewing", 2L, "mastered", 1L));
    }

    @Test
    @DisplayName("UTC_LFS_010 save full deck")
    void UTC_LFS_010() {
        Flashcard c1 = card(1, 10L, "Old", null);
        Flashcard c2 = card(2, 10L, "Old", null);
        Flashcard c3 = card(3, 10L, "Old", null);
        when(cards.findById(1L)).thenReturn(Optional.of(c1));
        when(cards.findById(2L)).thenReturn(Optional.of(c2));
        when(cards.findByCustomDeckNameIgnoreCase("Old")).thenReturn(List.of(c3));

        int saved = service.saveFullDeck("Old", "New", "N5", 12L, 10L,
                List.of(req(1L, "語1", "nghĩa mới", ""), req(null, "猫", "mèo", "ねこ")), List.of(2L));

        assertThat(saved).isEqualTo(2);
        verify(cards).delete(c2);
        ArgumentCaptor<Flashcard> captor = ArgumentCaptor.forClass(Flashcard.class);
        verify(cards, atLeastOnce()).save(captor.capture());
        assertThat(captor.getAllValues()).anySatisfy(f -> {
            assertThat(f.getVocabulary()).isEqualTo("猫");
            assertThat(f.getBackContent()).isEqualTo("mèo (ねこ)");
        });
        assertThat(c1.getMeaning()).isEqualTo("nghĩa mới");
        assertThat(c3.getCustomDeckName()).isEqualTo("New");
        assertThat(c3.getJlptLevel()).isEqualTo("N5");
        assertThat(c3.getLessonId()).isEqualTo(12L);
    }

    @Test
    @DisplayName("UTC_LFS_011 delete card of other user ignored")
    void UTC_LFS_011() {
        Flashcard c5 = card(5, 11L, "Other", null);
        when(cards.findById(5L)).thenReturn(Optional.of(c5));
        service.saveFullDeck("Deck", "Deck", "N5", null, 10L, List.of(), List.of(5L));
        verify(cards, never()).delete(any(Flashcard.class));
    }
}
