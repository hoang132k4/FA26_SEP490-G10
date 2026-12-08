package com.jeps.modules.profile;

import com.jeps.common.constants.RoleEnum;
import com.jeps.modules.auth.service.EmailService;
import com.jeps.modules.profile.dto.EditProfileRequest;
import com.jeps.modules.profile.dto.ProfileResponse;
import com.jeps.modules.profile.service.impl.ProfileServiceImpl;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AvatarStorageIsolationTest {

    @TempDir
    static Path tempUploadDir;

    @DynamicPropertySource
    static void registerUploadDir(DynamicPropertyRegistry registry) {
        registry.add("app.upload-dir", () -> tempUploadDir.toString());
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @MockBean
    private EmailService emailService;

    @Test
    @DisplayName("FIX-NFR-017 Unit: Configured app.upload-dir isolates storage, deletes replaced avatar, preserves traversal guard")
    void configuredUploadDir_isolatesFilesAndCleansSupersededAvatar(@TempDir Path isolatedDir, @TempDir Path outsideDir) throws Exception {
        UserRepository mockRepo = mock(UserRepository.class);
        EmailService mockEmail = mock(EmailService.class);
        ProfileServiceImpl service = new ProfileServiceImpl(mockRepo, mockEmail);
        ReflectionTestUtils.setField(service, "uploadDir", isolatedDir.toString());

        Path sentinelOutside = outsideDir.resolve("keep.png");
        Files.writeString(sentinelOutside, "do-not-delete");

        User u = User.builder()
                .username("iso_u1")
                .email("iso_u1@jeps.test")
                .fullName("Iso User")
                .role(RoleEnum.LEARNER)
                .status("ACTIVE")
                .avatarUrl("/uploads/avatars/../../" + sentinelOutside.getFileName())
                .build();
        u.setId(42L);

        when(mockRepo.findByEmailIgnoreCase("iso_u1@jeps.test")).thenReturn(Optional.of(u));
        when(mockRepo.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        MockMultipartFile first = new MockMultipartFile("avatarFile", "one.png", "image/png", "first-bytes".getBytes());
        ProfileResponse r1 = service.updateAvatar("iso_u1@jeps.test", first);
        String firstFile = r1.getAvatarUrl().substring("/uploads/avatars/".length());
        Path firstDisk = isolatedDir.resolve("avatars").resolve(firstFile);

        assertThat(Files.exists(firstDisk)).isTrue();
        assertThat(Files.exists(sentinelOutside)).isTrue();

        MockMultipartFile second = new MockMultipartFile("avatarFile", "two.jpg", "image/jpeg", "second-bytes".getBytes());
        EditProfileRequest req = EditProfileRequest.builder().fullName("Iso User").email("iso_u1@jeps.test").build();
        ProfileResponse r2 = service.updateProfile("iso_u1@jeps.test", req, second);
        String secondFile = r2.getAvatarUrl().substring("/uploads/avatars/".length());
        Path secondDisk = isolatedDir.resolve("avatars").resolve(secondFile);

        assertThat(Files.exists(secondDisk)).isTrue();
        assertThat(Files.exists(firstDisk)).isFalse();
        assertThat(Files.exists(sentinelOutside)).isTrue();
    }

    @Test
    @DisplayName("FIX-NFR-017 Integration: POST /profile/avatar and GET /uploads/avatars/** resolve from configured app.upload-dir")
    void mvcAvatarUploadAndStaticRetrievalUseSameConfiguredUploadDir() throws Exception {
        String email = "avatar_iso_test@jeps.edu.vn";
        User userEntity = userRepository.findByEmailIgnoreCase(email).orElseGet(() -> {
            User created = User.builder()
                    .fullName("Avatar Isolation Tester")
                    .username("avatar_iso_test")
                    .email(email)
                    .password(passwordEncoder.encode("Secret123!"))
                    .role(RoleEnum.LEARNER)
                    .status("ACTIVE")
                    .build();
            return userRepository.save(created);
        });

        byte[] pngBytes = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x01, 0x02};
        MockMultipartFile file1 = new MockMultipartFile("avatarFile", "avatar1.png", "image/png", pngBytes);

        mockMvc.perform(multipart("/profile/avatar")
                        .file(file1)
                        .with(user(email).roles("LEARNER"))
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/profile"));

        User updated = userRepository.findByEmailIgnoreCase(email).orElseThrow();
        assertThat(updated.getAvatarUrl()).startsWith("/uploads/avatars/avatar_" + userEntity.getId() + "_");
        String fileName = updated.getAvatarUrl().substring("/uploads/avatars/".length());
        assertThat(Files.exists(tempUploadDir.resolve("avatars").resolve(fileName))).isTrue();

        mockMvc.perform(get(updated.getAvatarUrl()))
                .andExpect(status().isOk())
                .andExpect(content().bytes(pngBytes));
    }
}
