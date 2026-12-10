package com.jeps.modules.security;

import com.jeps.common.constants.RoleEnum;
import com.jeps.common.util.HtmlSanitizer;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.CourseRegistration;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.course.repository.CourseRegistrationRepository;
import com.jeps.modules.course.repository.CourseRepository;
import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.exam.entity.Exam;
import com.jeps.modules.exam.entity.ExamQuestion;
import com.jeps.modules.exam.entity.ExamQuestionId;
import com.jeps.modules.exam.repository.ExamQuestionRepository;
import com.jeps.modules.exam.repository.ExamRepository;
import com.jeps.modules.flashcard.entity.Flashcard;
import com.jeps.modules.flashcard.repository.FlashcardRepository;
import com.jeps.modules.question.repository.QuestionRepository;
import com.jeps.modules.quiz.entity.Exercise;
import com.jeps.modules.quiz.entity.ExerciseQuestion;
import com.jeps.modules.quiz.entity.Question;
import com.jeps.modules.quiz.repository.ExerciseQuestionRepository;
import com.jeps.modules.quiz.repository.ExerciseRepository;
import com.jeps.modules.quiz.repository.QuizQuestionRepository;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class StoredXssSecurityTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private CourseRepository courseRepository;
    @Autowired private LessonRepository lessonRepository;
    @Autowired private CourseRegistrationRepository courseRegistrationRepository;
    @Autowired private ExerciseRepository exerciseRepository;
    @Autowired private QuizQuestionRepository quizQuestionRepository;
    @Autowired private ExerciseQuestionRepository exerciseQuestionRepository;
    @Autowired private ExamRepository examRepository;
    @Autowired private QuestionRepository examBankQuestionRepository;
    @Autowired private ExamQuestionRepository examQuestionRepository;
    @Autowired private FlashcardRepository flashcardRepository;
    @Autowired private PasswordEncoder passwordEncoder;

    private User ensureLearner(String username, String email) {
        return userRepository.findByEmailIgnoreCase(email).orElseGet(() -> userRepository.saveAndFlush(User.builder()
                .username(username).email(email).fullName(username)
                .password(passwordEncoder.encode("Pass1234!"))
                .role(RoleEnum.LEARNER).status("ACTIVE").build()));
    }

    @Test
    @DisplayName("FIX-NFR-019 Unit: HtmlSanitizer strips active XSS vectors while preserving Japanese ruby markup and plain comparisons")
    void htmlSanitizerStripsDangerousPayloadsAndPreservesJapaneseRuby() {
        String dirty = "<p><ruby>日本語<rt>にほんご</rt></ruby> <b>Safe</b> &amp; A < B "
                + "<img src=x onerror=\"window.__jepsXssImg=true\">"
                + "<script>window.__jepsXssScript=true;</script>"
                + "<svg onload=\"window.__jepsXssSvg=true\"></svg>"
                + "<scr<script>ipt>window.__jepsXssNested=true;</script>"
                + "<a href=\"javascript:alert(1)\" style=\"background:red\">bad</a></p>";

        String clean = HtmlSanitizer.sanitize(dirty);

        assertNotNull(clean);
        assertTrue(clean.contains("<ruby>日本語<rt>にほんご</rt></ruby>"), "Must preserve ruby furigana markup: " + clean);
        assertTrue(clean.contains("<b>Safe</b>"), "Must preserve safe inline formatting: " + clean);
        assertTrue(clean.contains("A &lt; B"), "Plain comparison '<' must be escaped: " + clean);
        assertFalse(clean.toLowerCase().contains("onerror"), "Event handler must be stripped: " + clean);
        assertFalse(clean.toLowerCase().contains("<script"), "Script tag must be discarded: " + clean);
        assertFalse(clean.toLowerCase().contains("<svg"), "SVG tag must be discarded: " + clean);
        assertFalse(clean.toLowerCase().contains("javascript:"), "javascript: URI must be removed: " + clean);
        assertFalse(clean.toLowerCase().contains("style="), "Inline style attribute must be stripped: " + clean);

        String jsonEscaped = HtmlSanitizer.escapeJsonForHtmlScript("[{\"vocabulary\":\"</script><script>window.__jepsXss=1</script>\"}]");
        assertFalse(jsonEscaped.contains("</script>"), "JSON embedded inside <script> must escape '</script>': " + jsonEscaped);
        assertTrue(jsonEscaped.contains("\\u003c/script\\u003e"), "Escaped closing script tag expected: " + jsonEscaped);
    }

    @Test
    @DisplayName("FIX-NFR-019 Integration (NFR-SC-012-X02): Quiz, Exam & Flashcard views neutralize stored XSS payloads")
    void quizExamAndFlashcardRenderSanitizedContent() throws Exception {
        User learner = ensureLearner("xss_lrn01", "xss_lrn01@jeps.test");

        Course course = courseRepository.saveAndFlush(Course.builder()
                .title("XSS Sanitization N5").level("N5").status("PUBLISHED").price(0.0).build());
        Lesson lesson = lessonRepository.saveAndFlush(Lesson.builder()
                .course(course).title("Quiz Sanitization Lesson").orderIndex(1).lessonType("QUIZ")
                .isFreePreview(true).status("ACTIVE").build());
        courseRegistrationRepository.saveAndFlush(CourseRegistration.builder()
                .user(learner).course(course).status(CourseRegistration.STATUS_ACTIVE).build());

        // 1. Quiz Do & Quiz Result
        String xssContent = "<ruby>日本語<rt>にほんご</rt></ruby> question "
                + "<img src=x onerror=\"window.__jepsXssQuiz=1\">"
                + "<script>window.__jepsXssQuizScript=1</script>";
        String xssExplanation = "Explanation <b>ok</b> <svg onload=\"window.__jepsXssExp=1\"></svg>";

        Exercise ex = exerciseRepository.saveAndFlush(Exercise.builder()
                .lessonId(lesson.getId()).exerciseTitle("XSS Quiz").totalQuestions(1)
                .passingScore(50).status("PUBLISHED").build());
        Question quizQ = quizQuestionRepository.saveAndFlush(Question.builder()
                .content(xssContent)
                .explanation(xssExplanation)
                .category("VOCABULARY").jlptLevel("N5").difficulty("EASY")
                .options("[{\"key\":\"A\",\"text\":\"Yes\"},{\"key\":\"B\",\"text\":\"No\"}]")
                .answerKey("[\"A\"]").build());
        exerciseQuestionRepository.saveAndFlush(ExerciseQuestion.builder()
                .exerciseId(ex.getExerciseId()).questionId(quizQ.getId()).questionOrder(1).build());

        mockMvc.perform(get("/quiz/do").param("lessonId", lesson.getId().toString())
                        .with(user(learner.getEmail()).roles("LEARNER")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<ruby>日本語<rt>にほんご</rt></ruby>")))
                .andExpect(content().string(not(containsString("__jepsXssQuiz"))))
                .andExpect(content().string(not(containsString("onerror="))));

        MvcResult submitResult = mockMvc.perform(post("/quiz/submit")
                        .with(user(learner.getEmail()).roles("LEARNER"))
                        .with(csrf())
                        .param("exerciseId", ex.getExerciseId().toString())
                        .param("answer_" + quizQ.getId(), "A"))
                .andExpect(status().is3xxRedirection())
                .andReturn();

        String quizResultLocation = submitResult.getResponse().getRedirectedUrl();
        assertNotNull(quizResultLocation);
        mockMvc.perform(get(quizResultLocation).with(user(learner.getEmail()).roles("LEARNER")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<ruby>日本語<rt>にほんご</rt></ruby>")))
                .andExpect(content().string(not(containsString("__jepsXssQuiz"))))
                .andExpect(content().string(not(containsString("__jepsXssExp"))))
                .andExpect(content().string(not(containsString("onload="))));

        // 2. Exam Start
        Exam exam = examRepository.saveAndFlush(new Exam(
                null, "XSS Mock N5", "MOCK_TEST", "N5", 15, 1, 50, "PUBLISHED", "Safe exam description"));
        com.jeps.modules.question.entity.Question bankQ = examBankQuestionRepository.saveAndFlush(
                com.jeps.modules.question.entity.Question.builder()
                        .content("<ruby>語彙<rt>ごい</rt></ruby> <img src=x onerror=\"window.__jepsXssExam=1\">")
                        .explanation("<script>window.__jepsXssExamExp=1</script>")
                        .category("VOCABULARY").questionType("MULTI_CHOICE").jlptLevel("N5")
                        .skillType("VOCABULARY").difficulty("EASY")
                        .options("[{\"key\":\"A\",\"text\":\"Correct\"},{\"key\":\"B\",\"text\":\"Wrong\"}]")
                        .answerKey("[\"A\"]").status("ACTIVE").build());
        examQuestionRepository.saveAndFlush(ExamQuestion.builder()
                .id(new ExamQuestionId(exam.getExamId(), bankQ.getId()))
                .exam(exam).question(bankQ).section("LANGUAGE").orderIndex(1).points(10).build());

        mockMvc.perform(get("/exams/" + exam.getExamId() + "/start")
                        .with(user(learner.getEmail()).roles("LEARNER")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<ruby>語彙<rt>ごい</rt></ruby>")))
                .andExpect(content().string(not(containsString("__jepsXssExam"))))
                .andExpect(content().string(not(containsString("onerror="))));

        // 3. Flashcard Practice embedded JSON escaping
        flashcardRepository.saveAndFlush(Flashcard.builder()
                .creatorId(learner.getId())
                .isCustom(true)
                .customDeckName("XSS Flashcard Deck")
                .vocabulary("</script><script>window.__jepsXssFc=true</script>")
                .reading("よみ")
                .meaning("Meaning")
                .jlptLevel("N5")
                .reviewStatus("NEW")
                .build());

        mockMvc.perform(get("/flashcards/practice")
                        .param("deckName", "XSS Flashcard Deck")
                        .with(user(learner.getEmail()).roles("LEARNER")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("\\u003c/script\\u003e\\u003cscript\\u003e")))
                .andExpect(content().string(not(containsString("</script><script>window.__jepsXssFc"))));
    }
}
