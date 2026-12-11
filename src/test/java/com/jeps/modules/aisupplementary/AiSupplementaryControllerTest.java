package com.jeps.modules.aisupplementary;

import com.jeps.modules.aisupplementary.controller.AiSupplementaryController;
import com.jeps.modules.aisupplementary.dto.AiSupplementaryDtos.AiSupplementaryPageResponse;
import com.jeps.modules.aisupplementary.service.AiSupplementaryService;
import com.jeps.modules.notification.service.NotificationService;
import com.jeps.modules.user.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@WebMvcTest(AiSupplementaryController.class)
@ActiveProfiles("test")
@WithMockUser(username = "learner01", roles = "LEARNER")
class AiSupplementaryControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private AiSupplementaryService aiSupplementaryService;

    @MockBean
    private UserRepository userRepository;

    @MockBean
    private NotificationService notificationService;

    @Test
    @DisplayName("GET /ai-supplementary renders pages/ai-supplementary/view with model attributes")
    void viewAiSupplementaryRendersView() throws Exception {
        AiSupplementaryPageResponse response = AiSupplementaryPageResponse.builder()
                .hasPath(true)
                .courseId(10L)
                .courseTitle("JLPT N4")
                .courseLevel("N4")
                .targetLevel("N4")
                .progressPercent(45)
                .build();

        when(aiSupplementaryService.getAiSupplementaryOverview("learner01", 10L)).thenReturn(response);

        mockMvc.perform(get("/ai-supplementary").param("courseId", "10"))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/ai-supplementary/view"))
                .andExpect(model().attribute("hasPath", true))
                .andExpect(model().attribute("path", response));

        verify(aiSupplementaryService).getAiSupplementaryOverview("learner01", 10L);
    }

    @Test
    @DisplayName("GET /ai-supplementary exposes emptyMessage when learner has no active course path")
    void viewAiSupplementaryEmptyState() throws Exception {
        AiSupplementaryPageResponse empty = AiSupplementaryPageResponse.builder()
                .hasPath(false)
                .emptyStateMessage("Chưa có gói ôn bổ trợ.")
                .build();

        when(aiSupplementaryService.getAiSupplementaryOverview("learner01", null)).thenReturn(empty);

        mockMvc.perform(get("/ai-supplementary"))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/ai-supplementary/view"))
                .andExpect(model().attribute("hasPath", false))
                .andExpect(model().attribute("emptyMessage", "Chưa có gói ôn bổ trợ."));
    }
}
