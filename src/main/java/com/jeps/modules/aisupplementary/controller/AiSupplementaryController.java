package com.jeps.modules.aisupplementary.controller;

import static com.jeps.modules.exam.service.AssessmentScoringService.STRONG_THRESHOLD;
import static com.jeps.modules.exam.service.AssessmentScoringService.WEAK_THRESHOLD;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.common.util.QuestionOptionsCodec;
import com.jeps.modules.aisupplementary.dto.AiSupplementaryDtos.AiSupplementaryPageResponse;
import com.jeps.modules.aisupplementary.service.AiSupplementaryService;
import com.jeps.modules.aisupplementary.service.impl.WeeklyAiSupplementaryService;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.CourseRegistration;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.course.repository.CourseRepository;
import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.course.service.CourseRegistrationService;
import com.jeps.modules.exam.dto.AiParaphraseDtos;
import com.jeps.modules.exam.dto.ExamHistoryDto;
import com.jeps.modules.exam.dto.ExamResultResponse;
import com.jeps.modules.exam.service.AiQuestionGeneratorClient;
import com.jeps.modules.exam.service.ExamService;
import com.jeps.modules.question.entity.Question;
import com.jeps.modules.question.repository.QuestionRepository;
import com.jeps.modules.quiz.entity.Quiz;
import com.jeps.modules.quiz.entity.QuizQuestion;
import com.jeps.modules.quiz.repository.QuizQuestionLinkRepository;
import com.jeps.modules.quiz.repository.QuizRepository;
import com.jeps.modules.quiz.repository.QuizResultRepository;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.time.ZonedDateTime;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

@Slf4j
@Controller
@RequestMapping({ "/ai-supplementary", "/ai-supplementary/" })
@RequiredArgsConstructor
public class AiSupplementaryController {

    private final AiSupplementaryService aiSupplementaryService;

    @Autowired(required = false)
    private AiQuestionGeneratorClient aiQuestionGeneratorClient;

    @Autowired(required = false)
    private UserRepository userRepository;

    @Autowired(required = false)
    private QuizResultRepository quizResultRepository;

    @Autowired(required = false)
    private QuestionRepository questionRepository;

    @Autowired(required = false)
    private QuizRepository quizRepository;

    @Autowired(required = false)
    private QuizQuestionLinkRepository quizQuestionLinkRepository;

    @Autowired(required = false)
    private CourseRepository courseRepository;

    @Autowired(required = false)
    private LessonRepository lessonRepository;

    @Autowired(required = false)
    private CourseRegistrationService courseRegistrationService;

    @Autowired(required = false)
    private WeeklyAiSupplementaryService weeklyAiSupplementaryService;

    @Autowired(required = false)
    private ExamService examService;

    private final ExecutorService prewarmExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "ai-quiz-prewarm");
        t.setDaemon(true);
        return t;
    });

    private record PrewarmedQuizEntry(Map<String, Object> payload, long createdAtMs) {
    }

    private final ConcurrentHashMap<String, PrewarmedQuizEntry> prewarmedQuizCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, CompletableFuture<Map<String, Object>>> inFlightPrewarm = new ConcurrentHashMap<>();
    private static final long PREWARM_TTL_MS = 2 * 60 * 60 * 1000L;

    @GetMapping({ "", "/" })
    public String viewAiSupplementary(
            Principal principal,
            @RequestParam(value = "courseId", required = false) Long courseId,
            Model model) {
        if (principal == null) {
            return "redirect:/auth/login";
        }
        String username = principal.getName();
        log.info("Learner '{}' accessing AI supplementary package (courseId={})", username, courseId);

        AiSupplementaryPageResponse response = aiSupplementaryService.getAiSupplementaryOverview(username, courseId);
        model.addAttribute("path", response);
        model.addAttribute("hasPath", response.isHasPath());
        if (!response.isHasPath()) {
            model.addAttribute("emptyMessage", response.getEmptyStateMessage());
        }
        return "pages/ai-supplementary/view";
    }

    @PostMapping({ "/ai-advise", "/ai-advise/" })
    @ResponseBody
    public Map<String, Object> adviseSupplementaryWithAi(
            Principal principal,
            HttpSession session,
            @RequestBody(required = false) Map<String, Object> req) {
        if (principal == null) {
            return Map.of("ok", false, "message", "Vui lòng đăng nhập để sử dụng cố vấn AI.");
        }
        if (aiQuestionGeneratorClient == null) {
            return Map.of("ok", false, "message", "Dịch vụ AI chưa được cấu hình.");
        }

        Long courseId = parseLongParam(req != null ? req.get("courseId") : null);
        if (weeklyAiSupplementaryService != null) {
            try {
                Map<String, Object> advice = new LinkedHashMap<>(
                        weeklyAiSupplementaryService.buildAiAdviceForUser(principal.getName(), courseId));
                if (Boolean.TRUE.equals(advice.get("ok")) && session != null) {
                    String planToken = UUID.randomUUID().toString();
                    advice.put("planToken", planToken);
                    session.setAttribute("AI_ADV_PLAN_" + principal.getName() + "_" + planToken,
                            new LinkedHashMap<>(advice));
                }
                return advice;
            } catch (Exception ex) {
                log.error("Failed to build supplementary plan for user={}, courseId={}", principal.getName(), courseId, ex);
                return Map.of("ok", false, "message", "Không thể tạo gói ôn bổ trợ lúc này: " + ex.getMessage());
            }
        }
        return Map.of("ok", false, "message", "Dịch vụ AI bổ trợ chưa sẵn sàng.");
    }

    @PostMapping({ "/ai-roadmap", "/ai-roadmap/" })
    @ResponseBody
    public Map<String, Object> generateAiRoadmap(
            Principal principal,
            HttpSession session,
            @RequestBody(required = false) Map<String, Object> req) {
        if (principal == null) {
            return Map.of("ok", false, "message", "Vui lòng đăng nhập để xem lộ trình tổng thể.");
        }
        if (courseRepository == null) {
            return Map.of("ok", false, "message", "Hệ thống khóa học chưa sẵn sàng.");
        }

        Long courseId = parseLongParam(req != null ? req.get("courseId") : null);
        String requestedTarget = (req != null && req.get("targetLevel") != null && !String.valueOf(req.get("targetLevel")).isBlank())
                ? String.valueOf(req.get("targetLevel")).trim().toUpperCase()
                : null;

        User currentUser = null;
        Set<Long> enrolledCourseIds = new HashSet<>();
        Set<Long> completedCourseIds = new HashSet<>();
        if (userRepository != null) {
            currentUser = userRepository.findByUsername(principal.getName())
                    .or(() -> userRepository.findByEmailIgnoreCase(principal.getName()))
                    .orElse(null);
            if (currentUser != null && courseRegistrationService != null) {
                courseRegistrationService.getUserRegistrations(currentUser.getId())
                        .forEach(r -> {
                            if (r.getCourse() != null && r.getCourse().getId() != null) {
                                Long cid = r.getCourse().getId();
                                enrolledCourseIds.add(cid);
                                if (CourseRegistration.STATUS_COMPLETED.equalsIgnoreCase(r.getStatus())
                                        || (r.getProgressPercent() != null && r.getProgressPercent() >= 100)) {
                                    completedCourseIds.add(cid);
                                }
                            }
                        });
            }
        }

        ExamResultResponse placementResult = null;
        if (currentUser != null && examService != null) {
            try {
                Long placementId = ExamHistoryDto.latestPlacementResultId(examService.getLearnerExamHistory(currentUser.getId()));
                if (placementId != null) {
                    placementResult = examService.getHistoricalResult(placementId, currentUser.getId());
                }
            } catch (Exception ex) {
                log.warn("Could not load assessment for AI roadmap user={}: {}", principal.getName(), ex.getMessage());
            }
        }

        AiSupplementaryPageResponse overview = aiSupplementaryService.getAiSupplementaryOverview(principal.getName(), courseId);
        boolean hasCourseStudyData = overview != null && overview.isHasPath()
                && overview.getSkillProfile() != null
                && overview.getSkillProfile().isAssessmentTaken();

        if (placementResult == null && !hasCourseStudyData) {
            Map<String, Object> err = new LinkedHashMap<>();
            err.put("ok", false);
            err.put("requirePlacement", true);
            err.put("redirectUrl", "/exams/placement");
            err.put("message", "Bạn chưa có kết quả bài kiểm tra đầu vào hoặc dữ liệu học tập trong khóa. Vui lòng làm bài đánh giá đầu vào trước để AI phân tích và tạo Roadmap.");
            return err;
        }

        List<String> jlptOrder = List.of("N5", "N4", "N3", "N2", "N1");

        String rawCurrent = (currentUser != null && currentUser.getCurrentJlptLevel() != null && !currentUser.getCurrentJlptLevel().isBlank())
                ? currentUser.getCurrentJlptLevel().trim().toUpperCase()
                : ((overview != null && overview.getCurrentLevel() != null) ? overview.getCurrentLevel().trim().toUpperCase() : "N5");
        String currentLevel = jlptOrder.contains(rawCurrent) ? rawCurrent : "N5";

        String targetLevel = requestedTarget != null
                ? requestedTarget
                : ((currentUser != null && currentUser.getTargetJlptLevel() != null && !currentUser.getTargetJlptLevel().isBlank())
                        ? currentUser.getTargetJlptLevel().trim().toUpperCase()
                        : ((overview != null && overview.getTargetLevel() != null && !overview.getTargetLevel().isBlank())
                                ? overview.getTargetLevel().trim().toUpperCase()
                                : "N3"));
        if (!jlptOrder.contains(targetLevel)) targetLevel = "N3";

        double dailyHours = 1.5;

        LinkedHashSet<String> weakSkillSet = new LinkedHashSet<>();
        if (placementResult == null && overview != null && overview.getSkillProfile() != null
                && overview.getSkillProfile().getWeakSkills() != null) {
            weakSkillSet.addAll(overview.getSkillProfile().getWeakSkills());
        }

        String placementLevel = null;
        Double placementScorePct = null;
        String strongestSkill = null;
        String placementSummary;
        double pacingMultiplier = 1.0;
        List<Map<String, Object>> skillDiagnosis = new ArrayList<>();
        List<String> wrongQuestions = new ArrayList<>();

        if (placementResult != null) {
            if (placementResult.getQuestions() != null) {
                for (var q : placementResult.getQuestions()) {
                    if (q != null && Boolean.FALSE.equals(q.getIsUserCorrect())
                            && q.getContent() != null && !q.getContent().isBlank()) {
                        String label = (q.getSkillGroupLabel() != null && !q.getSkillGroupLabel().isBlank())
                                ? q.getSkillGroupLabel().trim()
                                : (q.getCategory() != null ? q.getCategory().trim() : "JLPT");
                        String snippet = q.getContent().trim();
                        if (snippet.length() > 140) snippet = snippet.substring(0, 140) + "...";
                        wrongQuestions.add("[" + label + "] " + snippet);
                        if (wrongQuestions.size() >= 10) break;
                    }
                }
            }
            String testedLvl = placementResult.getJlptLevel() != null
                    ? placementResult.getJlptLevel().trim().toUpperCase()
                    : currentLevel;
            if (!jlptOrder.contains(testedLvl)) testedLvl = currentLevel;
            placementLevel = testedLvl;
            placementScorePct = placementResult.getPercentage() != null
                    ? placementResult.getPercentage().doubleValue()
                    : 0.0;
            strongestSkill = placementResult.getStrongestSkill();
            weakSkillSet.addAll(placementResult.weakSkillNames());
            var breakdown = (placementResult.getCanonicalSkills() != null && !placementResult.getCanonicalSkills().isEmpty())
                    ? placementResult.getCanonicalSkills()
                    : placementResult.getSkillBreakdown();
            if (breakdown != null) {
                for (var sk : breakdown) {
                    if (sk != null && sk.getTotalQuestions() > 0 && sk.getPercentage() != null) {
                        double spct = sk.getPercentage().doubleValue();
                        String sName = sk.getSkillName() != null && !sk.getSkillName().isBlank()
                                ? sk.getSkillName().trim()
                                : (sk.getSkillGroup() != null ? sk.getSkillGroup().trim() : "");
                        if (!sName.isBlank()) {
                            String tier = spct < WEAK_THRESHOLD ? "WEAK" : (spct < STRONG_THRESHOLD ? "MEDIUM" : "STRONG");
                            Map<String, Object> sd = new LinkedHashMap<>();
                            sd.put("skillName", sName);
                            sd.put("percentage", sk.getPercentage());
                            sd.put("tier", tier);
                            skillDiagnosis.add(sd);
                            if (spct < WEAK_THRESHOLD) weakSkillSet.add(sName);
                        }
                    }
                }
            }
            int testedIdx = jlptOrder.indexOf(testedLvl);
            if (placementScorePct >= 80.0) {
                currentLevel = jlptOrder.get(Math.min(jlptOrder.size() - 1, testedIdx + 1));
                pacingMultiplier = 0.85;
            } else {
                currentLevel = testedLvl;
                pacingMultiplier = placementScorePct < 60.0 ? 1.25 : 1.0;
            }
            String weakText = weakSkillSet.isEmpty() ? "Tổng hợp" : String.join(", ", weakSkillSet);
            placementSummary = String.format(Locale.ROOT,
                    "Bài đầu vào %s đạt %.1f%% (%d/%d câu) · Kỹ năng yếu: %s%s",
                    placementLevel,
                    placementScorePct,
                    placementResult.getCorrectCount(),
                    placementResult.getTotalQuestions(),
                    weakText,
                    (strongestSkill != null && !strongestSkill.isBlank()) ? " · Thế mạnh: " + strongestSkill : "");
        } else {
            if (overview != null && overview.getSkillProfile() != null && overview.getSkillProfile().getSkills() != null) {
                overview.getSkillProfile().getSkills().forEach((k, metric) -> {
                    if (metric != null && metric.getAccuracyPercentage() != null) {
                        double spct = metric.getAccuracyPercentage().doubleValue();
                        String sName = metric.getSkillName() != null ? metric.getSkillName() : k;
                        Map<String, Object> sd = new LinkedHashMap<>();
                        sd.put("skillName", sName);
                        sd.put("percentage", Math.round(spct));
                        sd.put("tier", spct < WEAK_THRESHOLD ? "WEAK" : (spct < STRONG_THRESHOLD ? "MEDIUM" : "STRONG"));
                        skillDiagnosis.add(sd);
                        if (spct < WEAK_THRESHOLD) weakSkillSet.add(sName);
                    }
                });
            }
            String weakText = weakSkillSet.isEmpty() ? "Tổng hợp" : String.join(", ", weakSkillSet);
            placementSummary = "Nguồn: Dữ liệu học tập & Quiz trong khóa (trình độ " + currentLevel + ") · Kỹ năng cần ưu tiên: " + weakText;
        }

        List<String> weakSkills = new ArrayList<>(weakSkillSet);

        int startIdx = Math.max(0, jlptOrder.indexOf(currentLevel));
        int endIdx = jlptOrder.indexOf(targetLevel);
        if (endIdx < 0) endIdx = jlptOrder.indexOf("N3");
        String targetAdjustedNotice = null;
        if (startIdx > endIdx) {
            String originalTarget = targetLevel;
            targetLevel = currentLevel;
            endIdx = startIdx;
            targetAdjustedNotice = "Năng lực thực tế của bạn đã vượt mức mục tiêu " + originalTarget
                    + ". AI tự động nâng mục tiêu lộ trình lên " + targetLevel + " để phù hợp hơn.";
        }
        if (currentUser != null && userRepository != null && requestedTarget != null
                && !targetLevel.equalsIgnoreCase(currentUser.getTargetJlptLevel())) {
            currentUser.setTargetJlptLevel(targetLevel);
            userRepository.save(currentUser);
        }
        List<String> stageLevels = jlptOrder.subList(startIdx, endIdx + 1);

        List<Course> publishedCourses = courseRepository.findAll().stream()
                .filter(c -> c != null && "PUBLISHED".equalsIgnoreCase(c.getStatus()))
                .toList();

        Map<String, List<Course>> coursesByLevel = new LinkedHashMap<>();
        Set<Long> matchedIds = new LinkedHashSet<>();
        for (String lvl : stageLevels) {
            List<Course> matched = publishedCourses.stream()
                    .filter(c -> {
                        String cl = c.getLevel() != null ? c.getLevel().trim().toUpperCase() : "";
                        String titleUp = c.getTitle() != null ? c.getTitle().toUpperCase() : "";
                        return lvl.equals(cl) || titleUp.contains(lvl);
                    })
                    .toList();

            coursesByLevel.put(lvl, matched);
            matched.forEach(c -> matchedIds.add(c.getId()));
        }
        Map<Long, List<Lesson>> lessonsByCourse = lessonRepository == null || matchedIds.isEmpty()
                ? Map.of() : lessonRepository.findWithCourseByCourseIds(matchedIds).stream()
                        .collect(Collectors.groupingBy(l -> l.getCourse().getId()));

        List<Map<String, Object>> candidateStages = new ArrayList<>();
        for (String lvl : stageLevels) {
            for (var c : coursesByLevel.get(lvl)) {
                int lessonCount = 0;
                int totalMinutes = 0;
                List<Map<String, Object>> lessonTitlesForAi = new ArrayList<>();
                if (lessonRepository != null) {
                    var lessons = lessonsByCourse.getOrDefault(c.getId(), List.of());
                    lessonCount = lessons != null ? lessons.size() : 0;
                    if (lessons != null) {
                        for (var l : lessons) {
                            totalMinutes += (l.getDurationMinutes() != null && l.getDurationMinutes() > 0)
                                    ? l.getDurationMinutes() : 45;
                            if (lessonTitlesForAi.size() < 12 && l.getId() != null && l.getTitle() != null && !l.getTitle().isBlank()) {
                                Map<String, Object> lt = new LinkedHashMap<>();
                                lt.put("id", l.getId());
                                lt.put("title", l.getTitle());
                                lessonTitlesForAi.add(lt);
                            }
                        }
                    }
                }
                boolean isCompletedCourse = completedCourseIds.contains(c.getId());
                if (totalMinutes <= 0) totalMinutes = Math.max(1, lessonCount) * 45;
                int estWeeks = isCompletedCourse
                        ? 0
                        : Math.max(1, (int) Math.ceil((totalMinutes * pacingMultiplier) / Math.max(1.0, dailyHours * 60.0 * 5.0)));

                Map<String, Object> st = new LinkedHashMap<>();
                st.put("course_id", c.getId());
                st.put("courseId", c.getId());
                st.put("code", c.getCode());
                st.put("title", c.getTitle());
                st.put("level", lvl);
                st.put("description", c.getDescription() != null ? c.getDescription() : "");
                st.put("covered_skills", c.getCoveredSkills() != null ? c.getCoveredSkills() : "");
                st.put("thumbnailUrl", c.getThumbnailUrl());
                st.put("durationHours", c.getDurationHours() != null && c.getDurationHours() > 0
                        ? c.getDurationHours()
                        : Math.max(1, Math.round(totalMinutes / 60.0)));
                st.put("coveredSkills", c.getCoveredSkills());
                st.put("lesson_count", lessonCount);
                st.put("lessonCount", lessonCount);
                st.put("estimated_weeks", estWeeks);
                st.put("estimatedWeeks", estWeeks);
                st.put("enrolled", enrolledCourseIds.contains(c.getId()));
                st.put("completed", isCompletedCourse);
                st.put("price", c.getPrice());
                st.put("discountPrice", c.getDiscountPrice());
                st.put("lesson_titles", lessonTitlesForAi);
                candidateStages.add(st);
            }
        }

        List<Map<String, Object>> stages = new ArrayList<>();
        List<Map<String, Object>> alternativeCourses = new ArrayList<>();
        Set<Long> selectedCourseIds = new HashSet<>();
        String roadmapSummary = "Lộ trình đề xuất từ " + currentLevel + " đến " + targetLevel + ".";
        String aiMilestoneGoal = "";

        if (aiQuestionGeneratorClient != null && !candidateStages.isEmpty()) {
            var aiRes = aiQuestionGeneratorClient.generateRoadmap(
                    currentLevel, targetLevel, dailyHours, weakSkills, wrongQuestions,
                    placementLevel, placementScorePct, strongestSkill, placementSummary, candidateStages);
            if (aiRes.aiReachable() && aiRes.stageExplanations() != null && !aiRes.stageExplanations().isEmpty()) {
                if (aiRes.roadmapSummary() != null && !aiRes.roadmapSummary().isBlank()) {
                    roadmapSummary = aiRes.roadmapSummary();
                }
                if (aiRes.aiMilestoneGoal() != null && !aiRes.aiMilestoneGoal().isBlank()) {
                    aiMilestoneGoal = aiRes.aiMilestoneGoal();
                }
                Map<Long, Map<String, Object>> byCourseId = new LinkedHashMap<>();
                for (var st : candidateStages) {
                    byCourseId.putIfAbsent(((Number) st.get("courseId")).longValue(), st);
                }
                int stageNo = 1;
                for (var exp : aiRes.stageExplanations()) {
                    if (exp.courseId() == null || !selectedCourseIds.add(exp.courseId())) continue;
                    var st = byCourseId.get(exp.courseId());
                    if (st == null) continue;
                    int curNo = stageNo++;
                    String lvl = String.valueOf(st.get("level"));
                    st.put("stageNo", curNo);
                    st.put("tag", Boolean.TRUE.equals(st.get("completed"))
                            ? "Chặng " + curNo + " · Đã hoàn thành"
                            : (curNo == 1
                                    ? "Chặng 1 · Xuất phát tối ưu"
                                    : (lvl.equals(targetLevel) ? "Chặng " + curNo + " · Mục tiêu " + lvl : "Chặng " + curNo + " · Nâng cấp " + lvl)));
                    st.put("reason", (exp.reason() != null && !exp.reason().isBlank())
                            ? exp.reason()
                            : "Khóa học trọng tâm giúp hoàn thiện năng lực " + lvl + ".");
                    if (exp.focusTip() != null && !exp.focusTip().isBlank()) {
                        st.put("focusTip", exp.focusTip());
                    }
                    st.put("matchScore", exp.matchScore() != null ? exp.matchScore() : 86);
                    if (exp.focusLessons() != null && !exp.focusLessons().isEmpty()) {
                        List<Map<String, Object>> flList = new ArrayList<>();
                        for (var fl : exp.focusLessons()) {
                            Map<String, Object> m = new LinkedHashMap<>();
                            m.put("id", fl.id());
                            m.put("title", fl.title());
                            m.put("semanticScore", fl.semanticScore());
                            flList.add(m);
                        }
                        st.put("focusLessons", flList);
                    }
                    stages.add(st);
                }
                if (aiRes.alternativeCourses() != null) {
                    Set<Long> addedAlt = new HashSet<>();
                    for (var alt : aiRes.alternativeCourses()) {
                        if (alt.courseId() == null || selectedCourseIds.contains(alt.courseId()) || !addedAlt.add(alt.courseId())) {
                            continue;
                        }
                        var base = byCourseId.get(alt.courseId());
                        if (base == null) continue;
                        Map<String, Object> altMap = new LinkedHashMap<>(base);
                        altMap.put("tag", "Lựa chọn bổ sung · " + base.get("level"));
                        altMap.put("matchScore", alt.matchScore() != null ? alt.matchScore() : 82);
                        altMap.put("reason", (alt.reason() != null && !alt.reason().isBlank())
                                ? alt.reason()
                                : "Khóa học thay thế/bổ sung giúp củng cố thêm năng lực " + base.get("level") + ".");
                        altMap.remove("lesson_titles");
                        altMap.remove("description");
                        altMap.remove("covered_skills");
                        alternativeCourses.add(altMap);
                    }
                }
            }
        }

        if (stages.isEmpty() && !candidateStages.isEmpty()) {
            Set<String> seenLvl = new HashSet<>();
            int stageNo = 1;
            for (var st : candidateStages) {
                Long cid = ((Number) st.get("courseId")).longValue();
                String lvl = String.valueOf(st.get("level"));
                if (seenLvl.add(lvl) && selectedCourseIds.add(cid)) {
                    int curNo = stageNo++;
                    st.put("stageNo", curNo);
                    st.put("tag", curNo == 1
                            ? "Chặng 1 · Xuất phát tối ưu"
                            : (lvl.equals(targetLevel) ? "Chặng " + curNo + " · Mục tiêu " + lvl : "Chặng " + curNo + " · Nâng cấp " + lvl));
                    st.put("reason", "Khóa học trọng tâm giúp hoàn thiện năng lực " + lvl + ".");
                    stages.add(st);
                }
            }
        }

        int totalLessonsAll = 0;
        int totalWeeksAll = 0;
        for (var st : stages) {
            if (!Boolean.TRUE.equals(st.get("completed"))) {
                totalLessonsAll += ((Number) st.get("lessonCount")).intValue();
                totalWeeksAll += ((Number) st.get("estimatedWeeks")).intValue();
            }
            st.remove("lesson_titles");
            st.remove("description");
            st.remove("covered_skills");
        }
        if (aiMilestoneGoal.isBlank()) {
            aiMilestoneGoal = "Hoàn thành " + stages.size() + " chặng (" + totalLessonsAll + " bài học còn lại) trong khoảng "
                    + totalWeeksAll + " tuần để đạt chuẩn JLPT " + targetLevel + ".";
        }

        Map<String, Object> roadmapPayload = new LinkedHashMap<>();
        roadmapPayload.put("ok", true);
        roadmapPayload.put("currentLevel", currentLevel);
        roadmapPayload.put("targetLevel", targetLevel);
        roadmapPayload.put("targetAdjustedNotice", targetAdjustedNotice);
        roadmapPayload.put("dailyHours", dailyHours);
        roadmapPayload.put("totalLessons", totalLessonsAll);
        roadmapPayload.put("totalWeeks", totalWeeksAll);
        roadmapPayload.put("placementResultId", placementResult != null ? placementResult.getResultId() : null);
        roadmapPayload.put("placementSummary", placementSummary);
        roadmapPayload.put("placementLevel", placementLevel);
        roadmapPayload.put("placementScorePct", placementScorePct);
        roadmapPayload.put("strongestSkill", strongestSkill);
        roadmapPayload.put("weakSkills", weakSkills);
        roadmapPayload.put("skillDiagnosis", skillDiagnosis);
        roadmapPayload.put("aiMilestoneGoal", aiMilestoneGoal);
        roadmapPayload.put("roadmapSummary", roadmapSummary);
        roadmapPayload.put("stages", stages);
        roadmapPayload.put("alternativeCourses", alternativeCourses);

        if (userRepository != null && currentUser != null) {
            try {
                String json = new ObjectMapper().writeValueAsString(roadmapPayload);
                currentUser.setAiRoadmapJson(json);
                currentUser = userRepository.save(currentUser);
                if (session != null) {
                    session.setAttribute("CACHED_RESOLVED_USER", currentUser);
                }
            } catch (Exception ex) {
                log.warn("Could not persist ai_roadmap_json for user={}: {}", principal.getName(), ex.getMessage());
            }
        }

        return roadmapPayload;
    }

    @PostMapping({ "/ai-advise/accept", "/ai-advise/accept/" })
    @ResponseBody
    public Map<String, Object> acceptAiSupplementaryPlan(
            Principal principal,
            HttpSession session,
            @RequestBody Map<String, Object> req) {
        if (principal == null) {
            return Map.of("ok", false, "message", "Vui lòng đăng nhập để lưu gói ôn bổ trợ.");
        }
        Long courseId = parseLongParam(req != null ? req.get("courseId") : null);

        Object planObj = null;
        if (session != null && req != null && req.get("planToken") != null && !String.valueOf(req.get("planToken")).isBlank()) {
            String key = "AI_ADV_PLAN_" + principal.getName() + "_" + String.valueOf(req.get("planToken")).trim();
            Object cached = session.getAttribute(key);
            if (cached != null) {
                planObj = cached;
                session.removeAttribute(key);
            }
        }
        if (planObj == null && req != null) {
            planObj = req.get("plan");
        }
        if (planObj == null) {
            return Map.of("ok", false, "message", "Không có dữ liệu gói ôn bổ trợ để lưu.");
        }
        try {
            String planJson = validateAndSerializeSupplementaryPlan(planObj, courseId);
            String weekEndFormatted = aiSupplementaryService.saveAcceptedAiPlan(principal.getName(), courseId, planJson);
            var history = aiSupplementaryService.getRecommendationHistory(principal.getName(), courseId);
            Map<String, Object> body = new HashMap<>();
            body.put("ok", true);
            body.put("weekEndFormatted", weekEndFormatted);
            body.put("history", history);
            return body;
        } catch (IllegalArgumentException ex) {
            return Map.of("ok", false, "message", ex.getMessage());
        } catch (Exception ex) {
            log.error("Failed to save accepted AI plan for user={}", principal.getName(), ex);
            return Map.of("ok", false, "message", "Không thể lưu gói ôn bổ trợ: " + ex.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    private String validateAndSerializeSupplementaryPlan(Object planObj, Long courseId) throws Exception {
        if (!(planObj instanceof Map<?, ?> rawMap)) {
            throw new IllegalArgumentException("Định dạng gói ôn bổ trợ không hợp lệ.");
        }
        Object summaryObj = rawMap.get("summary");
        String summary = summaryObj != null ? String.valueOf(summaryObj).trim() : "";
        if (summary.isBlank() || summary.length() > 2000) {
            throw new IllegalArgumentException("Tóm tắt gói ôn không hợp lệ.");
        }

        if (rawMap.get("weeklyPlan") instanceof List<?> wpList) {
            if (wpList.size() > 7) {
                throw new IllegalArgumentException("Kế hoạch tuần vượt quá 7 ngày.");
            }
            for (Object item : wpList) {
                if (item instanceof Map<?, ?> pm && pm.get("durationMinutes") instanceof Number n) {
                    int mins = n.intValue();
                    if (mins < 5 || mins > 120) {
                        throw new IllegalArgumentException("Thời lượng ôn tập mỗi ngày không hợp lệ (5–120 phút).");
                    }
                }
            }
        }

        if (rawMap.get("recommendedLessons") instanceof List<?> recList) {
            if (recList.size() > 10) {
                throw new IllegalArgumentException("Số lượng bài học gợi ý vượt quá giới hạn.");
            }
            if (courseId != null && lessonRepository != null && !recList.isEmpty()) {
                Set<Long> validLessonIds = lessonRepository.findByCourseIdOrderByOrderIndexAsc(courseId)
                        .stream()
                        .map(Lesson::getId)
                        .collect(Collectors.toSet());
                for (Object item : recList) {
                    if (item instanceof Map<?, ?> lm && lm.get("id") != null) {
                        Long lid = Long.valueOf(String.valueOf(lm.get("id")));
                        if (!validLessonIds.contains(lid)) {
                            throw new IllegalArgumentException("Bài học gợi ý #" + lid + " không thuộc khóa học này.");
                        }
                    }
                }
            }
        }

        String planJson = new ObjectMapper().writeValueAsString(rawMap);
        if (planJson.length() > 32_768) {
            throw new IllegalArgumentException("Kích thước gói ôn bổ trợ vượt quá giới hạn cho phép.");
        }
        return planJson;
    }

    @PostMapping({ "/ai-supplementary-quiz", "/ai-supplementary-quiz/" })
    @ResponseBody
    public Map<String, Object> generateAiSupplementaryQuiz(
            Principal principal,
            @RequestBody(required = false) Map<String, Object> req) {
        if (principal == null) {
            return Map.of("ok", false, "message", "Vui lòng đăng nhập để tạo Quiz bổ trợ.");
        }
        if (questionRepository == null || quizRepository == null || quizQuestionLinkRepository == null) {
            return Map.of("ok", false, "message", "Hệ thống Quiz chưa sẵn sàng.");
        }

        Long courseId = parseLongParam(req != null ? req.get("courseId") : null);
        String cacheKey = buildPrewarmKey(principal.getName(), courseId);
        PrewarmedQuizEntry cached = prewarmedQuizCache.remove(cacheKey);
        if (cached != null && (System.currentTimeMillis() - cached.createdAtMs()) < PREWARM_TTL_MS) {
            return cached.payload();
        }

        var inFlight = inFlightPrewarm.get(cacheKey);
        if (inFlight != null) {
            try {
                Map<String, Object> result = inFlight.get(90, TimeUnit.SECONDS);
                prewarmedQuizCache.remove(cacheKey);
                if (Boolean.TRUE.equals(result.get("ok"))) {
                    return result;
                }
            } catch (Exception ex) {
                log.warn("In-flight prewarm wait failed for {}: {}", cacheKey, ex.getMessage());
            }
        }

        return buildAndSaveAiSupplementaryQuiz(principal.getName(), courseId);
    }

    private String buildPrewarmKey(String username, Long courseId) {
        return username + ":" + (courseId != null ? courseId : "default");
    }

    private Map<String, Object> buildAndSaveAiSupplementaryQuiz(String username, Long courseId) {
        AiSupplementaryPageResponse overview = aiSupplementaryService.getAiSupplementaryOverview(username, courseId);
        if (overview == null || !overview.isHasPath() || overview.getCourseId() == null) {
            return Map.of("ok", false, "message", "Không tìm thấy khóa học để tạo Quiz bổ trợ.");
        }

        final int MIN_QUESTIONS = 15;
        final int MAX_QUESTIONS = 20;

        List<Long> wrongSeedIds = new ArrayList<>();
        Map<String, Integer> wrongBySkill = new LinkedHashMap<>();

        Long ownerUserId = null;
        if (userRepository != null) {
            ownerUserId = userRepository.findByUsername(username)
                    .or(() -> userRepository.findByEmailIgnoreCase(username))
                    .map(User::getId)
                    .orElse(null);
        }

        if (ownerUserId != null && quizResultRepository != null) {
            try {
                Long userId = ownerUserId;
                var rows = quizResultRepository.findWeeklyWrongQuizQuestions(
                        userId, overview.getCourseId(), ZonedDateTime.now().minusDays(7));
                for (Object[] row : rows) {
                    if (row == null || row.length < 1 || !(row[0] instanceof Number n)) continue;
                    long qId = n.longValue();
                    if (!wrongSeedIds.contains(qId)) wrongSeedIds.add(qId);
                    String skill = (row.length >= 5 && row[4] != null) ? String.valueOf(row[4]).trim() : "GENERAL";
                    wrongBySkill.merge(skill, 1, Integer::sum);
                }
                if (wrongSeedIds.isEmpty() && examService != null) {
                    var history = examService.getLearnerExamHistory(userId);
                    if (history != null) {
                        var latestPlacement = history.stream()
                                .filter(h -> "PLACEMENT_TEST".equalsIgnoreCase(h.getExamType())
                                        || (h.getExamTitle() != null && h.getExamTitle().toLowerCase().contains("placement")))
                                .findFirst()
                                .orElse(null);
                        if (latestPlacement != null && latestPlacement.getResultId() != null) {
                            var placementRes = examService.getHistoricalResult(latestPlacement.getResultId(), userId);
                            if (placementRes != null && placementRes.getQuestions() != null) {
                                for (var pq : placementRes.getQuestions()) {
                                    if (pq != null && pq.getId() != null
                                            && Boolean.FALSE.equals(pq.getIsUserCorrect())
                                            && !wrongSeedIds.contains(pq.getId())) {
                                        wrongSeedIds.add(pq.getId());
                                        String sk = pq.getCategory() != null ? pq.getCategory().trim() : "GENERAL";
                                        wrongBySkill.merge(sk, 1, Integer::sum);
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (Exception ignored) {
            }
        }

        boolean hasStudyOrAssessmentData = (overview.getCompletedLessons() != null && overview.getCompletedLessons() > 0)
                || (overview.getSkillProfile() != null && overview.getSkillProfile().isAssessmentTaken())
                || !wrongSeedIds.isEmpty();
        if (!hasStudyOrAssessmentData) {
            return Map.of(
                    "ok", false,
                    "requirePlacement", true,
                    "redirectUrl", "/exams/placement",
                    "message", "Bạn chưa có dữ liệu học tập hoặc bài kiểm tra đầu vào. Vui lòng làm bài đánh giá đầu vào trước.");
        }

        String weakestSkill = wrongBySkill.entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .map(Map.Entry::getKey)
                .orElse("");
        if (weakestSkill.isBlank() && overview.getSkillProfile() != null
                && overview.getSkillProfile().getWeakestSkillName() != null) {
            weakestSkill = overview.getSkillProfile().getWeakestSkillName();
        }

        String lvl = overview.getTargetLevel() != null ? overview.getTargetLevel() : "N4";
        Set<Long> attemptedIds = new HashSet<>(wrongSeedIds);
        if (ownerUserId != null && quizResultRepository != null) {
            try {
                var seen = quizResultRepository.findAttemptedQuestionIdsByUser(ownerUserId);
                if (seen != null) attemptedIds.addAll(seen);
            } catch (Exception ignored) {
            }
        }

        var bankQuestions = questionRepository.findAvailableForExam(0L, lvl, "");
        List<Question> unseenBankPool = new ArrayList<>();
        for (var bq : bankQuestions) {
            if (!"MULTI_CHOICE".equalsIgnoreCase(bq.getQuestionType())) continue;
            if (attemptedIds.contains(bq.getId())) continue;
            var opts = QuestionOptionsCodec.parse(bq.getId(), bq.getOptions(), bq.getAnswerKey());
            if (opts.size() >= 2) unseenBankPool.add(bq);
        }

        List<Long> finalQuestionIds = new ArrayList<>();
        List<Question> paraphraseSeeds = new ArrayList<>();
        int paraphrasedCount = 0;

        for (Long wrongId : wrongSeedIds) {
            if (finalQuestionIds.size() >= MAX_QUESTIONS) break;
            var wrongOpt = questionRepository.findById(wrongId);
            if (wrongOpt.isEmpty()) continue;
            var wrongQ = wrongOpt.get();
            String targetSkill = wrongQ.getSkillType() != null ? wrongQ.getSkillType().trim() : "";

            Question matchedBankQ = null;
            for (var candidate : unseenBankPool) {
                if (finalQuestionIds.contains(candidate.getId())) continue;
                String candSkill = candidate.getSkillType() != null ? candidate.getSkillType().trim() : "";
                if (!targetSkill.isEmpty() && targetSkill.equalsIgnoreCase(candSkill)) {
                    matchedBankQ = candidate;
                    break;
                }
            }

            if (matchedBankQ != null) {
                finalQuestionIds.add(matchedBankQ.getId());
            } else {
                var parsedOpts = QuestionOptionsCodec.parse(wrongQ.getId(), wrongQ.getOptions(), wrongQ.getAnswerKey());
                if (parsedOpts.size() >= 2) paraphraseSeeds.add(wrongQ);
            }
        }

        if (paraphraseSeeds.isEmpty() && finalQuestionIds.size() < MIN_QUESTIONS) {
            for (var candidate : unseenBankPool) {
                if (finalQuestionIds.size() >= MAX_QUESTIONS) break;
                if (!finalQuestionIds.contains(candidate.getId())) finalQuestionIds.add(candidate.getId());
            }
        }

        if (finalQuestionIds.isEmpty() && paraphraseSeeds.isEmpty()) {
            for (var bq : bankQuestions) {
                if ("MULTI_CHOICE".equalsIgnoreCase(bq.getQuestionType())) {
                    var parsedOpts = QuestionOptionsCodec.parse(bq.getId(), bq.getOptions(), bq.getAnswerKey());
                    if (parsedOpts.size() >= 2) {
                        paraphraseSeeds.add(bq);
                        if (paraphraseSeeds.size() >= 7) break;
                    }
                }
            }
        }

        if (finalQuestionIds.isEmpty() && paraphraseSeeds.isEmpty()) {
            return Map.of("ok", false, "message", "Chưa có câu hỏi trắc nghiệm phù hợp để tạo Quiz bổ trợ.");
        }

        int remainingSlots = Math.max(0, MAX_QUESTIONS - finalQuestionIds.size());
        if (!paraphraseSeeds.isEmpty() && remainingSlots > 0) {
            int variantsPerSeed = paraphraseSeeds.size() <= 7 ? 3 : 2;
            int maxSeedsForAi = Math.min(paraphraseSeeds.size(), (int) Math.ceil((double) remainingSlots / variantsPerSeed));
            List<Question> aiBatchSeeds = paraphraseSeeds.subList(0, maxSeedsForAi);

            Map<Long, AiParaphraseDtos.AiParaphraseResult> batchResults = (aiQuestionGeneratorClient != null && !aiBatchSeeds.isEmpty())
                    ? aiQuestionGeneratorClient.paraphraseQuestionBatch(aiBatchSeeds, variantsPerSeed, false, 1)
                    : Map.of();

            for (var source : aiBatchSeeds) {
                if (finalQuestionIds.size() >= MAX_QUESTIONS) break;
                var res = batchResults.get(source.getId());
                boolean addedFromAi = false;
                if (res != null && res.aiReachable() && res.acceptedVariants() != null && !res.acceptedVariants().isEmpty()) {
                    for (var v : res.acceptedVariants()) {
                        if (finalQuestionIds.size() >= MAX_QUESTIONS) break;
                        if (v.content() == null || v.content().isBlank() || v.options() == null || v.options().size() < 2) {
                            continue;
                        }
                        List<QuestionOptionsCodec.OptionInput> optInputs = new ArrayList<>();
                        String correctKey = null;
                        for (int oi = 0; oi < v.options().size(); oi++) {
                            String key = String.valueOf((char) ('A' + oi));
                            String text = v.options().get(oi);
                            optInputs.add(new QuestionOptionsCodec.OptionInput(key, text));
                            if (v.correctAnswer() != null && text != null && v.correctAnswer().trim().equalsIgnoreCase(text.trim())) {
                                correctKey = key;
                            }
                        }
                        if (correctKey == null) continue;
                        var newQ = Question.builder()
                                .content(v.content().trim())
                                .questionType("MULTI_CHOICE")
                                .jlptLevel(source.getJlptLevel() != null ? source.getJlptLevel() : lvl)
                                .skillType(source.getSkillType())
                                .category(source.getSkillType())
                                .explanation(v.explanation() != null && !v.explanation().isBlank() ? v.explanation().trim() : null)
                                .options(QuestionOptionsCodec.toOptionsJson(optInputs))
                                .answerKey(QuestionOptionsCodec.toAnswerKeyJson(List.of(correctKey)))
                                .status("AI_PRIVATE")
                                .build();
                        var savedQ = questionRepository.save(newQ);
                        finalQuestionIds.add(savedQ.getId());
                        paraphrasedCount++;
                        addedFromAi = true;
                    }
                }
                if (!addedFromAi && finalQuestionIds.size() < MAX_QUESTIONS) {
                    finalQuestionIds.add(source.getId());
                }
            }
        }

        if (finalQuestionIds.size() < MIN_QUESTIONS) {
            for (var candidate : unseenBankPool) {
                if (finalQuestionIds.size() >= MIN_QUESTIONS) break;
                if (!finalQuestionIds.contains(candidate.getId())) finalQuestionIds.add(candidate.getId());
            }
        }
        if (finalQuestionIds.size() < MIN_QUESTIONS) {
            for (Long qId : wrongSeedIds) {
                if (finalQuestionIds.size() >= MIN_QUESTIONS) break;
                if (!finalQuestionIds.contains(qId)) finalQuestionIds.add(qId);
            }
        }

        if (finalQuestionIds.isEmpty()) {
            return Map.of("ok", false, "message", "Không thể tạo bộ câu hỏi Quiz bổ trợ.");
        }

        String skillLabel = weakestSkill.isBlank() ? "Tổng hợp" : weakestSkill;
        var newQuiz = Quiz.builder()
                .quizTitle("Quiz Ôn Bổ Trợ AI (" + lvl + " · " + skillLabel + ")")
                .lessonId(null)
                .ownerUserId(ownerUserId)
                .passingScore(80)
                .status("AI_PRIVATE")
                .totalQuestions(finalQuestionIds.size())
                .build();
        var savedEx = quizRepository.save(newQuiz);

        int order = 1;
        List<QuizQuestion> links = new ArrayList<>();
        for (Long qId : finalQuestionIds) {
            links.add(QuizQuestion.builder()
                    .quizId(savedEx.getQuizId())
                    .questionId(qId)
                    .questionOrder(order++)
                    .build());
        }
        quizQuestionLinkRepository.saveAll(links);

        return Map.of(
                "ok", true,
                "exerciseId", savedEx.getQuizId(),
                "redirectUrl", "/quiz/do?quizId=" + savedEx.getQuizId(),
                "questionCount", finalQuestionIds.size(),
                "paraphrasedCount", paraphrasedCount,
                "weakestSkill", skillLabel);
    }

    private Long parseLongParam(Object val) {
        if (val == null) return null;
        String str = String.valueOf(val).trim();
        if (str.isBlank()) return null;
        try {
            return Long.valueOf(str);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }
}
