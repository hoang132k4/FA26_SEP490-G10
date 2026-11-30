package com.jeps.modules.learningschedule.repository;

import com.jeps.modules.learningschedule.entity.LearningSchedule;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface LearningScheduleRepository extends JpaRepository<LearningSchedule, Long> {

    /**
     * Lấy toàn bộ lịch trình học của học viên, mới nhất lên trước.
     */
    List<LearningSchedule> findByUserIdOrderByScheduledDateDescIdDesc(Long userId);

    /**
     * Lấy các lịch trình học của học viên trong một khóa học.
     */
    List<LearningSchedule> findByUserIdAndCourseId(Long userId, Long courseId);

    /**
     * Lấy lịch trình học của học viên trong khóa học và khóa dòng (PESSIMISTIC_WRITE) để tránh ghi đè đồng thời.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT lp FROM LearningSchedule lp WHERE lp.userId = :userId AND lp.courseId = :courseId ORDER BY lp.scheduledDate DESC, lp.id DESC")
    List<LearningSchedule> findForUpdateByUserIdAndCourseId(@Param("userId") Long userId, @Param("courseId") Long courseId);

    /**
     * Lấy lịch trình học mới nhất của học viên theo trạng thái (ACTIVE, COMPLETED, PAUSED).
     */
    Optional<LearningSchedule> findFirstByUserIdAndPathStatusOrderByScheduledDateDescIdDesc(Long userId, String pathStatus);

    /**
     * Lấy lịch trình học mới nhất của học viên trong một khóa học.
     */
    Optional<LearningSchedule> findFirstByUserIdAndCourseIdOrderByScheduledDateDescIdDesc(Long userId, Long courseId);

    /**
     * Lấy lịch trình học mới nhất của học viên ở bất kỳ khóa học nào.
     */
    Optional<LearningSchedule> findFirstByUserIdOrderByScheduledDateDescIdDesc(Long userId);

    /**
     * Kiểm tra học viên đã có lịch trình học nào chưa.
     */
    boolean existsByUserId(Long userId);
}
