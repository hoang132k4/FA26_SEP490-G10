package com.jeps.modules.aisupplementary.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class AiSupplementaryDtos {

    private AiSupplementaryDtos() {
    }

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
    public static class CandidateLessonDto {
        private Long id;
        private String title;
        private String contentType;
        private String skillDisplayName;
        private boolean completed;
        private boolean inProgress;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AiSupplementaryPageResponse {
        private boolean hasPath;
        private Long courseId;
        private String courseTitle;
        private String courseLevel;
        private String targetLevel;
        private String currentLevel;
        private Integer progressPercent;
        private Integer totalLessons;
        private Integer completedLessons;
        private Integer remainingLessons;
        private String pathStatus;
        private SkillProfileDto skillProfile;
        private String emptyStateMessage;

        @Builder.Default
        private List<CourseOptionDto> enrolledCourses = new ArrayList<>();

        @Builder.Default
        private List<CandidateLessonDto> lessons = new ArrayList<>();

        private String savedAiPlanJson;
        private String aiPlanWeekEndFormatted;
        private boolean aiPlanNeedsRenewal;
        private String aiPlanRenewalMessage;

        private ThresholdEvaluationDto thresholdEvaluation;

        @Builder.Default
        private List<LearningRecommendationHistoryDto> recommendationHistory = new ArrayList<>();
    }

    public enum SkillProficiency {
        WEAK("Cần cải thiện", "badge-weak", "bg-danger text-white"),
        MEDIUM("Đạt yêu cầu", "badge-medium", "bg-warning text-dark"),
        STRONG("Điểm mạnh", "badge-strong", "bg-success text-white"),
        UNKNOWN("Chưa có dữ liệu", "badge-unknown", "bg-secondary text-white");

        private final String label;
        private final String cssClass;
        private final String badgeBootstrapClass;

        SkillProficiency(String label, String cssClass, String badgeBootstrapClass) {
            this.label = label;
            this.cssClass = cssClass;
            this.badgeBootstrapClass = badgeBootstrapClass;
        }

        public String getLabel() {
            return label;
        }

        public String getCssClass() {
            return cssClass;
        }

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

        private BigDecimal previousAccuracy;
        private BigDecimal accuracyDelta;
        private boolean improved;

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

        private boolean recalibratedFromMilestone;
        private String milestoneExamTitle;
        private String milestoneCompletionDate;
        private Integer milestoneScore;
        private String recalibrationNote;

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

        public SkillMetricDto getSkill(String skillKey) {
            if (skillKey == null) return null;
            SkillMetricDto direct = skills.get(skillKey.toUpperCase());
            if (direct != null) return direct;
            if ("VOCABULARY".equalsIgnoreCase(skillKey) || "GRAMMAR".equalsIgnoreCase(skillKey) || "KANJI".equalsIgnoreCase(skillKey)) {
                return skills.get("VOCAB_GRAMMAR");
            }
            return null;
        }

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

        public List<SkillMetricDto> getDisplaySkillGroups() {
            return getAllGranularSkills();
        }

        public List<SkillMetricDto> getLanguageKnowledgeSkills() {
            List<SkillMetricDto> list = new ArrayList<>();
            list.add(resolveSkillWithFallback("VOCABULARY", "Từ vựng", "あ"));
            list.add(resolveSkillWithFallback("GRAMMAR", "Ngữ pháp", "文"));
            list.add(resolveSkillWithFallback("KANJI", "Kanji", "漢"));
            return list;
        }

        public List<SkillMetricDto> getApplicationSkills() {
            List<SkillMetricDto> list = new ArrayList<>();
            list.add(getListeningSkill());
            list.add(getReadingSkill());
            return list;
        }

        public SkillMetricDto getReadingSkill() {
            return resolveSkillWithFallback("READING", "Đọc hiểu", "📖");
        }

        public SkillMetricDto getListeningSkill() {
            return resolveSkillWithFallback("LISTENING", "Nghe hiểu", "🎧");
        }

        public List<SkillMetricDto> getAllGranularSkills() {
            List<SkillMetricDto> list = new ArrayList<>();
            list.addAll(getLanguageKnowledgeSkills());
            list.addAll(getApplicationSkills());
            return list;
        }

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
    public static class LessonProgressMapDto {
        @Builder.Default
        private int version = 1;

        private Integer legacyInferredCount;

        @Builder.Default
        private Map<String, LessonProgressItemDto> lessons = new LinkedHashMap<>();

        public LessonProgressItemDto getLessonProgress(Long lessonId) {
            if (lessonId == null || lessons == null) return null;
            return lessons.get(String.valueOf(lessonId));
        }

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
        private String thresholdTier;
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
