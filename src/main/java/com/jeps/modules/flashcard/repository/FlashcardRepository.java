package com.jeps.modules.flashcard.repository;

import com.jeps.modules.flashcard.entity.Flashcard;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface FlashcardRepository extends JpaRepository<Flashcard, Long> {

    List<Flashcard> findByCreatorIdOrderByFlashcardId(Long creatorId);

    @Query("SELECT f FROM Flashcard f WHERE f.lessonId IN :ids OR f.creatorId = :userId ORDER BY f.flashcardId")
    List<Flashcard> findForListing(@Param("ids") java.util.Set<Long> ids, @Param("userId") Long userId);

    List<Flashcard> findByLessonId(Long lessonId);

    List<Flashcard> findByCustomDeckName(String customDeckName);

    List<Flashcard> findByCustomDeckNameIgnoreCase(String customDeckName);

    @Query("SELECT f FROM Flashcard f WHERE " +
           "(:keyword IS NULL OR :keyword = '' OR " +
           " LOWER(f.vocabulary) LIKE LOWER(CONCAT('%', :keyword, '%')) OR " +
           " LOWER(f.reading) LIKE LOWER(CONCAT('%', :keyword, '%')) OR " +
           " LOWER(f.meaning) LIKE LOWER(CONCAT('%', :keyword, '%'))) AND " +
           "(:level IS NULL OR :level = '' OR f.jlptLevel = :level) AND " +
           "(:lessonId IS NULL OR f.lessonId = :lessonId) " +
           "ORDER BY f.flashcardId DESC")
    List<Flashcard> searchFlashcards(@Param("keyword") String keyword,
                                     @Param("level") String level,
                                     @Param("lessonId") Long lessonId);

    /*
     * Các truy vấn theo khóa học dưới đây lấy trạng thái ghi nhớ của đúng học viên (:userId) từ bảng
     * user_flashcard_progress; thẻ học viên chưa ôn lần nào được tính là NEW. Chỉ lấy thẻ chính thức
     * (không người tạo hoặc do Manager/Admin tạo) hoặc thẻ do chính học viên đó tạo.
     */

    @Query("""
            SELECT COUNT(f)
            FROM Flashcard f
            JOIN com.jeps.modules.course.entity.Lesson l ON f.lessonId = l.id
            LEFT JOIN com.jeps.modules.flashcard.entity.UserFlashcardProgress p
                   ON p.flashcardId = f.flashcardId AND p.userId = :userId
            WHERE l.course.id = :courseId
              AND (f.creatorId IS NULL OR f.creatorId = :userId
                   OR EXISTS (SELECT 1 FROM com.jeps.modules.user.entity.User u
                              WHERE u.id = f.creatorId
                                AND u.role IN (com.jeps.common.constants.RoleEnum.MANAGER,
                                               com.jeps.common.constants.RoleEnum.ADMIN)))
              AND UPPER(COALESCE(p.reviewStatus, 'NEW')) <> 'MASTERED'
            """)
    long countUnmasteredByCourseId(@Param("courseId") Long courseId, @Param("userId") Long userId);

    @Query("""
            SELECT f
            FROM Flashcard f
            JOIN com.jeps.modules.course.entity.Lesson l ON f.lessonId = l.id
            JOIN com.jeps.modules.flashcard.entity.UserFlashcardProgress p
                   ON p.flashcardId = f.flashcardId AND p.userId = :userId
            WHERE l.course.id = :courseId
              AND (f.creatorId IS NULL OR f.creatorId = :userId
                   OR EXISTS (SELECT 1 FROM com.jeps.modules.user.entity.User u
                              WHERE u.id = f.creatorId
                                AND u.role IN (com.jeps.common.constants.RoleEnum.MANAGER,
                                               com.jeps.common.constants.RoleEnum.ADMIN)))
              AND UPPER(p.reviewStatus) = 'REVIEWING'
            ORDER BY f.flashcardId DESC
            """)
    List<Flashcard> findReviewingByCourseId(@Param("courseId") Long courseId, @Param("userId") Long userId);

    @Query("""
            SELECT f
            FROM Flashcard f
            JOIN com.jeps.modules.course.entity.Lesson l ON f.lessonId = l.id
            LEFT JOIN com.jeps.modules.flashcard.entity.UserFlashcardProgress p
                   ON p.flashcardId = f.flashcardId AND p.userId = :userId
            WHERE l.course.id = :courseId
              AND (f.creatorId IS NULL OR f.creatorId = :userId
                   OR EXISTS (SELECT 1 FROM com.jeps.modules.user.entity.User u
                              WHERE u.id = f.creatorId
                                AND u.role IN (com.jeps.common.constants.RoleEnum.MANAGER,
                                               com.jeps.common.constants.RoleEnum.ADMIN)))
              AND UPPER(COALESCE(p.reviewStatus, 'NEW')) <> 'MASTERED'
            ORDER BY CASE WHEN UPPER(COALESCE(p.reviewStatus, 'NEW')) = 'REVIEWING' THEN 0 ELSE 1 END,
                     f.flashcardId DESC
            """)
    List<Flashcard> findUnmasteredByCourseId(@Param("courseId") Long courseId, @Param("userId") Long userId);
}
