package com.jeps.integrationtest;

import com.jeps.common.constants.RoleEnum;
import com.jeps.modules.auth.model.CustomUserDetails;
import com.jeps.modules.auth.service.EmailService;
import com.jeps.modules.exam.service.AiQuestionGeneratorClient;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.util.concurrent.atomic.AtomicInteger;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;

/**
 * Base of the Report 5.2 integration test scripts.
 * <p>
 * Spring Boot Test starts the whole application context (controllers, services, repositories, security)
 * and MockMvc sends real HTTP requests through the Spring Security filter chain to the controllers.
 * The database is the local PostgreSQL test database jeps_test (profile it52). Every test runs in a
 * transaction that is rolled back at the end, so the seed data of jeps_test is never changed.
 * External services are replaced: EmailService (SMTP) and the Gemini client are Mockito mocks,
 * SePay webhooks are sent by the tests with a valid HMAC signature.
 */
@SpringBootTest
@org.springframework.context.annotation.Import(OrderServiceFaultInjection.class)
@AutoConfigureMockMvc
@ActiveProfiles("it52")
@Transactional
public abstract class IntegrationTestBase {

    private static final AtomicInteger SEQ = new AtomicInteger();

    /** Plain password of every user created by {@link #newUser}. */
    protected static final String PASSWORD = "Old@1234";

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    protected JdbcTemplate jdbc;

    @Autowired
    protected UserRepository userRepository;

    @Autowired
    protected PasswordEncoder passwordEncoder;

    @MockBean
    protected EmailService emailService;

    @MockBean
    protected AiQuestionGeneratorClient aiQuestionGeneratorClient;

    /** Unique suffix for test data (emails, codes, titles) so tests never clash with seed data. */
    protected static String uniq() {
        return "it52" + System.nanoTime() % 1_000_000_000L + SEQ.incrementAndGet();
    }

    protected User newUser(RoleEnum role) {
        String u = uniq();
        return userRepository.saveAndFlush(User.builder()
                .email(u + "@jeps.test")
                .username(u)
                .fullName("IT52 " + role.name())
                .phone(null)
                .password(passwordEncoder.encode(PASSWORD))
                .role(role)
                .status("ACTIVE")
                .accountStatus("ACTIVE")
                .build());
    }

    protected User newLearner() {
        return newUser(RoleEnum.LEARNER);
    }

    protected User newManager() {
        return newUser(RoleEnum.MANAGER);
    }

    /** Authenticates the request as the given user, with the same principal type the real login creates. */
    protected static RequestPostProcessor as(User u) {
        return user(new CustomUserDetails(u));
    }

    protected long count(String sql, Object... args) {
        Long n = jdbc.queryForObject(sql, Long.class, args);
        return n == null ? 0 : n;
    }

    @jakarta.persistence.PersistenceContext
    protected jakarta.persistence.EntityManager em;

    /** Writes pending JPA changes and clears the persistence context, so JDBC reads and later requests see them. */
    protected void flush() {
        em.flush();
        em.clear();
    }

    // ------------------------------------------------------------------ seed helpers (JDBC, rolled back)

    protected long insertCourse(String title, String level, String status, double price) {
        return jdbc.queryForObject("""
                insert into courses (title, level, status, price, discount_price, code, slug, short_description,
                    full_description, created_at, updated_at, created_date, is_featured, enrollment_count, rating)
                values (?, ?, ?, ?, null, ?, ?, ?, ?, now(), now(), now(), true, 0, 4.9) returning course_id
                """, Long.class, title, level, status, price, "IT52-" + uniq(), "it52-" + uniq(),
                "Mô tả " + title, "Mô tả đầy đủ " + title);
    }

    protected long insertLesson(long courseId, int orderIndex, String section, String title) {
        return insertLesson(courseId, orderIndex, section, title, "ACTIVE", "VOCABULARY", null);
    }

    protected long insertLesson(long courseId, int orderIndex, String section, String title,
                                String status, String lessonType, Long examId) {
        return jdbc.queryForObject("""
                insert into lessons (course_id, order_index, section_name, title, lesson_title, status, lesson_type,
                    skill_type, exam_id, is_free_preview, duration_minutes, content, created_at, updated_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, false, 20, ?, now(), now()) returning lesson_id
                """, Long.class, courseId, orderIndex, section, title, title, status, lessonType,
                "EXAM".equals(lessonType) ? "EXAM" : lessonType, examId, "<p>Nội dung " + title + "</p>");
    }

    protected long insertRegistration(long userId, long courseId, String status, String paymentMethod, double paid) {
        return jdbc.queryForObject("""
                insert into course_registrations (user_id, course_id, status, payment_method, paid_amount,
                    progress_percent, registered_at, created_at, updated_at)
                values (?, ?, ?, ?, ?, 0, now(), now(), now()) returning id
                """, Long.class, userId, courseId, status, paymentMethod, paid);
    }

    /** Single-choice question with options A..D; the correct key is A. */
    protected long insertQuestion(String level, String skill, String content) {
        return jdbc.queryForObject("""
                insert into questions (content, question_type, jlpt_level, skill_type, difficulty, status,
                    options, answer_key, points, created_at, updated_at)
                values (?, 'SINGLE_CHOICE', ?, ?, 'EASY', 'ACTIVE',
                    '[{"key":"A","text":"đúng"},{"key":"B","text":"sai 1"},{"key":"C","text":"sai 2"},{"key":"D","text":"sai 3"}]'::jsonb,
                    '["A"]'::jsonb, 1, now(), now()) returning id
                """, Long.class, content, level, skill);
    }

    protected long insertExam(Long courseId, String type, String level, String status, int passingScore,
                              int durationMinutes, int questionCount) {
        long examId = jdbc.queryForObject("""
                insert into exams (course_id, exam_title, exam_type, jlpt_level, total_questions, passing_score,
                    status, duration_minutes, total_points, created_at, updated_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, now(), now()) returning exam_id
                """, Long.class, courseId, "IT52 " + type + " " + uniq(), type, level, questionCount,
                passingScore, status, durationMinutes, questionCount);
        for (int i = 1; i <= questionCount; i++) {
            long q = insertQuestion(level, "VOCABULARY", "IT52 câu " + i + " " + uniq());
            jdbc.update("insert into exam_questions (exam_id, question_id, section, order_index, points) values (?, ?, 'LANGUAGE', ?, 1)",
                    examId, q, i);
        }
        return examId;
    }

    protected java.util.List<Long> examQuestionIds(long examId) {
        return jdbc.queryForList("select question_id from exam_questions where exam_id = ? order by order_index",
                Long.class, examId);
    }
}
