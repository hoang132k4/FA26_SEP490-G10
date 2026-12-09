package com.jeps.modules.manager.lessons.service;

import com.jeps.common.constants.LessonStatusEnum;
import com.jeps.common.constants.SkillTypeEnum;
import com.jeps.modules.manager.courses.dto.CourseOption;
import com.jeps.modules.manager.courses.repository.CourseExamRepository;
import com.jeps.modules.manager.courses.service.CourseService;
import com.jeps.modules.manager.lessons.dto.LessonDtos.LessonInput;
import com.jeps.modules.manager.lessons.dto.LessonDtos.LessonRow;
import com.jeps.modules.manager.lessons.repository.LessonRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Nghiệp vụ quản lý bài học của khóa học: tạo, sửa, xóa, đổi trạng thái, quản lý chương và sắp xếp bài học.
 * order_index luôn là dãy liên tục 1..N trên toàn khóa học; mọi thao tác làm xáo trộn thứ tự đều đánh lại thứ tự.
 */
@Service
public class LessonService {

    private static final int MAX_TITLE_LENGTH = 150;
    private static final int MAX_SECTION_LENGTH = 150;
    private static final int MAX_DESCRIPTION_LENGTH = 500;
    private static final int MAX_CONTENT_LENGTH = 50000;
    private static final int MAX_DURATION_MINUTES = 360;

    private static final String UNASSIGNED_CHAPTER = "Chưa phân chương";

    private final LessonRepository lessonRepository;
    private final CourseService courseService;
    private CourseExamRepository courseExamRepository;

    /**
     * Khởi tạo service với repository bài học và service khóa học.
     */
    public LessonService(LessonRepository lessonRepository, CourseService courseService) {
        this.lessonRepository = lessonRepository;
        this.courseService = courseService;
    }

    /**
     * Gắn repository đề thi của khóa học (nếu có) để tạo bài thi giữa kỳ.
     */
    @Autowired(required = false)
    public void setCourseExamRepository(CourseExamRepository courseExamRepository) {
        this.courseExamRepository = courseExamRepository;
    }

    /**
     * Lấy toàn bộ bài học của khóa học theo thứ tự.
     */
    @Transactional(readOnly = true)
    public List<LessonRow> findLessons(long courseId) {
        return lessonRepository.findByCourse(courseId);
    }

    /**
     * Lấy một bài học theo ID.
     */
    @Transactional(readOnly = true)
    public Optional<LessonRow> findLesson(long lessonId) {
        return lessonRepository.findById(lessonId);
    }

    /**
     * Trong danh sách bài học, lấy những bài đã có flashcard; lỗi truy vấn thì trả về tập rỗng.
     */
    @Transactional(readOnly = true)
    public Set<Long> findLessonIdsWithFlashcards(List<Long> lessonIds) {
        if (lessonIds == null || lessonIds.isEmpty()) return Set.of();
        try {
            return lessonRepository.findLessonIdsWithFlashcards(lessonIds);
        } catch (Exception exception) {
            return Set.of();
        }
    }

    /**
     * Trong danh sách bài học, lấy những bài đã có bài luyện tập; lỗi truy vấn thì trả về tập rỗng.
     */
    @Transactional(readOnly = true)
    public Set<Long> findLessonIdsWithExercises(List<Long> lessonIds) {
        if (lessonIds == null || lessonIds.isEmpty()) return Set.of();
        try {
            return lessonRepository.findLessonIdsWithExercises(lessonIds);
        } catch (Exception exception) {
            return Set.of();
        }
    }

    /**
     * Bài có flashcard / bài có bài luyện tập do manager tạo (bỏ qua bài tập tự sinh) trong khóa học,
     * lấy bằng 1 truy vấn; lỗi truy vấn thì trả về tập rỗng.
     */
    @Transactional(readOnly = true)
    public LessonRepository.LessonKindIds findLessonKindIds(Long courseId) {
        if (courseId == null) return new LessonRepository.LessonKindIds(Set.of(), Set.of());
        try {
            return lessonRepository.findLessonKindIds(courseId);
        } catch (Exception exception) {
            return new LessonRepository.LessonKindIds(Set.of(), Set.of());
        }
    }

    /**
     * Kiểm tra bài học đã có học viên học chưa.
     */
    @Transactional(readOnly = true)
    public boolean hasLearnersStudied(long lessonId) {
        return lessonRepository.hasLearnersStudied(lessonId);
    }

    /**
     * Lấy các bài học đã có học viên học; lỗi truy vấn thì trả về tập rỗng.
     */
    @Transactional(readOnly = true)
    public Set<Long> findStudiedLessonIds(long courseId, List<Long> lessonIds) {
        if (lessonIds == null || lessonIds.isEmpty()) return Set.of();
        try {
            return lessonRepository.findStudiedLessonIds(courseId, lessonIds);
        } catch (Exception exception) {
            return Set.of();
        }
    }

    /**
     * Tạo bài học thuộc một kỹ năng: kiểm tra dữ liệu, không trùng tên trong cùng chương,
     * luôn tạo ở trạng thái ẩn (INACTIVE) rồi đánh lại thứ tự khóa học. Trả về ID bài học mới.
     */
    @Transactional
    @CacheEvict(value = {"lessons", "courseDetails"}, allEntries = true)
    public long create(long courseId, LessonInput rawInput) {
        LessonInput input = validate(rawInput, false);
        ensureNotExamChapter(courseId, input.sectionName());
        courseService.findCourse(courseId)
                .orElseThrow(() -> new IllegalArgumentException("Khóa học đã chọn không còn tồn tại."));

        boolean duplicate = lessonRepository.findByCourse(courseId).stream()
                .anyMatch(r -> Objects.equals(r.sectionName(), input.sectionName()) && r.title().equalsIgnoreCase(input.title()));
        if (duplicate) {
            throw new IllegalArgumentException("Tên bài học “" + input.title() + "” đã tồn tại trong chương này.");
        }

        LessonInput inactiveInput = new LessonInput(
                input.title(),
                input.sectionName(),
                input.description(),
                input.content(),
                input.skill(),
                LessonStatusEnum.INACTIVE.name(),
                input.orderIndex(),
                input.durationMinutes(),
                input.freePreview());

        int orderIndex = inactiveInput.orderIndex() == null || inactiveInput.orderIndex() < 1
                ? lessonRepository.nextOrderIndex(courseId)
                : inactiveInput.orderIndex();
        long lessonId = lessonRepository.insert(courseId, inactiveInput, orderIndex);
        normalizeOrders(courseId);
        return lessonId;
    }

    /**
     * Tạo bài học ở cột "Khác" (không thuộc kỹ năng nào), luôn ở trạng thái ẩn và nằm cuối khóa học.
     */
    @Transactional
    @CacheEvict(value = {"lessons", "courseDetails"}, allEntries = true)
    public long createOther(long courseId, LessonInput rawInput) {
        LessonInput input = validate(rawInput, true);
        ensureNotExamChapter(courseId, input.sectionName());
        courseService.findCourse(courseId)
                .orElseThrow(() -> new IllegalArgumentException("Khóa học đã chọn không còn tồn tại."));

        boolean duplicate = lessonRepository.findByCourse(courseId).stream()
                .anyMatch(r -> Objects.equals(r.sectionName(), input.sectionName()) && r.title().equalsIgnoreCase(input.title()));
        if (duplicate) {
            throw new IllegalArgumentException("Tên bài học “" + input.title() + "” đã tồn tại trong chương này.");
        }

        LessonInput inactiveInput = new LessonInput(
                input.title(),
                input.sectionName(),
                input.description(),
                input.content(),
                input.skill(),
                LessonStatusEnum.INACTIVE.name(),
                input.orderIndex(),
                input.durationMinutes(),
                input.freePreview());

        int orderIndex = lessonRepository.nextOrderIndex(courseId);
        long lessonId = lessonRepository.insert(courseId, inactiveInput, orderIndex);
        normalizeOrders(courseId);
        return lessonId;
    }

    /**
     * Cập nhật bài học thuộc một kỹ năng; không cho trùng tên trong cùng chương, đổi vị trí thì đánh lại thứ tự.
     */
    @Transactional
    @CacheEvict(value = {"lessons", "courseDetails"}, allEntries = true)
    public void update(long lessonId, LessonInput rawInput) {
        LessonRow existing = requireLesson(lessonId);
        LessonInput input = validate(rawInput, false);
        ensureNotExamChapter(existing.courseId(), input.sectionName());

        boolean duplicate = lessonRepository.findByCourse(existing.courseId()).stream()
                .anyMatch(r -> r.id() != lessonId && Objects.equals(r.sectionName(), input.sectionName()) && r.title().equalsIgnoreCase(input.title()));
        if (duplicate) {
            throw new IllegalArgumentException("Tên bài học “" + input.title() + "” đã tồn tại trong chương này.");
        }

        int orderIndex = input.orderIndex() == null || input.orderIndex() < 1
                ? existing.order()
                : input.orderIndex();
        lessonRepository.update(lessonId, input, orderIndex);

        // Đổi vị trí hoặc đổi chương đều có thể làm các bài cùng chương không còn liền nhau.
        boolean orderChanged = orderIndex != existing.order();
        if (orderChanged || !Objects.equals(chapterOf(input.sectionName()), getChapterName(existing))) {
            normalizeOrders(existing.courseId());
        }
    }

    /**
     * Cập nhật bài học ở cột "Khác"; bài kiểm tra cột mốc được giữ nguyên skill_type EXAM/MILESTONE.
     */
    @Transactional
    @CacheEvict(value = {"lessons", "courseDetails"}, allEntries = true)
    public void updateOther(long lessonId, LessonInput rawInput) {
        LessonRow existing = requireLesson(lessonId);
        if (SkillTypeEnum.fromParam(existing.skillValue()) != null) {
            throw new IllegalArgumentException("Bài học này không thuộc cột Khác.");
        }
        LessonInput formInput = validate(rawInput, true);
        boolean examLesson = examLessonIds(existing.courseId()).contains(lessonId);
        // Bài thi luôn nằm trong chương thi riêng của nó: không cho chuyển bài thi sang chương khác.
        LessonInput validated = examLesson
                ? new LessonInput(formInput.title(), existing.sectionName(), formInput.description(), formInput.content(),
                        formInput.skill(), formInput.status(), formInput.orderIndex(), formInput.durationMinutes(),
                        formInput.freePreview())
                : formInput;
        if (!examLesson) {
            ensureNotExamChapter(existing.courseId(), validated.sectionName());
        }

        boolean duplicate = lessonRepository.findByCourse(existing.courseId()).stream()
                .anyMatch(r -> r.id() != lessonId && Objects.equals(r.sectionName(), validated.sectionName()) && r.title().equalsIgnoreCase(validated.title()));
        if (duplicate) {
            throw new IllegalArgumentException("Tên bài học “" + validated.title() + "” đã tồn tại trong chương này.");
        }

        // Bài thi cột mốc (skill_type = EXAM/MILESTONE) cũng nằm ở cột Khác: giữ nguyên dấu hiệu đó khi sửa,
        // nếu không bài thi sẽ bị biến thành bài học thường.
        String rawSkillType = lessonRepository.findRawSkillType(lessonId).orElse(null);
        LessonInput input = isMilestoneMarker(rawSkillType)
                ? new LessonInput(validated.title(), validated.sectionName(), validated.description(), validated.content(),
                        rawSkillType, validated.status(), validated.orderIndex(), validated.durationMinutes(),
                        validated.freePreview())
                : validated;

        lessonRepository.update(lessonId, input, existing.order());
        if (!Objects.equals(chapterOf(validated.sectionName()), getChapterName(existing))) {
            normalizeOrders(existing.courseId());
        }
    }

    /**
     * Kiểm tra skill_type có đánh dấu bài kiểm tra cột mốc (EXAM hoặc MILESTONE) không.
     */
    private boolean isMilestoneMarker(String rawSkillType) {
        return rawSkillType != null
                && ("EXAM".equalsIgnoreCase(rawSkillType.trim()) || "MILESTONE".equalsIgnoreCase(rawSkillType.trim()));
    }

    /**
     * Xóa bài học nếu chưa có học viên học, rồi đánh lại thứ tự khóa học.
     */
    @Transactional
    @CacheEvict(value = {"lessons", "courseDetails"}, allEntries = true)
    public void delete(long lessonId) {
        LessonRow existing = requireLesson(lessonId);
        Optional<LessonRepository.ExamLessonLink> examLink = examLessons(existing.courseId()).stream()
                .filter(link -> link.lessonId() == lessonId).findFirst();
        if (examLink.filter(LessonRepository.ExamLessonLink::isFinal).isPresent()) {
            throw new IllegalArgumentException("Không thể xóa bài thi cuối kỳ: mỗi khóa học luôn có một bài thi cuối kỳ.");
        }
        if (examLink.map(LessonRepository.ExamLessonLink::examId).filter(this::examHasResults).isPresent()) {
            throw new IllegalArgumentException("Bài thi này đã có học viên làm bài, không thể xóa!");
        }
        if (hasLearnersStudied(lessonId)) {
            throw new IllegalArgumentException("Bài học này đã có học viên học, không thể xóa!");
        }
        lessonRepository.delete(lessonId);
        normalizeOrders(existing.courseId());
    }

    /**
     * Đổi tên một chương trong khóa học; không đổi được tên chương bài thi và không dùng tên dành riêng cho chương thi.
     */
    @Transactional
    @CacheEvict(value = {"lessons", "courseDetails"}, allEntries = true)
    public void renameSection(long courseId, String oldName, String newName) {
        courseService.findCourse(courseId)
                .orElseThrow(() -> new IllegalArgumentException("Khóa học đã chọn không còn tồn tại."));
        if (examChapterNames(courseId).contains(chapterOf(oldName))) {
            throw new IllegalArgumentException("Không thể đổi tên chương bài thi.");
        }
        ensureNotExamChapter(courseId, newName);
        lessonRepository.renameSection(courseId, oldName, newName);
        // Đổi sang tên một chương đã có thì hai chương gộp lại: xếp các bài của chúng liền nhau.
        normalizeOrders(courseId);
    }

    /**
     * Xóa một chương: các bài học thuộc chương đó chuyển về "Chưa phân chương". Không xóa được chương bài thi.
     */
    @Transactional
    @CacheEvict(value = {"lessons", "courseDetails"}, allEntries = true)
    public void deleteSection(long courseId, String sectionName) {
        courseService.findCourse(courseId)
                .orElseThrow(() -> new IllegalArgumentException("Khóa học đã chọn không còn tồn tại."));
        if (examChapterNames(courseId).contains(chapterOf(sectionName))) {
            throw new IllegalArgumentException(
                    "Không thể xóa chương bài thi. Muốn bỏ bài thi giữa kỳ thì xóa bài thi trong chương.");
        }
        lessonRepository.clearSection(courseId, sectionName);
        normalizeOrders(courseId);
    }

    // ------------------------------------------------------------------ Bài thi giữa kỳ / cuối kỳ và thứ tự chương

    /** Kết quả di chuyển chương: đã di chuyển chưa, và phạm vi đề giữa kỳ có thay đổi không. */
    public record ChapterMoveResult(boolean moved, boolean midtermScopeChanged) { }

    /** Thông tin một chương bài thi trên trang quản lý bài học. */
    public record ExamChapterView(String chapterName, long lessonId, Long examId, boolean finalExam,
                                  String examTitle, String examStatus, long questionCount, boolean published) {

        /** Nhãn loại bài thi. */
        public String label() {
            return finalExam ? "Bài thi cuối kỳ" : "Bài thi giữa kỳ";
        }
    }

    /**
     * Các chương bài thi của khóa học theo tên chương, kèm thông tin đề thi được gắn.
     */
    @Transactional(readOnly = true)
    public Map<String, ExamChapterView> findExamChapters(long courseId) {
        List<LessonRepository.ExamLessonLink> links = examLessons(courseId);
        Map<String, ExamChapterView> views = new LinkedHashMap<>();
        if (links.isEmpty()) return views;
        Map<Long, CourseExamRepository.CourseExam> exams = courseExamRepository == null
                ? Map.of() : courseExamRepository.findLinkedExams(courseId);
        Map<Long, LessonRow> lessons = lessonRepository.findByCourse(courseId).stream()
                .collect(Collectors.toMap(LessonRow::id, l -> l, (a, b) -> a));
        for (LessonRepository.ExamLessonLink link : links) {
            LessonRow lesson = lessons.get(link.lessonId());
            if (lesson == null) continue;
            CourseExamRepository.CourseExam exam = link.examId() == null ? null : exams.get(link.examId());
            views.putIfAbsent(getChapterName(lesson), new ExamChapterView(getChapterName(lesson), lesson.id(),
                    link.examId(), link.isFinal(),
                    exam == null ? null : exam.title(), exam == null ? null : exam.status(),
                    exam == null ? 0 : exam.questionCount(), exam != null && exam.isPublished()));
        }
        return views;
    }

    /**
     * Thêm bài thi giữa kỳ vào chương thi riêng, đặt ngay sau chương afterChapter (bỏ trống thì dùng chương gợi ý).
     * Cần ít nhất 2 chương bài học và chương được chọn không phải chương bài học cuối cùng. Dùng lại đề giữa kỳ
     * của khóa học nếu đã có (chưa gắn bài nào), nếu chưa có thì tạo đề nháp mới. Trả về ID bài thi.
     */
    @Transactional
    @CacheEvict(value = {"lessons", "courseDetails"}, allEntries = true)
    public long addMidtermExam(long courseId, String afterChapter) {
        CourseOption course = courseService.findCourse(courseId)
                .orElseThrow(() -> new IllegalArgumentException("Khóa học đã chọn không còn tồn tại."));
        if (courseExamRepository == null) {
            throw new IllegalStateException("Chưa cấu hình kho đề thi của khóa học.");
        }
        if (examLessons(courseId).stream().anyMatch(LessonRepository.ExamLessonLink::isMidterm)) {
            throw new IllegalArgumentException("Khóa học đã có bài thi giữa kỳ.");
        }
        List<LessonRow> lessons = lessonRepository.findByCourse(courseId);
        List<String> contentChapters = new ArrayList<>(chaptersInOrder(lessons, examLessonIds(courseId)).keySet());
        if (contentChapters.size() < 2) {
            throw new IllegalArgumentException("Cần có ít nhất 2 chương bài học trước khi thêm bài thi giữa kỳ.");
        }
        String anchor = afterChapter == null || afterChapter.isBlank()
                ? suggestMidtermChapter(courseId).orElse(contentChapters.get(0))
                : afterChapter.trim();
        int anchorIndex = contentChapters.indexOf(anchor);
        if (anchorIndex < 0) {
            throw new IllegalArgumentException("Chương “" + anchor + "” không còn trong khóa học.");
        }
        if (anchorIndex == contentChapters.size() - 1) {
            throw new IllegalArgumentException("Bài thi giữa kỳ phải nằm trước ít nhất 1 chương bài học: hãy chọn chương khác.");
        }

        long examId = courseExamRepository.findExamId(courseId, CourseExamRepository.MIDTERM)
                .orElseGet(() -> courseExamRepository.insertDraftExam(courseId, CourseExamRepository.MIDTERM,
                        "Bài thi giữa kỳ - " + course.title(), course.level(),
                        "Đề thi giữa kỳ của khóa học, kiểm tra kiến thức các chương phía trước."));
        long lessonId = lessonRepository.insertExamLesson(courseId,
                CourseService.examLessonInput(CourseExamRepository.MIDTERM, course.level()),
                lessonRepository.nextOrderIndex(courseId), examId);

        // Bài thi vừa thêm nằm cuối danh sách: chuyển chương thi tới ngay sau chương được chọn.
        List<LessonRow> current = lessonRepository.findByCourse(courseId);
        String midtermChapter = getChapterName(current.stream().filter(l -> l.id() == lessonId).findFirst()
                .orElseThrow(() -> new IllegalStateException("Không đọc lại được bài thi giữa kỳ vừa tạo.")));
        Set<Long> finals = finalLessonIds(courseId);
        LinkedHashMap<String, List<LessonRow>> chapters = chaptersInOrder(current, finals);
        List<String> names = new ArrayList<>(chapters.keySet());
        names.remove(midtermChapter);
        names.add(names.indexOf(anchor) + 1, midtermChapter);
        applyOrder(flatten(chapters, names, current, finals));
        return lessonId;
    }

    /**
     * Chương gợi ý để đặt bài thi giữa kỳ phía sau: chương mà tổng thời lượng tính đến hết chương đó đạt
     * khoảng một nửa thời lượng khóa học (không tính bài thi), không phải chương bài học cuối cùng.
     * Khóa học chưa có thời lượng thì tính theo số bài học.
     */
    @Transactional(readOnly = true)
    public Optional<String> suggestMidtermChapter(long courseId) {
        LinkedHashMap<String, List<LessonRow>> chapters =
                chaptersInOrder(lessonRepository.findByCourse(courseId), examLessonIds(courseId));
        if (chapters.size() < 2) return Optional.empty();
        boolean useMinutes = chapters.values().stream().flatMap(List::stream).anyMatch(l -> minutes(l) > 0);
        List<String> names = new ArrayList<>(chapters.keySet());
        List<Integer> weights = names.stream()
                .map(name -> chapters.get(name).stream().mapToInt(l -> useMinutes ? minutes(l) : 1).sum())
                .toList();
        int total = weights.stream().mapToInt(Integer::intValue).sum();
        int cumulative = 0;
        for (int i = 0; i < names.size() - 1; i++) {
            cumulative += weights.get(i);
            if (cumulative * 2 >= total) return Optional.of(names.get(i));
        }
        return Optional.of(names.get(names.size() - 2));
    }

    /**
     * Cảnh báo (không chặn xuất bản) khi phần bài học trước bài thi giữa kỳ chiếm ngoài khoảng 30–70% thời lượng khóa học.
     */
    @Transactional(readOnly = true)
    public Optional<String> midtermBalanceWarning(long courseId) {
        List<LessonRepository.ExamLessonLink> links = examLessons(courseId);
        Optional<LessonRepository.ExamLessonLink> midterm = links.stream()
                .filter(LessonRepository.ExamLessonLink::isMidterm).findFirst();
        if (midterm.isEmpty()) return Optional.empty();
        Set<Long> examIds = new HashSet<>();
        links.forEach(link -> examIds.add(link.lessonId()));
        List<LessonRow> lessons = lessonRepository.findByCourse(courseId);
        List<LessonRow> content = lessons.stream().filter(l -> !examIds.contains(l.id())).toList();
        boolean useMinutes = content.stream().anyMatch(l -> minutes(l) > 0);
        int total = content.stream().mapToInt(l -> useMinutes ? minutes(l) : 1).sum();
        if (total == 0) return Optional.empty();
        int before = 0;
        for (LessonRow lesson : lessons) {
            if (lesson.id() == midterm.get().lessonId()) break;
            if (!examIds.contains(lesson.id())) before += useMinutes ? minutes(lesson) : 1;
        }
        int percent = Math.round(before * 100f / total);
        if (percent >= 30 && percent <= 70) return Optional.empty();
        return Optional.of("Phần bài học trước bài thi giữa kỳ chiếm " + percent + "% "
                + (useMinutes ? "thời lượng" : "số bài học") + " của khóa (khuyến nghị 30–70%).");
    }

    /**
     * Di chuyển cả một chương lên (direction < 0) hoặc xuống (direction > 0) một vị trí. Chương bài thi cuối kỳ
     * luôn đứng cuối nên không di chuyển được và không chương nào xuống dưới nó được.
     */
    @Transactional
    @CacheEvict(value = {"lessons", "courseDetails"}, allEntries = true)
    public ChapterMoveResult moveSection(long courseId, String sectionName, int direction) {
        courseService.findCourse(courseId)
                .orElseThrow(() -> new IllegalArgumentException("Khóa học đã chọn không còn tồn tại."));
        List<LessonRow> lessons = lessonRepository.findByCourse(courseId);
        List<LessonRepository.ExamLessonLink> links = examLessons(courseId);
        Set<Long> finals = new HashSet<>();
        links.stream().filter(LessonRepository.ExamLessonLink::isFinal).forEach(link -> finals.add(link.lessonId()));
        String chapter = chapterOf(sectionName);
        if (lessons.stream().anyMatch(l -> finals.contains(l.id()) && getChapterName(l).equals(chapter))) {
            throw new IllegalArgumentException("Chương bài thi cuối kỳ luôn nằm cuối khóa học, không thể di chuyển.");
        }

        LinkedHashMap<String, List<LessonRow>> chapters = chaptersInOrder(lessons, finals);
        List<String> names = new ArrayList<>(chapters.keySet());
        int index = names.indexOf(chapter);
        int target = index + Integer.signum(direction);
        if (index < 0 || direction == 0 || target < 0 || target >= names.size()) {
            return new ChapterMoveResult(false, false);
        }
        String neighbour = names.get(target);
        Collections.swap(names, index, target);
        applyOrder(flatten(chapters, names, lessons, finals));

        Set<String> midtermChapters = new HashSet<>();
        Set<Long> midtermIds = new HashSet<>();
        links.stream().filter(LessonRepository.ExamLessonLink::isMidterm).forEach(link -> midtermIds.add(link.lessonId()));
        lessons.stream().filter(l -> midtermIds.contains(l.id())).forEach(l -> midtermChapters.add(getChapterName(l)));
        return new ChapterMoveResult(true, midtermChapters.contains(chapter) || midtermChapters.contains(neighbour));
    }

    /** Các bài thi của khóa học (an toàn khi repository trả về null). */
    private List<LessonRepository.ExamLessonLink> examLessons(long courseId) {
        List<LessonRepository.ExamLessonLink> links = lessonRepository.findExamLessons(courseId);
        return links == null ? List.of() : links;
    }

    /** ID mọi bài thi của khóa học. */
    private Set<Long> examLessonIds(long courseId) {
        Set<Long> ids = new HashSet<>();
        examLessons(courseId).forEach(link -> ids.add(link.lessonId()));
        return ids;
    }

    /** ID bài thi cuối kỳ của khóa học. */
    private Set<Long> finalLessonIds(long courseId) {
        Set<Long> ids = new HashSet<>();
        examLessons(courseId).stream().filter(LessonRepository.ExamLessonLink::isFinal)
                .forEach(link -> ids.add(link.lessonId()));
        return ids;
    }

    /** Tên các chương đang chứa bài thi. */
    private Set<String> examChapterNames(long courseId) {
        Set<Long> ids = examLessonIds(courseId);
        if (ids.isEmpty()) return Set.of();
        Set<String> names = new HashSet<>();
        lessonRepository.findByCourse(courseId).stream().filter(l -> ids.contains(l.id()))
                .forEach(l -> names.add(getChapterName(l)));
        return names;
    }

    /**
     * Không cho bài học thường nằm trong chương bài thi, cũng không cho dùng tên dành riêng cho chương thi.
     */
    private void ensureNotExamChapter(long courseId, String sectionName) {
        String chapter = chapterOf(sectionName);
        if (chapter.equalsIgnoreCase(CourseService.MIDTERM_CHAPTER) || chapter.equalsIgnoreCase(CourseService.FINAL_CHAPTER)
                || examChapterNames(courseId).contains(chapter)) {
            throw new IllegalArgumentException("Chương “" + chapter + "” dành cho bài thi, hãy chọn chương khác.");
        }
    }

    /** Bài thi đã có học viên làm (có kết quả) chưa; lỗi truy vấn thì coi như đã có để không xóa nhầm. */
    private boolean examHasResults(Long examId) {
        if (examId == null || courseExamRepository == null) return false;
        try {
            return courseExamRepository.hasResults(examId);
        } catch (Exception exception) {
            return true;
        }
    }

    /** Tên chương của một giá trị section_name ("Chưa phân chương" nếu trống). */
    private static String chapterOf(String sectionName) {
        return sectionName == null || sectionName.isBlank() ? UNASSIGNED_CHAPTER : sectionName.trim();
    }

    private static int minutes(LessonRow lesson) {
        return lesson.durationMinutes() == null ? 0 : Math.max(lesson.durationMinutes(), 0);
    }

    /**
     * Nhóm bài học theo chương, chương xếp theo lần xuất hiện đầu tiên trong thứ tự hiện tại; bỏ qua các bài excludedIds.
     */
    private LinkedHashMap<String, List<LessonRow>> chaptersInOrder(List<LessonRow> lessons, Set<Long> excludedIds) {
        LinkedHashMap<String, List<LessonRow>> chapters = new LinkedHashMap<>();
        for (LessonRow lesson : lessons) {
            if (excludedIds.contains(lesson.id())) continue;
            chapters.computeIfAbsent(getChapterName(lesson), key -> new ArrayList<>()).add(lesson);
        }
        return chapters;
    }

    /**
     * Thứ tự toàn khóa: lần lượt các bài của từng chương theo chapterNames, cuối cùng là bài thi cuối kỳ.
     */
    private static List<Long> flatten(Map<String, List<LessonRow>> chapters, List<String> chapterNames,
                                      List<LessonRow> lessons, Set<Long> finalIds) {
        List<Long> ids = new ArrayList<>();
        chapterNames.forEach(name -> chapters.getOrDefault(name, List.of()).forEach(lesson -> ids.add(lesson.id())));
        lessons.stream().filter(lesson -> finalIds.contains(lesson.id())).forEach(lesson -> ids.add(lesson.id()));
        return ids;
    }

    /**
     * Đổi trạng thái hiển thị của bài học; không truyền trạng thái thì đảo trạng thái hiện tại. Trả về trạng thái mới.
     */
    @Transactional
    @CacheEvict(value = {"lessons", "courseDetails"}, allEntries = true)
    public LessonStatusEnum changeStatus(long lessonId, LessonStatusEnum requestedStatus) {
        LessonRow existing = requireLesson(lessonId);
        LessonStatusEnum nextStatus = requestedStatus == null
                ? existing.status().toggled()
                : requestedStatus;
        lessonRepository.updateStatus(lessonId, nextStatus);
        return nextStatus;
    }

    /**
     * Di chuyển bài học lên (direction < 0) hoặc xuống (direction > 0) một vị trí trong cột kỹ năng của chương.
     * Trả về false nếu không thể di chuyển.
     */
    @Transactional
    @CacheEvict(value = {"lessons", "courseDetails"}, allEntries = true)
    public boolean moveInColumn(long lessonId, int direction, String chapter, String columnSkillValues) {
        LessonRow existing = requireLesson(lessonId);
        long courseId = existing.courseId();
        List<LessonRow> allLessons = new ArrayList<>(lessonRepository.findByCourse(courseId));

        String targetChapter = (chapter != null && !chapter.isBlank())
                ? chapter.trim()
                : getChapterName(existing);

        List<String> acceptedSkills = (columnSkillValues != null && !columnSkillValues.isBlank())
                ? List.of(columnSkillValues.split(","))
                : defaultColumnForSkill(existing.skillValue());

        List<LessonRow> columnLessons = allLessons.stream()
                .filter(l -> targetChapter.equals(getChapterName(l)))
                .filter(l -> matchesColumn(l.skillValue(), acceptedSkills))
                .toList();

        List<Long> columnIds = columnLessons.stream().map(LessonRow::id).toList();
        int currentIndex = columnIds.indexOf(lessonId);
        int targetIndex = currentIndex + direction;
        if (currentIndex < 0 || targetIndex < 0 || targetIndex >= columnIds.size()) {
            return false;
        }

        List<Long> reorderedIds = new ArrayList<>(columnIds);
        Collections.swap(reorderedIds, currentIndex, targetIndex);

        applyColumnOrder(allLessons, reorderedIds);
        return true;
    }

    /**
     * Sắp xếp lại các bài học trong một cột kỹ năng của chương theo danh sách ID gửi lên.
     * Danh sách phải khớp đúng các bài hiện có trong cột, nếu không thì từ chối.
     */
    @Transactional
    @CacheEvict(value = {"lessons", "courseDetails"}, allEntries = true)
    public void reorderInColumn(long courseId, String chapter, String columnSkillValues, List<Long> submittedIds) {
        List<LessonRow> allLessons = new ArrayList<>(lessonRepository.findByCourse(courseId));

        String targetChapter = chapter == null || chapter.isBlank() ? "Chưa phân chương" : chapter.trim();
        List<String> acceptedSkills = (columnSkillValues != null && !columnSkillValues.isBlank())
                ? List.of(columnSkillValues.split(","))
                : List.of();

        List<LessonRow> columnLessons = allLessons.stream()
                .filter(l -> targetChapter.equals(getChapterName(l)))
                .filter(l -> matchesColumn(l.skillValue(), acceptedSkills))
                .toList();

        List<Long> currentIds = columnLessons.stream().map(LessonRow::id).toList();
        List<Long> uniqueSubmitted = new ArrayList<>(new LinkedHashSet<>(submittedIds));

        if (uniqueSubmitted.size() != currentIds.size() || !uniqueSubmitted.containsAll(currentIds)) {
            throw new IllegalArgumentException(
                    "Danh sách bài học đã thay đổi trong lúc sắp xếp. Vui lòng tải lại trang rồi thử lại.");
        }

        applyColumnOrder(allLessons, uniqueSubmitted);
    }

    /**
     * Đặt các bài trong danh sách mới vào đúng các vị trí mà nhóm bài đó đang chiếm, giữ nguyên chỗ của các bài khác,
     * rồi lưu lại thứ tự toàn khóa học.
     */
    private void applyColumnOrder(List<LessonRow> allLessons, List<Long> reorderedIds) {
        Map<Long, LessonRow> lessonById = allLessons.stream()
                .collect(Collectors.toMap(LessonRow::id, l -> l));

        List<Integer> slots = new ArrayList<>();
        for (int i = 0; i < allLessons.size(); i++) {
            if (reorderedIds.contains(allLessons.get(i).id())) {
                slots.add(i);
            }
        }

        for (int k = 0; k < slots.size(); k++) {
            int slotIndex = slots.get(k);
            Long lessonId = reorderedIds.get(k);
            allLessons.set(slotIndex, lessonById.get(lessonId));
        }

        List<Long> orderedIds = allLessons.stream().map(LessonRow::id).toList();
        lessonRepository.batchUpdateOrders(orderedIds);
    }

    /**
     * Tên chương của bài học, bài chưa có chương thì là "Chưa phân chương".
     */
    private String getChapterName(LessonRow lesson) {
        String sectionName = lesson.sectionName();
        return sectionName == null || sectionName.isBlank() ? "Chưa phân chương" : sectionName.trim();
    }

    /**
     * Kiểm tra kỹ năng của bài học có thuộc cột đang xét không (cột "Khác" gồm các bài không có kỹ năng).
     */
    private boolean matchesColumn(String skillValue, List<String> acceptedSkills) {
        if (acceptedSkills.isEmpty() || acceptedSkills.contains("OTHER")) {
            return SkillTypeEnum.fromParam(skillValue) == null;
        }
        SkillTypeEnum skill = SkillTypeEnum.fromParam(skillValue);
        return skill != null && acceptedSkills.contains(skill.getValue());
    }

    /**
     * Cột mặc định theo kỹ năng: Từ vựng + Kanji, Ngữ pháp, Đọc + Nghe, hoặc "Khác".
     */
    private List<String> defaultColumnForSkill(String skillValue) {
        SkillTypeEnum skill = SkillTypeEnum.fromParam(skillValue);
        if (skill == null) {
            return List.of("OTHER");
        }
        return switch (skill) {
            case VOCABULARY, KANJI -> List.of("VOCABULARY", "KANJI");
            case GRAMMAR -> List.of("GRAMMAR");
            case READING, LISTENING -> List.of("READING", "LISTENING");
        };
    }

    /**
     * Di chuyển bài học lên hoặc xuống một vị trí trong cột mặc định của kỹ năng. Trả về false nếu không thể di chuyển.
     */
    @Transactional
    @CacheEvict(value = {"lessons", "courseDetails"}, allEntries = true)
    public boolean move(long lessonId, int direction) {
        return moveInColumn(lessonId, direction, null, null);
    }

    /**
     * Lưu thứ tự từ chế độ sắp xếp theo kỹ năng. Danh sách ID gửi lên phải khớp đúng các bài hiện có của kỹ năng,
     * nếu không thì từ chối toàn bộ yêu cầu.
     */
    @Transactional
    @CacheEvict(value = {"lessons", "courseDetails"}, allEntries = true)
    public void saveOrder(long courseId, String skill, List<Long> submittedIds) {
        String skillValue = resolveSkillValue(skill);
        List<Long> currentIds = lessonRepository.findIdsInOrder(courseId, skillValue);
        List<Long> uniqueIds = new ArrayList<>(new LinkedHashSet<>(submittedIds));
        if (uniqueIds.size() != currentIds.size() || !uniqueIds.containsAll(currentIds)) {
            throw new IllegalArgumentException(
                    "Danh sách bài học đã thay đổi trong lúc sắp xếp. Vui lòng tải lại trang rồi thử lại.");
        }
        // Chỉ hoán đổi vị trí các bài của kỹ năng này, giữ nguyên chỗ của các bài khác trong khóa học.
        applyColumnOrder(new ArrayList<>(lessonRepository.findByCourse(courseId)), uniqueIds);
        // Bài của kỹ năng có thể đổi chỗ sang vùng của chương khác: xếp lại để mỗi chương vẫn liền nhau.
        normalizeOrders(courseId);
    }

    /**
     * Lưu thứ tự 1..N theo danh sách ID.
     */
    private void applyOrder(List<Long> orderedIds) {
        if (orderedIds == null || orderedIds.isEmpty()) return;
        lessonRepository.batchUpdateOrders(orderedIds);
    }

    /**
     * Đánh lại order_index liên tục 1..N trên toàn khóa học (không theo từng kỹ năng),
     * vì cả màn hình quản lý lẫn lịch trình học của học viên đều sắp xếp bài theo thứ tự toàn khóa.
     * Các bài cùng chương luôn liền nhau (chương giữ thứ tự xuất hiện đầu tiên) và bài thi cuối kỳ luôn ở cuối,
     * nhờ vậy bài thi giữa kỳ (một chương riêng) luôn nằm giữa hai chương. Thứ tự không đổi thì không ghi lại.
     */
    private void normalizeOrders(long courseId) {
        List<LessonRow> lessons = lessonRepository.findByCourse(courseId);
        if (lessons == null || lessons.isEmpty()) return;
        Set<Long> finals = finalLessonIds(courseId);
        LinkedHashMap<String, List<LessonRow>> chapters = chaptersInOrder(lessons, finals);
        List<Long> ordered = flatten(chapters, new ArrayList<>(chapters.keySet()), lessons, finals);
        boolean alreadyNormalized = ordered.equals(lessons.stream().map(LessonRow::id).toList());
        for (int i = 0; alreadyNormalized && i < lessons.size(); i++) {
            alreadyNormalized = lessons.get(i).order() == i + 1;
        }
        if (!alreadyNormalized) {
            applyOrder(ordered);
        }
    }

    /**
     * Lấy bài học theo ID, không có thì báo lỗi.
     */
    private LessonRow requireLesson(long lessonId) {
        return lessonRepository.findById(lessonId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy bài học cần thao tác."));
    }

    /**
     * Chuẩn hóa kỹ năng từ tham số, không hợp lệ thì mặc định là Từ vựng.
     */
    private String resolveSkillValue(String rawSkill) {
        SkillTypeEnum skill = SkillTypeEnum.fromParam(rawSkill);
        return skill == null ? SkillTypeEnum.VOCABULARY.getValue() : skill.getValue();
    }

    /**
     * Kiểm tra và chuẩn hóa dữ liệu form bài học (tên, kỹ năng, chương, mô tả, nội dung, thời lượng, vị trí).
     * allowOtherSkill = true cho phép bài không có kỹ năng (cột "Khác").
     */
    private LessonInput validate(LessonInput rawInput, boolean allowOtherSkill) {
        if (rawInput == null) {
            throw new IllegalArgumentException("Không nhận được dữ liệu bài học.");
        }
        String title = trim(rawInput.title());
        if (title == null) {
            throw new IllegalArgumentException("Vui lòng nhập tên bài học.");
        }
        if (title.length() > MAX_TITLE_LENGTH) {
            throw new IllegalArgumentException("Tên bài học tối đa " + MAX_TITLE_LENGTH + " ký tự.");
        }

        SkillTypeEnum skill = SkillTypeEnum.fromParam(rawInput.skill());
        boolean explicitOther = rawInput.skill() == null || "OTHER".equalsIgnoreCase(rawInput.skill().trim());
        if (skill == null && (!allowOtherSkill || !explicitOther)) {
            throw new IllegalArgumentException("Vui lòng chọn kỹ năng cho bài học.");
        }

        LessonStatusEnum status = LessonStatusEnum.fromParam(rawInput.status());

        String sectionName = trim(rawInput.sectionName());
        if (sectionName != null && sectionName.length() > MAX_SECTION_LENGTH) {
            throw new IllegalArgumentException("Chương / Phần tối đa " + MAX_SECTION_LENGTH + " ký tự.");
        }

        String description = trim(rawInput.description());
        if (description != null && description.length() > MAX_DESCRIPTION_LENGTH) {
            throw new IllegalArgumentException("Mô tả ngắn tối đa " + MAX_DESCRIPTION_LENGTH + " ký tự.");
        }

        String content = rawInput.content() == null ? null : rawInput.content().trim();
        if (content != null && content.isEmpty()) {
            content = null;
        }
        if (content != null && content.length() > MAX_CONTENT_LENGTH) {
            throw new IllegalArgumentException("Nội dung bài học tối đa " + MAX_CONTENT_LENGTH + " ký tự.");
        }

        Integer duration = rawInput.durationMinutes();
        if (duration != null && (duration < 0 || duration > MAX_DURATION_MINUTES)) {
            throw new IllegalArgumentException(
                    "Thời lượng phải nằm trong khoảng 0–" + MAX_DURATION_MINUTES + " phút.");
        }

        Integer order = rawInput.orderIndex();
        if (order != null && order < 1) {
            order = null;
        }

        return new LessonInput(
                title,
                sectionName,
                description,
                content,
                skill == null ? null : skill.getValue(),
                status.name(),
                order,
                duration,
                rawInput.freePreview());
    }

    /**
     * Cắt khoảng trắng, chuỗi rỗng thì trả về null.
     */
    private String trim(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
