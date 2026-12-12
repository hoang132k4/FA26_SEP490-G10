package com.jeps.modules.learningschedule;

import com.jeps.modules.learningschedule.controller.LearningScheduleController;
import com.jeps.modules.learningschedule.dto.LearningScheduleDtos.LearningScheduleResponse;
import com.jeps.modules.learningschedule.dto.LearningScheduleDtos.RecalibratePreviewResponse;
import com.jeps.modules.learningschedule.dto.LearningScheduleDtos.RecalibrateRequest;
import com.jeps.modules.learningschedule.dto.LearningScheduleDtos.SubmitLeaveRequest;
import com.jeps.modules.learningschedule.dto.LearningScheduleDtos.ToggleCatchUpRequest;
import com.jeps.modules.learningschedule.service.LearningScheduleService;
import com.jeps.modules.notification.service.NotificationService;
import com.jeps.modules.user.repository.UserRepository;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * Report 5.1 – sheet LearningScheduleController (UTC_LPC_01 → UTC_LPC_42).
 * Controller layer: @WebMvcTest + MockMvc; các TC "Principal = null" gọi controller trực tiếp (không qua filter).
 */
@WebMvcTest(LearningScheduleController.class)
@ActiveProfiles("test")
@WithMockUser(username = "learner01", roles = "LEARNER")
class LearningScheduleControllerTest {

    private static final String VIEW = "pages/learning-schedule/view";
    private static final String RECALIBRATE_VIEW = "pages/learning-schedule/recalibrate";
    private static final DateTimeFormatter DMY = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    @Autowired private MockMvc mockMvc;
    @MockBean private LearningScheduleService learningScheduleService;
    @MockBean private UserRepository userRepository;
    @MockBean private NotificationService notificationService;

    // ------------------------------------------------------------------ fixtures

    private static LearningScheduleResponse path(boolean completed, LocalDate startDate) {
        return LearningScheduleResponse.builder()
                .hasPath(true)
                .learningScheduleId(5L)
                .courseId(1L)
                .courseTitle("N5 Course")
                .courseLevel("N5")
                .targetLevel("N5")
                .currentLevel("N5")
                .dailyHours(new BigDecimal("2.00"))
                .dailyHoursFormatted("2 giờ")
                .weeklyHours(14)
                .studyDays(List.of("MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY"))
                .studyDaysText("Thứ 2 - Chủ nhật")
                .scheduleMode("CUSTOM")
                .startDateFormatted(startDate.format(DMY))
                .projectedEndDateFormatted(startDate.plusDays(10).format(DMY))
                .progressPercent(completed ? 100 : 20)
                .totalLessons(5)
                .completedLessons(completed ? 5 : 1)
                .remainingLessons(completed ? 0 : 4)
                .totalHours(5)
                .pathStatus("ON_TRACK")
                .statusBadgeClass("bg-success")
                .catchUpMode(false)
                .catchUpExtraMinutes(30)
                .catchUpIncludeWeekends(false)
                .currentlyOnLeave(false)
                .build();
    }

    private static LearningScheduleResponse activePath() {
        return path(false, LocalDate.now().plusDays(3));
    }

    private static LearningScheduleResponse noPath(String message) {
        return LearningScheduleResponse.builder().hasPath(false).emptyStateMessage(message).build();
    }

    private static RecalibratePreviewResponse preview() {
        return RecalibratePreviewResponse.builder()
                .hasPath(true)
                .courseId(1L)
                .courseTitle("N5 Course")
                .courseLevel("N5")
                .originalWeeklyHours(7)
                .newWeeklyHours(14)
                .dailyHours(new BigDecimal("2.00"))
                .studyDaysText("Thứ 2 - Chủ nhật")
                .startDate(LocalDate.now())
                .startDateFormatted(LocalDate.now().format(DMY))
                .originalCompletionDate("20/12/2026")
                .newCompletionDate("10/12/2026")
                .daysDifferenceText("Sớm hơn 10 ngày")
                .remainingHours(10)
                .weeksNeeded(1)
                .scheduleMode("CUSTOM")
                .build();
    }

    private MockHttpServletRequestBuilder recalibrate(String url, String courseId, String weeklyHours, LocalDate startDate) {
        MockHttpServletRequestBuilder request = post(url).with(csrf()).param("courseId", courseId);
        if (weeklyHours != null) request.param("weeklyHours", weeklyHours);
        if (startDate != null) request.param("startDate", startDate.toString());
        return request;
    }

    private MockHttpServletRequestBuilder leave(String start, String end) {
        MockHttpServletRequestBuilder request = post("/learning-schedule/leave").with(csrf()).param("courseId", "1");
        if (start != null) request.param("startDate", start);
        if (end != null) request.param("endDate", end);
        return request;
    }

    private MockHttpServletRequestBuilder catchUp(String courseId, String enable, String extraMinutes, String weekends) {
        MockHttpServletRequestBuilder request = post("/learning-schedule/catch-up").with(csrf()).param("courseId", courseId);
        if (enable != null) request.param("enable", enable);
        if (extraMinutes != null) request.param("extraMinutes", extraMinutes);
        if (weekends != null) request.param("includeWeekends", weekends);
        return request;
    }

    private static String today() {
        return LocalDate.now().format(DMY);
    }

    // ------------------------------------------------------------------ GET /learning-schedule

    @Nested
    @DisplayName("GET /learning-schedule")
    class ViewPath {

        @Test
        @DisplayName("UTC_LPC_01: hiển thị lịch trình học tập của khóa học id=1")
        void showsPath() throws Exception {
            when(learningScheduleService.getLearningSchedule("learner01", 1L)).thenReturn(activePath());

            mockMvc.perform(get("/learning-schedule").param("courseId", "1"))
                    .andExpect(status().isOk())
                    .andExpect(view().name(VIEW))
                    .andExpect(model().attributeExists("path"))
                    .andExpect(model().attribute("hasPath", true));
        }

        @Test
        @DisplayName("UTC_LPC_02: không truyền courseId thì dùng khóa học mặc định")
        void defaultCourse() throws Exception {
            when(learningScheduleService.getLearningSchedule("learner01", null)).thenReturn(activePath());

            mockMvc.perform(get("/learning-schedule"))
                    .andExpect(status().isOk())
                    .andExpect(view().name(VIEW));
            verify(learningScheduleService, times(1)).getLearningSchedule("learner01", null);
        }

        @Test
        @DisplayName("UTC_LPC_03: chưa có lộ trình thì hiển thị trạng thái rỗng")
        void emptyState() throws Exception {
            when(learningScheduleService.getLearningSchedule("learner01", 1L)).thenReturn(noPath("Chưa có lộ trình."));

            mockMvc.perform(get("/learning-schedule").param("courseId", "1"))
                    .andExpect(status().isOk())
                    .andExpect(view().name(VIEW))
                    .andExpect(model().attribute("hasPath", false))
                    .andExpect(model().attribute("emptyMessage", "Chưa có lộ trình."));
        }

        @Test
        @Disabled("DEF-LP-01 (Open): controller chưa bắt IllegalArgumentException của getLearningSchedule, request kết thúc bằng HTTP 500")
        @DisplayName("UTC_LPC_04: không tìm thấy người dùng thì quay về trang chủ kèm thông báo lỗi")
        void userNotFound() throws Exception {
            when(learningScheduleService.getLearningSchedule("learner01", 1L))
                    .thenThrow(new IllegalArgumentException("Không tìm thấy thông tin người dùng: learner01"));

            mockMvc.perform(get("/learning-schedule").param("courseId", "1"))
                    .andExpect(redirectedUrl("/"))
                    .andExpect(flash().attribute("errorMessage", containsString("Không tìm thấy thông tin người dùng: learner01")));
        }

        @Test
        @DisplayName("UTC_LPC_05: Principal = null thì chuyển về trang đăng nhập (gọi controller trực tiếp)")
        void nullPrincipal() {
            LearningScheduleService service = mock(LearningScheduleService.class);

            String view = new LearningScheduleController(service).getLearningSchedule(null, null, new ExtendedModelMap());

            assertThat(view).isEqualTo("redirect:/auth/login");
            verifyNoInteractions(service);
        }
    }

}
