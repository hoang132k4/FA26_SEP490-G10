package com.jeps.modules.exam.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure-Java AI Engine:
 * 1) LLM Generation: Google Gemini API (AI Studio)
 * 2) Semantic Similarity & Embeddings: Gemini Embedding API -> fallback Unicode N-Gram Cosine Similarity
 */
@Slf4j
public class JavaAiEngineService {

    private static final Pattern FENCE_START = Pattern.compile("^```(?:json)?\\s*", Pattern.CASE_INSENSITIVE);
    private static final Pattern FENCE_END = Pattern.compile("\\s*```$");
    private static final Pattern DIGITS_PATTERN = Pattern.compile("\\d+");

    private final RestClient restClient;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final String geminiApiKey;
    private final String geminiModel;

    private final Map<String, double[]> embeddingCache = new ConcurrentHashMap<>();
    private volatile boolean remoteEmbeddingUnsupported = false;

    public JavaAiEngineService(String geminiApiKey, String geminiModel, int readTimeoutMs) {
        this(geminiApiKey, geminiModel, readTimeoutMs, true);
    }

    public JavaAiEngineService(String geminiApiKey, String geminiModel, int readTimeoutMs, boolean allowEnvLookup) {
        this.geminiApiKey = allowEnvLookup
                ? resolveGeminiKey(geminiApiKey)
                : (geminiApiKey != null ? geminiApiKey.trim() : "");
        this.geminiModel = (geminiModel != null && !geminiModel.isBlank()) ? geminiModel.trim() : "gemini-3.5-flash-lite";
        if (!allowEnvLookup && this.geminiApiKey.isBlank()) {
            this.remoteEmbeddingUnsupported = true;
        }

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(4_000);
        factory.setReadTimeout(Math.max(15_000, readTimeoutMs));
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    private static String resolveGeminiKey(String configured) {
        if (configured != null && !configured.isBlank()) {
            return configured.trim();
        }
        String envVal = System.getenv("GEMINI_API_KEY");
        if (envVal != null && !envVal.isBlank()) {
            return envVal.trim();
        }
        // Fallback đọc từ .env nếu có trên đĩa
        for (Path p : List.of(Path.of(".env"))) {
            try {
                if (Files.isRegularFile(p)) {
                    for (String line : Files.readAllLines(p, StandardCharsets.UTF_8)) {
                        String s = line.trim();
                        if (s.isEmpty() || s.startsWith("#") || !s.contains("=")) continue;
                        int eq = s.indexOf('=');
                        String k = s.substring(0, eq).trim();
                        String v = s.substring(eq + 1).trim().replaceAll("^[\"']|[\"']$", "");
                        if ("GEMINI_API_KEY".equals(k) && !v.isBlank()) {
                            return v;
                        }
                    }
                }
            } catch (Exception ignored) {
            }
        }
        return "";
    }

    /**
     * Gọi LLM qua Google Gemini API (có tự động retry và fallback sang model Gemini dự phòng khi gặp 503/429).
     * Ném RuntimeException nếu chưa cấu hình GEMINI_API_KEY hoặc không kết nối được Gemini API.
     */
    @SuppressWarnings("unchecked")
    public String generateJsonWithLlm(String prompt, double temperature, int numPredict) {
        return generateWithLlm(prompt, temperature, numPredict, true);
    }

    public String generateText(String prompt, double temperature, int maxTokens) {
        return generateWithLlm(prompt, temperature, maxTokens, false);
    }

    @SuppressWarnings("unchecked")
    private String generateWithLlm(String prompt, double temperature, int numPredict, boolean json) {
        if (geminiApiKey == null || geminiApiKey.isBlank()) {
            throw new IllegalStateException("GEMINI_API_KEY chưa được cấu hình.");
        }

        List<String> candidateModels = new ArrayList<>();
        candidateModels.add(geminiModel);
        if (!"gemini-3.5-flash-lite".equalsIgnoreCase(geminiModel)) {
            candidateModels.add("gemini-3.5-flash-lite");
        }
        if (!"gemini-2.5-flash-lite".equalsIgnoreCase(geminiModel)) {
            candidateModels.add("gemini-2.5-flash-lite");
        }

        RuntimeException lastError = null;
        for (int mIdx = 0; mIdx < candidateModels.size(); mIdx++) {
            String modelToUse = candidateModels.get(mIdx);
            int attempts = (mIdx == 0) ? 2 : 1;
            for (int attempt = 0; attempt < attempts; attempt++) {
                if (!json && Thread.currentThread().isInterrupted()) throw new IllegalStateException("Chat cancelled");
                try {
                    String url = "https://generativelanguage.googleapis.com/v1beta/models/" + modelToUse + ":generateContent";
                    Map<String, Object> generationConfig = new HashMap<>(Map.of(
                            "temperature", temperature,
                            "maxOutputTokens", json ? Math.max(512, numPredict) : Math.max(1, numPredict)
                    ));
                    if (json) generationConfig.put("responseMimeType", "application/json");
                    Map<String, Object> body = Map.of(
                            "contents", List.of(Map.of("role", "user", "parts", List.of(Map.of("text", prompt)))),
                            "generationConfig", generationConfig
                    );

                    Map<String, Object> resp = restClient.post()
                            .uri(url)
                            .header("x-goog-api-key", geminiApiKey)
                            .contentType(MediaType.APPLICATION_JSON)
                            .body(body)
                            .retrieve()
                            .body(Map.class);

                    if (resp != null && resp.get("candidates") instanceof List<?> candidates && !candidates.isEmpty()) {
                        Object first = candidates.get(0);
                        if (first instanceof Map<?, ?> candMap && candMap.get("content") instanceof Map<?, ?> contentMap
                                && contentMap.get("parts") instanceof List<?> parts) {
                            StringBuilder sb = new StringBuilder();
                            for (Object part : parts) {
                                if (part instanceof Map<?, ?> pm && pm.get("text") != null) {
                                    sb.append(pm.get("text"));
                                }
                            }
                            String text = sb.toString().trim();
                            if (!text.isEmpty()) {
                                if (!json && "MAX_TOKENS".equals(candMap.get("finishReason"))) {
                                    int end = text.length();
                                    while (end > 0 && "。！？.!?\n".indexOf(text.charAt(end - 1)) < 0) end--;
                                    if (end == 0) return "";
                                    return text.substring(0, end).stripTrailing()
                                            + "\nBạn có thể nhắn “tiếp” để xem phần còn lại.";
                                }
                                return text;
                            }
                        }
                    }
                    lastError = new IllegalStateException("Gemini API (" + modelToUse + ") returned empty response");
                } catch (Exception ex) {
                    if (ex instanceof org.springframework.web.client.HttpClientErrorException.TooManyRequests limited) {
                        lastError = limited;
                        break;
                    }
                    String safeMsg = ex.getMessage() != null ? ex.getMessage().replaceAll("key=[^&\\s\\)]+", "key=***") : "error";
                    log.warn("Gemini API ({}) attempt {} failed: {}", modelToUse, attempt + 1, safeMsg);
                    lastError = (ex instanceof RuntimeException re) ? re : new RuntimeException(safeMsg, ex);
                    if (attempt + 1 < attempts) {
                        try {
                            Thread.sleep(700L);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            break;
                        }
                    }
                }
            }
        }
        throw lastError != null ? lastError : new IllegalStateException("Gemini API unavailable");
    }

    /**
     * Tính độ tương đồng ngữ nghĩa giữa query và từng document trong danh sách.
     * Tự động dùng Gemini Embedding API nếu hỗ trợ, fallback về Java Unicode N-gram Cosine Similarity.
     */
    public List<Double> computeSimilarities(String query, List<String> documents) {
        if (documents == null || documents.isEmpty()) {
            return List.of();
        }
        List<String> allTexts = new ArrayList<>(documents.size() + 1);
        allTexts.add(query != null ? query : "");
        allTexts.addAll(documents);

        List<double[]> vectors = tryRemoteEmbeddings(allTexts);
        if (vectors != null && vectors.size() == allTexts.size()) {
            double[] qVec = vectors.get(0);
            List<Double> sims = new ArrayList<>(documents.size());
            for (int i = 1; i < vectors.size(); i++) {
                sims.add(cosineSimilarity(qVec, vectors.get(i)));
            }
            return sims;
        }

        // Pure-Java local semantic fallback: kết hợp từ khóa + ký tự bi-gram đa ngôn ngữ Nhật/Việt
        List<Double> fallbackSims = new ArrayList<>(documents.size());
        for (String doc : documents) {
            fallbackSims.add(localHybridSimilarity(query, doc));
        }
        return fallbackSims;
    }

    public double pairSimilarity(String a, String b) {
        List<Double> res = computeSimilarities(a, List.of(b != null ? b : ""));
        return res.isEmpty() ? 0.0 : res.get(0);
    }

    @SuppressWarnings("unchecked")
    private List<double[]> tryRemoteEmbeddings(List<String> texts) {
        if (remoteEmbeddingUnsupported) {
            return null;
        }
        List<String> missing = new ArrayList<>();
        for (String t : texts) {
            if (!embeddingCache.containsKey(t)) {
                missing.add(t);
            }
        }
        if (!missing.isEmpty()) {
            if (geminiApiKey == null || geminiApiKey.isBlank()) {
                remoteEmbeddingUnsupported = true;
                return null;
            }
            boolean loaded = true;
            String embedModel = "gemini-embedding-001";
            String baseEndpoint = "https://generativelanguage.googleapis.com/v1beta/models/" + embedModel + ":batchEmbedContents";
            final int maxBatchSize = 100;

            for (int start = 0; start < missing.size(); start += maxBatchSize) {
                List<String> chunk = missing.subList(start, Math.min(start + maxBatchSize, missing.size()));
                try {
                    List<Map<String, Object>> reqs = new ArrayList<>(chunk.size());
                    for (String m : chunk) {
                        reqs.add(Map.of(
                                "model", "models/" + embedModel,
                                "content", Map.of("parts", List.of(Map.of("text", m)))
                        ));
                    }
                    Map<String, Object> resp = restClient.post()
                            .uri(baseEndpoint)
                            .header("x-goog-api-key", geminiApiKey)
                            .contentType(MediaType.APPLICATION_JSON)
                            .body(Map.of("requests", reqs))
                            .retrieve()
                            .body(Map.class);
                    if (resp != null && resp.get("embeddings") instanceof List<?> embList && embList.size() == chunk.size()) {
                        if (embeddingCache.size() > 2000) embeddingCache.clear();
                        for (int i = 0; i < chunk.size(); i++) {
                            if (embList.get(i) instanceof Map<?, ?> em && em.get("values") instanceof List<?> vals) {
                                double[] vec = new double[vals.size()];
                                for (int j = 0; j < vals.size(); j++) {
                                    vec[j] = ((Number) vals.get(j)).doubleValue();
                                }
                                embeddingCache.put(chunk.get(i), vec);
                            }
                        }
                    } else {
                        loaded = false;
                        break;
                    }
                } catch (Exception ex) {
                    String safeMsg = ex.getMessage() != null ? ex.getMessage().replaceAll("key=[^&\\s\\)]+", "key=***") : "error";
                    log.info("Gemini Embedding API unavailable ({}), falling back.", safeMsg);
                    if (safeMsg.contains("404") || safeMsg.contains("401") || safeMsg.contains("403")) {
                        remoteEmbeddingUnsupported = true;
                    }
                    loaded = false;
                    break;
                }
            }

            if (!loaded) {
                return null;
            }
        }
        List<double[]> out = new ArrayList<>(texts.size());
        for (String t : texts) {
            double[] vec = embeddingCache.get(t);
            if (vec == null) return null;
            out.add(vec);
        }
        return out;
    }

    public static double cosineSimilarity(double[] a, double[] b) {
        if (a == null || b == null || a.length == 0 || a.length != b.length) return 0.0;
        double dot = 0.0, normA = 0.0, normB = 0.0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            normA += a[i] * a[i];
            normB += b[i] * b[i];
        }
        double denom = Math.sqrt(normA) * Math.sqrt(normB);
        return denom == 0.0 ? 0.0 : dot / denom;
    }

    /**
     * Tính độ tương đồng văn bản đa ngôn ngữ (Nhật/Việt/Anh) bằng token + character bi-gram cosine similarity.
     * Trả về giá trị cosine thực trong thang [0.0, 1.0].
     */
    public static double localHybridSimilarity(String a, String b) {
        Map<String, Double> va = buildFeatureVector(a);
        Map<String, Double> vb = buildFeatureVector(b);
        if (va.isEmpty() || vb.isEmpty()) return 0.0;
        double dot = 0.0, na = 0.0, nb = 0.0;
        for (var e : va.entrySet()) {
            na += e.getValue() * e.getValue();
            Double bv = vb.get(e.getKey());
            if (bv != null) dot += e.getValue() * bv;
        }
        for (double v : vb.values()) nb += v * v;
        double denom = Math.sqrt(na) * Math.sqrt(nb);
        double rawCos = denom == 0.0 ? 0.0 : dot / denom;
        return Math.min(1.0, Math.max(0.0, rawCos));
    }

    private static Map<String, Double> buildFeatureVector(String text) {
        Map<String, Double> vec = new HashMap<>();
        if (text == null || text.isBlank()) return vec;
        String clean = text.toLowerCase(Locale.ROOT).replaceAll("[\\p{Punct}]+", " ").trim();
        for (String tok : clean.split("\\s+")) {
            if (!tok.isBlank()) {
                vec.merge("w:" + tok, 1.5, Double::sum);
            }
        }
        String compact = clean.replaceAll("\\s+", "");
        for (int i = 0; i < compact.length() - 1; i++) {
            String bg = compact.substring(i, i + 2);
            vec.merge("bg:" + bg, 1.0, Double::sum);
        }
        return vec;
    }

    public Map<String, Object> safeParseJsonObject(String rawText) {
        if (rawText == null || rawText.isBlank()) return null;
        String cleaned = FENCE_START.matcher(rawText.trim()).replaceFirst("");
        cleaned = FENCE_END.matcher(cleaned).replaceFirst("").trim();
        try {
            return objectMapper.readValue(cleaned, new TypeReference<Map<String, Object>>() {});
        } catch (Exception ex) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> extractVariants(String rawText) {
        if (rawText == null || rawText.isBlank()) return List.of();
        String cleaned = FENCE_START.matcher(rawText.trim()).replaceFirst("");
        cleaned = FENCE_END.matcher(cleaned).replaceFirst("").trim();
        try {
            Object parsed = objectMapper.readValue(cleaned, Object.class);
            if (parsed instanceof List<?> list) {
                return list.stream().filter(Map.class::isInstance).map(m -> (Map<String, Object>) m).toList();
            }
            if (parsed instanceof Map<?, ?> map) {
                for (String key : List.of("variants", "questions", "items", "data")) {
                    Object val = map.get(key);
                    if (val instanceof List<?> list) {
                        return list.stream().filter(Map.class::isInstance).map(m -> (Map<String, Object>) m).toList();
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return List.of();
    }

    public static int parseIntMinutes(Object val, int defaultVal) {
        if (val instanceof Number n) {
            return Math.max(5, n.intValue());
        }
        if (val != null) {
            Matcher m = DIGITS_PATTERN.matcher(String.valueOf(val));
            if (m.find()) {
                try {
                    return Math.max(5, Integer.parseInt(m.group()));
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return defaultVal;
    }
}
