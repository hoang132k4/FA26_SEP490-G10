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
    @CacheEvict(value = {"courses", "courseDetails", "lessons"}, allEntries = true)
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
    @CacheEvict(value = {"courses", "courseDetails", "lessons"}, allEntries = true)
    public void removeExamFromCourse(long courseId, String examType) {
        if (!CourseExamRepository.MIDTERM.equals(examType) && !CourseExamRepository.FINAL.equals(examType)) {
            throw new IllegalArgumentException("Chỉ có thể gỡ đề giữa kỳ hoặc cuối kỳ.");
        }
        long examId = courseExamRepository.findExamId(courseId, examType)
                .orElseThrow(() -> new IllegalStateException("Khóa học chưa gắn đề thi này."));
        if (courseExamRepository.unassignExam(examId, courseId) != 1) {
            throw new IllegalStateException("Đề thi đã thay đổi. Vui lòng tải lại trang.");
        }
        courseExamRepository.deleteExamLessons(examId, courseId);
        draftAfterExamChange(courseId);
    }

    private void draftAfterExamChange(long courseId) {
        if (!courseRepository.draftIfPublished(courseId)) return;
        for (Long userId : courseRepository.enrolledUserIds(courseId)) {
            notifications.createUserNotification(userId, "Khóa học đang được bảo trì",
                    "Khóa học đang được cập nhật nội dung bài kiểm tra. Vui lòng chờ khóa học được xuất bản lại.",
                    "COURSE", "bi-tools", "text-warning", "/courses/" + courseId);
        }
    }

    public boolean hasExam(long courseId, String type) {
        return courseExamRepository.findExamId(courseId, type).isPresent();
    }

    /**
     * Gắn một đề thi (MIDTERM hoặc FINAL) đã xuất bản vào khóa học và tạo bài thi tương ứng.
     */
    @Transactional
    @CacheEvict(value = {"courses", "courseDetails", "lessons"}, allEntries = true)
    public void assignExamToCourse(long courseId, String examType, long examId) {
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
            int nextOrder = lessonRepository.nextOrderIndex(courseId);
            int midtermOrder = nextOrder;
            // Khi thêm giữa kỳ sau, chuyển bài cuối kỳ xuống cuối và dùng lại vị trí vừa trống.
            var existingFinal = lessonRepository.findExamLessons(courseId).stream()
                    .filter(LessonRepository.ExamLessonLink::isFinal).findFirst();
            if (existingFinal.isPresent()) {
                long finalLessonId = existingFinal.get().lessonId();
                midtermOrder = lessonRepository.findByCourse(courseId).stream()
                        .filter(row -> row.id() == finalLessonId).findFirst().orElseThrow().order();
                lessonRepository.updateOrder(finalLessonId, nextOrder);
            }
            lessonRepository.insertExamLesson(courseId, examLessonInput(CourseExamRepository.MIDTERM, level),
                    midtermOrder, midtermExamId);
        }
        if (finalExamId != null) {
            if (courseExamRepository.assignExamToCourse(finalExamId, courseId, level, CourseExamRepository.FINAL) != 1) {
                throw new IllegalArgumentException("Đề cuối kỳ không còn phù hợp hoặc đã được gắn. Vui lòng chọn lại.");
            }
            lessonRepository.insertExamLesson(courseId, examLessonInput(CourseExamRepository.FINAL, level),
                    lessonRepository.nextOrderIndex(courseId), finalExamId);
        }
        if (midtermExamId != null || finalExamId != null) {
            draftAfterExamChange(courseId);
        }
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
    @CacheEvict(value = {"courses", "courseDetails", "lessons"}, allEntries = true)
    public void updateCourse(long courseId, String title, String level, Double price, Double discountPrice,
                             String shortDescription, String description, String thumbnailUrl, String objectives,
                             String prerequisites, String targetAudience, Long finalExamId, Long midtermExamId) {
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
     * Các vấn đề về bài thi khiến khóa học chưa xuất bản được (danh sách rỗng là hợp lệ):
     * đúng 1 bài giữa kỳ và 1 bài cuối kỳ, mỗi bài gắn một đề đã xuất bản, bài thi đang hiển thị,
     * trước và sau bài giữa kỳ đều có bài học, bài cuối kỳ nằm cuối khóa.
     */
    @Transactional(readOnly = true)
    public List<String> findExamProblems(long courseId) {
        List<String> problems = new java.util.ArrayList<>();
        if (lessonRepository == null || courseExamRepository == null) return problems;

        List<LessonRow> lessons = lessonRepository.findByCourse(courseId);
        List<LessonRepository.ExamLessonLink> links = lessonRepository.findExamLessons(courseId);
        Map<Long, CourseExamRepository.CourseExam> exams = courseExamRepository.findLinkedExams(courseId);
        List<LessonRepository.ExamLessonLink> finals = links.stream().filter(LessonRepository.ExamLessonLink::isFinal).toList();
        List<LessonRepository.ExamLessonLink> midterms = links.stream().filter(LessonRepository.ExamLessonLink::isMidterm).toList();

        if (midterms.isEmpty()) problems.add("Khóa học chưa có bài thi giữa kỳ. Hãy chọn đề khi sửa khóa học hoặc thêm lại bài đã gỡ ở mục Bài học.");
        if (midterms.size() > 1) problems.add("Khóa học chỉ được có 1 bài thi giữa kỳ (đang có " + midterms.size() + ").");
        if (finals.isEmpty()) problems.add("Khóa học chưa có bài thi cuối kỳ.");
        if (finals.size() > 1) problems.add("Khóa học chỉ được có 1 bài thi cuối kỳ (đang có " + finals.size() + ").");

        java.util.Set<Long> examLessonIds = new java.util.HashSet<>();
        links.forEach(link -> examLessonIds.add(link.lessonId()));
        for (LessonRepository.ExamLessonLink link : links) {
            String label = link.isFinal() ? "Bài thi cuối kỳ" : "Bài thi giữa kỳ";
            CourseExamRepository.CourseExam exam = link.examId() == null ? null : exams.get(link.examId());
            if (exam == null) {
                problems.add(label + " chưa được gắn đề thi.");
            } else if (!exam.isPublished()) {
                problems.add(label + ": đề “" + exam.title() + "” chưa xuất bản (gắn đủ câu hỏi rồi chuyển đề sang PUBLISHED).");
            }
            lessons.stream().filter(lesson -> lesson.id() == link.lessonId()).findFirst()
                    .filter(lesson -> lesson.status() != LessonStatusEnum.ACTIVE)
                    .ifPresent(lesson -> problems.add(label + " đang bị ẩn, hãy hiển thị bài thi."));
        }

        if (midterms.size() == 1 && finals.size() == 1) {
            List<Long> order = lessons.stream().map(LessonRow::id).toList();
            int midIndex = order.indexOf(midterms.get(0).lessonId());
            int finalIndex = order.indexOf(finals.get(0).lessonId());
            long before = lessons.subList(0, Math.max(midIndex, 0)).stream()
                    .filter(lesson -> !examLessonIds.contains(lesson.id())).count();
            long after = midIndex < 0 || finalIndex <= midIndex ? 0 : lessons.subList(midIndex + 1, finalIndex).stream()
                    .filter(lesson -> !examLessonIds.contains(lesson.id())).count();
            if (before == 0) problems.add("Trước bài thi giữa kỳ phải có ít nhất 1 chương bài học.");
            if (after == 0) problems.add("Giữa bài thi giữa kỳ và bài thi cuối kỳ phải có ít nhất 1 chương bài học.");
            if (finalIndex != order.size() - 1) problems.add("Bài thi cuối kỳ phải nằm cuối khóa học.");
        }
        return problems;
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
