package com.jeps.modules.quiz;

import com.jeps.common.constants.RoleEnum;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.CourseRegistration;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.course.repository.CourseRegistrationRepository;
import com.jeps.modules.course.repository.CourseRepository;
import com.jeps.modules.course.repository.LessonRepository;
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
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class QuizPaidCourseAccessSecurityTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private CourseRepository courseRepository;
    @Autowired private LessonRepository lessonRepository;
    @Autowired private CourseRegistrationRepository courseRegistrationRepository;
    @Autowired private ExerciseRepository exerciseRepository;
    @Autowired private QuizQuestionRepository quizQuestionRepository;
    @Autowired private ExerciseQuestionRepository exerciseQuestionRepository;
    @Autowired private PasswordEncoder passwordEncoder;

    private User ensureLearner(String username, String email) {
        return userRepository.findByEmailIgnoreCase(email).orElseGet(() -> userRepository.saveAndFlush(User.builder()
                .username(username)
                .email(email)
                .fullName(username)
                .password(passwordEncoder.encode("Pass1234!"))
                .role(RoleEnum.LEARNER)
                .status("ACTIVE")
                .build()));
    }

    @Test
    @DisplayName("FIX-NFR-014 (Q04): PENDING_PAYMENT learner is blocked from paid lesson /quiz/do and /quiz/submit until ACTIVE")
    void pendingPaymentLearnerBlockedUntilActivated() throws Exception {
        User learner = ensureLearner("quiz_paid_u", "quiz_paid_u@jeps.test");
        Course paidCourse = courseRepository.saveAndFlush(Course.builder()
                .title("Paid JLPT N3 Intensive").level("N3").status("PUBLISHED").price(599000.0).build());
        Lesson paidLesson = lessonRepository.saveAndFlush(Lesson.builder()
                .course(paidCourse).title("Paid Quiz Lesson").orderIndex(1).lessonType("QUIZ")
                .isFreePreview(false).status("ACTIVE").build());

        Exercise ex = exerciseRepository.saveAndFlush(Exercise.builder()
                .lessonId(paidLesson.getId()).exerciseTitle("Paid Exercise").totalQuestions(1)
                .passingScore(60).status("PUBLISHED").build());
        Question q = quizQuestionRepository.saveAndFlush(Question.builder()
                .content("Meaning of 本?").category("VOCABULARY").jlptLevel("N3").difficulty("MEDIUM")
                .options("[{\"key\":\"A\",\"text\":\"Book\"},{\"key\":\"B\",\"text\":\"Pen\"}]")
                .answerKey("[\"A\"]").build());
        exerciseQuestionRepository.saveAndFlush(ExerciseQuestion.builder()
                .exerciseId(ex.getExerciseId()).questionId(q.getId()).questionOrder(1).build());

        CourseRegistration reg = courseRegistrationRepository.saveAndFlush(CourseRegistration.builder()
                .user(learner).course(paidCourse).status(CourseRegistration.STATUS_PENDING_PAYMENT).build());

        // PENDING_PAYMENT must NOT access quiz content via lessonId or exerciseId
        mockMvc.perform(get("/quiz/do").param("lessonId", paidLesson.getId().toString())
                        .with(user(learner.getEmail()).roles("LEARNER")))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/courses/" + paidCourse.getId()));

        mockMvc.perform(get("/quiz/do").param("exerciseId", ex.getExerciseId().toString())
                        .with(user(learner.getEmail()).roles("LEARNER")))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/courses/" + paidCourse.getId()));

        // PENDING_PAYMENT must receive 403 on POST /quiz/submit
        mockMvc.perform(post("/quiz/submit")
                        .with(user(learner.getEmail()).roles("LEARNER"))
                        .with(csrf())
                        .param("exerciseId", ex.getExerciseId().toString())
                        .param("answer_" + q.getId(), "A"))
                .andExpect(status().isForbidden());

        // Once payment completes (ACTIVE), both GET /quiz/do and POST /quiz/submit succeed
        reg.setStatus(CourseRegistration.STATUS_ACTIVE);
        courseRegistrationRepository.saveAndFlush(reg);

        mockMvc.perform(get("/quiz/do").param("exerciseId", ex.getExerciseId().toString())
                        .with(user(learner.getEmail()).roles("LEARNER")))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/quiz/do-quiz"));

        mockMvc.perform(post("/quiz/submit")
                        .with(user(learner.getEmail()).roles("LEARNER"))
                        .with(csrf())
                        .param("exerciseId", ex.getExerciseId().toString())
                        .param("answer_" + q.getId(), "A"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("/quiz/result/*"));
    }
}
