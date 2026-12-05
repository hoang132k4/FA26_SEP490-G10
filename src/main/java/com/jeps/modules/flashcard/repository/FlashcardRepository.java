package com.jeps.modules.flashcard.repository;

import com.jeps.modules.flashcard.entity.Flashcard;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface FlashcardRepository extends JpaRepository<Flashcard, Long> {

    List<Flashcard> findByLessonId(Long lessonId);

    List<Flashcard> findByCustomDeckName(String customDeckName);

    List<Flashcard> findByCustomDeckNameIgnoreCase(String customDeckName);

    @Query("SELECT f FROM Flashcard f WHERE " +
           "(:keyword IS NULL OR :keyword = '' OR " +
           " LOWER(f.vocabulary) LIKE LOWER(CONCAT('%', :keyword, '%')) OR " +
           " LOWER(f.reading) LIKE LOWER(CONCAT('%', :keyword, '%')) OR " +
           " LOWER(f.meaning) LIKE LOWER(CONCAT('%', :keyword, '%'))) AND " +
           "(:level IS NULL OR :level = '' OR f.jlptLevel = :level) AND " +
           "(:lessonId IS NULL OR f.lessonId = :lessonId) AND " +
           "(:reviewStatus IS NULL OR :reviewStatus = '' OR f.reviewStatus = :reviewStatus) " +
           "ORDER BY f.flashcardId DESC")
    List<Flashcard> searchFlashcards(@Param("keyword") String keyword,
                                     @Param("level") String level,
                                     @Param("lessonId") Long lessonId,
                                     @Param("reviewStatus") String reviewStatus);

    @Query("SELECT f.reviewStatus, COUNT(f) FROM Flashcard f GROUP BY f.reviewStatus")
    List<Object[]> countGroupedByReviewStatus();

    @Query("""
            SELECT COUNT(f)
            FROM Flashcard f
            JOIN com.jeps.modules.course.entity.Lesson l ON f.lessonId = l.id
            WHERE l.course.id = :courseId
              AND (f.reviewStatus IS NULL OR UPPER(f.reviewStatus) <> 'MASTERED')
            """)
    long countUnmasteredByCourseId(@Param("courseId") Long courseId);

    @Query("""
            SELECT f
            FROM Flashcard f
            JOIN com.jeps.modules.course.entity.Lesson l ON f.lessonId = l.id
            WHERE l.course.id = :courseId
              AND UPPER(f.reviewStatus) = 'REVIEWING'
            ORDER BY f.flashcardId DESC
            """)
    List<Flashcard> findReviewingByCourseId(@Param("courseId") Long courseId);

    @Query("""
            SELECT f
            FROM Flashcard f
            JOIN com.jeps.modules.course.entity.Lesson l ON f.lessonId = l.id
            WHERE l.course.id = :courseId
              AND (f.reviewStatus IS NULL OR UPPER(f.reviewStatus) <> 'MASTERED')
            ORDER BY CASE WHEN UPPER(f.reviewStatus) = 'REVIEWING' THEN 0 ELSE 1 END, f.flashcardId DESC
            """)
    List<Flashcard> findUnmasteredByCourseId(@Param("courseId") Long courseId);
}
