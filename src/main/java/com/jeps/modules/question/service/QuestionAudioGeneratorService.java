package com.jeps.modules.question.service;

import com.jeps.modules.question.entity.Question;
import com.jeps.modules.question.entity.QuestionAudioFile;
import com.jeps.modules.question.repository.QuestionAudioFileRepository;
import com.jeps.modules.question.repository.QuestionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;

@Service
public class QuestionAudioGeneratorService {

    private static final Logger log = LoggerFactory.getLogger(QuestionAudioGeneratorService.class);

    private final QuestionRepository questionRepository;
    private final QuestionAudioFileRepository audioRepository;
    private final TransactionTemplate tx;
    private volatile boolean batchRunning = false;

    public QuestionAudioGeneratorService(QuestionRepository questionRepository,
                                         QuestionAudioFileRepository audioRepository,
                                         TransactionTemplate tx) {
        this.questionRepository = questionRepository;
        this.audioRepository = audioRepository;
        this.tx = tx;
    }

    public String generateForQuestion(Long questionId) {
        Question question = questionRepository.findById(questionId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy câu hỏi #" + questionId));

        if (!"LISTENING".equals(question.getSkillType())) {
            throw new IllegalArgumentException("Chỉ tạo audio cho câu hỏi kỹ năng LISTENING.");
        }

        String text = question.getContent();
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("Câu hỏi #" + questionId + " không có nội dung để tạo audio.");
        }

        byte[] audioData = synthesize(text);
        String audioId = UUID.randomUUID().toString();

        tx.executeWithoutResult(status -> {
            audioRepository.save(new QuestionAudioFile(audioId, "audio/mpeg", audioData));
            question.setAudioUrl("/audio/questions/" + audioId);
            questionRepository.save(question);
            if ("PASSAGE".equals(question.getQuestionType())) {
                questionRepository.copyAudioToChildren(question.getId(), "/audio/questions/" + audioId, "");
            }
        });

        return "/audio/questions/" + audioId;
    }

    public int generateBatch() {
        if (batchRunning) throw new IllegalStateException("Batch đang chạy, vui lòng đợi.");
        List<Question> missing = questionRepository.findListeningWithoutAudio();
        if (missing.isEmpty()) return 0;
        log.info("Bắt đầu tạo audio cho {} câu hỏi listening.", missing.size());
        batchRunning = true;
        Thread worker = new Thread(() -> {
            int ok = 0, fail = 0, consecutiveFails = 0;
            try {
                for (Question q : missing) {
                    try {
                        generateForQuestion(q.getId());
                        ok++;
                        consecutiveFails = 0;
                        log.info("Audio {}/{}: câu #{} OK", ok + fail, missing.size(), q.getId());
                        Thread.sleep(3000);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    } catch (Exception e) {
                        fail++;
                        consecutiveFails++;
                        log.warn("Audio {}/{}: câu #{} FAIL: {}", ok + fail, missing.size(), q.getId(), e.getMessage());
                        if (consecutiveFails >= 5) {
                            log.error("Dừng batch: 5 lần liên tiếp thất bại. Có thể hết quota.");
                            break;
                        }
                        try { Thread.sleep(30_000); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); break; }
                    }
                }
            } finally {
                batchRunning = false;
            }
            log.info("Hoàn thành tạo audio: {} thành công, {} thất bại / {} tổng.", ok, fail, missing.size());
        }, "audio-batch");
        worker.setDaemon(true);
        worker.start();
        return missing.size();
    }

    private byte[] synthesize(String text) {
        if (text.length() > 5000) text = text.substring(0, 5000);
        List<String> chunks = splitText(text, 180);
        ByteArrayOutputStream combined = new ByteArrayOutputStream();
        for (String chunk : chunks) {
            byte[] mp3 = fetchGoogleTranslateTts(chunk);
            combined.writeBytes(mp3);
        }
        return combined.toByteArray();
    }

    private static List<String> splitText(String text, int maxLen) {
        List<String> result = new ArrayList<>();
        while (text.length() > maxLen) {
            int cut = -1;
            for (int i = maxLen - 1; i >= maxLen / 2; i--) {
                char c = text.charAt(i);
                if (c == '。' || c == '、' || c == '.' || c == ',' || c == '\n') {
                    cut = i + 1;
                    break;
                }
            }
            if (cut < 0) cut = maxLen;
            result.add(text.substring(0, cut).trim());
            text = text.substring(cut).trim();
        }
        if (!text.isEmpty()) result.add(text);
        return result;
    }

    private byte[] fetchGoogleTranslateTts(String text) {
        try {
            String encoded = URLEncoder.encode(text, StandardCharsets.UTF_8);
            String url = "https://translate.google.com/translate_tts?ie=UTF-8&client=tw-ob&tl=ja&q=" + encoded;
            HttpURLConnection conn = (HttpURLConnection) URI.create(url).toURL().openConnection();
            conn.setRequestProperty("User-Agent", "Mozilla/5.0");
            conn.setConnectTimeout(10_000);
            conn.setReadTimeout(15_000);
            if (conn.getResponseCode() != 200) {
                throw new IOException("Google TTS HTTP " + conn.getResponseCode());
            }
            try (InputStream in = conn.getInputStream()) {
                return in.readAllBytes();
            }
        } catch (IOException e) {
            throw new IllegalStateException("Google TTS lỗi: " + e.getMessage(), e);
        }
    }
}
