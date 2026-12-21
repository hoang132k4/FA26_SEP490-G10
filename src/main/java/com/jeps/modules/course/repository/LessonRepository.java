package com.jeps.modules.course.repository;

import com.jeps.modules.course.entity.Lesson;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface LessonRepository extends JpaRepository<Lesson, Long> {
    @Query("SELECT l FROM Lesson l WHERE l.course.id = :courseId ORDER BY l.orderIndex, l.id")
    List<Lesson> findByCourseIdOrderByOrderIndexAsc(@Param("courseId") Long courseId);
    @Query("SELECT l FROM Lesson l JOIN FETCH l.course WHERE l.course.id IN :ids ORDER BY l.orderIndex, l.id")
    List<Lesson> findWithCourseByCourseIds(@Param("ids") Collection<Long> ids);

    List<Lesson> findByExamId(Long examId);
    @Query("""
            SELECT COUNT(l) FROM Lesson l WHERE l.course.id = :courseId AND NOT (
                COALESCE(l.skillType, '') = 'EXAM' AND l.examId IS NULL AND COALESCE(l.status, '') = 'INACTIVE'
                AND COALESCE(l.sectionName, '') IN ('Kiểm tra giữa kỳ', 'Kiểm tra cuối kỳ'))
            """)
    int countByCourseId(@Param("courseId") Long courseId);

    @Query("""
            SELECT l.course.id, COUNT(l)
            FROM Lesson l
            WHERE l.course.id IN :courseIds
              AND (l.status IS NULL OR UPPER(TRIM(l.status)) <> 'INACTIVE')
            GROUP BY l.course.id
            """)
    List<Object[]> countVisibleByCourseIds(@Param("courseIds") Collection<Long> courseIds);
}
