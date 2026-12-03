package com.jeps.modules.notification;

import com.jeps.common.constants.RoleEnum;
import com.jeps.modules.notification.entity.Notification;
import com.jeps.modules.notification.repository.NotificationRepository;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class NotificationSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private NotificationRepository notificationRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private User ensureUser(String username, String email, RoleEnum role) {
        return userRepository.findByEmailIgnoreCase(email).orElseGet(() -> userRepository.save(User.builder()
                .username(username)
                .email(email)
                .fullName(username)
                .password(passwordEncoder.encode("Pass1234!"))
                .role(role)
                .status("ACTIVE")
                .build()));
    }

    @Test
    @DisplayName("FIX-NFR-004: Guest and Learner denied POST /api/notifications/reset-demo without mutating notifications")
    void resetDemoRequiresAdminAndRejectsGuestOrLearner() throws Exception {
        User owner = ensureUser("notif_owner", "notif_owner@jeps.test", RoleEnum.LEARNER);
        ensureUser("notif_admin", "notif_admin@jeps.test", RoleEnum.ADMIN);
        Notification n = notificationRepository.save(Notification.builder()
                .user(owner).title("Private").content("Body").type("INFO").read(true).build());

        int guestGet = mockMvc.perform(get("/api/notifications")).andReturn().getResponse().getStatus();
        assertThat(guestGet).isIn(302, 401, 403);

        int guestReset = mockMvc.perform(post("/api/notifications/reset-demo")).andReturn().getResponse().getStatus();
        assertThat(guestReset).isIn(302, 401, 403);

        mockMvc.perform(post("/api/notifications/reset-demo").with(user("notif_owner@jeps.test").roles("LEARNER")))
                .andExpect(status().isForbidden());

        Notification reloaded = notificationRepository.findById(n.getId()).orElseThrow();
        assertThat(reloaded.isRead()).isTrue();

        mockMvc.perform(post("/api/notifications/reset-demo").with(user("notif_admin@jeps.test").roles("ADMIN")))
                .andExpect(status().isOk());
    }
}
