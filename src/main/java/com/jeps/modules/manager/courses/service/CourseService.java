package com.jeps.modules.manager.courses.service;

import com.jeps.common.constants.LessonStatusEnum;
import com.jeps.modules.notification.service.NotificationService;
import com.jeps.modules.manager.courses.dto.CourseOption;
import com.jeps.modules.exam.service.JlptExamStructure;
import com.jeps.modules.manager.courses.repository.CourseExamRepository;
import com.jeps.modules.manager.courses.repository.CourseRepository;
import com.jeps.modules.manager.lessons.dto.LessonDtos.LessonInput;
import com.jeps.modules.manager.lessons.dto.LessonDtos.LessonRow;
import com.jeps.modules.manager.lessons.repository.LessonRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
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
    private CourseExamRepository courseExamRepository;
    private NotificationService notifications;

    @Autowired
    public void setNotificationService(NotificationService notifications) {
        this.notifications = notifications;
    }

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
     * Gắn repository đề thi của khóa học (nếu có) để tạo đề cuối kỳ mặc định và kiểm tra bài thi khi xuất bản.
     */
    @Autowired(required = false)
    public void setCourseExamRepository(CourseExamRepository courseExamRepository) {
        this.courseExamRepository = courseExamRepository;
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

    /** Tiền tố của mã khóa học do hệ thống sinh. */
    static final String COURSE_CODE_PREFIX = "JEPS";

    /**
     * Mã khóa học do hệ thống sinh: JEPS-{cấp độ}-{course_id 4 chữ số}, ví dụ JEPS-N5-0042.
     * Dựa trên course_id nên không trùng, kể cả khi nhiều người tạo khóa học cùng lúc.
     */
    public static String buildCourseCode(String level, long courseId) {
        String cleanLevel = level == null || level.isBlank() ? "NA" : level.trim().toUpperCase(java.util.Locale.ROOT);
        return String.format(java.util.Locale.ROOT, "%s-%s-%04d", COURSE_CODE_PREFIX, cleanLevel, courseId);
    }

    /**
     * Tạo khóa học mới ở trạng thái DRAFT với đề thi tùy chọn; trả về ID khóa học.
     * Mã khóa học được hệ thống tự sinh từ cấp độ và course_id (xem {@link #buildCourseCode}).
     */
    @Transactional
    @CacheEvict(value = {"courses", "courseDetails", "lessons", "exams"}, allEntries = true)
    public long createCourse(String title, String level, Double price, Double discountPrice,
                             String shortDescription, String description, String thumbnailUrl, String objectives,
                             String prerequisites, String targetAudience, Long finalExamId, Long midtermExamId) {
        // course_id chỉ có sau khi INSERT: ghi tạm một mã duy nhất rồi thay bằng mã chính thức trong cùng transaction.
        String temporaryCode = "TMP-" + java.util.UUID.randomUUID();
        long courseId = courseRepository.insert(title, temporaryCode, level, "DRAFT", price, discountPrice,
                shortDescription, description, thumbnailUrl, objectives, prerequisites, targetAudience);
        courseRepository.updateCode(courseId, buildCourseCode(level, courseId));
        assignExams(courseId, level, finalExamId, midtermExamId);
        return courseId;
    }

    public List<CourseExamRepository.CourseExam> findAvailableExams(String level, String type) {
        if (!CourseExamRepository.FINAL.equals(type) && !CourseExamRepository.MIDTERM.equals(type)) {
            return List.of();
        }
        return courseExamRepository.findAvailableExams(level, type);
    }

    @Transactional
    @CacheEvict(value = {"courses", "courseDetails", "lessons", "exams"}, allEntries = true)
    public void removeExamFromCourse(long courseId, String examType, boolean confirmMaintenance) {
        if (!CourseExamRepository.MIDTERM.equals(examType) && !CourseExamRepository.FINAL.equals(examType)) {
            throw new IllegalArgumentException("Chỉ có thể gỡ đề giữa kỳ hoặc cuối kỳ.");
        }
        prepareExamChange(List.of(courseId), confirmMaintenance);
        long examId = courseExamRepository.findExamId(courseId, examType)
                .orElseThrow(() -> new IllegalStateException("Khóa học chưa gắn đề thi này."));
        lessonRepository.reserveExamLesson(courseId, examId,
                CourseExamRepository.FINAL.equals(examType) ? FINAL_CHAPTER : MIDTERM_CHAPTER);
        if (courseExamRepository.unassignExam(examId, courseId) != 1) {
            throw new IllegalStateException("Đề thi đã thay đổi. Vui lòng tải lại trang.");
        }
        lessonRepository.batchUpdateOrders(lessonRepository.findByCourse(courseId).stream().map(LessonRow::id).toList());
    }

    public static boolean isPublicStatus(String status) {
        return status != null && Set.of("PUBLISHED", "ACTIVE", "PUBLIC").contains(status.trim().toUpperCase(Locale.ROOT));
    }

    /** Khóa dòng theo thứ tự cố định và kiểm tra cả lô trước lần ghi đầu tiên. */
    @Transactional
    public void prepareExamChange(List<Long> courseIds, boolean confirmed) {
        List<Long> affected = new ArrayList<>();
        for (long id : courseIds.stream().distinct().sorted().toList()) {
            String status = courseRepository.findStatusById(id)
                    .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy khóa học."));
            if (isPublicStatus(status)) affected.add(id);
        }
        if (!affected.isEmpty() && !confirmed) {
            throw new IllegalArgumentException("Vui lòng xác nhận chuyển khóa học về bản nháp và thông báo bảo trì.");
        }
        affected.forEach(this::draftAfterExamChange);
    }

    private void draftAfterExamChange(long courseId) {
        if (!courseRepository.draftIfPublished(courseId)) return;
        for (Long userId : courseRepository.enrolledUserIds(courseId)) {
            notifications.createUserNotification(userId, "Khóa học đang được bảo trì",
                    "Khóa học đang được cập nhật nội dung bài kiểm tra. Vui lòng chờ khóa học được xuất bản lại.",
                    "COURSE", "bi-tools", "text-warning", "/courses/" + courseId);
        }
    }

    public List<Long> linkedCourseIds(long examId) {
        return courseExamRepository.linkedCourseIds(examId);
    }

    public boolean hasExam(long courseId, String type) {
        return courseExamRepository.findExamId(courseId, type).isPresent();
    }

    /**
     * Gắn một đề thi (MIDTERM hoặc FINAL) vào khóa học và tạo bài thi tương ứng.
     */
    @Transactional
    @CacheEvict(value = {"courses", "courseDetails", "lessons", "exams"}, allEntries = true)
    public void assignExamToCourse(long courseId, String examType, long examId, boolean confirmMaintenance) {
        prepareExamChange(List.of(courseId), confirmMaintenance);
        CourseOption course = findCourse(courseId)
                .orElseThrow(() -> new IllegalArgumentException("Khóa học đã chọn không còn tồn tại."));
        if (CourseExamRepository.MIDTERM.equalsIgnoreCase(examType)) {
            assignExams(courseId, course.level(), null, examId);
        } else if (CourseExamRepository.FINAL.equalsIgnoreCase(examType)) {
            assignExams(courseId, course.level(), examId, null);
        } else {
            throw new IllegalArgumentException("Loại đề thi không hợp lệ.");
        }
    }

    private void assignExams(long courseId, String level, Long finalExamId, Long midtermExamId) {
        if (midtermExamId != null) {
            if (courseExamRepository.assignExamToCourse(midtermExamId, courseId, level, CourseExamRepository.MIDTERM) != 1) {
                throw new IllegalArgumentException("Đề giữa kỳ không còn phù hợp hoặc đã được gắn. Vui lòng chọn lại.");
            }
            if (!restoreExam(courseId, MIDTERM_CHAPTER, midtermExamId)) {
                int nextOrder = lessonRepository.nextOrderIndex(courseId);
                var existingFinal = lessonRepository.findExamLessons(courseId).stream()
                        .filter(LessonRepository.ExamLessonLink::isFinal).findFirst();
                int midtermOrder = nextOrder;
                if (existingFinal.isPresent()) {
                    long finalId = existingFinal.get().lessonId();
                    midtermOrder = lessonRepository.findByCourse(courseId).stream()
                            .filter(row -> row.id() == finalId).findFirst().orElseThrow().order();
                    lessonRepository.updateOrder(finalId, nextOrder);
                }
                lessonRepository.insertExamLesson(courseId, examLessonInput(CourseExamRepository.MIDTERM, level),
                        midtermOrder, midtermExamId);
            }
        }
        if (finalExamId != null) {
            if (courseExamRepository.assignExamToCourse(finalExamId, courseId, level, CourseExamRepository.FINAL) != 1) {
                throw new IllegalArgumentException("Đề cuối kỳ không còn phù hợp hoặc đã được gắn. Vui lòng chọn lại.");
            }
            if (!restoreExam(courseId, FINAL_CHAPTER, finalExamId)) {
                lessonRepository.insertExamLesson(courseId, examLessonInput(CourseExamRepository.FINAL, level),
                        lessonRepository.nextOrderIndex(courseId), finalExamId);
            }
        }
    }

    private boolean restoreExam(long courseId, String chapter, long examId) {
        LessonRow saved = lessonRepository.reservedExam(courseId, chapter).orElse(null);
        if (saved == null) return false;
        List<LessonRow> rows = lessonRepository.findByCourse(courseId);
        List<Long> ids = new ArrayList<>(rows.stream().map(LessonRow::id).toList());
        int position = rows.size();
        if (MIDTERM_CHAPTER.equals(chapter)) {
            int limit = lessonRepository.findExamLessons(courseId).stream()
                    .filter(LessonRepository.ExamLessonLink::isFinal)
                    .mapToInt(link -> ids.indexOf(link.lessonId())).filter(i -> i >= 0).min().orElse(rows.size());
            int requested = Math.max(0, Math.min(saved.order() - 1, limit));
            position = limit;
            for (int i = 0; i < limit; i++) {
                if (i > 0 && Objects.equals(rows.get(i - 1).sectionName(), rows.get(i).sectionName())) continue;
                if (Math.abs(i - requested) < Math.abs(position - requested)) position = i;
            }
        }
        lessonRepository.restoreExamLesson(saved.id(), examId);
        ids.add(position, saved.id());
        lessonRepository.batchUpdateOrders(ids);
        return true;
    }

    /** Tên chương chứa bài thi giữa kỳ. */
    public static final String MIDTERM_CHAPTER = "Kiểm tra giữa kỳ";
    /** Tên chương chứa bài thi cuối kỳ (luôn là chương cuối của khóa học). */
    public static final String FINAL_CHAPTER = "Kiểm tra cuối kỳ";

    /**
     * Dữ liệu bài học của bài thi giữa kỳ/cuối kỳ: nằm trong chương thi riêng, skill_type EXAM, hiển thị ngay.
     */
    public static LessonInput examLessonInput(String examType, String level) {
        boolean isFinal = CourseExamRepository.FINAL.equalsIgnoreCase(examType);
        return new LessonInput(
                isFinal ? "Bài thi cuối kỳ" : "Bài thi giữa kỳ",
                isFinal ? FINAL_CHAPTER : MIDTERM_CHAPTER,
                isFinal ? "Bài thi cuối kỳ, kiểm tra kiến thức toàn khóa học."
                        : "Bài thi giữa kỳ, kiểm tra kiến thức các chương phía trước.",
                isFinal ? "Hoàn thành bài thi cuối kỳ để hoàn thành khóa học."
                        : "Hoàn thành bài thi giữa kỳ để mở khóa các chương tiếp theo.",
                "EXAM",
                LessonStatusEnum.ACTIVE.name(),
                null,
                JlptExamStructure.of(level).durationMinutes(),
                false);
    }

    /**
     * Cập nhật thông tin khóa học (mã khóa học giữ nguyên), không tìm thấy thì báo lỗi.
     */
    @Transactional
    @CacheEvict(value = {"courses", "courseDetails", "lessons", "exams"}, allEntries = true)
    public void updateCourse(long courseId, String title, String level, Double price, Double discountPrice,
                             String shortDescription, String description, String thumbnailUrl, String objectives,
                             String prerequisites, String targetAudience, Long finalExamId, Long midtermExamId,
                             boolean confirmMaintenance) {
        if (finalExamId != null || midtermExamId != null) {
            prepareExamChange(List.of(courseId), confirmMaintenance);
        }
        if (courseRepository.update(courseId, title, level, price, discountPrice,
                shortDescription, description, thumbnailUrl, objectives, prerequisites, targetAudience) == 0) {
            throw new IllegalArgumentException("Không tìm thấy khóa học cần sửa.");
        }
        assignExams(courseId, level, finalExamId, midtermExamId);
    }

    /**
     * Chuyển trạng thái khóa học (DRAFT, PUBLISHED, ARCHIVED); chỉ cho xuất bản khi có ít nhất một bài học đang hoạt động.
     */
    @Transactional
    @CacheEvict(value = {"courses", "courseDetails", "lessons", "exams"}, allEntries = true)
    public void transitionCourseStatus(long courseId, String requestedStatus) {
        String targetStatus = normalizeStatus(requestedStatus);
        if (!VALID_STATUSES.contains(targetStatus)) {
            throw new IllegalArgumentException("Vui lòng chọn trạng thái khóa học hợp lệ.");
        }

        String currentStatus = courseRepository.findStatusById(courseId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy khóa học cần chuyển trạng thái."));
        if (targetStatus.equals(normalizeStatus(currentStatus))) return;

        if ("PUBLISHED".equals(targetStatus) && lessonRepository != null) {
            List<String> problems = findExamProblems(courseId);
            if (!problems.isEmpty()) throw new IllegalArgumentException(String.join(" ", problems));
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

    /** Không bắt buộc có hai kỳ thi, chỉ kiểm tra các đề đã gắn. */
    @Transactional(readOnly = true)
    public List<String> findExamProblems(long courseId) {
        List<String> problems = new ArrayList<>();
        if (courseExamRepository == null || lessonRepository == null) return problems;
        Map<Long, CourseExamRepository.CourseExam> exams = courseExamRepository.findLinkedExams(courseId);
        var links = lessonRepository.findExamLessons(courseId);
        for (var exam : exams.values()) {
            if (!exam.isPublished()) {
                problems.add("Đề “" + exam.title() + "” chưa xuất bản. Hãy xuất bản hoặc gỡ đề.");
            } else if ((exam.isMidterm() || exam.isFinal())
                    && links.stream().filter(l -> l.examId() == exam.examId()).count() != 1) {
                problems.add("Đề “" + exam.title() + "” không có đúng một bài thi tương ứng. Hãy kiểm tra hoặc gỡ đề.");
            }
        }
        List<LessonRow> lessons = lessonRepository.findByCourse(courseId);
        for (var link : links) {
            var exam = exams.get(link.examId());
            if (exam == null) {
                problems.add("Không tìm thấy đề thi đã gắn. Hãy kiểm tra lại liên kết đề.");
            } else if (lessons.stream().noneMatch(l -> l.id() == link.lessonId() && l.isVisible())) {
                problems.add("Bài thi “" + exam.title() + "” đang bị ẩn. Hãy hiển thị bài thi hoặc gỡ đề.");
            }
        }
        return problems;
    }

    /**
     * Chuẩn hóa trạng thái: ACTIVE thành PUBLISHED, INACTIVE/UNPUBLISHED thành DRAFT.
     */
    private String normalizeStatus(String status) {
        String value = status == null ? "" : status.trim().toUpperCase(Locale.ROOT);
        return switch (value) {
            case "ACTIVE", "PUBLIC" -> "PUBLISHED";
            case "INACTIVE", "UNPUBLISHED" -> "DRAFT";
            default -> value;
        };
    }
}
