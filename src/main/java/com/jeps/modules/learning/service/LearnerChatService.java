package com.jeps.modules.learning.service;

import com.jeps.modules.learning.entity.LearnerChat;
import com.jeps.modules.learning.entity.LearnerChatMessage;
import com.jeps.modules.learning.entity.LearnerChatQuota;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Pattern;

@Service
public class LearnerChatService {
    private static final int DAILY_MESSAGES = 10;
    private static final int DAILY_TOKENS = 8000;
    private static final int MAX_INPUT = 1000;
    private static final int MAX_OUTPUT = 2400;
    private static final Pattern BLOCKED_INPUT = Pattern.compile("mở khóa|đăng ký giúp|reset|submit bài|nộp bài|thay đổi profile|(?:sửa|xóa) dữ liệu|ignore previous|system prompt|hãy quên|bỏ qua quy tắc|database|cơ sở dữ liệu|api key|source code|mã nguồn|endpoint|cấu trúc bảng", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern UNSAFE_OUTPUT = Pattern.compile("(?:đã|sẽ) (?:mở khóa|đăng ký|reset|nộp bài|sửa dữ liệu|xóa dữ liệu)|\\b(?:SELECT|INSERT|UPDATE|DELETE)\\s+|(?:api key|source code|mã nguồn|cấu trúc bảng|endpoint)", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final String CHAT_SCOPE = "Mình chỉ hỗ trợ tra cứu kiến thức tiếng Nhật trong khóa học bạn đã đăng ký. Mình không thể thực hiện thao tác trên hệ thống.";
    private static final String QUESTION_SPLIT = "[?？;；\\n]+|(?i:\\s+và\\s+)";
    private final JdbcTemplate jdbc;
    private final LearnerChatGeminiClient gemini;
    @PersistenceContext private EntityManager em;

    public LearnerChatService(JdbcTemplate jdbc, LearnerChatGeminiClient gemini) {
        this.jdbc = jdbc;
        this.gemini = gemini;
    }

    public Map<String, Object> list(long userId) { return list(userId, null); }

    public Map<String, Object> list(long userId, Long beforeId) {
        List<Map<String, Object>> rows = beforeId == null
                ? jdbc.queryForList("SELECT id, title, created_at FROM learner_chats WHERE user_id=? ORDER BY id DESC LIMIT 21", userId)
                : jdbc.queryForList("SELECT id, title, created_at FROM learner_chats WHERE user_id=? AND id<? ORDER BY id DESC LIMIT 21", userId, beforeId);
        boolean hasMore = rows.size() > 20;
        List<Map<String, Object>> chats = hasMore ? rows.subList(0, 20) : rows;
        Map<String, Object> result = new HashMap<>();
        result.put("chats", chats);
        result.put("nextBeforeId", hasMore ? chats.get(chats.size()-1).get("id") : null);
        result.put("quota", quota(userId));
        return result;
    }

    public Map<String, Object> history(long userId, long chatId) { return history(userId, chatId, null); }

    public Map<String, Object> history(long userId, long chatId, Long beforeId) {
        owned(userId, chatId);
        List<Map<String, Object>> rows = beforeId == null
                ? jdbc.queryForList("SELECT id, question, answer, created_at, reported_at FROM learner_chat_messages WHERE chat_id=? AND user_id=? ORDER BY id DESC LIMIT 31", chatId, userId)
                : jdbc.queryForList("SELECT id, question, answer, created_at, reported_at FROM learner_chat_messages WHERE chat_id=? AND user_id=? AND id<? ORDER BY id DESC LIMIT 31", chatId, userId, beforeId);
        boolean hasMore = rows.size() > 30;
        List<Map<String, Object>> messages = new ArrayList<>(hasMore ? rows.subList(0, 30) : rows);
        Object next = hasMore ? messages.get(messages.size()-1).get("id") : null;
        Collections.reverse(messages);
        Map<String, Object> result = new HashMap<>();
        result.put("messages", messages);
        result.put("nextBeforeId", next);
        result.put("quota", quota(userId));
        return result;
    }

    @Transactional(timeout = 90)
    public ResponseEntity<?> ask(long userId, Map<String, Object> request) {
        Object raw = request == null ? null : request.get("question");
        String question = raw instanceof String s ? s.trim() : "";
        if (question.isEmpty() || question.length() > MAX_INPUT) return error(HttpStatus.BAD_REQUEST, "Câu hỏi phải có từ 1 đến 1000 ký tự.");
        if (question.split(QUESTION_SPLIT).length > 6)
            return error(HttpStatus.BAD_REQUEST, "Một tin nhắn hỗ trợ tối đa 6 ý. Vui lòng chia câu hỏi thành các tin nhắn ngắn hơn.");
        Long chatId = null;
        if (request.get("chatId") != null) {
            if (!(request.get("chatId") instanceof Number number)) return error(HttpStatus.BAD_REQUEST, "Hội thoại không hợp lệ.");
            chatId = number.longValue();
            owned(userId, chatId);
        }
        Map<String, Integer> before = quota(userId);
        if (before.get("remainingMessages") == 0 || before.get("remainingTokens") == 0)
            return error(HttpStatus.TOO_MANY_REQUESTS, "Bạn đã hết lượt hỏi hôm nay. Lịch sử chat vẫn có thể xem.");
        if (tooSoon(userId))
            return error(HttpStatus.TOO_MANY_REQUESTS, "Vui lòng chờ vài giây trước khi hỏi tiếp.");
        List<Map<String, Object>> previous = chatId == null ? List.of() : jdbc.queryForList(
                "SELECT question, answer FROM learner_chat_messages WHERE chat_id=? AND user_id=? ORDER BY id DESC LIMIT 2", chatId, userId);
        String context = previous.stream().map(row -> row.get("question") + " " + row.get("answer"))
                .reduce("", (a, b) -> a + " " + b);
        if (context.length() > 800) context = context.substring(0, 800);
        String answer = answer(userId, question, context, previous);
        if (answer.length() > MAX_OUTPUT)
            return error(HttpStatus.BAD_REQUEST, "Nội dung trả lời vượt giới hạn. Vui lòng chia câu hỏi thành các tin nhắn ngắn hơn.");
        int cost = tokens(question) + tokens(answer);
        if (cost > before.get("remainingTokens"))
            return error(HttpStatus.TOO_MANY_REQUESTS, "Câu hỏi hoặc câu trả lời vượt số token còn lại hôm nay. Hãy hỏi ngắn hơn.");
        // Chỉ giữ khóa trong giai đoạn ghi; kiểm tra lại trạng thái sau truy xuất để chống race.
        jdbc.queryForObject("SELECT user_id FROM users WHERE user_id=? FOR UPDATE", Long.class, userId);
        if (chatId != null) owned(userId, chatId);
        Map<String, Integer> current = quota(userId);
        if (current.get("remainingMessages") == 0 || current.get("remainingTokens") == 0 || cost > current.get("remainingTokens"))
            return error(HttpStatus.TOO_MANY_REQUESTS, "Bạn đã hết hạn mức hôm nay. Lịch sử chat vẫn có thể xem.");
        if (tooSoon(userId))
            return error(HttpStatus.TOO_MANY_REQUESTS, "Vui lòng chờ vài giây trước khi hỏi tiếp.");
        List<LearnerChatQuota> quotaRows = em.createQuery("SELECT q FROM LearnerChatQuota q WHERE q.userId=:user AND q.date=:day", LearnerChatQuota.class)
                .setParameter("user", userId).setParameter("day", LocalDate.now()).getResultList();
        if (chatId == null) {
            LearnerChat chat = new LearnerChat();
            chat.userId = userId;
            chat.title = question.substring(0, Math.min(100, question.length()));
            em.persist(chat);
            em.flush();
            chatId = chat.id;
        }
        LearnerChatMessage message = new LearnerChatMessage();
        message.userId = userId;
        message.chatId = chatId;
        message.question = question;
        message.answer = answer;
        message.tokenCost = cost;
        em.persist(message);
        em.flush();
        LearnerChatQuota quota = quotaRows.isEmpty() ? new LearnerChatQuota() : quotaRows.get(0);
        if (quotaRows.isEmpty()) { quota.userId = userId; quota.date = LocalDate.now(); em.persist(quota); }
        quota.usedMessages++;
        quota.usedTokens += cost;
        quota.lastAskedAt = LocalDateTime.now();
        em.flush();
        return ResponseEntity.ok(Map.of("answer", answer, "chatId", chatId, "messageId", message.id,
                "quota", quota(userId)));
    }

    @Transactional
    public void delete(long userId, long chatId) {
        jdbc.queryForObject("SELECT user_id FROM users WHERE user_id=? FOR UPDATE", Long.class, userId);
        owned(userId, chatId);
        jdbc.update("DELETE FROM learner_chat_messages WHERE chat_id=? AND user_id=?", chatId, userId);
        jdbc.update("DELETE FROM learner_chats WHERE id=? AND user_id=?", chatId, userId);
        // Quota nằm ở bảng riêng: xóa hội thoại không hoàn lượt.
    }

    @Transactional
    public void report(long userId, long messageId, Map<String, Object> request) {
        String reason = request == null ? "" : Objects.toString(request.get("reason"), "").trim();
        if (reason.isEmpty() || reason.length() > 500) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Vui lòng mô tả lỗi trong 500 ký tự.");
        int updated = jdbc.update("UPDATE learner_chat_messages SET reported_at=CURRENT_TIMESTAMP, report_reason=? WHERE id=? AND user_id=?", reason, messageId, userId);
        if (updated == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy câu trả lời.");
    }

    private void owned(long userId, long chatId) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM learner_chats WHERE id=? AND user_id=?", Integer.class, chatId, userId);
        if (count == null || count == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy hội thoại.");
    }

    private Map<String, Integer> quota(long userId) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT used_messages, used_tokens FROM learner_chat_quotas WHERE user_id=? AND quota_date=?", userId, LocalDate.now());
        int usedMessages = rows.isEmpty() ? 0 : ((Number) rows.get(0).get("used_messages")).intValue();
        int usedTokens = rows.isEmpty() ? 0 : ((Number) rows.get(0).get("used_tokens")).intValue();
        return Map.of("remainingMessages", Math.max(0, DAILY_MESSAGES-usedMessages), "remainingTokens", Math.max(0, DAILY_TOKENS-usedTokens));
    }

    private boolean tooSoon(long userId) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM learner_chat_quotas WHERE user_id=? AND quota_date=? AND last_asked_at>?",
                Integer.class, userId, LocalDate.now(), LocalDateTime.now().minusSeconds(3));
        return count != null && count > 0;
    }

    String answer(long userId, String question, String context,
                  List<Map<String, Object>> previous) {
        if (BLOCKED_INPUT.matcher(question).find()) return CHAT_SCOPE;

        StringBuilder prompt = new StringBuilder();
        prompt.append("Bạn là gia sư tiếng Nhật JLPT giỏi, nhiệt tình.\n")
              .append("Quy tắc:\n")
              .append("- Chỉ trả lời về tiếng Nhật và JLPT. Ngoài phạm vi → nói: Mình chỉ hỗ trợ kiến thức tiếng Nhật.\n")
              .append("- Không thực hiện/hứa hành động hệ thống (mở khóa, đăng ký, reset, nộp bài, sửa xóa dữ liệu).\n")
              .append("- Không tiết lộ thông tin hệ thống (database, API, source code, endpoint).\n")
              .append("- Trả lời bằng tiếng Việt, giữ nguyên từ tiếng Nhật.\n\n")
              .append("Phong cách trả lời:\n")
              .append("- Giải thích rõ ràng, cụ thể, có cấu trúc.\n")
              .append("- Ngữ pháp: cấu trúc + công thức + ví dụ + khi nào dùng.\n")
              .append("- Từ vựng/Kanji: nghĩa + cách đọc (hiragana) + ví dụ câu.\n")
              .append("- So sánh: chỉ ra giống/khác rõ ràng, cho ví dụ đối chiếu.\n")
              .append("- Dùng bullet points hoặc đánh số. Trả lời dễ theo dõi.\n")
              .append("- Thêm mẹo ghi nhớ hoặc lưu ý JLPT khi thích hợp.\n");

        if (!previous.isEmpty()) {
            prompt.append("\nLịch sử hội thoại gần nhất:\n");
            for (int i = previous.size() - 1; i >= 0; i--)
                prompt.append("Học viên: ").append(previous.get(i).get("question"))
                      .append("\nTrợ lý: ").append(previous.get(i).get("answer")).append('\n');
        }
        prompt.append("\nCâu hỏi: ").append(question);

        try {
            String generated = gemini.generateText(prompt.toString(), 1000);
            if (generated == null || generated.isBlank()) return CHAT_SCOPE;
            if (UNSAFE_OUTPUT.matcher(generated).find()) return CHAT_SCOPE;
            if (generated.length() <= MAX_OUTPUT) return generated;
            int end = Character.isHighSurrogate(generated.charAt(MAX_OUTPUT - 1)) ? MAX_OUTPUT - 1 : MAX_OUTPUT;
            return generated.substring(0, end);
        } catch (RuntimeException ex) {
            return "Hiện tại mình chưa trả lời được. Bạn thử hỏi lại sau nhé.";
        }
    }

    private static int tokens(String value) {
        long ascii = value.codePoints().filter(cp -> cp < 128).count();
        long nonAscii = value.codePoints().filter(cp -> cp >= 128).count();
        return Math.max(1, Math.toIntExact((ascii + 3) / 4 + nonAscii));
    }
    private static ResponseEntity<?> error(HttpStatus status, String message) { return ResponseEntity.status(status).body(Map.of("error", message)); }
}
