package com.jeps.modules.exam.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.io.Serializable;
import java.util.List;

/**
 * DTOs cho luồng sinh biến thể câu hỏi bằng Gemini AI & Semantic.
 */
public final class AiParaphraseDtos {

    private AiParaphraseDtos() {
    }

    public record GeneratedVariant(
            String content,
            List<String> options,
            @JsonProperty("correct_answer") String correctAnswer,
            String explanation,
            @JsonProperty("semantic_similarity") Double semanticSimilarity,
            @JsonProperty("reject_reason") String rejectReason
    ) implements Serializable {
    }

    public record ParaphraseServiceResponse(
            String original,
            @JsonProperty("accepted_variants") List<GeneratedVariant> acceptedVariants,
            @JsonProperty("rejected_variants") List<GeneratedVariant> rejectedVariants
    ) implements Serializable {
    }

    public record AiParaphraseResult(
            boolean aiReachable,
            String errorMessage,
            List<GeneratedVariant> acceptedVariants,
            List<GeneratedVariant> rejectedVariants
    ) implements Serializable {
    }

    public record AiParaphrasePreview(
            long examId,
            long sourceQuestionId,
            String sourceContent,
            String jlptLevel,
            String skillType,
            String targetSection,
            List<GeneratedVariant> acceptedVariants,
            List<GeneratedVariant> rejectedVariants
    ) implements Serializable {
    }

    public record ExplainAnswerServiceResponse(
            String explanation
    ) implements Serializable {
    }

    public record ExplainAnswerResult(
            boolean aiReachable,
            String explanation,
            String errorMessage
    ) implements Serializable {
    }

    public record RecommendedLessonItem(
            Long id,
            String content,
            @JsonProperty("semantic_score") Double semanticScore,
            String reason
    ) implements Serializable {
    }

    public record WeeklyPlanItem(
            String day,
            @JsonProperty("focus_skill") String focusSkill,
            @JsonProperty("duration_minutes") Integer durationMinutes,
            String task
    ) implements Serializable {
    }

    public record LearningAdviceServiceResponse(
            String summary,
            @JsonProperty("action_steps") List<String> actionSteps,
            @JsonProperty("weekly_plan") List<WeeklyPlanItem> weeklyPlan,
            @JsonProperty("recommended_lessons") List<RecommendedLessonItem> recommendedLessons
    ) implements Serializable {
    }

    public record LearningAdviceResult(
            boolean aiReachable,
            String summary,
            List<String> actionSteps,
            List<WeeklyPlanItem> weeklyPlan,
            List<RecommendedLessonItem> recommendedLessons,
            String errorMessage
    ) implements Serializable {
    }

    public record RoadmapFocusLesson(
            Long id,
            String title,
            @JsonProperty("semantic_score") Double semanticScore
    ) implements Serializable {
    }

    public record RoadmapStageExplanation(
            @JsonProperty("course_id") Long courseId,
            String reason,
            @JsonProperty("focus_tip") String focusTip,
            @JsonProperty("match_score") Integer matchScore,
            @JsonProperty("focus_lessons") List<RoadmapFocusLesson> focusLessons
    ) implements Serializable {
    }

    public record RoadmapServiceResponse(
            @JsonProperty("roadmap_summary") String roadmapSummary,
            @JsonProperty("ai_milestone_goal") String aiMilestoneGoal,
            @JsonProperty("stage_explanations") List<RoadmapStageExplanation> stageExplanations,
            @JsonProperty("alternative_courses") List<RoadmapStageExplanation> alternativeCourses
    ) implements Serializable {
    }

    public record RoadmapResult(
            boolean aiReachable,
            String roadmapSummary,
            String aiMilestoneGoal,
            List<RoadmapStageExplanation> stageExplanations,
            List<RoadmapStageExplanation> alternativeCourses,
            String errorMessage
    ) implements Serializable {
    }

    public record BatchParaphraseItem(
            long sourceQuestionId,
            String sourceContent,
            String section,
            String jlptLevel,
            String skillType,
            GeneratedVariant bestVariant,
            String errorReason
    ) implements Serializable {
    }

    public record AiParaphraseBatchPreview(
            long sourceExamId,
            String sourceExamTitle,
            String newExamTitle,
            boolean cloneToNewExam,
            List<BatchParaphraseItem> items
    ) implements Serializable {
    }
}
