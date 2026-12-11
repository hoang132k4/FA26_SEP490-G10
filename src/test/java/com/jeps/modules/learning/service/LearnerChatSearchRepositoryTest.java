package com.jeps.modules.learning.service;

import com.jeps.modules.learning.repository.LearnerChatSearchRepository;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.Arrays;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

class LearnerChatSearchRepositoryTest {
    @Test
    void findsJapaneseWordInOwnedLessonContent() {
        JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(
                "jdbc:h2:mem:chat-search-japanese;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", ""));
        jdbc.execute("CREATE TABLE courses(course_id BIGINT PRIMARY KEY, title VARCHAR(200), status VARCHAR(30))");
        jdbc.execute("CREATE TABLE lessons(lesson_id BIGINT PRIMARY KEY, course_id BIGINT, title VARCHAR(200), description VARCHAR(500), content CLOB, status VARCHAR(30))");
        jdbc.execute("CREATE TABLE course_registrations(course_id BIGINT, user_id BIGINT, status VARCHAR(30))");
        jdbc.execute("CREATE TABLE lesson_details(lesson_id BIGINT, body CLOB, payload CLOB)");
        jdbc.update("INSERT INTO courses VALUES (1, 'N5', 'PUBLISHED')");
        jdbc.update("INSERT INTO lessons VALUES (2, 1, 'Từ vựng', NULL, '熱い（あつい）: nóng khi chạm vào', 'ACTIVE')");
        jdbc.update("INSERT INTO course_registrations VALUES (1, 7, 'ACTIVE')");

        var rows = new LearnerChatSearchRepository(jdbc).owned(7L, Set.of("熱い"), null);

        assertTrue(rows.stream().anyMatch(row -> row.get("body").toString().contains("熱い")));
    }

    @Test
    void searchesOwnedLessonsForTwoCharacterJapaneseWord() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        LearnerChatSearchRepository repository = new LearnerChatSearchRepository(jdbc);

        repository.owned(7L, Set.of("熱い"), null);

        var args = org.mockito.ArgumentCaptor.forClass(Object[].class);
        verify(jdbc, times(2)).queryForList(anyString(), args.capture());
        assertTrue(args.getAllValues().stream().flatMap(Arrays::stream).anyMatch("%熱い%"::equals));
    }
}
