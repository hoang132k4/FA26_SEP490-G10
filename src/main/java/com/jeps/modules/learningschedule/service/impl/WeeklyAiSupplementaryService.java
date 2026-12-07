package com.jeps.modules.learningschedule.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.modules.exam.dto.ExamResultResponse;
import com.jeps.modules.exam.service.AiQuestionGeneratorClient;
import com.jeps.modules.exam.service.ExamService;
import com.jeps.modules.flashcard.repository.FlashcardRepository;
import com.jeps.modules.learningschedule.dto.LearningScheduleDtos.LearningScheduleResponse;
import com.jeps.modules.learningschedule.dto.LearningScheduleDtos.LearningScheduleTimelineItemDto;
import com.jeps.modules.learningschedule.entity.LearningRecommendation;
import com.jeps.modules.learningschedule.entity.LearningSchedule;
import com.jeps.modules.learningschedule.repository.LearningRecommendationRepository;
import com.jeps.modules.learningschedule.repository.LearningScheduleRepository;
import com.jeps.modules.learningschedule.service.LearningScheduleService;
import com.jeps.modules.quiz.repository.ExerciseResultRepository;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZonedDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Service tạo gói ôn bổ trợ AI theo dữ liệu học tập trong tuần của học viên
 * và tự động chạy định kỳ lúc 23:59 Thứ 7 hàng tuần để cập nhật bài tập bổ trợ tuần mới.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WeeklyAiSupplementaryService {

    private final LearningScheduleService learningScheduleService;
    private final LearningScheduleRepository learningScheduleRepository;
    private final UserRepository userRepository;
    private final ObjectMapper objectMapper;

    @Autowired(required = false)
    private AiQuestionGeneratorClient aiQuestionGeneratorClient;

    @Autowired(required = false)
    private ExerciseResultRepository exerciseResultRepository;

    @Autowired(required = false)
    private FlashcardRepository flashcardRepository;

    @Autowired(required = false)
    private LearningRecommendationRepository learningRecommendationRepository;

    @Autowired(required = false)
    private ExamService examService;

    /**
     * Tự động tổng hợp dữ liệu 7 ngày qua của từng học viên vào 23:59 Thứ 7 hàng tuần
     * để cập nhật sẵn gói ôn bổ trợ AI tuần mới mà học viên không cần bấm nút thủ công.
     */
    @Scheduled(cron = "0 59 23 * * SAT", zone = "Asia/Ho_Chi_Minh")
    public void autoRefreshWeeklySupplementaryPlans() {
        List<LearningSchedule> activePaths = learningScheduleRepository.findAll().stream()
                .filter(lp -> lp != null
                        && "ACTIVE".equalsIgnoreCase(lp.getPathStatus())
                        && lp.getUserId() != null
                        && lp.getCourseId() != null)
                .toList();

        if (activePaths.isEmpty() || aiQuestionGeneratorClient == null) {
            return;
        }

        int updatedCount = 0;
        LocalDate nextSaturday = LocalDate.now().plusDays(7);

        for (LearningSchedule lp : activePaths) {
            try {
                if (lp.getAiPlanWeekEnd() != null && lp.getAiPlanWeekEnd().isAfter(LocalDate.now())) {
                    continue;
                }
                Optional<User> userOpt = userRepository.findById(lp.getUserId());
                if (userOpt.isEmpty()) {
                    continue;
                }
                User user = userOpt.get();
                String loginKey = user.getUsername() != null && !user.getUsername().isBlank()
                        ? user.getUsername()
                        : user.getEmail();
                if (loginKey == null || loginKey.isBlank()) {
                    continue;
                }

                Map<String, Object> advice = buildAiAdviceForUser(loginKey, lp.getCourseId());
                if (!Boolean.TRUE.equals(advice.get("ok"))) {
                    continue;
                }

                String planJson = objectMapper.writeValueAsString(advice);

                // Đẩy gói ôn CŨ (nếu có) xuống lịch sử trước khi reset sang gói tuần mới
                if (learningRecommendationRepository != null
                        && lp.getAiSupplementaryPlan() != null && !lp.getAiSupplementaryPlan().isBlank()) {
                    try {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> oldParsed = objectMapper.readValue(lp.getAiSupplementaryPlan(), Map.class);
                        String oldSummary = oldParsed.get("summary") != null ? String.valueOf(oldParsed.get("summary")) : null;
                        String oldLessonsJson = oldParsed.get("recommendedLessons") != null
                                ? objectMapper.writeValueAsString(oldParsed.get("recommendedLessons"))
                                : "[]";
                        String oldWeakSkills = oldParsed.get("weakSkills") instanceof List<?> ws
                                ? ws.stream().map(String::valueOf).collect(Collectors.joining(", "))
                                : null;
                        learningRecommendationRepository.save(LearningRecommendation.builder()
                                .userId(user.getId())
                                .courseId(lp.getCourseId())
                                .weekEndDate(lp.getAiPlanWeekEnd() != null ? lp.getAiPlanWeekEnd() : LocalDate.now())
                                .weakSkills(oldWeakSkills)
                                .summary(oldSummary)
                                .recommendedLessons(oldLessonsJson)
                                .planPayload(lp.getAiSupplementaryPlan())
                                .status("COMPLETED_WEEK")
                                .createdAt(LocalDateTime.now())
                                .build());
                    } catch (Exception archiveEx) {
                        log.warn("Could not archive old weekly AI plan for lpId={}: {}", lp.getId(), archiveEx.getMessage());
                    }
                }

                // Re-fetch fresh entity right before saving to avoid overwriting concurrent schedule changes
                LearningSchedule freshLp = learningScheduleRepository.findById(lp.getId()).orElse(lp);
                freshLp.setAiSupplementaryPlan(planJson);
                freshLp.setAiPlanWeekEnd(nextSaturday);
                learningScheduleRepository.save(freshLp);
                updatedCount++;
            } catch (Exception ex) {
                log.warn("Auto Saturday 23:59 AI refresh failed for lpId={}, courseId={}: {}",
                        lp.getId(), lp.getCourseId(), ex.getMessage());
            }
        }

        log.info("WeeklyAiSupplementaryService: Auto-refreshed {} AI supplementary plans at Saturday 23:59.", updatedCount);
    }

    /**
     * Phân tích dữ liệu thực tế 7 ngày qua của học viên trong khóa học và gọi AI tạo gói ôn bổ trợ.
     */
    public Map<String, Object> buildAiAdviceForUser(String username, Long courseId) {
        if (aiQuestionGeneratorClient == null) {
            return Map.of("ok", false, "message", "Dịch vụ AI chưa được cấu hình.");
        }

        LearningScheduleResponse schedule = learningScheduleService.getLearningSchedule(username, courseId);
        if (schedule == null || !schedule.isHasPath()) {
            return Map.of("ok", false, "message", "Bạn chưa có lộ trình học để AI phân tích.");
        }

        Map<String, Double> skillScores = new LinkedHashMap<>();
        List<String> weakSkills = new ArrayList<>();
        List<String> strongSkills = new ArrayList<>();

        if (schedule.getSkillProfile() != null && schedule.getSkillProfile().getSkills() != null) {
            schedule.getSkillProfile().getSkills().forEach((k, metric) -> {
                if (metric != null && metric.getAccuracyPercentage() != null) {
                    skillScores.put(metric.getSkillName() != null ? metric.getSkillName() : k,
                            metric.getAccuracyPercentage().doubleValue());
                }
            });
            if (schedule.getSkillProfile().getWeakSkills() != null) {
                weakSkills.addAll(schedule.getSkillProfile().getWeakSkills());
            }
            if (schedule.getSkillProfile().getStrongSkills() != null) {
                strongSkills.addAll(schedule.getSkillProfile().getStrongSkills());
            }
        }

        List<Map<String, Object>> allCourseLessons = new ArrayList<>();
        List<Map<String, Object>> learnedCourseLessons = new ArrayList<>();
        Long firstLessonId = null;
        if (schedule.getItems() != null) {
            for (LearningScheduleTimelineItemDto item : schedule.getItems()) {
                if (item != null && !"EXAM".equalsIgnoreCase(item.getContentType())) {
                    if (firstLessonId == null) {
                        firstLessonId = item.getId();
                    }
                    Map<String, Object> cand = new LinkedHashMap<>();
                    cand.put("id", item.getId());
                    cand.put("content", item.getTitle() + " (" + (item.getSkillDisplayName() != null ? item.getSkillDisplayName() : "Chung") + ")");
                    if (allCourseLessons.size() < 40) {
                        allCourseLessons.add(cand);
                    }
                    if ("COMPLETED".equalsIgnoreCase(item.getStatus()) || "IN_PROGRESS".equalsIgnoreCase(item.getStatus())) {
                        learnedCourseLessons.add(cand);
                    }
                }
            }
        }

        List<Map<String, Object>> wrongQuestions = new ArrayList<>();
        List<String> wrongQuestionTexts = new ArrayList<>();
        Set<Long> wrongLessonIds = new HashSet<>();
        long unmasteredFlashcards = 0L;

        Long userId = null;
        if (userRepository != null) {
            userId = userRepository.findByUsername(username)
                    .or(() -> userRepository.findByEmailIgnoreCase(username))
                    .map(User::getId)
                    .orElse(null);
        }

        if (schedule.getCourseId() != null && flashcardRepository != null) {
            try {
                unmasteredFlashcards = flashcardRepository.countUnmasteredByCourseId(schedule.getCourseId(), userId);
            } catch (Exception ignored) {
            }
        }

        if (userId != null && exerciseResultRepository != null && schedule.getCourseId() != null) {
            try {
                var rows = exerciseResultRepository.findWeeklyWrongQuizQuestions(
                        userId, schedule.getCourseId(), ZonedDateTime.now().minusDays(7));
                Set<Long> seenQIds = new HashSet<>();
                for (Object[] row : rows) {
                    if (row == null || row.length < 5) continue;
                    Long qId = row[0] instanceof Number n ? n.longValue() : null;
                    if (qId == null || !seenQIds.add(qId)) continue;
                    String qContent = row[1] != null ? String.valueOf(row[1]) : "";
                    Long lessonId = row[2] instanceof Number n ? n.longValue() : null;
                    String lessonTitle = row[3] != null ? String.valueOf(row[3]) : "";
                    String skillType = row[4] != null ? String.valueOf(row[4]) : "";

                    Map<String, Object> wq = new LinkedHashMap<>();
                    wq.put("questionId", qId);
                    wq.put("content", qContent);
                    wq.put("lessonId", lessonId);
                    wq.put("lessonTitle", lessonTitle);
                    wq.put("skillType", skillType);
                    wrongQuestions.add(wq);
                    if (lessonId != null) wrongLessonIds.add(lessonId);
                    if (!qContent.isBlank()) {
                        wrongQuestionTexts.add(qContent);
                    }
                    if (wrongQuestions.size() >= 5) break;
                }
            } catch (Exception ignored) {
            }
        }

        // Xác định 3 trạng thái dữ liệu: ACTIVE_WEEK / PLACEMENT_COLD_START / NO_DATA
        boolean hasCourseStudyData = !wrongQuestions.isEmpty()
                || !learnedCourseLessons.isEmpty()
                || (schedule.getCompletedLessons() != null && schedule.getCompletedLessons() > 0);

        String studyMode = "ACTIVE_WEEK";
        String dataSourceLabel = "Nguồn phân tích: Dữ liệu Quiz & Flashcard tuần qua";
        List<Map<String, Object>> candidateLessons;

        if (!hasCourseStudyData) {
            ExamResultResponse placementResult = null;
            if (userId != null && examService != null) {
                try {
                    var history = examService.getLearnerExamHistory(userId);
                    if (history != null) {
                        var latestPlacement = history.stream()
                                .filter(h -> "PLACEMENT_TEST".equalsIgnoreCase(h.getExamType())
                                        || (h.getExamTitle() != null && h.getExamTitle().toLowerCase().contains("placement")))
                                .findFirst()
                                .orElse(null);
                        if (latestPlacement != null && latestPlacement.getResultId() != null) {
                            placementResult = examService.getHistoricalResult(latestPlacement.getResultId(), userId);
                        }
                    }
                } catch (Exception ignored) {
                }
            }

            if (placementResult == null) {
                // Trạng thái C: Tự đăng ký khóa, chưa thi đầu vào & chưa học bài nào -> KHÔNG để AI đoán mò
                Map<String, Object> noData = new LinkedHashMap<>();
                noData.put("ok", false);
                noData.put("studyMode", "NO_DATA");
                noData.put("firstLessonId", firstLessonId);
                noData.put("message", "Chưa có dữ liệu học tập hoặc bài đánh giá đầu vào để AI cá nhân hóa gói bổ trợ.");
                return noData;
            }

            // Trạng thái B: Khởi động dựa trên kết quả Bài đánh giá đầu vào (Placement Test)
            studyMode = "PLACEMENT_COLD_START";
            dataSourceLabel = "Nguồn phân tích: Bài đánh giá đầu vào (Chế độ Khởi động)";

            if (skillScores.isEmpty()) {
                var breakdown = (placementResult.getCanonicalSkills() != null && !placementResult.getCanonicalSkills().isEmpty())
                        ? placementResult.getCanonicalSkills()
                        : placementResult.getSkillBreakdown();
                if (breakdown != null) {
                    for (var sk : breakdown) {
                        if (sk != null && sk.getPercentage() != null) {
                            String sName = sk.getSkillName() != null && !sk.getSkillName().isBlank()
                                    ? sk.getSkillName().trim() : sk.getSkillGroup();
                            if (sName != null && !sName.isBlank()) {
                                double pct = sk.getPercentage().doubleValue();
                                skillScores.put(sName, pct);
                                if (pct < 60.0 && !weakSkills.contains(sName)) weakSkills.add(sName);
                                if (pct >= 80.0 && !strongSkills.contains(sName)) strongSkills.add(sName);
                            }
                        }
                    }
                }
            }
            if (placementResult.getWeakestSkill() != null && !placementResult.getWeakestSkill().isBlank()
                    && !weakSkills.contains(placementResult.getWeakestSkill().trim())) {
                weakSkills.add(placementResult.getWeakestSkill().trim());
            }
            if (placementResult.getQuestions() != null) {
                for (var q : placementResult.getQuestions()) {
                    if (q != null && Boolean.FALSE.equals(q.getIsUserCorrect())
                            && q.getContent() != null && !q.getContent().isBlank()) {
                        Map<String, Object> wq = new LinkedHashMap<>();
                        wq.put("questionId", q.getId());
                        wq.put("content", q.getContent().trim());
                        wq.put("lessonId", firstLessonId);
                        wq.put("lessonTitle", "Bài đánh giá đầu vào");
                        wq.put("skillType", q.getCategory() != null ? q.getCategory() : q.getSkillGroupLabel());
                        wq.put("fromPlacement", true);
                        wrongQuestions.add(wq);
                        wrongQuestionTexts.add(q.getContent().trim());
                        if (wrongQuestions.size() >= 5) break;
                    }
                }
            }
            // Chỉ chọn trong tối đa 5 bài mở đầu khóa (không nhảy cóc sang Bài 8/10)
            candidateLessons = new ArrayList<>(allCourseLessons.subList(0, Math.min(5, allCourseLessons.size())));
        } else {
            // Trạng thái A: Ưu tiên các bài đã học hoặc có câu Quiz làm sai
            candidateLessons = new ArrayList<>();
            Set<Object> addedIds = new HashSet<>();
            for (var c : learnedCourseLessons) {
                if (addedIds.add(c.get("id"))) candidateLessons.add(c);
            }
            for (var c : allCourseLessons) {
                if (wrongLessonIds.contains(c.get("id")) && addedIds.add(c.get("id"))) {
                    candidateLessons.add(c);
                }
            }
            if (candidateLessons.isEmpty()) {
                candidateLessons.addAll(allCourseLessons.subList(0, Math.min(5, allCourseLessons.size())));
            }
        }

        double dailyHours = schedule.getDailyHours() != null ? schedule.getDailyHours().doubleValue() : 1.0;
        String jlptLevel = schedule.getTargetLevel() != null ? schedule.getTargetLevel() : "N5";
        StringBuilder goalBuilder = new StringBuilder();
        if (schedule.getCourseTitle() != null) goalBuilder.append("Khóa: ").append(schedule.getCourseTitle()).append(". ");
        if (schedule.getStudyDaysText() != null) goalBuilder.append("Lịch học: ").append(schedule.getStudyDaysText()).append(". ");
        if (schedule.getTargetExamDateFormatted() != null) goalBuilder.append("Ngày thi mục tiêu: ").append(schedule.getTargetExamDateFormatted()).append(". ");
        if (schedule.getSkillProfile() != null && schedule.getSkillProfile().getWeeklyQuizSummary() != null) {
            goalBuilder.append(schedule.getSkillProfile().getWeeklyQuizSummary());
        }

        List<String> studyDays = schedule.getStudyDays() != null
                ? schedule.getStudyDays().stream()
                        .map(ScheduleDateSupport::parseSingleDayOfWeek)
                        .filter(Objects::nonNull)
                        .map(ScheduleDateSupport::formatDayOfWeekShort)
                        .toList()
                : List.of();

        var advice = aiQuestionGeneratorClient.adviseLearningPath(
                jlptLevel, dailyHours, studyDays, skillScores, weakSkills, strongSkills,
                candidateLessons, wrongQuestionTexts, unmasteredFlashcards, goalBuilder.toString().trim(), studyMode);

        if (!advice.aiReachable()) {
            return Map.of("ok", false, "message", advice.errorMessage());
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("studyMode", studyMode);
        out.put("dataSourceLabel", dataSourceLabel);
        out.put("firstLessonId", firstLessonId);
        out.put("summary", advice.summary() != null ? advice.summary() : "");
        out.put("actionSteps", advice.actionSteps());
        out.put("weeklyPlan", advice.weeklyPlan());
        out.put("recommendedLessons", advice.recommendedLessons());
        out.put("weakSkills", weakSkills);
        out.put("wrongQuestions", wrongQuestions);
        out.put("unmasteredFlashcards", unmasteredFlashcards);
        return out;
    }
}
