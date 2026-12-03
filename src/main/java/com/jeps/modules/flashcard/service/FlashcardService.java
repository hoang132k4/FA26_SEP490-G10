package com.jeps.modules.flashcard.service;

import com.jeps.modules.flashcard.dto.FlashcardDeckDto;
import com.jeps.modules.flashcard.dto.FlashcardRequest;
import com.jeps.modules.flashcard.entity.Flashcard;

import java.util.List;
import java.util.Map;

public interface FlashcardService {

    Flashcard getFlashcardById(Long id);

    Flashcard createFlashcard(FlashcardRequest request);

    Flashcard createFlashcard(FlashcardRequest request, Long creatorId);

    Flashcard updateFlashcard(Long id, FlashcardRequest request);

    void deleteFlashcard(Long id);

    List<Flashcard> getPracticeFlashcards(String level, Long lessonId, String deckName, Integer limit);

    default List<Flashcard> getPracticeFlashcards(String level, Long lessonId, String deckName, Integer limit, Long currentUserId) {
        return getPracticeFlashcards(level, lessonId, deckName, limit);
    }

    Flashcard updateReviewStatus(Long id, String status);

    Map<String, Long> getStatistics();

    default Map<String, Long> getStatistics(Long currentUserId) {
        return getStatistics();
    }

    List<FlashcardDeckDto> getSystemFlashcardDecks(String keyword, String level);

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
