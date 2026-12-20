package com.jeps.modules.aisupplementary.service.impl;

import com.jeps.modules.aisupplementary.dto.AiSupplementaryDtos.*;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.CourseRegistration;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.course.service.CourseAccess;
import com.jeps.modules.course.repository.CourseRegistrationRepository;
import com.jeps.modules.course.repository.CourseRepository;
import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.aisupplementary.entity.AiSupplementaryPath;
import com.jeps.modules.aisupplementary.repository.AiSupplementaryPathRepository;
import com.jeps.modules.aisupplementary.service.LearnerVisibleLessons;
import com.jeps.modules.aisupplementary.service.LessonProgressService;
import com.jeps.modules.course.service.CourseRegistrationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class LessonProgressServiceImpl implements LessonProgressService {

    private final AiSupplementaryPathRepository aiSupplementaryPathRepository;
    private final CourseRegistrationRepository courseRegistrationRepository;
    private final LessonRepository lessonRepository;
    private final CourseRegistrationService courseRegistrationService;
    private final ObjectMapper objectMapper;

    @Autowired(required = false)
    private CourseRepository courseRepository;

    @Autowired(required = false)
    private com.jeps.modules.coin.service.CoinService coinService;

    /**
     * Lấy tiến độ từng bài học của học viên trong khóa học, kèm số bài suy ra từ dữ liệu cũ (progress_percent).
     */
    @Override
    @Transactional(readOnly = true)
    public LessonProgressMapDto getLessonProgress(Long userId, Long courseId) {
        if (userId == null || courseId == null) {
            return new LessonProgressMapDto();
        }
        if (!courseRegistrationService.isUserEnrolled(userId, courseId)) {
            return new LessonProgressMapDto();
        }

        LessonProgressMapDto dto = readScheduleProgress(userId, courseId);

        Optional<CourseRegistration> regOpt = courseRegistrationRepository.findByUserIdAndCourseId(userId, courseId);
        if (regOpt.isPresent()) {
            int currentPercent = regOpt.get().getProgressPercent() != null ? regOpt.get().getProgressPercent() : 0;
            int totalLessons = lessonRepository.countByCourseId(courseId);
            applyLegacyInferredCount(dto, currentPercent, totalLessons);
        }
        return dto;
    }

    /**
     * Đọc JSON tiến độ từng bài trong lịch trình học gần nhất của học viên cho khóa học (chưa áp dụng dữ liệu cũ).
     */
    private LessonProgressMapDto readScheduleProgress(Long userId, Long courseId) {
        Optional<AiSupplementaryPath> lpOpt = aiSupplementaryPathRepository
                .findFirstByUserIdAndCourseIdOrderByScheduledDateDescIdDesc(userId, courseId)
                .or(() -> aiSupplementaryPathRepository.findFirstByUserIdOrderByScheduledDateDescIdDesc(userId));

        if (lpOpt.isPresent() && courseId.equals(lpOpt.get().getCourseId())) {
            String json = lpOpt.get().getLessonProgress();
            log.debug("getLessonProgress raw json from lpId={}: {}", lpOpt.get().getId(), json);
            return parseProgressDto(json);
        }
        return new LessonProgressMapDto();
    }

    /**
     * Bản dùng dữ liệu đã tải sẵn của {@link #getCompletedLessonIds(Long, Long)}: cùng kết quả nhưng chỉ còn
     * truy vấn lịch trình học (không tải lại bài học, đăng ký, không đếm lại số bài).
     */
    @Override
    @Transactional(readOnly = true)
    public Set<Long> getCompletedLessonIds(Long userId, Long courseId,
            List<Lesson> allCourseLessons, CourseRegistration registration) {
        Set<Long> completedIds = new HashSet<>();
        if (userId == null || courseId == null || registration == null || registration.getStatus() == null
                || !isAccessEligible(registration.getStatus().trim())) {
            return completedIds;
        }
        List<Lesson> courseLessons = LearnerVisibleLessons.filter(allCourseLessons);
        if (courseLessons.isEmpty()) {
            return completedIds;
        }

        int progressPercent = registration.getProgressPercent() != null ? registration.getProgressPercent() : 0;
        LessonProgressMapDto progressDto = readScheduleProgress(userId, courseId);
        // Khớp countByCourseId: chỉ loại dòng giữ chỗ sau khi gỡ đề, vẫn tính bài ẩn thông thường.
        int totalLessons = (int) allCourseLessons.stream().filter(l -> !isReservedExam(l)).count();
        applyLegacyInferredCount(progressDto, progressPercent, totalLessons);

        int legacyCount = resolveLegacyCompletedCount(progressDto, progressPercent, courseLessons.size());
        for (int i = 0; i < courseLessons.size(); i++) {
            Lesson l = courseLessons.get(i);
            boolean isCompleted = progressDto.isLessonCompleted(l.getId())
                    || (legacyCount > 0 && (i + 1) <= legacyCount);
            if (isCompleted) {
                completedIds.add(l.getId());
            }
        }
        return completedIds;
    }

    /**
     * Đánh dấu hoàn thành một bài học: kiểm tra đăng ký và quyền sở hữu bài học, tự tạo lịch trình học nếu chưa có,
     * ghi tiến độ vào JSON lesson_progress rồi tính lại progress_percent của đăng ký khóa học.
     *
     * @return true nếu ghi nhận thành công, false nếu dữ liệu không hợp lệ hoặc học viên không có quyền
     */
    @Override
    @Transactional
    public boolean markLessonCompleted(Long userId, Long courseId, Long lessonId) {
        if (userId == null || courseId == null || lessonId == null) {
            log.warn("Invalid parameters to markLessonCompleted: userId={}, courseId={}, lessonId={}", userId, courseId, lessonId);
            return false;
        }

        // Khóa dòng đăng ký khóa học để tránh cập nhật tiến độ đồng thời
        Optional<CourseRegistration> regOpt = courseRegistrationRepository.findForUpdateByUserIdAndCourseId(userId, courseId)
                .or(() -> courseRegistrationRepository.findByUserIdAndCourseId(userId, courseId));
        CourseRegistration reg;
        if (regOpt.isEmpty()) {
            Optional<CourseRegistration> freeRegistration =
                    courseRegistrationService.ensureFreeRegistrationForAccess(userId, courseId);
            if (freeRegistration.isEmpty()) {
                log.warn("Enrollment validation failed: userId={} is not enrolled in courseId={}", userId, courseId);
                return false;
            }
            reg = freeRegistration.get();
        } else {
            reg = regOpt.get();
        }
        boolean wasCourseCompleted =
                CourseRegistration.STATUS_COMPLETED.equalsIgnoreCase(reg.getStatus());
        if (!isAccessEligible(reg.getStatus())) {
            log.warn("Lesson completion denied for ineligible registration: userId={}, courseId={}, status={}",
                    userId, courseId, reg.getStatus());
            return false;
        }

        Lesson lesson = lessonRepository.findById(lessonId).orElse(null);
        if (lesson == null || lesson.getCourse() == null || !lesson.getCourse().getId().equals(courseId)) {
            log.warn("Course-to-lesson validation failed: lessonId={} does not belong to courseId={}", lessonId, courseId);
            return false;
        }

        // Khóa dòng lịch trình học; nếu không có thì lấy bản mới nhất của khóa học làm dự phòng
        List<AiSupplementaryPath> lps = aiSupplementaryPathRepository.findForUpdateByUserIdAndCourseId(userId, courseId);
        AiSupplementaryPath lp = lps.isEmpty() ? null : lps.get(0);
        if (lp == null) {
            Optional<AiSupplementaryPath> fallbackLp = aiSupplementaryPathRepository
                    .findFirstByUserIdAndCourseIdOrderByScheduledDateDescIdDesc(userId, courseId)
                    .or(() -> aiSupplementaryPathRepository.findFirstByUserIdOrderByScheduledDateDescIdDesc(userId));
            lp = fallbackLp.filter(p -> courseId.equals(p.getCourseId())).orElse(null);
        }

        // Chưa có lịch trình học thì tự tạo mới trong lúc vẫn giữ khóa đăng ký
        if (lp == null) {
            Course enrolledCourse = (reg.getCourse() != null) ? reg.getCourse() :
                    (courseRepository != null ? courseRepository.findById(courseId).orElse(null) : null);
            String targetLevel = resolveLevelFromCourse(enrolledCourse);
            LocalDate startDate = reg.getRegisteredAt() != null
                    ? reg.getRegisteredAt().toLocalDate()
                    : LocalDate.now();

            lp = AiSupplementaryPath.builder()
                    .userId(userId)
                    .courseId(courseId)
                    .dailyHoursSetup(BigDecimal.ZERO) // Chưa thiết lập: học viên tự chọn ở màn hình thiết lập lịch trình
                    .targetLevel(targetLevel)
                    .currentLevel("UNKNOWN")
                    .pathStatus("ACTIVE")
                    .scheduledDate(startDate)
                    .build();
            lp = aiSupplementaryPathRepository.saveAndFlush(lp);
            log.info("Auto-provisioned initial AiSupplementaryPath id={} in markLessonCompleted for userId={}, courseId={}",
                    lp.getId(), userId, courseId);
        }

        LessonProgressMapDto progressDto = parseProgressDto(lp != null ? lp.getLessonProgress() : null);

        List<Lesson> allLessons = lessonRepository.findByCourseIdOrderByOrderIndexAsc(courseId);
        List<Lesson> courseLessons = LearnerVisibleLessons.filter(allLessons);
        int totalLessons = courseLessons.size();

        int currentPercent = reg.getProgressPercent() != null ? reg.getProgressPercent() : 0;
        applyLegacyInferredCount(progressDto, currentPercent, totalLessons);

        String lessonKey = String.valueOf(lessonId);
        LessonProgressItemDto item = progressDto.getLessons().get(lessonKey);
        String nowIso = Instant.now().toString();

        if (item == null) {
            item = LessonProgressItemDto.builder()
                    .status("COMPLETED")
                    .startedAt(nowIso)
                    .completedAt(nowIso)
                    .build();
            progressDto.getLessons().put(lessonKey, item);
        } else {
            if (!"COMPLETED".equalsIgnoreCase(item.getStatus())) {
                item.setStatus("COMPLETED");
                if (item.getCompletedAt() == null) {
                    item.setCompletedAt(nowIso);
                }
            }
        }

        if (lp != null) {
            try {
                String serialized = objectMapper.writeValueAsString(progressDto);
                lp.setLessonProgress(serialized);
                aiSupplementaryPathRepository.saveAndFlush(lp);
                log.info("Saved lesson_progress JSON for lpId={}, completedLessonId={}", lp.getId(), lessonId);
            } catch (JsonProcessingException e) {
                log.error("Failed to serialize LessonProgressMapDto: {}", e.getMessage());
            }
        }

        // Tiến độ = hợp của bài đã xác nhận hoàn thành và bài suy ra từ dữ liệu cũ; không bao giờ giảm
        boolean courseCompletedNow = false;
        if (totalLessons > 0) {
            int legacyCount = progressDto.getLegacyInferredCount() != null ? progressDto.getLegacyInferredCount() : 0;
            Set<Long> legacyInferredLessonIds = new HashSet<>();
            if (legacyCount > 0) {
                int count = Math.min(legacyCount, courseLessons.size());
                for (int i = 0; i < count; i++) {
                    legacyInferredLessonIds.add(courseLessons.get(i).getId());
                }
            }

            long completedCount = courseLessons.stream()
                    .filter(l -> progressDto.isLessonCompleted(l.getId()) || legacyInferredLessonIds.contains(l.getId()))
                    .count();

            int calculatedPercent = totalLessons > 0
                    ? (completedCount >= totalLessons
                            ? 100
                            : Math.min(99, (int) Math.round((completedCount * 100.0) / totalLessons)))
                    : 0;
            // Đang bảo trì và còn bài thi vừa bị gỡ chưa đậu: chưa chốt hoàn thành khóa, chờ khóa xuất bản lại.
            if (calculatedPercent >= 100 && CourseAccess.isDraft(lesson.getCourse())
                    && allLessons.stream().anyMatch(l -> isReservedExam(l) && !progressDto.isLessonCompleted(l.getId()))) {
                calculatedPercent = 99;
            }
            int newPercent = (wasCourseCompleted || currentPercent >= 100)
                    ? 100
                    : (!progressDto.getLessons().isEmpty()
                            ? calculatedPercent
                            : Math.max(currentPercent, calculatedPercent));
            reg.setProgressPercent(newPercent);
            if (newPercent >= 100) {
                reg.setStatus("COMPLETED");
                courseCompletedNow = !wasCourseCompleted;
            }
            courseRegistrationRepository.saveAndFlush(reg);
            log.info("Authoritative sync courseRegistration progressPercent={} (completedCount={}/{}) for userId={}, courseId={}",
                    newPercent, completedCount, totalLessons, userId, courseId);
        }
        if (coinService != null) {
            try {
                coinService.processVerifiedRewardByActivity(
                        userId, "LESSON", "LESSON_COMPLETION",
                        courseId + ":" + lessonId, BigDecimal.valueOf(100));
                if (courseCompletedNow) {
                    coinService.processVerifiedRewardByActivity(
                            userId, "LESSON", "COURSE_COMPLETION",
                            String.valueOf(courseId), BigDecimal.valueOf(100));
                }
            } catch (Exception ex) {
                log.warn("Could not process lesson Coin reward: {}", ex.getMessage());
            }
        }
        return true;
    }

    /**
     * Lấy tập ID bài học đã hoàn thành dựa trên danh sách bài học truyền vào (chỉ đọc tiến độ một lần, tránh N+1 query).
     */
    @Override
    @Transactional(readOnly = true)
    public Set<Long> getCompletedLessonIds(Long userId, Long courseId, List<Lesson> courseLessons, int progressPercent) {
        Set<Long> completedIds = new HashSet<>();
        if (userId == null || courseId == null || courseLessons == null || courseLessons.isEmpty()) {
            return completedIds;
        }
        if (!courseRegistrationService.isUserEnrolled(userId, courseId)) {
            return completedIds;
        }

        LessonProgressMapDto progressDto = getLessonProgress(userId, courseId);
        int totalLessons = courseLessons.size();

        for (Lesson l : courseLessons) {
            if (l != null && l.getId() != null && progressDto.isLessonCompleted(l.getId())) {
                completedIds.add(l.getId());
            }
        }

        // Dữ liệu cũ chưa có JSON: suy ra số bài đã học từ progress_percent
        int legacyCount = progressDto.getLegacyInferredCount() != null
                ? progressDto.getLegacyInferredCount()
                : (progressDto.getLessons().isEmpty() && progressPercent > 0 && totalLessons > 0
                    ? (int) Math.round((progressPercent / 100.0) * totalLessons)
                    : 0);

        if (legacyCount > 0) {
            int count = Math.min(legacyCount, courseLessons.size());
            for (int i = 0; i < count; i++) {
                Lesson l = courseLessons.get(i);
                if (l != null && l.getId() != null) {
                    completedIds.add(l.getId());
                }
            }
        }

        return completedIds;
    }

    /**
     * Kiểm tra một bài học đã hoàn thành chưa, có hỗ trợ dữ liệu cũ chỉ lưu progress_percent.
     */
    @Override
    public boolean isLessonCompleted(
            Long userId, Long courseId, Long lessonId,
            int lessonOrderIndex, int totalCourseLessons, int registrationProgressPercent) {

        if (userId == null || courseId == null || lessonId == null
                || !courseRegistrationService.isUserEnrolled(userId, courseId)) {
            return false;
        }
        LessonProgressMapDto progressDto = getLessonProgress(userId, courseId);
        if (progressDto.isLessonCompleted(lessonId)) {
            return true;
        }

        int legacyCount = resolveLegacyCompletedCount(progressDto, registrationProgressPercent, totalCourseLessons);

        if (legacyCount > 0) {
            if (lessonOrderIndex >= 1 && lessonOrderIndex <= totalCourseLessons) {
                if (lessonOrderIndex <= legacyCount) {
                    return true;
                }
            } else if (courseId != null && lessonId != null) {
                // order_index bắt đầu từ 0 hoặc không liên tục: xét theo thứ hạng của bài trong danh sách đã sắp xếp
                List<Lesson> sorted = LearnerVisibleLessons.filter(lessonRepository.findByCourseIdOrderByOrderIndexAsc(courseId));
                for (int i = 0; i < Math.min(legacyCount, sorted.size()); i++) {
                    if (sorted.get(i).getId().equals(lessonId)) {
                        return true;
                    }
                }
            }
        }

        return false;
    }

    /**
     * Lấy tập ID bài học đã hoàn thành của học viên trong khóa học (tự tải danh sách bài học hiển thị).
     */
    @Override
    @Transactional(readOnly = true)
    public Set<Long> getCompletedLessonIds(Long userId, Long courseId) {
        Set<Long> completedIds = new HashSet<>();
        if (userId == null || courseId == null) {
            return completedIds;
        }
        if (!courseRegistrationService.isUserEnrolled(userId, courseId)) {
            return completedIds;
        }
        List<Lesson> courseLessons = LearnerVisibleLessons.filter(lessonRepository.findByCourseIdOrderByOrderIndexAsc(courseId));
        if (courseLessons.isEmpty()) {
            return completedIds;
        }

        LessonProgressMapDto progressDto = getLessonProgress(userId, courseId);
        Optional<CourseRegistration> regOpt = courseRegistrationRepository.findByUserIdAndCourseId(userId, courseId);
        int progressPercent = regOpt.map(r -> r.getProgressPercent() != null ? r.getProgressPercent() : 0).orElse(0);

        int legacyCount = resolveLegacyCompletedCount(progressDto, progressPercent, courseLessons.size());

        for (int i = 0; i < courseLessons.size(); i++) {
            Lesson l = courseLessons.get(i);
            boolean isCompleted = progressDto.isLessonCompleted(l.getId())
                    || (legacyCount > 0 && (i + 1) <= legacyCount);
            if (isCompleted) {
                completedIds.add(l.getId());
            }
        }
        return completedIds;
    }

    /**
     * Chỉ đăng ký ở trạng thái ACTIVE hoặc COMPLETED mới được ghi nhận tiến độ học.
     */
    private boolean isAccessEligible(String status) {
        return CourseRegistration.STATUS_ACTIVE.equalsIgnoreCase(status)
                || CourseRegistration.STATUS_COMPLETED.equalsIgnoreCase(status);
    }

    private static boolean isReservedExam(Lesson lesson) {
        return lesson != null && "EXAM".equals(lesson.getSkillType()) && lesson.getExamId() == null
                && "INACTIVE".equals(lesson.getStatus())
                && ("Kiểm tra giữa kỳ".equals(lesson.getSectionName()) || "Kiểm tra cuối kỳ".equals(lesson.getSectionName()));
    }

    /**
     * Chốt số bài hoàn thành suy ra từ progress_percent cũ để không bị mất khi chuyển sang lưu theo từng bài.
     */
    private void applyLegacyInferredCount(LessonProgressMapDto dto, int progressPercent, int totalLessons) {
        int inferredFromPercent = (totalLessons > 0 && progressPercent > 0)
                ? (int) Math.round((progressPercent / 100.0) * totalLessons)
                : 0;
        if (dto.getLegacyInferredCount() == null && dto.getLessons().isEmpty()) {
            dto.setLegacyInferredCount(inferredFromPercent);
        } else if (dto.getLegacyInferredCount() != null && dto.getLegacyInferredCount() < inferredFromPercent && dto.getLessons().isEmpty()) {
            dto.setLegacyInferredCount(inferredFromPercent);
        }
    }

    /**
     * Trả về số bài hoàn thành theo dữ liệu cũ (ưu tiên giá trị đã chốt, nếu chưa có thì suy ra từ progress_percent).
     */
    private int resolveLegacyCompletedCount(LessonProgressMapDto dto, int progressPercent, int totalLessons) {
        Integer inferred = dto.getLegacyInferredCount();
        if (inferred != null && inferred > 0) {
            return inferred;
        }
        if (dto.getLessons().isEmpty() && progressPercent > 0 && totalLessons > 0) {
            return (int) Math.round((progressPercent / 100.0) * totalLessons);
        }
        return inferred != null ? inferred : 0;
    }

    /**
     * Đọc JSON lesson_progress thành DTO; hỗ trợ JSON bị bọc chuỗi nhiều lần và định dạng mảng cũ.
     */
    private LessonProgressMapDto parseProgressDto(String json) {
        if (json != null && !json.isBlank()) {
            try {
                com.fasterxml.jackson.databind.JsonNode node = objectMapper.readTree(json);
                while (node != null && node.isTextual()) {
                    node = objectMapper.readTree(node.asText());
                }
                if (node != null && node.isObject()) {
                    return objectMapper.treeToValue(node, LessonProgressMapDto.class);
                } else if (node != null && node.isArray()) {
                    LessonProgressMapDto dto = new LessonProgressMapDto();
                    for (com.fasterxml.jackson.databind.JsonNode item : node) {
                        if (item.has("lessonId")) {
                            long lId = item.get("lessonId").asLong();
                            String completedAt = item.has("completedAt") ? item.get("completedAt").asText() : Instant.now().toString();
                            dto.getLessons().put(String.valueOf(lId), LessonProgressItemDto.builder()
                                    .status("COMPLETED")
                                    .completedAt(completedAt)
                                    .build());
                        }
                    }
                    return dto;
                }
            } catch (Exception e) {
                log.warn("Failed to parse lesson_progress JSON: {}", e.getMessage());
            }
        }
        return new LessonProgressMapDto();
    }

    /**
     * Xác định cấp độ JLPT của khóa học từ trường level, nếu trống thì tìm N1–N5 trong tiêu đề.
     */
    private String resolveLevelFromCourse(Course c) {
        if (c == null) {
            return "Chưa xác định";
        }
        if (c.getLevel() != null && !c.getLevel().isBlank()) {
            return c.getLevel().trim().toUpperCase();
        }
        if (c.getTitle() != null) {
            String titleUpper = c.getTitle().toUpperCase();
            for (String lvl : List.of("N1", "N2", "N3", "N4", "N5")) {
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?<![A-Z0-9])" + lvl + "(?![A-Z0-9])").matcher(titleUpper);
                if (m.find()) {
                    return lvl;
                }
            }
        }
        return "Chưa xác định";
    }
}
