package com.jeps.modules.question.service;

import com.jeps.modules.question.entity.QuestionAudioFile;
import com.jeps.modules.question.repository.QuestionAudioFileRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
public class QuestionAudioDatabaseService {

    private static final long MAX_AUDIO_SIZE = 10L * 1024 * 1024;
    private static final Map<String, String> AUDIO_TYPES = Map.of(
            "mp3", "audio/mpeg", "wav", "audio/wav", "ogg", "audio/ogg",
            "m4a", "audio/mp4", "aac", "audio/aac", "webm", "audio/webm");

    private final QuestionAudioFileRepository repository;

    public QuestionAudioDatabaseService(QuestionAudioFileRepository repository) {
        this.repository = repository;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public String store(MultipartFile file) {
        String name = file.getOriginalFilename();
        if (name == null || !name.contains(".")) {
            throw new IllegalArgumentException("Tên file audio không hợp lệ.");
        }
        String extension = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        String contentType = AUDIO_TYPES.get(extension);
        if (contentType == null || file.isEmpty()) {
            throw new IllegalArgumentException("Chỉ chấp nhận file nghe MP3, WAV, OGG, M4A, AAC hoặc WEBM có dữ liệu.");
        }
        if (file.getSize() > MAX_AUDIO_SIZE) {
            throw new IllegalArgumentException("Mỗi file nghe import không được vượt quá 10 MB.");
        }
        try {
            byte[] data = file.getBytes();
            QuestionAudioValidator.validate(data, extension);
            String id = UUID.randomUUID().toString();
            repository.save(new QuestionAudioFile(id, contentType, data));
            return "/audio/questions/" + id;
        } catch (IOException exception) {
            throw new IllegalArgumentException("Không đọc được file audio '" + name + "'.", exception);
        }
    }
}
