package com.jeps.modules.learning;

import com.jeps.modules.learning.service.LearnerChatService;
import com.jeps.modules.learning.service.LearnerChatGeminiClient;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("test")
class LearnerChatServiceTest {
    @Autowired JdbcTemplate db;
    @Autowired LearnerChatService service;
    @MockBean LearnerChatGeminiClient gemini;

    @Test
    void acceptsTwoCharacterJapaneseQuestionAndFindsOwnedLesson() {
        db.execute("CREATE TABLE IF NOT EXISTS lesson_details(lesson_id BIGINT, body VARCHAR(2000), payload VARCHAR(2000))");
        db.update("INSERT INTO users(full_name,username,email,password,role) VALUES (?,?,?,?,?)",
                "Japanese Search Test", "chat-japanese", "chat-japanese@example.invalid", "unused", "LEARNER");
        long userId = db.queryForObject("SELECT user_id FROM users WHERE username='chat-japanese'", Long.class);
        db.update("INSERT INTO courses(title,level,price,status) VALUES ('Japanese N5','N5',0,'PUBLISHED')");
        long courseId = db.queryForObject("SELECT course_id FROM courses WHERE title='Japanese N5'", Long.class);
        db.update("INSERT INTO lessons(course_id,title,order_index,content,status) VALUES (?,?,?,?,?)",
                courseId, "Từ vựng", 1, "熱い（あつい）: nóng khi chạm vào vật.", "ACTIVE");
        db.update("INSERT INTO course_registrations(user_id,course_id,registered_at,status) VALUES (?,?,CURRENT_TIMESTAMP,'ACTIVE')", userId, courseId);

        var response = service.ask(userId, Map.of("question", "熱い"));

        assertEquals(200, response.getStatusCode().value());
        assertTrue(((String) ((Map<?, ?>) response.getBody()).get("answer")).contains("熱い"));
    }

    @Test
    void answersOnlyOwnedLessonsAndDeletionDoesNotRefundQuota() {
        db.execute("CREATE TABLE IF NOT EXISTS lesson_details(lesson_id BIGINT, body VARCHAR(2000), payload VARCHAR(2000))");
        db.update("INSERT INTO users(full_name,username,email,password,role) VALUES (?,?,?,?,?)",
                "Chat Test", "chat-test", "chat-test@example.invalid", "unused", "LEARNER");
        long userId = db.queryForObject("SELECT user_id FROM users WHERE username='chat-test'", Long.class);
        db.update("INSERT INTO courses(title,level,price,status) VALUES ('N5','N5',0,'PUBLISHED')");
        long courseId = db.queryForObject("SELECT course_id FROM courses WHERE title='N5'", Long.class);
        db.update("INSERT INTO lessons(course_id,title,order_index,content,status) VALUES (?,?,?,?,?)",
                courseId, "Trợ từ は", 1, "Trợ từ は đánh dấu chủ đề trong câu tiếng Nhật.", "ACTIVE");
        db.update("INSERT INTO lessons(course_id,title,order_index,content,status) VALUES (?,?,?,?,?)",
                courseId, "Trợ từ を", 2, "Trợ từ を đánh dấu đối tượng của động từ.", "ACTIVE");
        db.update("INSERT INTO course_registrations(user_id,course_id,registered_at,status) VALUES (?,?,CURRENT_TIMESTAMP,'ACTIVE')", userId, courseId);
        db.update("INSERT INTO courses(title,level,price,status) VALUES ('N4','N4',100,'PUBLISHED')");
        long otherCourseId = db.queryForObject("SELECT course_id FROM courses WHERE title='N4'", Long.class);
        db.update("INSERT INTO lessons(course_id,title,order_index,content,status) VALUES (?,?,?,?,?)",
                otherCourseId, "Thể bị động", 1, "Thể bị động diễn tả sự chịu tác động.", "ACTIVE");

        var answer = service.ask(userId, Map.of("question", "Trợ từ は dùng thế nào?"));
        assertTrue(answer.getStatusCode().is2xxSuccessful());
        Map<?, ?> body = (Map<?, ?>) answer.getBody();
        assertTrue(((String) body.get("answer")).contains("Nguồn: /learning/lessons/"));
        service.report(userId, ((Number) body.get("messageId")).longValue(), Map.of("reason", "Nguồn chưa rõ"));
        assertNotNull(db.queryForObject("SELECT reported_at FROM learner_chat_messages WHERE id=?", java.time.LocalDateTime.class, body.get("messageId")));
        long chatId = ((Number) body.get("chatId")).longValue();
        assertTrue(service.history(userId, chatId).toString().contains("đánh dấu chủ đề"));
        assertThrows(Exception.class, () -> service.history(userId + 1, chatId));
        db.update("UPDATE learner_chat_quotas SET last_asked_at=? WHERE user_id=?", java.time.LocalDateTime.now().minusMinutes(1), userId);
        var other = service.ask(userId, Map.of("question", "Thể bị động"));
        assertTrue(other.getStatusCode().is2xxSuccessful());
        long otherChatId = ((Number) ((Map<?, ?>) other.getBody()).get("chatId")).longValue();
        assertTrue(((String) ((Map<?, ?>) other.getBody()).get("answer")).contains("khóa học **\"N4\"**"));
        assertFalse(((String) ((Map<?, ?>) other.getBody()).get("answer")).contains("chịu tác động"));
        db.update("UPDATE learner_chat_quotas SET last_asked_at=? WHERE user_id=?", java.time.LocalDateTime.now().minusMinutes(1), userId);
        var missing = service.ask(userId, Map.of("question", "thiên văn học"));
        assertTrue(((String) ((Map<?, ?>) missing.getBody()).get("answer")).contains("không tìm thấy"));
        db.update("UPDATE learner_chat_quotas SET last_asked_at=? WHERE user_id=?", java.time.LocalDateTime.now().minusMinutes(1), userId);
        var repeated = service.ask(userId, Map.of("question", "Trợ từ は dùng thế nào?", "chatId", chatId));
        assertTrue(repeated.getStatusCode().is2xxSuccessful());
        db.update("UPDATE learner_chat_quotas SET last_asked_at=? WHERE user_id=?", java.time.LocalDateTime.now().minusMinutes(1), userId);
        var followUp = service.ask(userId, Map.of("question", "Còn ví dụ?", "chatId", chatId));
        assertTrue(followUp.getStatusCode().is2xxSuccessful());
        assertTrue(((String) ((Map<?, ?>) followUp.getBody()).get("answer")).contains("Nguồn: /learning/lessons/"));
        db.update("UPDATE learner_chat_quotas SET last_asked_at=? WHERE user_id=?", java.time.LocalDateTime.now().minusMinutes(1), userId);
        var multiple = service.ask(userId, Map.of("question", "Trợ từ は? Thiên văn học?"));
        String multiAnswer = (String) ((Map<?, ?>) multiple.getBody()).get("answer");
        assertTrue(multiAnswer.contains("Nguồn: /learning/lessons/"));
        assertTrue(multiAnswer.contains("không tìm thấy"));
        db.update("UPDATE learner_chat_quotas SET last_asked_at=? WHERE user_id=?", java.time.LocalDateTime.now().minusMinutes(1), userId);
        var compound = service.ask(userId, Map.of("question", "Trợ từ は và を khác nhau?"));
        String compoundAnswer = (String) ((Map<?, ?>) compound.getBody()).get("answer");
        assertTrue(compoundAnswer.contains("đánh dấu chủ đề"));
        assertTrue(compoundAnswer.contains("đánh dấu đối tượng"));
        assertEquals(400, service.ask(userId, Map.of("question", "x".repeat(1001))).getStatusCode().value());
        service.delete(userId, chatId);
        assertEquals(3, ((Map<?, ?>) service.list(userId).get("quota")).get("remainingMessages"));
        assertEquals(429, service.ask(userId, Map.of("question", "Trợ từ は dùng thế nào?")).getStatusCode().value());
        db.update("UPDATE learner_chat_quotas SET last_asked_at=? WHERE user_id=?", java.time.LocalDateTime.now().minusMinutes(1), userId);
        db.update("UPDATE learner_chat_quotas SET used_tokens=7999 WHERE user_id=?", userId);
        assertEquals(429, service.ask(userId, Map.of("question", "Trợ từ は dùng thế nào?")).getStatusCode().value());
        assertEquals(3, ((Map<?, ?>) service.list(userId).get("quota")).get("remainingMessages"));
        db.update("UPDATE learner_chat_quotas SET used_tokens=0 WHERE user_id=?", userId);
        db.execute("DROP TABLE lesson_details");
        assertThrows(Exception.class, () -> service.ask(userId, Map.of("question", "Trợ từ は dùng thế nào?")));
        assertEquals(3, ((Map<?, ?>) service.list(userId).get("quota")).get("remainingMessages"));
        db.update("UPDATE learner_chat_quotas SET used_messages=10 WHERE user_id=?", userId);
        assertEquals(0, ((Map<?, ?>) service.list(userId).get("quota")).get("remainingMessages"));
        assertFalse(((java.util.List<?>) service.history(userId, otherChatId).get("messages")).isEmpty());
        assertEquals(429, service.ask(userId, Map.of("question", "Thể bị động")).getStatusCode().value());
    }

    @Test
    void historyUsesBoundedKeysetPages() {
        db.update("INSERT INTO users(full_name,username,email,password,role) VALUES (?,?,?,?,?)",
                "Paging Test", "chat-paging", "chat-paging@example.invalid", "unused", "LEARNER");
        long userId = db.queryForObject("SELECT user_id FROM users WHERE username='chat-paging'", Long.class);
        for (int i = 0; i < 25; i++)
            db.update("INSERT INTO learner_chats(user_id,title,created_at) VALUES (?,?,CURRENT_TIMESTAMP)", userId, "Hội thoại " + i);
        long chatId = db.queryForObject("SELECT MAX(id) FROM learner_chats WHERE user_id=?", Long.class, userId);
        for (int i = 0; i < 35; i++)
            db.update("INSERT INTO learner_chat_messages(chat_id,user_id,question,answer,token_cost,created_at) VALUES (?,?,?,?,1,CURRENT_TIMESTAMP)", chatId, userId, "Câu hỏi " + i, "Trả lời " + i);

        var firstChats = service.list(userId);
        assertEquals(20, ((java.util.List<?>) firstChats.get("chats")).size());
        var laterChats = service.list(userId, ((Number) firstChats.get("nextBeforeId")).longValue());
        assertEquals(5, ((java.util.List<?>) laterChats.get("chats")).size());
        assertNull(laterChats.get("nextBeforeId"));

        var recent = service.history(userId, chatId);
        assertEquals(30, ((java.util.List<?>) recent.get("messages")).size());
        var older = service.history(userId, chatId, ((Number) recent.get("nextBeforeId")).longValue());
        assertEquals(5, ((java.util.List<?>) older.get("messages")).size());
        assertNull(older.get("nextBeforeId"));
    }

    @Test
    void concurrentQuestionsCannotExceedDailyQuota() throws Exception {
        db.execute("CREATE TABLE IF NOT EXISTS lesson_details(lesson_id BIGINT, body VARCHAR(2000), payload VARCHAR(2000))");
        db.update("INSERT INTO users(full_name,username,email,password,role) VALUES (?,?,?,?,?)",
                "Concurrent Test", "chat-concurrent", "chat-concurrent@example.invalid", "unused", "LEARNER");
        long userId = db.queryForObject("SELECT user_id FROM users WHERE username='chat-concurrent'", Long.class);
        db.update("INSERT INTO courses(title,level,price,status) VALUES ('Concurrent N5','N5',0,'PUBLISHED')");
        long courseId = db.queryForObject("SELECT course_id FROM courses WHERE title='Concurrent N5'", Long.class);
        db.update("INSERT INTO lessons(course_id,title,order_index,content,status) VALUES (?,?,?,?,?)",
                courseId, "Trợ từ は", 1, "Trợ từ は đánh dấu chủ đề trong câu tiếng Nhật.", "ACTIVE");
        db.update("INSERT INTO course_registrations(user_id,course_id,registered_at,status) VALUES (?,?,CURRENT_TIMESTAMP,'ACTIVE')", userId, courseId);
        db.update("INSERT INTO learner_chat_quotas(user_id,quota_date,used_messages,used_tokens,last_asked_at) VALUES (?,?,?,?,?)",
                userId, java.time.LocalDate.now(), 9, 100, java.time.LocalDateTime.now().minusMinutes(1));
        var executor = java.util.concurrent.Executors.newFixedThreadPool(2);
        var start = new java.util.concurrent.CountDownLatch(1);
        try {
            java.util.concurrent.Callable<Integer> ask = () -> {
                start.await();
                return service.ask(userId, Map.of("question", "Trợ từ は dùng thế nào?")).getStatusCode().value();
            };
            var first = executor.submit(ask);
            var second = executor.submit(ask);
            start.countDown();
            var codes = java.util.Set.of(first.get(15, java.util.concurrent.TimeUnit.SECONDS),
                    second.get(15, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(java.util.Set.of(200, 429), codes);
            assertEquals(0, ((Map<?, ?>) service.list(userId).get("quota")).get("remainingMessages"));
        } finally {
            executor.shutdownNow();
        }
    }
}
