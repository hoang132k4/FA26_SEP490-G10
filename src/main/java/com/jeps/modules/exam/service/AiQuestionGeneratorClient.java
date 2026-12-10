package com.jeps.modules.exam.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.common.util.QuestionOptionsCodec;
import com.jeps.modules.exam.dto.AiParaphraseDtos.*;
import com.jeps.modules.question.entity.Question;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;

/**
 * Pure-Java AI Client:
 * - LLM: Google Gemini API (gemini-3.5-flash-lite)
 * - Semantic Similarity: Gemini Embedding API -> fallback Unicode N-Gram Cosine
 * Similarity trong Java
 * Kiến trúc thuần Java, không phụ thuộc sidecar bên ngoài.
 */
@Slf4j
@Service
public class AiQuestionGeneratorClient {

    private static final double DEFAULT_MIN_SIM = 0.72;
    private static final double DEFAULT_MAX_SIM = 0.98;
    private static final double INTER_VARIANT_DEDUP_SIM = 0.96;

    private static final List<String> DIVERSE_ANGLES = List.of(
            "giữ nguyên ý nghĩa và chủ đề chính, chỉ thay đổi cách diễn đạt bề mặt hoặc trật tự cụm từ trong câu",
            "giữ nguyên bối cảnh cốt lõi, thay đổi chủ ngữ/tên riêng hoặc trạng từ chỉ thời gian/tần suất tương đương",
            "chuyển đổi nhẹ sắc thái lịch sự/thông thường (です・ます <-> thể thường) hoặc đổi sang dạng phủ định/nghi vấn giữ nguyên nghĩa kiểm tra",
            "diễn đạt lại vế câu bằng từ đồng nghĩa/cấu trúc tương đương cùng cấp độ JLPT nhưng vẫn giữ 75-90% ngữ nghĩa gốc",
            "giữ nguyên từ khóa/ngữ pháp mục tiêu và ngữ cảnh chính, viết lại phần mở đầu hoặc phần kết câu cho tự nhiên");

    private final JavaAiEngineService aiEngine;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ExecutorService aiBatchExecutor = Executors.newFixedThreadPool(2);

    /**
     * Constructor cho Unit Test (truyền baseUrl offline như http://127.0.0.1:59999
     * để test fallback).
     */
    public AiQuestionGeneratorClient(String baseUrl) {
        this(baseUrl, 90_000);
    }

    public AiQuestionGeneratorClient(String ignoredBaseUrl, int readTimeoutMs) {
        this.aiEngine = new JavaAiEngineService("", "gemini-3.5-flash-lite", readTimeoutMs, false);
    }

    @Autowired
    public AiQuestionGeneratorClient(
            @Value("${app.ai.gemini-api-key:}") String geminiApiKey,
            @Value("${app.ai.gemini-model:gemini-3.5-flash-lite}") String geminiModel,
            @Value("${app.ai.read-timeout-ms:90000}") int readTimeoutMs) {
        this.aiEngine = new JavaAiEngineService(geminiApiKey, geminiModel, readTimeoutMs);
    }

    public AiParaphraseResult paraphraseQuestion(Question source, int numVariants, List<String> existingContents) {
        return paraphraseQuestion(source, numVariants, existingContents, true, 2);
    }

    public AiParaphraseResult paraphraseQuestion(Question source, int numVariants, List<String> existingContents,
            boolean includeExplanation, int maxAttempts) {
        if (source == null || source.getContent() == null || source.getContent().isBlank()) {
            return new AiParaphraseResult(true, "Câu hỏi gốc không có nội dung hợp lệ.", List.of(), List.of());
        }

        List<QuestionOptionsCodec.ParsedOption> parsedOptions = QuestionOptionsCodec.parse(
                source.getId() != null ? source.getId() : 0L,
                source.getOptions(),
                source.getAnswerKey());
        if (parsedOptions.size() < 2) {
            return new AiParaphraseResult(true, "Câu hỏi gốc chưa đủ lựa chọn trắc nghiệm.", List.of(), List.of());
        }

        List<String> optionTexts = parsedOptions.stream()
                .map(QuestionOptionsCodec.ParsedOption::text)
                .toList();
        String correctAnswer = parsedOptions.stream()
                .filter(QuestionOptionsCodec.ParsedOption::isCorrect)
                .map(QuestionOptionsCodec.ParsedOption::text)
                .findFirst()
                .orElse(optionTexts.get(0));

        int targetCount = Math.max(1, Math.min(numVariants, 5));
        int attempts = Math.max(1, Math.min(maxAttempts, 3));
        String jlptLevel = source.getJlptLevel() != null ? source.getJlptLevel() : "N4";
        String category = source.getSkillType() != null ? source.getSkillType() : "VOCABULARY";

        List<GeneratedVariant> accepted = new ArrayList<>();
        List<GeneratedVariant> rejected = new ArrayList<>();
        Set<String> seenTexts = new HashSet<>();
        seenTexts.add(source.getContent().replaceAll("\\s+", ""));
        if (existingContents != null) {
            for (String ex : existingContents) {
                if (ex != null)
                    seenTexts.add(ex.replaceAll("\\s+", ""));
            }
        }

        boolean anyReachable = false;
        for (int attempt = 0; attempt < attempts; attempt++) {
            int needed = targetCount - accepted.size();
            if (needed <= 0)
                break;

            List<String> alreadyGenerated = accepted.stream().map(GeneratedVariant::content).toList();
            String avoidBlock = alreadyGenerated.isEmpty()
                    ? ""
                    : "\nDo NOT repeat or closely mimic these already-generated variants: "
                            + toJsonSafe(alreadyGenerated);
            if (attempt > 0 && !rejected.isEmpty()) {
                long tooLow = rejected.stream()
                        .filter(r -> r.semanticSimilarity() != null && r.semanticSimilarity() < DEFAULT_MIN_SIM)
                        .count();
                long tooHigh = rejected.stream()
                        .filter(r -> r.semanticSimilarity() != null && r.semanticSimilarity() > DEFAULT_MAX_SIM)
                        .count();
                if (tooLow > 0) {
                    avoidBlock += "\nIMPORTANT ADJUSTMENT: Previous variants drifted too far in meaning (similarity < 0.72). Keep the core topic, keywords, and semantic meaning MUCH CLOSER to the original sentence while still changing surface wording.";
                }
                if (tooHigh > 0) {
                    avoidBlock += "\nIMPORTANT ADJUSTMENT: Previous variants were too similar to the original (> 0.98). Change enough wording/phrasing so they are not near-copies.";
                }
            }

            StringBuilder angles = new StringBuilder();
            for (int i = 0; i < needed; i++) {
                if (i > 0)
                    angles.append("\n");
                angles.append("- Variant ").append(i + 1).append(": Use ")
                        .append(DIVERSE_ANGLES.get((accepted.size() + i + attempt) % DIVERSE_ANGLES.size()))
                        .append(".");
            }

            String explanationRule = includeExplanation
                    ? "5. \"explanation\" MUST be 1-2 short sentences (MAX 35 words) written 100% in natural Vietnamese (TIẾNG VIỆT): state the meaning + why the correct answer fits. Keep ONLY the Japanese keywords and JLPT level un-translated; do NOT write English or Chinese (中文).\n6."
                    : "5.";
            String explanationField = includeExplanation
                    ? ",\n      \"explanation\": \"<1-2 câu ngắn tối đa 35 từ bằng tiếng Việt, chỉ giữ nguyên keyword tiếng Nhật>\""
                    : "";
            int numPredictTokens = includeExplanation ? 700 : 450;

            String prompt = """
                    You are a Japanese JLPT %s (%s) exam author.
                    Generate EXACTLY %d meaning-preserving paraphrased variants of the following multiple-choice question.

                    CRITICAL RULES:
                    1. Keep the same language style as the original question (Japanese sentence/options stay in Japanese; if the original question prompt is in Vietnamese, keep the prompt in Vietnamese). NEVER output Chinese (中文).
                    2. Keep the same JLPT %s difficulty and test the EXACT same target word/grammar/kanji/concept.
                    3. PRESERVE 75%%-90%% of the core semantic meaning and domain context of the original question (target semantic similarity 0.75-0.92), while changing surface wording, phrasing, names, or clause order so it is NOT a copy. Apply these variations:
                    %s
                    4. Provide 4 options, and "correct_answer" must match one of the options verbatim.
                    %s Return ONLY a valid JSON object where "variants" has EXACTLY %d item(s):
                    {
                      "variants": [
                        {
                          "content": "<paraphrased question 1>",
                          "options": ["<opt1>", "<opt2>", "<opt3>", "<opt4>"],
                          "correct_answer": "<exact matching option>"%s
                        }
                      ]
                    }%s

                    Original question: %s
                    Original options: %s
                    Correct answer: %s
                    """
                    .formatted(
                            jlptLevel, category, needed,
                            jlptLevel, angles, explanationRule, needed, explanationField, avoidBlock,
                            source.getContent(), toJsonSafe(optionTexts), correctAnswer);

            String rawText;
            try {
                rawText = aiEngine.generateJsonWithLlm(prompt, Math.min(0.75, 0.48 + attempt * 0.10), numPredictTokens);
                anyReachable = true;
            } catch (Exception ex) {
                log.warn("AI paraphrase LLM failed (attempt {}): {}", attempt + 1, ex.getMessage());
                continue;
            }

            List<Map<String, Object>> variants = aiEngine.extractVariants(rawText);
            for (Map<String, Object> v : variants) {
                if (accepted.size() >= targetCount)
                    break;
                String newContent = v.get("content") != null ? String.valueOf(v.get("content")).trim() : "";
                String newCorrect = v.get("correct_answer") != null ? String.valueOf(v.get("correct_answer")).trim()
                        : "";
                String explanation = v.get("explanation") != null ? String.valueOf(v.get("explanation")).trim() : "";
                List<String> cleanOpts = new ArrayList<>();
                if (v.get("options") instanceof List<?> rawOpts) {
                    for (Object o : rawOpts) {
                        if (o != null && !String.valueOf(o).trim().isEmpty()) {
                            cleanOpts.add(String.valueOf(o).trim());
                        }
                    }
                }
                if (newContent.isBlank() || cleanOpts.size() < 2) {
                    rejected.add(new GeneratedVariant(newContent, cleanOpts, newCorrect, explanation, null,
                            "Thiếu nội dung hoặc không đủ lựa chọn"));
                    continue;
                }
                if (newCorrect.isBlank() || !cleanOpts.contains(newCorrect)) {
                    final String targetCorrect = newCorrect;
                    String matched = cleanOpts.stream().filter(o -> o.equalsIgnoreCase(targetCorrect)).findFirst()
                            .orElse(null);
                    if (matched != null) {
                        newCorrect = matched;
                    } else {
                        rejected.add(new GeneratedVariant(newContent, cleanOpts, newCorrect, explanation, null,
                                "Đáp án đúng không khớp với danh sách lựa chọn"));
                        continue;
                    }
                }
                String norm = newContent.replaceAll("\\s+", "");
                if (!seenTexts.add(norm)) {
                    rejected.add(new GeneratedVariant(newContent, cleanOpts, newCorrect, explanation, 1.0,
                            "Trùng văn bản với câu đã có"));
                    continue;
                }
                double sim = aiEngine.pairSimilarity(source.getContent(), newContent);
                double roundedSim = Math.round(sim * 10000.0) / 10000.0;
                if (sim > DEFAULT_MAX_SIM) {
                    rejected.add(new GeneratedVariant(newContent, cleanOpts, newCorrect, explanation, roundedSim,
                            "Quá giống câu gốc (" + roundedSim + " > " + DEFAULT_MAX_SIM + ")"));
                    continue;
                }
                if (sim < DEFAULT_MIN_SIM) {
                    rejected.add(new GeneratedVariant(newContent, cleanOpts, newCorrect, explanation, roundedSim,
                            "Có nguy cơ lệch nghĩa (" + roundedSim + " < " + DEFAULT_MIN_SIM + ")"));
                    continue;
                }
                boolean tooCloseToAccepted = accepted.stream()
                        .anyMatch(a -> aiEngine.pairSimilarity(a.content(), newContent) > INTER_VARIANT_DEDUP_SIM);
                if (tooCloseToAccepted) {
                    rejected.add(new GeneratedVariant(newContent, cleanOpts, newCorrect, explanation, roundedSim,
                            "Trùng lặp với biến thể vừa sinh"));
                    continue;
                }
                accepted.add(new GeneratedVariant(newContent, cleanOpts, newCorrect, explanation, roundedSim, null));
            }
        }

        if (!anyReachable) {
            return new AiParaphraseResult(
                    false,
                    "Không kết nối được Google Gemini API (hoặc model đang quá tải 503). Hãy thử lại sau vài giây.",
                    List.of(),
                    List.of());
        }
        return new AiParaphraseResult(true, null, accepted, rejected);
    }

    public Map<Long, AiParaphraseResult> paraphraseQuestionBatch(List<Question> sources, int variantsPerSeed) {
        return paraphraseQuestionBatch(sources, variantsPerSeed, true, 2);
    }

    public Map<Long, AiParaphraseResult> paraphraseQuestionBatch(List<Question> sources, int variantsPerSeed,
            boolean includeExplanation, int maxAttempts) {
        if (sources == null || sources.isEmpty()) {
            return Map.of();
        }
        List<CompletableFuture<Map.Entry<Long, AiParaphraseResult>>> futures = sources.stream()
                .filter(q -> q != null && q.getId() != null)
                .map(q -> CompletableFuture.supplyAsync(
                        () -> Map.entry(q.getId(),
                                paraphraseQuestion(q, variantsPerSeed, List.of(), includeExplanation, maxAttempts)),
                        aiBatchExecutor))
                .toList();

        Map<Long, AiParaphraseResult> results = new LinkedHashMap<>();
        for (var future : futures) {
            try {
                var entry = future.join();
                results.put(entry.getKey(), entry.getValue());
            } catch (Exception ex) {
                log.warn("Batch paraphrase future failed: {}", ex.getMessage());
            }
        }
        return results;
    }

    public ExplainAnswerResult explainAnswer(String content, List<String> options,
            String correctAnswer, String userAnswer,
            String jlptLevel, String skillType) {
        if (content == null || content.isBlank()) {
            return new ExplainAnswerResult(true, null, "Câu hỏi không có nội dung để giải thích.");
        }
        String skillVi = switch ((skillType != null ? skillType : "").toUpperCase(Locale.ROOT)) {
            case "VOCABULARY" -> "Từ vựng";
            case "GRAMMAR" -> "Ngữ pháp";
            case "READING" -> "Đọc hiểu";
            case "KANJI" -> "Kanji";
            case "LISTENING" -> "Nghe hiểu";
            default -> "Tiếng Nhật";
        };
        String userAnsNote = (userAnswer != null && !userAnswer.isBlank())
                ? "Đáp án học viên đã chọn: " + userAnswer
                : "Học viên chưa chọn đáp án.";

        String prompt = """
                Bạn là giáo viên tiếng Nhật JLPT %s (kỹ năng %s).
                Hãy giải thích THẬT NGẮN GỌN, SÚC TÍCH (tối đa 3 dòng, tổng cộng dưới 70 từ) câu hỏi sau bằng TIẾNG VIỆT:

                Câu hỏi: %s
                Các lựa chọn: %s
                Đáp án đúng: %s
                %s

                Yêu cầu bắt buộc:
                1. Chỉ dùng TIẾNG VIỆT tự nhiên (KHÔNG tiếng Anh, KHÔNG tiếng Trung). Chỉ giữ nguyên từ khóa tiếng Nhật khi minh họa.
                2. Trình bày đúng cấu trúc ngắn gọn sau (dùng \\n để xuống dòng):
                - Nghĩa câu: <dịch ngắn 1 câu>
                - Đáp án đúng (%s): <1 câu ngắn giải thích vì sao đúng>
                - Nếu học viên chọn sai thì thêm đúng 1 dòng: "- Chưa đúng (%s): <1 câu ngắn vì sao sai>".
                3. Trả về JSON hợp lệ: {"explanation": "..."}
                """
                .formatted(
                        jlptLevel != null ? jlptLevel : "N5", skillVi,
                        content, toJsonSafe(options != null ? options : List.of()),
                        correctAnswer != null ? correctAnswer : "",
                        userAnsNote,
                        correctAnswer != null ? correctAnswer : "",
                        userAnswer != null ? userAnswer : "");

        try {
            String rawText = aiEngine.generateJsonWithLlm(prompt, 0.3, 200);
            Map<String, Object> parsed = aiEngine.safeParseJsonObject(rawText);
            String explanation = (parsed != null && parsed.get("explanation") != null)
                    ? String.valueOf(parsed.get("explanation")).trim()
                    : "";
            if (explanation.isBlank()) {
                explanation = "- Đáp án đúng (" + (correctAnswer != null ? correctAnswer : "")
                        + "): Hãy đối chiếu cấu trúc câu và ngữ cảnh tiếng Nhật của câu hỏi.";
            }
            return new ExplainAnswerResult(true, explanation, null);
        } catch (Exception ex) {
            log.warn("AI explain-answer failed: {}", ex.getMessage());
            return new ExplainAnswerResult(
                    false,
                    null,
                    "Không kết nối được Google Gemini API. Hãy kiểm tra GEMINI_API_KEY.");
        }
    }

    public LearningAdviceResult adviseLearningPath(String jlptLevel, double dailyHours,
            List<String> studyDays,
            Map<String, Double> skillScores,
            List<String> weakSkills,
            List<String> strongSkills,
            List<Map<String, Object>> candidateLessons,
            List<String> wrongQuestions,
            long unmasteredFlashcards,
            String goalNote) {
        return adviseLearningPath(jlptLevel, dailyHours, studyDays, skillScores, weakSkills, strongSkills,
                candidateLessons, wrongQuestions, unmasteredFlashcards, goalNote, "ACTIVE_WEEK");
    }

    public LearningAdviceResult adviseLearningPath(String jlptLevel, double dailyHours,
            List<String> studyDays,
            Map<String, Double> skillScores,
            List<String> weakSkills,
            List<String> strongSkills,
            List<Map<String, Object>> candidateLessons,
            List<String> wrongQuestions,
            long unmasteredFlashcards,
            String goalNote,
            String studyMode) {
        String level = jlptLevel != null ? jlptLevel : "N5";
        String weakText = (weakSkills != null && !weakSkills.isEmpty()) ? String.join(", ", weakSkills)
                : "tổng hợp N5-N1";
        String wrongSnippet = (wrongQuestions != null && !wrongQuestions.isEmpty())
                ? wrongQuestions.stream().limit(5).collect(Collectors.joining(" | "))
                : "";
        String queryText = ("JLPT " + level + " kỹ năng yếu: " + weakText + ". " + wrongSnippet + " "
                + (goalNote != null ? goalNote : "")).trim();

        // 1. Xếp hạng ngữ nghĩa các bài học thật trong khóa
        List<Map<String, Object>> rankedCandidates = new ArrayList<>();
        if (candidateLessons != null && !candidateLessons.isEmpty()) {
            List<String> contents = candidateLessons.stream()
                    .map(c -> String.valueOf(c.getOrDefault("content", "")))
                    .toList();
            List<Double> sims = aiEngine.computeSimilarities(queryText, contents);
            List<Integer> idxs = new ArrayList<>();
            for (int i = 0; i < candidateLessons.size(); i++)
                idxs.add(i);
            idxs.sort((a, b) -> Double.compare(sims.get(b), sims.get(a)));
            Set<String> seenTopicKeys = new HashSet<>();
            for (int i = 0; i < idxs.size() && rankedCandidates.size() < 8; i++) {
                int idx = idxs.get(i);
                Map<String, Object> c = candidateLessons.get(idx);
                String contentStr = String.valueOf(c.getOrDefault("content", ""));
                String topicKey = normalizeLessonTopic(contentStr);
                if (!topicKey.isEmpty() && !seenTopicKeys.add(topicKey)) {
                    continue;
                }
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("id", ((Number) c.get("id")).longValue());
                item.put("content", contentStr);
                item.put("semantic_score", Math.round(sims.get(idx) * 10000.0) / 10000.0);
                rankedCandidates.add(item);
            }
        }

        // 2. LLM lập kế hoạch bổ trợ (hoặc fallback an toàn nếu LLM offline)
        String studyDaysStr = (studyDays != null && !studyDays.isEmpty())
                ? String.join(", ", studyDays)
                : "Thứ 2, Thứ 4, Thứ 6, Chủ nhật";
        boolean isColdStart = "PLACEMENT_COLD_START".equalsIgnoreCase(studyMode);
        String modeInstruction = isColdStart
                ? "CHẾ ĐỘ KHỞI ĐỘNG (Học viên CHƯA HỌC BÀI NÀO trong khóa này; dữ liệu lấy từ Bài đánh giá đầu vào Placement Test):\n"
                        + "- TUYỆT ĐỐI KHÔNG viết 'Đã học bài này' hay 'Ôn lại bài đã học'. Hãy gọi là 'bài học mở đầu cần chú ý kỹ để lấp lỗ hổng từ bài đầu vào'."
                : "CHẾ ĐỘ ÔN TẬP TUẦN (Học viên ĐÃ CÓ DỮ LIỆU HỌC trong khóa này; dữ liệu lấy từ Quiz 7 ngày qua):\n"
                        + "- Tập trung củng cố lại các bài đã học còn lỗ hổng và câu Quiz vừa làm sai.";
        String wrongLabel = isColdStart ? "Số câu làm sai ở Bài đánh giá đầu vào" : "Số câu Quiz làm sai trong tuần";

        String prompt = """
                Bạn là trợ lý điều phối học tập tiếng Nhật JLPT. Học viên VẪN HỌC THEO TIẾN ĐỘ CHÍNH của khóa học, nhiệm vụ của bạn là:
                %s
                (A) Chọn 1 đến 4 bài học THẬT phù hợp nhất từ danh sách ứng viên bên dưới.
                (B) Lập KẾ HOẠCH BỔ TRỢ (15-30 phút/ngày, song song bài chính).

                Dữ liệu học viên:
                - Mục tiêu: JLPT %s, các ngày học trong tuần: %s.
                - Điểm từng kỹ năng: %s
                - Kỹ năng yếu cần ưu tiên: %s
                - %s: %d câu (ví dụ: %s)
                - Số Flashcard liên quan trong khóa: %d thẻ
                - Danh sách bài học ứng viên: %s
                - Ghi chú: %s

                Yêu cầu BẮT BUỘC:
                1. Chỉ dùng TIẾNG VIỆT tự nhiên (không tiếng Anh, không tiếng Trung, chỉ giữ từ khóa tiếng Nhật và ký hiệu JLPT N5-N1).
                2. TUYỆT ĐỐI KHÔNG viết mã số ID trong database vào văn bản; chỉ viết tên bài học thật.
                3. "selected_lessons": [{"id": <id thật>, "reason": "<1 câu ngắn lý do>"}].
                4. "summary": 1-2 câu tóm tắt trọng tâm bổ trợ tuần tới.
                5. "action_steps": 3 bước bổ trợ cụ thể.
                6. "weekly_plan": lịch học thêm cho các ngày (%s) gồm "day", "focus_skill", "duration_minutes" (15-30), "task".
                Chỉ trả về JSON hợp lệ.
                """
                .formatted(
                        modeInstruction, level, studyDaysStr,
                        toJsonSafe(skillScores != null ? skillScores : Map.of()),
                        weakText,
                        wrongLabel, wrongQuestions != null ? wrongQuestions.size() : 0,
                        toJsonSafe(wrongQuestions != null ? wrongQuestions.stream().limit(3).toList() : List.of()),
                        unmasteredFlashcards,
                        toJsonSafe(rankedCandidates),
                        goalNote != null ? goalNote : "",
                        studyDaysStr);

        String summary = "";
        List<String> actionSteps = new ArrayList<>();
        List<WeeklyPlanItem> weeklyPlan = new ArrayList<>();
        List<RecommendedLessonItem> recommendedLessons = new ArrayList<>();
        Map<Long, Map<String, Object>> candById = new LinkedHashMap<>();
        for (var c : rankedCandidates) {
            candById.put(((Number) c.get("id")).longValue(), c);
        }

        try {
            String rawText = aiEngine.generateJsonWithLlm(prompt, 0.45, 720);
            Map<String, Object> parsed = aiEngine.safeParseJsonObject(rawText);
            if (parsed != null) {
                summary = parsed.get("summary") != null ? String.valueOf(parsed.get("summary")).trim() : "";
                if (parsed.get("action_steps") instanceof List<?> steps) {
                    for (Object s : steps) {
                        if (s != null && !String.valueOf(s).trim().isEmpty()) {
                            actionSteps.add(String.valueOf(s).trim());
                        }
                    }
                }
                if (parsed.get("weekly_plan") instanceof List<?> planItems) {
                    for (Object item : planItems) {
                        if (item instanceof Map<?, ?> pm && pm.get("day") != null && pm.get("task") != null) {
                            weeklyPlan.add(new WeeklyPlanItem(
                                    String.valueOf(pm.get("day")).trim(),
                                    pm.get("focus_skill") != null ? String.valueOf(pm.get("focus_skill")).trim()
                                            : "Tổng hợp",
                                    JavaAiEngineService.parseIntMinutes(pm.get("duration_minutes"), 20),
                                    String.valueOf(pm.get("task")).trim()));
                        }
                    }
                }
                if (parsed.get("selected_lessons") instanceof List<?> selList) {
                    Set<Long> seenIds = new HashSet<>();
                    Set<String> seenTopics = new HashSet<>();
                    for (Object sel : selList) {
                        if (sel instanceof Map<?, ?> sm && sm.get("id") != null) {
                            try {
                                Long lid = Long.valueOf(String.valueOf(sm.get("id")));
                                if (candById.containsKey(lid) && seenIds.add(lid)) {
                                    var base = candById.get(lid);
                                    String contentStr = String.valueOf(base.get("content"));
                                    String topicKey = normalizeLessonTopic(contentStr);
                                    if (!topicKey.isEmpty() && !seenTopics.add(topicKey)) {
                                        continue;
                                    }
                                    recommendedLessons.add(new RecommendedLessonItem(
                                            lid,
                                            contentStr,
                                            ((Number) base.get("semantic_score")).doubleValue(),
                                            sm.get("reason") != null ? String.valueOf(sm.get("reason")).trim() : ""));
                                }
                            } catch (NumberFormatException ignored) {
                            }
                        }
                    }
                }
            }
        } catch (Exception ex) {
            log.warn("AI adviseLearningPath LLM fallback: {}", ex.getMessage());
        }

        if (summary.isBlank()) {
            summary = "Gói bổ trợ tập trung củng cố " + weakText + " dựa trên các bài học phù hợp nhất trong khóa.";
        }
        if (recommendedLessons.isEmpty() && !rankedCandidates.isEmpty()) {
            Set<String> seenFallbackTopics = new HashSet<>();
            for (var c : rankedCandidates) {
                if (recommendedLessons.size() >= 3) break;
                String contentStr = String.valueOf(c.get("content"));
                String topicKey = normalizeLessonTopic(contentStr);
                if (!topicKey.isEmpty() && !seenFallbackTopics.add(topicKey)) {
                    continue;
                }
                recommendedLessons.add(new RecommendedLessonItem(
                        ((Number) c.get("id")).longValue(),
                        contentStr,
                        ((Number) c.get("semantic_score")).doubleValue(),
                        isColdStart
                                ? "Bài học mở đầu trọng tâm giúp củng cố " + weakText + "."
                                : "Bài học có nội dung khớp trực tiếp với lỗ hổng " + weakText + "."));
            }
        }
        return new LearningAdviceResult(true, summary, actionSteps, weeklyPlan, recommendedLessons, null);
    }

    private static String normalizeLessonTopic(String content) {
        if (content == null) return "";
        String s = content.replaceAll("\\s*\\([^)]*\\)\\s*$", "").trim();
        s = s.replaceFirst("(?i)^(?:Luyện\\s*tập|Flashcard|Ôn\\s*tập|Bài\\s*tập)\\s*:\\s*", "").trim();
        return s.toLowerCase(Locale.ROOT);
    }

    public RoadmapResult generateRoadmap(String currentLevel, String targetLevel, double dailyHours,
            List<String> weakSkills, List<Map<String, Object>> stages) {
        return generateRoadmap(currentLevel, targetLevel, dailyHours, weakSkills, List.of(),
                null, null, null, null, stages);
    }

    public RoadmapResult generateRoadmap(String currentLevel, String targetLevel, double dailyHours,
            List<String> weakSkills,
            String placementLevel, Double placementScorePct,
            String strongestSkill, String placementSummary,
            List<Map<String, Object>> stages) {
        return generateRoadmap(currentLevel, targetLevel, dailyHours, weakSkills, List.of(),
                placementLevel, placementScorePct, strongestSkill, placementSummary, stages);
    }

    @SuppressWarnings("unchecked")
    public RoadmapResult generateRoadmap(String currentLevel, String targetLevel, double dailyHours,
                                       List<String> weakSkills, List<String> wrongQuestions,
                                       String placementLevel, Double placementScorePct,
                                       String strongestSkill, String placementSummary,
                                       List<Map<String, Object>> stages) {
        if (stages == null || stages.isEmpty()) {
            return new RoadmapResult(true, "", "", List.of(), List.of(), null);
        }

        String curLvl = currentLevel != null ? currentLevel : "N5";
        String tgtLvl = targetLevel != null ? targetLevel : "N3";
        String weakText = (weakSkills != null && !weakSkills.isEmpty()) ? String.join(", ", weakSkills) : "Từ vựng, Ngữ pháp, Kanji";
        String wrongSnippet = (wrongQuestions != null && !wrongQuestions.isEmpty())
                ? wrongQuestions.stream().limit(8).collect(Collectors.joining(" | "))
                : "";
        String queryText = ("JLPT " + curLvl + " đến " + tgtLvl + ". Kỹ năng yếu: " + weakText
                + (wrongSnippet.isEmpty() ? "" : ". Câu làm sai: " + wrongSnippet)).trim();

        // 1. Khớp trực tiếp kỹ năng yếu theo từng khóa học (nhanh, chuẩn, không tốn quota Embedding)
        //    và chọn Top 3 bài trọng tâm trong mỗi khóa bằng localHybridSimilarity.
        Set<String> weakTags = extractCanonicalSkillTags(weakText);
        Map<Long, Integer> matchScoreByCourse = new LinkedHashMap<>();
        Map<Long, Double> rawSimByCourse = new LinkedHashMap<>();
        Map<Long, List<RoadmapFocusLesson>> focusLessonsByCourse = new LinkedHashMap<>();

        for (Map<String, Object> st : stages) {
            Long cid = ((Number) st.get("courseId")).longValue();
            String courseTitle = String.valueOf(st.getOrDefault("title", ""));
            String coveredSkills = String.valueOf(st.getOrDefault("covered_skills", ""));
            String courseDesc = String.valueOf(st.getOrDefault("description", ""));
            String courseText = (courseTitle + " " + coveredSkills + " " + courseDesc).trim();

            Set<String> courseTags = extractCanonicalSkillTags(courseTitle + " " + coveredSkills);
            if (courseTags.isEmpty()) {
                courseTags = extractCanonicalSkillTags(courseText);
            }
            boolean isFullBundle = courseTitle.toLowerCase(Locale.ROOT).contains("trọn bộ")
                    || courseTags.size() >= 3;

            long matchedWeak = weakTags.stream().filter(courseTags::contains).count();
            double skillScore;
            if (!weakTags.isEmpty()) {
                double coverage = (double) matchedWeak / weakTags.size();
                if (matchedWeak > 0 && weakTags.size() <= 2 && !isFullBundle) {
                    // Học viên yếu 1-2 kỹ năng cụ thể -> ưu tiên khóa chuyên đúng kỹ năng đó lên #1
                    skillScore = 0.85 + 0.15 * coverage;
                } else if (matchedWeak > 0) {
                    skillScore = 0.55 + 0.30 * coverage + (isFullBundle && weakTags.size() >= 3 ? 0.12 : 0.0);
                } else {
                    skillScore = isFullBundle ? 0.45 : 0.25;
                }
            } else {
                skillScore = isFullBundle ? 0.85 : 0.65;
            }

            List<RoadmapFocusLesson> focusLessons = new ArrayList<>();
            double avgLessonSim = skillScore;
            if (st.get("lesson_titles") instanceof List<?> ltList && !ltList.isEmpty()) {
                List<Map<String, Object>> lessons = ltList.stream()
                        .filter(Map.class::isInstance)
                        .map(m -> (Map<String, Object>) m)
                        .toList();
                List<Double> lSims = lessons.stream()
                        .map(l -> JavaAiEngineService.localHybridSimilarity(queryText, String.valueOf(l.getOrDefault("title", ""))))
                        .toList();
                List<Integer> idxs = new ArrayList<>();
                for (int li = 0; li < lessons.size(); li++) idxs.add(li);
                idxs.sort((a, b) -> Double.compare(lSims.get(b), lSims.get(a)));
                int topK = Math.min(3, idxs.size());
                double sum = 0.0;
                for (int k = 0; k < topK; k++) {
                    int li = idxs.get(k);
                    double s = lSims.get(li);
                    sum += s;
                    Map<String, Object> l = lessons.get(li);
                    focusLessons.add(new RoadmapFocusLesson(
                            ((Number) l.get("id")).longValue(),
                            String.valueOf(l.get("title")),
                            Math.round(s * 1000.0) / 1000.0
                    ));
                }
                if (topK > 0) avgLessonSim = sum / topK;
            }

            double combined = 0.80 * skillScore + 0.20 * avgLessonSim;
            int matchPct = Math.max(0, Math.min(100, (int) Math.round(combined * 100.0)));
            rawSimByCourse.put(cid, combined);
            matchScoreByCourse.put(cid, matchPct);
            focusLessonsByCourse.put(cid, focusLessons);
        }

        // 2. Nhóm theo level, chọn #1 vào Roadmap chính và #2 vào alternativeCourses (không trùng course_id)
        List<String> levelOrder = new ArrayList<>();
        Map<String, List<Map<String, Object>>> byLevel = new LinkedHashMap<>();
        for (Map<String, Object> st : stages) {
            String lvl = String.valueOf(st.getOrDefault("level", "")).toUpperCase(Locale.ROOT);
            if (!byLevel.containsKey(lvl)) {
                levelOrder.add(lvl);
                byLevel.put(lvl, new ArrayList<>());
            }
            byLevel.get(lvl).add(st);
        }

        List<Map<String, Object>> selectedStages = new ArrayList<>();
        List<RoadmapStageExplanation> alternativeCourses = new ArrayList<>();
        Set<Long> usedIds = new HashSet<>();

        for (String lvl : levelOrder) {
            List<Map<String, Object>> candidates = byLevel.get(lvl).stream()
                    .filter(c -> !usedIds.contains(((Number) c.get("courseId")).longValue()))
                    .sorted((a, b) -> {
                        Long idA = ((Number) a.get("courseId")).longValue();
                        Long idB = ((Number) b.get("courseId")).longValue();
                        int cmp = Double.compare(rawSimByCourse.getOrDefault(idB, 0.0), rawSimByCourse.getOrDefault(idA, 0.0));
                        if (cmp != 0) return cmp;
                        return Integer.compare(
                                ((Number) b.getOrDefault("lessonCount", 0)).intValue(),
                                ((Number) a.getOrDefault("lessonCount", 0)).intValue()
                        );
                    })
                    .toList();
            if (candidates.isEmpty()) continue;

            Map<String, Object> best = candidates.get(0);
            Long bestId = ((Number) best.get("courseId")).longValue();
            usedIds.add(bestId);
            selectedStages.add(best);

            if (candidates.size() > 1) {
                Map<String, Object> runnerUp = candidates.get(1);
                Long altId = ((Number) runnerUp.get("courseId")).longValue();
                if (!usedIds.contains(altId)) {
                    int mScore = matchScoreByCourse.getOrDefault(altId, 0);
                    String covered = runnerUp.get("covered_skills") != null ? String.valueOf(runnerUp.get("covered_skills")).trim() : "";
                    String altReason = !covered.isBlank()
                            ? "Khóa bổ sung chuyên sâu cùng cấp " + lvl + " (tập trung kỹ năng: " + covered + "), phù hợp học kèm hoặc chọn phong cách học khác."
                            : "Lựa chọn thay thế / bổ sung cùng cấp " + lvl + " giúp củng cố các kỹ năng yếu: " + weakText + ".";
                    alternativeCourses.add(new RoadmapStageExplanation(
                            altId,
                            altReason,
                            null,
                            mScore,
                            focusLessonsByCourse.getOrDefault(altId, List.of())
                    ));
                }
            }
        }

        // 3. Gọi LLM viết phân tích tổng quan, mục tiêu & lý do từng chặng (fallback an toàn nếu LLM offline)
        List<Map<String, Object>> stagesForPrompt = selectedStages.stream().map(s -> {
            Long cid = ((Number) s.get("courseId")).longValue();
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("course_id", cid);
            m.put("title", s.get("title"));
            m.put("level", s.get("level"));
            m.put("covered_skills", s.getOrDefault("covered_skills", ""));
            m.put("description", s.getOrDefault("description", ""));
            m.put("lesson_count", s.get("lessonCount"));
            m.put("estimated_weeks", s.get("estimatedWeeks"));
            m.put("match_score", matchScoreByCourse.getOrDefault(cid, 85));
            m.put("focus_lessons", focusLessonsByCourse.getOrDefault(cid, List.of()).stream().map(RoadmapFocusLesson::title).toList());
            return m;
        }).toList();

        String placementNote = (placementSummary != null && !placementSummary.isBlank())
                ? placementSummary
                : "Đánh giá trình độ " + curLvl;
        String wrongListText = (wrongQuestions != null && !wrongQuestions.isEmpty())
                ? wrongQuestions.stream().limit(8).map(w -> "- " + w).collect(Collectors.joining("\n"))
                : "- Chưa có dữ liệu câu sai chi tiết.";

        String prompt = """
                Bạn là chuyên gia tư vấn lộ trình luyện thi JLPT (Nhật ngữ) giàu kinh nghiệm sư phạm.
                Hãy phân tích DỮ LIỆU THẬT của học viên dưới đây và viết giải thích CHI TIẾT, THỰC TẾ, KHÔNG CHUNG CHUNG cho từng chặng khóa học:

                HỒ SƠ HỌC VIÊN:
                - Kết quả đánh giá gần nhất: %s
                - Trình độ hiện tại: %s -> Mục tiêu mong muốn: %s
                - Quỹ thời gian học: %.1f giờ/ngày
                - Kỹ năng yếu cần ưu tiên: %s
                - Kỹ năng thế mạnh: %s
                - Các câu hỏi học viên vừa làm sai:
                %s

                DANH SÁCH CHẶNG KHÓA HỌC THẬT TRONG LỘ TRÌNH:
                %s

                QUY TẮC BẮT BUỘC:
                1. Viết 100%% bằng TIẾNG VIỆT tự nhiên, súc tích, chuyên môn cao (KHÔNG viết tiếng Anh, KHÔNG viết tiếng Trung; chỉ giữ ký hiệu JLPT %s-%s và từ/mẫu câu tiếng Nhật khi cần minh họa).
                2. TUYỆT ĐỐI KHÔNG viết mã ID database (như course_id, lesson_id) và TUYỆT ĐỐI KHÔNG bịa hay nhắc tới phần trăm "khớp XX%%" trong nội dung chữ.
                3. Phải trích dẫn đúng tên khóa học thật, kỹ năng bao phủ và tên bài trọng tâm trong `focus_lessons` của từng chặng; liên hệ trực tiếp với lỗi sai/kỹ năng yếu của học viên thay vì viết câu khuôn mẫu lặp lại giữa các chặng.
                4. Trả về ĐÚNG cấu trúc JSON hợp lệ sau (không bọc markdown ```json):
                {
                  "roadmap_summary": "<2-3 câu phân tích rõ điểm yếu cốt lõi từ kết quả đánh giá/câu sai và giải thích vì sao chuỗi chặng từ %s tới %s giúp học viên lấp lỗ hổng đúng tiến độ %.1f giờ/ngày>",
                  "ai_milestone_goal": "<1-2 câu mục tiêu đầu ra định lượng rõ ràng sau khi hoàn thành toàn bộ lộ trình %s>",
                  "stage_explanations": [
                    {
                      "course_id": <số nguyên course_id khớp y hệt danh sách đầu vào>,
                      "reason": "<2-3 câu phân tích chi tiết: (1) chặng này đóng vai trò gì trong lộ trình từ %s lên %s, (2) khóa học này bù đắp cụ thể kỹ năng yếu hoặc dạng lỗi sai nào của học viên>",
                      "focus_tip": "<2-3 câu chiến lược học cụ thể với %.1f giờ/ngày: ưu tiên học kỹ năng nào trước, chú ý kỹ bài nào trong focus_lessons, và cách kết hợp làm Quiz/ôn tập để không quên kiến thức>"
                    }
                  ]
                }
                5. Mảng "stage_explanations" PHẢI có đủ đúng số phần tử cho mọi `course_id` trong danh sách chặng đầu vào.
                """.formatted(
                placementNote, curLvl, tgtLvl, dailyHours, weakText,
                (strongestSkill != null && !strongestSkill.isBlank()) ? strongestSkill : "Đang đánh giá",
                wrongListText, toJsonSafe(stagesForPrompt),
                curLvl, tgtLvl,
                curLvl, tgtLvl, dailyHours,
                tgtLvl,
                curLvl, tgtLvl,
                dailyHours
        );

        String roadmapSummary = "";
        String aiMilestoneGoal = "";
        Map<Long, Map<String, Object>> expMap = new LinkedHashMap<>();
        List<Map<String, Object>> expList = new ArrayList<>();

        try {
            String rawText = aiEngine.generateJsonWithLlm(prompt, 0.35, 1800);
            Map<String, Object> parsed = aiEngine.safeParseJsonObject(rawText);
            if (parsed != null) {
                roadmapSummary = parsed.get("roadmap_summary") != null ? String.valueOf(parsed.get("roadmap_summary")).trim() : "";
                aiMilestoneGoal = parsed.get("ai_milestone_goal") != null ? String.valueOf(parsed.get("ai_milestone_goal")).trim() : "";
                if (parsed.get("stage_explanations") instanceof List<?> exps) {
                    for (Object item : exps) {
                        if (item instanceof Map<?, ?> em) {
                            Map<String, Object> typed = (Map<String, Object>) em;
                            expList.add(typed);
                            if (typed.get("course_id") != null) {
                                try {
                                    expMap.put(Long.valueOf(String.valueOf(typed.get("course_id"))), typed);
                                } catch (NumberFormatException ignored) {
                                }
                            }
                        }
                    }
                }
            }
        } catch (Exception ex) {
            log.warn("AI generateRoadmap LLM fallback: {}", ex.getMessage());
        }

        if (roadmapSummary.isBlank()) {
            roadmapSummary = "Lộ trình từ " + curLvl + " đến " + tgtLvl + " được xây dựng theo tiến độ " + String.format(Locale.US, "%.1f", dailyHours)
                    + " giờ/ngày, ưu tiên củng cố nền tảng ở các kỹ năng còn yếu (" + weakText + ") trước khi nâng cấp độ.";
        }
        if (aiMilestoneGoal.isBlank()) {
            aiMilestoneGoal = "Hoàn thành các bài học trọng tâm, cải thiện rõ rệt nhóm kỹ năng yếu (" + weakText + ") và đạt chuẩn năng lực JLPT " + tgtLvl + ".";
        }

        List<RoadmapStageExplanation> stageExplanations = new ArrayList<>();
        for (int i = 0; i < selectedStages.size(); i++) {
            Map<String, Object> st = selectedStages.get(i);
            Long cid = ((Number) st.get("courseId")).longValue();
            Map<String, Object> exp = expMap.get(cid);
            if (exp == null && i < expList.size()) {
                exp = expList.get(i);
            }
            int matchScore = matchScoreByCourse.getOrDefault(cid, 0);
            List<RoadmapFocusLesson> fls = focusLessonsByCourse.getOrDefault(cid, List.of());
            String topLesson = fls.isEmpty() ? String.valueOf(st.getOrDefault("title", "")) : fls.get(0).title();
            String covered = st.get("covered_skills") != null ? String.valueOf(st.get("covered_skills")).trim() : "";

            String reason = (exp != null && exp.get("reason") != null && !String.valueOf(exp.get("reason")).trim().isEmpty())
                    ? String.valueOf(exp.get("reason")).trim()
                    : "Chặng " + st.get("level") + " (" + st.get("title") + ") giúp hệ thống hóa kiến thức"
                            + (!covered.isBlank() ? " các mảng " + covered : "")
                            + " và trực tiếp lấp lỗ hổng ở nhóm kỹ năng cần cải thiện (" + weakText + ").";
            String focusTip = (exp != null && exp.get("focus_tip") != null && !String.valueOf(exp.get("focus_tip")).trim().isEmpty())
                    ? String.valueOf(exp.get("focus_tip")).trim()
                    : "Với quỹ thời gian " + String.format(Locale.US, "%.1f", dailyHours)
                            + " giờ/ngày, nên ưu tiên học kỹ bài \"" + topLesson
                            + "\" kết hợp làm Quiz luyện tập ngay sau mỗi bài để ghi nhớ chắc kiến thức.";

            stageExplanations.add(new RoadmapStageExplanation(cid, reason, focusTip, matchScore, fls));
        }

        return new RoadmapResult(true, roadmapSummary, aiMilestoneGoal, stageExplanations, alternativeCourses, null);
    }

    private static Set<String> extractCanonicalSkillTags(String text) {
        Set<String> tags = new LinkedHashSet<>();
        if (text == null || text.isBlank()) {
            return tags;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.contains("từ vựng") || lower.contains("vocab") || lower.contains("goi")) {
            tags.add("VOCAB");
        }
        if (lower.contains("ngữ pháp") || lower.contains("grammar") || lower.contains("bunpou")) {
            tags.add("GRAMMAR");
        }
        if (lower.contains("kanji") || lower.contains("hán tự") || lower.contains("chữ hán")) {
            tags.add("KANJI");
        }
        if (lower.contains("đọc hiểu") || lower.contains("reading") || lower.contains("dokkai")) {
            tags.add("READING");
        }
        if (lower.contains("nghe hiểu") || lower.contains("listening") || lower.contains("choukai")) {
            tags.add("LISTENING");
        }
        return tags;
    }

    private String toJsonSafe(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            return "[]";
        }
    }
}
