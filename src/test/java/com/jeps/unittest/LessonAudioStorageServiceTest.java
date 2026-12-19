package com.jeps.unittest;

import com.jeps.modules.manager.lessons.service.LessonAudioStorageService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LessonAudioStorageServiceTest {
    @TempDir Path root;

    private final MockMultipartFile audio = new MockMultipartFile("file", "a.mp3", "audio/mpeg",
            new byte[]{'I', 'D', '3', 4, 0, 0, 0, 0, 0, 0});

    @ParameterizedTest
    @ValueSource(strings = {"missing", "invalid", "url"})
    void invalidSecondQuestionWritesNothing(String problem) {
        var params = new LinkedMultiValueMap<String, String>();
        params.addAll("questionAudioMode", List.of("file", problem.equals("url") ? "url" : "file"));
        params.addAll("questionAudioUrl", List.of("", ""));
        List<MultipartFile> files = problem.equals("invalid")
                ? List.of(audio, new MockMultipartFile("file", "bad.txt", "text/plain", new byte[]{1}))
                : List.of(audio);
        var storage = new LessonAudioStorageService(root.toString());
        assertThatThrownBy(() -> storage.applyQuestionAudioFiles(params, files))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(root).isEmptyDirectory();
        assertThat(params.get("questionAudioUrl")).containsExactly("", "");
    }

    @Test
    void storesNewAudioAndKeepsExistingUrl() throws IOException {
        var params = new LinkedMultiValueMap<String, String>();
        params.addAll("questionAudioMode", List.of("url", "file"));
        params.addAll("questionAudioUrl", List.of(" /old.mp3 ", ""));
        new LessonAudioStorageService(root.toString()).applyQuestionAudioFiles(params, List.of(audio));
        var urls = params.get("questionAudioUrl");
        assertThat(urls.get(0)).isEqualTo("/old.mp3");
        assertThat(urls.get(1)).startsWith("/uploads/lessons/audio/").endsWith(".mp3");
        assertThat(root.resolve(urls.get(1).substring("/uploads/".length()))).hasBinaryContent(audio.getBytes());
    }
}
