package com.jeps.modules.question.service;

import com.jeps.common.util.AudioFileValidator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

@Service
public class QuestionAudioStorageService {

    private static final long MAX_AUDIO_SIZE = 50L * 1024 * 1024;

    private final Path uploadDirectory;

    public QuestionAudioStorageService(@Value("${app.upload-dir:uploads}") String uploadDirectory) {
        this.uploadDirectory = Path.of(uploadDirectory).toAbsolutePath().normalize().resolve("questions/audio").normalize();
    }

    public String store(MultipartFile file) throws IOException {
        if (file == null || file.isEmpty()) return null;
        AudioFileValidator.ValidatedAudio validated = AudioFileValidator.validate(
                file, MAX_AUDIO_SIZE, "File nghe không được vượt quá 50 MB.");
        Files.createDirectories(uploadDirectory);
        String filename = UUID.randomUUID() + validated.extension();
        file.transferTo(uploadDirectory.resolve(filename));
        return "/uploads/questions/audio/" + filename;
    }
}
