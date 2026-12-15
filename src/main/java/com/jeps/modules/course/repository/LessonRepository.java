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
    List<Lesson> findByCourseIdOrderByOrderIndexAsc(Long courseId);
    int countByCourseId(Long courseId);

    @Query("""
            SELECT l.course.id, COUNT(l)
            FROM Lesson l
            WHERE l.course.id IN :courseIds
              AND (l.status IS NULL OR UPPER(TRIM(l.status)) <> 'INACTIVE')
            GROUP BY l.course.id
            """)
    List<Object[]> countVisibleByCourseIds(@Param("courseIds") Collection<Long> courseIds);
}
