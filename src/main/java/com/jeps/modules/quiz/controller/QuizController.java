package com.jeps.modules.quiz.controller;

import com.jeps.common.util.CurrentUserSession;
import com.jeps.common.util.HtmlSanitizer;
import com.jeps.modules.auth.model.CustomUserDetails;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.course.service.CourseAccess;
import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.quiz.dto.QuizQuestionDto;
import com.jeps.modules.quiz.dto.QuizResultDto;
import com.jeps.modules.quiz.entity.Quiz;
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

    private String deniedLessonRedirect(Long userId, Lesson lesson) {
        if (lesson == null || lesson.getCourse() == null) return null;
        var course = lesson.getCourse();
        boolean enrolled = courseRegistrationRepository == null || (userId != null
                && courseRegistrationRepository.existsEligibleByUserIdAndCourseId(userId, course.getId()));
        if (!enrolled && !CourseAccess.isPublic(course)) return "redirect:/courses";
        if (CourseAccess.isDraft(course) || "INACTIVE".equalsIgnoreCase(lesson.getStatus())
                || (!enrolled && !lesson.isFreePreview())) {
            return "redirect:/courses/" + course.getId();
        }
        return null;
    }

    private String submissionDenial(Quiz quiz, Long userId) {
        if (quiz == null || !quiz.isAccessibleTo(userId)) return "Bạn không có quyền nộp bài tập này.";
        if (quiz.getLessonId() == null) return null;
        Lesson lesson = lessonRepository.findById(quiz.getLessonId()).orElse(null);
        if (lesson == null) return "Không tìm thấy bài học.";
        if (deniedLessonRedirect(userId, lesson) == null) return null;
        return CourseAccess.isDraft(lesson.getCourse()) ? "Khóa học đang được bảo trì."
                : "Bạn cần đăng ký và thanh toán hoàn tất khóa học để nộp bài tập này.";
    }

    @GetMapping("/do")
    public String doQuiz(
            @RequestParam(required = false) Long lessonId,
            @RequestParam(required = false) Long quizId,
            @RequestParam(required = false) Long exerciseId,
            @AuthenticationPrincipal CustomUserDetails userDetails,
            Principal principal,
            HttpSession session,
            Model model,
            org.springframework.web.servlet.mvc.support.RedirectAttributes redirect
    ) {
        if (exerciseId != null && quizId == null) {
            quizId = exerciseId; // backward-compat: teammate code gọi ?exerciseId=...
        }
        if (lessonId == null && quizId == null) {
            return "redirect:/learning/my-courses";
        }

        Long userId = resolveUserId(userDetails, principal, session);
        if (userId == null) {
            String target = quizId != null ? "/quiz/do?quizId=" + quizId : "/quiz/do?lessonId=" + lessonId;
            return "redirect:/auth/login?continue=" + target;
        }

        Lesson requestedLesson = null;
        if (lessonId != null) {
            requestedLesson = lessonRepository.findById(lessonId).orElse(null);
            if (requestedLesson == null) {
                redirect.addFlashAttribute("errorMessage", "Không tìm thấy bài học.");
                return "redirect:/courses";
            }
            String denied = deniedLessonRedirect(userId, requestedLesson);
            if (denied != null) return denied;
        }

        Quiz quiz;
        if (quizId != null) {
            quiz = quizService.getQuiz(quizId);
        } else {
            quiz = quizService.findPracticeQuizForLesson(lessonId).orElse(null);
            if (quiz == null) {
                redirect.addFlashAttribute("errorMessage", "Bài học chưa có bài tập được công khai.");
                return requestedLesson.getCourse() == null ? "redirect:/courses" : "redirect:/courses/" + requestedLesson.getCourse().getId();
            }
        }

        if (quiz == null || !quiz.isAccessibleTo(userId)) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.FORBIDDEN, "Bạn không có quyền truy cập bài tập này.");
        }

        Lesson lesson = (quiz.getLessonId() != null) ? lessonRepository.findById(quiz.getLessonId()).orElse(null) : null;
        String denied = deniedLessonRedirect(userId, lesson);
        if (denied != null) return denied;

        List<QuizQuestionDto> questions = quizService.getQuestionsForQuiz(quiz.getQuizId());
        if (questions != null) {
            for (QuizQuestionDto q : questions) {
                if (q != null) {
                    q.setContent(HtmlSanitizer.sanitize(q.getContent()));
                    q.setExplanation(HtmlSanitizer.sanitize(q.getExplanation()));
                }
            }
        }
        Course course = (lesson != null) ? lesson.getCourse() : null;

        model.addAttribute("quiz", quiz);
        model.addAttribute("questions", questions);
        model.addAttribute("totalQuestions", (int) questions.stream().filter(q -> !q.isPassage()).count());
        model.addAttribute("lesson", lesson);
        model.addAttribute("course", course);
        model.addAttribute("activeMenu", "my-courses");

        model.addAttribute("hideChatbot", true);
        return "pages/quiz/do-quiz";
    }

    @PostMapping("/submit")
    public String submitQuiz(
            @RequestParam(name = "exerciseId", required = false) Long exerciseId,
            @RequestParam(name = "quizId", required = false) Long quizId,
            @RequestParam Map<String, String> allParams,
            @AuthenticationPrincipal CustomUserDetails userDetails,
            Principal principal,
            HttpSession session
    ) {
        if (quizId == null) quizId = exerciseId; // backward-compat
        Long userId = resolveUserId(userDetails, principal, session);
        if (userId == null) {
            return "redirect:/auth/login?continue=/quiz/do?quizId=" + quizId;
        }

        Quiz ex = quizService.getQuiz(quizId);
        String denial = submissionDenial(ex, userId);
        if (denial != null) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN, denial);
        }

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

        log.info("Submitting quiz for quizId: {}, userId: {}, answers count: {}", quizId, userId, answers.size());
        QuizResultDto result = quizService.submitQuiz(quizId, userId, answers);
        return "redirect:/quiz/result/" + result.getResultId();
    }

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

        Long quizId = toLong(body == null ? null : body.get("quizId"));
        if (quizId == null) quizId = toLong(body == null ? null : body.get("exerciseId")); // backward-compat
        if (quizId == null) {
            return org.springframework.http.ResponseEntity.badRequest().body(Map.of("message", "Thiếu mã bài tập."));
        }

        Quiz quiz;
        try {
            quiz = quizService.getQuiz(quizId);
        } catch (IllegalArgumentException ex) {
            return org.springframework.http.ResponseEntity.status(404).body(Map.of("message", "Không tìm thấy bài tập."));
        }
        String denial = submissionDenial(quiz, userId);
        if (denial != null) {
            return org.springframework.http.ResponseEntity.status(403).body(Map.of("message", denial));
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

        QuizResultDto result = quizService.submitQuiz(quizId, userId, answers);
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
