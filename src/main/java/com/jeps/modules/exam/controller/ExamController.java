package com.jeps.modules.exam.controller;

import com.jeps.common.util.CurrentUserSession;
import com.jeps.common.util.HtmlSanitizer;
import com.jeps.modules.exam.dto.ExamCardDto;
import com.jeps.modules.exam.dto.ExamHistoryDto;
import com.jeps.modules.exam.dto.ExamResultResponse;
import com.jeps.modules.exam.dto.ExamTakeResponse;
import com.jeps.modules.exam.service.ExamService;
import com.jeps.modules.exam.service.CourseExamLink;
import com.jeps.modules.aisupplementary.service.LearnerVisibleLessons;
import com.jeps.modules.question.entity.Question;
import com.jeps.modules.user.repository.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import com.jeps.modules.exam.dto.ExamPrerequisiteResult;
import com.jeps.modules.exam.entity.Exam;
import com.jeps.modules.exam.repository.ExamRepository;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.util.List;
import java.util.Map;

@Slf4j
@Controller
@RequiredArgsConstructor
public class ExamController {

    private final ExamService examService;
    private final CurrentUserSession currentUserSession;
    private final UserRepository userRepository;
    private final com.jeps.modules.course.repository.CourseRepository courseRepository;
    private final com.jeps.modules.course.repository.CourseRegistrationRepository courseRegistrationRepository;
    private final com.jeps.modules.course.service.CourseRecommendationService courseRecommendationService;
    private final ExamRepository examRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jeps.modules.exam.service.AiQuestionGeneratorClient aiQuestionGeneratorClient;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jeps.modules.question.repository.QuestionRepository questionRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jeps.modules.course.repository.LessonRepository lessonRepository;

    private boolean isAuthenticated(HttpSession session, Principal principal) {
        return principal != null || (session != null && currentUserSession.isAuthenticated(session));
    }

    private Long getAuthenticatedUserId(HttpSession session, Principal principal) {
        if (principal != null) {
            String name = principal.getName();
            if (name != null && !name.isBlank()) {
                var userOpt = userRepository.findByEmailIgnoreCase(name.trim())
                        .or(() -> userRepository.findByUsername(name.trim()));
                if (userOpt.isPresent()) {
                    return userOpt.get().getId();
                }
            }
        }
        if (session != null) {
            Object learnerId = session.getAttribute("CURRENT_LEARNER_ID");
            if (learnerId instanceof Long l)
                return l;
            Object userId = session.getAttribute("userId");
            if (userId instanceof Long l)
                return l;
        }
        return null;
    }

    private static final List<String> MOCK_LEVELS = List.of("N5", "N4", "N3", "N2", "N1");

    @GetMapping({ "/exams/mock", "/exams/jlpt" })
    public String jlptMockListPage(@RequestParam(value = "level", required = false) String level,
            HttpSession session,
            Model model,
            Principal principal) {
        if (!isAuthenticated(session, principal)) {
            return "redirect:/auth/login?continue=/exams/mock";
        }

        model.addAttribute("levels", MOCK_LEVELS);
        model.addAttribute("activeLevel", level == null ? "" : level.trim().toUpperCase(java.util.Locale.ROOT));
        model.addAttribute("activeMenu", "exams");
        model.addAttribute("pageTitle", "Thi thử JLPT - Đánh giá năng lực - Kotoba JEPS");
        return "pages/exam/list";
    }

    /**
     * SCREEN 1A: Màn hình giới thiệu đánh giá đầu vào & khảo sát mục tiêu
     * (Placement Assessment Intro)
     * UC-13 / Screen 11: Cho phép Learner xem thông tin bài thi, mở popup khảo sát
     * mục tiêu & kinh nghiệm học.
     */
    @GetMapping({ "/exams/placement", "/assessment/placement-test" })
    public String startPlacementExam(HttpSession session,
            Model model,
            Principal principal) {
        if (!isAuthenticated(session, principal)) {
            return "redirect:/auth/login?continue=/exams/placement";
        }

        model.addAttribute("activeMenu", "placement");
        model.addAttribute("pageTitle", "Đánh giá năng lực tiếng Nhật đầu vào (Placement Test) - JEPS");
        return "pages/exam/placement-intro";
    }

    /**
     * SCREEN 1B: Vào phòng thi làm bài đánh giá đầu vào thực tế (Take Placement
     * Exam Room)
     * Kích hoạt sau khi học viên chọn level mục tiêu & khảo sát tiền sử học
     */
    @GetMapping("/exams/placement/take")
    public String takePlacementExam(@RequestParam(value = "targetLevel", required = false) String targetLevel,
            @RequestParam(value = "hasStudied", required = false) String hasStudied,
            @RequestParam(value = "priorStudy", required = false) String priorStudy,
            @RequestParam(value = "assignedLevel", required = false) String assignedLevel,
            HttpSession session,
            Model model,
            Principal principal,
            RedirectAttributes redirectAttributes) {
        if (!isAuthenticated(session, principal)) {
            return "redirect:/auth/login?continue=/exams/placement/take";
        }

        ExamTakeResponse examData;
        try {
            examData = examService.getPlacementExamForTaking(assignedLevel);
        } catch (ResponseStatusException ex) {
            return backToLevelChoice(ex, "/exams/placement", "đề kiểm tra đầu vào", assignedLevel, redirectAttributes);
        }

        if (targetLevel != null && !targetLevel.isBlank()) {
            session.setAttribute("placement_target_level", targetLevel);
        }
        if (hasStudied != null && !hasStudied.isBlank()) {
            session.setAttribute("placement_has_studied", hasStudied);
        }
        if (assignedLevel != null && !assignedLevel.isBlank()) {
            session.setAttribute("placement_assigned_level", assignedLevel);
        }

        Long userId = getAuthenticatedUserId(session, principal);
        sanitizeExamTake(examData);
        recordExamStartTime(session, model, examData, userId);
        model.addAttribute("exam", examData);
        model.addAttribute("activeMenu", "placement");
        model.addAttribute("pageTitle", "Làm bài kiểm tra đầu vào (Placement Test "
                + (assignedLevel != null ? assignedLevel : "") + ") - JEPS");
        model.addAttribute("hideChatbot", true);
        return "pages/exam/take-exam";
    }

    private void recordExamStartTime(HttpSession session, Model model, ExamTakeResponse examData, Long userId) {
        long startTimeMs = System.currentTimeMillis();
        if (userId != null && examData != null && examData.getExamId() != null) {
            java.time.Instant serverStart = examService.startOrGetAttemptStartTime(examData.getExamId(), userId);
            if (serverStart != null) {
                startTimeMs = serverStart.toEpochMilli();
            }
        }
        if (session != null && examData != null && examData.getExamId() != null) {
            session.setAttribute("EXAM_START_TIME_" + examData.getExamId(), startTimeMs);
            if (examData.getDurationMinutes() != null && examData.getDurationMinutes() > 0) {
                session.setAttribute("EXAM_DURATION_SECONDS_" + examData.getExamId(), examData.getDurationMinutes() * 60);
            }
        }
        if (model != null) {
            model.addAttribute("examStartTimeMs", startTimeMs);
        }
    }

    @GetMapping("/exams/mock/random")
    public String randomMockExam(@RequestParam String level, HttpSession session, Principal principal,
            RedirectAttributes redirectAttributes) {
        if (!isAuthenticated(session, principal)) {
            return "redirect:/auth/login?continue=/exams/mock";
        }
        String selected = level.trim().toUpperCase(java.util.Locale.ROOT);
        if (!MOCK_LEVELS.contains(selected)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Vui lòng chọn cấp độ từ N5 đến N1.");
        }
        try {
            return "redirect:/exams/" + examService.getRandomMockExam(selected) + "/start";
        } catch (ResponseStatusException ex) {
            return backToLevelChoice(ex, "/exams/mock", "đề thi thử", selected, redirectAttributes);
        }
    }

    /** Bậc chưa có đề: quay lại trang chọn bậc kèm thông báo, không chuyển sang đề của bậc khác. */
    private String backToLevelChoice(ResponseStatusException ex, String page, String examLabel, String level,
            RedirectAttributes redirectAttributes) {
        if (ex.getStatusCode().value() != HttpStatus.NOT_FOUND.value()) {
            throw ex;
        }
        String selected = level == null ? "" : level.trim().toUpperCase(java.util.Locale.ROOT);
        redirectAttributes.addFlashAttribute("noExamMessage", MOCK_LEVELS.contains(selected)
                ? "Bậc " + selected + " hiện chưa có " + examLabel + ". Vui lòng chọn bậc khác."
                : "Hiện chưa có " + examLabel + " phù hợp. Vui lòng chọn bậc khác.");
        return "redirect:" + page;
    }

    /**
     * Bắt đầu làm bài thi chung (dùng cho JLPT Mock hoặc truy cập trực tiếp bằng
     * examId)
     */
    @GetMapping({"/exams/{id}/start", "/exams/{id}/take"})
    public String startExam(@PathVariable Long id,
            HttpServletRequest request,
            HttpSession session,
            Model model,
            Principal principal,
            RedirectAttributes redirectAttributes) {
        if (!isAuthenticated(session, principal)) {
            return "redirect:/auth/login?continue=/exams/" + id + "/start";
        }

        Long userId = getAuthenticatedUserId(session, principal);
        ExamPrerequisiteResult prereq = examService.checkExamPrerequisites(id, userId);
        if (prereq != null && !prereq.isUnlocked()) {
            redirectAttributes.addFlashAttribute("errorMessage", prereq.getMessage());
            if (prereq.getMaintenanceCourseId() != null) {
                return "redirect:/courses/" + prereq.getMaintenanceCourseId();
            }
            Exam exam = examRepository.findById(id).orElse(null);
            return resolveLockedExamRedirect(request, exam);
        }

        ExamTakeResponse examData = examService.getExamForTaking(id);
        sanitizeExamTake(examData);
        recordExamStartTime(session, model, examData, userId);
        model.addAttribute("exam", examData);
        model.addAttribute("activeMenu", "exams");
        model.addAttribute("hideChatbot", true);
        return "pages/exam/take-exam";
    }

    /**
     * Nộp bài thi: Chấm điểm thực tế từ Supabase và lưu vĩnh viễn master vào bảng
     * exam_results
     */
    @PostMapping("/exams/{id}/submit")
    public String submitExam(@PathVariable Long id,
            @RequestParam Map<String, String> allParams,
            @RequestParam(value = "timeSpentSeconds", defaultValue = "0") Integer timeSpentSeconds,
            HttpSession session,
            Principal principal) {
        if (!isAuthenticated(session, principal)) {
            return "redirect:/auth/login";
        }

        int effectiveTimeSpent = (timeSpentSeconds != null && timeSpentSeconds >= 0) ? timeSpentSeconds : 0;
        boolean autoSubmittedOnTimeout = allParams != null && "true".equalsIgnoreCase(allParams.get("autoSubmitted"));
        final int graceSeconds = 15;

        if (session != null) {
            Object startObj = session.getAttribute("EXAM_START_TIME_" + id);
            Object durObj = session.getAttribute("EXAM_DURATION_SECONDS_" + id);

            Integer maxDurationSeconds = (durObj instanceof Integer d && d > 0) ? d : null;
            if (maxDurationSeconds == null && examRepository != null) {
                Exam examEntity = examRepository.findById(id).orElse(null);
                if (examEntity != null && examEntity.getDurationMinutes() != null && examEntity.getDurationMinutes() > 0) {
                    maxDurationSeconds = examEntity.getDurationMinutes() * 60;
                }
            }

            if (startObj instanceof Long startTimeMs) {
                int serverElapsed = (int) Math.max(0L, (System.currentTimeMillis() - startTimeMs) / 1000L);
                if (effectiveTimeSpent <= 0 || serverElapsed > effectiveTimeSpent) {
                    effectiveTimeSpent = serverElapsed;
                }
            }

            // Clamp legitimate timer auto-submits near timeout (e.g. client network jitter),
            // while passing tampered overtime (e.g. timeSpentSeconds=99999 or non-auto overtime) to evaluateAndSaveSubmission() for 403 rejection.
            if (maxDurationSeconds != null
                    && effectiveTimeSpent >= maxDurationSeconds
                    && ((autoSubmittedOnTimeout && effectiveTimeSpent <= maxDurationSeconds + 180)
                        || effectiveTimeSpent <= maxDurationSeconds + graceSeconds)) {
                effectiveTimeSpent = maxDurationSeconds;
                autoSubmittedOnTimeout = true;
            }
        }

        Long userId = getAuthenticatedUserId(session, principal);
        Map<String, String> submissionParams = allParams != null ? new java.util.HashMap<>(allParams) : new java.util.HashMap<>();
        submissionParams.remove("activeExamCourseId");
        submissionParams.remove("activeExamLessonId");
        ExamResultResponse result = examService.evaluateAndSaveSubmission(id, userId, submissionParams, effectiveTimeSpent);
        if (session != null) {
            session.removeAttribute("EXAM_START_TIME_" + id);
            session.removeAttribute("EXAM_DURATION_SECONDS_" + id);
        }
        if (autoSubmittedOnTimeout && result != null) {
            log.info("Exam {} for user {} was auto-submitted/locked upon timeout ({}s)", id, userId, effectiveTimeSpent);
        }
        session.setAttribute("EXAM_RESULT_" + id, result);

        if (result.getResultId() != null) {
            return "redirect:/exams/result/" + id + "?resultId=" + result.getResultId();
        }
        return "redirect:/exams/result/" + id;
    }

    /**
     * SCREEN 2: Xem kết quả thi & lời giải chi tiết (View Exam Result & Solutions)
     */
    @GetMapping("/exams/result/{id}")
    public String examResultPage(@PathVariable Long id,
            @RequestParam(value = "resultId", required = false) Long resultId,
            Model model,
            HttpSession session,
            Principal principal) {
        if (!isAuthenticated(session, principal)) {
            return "redirect:/auth/login?continue=/exams/result/" + id;
        }

        Long userId = getAuthenticatedUserId(session, principal);
        ExamResultResponse result = (session != null) ? (ExamResultResponse) session.getAttribute("EXAM_RESULT_" + id) : null;
        if (result == null) {
            if (resultId != null && userId != null) {
                result = examService.getHistoricalResult(resultId, userId);
            } else {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Không tìm thấy kết quả bài thi. Vui lòng kiểm tra lịch sử làm bài.");
            }
        }

        sanitizeExamResult(result);
        model.addAttribute("result", result);
        boolean isPlacement = result != null && ("PLACEMENT_TEST".equalsIgnoreCase(result.getExamType())
                || (result.getExamTitle() != null && result.getExamTitle().toLowerCase().contains("đầu vào"))
                || (result.getExamTitle() != null && result.getExamTitle().toLowerCase().contains("placement")));
        boolean isCourseExam = !isPlacement && isCourseExamResult(result);

        model.addAttribute("activeMenu", isPlacement ? "placement" : "exams");
        model.addAttribute("isCourseExam", isCourseExam);

        if (isCourseExam) {
            if (result != null) {
                result.setRecommendation(null);
            }
            Long courseExamId = (result != null && result.getExamId() != null) ? result.getExamId() : id;
            populateNextLessonForCourseExam(courseExamId, model);
        } else if (isPlacement) {
            String targetLevel = (session != null) ? (String) session.getAttribute("placement_target_level") : null;
            String hasStudied = (session != null) ? (String) session.getAttribute("placement_has_studied") : null;
            String assignedLevel = (session != null) ? (String) session.getAttribute("placement_assigned_level") : null;

            // Fallback to user profile if session attributes expired (e.g. historical link direct visit)
            if (userId != null && userRepository != null) {
                var userOpt = userRepository.findById(userId);
                if (userOpt.isPresent()) {
                    var u = userOpt.get();
                    if (targetLevel == null || targetLevel.isBlank()) {
                        targetLevel = u.getTargetJlptLevel();
                    }
                }
            }

            if (assignedLevel == null || assignedLevel.isBlank()) {
                assignedLevel = (result.getJlptLevel() != null && !result.getJlptLevel().isBlank()) ? result.getJlptLevel().trim().toUpperCase() : "N4";
            } else {
                assignedLevel = assignedLevel.trim().toUpperCase();
            }

            if (targetLevel == null || targetLevel.isBlank()) {
                if ("YES".equalsIgnoreCase(hasStudied)) {
                    targetLevel = assignedLevel;
                } else {
                    targetLevel = switch (assignedLevel) {
                        case "N5" -> "N4";
                        case "N4" -> "N3";
                        case "N3" -> "N2";
                        case "N2" -> "N1";
                        default -> assignedLevel;
                    };
                }
            } else {
                targetLevel = targetLevel.trim().toUpperCase();
            }

            if (hasStudied == null || hasStudied.isBlank()) {
                if (assignedLevel.equalsIgnoreCase(targetLevel)) {
                    hasStudied = "YES";
                } else {
                    hasStudied = "NO";
                }
            } else {
                hasStudied = hasStudied.trim().toUpperCase();
            }

            int percentage = (result.getPercentage() != null) ? result.getPercentage().intValue() : 0;
            // Đánh giá đạt chuẩn nền tảng nếu đạt từ 60% trở lên
            boolean isAssessmentOk = percentage >= 60;

            com.jeps.modules.course.entity.Course targetCourse = null;
            com.jeps.modules.course.entity.Course foundationCourse = null;

            if (courseRepository != null) {
                List<com.jeps.modules.course.entity.Course> targetList = courseRepository.findByLevelAndStatus(targetLevel, "PUBLISHED");
                if (!targetList.isEmpty()) {
                    targetCourse = targetList.get(0);
                } else {
                    final String tl = targetLevel;
                    targetCourse = courseRepository.findAll().stream().filter(c -> tl.equalsIgnoreCase(c.getLevel())).findFirst().orElse(null);
                }

                if (assignedLevel != null) {
                    List<com.jeps.modules.course.entity.Course> foundationList = courseRepository.findByLevelAndStatus(assignedLevel, "PUBLISHED");
                    if (!foundationList.isEmpty()) {
                        foundationCourse = foundationList.get(0);
                    } else {
                        final String al = assignedLevel;
                        foundationCourse = courseRepository.findAll().stream().filter(c -> al.equalsIgnoreCase(c.getLevel())).findFirst().orElse(null);
                    }
                }
            }

            com.jeps.modules.course.entity.Course recommendedCourse;
            if ("NO".equalsIgnoreCase(hasStudied) && !isAssessmentOk) {
                // Trường hợp 1A: Thi -1 bậc, bị yếu ở đâu -> gợi ý học củng cố phần yếu và học khóa nền tảng
                recommendedCourse = (foundationCourse != null) ? foundationCourse : targetCourse;
            } else {
                // Trường hợp 1B & 2: Thi -1 bậc mà oke hết HOẶC thi đúng level -> Khuyên học đúng level đã chọn!
                recommendedCourse = (targetCourse != null) ? targetCourse : foundationCourse;
            }

            if (recommendedCourse == null && courseRepository != null) {
                var anyCourse = courseRepository.findByStatusOrderByCreatedAtDesc("PUBLISHED");
                if (!anyCourse.isEmpty()) {
                    recommendedCourse = anyCourse.get(0);
                } else {
                    var all = courseRepository.findAll();
                    if (!all.isEmpty()) recommendedCourse = all.get(0);
                }
            }

            boolean isRecommendedEnrolled = false;
            if (userId != null && courseRegistrationRepository != null && recommendedCourse != null) {
                isRecommendedEnrolled = courseRegistrationRepository
                        .existsEligibleByUserIdAndCourseId(userId, recommendedCourse.getId());
            }

            // Sinh dữ liệu gợi ý khóa học thông minh đa tầng (Multi-tier recommendations)
            com.jeps.modules.course.dto.ExamRecommendationDto recommendationData = null;
            if (courseRecommendationService != null) {
                try {
                    recommendationData = courseRecommendationService.getRecommendationsFromExamResult(
                            result, userId, targetLevel, hasStudied, assignedLevel
                    );
                    if (recommendationData != null && recommendationData.getPrimaryCourse() != null) {
                        recommendedCourse = recommendationData.getPrimaryCourse().getCourse();
                        isRecommendedEnrolled = recommendationData.getPrimaryCourse().isEnrolled();
                    }
                } catch (Exception e) {
                    log.warn("Could not generate recommendations from exam result: {}", e.getMessage());
                }
            }

            // Đồng bộ mục tiêu JLPT và trình độ vào User profile để phục vụ sinh Lộ trình
            if (userId != null) {
                try {
                    final String finalTarget = targetLevel;
                    final String finalAssigned = assignedLevel;
                    userRepository.findById(userId).ifPresent(u -> {
                        boolean modified = false;
                        if (finalTarget != null && !finalTarget.equals(u.getTargetJlptLevel())) {
                            u.setTargetJlptLevel(finalTarget);
                            modified = true;
                        }
                        if (finalAssigned != null && !finalAssigned.isBlank() && !finalAssigned.equals(u.getCurrentJlptLevel())) {
                            u.setCurrentJlptLevel(finalAssigned);
                            modified = true;
                        }
                        if (modified) {
                            userRepository.save(u);
                        }
                    });
                } catch (Exception e) {
                    log.warn("Could not sync user target level: {}", e.getMessage());
                }
            }

            model.addAttribute("targetLevel", targetLevel);
            model.addAttribute("hasStudied", hasStudied);
            model.addAttribute("assignedLevel", assignedLevel);
            model.addAttribute("isAssessmentOk", isAssessmentOk);
            model.addAttribute("recommendedCourse", recommendedCourse);
            model.addAttribute("foundationCourse", foundationCourse);
            model.addAttribute("targetCourse", targetCourse);
            model.addAttribute("isRecommendedCourseEnrolled", isRecommendedEnrolled);
            model.addAttribute("recommendationData", recommendationData);
        } else if (result != null && courseRecommendationService != null) {
            String mockLevel = (result.getJlptLevel() != null && !result.getJlptLevel().isBlank()) ? result.getJlptLevel().trim().toUpperCase() : "N4";
            try {
                com.jeps.modules.course.dto.ExamRecommendationDto recommendationData = 
                        courseRecommendationService.getRecommendationsFromExamResult(result, userId, mockLevel, "YES", mockLevel);
                model.addAttribute("recommendationData", recommendationData);
            } catch (Exception e) {
                log.warn("Could not generate recommendations for exam: {}", e.getMessage());
            }
        }

        return "pages/exam/result";
    }

    /**
     * SCREEN 4: Xem danh sách lịch sử thi (View Exam History List)
     */
    @GetMapping("/exams/history")
    public String examHistoryPage(HttpSession session, Model model, Principal principal) {
        if (!isAuthenticated(session, principal)) {
            return "redirect:/auth/login?continue=/exams/history";
        }

        Long userId = getAuthenticatedUserId(session, principal);
        List<ExamHistoryDto> historyList = examService.getLearnerExamHistory(userId);

        model.addAttribute("historyList", historyList);
        model.addAttribute("activeMenu", "history");
        return "pages/exam/history-list";
    }

    /**
     * SCREEN 5: Xem chi tiết một lần thi trong lịch sử (View Exam History Detail)
     * Kiểm tra chặt chẽ quyền sở hữu (IDOR protection) - trả 403 Forbidden nếu xem
     * bài của người khác
     */
    @GetMapping("/exams/history/{resultId}")
    public String examHistoryDetailPage(@PathVariable Long resultId,
            HttpSession session,
            Model model,
            Principal principal) {
        if (!isAuthenticated(session, principal)) {
            return "redirect:/auth/login?continue=/exams/history/" + resultId;
        }

        Long userId = getAuthenticatedUserId(session, principal);
        if (userId == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Bạn cần đăng nhập để xem chi tiết bài thi.");
        }

        ExamResultResponse result = examService.getHistoricalResult(resultId, userId);
        sanitizeExamResult(result);

        boolean isCourseExam = isCourseExamResult(result);
        if (isCourseExam && result != null) {
            result.setRecommendation(null);
            populateNextLessonForCourseExam(result.getExamId(), model);
        }
        model.addAttribute("result", result);
        model.addAttribute("isCourseExam", isCourseExam);
        model.addAttribute("isHistoricalView", true);
        model.addAttribute("activeMenu", "history");
        return "pages/exam/result";
    }

    private boolean isCourseExamResult(ExamResultResponse result) {
        if (result == null || result.getExamType() == null) {
            return false;
        }
        String t = result.getExamType().trim().toUpperCase();
        return "MIDTERM".equals(t) || "FINAL".equals(t);
    }

    private void populateNextLessonForCourseExam(Long examId, Model model) {
        Exam exam = examId != null && examRepository != null ? examRepository.findById(examId).orElse(null) : null;
        String nextUrl = "/learning/courses";
        String nextLabel = "Tiếp tục bài học tiếp theo";
        if (exam != null) {
            CourseExamLink link = CourseExamLink.resolve(exam, lessonRepository);
            if (link.courseId() != null) nextUrl = "/courses/" + link.courseId();
            if (link.target() != null) {
                var lessons = link.orderedLessons();
                int index = lessons.indexOf(link.target());
                var next = lessons.subList(index + 1, lessons.size()).stream()
                        .filter(LearnerVisibleLessons::isVisible).findFirst();
                if (next.isPresent()) {
                    nextUrl = "/learning/lessons/" + next.get().getId();
                } else {
                    nextLabel = "Quay lại danh sách bài học";
                }
            }
        }
        model.addAttribute("nextLessonUrl", nextUrl);
        model.addAttribute("nextLessonLabel", nextLabel);
    }

    @GetMapping("/admin/exams")
    public String adminExamList() {
        return "pages/admin/exam/list";
    }

    private void sanitizeExamTake(ExamTakeResponse examData) {
        if (examData == null) {
            return;
        }
        sanitizeExamQuestions(examData.getQuestions());
        sanitizeExamQuestions(examData.getVocabGrammarQuestions());
        sanitizeExamQuestions(examData.getReadingQuestions());
        sanitizeExamQuestions(examData.getListeningQuestions());
    }

    private void sanitizeExamResult(ExamResultResponse result) {
        if (result == null) {
            return;
        }
        sanitizeExamQuestions(result.getQuestions());
    }

    private void sanitizeExamQuestions(List<com.jeps.modules.exam.dto.QuestionDto> questions) {
        if (questions == null) {
            return;
        }
        for (com.jeps.modules.exam.dto.QuestionDto q : questions) {
            if (q != null) {
                q.setContent(HtmlSanitizer.sanitize(q.getContent()));
                q.setPassageContent(HtmlSanitizer.sanitize(q.getPassageContent()));
                q.setExplanation(HtmlSanitizer.sanitize(q.getExplanation()));
            }
        }
    }

    @PostMapping("/exams/ai-explain")
    @ResponseBody
    public Map<String, Object> explainQuestionWithAi(@RequestBody Map<String, Object> req,
                                                     HttpSession session,
                                                     Principal principal) {
        if (!isAuthenticated(session, principal)) {
            return Map.of("ok", false, "message", "Vui lòng đăng nhập để sử dụng AI giải thích.");
        }
        if (aiQuestionGeneratorClient == null) {
            return Map.of("ok", false, "message", "Dịch vụ AI chưa được cấu hình.");
        }

        // Đã có lời giải tiếng Việt (do người khác vừa tạo hoặc tải lại trang) thì dùng lại, không gọi AI.
        Question question = findQuestionToExplain(req.get("questionId"));
        if (question != null && isLikelyVietnamese(question.getExplanation())) {
            String saved = question.getExplanation().trim();
            boolean byAi = saved.startsWith("[AI]");
            return Map.of("ok", true, "explanation", byAi ? saved.substring(4).trim() : saved,
                    "aiGenerated", byAi, "cached", true);
        }

        String content = req.get("content") != null ? String.valueOf(req.get("content")) : "";
        String correctAnswer = req.get("correctAnswer") != null ? String.valueOf(req.get("correctAnswer")) : "";
        String userAnswer = req.get("userAnswer") != null ? String.valueOf(req.get("userAnswer")) : null;
        String jlptLevel = req.get("jlptLevel") != null ? String.valueOf(req.get("jlptLevel")) : "N5";
        String skillType = req.get("skillType") != null ? String.valueOf(req.get("skillType")) : "VOCABULARY";
        @SuppressWarnings("unchecked")
        List<String> options = req.get("options") instanceof List<?> rawList
                ? rawList.stream().map(String::valueOf).toList()
                : List.of();

        var result = aiQuestionGeneratorClient.explainAnswer(
                content, options, correctAnswer, userAnswer, jlptLevel, skillType);

        if (!result.aiReachable() || result.explanation() == null || result.explanation().isBlank()) {
            return Map.of(
                    "ok", false,
                    "message", result.errorMessage() != null ? result.errorMessage() : "AI chưa tạo được lời giải."
            );
        }

        if (question != null) {
            try {
                String raw = result.explanation().trim();
                question.setExplanation(raw.startsWith("[AI]") ? raw : "[AI] " + raw);
                questionRepository.save(question);
            } catch (Exception ex) {
                log.warn("Could not save AI explanation of question {}: {}", question.getId(), ex.getMessage());
            }
        }

        return Map.of("ok", true, "explanation", result.explanation(), "aiGenerated", true);
    }

    private Question findQuestionToExplain(Object questionId) {
        if (questionId == null || questionRepository == null) return null;
        try {
            return questionRepository.findById(Long.valueOf(String.valueOf(questionId))).orElse(null);
        } catch (Exception ex) {
            return null;
        }
    }

    private boolean isLikelyVietnamese(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        return text.matches("(?s).*[àáảãạăằắẳẵặâầấẩẫậèéẻẽẹêềếểễệìíỉĩịòóỏõọôồốổỗộơờớởỡợùúủũụưừứửữựỳýỷỹỵđÀÁẢÃẠĂẰẮẲẴẶÂẦẤẨẪẬÈÉẺẼẸÊỀẾỂỄỆÌÍỈĨỊÒÓỎÕỌÔỒỐỔỖỘƠỜỚỞỠỢÙÚỦŨỤƯỪỨỬỮỰỲÝỶỸỴĐ].*");
    }

    private String resolveLockedExamRedirect(HttpServletRequest request, Exam exam) {
        if (request != null) {
            String referer = request.getHeader("Referer");
            if (referer != null && !referer.isBlank()) {
                try {
                    String path = java.net.URI.create(referer).getPath();
                    if (path != null && path.matches("^/learning/(courses/\\d+/)?lessons/\\d+$")) {
                        return "redirect:" + path;
                    }
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        if (exam != null && exam.getCourseId() != null) {
            return "redirect:/courses/" + exam.getCourseId();
        }
        return "redirect:/courses";
    }
}
