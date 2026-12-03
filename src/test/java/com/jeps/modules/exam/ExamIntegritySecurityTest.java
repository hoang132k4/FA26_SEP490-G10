package com.jeps.modules.exam;

import com.jeps.common.constants.RoleEnum;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.CourseRegistration;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.course.repository.CourseRegistrationRepository;
import com.jeps.modules.course.repository.CourseRepository;
import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.exam.dto.OptionDto;
import com.jeps.modules.exam.dto.QuestionDto;
import com.jeps.modules.exam.entity.Attempt;
import com.jeps.modules.exam.entity.Exam;
import com.jeps.modules.exam.reader.LearnerQuestionReader;
import com.jeps.modules.exam.repository.AttemptRepository;
import com.jeps.modules.exam.repository.ExamRepository;
import com.jeps.modules.exam.writer.LearnerExamResultWriter;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ExamIntegritySecurityTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private ExamRepository examRepository;
    @Autowired private AttemptRepository attemptRepository;
    @Autowired private CourseRepository courseRepository;
    @Autowired private LessonRepository lessonRepository;
    @Autowired private CourseRegistrationRepository courseRegistrationRepository;
    @Autowired private PasswordEncoder passwordEncoder;

    @MockBean private LearnerQuestionReader questionReader;
    @MockBean private LearnerExamResultWriter resultWriter;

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

    private void stubQuestions(Long examId) {
        QuestionDto takeQ = QuestionDto.builder()
                .id(9001L).category("VOCAB_GRAMMAR").skillGroup("VOCAB_GRAMMAR")
                .content("Test Q").points(5)
                .options(List.of(OptionDto.builder().id(9101L).label("A").text("wa").correct(null).build()))
                .build();
        QuestionDto evalQ = QuestionDto.builder()
                .id(9001L).category("VOCAB_GRAMMAR").skillGroup("VOCAB_GRAMMAR")
                .content("Test Q").points(5)
                .options(List.of(OptionDto.builder().id(9101L).label("A").text("wa").correct(true).build()))
                .build();
        when(questionReader.countQuestionsByExamId(examId)).thenReturn(1L);
        when(questionReader.findQuestionsForTaking(examId)).thenReturn(List.of(takeQ));
        when(questionReader.findQuestionsForEvaluation(examId)).thenReturn(List.of(evalQ));
    }

    @Test
    @DisplayName("FIX-NFR-013 (E02): Direct POST /exams/{id}/submit on DRAFT exam is rejected with 403")
    void draftExamSubmissionRejected() throws Exception {
        User learner = ensureLearner("exam_e02_u", "exam_e02_u@jeps.test");
        Exam draftExam = examRepository.saveAndFlush(new Exam(
                null, "Draft JLPT Mock", "JLPT_MOCK", "N5", 30, 1, 90, "DRAFT", "Draft exam"));
        stubQuestions(draftExam.getExamId());

        mockMvc.perform(post("/exams/" + draftExam.getExamId() + "/submit")
                        .with(user(learner.getEmail()).roles("LEARNER"))
                        .with(csrf())
                        .param("q_9001", "9101")
                        .param("timeSpentSeconds", "60"))
                .andExpect(status().isForbidden());

        verify(resultWriter, never()).saveExamResultSummary(anyLong(), eq(draftExam.getExamId()), anyInt(), any(), anyBoolean(), anyString(), anyInt());
    }

    @Test
    @DisplayName("FIX-NFR-013 (E03): Milestone submit is rejected with 403 when prerequisite lessons or ACTIVE registration are unmet")
    void milestoneExamSubmissionRequiresActiveEnrollmentAndPrerequisites() throws Exception {
        User learner = ensureLearner("exam_e03_u", "exam_e03_u@jeps.test");
        Course course = courseRepository.saveAndFlush(Course.builder()
                .title("Paid Milestone Course").level("N4").status("PUBLISHED").price(300000.0).build());

        Exam milestoneExam = examRepository.saveAndFlush(new Exam(
                null, "Milestone Test", "MILESTONE", "N4", 20, 1, 60, "PUBLISHED", "Milestone", course.getId()));
        stubQuestions(milestoneExam.getExamId());

        lessonRepository.saveAndFlush(Lesson.builder()
                .course(course).title("Lesson 1").orderIndex(1).lessonType("VIDEO").status("ACTIVE").build());
        lessonRepository.saveAndFlush(Lesson.builder()
                .course(course).title("Milestone Checkpoint").orderIndex(2).lessonType("MILESTONE").examId(milestoneExam.getExamId()).status("ACTIVE").build());

        // Pending payment registration must still be blocked
        CourseRegistration pendingReg = courseRegistrationRepository.saveAndFlush(CourseRegistration.builder()
                .user(learner).course(course).status(CourseRegistration.STATUS_PENDING_PAYMENT).build());

        mockMvc.perform(post("/exams/" + milestoneExam.getExamId() + "/submit")
                        .with(user(learner.getEmail()).roles("LEARNER"))
                        .with(csrf())
                        .param("q_9001", "9101")
                        .param("timeSpentSeconds", "120"))
                .andExpect(status().isForbidden());

        // Active registration but Lesson 1 NOT completed must still be blocked
        pendingReg.setStatus(CourseRegistration.STATUS_ACTIVE);
        courseRegistrationRepository.saveAndFlush(pendingReg);

        mockMvc.perform(post("/exams/" + milestoneExam.getExamId() + "/submit")
                        .with(user(learner.getEmail()).roles("LEARNER"))
                        .with(csrf())
                        .param("q_9001", "9101")
                        .param("timeSpentSeconds", "120"))
                .andExpect(status().isForbidden());

        verify(resultWriter, never()).saveExamResultSummary(anyLong(), eq(milestoneExam.getExamId()), anyInt(), any(), anyBoolean(), anyString(), anyInt());
    }

    @Test
    @DisplayName("FIX-NFR-013 (E05): Tracks IN_PROGRESS Attempt, rejects tampered/expired overtime, allows valid auto-submit within 15s grace")
    void examDeadlineAndAttemptTrackingEnforced() throws Exception {
        User learner = ensureLearner("exam_e05_u", "exam_e05_u@jeps.test");
        Exam timedExam = examRepository.saveAndFlush(new Exam(
                null, "Timed N5 Exam", "JLPT_MOCK", "N5", 10, 1, 90, "PUBLISHED", "10 minute exam"));
        stubQuestions(timedExam.getExamId());
        when(resultWriter.saveExamResultSummary(eq(learner.getId()), eq(timedExam.getExamId()), anyInt(), any(), anyBoolean(), anyString(), anyInt()))
                .thenReturn(8801L);

        // 1. Tampered timeSpentSeconds = 99999 must be rejected with 403
        mockMvc.perform(post("/exams/" + timedExam.getExamId() + "/submit")
                        .with(user(learner.getEmail()).roles("LEARNER"))
                        .with(csrf())
                        .param("q_9001", "9101")
                        .param("timeSpentSeconds", "99999"))
                .andExpect(status().isForbidden());

        // 2. GET /exams/{id}/start creates an IN_PROGRESS Attempt row
        MvcResult startRes = mockMvc.perform(get("/exams/" + timedExam.getExamId() + "/start")
                        .with(user(learner.getEmail()).roles("LEARNER")))
                .andExpect(status().isOk())
                .andReturn();
        MockHttpSession session = (MockHttpSession) startRes.getRequest().getSession(false);
        assertNotNull(session);

        Attempt active = attemptRepository.findTopByUserIdAndExamIdAndStatusOrderByStartedAtDesc(
                learner.getId(), timedExam.getExamId(), "IN_PROGRESS").orElse(null);
        assertNotNull(active, "Server-side IN_PROGRESS Attempt must be created on exam start");

        // 3. Backdate Attempt.startedAt past duration (10 min + 20s) -> server rejects with 403 and marks EXPIRED
        active.setStartedAt(OffsetDateTime.now().minusMinutes(12));
        attemptRepository.saveAndFlush(active);

        mockMvc.perform(post("/exams/" + timedExam.getExamId() + "/submit")
                        .with(user(learner.getEmail()).roles("LEARNER"))
                        .with(csrf())
                        .param("q_9001", "9101")
                        .param("timeSpentSeconds", "60"))
                .andExpect(status().isForbidden());

        Attempt afterExpired = attemptRepository.findById(active.getId()).orElseThrow();
        assertEquals("EXPIRED", afterExpired.getStatus());

        // 4. Fresh start + valid autoSubmitted=true within 15s grace succeeds and marks SUBMITTED
        MvcResult restartRes = mockMvc.perform(get("/exams/" + timedExam.getExamId() + "/start")
                        .with(user(learner.getEmail()).roles("LEARNER")))
                .andExpect(status().isOk())
                .andReturn();
        MockHttpSession freshSession = (MockHttpSession) restartRes.getRequest().getSession(false);

        mockMvc.perform(post("/exams/" + timedExam.getExamId() + "/submit")
                        .session(freshSession)
                        .with(user(learner.getEmail()).roles("LEARNER"))
                        .with(csrf())
                        .param("q_9001", "9101")
                        .param("autoSubmitted", "true")
                        .param("timeSpentSeconds", "605"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("/exams/result/" + timedExam.getExamId() + "*"));

        Attempt submittedAttempt = attemptRepository.findTopByUserIdAndExamIdAndStatusOrderByStartedAtDesc(
                learner.getId(), timedExam.getExamId(), "SUBMITTED").orElse(null);
        assertNotNull(submittedAttempt, "Valid submission must transition server Attempt to SUBMITTED");
    }
}
