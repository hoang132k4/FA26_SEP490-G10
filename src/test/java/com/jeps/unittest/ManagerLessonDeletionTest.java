package com.jeps.unittest;

import com.jeps.modules.manager.lessons.repository.LessonRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ManagerLessonDeletionTest {
    private EmbeddedDatabase db;
    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        db = new EmbeddedDatabaseBuilder().generateUniqueName(true).setType(EmbeddedDatabaseType.H2).build();
        jdbc = new JdbcTemplate(db);
        jdbc.batchUpdate(
                "CREATE TABLE lessons(lesson_id BIGINT PRIMARY KEY)",
                "CREATE TABLE lesson_details(lesson_id BIGINT REFERENCES lessons)",
                "CREATE TABLE users(user_id BIGINT PRIMARY KEY, role VARCHAR)",
                "CREATE TABLE flashcards(flashcard_id BIGINT PRIMARY KEY, lesson_id BIGINT REFERENCES lessons, creator_id BIGINT, is_custom BOOLEAN)",
                "CREATE TABLE quizzes(quiz_id BIGINT PRIMARY KEY, lesson_id BIGINT REFERENCES lessons)",
                "CREATE TABLE questions(id BIGINT PRIMARY KEY, options VARCHAR, answer_key VARCHAR)",
                "CREATE TABLE question_options(question_id BIGINT, option_text VARCHAR)",
                "CREATE TABLE quiz_questions(quiz_id BIGINT REFERENCES quizzes, question_id BIGINT)",
                "CREATE TABLE exam_questions(exam_id BIGINT, question_id BIGINT)",
                "INSERT INTO lessons VALUES (1), (2)",
                "INSERT INTO lesson_details VALUES (1)",
                "INSERT INTO users VALUES (10,'LEARNER'), (20,'MANAGER'), (30,'ADMIN')",
                "INSERT INTO flashcards VALUES (1,1,10,false), (2,1,10,true), (3,1,20,true), (4,1,30,true), "
                        + "(5,1,NULL,false), (6,1,NULL,true), (7,2,10,true)",
                "INSERT INTO quizzes VALUES (11,1), (22,2)",
                "INSERT INTO questions VALUES (101,'opt1','A'), (102,'opt2','B')",
                "INSERT INTO question_options VALUES (101,'one'), (102,'two')",
                "INSERT INTO quiz_questions VALUES (11,101), (11,102), (22,102)",
                "INSERT INTO exam_questions VALUES (33,102)");
    }

    @AfterEach
    void tearDown() {
        db.shutdown();
    }

    private void deleteLesson() {
        new TransactionTemplate(new DataSourceTransactionManager(db))
                .executeWithoutResult(status -> new LessonRepository(jdbc).delete(1L));
    }

    @Test
    void keepsBankQuestionsAndAnswersEvenWhenOnlyOneQuizUsedThem() {
        deleteLesson();

        assertThat(jdbc.queryForList("SELECT options || answer_key FROM questions ORDER BY id", String.class))
                .containsExactly("opt1A", "opt2B");
        assertThat(jdbc.queryForList("SELECT option_text FROM question_options ORDER BY question_id", String.class))
                .containsExactly("one", "two");
        assertThat(jdbc.queryForList("SELECT quiz_id FROM quizzes", Long.class)).containsExactly(22L);
        assertThat(jdbc.queryForList("SELECT quiz_id FROM quiz_questions WHERE question_id = 102", Long.class))
                .containsExactly(22L);
        assertThat(jdbc.queryForObject("SELECT question_id FROM exam_questions WHERE exam_id = 33", Long.class))
                .isEqualTo(102L);
        assertThat(jdbc.queryForList("SELECT lesson_id FROM lessons", Long.class)).containsExactly(2L);
        assertThat(jdbc.queryForList("SELECT lesson_id FROM lesson_details", Long.class)).isEmpty();
    }

    @Test
    void detachesPersonalCardsAndDeletesOnlyOfficialCardsOfThisLesson() {
        deleteLesson();

        assertThat(jdbc.queryForList("SELECT flashcard_id FROM flashcards WHERE lesson_id IS NULL", Long.class))
                .containsExactlyInAnyOrder(1L, 2L, 6L);
        assertThat(jdbc.queryForList("SELECT creator_id FROM flashcards WHERE creator_id = 10", Long.class))
                .hasSize(3);
        assertThat(jdbc.queryForList("SELECT flashcard_id FROM flashcards WHERE lesson_id = 2", Long.class))
                .containsExactly(7L);
    }

    @Test
    void rollsBackAllChangesWhenLessonIsStillReferenced() {
        jdbc.execute("CREATE TABLE other_links(lesson_id BIGINT REFERENCES lessons)");
        jdbc.update("INSERT INTO other_links VALUES (1)");

        assertThatThrownBy(this::deleteLesson).isInstanceOf(DataIntegrityViolationException.class);

        assertThat(jdbc.queryForList("SELECT flashcard_id FROM flashcards WHERE lesson_id = 1", Long.class))
                .hasSize(6);
        assertThat(jdbc.queryForList("SELECT question_id FROM quiz_questions WHERE quiz_id = 11", Long.class))
                .containsExactlyInAnyOrder(101L, 102L);
        assertThat(jdbc.queryForList("SELECT lesson_id FROM lesson_details", Long.class)).containsExactly(1L);
    }
}
