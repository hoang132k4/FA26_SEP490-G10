package com.jeps.modules.exam.service;

import com.jeps.modules.question.dto.QuestionImportException;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Reads an exam workbook and its audio files from one upload. */
public final class ExamImportArchive {

    private static final long MAX_UNCOMPRESSED_BYTES = 60L * 1024 * 1024;
    private static final int MAX_ENTRIES = 100;

    private ExamImportArchive() {}

    public record FilesToImport(MultipartFile workbook, List<MultipartFile> audioFiles) {}

    public static FilesToImport read(MultipartFile archive) {
        MultipartFile workbook = null;
        List<MultipartFile> audioFiles = new ArrayList<>();
        Set<String> names = new HashSet<>();
        long totalBytes = 0;
        int entries = 0;

        try (ZipInputStream zip = new ZipInputStream(archive.getInputStream())) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (++entries > MAX_ENTRIES) {
                    throw invalid("File ZIP chứa quá nhiều mục (tối đa 100).");
                }
                if (entry.isDirectory()) continue;
                String path = entry.getName();
                String lowerPath = path.toLowerCase(Locale.ROOT);
                if (!names.add(lowerPath)) {
                    throw invalid("File ZIP có tên file bị trùng: " + path);
                }
                boolean isWorkbook = lowerPath.equals("questions.xlsx");
                boolean isAudio = lowerPath.startsWith("audio/")
                        && lowerPath.lastIndexOf('/') == "audio/".length() - 1
                        && !lowerPath.contains("\\")
                        && audioContentType(lowerPath) != null;
                if (!isWorkbook && !isAudio) {
                    throw invalid("File ZIP chỉ được chứa questions.xlsx và các file nghe trong thư mục audio/.");
                }

                ByteArrayOutputStream output = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int read;
                while ((read = zip.read(buffer)) != -1) {
                    totalBytes += read;
                    if (totalBytes > MAX_UNCOMPRESSED_BYTES) {
                        throw invalid("Dữ liệu giải nén vượt quá 60 MB.");
                    }
                    output.write(buffer, 0, read);
                }
                byte[] bytes = output.toByteArray();
                if (bytes.length == 0) throw invalid("File trong ZIP không được để trống: " + path);
                if (isWorkbook) {
                    workbook = new MemoryFile("file", "questions.xlsx",
                            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", bytes);
                } else {
                    String filename = path.substring("audio/".length());
                    audioFiles.add(new MemoryFile("audioFiles", filename, audioContentType(lowerPath), bytes));
                }
                zip.closeEntry();
            }
        } catch (QuestionImportException exception) {
            throw exception;
        } catch (IOException exception) {
            throw invalid("Không đọc được file ZIP. Hãy kiểm tra file rồi thử lại.");
        }

        if (workbook == null) throw invalid("File ZIP thiếu questions.xlsx.");
        if (audioFiles.isEmpty()) throw invalid("File ZIP chưa có file nghe trong thư mục audio/.");
        return new FilesToImport(workbook, List.copyOf(audioFiles));
    }

    private static String audioContentType(String path) {
        if (path.endsWith(".mp3")) return "audio/mpeg";
        if (path.endsWith(".wav")) return "audio/wav";
        if (path.endsWith(".ogg")) return "audio/ogg";
        if (path.endsWith(".m4a")) return "audio/mp4";
        if (path.endsWith(".aac")) return "audio/aac";
        if (path.endsWith(".webm")) return "audio/webm";
        return null;
    }

    private static QuestionImportException invalid(String message) {
        return new QuestionImportException(List.of(message));
    }

    private record MemoryFile(String name, String originalFilename, String contentType, byte[] bytes)
            implements MultipartFile {
        @Override public String getName() { return name; }
        @Override public String getOriginalFilename() { return originalFilename; }
        @Override public String getContentType() { return contentType; }
        @Override public boolean isEmpty() { return bytes.length == 0; }
        @Override public long getSize() { return bytes.length; }
        @Override public byte[] getBytes() { return bytes; }
        @Override public InputStream getInputStream() { return new ByteArrayInputStream(bytes); }
        @Override public void transferTo(File dest) throws IOException { Files.write(dest.toPath(), bytes); }
    }
}
