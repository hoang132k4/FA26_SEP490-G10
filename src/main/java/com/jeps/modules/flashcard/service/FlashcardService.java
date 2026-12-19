package com.jeps.modules.flashcard.service;

import com.jeps.modules.flashcard.dto.FlashcardDeckDto;
import com.jeps.modules.flashcard.dto.FlashcardRequest;
import com.jeps.modules.flashcard.entity.Flashcard;

import java.util.Collection;
import java.util.List;
import java.util.Map;

public interface FlashcardService {

    Flashcard getFlashcardById(Long id);

    Flashcard createFlashcard(FlashcardRequest request);

    Flashcard createFlashcard(FlashcardRequest request, Long creatorId);

    Flashcard updateFlashcard(Long id, FlashcardRequest request);

    /**
     * Cập nhật thẻ; nếu request có reviewStatus thì ghi trạng thái đó cho học viên userId.
     */
    Flashcard updateFlashcard(Long id, FlashcardRequest request, Long userId);

    void deleteFlashcard(Long id);

    List<Flashcard> getPracticeFlashcards(String level, Long lessonId, String deckName, Integer limit);

    default List<Flashcard> getPracticeFlashcards(String level, Long lessonId, String deckName, Integer limit, Long currentUserId) {
        return getPracticeFlashcards(level, lessonId, deckName, limit);
    }

    /**
     * Ghi trạng thái ghi nhớ của học viên userId cho thẻ id vào bảng user_flashcard_progress.
     */
    Flashcard updateReviewStatus(Long id, String status, Long userId);

    /** Báo lỗi 403 nếu học viên không được mở thẻ này. */
    void requireAccessible(Flashcard card, Long userId);

    /** Lọc các thẻ học viên được mở theo quyền khóa học, trạng thái bài và chủ thẻ. */
    List<Flashcard> accessibleCards(List<Flashcard> cards, Long userId);

    /**
     * Gán trạng thái ghi nhớ và thời điểm chấm gần nhất của học viên userId (các trường @Transient reviewStatus,
     * lastReviewedAt) cho các thẻ; thẻ chưa ôn là NEW.
     * Không thay đổi dữ liệu trong bảng flashcards.
     */
    void applyUserReviewStatuses(Collection<Flashcard> cards, Long userId);

    Map<String, Long> getStatistics();

    default Map<String, Long> getStatistics(Long currentUserId) {
        return getStatistics();
    }

    List<FlashcardDeckDto> getSystemFlashcardDecks(String keyword, String level);

    List<FlashcardDeckDto> getSystemFlashcardDecks(String keyword, String level, Long currentUserId);

    List<FlashcardDeckDto> getUserFlashcardDecks(String keyword, String level, Long currentUserId);

    /**
     * Rename or re-level all flashcards that belong to a user deck (identified by deckName + creatorId).
     */
    int updateDeckInfo(String oldDeckName, String newDeckName, String newJlptLevel, Long creatorId);

    /**
     * Get all flashcards belonging to a user deck.
     */
    List<Flashcard> getDeckCards(String deckName, Long creatorId);

    /**
     * Save/update an entire deck: updates metadata, adds/updates words, and deletes removed words.
     */
    int saveFullDeck(String oldDeckName, String newDeckName, String newJlptLevel, Long lessonId, Long creatorId, List<FlashcardRequest> cards, List<Long> deletedCardIds);

    /**
     * Delete all flashcards belonging to a user deck.
     */
    int deleteDeck(String deckName, Long creatorId);
}
