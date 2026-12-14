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
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("test")
class LearnerChatServiceTest {
    @Autowired JdbcTemplate db;
    @Autowired LearnerChatService service;
    @MockBean LearnerChatGeminiClient gemini;

    @Test
    void directAnswersRespectOwnershipAndDeletionDoesNotRefundQuota() {
        when(gemini.generateText(anyString(), eq(1000))).thenReturn("は đánh dấu chủ đề.", "熱い nghĩa là nóng.");
        db.update("INSERT INTO users(full_name,username,email,password,role) VALUES (?,?,?,?,?)",
                "Chat Test", "chat-test", "chat-test@example.invalid", "unused", "LEARNER");
        long userId = db.queryForObject("SELECT user_id FROM users WHERE username='chat-test'", Long.class);
        var answer = service.ask(userId, Map.of("question", "Trợ từ は dùng thế nào?"));
        assertTrue(answer.getStatusCode().is2xxSuccessful());
        Map<?, ?> body = (Map<?, ?>) answer.getBody();
        assertEquals("は đánh dấu chủ đề.", body.get("answer"));
        service.report(userId, ((Number) body.get("messageId")).longValue(), Map.of("reason", "Nguồn chưa rõ"));
        assertNotNull(db.queryForObject("SELECT reported_at FROM learner_chat_messages WHERE id=?", java.time.LocalDateTime.class, body.get("messageId")));
        long chatId = ((Number) body.get("chatId")).longValue();
        assertTrue(service.history(userId, chatId).toString().contains("đánh dấu chủ đề"));
        assertThrows(Exception.class, () -> service.history(userId + 1, chatId));
        db.update("UPDATE learner_chat_quotas SET last_asked_at=? WHERE user_id=?", java.time.LocalDateTime.now().minusMinutes(1), userId);
        var other = service.ask(userId, Map.of("question", "熱い"));
        assertEquals(200, other.getStatusCode().value());
        long otherChatId = ((Number) ((Map<?, ?>) other.getBody()).get("chatId")).longValue();
        assertEquals("熱い nghĩa là nóng.", ((Map<?, ?>) other.getBody()).get("answer"));
        assertEquals(400, service.ask(userId, Map.of("question", "一?二?三?四?五?六?七")).getStatusCode().value());
        assertEquals(400, service.ask(userId, Map.of("question", "x".repeat(1001))).getStatusCode().value());
        service.delete(userId, chatId);
        assertEquals(8, ((Map<?, ?>) service.list(userId).get("quota")).get("remainingMessages"));
        assertEquals(429, service.ask(userId, Map.of("question", "Trợ từ は dùng thế nào?")).getStatusCode().value());
        db.update("UPDATE learner_chat_quotas SET last_asked_at=? WHERE user_id=?", java.time.LocalDateTime.now().minusMinutes(1), userId);
        db.update("UPDATE learner_chat_quotas SET used_tokens=7999 WHERE user_id=?", userId);
        assertEquals(429, service.ask(userId, Map.of("question", "Trợ từ は dùng thế nào?")).getStatusCode().value());
        assertEquals(8, ((Map<?, ?>) service.list(userId).get("quota")).get("remainingMessages"));
        db.update("UPDATE learner_chat_quotas SET used_tokens=0 WHERE user_id=?", userId);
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
    void shortQuestionAndFollowUpsUseOnlyTwoMostRecentTurns() {
        db.update("INSERT INTO users(full_name,username,email,password,role) VALUES (?,?,?,?,?)",
                "Context Test", "chat-context", "chat-context@example.invalid", "unused", "LEARNER");
        long userId = db.queryForObject("SELECT user_id FROM users WHERE username='chat-context'", Long.class);
        when(gemini.generateText(anyString(), eq(1000))).thenReturn("Câu cũ", "Ví dụ một", "Ví dụ hai", "So sánh");
        var first = service.ask(userId, Map.of("question", "wa"));
        assertEquals(200, first.getStatusCode().value());
        Object chatId = ((Map<?, ?>) first.getBody()).get("chatId");
        for (String question : java.util.List.of("は", "が", "Khác nhau thế nào?")) {
            db.update("UPDATE learner_chat_quotas SET last_asked_at=? WHERE user_id=?",
                    java.time.LocalDateTime.now().minusMinutes(1), userId);
            assertEquals(200, service.ask(userId, Map.of("question", question, "chatId", chatId)).getStatusCode().value());
        }
        verify(gemini).generateText(argThat(p -> p.endsWith("Khác nhau thế nào?") && !p.contains("Câu cũ")
                && p.contains("Ví dụ một") && p.indexOf("Ví dụ một") < p.indexOf("Ví dụ hai")), eq(1000));
    }

    @Test
    void concurrentQuestionsCannotExceedDailyQuota() throws Exception {
        when(gemini.generateText(anyString(), eq(1000))).thenReturn("は đánh dấu chủ đề.");
        db.update("INSERT INTO users(full_name,username,email,password,role) VALUES (?,?,?,?,?)",
                "Concurrent Test", "chat-concurrent", "chat-concurrent@example.invalid", "unused", "LEARNER");
        long userId = db.queryForObject("SELECT user_id FROM users WHERE username='chat-concurrent'", Long.class);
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
