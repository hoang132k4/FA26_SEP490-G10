package com.jeps.modules.learningschedule.service.impl;

import com.jeps.modules.learningschedule.dto.LearningScheduleDtos.*;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.CourseRegistration;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.course.repository.CourseRegistrationRepository;
import com.jeps.modules.course.repository.CourseRepository;
import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.exam.dto.ExamPrerequisiteResult;
import com.jeps.modules.exam.service.ExamService;
import com.jeps.modules.learningschedule.entity.LearningRecommendation;
import com.jeps.modules.learningschedule.entity.LearningSchedule;
import com.jeps.modules.learningschedule.repository.LearningRecommendationRepository;
import com.jeps.modules.learningschedule.repository.LearningScheduleRepository;
import com.jeps.modules.learningschedule.service.LearningScheduleService;
import com.jeps.modules.learningschedule.service.LearnerVisibleLessons;
import com.jeps.modules.learningschedule.service.LessonProgressService;
import com.jeps.modules.learningschedule.service.SkillAnalysisService;
import com.jeps.modules.learningschedule.service.SkillFocusRecommendationService;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import com.jeps.modules.course.service.CourseRegistrationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class LearningScheduleServiceImpl implements LearningScheduleService {

    private final LearningScheduleRepository learningScheduleRepository;
    private final UserRepository userRepository;
    private final CourseRepository courseRepository;
    private final LessonRepository lessonRepository;
    private final CourseRegistrationRepository courseRegistrationRepository;
    private final CourseRegistrationService courseRegistrationService;
    private final SkillAnalysisService skillAnalysisService;
    private final SkillFocusRecommendationService skillFocusRecommendationService;
    private final LessonProgressService lessonProgressService;
    private final ExamService examService;
    private final ObjectMapper objectMapper;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private LearningRecommendationRepository learningRecommendationRepository;

    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    /** Lựa chọn lớn nhất trên giao diện chế độ bù bài là +60 phút/ngày. */
    private static final int MAX_CATCH_UP_EXTRA_MINUTES = 60;

    /**
     * Lấy lịch trình học của học viên khi không chỉ định khóa học (chọn lịch trình mới nhất thuộc khóa học đã đăng ký).
     */
    @Override
    @Transactional
    public LearningScheduleResponse getLearningSchedule(String username) {
        return getLearningSchedule(username, null);
    }

    /**
     * Dựng toàn bộ dữ liệu trang lịch trình học của một khóa học: timeline bài học theo ngày/tuần, hồ sơ năng lực,
     * so sánh với Kế hoạch ban đầu, ngày thi mục tiêu, báo nghỉ, chế độ bù bài và mục tiêu hôm nay.
     * Lần đầu có ngày kết thúc dự kiến thì chốt làm Kế hoạch ban đầu.
     */
    @Override
    @Transactional
    public LearningScheduleResponse getLearningSchedule(String username, Long courseId) {
        log.info("Fetching personalized skill-aware learning schedule for learner={}, courseId={}", username, courseId);
        User user = findUserByUsername(username);

        List<CourseRegistration> allRegistrations = courseRegistrationService.getUserRegistrations(user.getId());
        List<CourseRegistration> publishedRegistrations = allRegistrations.stream()
                .filter(r -> r.getCourse() != null && "PUBLISHED".equalsIgnoreCase(r.getCourse().getStatus()))
                .collect(Collectors.toList());

        if (publishedRegistrations.isEmpty()) {
            log.info("No published course registrations found for userId={}", user.getId());
            return LearningScheduleResponse.builder()
                    .hasPath(false)
                    .emptyStateMessage(
                            "Bạn chưa đăng ký khóa học nào đã được công bố. Hãy đăng ký khóa học để hệ thống thiết lập lịch trình học tập!")
                    .items(Collections.emptyList())
                    .build();
        }

        // Chỉ cho xem khóa học mà học viên đã đăng ký và đã được công bố
        if (courseId != null) {
            boolean isRegistered = publishedRegistrations.stream()
                    .anyMatch(r -> r.getCourse().getId().equals(courseId));
            if (!isRegistered) {
                log.warn("Learner {} attempted to access learning schedule for un-enrolled courseId={}", username,
                        courseId);
                List<CourseOptionDto> courseOptions = publishedRegistrations.stream()
                        .map(r -> CourseOptionDto.builder()
                                .courseId(r.getCourse().getId())
                                .courseTitle(r.getCourse().getTitle())
                                .courseLevel(resolveLevelFromCourse(r.getCourse()))
                                .progressPercent(r.getProgressPercent() != null ? r.getProgressPercent() : 0)
                                .selected(false)
                                .build())
                        .collect(Collectors.toList());

                return LearningScheduleResponse.builder()
                        .hasPath(false)
                        .enrolledCourses(courseOptions)
                        .emptyStateMessage(
                                "Bạn chưa đăng ký khóa học này hoặc khóa học chưa được công bố. Vui lòng chọn một trong các khóa học bạn đã đăng ký.")
                        .items(Collections.emptyList())
                        .build();
            }
        }

        Optional<LearningSchedule> lpOpt = findPublishedLearningScheduleForUser(user.getId(), courseId);

        if (lpOpt.isEmpty()) {
            log.info("No learning schedule found or auto-provisioned for userId={}, courseId={}", user.getId(), courseId);
            return LearningScheduleResponse.builder()
                    .hasPath(false)
                    .emptyStateMessage("Chưa đủ dữ liệu để xây dựng lịch trình học tập cho khóa học đã chọn.")
                    .items(Collections.emptyList())
                    .build();
        }

        LearningSchedule lp = lpOpt.get();
        Course course = courseRepository.findById(lp.getCourseId()).orElse(null);
        if (course == null || !"PUBLISHED".equalsIgnoreCase(course.getStatus())) {
            log.info("Course id={} for learning schedule id={} is not published (status={})",
                    lp.getCourseId(), lp.getId(), course != null ? course.getStatus() : "null");
            return LearningScheduleResponse.builder()
                    .hasPath(false)
                    .emptyStateMessage("Khóa học chưa được công bố.")
                    .items(Collections.emptyList())
                    .build();
        }

        String courseTitle = (course.getTitle() != null)
                ? course.getTitle()
                : "Khóa học #" + lp.getCourseId();
        String courseLevel = resolveLevelFromCourse(course);
        // Chỉ dùng cấp độ khóa học để hiển thị, không ghi đè vào DB mỗi lần mở trang (GET không được có tác dụng phụ).
        String effectiveTargetLevel = !"Chưa xác định".equalsIgnoreCase(courseLevel) ? courseLevel : lp.getTargetLevel();

        List<CourseOptionDto> enrolledCourses = publishedRegistrations.stream()
                .map(r -> CourseOptionDto.builder()
                        .courseId(r.getCourse().getId())
                        .courseTitle(r.getCourse().getTitle())
                        .courseLevel(resolveLevelFromCourse(r.getCourse()))
                        .progressPercent(r.getProgressPercent() != null ? r.getProgressPercent() : 0)
                        .selected(r.getCourse().getId().equals(lp.getCourseId()))
                        .build())
                .collect(Collectors.toList());

        List<Lesson> lessons = LearnerVisibleLessons.filter(lessonRepository.findByCourseIdOrderByOrderIndexAsc(lp.getCourseId()));
        Optional<CourseRegistration> regOpt = courseRegistrationRepository
                .findByUserIdAndCourseId(user.getId(), lp.getCourseId());

        int progressPercent = regOpt.map(CourseRegistration::getProgressPercent).orElse(0);
        int totalLessons = lessons.size();

        // Hồ sơ năng lực: ưu tiên bài thi cột mốc mới nhất, nếu chưa có thì dùng bài kiểm tra đầu vào
        SkillProfileDto skillProfile = skillAnalysisService.analyzeAndRecalibrateSkills(user.getId(), lp.getCourseId(),
                courseLevel, lp.getResultId());

        List<LessonSkillFocusDto> focusRecommendations = skillFocusRecommendationService.recommendFocusBatch(lessons,
                skillProfile);

        Set<Long> completedLessonIds = lessonProgressService.getCompletedLessonIds(user.getId(), lp.getCourseId(),
                lessons, progressPercent);
        int completedLessons = completedLessonIds.size();
        int remainingLessons = Math.max(0, totalLessons - completedLessons);

        // Học viên chưa tự thiết lập lịch trình (schedule_mode chưa được lưu): không tự xếp lịch theo thông số mặc định.
        // Màn hình sẽ hiển thị thông báo yêu cầu thiết lập lịch trình. Khóa học đã học xong 100% thì không cần thiết lập nữa.
        boolean scheduleConfigured = isScheduleConfigured(lp);
        boolean courseFinished = (totalLessons > 0 && completedLessons >= totalLessons) || progressPercent >= 100;
        if (!scheduleConfigured && !courseFinished) {
            log.info("Learning schedule id={} (userId={}, courseId={}) has not been configured by the learner yet",
                    lp.getId(), user.getId(), lp.getCourseId());
            return LearningScheduleResponse.builder()
                    .hasPath(true)
                    .scheduleConfigured(false)
                    .learningScheduleId(lp.getId())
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
                    .pendingLessonMinutes(pendingLessonMinutes(lessons, focusRecommendations, completedLessonIds))
                    .build();
        }

        // Ngày bắt đầu hiệu lực chỉ được tính để hiển thị; chỉ lưu DB một lần khi lộ trình chưa có ngày bắt đầu.
        LocalDate pathScheduledDate = lp.getScheduledDate();
        if (pathScheduledDate == null) {
            pathScheduledDate = lp.getBaselineStartDate() != null
                    ? lp.getBaselineStartDate()
                    : regOpt.map(CourseRegistration::getRegisteredAt).map(LocalDateTime::toLocalDate)
                            .orElse(LocalDate.now());
            lp.setScheduledDate(pathScheduledDate);
            learningScheduleRepository.save(lp);
        } else if (completedLessons == 0 && pathScheduledDate.isBefore(LocalDate.now())) {
            pathScheduledDate = LocalDate.now();
        } else if (completedLessons > 0 && pathScheduledDate.isAfter(LocalDate.now())) {
            pathScheduledDate = regOpt.map(CourseRegistration::getRegisteredAt).map(LocalDateTime::toLocalDate)
                    .orElse(LocalDate.now());
        }

        BigDecimal dailyHours = lp.getDailyHoursSetup() != null
                ? lp.getDailyHoursSetup()
                : BigDecimal.valueOf(1.5);

        Set<DayOfWeek> studyDays = parseStudyDays(lp.getStudyDays(), null);

        List<LeaveRecordDto> leaveRecords = parseLeaveRecords(lp.getLeaveRecords());
        Set<LocalDate> leaveDates = extractLeaveDates(leaveRecords);
        LocalDate today = LocalDate.now();
        sortLeaveRecordsNearestFirst(leaveRecords, today);
        LeaveRecordDto activeLeave = leaveRecords.stream()
                .filter(r -> r.getStartDate() != null && r.getEndDate() != null &&
                        !today.isBefore(r.getStartDate()) && !today.isAfter(r.getEndDate()))
                .findFirst()
                .orElse(null);

        boolean catchUpMode = Boolean.TRUE.equals(lp.getCatchUpMode());
        int catchUpExtraMinutes = (lp.getCatchUpExtraMinutes() != null && lp.getCatchUpExtraMinutes() > 0)
                ? lp.getCatchUpExtraMinutes()
                : 30;
        boolean catchUpIncludeWeekends = Boolean.TRUE.equals(lp.getCatchUpIncludeWeekends());

        if (catchUpMode && catchUpIncludeWeekends) {
            studyDays.add(DayOfWeek.SATURDAY);
            studyDays.add(DayOfWeek.SUNDAY);
        }

        int extraDailyMinutes = catchUpMode ? catchUpExtraMinutes : 0;

        // "Ngày bắt đầu" hiển thị là buổi học thực tế đầu tiên: bỏ qua ngày không học và ngày báo nghỉ.
        // Lộ trình đã bắt đầu từ trước (ngày trong quá khứ) thì giữ nguyên ngày bắt đầu gốc.
        LocalDate displayStartDate = (pathScheduledDate != null && !pathScheduledDate.isBefore(today))
                ? findNextOrSameStudyDate(pathScheduledDate, studyDays, leaveDates)
                : pathScheduledDate;
        int weeklyHours = Math.max(1, dailyHours.multiply(BigDecimal.valueOf(studyDays.size())).intValue());

        Map<Long, LocalDate> lessonCompletionDates = new HashMap<>();
        LearningScheduleProgressDto progressDto = lessonProgressService.getLessonProgress(user.getId(), lp.getCourseId());
        if (progressDto != null && progressDto.getLessons() != null) {
            for (Map.Entry<String, LessonProgressItemDto> entry : progressDto.getLessons().entrySet()) {
                if (entry.getValue() != null && "COMPLETED".equalsIgnoreCase(entry.getValue().getStatus())
                        && entry.getValue().getCompletedAt() != null) {
                    try {
                        Long lid = Long.valueOf(entry.getKey());
                        LocalDate d = Instant.parse(entry.getValue().getCompletedAt())
                                .atZone(ZoneId.systemDefault())
                                .toLocalDate();
                        lessonCompletionDates.put(lid, d);
                    } catch (Exception ignored) {
                    }
                }
            }
        }

        List<LearningScheduleTimelineItemDto> timelineItems = buildTimelineItems(
                user.getId(), lp.getCourseId(), lessons, focusRecommendations,
                pathScheduledDate, dailyHours, studyDays, completedLessonIds, leaveDates, extraDailyMinutes,
                lessonCompletionDates);

        List<LearningScheduleWeekDto> weeks = groupItemsByWeek(timelineItems);

        String projectedEndDate = timelineItems.isEmpty()
                ? "Chưa xác định"
                : timelineItems.get(timelineItems.size() - 1).getPlannedDateFormatted();

        LocalDate finalPlannedDate = timelineItems.isEmpty() ? null
                : timelineItems.get(timelineItems.size() - 1).getPlannedDate();
        // Lịch bắt đầu trong tương lai thì chỉ liệt kê từ ngày bắt đầu học, không liệt kê những ngày trước đó.
        LocalDate leaveListFrom = pathScheduledDate != null && pathScheduledDate.isAfter(today) ? pathScheduledDate : today;
        List<LeaveDayOptionDto> upcomingStudyDays = buildUpcomingStudyDays(
                leaveListFrom, today, finalPlannedDate, studyDays, leaveDates, timelineItems);
        LocalDate targetExamDate = lp.getTargetExamDate();
        Long daysUntilExam = null;
        String examBufferDaysText = null;
        if (targetExamDate != null) {
            daysUntilExam = ChronoUnit.DAYS.between(LocalDate.now(), targetExamDate);
            if (finalPlannedDate != null) {
                long buffer = ChronoUnit.DAYS.between(finalPlannedDate, targetExamDate);
                if (buffer >= 14) {
                    examBufferDaysText = "Hoàn thành trước kỳ thi " + buffer
                            + " ngày (Rất an toàn, đủ thời gian luyện đề)";
                } else if (buffer >= 0) {
                    examBufferDaysText = "Hoàn thành sát kỳ thi (" + buffer + " ngày trước ngày thi)";
                } else {
                    examBufferDaysText = "Cảnh báo: Lộ trình trễ " + Math.abs(buffer) + " ngày so với kỳ thi!";
                }
            }
        }

        // Bổ sung Kế hoạch ban đầu cho lịch đã thiết lập nhưng chưa có mốc (dữ liệu cũ, trước khi chốt mốc ở lần
        // áp dụng đầu tiên). Lịch chưa thiết lập (chỉ còn trường hợp đã học xong 100%) thì không tạo mốc.
        if (scheduleConfigured && lp.getBaselineEndDate() == null && finalPlannedDate != null) {
            lp.setBaselineStartDate(lp.getBaselineStartDate() != null ? lp.getBaselineStartDate() : pathScheduledDate);
            lp.setBaselineEndDate(finalPlannedDate);
            lp.setBaselineDailyHours(lp.getBaselineDailyHours() != null ? lp.getBaselineDailyHours() : dailyHours);
            learningScheduleRepository.save(lp);
            log.info("Initialized permanent Baseline Plan for lpId={}: baselineStartDate={}, baselineEndDate={}",
                    lp.getId(), lp.getBaselineStartDate(), lp.getBaselineEndDate());
        }

        LocalDate baselineStart = lp.getBaselineStartDate() != null ? lp.getBaselineStartDate()
                : (scheduleConfigured ? pathScheduledDate : null);
        LocalDate baselineEnd = lp.getBaselineEndDate() != null ? lp.getBaselineEndDate()
                : (scheduleConfigured ? finalPlannedDate : null);
        Long baselineDaysVariance = null;
        String baselineVarianceShortText = null;
        String baselineVarianceText = null;
        String baselineVarianceBadgeClass = "bg-light text-secondary border";
        String planComparisonStatus = "ON_TRACK";

        boolean isAllCompleted = (totalLessons > 0 && completedLessons >= totalLessons) || progressPercent >= 100;
        if (isAllCompleted && !"COMPLETED".equalsIgnoreCase(lp.getPathStatus())) {
            lp.setPathStatus("COMPLETED");
            learningScheduleRepository.save(lp);
        }

        if (isAllCompleted) {
            // Xác định ngày hoàn thành thực tế của bài học cuối cùng
            LocalDate actualCompletionDate = null;
            try {
                if (progressDto != null && progressDto.getLessons() != null) {
                    for (LessonProgressItemDto item : progressDto.getLessons().values()) {
                        if (item != null && item.getCompletedAt() != null) {
                            try {
                                LocalDate d = Instant.parse(item.getCompletedAt())
                                        .atZone(ZoneId.systemDefault())
                                        .toLocalDate();
                                if (actualCompletionDate == null || d.isAfter(actualCompletionDate)) {
                                    actualCompletionDate = d;
                                }
                            } catch (Exception ignored) {
                            }
                        }
                    }
                }
            } catch (Exception ignored) {
            }

            if (actualCompletionDate == null && regOpt.isPresent() && regOpt.get().getUpdatedAt() != null) {
                actualCompletionDate = regOpt.get().getUpdatedAt().toLocalDate();
            }
            if (actualCompletionDate == null) {
                actualCompletionDate = (finalPlannedDate != null && baselineEnd != null
                        && !finalPlannedDate.isAfter(baselineEnd))
                                ? finalPlannedDate
                                : (baselineEnd != null && !LocalDate.now().isAfter(baselineEnd) ? LocalDate.now()
                                        : finalPlannedDate);
            }

            if (actualCompletionDate != null) {
                finalPlannedDate = actualCompletionDate;
                projectedEndDate = actualCompletionDate.format(DATE_FORMATTER);
            }

            if (baselineEnd != null && actualCompletionDate != null) {
                baselineDaysVariance = ChronoUnit.DAYS.between(baselineEnd, actualCompletionDate);
                if (baselineDaysVariance < 0) {
                    baselineVarianceShortText = "-" + Math.abs(baselineDaysVariance) + " ngày";
                    baselineVarianceText = String.format("Đã hoàn thành sớm hơn %d ngày so với Kế hoạch ban đầu (%s)",
                            Math.abs(baselineDaysVariance), baselineEnd.format(DATE_FORMATTER));
                    baselineVarianceBadgeClass = "bg-success-subtle text-success border border-success-subtle";
                    planComparisonStatus = "AHEAD";
                } else if (baselineDaysVariance == 0) {
                    baselineVarianceShortText = "0 ngày";
                    baselineVarianceText = String.format("Đã hoàn thành đúng hạn Kế hoạch ban đầu (%s)",
                            baselineEnd.format(DATE_FORMATTER));
                    baselineVarianceBadgeClass = "bg-success-subtle text-success border border-success-subtle";
                    planComparisonStatus = "ON_TRACK";
                } else {
                    baselineVarianceShortText = "+" + baselineDaysVariance + " ngày";
                    baselineVarianceText = String.format("Đã hoàn thành trễ %d ngày so với Kế hoạch ban đầu (%s)",
                            baselineDaysVariance, baselineEnd.format(DATE_FORMATTER));
                    baselineVarianceBadgeClass = "bg-secondary-subtle text-secondary border";
                    planComparisonStatus = "DELAYED";
                }
            }
        } else if (baselineEnd != null && finalPlannedDate != null) {
            baselineDaysVariance = ChronoUnit.DAYS.between(baselineEnd, finalPlannedDate);
            if (baselineDaysVariance > 0) {
                baselineVarianceShortText = "+" + baselineDaysVariance + " ngày";
                baselineVarianceText = String.format("Trễ %d ngày so với Kế hoạch ban đầu (%s)",
                        baselineDaysVariance, baselineEnd.format(DATE_FORMATTER));
                baselineVarianceBadgeClass = "bg-warning-subtle text-warning-emphasis border border-warning-subtle";
                planComparisonStatus = "DELAYED";
            } else if (baselineDaysVariance < 0) {
                baselineVarianceShortText = "-" + Math.abs(baselineDaysVariance) + " ngày";
                baselineVarianceText = String.format("Sớm hơn %d ngày so với Kế hoạch ban đầu (%s)",
                        Math.abs(baselineDaysVariance), baselineEnd.format(DATE_FORMATTER));
                baselineVarianceBadgeClass = "bg-success-subtle text-success border border-success-subtle";
                planComparisonStatus = "AHEAD";
            } else {
                baselineVarianceShortText = "0 ngày";
                baselineVarianceText = String.format("Đúng tiến độ Kế hoạch ban đầu (%s)",
                        baselineEnd.format(DATE_FORMATTER));
                baselineVarianceBadgeClass = "bg-info-subtle text-info border border-info-subtle";
                planComparisonStatus = "ON_TRACK";
            }
        }

        int totalHours = course != null && course.getDurationHours() != null
                ? course.getDurationHours()
                : (int) Math.ceil(
                        focusRecommendations.stream().mapToInt(LessonSkillFocusDto::getRecommendedDurationMinutes).sum()
                                / 60.0);

        List<String> studyDaysList = studyDays.stream().map(Enum::name).collect(Collectors.toList());

        TodayFocusDto todayFocus = buildTodayFocus(user, lp, studyDays, timelineItems, completedLessons, totalLessons,
                activeLeave, catchUpMode, catchUpExtraMinutes);

        return LearningScheduleResponse.builder()
                .hasPath(true)
                .learningScheduleId(lp.getId())
                .courseId(lp.getCourseId())
                .courseTitle(courseTitle)
                .courseLevel(courseLevel)
                .targetLevel(effectiveTargetLevel)
                .currentLevel(lp.getCurrentLevel() != null ? lp.getCurrentLevel() : "Chưa xác định")
                .dailyHours(dailyHours)
                .dailyHoursFormatted(
                        dailyHours != null ? String.format(java.util.Locale.US, "%.2f giờ/ngày", dailyHours)
                                : "1.00 giờ/ngày")
                .weeklyHours(weeklyHours)
                .studyDays(studyDaysList)
                .studyDaysText(formatStudyDaysText(studyDays))
                .targetExamDate(targetExamDate)
                .targetExamDateFormatted(targetExamDate != null ? targetExamDate.format(DATE_FORMATTER) : null)
                .daysUntilExam(daysUntilExam)
                .examBufferDaysText(examBufferDaysText)
                .scheduleMode(lp.getScheduleMode() != null ? lp.getScheduleMode() : "CUSTOM")
                // Khóa học đã học xong 100% thì không cần thiết lập lịch nữa (màn hình thiết lập cũng bị khóa),
                // nên không yêu cầu thiết lập dù học viên chưa từng thiết lập.
                .scheduleConfigured(scheduleConfigured || isAllCompleted)
                .startDateFormatted(displayStartDate != null ? displayStartDate.format(DATE_FORMATTER) : "--")
                .projectedEndDateFormatted(projectedEndDate)
                .baselineStartDate(baselineStart)
                .baselineStartDateFormatted(baselineStart != null ? baselineStart.format(DATE_FORMATTER) : "--")
                .baselineEndDate(baselineEnd)
                .baselineEndDateFormatted(baselineEnd != null ? baselineEnd.format(DATE_FORMATTER) : "--")
                .baselineDailyHours(lp.getBaselineDailyHours() != null ? lp.getBaselineDailyHours() : dailyHours)
                .baselineWeeklyHours(lp.calculateBaselineWeeklyHours(studyDays != null ? studyDays.size() : 7))
                .baselineDaysVariance(baselineDaysVariance)
                .baselineVarianceShortText(baselineVarianceShortText)
                .baselineVarianceText(baselineVarianceText)
                .baselineVarianceBadgeClass(baselineVarianceBadgeClass)
                .planComparisonStatus(planComparisonStatus)
                .progressPercent(progressPercent)
                .totalLessons(totalLessons)
                .completedLessons(completedLessons)
                .remainingLessons(remainingLessons)
                .totalHours(totalHours)
                .pathStatus(lp.getPathStatus())
                .statusBadgeClass("ACTIVE".equalsIgnoreCase(lp.getPathStatus()) ? "bg-success" : "bg-secondary")
                .skillProfile(skillProfile)
                .todayFocus(todayFocus)
                .catchUpMode(catchUpMode)
                .catchUpExtraMinutes(catchUpExtraMinutes)
                .catchUpIncludeWeekends(catchUpIncludeWeekends)
                .catchUpStatusMessage(catchUpMode
                        ? String.format("Đang bật (+%d phút/ngày%s)", catchUpExtraMinutes,
                                catchUpIncludeWeekends ? ", bao gồm cuối tuần" : "")
                        : null)
                .currentlyOnLeave(activeLeave != null)
                .currentLeaveReason(activeLeave != null ? activeLeave.getReason() : null)
                .currentLeaveEndDateFormatted(activeLeave != null ? activeLeave.getEndDateFormatted() : null)
                .leaveRecords(leaveRecords)
                .upcomingStudyDays(isAllCompleted ? new ArrayList<>() : upcomingStudyDays)
                .enrolledCourses(enrolledCourses)
                .items(timelineItems)
                .weeks(weeks)
                .savedAiPlanJson(lp.getAiSupplementaryPlan())
                .aiPlanWeekEndFormatted(lp.getAiPlanWeekEnd() != null ? lp.getAiPlanWeekEnd().format(DATE_FORMATTER) : null)
                .aiPlanNeedsRenewal(lp.getAiSupplementaryPlan() != null && !lp.getAiSupplementaryPlan().isBlank()
                        && lp.getAiPlanWeekEnd() != null && LocalDate.now().isAfter(lp.getAiPlanWeekEnd()))
                .aiPlanRenewalMessage((lp.getAiSupplementaryPlan() != null && !lp.getAiSupplementaryPlan().isBlank()
                        && lp.getAiPlanWeekEnd() != null && LocalDate.now().isAfter(lp.getAiPlanWeekEnd()))
                        ? "Chu kỳ ôn tập tuần (kết thúc Thứ 7 ngày " + lp.getAiPlanWeekEnd().format(DATE_FORMATTER)
                                + ") đã đến hạn! Hãy bấm để AI tổng hợp Quiz tuần mới và cập nhật gói ôn bổ trợ mới."
                        : null)
                .thresholdEvaluation(buildThresholdEvaluation(skillProfile))
                .recommendationHistory(loadRecommendationHistory(user.getId(), lp.getCourseId()))
                .build();
    }

    /**
     * Mô phỏng lịch học mới (bước 1 và 2 của màn hình điều chỉnh): xếp lại các bài chưa học theo số giờ, ngày học
     * và ngày bắt đầu mới, rồi so sánh với Kế hoạch hiện tại, Kế hoạch ban đầu và ngày thi JLPT mục tiêu.
     * Chỉ tính toán để xem trước, không lưu thay đổi lịch học.
     */
    @Override
    @Transactional
    public RecalibratePreviewResponse getRecalibratePreview(String username, RecalibrateRequest request) {
        log.info(
                "Calculating personalized recalibrate preview for learner={} with weeklyHours={}, dailyHours={}, studyDays={}, courseId={}",
                username, request != null ? request.getWeeklyHours() : null,
                request != null ? request.getDailyHours() : null,
                request != null ? request.getStudyDays() : null,
                request != null ? request.getCourseId() : null);
        User user = findUserByUsername(username);

        if (request != null && request.getStartDate() != null && request.getStartDate().isBefore(LocalDate.now())) {
            throw new IllegalArgumentException("Ngày bắt đầu học dự kiến không được trước ngày hôm nay ("
                    + LocalDate.now().format(DATE_FORMATTER) + ").");
        }

        Long requestedCourseId = request != null ? request.getCourseId() : null;
        Optional<LearningSchedule> lpOpt = findPublishedLearningScheduleForUser(user.getId(), requestedCourseId);

        if (lpOpt.isEmpty()) {
            return RecalibratePreviewResponse.builder()
                    .hasPath(false)
                    .message("Chưa đủ dữ liệu để điều chỉnh lịch học hoặc bạn chưa đăng ký khóa học này.")
                    .rescheduledItems(Collections.emptyList())
                    .build();
        }

        LearningSchedule lp = lpOpt.get();
        Course course = courseRepository.findById(lp.getCourseId()).orElse(null);
        if (course == null || !"PUBLISHED".equalsIgnoreCase(course.getStatus())) {
            return RecalibratePreviewResponse.builder()
                    .hasPath(false)
                    .message("Khóa học chưa được công bố.")
                    .rescheduledItems(Collections.emptyList())
                    .build();
        }
        String courseTitle = (course != null && course.getTitle() != null)
                ? course.getTitle()
                : "Khóa học #" + lp.getCourseId();
        String courseLevel = resolveLevelFromCourse(course);

        List<CourseRegistration> allRegistrations = courseRegistrationService.getUserRegistrations(user.getId());
        List<CourseOptionDto> courseOptions = allRegistrations.stream()
                .filter(r -> r.getCourse() != null && "PUBLISHED".equalsIgnoreCase(r.getCourse().getStatus()))
                .map(r -> CourseOptionDto.builder()
                        .courseId(r.getCourse().getId())
                        .courseTitle(r.getCourse().getTitle())
                        .courseLevel(resolveLevelFromCourse(r.getCourse()))
                        .progressPercent(r.getProgressPercent() != null ? r.getProgressPercent() : 0)
                        .selected(r.getCourse().getId().equals(lp.getCourseId()))
                        .build())
                .collect(Collectors.toList());

        List<Lesson> lessons = LearnerVisibleLessons.filter(lessonRepository.findByCourseIdOrderByOrderIndexAsc(lp.getCourseId()));
        Optional<CourseRegistration> regOpt = courseRegistrationRepository
                .findByUserIdAndCourseId(user.getId(), lp.getCourseId());

        int progressPercent = regOpt.map(CourseRegistration::getProgressPercent).orElse(0);
        int totalLessons = lessons.size();

        SkillProfileDto skillProfile = skillAnalysisService.analyzeAndRecalibrateSkills(user.getId(), lp.getCourseId(),
                courseLevel, lp.getResultId());
        List<LessonSkillFocusDto> focusRecommendations = skillFocusRecommendationService.recommendFocusBatch(lessons,
                skillProfile);

        Set<Long> completedLessonIds = lessonProgressService.getCompletedLessonIds(user.getId(), lp.getCourseId(),
                lessons, progressPercent);
        int completedLessons = completedLessonIds.size();

        if (totalLessons > 0 && completedLessons >= totalLessons) {
            return RecalibratePreviewResponse.builder()
                    .hasPath(false)
                    .message(
                            "Bạn đã hoàn thành 100% tất cả các bài học trong khóa học này. Lịch trình học tập đã hoàn tất xuất sắc!")
                    .rescheduledItems(Collections.emptyList())
                    .build();
        }

        LocalDate pathScheduledDate = lp.getScheduledDate();
        if (completedLessons > 0 && pathScheduledDate != null && pathScheduledDate.isAfter(LocalDate.now())) {
            pathScheduledDate = regOpt.map(CourseRegistration::getRegisteredAt).map(LocalDateTime::toLocalDate)
                    .orElse(LocalDate.now().minusDays(1));
            lp.setScheduledDate(pathScheduledDate);
            learningScheduleRepository.save(lp);
        }

        // Lần thiết lập đầu tiên: chưa có lịch hiện tại để dùng làm giá trị dự phòng, học viên phải tự chọn
        // số giờ học và ngày học (hệ thống không tự điền thông số mặc định).
        boolean scheduleConfigured = isScheduleConfigured(lp);
        if (!scheduleConfigured) {
            boolean hasHours = request != null
                    && ((request.getDailyHours() != null && request.getDailyHours().compareTo(BigDecimal.ZERO) > 0)
                            || (request.getWeeklyHours() != null && request.getWeeklyHours() > 0));
            boolean hasDays = request != null && request.getStudyDays() != null && !request.getStudyDays().isEmpty();
            if (!hasHours || !hasDays) {
                throw new IllegalArgumentException(
                        "Vui lòng chọn số giờ học mỗi ngày và ít nhất một ngày học trong tuần để thiết lập lịch trình.");
            }
        }

        // Thông số lịch hiện tại. Với lần thiết lập đầu tiên, các giá trị này chỉ dùng nội bộ để lấy thời lượng
        // từng bài (ngày của chúng được xếp lại hoàn toàn bên dưới) và không được hiển thị hay so sánh.
        Set<DayOfWeek> originalStudyDays = parseStudyDays(lp.getStudyDays(), null);
        BigDecimal originalDailyHours = lp.getDailyHoursSetup() != null
                && lp.getDailyHoursSetup().compareTo(BigDecimal.ZERO) > 0
                        ? lp.getDailyHoursSetup()
                        : BigDecimal.ONE;
        Integer originalWeeklyHours = scheduleConfigured
                ? Math.max(1, originalDailyHours.multiply(BigDecimal.valueOf(originalStudyDays.size())).intValue())
                : null;

        Set<DayOfWeek> newStudyDays = parseStudyDays(lp.getStudyDays(),
                request != null ? request.getStudyDays() : null);

        BigDecimal newDailyHours;
        int newWeeklyHours;
        if (request != null && request.getDailyHours() != null
                && request.getDailyHours().compareTo(BigDecimal.ZERO) > 0) {
            newDailyHours = request.getDailyHours();
            newWeeklyHours = Math.max(1, newDailyHours.multiply(BigDecimal.valueOf(newStudyDays.size())).intValue());
        } else if (request != null && request.getWeeklyHours() != null && request.getWeeklyHours() > 0) {
            newWeeklyHours = request.getWeeklyHours();
            newDailyHours = BigDecimal.valueOf(newWeeklyHours)
                    .divide(BigDecimal.valueOf(newStudyDays.size()), 2, RoundingMode.HALF_UP);
        } else {
            newDailyHours = originalDailyHours;
            newWeeklyHours = Math.max(1, newDailyHours.multiply(BigDecimal.valueOf(newStudyDays.size())).intValue());
        }

        LocalDate newStartDate = (request != null && request.getStartDate() != null)
                ? request.getStartDate()
                : (pathScheduledDate != null && !pathScheduledDate.isBefore(LocalDate.now()) ? pathScheduledDate
                        : LocalDate.now());

        LocalDate targetExamDate = resolveTargetExamDate(
                request != null ? request.getJlptPeriod() : null,
                request != null ? request.getTargetExamDate() : null,
                lp.getTargetExamDate());

        List<LearningScheduleTimelineItemDto> originalItems = buildTimelineItems(
                user.getId(), lp.getCourseId(), lessons, focusRecommendations,
                pathScheduledDate, originalDailyHours, originalStudyDays, completedLessonIds);

        LocalDate originalEndDate = originalItems.isEmpty()
                ? LocalDate.now().plusMonths(2)
                : originalItems.get(originalItems.size() - 1).getPlannedDate();

        LocalDate baselineEnd = lp.getBaselineEndDate() != null ? lp.getBaselineEndDate()
                : (scheduleConfigured ? originalEndDate : null);
        LocalDate baselineStart = lp.getBaselineStartDate() != null ? lp.getBaselineStartDate()
                : (scheduleConfigured ? pathScheduledDate : null);

        List<LeaveRecordDto> leaveRecords = parseLeaveRecords(lp.getLeaveRecords());
        Set<LocalDate> leaveDates = extractLeaveDates(leaveRecords);

        List<LearningScheduleTimelineItemDto> rescheduledItems = rescheduleItems(
                originalItems, completedLessons, newDailyHours, newStudyDays, newStartDate, leaveDates);

        LocalDate newEndDate = rescheduledItems.isEmpty()
                ? LocalDate.now()
                : rescheduledItems.get(rescheduledItems.size() - 1).getPlannedDate();

        // So với Kế hoạch hiện tại
        long daysDiff = ChronoUnit.DAYS.between(originalEndDate, newEndDate);
        String daysDiffText;
        if (!scheduleConfigured) {
            daysDiffText = null;
        } else if (daysDiff < 0) {
            daysDiffText = String.format("Hoàn thành sớm hơn %d ngày so với Kế hoạch hiện tại", Math.abs(daysDiff));
        } else if (daysDiff > 0) {
            daysDiffText = String.format("Kéo dài thêm %d ngày so với Kế hoạch hiện tại", daysDiff);
        } else {
            daysDiffText = "Tiến độ tương đương Kế hoạch hiện tại";
        }

        // So với Kế hoạch ban đầu (cố định)
        Long daysDiffFromBaseline = null;
        String daysDiffFromBaselineText = null;
        if (baselineEnd != null) {
            daysDiffFromBaseline = ChronoUnit.DAYS.between(baselineEnd, newEndDate);
            if (daysDiffFromBaseline > 0) {
                daysDiffFromBaselineText = String.format("Kéo dài thêm %d ngày so với Kế hoạch ban đầu (%s)",
                        daysDiffFromBaseline, baselineEnd.format(DATE_FORMATTER));
            } else if (daysDiffFromBaseline < 0) {
                daysDiffFromBaselineText = String.format("Hoàn thành sớm hơn %d ngày so với Kế hoạch ban đầu (%s)",
                        Math.abs(daysDiffFromBaseline), baselineEnd.format(DATE_FORMATTER));
            } else {
                daysDiffFromBaselineText = String.format("Khớp ngày hoàn thành Kế hoạch ban đầu (%s)",
                        baselineEnd.format(DATE_FORMATTER));
            }
        }

        int remainingMinutes = 0;
        for (int i = 0; i < originalItems.size(); i++) {
            if (!"COMPLETED".equalsIgnoreCase(originalItems.get(i).getStatus())) {
                remainingMinutes += (originalItems.get(i).getRecommendedDurationMinutes() != null
                        ? originalItems.get(i).getRecommendedDurationMinutes()
                        : (originalItems.get(i).getDurationMinutes() != null ? originalItems.get(i).getDurationMinutes()
                                : 60));
            }
        }
        int remainingHours = Math.max(1, (int) Math.ceil(remainingMinutes / 60.0));

        List<LearningScheduleWeekDto> weeks = groupItemsByWeek(rescheduledItems);
        int weeksNeeded = Math.max(1, weeks.size());

        // Đánh giá mức độ sẵn sàng cho kỳ thi JLPT mục tiêu
        Long daysUntilExam = null;
        Long examBufferDays = null;
        String examBufferDaysText = null;
        String examReadinessStatus = "NO_EXAM";
        String examReadinessBadgeClass = "bg-secondary-subtle text-secondary border";
        BigDecimal recommendedDailyHoursForExam = null;

        if (targetExamDate != null) {
            daysUntilExam = ChronoUnit.DAYS.between(LocalDate.now(), targetExamDate);
            examBufferDays = ChronoUnit.DAYS.between(newEndDate, targetExamDate);

            if (examBufferDays >= 14) {
                examReadinessStatus = "ON_TRACK";
                examReadinessBadgeClass = "bg-success-subtle text-success border border-success-subtle";
                examBufferDaysText = "Hoàn thành trước kỳ thi " + examBufferDays
                        + " ngày (Rất an toàn, đủ thời gian luyện đề tổng hợp)";
            } else if (examBufferDays >= 0) {
                examReadinessStatus = "TIGHT";
                examReadinessBadgeClass = "bg-warning-subtle text-warning-emphasis border border-warning-subtle";
                examBufferDaysText = "Hoàn thành sát kỳ thi (" + examBufferDays
                        + " ngày trước ngày thi, nên duy trì kỷ luật)";
            } else {
                examReadinessStatus = "BEHIND";
                examReadinessBadgeClass = "bg-danger-subtle text-danger border border-danger-subtle";
                examBufferDaysText = "Cảnh báo: Lộ trình trễ " + Math.abs(examBufferDays)
                        + " ngày so với ngày thi! Cần tăng giờ học hoặc thêm ngày học.";
            }

            // Ước tính số giờ học mỗi ngày cần để học xong trước ngày thi 1 tuần
            LocalDate examBufferTarget = targetExamDate.minusWeeks(1);
            long daysToTarget = ChronoUnit.DAYS.between(newStartDate != null ? newStartDate : LocalDate.now(),
                    examBufferTarget);
            long estimatedStudyDaysCount = Math.max(1, (daysToTarget * newStudyDays.size()) / 7);
            if (estimatedStudyDaysCount > 0 && remainingMinutes > 0) {
                double minPerDay = (double) remainingMinutes / estimatedStudyDaysCount;
                recommendedDailyHoursForExam = BigDecimal.valueOf(minPerDay / 60.0).setScale(1, RoundingMode.HALF_UP);
            }
        }

        String paceAnalysis = buildPaceAnalysis(newWeeklyHours, weeksNeeded, remainingHours, newStudyDays.size(),
                newDailyHours, targetExamDate, examBufferDaysText);

        List<String> studyDaysList = newStudyDays.stream().map(Enum::name).collect(Collectors.toList());

        return RecalibratePreviewResponse.builder()
                .hasPath(true)
                .courseId(lp.getCourseId())
                .courseTitle(courseTitle)
                .courseLevel(courseLevel)
                .enrolledCourses(courseOptions)
                .originalWeeklyHours(originalWeeklyHours)
                .newWeeklyHours(newWeeklyHours)
                .dailyHours(newDailyHours)
                .studyDays(studyDaysList)
                .studyDaysText(formatStudyDaysText(newStudyDays))
                .startDate(newStartDate)
                .startDateFormatted(newStartDate != null ? newStartDate.format(DATE_FORMATTER) : null)
                .targetExamDate(targetExamDate)
                .targetExamDateFormatted(targetExamDate != null ? targetExamDate.format(DATE_FORMATTER) : null)
                .daysUntilExam(daysUntilExam)
                .examBufferDays(examBufferDays)
                .examBufferDaysText(examBufferDaysText)
                .examReadinessStatus(examReadinessStatus)
                .examReadinessBadgeClass(examReadinessBadgeClass)
                .recommendedDailyHoursForExam(recommendedDailyHoursForExam)
                .scheduleMode(
                        request != null && request.getScheduleMode() != null ? request.getScheduleMode() : "CUSTOM")
                .baselineStartDate(baselineStart)
                .baselineStartDateFormatted(baselineStart != null ? baselineStart.format(DATE_FORMATTER) : null)
                .baselineEndDate(baselineEnd)
                .baselineEndDateFormatted(baselineEnd != null ? baselineEnd.format(DATE_FORMATTER) : null)
                .daysDiffFromBaseline(daysDiffFromBaseline)
                .daysDiffFromBaselineText(daysDiffFromBaselineText)
                .originalCompletionDate(scheduleConfigured ? originalEndDate.format(DATE_FORMATTER) : null)
                .newCompletionDate(newEndDate.format(DATE_FORMATTER))
                .daysDifferenceText(daysDiffText)
                .remainingHours(remainingHours)
                .weeksNeeded(weeksNeeded)
                .paceAnalysisText(paceAnalysis)
                .rescheduledItems(rescheduledItems)
                .weeks(weeks)
                .build();
    }

    /**
     * Xếp lịch bài học khi không có ngày báo nghỉ và không bù bài.
     */
    private List<LearningScheduleTimelineItemDto> buildTimelineItems(
            Long userId, Long courseId,
            List<Lesson> lessons, List<LessonSkillFocusDto> focusRecommendations,
            LocalDate startDate, BigDecimal dailyHours, Set<DayOfWeek> studyDays, Set<Long> completedLessonIds) {
        return buildTimelineItems(userId, courseId, lessons, focusRecommendations,
                startDate, dailyHours, studyDays, completedLessonIds, Collections.emptySet(), 0);
    }

    /**
     * Xếp lịch bài học có tính ngày báo nghỉ và thời lượng bù bài, không dùng ngày hoàn thành thực tế.
     */
    private List<LearningScheduleTimelineItemDto> buildTimelineItems(
            Long userId, Long courseId,
            List<Lesson> lessons, List<LessonSkillFocusDto> focusRecommendations,
            LocalDate startDate, BigDecimal dailyHours, Set<DayOfWeek> studyDays,
            Set<Long> completedLessonIds, Set<LocalDate> leaveDates, int extraDailyMinutes) {
        return buildTimelineItems(userId, courseId, lessons, focusRecommendations,
                startDate, dailyHours, studyDays, completedLessonIds, leaveDates, extraDailyMinutes,
                Collections.emptyMap());
    }

    /**
     * Xếp từng bài học vào ngày học theo giới hạn phút mỗi ngày (cộng thêm phút bù bài nếu có), bỏ qua ngày báo nghỉ.
     * Bài đã hoàn thành giữ ngày hoàn thành thực tế; gán trạng thái, nút hành động và khóa bài kiểm tra cột mốc khi chưa đủ điều kiện.
     */
    private List<LearningScheduleTimelineItemDto> buildTimelineItems(
            Long userId, Long courseId,
            List<Lesson> lessons, List<LessonSkillFocusDto> focusRecommendations,
            LocalDate startDate, BigDecimal dailyHours, Set<DayOfWeek> studyDays,
            Set<Long> completedLessonIds, Set<LocalDate> leaveDates, int extraDailyMinutes,
            Map<Long, LocalDate> lessonCompletionDates) {

        if (lessons == null || lessons.isEmpty()) {
            return Collections.emptyList();
        }

        Set<DayOfWeek> effectiveStudyDays = (studyDays != null && !studyDays.isEmpty())
                ? EnumSet.copyOf(studyDays)
                : EnumSet.allOf(DayOfWeek.class);

        LocalDate referenceDate = LocalDate.now();
        LocalDate courseStart = (startDate != null) ? startDate : referenceDate;
        courseStart = findNextOrSameStudyDate(courseStart, effectiveStudyDays, leaveDates);
        LocalDate currentDate = courseStart;

        List<LearningScheduleTimelineItemDto> items = new ArrayList<>(lessons.size());
        int dailyMinutesLimit = dailyHours != null ? dailyHours.multiply(BigDecimal.valueOf(60)).intValue() : 90;
        if (dailyMinutesLimit <= 0)
            dailyMinutesLimit = 90;
        if (extraDailyMinutes > 0) {
            dailyMinutesLimit += extraDailyMinutes;
        }

        int accumulatedMinutesToday = 0;
        boolean hasSnappedToEffectiveStart = false;
        boolean firstInProgressEncountered = false;
        Map<Long, String> milestoneUrlCache = new HashMap<>();

        for (int i = 0; i < lessons.size(); i++) {
            Lesson lesson = lessons.get(i);
            LessonSkillFocusDto focus = (focusRecommendations != null && i < focusRecommendations.size())
                    ? focusRecommendations.get(i)
                    : null;

            int baseDuration = (lesson.getDurationMinutes() != null && lesson.getDurationMinutes() > 0)
                    ? lesson.getDurationMinutes()
                    : 60;

            int duration = (focus != null && focus.getRecommendedDurationMinutes() > 0)
                    ? focus.getRecommendedDurationMinutes()
                    : baseDuration;

            boolean isCompleted = completedLessonIds != null && completedLessonIds.contains(lesson.getId());
            boolean isOverflow = duration > dailyMinutesLimit;
            LocalDate itemDate;

            if (isCompleted && lessonCompletionDates != null && lessonCompletionDates.containsKey(lesson.getId())) {
                itemDate = lessonCompletionDates.get(lesson.getId());
            } else {
                // Bài chưa học đầu tiên được xếp từ ngày bắt đầu mới, hoặc từ hôm nay nếu ngày bắt đầu đã qua
                if (!isCompleted && !hasSnappedToEffectiveStart) {
                    hasSnappedToEffectiveStart = true;
                    LocalDate effectiveStart = (startDate != null && !startDate.isBefore(referenceDate))
                            ? startDate
                            : referenceDate;
                    if (currentDate.isBefore(effectiveStart)) {
                        currentDate = findNextOrSameStudyDate(effectiveStart, effectiveStudyDays, leaveDates);
                        accumulatedMinutesToday = 0;
                    }
                }

                accumulatedMinutesToday += duration;

                if (accumulatedMinutesToday > dailyMinutesLimit && accumulatedMinutesToday > duration) {
                    currentDate = findNextStudyDate(currentDate, effectiveStudyDays, leaveDates);
                    accumulatedMinutesToday = duration;
                }
                itemDate = currentDate;
            }

            long daysFromStart = ChronoUnit.DAYS.between(courseStart, itemDate);
            int targetWeek = Math.max(1, (int) (daysFromStart / 7) + 1);

            boolean isMilestone = lesson.isMilestoneExam();
            String courseLevel = (lesson.getCourse() != null && lesson.getCourse().getLevel() != null)
                    ? lesson.getCourse().getLevel()
                    : null;

            String status;
            String statusDisplay;
            String badgeClass;
            String actionUrl = isMilestone
                    ? (examService != null
                            ? milestoneUrlCache.computeIfAbsent(lesson.getId(),
                                    lid -> examService.resolveMilestoneExamUrl(courseId, courseLevel, lid))
                            : "/exams/milestones?courseId=" + courseId)
                    : "/learning/lessons/" + lesson.getId();
            String actionText;

            // Khóa bài kiểm tra cột mốc nếu chưa đủ điều kiện (cùng quy tắc với trang danh sách bài học)
            ExamPrerequisiteResult milestonePrereq = (isMilestone && !isCompleted)
                    ? resolveMilestonePrerequisite(userId, lesson, lessons, completedLessonIds)
                    : null;
            boolean isLocked = milestonePrereq != null && !milestonePrereq.isUnlocked();

            if (isCompleted) {
                status = "COMPLETED";
                statusDisplay = "Đã hoàn thành";
                badgeClass = "bg-success";
                actionText = isMilestone ? "Làm lại" : "Ôn lại";
            } else if (!firstInProgressEncountered) {
                status = "IN_PROGRESS";
                statusDisplay = isMilestone ? "Đến hạn kiểm tra" : "Đang học";
                badgeClass = isMilestone ? "bg-warning text-dark" : "bg-primary";
                actionText = isMilestone ? "Làm bài" : "Học tiếp";
                firstInProgressEncountered = true;
            } else {
                status = "UPCOMING";
                statusDisplay = "Chưa học";
                badgeClass = "bg-secondary";
                actionText = isMilestone ? "Làm bài" : "Bắt đầu học";
            }

            String sectionName = lesson.getSectionName() != null
                    ? lesson.getSectionName()
                    : "Chương " + ((i / 5) + 1);

            items.add(LearningScheduleTimelineItemDto.builder()
                    .id(lesson.getId())
                    .title(lesson.getTitle())
                    .sectionName(sectionName)
                    .contentType(
                            isMilestone ? "EXAM" : (lesson.getLessonType() != null ? lesson.getLessonType() : "LESSON"))
                    .durationMinutes(baseDuration)
                    .durationFormatted(formatDuration(baseDuration))
                    .targetWeek(targetWeek)
                    .plannedDate(itemDate)
                    .plannedDateFormatted(itemDate.format(DATE_FORMATTER))
                    .dayOfWeekFormatted(formatDayOfWeekShort(itemDate.getDayOfWeek()))
                    .dateWithDayOfWeek(formatDateWithDayOfWeek(itemDate))
                    .status(status)
                    .statusDisplay(statusDisplay)
                    .statusBadgeClass(badgeClass)
                    .actionUrl(actionUrl)
                    .actionText(actionText)
                    .orderIndex(i + 1)
                    .locked(isLocked)
                    .lockReason(isLocked ? milestonePrereq.getMessage() : null)
                    .skillType(focus != null ? focus.getRawSkillType() : lesson.getSkillType())
                    .skillDisplayName(focus != null ? focus.getSkillDisplayName() : "Kiến thức chung")
                    .skillProficiency(focus != null ? focus.getProficiency() : SkillProficiency.UNKNOWN)
                    .baseDurationMinutes(baseDuration)
                    .recommendedDurationMinutes(duration)
                    .recommendedDurationFormatted(formatDuration(duration))
                    .focusBadgeText(focus != null ? focus.getFocusBadgeText() : "Thời lượng chuẩn")
                    .focusBadgeClass(focus != null ? focus.getFocusBadgeClass() : "bg-secondary text-white")
                    .recommendationReason(focus != null ? focus.getRecommendationReason() : null)
                    .reviewResourcesSummary(focus != null ? focus.getReviewResourcesSummary() : null)
                    .hasReviewResources(focus != null && focus.isHasReviewResources())
                    .isOverflowDay(isOverflow)
                    .build());
        }

        // Đánh số lại tuần theo ngày sớm nhất để số tuần tăng dần và khớp với ngày
        LocalDate earliestDate = items.stream()
                .map(LearningScheduleTimelineItemDto::getPlannedDate)
                .filter(Objects::nonNull)
                .min(LocalDate::compareTo)
                .orElse(courseStart);

        for (LearningScheduleTimelineItemDto it : items) {
            if (it.getPlannedDate() != null) {
                long days = ChronoUnit.DAYS.between(earliestDate, it.getPlannedDate());
                it.setTargetWeek(Math.max(1, (int) (days / 7) + 1));
            }
        }

        return items;
    }

    /**
     * Gom các bài học theo tuần và theo ngày, tính tiến độ, trạng thái và tổng thời lượng của từng tuần, từng ngày.
     * Tuần/ngày đầu tiên còn bài chưa học được đánh dấu là tuần/ngày hiện tại.
     */
    private List<LearningScheduleWeekDto> groupItemsByWeek(List<LearningScheduleTimelineItemDto> items) {
        if (items == null || items.isEmpty()) {
            return Collections.emptyList();
        }

        Map<Integer, List<LearningScheduleTimelineItemDto>> byWeek = items.stream()
                .collect(Collectors.groupingBy(
                        item -> item.getTargetWeek() != null ? item.getTargetWeek() : 1,
                        LinkedHashMap::new,
                        Collectors.toList()));

        List<LearningScheduleWeekDto> weeks = new ArrayList<>();
        boolean currentWeekSet = false;

        for (Map.Entry<Integer, List<LearningScheduleTimelineItemDto>> entry : byWeek.entrySet()) {
            int weekNum = entry.getKey();
            List<LearningScheduleTimelineItemDto> weekItems = entry.getValue();

            LocalDate minDate = weekItems.stream()
                    .map(LearningScheduleTimelineItemDto::getPlannedDate)
                    .filter(Objects::nonNull)
                    .min(LocalDate::compareTo)
                    .orElse(null);

            LocalDate maxDate = weekItems.stream()
                    .map(LearningScheduleTimelineItemDto::getPlannedDate)
                    .filter(Objects::nonNull)
                    .max(LocalDate::compareTo)
                    .orElse(null);

            String startDateFormatted = minDate != null ? minDate.format(DATE_FORMATTER) : "N/A";
            String endDateFormatted = maxDate != null ? maxDate.format(DATE_FORMATTER) : "N/A";
            String dateRangeFormatted;
            if (minDate != null && maxDate != null) {
                if (minDate.equals(maxDate)) {
                    dateRangeFormatted = startDateFormatted;
                } else {
                    dateRangeFormatted = startDateFormatted + " - " + endDateFormatted;
                }
            } else {
                dateRangeFormatted = "Chưa xác định";
            }

            int total = weekItems.size();
            int completed = (int) weekItems.stream().filter(it -> "COMPLETED".equalsIgnoreCase(it.getStatus())).count();
            int inProgress = (int) weekItems.stream().filter(it -> "IN_PROGRESS".equalsIgnoreCase(it.getStatus()))
                    .count();

            String status;
            String statusDisplay;
            String statusBadgeClass;
            boolean isCurrentWeek = false;

            if (completed == total) {
                status = "COMPLETED";
                statusDisplay = "Đã hoàn thành";
                statusBadgeClass = "bg-success-subtle text-success border border-success-subtle";
            } else if (inProgress > 0 || (!currentWeekSet && completed < total)) {
                status = "IN_PROGRESS";
                statusDisplay = "Đang học";
                statusBadgeClass = "bg-primary-subtle text-primary border border-primary-subtle";
                isCurrentWeek = true;
                currentWeekSet = true;
            } else {
                status = "UPCOMING";
                statusDisplay = "Chưa học";
                statusBadgeClass = "bg-light text-secondary border";
            }

            int totalMinutes = weekItems.stream()
                    .mapToInt(it -> it.getRecommendedDurationMinutes() != null ? it.getRecommendedDurationMinutes()
                            : (it.getDurationMinutes() != null ? it.getDurationMinutes() : 60))
                    .sum();

            // Gom bài học trong tuần theo ngày để hiển thị từng ngày học
            Map<LocalDate, List<LearningScheduleTimelineItemDto>> byDate = weekItems.stream()
                    .filter(it -> it.getPlannedDate() != null)
                    .collect(Collectors.groupingBy(
                            LearningScheduleTimelineItemDto::getPlannedDate,
                            LinkedHashMap::new,
                            Collectors.toList()));

            List<LearningScheduleDayDto> days = new ArrayList<>();
            int dayIdx = 1;
            boolean currentDaySetInWeek = false;

            for (Map.Entry<LocalDate, List<LearningScheduleTimelineItemDto>> dateEntry : byDate.entrySet()) {
                LocalDate date = dateEntry.getKey();
                List<LearningScheduleTimelineItemDto> dayLessons = dateEntry.getValue();

                int dayTotalLessons = dayLessons.size();
                int dayCompleted = (int) dayLessons.stream().filter(it -> "COMPLETED".equalsIgnoreCase(it.getStatus()))
                        .count();
                int dayInProgress = (int) dayLessons.stream()
                        .filter(it -> "IN_PROGRESS".equalsIgnoreCase(it.getStatus())).count();

                String dayStatus;
                String dayStatusDisplay;
                String dayStatusBadgeClass;
                boolean isCurrentDay = false;

                if (dayCompleted == dayTotalLessons && dayTotalLessons > 0) {
                    dayStatus = "COMPLETED";
                    dayStatusDisplay = "Đã hoàn thành";
                    dayStatusBadgeClass = "bg-success-subtle text-success border border-success-subtle";
                } else if (dayInProgress > 0 || (!currentDaySetInWeek && dayCompleted < dayTotalLessons)) {
                    dayStatus = "IN_PROGRESS";
                    dayStatusDisplay = "Đang học";
                    dayStatusBadgeClass = "bg-primary-subtle text-primary border border-primary-subtle";
                    isCurrentDay = true;
                    currentDaySetInWeek = true;
                } else {
                    dayStatus = "UPCOMING";
                    dayStatusDisplay = "Chưa học";
                    dayStatusBadgeClass = "bg-light text-secondary border";
                }

                int dayMinutes = dayLessons.stream()
                        .mapToInt(it -> it.getRecommendedDurationMinutes() != null ? it.getRecommendedDurationMinutes()
                                : (it.getDurationMinutes() != null ? it.getDurationMinutes() : 60))
                        .sum();

                days.add(LearningScheduleDayDto.builder()
                        .dayIndex(dayIdx++)
                        .date(date)
                        .dateFormatted(date.format(DATE_FORMATTER))
                        .dayOfWeek(date.getDayOfWeek())
                        .dayOfWeekFormatted(formatDayOfWeekShort(date.getDayOfWeek()))
                        .fullDateDisplay(formatDateWithDayOfWeek(date))
                        .totalMinutes(dayMinutes)
                        .totalDurationFormatted(formatDuration(dayMinutes))
                        .totalLessons(dayTotalLessons)
                        .completedLessons(dayCompleted)
                        .status(dayStatus)
                        .statusDisplay(dayStatusDisplay)
                        .statusBadgeClass(dayStatusBadgeClass)
                        .isToday(LocalDate.now().equals(date))
                        .isCurrentDay(isCurrentDay)
                        .items(dayLessons)
                        .build());
            }

            if (!currentDaySetInWeek && isCurrentWeek && !days.isEmpty()) {
                days.get(0).setCurrentDay(true);
            }

            int weekProgressPercent = (total > 0) ? (int) Math.round((completed * 100.0) / total) : 0;

            weeks.add(LearningScheduleWeekDto.builder()
                    .weekNumber(weekNum)
                    .weekTitle("Tuần " + weekNum)
                    .startDate(minDate)
                    .endDate(maxDate)
                    .startDateFormatted(startDateFormatted)
                    .endDateFormatted(endDateFormatted)
                    .dateRangeFormatted(dateRangeFormatted)
                    .fullTitle("Tuần " + weekNum + " (" + dateRangeFormatted + ")")
                    .totalLessons(total)
                    .completedLessons(completed)
                    .inProgressLessons(inProgress)
                    .progressPercent(weekProgressPercent)
                    .status(status)
                    .statusDisplay(statusDisplay)
                    .statusBadgeClass(statusBadgeClass)
                    .isCurrentWeek(isCurrentWeek)
                    .totalMinutes(totalMinutes)
                    .totalDurationFormatted(formatDuration(totalMinutes))
                    .items(weekItems)
                    .days(days)
                    .build());
        }

        if (!currentWeekSet && !weeks.isEmpty()) {
            weeks.get(0).setCurrentWeek(true);
        }

        return weeks;
    }

    /**
     * Xác định bài kiểm tra cột mốc đã được mở khóa hay chưa.
     * - Có examId: dùng {@link ExamService#checkExamPrerequisites}, giống trang danh sách bài học
     *   và cũng là điều kiện mà server kiểm tra khi vào phòng thi.
     * - Không có examId: yêu cầu hoàn thành mọi bài học đứng trước cột mốc trong khóa học.
     */
    private ExamPrerequisiteResult resolveMilestonePrerequisite(
            Long userId, Lesson milestone, List<Lesson> courseLessons, Set<Long> completedLessonIds) {
        if (milestone.getExamId() != null && examService != null) {
            return examService.checkExamPrerequisites(milestone.getExamId(), userId);
        }

        int targetOrder = milestone.getOrderIndex() != null ? milestone.getOrderIndex() : Integer.MAX_VALUE;
        int totalRequired = 0;
        int completed = 0;
        for (Lesson l : courseLessons) {
            if (l.getId().equals(milestone.getId())) {
                continue;
            }
            int ord = l.getOrderIndex() != null ? l.getOrderIndex() : 0;
            if (ord < targetOrder) {
                totalRequired++;
                if (completedLessonIds != null && completedLessonIds.contains(l.getId())) {
                    completed++;
                }
            }
        }

        boolean unlocked = completed >= totalRequired;
        return ExamPrerequisiteResult.builder()
                .unlocked(unlocked)
                .totalRequiredLessons(totalRequired)
                .completedRequiredLessons(completed)
                .message(unlocked
                        ? "Đã hoàn thành đủ " + totalRequired + " bài học điều kiện."
                        : "Cần hoàn thành " + (totalRequired - completed)
                                + " bài học trước đó để mở khóa bài kiểm tra này ("
                                + completed + "/" + totalRequired + " bài).")
                .build();
    }

    /**
     * Xếp lại các bài chưa hoàn thành theo lịch học mới (giờ học mỗi ngày, ngày học, ngày bắt đầu), bỏ qua ngày báo nghỉ.
     */
    private List<LearningScheduleTimelineItemDto> rescheduleItems(
            List<LearningScheduleTimelineItemDto> originalItems, int completedCount,
            BigDecimal dailyHours, Set<DayOfWeek> studyDays, LocalDate newStartDate, Set<LocalDate> leaveDates) {

        // Sao chép để không sửa Set của người gọi (Set này còn được dùng để hiển thị ngày học trong preview).
        Set<DayOfWeek> effectiveStudyDays = (studyDays == null || studyDays.isEmpty())
                ? EnumSet.allOf(DayOfWeek.class)
                : EnumSet.copyOf(studyDays);

        List<LearningScheduleTimelineItemDto> result = new ArrayList<>();
        LocalDate referenceDate = LocalDate.now();
        LocalDate requestedStart = (newStartDate != null && !newStartDate.isBefore(referenceDate))
                ? newStartDate
                : referenceDate;
        // Bắt đầu từ ngày học hợp lệ đầu tiên (không phải ngày nghỉ / ngày không chọn học),
        // thay vì tự thêm thứ của ngày bắt đầu vào danh sách ngày học.
        LocalDate baseStartDate = findNextOrSameStudyDate(requestedStart, effectiveStudyDays, leaveDates);
        LocalDate runningDate = baseStartDate;

        int dailyMinutesBudget = dailyHours != null ? dailyHours.multiply(BigDecimal.valueOf(60)).intValue() : 90;
        if (dailyMinutesBudget <= 0)
            dailyMinutesBudget = 90;
        int accumulatedMinutesToday = 0;

        for (int i = 0; i < originalItems.size(); i++) {
            LearningScheduleTimelineItemDto item = originalItems.get(i);

            // Bước 2 chỉ xếp lại và hiển thị các bài chưa hoàn thành
            if ("COMPLETED".equalsIgnoreCase(item.getStatus())) {
                continue;
            }

            int duration = (item.getRecommendedDurationMinutes() != null
                    && item.getRecommendedDurationMinutes() > 0)
                            ? item.getRecommendedDurationMinutes()
                            : ((item.getDurationMinutes() != null && item.getDurationMinutes() > 0)
                                    ? item.getDurationMinutes()
                                    : 60);

            accumulatedMinutesToday += duration;
            if (accumulatedMinutesToday > dailyMinutesBudget && accumulatedMinutesToday > duration) {
                runningDate = findNextStudyDate(runningDate, effectiveStudyDays, leaveDates);
                accumulatedMinutesToday = duration;
            }

            long daysFromStart = ChronoUnit.DAYS.between(baseStartDate, runningDate);
            int targetWeek = Math.max(1, (int) (daysFromStart / 7) + 1);

                result.add(LearningScheduleTimelineItemDto.builder()
                        .id(item.getId())
                        .title(item.getTitle())
                        .sectionName(item.getSectionName())
                        .contentType(item.getContentType())
                        .durationMinutes(item.getDurationMinutes())
                        .durationFormatted(item.getDurationFormatted() != null ? item.getDurationFormatted()
                                : formatDuration(item.getDurationMinutes()))
                        .targetWeek(targetWeek)
                        .plannedDate(runningDate)
                        .plannedDateFormatted(runningDate.format(DATE_FORMATTER))
                        .dayOfWeekFormatted(formatDayOfWeekShort(runningDate.getDayOfWeek()))
                        .dateWithDayOfWeek(formatDateWithDayOfWeek(runningDate))
                        .status(item.getStatus())
                        .statusDisplay(item.getStatusDisplay())
                        .statusBadgeClass(item.getStatusBadgeClass())
                        .actionUrl(item.getActionUrl())
                        .actionText(item.getActionText())
                        .orderIndex(item.getOrderIndex())
                        .locked(item.isLocked())
                        .lockReason(item.getLockReason())
                        .skillType(item.getSkillType())
                        .skillDisplayName(item.getSkillDisplayName())
                        .skillProficiency(item.getSkillProficiency())
                        .baseDurationMinutes(item.getBaseDurationMinutes())
                        .recommendedDurationMinutes(item.getRecommendedDurationMinutes())
                        .recommendedDurationFormatted(item.getRecommendedDurationFormatted())
                        .focusBadgeText(item.getFocusBadgeText())
                        .focusBadgeClass(item.getFocusBadgeClass())
                        .recommendationReason(item.getRecommendationReason())
                        .reviewResourcesSummary(item.getReviewResourcesSummary())
                        .hasReviewResources(item.isHasReviewResources())
                        .isOverflowDay(duration > dailyMinutesBudget)
                        .build());
        }

        // Đánh số lại tuần theo ngày sớm nhất để số tuần tăng dần và khớp với ngày
        LocalDate earliestRescheduledDate = result.stream()
                .map(LearningScheduleTimelineItemDto::getPlannedDate)
                .filter(Objects::nonNull)
                .min(LocalDate::compareTo)
                .orElse(baseStartDate);

        for (LearningScheduleTimelineItemDto it : result) {
            if (it.getPlannedDate() != null) {
                long days = ChronoUnit.DAYS.between(earliestRescheduledDate, it.getPlannedDate());
                it.setTargetWeek(Math.max(1, (int) (days / 7) + 1));
            }
        }

        return result;
    }

    /**
     * Đổi số phút sang dạng chữ (ví dụ "1 giờ 30 phút").
     */
    private String formatDuration(int minutes) {
        if (minutes <= 0)
            return "1 giờ";
        int hours = minutes / 60;
        int remaining = minutes % 60;
        if (hours == 0)
            return remaining + " phút";
        if (remaining == 0)
            return hours + " giờ";
        return hours + " giờ " + remaining + " phút";
    }

    /**
     * Tạo nhận xét nhịp độ học khi chỉ biết số giờ mỗi tuần (giả định học 7 ngày/tuần).
     */
    private String buildPaceAnalysis(int weeklyHours, int weeksNeeded, int remainingHours) {
        return buildPaceAnalysis(weeklyHours, weeksNeeded, remainingHours, 7, BigDecimal.valueOf(weeklyHours / 7.0),
                null, null);
    }

    /**
     * Tạo nhận xét nhịp độ học (Tăng tốc, Tiêu chuẩn, Nhẹ nhàng) kèm số buổi mỗi tuần và tình trạng so với ngày thi.
     */
    private String buildPaceAnalysis(int weeklyHours, int weeksNeeded, int remainingHours,
            int daysPerWeek, BigDecimal dailyHours, LocalDate targetExamDate, String examBufferDaysText) {
        StringBuilder sb = new StringBuilder();
        if (weeklyHours >= 15) {
            sb.append("Cường độ Tăng tốc (Intensive): Với ").append(weeklyHours)
                    .append(" giờ/tuần, bạn sẽ hoàn thành khối lượng bài học còn lại (khoảng ")
                    .append(remainingHours).append(" giờ theo gợi ý kỹ năng cá nhân) trong ")
                    .append(weeksNeeded).append(" tuần tới. Phù hợp cho mục tiêu thi JLPT gấp.");
        } else if (weeklyHours >= 8) {
            sb.append("Cường độ Tiêu chuẩn (Standard): Phân bổ ").append(weeklyHours)
                    .append(" giờ/tuần là nhịp độ cân bằng và bền vững nhất để củng cố kỹ năng còn yếu và ôn tập đều đặn trong ")
                    .append(weeksNeeded).append(" tuần.");
        } else {
            sb.append("Cường độ Nhẹ nhàng (Light): Với ").append(weeklyHours)
                    .append(" giờ/tuần, lộ trình sẽ kéo dài khoảng ").append(weeksNeeded)
                    .append(" tuần để bạn học tập thong thả, không bị áp lực thời gian.");
        }

        if (daysPerWeek > 0 && dailyHours != null) {
            sb.append(" Lịch học: ").append(daysPerWeek).append(" buổi/tuần, khoảng ")
                    .append(dailyHours).append(" giờ/buổi.");
        }

        if (targetExamDate != null && examBufferDaysText != null) {
            sb.append(" [Mục tiêu JLPT ").append(targetExamDate.format(DATE_FORMATTER)).append(": ")
                    .append(examBufferDaysText).append("]");
        }

        return sb.toString();
    }

    /**
     * Lưu lịch học mới đã xác nhận: số giờ mỗi ngày, ngày học, ngày bắt đầu, ngày thi mục tiêu và chế độ lịch.
     * Không cho lưu khi học viên đã hoàn thành toàn bộ bài học hoặc ngày bắt đầu ở quá khứ.
     */
    @Override
    @Transactional
    public void applyRecalibratedSchedule(String username, RecalibrateRequest request) {
        log.info("Applying recalibrated schedule for learner={} with weeklyHours={}, dailyHours={}, studyDays={}",
                username, request != null ? request.getWeeklyHours() : null,
                request != null ? request.getDailyHours() : null,
                request != null ? request.getStudyDays() : null);
        User user = findUserByUsername(username);

        if (request != null && request.getStartDate() != null && request.getStartDate().isBefore(LocalDate.now())) {
            throw new IllegalArgumentException("Ngày bắt đầu học dự kiến không được trước ngày hôm nay ("
                    + LocalDate.now().format(DATE_FORMATTER) + ").");
        }

        Long requestedCourseId = request != null ? request.getCourseId() : null;
        Optional<LearningSchedule> lpOpt = findPublishedLearningScheduleForUser(user.getId(), requestedCourseId);

        if (lpOpt.isEmpty()) {
            throw new IllegalStateException(
                    "Không tìm thấy lịch trình học tập với khóa học đã đăng ký và xuất bản để cập nhật.");
        }

        LearningSchedule lp = lpOpt.get();

        // Không cho thiết lập lại lịch khi đã học xong toàn bộ bài học
        List<Lesson> lessons = LearnerVisibleLessons.filter(lessonRepository.findByCourseIdOrderByOrderIndexAsc(lp.getCourseId()));
        Optional<CourseRegistration> regOpt = courseRegistrationRepository
                .findByUserIdAndCourseId(user.getId(), lp.getCourseId());
        int progressPercent = regOpt.map(CourseRegistration::getProgressPercent).orElse(0);
        int totalLessons = lessons.size();
        Set<Long> completedLessonIds = lessonProgressService.getCompletedLessonIds(user.getId(), lp.getCourseId(),
                lessons, progressPercent);
        if (totalLessons > 0 && completedLessonIds.size() >= totalLessons) {
            throw new IllegalStateException(
                    "Bạn đã hoàn thành tất cả các bài học trong khóa học này. Không thể thiết lập lại lịch học cho lộ trình đã hoàn tất.");
        }

        // Học viên chưa từng tự áp dụng lịch (schedule_mode chưa được lưu) thì Kế hoạch ban đầu hiện có chỉ là
        // kế hoạch mặc định hệ thống tạm tính (1.5 giờ/ngày, học cả tuần). Lần áp dụng đầu tiên sẽ chốt lại
        // Kế hoạch ban đầu theo đúng lịch đề xuất học viên vừa xem ở bước 2 và 3. Tính trước khi sửa lp
        // để bản mô phỏng dùng cùng dữ liệu với màn hình xem trước.
        boolean firstPersonalSetup = request != null && !isScheduleConfigured(lp);
        RecalibratePreviewResponse firstPlan = firstPersonalSetup ? getRecalibratePreview(username, request) : null;

        if (request != null) {
            int daysCount = Math.max(1, (request.getStudyDays() != null && !request.getStudyDays().isEmpty())
                    ? request.getStudyDays().size()
                    : (lp.getStudyDays() != null && !lp.getStudyDays().isBlank()
                            ? parseStudyDays(lp.getStudyDays(), null).size()
                            : 7));

            if (request.getDailyHours() != null && request.getDailyHours().compareTo(BigDecimal.ZERO) > 0) {
                if (request.getDailyHours().compareTo(BigDecimal.valueOf(0.5)) < 0
                        || request.getDailyHours().compareTo(BigDecimal.valueOf(12)) > 0) {
                    throw new IllegalArgumentException("Số giờ học mỗi ngày phải từ 0.5 đến 12 giờ.");
                }
                lp.setDailyHoursSetup(request.getDailyHours());
            } else if (request.getWeeklyHours() != null && request.getWeeklyHours() > 0) {
                BigDecimal newDailyHours = BigDecimal.valueOf(request.getWeeklyHours())
                        .divide(BigDecimal.valueOf(daysCount), 2, RoundingMode.HALF_UP);
                lp.setDailyHoursSetup(newDailyHours);
            }

            if (request.getStudyDays() != null && !request.getStudyDays().isEmpty()) {
                lp.setStudyDays(String.join(",", request.getStudyDays()));
            }

            if (request.getStartDate() != null) {
                lp.setScheduledDate(request.getStartDate());
            }

            if (request.getTargetExamDate() != null) {
                lp.setTargetExamDate(request.getTargetExamDate());
            } else if (request.getJlptPeriod() != null) {
                LocalDate resolved = resolveTargetExamDate(request.getJlptPeriod(), null, null);
                if (resolved != null) {
                    lp.setTargetExamDate(resolved);
                }
            }

            if (request.getScheduleMode() != null) {
                lp.setScheduleMode(request.getScheduleMode());
            }
        }

        if (firstPersonalSetup) {
            // Đánh dấu đã có lịch cá nhân để Kế hoạch ban đầu chỉ được chốt lại đúng một lần.
            if (lp.getScheduleMode() == null) {
                lp.setScheduleMode("CUSTOM");
            }
            LocalDate firstPlanEndDate = (firstPlan != null && firstPlan.isHasPath()
                    && firstPlan.getRescheduledItems() != null && !firstPlan.getRescheduledItems().isEmpty())
                            ? firstPlan.getRescheduledItems().get(firstPlan.getRescheduledItems().size() - 1)
                                    .getPlannedDate()
                            : null;
            if (firstPlanEndDate != null) {
                lp.setBaselineStartDate(firstPlan.getStartDate() != null ? firstPlan.getStartDate() : lp.getScheduledDate());
                lp.setBaselineEndDate(firstPlanEndDate);
                lp.setBaselineDailyHours(lp.getDailyHoursSetup());
                log.info("Locked Baseline Plan on first personal setup for lpId={}: baselineStartDate={}, baselineEndDate={}",
                        lp.getId(), lp.getBaselineStartDate(), lp.getBaselineEndDate());
            }
        }

        learningScheduleRepository.save(lp);
        log.info(
                "Successfully updated learning schedule id={} for userId={}: dailyHours={}, studyDays={}, targetExamDate={}",
                lp.getId(), user.getId(), lp.getDailyHoursSetup(), lp.getStudyDays(), lp.getTargetExamDate());
    }

    /**
     * Tìm lịch trình học của học viên trong khóa học đã đăng ký và đã công bố; chưa có thì tự tạo mới.
     * Không chỉ định khóa học thì lấy lịch trình mới nhất thuộc khóa học đã đăng ký.
     */
    private Optional<LearningSchedule> findPublishedLearningScheduleForUser(Long userId, Long preferredCourseId) {
        if (userId == null) {
            return Optional.empty();
        }

        List<CourseRegistration> registrations = courseRegistrationService.getUserRegistrations(userId);
        List<CourseRegistration> publishedRegs = registrations.stream()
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
                log.warn("User {} is not registered for courseId={}", userId, preferredCourseId);
                return Optional.empty();
            }

            Optional<LearningSchedule> existing = learningScheduleRepository
                    .findFirstByUserIdAndCourseIdOrderByScheduledDateDescIdDesc(userId, preferredCourseId);
            if (existing.isPresent()) {
                return existing;
            }

            // Chưa có lịch trình học cho khóa này thì tự tạo mới
            Course c = matchReg.get().getCourse();
            String targetLevel = resolveLevelFromCourse(c);
            LocalDate startDate = matchReg.get().getRegisteredAt() != null
                    ? matchReg.get().getRegisteredAt().toLocalDate()
                    : LocalDate.now();
            if (startDate.isBefore(LocalDate.now())) {
                startDate = LocalDate.now();
            }

            LearningSchedule newLp = LearningSchedule.builder()
                    .userId(userId)
                    .courseId(c.getId())
                    .dailyHoursSetup(BigDecimal.ZERO) // Chưa thiết lập: học viên tự chọn ở màn hình thiết lập lịch trình
                    .targetLevel(targetLevel)
                    .currentLevel("UNKNOWN")
                    .pathStatus("ACTIVE")
                    .scheduledDate(startDate)
                    .build();

            return Optional.of(learningScheduleRepository.save(newLp));
        }

        // Không chỉ định khóa học: ưu tiên lịch trình mới nhất thuộc khóa học đã đăng ký
        List<LearningSchedule> existingPaths = learningScheduleRepository.findByUserIdOrderByScheduledDateDescIdDesc(userId);
        for (LearningSchedule path : existingPaths) {
            if (path.getCourseId() != null) {
                boolean isEnrolledPublished = publishedRegs.stream()
                        .anyMatch(r -> r.getCourse().getId().equals(path.getCourseId()));
                if (isEnrolledPublished) {
                    return Optional.of(path);
                }
            }
        }

        // Không có lịch trình nào phù hợp thì tự tạo cho khóa học đăng ký đầu tiên
        Course firstCourse = publishedRegs.get(0).getCourse();
        String targetLevel = resolveLevelFromCourse(firstCourse);
        LocalDate startDate = publishedRegs.get(0).getRegisteredAt() != null
                ? publishedRegs.get(0).getRegisteredAt().toLocalDate()
                : LocalDate.now();
        if (startDate.isBefore(LocalDate.now())) {
            startDate = LocalDate.now();
        }

        LearningSchedule newLp = LearningSchedule.builder()
                .userId(userId)
                .courseId(firstCourse.getId())
                .dailyHoursSetup(BigDecimal.ZERO) // Chưa thiết lập: học viên tự chọn ở màn hình thiết lập lịch trình
                .targetLevel(targetLevel)
                .currentLevel("UNKNOWN")
                .pathStatus("ACTIVE")
                .scheduledDate(startDate)
                .build();

        return Optional.of(learningScheduleRepository.save(newLp));
    }

    // =========================================================================
    // HÀM TIỆN ÍCH: NGÀY HỌC LINH HOẠT & NGÀY THI JLPT MỤC TIÊU
    // =========================================================================

    /**
     * Xác định tập ngày học: ưu tiên danh sách gửi lên, sau đó là chuỗi đã lưu; không có thì học cả 7 ngày.
     */
    private Set<DayOfWeek> parseStudyDays(String studyDaysStr, List<String> requestedList) {
        return ScheduleDateSupport.parseStudyDays(studyDaysStr, requestedList);
    }

    private DayOfWeek parseSingleDayOfWeek(String str) {
        return ScheduleDateSupport.parseSingleDayOfWeek(str);
    }

    private String formatStudyDaysText(Set<DayOfWeek> studyDays) {
        return ScheduleDateSupport.formatStudyDaysText(studyDays);
    }

    private String formatDayOfWeekShort(DayOfWeek dow) {
        return ScheduleDateSupport.formatDayOfWeekShort(dow);
    }

    private String formatDateWithDayOfWeek(LocalDate date) {
        return ScheduleDateSupport.formatDateWithDayOfWeek(date);
    }

    private void sortLeaveRecordsNearestFirst(List<LeaveRecordDto> records, LocalDate today) {
        LeaveRecordSupport.sortLeaveRecordsNearestFirst(records, today);
    }

    private List<LeaveDayOptionDto> buildUpcomingStudyDays(LocalDate fromDate, LocalDate today, LocalDate lastPlannedDate,
            Set<DayOfWeek> studyDays, Set<LocalDate> leaveDates, List<LearningScheduleTimelineItemDto> timelineItems) {
        return LeaveRecordSupport.buildUpcomingStudyDays(fromDate, today, lastPlannedDate, studyDays, leaveDates, timelineItems);
    }

    private LocalDate findNextOrSameStudyDate(LocalDate date, Set<DayOfWeek> studyDays) {
        return ScheduleDateSupport.findNextOrSameStudyDate(date, studyDays);
    }

    private LocalDate findNextOrSameStudyDate(LocalDate date, Set<DayOfWeek> studyDays, Set<LocalDate> leaveDates) {
        return ScheduleDateSupport.findNextOrSameStudyDate(date, studyDays, leaveDates);
    }

    private LocalDate findNextStudyDate(LocalDate date, Set<DayOfWeek> studyDays) {
        return ScheduleDateSupport.findNextStudyDate(date, studyDays);
    }

    private LocalDate findNextStudyDate(LocalDate date, Set<DayOfWeek> studyDays, Set<LocalDate> leaveDates) {
        return ScheduleDateSupport.findNextStudyDate(date, studyDays, leaveDates);
    }

    /**
     * Xác định ngày thi mục tiêu: theo kỳ thi JLPT đã chọn, sau đó là ngày tự nhập, cuối cùng là ngày đã lưu.
     */
    /**
     * Học viên đã tự thiết lập lịch trình cho khóa học hay chưa. schedule_mode chỉ được ghi khi học viên áp dụng
     * lịch ở màn hình thiết lập (lịch tạo tự động lúc đăng ký để trống cột này).
     */
    private boolean isScheduleConfigured(LearningSchedule lp) {
        return lp != null && lp.getScheduleMode() != null && !lp.getScheduleMode().isBlank();
    }

    private void requireConfiguredSchedule(LearningSchedule lp, String action) {
        if (!isScheduleConfigured(lp)) {
            throw new IllegalStateException("Bạn cần thiết lập lịch trình học cho khóa học này trước khi " + action + ".");
        }
    }

    /** Thời lượng gợi ý (phút) của các bài chưa học, theo đúng thứ tự bài học. */
    private List<Integer> pendingLessonMinutes(List<Lesson> lessons, List<LessonSkillFocusDto> focusRecommendations,
            Set<Long> completedLessonIds) {
        List<Integer> minutes = new ArrayList<>();
        if (lessons == null) {
            return minutes;
        }
        for (int i = 0; i < lessons.size(); i++) {
            Lesson lesson = lessons.get(i);
            if (completedLessonIds != null && completedLessonIds.contains(lesson.getId())) {
                continue;
            }
            LessonSkillFocusDto focus = (focusRecommendations != null && i < focusRecommendations.size())
                    ? focusRecommendations.get(i)
                    : null;
            int duration = (focus != null && focus.getRecommendedDurationMinutes() > 0)
                    ? focus.getRecommendedDurationMinutes()
                    : (lesson.getDurationMinutes() != null && lesson.getDurationMinutes() > 0 ? lesson.getDurationMinutes() : 60);
            minutes.add(duration);
        }
        return minutes;
    }

    private LocalDate resolveTargetExamDate(String jlptPeriod, LocalDate customExamDate, LocalDate fallbackDate) {
        return ScheduleDateSupport.resolveTargetExamDate(jlptPeriod, customExamDate, fallbackDate);
    }

    /**
     * Tìm người dùng theo email hoặc username, không thấy thì báo lỗi.
     */
    private User findUserByUsername(String username) {
        return userRepository.findByEmailIgnoreCase(username)
                .or(() -> userRepository.findByUsername(username))
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy thông tin người dùng: " + username));
    }

    /**
     * Dựng khối "Mục tiêu hôm nay": bài học trong ngày, bài tiếp theo, thông báo trạng thái
     * (hoàn thành khóa học, đang báo nghỉ, có/không có bài) và chuỗi ngày học liên tục.
     */
    private TodayFocusDto buildTodayFocus(User user, LearningSchedule lp, Set<DayOfWeek> studyDays,
            List<LearningScheduleTimelineItemDto> timelineItems,
            int completedCount, int totalCount,
            LeaveRecordDto activeLeave,
            boolean catchUpMode, int catchUpExtraMinutes) {
        LocalDate today = LocalDate.now();
        boolean onLeaveToday = activeLeave != null;
        boolean isStudyDay = studyDays != null && studyDays.contains(today.getDayOfWeek());
        boolean isCourseCompleted = totalCount > 0 && completedCount >= totalCount;

        Set<LocalDate> activeDates = extractActiveStudyDates(user.getId(), lp != null ? lp.getCourseId() : null);
        Set<LocalDate> allLeaveDates = extractLeaveDates(parseLeaveRecords(lp != null ? lp.getLeaveRecords() : null));

        LocalDate lastCompletionDate = null;
        for (LocalDate d : activeDates) {
            if (lastCompletionDate == null || d.isAfter(lastCompletionDate)) {
                lastCompletionDate = d;
            }
        }
        if (lastCompletionDate == null && lp != null && lp.getBaselineEndDate() != null) {
            lastCompletionDate = lp.getBaselineEndDate();
        }

        List<LearningScheduleTimelineItemDto> todayItems;
        if (isCourseCompleted && lastCompletionDate != null && lastCompletionDate.isBefore(today)) {
            // Khóa học đã hoàn thành vào ngày trước hôm nay -> hôm nay không có bài học nào
            todayItems = Collections.emptyList();
        } else {
            todayItems = timelineItems != null
                    ? timelineItems.stream()
                            .filter(it -> it.getPlannedDate() != null && it.getPlannedDate().equals(today))
                            .collect(Collectors.toList())
                    : Collections.emptyList();
        }

        boolean hasLessonsToday = !todayItems.isEmpty() && !onLeaveToday && !isCourseCompleted;
        int totalLessonsToday = hasLessonsToday ? todayItems.size() : 0;
        int completedLessonsToday = hasLessonsToday
                ? (int) todayItems.stream().filter(it -> "COMPLETED".equalsIgnoreCase(it.getStatus())).count()
                : 0;
        int remainingLessonsToday = Math.max(0, totalLessonsToday - completedLessonsToday);
        int totalMinutesToday = hasLessonsToday
                ? todayItems.stream()
                        .mapToInt(it -> it.getRecommendedDurationMinutes() != null ? it.getRecommendedDurationMinutes()
                                : (it.getDurationMinutes() != null ? it.getDurationMinutes() : 60))
                        .sum()
                : 0;

        int progressPercentToday = totalLessonsToday > 0
                ? (int) Math.round((completedLessonsToday * 100.0) / totalLessonsToday)
                : (isCourseCompleted ? 100 : (isStudyDay ? 0 : 100));

        boolean allCompletedToday = isCourseCompleted
                || (totalLessonsToday > 0 && completedLessonsToday == totalLessonsToday);

        String nextLessonTitle = null;
        String nextLessonUrl = null;
        String nextLessonBadge = null;
        String nextLessonBadgeClass = null;
        String actionButtonText = "Học bài tiếp theo";
        String statusMessage;

        if (isCourseCompleted) {
            hasLessonsToday = false;
            actionButtonText = "Ôn tập lại bài học";
            nextLessonTitle = (timelineItems != null && !timelineItems.isEmpty()) ? timelineItems.get(0).getTitle()
                    : null;
            nextLessonUrl = (timelineItems != null && !timelineItems.isEmpty()) ? timelineItems.get(0).getActionUrl()
                    : "/learning-schedule";
            nextLessonBadge = "Hoàn thành 100%";
            nextLessonBadgeClass = "bg-success text-white";

            if (lastCompletionDate != null && lastCompletionDate.isBefore(today)) {
                statusMessage = String.format(
                        "Bạn đã hoàn thành 100%% lịch trình học tập của khóa học (vào ngày %s). Hiện tại không có bài học mới cần làm. Bạn có thể tự do ôn lại bài học hoặc làm bài thi thử JLPT!",
                        lastCompletionDate.format(DATE_FORMATTER));
            } else if (lastCompletionDate != null && lastCompletionDate.equals(today)) {
                statusMessage = "Chúc mừng! Bạn đã hoàn thành xuất sắc toàn bộ khóa học trong ngày hôm nay!";
            } else {
                statusMessage = "Chúc mừng bạn đã hoàn thành 100% lịch trình học tập của khóa học! Bạn có thể tự do ôn lại bài học bất cứ lúc nào.";
            }
        } else if (onLeaveToday) {
            hasLessonsToday = false;
            statusMessage = "Bạn đang trong kỳ báo nghỉ ("
                    + (activeLeave.getReason() != null ? activeLeave.getReason() : "Việc bận cá nhân")
                    + ", đến " + activeLeave.getEndDateFormatted()
                    + "). Các bài học đã tự động dời sang các buổi tiếp theo. Hãy an tâm nghỉ ngơi!";
            actionButtonText = "Học bài tiếp theo";
            LearningScheduleTimelineItemDto nextUpcoming = timelineItems != null
                    ? timelineItems.stream()
                            .filter(it -> !"COMPLETED".equalsIgnoreCase(it.getStatus()))
                            .findFirst()
                            .orElse(null)
                    : null;
            if (nextUpcoming != null) {
                nextLessonTitle = nextUpcoming.getTitle();
                nextLessonUrl = nextUpcoming.getActionUrl();
                nextLessonBadge = nextUpcoming.getFocusBadgeText();
                nextLessonBadgeClass = nextUpcoming.getFocusBadgeClass();
            }
        } else if (hasLessonsToday) {
            LearningScheduleTimelineItemDto pendingToday = todayItems.stream()
                    .filter(it -> !"COMPLETED".equalsIgnoreCase(it.getStatus()))
                    .findFirst()
                    .orElse(null);

            if (pendingToday != null) {
                nextLessonTitle = pendingToday.getTitle();
                nextLessonUrl = pendingToday.getActionUrl();
                nextLessonBadge = pendingToday.getFocusBadgeText();
                nextLessonBadgeClass = pendingToday.getFocusBadgeClass();
                actionButtonText = pendingToday.getActionText() != null ? pendingToday.getActionText()
                        : "Bắt đầu học ngay";
                if (completedLessonsToday > 0) {
                    statusMessage = String.format(
                            "Bạn đã hoàn thành %d/%d bài học hôm nay. Tiếp tục học để hoàn tất mục tiêu ngày!",
                            completedLessonsToday, totalLessonsToday);
                } else {
                    statusMessage = String.format(
                            "Hôm nay bạn có %d bài học cần hoàn thành (khoảng %d phút). Hãy bắt đầu ngay nhé!",
                            totalLessonsToday, totalMinutesToday);
                }
            } else {
                nextLessonTitle = todayItems.get(todayItems.size() - 1).getTitle();
                nextLessonUrl = todayItems.get(todayItems.size() - 1).getActionUrl();
                actionButtonText = "Ôn tập lại";
                statusMessage = "Xuất sắc! Bạn đã hoàn thành toàn bộ mục tiêu học tập của ngày hôm nay!";
            }
        } else {
            LearningScheduleTimelineItemDto nextUpcoming = timelineItems != null
                    ? timelineItems.stream()
                            .filter(it -> !"COMPLETED".equalsIgnoreCase(it.getStatus()))
                            .findFirst()
                            .orElse(null)
                    : null;

            if (nextUpcoming != null) {
                nextLessonTitle = nextUpcoming.getTitle();
                nextLessonUrl = nextUpcoming.getActionUrl();
                nextLessonBadge = nextUpcoming.getFocusBadgeText();
                nextLessonBadgeClass = nextUpcoming.getFocusBadgeClass();
                actionButtonText = "Học trước bài tiếp theo";
                if (isStudyDay) {
                    statusMessage = "Bạn đã hoàn thành các bài học trước đó. Bạn có thể học trước bài của buổi tiếp theo ("
                            + nextUpcoming.getDateWithDayOfWeek() + ")!";
                } else {
                    statusMessage = "Hôm nay là ngày nghỉ theo lịch của bạn. Bạn có thể nghỉ ngơi hoặc học trước bài của buổi kế tiếp ("
                            + nextUpcoming.getDateWithDayOfWeek() + ")!";
                }
            } else {
                actionButtonText = "Xem lại lộ trình";
                nextLessonUrl = "/learning-schedule";
                statusMessage = "Chúc mừng bạn đã hoàn thành tất cả các bài học trong lịch trình học tập!";
            }
        }

        boolean streakActiveToday = activeDates.contains(today);

        // Chuỗi ngày học tính toán theo quy tắc:
        // 1. Nếu hôm nay đã học -> tính từ hôm nay.
        // 2. Nếu hôm nay chưa học:
        //    - Đang nghỉ phép: bảo lưu chuỗi, kiểm tra từ hôm qua.
        //    - Khóa học đã hoàn thành: kiểm tra từ ngày hoàn thành cuối cùng.
        //    - Ngày nghỉ theo lịch học cá nhân (ví dụ T7, CN của lịch 2-4-6): kiểm tra từ hôm qua.
        //    - Ngày học theo lịch nhưng chưa học: kiểm tra từ hôm qua để giữ chuỗi chờ học trong ngày.
        LocalDate checkDate = streakActiveToday ? today
                : (isCourseCompleted && lastCompletionDate != null ? lastCompletionDate : today.minusDays(1));

        int streakDays = 0;
        int maxLookbackDays = 1000;
        while (checkDate != null && maxLookbackDays-- > 0) {
            if (activeDates.contains(checkDate)) {
                streakDays++;
                checkDate = checkDate.minusDays(1);
            } else if (allLeaveDates.contains(checkDate)) {
                checkDate = checkDate.minusDays(1);
            } else if (studyDays != null && !studyDays.isEmpty() && !studyDays.contains(checkDate.getDayOfWeek())) {
                checkDate = checkDate.minusDays(1);
            } else {
                break;
            }
        }

        String streakMessage;
        String streakBadgeClass;
        if (isCourseCompleted) {
            if (streakActiveToday) {
                streakMessage = "Đã học hôm nay! Bạn đã hoàn thành toàn bộ lộ trình khóa học 🏆";
                streakBadgeClass = "text-success";
            } else {
                streakMessage = "Khóa học đã hoàn thành xuất sắc! Chuỗi (" + streakDays + " ngày) được lưu danh 🏆";
                streakBadgeClass = "text-success";
            }
        } else if (onLeaveToday) {
            streakMessage = "Đang nghỉ phép! Chuỗi (" + streakDays + " ngày) được bảo lưu an toàn 🛡️";
            streakBadgeClass = "text-primary";
        } else if (streakActiveToday) {
            streakMessage = "Đã học hôm nay! Chuỗi ngày học an toàn";
            streakBadgeClass = "text-success";
        } else if (!isStudyDay && streakDays > 0) {
            streakMessage = "Hôm nay là ngày nghỉ theo lịch! Chuỗi (" + streakDays + " ngày) an toàn 🌿";
            streakBadgeClass = "text-primary";
        } else if (streakDays > 0) {
            streakMessage = "Học bài hôm nay để duy trì chuỗi 🔥";
            streakBadgeClass = "text-danger";
        } else {
            streakMessage = "Học bài hôm nay để kích hoạt chuỗi 🔥";
            streakBadgeClass = "text-warning-emphasis";
        }

        return TodayFocusDto.builder()
                .todayFormatted(formatDateWithDayOfWeek(today))
                .studyDayToday(isStudyDay && !onLeaveToday && !isCourseCompleted)
                .courseCompleted(isCourseCompleted)
                .courseCompletedDateFormatted(
                        lastCompletionDate != null ? lastCompletionDate.format(DATE_FORMATTER) : null)
                .hasLessonsToday(hasLessonsToday)
                .totalLessonsToday(totalLessonsToday)
                .completedLessonsToday(completedLessonsToday)
                .remainingLessonsToday(remainingLessonsToday)
                .totalMinutesToday(totalMinutesToday)
                .progressPercent(progressPercentToday)
                .allCompletedToday(allCompletedToday)
                .nextLessonTitle(nextLessonTitle)
                .nextLessonUrl(nextLessonUrl)
                .nextLessonBadge(nextLessonBadge)
                .nextLessonBadgeClass(nextLessonBadgeClass)
                .actionButtonText(actionButtonText)
                .statusMessage(statusMessage)
                .streakDays(streakDays)
                .streakActiveToday(streakActiveToday || onLeaveToday || (!isStudyDay && streakDays > 0) || isCourseCompleted)
                .streakMessage(streakMessage)
                .streakBadgeClass(streakBadgeClass)
                .onLeaveToday(onLeaveToday)
                .leaveReason(activeLeave != null ? activeLeave.getReason() : null)
                .leaveEndDateFormatted(activeLeave != null ? activeLeave.getEndDateFormatted() : null)
                .streakFrozen(onLeaveToday)
                .catchUpActive(catchUpMode && !isCourseCompleted)
                .catchUpExtraMinutes(catchUpExtraMinutes)
                .todayLessons(hasLessonsToday ? todayItems : Collections.emptyList())
                .build();
    }

    /**
     * Lấy tập ngày học viên thực sự có học khóa học này: chỉ những ngày học viên hoàn thành ít nhất một bài học
     * của khóa (tức ngày làm thay đổi thanh Tiến độ lộ trình của khóa đó). Bài thi, hoạt động ở khóa học khác hay
     * ngày cập nhật đăng ký không được tính, nên ngày học theo lịch mà không học bài nào sẽ làm đứt chuỗi.
     */
    private Set<LocalDate> extractActiveStudyDates(Long userId, Long courseId) {
        Set<LocalDate> dates = new HashSet<>();
        if (userId == null || courseId == null) {
            return dates;
        }

        try {
            LearningScheduleProgressDto progressDto = lessonProgressService.getLessonProgress(userId, courseId);
            if (progressDto != null && progressDto.getLessons() != null) {
                ZoneId zone = ZoneId.systemDefault();
                for (LessonProgressItemDto item : progressDto.getLessons().values()) {
                    if (item == null || !"COMPLETED".equalsIgnoreCase(item.getStatus())
                            || item.getCompletedAt() == null) {
                        continue;
                    }
                    try {
                        dates.add(Instant.parse(item.getCompletedAt()).atZone(zone).toLocalDate());
                    } catch (Exception ignored) {
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return dates;
    }

    /**
     * Ghi nhận một đợt báo nghỉ: kiểm tra ngày hợp lệ, ngày bắt đầu/kết thúc phải là ngày học và không trùng đợt nghỉ đã có.
     */
    @Override
    @Transactional
    public void submitLeaveOfAbsence(String username, SubmitLeaveRequest request) {
        if (request != null && request.getLeaveDates() != null && !request.getLeaveDates().isEmpty()) {
            submitLeaveDays(username, request);
            return;
        }
        if (request == null || request.getStartDate() == null || request.getEndDate() == null) {
            throw new IllegalArgumentException("Ngày bắt đầu và ngày kết thúc nghỉ không được để trống.");
        }
        if (request.getStartDate().isAfter(request.getEndDate())) {
            throw new IllegalArgumentException("Ngày bắt đầu nghỉ không được sau ngày kết thúc nghỉ.");
        }
        if (request.getEndDate().isBefore(LocalDate.now())) {
            throw new IllegalArgumentException("Ngày kết thúc nghỉ không được ở trong quá khứ.");
        }

        User user = findUserByUsername(username);
        Optional<LearningSchedule> lpOpt = findPublishedLearningScheduleForUser(user.getId(), request.getCourseId());
        if (lpOpt.isEmpty()) {
            throw new IllegalStateException("Không tìm thấy lịch trình học tập để ghi nhận báo nghỉ.");
        }

        LearningSchedule lp = lpOpt.get();
        requireConfiguredSchedule(lp, "báo nghỉ");
        List<LeaveRecordDto> records = parseLeaveRecords(lp.getLeaveRecords());

        // Chỉ báo nghỉ cho ngày học: ngày bắt đầu và ngày kết thúc đợt nghỉ phải là ngày học theo lịch
        // (ngày không học vốn đã được nghỉ, không cần báo). Lịch học tính cả cuối tuần khi đang bật bù bài có cuối tuần.
        Set<DayOfWeek> studyDays = parseStudyDays(lp.getStudyDays(), null);
        if (Boolean.TRUE.equals(lp.getCatchUpMode()) && Boolean.TRUE.equals(lp.getCatchUpIncludeWeekends())) {
            studyDays.add(DayOfWeek.SATURDAY);
            studyDays.add(DayOfWeek.SUNDAY);
        }
        List<String> invalidDates = new ArrayList<>();
        if (!studyDays.contains(request.getStartDate().getDayOfWeek())) {
            invalidDates.add(formatDateWithDayOfWeek(request.getStartDate()));
        }
        if (!request.getEndDate().equals(request.getStartDate())
                && !studyDays.contains(request.getEndDate().getDayOfWeek())) {
            invalidDates.add(formatDateWithDayOfWeek(request.getEndDate()));
        }
        if (!invalidDates.isEmpty()) {
            throw new IllegalArgumentException("Chỉ có thể báo nghỉ vào ngày học. "
                    + String.join(" và ", invalidDates) + " không phải ngày học của bạn (lịch học: "
                    + formatStudyDaysText(studyDays) + ").");
        }

        // Không cho tạo đợt nghỉ chồng lên đợt đã có (tránh trùng lặp và đếm ngày nghỉ hai lần).
        LeaveRecordDto overlapping = records.stream()
                .filter(r -> r.getStartDate() != null && r.getEndDate() != null
                        && !request.getStartDate().isAfter(r.getEndDate())
                        && !request.getEndDate().isBefore(r.getStartDate()))
                .findFirst()
                .orElse(null);
        if (overlapping != null) {
            throw new IllegalArgumentException("Khoảng nghỉ bị trùng với đợt báo nghỉ đã có ("
                    + overlapping.getStartDate().format(DATE_FORMATTER) + " - "
                    + overlapping.getEndDate().format(DATE_FORMATTER) + ").");
        }

        String leaveId = UUID.randomUUID().toString();
        int totalDays = (int) ChronoUnit.DAYS.between(request.getStartDate(), request.getEndDate()) + 1;
        LocalDate today = LocalDate.now();

        LeaveRecordDto newRecord = LeaveRecordDto.builder()
                .id(leaveId)
                .startDate(request.getStartDate())
                .endDate(request.getEndDate())
                .startDateFormatted(request.getStartDate().format(DATE_FORMATTER))
                .endDateFormatted(request.getEndDate().format(DATE_FORMATTER))
                .reason(request.getReason() != null && !request.getReason().isBlank() ? request.getReason().trim()
                        : null)
                .totalDays(totalDays)
                .activeNow(!today.isBefore(request.getStartDate()) && !today.isAfter(request.getEndDate()))
                .upcoming(request.getStartDate().isAfter(today))
                .build();

        records.add(newRecord);
        records.sort((a, b) -> b.getStartDate().compareTo(a.getStartDate()));

        lp.setLeaveRecords(serializeLeaveRecords(records));
        learningScheduleRepository.save(lp);
        log.info("Learner '{}' registered leave of absence from {} to {} for courseId={}",
                username, request.getStartDate(), request.getEndDate(), lp.getCourseId());
    }

    /**
     * Báo nghỉ theo các ngày học học viên tick chọn. Mỗi ngày được lưu thành một bản ghi riêng để học viên
     * xem và hủy từng ngày một.
     */
    private void submitLeaveDays(String username, SubmitLeaveRequest request) {
        List<LocalDate> selected = request.getLeaveDates().stream()
                .filter(Objects::nonNull)
                .distinct()
                .sorted()
                .collect(Collectors.toList());
        if (selected.isEmpty()) {
            throw new IllegalArgumentException("Vui lòng chọn ít nhất một ngày học để báo nghỉ.");
        }
        LocalDate today = LocalDate.now();
        if (selected.get(0).isBefore(today)) {
            throw new IllegalArgumentException("Không thể báo nghỉ cho ngày đã qua ("
                    + formatDateWithDayOfWeek(selected.get(0)) + ").");
        }

        User user = findUserByUsername(username);
        LearningSchedule lp = findPublishedLearningScheduleForUser(user.getId(), request.getCourseId())
                .orElseThrow(() -> new IllegalStateException("Không tìm thấy lịch trình học tập để ghi nhận báo nghỉ."));
        requireConfiguredSchedule(lp, "báo nghỉ");
        List<LeaveRecordDto> records = parseLeaveRecords(lp.getLeaveRecords());

        Set<DayOfWeek> studyDays = parseStudyDays(lp.getStudyDays(), null);
        if (Boolean.TRUE.equals(lp.getCatchUpMode()) && Boolean.TRUE.equals(lp.getCatchUpIncludeWeekends())) {
            studyDays.add(DayOfWeek.SATURDAY);
            studyDays.add(DayOfWeek.SUNDAY);
        }
        List<String> notStudyDays = selected.stream()
                .filter(d -> !studyDays.contains(d.getDayOfWeek()))
                .map(this::formatDateWithDayOfWeek)
                .collect(Collectors.toList());
        if (!notStudyDays.isEmpty()) {
            throw new IllegalArgumentException("Chỉ có thể báo nghỉ vào ngày học. "
                    + String.join(", ", notStudyDays) + " không phải ngày học của bạn (lịch học: "
                    + formatStudyDaysText(studyDays) + ").");
        }

        Set<LocalDate> existingLeaveDates = extractLeaveDates(records);
        List<String> alreadyOnLeave = selected.stream()
                .filter(existingLeaveDates::contains)
                .map(this::formatDateWithDayOfWeek)
                .collect(Collectors.toList());
        if (!alreadyOnLeave.isEmpty()) {
            throw new IllegalArgumentException("Bạn đã báo nghỉ ngày " + String.join(", ", alreadyOnLeave) + " rồi.");
        }

        String reason = request.getReason() != null && !request.getReason().isBlank() ? request.getReason().trim() : null;
        for (LocalDate day : selected) {
            records.add(LeaveRecordDto.builder()
                    .id(UUID.randomUUID().toString())
                    .startDate(day)
                    .endDate(day)
                    .startDateFormatted(day.format(DATE_FORMATTER))
                    .endDateFormatted(day.format(DATE_FORMATTER))
                    .reason(reason)
                    .totalDays(1)
                    .activeNow(day.equals(today))
                    .upcoming(day.isAfter(today))
                    .build());
        }
        records.sort((a, b) -> b.getStartDate().compareTo(a.getStartDate()));

        lp.setLeaveRecords(serializeLeaveRecords(records));
        learningScheduleRepository.save(lp);
        log.info("Learner '{}' registered leave of absence on {} for courseId={}", username, selected, lp.getCourseId());
    }

    /**
     * Hủy một đợt báo nghỉ chưa kết thúc.
     */
    @Override
    @Transactional
    public void cancelLeaveOfAbsence(String username, Long courseId, String leaveId) {
        if (leaveId == null || leaveId.isBlank()) {
            throw new IllegalArgumentException("Mã đợt nghỉ không hợp lệ.");
        }

        User user = findUserByUsername(username);
        Optional<LearningSchedule> lpOpt = findPublishedLearningScheduleForUser(user.getId(), courseId);
        if (lpOpt.isEmpty()) {
            throw new IllegalStateException("Không tìm thấy lịch trình học tập.");
        }

        LearningSchedule lp = lpOpt.get();
        List<LeaveRecordDto> records = parseLeaveRecords(lp.getLeaveRecords());
        LeaveRecordDto target = records.stream()
                .filter(r -> leaveId.equals(r.getId()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy đợt báo nghỉ cần hủy."));
        // Đợt nghỉ đã kết thúc là lịch sử: hủy nó sẽ làm đứt lại chuỗi ngày học đã được bảo lưu.
        if (target.getEndDate() != null && target.getEndDate().isBefore(LocalDate.now())) {
            throw new IllegalArgumentException("Không thể hủy đợt báo nghỉ đã kết thúc.");
        }
        records.remove(target);

        lp.setLeaveRecords(serializeLeaveRecords(records));
        learningScheduleRepository.save(lp);
        log.info("Learner '{}' cancelled leave of absence id={} for courseId={}", username, leaveId, lp.getCourseId());
    }

    /**
     * Bật/tắt chế độ bù bài; khi bật thì lưu số phút học thêm (tối đa 60 phút/ngày) và lựa chọn học thêm cuối tuần.
     */
    @Override
    @Transactional
    public void toggleCatchUpMode(String username, ToggleCatchUpRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Yêu cầu điều chỉnh chế độ bù bài không hợp lệ.");
        }

        User user = findUserByUsername(username);
        Optional<LearningSchedule> lpOpt = findPublishedLearningScheduleForUser(user.getId(), request.getCourseId());
        if (lpOpt.isEmpty()) {
            throw new IllegalStateException("Không tìm thấy lịch trình học tập.");
        }

        LearningSchedule lp = lpOpt.get();
        requireConfiguredSchedule(lp, "bật hoặc tắt chế độ bù bài");
        boolean enable = Boolean.TRUE.equals(request.getEnable());
        lp.setCatchUpMode(enable);
        if (enable) {
            int extra = (request.getExtraMinutes() != null && request.getExtraMinutes() > 0) ? request.getExtraMinutes()
                    : 30;
            if (extra > MAX_CATCH_UP_EXTRA_MINUTES) {
                throw new IllegalArgumentException("Thời gian học bù tối đa là "
                        + MAX_CATCH_UP_EXTRA_MINUTES + " phút/ngày.");
            }
            lp.setCatchUpExtraMinutes(extra);
            lp.setCatchUpIncludeWeekends(Boolean.TRUE.equals(request.getIncludeWeekends()));
        }

        learningScheduleRepository.save(lp);
        log.info("Learner '{}' set catch-up mode to {} (extraMinutes={}, weekends={}) for courseId={}",
                username, enable, lp.getCatchUpExtraMinutes(), lp.getCatchUpIncludeWeekends(), lp.getCourseId());
    }

    private List<LeaveRecordDto> parseLeaveRecords(String json) {
        return LeaveRecordSupport.parseLeaveRecords(objectMapper, json);
    }

    private String serializeLeaveRecords(List<LeaveRecordDto> records) {
        return LeaveRecordSupport.serializeLeaveRecords(objectMapper, records);
    }

    private Set<LocalDate> extractLeaveDates(List<LeaveRecordDto> records) {
        return LeaveRecordSupport.extractLeaveDates(records);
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

    @Override
    @Transactional
    public String saveAcceptedAiPlan(String username, Long courseId, String planJson) {
        if (planJson == null || planJson.isBlank()) {
            throw new IllegalArgumentException("Gói ôn bổ trợ AI không hợp lệ.");
        }
        User user = findUserByUsername(username);
        Optional<LearningSchedule> lpOpt = findPublishedLearningScheduleForUser(user.getId(), courseId);
        if (lpOpt.isEmpty()) {
            throw new IllegalStateException("Không tìm thấy lịch trình học tập cho khóa học này.");
        }
        LearningSchedule lp = lpOpt.get();
        LocalDate saturdayEnd = LocalDate.now().with(java.time.temporal.TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY));
        // Đẩy bản CŨ xuống lịch sử mỗi khi chuyển tuần mới (COMPLETED_WEEK) hoặc cập nhật gói mới trong tuần (UPDATED)
        if (learningRecommendationRepository != null
                && lp.getAiSupplementaryPlan() != null && !lp.getAiSupplementaryPlan().isBlank()) {
            boolean isNewWeek = lp.getAiPlanWeekEnd() != null && lp.getAiPlanWeekEnd().isBefore(saturdayEnd);
            archiveOldPlanToHistory(lp, isNewWeek ? "COMPLETED_WEEK" : "UPDATED");
        }
        lp.setAiSupplementaryPlan(planJson);
        lp.setAiPlanWeekEnd(saturdayEnd);
        learningScheduleRepository.save(lp);
        return saturdayEnd.format(DATE_FORMATTER);
    }

    private void archiveOldPlanToHistory(LearningSchedule lp, String status) {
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
                    .recommendationMessage("Chưa có điểm đánh giá kỹ năng. Hãy hoàn thành bài quiz hoặc bài thi cột mốc.")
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
                    .recommendationMessage("Năng lực tổng hợp đạt " + rounded + "% (≥ 80%). Hệ thống áp dụng nhịp ôn nhanh 0.75x cho các kỹ năng vững để bạn sớm hoàn thành mục tiêu.")
                    .suggestSupplementaryQuiz(false)
                    .build();
        } else if (rounded >= 60.0) {
            return ThresholdEvaluationDto.builder()
                    .averageAccuracy(rounded)
                    .thresholdTier("PASS")
                    .badgeLabel("60–79% · Đạt yêu cầu")
                    .badgeClass("bg-warning-subtle text-warning-emphasis border border-warning-subtle")
                    .recommendationMessage("Năng lực tổng hợp đạt " + rounded + "% (60–79%). Bạn đang đi đúng tiến độ; nên dành thêm 15–20 phút/ngày ôn nhẹ các bài AI gợi ý.")
                    .suggestSupplementaryQuiz(false)
                    .build();
        }
        return ThresholdEvaluationDto.builder()
                .averageAccuracy(rounded)
                .thresholdTier("NEED_REINFORCE")
                .badgeLabel("< 60% · Cần củng cố")
                .badgeClass("bg-danger-subtle text-danger border border-danger-subtle")
                .recommendationMessage("Năng lực tổng hợp đạt " + rounded + "% (< 60%). Hệ thống tự động tăng 1.5x thời lượng cho kỹ năng yếu và khuyến nghị làm ngay Quiz Bổ Trợ AI (15–20 câu).")
                .suggestSupplementaryQuiz(true)
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public List<LearningRecommendationHistoryDto> getRecommendationHistory(String username, Long courseId) {
        User user = findUserByUsername(username);
        Optional<LearningSchedule> lpOpt = findPublishedLearningScheduleForUser(user.getId(), courseId);
        if (lpOpt.isEmpty()) {
            return Collections.emptyList();
        }
        return loadRecommendationHistory(user.getId(), lpOpt.get().getCourseId());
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
}
