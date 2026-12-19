package com.jeps.modules.manager.lessons.service;

import com.jeps.common.util.AudioFileValidator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.MultiValueMap;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Lưu file âm thanh cho câu hỏi nghe của bài học.
 */
@Service
public class LessonAudioStorageService {
    private static final long MAX_AUDIO_SIZE = 50L * 1024 * 1024;

    private final Path uploadDirectory;

    /**
     * Khởi tạo thư mục lưu file nghe: {upload-dir}/lessons/audio.
     */
    public LessonAudioStorageService(@Value("${app.upload-dir:uploads}") String uploadDirectory) {
        this.uploadDirectory = Path.of(uploadDirectory).toAbsolutePath().normalize().resolve("lessons/audio").normalize();
    }

    /**
     * Xác định URL file nghe cho từng câu hỏi nghe: chế độ "file" thì lưu file tải lên và dùng URL nội bộ,
     * chế độ "url" thì kiểm tra URL hợp lệ. URL cuối cùng được ghi đè lại vào params.
     */
    public void applyQuestionAudioFiles(MultiValueMap<String, String> params, List<MultipartFile> files) throws IOException {
        List<String> urls = params.get("questionAudioUrl");
        List<String> modes = params.get("questionAudioMode");
        List<String> questions = params.get("questionText");
        List<String> extensions = new ArrayList<>();
        if (urls == null || urls.isEmpty()) throw new IllegalArgumentException("Mỗi câu hỏi nghe cần chọn file nghe hoặc nhập URL.");
        if (questions != null && urls.size() < questions.size()) {
            throw new IllegalArgumentException("Mỗi câu hỏi nghe cần chọn file nghe hoặc nhập URL.");
        }
        for (int index = 0; index < urls.size(); index++) {
            String mode = modes == null || index >= modes.size() ? "url" : modes.get(index);
            String url = urls.get(index) == null ? "" : urls.get(index).trim();
            if ("file".equalsIgnoreCase(mode)) {
                int fileIndex = extensions.size();
                MultipartFile file = files != null && fileIndex < files.size() ? files.get(fileIndex) : null;
                if (!hasFile(file)) throw new IllegalArgumentException("Câu hỏi nghe số " + (index + 1) + " cần chọn file nghe.");
                extensions.add(AudioFileValidator.validate(file, MAX_AUDIO_SIZE,
                        "File nghe không được vượt quá 50 MB.").extension());
                continue;
            } else if (!"url".equalsIgnoreCase(mode)) {
                throw new IllegalArgumentException("Vui lòng chọn file nghe hoặc URL cho câu hỏi số " + (index + 1) + ".");
            }
            if (url.isBlank()) throw new IllegalArgumentException("Câu hỏi nghe số " + (index + 1) + " cần chọn file nghe hoặc nhập URL.");
            if (!((url.startsWith("/") && !url.startsWith("//")) || url.matches("(?i)^https?://.+"))) {
                throw new IllegalArgumentException("URL bài nghe phải bắt đầu bằng http://, https:// hoặc đường dẫn nội bộ /uploads/.");
            }
        }

        int fileIndex = 0;
        for (int index = 0; index < urls.size(); index++) {
            if (modes != null && index < modes.size() && "file".equalsIgnoreCase(modes.get(index))) {
                urls.set(index, store(files.get(fileIndex), extensions.get(fileIndex)));
                fileIndex++;
            } else {
                urls.set(index, urls.get(index).trim());
            }
        }
    }

    /**
     * Kiểm tra có file được tải lên không.
     */
    private boolean hasFile(MultipartFile file) {
        return file != null && !file.isEmpty();
    }

    /**
     * Lưu file âm thanh với tên ngẫu nhiên (chỉ nhận MP3, WAV, OGG, M4A, AAC, WEBM) và trả về đường dẫn /uploads/lessons/audio/...
     */
    private String store(MultipartFile file, String extension) throws IOException {
        Files.createDirectories(uploadDirectory);
        String filename = UUID.randomUUID() + extension;
        Path destination = uploadDirectory.resolve(filename).normalize();
        if (!destination.startsWith(uploadDirectory)) throw new IllegalArgumentException("Tên file nghe không hợp lệ.");
        file.transferTo(destination);
        return "/uploads/lessons/audio/" + filename;
    }
}
