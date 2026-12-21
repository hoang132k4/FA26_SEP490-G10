package com.jeps.unittest;

import com.jeps.modules.exam.repository.ExamQuestionRepository;
import com.jeps.modules.question.service.QuestionAudioUrl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.jpa.repository.Query;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@ActiveProfiles("test")
class ExamAudioValidationTest {
    @ParameterizedTest
    @ValueSource(strings = {"", "file.mp3", "audio/file.mp3", "C:\\temp\\a.wav", "//host/file.mp3",
            "https://", "http:///file.mp3", "/audio/questions/not-an-id", "/audio/questions/"})
    void rejectsUnresolvedReferences(String value) {
        assertThat(QuestionAudioUrl.isValid(value)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/uploads/questions/audio/a.mp3", "https://example.com/audio?a=b",
            "http://example.org/a.wav", "/audio/questions/12345678-1234-1234-1234-123456789abc"})
    void acceptsExistingUrlFormats(String value) {
        assertThat(QuestionAudioUrl.isValid(value)).isTrue();
    }

    @Test
    void publicationQueryUsesParentFallbackAndChecksStoredIdWithoutAudioBytes() throws Exception {
        var db = new EmbeddedDatabaseBuilder().generateUniqueName(true).setType(EmbeddedDatabaseType.H2).build();
        try {
            var jdbc = new JdbcTemplate(db);
            jdbc.execute("CREATE TABLE questions(id bigint primary key, parent_id bigint, status varchar, skill_type varchar, audio_url varchar)");
            jdbc.execute("CREATE TABLE exam_questions(exam_id bigint, question_id bigint, section varchar)");
            jdbc.execute("CREATE TABLE question_audio_files(id varchar primary key)");
            String id = "12345678-1234-1234-1234-123456789abc";
            String path = "/audio/questions/" + id;
            jdbc.update("INSERT INTO question_audio_files VALUES (?)", id);
            jdbc.update("""
                    INSERT INTO questions VALUES
                    (1,null,'ACTIVE','LISTENING',?), (2,1,'ACTIVE','LISTENING',' '),
                    (3,1,'ACTIVE','LISTENING',?), (4,null,'ACTIVE','READING',null),
                    (5,null,'DRAFT','READING',null), (6,null,'ACTIVE','LISTENING','https://example.org/a.mp3')
                    """, path, path.replace("abc", "def"));
            jdbc.update("""
                    INSERT INTO exam_questions VALUES
                    (7,2,'LISTENING'), (7,3,'LISTENING'), (7,4,'READING'), (7,5,'READING'), (8,6,'LISTENING')
                    """);
            String sql = ExamQuestionRepository.class.getMethod("findPublicationChecks", Long.class)
                    .getAnnotation(Query.class).value().replace(":examId", "?");
            var rows = jdbc.queryForList(sql, 7L);
            assertThat(rows).extracting(r -> r.get("id")).containsExactly(2L, 3L, 5L);
            assertThat(rows.get(0).get("audioUrl")).isEqualTo(path);
            assertThat(rows.get(1).get("audioUrl")).isNull();
            assertThat(rows.get(2).get("status")).isEqualTo("DRAFT");
        } finally {
            db.shutdown();
        }
    }
}
