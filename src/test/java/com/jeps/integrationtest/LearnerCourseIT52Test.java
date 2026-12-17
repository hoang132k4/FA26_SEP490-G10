package com.jeps.integrationtest;

import com.jeps.modules.aisupplementary.service.LessonProgressService;
import com.jeps.modules.user.entity.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/** Report 5.2 - sheet LearnerCourse. */
class LearnerCourseIT52Test extends IntegrationTestBase {

    @Autowired
    private LessonProgressService lessonProgressService;

    private Map<String, Object> progressItem(long userId, long courseId, long lessonId) {
        return jdbc.queryForMap("""
                select lesson_progress -> 'lessons' -> ? ->> 'status' as status,
                       lesson_progress -> 'lessons' -> ? ->> 'startedAt' as started,
                       lesson_progress -> 'lessons' -> ? ->> 'completedAt' as completed
                from learning_paths where user_id = ? and course_id = ?
                """, String.valueOf(lessonId), String.valueOf(lessonId), String.valueOf(lessonId), userId, courseId);
    }

    @Test
    @DisplayName("ITC_LCO_01 Verify the learner course list redirects to the public list with level and keyword")
    void ITC_LCO_01() throws Exception {
        User l = newLearner();
        mockMvc.perform(get("/learning/courses").with(as(l)).param("level", "N4").param("keyword", "tong"))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/courses?level=N4&q=tong"));
    }

    @Test
    @DisplayName("ITC_LCO_04 Verify completing a lesson writes the lesson into the learning_paths JSON")
    void ITC_LCO_04() throws Exception {
        User l = newLearner();
        long c = insertCourse("IT52 Paid " + uniq(), "N4", "PUBLISHED", 200000);
        long lesson1 = insertLesson(c, 1, "Chương 1", "Bài 1");
        long lesson2 = insertLesson(c, 2, "Chương 1", "Bài 2");
        insertRegistration(l.getId(), c, "ACTIVE", "SEPAY", 200000);
        assertThat(count("select count(*) from learning_paths where user_id = ? and course_id = ?", l.getId(), c)).isZero();

        mockMvc.perform(post("/learning/lessons/{id}/complete", lesson1).with(csrf()).with(as(l)))
                .andExpect(redirectedUrl("/learning/lessons/" + lesson2));
        flush();

        assertThat(count("select count(*) from learning_paths where user_id = ? and course_id = ?", l.getId(), c)).isEqualTo(1);
        Map<String, Object> item = progressItem(l.getId(), c, lesson1);
        assertThat(item.get("status")).isEqualTo("COMPLETED");
        assertThat(item.get("started")).isNotNull();
        assertThat(item.get("completed")).isNotNull();
    }

    @Test
    @DisplayName("ITC_LCO_06 Verify a lesson of another course cannot be completed through a course it does not belong to")
    void ITC_LCO_06() {
        User l = newLearner();
        long c = insertCourse("IT52 C " + uniq(), "N4", "PUBLISHED", 200000);
        insertLesson(c, 1, "Chương 1", "Bài C1");
        long d = insertCourse("IT52 D " + uniq(), "N4", "PUBLISHED", 200000);
        long lessonOfD = insertLesson(d, 1, "Chương 1", "Bài D1");
        insertRegistration(l.getId(), c, "ACTIVE", "SEPAY", 200000);

        boolean result = lessonProgressService.markLessonCompleted(l.getId(), c, lessonOfD);
        flush();

        assertThat(result).isFalse();
        assertThat(count("""
                select count(*) from learning_paths where user_id = ?
                and lesson_progress -> 'lessons' ? ?
                """.replace("' ? ?", "' ?? ?"), l.getId(), String.valueOf(lessonOfD))).isZero();
        assertThat(jdbc.queryForObject("select progress_percent from course_registrations where user_id = ? and course_id = ?",
                Integer.class, l.getId(), c)).isZero();
    }

    @Test
    @DisplayName("ITC_LCO_08 Verify completing a lesson of a free course creates the registration automatically")
    void ITC_LCO_08() {
        User l = newLearner();
        long f = insertCourse("IT52 Free " + uniq(), "N5", "PUBLISHED", 0);
        long lesson = insertLesson(f, 1, "Chương 1", "Bài F1");
        insertLesson(f, 2, "Chương 1", "Bài F2");
        assertThat(count("select count(*) from course_registrations where user_id = ? and course_id = ?", l.getId(), f)).isZero();

        boolean result = lessonProgressService.markLessonCompleted(l.getId(), f, lesson);
        flush();

        assertThat(result).isTrue();
        Map<String, Object> reg = jdbc.queryForMap(
                "select status, payment_method from course_registrations where user_id = ? and course_id = ?", l.getId(), f);
        assertThat(reg.get("status")).isEqualTo("ACTIVE");
        assertThat(reg.get("payment_method")).isEqualTo("FREE");
        assertThat(progressItem(l.getId(), f, lesson).get("status")).isEqualTo("COMPLETED");
    }

    @Test
    @DisplayName("ITC_LCO_10 Verify completing a lesson without registration of a paid course is blocked")
    void ITC_LCO_10() throws Exception {
        User l = newLearner();
        long p = insertCourse("IT52 Paid " + uniq(), "N4", "PUBLISHED", 200000);
        long lesson = insertLesson(p, 1, "Chương 1", "Bài P1");

        mockMvc.perform(post("/learning/lessons/{id}/complete", lesson).with(csrf()).with(as(l)))
                .andExpect(redirectedUrl("/courses/" + p))
                .andExpect(flash().attribute("errorMessage",
                        "Bạn chưa đăng ký khóa học này. Vui lòng đăng ký khóa học để ghi nhận tiến độ!"));
        flush();
        assertThat(count("select count(*) from learning_paths where user_id = ?", l.getId())).isZero();
    }

    @Test
    @DisplayName("ITC_LCO_14 Verify a free course registration needs the terms checkbox")
    void ITC_LCO_14() throws Exception {
        User l = newLearner();
        long f = insertCourse("IT52 Free " + uniq(), "N5", "PUBLISHED", 0);

        // An unchecked checkbox sends only Spring's "_termsAccepted" marker, which binds termsAccepted=false.
        mockMvc.perform(post("/learning/courses/{id}/register", f).with(csrf()).with(as(l))
                        .param("courseId", String.valueOf(f))
                        .param("fullName", l.getFullName())
                        .param("email", l.getEmail())
                        .param("paymentMethod", "FREE")
                        .param("_termsAccepted", "on"))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/learning/register-course"))
                .andExpect(model().attributeHasFieldErrorCode("registrationRequest", "termsAccepted", "AssertTrue"))
                .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                        .contains("Bạn cần đồng ý với điều khoản sử dụng khóa học của JEPS."));

        flush();
        assertThat(count("select count(*) from course_registrations where user_id = ? and course_id = ?", l.getId(), f)).isZero();
    }

    @Test
    @DisplayName("ITC_LCO_16 Verify a learner without registration cannot open the lesson list of a paid course")
    void ITC_LCO_16() throws Exception {
        User l = newLearner();
        long p = insertCourse("IT52 Paid " + uniq(), "N4", "PUBLISHED", 200000);
        insertLesson(p, 1, "Chương 1", "Bài P1");

        mockMvc.perform(get("/learning/courses/{id}/lessons", p).with(as(l)))
                .andExpect(redirectedUrl("/courses/" + p));
        flush();
        assertThat(count("select count(*) from learning_paths where user_id = ?", l.getId())).isZero();
        assertThat(count("select count(*) from course_registrations where user_id = ?", l.getId())).isZero();
    }
}
