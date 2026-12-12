package com.jeps.modules.aisupplementary.repository;

import com.jeps.modules.aisupplementary.entity.AiSupplementaryPath;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface AiSupplementaryPathRepository extends JpaRepository<AiSupplementaryPath, Long> {

    List<AiSupplementaryPath> findByUserIdOrderByScheduledDateDescIdDesc(Long userId);

    List<AiSupplementaryPath> findByUserIdAndCourseId(Long userId, Long courseId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT lp FROM AiSupplementaryPath lp WHERE lp.userId = :userId AND lp.courseId = :courseId ORDER BY lp.scheduledDate DESC, lp.id DESC")
    List<AiSupplementaryPath> findForUpdateByUserIdAndCourseId(@Param("userId") Long userId, @Param("courseId") Long courseId);

    Optional<AiSupplementaryPath> findFirstByUserIdAndPathStatusOrderByScheduledDateDescIdDesc(Long userId, String pathStatus);

    Optional<AiSupplementaryPath> findFirstByUserIdAndCourseIdOrderByScheduledDateDescIdDesc(Long userId, Long courseId);

    Optional<AiSupplementaryPath> findFirstByUserIdOrderByScheduledDateDescIdDesc(Long userId);

    boolean existsByUserId(Long userId);
}
