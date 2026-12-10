package com.jeps.modules.flashcard.entity;

import jakarta.persistence.*;
import lombok.*;

import java.io.Serializable;
import java.time.OffsetDateTime;

/**
 * Trạng thái ghi nhớ của một học viên với một thẻ Flashcard (bảng user_flashcard_progress, migration V7).
 * Mỗi cặp (user, thẻ) một dòng; chưa có dòng nghĩa là thẻ vẫn "NEW" với học viên đó.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "user_flashcard_progress")
@IdClass(UserFlashcardProgress.Key.class)
public class UserFlashcardProgress {

    @Id
    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Id
    @Column(name = "flashcard_id", nullable = false)
    private Long flashcardId;

    @Column(name = "review_status", nullable = false, length = 20)
    private String reviewStatus;

    @Column(name = "review_count", nullable = false)
    private Integer reviewCount;

    @Column(name = "last_reviewed_at", nullable = false)
    private OffsetDateTime lastReviewedAt;

    /** Khóa chính ghép (user_id, flashcard_id). */
    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @EqualsAndHashCode
    public static class Key implements Serializable {
        private Long userId;
        private Long flashcardId;
    }
}
