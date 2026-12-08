package com.jeps.modules.flashcard.repository;

import com.jeps.modules.flashcard.entity.UserFlashcardProgress;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface UserFlashcardProgressRepository
        extends JpaRepository<UserFlashcardProgress, UserFlashcardProgress.Key> {

    List<UserFlashcardProgress> findByUserId(Long userId);

    List<UserFlashcardProgress> findByUserIdAndFlashcardIdIn(Long userId, Collection<Long> flashcardIds);

    /**
     * Ghi trạng thái của học viên cho một thẻ: chưa có thì thêm, có rồi thì ghi đè (1 câu lệnh, an toàn khi bấm liên tục).
     */
    @Modifying
    @Query(value = """
            INSERT INTO user_flashcard_progress (user_id, flashcard_id, review_status, review_count, last_reviewed_at)
            VALUES (:userId, :flashcardId, :status, 1, NOW())
            ON CONFLICT (user_id, flashcard_id) DO UPDATE
               SET review_status    = EXCLUDED.review_status,
                   review_count     = user_flashcard_progress.review_count + 1,
                   last_reviewed_at = NOW()
            """, nativeQuery = true)
    int upsertStatus(@Param("userId") Long userId,
                     @Param("flashcardId") Long flashcardId,
                     @Param("status") String status);
}
