package com.jeps.modules.learningschedule.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class LearningScheduleDtos {

    /**
     * Lớp chỉ dùng để gom các DTO, không cho tạo instance.
     */
    private LearningScheduleDtos() {
    }

    // ========================================================================
    // NHÓM 1: LỊCH TRÌNH HỌC TẬP & DASHBOARD NGƯỜI HỌC (LEARNING SCHEDULE DASHBOARD)
    // ========================================================================

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CourseOptionDto {
        private Long courseId;
        private String courseTitle;
        private String courseLevel;
        private Integer progressPercent;
        private boolean selected;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class LearningScheduleTimelineItemDto {
        private Long id;
        private String title;
        private String sectionName;
        private String contentType;
        private Integer durationMinutes;
        private String durationFormatted;
        private Integer targetWeek;
        private LocalDate plannedDate;
        private String plannedDateFormatted;
        private String dayOfWeekFormatted;
        private String dateWithDayOfWeek;
        private String status;
        private String statusDisplay;
        private String statusBadgeClass;
        private String actionUrl;
        private String actionText;
        private Integer orderIndex;

        // --- Khóa bài kiểm tra cột mốc khi chưa hoàn thành các bài học trước đó ---
        private boolean locked;
        private String lockReason;

        // --- Mở rộng phân tích kỹ năng & đề xuất học tập ---
        private String skillType;
        private String skillDisplayName;
        private SkillProficiency skillProficiency;
        private Integer baseDurationMinutes;
        private Integer recommendedDurationMinutes;
        private String recommendedDurationFormatted;
        private String focusBadgeText;
        private String focusBadgeClass;
        private String recommendationReason;
        private String reviewResourcesSummary;
        private boolean hasReviewResources;
        private boolean isOverflowDay;

        /**
         * Thời lượng bài học dạng chữ (ví dụ "1 giờ 30 phút"); ưu tiên giá trị đã định dạng sẵn.
         */
        public String getDurationFormatted() {
            if (durationFormatted != null && !durationFormatted.isBlank()) {
                return durationFormatted;
            }
            if (durationMinutes == null || durationMinutes <= 0) {
                return "1 giờ";
            }
            int hours = durationMinutes / 60;
            int remaining = durationMinutes % 60;
            if (hours == 0) {
                return remaining + " phút";
            }
            if (remaining == 0) {
                return hours + " giờ";
            }
            return hours + " giờ " + remaining + " phút";
        }
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class LearningScheduleDayDto {
        private int dayIndex;
        private LocalDate date;
        private String dateFormatted;
        private DayOfWeek dayOfWeek;
        private String dayOfWeekFormatted;
        private String fullDateDisplay;
        private Integer totalMinutes;
        private String totalDurationFormatted;
        private Integer totalLessons;
        private Integer completedLessons;
        private String status;
        private String statusDisplay;
        private String statusBadgeClass;
        private boolean isToday;
        private boolean isCurrentDay;

        @Builder.Default
        private List<LearningScheduleTimelineItemDto> items = new ArrayList<>();
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class LearningScheduleWeekDto {
        private Integer weekNumber;
        private String weekTitle;
        private LocalDate startDate;
        private LocalDate endDate;
        private String startDateFormatted;
        private String endDateFormatted;
        private String dateRangeFormatted;
        private String fullTitle;
        private Integer totalLessons;
        private Integer completedLessons;
        private Integer inProgressLessons;
        private Integer progressPercent;
        private String status;
        private String statusDisplay;
        private String statusBadgeClass;
        private boolean isCurrentWeek;
        private Integer totalMinutes;
        private String totalDurationFormatted;

        @Builder.Default
        private List<LearningScheduleTimelineItemDto> items = new ArrayList<>();

        @Builder.Default
        private List<LearningScheduleDayDto> days = new ArrayList<>();
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class TodayFocusDto {
        private String todayFormatted;
        private boolean studyDayToday;
        private boolean hasLessonsToday;
        private int totalLessonsToday;
        private int completedLessonsToday;
        private int remainingLessonsToday;
        private int totalMinutesToday;
        private int progressPercent;
        private boolean allCompletedToday;

        private String nextLessonTitle;
        private String nextLessonUrl;
        private String nextLessonBadge;
        private String nextLessonBadgeClass;
        private String actionButtonText;
        private String statusMessage;

        // --- Trạng thái hoàn thành toàn bộ khóa học (100%) ---
        private boolean courseCompleted;
        private String courseCompletedDateFormatted;

        // --- Thông số chuỗi ngày học (Streak) ---
        private int streakDays;
        private boolean streakActiveToday;
        private String streakMessage;
        private String streakBadgeClass;

        // --- Trạng thái báo nghỉ (Leave of Absence) ---
        private boolean onLeaveToday;
        private String leaveReason;
        private String leaveEndDateFormatted;
        private boolean streakFrozen;

        // --- Trạng thái bù bài (Catch-up Mode) ---
        private boolean catchUpActive;
        private int catchUpExtraMinutes;

        @Builder.Default
        private List<LearningScheduleTimelineItemDto> todayLessons = new ArrayList<>();
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class LearningScheduleResponse {
        private boolean hasPath;
        private Long learningScheduleId;
        private Long courseId;
        private String courseTitle;
        private String courseLevel;
        private String targetLevel;
        private String currentLevel;
        private BigDecimal dailyHours;
        private String dailyHoursFormatted;
        private Integer weeklyHours;
        @Builder.Default
        private List<String> studyDays = new ArrayList<>();
        private String studyDaysText;
        private LocalDate targetExamDate;
        private String targetExamDateFormatted;
        private Long daysUntilExam;
        private String examBufferDaysText;
        private String scheduleMode;
        private String startDateFormatted;
        private String projectedEndDateFormatted;

        // --- Kế hoạch ban đầu cố định (Baseline Plan) ---
        private LocalDate baselineStartDate;
        private String baselineStartDateFormatted;
        private LocalDate baselineEndDate;
        private String baselineEndDateFormatted;
        private BigDecimal baselineDailyHours;
        private Integer baselineWeeklyHours;
        /**
         * false khi học viên chưa tự thiết lập lịch trình cho khóa học (và khóa học chưa học xong): hệ thống không
         * tự xếp lịch mặc định, màn hình hiển thị thông báo yêu cầu thiết lập lịch trình thay cho lịch học.
         */
        @Builder.Default
        private boolean scheduleConfigured = true;

        /** Thời lượng gợi ý (phút) của các bài chưa học, dùng để ước tính tức thì ở màn hình thiết lập lần đầu. */
        @Builder.Default
        private List<Integer> pendingLessonMinutes = new ArrayList<>();

        // --- Độ lệch giữa Kế hoạch ban đầu & Kế hoạch hiện tại (Variance) ---
        private Long baselineDaysVariance;
        private String baselineVarianceShortText;
        private String baselineVarianceText;
        private String baselineVarianceBadgeClass;
        private String planComparisonStatus;

        private Integer progressPercent;
        private Integer totalLessons;
        private Integer completedLessons;
        private Integer remainingLessons;
        private Integer totalHours;
        private String pathStatus;
        private String statusBadgeClass;

        @Builder.Default
        private List<LearningScheduleTimelineItemDto> items = new ArrayList<>();

        @Builder.Default
        private List<LearningScheduleWeekDto> weeks = new ArrayList<>();

        private SkillProfileDto skillProfile;
        private String emptyStateMessage;

        private TodayFocusDto todayFocus;

        // --- Chế độ Bù bài (Catch-up Mode) ---
        private Boolean catchUpMode;
        private Integer catchUpExtraMinutes;
        private Boolean catchUpIncludeWeekends;
        private String catchUpStatusMessage;

        // --- Báo nghỉ học (Leave of Absence) ---
        private Boolean currentlyOnLeave;
        private String currentLeaveReason;
        private String currentLeaveEndDateFormatted;
        @Builder.Default
        private List<LeaveRecordDto> leaveRecords = new ArrayList<>();
        /** Các ngày học từ hôm nay đến hết lịch trình, để học viên chọn ngày báo nghỉ. */
        @Builder.Default
        private List<LeaveDayOptionDto> upcomingStudyDays = new ArrayList<>();

        @Builder.Default
        private List<CourseOptionDto> enrolledCourses = new ArrayList<>();

        // --- Gói ôn bổ trợ AI đã lưu & Chu kỳ kết thúc Thứ 7 ---
        private String savedAiPlanJson;
        private String aiPlanWeekEndFormatted;
        private boolean aiPlanNeedsRenewal;
        private String aiPlanRenewalMessage;

        // --- Đánh giá ngưỡng tiến bộ & Lịch sử đề xuất AI ---
        private ThresholdEvaluationDto thresholdEvaluation;
        @Builder.Default
        private List<LearningRecommendationHistoryDto> recommendationHistory = new ArrayList<>();

        /**
         * Số giờ học mỗi ngày dạng chữ (ví dụ "1.50 giờ/ngày"); ưu tiên giá trị đã định dạng sẵn.
         */
        public String getDailyHoursFormatted() {
            if (dailyHoursFormatted != null && !dailyHoursFormatted.isBlank()) {
                return dailyHoursFormatted;
            }
            if (dailyHours == null) {
                return "1.00 giờ/ngày";
            }
            return String.format(java.util.Locale.US, "%.2f giờ/ngày", dailyHours);
        }

        /**
         * Học viên có đang chậm so với Kế hoạch ban đầu không (khóa học đã hoàn thành thì luôn là không).
         */
        public boolean isBehindBaselinePlan() {
            if (progressPercent != null && progressPercent >= 100) {
                return false;
            }
            if (completedLessons != null && totalLessons != null && totalLessons > 0 && completedLessons >= totalLessons) {
                return false;
            }
            return (baselineDaysVariance != null && baselineDaysVariance > 0)
                    || "DELAYED".equalsIgnoreCase(planComparisonStatus)
                    || Boolean.TRUE.equals(catchUpMode);
        }

        /**
         * Học viên đã hoàn thành toàn bộ bài học của khóa học chưa.
         */
        public boolean isAllLessonsCompleted() {
            if (progressPercent != null && progressPercent >= 100) {
                return true;
            }
            if (completedLessons != null && totalLessons != null && totalLessons > 0 && completedLessons >= totalLessons) {
                return true;
            }
            if (remainingLessons != null && remainingLessons <= 0 && totalLessons != null && totalLessons > 0) {
                return true;
            }
            return todayFocus != null && todayFocus.isCourseCompleted();
        }
    }

    // ========================================================================
    // NHÓM 2: THIẾT LẬP LỊCH HỌC, MÔ PHỎNG 2 BƯỚC, BÁO NGHỈ & BÙ BÀI
    // ========================================================================

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RecalibrateRequest {
        @Min(value = 1, message = "Số giờ học tối thiểu mỗi tuần là 1 giờ")
        @Max(value = 105, message = "Số giờ học tối đa mỗi tuần là 105 giờ để tránh quá tải")
        private Integer weeklyHours;

        // Khớp giới hạn của ô nhập trên giao diện (min 0.5, max 12) để không gửi tay được giá trị vô lý.
        @jakarta.validation.constraints.DecimalMin(value = "0.5", message = "Số giờ học mỗi ngày tối thiểu là 0.5 giờ")
        @jakarta.validation.constraints.DecimalMax(value = "12.0", message = "Số giờ học mỗi ngày tối đa là 12 giờ")
        private BigDecimal dailyHours;

        private List<String> studyDays;

        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
        private LocalDate startDate;

        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
        private LocalDate targetExamDate;

        private String scheduleMode;

        private String jlptPeriod;

        private Long courseId;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RecalibratePreviewResponse {
        private boolean hasPath;
        private Long courseId;
        private String courseTitle;
        private String courseLevel;

        @Builder.Default
        private List<CourseOptionDto> enrolledCourses = new ArrayList<>();

        // --- Gói ôn bổ trợ AI đã lưu & Chu kỳ kết thúc Thứ 7 ---
        private String savedAiPlanJson;
        private String aiPlanWeekEndFormatted;
        private boolean aiPlanNeedsRenewal;
        private String aiPlanRenewalMessage;

        // --- Đánh giá ngưỡng tiến bộ & Lịch sử đề xuất AI ---
        private ThresholdEvaluationDto thresholdEvaluation;
        @Builder.Default
        private List<LearningRecommendationHistoryDto> recommendationHistory = new ArrayList<>();

        private Integer originalWeeklyHours;
        private Integer newWeeklyHours;
        private BigDecimal dailyHours;
        @Builder.Default
        private List<String> studyDays = new ArrayList<>();
        private String studyDaysText;
        private LocalDate startDate;
        private String startDateFormatted;
        private LocalDate targetExamDate;
        private String targetExamDateFormatted;
        private Long daysUntilExam;
        private Long examBufferDays;
        private String examBufferDaysText;
        private String examReadinessStatus;
        private String examReadinessBadgeClass;
        private BigDecimal recommendedDailyHoursForExam;
        private String scheduleMode;

        // --- Kế hoạch ban đầu (Baseline Plan) ---
        private LocalDate baselineStartDate;
        private String baselineStartDateFormatted;
        private LocalDate baselineEndDate;
        private String baselineEndDateFormatted;

        // --- Kế hoạch hiện tại (Current Plan trước khi đổi) ---
        private String originalCompletionDate;

        // --- Kế hoạch đề xuất mới (Proposed Plan sau khi đổi) ---
        private String newCompletionDate;
        private String daysDifferenceText;
        private Long daysDiffFromBaseline;
        private String daysDiffFromBaselineText;
        private Integer remainingHours;
        private Integer weeksNeeded;
        private String paceAnalysisText;

        @Builder.Default
        private List<LearningScheduleTimelineItemDto> rescheduledItems = new ArrayList<>();

        @Builder.Default
        private List<LearningScheduleWeekDto> weeks = new ArrayList<>();

        private String message;
    }

    /**
     * Một ngày học có thể chọn trong form báo nghỉ.
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class LeaveDayOptionDto {
        private LocalDate date;
        /** yyyy-MM-dd, dùng làm giá trị gửi lên server. */
        private String isoDate;
        private String dateFormatted;
        private String dayOfWeekLabel;
        private int lessonCount;
        private int totalMinutes;
        private boolean today;
        /** Ngày đã nằm trong một đợt báo nghỉ: hiển thị nhưng không chọn được. */
        private boolean onLeave;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class LeaveRecordDto {
        private String id;
        private LocalDate startDate;
        private LocalDate endDate;
        private String startDateFormatted;
        private String endDateFormatted;
        private String reason;
        private int totalDays;
        private boolean activeNow;
        private boolean upcoming;

        /**
         * Tổng số ngày của đợt báo nghỉ.
         */
        public int getDaysCount() {
            return totalDays;
        }

        /**
         * Các ngày nghỉ dạng dd/MM/yyyy, cách nhau bởi dấu phẩy (đợt nghỉ cũ lưu theo khoảng ngày thì liệt kê từng ngày).
         */
        @com.fasterxml.jackson.annotation.JsonIgnore
        public String getLeaveDatesText() {
            if (startDate == null) {
                return startDateFormatted != null ? startDateFormatted : "";
            }
            java.time.format.DateTimeFormatter fmt = java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy");
            LocalDate end = endDate != null && !endDate.isBefore(startDate) ? endDate : startDate;
            List<String> days = new ArrayList<>();
            for (LocalDate d = startDate; !d.isAfter(end); d = d.plusDays(1)) {
                days.add(d.format(fmt));
            }
            return String.join(", ", days);
        }

        /**
         * Đợt báo nghỉ có đang diễn ra hôm nay không.
         */
        public boolean isActive() {
            return activeNow;
        }
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SubmitLeaveRequest {
        private Long courseId;

        /** Các ngày học được chọn để báo nghỉ (form báo nghỉ hiện tại gửi trường này). */
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
        private List<LocalDate> leaveDates;

        /** Báo nghỉ theo khoảng ngày (cách cũ), chỉ dùng khi không gửi leaveDates. */
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
        private LocalDate startDate;

        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
        private LocalDate endDate;

        private String reason;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ToggleCatchUpRequest {
        private Long courseId;
        private Boolean enable;
        private Integer extraMinutes;
        private Boolean includeWeekends;
    }

    // ========================================================================
    // NHÓM 3: HỒ SƠ NĂNG LỰC & TRỌNG SỐ KỸ NĂNG (SKILL PROFILE & ADAPTATION)
    // ========================================================================

    public enum SkillProficiency {
        WEAK("Cần cải thiện", "badge-weak", "bg-danger text-white"),
        MEDIUM("Đạt yêu cầu", "badge-medium", "bg-warning text-dark"),
        STRONG("Điểm mạnh", "badge-strong", "bg-success text-white"),
        UNKNOWN("Chưa có dữ liệu", "badge-unknown", "bg-secondary text-white");

        private final String label;
        private final String cssClass;
        private final String badgeBootstrapClass;

        /**
         * Khởi tạo mức độ thành thạo cùng nhãn hiển thị và class CSS tương ứng.
         */
        SkillProficiency(String label, String cssClass, String badgeBootstrapClass) {
            this.label = label;
            this.cssClass = cssClass;
            this.badgeBootstrapClass = badgeBootstrapClass;
        }

        /**
         * Nhãn tiếng Việt của mức độ thành thạo.
         */
        public String getLabel() {
            return label;
        }

        /**
         * Class CSS riêng của huy hiệu mức độ.
         */
        public String getCssClass() {
            return cssClass;
        }

        /**
         * Class Bootstrap của huy hiệu mức độ.
         */
        public String getBadgeBootstrapClass() {
            return badgeBootstrapClass;
        }
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class LessonSkillFocusDto {
        private Long lessonId;
        private String lessonTitle;
        private String rawSkillType;
        private String skillDisplayName;
        private SkillProficiency proficiency;
        private double durationMultiplier;
        private int baseDurationMinutes;
        private int recommendedDurationMinutes;
        private String focusBadgeText;
        private String focusBadgeClass;
        private String recommendationReason;
        private int availableExercisesCount;
        private int availableFlashcardsCount;
        private int availableStudyMaterialsCount;
        private String reviewResourcesSummary;
        private boolean hasReviewResources;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SkillMetricDto {
        private String skillKey;
        private String skillName;
        private int totalQuestions;
        private int correctCount;
        private BigDecimal accuracyPercentage;
        private SkillProficiency proficiency;
        private boolean evidenceAvailable;

        private String iconSymbol;
        private String shortSkillName;

        // --- So sánh tiến bộ sau khi làm bài thi Cột mốc ---
        private BigDecimal previousAccuracy;
        private BigDecimal accuracyDelta;
        private boolean improved;

        /**
         * Ký tự biểu tượng của kỹ năng (あ, 文, 漢, 読, 聴); ưu tiên giá trị đã gán sẵn.
         */
        public String getIconSymbol() {
            if (iconSymbol != null && !iconSymbol.isBlank()) return iconSymbol;
            if (skillKey == null) return "★";
            return switch (skillKey.toUpperCase()) {
                case "VOCABULARY" -> "あ";
                case "GRAMMAR" -> "文";
                case "KANJI" -> "漢";
                case "READING" -> "読";
                case "LISTENING" -> "聴";
                default -> "★";
            };
        }

        /**
         * Tên ngắn của kỹ năng để hiển thị; ưu tiên giá trị đã gán sẵn.
         */
        public String getShortSkillName() {
            if (shortSkillName != null && !shortSkillName.isBlank()) return shortSkillName;
            if (skillKey == null) return skillName != null ? skillName : "Kỹ năng";
            return switch (skillKey.toUpperCase()) {
                case "VOCABULARY" -> "Từ vựng";
                case "GRAMMAR" -> "Ngữ pháp";
                case "KANJI" -> "Kanji";
                case "READING" -> "Đọc hiểu";
                case "LISTENING" -> "Nghe hiểu";
                case "LANGUAGE_KNOWLEDGE" -> "Kiến thức ngôn ngữ";
                default -> skillName != null ? skillName : skillKey;
            };
        }

        /**
         * Mã màu thanh tiến độ theo độ chính xác: xanh từ 70%, vàng từ 50%, đỏ dưới 50%, xám khi chưa có dữ liệu.
         */
        public String getProgressBarColorHex() {
            if (!evidenceAvailable || accuracyPercentage == null) {
                return "#94A3B8";
            }
            double val = accuracyPercentage.doubleValue();
            if (val >= 70.0) {
                return "#16A34A";
            } else if (val >= 50.0) {
                return "#EAB308";
            } else {
                return "#DC2626";
            }
        }

        /**
         * Class Bootstrap của thanh tiến độ theo cùng ngưỡng với màu.
         */
        public String getProgressBarClass() {
            if (!evidenceAvailable || accuracyPercentage == null) {
                return "bg-secondary";
            }
            double val = accuracyPercentage.doubleValue();
            if (val >= 70.0) {
                return "bg-success";
            } else if (val >= 50.0) {
                return "bg-warning";
            } else {
                return "bg-danger";
            }
        }

        /**
         * Độ chính xác dạng chữ (ví dụ "65.5%"), chưa có dữ liệu thì trả về "N/A".
         */
        public String getDisplayPercentageText() {
            if (!evidenceAvailable || accuracyPercentage == null) {
                return "N/A";
            }
            return accuracyPercentage.stripTrailingZeros().toPlainString() + "%";
        }
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SkillProfileDto {
        private Long userId;
        private Long resultId;
        private String assessmentTitle;
        private String jlptLevel;
        private BigDecimal overallAccuracy;
        private String strongestSkillName;
        private String weakestSkillName;
        private boolean assessmentTaken;

        // --- Tái hiệu chỉnh năng lực sau bài thi Cột mốc (Milestone Recalibration) ---
        private boolean recalibratedFromMilestone;
        private String milestoneExamTitle;
        private String milestoneCompletionDate;
        private Integer milestoneScore;
        private String recalibrationNote;

        // --- Cập nhật hàng tuần theo các bài Quiz đã làm trong 7 ngày qua ---
        private boolean weeklyQuizUpdated;
        private int weeklyQuizCount;
        private String weeklyQuizSummary;

        @Builder.Default
        private Map<String, SkillMetricDto> skills = new LinkedHashMap<>();

        @Builder.Default
        private List<String> weakSkills = new ArrayList<>();

        @Builder.Default
        private List<String> strongSkills = new ArrayList<>();

        @Builder.Default
        private List<String> mediumSkills = new ArrayList<>();

        /**
         * Lấy chỉ số của một kỹ năng; Từ vựng, Ngữ pháp, Kanji dùng nhóm gộp VOCAB_GRAMMAR nếu không có dữ liệu riêng.
         */
        public SkillMetricDto getSkill(String skillKey) {
            if (skillKey == null) return null;
            SkillMetricDto direct = skills.get(skillKey.toUpperCase());
            if (direct != null) return direct;
            if ("VOCABULARY".equalsIgnoreCase(skillKey) || "GRAMMAR".equalsIgnoreCase(skillKey) || "KANJI".equalsIgnoreCase(skillKey)) {
                return skills.get("VOCAB_GRAMMAR");
            }
            return null;
        }

        /**
         * Lấy mức độ thành thạo của một kỹ năng, có dùng nhóm gộp cho Từ vựng, Ngữ pháp, Kanji.
         */
        public SkillProficiency getProficiencyForSkill(String skillKey) {
            if (skillKey == null) return SkillProficiency.UNKNOWN;
            SkillMetricDto metric = skills.get(skillKey.toUpperCase());
            if (metric != null && metric.getProficiency() != SkillProficiency.UNKNOWN) {
                return metric.getProficiency();
            }
            if ("VOCABULARY".equalsIgnoreCase(skillKey) || "GRAMMAR".equalsIgnoreCase(skillKey) || "KANJI".equalsIgnoreCase(skillKey)) {
                SkillMetricDto compound = skills.get("VOCAB_GRAMMAR");
                if (compound != null && compound.getProficiency() != SkillProficiency.UNKNOWN) {
                    return compound.getProficiency();
                }
                for (SkillMetricDto dg : getDisplaySkillGroups()) {
                    if ("LANGUAGE_KNOWLEDGE".equalsIgnoreCase(dg.getSkillKey()) && dg.getProficiency() != SkillProficiency.UNKNOWN) {
                        return dg.getProficiency();
                    }
                }
            }
            return metric != null ? metric.getProficiency() : SkillProficiency.UNKNOWN;
        }

        /**
         * Danh sách kỹ năng hiển thị trên giao diện (5 kỹ năng chi tiết).
         */
        public List<SkillMetricDto> getDisplaySkillGroups() {
            return getAllGranularSkills();
        }

        /**
         * Nhóm Kiến thức ngôn ngữ: Từ vựng, Ngữ pháp, Kanji.
         */
        public List<SkillMetricDto> getLanguageKnowledgeSkills() {
            List<SkillMetricDto> list = new ArrayList<>();
            list.add(resolveSkillWithFallback("VOCABULARY", "Từ vựng", "あ"));
            list.add(resolveSkillWithFallback("GRAMMAR", "Ngữ pháp", "文"));
            list.add(resolveSkillWithFallback("KANJI", "Kanji", "漢"));
            return list;
        }

        /**
         * Nhóm Kỹ năng vận dụng: Nghe hiểu, Đọc hiểu.
         */
        public List<SkillMetricDto> getApplicationSkills() {
            List<SkillMetricDto> list = new ArrayList<>();
            list.add(getListeningSkill());
            list.add(getReadingSkill());
            return list;
        }

        /**
         * Chỉ số kỹ năng Đọc hiểu.
         */
        public SkillMetricDto getReadingSkill() {
            return resolveSkillWithFallback("READING", "Đọc hiểu", "📖");
        }

        /**
         * Chỉ số kỹ năng Nghe hiểu.
         */
        public SkillMetricDto getListeningSkill() {
            return resolveSkillWithFallback("LISTENING", "Nghe hiểu", "🎧");
        }

        /**
         * Toàn bộ 5 kỹ năng chi tiết theo thứ tự hiển thị.
         */
        public List<SkillMetricDto> getAllGranularSkills() {
            List<SkillMetricDto> list = new ArrayList<>();
            list.addAll(getLanguageKnowledgeSkills());
            list.addAll(getApplicationSkills());
            return list;
        }

        /**
         * Tạo bản sao chỉ số kỹ năng kèm tên và biểu tượng hiển thị; không có dữ liệu thì trả về chỉ số rỗng (UNKNOWN).
         */
        private SkillMetricDto resolveSkillWithFallback(String key, String displayName, String icon) {
            SkillMetricDto m = (skills != null) ? skills.get(key) : null;
            if (m == null && skills != null && ("VOCABULARY".equals(key) || "GRAMMAR".equals(key) || "KANJI".equals(key))) {
                m = skills.get("VOCAB_GRAMMAR");
            }
            if (m != null) {
                return SkillMetricDto.builder()
                        .skillKey(key)
                        .skillName(displayName)
                        .shortSkillName(displayName)
                        .iconSymbol(icon)
                        .totalQuestions(m.getTotalQuestions())
                        .correctCount(m.getCorrectCount())
                        .accuracyPercentage(m.getAccuracyPercentage())
                        .proficiency(m.getProficiency())
                        .evidenceAvailable(m.isEvidenceAvailable())
                        .previousAccuracy(m.getPreviousAccuracy())
                        .accuracyDelta(m.getAccuracyDelta())
                        .improved(m.isImproved())
                        .build();
            }
            return SkillMetricDto.builder()
                    .skillKey(key)
                    .skillName(displayName)
                    .shortSkillName(displayName)
                    .iconSymbol(icon)
                    .totalQuestions(0)
                    .correctCount(0)
                    .accuracyPercentage(null)
                    .proficiency(SkillProficiency.UNKNOWN)
                    .evidenceAvailable(false)
                    .build();
        }
    }

    // ========================================================================
    // NHÓM 4: QUẢN LÝ TIẾN TRÌNH HỌC TẬP JSONB (LESSON PROGRESS JSONB TRACKING)
    // ========================================================================

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class LessonProgressItemDto {
        private String status;
        private String startedAt;
        private String completedAt;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class LearningScheduleProgressDto {
        @Builder.Default
        private int version = 1;

        private Integer legacyInferredCount;

        @Builder.Default
        private Map<String, LessonProgressItemDto> lessons = new LinkedHashMap<>();

        /**
         * Lấy tiến độ của một bài học theo lessonId.
         */
        public LessonProgressItemDto getLessonProgress(Long lessonId) {
            if (lessonId == null || lessons == null) return null;
            return lessons.get(String.valueOf(lessonId));
        }

        /**
         * Kiểm tra bài học đã ở trạng thái COMPLETED chưa.
         */
        public boolean isLessonCompleted(Long lessonId) {
            LessonProgressItemDto item = getLessonProgress(lessonId);
            return item != null && "COMPLETED".equalsIgnoreCase(item.getStatus());
        }
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ThresholdEvaluationDto {
        private Double averageAccuracy;
        private String thresholdTier; // EXCELLENT, PASS, NEED_REINFORCE, NO_DATA
        private String badgeLabel;
        private String badgeClass;
        private String recommendationMessage;
        private boolean suggestSupplementaryQuiz;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class LearningRecommendationHistoryDto {
        private Long id;
        private String weekEndDateFormatted;
        private String weakSkills;
        private String summary;
        private Integer recommendedLessonsCount;
        private String status;
        private String createdAtFormatted;
        private String planPayload;
    }
}
