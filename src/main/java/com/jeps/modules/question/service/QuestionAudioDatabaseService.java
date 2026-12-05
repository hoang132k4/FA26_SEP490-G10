package com.jeps.modules.question.service;

import com.jeps.common.util.AudioFileValidator;
import com.jeps.modules.question.entity.QuestionAudioFile;
import com.jeps.modules.question.repository.QuestionAudioFileRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.UUID;

@Service
public class QuestionAudioDatabaseService {

    private static final long MAX_AUDIO_SIZE = 10L * 1024 * 1024;

    private final QuestionAudioFileRepository repository;

    public QuestionAudioDatabaseService(QuestionAudioFileRepository repository) {
        this.repository = repository;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public String store(MultipartFile file) {
        if (file == null) {
            throw new IllegalArgumentException("Tên file audio không hợp lệ.");
        }
        try {
            AudioFileValidator.ValidatedAudio validated = AudioFileValidator.validate(
                    file, MAX_AUDIO_SIZE, "Mỗi file nghe import không được vượt quá 10 MB.");
            String id = UUID.randomUUID().toString();
            repository.save(new QuestionAudioFile(id, validated.canonicalContentType(), file.getBytes()));
            return "/audio/questions/" + id;
        } catch (IOException exception) {
            throw new IllegalArgumentException("Không đọc được file audio '" + file.getOriginalFilename() + "'.", exception);
        }
    }
}
