package com.jeps.modules.aisupplementary.service.impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.modules.aisupplementary.dto.AiSupplementaryDtos.*;
import com.jeps.modules.aisupplementary.entity.AiSupplementaryPath;
import com.jeps.modules.aisupplementary.entity.LearningRecommendation;
import com.jeps.modules.aisupplementary.repository.AiSupplementaryPathRepository;
import com.jeps.modules.aisupplementary.repository.LearningRecommendationRepository;
import com.jeps.modules.aisupplementary.service.AiSupplementaryService;
import com.jeps.modules.aisupplementary.service.LearnerVisibleLessons;
import com.jeps.modules.aisupplementary.service.LessonProgressService;
import com.jeps.modules.aisupplementary.service.SkillAnalysisService;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.CourseRegistration;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.course.repository.CourseRegistrationRepository;
import com.jeps.modules.course.repository.CourseRepository;
import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.course.service.CourseRegistrationService;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AiSupplementaryServiceImpl implements AiSupplementaryService {

    private final AiSupplementaryPathRepository pathRepository;
    private final UserRepository userRepository;
    private final CourseRepository courseRepository;
    private final LessonRepository lessonRepository;
    private final CourseRegistrationRepository courseRegistrationRepository;
    private final CourseRegistrationService courseRegistrationService;
    private final SkillAnalysisService skillAnalysisService;
    private final LessonProgressService lessonProgressService;
    private final ObjectMapper objectMapper;

    @Autowired(required = false)
    private LearningRecommendationRepository learningRecommendationRepository;

    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    @Override
    @Transactional
    public AiSupplementaryPageResponse getAiSupplementaryOverview(String username) {
        return getAiSupplementaryOverview(username, null);
    }

    @Override
    @Transactional
    public AiSupplementaryPageResponse getAiSupplementaryOverview(String username, Long courseId) {
        User user = findUserByUsername(username);
        List<CourseRegistration> publishedRegistrations = courseRegistrationService.getUserRegistrations(user.getId())
                .stream()
                .filter(r -> r.getCourse() != null && "PUBLISHED".equalsIgnoreCase(r.getCourse().getStatus()))
                .collect(Collectors.toList());

        if (publishedRegistrations.isEmpty()) {
            return AiSupplementaryPageResponse.builder()
                    .hasPath(false)
                    .emptyStateMessage("Bạn chưa đăng ký khóa học nào đã được công bố. Hãy đăng ký khóa học để sử dụng Gói ôn bổ trợ AI!")
                    .build();
        }

        if (courseId != null) {
            boolean isRegistered = publishedRegistrations.stream()
                    .anyMatch(r -> r.getCourse().getId().equals(courseId));
            if (!isRegistered) {
                return AiSupplementaryPageResponse.builder()
                        .hasPath(false)
                        .enrolledCourses(toCourseOptions(publishedRegistrations, null))
                        .emptyStateMessage("Bạn chưa đăng ký khóa học này hoặc khóa học chưa được công bố. Vui lòng chọn một trong các khóa học bạn đã đăng ký.")
                        .build();
            }
        }

        Optional<AiSupplementaryPath> lpOpt = findPublishedPathForUser(user.getId(), courseId);
        if (lpOpt.isEmpty()) {
            return AiSupplementaryPageResponse.builder()
                    .hasPath(false)
                    .emptyStateMessage("Chưa có dữ liệu khóa học để phân tích gói ôn bổ trợ AI.")
                    .build();
        }

        AiSupplementaryPath lp = lpOpt.get();
        Course course = courseRepository.findById(lp.getCourseId()).orElse(null);
        if (course == null || !"PUBLISHED".equalsIgnoreCase(course.getStatus())) {
            return AiSupplementaryPageResponse.builder()
                    .hasPath(false)
                    .emptyStateMessage("Khóa học chưa được công bố.")
                    .build();
        }

        String courseTitle = course.getTitle() != null ? course.getTitle() : "Khóa học #" + lp.getCourseId();
        String courseLevel = resolveLevelFromCourse(course);
        String effectiveTargetLevel = !"Chưa xác định".equalsIgnoreCase(courseLevel) ? courseLevel : lp.getTargetLevel();

        List<CourseOptionDto> enrolledCourses = toCourseOptions(publishedRegistrations, lp.getCourseId());
        List<Lesson> lessons = LearnerVisibleLessons.filter(lessonRepository.findByCourseIdOrderByOrderIndexAsc(lp.getCourseId()));
        Optional<CourseRegistration> regOpt = courseRegistrationRepository.findByUserIdAndCourseId(user.getId(), lp.getCourseId());

        int progressPercent = regOpt.map(CourseRegistration::getProgressPercent).orElse(0);
        int totalLessons = lessons.size();

        SkillProfileDto skillProfile = skillAnalysisService.analyzeAndRecalibrateSkills(
                user.getId(), lp.getCourseId(), courseLevel, lp.getResultId());

        Set<Long> completedLessonIds = lessonProgressService.getCompletedLessonIds(
                user.getId(), lp.getCourseId(), lessons, progressPercent);
        int completedLessons = completedLessonIds.size();
        int remainingLessons = Math.max(0, totalLessons - completedLessons);

        boolean isAllCompleted = (totalLessons > 0 && completedLessons >= totalLessons) || progressPercent >= 100;
        if (isAllCompleted && !"COMPLETED".equalsIgnoreCase(lp.getPathStatus())) {
            lp.setPathStatus("COMPLETED");
            pathRepository.save(lp);
        }

        List<CandidateLessonDto> candidateLessons = new ArrayList<>();
        boolean markedCurrent = false;
        for (Lesson lesson : lessons) {
            boolean done = completedLessonIds.contains(lesson.getId());
            boolean inProg = !done && !markedCurrent;
            if (inProg) {
                markedCurrent = true;
            }
            candidateLessons.add(CandidateLessonDto.builder()
                    .id(lesson.getId())
                    .title(lesson.getTitle())
                    .contentType(lesson.isExam() ? "EXAM" : "LESSON")
                    .skillDisplayName(formatSkillVi(lesson.getSkillType()))
                    .completed(done)
                    .inProgress(inProg)
                    .build());
        }

        boolean needsRenewal = lp.getAiSupplementaryPlan() != null
                && !lp.getAiSupplementaryPlan().isBlank()
                && lp.getAiPlanWeekEnd() != null
                && LocalDate.now().isAfter(lp.getAiPlanWeekEnd());

        return AiSupplementaryPageResponse.builder()
                .hasPath(true)
                .courseId(lp.getCourseId())
                .courseTitle(courseTitle)
                .courseLevel(courseLevel)
                .targetLevel(effectiveTargetLevel)
                .currentLevel(lp.getCurrentLevel() != null ? lp.getCurrentLevel() : "Chưa xác định")
                .progressPercent(progressPercent)
                .totalLessons(totalLessons)
                .completedLessons(completedLessons)
                .remainingLessons(remainingLessons)
                .pathStatus(lp.getPathStatus())
                .skillProfile(skillProfile)
                .enrolledCourses(enrolledCourses)
                .lessons(candidateLessons)
                .savedAiPlanJson(lp.getAiSupplementaryPlan())
                .aiPlanWeekEndFormatted(lp.getAiPlanWeekEnd() != null ? lp.getAiPlanWeekEnd().format(DATE_FORMATTER) : null)
                .aiPlanNeedsRenewal(needsRenewal)
                .aiPlanRenewalMessage(needsRenewal
                        ? "Chu kỳ ôn tập tuần (kết thúc Thứ 7 ngày " + lp.getAiPlanWeekEnd().format(DATE_FORMATTER)
                                + ") đã đến hạn! Hãy bấm để AI tổng hợp Quiz tuần mới và cập nhật gói ôn bổ trợ mới."
                        : null)
                .thresholdEvaluation(buildThresholdEvaluation(skillProfile))
                .recommendationHistory(loadRecommendationHistory(user.getId(), lp.getCourseId()))
                .build();
    }

    @Override
    @Transactional
    public String saveAcceptedAiPlan(String username, Long courseId, String planJson) {
        if (planJson == null || planJson.isBlank()) {
            throw new IllegalArgumentException("Gói ôn bổ trợ AI không hợp lệ.");
        }
        User user = findUserByUsername(username);
        AiSupplementaryPath lp = findPublishedPathForUser(user.getId(), courseId)
                .orElseThrow(() -> new IllegalStateException("Không tìm thấy dữ liệu khóa học để lưu gói ôn bổ trợ."));

        LocalDate saturdayEnd = LocalDate.now().with(java.time.temporal.TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY));
        if (learningRecommendationRepository != null
                && lp.getAiSupplementaryPlan() != null && !lp.getAiSupplementaryPlan().isBlank()) {
            boolean isNewWeek = lp.getAiPlanWeekEnd() != null && lp.getAiPlanWeekEnd().isBefore(saturdayEnd);
            archiveOldPlanToHistory(lp, isNewWeek ? "COMPLETED_WEEK" : "UPDATED");
        }
        lp.setAiSupplementaryPlan(planJson);
        lp.setAiPlanWeekEnd(saturdayEnd);
        pathRepository.save(lp);
        return saturdayEnd.format(DATE_FORMATTER);
    }

    @Override
    @Transactional(readOnly = true)
    public List<LearningRecommendationHistoryDto> getRecommendationHistory(String username, Long courseId) {
        User user = findUserByUsername(username);
        Optional<AiSupplementaryPath> lpOpt = findPublishedPathForUser(user.getId(), courseId);
        if (lpOpt.isEmpty()) {
            return Collections.emptyList();
        }
        return loadRecommendationHistory(user.getId(), lpOpt.get().getCourseId());
    }

    private Optional<AiSupplementaryPath> findPublishedPathForUser(Long userId, Long preferredCourseId) {
        if (userId == null) {
            return Optional.empty();
        }
        List<CourseRegistration> publishedRegs = courseRegistrationService.getUserRegistrations(userId).stream()
                .filter(r -> r.getCourse() != null && "PUBLISHED".equalsIgnoreCase(r.getCourse().getStatus()))
                .collect(Collectors.toList());
        if (publishedRegs.isEmpty()) {
            return Optional.empty();
        }

        if (preferredCourseId != null) {
            Optional<CourseRegistration> matchReg = publishedRegs.stream()
                    .filter(r -> r.getCourse().getId().equals(preferredCourseId))
                    .findFirst();
            if (matchReg.isEmpty()) {
                return Optional.empty();
            }
            Optional<AiSupplementaryPath> existing = pathRepository
                    .findFirstByUserIdAndCourseIdOrderByScheduledDateDescIdDesc(userId, preferredCourseId);
            if (existing.isPresent()) {
                return existing;
            }
            Course c = matchReg.get().getCourse();
            return Optional.of(createInitialPath(userId, c, matchReg.get().getRegisteredAt()));
        }

        List<AiSupplementaryPath> existingPaths = pathRepository.findByUserIdOrderByScheduledDateDescIdDesc(userId);
        for (AiSupplementaryPath path : existingPaths) {
            if (path.getCourseId() != null && publishedRegs.stream().anyMatch(r -> r.getCourse().getId().equals(path.getCourseId()))) {
                return Optional.of(path);
            }
        }

        CourseRegistration firstReg = publishedRegs.get(0);
        return Optional.of(createInitialPath(userId, firstReg.getCourse(), firstReg.getRegisteredAt()));
    }

    private AiSupplementaryPath createInitialPath(Long userId, Course course, LocalDateTime registeredAt) {
        LocalDate startDate = registeredAt != null ? registeredAt.toLocalDate() : LocalDate.now();
        AiSupplementaryPath newLp = AiSupplementaryPath.builder()
                .userId(userId)
                .courseId(course.getId())
                .dailyHoursSetup(BigDecimal.ZERO)
                .targetLevel(resolveLevelFromCourse(course))
                .currentLevel("UNKNOWN")
                .pathStatus("ACTIVE")
                .scheduledDate(startDate)
                .build();
        return pathRepository.save(newLp);
    }

    private List<CourseOptionDto> toCourseOptions(List<CourseRegistration> regs, Long selectedCourseId) {
        return regs.stream()
                .map(r -> CourseOptionDto.builder()
                        .courseId(r.getCourse().getId())
                        .courseTitle(r.getCourse().getTitle())
                        .courseLevel(resolveLevelFromCourse(r.getCourse()))
                        .progressPercent(r.getProgressPercent() != null ? r.getProgressPercent() : 0)
                        .selected(selectedCourseId != null && r.getCourse().getId().equals(selectedCourseId))
                        .build())
                .collect(Collectors.toList());
    }

    private void archiveOldPlanToHistory(AiSupplementaryPath lp, String status) {
        try {
            Map<String, Object> parsed = objectMapper.readValue(
                    lp.getAiSupplementaryPlan(), new TypeReference<Map<String, Object>>() {});
            String summary = parsed.get("summary") != null ? String.valueOf(parsed.get("summary")) : null;
            String recLessonsJson = parsed.get("recommendedLessons") != null
                    ? objectMapper.writeValueAsString(parsed.get("recommendedLessons"))
                    : "[]";
            String weakSkillsStr = parsed.get("weakSkills") instanceof List<?> ws
                    ? ws.stream().map(String::valueOf).collect(Collectors.joining(", "))
                    : null;
            learningRecommendationRepository.save(LearningRecommendation.builder()
                    .userId(lp.getUserId())
                    .courseId(lp.getCourseId())
                    .weekEndDate(lp.getAiPlanWeekEnd())
                    .weakSkills(weakSkillsStr)
                    .summary(summary)
                    .recommendedLessons(recLessonsJson)
                    .planPayload(lp.getAiSupplementaryPlan())
                    .status(status)
                    .createdAt(LocalDateTime.now())
                    .build());
        } catch (Exception ex) {
            log.warn("Could not archive old AI plan to learning_recommendations: {}", ex.getMessage());
        }
    }

    private ThresholdEvaluationDto buildThresholdEvaluation(SkillProfileDto profile) {
        if (profile == null || profile.getSkills() == null || profile.getSkills().isEmpty()) {
            return ThresholdEvaluationDto.builder()
                    .thresholdTier("NO_DATA")
                    .badgeLabel("Chưa có dữ liệu đánh giá")
                    .badgeClass("bg-secondary-subtle text-secondary")
                    .recommendationMessage("Làm bài kiểm tra đầu vào hoặc Quiz trong khóa để hệ thống đánh giá ngưỡng năng lực.")
                    .suggestSupplementaryQuiz(false)
                    .build();
        }
        List<Double> scores = profile.getSkills().values().stream()
                .filter(Objects::nonNull)
                .map(SkillMetricDto::getAccuracyPercentage)
                .filter(Objects::nonNull)
                .map(BigDecimal::doubleValue)
                .toList();
        if (scores.isEmpty()) {
            return ThresholdEvaluationDto.builder()
                    .thresholdTier("NO_DATA")
                    .badgeLabel("Chưa có dữ liệu đánh giá")
                    .badgeClass("bg-secondary-subtle text-secondary")
                    .recommendationMessage("Chưa có điểm đánh giá kỹ năng. Hãy hoàn thành bài quiz hoặc bài thi khóa học.")
                    .suggestSupplementaryQuiz(false)
                    .build();
        }
        double avg = scores.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
        double rounded = Math.round(avg * 10.0) / 10.0;
        if (rounded >= 80.0) {
            return ThresholdEvaluationDto.builder()
                    .averageAccuracy(rounded)
                    .thresholdTier("EXCELLENT")
                    .badgeLabel("≥ 80% · Đạt xuất sắc")
                    .badgeClass("bg-success-subtle text-success border border-success-subtle")
                    .recommendationMessage("Năng lực tổng hợp đạt " + rounded + "% (≥ 80%). Bạn đang nắm vững kiến thức và có thể tiếp tục làm Quiz Bổ Trợ AI nếu muốn ôn nâng cao.")
                    .suggestSupplementaryQuiz(false)
                    .build();
        } else if (rounded >= 60.0) {
            return ThresholdEvaluationDto.builder()
                    .averageAccuracy(rounded)
                    .thresholdTier("PASS")
                    .badgeLabel("60–79% · Đạt yêu cầu")
                    .badgeClass("bg-warning-subtle text-warning-emphasis border border-warning-subtle")
                    .recommendationMessage("Năng lực tổng hợp đạt " + rounded + "% (60–79%). Bạn đang đạt mức cơ bản; nên ôn lại các bài học hệ thống gợi ý bên dưới.")
                    .suggestSupplementaryQuiz(false)
                    .build();
        }
        return ThresholdEvaluationDto.builder()
                .averageAccuracy(rounded)
                .thresholdTier("NEED_REINFORCE")
                .badgeLabel("< 60% · Cần củng cố")
                .badgeClass("bg-danger-subtle text-danger border border-danger-subtle")
                .recommendationMessage("Năng lực tổng hợp đạt " + rounded + "% (< 60%). Hệ thống khuyến nghị ôn lại các bài trọng tâm và làm ngay Quiz Bổ Trợ AI (15–20 câu).")
                .suggestSupplementaryQuiz(true)
                .build();
    }

    private List<LearningRecommendationHistoryDto> loadRecommendationHistory(Long userId, Long courseId) {
        if (learningRecommendationRepository == null || userId == null || courseId == null) {
            return Collections.emptyList();
        }
        try {
            DateTimeFormatter dtFmt = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
            return learningRecommendationRepository.findTop10ByUserIdAndCourseIdOrderByCreatedAtDesc(userId, courseId)
                    .stream()
                    .map(rec -> {
                        int count = 0;
                        if (rec.getRecommendedLessons() != null && !rec.getRecommendedLessons().isBlank()) {
                            try {
                                List<?> arr = objectMapper.readValue(rec.getRecommendedLessons(), List.class);
                                count = arr != null ? arr.size() : 0;
                            } catch (Exception ignored) {
                            }
                        }
                        return LearningRecommendationHistoryDto.builder()
                                .id(rec.getId())
                                .weekEndDateFormatted(rec.getWeekEndDate() != null ? rec.getWeekEndDate().format(DATE_FORMATTER) : "-")
                                .weakSkills(rec.getWeakSkills() != null && !rec.getWeakSkills().isBlank() ? rec.getWeakSkills() : "Tổng hợp")
                                .summary(rec.getSummary())
                                .recommendedLessonsCount(count)
                                .status(rec.getStatus())
                                .createdAtFormatted(rec.getCreatedAt() != null ? rec.getCreatedAt().format(dtFmt) : "")
                                .planPayload(rec.getPlanPayload())
                                .build();
                    })
                    .toList();
        } catch (Exception ex) {
            log.warn("Could not load learning_recommendations history: {}", ex.getMessage());
            return Collections.emptyList();
        }
    }

    private User findUserByUsername(String username) {
        return userRepository.findByEmailIgnoreCase(username)
                .or(() -> userRepository.findByUsername(username))
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy thông tin người dùng: " + username));
    }

    private String resolveLevelFromCourse(Course c) {
        if (c == null) return "Chưa xác định";
        if (c.getLevel() != null && !c.getLevel().isBlank()) {
            return c.getLevel().trim().toUpperCase();
        }
        if (c.getTitle() != null) {
            String titleUpper = c.getTitle().toUpperCase();
            for (String lvl : List.of("N1", "N2", "N3", "N4", "N5")) {
                if (java.util.regex.Pattern.compile("(?<![A-Z0-9])" + lvl + "(?![A-Z0-9])").matcher(titleUpper).find()) {
                    return lvl;
                }
            }
        }
        return "Chưa xác định";
    }

    private String formatSkillVi(String skillType) {
        if (skillType == null || skillType.isBlank()) return "Chung";
        return switch (skillType.trim().toUpperCase()) {
            case "LANGUAGE_KNOWLEDGE" -> "Kiến thức ngôn ngữ";
            case "VOCABULARY" -> "Từ vựng";
            case "GRAMMAR" -> "Ngữ pháp";
            case "KANJI" -> "Hán tự";
            case "READING" -> "Đọc hiểu";
            case "LISTENING" -> "Nghe hiểu";
            default -> skillType;
        };
    }
}
