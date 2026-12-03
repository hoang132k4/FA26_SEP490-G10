package com.jeps.modules.auth;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ManagerLearnerRbacIsolationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("FIX-NFR-003: MANAGER receives 403 Forbidden across Learner-only routes while retaining /manager/**")
    void managerBlockedFromLearnerModules() throws Exception {
        String[] learnerRoutes = {
                "/learning/dashboard",
                "/exams/1/start",
                "/learning-schedule",
                "/flashcards",
                "/quiz/do?exerciseId=1",
                "/orders",
                "/payment/1",
                "/invoice/1"
        };
        for (String route : learnerRoutes) {
            mockMvc.perform(get(route).with(user("mgr_rbac").roles("MANAGER")))
                    .andExpect(status().isForbidden());
        }

        mockMvc.perform(get("/manager/courses").with(user("mgr_rbac").roles("MANAGER")))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("FIX-NFR-003 Regression: LEARNER retains access past RBAC filter to Learner routes")
    void learnerAllowedPastRbacFilter() throws Exception {
        int statusCode = mockMvc.perform(get("/flashcards").with(user("learner_rbac").roles("LEARNER")))
                .andReturn().getResponse().getStatus();
        assertThat(statusCode).isNotEqualTo(403);
    }
}
