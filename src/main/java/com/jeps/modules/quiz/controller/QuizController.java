package com.jeps.modules.quiz.controller;

import com.jeps.common.util.CurrentUserSession;
import com.jeps.common.util.HtmlSanitizer;
import com.jeps.modules.auth.model.CustomUserDetails;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.quiz.dto.QuizQuestionDto;
import com.jeps.modules.quiz.dto.QuizResultDto;
import com.jeps.modules.quiz.entity.Exercise;
import com.jeps.modules.quiz.service.QuizService;
import com.jeps.modules.user.repository.UserRepository;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.*;

@Slf4j
@Controller
@RequestMapping("/quiz")
@RequiredArgsConstructor
public class QuizController {

    private final QuizService quizService;
    private final LessonRepository lessonRepository;
    private final UserRepository userRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jeps.modules.course.repository.CourseRegistrationRepository courseRegistrationRepository;

    private Long resolveUserId(CustomUserDetails userDetails, Principal principal, HttpSession session) {
        return CurrentUserSession.resolveUserId(userDetails, principal, session, userRepository);
    }

    private boolean canAccessLessonQuiz(Long userId, Lesson lesson) {
        if (lesson == null || lesson.getCourse() == null || courseRegistrationRepository == null) {
            return true;
        }
        if ("INACTIVE".equalsIgnoreCase(lesson.getStatus())) {
            return false;
        }
        if (lesson.isFreePreview()) {
            return true;
        }
        // FIX-NFR-014: Require PAID/eligible registration (ACTIVE or COMPLETED); block PENDING_PAYMENT, CANCELLED, EXPIRED
        return userId != null && courseRegistrationRepository.existsEligibleByUserIdAndCourseId(userId, lesson.getCourse().getId());
    }

    private boolean isAccessibleExercise(Exercise exercise, Long userId) {
        if (exercise == null) {
            return false;
        }
        if (exercise.getOwnerUserId() != null) {
            return userId != null && exercise.getOwnerUserId().equals(userId);
        }
        String status = exercise.getStatus();
        if ("AI_PRIVATE".equalsIgnoreCase(status)) {
            return false;
        }
        return status == null || status.isBlank()
                || "PUBLISHED".equalsIgnoreCase(status)
                || "ACTIVE".equalsIgnoreCase(status);
    }

    @GetMapping("/do")
    public String doQuiz(
            @RequestParam(required = false) Long lessonId,
            @RequestParam(required = false) Long exerciseId,
            @AuthenticationPrincipal CustomUserDetails userDetails,
            Principal principal,
            HttpSession session,
            Model model
    ) {
        if (lessonId == null && exerciseId == null) {
            return "redirect:/learning/my-courses";
        }

        Long userId = resolveUserId(userDetails, principal, session);
        if (userId == null) {
            String target = exerciseId != null ? "/quiz/do?exerciseId=" + exerciseId : "/quiz/do?lessonId=" + lessonId;
            return "redirect:/auth/login?continue=" + target;
        }

        if (lessonId != null) {
            Lesson requestedLesson = lessonRepository.findById(lessonId).orElse(null);
            if (requestedLesson != null && !canAccessLessonQuiz(userId, requestedLesson)) {
                return requestedLesson.getCourse() != null
                        ? "redirect:/courses/" + requestedLesson.getCourse().getId()
                        : "redirect:/learning/my-courses";
            }
        }

        Exercise exercise;
        if (exerciseId != null) {
            exercise = quizService.getExercise(exerciseId);
        } else {
            exercise = quizService.getOrCreateExerciseForLesson(lessonId);
        }

        if (!isAccessibleExercise(exercise, userId)) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.FORBIDDEN, "Bạn không có quyền truy cập bài tập này.");
        }

        Lesson lesson = (exercise.getLessonId() != null) ? lessonRepository.findById(exercise.getLessonId()).orElse(null) : null;
        if (lesson != null && !canAccessLessonQuiz(userId, lesson)) {
            return lesson.getCourse() != null
                    ? "redirect:/courses/" + lesson.getCourse().getId()
                    : "redirect:/learning/my-courses";
        }

        List<QuizQuestionDto> questions = quizService.getQuestionsForExercise(exercise.getExerciseId());
        if (questions != null) {
            for (QuizQuestionDto q : questions) {
                if (q != null) {
                    q.setContent(HtmlSanitizer.sanitize(q.getContent()));
                    q.setExplanation(HtmlSanitizer.sanitize(q.getExplanation()));
                }
            }
        }
        Course course = (lesson != null) ? lesson.getCourse() : null;

        model.addAttribute("exercise", exercise);
        model.addAttribute("questions", questions);
        model.addAttribute("totalQuestions", questions.size());
        model.addAttribute("lesson", lesson);
        model.addAttribute("course", course);
        model.addAttribute("activeMenu", "my-courses");

        return "pages/quiz/do-quiz";
    }

    /**
     * Submit quiz answers and grade
     */
    @PostMapping("/submit")
    public String submitQuiz(
            @RequestParam("exerciseId") Long exerciseId,
            @RequestParam Map<String, String> allParams,
            @AuthenticationPrincipal CustomUserDetails userDetails,
            Principal principal,
            HttpSession session
    ) {
        Long userId = resolveUserId(userDetails, principal, session);
        if (userId == null) {
            return "redirect:/auth/login?continue=/quiz/do?exerciseId=" + exerciseId;
        }

        Exercise ex = quizService.getExercise(exerciseId);
        if (!isAccessibleExercise(ex, userId)) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.FORBIDDEN, "Bạn không có quyền nộp bài tập này.");
        }
        if (courseRegistrationRepository != null && ex != null && ex.getLessonId() != null) {
            Lesson lesson = lessonRepository.findById(ex.getLessonId()).orElse(null);
            if (lesson != null && !canAccessLessonQuiz(userId, lesson)) {
                throw new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.FORBIDDEN, "Bạn cần đăng ký và thanh toán hoàn tất khóa học để nộp bài tập này.");
            }
        }

        // Parse answers from inputs named: "answer_{questionId}"
        Map<Long, String> answers = new HashMap<>();
        for (Map.Entry<String, String> entry : allParams.entrySet()) {
            String key = entry.getKey();
            if (key.startsWith("answer_")) {
                try {
                    Long qId = Long.parseLong(key.substring(7));
                    answers.put(qId, entry.getValue());
                } catch (NumberFormatException ignored) {}
            }
        }

        log.info("Submitting quiz for exerciseId: {}, userId: {}, answers count: {}", exerciseId, userId, answers.size());
        QuizResultDto result = quizService.submitQuiz(exerciseId, userId, answers);
        return "redirect:/quiz/result/" + result.getResultId();
    }

    /**
     * Nộp bài luyện tập ngay trong trang học bài (AJAX). Body: {"exerciseId": 1, "answers": {"<questionId>": "<nhãn đáp án>"}}.
     * Lưu kết quả giống /quiz/submit và trả về tóm tắt điểm để trang tự hiển thị.
     */
    @PostMapping(value = "/api/submit", produces = org.springframework.http.MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public org.springframework.http.ResponseEntity<Map<String, Object>> submitQuizJson(
            @RequestBody Map<String, Object> body,
            @AuthenticationPrincipal CustomUserDetails userDetails,
            Principal principal,
            HttpSession session) {
        Long userId = resolveUserId(userDetails, principal, session);
        if (userId == null) {
            return org.springframework.http.ResponseEntity.status(401)
                    .body(Map.of("message", "Vui lòng đăng nhập để nộp bài."));
        }

        Long exerciseId = toLong(body == null ? null : body.get("exerciseId"));
        if (exerciseId == null) {
            return org.springframework.http.ResponseEntity.badRequest().body(Map.of("message", "Thiếu mã bài tập."));
        }

        Exercise exercise;
        try {
            exercise = quizService.getExercise(exerciseId);
        } catch (IllegalArgumentException ex) {
            return org.springframework.http.ResponseEntity.status(404).body(Map.of("message", "Không tìm thấy bài tập."));
        }
        if (exercise != null && exercise.getLessonId() != null) {
            Lesson lesson = lessonRepository.findById(exercise.getLessonId()).orElse(null);
            if (lesson != null && !canAccessLessonQuiz(userId, lesson)) {
                return org.springframework.http.ResponseEntity.status(403)
                        .body(Map.of("message", "Bạn cần đăng ký khóa học để nộp bài tập này."));
            }
        }

        Map<Long, String> answers = new HashMap<>();
        if (body.get("answers") instanceof Map<?, ?> rawAnswers) {
            for (Map.Entry<?, ?> entry : rawAnswers.entrySet()) {
                Long questionId = toLong(entry.getKey());
                if (questionId != null && entry.getValue() != null && !String.valueOf(entry.getValue()).isBlank()) {
                    answers.put(questionId, String.valueOf(entry.getValue()).trim());
                }
            }
        }

        QuizResultDto result = quizService.submitQuiz(exerciseId, userId, answers);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("resultId", result.getResultId());
        response.put("correctCount", result.getCorrectCount());
        response.put("totalQuestions", result.getTotalQuestions());
        response.put("percentage", result.getPercentage());
        response.put("passed", result.isPassed());
        return org.springframework.http.ResponseEntity.ok(response);
    }

    private static Long toLong(Object value) {
        if (value == null) return null;
        if (value instanceof Number number) return number.longValue();
        try {
            return Long.parseLong(String.valueOf(value).trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    /**
     * View quiz result and question review with explanations
     */
    @GetMapping("/result/{resultId}")
    public String viewResult(@PathVariable Long resultId,
                             @AuthenticationPrincipal CustomUserDetails userDetails,
                             Principal principal,
                             HttpSession session,
                             Model model) {
        Long userId = resolveUserId(userDetails, principal, session);
        if (userId == null) {
            return "redirect:/auth/login?continue=/quiz/result/" + resultId;
        }

        QuizResultDto result;
        try {
            result = quizService.getResult(resultId);
        } catch (IllegalArgumentException ex) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.NOT_FOUND, ex.getMessage());
        }
        if (!userId.equals(result.getUserId())) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.FORBIDDEN, "Bạn không có quyền xem kết quả này.");
        }

        Lesson lesson = (result.getLessonId() != null) ? lessonRepository.findById(result.getLessonId()).orElse(null) : null;
        Course course = (lesson != null) ? lesson.getCourse() : null;

        if (result.getQuestions() != null) {
            for (var q : result.getQuestions()) {
                if (q != null) {
                    q.setContent(HtmlSanitizer.sanitize(q.getContent()));
                    q.setExplanation(HtmlSanitizer.sanitize(q.getExplanation()));
                }
            }
        }

        model.addAttribute("result", result);
        model.addAttribute("lesson", lesson);
        model.addAttribute("course", course);
        model.addAttribute("activeMenu", "my-courses");

        return "pages/quiz/result";
    }
}
