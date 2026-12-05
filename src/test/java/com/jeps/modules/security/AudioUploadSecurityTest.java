package com.jeps.modules.security;

import com.jeps.common.util.AudioFileValidator;
import com.jeps.modules.question.repository.QuestionRepository;
import com.jeps.modules.question.service.QuestionAudioDatabaseService;
import com.jeps.modules.question.service.QuestionAudioStorageService;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import com.jeps.common.constants.RoleEnum;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = "app.upload-dir=target/test-uploads")
@Transactional
class AudioUploadSecurityTest {

    @TempDir
    Path tempDir;

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private QuestionRepository questionRepository;
    @Autowired private QuestionAudioDatabaseService questionAudioDatabaseService;
    @Autowired private PasswordEncoder passwordEncoder;

    private static byte[] minimalValidWav() {
        return new byte[]{
                'R', 'I', 'F', 'F', 44, 0, 0, 0,
                'W', 'A', 'V', 'E', 'f', 'm', 't', ' ',
                16, 0, 0, 0, 1, 0, 1, 0,
                68, (byte) 172, 0, 0, 136 - 256, 88, 1, 0,
                2, 0, 16, 0, 'd', 'a', 't', 'a', 8, 0, 0, 0,
                0, 0, 1, 0, 2, 0, 3, 0
        };
    }

    private User ensureManager() {
        return userRepository.findByEmailIgnoreCase("audio_mgr@jeps.test")
                .orElseGet(() -> userRepository.saveAndFlush(User.builder()
                        .username("audio_mgr").email("audio_mgr@jeps.test").fullName("Audio Manager")
                        .password(passwordEncoder.encode("Pass1234!"))
                        .role(RoleEnum.MANAGER).status("ACTIVE").build()));
    }

    @Test
    @DisplayName("FIX-NFR-016 Unit: AudioFileValidator rejects spoofed HTML/PE/extension mismatch and accepts valid WAV/MP3 headers")
    void validatorRejectsSpoofedHeadersAndAcceptsRealAudio() throws Exception {
        QuestionAudioStorageService diskService = new QuestionAudioStorageService(tempDir.toString());

        MockMultipartFile spoofedHtml = new MockMultipartFile(
                "audioFile", "spoofed.mp3", "audio/mpeg",
                "<html><script>alert(1)</script></html>".getBytes(StandardCharsets.UTF_8));
        assertThrows(IllegalArgumentException.class, () -> diskService.store(spoofedHtml));

        MockMultipartFile spoofedExe = new MockMultipartFile(
                "audioFile", "payload.wav", "audio/wav",
                new byte[]{'M', 'Z', (byte) 0x90, 0x00, 0x03, 0x00});
        assertThrows(IllegalArgumentException.class, () -> diskService.store(spoofedExe));

        MockMultipartFile mimeExtMismatch = new MockMultipartFile(
                "audioFile", "shell.html", "audio/mpeg",
                new byte[]{'I', 'D', '3', 3, 0, 0, 0, 0});
        assertThrows(IllegalArgumentException.class, () -> diskService.store(mimeExtMismatch));

        MockMultipartFile wavRenamedToMp3 = new MockMultipartFile(
                "audioFile", "fake.mp3", "audio/mpeg", minimalValidWav());
        assertThrows(IllegalArgumentException.class,
                () -> AudioFileValidator.validate(wavRenamedToMp3, 1024 * 1024, "too big"));

        MockMultipartFile validWav = new MockMultipartFile(
                "audioFile", "sample.wav", "audio/wav", minimalValidWav());
        String storedPath = diskService.store(validWav);
        assertNotNull(storedPath);
        assertTrue(storedPath.startsWith("/uploads/questions/audio/"));
        assertTrue(storedPath.endsWith(".wav"));

        assertThrows(IllegalArgumentException.class, () -> questionAudioDatabaseService.store(spoofedHtml));
        String dbUrl = questionAudioDatabaseService.store(validWav);
        assertTrue(dbUrl.startsWith("/audio/questions/"));
    }

    @Test
    @DisplayName("FIX-NFR-016 Integration (NFR-SC-011-U04): POST /manager/questions rejects spoofed HTML-as-MP3 and saves valid WAV")
    void managerQuestionEndpointEnforcesAudioMagicBytes() throws Exception {
        User mgr = ensureManager();
        long beforeCount = questionRepository.count();

        MockMultipartFile spoofedHtml = new MockMultipartFile(
                "audioFile", "spoofed_audio.mp3", "audio/mpeg",
                "<!DOCTYPE html><html><script>window.__xss=1</script></html>".getBytes(StandardCharsets.UTF_8));

        mockMvc.perform(multipart("/manager/questions")
                        .file(spoofedHtml)
                        .with(user(mgr.getEmail()).roles("MANAGER"))
                        .with(csrf())
                        .param("content", "Listening spoof test")
                        .param("questionType", "MULTI_CHOICE")
                        .param("jlptLevel", "N5")
                        .param("skillType", "LISTENING")
                        .param("status", "ACTIVE")
                        .param("optionA", "Opt A")
                        .param("optionB", "Opt B")
                        .param("optionC", "Opt C")
                        .param("optionD", "Opt D")
                        .param("answerKeys", "A"))
                .andExpect(status().isOk())
                .andExpect(model().attributeExists("questionError"));

        assertEquals(beforeCount, questionRepository.count(), "Spoofed audio MUST NOT persist question");

        MockMultipartFile validWav = new MockMultipartFile(
                "audioFile", "valid_audio.wav", "audio/wav", minimalValidWav());

        mockMvc.perform(multipart("/manager/questions")
                        .file(validWav)
                        .with(user(mgr.getEmail()).roles("MANAGER"))
                        .with(csrf())
                        .param("content", "Listening valid WAV test")
                        .param("questionType", "MULTI_CHOICE")
                        .param("jlptLevel", "N5")
                        .param("skillType", "LISTENING")
                        .param("status", "ACTIVE")
                        .param("optionA", "Opt A")
                        .param("optionB", "Opt B")
                        .param("optionC", "Opt C")
                        .param("optionD", "Opt D")
                        .param("answerKeys", "A"))
                .andExpect(status().is3xxRedirection());

        assertEquals(beforeCount + 1, questionRepository.count(), "Valid WAV question MUST persist");
    }
}
