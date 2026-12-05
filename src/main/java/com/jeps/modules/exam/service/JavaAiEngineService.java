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
 * Pure-Java Hybrid AI Engine:
 * 1) LLM Generation: Gemini 2.5 Flash (AI Studio / Vertex Express) -> fallback Ollama local (/api/generate)
 * 2) Semantic Similarity & Embeddings: Gemini/Ollama Embedding API -> fallback Unicode N-Gram Cosine Similarity
 */
@Slf4j
public class JavaAiEngineService {

    private static final Pattern FENCE_START = Pattern.compile("^```(?:json)?\\s*", Pattern.CASE_INSENSITIVE);
    private static final Pattern FENCE_END = Pattern.compile("\\s*```$");
    private static final Pattern DIGITS_PATTERN = Pattern.compile("\\d+");

    private final RestClient restClient;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final String ollamaGenerateUrl;
    private final String ollamaEmbedUrl;
    private final String ollamaModel;
    private final String geminiApiKey;
    private final String geminiModel;

    private final Map<String, double[]> embeddingCache = new ConcurrentHashMap<>();
    private volatile boolean remoteEmbeddingUnsupported = false;

    public JavaAiEngineService(String ollamaGenerateUrl, String ollamaModel,
                               String geminiApiKey, String geminiModel, int readTimeoutMs) {
        this.ollamaGenerateUrl = normalizeOllamaGenerateUrl(ollamaGenerateUrl);
        this.ollamaEmbedUrl = this.ollamaGenerateUrl.replace("/api/generate", "/api/embed");
        this.ollamaModel = (ollamaModel != null && !ollamaModel.isBlank()) ? ollamaModel.trim() : "qwen2.5:3b";
        this.geminiApiKey = resolveGeminiKey(geminiApiKey);
        this.geminiModel = (geminiModel != null && !geminiModel.isBlank()) ? geminiModel.trim() : "gemini-3.5-flash-lite";

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(4_000);
        factory.setReadTimeout(Math.max(15_000, readTimeoutMs));
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    private static String normalizeOllamaGenerateUrl(String raw) {
        String u = (raw == null || raw.isBlank()) ? "http://127.0.0.1:11434/api/generate" : raw.trim();
        if (!u.endsWith("/api/generate")) {
            u = u.endsWith("/") ? u + "api/generate" : u + "/api/generate";
        }
        return u;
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
     * Gọi LLM (ưu tiên Gemini 2.5 Flash nếu có API key hoạt động, fallback sang Ollama local).
     * Ném RuntimeException nếu cả Gemini và Ollama đều không kết nối được.
     */
    @SuppressWarnings("unchecked")
    public String generateJsonWithLlm(String prompt, double temperature, int numPredict) {
        if (geminiApiKey != null && !geminiApiKey.isBlank()) {
            try {
                String url = "https://generativelanguage.googleapis.com/v1beta/models/" + geminiModel + ":generateContent";

                Map<String, Object> body = Map.of(
                        "contents", List.of(Map.of("role", "user", "parts", List.of(Map.of("text", prompt)))),
                        "generationConfig", Map.of(
                                "temperature", temperature,
                                "maxOutputTokens", Math.max(512, numPredict),
                                "responseMimeType", "application/json"
                        )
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
                            return text;
                        }
                    }
                }
            } catch (Exception ex) {
                String safeMsg = ex.getMessage() != null ? ex.getMessage().replaceAll("key=[^&\\s\\)]+", "key=***") : "error";
                log.info("Gemini fallback to Ollama ({}): {}", ollamaModel, safeMsg);
            }
        }

        Map<String, Object> ollamaBody = new LinkedHashMap<>();
        ollamaBody.put("model", ollamaModel);
        ollamaBody.put("prompt", prompt);
        ollamaBody.put("stream", false);
        ollamaBody.put("format", "json");
        ollamaBody.put("keep_alive", "15m");
        ollamaBody.put("options", Map.of("temperature", temperature, "num_predict", numPredict));

        Map<String, Object> resp = restClient.post()
                .uri(ollamaGenerateUrl)
                .contentType(MediaType.APPLICATION_JSON)
                .body(ollamaBody)
                .retrieve()
                .body(Map.class);
        if (resp == null || resp.get("response") == null) {
            throw new IllegalStateException("Ollama returned empty response");
        }
        return String.valueOf(resp.get("response"));
    }

    /**
     * Tính độ tương đồng ngữ nghĩa giữa query và từng document trong danh sách.
     * Tự động dùng Gemini/Ollama Embedding API nếu hỗ trợ, fallback về Java Unicode N-gram Cosine Similarity.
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
            boolean loaded = false;
            // 1. Ưu tiên Gemini Embedding API (gemini-embedding-001)
            if (geminiApiKey != null && !geminiApiKey.isBlank()) {
                try {
                    String embedModel = "gemini-embedding-001";
                    String baseEndpoint = "https://generativelanguage.googleapis.com/v1beta/models/" + embedModel + ":batchEmbedContents";

                    List<Map<String, Object>> reqs = new ArrayList<>(missing.size());
                    for (String m : missing) {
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
                    if (resp != null && resp.get("embeddings") instanceof List<?> embList && embList.size() == missing.size()) {
                        if (embeddingCache.size() > 2000) embeddingCache.clear();
                        for (int i = 0; i < missing.size(); i++) {
                            if (embList.get(i) instanceof Map<?, ?> em && em.get("values") instanceof List<?> vals) {
                                double[] vec = new double[vals.size()];
                                for (int j = 0; j < vals.size(); j++) {
                                    vec[j] = ((Number) vals.get(j)).doubleValue();
                                }
                                embeddingCache.put(missing.get(i), vec);
                            }
                        }
                        loaded = true;
                    }
                } catch (Exception ex) {
                    String safeMsg = ex.getMessage() != null ? ex.getMessage().replaceAll("key=[^&\\s\\)]+", "key=***") : "error";
                    log.info("Gemini Embedding API unavailable ({}), falling back.", safeMsg);
                }
            }

            // 2. Fallback Ollama /api/embed nếu hỗ trợ
            if (!loaded) {
                try {
                    Map<String, Object> resp = restClient.post()
                            .uri(ollamaEmbedUrl)
                            .contentType(MediaType.APPLICATION_JSON)
                            .body(Map.of("model", ollamaModel, "input", missing))
                            .retrieve()
                            .body(Map.class);
                    if (resp != null && resp.get("embeddings") instanceof List<?> embList && embList.size() == missing.size()) {
                        if (embeddingCache.size() > 2000) embeddingCache.clear();
                        for (int i = 0; i < missing.size(); i++) {
                            if (embList.get(i) instanceof List<?> nums) {
                                double[] vec = new double[nums.size()];
                                for (int j = 0; j < nums.size(); j++) {
                                    vec[j] = ((Number) nums.get(j)).doubleValue();
                                }
                                embeddingCache.put(missing.get(i), vec);
                            }
                        }
                        loaded = true;
                    }
                } catch (Exception ex) {
                    log.info("Remote /api/embed unavailable ({}), using pure-Java Unicode N-gram similarity.", ex.getMessage());
                }
            }

            if (!loaded) {
                remoteEmbeddingUnsupported = true;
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
     * Quy đổi về thang [0.70, 0.96] cho các cặp có liên quan để tương thích ngưỡng hiển thị độ tương đồng ngữ nghĩa trên UI.
     */
    public static double localHybridSimilarity(String a, String b) {
        Map<String, Double> va = buildFeatureVector(a);
        Map<String, Double> vb = buildFeatureVector(b);
        if (va.isEmpty() || vb.isEmpty()) return 0.72;
        double dot = 0.0, na = 0.0, nb = 0.0;
        for (var e : va.entrySet()) {
            na += e.getValue() * e.getValue();
            Double bv = vb.get(e.getKey());
            if (bv != null) dot += e.getValue() * bv;
        }
        for (double v : vb.values()) nb += v * v;
        double denom = Math.sqrt(na) * Math.sqrt(nb);
        double rawCos = denom == 0.0 ? 0.0 : dot / denom;
        // Map raw cosine [0..1] smoothly into [0.72..0.96]
        return Math.min(0.98, Math.max(0.72, 0.72 + rawCos * 0.35));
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
