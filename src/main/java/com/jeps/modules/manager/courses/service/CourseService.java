package com.jeps.modules.manager.courses.service;

import com.jeps.common.constants.LessonStatusEnum;
import com.jeps.modules.manager.courses.dto.CourseOption;
import com.jeps.modules.manager.courses.repository.CourseRepository;
import com.jeps.modules.manager.lessons.dto.LessonDtos.LessonInput;
import com.jeps.modules.manager.lessons.repository.LessonRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.Map;
import java.util.Locale;
import java.util.Set;

/**
 * Nghiệp vụ quản lý khóa học: tạo, sửa, kiểm tra trùng và chuyển trạng thái khóa học.
 */
@Service
public class CourseService {

    private static final Set<String> VALID_STATUSES = Set.of("DRAFT", "PUBLISHED", "ARCHIVED");

    private final CourseRepository courseRepository;
    private LessonRepository lessonRepository;

    /**
     * Khởi tạo service với repository khóa học.
     */
    public CourseService(CourseRepository courseRepository) {
        this.courseRepository = courseRepository;
    }

    /**
     * Gắn repository bài học (nếu có) để tạo bài cột mốc mặc định và kiểm tra bài học khi xuất bản.
     */
    @Autowired(required = false)
    public void setLessonRepository(LessonRepository lessonRepository) {
        this.lessonRepository = lessonRepository;
    }

    /**
     * Lấy danh sách tất cả khóa học.
     */
    @Transactional(readOnly = true)
    public List<CourseOption> findCourses() {
        return courseRepository.findAll();
    }

    /**
     * Lấy một khóa học theo ID.
     */
    @Transactional(readOnly = true)
    public Optional<CourseOption> findCourse(long courseId) {
        return courseRepository.findById(courseId);
    }

    /**
     * Lấy toàn bộ thông tin khóa học cho trang chi tiết.
     */
    @Transactional(readOnly = true)
    public Optional<Map<String, Object>> findCourseDetails(long courseId) {
        return courseRepository.findDetailsById(courseId);
    }

    /**
     * Kiểm tra mã khóa học đã được dùng chưa (có thể loại trừ khóa học đang sửa).
     */
    @Transactional(readOnly = true)
    public boolean isCodeInUse(String code, Long excludedCourseId) {
        return courseRepository.existsByCode(code, excludedCourseId);
    }

    /**
     * Kiểm tra tên khóa học đã được dùng chưa (có thể loại trừ khóa học đang sửa).
     */
    @Transactional(readOnly = true)
    public boolean isTitleInUse(String title, Long excludedCourseId) {
        return courseRepository.existsByTitle(title, excludedCourseId);
    }

    /**
     * Tạo khóa học mới ở trạng thái DRAFT kèm một bài kiểm tra cột mốc mặc định; trả về ID khóa học.
     */
    @Transactional
    @CacheEvict(value = {"courses", "courseDetails", "lessons"}, allEntries = true)
    public long createCourse(String title, String code, String level, Double price, Double discountPrice,
                             String shortDescription, String description, String thumbnailUrl, String objectives,
                             String prerequisites, String targetAudience) {
        long courseId = courseRepository.insert(title, code, level, "DRAFT", price, discountPrice,
                shortDescription, description, thumbnailUrl, objectives, prerequisites, targetAudience);
        if (lessonRepository != null) {
            // Không nuốt exception: trên PostgreSQL một câu SQL lỗi sẽ abort cả transaction,
            // nên để lỗi lan ra để khóa học và bài cột mốc cùng rollback, controller báo lỗi rõ ràng.
            LessonInput milestoneLesson = new LessonInput(
                    "Bài thi giữa kì: Đánh giá năng lực giai đoạn 1",
                    "Kiểm tra & Đánh giá định kỳ",
                    "Bài kiểm tra cột mốc định kỳ bắt buộc để đánh giá năng lực học viên.",
                    "Hoàn thành bài kiểm tra cột mốc để đánh giá mức độ tiếp thu kiến thức và mở khóa giai đoạn tiếp theo.",
                    "EXAM",
                    LessonStatusEnum.ACTIVE.name(),
                    1,
                    35,
                    false
            );
            lessonRepository.insert(courseId, milestoneLesson, 1);
        }
        return courseId;
    }

    /**
     * Cập nhật thông tin khóa học, không tìm thấy thì báo lỗi.
     */
    @Transactional
    @CacheEvict(value = {"courses", "courseDetails", "lessons"}, allEntries = true)
    public void updateCourse(long courseId, String title, String code, String level, Double price, Double discountPrice,
                             String shortDescription, String description, String thumbnailUrl, String objectives,
                             String prerequisites, String targetAudience) {
        if (courseRepository.update(courseId, title, code, level, price, discountPrice,
                shortDescription, description, thumbnailUrl, objectives, prerequisites, targetAudience) == 0) {
            throw new IllegalArgumentException("Không tìm thấy khóa học cần sửa.");
        }
    }

    /**
     * Chuyển trạng thái khóa học (DRAFT, PUBLISHED, ARCHIVED); chỉ cho xuất bản khi có ít nhất một bài học đang hoạt động.
     */
    @Transactional
    @CacheEvict(value = {"courses", "courseDetails", "lessons"}, allEntries = true)
    public void transitionCourseStatus(long courseId, String requestedStatus) {
        String targetStatus = normalizeStatus(requestedStatus);
        if (!VALID_STATUSES.contains(targetStatus)) {
            throw new IllegalArgumentException("Vui lòng chọn trạng thái khóa học hợp lệ.");
        }

        String currentStatus = courseRepository.findStatusById(courseId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy khóa học cần chuyển trạng thái."));
        if (targetStatus.equals(normalizeStatus(currentStatus))) return;

        if ("PUBLISHED".equals(targetStatus) && lessonRepository != null) {
            long activeLessonCount = lessonRepository.findByCourse(courseId).stream()
                    .filter(lesson -> lesson.status() == LessonStatusEnum.ACTIVE)
                    .count();
            if (activeLessonCount == 0) {
                throw new IllegalArgumentException(
                        "Không thể xuất bản khóa học khi chưa có ít nhất 1 bài học đang hoạt động.");
            }
        }

        if (courseRepository.transitionStatus(courseId, targetStatus) == 0) {
            throw new IllegalArgumentException("Không tìm thấy khóa học cần chuyển trạng thái.");
        }
    }

    /**
     * Chuẩn hóa trạng thái: ACTIVE thành PUBLISHED, INACTIVE/UNPUBLISHED thành DRAFT.
     */
    private String normalizeStatus(String status) {
        String value = status == null ? "" : status.trim().toUpperCase(Locale.ROOT);
        return switch (value) {
            case "ACTIVE" -> "PUBLISHED";
            case "INACTIVE", "UNPUBLISHED" -> "DRAFT";
            default -> value;
        };
    }
}
