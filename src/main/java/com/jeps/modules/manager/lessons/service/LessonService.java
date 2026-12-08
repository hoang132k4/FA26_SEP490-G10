package com.jeps.modules.manager.lessons.service;

import com.jeps.common.constants.LessonStatusEnum;
import com.jeps.common.constants.SkillTypeEnum;
import com.jeps.modules.manager.courses.service.CourseService;
import com.jeps.modules.manager.lessons.dto.LessonDtos.LessonInput;
import com.jeps.modules.manager.lessons.dto.LessonDtos.LessonRow;
import com.jeps.modules.manager.lessons.repository.LessonRepository;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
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

    private final LessonRepository lessonRepository;
    private final CourseService courseService;

    /**
     * Khởi tạo service với repository bài học và service khóa học.
     */
    public LessonService(LessonRepository lessonRepository, CourseService courseService) {
        this.lessonRepository = lessonRepository;
        this.courseService = courseService;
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

        boolean duplicate = lessonRepository.findByCourse(existing.courseId()).stream()
                .anyMatch(r -> r.id() != lessonId && Objects.equals(r.sectionName(), input.sectionName()) && r.title().equalsIgnoreCase(input.title()));
        if (duplicate) {
            throw new IllegalArgumentException("Tên bài học “" + input.title() + "” đã tồn tại trong chương này.");
        }

        int orderIndex = input.orderIndex() == null || input.orderIndex() < 1
                ? existing.order()
                : input.orderIndex();
        lessonRepository.update(lessonId, input, orderIndex);

        boolean orderChanged = orderIndex != existing.order();
        if (orderChanged) {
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
        LessonInput validated = validate(rawInput, true);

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
        if (hasLearnersStudied(lessonId)) {
            throw new IllegalArgumentException("Bài học này đã có học viên học, không thể xóa!");
        }
        lessonRepository.delete(lessonId);
        normalizeOrders(existing.courseId());
    }

    /**
     * Đổi tên một chương trong khóa học.
     */
    @Transactional
    @CacheEvict(value = {"lessons", "courseDetails"}, allEntries = true)
    public void renameSection(long courseId, String oldName, String newName) {
        courseService.findCourse(courseId)
                .orElseThrow(() -> new IllegalArgumentException("Khóa học đã chọn không còn tồn tại."));
        lessonRepository.renameSection(courseId, oldName, newName);
    }

    /**
     * Xóa một chương: các bài học thuộc chương đó chuyển về "Chưa phân chương".
     */
    @Transactional
    @CacheEvict(value = {"lessons", "courseDetails"}, allEntries = true)
    public void deleteSection(long courseId, String sectionName) {
        courseService.findCourse(courseId)
                .orElseThrow(() -> new IllegalArgumentException("Khóa học đã chọn không còn tồn tại."));
        lessonRepository.clearSection(courseId, sectionName);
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
     */
    private void normalizeOrders(long courseId) {
        applyOrder(lessonRepository.findByCourse(courseId).stream().map(LessonRow::id).toList());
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
