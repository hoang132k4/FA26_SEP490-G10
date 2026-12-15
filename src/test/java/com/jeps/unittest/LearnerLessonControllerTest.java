package com.jeps.unittest;

import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.CourseRegistration;
import com.jeps.unittest.support.Fx;
import com.jeps.unittest.support.LearnerCourseBase;
import com.jeps.unittest.support.SecurityRules;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/** Report 5.1 – sheet LearnerLessonController (PublicCourseController detail + LearnerCourseController lessons). */
class LearnerLessonControllerTest extends LearnerCourseBase {

    private static final String PENDING = "Khóa học này đang chờ thanh toán. Vui lòng hoàn tất thanh toán để tiếp tục!";

    @Test
    @DisplayName("UTC_LLC_001 course detail as guest")
    void UTC_LLC_001() throws Exception {
        mvc.perform(get("/courses/10"))
                .andExpect(view().name("pages/learning/course-detail"))
                .andExpect(model().attribute("isEnrolled", false))
                .andExpect(model().attribute("course", course))
                .andExpect(model().attribute("lessons", List.of(l12, l13, l14)));
    }

    @Test
    @DisplayName("UTC_LLC_002 lesson list merged into course detail")
    void UTC_LLC_002() throws Exception {
        mvc.perform(get("/learning/courses/10/lessons").principal(auth)).andExpect(redirectedUrl("/courses/10"));
    }

    @Test
    @DisplayName("UTC_LLC_003 study lesson via course path")
    void UTC_LLC_003() throws Exception {
        mvc.perform(get("/learning/courses/10/lessons/12").principal(auth))
                .andExpect(view().name("pages/learning/lesson-study"))
                .andExpect(model().attribute("lesson", l12))
                .andExpect(model().attribute("course", course));
    }

    @Test
    @DisplayName("UTC_LLC_004 registered learner lesson list")
    void UTC_LLC_004() throws Exception {
        mvc.perform(get("/learning/courses/10/lessons").principal(auth))
                .andExpect(status().isFound()).andExpect(redirectedUrl("/courses/10"));
    }

    @Test
    @DisplayName("UTC_LLC_005 anonymous lesson list")
    void UTC_LLC_005() throws Exception {
        SecurityRules.mvc().perform(get("/learning/courses/10/lessons")).andExpect(redirectedUrlPattern("**/auth/login**"));
    }

    @Test
    @DisplayName("UTC_LLC_006 /learning/lessons -> first course")
    void UTC_LLC_006() throws Exception {
        Course c11 = Fx.course(11, "N4", "N4", "PUBLISHED");
        when(registrationService.getUserRegistrations(10L)).thenReturn(List.of(reg, Fx.registration(learner, c11, "ACTIVE")));
        mvc.perform(get("/learning/lessons").principal(auth)).andExpect(redirectedUrl("/courses/10"));
    }

    @Test
    @DisplayName("UTC_LLC_007 exam lesson redirects to exam")
    void UTC_LLC_007() throws Exception {
        l13.setLessonType("EXAM");
        l13.setExamId(77L);
        mvc.perform(get("/learning/lessons/13").principal(auth))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/exams/77/start"));
    }

    @Test
    @DisplayName("UTC_LLC_008 anonymous lesson")
    void UTC_LLC_008() throws Exception {
        SecurityRules.mvc().perform(get("/learning/lessons/12")).andExpect(redirectedUrlPattern("**/auth/login**"));
    }

    @Test
    @DisplayName("UTC_LLC_009 inactive lesson")
    void UTC_LLC_009() throws Exception {
        l12.setStatus("INACTIVE");
        mvc.perform(get("/learning/courses/10/lessons/12").principal(auth))
                .andExpect(redirectedUrl("/courses/10"))
                .andExpect(flash().attribute("errorMessage", "Bài học này hiện đang tạm ẩn."));
    }

    @Test
    @DisplayName("UTC_LLC_010 complete when pending payment")
    void UTC_LLC_010() throws Exception {
        reg.setStatus(CourseRegistration.STATUS_PENDING_PAYMENT);
        mvc.perform(post("/learning/lessons/12/complete").principal(auth))
                .andExpect(redirectedUrl("/learning/courses/10/register"))
                .andExpect(flash().attribute("errorMessage", PENDING));
        verify(progressService, never()).markLessonCompleted(anyLong(), anyLong(), anyLong());
    }
}
