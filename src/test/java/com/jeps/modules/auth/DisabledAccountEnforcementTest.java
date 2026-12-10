package com.jeps.modules.auth;

import com.jeps.common.constants.RoleEnum;
import com.jeps.modules.admin.dto.UserUpdateRequest;
import com.jeps.modules.admin.service.AdminService;
import com.jeps.modules.auth.service.GoogleOAuth2Service;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DisabledAccountEnforcementTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private AdminService adminService;
    @Autowired private GoogleOAuth2Service googleOAuth2Service;

    private User targetUser;
    private User otherActiveUser;

    @BeforeEach
    void setupUsers() {
        userRepository.findByEmailIgnoreCase("enf-target@jeps.test").ifPresent(userRepository::delete);
        userRepository.findByEmailIgnoreCase("enf-other@jeps.test").ifPresent(userRepository::delete);

        targetUser = userRepository.save(User.builder()
                .email("enf-target@jeps.test")
                .username("enf_target")
                .fullName("Enforcement Target")
                .password(passwordEncoder.encode("StrongPass123!"))
                .role(RoleEnum.LEARNER)
                .status("ACTIVE")
                .accountStatus("INACTIVE")
                .build());

        otherActiveUser = userRepository.save(User.builder()
                .email("enf-other@jeps.test")
                .username("enf_other")
                .fullName("Active Peer")
                .password(passwordEncoder.encode("StrongPass123!"))
                .role(RoleEnum.LEARNER)
                .status("ACTIVE")
                .accountStatus("ACTIVE")
                .build());
    }

    @Test
    void accountStatusInactiveBlockedOnLoginWithoutPasswordDisclosure() throws Exception {
        // Right password on INACTIVE account -> ?disabled=true -> "Tài khoản của bạn đã bị khóa."
        mockMvc.perform(post("/auth/login").with(csrf())
                        .param("username", "enf-target@jeps.test")
                        .param("password", "StrongPass123!"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/auth/login?disabled=true"));

        mockMvc.perform(get("/auth/login").param("disabled", "true"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Tài khoản của bạn đã bị khóa.")));

        // Wrong password on INACTIVE account -> generic ?error=true (TC-FIX-002-10 anti-enumeration)
        mockMvc.perform(post("/auth/login").with(csrf())
                        .param("username", "enf-target@jeps.test")
                        .param("password", "WrongPassword999!"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/auth/login?error=true"));

        // Google OAuth2 check also rejects account_status=INACTIVE
        assertThatThrownBy(() -> googleOAuth2Service.processGoogleUser(
                "google-sub-inactive", "enf-target@jeps.test", true, "Enforcement Target", null))
                .isInstanceOf(OAuth2AuthenticationException.class);
    }

    @Test
    void activeSessionInvalidatedOnAdminDisableWithoutAffectingPeerOrUnlock() throws Exception {
        // Activate target first and log in both target and peer
        UserUpdateRequest act = new UserUpdateRequest();
        act.setRole(RoleEnum.LEARNER);
        act.setAccountStatus("ACTIVE");
        adminService.updateUser(targetUser.getId(), act, "127.0.0.1");

        MvcResult tLogin = mockMvc.perform(post("/auth/login").with(csrf())
                        .param("username", "enf-target@jeps.test")
                        .param("password", "StrongPass123!"))
                .andExpect(status().is3xxRedirection())
                .andReturn();
        MockHttpSession targetSession = (MockHttpSession) tLogin.getRequest().getSession(false);
        assertThat(targetSession).isNotNull();

        MvcResult pLogin = mockMvc.perform(post("/auth/login").with(csrf())
                        .param("username", "enf-other@jeps.test")
                        .param("password", "StrongPass123!"))
                .andExpect(status().is3xxRedirection())
                .andReturn();
        MockHttpSession peerSession = (MockHttpSession) pLogin.getRequest().getSession(false);

        // Admin disables targetUser
        UserUpdateRequest dis = new UserUpdateRequest();
        dis.setRole(RoleEnum.LEARNER);
        dis.setAccountStatus("INACTIVE");
        adminService.updateUser(targetUser.getId(), dis, "127.0.0.1");

        // Target's existing session is rejected and invalidated immediately
        mockMvc.perform(get("/learning/my-courses").session(targetSession))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/auth/login?disabled=true"));
        assertThat(targetSession.isInvalid()).isTrue();

        // Peer session remains active and unaffected (TC-FIX-002-14)
        mockMvc.perform(get("/learning/my-courses").session(peerSession))
                .andExpect(status().isOk());

        // Unlock -> fresh login works cleanly
        adminService.updateUser(targetUser.getId(), act, "127.0.0.1");
        mockMvc.perform(post("/auth/login").with(csrf())
                        .param("username", "enf-target@jeps.test")
                        .param("password", "StrongPass123!"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/"));
    }
}
