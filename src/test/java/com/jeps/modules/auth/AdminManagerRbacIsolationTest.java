package com.jeps.modules.auth;

import com.jeps.common.constants.RoleEnum;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.repository.CourseRepository;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class AdminManagerRbacIsolationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private CourseRepository courseRepository;
    @Autowired private PasswordEncoder passwordEncoder;

    private User ensureUser(String username, String email, RoleEnum role) {
        return userRepository.findByEmailIgnoreCase(email).orElseGet(() -> userRepository.saveAndFlush(User.builder()
                .username(username)
                .email(email)
                .fullName(username)
                .password(passwordEncoder.encode("Pass1234!"))
                .role(role)
                .status("ACTIVE")
                .build()));
    }

    @Test
    @DisplayName("FIX-NFR-003 (NFR-SC-004-TC05): Admin is denied 403 on all Manager modules & POST mutations while keeping Admin and shared access")
    void adminBlockedFromManagerModulesAndMutations() throws Exception {
        User admin = ensureUser("rbac_admin01", "rbac_admin01@jeps.test", RoleEnum.ADMIN);
        User manager = ensureUser("rbac_mgr01", "rbac_mgr01@jeps.test", RoleEnum.MANAGER);
        User learner = ensureUser("rbac_lrn01", "rbac_lrn01@jeps.test", RoleEnum.LEARNER);

        Course course = courseRepository.saveAndFlush(Course.builder()
                .title("RBAC Isolation Course").level("N5").status("PUBLISHED").price(100000.0).build());

        String[] managerRoutes = {
                "/manager/dashboard",
                "/manager/courses",
                "/manager/lessons",
                "/manager/questions",
                "/manager/exams",
                "/manager/flashcards",
                "/manager/reports",
                "/admin/exams"
        };

        for (String route : managerRoutes) {
            mockMvc.perform(get(route).with(user(admin.getEmail()).roles("ADMIN")))
                    .andExpect(status().isForbidden());
        }

        // State-changing Manager POST with valid CSRF must be rejected 403 for Admin without DB mutation
        mockMvc.perform(post("/manager/courses/" + course.getId() + "/status")
                        .with(user(admin.getEmail()).roles("ADMIN"))
                        .with(csrf())
                        .param("status", "DRAFT"))
                .andExpect(status().isForbidden());
        assertEquals("PUBLISHED", courseRepository.findById(course.getId()).orElseThrow().getStatus());

        // Admin retains legitimate Admin & shared endpoints
        mockMvc.perform(get("/admin/dashboard").with(user(admin.getEmail()).roles("ADMIN"))).andExpect(status().isOk());
        mockMvc.perform(get("/admin/users").with(user(admin.getEmail()).roles("ADMIN"))).andExpect(status().isOk());
        mockMvc.perform(get("/admin/logs").with(user(admin.getEmail()).roles("ADMIN"))).andExpect(status().isOk());
        mockMvc.perform(get("/profile").with(user(admin.getEmail()).roles("ADMIN"))).andExpect(status().isOk());

        // Manager retains legitimate Manager endpoints & shared /profile, still blocked from Admin-only & Learner-only
        mockMvc.perform(get("/manager/dashboard").with(user(manager.getEmail()).roles("MANAGER"))).andExpect(status().isOk());
        mockMvc.perform(get("/manager/courses").with(user(manager.getEmail()).roles("MANAGER"))).andExpect(status().isOk());
        mockMvc.perform(get("/profile").with(user(manager.getEmail()).roles("MANAGER"))).andExpect(status().isOk());
        mockMvc.perform(get("/admin/users").with(user(manager.getEmail()).roles("MANAGER"))).andExpect(status().isForbidden());
        mockMvc.perform(get("/learning/my-courses").with(user(manager.getEmail()).roles("MANAGER"))).andExpect(status().isForbidden());

        // Learner still accesses Learner & shared, blocked from Manager & Admin
        mockMvc.perform(get("/learning/my-courses").with(user(learner.getEmail()).roles("LEARNER"))).andExpect(status().isOk());
        mockMvc.perform(get("/manager/courses").with(user(learner.getEmail()).roles("LEARNER"))).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/dashboard").with(user(learner.getEmail()).roles("LEARNER"))).andExpect(status().isForbidden());
    }
}
