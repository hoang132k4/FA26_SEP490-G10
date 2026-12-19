package com.jeps.modules.manager.flashcards.model;

public record ManagerFlashcardDeck(
        Long representativeId,
        Long lessonId,
        String deckName,
        String jlptLevel,
        Long creatorId,
        boolean custom,
        int cardCount,
        String creatorRole,
        String creatorName) {

    public boolean isPersonalCard() {
        return com.jeps.modules.flashcard.entity.Flashcard.isPersonalCard(creatorId, custom, creatorRole);
    }

    public String getCreatorName() { return creatorName; }
}
