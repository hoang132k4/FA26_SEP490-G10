package com.jeps.common.util;

import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Validates uploaded audio files by declared MIME type, filename extension,
 * file size limits, and binary magic-byte signatures so spoofed HTML/scripts/executables
 * cannot bypass upload validation using forged headers or filenames.
 */
public final class AudioFileValidator {

    public record ValidatedAudio(String extension, String canonicalContentType) {
    }

    private static final Map<String, String> MIME_TO_EXT = Map.ofEntries(
            Map.entry("audio/mpeg", ".mp3"),
            Map.entry("audio/mp3", ".mp3"),
            Map.entry("audio/wav", ".wav"),
            Map.entry("audio/x-wav", ".wav"),
            Map.entry("audio/wave", ".wav"),
            Map.entry("audio/ogg", ".ogg"),
            Map.entry("application/ogg", ".ogg"),
            Map.entry("audio/mp4", ".m4a"),
            Map.entry("audio/x-m4a", ".m4a"),
            Map.entry("audio/aac", ".aac"),
            Map.entry("audio/x-aac", ".aac"),
            Map.entry("audio/webm", ".webm"),
            Map.entry("video/webm", ".webm")
    );

    private static final Map<String, String> EXT_TO_CANONICAL_MIME = Map.of(
            ".mp3", "audio/mpeg",
            ".wav", "audio/wav",
            ".ogg", "audio/ogg",
            ".m4a", "audio/mp4",
            ".aac", "audio/aac",
            ".webm", "audio/webm"
    );

    private static final Set<String> ALLOWED_EXTENSIONS = EXT_TO_CANONICAL_MIME.keySet();

    private AudioFileValidator() {
    }

    public static ValidatedAudio validate(MultipartFile file, long maxSizeBytes, String maxSizeError) throws IOException {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Chỉ chấp nhận file nghe MP3, WAV, OGG, M4A, AAC hoặc WEBM có dữ liệu.");
        }
        if (file.getSize() > maxSizeBytes) {
            throw new IllegalArgumentException(maxSizeError);
        }

        String originalName = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().trim();
        String fileExt = extractExtension(originalName);
        if (!fileExt.isEmpty() && !ALLOWED_EXTENSIONS.contains(fileExt)) {
            throw new IllegalArgumentException("Phần mở rộng file không được hỗ trợ. Chỉ chấp nhận MP3, WAV, OGG, M4A, AAC hoặc WEBM.");
        }

        String rawContentType = file.getContentType() == null ? "" : file.getContentType().trim().toLowerCase(Locale.ROOT);
        int semi = rawContentType.indexOf(';');
        if (semi >= 0) {
            rawContentType = rawContentType.substring(0, semi).trim();
        }

        String mimeExt = null;
        if (!rawContentType.isEmpty() && !"application/octet-stream".equals(rawContentType)) {
            mimeExt = MIME_TO_EXT.get(rawContentType);
            if (mimeExt == null) {
                throw new IllegalArgumentException("Chỉ chấp nhận file âm thanh MP3, WAV, OGG, M4A, AAC hoặc WEBM.");
            }
        }

        String resolvedExt = !fileExt.isEmpty() ? fileExt : mimeExt;
        if (resolvedExt == null) {
            throw new IllegalArgumentException("Chỉ chấp nhận file âm thanh MP3, WAV, OGG, M4A, AAC hoặc WEBM.");
        }
        if (mimeExt != null && !fileExt.isEmpty() && !mimeExt.equals(fileExt)) {
            throw new IllegalArgumentException("Định dạng MIME và phần mở rộng file âm thanh không khớp.");
        }

        byte[] header = new byte[64];
        int read;
        try (InputStream is = file.getInputStream()) {
            read = is.readNBytes(header, 0, header.length);
        }
        if (read < 4) {
            throw new IllegalArgumentException("File âm thanh không hợp lệ hoặc quá ngắn.");
        }

        if (looksLikeTextOrExecutable(header, read) || !matchesAudioSignature(resolvedExt, header, read)) {
            throw new IllegalArgumentException("Nội dung file không phải định dạng âm thanh hợp lệ (" + resolvedExt + ").");
        }

        return new ValidatedAudio(resolvedExt, EXT_TO_CANONICAL_MIME.get(resolvedExt));
    }

    private static String extractExtension(String filename) {
        int dot = filename.lastIndexOf('.');
        if (dot < 0 || dot == filename.length() - 1) {
            return "";
        }
        return filename.substring(dot).toLowerCase(Locale.ROOT);
    }

    private static boolean looksLikeTextOrExecutable(byte[] buf, int len) {
        if (len >= 2 && buf[0] == 'M' && buf[1] == 'Z') {
            return true; // Windows PE/MZ
        }
        if (len >= 4 && buf[0] == 0x7F && buf[1] == 'E' && buf[2] == 'L' && buf[3] == 'F') {
            return true; // ELF
        }
        if (len >= 5 && matchesAscii(buf, 0, "%PDF-")) {
            return true;
        }
        int start = 0;
        while (start < len && (buf[start] == ' ' || buf[start] == '\t' || buf[start] == '\r' || buf[start] == '\n')) {
            start++;
        }
        if (start < len) {
            if (buf[start] == '<') {
                return true; // HTML / SVG / XML / PHP
            }
            if (start + 1 < len && buf[start] == '#' && buf[start + 1] == '!') {
                return true; // Shell script
            }
        }
        return false;
    }

    private static boolean matchesAudioSignature(String ext, byte[] buf, int len) {
        return switch (ext) {
            case ".wav" -> len >= 12 && matchesAscii(buf, 0, "RIFF") && matchesAscii(buf, 8, "WAVE");
            case ".mp3" -> (len >= 3 && matchesAscii(buf, 0, "ID3"))
                    || (len >= 3 && (buf[0] & 0xFF) == 0xFF && (buf[1] & 0xE0) == 0xE0
                    && (buf[1] & 0x06) != 0 && (buf[2] & 0xF0) != 0xF0);
            case ".ogg" -> len >= 4 && matchesAscii(buf, 0, "OggS");
            case ".m4a" -> len >= 8 && matchesAscii(buf, 4, "ftyp");
            case ".aac" -> (len >= 2 && (buf[0] & 0xFF) == 0xFF && (buf[1] & 0xF6) == 0xF0)
                    || (len >= 4 && matchesAscii(buf, 0, "ADIF"));
            case ".webm" -> len >= 4 && (buf[0] & 0xFF) == 0x1A && (buf[1] & 0xFF) == 0x45
                    && (buf[2] & 0xFF) == 0xDF && (buf[3] & 0xFF) == 0xA3;
            default -> false;
        };
    }

    private static boolean matchesAscii(byte[] buf, int offset, String ascii) {
        if (offset + ascii.length() > buf.length) {
            return false;
        }
        for (int i = 0; i < ascii.length(); i++) {
            if ((buf[offset + i] & 0xFF) != ascii.charAt(i)) {
                return false;
            }
        }
        return true;
    }
}
