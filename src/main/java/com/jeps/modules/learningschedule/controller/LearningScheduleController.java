package com.jeps.modules.learningschedule.controller;

import com.jeps.modules.learningschedule.dto.LearningScheduleDtos.*;

import com.jeps.modules.learningschedule.service.LearningScheduleService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.security.Principal;

@Slf4j
@Controller
@RequestMapping({"/learning-schedule", "/learning-schedule/"})
@RequiredArgsConstructor
public class LearningScheduleController {

    private final LearningScheduleService learningScheduleService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jeps.modules.exam.service.AiQuestionGeneratorClient aiQuestionGeneratorClient;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jeps.modules.user.repository.UserRepository userRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jeps.modules.quiz.repository.ExerciseResultRepository exerciseResultRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jeps.modules.flashcard.repository.FlashcardRepository flashcardRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jeps.modules.flashcard.service.FlashcardService flashcardService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jeps.modules.question.repository.QuestionRepository questionRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jeps.modules.quiz.repository.ExerciseRepository exerciseRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jeps.modules.quiz.repository.ExerciseQuestionRepository exerciseQuestionRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jeps.modules.course.repository.CourseRepository courseRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jeps.modules.course.repository.LessonRepository lessonRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jeps.modules.course.service.CourseRegistrationService courseRegistrationService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jeps.modules.learningschedule.service.impl.WeeklyAiSupplementaryService weeklyAiSupplementaryService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jeps.modules.exam.service.ExamService examService;

    private final java.util.concurrent.ExecutorService prewarmExecutor =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "ai-quiz-prewarm");
                t.setDaemon(true);
                return t;
            });

    private record PrewarmedQuizEntry(java.util.Map<String, Object> payload, long createdAtMs) {
    }

    private final java.util.concurrent.ConcurrentHashMap<String, PrewarmedQuizEntry> prewarmedQuizCache =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.CompletableFuture<java.util.Map<String, Object>>> inFlightPrewarm =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final long PREWARM_TTL_MS = 2 * 60 * 60 * 1000L;

    /**
     * Hiển thị lịch trình học tập cá nhân hóa của học viên hiện tại.
     * Hỗ trợ Course Switcher (chuyển đổi đa khóa học cho các khóa học học viên đã đăng ký).
     * Tự động hiển thị Empty State nếu chưa có dữ liệu lộ trình.
     */
    @GetMapping({"", "/"})
    public String getLearningSchedule(
            Principal principal,
            @RequestParam(value = "courseId", required = false) Long courseId,
            Model model) {
        if (principal == null) {
            return "redirect:/auth/login";
        }

        String username = principal.getName();
        log.info("Learner '{}' accessing personal learning schedule (courseId={})", username, courseId);

        LearningScheduleResponse response = learningScheduleService.getLearningSchedule(username, courseId);
        model.addAttribute("path", response);
        model.addAttribute("hasPath", response.isHasPath());
        if (!response.isHasPath()) {
            model.addAttribute("emptyMessage", response.getEmptyStateMessage());
        }
        addCurrentWeekDates(model, response);

        return "pages/learning-schedule/view";
    }

    /**
     * Ngày cụ thể (dd/MM/yyyy) của từng thứ trong tuần hiện tại (Thứ 2 → Chủ nhật),
     * key là tên DayOfWeek (MONDAY..SUNDAY) để khớp với path.studyDays.
     * Đồng thời đánh dấu các ngày trong tuần rơi vào khoảng báo nghỉ của học viên.
     */
    private void addCurrentWeekDates(Model model, LearningScheduleResponse response) {
        java.time.LocalDate today = java.time.LocalDate.now();
        java.time.LocalDate monday = today.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY));
        java.time.format.DateTimeFormatter formatter = java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy");
        java.util.List<LeaveRecordDto> leaveRecords = response != null && response.getLeaveRecords() != null
                ? response.getLeaveRecords()
                : java.util.List.of();

        java.util.Map<String, String> weekDates = new java.util.LinkedHashMap<>();
        java.util.Set<String> leaveDays = new java.util.HashSet<>();
        for (int i = 0; i < 7; i++) {
            java.time.LocalDate date = monday.plusDays(i);
            String dayKey = date.getDayOfWeek().name();
            weekDates.put(dayKey, date.format(formatter));
            boolean onLeave = leaveRecords.stream().anyMatch(r -> r != null
                    && r.getStartDate() != null && r.getEndDate() != null
                    && !date.isBefore(r.getStartDate()) && !date.isAfter(r.getEndDate()));
            if (onLeave) leaveDays.add(dayKey);
        }
        model.addAttribute("currentWeekDates", weekDates);
        model.addAttribute("currentWeekLeaveDays", leaveDays);
        model.addAttribute("todayDayOfWeek", today.getDayOfWeek().name());
    }

    /**
     * Hiển thị giao diện điều chỉnh lịch trình học tập.
     * Mặc định hiển thị chế độ xem trước (Simulation Preview) với lịch học hiện tại.
     * Hỗ trợ Course Switcher cho khóa học đã đăng ký.
     */
    @GetMapping({"/recalibrate", "/recalibrate/"})
    public String viewRecalibrateSchedule(
            Principal principal,
            @RequestParam(value = "courseId", required = false) Long courseId,
            Model model) {
        if (principal == null) {
            return "redirect:/auth/login";
        }

        String username = principal.getName();
        log.info("Learner '{}' accessing Recalibrate Schedule screen (courseId={})", username, courseId);

        LearningScheduleResponse pathResponse = learningScheduleService.getLearningSchedule(username, courseId);
        model.addAttribute("path", pathResponse);
        model.addAttribute("hasPath", pathResponse.isHasPath());

        if (pathResponse.isHasPath()) {
            if (pathResponse.isAllLessonsCompleted()) {
                model.addAttribute("courseCompleted", true);
                model.addAttribute("infoMessage", "Bạn đã hoàn thành 100% tất cả các bài học trong khóa học này. Lịch trình học tập đã hoàn tất xuất sắc!");
            } else if (!pathResponse.isScheduleConfigured()) {
                // Thiết lập lần đầu: không điền sẵn thông số mặc định, học viên tự chọn giờ học và ngày học.
                RecalibrateRequest initialRequest = RecalibrateRequest.builder()
                        .courseId(pathResponse.getCourseId())
                        .startDate(java.time.LocalDate.now())
                        .build();
                model.addAttribute("request", initialRequest);
                model.addAttribute("firstSetup", true);
                model.addAttribute("currentStep", 1);
            } else {
                java.time.LocalDate defaultStartDate = java.time.LocalDate.now();
                if (pathResponse.getStartDateFormatted() != null && !pathResponse.getStartDateFormatted().equals("N/A")) {
                    try {
                        java.time.LocalDate parsed = java.time.LocalDate.parse(pathResponse.getStartDateFormatted(), java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"));
                        if (!parsed.isBefore(java.time.LocalDate.now())) {
                            defaultStartDate = parsed;
                        }
                    } catch (Exception ignored) {}
                }

                RecalibrateRequest initialRequest = RecalibrateRequest.builder()
                        .courseId(pathResponse.getCourseId())
                        .weeklyHours(pathResponse.getWeeklyHours())
                        .dailyHours(pathResponse.getDailyHours())
                        .studyDays(pathResponse.getStudyDays())
                        .targetExamDate(pathResponse.getTargetExamDate())
                        .scheduleMode(pathResponse.getScheduleMode())
                        .startDate(defaultStartDate)
                        .build();
                RecalibratePreviewResponse preview = learningScheduleService.getRecalibratePreview(username, initialRequest);
                model.addAttribute("preview", preview);
                model.addAttribute("request", initialRequest);
                model.addAttribute("currentStep", 1);
            }
        } else {
            model.addAttribute("emptyMessage", pathResponse.getEmptyStateMessage() != null ? pathResponse.getEmptyStateMessage() : "Chưa đủ dữ liệu để điều chỉnh lịch học.");
        }

        return "pages/learning-schedule/recalibrate";
    }

    /**
     * Tính toán mô phỏng điều chỉnh lịch học dựa trên số giờ học mới.
     * Chế độ Simulation Preview, không phát sinh lệnh INSERT/UPDATE nào vào cơ sở dữ liệu.
     */
    @PostMapping({"/recalibrate", "/recalibrate/"})
    public String simulateRecalibration(
            Principal principal,
            @Valid @ModelAttribute("request") RecalibrateRequest request,
            BindingResult bindingResult,
            Model model,
            RedirectAttributes redirectAttributes) {

        if (principal == null) {
            return "redirect:/auth/login";
        }

        String username = principal.getName();
        log.info("Learner '{}' submitting recalibration simulation with courseId={}, weeklyHours={}",
                username, request != null ? request.getCourseId() : null, request != null ? request.getWeeklyHours() : null);

        LearningScheduleResponse pathResponse = learningScheduleService.getLearningSchedule(username, request != null ? request.getCourseId() : null);
        model.addAttribute("path", pathResponse);
        model.addAttribute("hasPath", pathResponse.isHasPath());

        if (!pathResponse.isHasPath()) {
            model.addAttribute("emptyMessage", pathResponse.getEmptyStateMessage() != null ? pathResponse.getEmptyStateMessage() : "Chưa đủ dữ liệu để điều chỉnh lịch học.");
            return "pages/learning-schedule/recalibrate";
        }

        // Validate: Không cho phép mô phỏng lại lịch học khi đã hoàn thành 100% khóa học
        if (pathResponse.isAllLessonsCompleted()) {
            redirectAttributes.addFlashAttribute("errorMessage", "Bạn đã hoàn thành tất cả các bài học trong khóa học này! Không thể điều chỉnh lại lịch học.");
            return "redirect:/learning-schedule" + (request != null && request.getCourseId() != null ? "?courseId=" + request.getCourseId() : "");
        }

        if (request != null && request.getStartDate() != null && request.getStartDate().isBefore(java.time.LocalDate.now())) {
            model.addAttribute("errorMessage", "Ngày bắt đầu học dự kiến không được trước ngày hôm nay (" + java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")) + ").");
            request.setStartDate(java.time.LocalDate.now());
        }

        boolean firstSetup = !pathResponse.isScheduleConfigured();
        model.addAttribute("firstSetup", firstSetup);

        if (bindingResult.hasErrors()) {
            if (firstSetup) {
                // Chưa có lịch hiện tại để làm phương án dự phòng: giữ học viên ở bước 1 để chọn lại thông số.
                model.addAttribute("errorMessage", "Thông số lịch học không hợp lệ. Vui lòng kiểm tra lại số giờ học và ngày học.");
                model.addAttribute("currentStep", 1);
                return "pages/learning-schedule/recalibrate";
            }
            RecalibratePreviewResponse fallbackPreview = learningScheduleService.getRecalibratePreview(
                    username, RecalibrateRequest.builder()
                            .courseId(pathResponse.getCourseId())
                            .weeklyHours(pathResponse.getWeeklyHours())
                            .startDate(request != null ? request.getStartDate() : java.time.LocalDate.now())
                            .build());
            model.addAttribute("preview", fallbackPreview);
            return "pages/learning-schedule/recalibrate";
        }

        RecalibratePreviewResponse preview;
        try {
            preview = learningScheduleService.getRecalibratePreview(username, request);
        } catch (IllegalArgumentException ex) {
            model.addAttribute("errorMessage", ex.getMessage());
            model.addAttribute("currentStep", 1);
            return "pages/learning-schedule/recalibrate";
        }
        model.addAttribute("preview", preview);
        model.addAttribute("simulationSuccess", true);
        model.addAttribute("currentStep", 2);

        return "pages/learning-schedule/recalibrate";
    }

    /**
     * Xác nhận áp dụng và lưu lịch trình học tập mới vào cơ sở dữ liệu.
     * Cập nhật thời lượng học hàng ngày cho lộ trình hiện tại của học viên.
     */
    @PostMapping({"/recalibrate/apply", "/recalibrate/apply/"})
    public String applyRecalibratedSchedule(
            Principal principal,
            @Valid @ModelAttribute("request") RecalibrateRequest request,
            BindingResult bindingResult,
            RedirectAttributes redirectAttributes) {

        if (principal == null) {
            return "redirect:/auth/login";
        }

        String username = principal.getName();
        log.info("Learner '{}' confirming application of recalibrated schedule with courseId={}, weeklyHours={}",
                username, request != null ? request.getCourseId() : null, request != null ? request.getWeeklyHours() : null);

        String redirectUrl = "/learning-schedule/recalibrate" + (request != null && request.getCourseId() != null ? "?courseId=" + request.getCourseId() : "");

        // Validate: Không cho phép áp dụng lịch học mới khi đã hoàn thành 100% tất cả các bài học
        LearningScheduleResponse pathResponse = learningScheduleService.getLearningSchedule(username, request != null ? request.getCourseId() : null);
        if (pathResponse != null && pathResponse.isHasPath() && pathResponse.isAllLessonsCompleted()) {
            redirectAttributes.addFlashAttribute("errorMessage", "Bạn đã hoàn thành tất cả các bài học trong khóa học này! Không thể lưu thay đổi lịch học.");
            return "redirect:/learning-schedule" + (request != null && request.getCourseId() != null ? "?courseId=" + request.getCourseId() : "");
        }

        if (request != null && request.getStartDate() != null && request.getStartDate().isBefore(java.time.LocalDate.now())) {
            redirectAttributes.addFlashAttribute("errorMessage", "Ngày bắt đầu học dự kiến không được trước ngày hôm nay (" + java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")) + ").");
            return "redirect:" + redirectUrl;
        }

        if (bindingResult.hasErrors()) {
            redirectAttributes.addFlashAttribute("errorMessage", "Tham số điều chỉnh lịch học không hợp lệ.");
            return "redirect:" + redirectUrl;
        }

        try {
            learningScheduleService.applyRecalibratedSchedule(username, request);
            redirectAttributes.addFlashAttribute("successMessage",
                    "Lịch học mới đã được áp dụng thành công! Lộ trình đã được cập nhật với thời lượng " + request.getWeeklyHours() + " giờ/tuần.");
            return "redirect:/learning-schedule" + (request != null && request.getCourseId() != null ? "?courseId=" + request.getCourseId() : "");
        } catch (Exception ex) {
            log.error("Failed to apply recalibrated schedule for learner={}", username, ex);
            redirectAttributes.addFlashAttribute("errorMessage", "Không thể cập nhật lịch học: " + ex.getMessage());
            return "redirect:" + redirectUrl;
        }
    }

    /**
     * Tiếp nhận yêu cầu báo nghỉ học (Leave of Absence) của học viên.
     * Tự động dời lịch các bài học tiếp theo và bảo lưu chuỗi streak.
     */
    @PostMapping({"/leave", "/leave/"})
    public String submitLeave(
            Principal principal,
            @Valid @ModelAttribute("leaveRequest") SubmitLeaveRequest request,
            BindingResult bindingResult,
            RedirectAttributes redirectAttributes) {

        if (principal == null) {
            return "redirect:/auth/login";
        }
        String username = principal.getName();
        String redirectUrl = "/learning-schedule" + (request != null && request.getCourseId() != null ? "?courseId=" + request.getCourseId() : "");

        if (bindingResult.hasErrors()) {
            redirectAttributes.addFlashAttribute("errorMessage", "Thông tin báo nghỉ không hợp lệ. Vui lòng chọn lại ngày nghỉ.");
            return "redirect:" + redirectUrl;
        }
        boolean hasSelectedDays = request.getLeaveDates() != null
                && request.getLeaveDates().stream().anyMatch(java.util.Objects::nonNull);
        if (!hasSelectedDays && (request.getStartDate() == null || request.getEndDate() == null)) {
            redirectAttributes.addFlashAttribute("errorMessage", "Vui lòng chọn ít nhất một ngày học để báo nghỉ.");
            return "redirect:" + redirectUrl;
        }

        try {
            learningScheduleService.submitLeaveOfAbsence(username, request);
            java.time.format.DateTimeFormatter fmt = java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy");
            String leaveText;
            if (hasSelectedDays) {
                java.util.List<java.time.LocalDate> days = request.getLeaveDates().stream()
                        .filter(java.util.Objects::nonNull).distinct().sorted().toList();
                leaveText = days.size() == 1
                        ? "ngày " + days.get(0).format(fmt)
                        : days.size() + " ngày học (" + days.stream().map(d -> d.format(fmt))
                                .collect(java.util.stream.Collectors.joining(", ")) + ")";
            } else {
                leaveText = "từ " + request.getStartDate().format(fmt) + " đến " + request.getEndDate().format(fmt);
            }
            redirectAttributes.addFlashAttribute("successMessage",
                    "Đã tạm dừng lịch học " + leaveText + ". Hệ thống đã tự động dời các bài học tiếp theo và bảo lưu chuỗi ngày học liên tục 🔥 của bạn!");
        } catch (Exception ex) {
            log.error("Error submitting pause plan for user={}", username, ex);
            redirectAttributes.addFlashAttribute("errorMessage", "Không thể tạm dừng lịch học: " + ex.getMessage());
        }

        return "redirect:" + redirectUrl;
    }

    /**
     * Đặt lại hạn hoàn thành từ hôm nay theo phong cách Coursera (Reset Deadlines - 1 click).
     * Giữ nguyên nhịp độ giờ/tuần và các ngày học hiện tại, tịnh tiến toàn bộ bài chưa học bắt đầu từ hôm nay.
     */
    @PostMapping({"/reset-deadlines", "/reset-deadlines/"})
    public String resetDeadlinesFromToday(
            Principal principal,
            @RequestParam(value = "courseId", required = false) Long courseId,
            RedirectAttributes redirectAttributes) {

        if (principal == null) {
            return "redirect:/auth/login";
        }
        String username = principal.getName();
        String redirectUrl = "/learning-schedule" + (courseId != null ? "?courseId=" + courseId : "");

        try {
            LearningScheduleResponse path = learningScheduleService.getLearningSchedule(username, courseId);
            if (path == null || !path.isHasPath()) {
                redirectAttributes.addFlashAttribute("errorMessage", "Bạn chưa có lịch trình học để đặt lại.");
                return "redirect:" + redirectUrl;
            }
            if (path.isAllLessonsCompleted()) {
                redirectAttributes.addFlashAttribute("errorMessage", "Bạn đã hoàn thành toàn bộ bài học trong khóa này.");
                return "redirect:" + redirectUrl;
            }
            RecalibrateRequest resetReq = RecalibrateRequest.builder()
                    .courseId(path.getCourseId())
                    .weeklyHours(path.getWeeklyHours() != null ? path.getWeeklyHours() : 5)
                    .studyDays(path.getStudyDays())
                    .startDate(java.time.LocalDate.now())
                    .build();
            learningScheduleService.applyRecalibratedSchedule(username, resetReq);
            redirectAttributes.addFlashAttribute("successMessage",
                    "Đã đặt lại lịch học bắt đầu từ hôm nay! Các bài chưa hoàn thành đã được sắp xếp lại theo nhịp độ hiện tại.");
        } catch (Exception ex) {
            log.error("Failed to reset deadlines for user={}", username, ex);
            redirectAttributes.addFlashAttribute("errorMessage", "Không thể đặt lại lịch học: " + ex.getMessage());
        }
        return "redirect:" + redirectUrl;
    }

    /**
     * Hủy một đợt báo nghỉ học.
     */
    @PostMapping({"/leave/cancel", "/leave/cancel/"})
    public String cancelLeave(
            Principal principal,
            @RequestParam("courseId") Long courseId,
            @RequestParam("leaveId") String leaveId,
            RedirectAttributes redirectAttributes) {

        if (principal == null) {
            return "redirect:/auth/login";
        }
        String username = principal.getName();
        String redirectUrl = "/learning-schedule" + (courseId != null ? "?courseId=" + courseId : "");

        try {
            learningScheduleService.cancelLeaveOfAbsence(username, courseId, leaveId);
            redirectAttributes.addFlashAttribute("successMessage", "Đã hủy lịch tạm dừng. Lịch học của bạn đã được cập nhật lại bình thường!");
        } catch (Exception ex) {
            log.error("Error cancelling leave of absence for user={}, leaveId={}", username, leaveId, ex);
            redirectAttributes.addFlashAttribute("errorMessage", "Không thể hủy lịch tạm dừng: " + ex.getMessage());
        }

        return "redirect:" + redirectUrl;
    }

    /**
     * Bật hoặc tắt Chế độ Bù bài (Catch-up Mode).
     */
    @PostMapping({"/catch-up", "/catch-up/"})
    public String toggleCatchUp(
            Principal principal,
            @ModelAttribute("catchUpRequest") ToggleCatchUpRequest request,
            RedirectAttributes redirectAttributes) {

        if (principal == null) {
            return "redirect:/auth/login";
        }
        String username = principal.getName();
        String redirectUrl = "/learning-schedule" + (request != null && request.getCourseId() != null ? "?courseId=" + request.getCourseId() : "");

        try {
            learningScheduleService.toggleCatchUpMode(username, request);
            if (Boolean.TRUE.equals(request.getEnable())) {
                redirectAttributes.addFlashAttribute("successMessage",
                        String.format("Đã kích hoạt Chế độ Bù bài với +%d phút/ngày! Lộ trình đã được tối ưu để bắt kịp kế hoạch.",
                                request.getExtraMinutes() != null ? request.getExtraMinutes() : 30));
            } else {
                redirectAttributes.addFlashAttribute("successMessage", "Đã tắt Chế độ Bù bài. Lộ trình trở về thời lượng học chuẩn.");
            }
        } catch (Exception ex) {
            log.error("Error toggling catch-up mode for user={}", username, ex);
            redirectAttributes.addFlashAttribute("errorMessage", "Không thể thay đổi chế độ bù bài: " + ex.getMessage());
        }

        return "redirect:" + redirectUrl;
    }

    /**
     * Gọi Gemini AI & Semantic tư vấn lộ trình học cá nhân hóa dựa trên kết quả kỹ năng của học viên.
     */
    @PostMapping({"/ai-advise", "/ai-advise/"})
    @org.springframework.web.bind.annotation.ResponseBody
    public java.util.Map<String, Object> adviseLearningPathWithAi(
            Principal principal,
            jakarta.servlet.http.HttpSession session,
            @org.springframework.web.bind.annotation.RequestBody(required = false) java.util.Map<String, Object> req) {
        if (principal == null) {
            return java.util.Map.of("ok", false, "message", "Vui lòng đăng nhập để sử dụng cố vấn AI.");
        }
        if (aiQuestionGeneratorClient == null) {
            return java.util.Map.of("ok", false, "message", "Dịch vụ AI chưa được cấu hình.");
        }

        Long courseId = null;
        if (req != null && req.get("courseId") != null && !String.valueOf(req.get("courseId")).isBlank()) {
            try {
                courseId = Long.valueOf(String.valueOf(req.get("courseId")));
            } catch (NumberFormatException ignored) {
            }
        }

        if (weeklyAiSupplementaryService != null) {
            try {
                java.util.Map<String, Object> advice = new java.util.LinkedHashMap<>(
                        weeklyAiSupplementaryService.buildAiAdviceForUser(principal.getName(), courseId));
                if (Boolean.TRUE.equals(advice.get("ok")) && session != null) {
                    String planToken = java.util.UUID.randomUUID().toString();
                    advice.put("planToken", planToken);
                    session.setAttribute("AI_ADV_PLAN_" + principal.getName() + "_" + planToken,
                            new java.util.LinkedHashMap<>(advice));
                }
                return advice;
            } catch (Exception ex) {
                log.error("Failed to build supplementary plan for user={}, courseId={}", principal.getName(), courseId, ex);
                return java.util.Map.of("ok", false, "message", "Không thể tạo gói ôn bổ trợ lúc này: " + ex.getMessage());
            }
        }
        return java.util.Map.of("ok", false, "message", "Dịch vụ AI bổ trợ chưa sẵn sàng.");
    }

    /**
     * Tạo AI Learning Roadmap tổng thể (chuỗi các chặng khóa học PUBLISHED từ trình độ hiện tại đến mục tiêu JLPT).
     */
    @PostMapping({"/ai-roadmap", "/ai-roadmap/"})
    @org.springframework.web.bind.annotation.ResponseBody
    public java.util.Map<String, Object> generateAiRoadmap(
            Principal principal,
            jakarta.servlet.http.HttpSession session,
            @org.springframework.web.bind.annotation.RequestBody(required = false) java.util.Map<String, Object> req) {
        if (principal == null) {
            return java.util.Map.of("ok", false, "message", "Vui lòng đăng nhập để xem lộ trình tổng thể.");
        }
        if (courseRepository == null) {
            return java.util.Map.of("ok", false, "message", "Hệ thống khóa học chưa sẵn sàng.");
        }

        Long courseId = null;
        String requestedTarget = null;
        if (req != null) {
            if (req.get("courseId") != null && !String.valueOf(req.get("courseId")).isBlank()) {
                try {
                    courseId = Long.valueOf(String.valueOf(req.get("courseId")));
                } catch (NumberFormatException ignored) {
                }
            }
            if (req.get("targetLevel") != null && !String.valueOf(req.get("targetLevel")).isBlank()) {
                requestedTarget = String.valueOf(req.get("targetLevel")).trim().toUpperCase();
            }
        }

        com.jeps.modules.user.entity.User currentUser = null;
        java.util.Set<Long> enrolledCourseIds = new java.util.HashSet<>();
        java.util.Set<Long> completedCourseIds = new java.util.HashSet<>();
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
                                if (com.jeps.modules.course.entity.CourseRegistration.STATUS_COMPLETED.equalsIgnoreCase(r.getStatus())
                                        || (r.getProgressPercent() != null && r.getProgressPercent() >= 100)) {
                                    completedCourseIds.add(cid);
                                }
                            }
                        });
            }
        }

        // Ưu tiên bài đánh giá gần nhất (Placement Test hoặc Thi thử JLPT Mock mới hơn)
        com.jeps.modules.exam.dto.ExamResultResponse placementResult = null;
        boolean usedMockExam = false;
        if (currentUser != null && examService != null) {
            try {
                var history = examService.getLearnerExamHistory(currentUser.getId());
                if (history != null) {
                    var latestExam = history.stream()
                            .filter(h -> "PLACEMENT_TEST".equalsIgnoreCase(h.getExamType())
                                    || "JLPT_MOCK".equalsIgnoreCase(h.getExamType())
                                    || (h.getExamTitle() != null && h.getExamTitle().toLowerCase().contains("placement")))
                            .findFirst()
                            .orElse(null);
                    if (latestExam != null && latestExam.getResultId() != null) {
                        placementResult = examService.getHistoricalResult(latestExam.getResultId(), currentUser.getId());
                        usedMockExam = "JLPT_MOCK".equalsIgnoreCase(latestExam.getExamType());
                    }
                }
            } catch (Exception ex) {
                log.warn("Could not load assessment for AI roadmap user={}: {}", principal.getName(), ex.getMessage());
            }
        }

        LearningScheduleResponse schedule = learningScheduleService.getLearningSchedule(principal.getName(), courseId);
        boolean hasCourseStudyData = schedule != null && schedule.isHasPath()
                && ((schedule.getCompletedLessons() != null && schedule.getCompletedLessons() > 0)
                        || (schedule.getSkillProfile() != null && schedule.getSkillProfile().isAssessmentTaken()));

        if (placementResult == null && !hasCourseStudyData) {
            java.util.Map<String, Object> err = new java.util.LinkedHashMap<>();
            err.put("ok", false);
            err.put("requirePlacement", true);
            err.put("message", "Bạn chưa có kết quả bài kiểm tra đầu vào hoặc dữ liệu học tập trong khóa. Vui lòng làm bài đánh giá đầu vào trước để AI phân tích và tạo Roadmap.");
            return err;
        }

        java.util.List<String> jlptOrder = java.util.List.of("N5", "N4", "N3", "N2", "N1");

        String rawCurrent = (currentUser != null && currentUser.getCurrentJlptLevel() != null && !currentUser.getCurrentJlptLevel().isBlank())
                ? currentUser.getCurrentJlptLevel().trim().toUpperCase()
                : ((schedule != null && schedule.getCurrentLevel() != null) ? schedule.getCurrentLevel().trim().toUpperCase() : "N5");
        String currentLevel = jlptOrder.contains(rawCurrent) ? rawCurrent : "N5";

        String targetLevel = requestedTarget != null
                ? requestedTarget
                : ((currentUser != null && currentUser.getTargetJlptLevel() != null && !currentUser.getTargetJlptLevel().isBlank())
                        ? currentUser.getTargetJlptLevel().trim().toUpperCase()
                        : ((schedule != null && schedule.getTargetLevel() != null && !schedule.getTargetLevel().isBlank())
                                ? schedule.getTargetLevel().trim().toUpperCase()
                                : "N3"));
        if (!jlptOrder.contains(targetLevel)) targetLevel = "N3";

        double dailyHours = (schedule != null && schedule.getDailyHours() != null)
                ? schedule.getDailyHours().doubleValue()
                : 1.5;

        java.util.LinkedHashSet<String> weakSkillSet = new java.util.LinkedHashSet<>();
        if (schedule != null && schedule.getSkillProfile() != null && schedule.getSkillProfile().getWeakSkills() != null) {
            weakSkillSet.addAll(schedule.getSkillProfile().getWeakSkills());
        }

        String placementLevel = null;
        Double placementScorePct = null;
        String strongestSkill = null;
        String placementSummary;
        double pacingMultiplier = 1.0;
        java.util.List<java.util.Map<String, Object>> skillDiagnosis = new java.util.ArrayList<>();
        java.util.List<String> wrongQuestions = new java.util.ArrayList<>();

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
            if (placementResult.getWeakestSkill() != null && !placementResult.getWeakestSkill().isBlank()) {
                weakSkillSet.add(placementResult.getWeakestSkill().trim());
            }
            var breakdown = (placementResult.getCanonicalSkills() != null && !placementResult.getCanonicalSkills().isEmpty())
                    ? placementResult.getCanonicalSkills()
                    : placementResult.getSkillBreakdown();
            if (breakdown != null) {
                for (var sk : breakdown) {
                    if (sk != null && sk.getPercentage() != null) {
                        double spct = sk.getPercentage().doubleValue();
                        String sName = sk.getSkillName() != null && !sk.getSkillName().isBlank()
                                ? sk.getSkillName().trim()
                                : (sk.getSkillGroup() != null ? sk.getSkillGroup().trim() : "");
                        if (!sName.isBlank()) {
                            String tier = spct < 60.0 ? "WEAK" : (spct < 80.0 ? "MEDIUM" : "STRONG");
                            java.util.Map<String, Object> sd = new java.util.LinkedHashMap<>();
                            sd.put("skillName", sName);
                            sd.put("percentage", Math.round(spct));
                            sd.put("tier", tier);
                            skillDiagnosis.add(sd);
                            if (spct < 60.0) {
                                weakSkillSet.add(sName);
                            }
                        }
                    }
                }
            }
            // Chỉ suy luận trình độ xuất phát từ điểm bài đầu vào nếu hồ sơ chưa có currentJlptLevel;
            // nếu người dùng đang ở trình độ (vd: N5) thì giữ nguyên điểm xuất phát đó và chỉ điều chỉnh tốc độ học.
            boolean hasExplicitProfileLevel = currentUser != null
                    && currentUser.getCurrentJlptLevel() != null
                    && !currentUser.getCurrentJlptLevel().isBlank()
                    && jlptOrder.contains(currentUser.getCurrentJlptLevel().trim().toUpperCase());
            int testedIdx = jlptOrder.indexOf(testedLvl);
            if (placementScorePct >= 75.0) {
                if (!hasExplicitProfileLevel) {
                    currentLevel = jlptOrder.get(Math.min(jlptOrder.size() - 1, testedIdx + 1));
                }
                pacingMultiplier = 0.85;
            } else if (placementScorePct >= 40.0) {
                if (!hasExplicitProfileLevel) {
                    currentLevel = testedLvl;
                }
                pacingMultiplier = placementScorePct < 60.0 ? 1.25 : 1.0;
            } else {
                if (!hasExplicitProfileLevel) {
                    currentLevel = jlptOrder.get(Math.max(0, testedIdx - 1));
                }
                pacingMultiplier = 1.25;
            }
            String weakText = weakSkillSet.isEmpty() ? "Tổng hợp" : String.join(", ", weakSkillSet);
            String examSourceLabel = usedMockExam ? "Bài thi thử JLPT " : "Bài đầu vào ";
            placementSummary = String.format(java.util.Locale.ROOT,
                    "%s%s đạt %.0f%% (%d/%d câu) · Kỹ năng yếu: %s%s",
                    examSourceLabel,
                    placementLevel,
                    placementScorePct,
                    placementResult.getCorrectCount(),
                    placementResult.getTotalQuestions(),
                    weakText,
                    (strongestSkill != null && !strongestSkill.isBlank()) ? " · Thế mạnh: " + strongestSkill : "");
        } else {
            // Trạng thái B: Chưa thi đầu vào nhưng đã có dữ liệu học tập/Quiz thật trong khóa đang học
            if (schedule != null && schedule.getSkillProfile() != null && schedule.getSkillProfile().getSkills() != null) {
                schedule.getSkillProfile().getSkills().forEach((k, metric) -> {
                    if (metric != null && metric.getAccuracyPercentage() != null) {
                        double spct = metric.getAccuracyPercentage().doubleValue();
                        String sName = metric.getSkillName() != null ? metric.getSkillName() : k;
                        java.util.Map<String, Object> sd = new java.util.LinkedHashMap<>();
                        sd.put("skillName", sName);
                        sd.put("percentage", Math.round(spct));
                        sd.put("tier", spct < 60.0 ? "WEAK" : (spct < 80.0 ? "MEDIUM" : "STRONG"));
                        skillDiagnosis.add(sd);
                        if (spct < 60.0) weakSkillSet.add(sName);
                    }
                });
            }
            String weakText = weakSkillSet.isEmpty() ? "Tổng hợp" : String.join(", ", weakSkillSet);
            placementSummary = "Nguồn: Dữ liệu học tập & Quiz trong khóa (trình độ " + currentLevel + ") · Kỹ năng cần ưu tiên: " + weakText;
        }

        java.util.List<String> weakSkills = new java.util.ArrayList<>(weakSkillSet);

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
        java.util.List<String> stageLevels = jlptOrder.subList(startIdx, endIdx + 1);

        java.util.List<com.jeps.modules.course.entity.Course> publishedCourses = courseRepository.findAll().stream()
                .filter(c -> c != null && "PUBLISHED".equalsIgnoreCase(c.getStatus()))
                .toList();

        java.util.List<java.util.Map<String, Object>> candidateStages = new java.util.ArrayList<>();
        for (String lvl : stageLevels) {
            java.util.List<com.jeps.modules.course.entity.Course> matched = publishedCourses.stream()
                    .filter(c -> {
                        String cl = c.getLevel() != null ? c.getLevel().trim().toUpperCase() : "";
                        String titleUp = c.getTitle() != null ? c.getTitle().toUpperCase() : "";
                        return lvl.equals(cl) || titleUp.contains(lvl);
                    })
                    .toList();

            for (var c : matched) {
                int lessonCount = 0;
                int totalMinutes = 0;
                java.util.List<java.util.Map<String, Object>> lessonTitlesForAi = new java.util.ArrayList<>();
                if (lessonRepository != null) {
                    var lessons = lessonRepository.findByCourseIdOrderByOrderIndexAsc(c.getId());
                    lessonCount = lessons != null ? lessons.size() : 0;
                    if (lessons != null) {
                        for (var l : lessons) {
                            totalMinutes += (l.getDurationMinutes() != null && l.getDurationMinutes() > 0)
                                    ? l.getDurationMinutes() : 45;
                            if (lessonTitlesForAi.size() < 12 && l.getId() != null && l.getTitle() != null && !l.getTitle().isBlank()) {
                                java.util.Map<String, Object> lt = new java.util.LinkedHashMap<>();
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

                java.util.Map<String, Object> st = new java.util.LinkedHashMap<>();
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

        java.util.List<java.util.Map<String, Object>> stages = new java.util.ArrayList<>();
        java.util.List<java.util.Map<String, Object>> alternativeCourses = new java.util.ArrayList<>();
        java.util.Set<Long> selectedCourseIds = new java.util.HashSet<>();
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
                java.util.Map<Long, java.util.Map<String, Object>> byCourseId = new java.util.LinkedHashMap<>();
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
                        java.util.List<java.util.Map<String, Object>> flList = new java.util.ArrayList<>();
                        for (var fl : exp.focusLessons()) {
                            java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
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
                    java.util.Set<Long> addedAlt = new java.util.HashSet<>();
                    for (var alt : aiRes.alternativeCourses()) {
                        if (alt.courseId() == null || selectedCourseIds.contains(alt.courseId()) || !addedAlt.add(alt.courseId())) {
                            continue;
                        }
                        var base = byCourseId.get(alt.courseId());
                        if (base == null) continue;
                        java.util.Map<String, Object> altMap = new java.util.LinkedHashMap<>(base);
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

        // Fallback an toàn nếu AI service tạm tắt: lấy mỗi cấp 1 khóa riêng biệt
        if (stages.isEmpty() && !candidateStages.isEmpty()) {
            java.util.Set<String> seenLvl = new java.util.HashSet<>();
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

        java.util.Map<String, Object> roadmapPayload = new java.util.LinkedHashMap<>();
        roadmapPayload.put("ok", true);
        roadmapPayload.put("currentLevel", currentLevel);
        roadmapPayload.put("targetLevel", targetLevel);
        roadmapPayload.put("targetAdjustedNotice", targetAdjustedNotice);
        roadmapPayload.put("dailyHours", dailyHours);
        roadmapPayload.put("totalLessons", totalLessonsAll);
        roadmapPayload.put("totalWeeks", totalWeeksAll);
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
                String json = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(roadmapPayload);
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

    private int scoreCourseAgainstWeakSkills(com.jeps.modules.course.entity.Course course, java.util.List<String> weakSkills) {
        if (course == null || weakSkills == null || weakSkills.isEmpty()) return 0;
        String text = ((course.getTitle() != null ? course.getTitle() : "") + " "
                + (course.getDescription() != null ? course.getDescription() : "")).toLowerCase();
        int score = 0;
        for (String sk : weakSkills) {
            if (sk == null) continue;
            String s = sk.toLowerCase();
            if ((s.contains("ngữ pháp") || s.contains("grammar")) && (text.contains("ngữ pháp") || text.contains("grammar"))) score += 2;
            if ((s.contains("từ vựng") || s.contains("vocab")) && (text.contains("từ vựng") || text.contains("vocab"))) score += 2;
            if (s.contains("kanji") && (text.contains("kanji") || text.contains("chữ hán"))) score += 2;
            if ((s.contains("đọc") || s.contains("reading")) && (text.contains("đọc") || text.contains("reading"))) score += 2;
            if ((s.contains("nghe") || s.contains("listening")) && (text.contains("nghe") || text.contains("listening"))) score += 2;
        }
        return score;
    }

    /**
     * Lưu gói ôn tập bổ trợ AI sau khi học viên xem trước (Preview) và bấm Chấp nhận (Accept).
     */
    @PostMapping({"/ai-advise/accept", "/ai-advise/accept/"})
    @org.springframework.web.bind.annotation.ResponseBody
    public java.util.Map<String, Object> acceptAiLearningPlan(
            Principal principal,
            jakarta.servlet.http.HttpSession session,
            @org.springframework.web.bind.annotation.RequestBody java.util.Map<String, Object> req) {
        if (principal == null) {
            return java.util.Map.of("ok", false, "message", "Vui lòng đăng nhập để lưu gói ôn bổ trợ.");
        }
        Long courseId = null;
        if (req.get("courseId") != null && !String.valueOf(req.get("courseId")).isBlank()) {
            try {
                courseId = Long.valueOf(String.valueOf(req.get("courseId")));
            } catch (NumberFormatException ignored) {
            }
        }

        Object planObj = null;
        if (session != null && req.get("planToken") != null && !String.valueOf(req.get("planToken")).isBlank()) {
            String key = "AI_ADV_PLAN_" + principal.getName() + "_" + String.valueOf(req.get("planToken")).trim();
            Object cached = session.getAttribute(key);
            if (cached != null) {
                planObj = cached;
                session.removeAttribute(key);
            }
        }
        if (planObj == null) {
            planObj = req.get("plan");
        }
        if (planObj == null) {
            return java.util.Map.of("ok", false, "message", "Không có dữ liệu gói ôn bổ trợ để lưu.");
        }
        try {
            String planJson = validateAndSerializeSupplementaryPlan(planObj, courseId);
            String weekEndFormatted = learningScheduleService.saveAcceptedAiPlan(principal.getName(), courseId, planJson);
            var history = learningScheduleService.getRecommendationHistory(principal.getName(), courseId);
            java.util.Map<String, Object> body = new java.util.HashMap<>();
            body.put("ok", true);
            body.put("weekEndFormatted", weekEndFormatted);
            body.put("history", history);
            return body;
        } catch (IllegalArgumentException ex) {
            return java.util.Map.of("ok", false, "message", ex.getMessage());
        } catch (Exception ex) {
            log.error("Failed to save accepted AI plan for user={}", principal.getName(), ex);
            return java.util.Map.of("ok", false, "message", "Không thể lưu gói ôn bổ trợ: " + ex.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    private String validateAndSerializeSupplementaryPlan(Object planObj, Long courseId) throws Exception {
        if (!(planObj instanceof java.util.Map<?, ?> rawMap)) {
            throw new IllegalArgumentException("Định dạng gói ôn bổ trợ không hợp lệ.");
        }
        Object summaryObj = rawMap.get("summary");
        String summary = summaryObj != null ? String.valueOf(summaryObj).trim() : "";
        if (summary.isBlank() || summary.length() > 2000) {
            throw new IllegalArgumentException("Tóm tắt gói ôn không hợp lệ.");
        }

        if (rawMap.get("weeklyPlan") instanceof java.util.List<?> wpList) {
            if (wpList.size() > 7) {
                throw new IllegalArgumentException("Kế hoạch tuần vượt quá 7 ngày.");
            }
            for (Object item : wpList) {
                if (item instanceof java.util.Map<?, ?> pm && pm.get("durationMinutes") instanceof Number n) {
                    int mins = n.intValue();
                    if (mins < 5 || mins > 120) {
                        throw new IllegalArgumentException("Thời lượng ôn tập mỗi ngày không hợp lệ (5–120 phút).");
                    }
                }
            }
        }

        if (rawMap.get("recommendedLessons") instanceof java.util.List<?> recList) {
            if (recList.size() > 10) {
                throw new IllegalArgumentException("Số lượng bài học gợi ý vượt quá giới hạn.");
            }
            if (courseId != null && lessonRepository != null && !recList.isEmpty()) {
                java.util.Set<Long> validLessonIds = lessonRepository.findByCourseIdOrderByOrderIndexAsc(courseId)
                        .stream()
                        .map(com.jeps.modules.course.entity.Lesson::getId)
                        .collect(java.util.stream.Collectors.toSet());
                for (Object item : recList) {
                    if (item instanceof java.util.Map<?, ?> lm && lm.get("id") != null) {
                        Long lid = Long.valueOf(String.valueOf(lm.get("id")));
                        if (!validLessonIds.contains(lid)) {
                            throw new IllegalArgumentException("Bài học gợi ý #" + lid + " không thuộc khóa học này.");
                        }
                    }
                }
            }
        }

        String planJson = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(rawMap);
        if (planJson.length() > 32_768) {
            throw new IllegalArgumentException("Kích thước gói ôn bổ trợ vượt quá giới hạn cho phép.");
        }
        return planJson;
    }

    /**
     * Phân tích các câu Quiz làm sai của học viên (không giới hạn số câu gốc), dùng Gemini AI & Semantic
     * paraphrase thành bộ đề ôn bổ trợ từ 15 đến 20 câu, lưu vào bảng questions + quizzes + quiz_questions
     * rồi trả về redirectUrl để nhảy thẳng sang trang làm Quiz có sẵn (/quiz/do?exerciseId=...).
     */
    @PostMapping({"/ai-supplementary-quiz", "/ai-supplementary-quiz/"})
    @org.springframework.web.bind.annotation.ResponseBody
    public java.util.Map<String, Object> generateAiSupplementaryQuiz(
            Principal principal,
            @org.springframework.web.bind.annotation.RequestBody(required = false) java.util.Map<String, Object> req) {
        if (principal == null) {
            return java.util.Map.of("ok", false, "message", "Vui lòng đăng nhập để tạo Quiz bổ trợ.");
        }
        if (questionRepository == null || exerciseRepository == null || exerciseQuestionRepository == null) {
            return java.util.Map.of("ok", false, "message", "Hệ thống Quiz chưa sẵn sàng.");
        }

        Long courseId = null;
        if (req != null && req.get("courseId") != null && !String.valueOf(req.get("courseId")).isBlank()) {
            try {
                courseId = Long.valueOf(String.valueOf(req.get("courseId")));
            } catch (NumberFormatException ignored) {
            }
        }

        String cacheKey = buildPrewarmKey(principal.getName(), courseId);
        PrewarmedQuizEntry cached = prewarmedQuizCache.remove(cacheKey);
        if (cached != null && (System.currentTimeMillis() - cached.createdAtMs()) < PREWARM_TTL_MS) {
            log.info("Returning pre-warmed AI supplementary quiz for {}", cacheKey);
            return cached.payload();
        }

        var inFlight = inFlightPrewarm.get(cacheKey);
        if (inFlight != null) {
            try {
                log.info("Joining in-flight pre-warmed AI quiz for {}", cacheKey);
                java.util.Map<String, Object> result = inFlight.get(90, java.util.concurrent.TimeUnit.SECONDS);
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

    private void triggerQuizPrewarm(String username, Long courseId) {
        if (questionRepository == null || exerciseRepository == null || exerciseQuestionRepository == null) {
            return;
        }
        String cacheKey = buildPrewarmKey(username, courseId);
        prewarmedQuizCache.remove(cacheKey);
        inFlightPrewarm.computeIfAbsent(cacheKey, key ->
                java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                    try {
                        java.util.Map<String, Object> res = buildAndSaveAiSupplementaryQuiz(username, courseId);
                        if (Boolean.TRUE.equals(res.get("ok"))) {
                            prewarmedQuizCache.put(key, new PrewarmedQuizEntry(res, System.currentTimeMillis()));
                        }
                        return res;
                    } catch (Exception ex) {
                        log.warn("Background AI quiz prewarm failed for {}: {}", key, ex.getMessage());
                        return java.util.Map.of("ok", false);
                    } finally {
                        inFlightPrewarm.remove(key);
                    }
                }, prewarmExecutor));
    }

    private java.util.Map<String, Object> buildAndSaveAiSupplementaryQuiz(String username, Long courseId) {
        LearningScheduleResponse schedule = learningScheduleService.getLearningSchedule(username, courseId);
        if (schedule == null || !schedule.isHasPath() || schedule.getCourseId() == null) {
            return java.util.Map.of("ok", false, "message", "Không tìm thấy khóa học để tạo Quiz bổ trợ.");
        }

        final int MIN_QUESTIONS = 15;
        final int MAX_QUESTIONS = 20;

        // 1. Phân tích toàn bộ câu Quiz sai trong 7 ngày qua (không giới hạn 3 câu) để xác định kỹ năng yếu nhất
        java.util.List<Long> wrongSeedIds = new java.util.ArrayList<>();
        java.util.Map<String, Integer> wrongBySkill = new java.util.LinkedHashMap<>();

        Long ownerUserId = null;
        if (userRepository != null) {
            ownerUserId = userRepository.findByUsername(username)
                    .or(() -> userRepository.findByEmailIgnoreCase(username))
                    .map(com.jeps.modules.user.entity.User::getId)
                    .orElse(null);
        }

        if (ownerUserId != null && exerciseResultRepository != null) {
            try {
                Long userId = ownerUserId;
                if (userId != null) {
                    var rows = exerciseResultRepository.findWeeklyWrongQuizQuestions(
                            userId, schedule.getCourseId(), java.time.ZonedDateTime.now().minusDays(7));
                    for (Object[] row : rows) {
                        if (row == null || row.length < 1 || !(row[0] instanceof Number n)) continue;
                        long qId = n.longValue();
                        if (!wrongSeedIds.contains(qId)) {
                            wrongSeedIds.add(qId);
                        }
                        String skill = (row.length >= 5 && row[4] != null) ? String.valueOf(row[4]).trim() : "GENERAL";
                        wrongBySkill.merge(skill, 1, Integer::sum);
                    }
                    // Chế độ Khởi động (chưa có câu sai Quiz trong khóa): lấy câu sai từ Bài đánh giá đầu vào (Placement Test)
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
                                        if (pq != null && pq.getId() != null && Boolean.FALSE.equals(pq.getIsUserCorrect())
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
                }
            } catch (Exception ignored) {
            }
        }

        String weakestSkill = wrongBySkill.entrySet().stream()
                .max(java.util.Map.Entry.comparingByValue())
                .map(java.util.Map.Entry::getKey)
                .orElse("");
        if (weakestSkill.isBlank() && schedule.getSkillProfile() != null
                && schedule.getSkillProfile().getWeakestSkillName() != null) {
            weakestSkill = schedule.getSkillProfile().getWeakestSkillName();
        }

        // 2. Gom câu hỏi theo chiến lược 2 tầng để chống học vẹt mà vẫn tối ưu tốc độ:
        //    - Ưu tiên 1: Lấy câu hỏi tương đương (cùng skillType & level) trong bảng questions mà học viên CHƯA TỪNG LÀM.
        //    - Ưu tiên 2: Với những câu sai mà kho không có câu tương đương chưa làm -> AI Paraphrase biến thể mới.
        String lvl = schedule.getTargetLevel() != null ? schedule.getTargetLevel() : "N4";
        java.util.Set<Long> attemptedIds = new java.util.HashSet<>(wrongSeedIds);
        if (userRepository != null && exerciseResultRepository != null) {
            try {
                Long uid = userRepository.findByUsername(username)
                        .or(() -> userRepository.findByEmailIgnoreCase(username))
                        .map(com.jeps.modules.user.entity.User::getId)
                        .orElse(null);
                if (uid != null) {
                    var seen = exerciseResultRepository.findAttemptedQuestionIdsByUser(uid);
                    if (seen != null) {
                        attemptedIds.addAll(seen);
                    }
                }
            } catch (Exception ignored) {
            }
        }

        var bankQuestions = questionRepository.findAvailableForExam(0L, lvl, "");
        java.util.List<com.jeps.modules.question.entity.Question> unseenBankPool = new java.util.ArrayList<>();
        for (var bq : bankQuestions) {
            if (!"MULTI_CHOICE".equalsIgnoreCase(bq.getQuestionType())) continue;
            if (attemptedIds.contains(bq.getId())) continue;
            var opts = com.jeps.common.util.QuestionOptionsCodec.parse(bq.getId(), bq.getOptions(), bq.getAnswerKey());
            if (opts.size() >= 2) {
                unseenBankPool.add(bq);
            }
        }

        java.util.List<Long> finalQuestionIds = new java.util.ArrayList<>();
        java.util.List<com.jeps.modules.question.entity.Question> paraphraseSeeds = new java.util.ArrayList<>();
        int fromBankCount = 0;
        int paraphrasedCount = 0;

        for (Long wrongId : wrongSeedIds) {
            if (finalQuestionIds.size() >= MAX_QUESTIONS) break;
            var wrongOpt = questionRepository.findById(wrongId);
            if (wrongOpt.isEmpty()) continue;
            var wrongQ = wrongOpt.get();
            String targetSkill = wrongQ.getSkillType() != null ? wrongQ.getSkillType().trim() : "";

            // Ưu tiên 1: Tìm câu tương đương (cùng skillType) trong kho mà học viên chưa từng làm
            com.jeps.modules.question.entity.Question matchedBankQ = null;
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
                fromBankCount++;
            } else {
                // Ưu tiên 2: Kho không có câu tương đương chưa làm -> đưa vào danh sách AI Paraphrase
                var parsedOpts = com.jeps.common.util.QuestionOptionsCodec.parse(
                        wrongQ.getId(), wrongQ.getOptions(), wrongQ.getAnswerKey());
                if (parsedOpts.size() >= 2) {
                    paraphraseSeeds.add(wrongQ);
                }
            }
        }

        // Nếu chưa đủ MIN_QUESTIONS và cũng không có câu sai cần paraphrase, bổ sung thêm câu chưa làm từ kho
        if (paraphraseSeeds.isEmpty() && finalQuestionIds.size() < MIN_QUESTIONS) {
            for (var candidate : unseenBankPool) {
                if (finalQuestionIds.size() >= MAX_QUESTIONS) break;
                if (!finalQuestionIds.contains(candidate.getId())) {
                    finalQuestionIds.add(candidate.getId());
                    fromBankCount++;
                }
            }
        }

        if (finalQuestionIds.isEmpty() && paraphraseSeeds.isEmpty()) {
            // Fallback cuối cùng nếu kho hết sạch câu chưa làm
            for (var bq : bankQuestions) {
                if ("MULTI_CHOICE".equalsIgnoreCase(bq.getQuestionType())) {
                    var parsedOpts = com.jeps.common.util.QuestionOptionsCodec.parse(
                            bq.getId(), bq.getOptions(), bq.getAnswerKey());
                    if (parsedOpts.size() >= 2) {
                        paraphraseSeeds.add(bq);
                        if (paraphraseSeeds.size() >= 7) break;
                    }
                }
            }
        }

        if (finalQuestionIds.isEmpty() && paraphraseSeeds.isEmpty()) {
            return java.util.Map.of("ok", false, "message", "Chưa có câu hỏi trắc nghiệm phù hợp để tạo Quiz bổ trợ.");
        }

        // 3. Ưu tiên 2: Paraphrase những câu sai chưa có câu thay thế tương đương trong kho
        int remainingSlots = Math.max(0, MAX_QUESTIONS - finalQuestionIds.size());
        if (!paraphraseSeeds.isEmpty() && remainingSlots > 0) {
            int variantsPerSeed = paraphraseSeeds.size() <= 7 ? 3 : 2;
            int maxSeedsForAi = Math.min(paraphraseSeeds.size(), (int) Math.ceil((double) remainingSlots / variantsPerSeed));
            java.util.List<com.jeps.modules.question.entity.Question> aiBatchSeeds = paraphraseSeeds.subList(0, maxSeedsForAi);

            java.util.Map<Long, com.jeps.modules.exam.dto.AiParaphraseDtos.AiParaphraseResult> batchResults =
                    (aiQuestionGeneratorClient != null && !aiBatchSeeds.isEmpty())
                            ? aiQuestionGeneratorClient.paraphraseQuestionBatch(aiBatchSeeds, variantsPerSeed, false, 1)
                            : java.util.Map.of();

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
                        java.util.List<com.jeps.common.util.QuestionOptionsCodec.OptionInput> optInputs = new java.util.ArrayList<>();
                        String correctKey = null;
                        for (int oi = 0; oi < v.options().size(); oi++) {
                            String key = String.valueOf((char) ('A' + oi));
                            String text = v.options().get(oi);
                            optInputs.add(new com.jeps.common.util.QuestionOptionsCodec.OptionInput(key, text));
                            if (v.correctAnswer() != null && text != null && v.correctAnswer().trim().equalsIgnoreCase(text.trim())) {
                                correctKey = key;
                            }
                        }
                        if (correctKey == null) {
                            continue;
                        }
                        var newQ = com.jeps.modules.question.entity.Question.builder()
                                .content(v.content().trim())
                                .questionType("MULTI_CHOICE")
                                .jlptLevel(source.getJlptLevel() != null ? source.getJlptLevel() : lvl)
                                .skillType(source.getSkillType())
                                .category(source.getSkillType())
                                .explanation(v.explanation() != null && !v.explanation().isBlank()
                                        ? v.explanation().trim()
                                        : null)
                                .options(com.jeps.common.util.QuestionOptionsCodec.toOptionsJson(optInputs))
                                .answerKey(com.jeps.common.util.QuestionOptionsCodec.toAnswerKeyJson(java.util.List.of(correctKey)))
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

        // Bù thêm câu chưa làm từ kho (hoặc câu gốc nếu kho hết) để đảm bảo tối thiểu MIN_QUESTIONS (15 câu)
        if (finalQuestionIds.size() < MIN_QUESTIONS) {
            for (var candidate : unseenBankPool) {
                if (finalQuestionIds.size() >= MIN_QUESTIONS) break;
                if (!finalQuestionIds.contains(candidate.getId())) {
                    finalQuestionIds.add(candidate.getId());
                    fromBankCount++;
                }
            }
        }
        if (finalQuestionIds.size() < MIN_QUESTIONS) {
            for (Long qId : wrongSeedIds) {
                if (finalQuestionIds.size() >= MIN_QUESTIONS) break;
                if (!finalQuestionIds.contains(qId)) {
                    finalQuestionIds.add(qId);
                }
            }
        }

        if (finalQuestionIds.isEmpty()) {
            return java.util.Map.of("ok", false, "message", "Không thể tạo bộ câu hỏi Quiz bổ trợ.");
        }

        // 4. Lưu thành 1 Exercise thật trong DB và nhảy sang trang /quiz/do?exerciseId=...
        String skillLabel = weakestSkill.isBlank() ? "Tổng hợp" : weakestSkill;
        var newExercise = com.jeps.modules.quiz.entity.Exercise.builder()
                .exerciseTitle("Quiz Ôn Bổ Trợ AI (" + lvl + " · " + skillLabel + ")")
                .lessonId(null)
                .ownerUserId(ownerUserId)
                .passingScore(60)
                .status("AI_PRIVATE")
                .totalQuestions(finalQuestionIds.size())
                .build();
        var savedEx = exerciseRepository.save(newExercise);

        int order = 1;
        java.util.List<com.jeps.modules.quiz.entity.ExerciseQuestion> links = new java.util.ArrayList<>();
        for (Long qId : finalQuestionIds) {
            links.add(com.jeps.modules.quiz.entity.ExerciseQuestion.builder()
                    .exerciseId(savedEx.getExerciseId())
                    .questionId(qId)
                    .questionOrder(order++)
                    .build());
        }
        exerciseQuestionRepository.saveAll(links);

        return java.util.Map.of(
                "ok", true,
                "exerciseId", savedEx.getExerciseId(),
                "redirectUrl", "/quiz/do?exerciseId=" + savedEx.getExerciseId(),
                "questionCount", finalQuestionIds.size(),
                "paraphrasedCount", paraphrasedCount,
                "weakestSkill", skillLabel
        );
    }

    /**
     * Lấy bộ Flashcard học viên làm sai/quên (REVIEWING) trong khóa học để ôn tập bổ trợ cuối tuần.
     * Nếu chưa có thẻ REVIEWING nào thì lấy các thẻ chưa thuộc (NEW) trong khóa.
     */
    @PostMapping({"/ai-supplementary-flashcards", "/ai-supplementary-flashcards/"})
    @org.springframework.web.bind.annotation.ResponseBody
    public java.util.Map<String, Object> getAiSupplementaryFlashcards(
            Principal principal,
            @org.springframework.web.bind.annotation.RequestBody(required = false) java.util.Map<String, Object> req) {
        if (principal == null) {
            return java.util.Map.of("ok", false, "message", "Vui lòng đăng nhập để ôn Flashcard bổ trợ.");
        }
        if (flashcardRepository == null) {
            return java.util.Map.of("ok", false, "message", "Hệ thống Flashcard chưa sẵn sàng.");
        }

        Long courseId = null;
        if (req != null && req.get("courseId") != null && !String.valueOf(req.get("courseId")).isBlank()) {
            try {
                courseId = Long.valueOf(String.valueOf(req.get("courseId")));
            } catch (NumberFormatException ignored) {
            }
        }

        LearningScheduleResponse schedule = learningScheduleService.getLearningSchedule(principal.getName(), courseId);
        if (schedule == null || !schedule.isHasPath() || schedule.getCourseId() == null) {
            return java.util.Map.of("ok", false, "message", "Không tìm thấy khóa học để lấy bộ Flashcard.");
        }

        Long flashcardUserId = null;
        if (userRepository != null) {
            flashcardUserId = userRepository.findByUsername(principal.getName())
                    .or(() -> userRepository.findByEmailIgnoreCase(principal.getName()))
                    .map(com.jeps.modules.user.entity.User::getId)
                    .orElse(null);
        }
        var reviewing = flashcardRepository.findReviewingByCourseId(schedule.getCourseId(), flashcardUserId);
        boolean onlyWrongDeck = !reviewing.isEmpty();
        var cards = onlyWrongDeck ? reviewing
                : flashcardRepository.findUnmasteredByCourseId(schedule.getCourseId(), flashcardUserId);
        if (flashcardService != null) {
            flashcardService.applyUserReviewStatuses(cards, flashcardUserId);
        } else {
            for (var f : cards) {
                f.setReviewStatus(onlyWrongDeck ? "REVIEWING" : "NEW");
            }
        }

        java.util.List<java.util.Map<String, Object>> items = new java.util.ArrayList<>();
        for (var f : cards) {
            java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
            m.put("flashcardId", f.getFlashcardId());
            m.put("vocabulary", f.getVocabulary() != null ? f.getVocabulary() : f.getFrontContent());
            m.put("reading", f.getReading() != null ? f.getReading() : "");
            m.put("meaning", f.getMeaning() != null ? f.getMeaning() : f.getBackContent());
            m.put("exampleSentence", f.getExampleSentence() != null ? f.getExampleSentence() : "");
            m.put("reviewStatus", f.getReviewStatus() != null ? f.getReviewStatus() : "NEW");
            items.add(m);
            if (items.size() >= 15) break;
        }

        return java.util.Map.of(
                "ok", true,
                "onlyWrongDeck", onlyWrongDeck,
                "cards", items
        );
    }

    private static String formatDayVi(String day) {
        if (day == null) return "";
        return switch (day.trim().toUpperCase()) {
            case "MONDAY" -> "Thứ 2";
            case "TUESDAY" -> "Thứ 3";
            case "WEDNESDAY" -> "Thứ 4";
            case "THURSDAY" -> "Thứ 5";
            case "FRIDAY" -> "Thứ 6";
            case "SATURDAY" -> "Thứ 7";
            case "SUNDAY" -> "Chủ nhật";
            default -> day;
        };
    }
}
