package com.jeps.modules.course.controller;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.common.util.CurrentUserSession;
import com.jeps.modules.aisupplementary.service.LearnerVisibleLessons;
import com.jeps.modules.course.service.CourseAccess;
import com.jeps.modules.exam.dto.ExamHistoryDto;
import com.jeps.modules.course.dto.CourseRegistrationRequest;
import com.jeps.modules.course.dto.RecommendedCourseItem;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.CourseRegistration;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.course.repository.CourseRegistrationRepository;
import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.flashcard.entity.Flashcard;
import com.jeps.modules.flashcard.repository.FlashcardRepository;
import com.jeps.modules.manager.lessons.dto.LessonDtos.LessonStudyView;
import com.jeps.modules.manager.lessons.service.LessonDetailService;
import com.jeps.modules.course.service.CourseRecommendationService;
import com.jeps.modules.course.service.CourseRegistrationService;
import com.jeps.modules.course.service.CourseService;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import com.jeps.modules.course.service.CoursePriceCalculator;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.security.Principal;
import java.util.*;

@Slf4j
@Controller
@RequestMapping("/learning")
@RequiredArgsConstructor
public class LearnerCourseController {

    private static final ObjectMapper ROADMAP_JSON = new ObjectMapper();

    private final CourseService courseService;
    private final CoursePriceCalculator priceCalculator;
    private final CourseRegistrationService registrationService;
    private final CourseRecommendationService recommendationService;
    private final UserRepository userRepository;
    private final LessonRepository lessonRepository;
    private final CourseRegistrationRepository courseRegistrationRepository;
    private final FlashcardRepository flashcardRepository;
    private final com.jeps.modules.aisupplementary.service.LessonProgressService lessonProgressService;
    private final com.jeps.modules.exam.service.ExamService examService;
    private final LessonDetailService lessonDetailService;
    private final com.jeps.modules.quiz.service.QuizService quizService;
    private final com.jeps.modules.manager.lessons.service.LessonService managerLessonService;
    private final com.jeps.modules.flashcard.service.FlashcardService flashcardService;

    /**
     * Helper to get active learner from Security Principal or Session.
     */
    private User getCurrentLearner(Principal principal, HttpSession session) {
        User user = CurrentUserSession.resolveSessionUser(principal, session, userRepository, true);
        if (user != null) {
            return user;
        }
        throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.UNAUTHORIZED, "Vui lòng đăng nhập để tiếp tục");
    }

    /**
     * Kết quả nộp gần nhất của learner cho từng bài luyện tập trong bài học (key = exerciseId),
     * để trang học bài biết learner đã làm bài hay chưa và hiển thị lại kết quả, chi tiết bài làm.
     */
    private Map<Long, Map<String, Object>> buildPracticeLastResults(LessonStudyView studyView, Long learnerId) {
        Map<Long, Map<String, Object>> results = new LinkedHashMap<>();
        if (studyView == null || studyView.practiceQuizzes() == null || learnerId == null) {
            return results;
        }
        for (var practiceQuiz : studyView.practiceQuizzes()) {
            if (practiceQuiz == null || practiceQuiz.exercise() == null || practiceQuiz.exercise().getQuizId() == null) {
                continue;
            }
            Long exerciseId = practiceQuiz.exercise().getQuizId();
            try {
                com.jeps.modules.quiz.dto.QuizResultDto latest = quizService.getLatestResultSummary(exerciseId, learnerId);
                if (latest == null) {
                    continue;
                }
                Map<String, String> answers = new LinkedHashMap<>();
                for (var question : latest.getQuestions()) {
                    String selected = question.getUserSelectedLabel();
                    if (question.getQuestionId() != null && selected != null && !selected.isBlank()
                            && !"NONE".equalsIgnoreCase(selected)) {
                        answers.put(String.valueOf(question.getQuestionId()), selected);
                    }
                }
                Map<String, Object> summary = new LinkedHashMap<>();
                summary.put("correctCount", latest.getCorrectCount());
                summary.put("totalQuestions", latest.getTotalQuestions());
                summary.put("percentage", latest.getPercentage());
                summary.put("passed", latest.isPassed());
                summary.put("answers", answers);
                results.put(exerciseId, summary);
            } catch (Exception exception) {
                log.warn("Could not load latest practice result for exercise {}", exerciseId, exception);
            }
        }
        return results;
    }

    /**
     * Đăng ký được phép học (cùng điều kiện với CourseRegistrationRepository.existsEligibleByUserIdAndCourseId:
     * trạng thái ACTIVE hoặc COMPLETED), kiểm tra trên bản ghi đã tải để khỏi truy vấn thêm.
     */
    private static boolean isEligibleRegistration(CourseRegistration registration) {
        if (registration == null || registration.getStatus() == null) {
            return false;
        }
        String status = registration.getStatus().trim();
        return "ACTIVE".equalsIgnoreCase(status) || "COMPLETED".equalsIgnoreCase(status);
    }

    private int syncRegistrationProgress(CourseRegistration registration, int completedCount, int totalLessons,
            boolean hasRecordedProgress) {
        int progress = (registration != null && registration.getProgressPercent() != null)
                ? registration.getProgressPercent()
                : 0;
        boolean alreadyCompleted = progress >= 100
                || (registration != null && "COMPLETED".equalsIgnoreCase(registration.getStatus()));
        int calculatedPercent = totalLessons > 0
                ? (completedCount >= totalLessons
                        ? 100
                        : Math.min(99, (int) Math.round((completedCount * 100.0) / totalLessons)))
                : 0;
        int effectiveProgress = alreadyCompleted
                ? 100
                : (hasRecordedProgress ? calculatedPercent : Math.max(progress, calculatedPercent));
        if (registration != null && (registration.getProgressPercent() == null
                || !Objects.equals(registration.getProgressPercent(), effectiveProgress))) {
            registration.setProgressPercent(effectiveProgress);
            if (effectiveProgress >= 100) {
                registration.setStatus("COMPLETED");
            }
            courseRegistrationRepository.saveAndFlush(registration);
        }
        return effectiveProgress;
    }

    /**
     * UC: View Lesson List
     */
    @GetMapping({ "/lessons", "/courses/{courseId}/lessons" })
    public String viewLessonList(
            @PathVariable(required = false) Long courseId,
            Principal principal,
            HttpSession session,
            Model model,
            RedirectAttributes redirectAttributes) {

        if (courseId != null) {
            return "redirect:/courses/" + courseId;
        }
        User learner = getCurrentLearner(principal, session);
        List<CourseRegistration> registrations = registrationService.getUserRegistrations(learner.getId());
        if (!registrations.isEmpty() && registrations.get(0).getCourse() != null) {
            return "redirect:/courses/" + registrations.get(0).getCourse().getId();
        }
        return "redirect:/learning/my-courses";
    }

    /**
     * UC: Study Lesson
     */
    @GetMapping({ "/lessons/{lessonId}", "/courses/{courseId}/lessons/{lessonId}" })
    public String studyLesson(
            @PathVariable Long lessonId,
            @PathVariable(required = false) Long courseId,
            Principal principal,
            HttpServletRequest request,
            HttpSession session,
            Model model,
            RedirectAttributes redirectAttributes) {

        User learner = getCurrentLearner(principal, session);
        Lesson lesson = lessonRepository.findById(lessonId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy bài học có ID: " + lessonId));
        Course course = (lesson.getCourse() != null)
                ? courseService.getCourseById(lesson.getCourse().getId())
                : null;
        if (course == null && lesson.getCourse() != null) {
            course = lesson.getCourse();
        }
        if (course == null) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.NOT_FOUND);
        }
        if (courseId != null && !courseId.equals(course.getId())) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.NOT_FOUND);
        }
        // Chặn quyền truy cập bài học nếu học viên chưa đăng ký khóa học (ngoại trừ bài học cho phép học thử).
        // Tải bản ghi đăng ký 1 lần và dùng lại cho kiểm tra quyền + tiến độ (trước đây truy vấn lại nhiều lần).
        CourseRegistration registration = registrationService.getRegistration(learner.getId(), course.getId());
        boolean isEnrolled = isEligibleRegistration(registration);
        if (!isEnrolled && !CourseAccess.isPublic(course)) return "redirect:/courses";
        if (CourseAccess.isDraft(course)) return "redirect:/courses/" + course.getId();
        if (!LearnerVisibleLessons.isVisible(lesson)) {
            redirectAttributes.addFlashAttribute("errorMessage", "Bài học này hiện đang tạm ẩn.");
            return "redirect:/courses/" + course.getId();
        }
        if (!isEnrolled) {
            if (registration != null
                    && CourseRegistration.STATUS_PENDING_PAYMENT.equalsIgnoreCase(registration.getStatus())) {
                redirectAttributes.addFlashAttribute("errorMessage",
                        "Khóa học này đang chờ thanh toán. Vui lòng hoàn tất thanh toán để tiếp tục!");
                return "redirect:/learning/courses/" + course.getId() + "/register";
            }
            boolean isFree = lesson.isFreePreview();
            if (!isFree) {
                redirectAttributes.addFlashAttribute("errorMessage",
                        "Bạn chưa đăng ký khóa học này. Vui lòng đăng ký khóa học để truy cập bài học!");
                return "redirect:/courses/" + course.getId();
            }
        }

        List<Lesson> allCourseLessons = courseService.getCourseLessons(course.getId());
        List<Lesson> courseLessons = LearnerVisibleLessons.filter(allCourseLessons);
        Map<String, List<Lesson>> groupedLessons = courseService.groupLessonsBySection(courseLessons);

        // Find prev and next lesson
        int currentIdx = -1;
        for (int i = 0; i < courseLessons.size(); i++) {
            if (courseLessons.get(i).getId().equals(lesson.getId())) {
                currentIdx = i;
                break;
            }
        }
        Lesson prevLesson = (currentIdx > 0) ? courseLessons.get(currentIdx - 1) : null;
        Lesson nextLesson = (currentIdx >= 0 && currentIdx < courseLessons.size() - 1)
                ? courseLessons.get(currentIdx + 1)
                : null;

        // Progress: dùng danh sách bài + đăng ký đã tải ở trên, không tải lại từ database
        Set<Long> completedLessonIds = isEnrolled
                ? lessonProgressService.getCompletedLessonIds(learner.getId(), course.getId(), allCourseLessons, registration)
                : new HashSet<>();
        int completedLessonsCount = Math.min(completedLessonIds.size(), courseLessons.size());
        int effectiveProgress = syncRegistrationProgress(
                registration, completedLessonsCount, courseLessons.size(), !completedLessonIds.isEmpty());

        String learningRoomReferer = resolveLearningRoomRefererPath(request, lesson.getId());

        // Enforce the course exam gate for an incomplete exam lesson
        // before this lesson, require taking it first
        for (int i = 0; i < currentIdx; i++) {
            Lesson prev = courseLessons.get(i);
            if (prev.isExam() && prev.getExamId() != null) {
                boolean prevDone = completedLessonIds.contains(prev.getId());
                if (!prevDone) {
                    var prereq = examService.checkExamPrerequisites(prev.getExamId(), learner.getId());
                    if (prereq != null && !prereq.isUnlocked()) {
                        redirectAttributes.addFlashAttribute("errorMessage", prereq.getMessage());
                        return "redirect:" + (learningRoomReferer != null
                                ? learningRoomReferer
                                : "/courses/" + course.getId());
                    }
                    return "redirect:/exams/" + prev.getExamId() + "/take";
                }
            }
        }

        // If the requested lesson itself is an exam, check
        // prerequisites before allowing entry
        if (lesson.isExam()) {
            Long targetExamId = lesson.getExamId();
            if (targetExamId != null) {
                var prereq = examService.checkExamPrerequisites(targetExamId, learner.getId());
                if (prereq != null && !prereq.isUnlocked()) {
                    redirectAttributes.addFlashAttribute("errorMessage", prereq.getMessage());
                    return "redirect:" + (learningRoomReferer != null
                            ? learningRoomReferer
                            : "/learning/courses/" + course.getId() + "/lessons");
                }
                return "redirect:/exams/" + targetExamId + "/take";
            }
            redirectAttributes.addFlashAttribute("errorMessage", "Bài thi chưa được gắn đề.");
            return "redirect:/courses/" + course.getId();
        }

        // Skill study view from LessonDetailService (Kanji, Grammar, Vocab, Reading,
        // Listening details). Đã gồm flashcard của bài nên dùng lại, không truy vấn lần nữa.
        LessonStudyView studyView = null;
        try {
            studyView = lessonDetailService.buildLessonStudyView(lesson.getId());
        } catch (Exception exception) {
            log.warn("Could not build lesson study view for lesson {}", lessonId, exception);
        }
        List<Flashcard> lessonFlashcards = studyView != null && studyView.flashcards() != null
                ? studyView.flashcards()
                : flashcardRepository.findByLessonId(lesson.getId());
        // Chỉ lấy thẻ chính thức của bài (thẻ không người tạo hoặc do Manager/Admin tạo), bỏ thẻ cá nhân học viên tự
        // gắn vào bài; rồi gán trạng thái ghi nhớ của chính học viên này (1 truy vấn).
        Long learnerId = learner.getId();
        lessonFlashcards = lessonFlashcards.stream()
                .filter(card -> !card.isPersonalCard())
                .collect(java.util.stream.Collectors.toList());
        flashcardService.applyUserReviewStatuses(lessonFlashcards, learnerId);

        Set<Long> unlockedExamIds = new HashSet<>();
        Map<Long, com.jeps.modules.exam.dto.ExamPrerequisiteResult> examPrereqMap = new HashMap<>();
        CourseViewHelper.populateExamPrerequisites(
                examService,
                learner.getId(),
                courseLessons,
                null,
                null,
                unlockedExamIds,
                examPrereqMap);

        model.addAttribute("learner", learner);
        model.addAttribute("lesson", lesson);
        model.addAttribute("studyView", studyView);
        model.addAttribute("practiceLastResults", buildPracticeLastResults(studyView, learner.getId()));
        model.addAttribute("course", course);
        model.addAttribute("courseLessons", courseLessons);
        model.addAttribute("groupedLessons", groupedLessons);
        model.addAttribute("sectionSkillGroups",
                CourseViewHelper.buildSectionSkillGroups(
                        managerLessonService, groupedLessons, completedLessonIds, completedLessonsCount, lesson.getId(), course.getId()));
        model.addAttribute("currentLessonIndex", currentIdx + 1);
        model.addAttribute("totalLessonsCount", courseLessons.size());
        model.addAttribute("completedLessonsCount", completedLessonsCount);
        model.addAttribute("completedLessonIds", completedLessonIds);
        Set<Long> midtermLockedLessonIds = new HashSet<>();
        Map<Long, String> midtermLockMessages = new HashMap<>();
        CourseViewHelper.populateMidtermLockedLessons(courseLessons, completedLessonIds, midtermLockedLessonIds, midtermLockMessages);

        model.addAttribute("unlockedExamIds", unlockedExamIds);
        model.addAttribute("examPrereqMap", examPrereqMap);
        model.addAttribute("midtermLockedLessonIds", midtermLockedLessonIds);
        model.addAttribute("midtermLockMessages", midtermLockMessages);
        model.addAttribute("progressPercent", effectiveProgress);
        model.addAttribute("prevLesson", prevLesson);
        model.addAttribute("nextLesson", nextLesson);
        model.addAttribute("lessonFlashcards", lessonFlashcards);
        model.addAttribute("registration", registration);
        model.addAttribute("activeMenu", "my-courses");
        return "pages/learning/lesson-study";
    }

    private String resolveLearningRoomRefererPath(HttpServletRequest request, Long requestedLessonId) {
        if (request == null) {
            return null;
        }
        String referer = request.getHeader("Referer");
        if (referer == null || referer.isBlank()) {
            return null;
        }
        try {
            String path = java.net.URI.create(referer).getPath();
            if (path != null && path.matches("^/learning/(courses/\\d+/)?lessons/\\d+$")) {
                if (requestedLessonId != null && path.endsWith("/lessons/" + requestedLessonId)) {
                    return null;
                }
                return path;
            }
        } catch (IllegalArgumentException ignored) {
        }
        return null;
    }

    /**
     * Mark Lesson as Completed
     */
    @PostMapping("/lessons/{lessonId}/complete")
    public String completeLesson(
            @PathVariable Long lessonId,
            Principal principal,
            HttpSession session,
            RedirectAttributes redirectAttributes) {

        User learner = getCurrentLearner(principal, session);
        Lesson lesson = lessonRepository.findById(lessonId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy bài học có ID: " + lessonId));
        Course course = (lesson.getCourse() != null)
                ? courseService.getCourseById(lesson.getCourse().getId())
                : null;
        if (course == null && lesson.getCourse() != null) {
            course = lesson.getCourse();
        }

        // Chặn quyền hoàn thành bài học nếu học viên chưa đăng ký khóa học
        boolean isEnrolled = (course != null) && registrationService.isUserEnrolled(learner.getId(), course.getId());
        if (!isEnrolled && !CourseAccess.isPublic(course)) return "redirect:/courses";
        if (CourseAccess.isDraft(course)) {
            redirectAttributes.addFlashAttribute("errorMessage", "Khóa học đang được bảo trì.");
            return "redirect:/courses/" + course.getId();
        }
        if (!isEnrolled) {
            CourseRegistration registration = course != null
                    ? registrationService.getRegistration(learner.getId(), course.getId())
                    : null;
            if (registration != null
                    && CourseRegistration.STATUS_PENDING_PAYMENT.equalsIgnoreCase(registration.getStatus())) {
                redirectAttributes.addFlashAttribute("errorMessage",
                        "Khóa học này đang chờ thanh toán. Vui lòng hoàn tất thanh toán để tiếp tục!");
                return "redirect:/learning/courses/" + course.getId() + "/register";
            }
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Bạn chưa đăng ký khóa học này. Vui lòng đăng ký khóa học để ghi nhận tiến độ!");
            return "redirect:/courses/" + (course != null ? course.getId() : 1);
        }

        List<Lesson> courseLessons = LearnerVisibleLessons.filter(courseService.getCourseLessons(course.getId()));
        int currentIdx = -1;
        for (int i = 0; i < courseLessons.size(); i++) {
            if (courseLessons.get(i).getId().equals(lesson.getId())) {
                currentIdx = i;
                break;
            }
        }

        if (currentIdx < 0 || !LearnerVisibleLessons.isVisible(lesson)) {
            redirectAttributes.addFlashAttribute("errorMessage", "Bài học này hiện đang tạm ẩn.");
            return "redirect:/courses/" + course.getId();
        }
        if (lesson.isExam()) {
            redirectAttributes.addFlashAttribute("errorMessage", "Bạn cần làm và đạt bài thi để hoàn thành bài này.");
            return "redirect:/learning/lessons/" + lessonId;
        }
        Set<Long> locked = new HashSet<>();
        Map<Long, String> messages = new HashMap<>();
        CourseViewHelper.populateMidtermLockedLessons(courseLessons,
                lessonProgressService.getCompletedLessonIds(learner.getId(), course.getId()), locked, messages);
        if (locked.contains(lessonId)) {
            redirectAttributes.addFlashAttribute("errorMessage", messages.get(lessonId));
            return "redirect:/courses/" + course.getId();
        }

        // Bài luyện tập: chỉ được tính là đã học khi đã nộp bài luyện tập với kết quả đạt.
        boolean practicePassed;
        try {
            practicePassed = quizService.hasPassedRequiredPractice(lesson.getId(), learner.getId());
        } catch (Exception e) {
            log.warn("Could not check practice result for userId={}, lessonId={}: {}",
                    learner.getId(), lesson.getId(), e.getMessage());
            practicePassed = false;
        }
        if (!practicePassed) {
            // Không đánh dấu hoàn thành, nhưng vẫn cho learner chuyển sang bài kế tiếp.
            redirectAttributes.addFlashAttribute("warningMessage",
                    "Bạn cần nộp bài luyện tập và đạt điểm yêu cầu thì bài \"" + lesson.getTitle() + "\" mới được tính là đã học.");
            if (currentIdx >= 0 && currentIdx < courseLessons.size() - 1) {
                return "redirect:/learning/lessons/" + courseLessons.get(currentIdx + 1).getId();
            }
            return "redirect:/courses/" + course.getId();
        }

        // Record granular lesson completion in Learning Schedule & synchronize course
        // registration progress
        try {
            if (!lessonProgressService.markLessonCompleted(learner.getId(), course.getId(), lesson.getId())) {
                redirectAttributes.addFlashAttribute("warningMessage",
                        "Bạn cần đăng ký và thanh toán khóa học trước khi tiếp tục.");
                return "redirect:/learning/courses/" + course.getId() + "/register";
            }
        } catch (Exception e) {
            log.warn("Could not mark granular lesson completion for userId={}, lessonId={}: {}",
                    learner.getId(), lesson.getId(), e.getMessage());
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Không thể cập nhật tiến độ bài học. Vui lòng thử lại.");
            return "redirect:/learning/lessons/" + lesson.getId();
        }

        redirectAttributes.addFlashAttribute("successMessage",
                "Chúc mừng bạn đã hoàn thành bài học: " + lesson.getTitle() + "!");

        if (currentIdx >= 0 && currentIdx < courseLessons.size() - 1) {
            Lesson next = courseLessons.get(currentIdx + 1);
            return "redirect:/learning/lessons/" + next.getId();
        } else {
            return "redirect:/courses/" + course.getId();
        }
    }

    /**
     * Unified Course Catalog: Redirect to the unified /courses page
     */
    @GetMapping("/courses")
    public String learnerCourseList(
            @RequestParam(required = false) String level,
            @RequestParam(required = false) String keyword) {
        String lvl = (level != null && !"ALL".equalsIgnoreCase(level)) ? level : "";
        String kw = keyword != null ? keyword : "";
        if (!lvl.isBlank() && !kw.isBlank()) {
            return "redirect:/courses?level=" + lvl + "&q=" + kw;
        } else if (!lvl.isBlank()) {
            return "redirect:/courses?level=" + lvl;
        } else if (!kw.isBlank()) {
            return "redirect:/courses?q=" + kw;
        }
        return "redirect:/courses";
    }

    /**
     * Unified Course Detail Screen: Redirect to unified /courses/{id}
     */
    @GetMapping("/courses/{id}")
    public String learnerCourseDetail(@PathVariable Long id) {
        return "redirect:/courses/" + id;
    }

    /**
     * UC-18: View Recommended Course
     */
    @GetMapping("/courses/recommended")
    public String viewRecommendedCourses(Principal principal, HttpSession session, Model model) {
        User learner = getCurrentLearner(principal, session);
        if (learner != null && learner.getId() != null && userRepository != null) {
            learner = userRepository.findById(learner.getId()).orElse(learner);
            if (session != null) {
                session.setAttribute("CACHED_RESOLVED_USER", learner);
            }
        }
        com.jeps.modules.course.dto.ExamRecommendationDto examRecommendation = null;
        Long placementResultId = null;
        try {
            placementResultId = ExamHistoryDto.latestPlacementResultId(examService.getLearnerExamHistory(learner.getId()));
            if (placementResultId != null) {
                var fullResult = examService.getHistoricalResult(placementResultId, learner.getId());
                if (fullResult != null) {
                    examRecommendation = recommendationService.getRecommendationsFromExamResult(
                            fullResult, learner.getId(), learner.getTargetJlptLevel(), "NO", fullResult.getJlptLevel());
                }
            }
        } catch (Exception ex) {
            log.warn("Could not load placement-based recommendation for learner {}: {}", learner.getId(),
                    ex.getMessage());
        }

        boolean hasCourseProgress = registrationService.getUserRegistrations(learner.getId()).stream()
                .anyMatch(r -> r.getProgressPercent() != null && r.getProgressPercent() > 0);
        boolean hasPlacementExam = placementResultId != null;
        boolean canGenerateRoadmap = hasPlacementExam || hasCourseProgress;

        List<Course> otherCourses = recommendationService.getOtherAvailableCourses(learner.getId());

        model.addAttribute("learner", learner);
        String saved = learner.getAiRoadmapJson();
        if (saved != null && !saved.isBlank() && canGenerateRoadmap) {
            if (matchesRoadmapSource(saved, placementResultId)) {
                model.addAttribute("savedRoadmapJson", saved);
            } else {
                model.addAttribute("roadmapNeedsRefresh", true);
            }
        }
        model.addAttribute("examRecommendation", examRecommendation);
        model.addAttribute("canGenerateRoadmap", canGenerateRoadmap);
        model.addAttribute("otherCourses", otherCourses);
        model.addAttribute("levels", List.of("N5", "N4", "N3", "N2", "N1"));
        model.addAttribute("activeMenu", "recommended");
        return "pages/learning/recommended-courses";
    }

    private boolean matchesRoadmapSource(String saved, Long placementResultId) {
        try {
            var roadmap = ROADMAP_JSON.readTree(saved);
            if (placementResultId != null) {
                return placementResultId.toString().equals(roadmap.path("placementResultId").asText());
            }
            // Lộ trình dựa trên tiến độ khóa học không có kết quả thi đầu vào.
            return !roadmap.hasNonNull("placementResultId") && !roadmap.hasNonNull("placementLevel");
        } catch (JsonProcessingException ex) {
            return false;
        }
    }

    /**
     * UC-19: Register for Course Screen
     */
    @GetMapping("/courses/{id}/register")
    public String registerCoursePage(
            @PathVariable Long id,
            Principal principal,
            HttpSession session,
            Model model,
            RedirectAttributes redirectAttributes) {

        User learner = getCurrentLearner(principal, session);
        Course course;
        try {
            course = courseService.getCourseById(id);
        } catch (NoSuchElementException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", "Không tìm thấy khóa học yêu cầu.");
            return "redirect:/courses";
        }

        if (!CourseAccess.isPublic(course)) {
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Khóa học này hiện chưa được xuất bản hoặc đã lưu trữ, không thể đăng ký.");
            return "redirect:/courses";
        }

        CourseRegistration existingRegistration = registrationService.getRegistration(learner.getId(), course.getId());
        if (registrationService.isUserEnrolled(learner.getId(), course.getId())) {
            redirectAttributes.addFlashAttribute("warningMessage",
                    "Bạn đã đăng ký khóa học này trước đó. Dưới đây là thông tin chi tiết khóa học của bạn.");
            return "redirect:/courses/" + id;
        }

        if (existingRegistration != null
                && !CourseRegistration.STATUS_PENDING_PAYMENT.equalsIgnoreCase(existingRegistration.getStatus())) {
            redirectAttributes.addFlashAttribute("warningMessage",
                    "Đăng ký khóa học hiện không thể tiếp tục. Vui lòng liên hệ hỗ trợ.");
            return "redirect:/courses/" + id;
        }

        java.math.BigDecimal finalPrice = priceCalculator.calculateFinalPrice(course);
        boolean freeCourse = finalPrice.signum() == 0;
        if (!model.containsAttribute("registrationRequest")) {
            CourseRegistrationRequest request = CourseRegistrationRequest.builder()
                    .courseId(course.getId())
                    .fullName(learner.getFullName())
                    .email(learner.getEmail())
                    .phone(learner.getPhone())
                    .paymentMethod(freeCourse ? "FREE" : "SEPAY")
                    .termsAccepted(true)
                    .build();
            model.addAttribute("registrationRequest", request);
        }

        model.addAttribute("learner", learner);
        model.addAttribute("course", course);
        model.addAttribute("finalCoursePrice", finalPrice);
        model.addAttribute("isFreeCourse", freeCourse);
        model.addAttribute("activeMenu", "courses");
        return "pages/learning/register-course";
    }

    /**
     * UC-19: Process Register for Course
     */
    @PostMapping("/courses/{id}/register")
    public String handleRegisterCourse(
            @PathVariable Long id,
            @Valid @ModelAttribute("registrationRequest") CourseRegistrationRequest request,
            BindingResult bindingResult,
            Principal principal,
            HttpSession session,
            Model model,
            RedirectAttributes redirectAttributes) {

        User learner = getCurrentLearner(principal, session);
        Course course = courseService.getCourseById(id);
        request.setCourseId(id);

        if (bindingResult.hasErrors()) {
            model.addAttribute("learner", learner);
            model.addAttribute("course", course);
            java.math.BigDecimal finalPrice = priceCalculator.calculateFinalPrice(course);
            model.addAttribute("finalCoursePrice", finalPrice);
            model.addAttribute("isFreeCourse", finalPrice.signum() == 0);
            model.addAttribute("activeMenu", "courses");
            return "pages/learning/register-course";
        }

        try {
            java.math.BigDecimal finalPrice = priceCalculator.calculateFinalPrice(course);
            if (finalPrice.signum() == 0) {
                registrationService.registerCourse(learner.getId(), request);
            } else {
                CourseRegistration pendingRegistration = registrationService.createPendingRegistration(learner.getId(),
                        request);
                return "redirect:/checkout/" + id + "?registrationId=" + pendingRegistration.getId();
            }
            redirectAttributes.addFlashAttribute("successMessage",
                    "Chúc mừng bạn đã đăng ký thành công khóa học: " + course.getTitle()
                            + "! Bạn có thể bắt đầu bài học ngay bây giờ.");
            return "redirect:/courses/" + id;
        } catch (IllegalStateException ex) {
            redirectAttributes.addFlashAttribute("warningMessage", ex.getMessage());
            return CourseAccess.isPublic(course) ? "redirect:/courses/" + id : "redirect:/courses";
        } catch (Exception ex) {
            log.error("Failed to register course ID: {} for user ID: {}", id, learner.getId(), ex);
            model.addAttribute("errorMessage",
                    "Đã có lỗi xảy ra trong quá trình đăng ký khóa học. Vui lòng thử lại sau.");
            model.addAttribute("learner", learner);
            model.addAttribute("course", course);
            java.math.BigDecimal finalPrice = priceCalculator.calculateFinalPrice(course);
            model.addAttribute("finalCoursePrice", finalPrice);
            model.addAttribute("isFreeCourse", finalPrice.signum() == 0);
            model.addAttribute("activeMenu", "courses");
            return "pages/learning/register-course";
        }
    }

    /**
     * Learner My Courses
     */
    @GetMapping("/my-courses")
    public String myCourses(Principal principal, HttpSession session, Model model) {
        User learner = getCurrentLearner(principal, session);
        List<CourseRegistration> registrations = registrationService.getUserRegistrations(learner.getId());
        courseService.populateVisibleLessonCounts(
                registrations.stream().map(CourseRegistration::getCourse).toList());

        long inProgressCount = registrations.stream()
                .filter(r -> !"COMPLETED".equalsIgnoreCase(r.getStatus())
                        && (r.getProgressPercent() == null || r.getProgressPercent() < 100))
                .count();

        long completedCount = registrations.stream()
                .filter(r -> "COMPLETED".equalsIgnoreCase(r.getStatus())
                        || (r.getProgressPercent() != null && r.getProgressPercent() == 100))
                .count();

        model.addAttribute("learner", learner);
        model.addAttribute("registrations", registrations);
        model.addAttribute("totalCount", registrations.size());
        model.addAttribute("inProgressCount", inProgressCount);
        model.addAttribute("completedCount", completedCount);
        model.addAttribute("activeMenu", "my-courses");
        return "pages/learning/my-courses";
    }

    private boolean ensureCourseAccess(Long userId, Course course) {
        if (registrationService.isUserEnrolled(userId, course.getId())) {
            return true;
        }
        return registrationService.ensureFreeRegistrationForAccess(userId, course.getId()).isPresent();
    }
}
