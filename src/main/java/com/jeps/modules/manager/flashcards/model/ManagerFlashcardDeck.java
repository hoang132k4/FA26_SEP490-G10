package com.jeps.modules.manager.flashcards.model;

public record ManagerFlashcardDeck(
        Long representativeId,
        Long lessonId,
        String deckName,
        String jlptLevel,
        Long creatorId,
        boolean custom,
        int cardCount) {
}
