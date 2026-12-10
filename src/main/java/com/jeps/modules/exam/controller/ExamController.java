package com.jeps.modules.exam.controller;

import com.jeps.common.util.CurrentUserSession;
import com.jeps.common.util.HtmlSanitizer;
import com.jeps.modules.exam.dto.ExamCardDto;
import com.jeps.modules.exam.dto.ExamHistoryDto;
import com.jeps.modules.exam.dto.ExamResultResponse;
import com.jeps.modules.exam.dto.ExamTakeResponse;
import com.jeps.modules.exam.service.ExamService;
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
import java.util.Arrays;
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

    /**
     * SCREEN: Trung tâm bài thi - Đánh giá năng lực (Learner Exam Center)
     * Hiển thị đúng 3 nhóm bài thi: Đánh giá đầu vào, Đánh giá cột mốc, Thi thử
     * JLPT
     * Và nút "Lịch sử làm bài" ở góc trên bên phải tiêu đề
     */
    @GetMapping({ "/exams", "/exams/center" })
    public String examCenterPage(HttpSession session,
            Model model,
            Principal principal) {
        if (!isAuthenticated(session, principal)) {
            return "redirect:/auth/login?continue=/exams";
        }

        model.addAttribute("pageTitle", "Đánh giá năng lực - Kotoba JEPS");
        model.addAttribute("activeMenu", "exams");
        return "pages/exam/center";
    }

    /**
     * Màn hình danh sách đề thi thử JLPT (JLPT Mock Exam List)
     * Hỗ trợ lọc theo cấp độ N5 - N1
     */
    @GetMapping({ "/exams/mock", "/exams/jlpt" })
    public String jlptMockListPage(@RequestParam(value = "level", required = false) String level,
            HttpSession session,
            Model model,
            Principal principal) {
        if (!isAuthenticated(session, principal)) {
            return "redirect:/auth/login?continue=/exams/mock";
        }

        String activeLevel = (level != null && !level.trim().isEmpty()) ? level.trim().toUpperCase() : "ALL";
        List<ExamCardDto> exams = examService.getLearnerExams(activeLevel);

        model.addAttribute("exams", exams);
        model.addAttribute("activeLevel", activeLevel);
        model.addAttribute("levels", Arrays.asList("ALL", "N5", "N4", "N3", "N2", "N1"));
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

        ExamTakeResponse examData = examService.getPlacementExamForTaking();
        model.addAttribute("exam", examData);
        model.addAttribute("placementExamsByLevel", examService.getPlacementExamsByLevel());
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
            Principal principal) {
        if (!isAuthenticated(session, principal)) {
            return "redirect:/auth/login?continue=/exams/placement/take";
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
        ExamTakeResponse examData = examService.getPlacementExamForTaking(assignedLevel);
        sanitizeExamTake(examData);
        recordExamStartTime(session, model, examData, userId);
        model.addAttribute("exam", examData);
        model.addAttribute("activeMenu", "placement");
        model.addAttribute("pageTitle", "Làm bài kiểm tra đầu vào (Placement Test "
                + (assignedLevel != null ? assignedLevel : "") + ") - JEPS");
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

    /**
     * SCREEN 3: Làm bài kiểm tra cột mốc theo khóa học (Take Milestone Exam)
     */
    @GetMapping("/exams/milestone/{id}")
    public String startMilestoneExam(@PathVariable Long id,
            HttpServletRequest request,
            HttpSession session,
            Model model,
            Principal principal,
            RedirectAttributes redirectAttributes) {
        if (!isAuthenticated(session, principal)) {
            return "redirect:/auth/login?continue=/exams/milestone/" + id;
        }

        Long userId = getAuthenticatedUserId(session, principal);
        ExamPrerequisiteResult prereq = examService.checkExamPrerequisites(id, userId);
        if (prereq != null && !prereq.isUnlocked()) {
            redirectAttributes.addFlashAttribute("errorMessage", prereq.getMessage());
            Exam exam = examRepository.findById(id).orElse(null);
            return resolveLockedExamRedirect(request, exam);
        }

        ExamTakeResponse examData = examService.getMilestoneExamForTaking(id);
        sanitizeExamTake(examData);
        recordExamStartTime(session, model, examData, userId);
        model.addAttribute("exam", examData);
        model.addAttribute("activeMenu", "exams");
        model.addAttribute("pageTitle", "Kiểm tra cột mốc khóa học - JEPS");
        return "pages/exam/take-exam";
    }

    /**
     * Danh sách bài kiểm tra cột mốc (hỗ trợ lọc theo khóa học)
     */
    @GetMapping("/exams/milestones")
    public String milestoneListPage(@RequestParam(value = "courseId", required = false) Long courseId,
            HttpSession session,
            Model model,
            Principal principal) {
        if (!isAuthenticated(session, principal)) {
            return "redirect:/auth/login?continue=/exams/milestones";
        }

        List<ExamCardDto> exams = examService.getMilestoneExams(courseId);
        model.addAttribute("exams", exams);
        model.addAttribute("isMilestone", true);
        model.addAttribute("activeMenu", "exams");
        model.addAttribute("pageTitle", "Đánh giá cột mốc - Đánh giá năng lực - Kotoba JEPS");
        return "pages/exam/milestone-list";
    }

    /**
     * Bắt đầu làm bài thi chung (dùng cho JLPT Mock hoặc truy cập trực tiếp bằng
     * examId)
     */
    @GetMapping("/exams/{id}/start")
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
            Exam exam = examRepository.findById(id).orElse(null);
            return resolveLockedExamRedirect(request, exam);
        }

        ExamTakeResponse examData = examService.getExamForTaking(id);
        sanitizeExamTake(examData);
        recordExamStartTime(session, model, examData, userId);
        model.addAttribute("exam", examData);
        model.addAttribute("activeMenu", "exams");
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
        submissionParams.remove("activeMilestoneCourseId");
        submissionParams.remove("activeMilestoneLessonId");
        if (session != null) {
            Object activeCourseId = session.getAttribute("ACTIVE_MILESTONE_COURSE_ID");
            Object activeLessonId = session.getAttribute("ACTIVE_MILESTONE_LESSON_ID");
            if (activeCourseId != null) {
                submissionParams.put("activeMilestoneCourseId", String.valueOf(activeCourseId));
            }
            if (activeLessonId != null) {
                submissionParams.put("activeMilestoneLessonId", String.valueOf(activeLessonId));
            }
        }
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
        boolean isMilestoneExam = !isPlacement && isCourseMilestoneExam(result);

        model.addAttribute("activeMenu", isPlacement ? "placement" : "exams");
        model.addAttribute("isMilestoneExam", isMilestoneExam);

        if (isMilestoneExam) {
            if (result != null) {
                result.setRecommendation(null);
            }
            Long milestoneExamId = (result != null && result.getExamId() != null) ? result.getExamId() : id;
            populateNextLessonForMilestone(milestoneExamId, session, model);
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

        boolean isMilestoneExam = isCourseMilestoneExam(result);
        if (isMilestoneExam && result != null) {
            result.setRecommendation(null);
            populateNextLessonForMilestone(result.getExamId(), session, model);
        }
        model.addAttribute("result", result);
        model.addAttribute("isMilestoneExam", isMilestoneExam);
        model.addAttribute("isHistoricalView", true);
        model.addAttribute("activeMenu", "history");
        return "pages/exam/result";
    }

    private boolean isCourseMilestoneExam(ExamResultResponse result) {
        if (result == null || result.getExamType() == null) {
            return false;
        }
        String t = result.getExamType().trim().toUpperCase();
        return "MIDTERM".equals(t) || "FINAL".equals(t) || "MILESTONE".equals(t);
    }

    private void populateNextLessonForMilestone(Long examId, HttpSession session, Model model) {
        com.jeps.modules.exam.entity.Exam exam = (examId != null && examRepository != null)
                ? examRepository.findById(examId).orElse(null)
                : null;
        Long examCourseId = (exam != null) ? exam.getCourseId() : null;

        Long sessionCourseId = null;
        Long sessionLessonId = null;
        if (session != null) {
            Object cid = session.getAttribute("ACTIVE_MILESTONE_COURSE_ID");
            if (cid != null) {
                try { sessionCourseId = Long.valueOf(String.valueOf(cid)); } catch (NumberFormatException ignored) {}
            }
            Object lid = session.getAttribute("ACTIVE_MILESTONE_LESSON_ID");
            if (lid != null) {
                try { sessionLessonId = Long.valueOf(String.valueOf(lid)); } catch (NumberFormatException ignored) {}
            }
        }

        // Only trust session milestone tracking when it matches the exam's course (or exam has no courseId)
        Long courseId = (examCourseId != null) ? examCourseId : sessionCourseId;
        Long activeLessonId = (courseId != null && courseId.equals(sessionCourseId)) ? sessionLessonId : null;

        if (courseId == null && examId != null && lessonRepository != null) {
            for (var l : lessonRepository.findAll()) {
                if (!"INACTIVE".equalsIgnoreCase(l.getStatus())
                        && examId.equals(l.getExamId())
                        && l.getCourse() != null) {
                    courseId = l.getCourse().getId();
                    activeLessonId = l.getId();
                    break;
                }
            }
        }

        String nextUrl = "/learning/courses";
        String nextLabel = "Tiếp tục bài học tiếp theo";
        if (courseId != null) {
            nextUrl = "/learning/courses/" + courseId + "/lessons";
            if (lessonRepository != null) {
                var lessons = lessonRepository.findByCourseIdOrderByOrderIndexAsc(courseId).stream()
                        .filter(l -> !"INACTIVE".equalsIgnoreCase(l.getStatus()))
                        .toList();
                if (!lessons.isEmpty()) {
                    int currentIdx = -1;
                    if (activeLessonId != null) {
                        for (int i = 0; i < lessons.size(); i++) {
                            if (activeLessonId.equals(lessons.get(i).getId())) {
                                currentIdx = i;
                                break;
                            }
                        }
                    }
                    if (currentIdx < 0 && examId != null) {
                        for (int i = 0; i < lessons.size(); i++) {
                            if (examId.equals(lessons.get(i).getExamId())) {
                                currentIdx = i;
                                break;
                            }
                        }
                    }
                    if (currentIdx < 0 && exam != null && exam.getExamType() != null) {
                        String type = exam.getExamType().trim().toUpperCase();
                        if ("MIDTERM".equals(type) || "MILESTONE".equals(type)) {
                            for (int i = 0; i < lessons.size(); i++) {
                                if (lessons.get(i).isMilestoneExam() || lessons.get(i).isExam()) {
                                    currentIdx = i;
                                    break;
                                }
                            }
                        } else if ("FINAL".equals(type)) {
                            for (int i = lessons.size() - 1; i >= 0; i--) {
                                if (lessons.get(i).isMilestoneExam() || lessons.get(i).isExam()) {
                                    currentIdx = i;
                                    break;
                                }
                            }
                        }
                    }
                    if (currentIdx >= 0 && currentIdx + 1 < lessons.size()) {
                        nextUrl = "/learning/lessons/" + lessons.get(currentIdx + 1).getId();
                    } else if (currentIdx == lessons.size() - 1) {
                        nextLabel = "Quay lại danh sách bài học";
                    }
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

        // Cache lại vào questions.explanation nếu câu hỏi chưa có lời giải hoặc lời giải cũ chưa phải tiếng Việt
        Object qIdObj = req.get("questionId");
        if (qIdObj != null && questionRepository != null) {
            try {
                Long qId = Long.valueOf(String.valueOf(qIdObj));
                questionRepository.findById(qId).ifPresent(q -> {
                    String existing = q.getExplanation();
                    if (existing == null || existing.isBlank() || !isLikelyVietnamese(existing)) {
                        q.setExplanation(result.explanation());
                        questionRepository.save(q);
                    }
                });
            } catch (Exception ignored) {
            }
        }

        return Map.of("ok", true, "explanation", result.explanation());
    }

    private boolean isLikelyVietnamese(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        return text.matches(".*[àáảãạăằắẳẵặâầấẩẫậèéẻẽẹêềếểễệìíỉĩịòóỏõọôồốổỗộơờớởỡợùúủũụưừứửữựỳýỷỹỵđÀÁẢÃẠĂẰẮẲẴẶÂẦẤẨẪẬÈÉẺẼẸÊỀẾỂỄỆÌÍỈĨỊÒÓỎÕỌÔỒỐỔỖỘƠỜỚỞỠỢÙÚỦŨỤƯỪỨỬỮỰỲÝỶỸỴĐ].*");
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
            return "redirect:/learning/courses/" + exam.getCourseId() + "/lessons";
        }
        return "redirect:/courses";
    }
}
