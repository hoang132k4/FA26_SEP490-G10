package com.jeps.unittest;

import com.jeps.modules.course.dto.CourseRegistrationRequest;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.CourseRegistration;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.unittest.support.Fx;
import com.jeps.unittest.support.LearnerCourseBase;
import com.jeps.unittest.support.SecurityRules;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;

import static org.hamcrest.Matchers.hasProperty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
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

/** Report 5.1 – sheet LearnerCourseController (PublicCourseController + LearnerCourseController). */
class LearnerCourseControllerTest extends LearnerCourseBase {

    private List<Course> catalog() {
        Course c11 = Fx.course(11, "JLPT N4 Thực Chiến", "N4", "PUBLISHED");
        return new ArrayList<>(List.of(course, c11));
    }

    private static MockHttpServletRequestBuilder form(MockHttpServletRequestBuilder b, String... kv) {
        b.contentType(MediaType.APPLICATION_FORM_URLENCODED);
        for (int i = 0; i < kv.length; i += 2) b.param(kv[i], kv[i + 1]);
        return b;
    }

    // ---------- public home / about / catalog ----------

    @Test
    @DisplayName("UTC_LCC_001 home as learner")
    void UTC_LCC_001() throws Exception {
        when(catalogService.getFeaturedCourses()).thenReturn(catalog());
        when(registrations.findByUserIdWithCourse(10L)).thenReturn(List.of(reg));
        mvc.perform(get("/").principal(auth))
                .andExpect(view().name("pages/public/public-home"))
                .andExpect(model().attribute("featuredCourses", hasSize(2)))
                .andExpect(model().attribute("learner", learner))
                .andExpect(model().attribute("registrations", List.of(reg)));
    }

    @Test
    @DisplayName("UTC_LCC_002 about")
    void UTC_LCC_002() throws Exception {
        mvc.perform(get("/about")).andExpect(status().isOk()).andExpect(view().name("pages/public/public-about"));
    }

    @Test
    @DisplayName("UTC_LCC_003 catalog keyword + level")
    void UTC_LCC_003() throws Exception {
        when(catalogService.findCourses("N4", "Thực Chiến")).thenReturn(List.of(catalog().get(1)));
        mvc.perform(get("/courses").param("q", "Thực Chiến").param("level", "N4"))
                .andExpect(view().name("pages/public/public-courses"))
                .andExpect(model().attribute("courses", hasSize(1)));
    }

    @Test
    @DisplayName("UTC_LCC_004 catalog as anonymous")
    void UTC_LCC_004() throws Exception {
        mvc.perform(get("/courses")).andExpect(status().isOk()).andExpect(view().name("pages/public/public-courses"));
    }

    // ---------- course detail ----------

    @Test
    @DisplayName("UTC_LCC_005 course detail")
    void UTC_LCC_005() throws Exception {
        mvc.perform(get("/courses/10")).andExpect(status().isOk()).andExpect(model().attribute("course", course));
    }

    @Test
    @DisplayName("UTC_LCC_006 course detail not found")
    void UTC_LCC_006() throws Exception {
        when(catalogService.findCourse(999L)).thenReturn(Optional.empty());
        mvc.perform(get("/courses/999")).andExpect(status().is4xxClientError());
    }

    // ---------- /learning redirects ----------

    @Test
    @DisplayName("UTC_LCC_007 learning catalog redirect")
    void UTC_LCC_007() throws Exception {
        mvc.perform(get("/learning/courses").param("level", "N5").param("keyword", "Kanji").principal(auth))
                .andExpect(redirectedUrl("/courses?level=N5&q=Kanji"));
    }

    @Test
    @DisplayName("UTC_LCC_008 learning course detail redirect")
    void UTC_LCC_008() throws Exception {
        mvc.perform(get("/learning/courses/10").principal(auth))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/courses/10"));
    }

    @Test
    @DisplayName("UTC_LCC_009 register page when enrolled")
    void UTC_LCC_009() throws Exception {
        mvc.perform(get("/learning/courses/10/register").principal(auth))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/courses/10"));
    }

    @Test
    @DisplayName("UTC_LCC_010 recommended courses")
    void UTC_LCC_010() throws Exception {
        when(recommendationService.getOtherAvailableCourses(10L)).thenReturn(catalog());
        mvc.perform(get("/learning/courses/recommended").principal(auth))
                .andExpect(view().name("pages/learning/recommended-courses"))
                .andExpect(model().attribute("otherCourses", hasSize(2)))
                .andExpect(model().attribute("learner", learner));
    }

    // ---------- my courses ----------

    @Test
    @DisplayName("UTC_LCC_012 my courses")
    void UTC_LCC_012() throws Exception {
        when(registrationService.getUserRegistrations(10L)).thenReturn(List.of(reg));
        mvc.perform(get("/learning/my-courses").principal(auth))
                .andExpect(view().name("pages/learning/my-courses"))
                .andExpect(model().attribute("registrations", List.of(reg)))
                .andExpect(model().attribute("totalCount", 1));
    }

    @Test
    @DisplayName("UTC_LCC_013 anonymous my courses")
    void UTC_LCC_013() throws Exception {
        SecurityRules.mvc().perform(get("/learning/my-courses")).andExpect(redirectedUrlPattern("**/auth/login"));
    }

    // ---------- mock exam ----------

    @Test
    @DisplayName("UTC_LCC_014 mock exam list")
    void UTC_LCC_014() throws Exception {
        when(catalogService.getJlptMockExams("ALL")).thenReturn(List.of());
        mvc.perform(get("/mock-exam"))
                .andExpect(view().name("pages/public/public-JLPT-mock-exam"))
                .andExpect(model().attribute("mockExams", hasSize(0)))
                .andExpect(model().attribute("activeMenu", "mock-exam"));
    }

    @Test
    @DisplayName("UTC_LCC_015 mock exam not found")
    void UTC_LCC_015() throws Exception {
        when(catalogService.findJlptMockExam(999999L)).thenReturn(Optional.empty());
        mvc.perform(get("/mock-exam/999999")).andExpect(status().is4xxClientError());
    }

    // ---------- register submit ----------

    @Test
    @DisplayName("UTC_LCC_016 register already registered course")
    void UTC_LCC_016() throws Exception {
        course.setPrice(0.0);
        when(registrationService.registerCourse(eq(10L), any(CourseRegistrationRequest.class)))
                .thenThrow(new IllegalStateException("Bạn đã đăng ký khóa học này."));
        mvc.perform(form(post("/learning/courses/10/register"), "courseId", "10", "fullName", "Learner A",
                        "email", "learner_utc_course@jeps.edu.vn", "phone", "0912345678", "paymentMethod", "FREE",
                        "termsAccepted", "true").principal(auth))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/courses/10"))
                .andExpect(flash().attribute("warningMessage", "Bạn đã đăng ký khóa học này."));
    }

    // ---------- lesson complete / study ----------

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"hidden", "missing", "exam", "locked", "draft"})
    void rejectsInvalidCompletionBeforeCheckingPractice(String reason) throws Exception {
        switch (reason) {
            case "hidden" -> l13.setStatus("INACTIVE");
            case "missing" -> when(courseService.getCourseLessons(10L)).thenReturn(List.of(l12, l14));
            case "exam" -> l13.setExamId(42L);
            case "locked" -> l12.setExamId(42L);
            case "draft" -> course.setStatus("DRAFT");
        }
        when(quizService.hasPassedRequiredPractice(13L, 10L)).thenReturn(true);
        mvc.perform(post("/learning/lessons/13/complete").principal(auth))
                .andExpect(redirectedUrl(reason.equals("exam") ? "/learning/lessons/13" : "/courses/10"))
                .andExpect(flash().attributeExists("errorMessage"));
        verify(quizService, never()).hasPassedRequiredPractice(any(), any());
        verify(progressService, never()).markLessonCompleted(any(), any(), any());
    }

    @Test
    void completedMidtermAllowsNextLessonInArchivedCourse() throws Exception {
        course.setStatus("ARCHIVED");
        l12.setExamId(42L);
        when(progressService.getCompletedLessonIds(10L, 10L)).thenReturn(java.util.Set.of(12L));
        when(quizService.hasPassedRequiredPractice(13L, 10L)).thenReturn(true);
        when(progressService.markLessonCompleted(10L, 10L, 13L)).thenReturn(true);
        mvc.perform(post("/learning/lessons/13/complete").principal(auth))
                .andExpect(redirectedUrl("/learning/lessons/14"));
        verify(progressService).markLessonCompleted(10L, 10L, 13L);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"DRAFT,true,/courses/10", "DRAFT,false,/courses",
            "ARCHIVED,false,/courses", "ARCHIVED,true,open", "PUBLISHED,false,open"})
    void studyRespectsCourseStatus(String status, boolean enrolled, String destination) throws Exception {
        course.setStatus(status);
        if (!enrolled) reg = null;
        l12.setIsFreePreview(!enrolled);
        var response = mvc.perform(get("/learning/lessons/12").principal(auth));
        if ("open".equals(destination)) response.andExpect(status().isOk());
        else response.andExpect(redirectedUrl(destination));
    }

    @Test
    @DisplayName("UTC_LCC_017 complete lesson -> next")
    void UTC_LCC_017() throws Exception {
        when(quizService.hasPassedRequiredPractice(12L, 10L)).thenReturn(true);
        when(progressService.markLessonCompleted(10L, 10L, 12L)).thenReturn(true);
        mvc.perform(post("/learning/lessons/12/complete").principal(auth))
                .andExpect(redirectedUrl("/learning/lessons/13"))
                .andExpect(flash().attribute("successMessage", "Chúc mừng bạn đã hoàn thành bài học: " + l12.getTitle() + "!"));
    }

    @Test
    @DisplayName("UTC_LCC_018 lesson without course")
    void UTC_LCC_018() throws Exception {
        Lesson orphan = Fx.lesson(99, "Orphan");
        when(lessons.findById(99L)).thenReturn(Optional.of(orphan));
        mvc.perform(get("/learning/lessons/99").principal(auth)).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("UTC_LCC_019 recommended with 3 items")
    void UTC_LCC_019() throws Exception {
        List<Course> three = List.of(course, Fx.course(11, "N4", "N4", "PUBLISHED"), Fx.course(12, "N3", "N3", "PUBLISHED"));
        when(recommendationService.getOtherAvailableCourses(10L)).thenReturn(three);
        mvc.perform(get("/learning/courses/recommended").principal(auth))
                .andExpect(view().name("pages/learning/recommended-courses"))
                .andExpect(model().attribute("otherCourses", three));
    }

    @Test
    @DisplayName("UTC_LCC_020 my courses with 2 registrations")
    void UTC_LCC_020() throws Exception {
        CourseRegistration r2 = Fx.registration(learner, Fx.course(11, "N4", "N4", "PUBLISHED"), "ACTIVE");
        when(registrationService.getUserRegistrations(10L)).thenReturn(List.of(reg, r2));
        mvc.perform(get("/learning/my-courses").principal(auth))
                .andExpect(view().name("pages/learning/my-courses"))
                .andExpect(model().attribute("registrations", List.of(reg, r2)));
    }

    @Test
    @DisplayName("UTC_LCC_021 register page course not found")
    void UTC_LCC_021() throws Exception {
        when(courseService.getCourseById(999L)).thenThrow(new NoSuchElementException("missing"));
        mvc.perform(get("/learning/courses/999/register").principal(auth))
                .andExpect(redirectedUrl("/courses"))
                .andExpect(flash().attribute("errorMessage", "Không tìm thấy khóa học yêu cầu."));
    }

    @Test
    @DisplayName("UTC_LCC_022 register page paid course")
    void UTC_LCC_022() throws Exception {
        reg = null;
        mvc.perform(get("/learning/courses/10/register").principal(auth))
                .andExpect(view().name("pages/learning/register-course"))
                .andExpect(model().attribute("isFreeCourse", false))
                .andExpect(model().attribute("registrationRequest", hasProperty("paymentMethod", is("SEPAY"))));
    }

    @Test
    @DisplayName("UTC_LCC_023 no principal no session")
    void UTC_LCC_023() throws Exception {
        mvc.perform(get("/learning/my-courses"))
                .andExpect(status().isUnauthorized())
                .andExpect(status().reason("Vui lòng đăng nhập để tiếp tục"));
    }

    @Test
    @DisplayName("UTC_LCC_024 /learning/lessons first course")
    void UTC_LCC_024() throws Exception {
        when(registrationService.getUserRegistrations(10L)).thenReturn(List.of(reg));
        mvc.perform(get("/learning/lessons").principal(auth)).andExpect(redirectedUrl("/courses/10"));
    }

    @Test
    @DisplayName("UTC_LCC_025 learning catalog level+keyword")
    void UTC_LCC_025() throws Exception {
        mvc.perform(get("/learning/courses").param("level", "N5").param("keyword", "kanji"))
                .andExpect(redirectedUrl("/courses?level=N5&q=kanji"));
    }

    @Test
    @DisplayName("UTC_LCC_026 midterm exam lesson")
    void UTC_LCC_026() throws Exception {
        Lesson exam = lesson(30, 4, "Kiểm tra giữa kỳ");
        exam.setLessonType("EXAM");
        exam.setSkillType("EXAM");
        exam.setExamId(42L);
        when(lessons.findById(30L)).thenReturn(Optional.of(exam));
        when(courseService.getCourseLessons(10L)).thenReturn(List.of(l12, l13, l14, exam));
        when(progressService.getCompletedLessonIds(any(), any(), any(), any(CourseRegistration.class)))
                .thenReturn(java.util.Set.of(12L, 13L, 14L));
        mvc.perform(get("/learning/lessons/30").principal(auth)).andExpect(redirectedUrl("/exams/42/take"));
    }

}
