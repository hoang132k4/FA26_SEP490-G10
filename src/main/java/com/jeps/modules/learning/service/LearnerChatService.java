package com.jeps.modules.learning.service;

import com.jeps.modules.learning.entity.LearnerChat;
import com.jeps.modules.learning.entity.LearnerChatMessage;
import com.jeps.modules.learning.entity.LearnerChatQuota;
import com.jeps.modules.learning.repository.LearnerChatSearchRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.jeps.modules.exam.service.JavaAiEngineService;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
public class LearnerChatService {
    private static final int DAILY_MESSAGES = 10;
    private static final int DAILY_TOKENS = 8000;
    private static final int MAX_INPUT = 1000;
    private static final int MAX_OUTPUT = 2400;
    private static final Set<String> STOP = Set.of("là", "gì", "của", "và", "có", "cho", "về", "trong", "như", "thế", "nào", "hãy", "giải", "thích", "bài", "học", "mình", "tôi", "được", "không", "các", "một", "với", "khi", "ở", "này", "đó", "từ", "theo", "tại", "sao", "cách", "dùng", "ví", "dụ", "còn", "khác", "biệt", "nhau", "sánh");
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}]+");
    private static final Pattern SOURCE = Pattern.compile("Nguồn: \\[Xem bài học\\]\\(/learning/lessons/(\\d+)\\)|Nguồn: /learning/lessons/(\\d+)");
    private static final String QUESTION_SPLIT = "[?？;；\\n]+|(?i:\\s+và\\s+)";
    private final JdbcTemplate jdbc;
    private final LearnerChatSearchRepository search;
    private final JavaAiEngineService aiEngine;
    @PersistenceContext private EntityManager em;
    @org.springframework.context.annotation.Lazy @org.springframework.beans.factory.annotation.Autowired
    private LearnerChatService self;

    public LearnerChatService(JdbcTemplate jdbc, LearnerChatSearchRepository search,
                              @org.springframework.beans.factory.annotation.Value("${app.ai.gemini-api-key:}") String geminiApiKey,
                              @org.springframework.beans.factory.annotation.Value("${app.ai.gemini-model:gemini-3.5-flash-lite}") String geminiModel) {
        this.jdbc = jdbc;
        this.search = search;
        this.aiEngine = new JavaAiEngineService(geminiApiKey, geminiModel, 15_000);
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

    public ResponseEntity<?> ask(long userId, Map<String, Object> request) {
        Object raw = request == null ? null : request.get("question");
        String question = raw instanceof String s ? s.trim() : "";
        if (question.isEmpty() || question.length() > MAX_INPUT) return error(HttpStatus.BAD_REQUEST, "Câu hỏi phải có từ 1 đến 1000 ký tự.");
        boolean hasConversationContext = request.get("chatId") instanceof Number;
        if (!hasConversationContext && Arrays.stream(question.split(QUESTION_SPLIT))
                .flatMap(part -> terms(part).stream()).noneMatch(term -> term.codePointCount(0, term.length()) >= 3))
            return error(HttpStatus.BAD_REQUEST, "Hãy hỏi cụ thể hơn để tìm đúng nội dung bài học.");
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
        if (context.length() > 500) context = context.substring(0, 500);
        Long hint = null;
        if (!previous.isEmpty() && question.equalsIgnoreCase(Objects.toString(previous.get(0).get("question"), "").trim())
                && question.split(QUESTION_SPLIT).length == 1) {
            var source = SOURCE.matcher(Objects.toString(previous.get(0).get("answer"), ""));
            if (source.find()) {
                String id = source.group(1) != null ? source.group(1) : source.group(2);
                if (id != null) hint = Long.parseLong(id);
            }
        }
        String answer = answer(userId, question, context, hint);
        if (answer.length() > MAX_OUTPUT)
            return error(HttpStatus.BAD_REQUEST, "Nội dung trả lời vượt giới hạn. Vui lòng chia câu hỏi thành các tin nhắn ngắn hơn.");
        int cost = tokens(question) + tokens(answer);
        if (cost > before.get("remainingTokens"))
            return error(HttpStatus.TOO_MANY_REQUESTS, "Câu hỏi hoặc câu trả lời vượt số token còn lại hôm nay. Hãy hỏi ngắn hơn.");
        return self.saveAnswer(userId, chatId, question, answer, cost);
    }

    @Transactional(timeout = 12)
    public ResponseEntity<?> saveAnswer(long userId, Long chatId, String question, String answer, int cost) {
        jdbc.queryForObject("SELECT user_id FROM users WHERE user_id=? FOR UPDATE", Long.class, userId);
        if (chatId != null) owned(userId, chatId);
        Map<String, Integer> current = quota(userId);
        if (current.get("remainingMessages") == 0 || current.get("remainingTokens") == 0 || cost > current.get("remainingTokens"))
            return error(HttpStatus.TOO_MANY_REQUESTS, "Bạn đã hết hạn mức hôm nay. Lịch sử chat vẫn có thể xem.");
        if (tooSoon(userId))
            return error(HttpStatus.TOO_MANY_REQUESTS, "Vui lòng chờ vài giây trước khi hỏi tiếp.");
        if (!sourcesStillOwned(userId, answer))
            return error(HttpStatus.CONFLICT, "Quyền truy cập khóa học vừa thay đổi. Vui lòng hỏi lại.");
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

    private boolean sourcesStillOwned(long userId, String answer) {
        var matcher = SOURCE.matcher(answer);
        while (matcher.find()) {
            String id = matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
            if (id == null) continue;
            Boolean eligible = jdbc.queryForObject("""
                    SELECT EXISTS (SELECT 1 FROM lessons l JOIN course_registrations r ON r.course_id=l.course_id
                                   WHERE l.lesson_id=? AND l.status='ACTIVE' AND r.user_id=?
                                     AND r.status IN ('ACTIVE','COMPLETED'))
                    """, Boolean.class, Long.parseLong(id), userId);
            if (!Boolean.TRUE.equals(eligible)) return false;
        }
        return true;
    }

    private String answer(long userId, String question, String conversationContext, Long preferredLessonId) {
        Set<String> allTerms = terms(question);
        if (!conversationContext.isBlank()) {
            Set<String> combined = new LinkedHashSet<>(allTerms);
            combined.addAll(terms(conversationContext));
            allTerms = combined;
        }

        List<Map<String, Object>> owned = search.owned(userId, allTerms, preferredLessonId);
        if (preferredLessonId != null) owned.addAll(search.owned(userId, allTerms, null));

        List<RetrievedChunk> ranked = rankResults(owned, allTerms);
        if (ranked.isEmpty()) {
            List<Map<String, Object>> other = search.otherCourses(userId, allTerms);
            Map<String, Object> suggested = null;
            int suggestionScore = 0;
            for (Map<String, Object> row : other) {
                int score = ((Number) row.get("match_score")).intValue();
                if (score > suggestionScore) { suggestionScore = score; suggested = row; }
            }
            if (suggested != null && suggestionScore >= Math.min(2, allTerms.size()))
                return "Nội dung này có thể thuộc khóa ‘" + suggested.get("course_title")
                        + "’. Bạn có thể xem khóa học tại /courses/" + suggested.get("course_id")
                        + ". Mình không thể cung cấp nội dung khóa khi bạn chưa đăng ký.";
            return "Không tìm thấy kiến thức phù hợp trong khóa học bạn có quyền truy cập.";
        }

        String retrievedContext = ranked.stream().limit(3)
                .map(c -> "[Bài: " + c.title + " — Khóa: " + c.courseTitle + "]\n" + c.body)
                .collect(Collectors.joining("\n---\n"));
        String sources = ranked.stream().limit(3)
                .map(c -> "Nguồn: [Xem bài học](/learning/lessons/" + c.lessonId + ")")
                .distinct().collect(Collectors.joining("\n"));

        try {
            String prompt = """
                    Bạn là trợ lý học tiếng Nhật JLPT trên hệ thống JEPS. Trả lời bằng TIẾNG VIỆT, giữ nguyên từ khóa tiếng Nhật.

                    QUY TẮC BẮT BUỘC:
                    1. CHỈ trả lời dựa trên nội dung bài học bên dưới. KHÔNG bịa thêm kiến thức ngoài.
                    2. Nếu nội dung bài học không đủ để trả lời, nói rõ "Nội dung bài học chưa đề cập đến phần này".
                    3. Giải thích rõ ràng, dễ hiểu, có ví dụ minh họa từ nội dung bài học nếu có.
                    4. Trả lời ngắn gọn, tập trung vào câu hỏi, tối đa 200 từ.
                    5. Nếu learner hỏi nhiều ý, trả lời từng ý rõ ràng.
                    6. KHÔNG bao giờ đề cập rằng bạn đang đọc "nội dung bài học" hay "context". Trả lời tự nhiên như một giáo viên.

                    NỘI DUNG BÀI HỌC LIÊN QUAN:
                    %s

                    LỊCH SỬ HỘI THOẠI GẦN ĐÂY:
                    %s

                    CÂU HỎI CỦA LEARNER:
                    %s

                    Trả về JSON hợp lệ: {"answer": "<câu trả lời>"}
                    """.formatted(retrievedContext,
                    conversationContext.isBlank() ? "(Hội thoại mới)" : conversationContext,
                    question);
            String raw = aiEngine.generateJsonWithLlm(prompt, 0.3, 500);
            Map<String, Object> parsed = aiEngine.safeParseJsonObject(raw);
            String llmAnswer = parsed != null && parsed.get("answer") != null
                    ? String.valueOf(parsed.get("answer")).trim() : raw.trim();
            if (!llmAnswer.isBlank()) return llmAnswer + "\n" + sources;
        } catch (Exception ignored) {}

        return fallbackExcerptAnswer(ranked, allTerms) + "\n" + sources;
    }

    private record RetrievedChunk(long lessonId, String title, String courseTitle, String body, int score) {}

    private List<RetrievedChunk> rankResults(List<Map<String, Object>> rows, Set<String> terms) {
        Map<Long, RetrievedChunk> best = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            Object lid = row.get("lesson_id");
            if (lid == null) continue;
            long lessonId = ((Number) lid).longValue();
            String body = Objects.toString(row.get("body"), "").replaceAll("<[^>]*>", " ").replaceAll("\\s+", " ").trim();
            if (body.isBlank()) continue;
            String hay = body.toLowerCase(Locale.ROOT);
            int score = (int) terms.stream().filter(hay::contains).count();
            if (score < Math.min(2, terms.size())) continue;
            RetrievedChunk existing = best.get(lessonId);
            if (existing == null || score > existing.score)
                best.put(lessonId, new RetrievedChunk(lessonId,
                        Objects.toString(row.get("title"), ""),
                        Objects.toString(row.get("course_title"), ""),
                        body, score));
        }
        return best.values().stream()
                .sorted(Comparator.comparingInt(RetrievedChunk::score).reversed())
                .toList();
    }

    private String fallbackExcerptAnswer(List<RetrievedChunk> ranked, Set<String> terms) {
        return ranked.stream().limit(2).map(c -> {
            String ex = excerpt(c.body, terms);
            return ex.isBlank() ? "" : "Trích từ bài học ‘" + c.title + "’ (khóa ‘" + c.courseTitle + "’): " + ex;
        }).filter(s -> !s.isBlank()).collect(Collectors.joining("\n\n"));
    }

    private static String excerpt(String content, Set<String> terms) {
        if (content.isBlank()) return "";
        String[] sentences = content.split("(?<=[.!?。！？])\\s+|[\\r\\n]+");
        Set<String> uncovered = new LinkedHashSet<>(terms);
        Set<Integer> chosen = new TreeSet<>();
        for (int pick = 0; pick < 3 && !uncovered.isEmpty(); pick++) {
            int bestIndex = -1;
            int bestScore = 0;
            for (int i = 0; i < sentences.length; i++) {
                if (chosen.contains(i)) continue;
                String lower = sentences[i].toLowerCase(Locale.ROOT);
                int score = (int) uncovered.stream().filter(lower::contains).count();
                if (score > bestScore) { bestScore = score; bestIndex = i; }
            }
            if (bestIndex < 0) break;
            chosen.add(bestIndex);
            String lower = sentences[bestIndex].toLowerCase(Locale.ROOT);
            uncovered.removeIf(lower::contains);
        }
        List<String> selected = chosen.stream().map(i -> sentences[i].trim()).filter(s -> !s.isBlank()).toList();
        return String.join(" ", selected);
    }

    private static Set<String> terms(String value) {
        Set<String> words = new LinkedHashSet<>();
        var matcher = WORD.matcher(value.toLowerCase(Locale.ROOT));
        while (matcher.find()) if (!STOP.contains(matcher.group())) words.add(matcher.group());
        return words;
    }

    private static int tokens(String value) {
        long ascii = value.codePoints().filter(cp -> cp < 128).count();
        long nonAscii = value.codePoints().filter(cp -> cp >= 128).count();
        return Math.max(1, Math.toIntExact((ascii + 3) / 4 + nonAscii));
    }
    private static ResponseEntity<?> error(HttpStatus status, String message) { return ResponseEntity.status(status).body(Map.of("error", message)); }
}
