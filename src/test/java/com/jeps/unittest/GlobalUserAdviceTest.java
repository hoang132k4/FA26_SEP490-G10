package com.jeps.unittest;

import com.jeps.common.config.GlobalUserAdvice;
import com.jeps.modules.notification.controller.NotificationController;
import com.jeps.modules.notification.service.NotificationService;
import com.jeps.modules.user.repository.UserRepository;
import com.jeps.unittest.support.Fx;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.*;

import java.util.Optional;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ActiveProfiles("test")
class GlobalUserAdviceTest {
    @Controller
    static class Pages {
        @GetMapping("/html") String html() { return "home"; }
        @GetMapping("/body") @ResponseBody String body() { return "ok"; }
        @GetMapping("/entity") ResponseEntity<String> entity() { return ResponseEntity.ok("ok"); }
    }

    @RestController
    static class Api {
        @GetMapping("/rest") String rest() { return "ok"; }
    }

    private final NotificationService notifications = mock(NotificationService.class);
    private final MockMvc mvc;

    GlobalUserAdviceTest() {
        var users = mock(UserRepository.class);
        when(users.findByEmailIgnoreCase("a@test.vn")).thenReturn(Optional.of(Fx.user(7, "a@test.vn")));
        when(notifications.getUnreadCount(7L)).thenReturn(3L);
        mvc = MockMvcBuilders.standaloneSetup(new Pages(), new Api(), new NotificationController(notifications, users))
                .setControllerAdvice(new GlobalUserAdvice(users, notifications)).build();
    }

    @Test
    void bodyHandlersKeepSessionWithoutHeaderQueries() throws Exception {
        for (String path : new String[]{"/rest", "/body", "/entity"}) {
            mvc.perform(get(path).principal(() -> "a@test.vn")).andExpect(status().isOk())
                    .andExpect(request().sessionAttribute("CURRENT_LEARNER_ID", 7L))
                    .andExpect(request().sessionAttribute("CURRENT_USER_EMAIL", "a@test.vn"))
                    .andExpect(request().sessionAttribute("role", "LEARNER"));
        }
        verifyNoInteractions(notifications);
    }

    @Test
    void htmlKeepsHeader() throws Exception {
        mvc.perform(get("/html").principal(() -> "a@test.vn"))
                .andExpect(model().attributeExists("recentNotifications"))
                .andExpect(model().attribute("unreadNotificationCount", 3L));
        verify(notifications).getRecentNotifications(7L);
    }

    @Test
    void notificationEndpointReadsOnlyItsOwnData() throws Exception {
        mvc.perform(get("/api/notifications").principal(() -> "a@test.vn"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.unreadCount").value(3))
                .andExpect(jsonPath("$.notifications").isArray());
        verify(notifications).getRecentNotifications(7L);
        verify(notifications).getUnreadCount(7L);
    }
}
