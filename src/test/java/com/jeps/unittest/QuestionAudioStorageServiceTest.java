package com.jeps.unittest;

import com.jeps.modules.question.service.QuestionAudioStorageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Report 5.1 – sheet QuestionAudioStorageService. */
class QuestionAudioStorageServiceTest {

    private static final String URL_PREFIX = "/uploads/questions/audio/";
    @TempDir Path uploads;
    QuestionAudioStorageService service;

    @BeforeEach
    void setUp() {
        service = new QuestionAudioStorageService(uploads.toString());
    }

    private static byte[] header(String ext) {
        byte[] b = new byte[16];
        switch (ext) {
            case "mp3" -> copy(b, 0, "ID3");
            case "wav" -> { copy(b, 0, "RIFF"); copy(b, 8, "WAVE"); }
            case "ogg" -> copy(b, 0, "OggS");
            case "m4a" -> copy(b, 4, "ftyp");
            case "aac" -> { b[0] = (byte) 0xFF; b[1] = (byte) 0xF1; }
            case "webm" -> { b[0] = 0x1A; b[1] = 0x45; b[2] = (byte) 0xDF; b[3] = (byte) 0xA3; }
            default -> { }
        }
        return b;
    }

    private static void copy(byte[] b, int offset, String ascii) {
        byte[] s = ascii.getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(s, 0, b, offset, s.length);
    }

    private static MockMultipartFile audio(String name, String type, String kind) {
        return new MockMultipartFile("audio", name, type, header(kind));
    }

    private long storedFiles() throws IOException {
        Path dir = uploads.resolve("questions/audio");
        if (!Files.exists(dir)) return 0;
        try (Stream<Path> s = Files.list(dir)) {
            return s.count();
        }
    }

    private void storesAs(String name, String type, String kind, String ext) throws IOException {
        String url = service.store(audio(name, type, kind));
        assertThat(url).startsWith(URL_PREFIX).endsWith(ext);
        assertThat(uploads.resolve("questions/audio").resolve(url.substring(URL_PREFIX.length()))).exists();
    }

    @Test @DisplayName("UTC_QAS_001 mp3") void UTC_QAS_001() throws IOException { storesAs("test.mp3", "audio/mpeg", "mp3", ".mp3"); }

    @Test
    @DisplayName("UTC_QAS_002 video mp4")
    void UTC_QAS_002() throws IOException {
        assertThatThrownBy(() -> service.store(audio("test.mp4", "video/mp4", "m4a"))).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Phần mở rộng file không được hỗ trợ. Chỉ chấp nhận MP3, WAV, OGG, M4A, AAC hoặc WEBM.");
        assertThat(storedFiles()).isZero();
    }
}
