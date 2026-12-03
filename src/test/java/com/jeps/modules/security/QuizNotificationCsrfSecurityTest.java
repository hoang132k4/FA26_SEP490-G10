package com.jeps.modules.security;

import com.jeps.common.constants.RoleEnum;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.CourseRegistration;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.course.repository.CourseRegistrationRepository;
import com.jeps.modules.course.repository.CourseRepository;
import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.notification.entity.Notification;
import com.jeps.modules.notification.repository.NotificationRepository;
import com.jeps.modules.quiz.entity.Exercise;
import com.jeps.modules.quiz.entity.ExerciseQuestion;
import com.jeps.modules.quiz.entity.Question;
import com.jeps.modules.quiz.repository.ExerciseQuestionRepository;
import com.jeps.modules.quiz.repository.ExerciseRepository;
import com.jeps.modules.quiz.repository.ExerciseResultRepository;
import com.jeps.modules.quiz.repository.QuizQuestionRepository;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.hamcrest.Matchers.containsString;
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
class QuizNotificationCsrfSecurityTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private CourseRepository courseRepository;
    @Autowired private LessonRepository lessonRepository;
    @Autowired private CourseRegistrationRepository courseRegistrationRepository;
    @Autowired private ExerciseRepository exerciseRepository;
    @Autowired private QuizQuestionRepository quizQuestionRepository;
    @Autowired private ExerciseQuestionRepository exerciseQuestionRepository;
    @Autowired private ExerciseResultRepository exerciseResultRepository;
    @Autowired private NotificationRepository notificationRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @PersistenceContext private EntityManager entityManager;

    private User ensureLearner(String username, String email) {
        return userRepository.findByEmailIgnoreCase(email).orElseGet(() -> userRepository.saveAndFlush(User.builder()
                .username(username).email(email).fullName(username)
                .password(passwordEncoder.encode("Pass1234!"))
                .role(RoleEnum.LEARNER).status("ACTIVE").build()));
    }

    @Test
    @DisplayName("FIX-NFR-008 (TC03 & TC04): Quiz submit & Notification endpoints enforce CSRF while valid client tokens & headers work")
    void quizAndNotificationCsrfEnforcedEndToEnd() throws Exception {
        User learner = ensureLearner("csrf_lrn01", "csrf_lrn01@jeps.test");
        Course course = courseRepository.saveAndFlush(Course.builder()
                .title("CSRF N5 Course").level("N5").status("PUBLISHED").price(0.0).build());
        Lesson lesson = lessonRepository.saveAndFlush(Lesson.builder()
                .course(course).title("Lesson CSRF").orderIndex(1).lessonType("QUIZ")
                .isFreePreview(true).status("ACTIVE").build());
        courseRegistrationRepository.saveAndFlush(CourseRegistration.builder()
                .user(learner).course(course).status(CourseRegistration.STATUS_ACTIVE).build());
        Exercise ex = exerciseRepository.saveAndFlush(Exercise.builder()
                .lessonId(lesson.getId()).exerciseTitle("Quiz CSRF").totalQuestions(1)
                .passingScore(50).status("PUBLISHED").build());
        Question q = quizQuestionRepository.saveAndFlush(Question.builder()
                .content("Question CSRF?").category("VOCABULARY").jlptLevel("N5").difficulty("EASY")
                .options("[{\"key\":\"A\",\"text\":\"Yes\"},{\"key\":\"B\",\"text\":\"No\"}]")
                .answerKey("[\"A\"]").build());
        exerciseQuestionRepository.saveAndFlush(ExerciseQuestion.builder()
                .exerciseId(ex.getExerciseId()).questionId(q.getId()).questionOrder(1).build());

        long beforeQuizCount = exerciseResultRepository.findByUserIdAndExerciseIdOrderBySubmittedDateDesc(
                learner.getId(), ex.getExerciseId()).size();

        // 1. Rendered quiz page includes _csrf hidden form input & meta tag; header navbar pages include getCsrfHeaders
        mockMvc.perform(get("/quiz/do").param("lessonId", lesson.getId().toString())
                        .with(user(learner.getEmail()).roles("LEARNER")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"_csrf\"")));
        mockMvc.perform(get("/courses").with(user(learner.getEmail()).roles("LEARNER")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("meta name=\"_csrf\"")))
                .andExpect(content().string(containsString("getCsrfHeaders")));

        // 2. Missing CSRF on POST /quiz/submit -> 403 & 0 DB mutations
        mockMvc.perform(post("/quiz/submit")
                        .with(user(learner.getEmail()).roles("LEARNER"))
                        .param("exerciseId", ex.getExerciseId().toString())
                        .param("answer_" + q.getId(), "A"))
                .andExpect(status().isForbidden());

        // 3. Invalid CSRF on POST /quiz/submit -> 403 & 0 DB mutations
        mockMvc.perform(post("/quiz/submit")
                        .with(user(learner.getEmail()).roles("LEARNER"))
                        .with(csrf().useInvalidToken())
                        .param("exerciseId", ex.getExerciseId().toString())
                        .param("answer_" + q.getId(), "A"))
                .andExpect(status().isForbidden());

        assertEquals(beforeQuizCount, exerciseResultRepository.findByUserIdAndExerciseIdOrderBySubmittedDateDesc(
                learner.getId(), ex.getExerciseId()).size());

        // 4. Valid CSRF on POST /quiz/submit succeeds -> 302 & saves result
        mockMvc.perform(post("/quiz/submit")
                        .with(user(learner.getEmail()).roles("LEARNER"))
                        .with(csrf())
                        .param("exerciseId", ex.getExerciseId().toString())
                        .param("answer_" + q.getId(), "A"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("/quiz/result/*"));

        assertEquals(beforeQuizCount + 1, exerciseResultRepository.findByUserIdAndExerciseIdOrderBySubmittedDateDesc(
                learner.getId(), ex.getExerciseId()).size());

        // 5. Notifications read-all & {id}/read reject missing/invalid CSRF and succeed with valid CSRF
        Notification notif = notificationRepository.saveAndFlush(Notification.builder()
                .user(learner).title("Notice").content("Body").type("INFO").read(false).build());

        mockMvc.perform(post("/api/notifications/" + notif.getId() + "/read")
                        .with(user(learner.getEmail()).roles("LEARNER")))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/notifications/read-all")
                        .with(user(learner.getEmail()).roles("LEARNER"))
                        .with(csrf().useInvalidToken()))
                .andExpect(status().isForbidden());
        assertFalse(notificationRepository.findById(notif.getId()).orElseThrow().isRead());

        mockMvc.perform(post("/api/notifications/read-all")
                        .with(user(learner.getEmail()).roles("LEARNER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unreadCount").value(0));
        entityManager.flush();
        entityManager.clear();
        assertTrue(notificationRepository.findById(notif.getId()).orElseThrow().isRead());

        Notification notif2 = notificationRepository.saveAndFlush(Notification.builder()
                .user(learner).title("Notice 2").content("Body 2").type("INFO").read(false).build());
        mockMvc.perform(post("/api/notifications/" + notif2.getId() + "/read")
                        .with(user(learner.getEmail()).roles("LEARNER"))
                        .with(csrf().asHeader()))
                .andExpect(status().isOk());
        entityManager.flush();
        entityManager.clear();
        assertTrue(notificationRepository.findById(notif2.getId()).orElseThrow().isRead());
    }
}
