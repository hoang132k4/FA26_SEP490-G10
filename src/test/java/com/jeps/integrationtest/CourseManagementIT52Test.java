package com.jeps.integrationtest;

import com.jeps.modules.user.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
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

/** Report 5.2 - sheet CourseManagement (manager side). */
class CourseManagementIT52Test extends IntegrationTestBase {

    private User manager;

    @BeforeEach
    void loginManager() {
        manager = newManager();
    }

    private MockHttpServletRequestBuilder createCourseRequest(String title, String level) {
        return post("/manager/courses").with(csrf()).with(as(manager))
                .param("name", title)
                .param("level", level)
                .param("price", "300000")
                .param("shortDescription", "Mô tả ngắn " + title)
                .param("description", "Mô tả " + title)
                .param("objectives", "Mục tiêu " + title)
                .param("imageMode", "url")
                .param("thumbnailUrl", "https://example.com/it52.png");
    }

    @Test
    @DisplayName("ITC_MCO_01 Verify the course detail page offers the next status from the current status")
    void ITC_MCO_01() throws Exception {
        Map<String, String[]> expected = Map.of(
                "DRAFT", new String[] {"PUBLISHED", "Published"},
                "PUBLISHED", new String[] {"ARCHIVED", "Archived"},
                "ARCHIVED", new String[] {"DRAFT", "Unpublished"});
        for (Map.Entry<String, String[]> e : expected.entrySet()) {
            long c = insertCourse("IT52 MCO " + e.getKey() + " " + uniq(), "N4", e.getKey(), 100000);
            mockMvc.perform(get("/manager/courses/{id}/view", c).with(as(manager)))
                    .andExpect(status().isOk())
                    .andExpect(view().name("pages/manager/course/course-detail"))
                    .andExpect(model().attribute("courseNextStatus", e.getValue()[0]))
                    .andExpect(model().attribute("courseNextStatusLabel", e.getValue()[1]));
        }
    }

    @Test
    @DisplayName("ITC_MCO_02 Verify the course detail page of a missing course shows an error")
    void ITC_MCO_02() throws Exception {
        assertThat(count("select count(*) from courses where course_id = 999999")).isZero();
        mockMvc.perform(get("/manager/courses/999999/view").with(as(manager)))
                .andExpect(redirectedUrl("/manager/courses"))
                .andExpect(flash().attribute("courseError", "Không tìm thấy khóa học."));
    }

    @Test
    @DisplayName("ITC_MCO_03 Verify the course code is generated and unique")
    void ITC_MCO_03() throws Exception {
        String base = "IT52 Mã khóa " + uniq();
        mockMvc.perform(createCourseRequest(base + " A", "N4"))
                .andExpect(redirectedUrl("/manager/courses"))
                .andExpect(flash().attribute("courseSuccess", "Đã thêm khóa học."));
        mockMvc.perform(createCourseRequest(base + " B", "N4"))
                .andExpect(redirectedUrl("/manager/courses"));

        List<Map<String, Object>> rows = jdbc.queryForList(
                "select course_id, code from courses where title like ? order by course_id", base + "%");
        assertThat(rows).hasSize(2);
        String codeA = (String) rows.get(0).get("code");
        String codeB = (String) rows.get(1).get("code");
        assertThat(codeA).isNotEqualTo(codeB);
        assertThat(codeA).isEqualTo(String.format("JEPS-N4-%04d", ((Number) rows.get(0).get("course_id")).longValue()));
        assertThat(codeB).isEqualTo(String.format("JEPS-N4-%04d", ((Number) rows.get(1).get("course_id")).longValue()));
    }

    @Test
    @DisplayName("ITC_MCO_04 Verify a course status change to an invalid value is refused")
    void ITC_MCO_04() throws Exception {
        long c = insertCourse("IT52 Status " + uniq(), "N4", "DRAFT", 100000);

        mockMvc.perform(post("/manager/courses/{id}/status", c).with(csrf()).with(as(manager)).param("status", "DELETED"))
                .andExpect(redirectedUrl("/manager/courses/" + c + "/view"))
                .andExpect(flash().attribute("courseError", "Vui lòng chọn trạng thái khóa học hợp lệ."));
        assertThat(jdbc.queryForObject("select status from courses where course_id = ?", String.class, c)).isEqualTo("DRAFT");
    }

    @Test
    @DisplayName("ITC_MCO_07 Verify publishing is blocked when the Midterm exam is not published")
    void ITC_MCO_07() throws Exception {
        long c = insertCourse("IT52 Publish " + uniq(), "N4", "DRAFT", 100000);
        insertLesson(c, 1, "Chương 1", "Bài 1");
        insertLesson(c, 2, "Chương 2", "Bài 2");
        insertLesson(c, 3, "Chương 3", "Bài 3");
        long fin = insertExam(c, "FINAL", "N4", "PUBLISHED", 60, 30, 2);
        insertLesson(c, 10, "Kiểm tra cuối kỳ", "Bài thi cuối kỳ", "ACTIVE", "EXAM", fin);
        // The manager adds the Midterm on the lesson board; its exam starts as DRAFT.
        mockMvc.perform(post("/manager/lessons/midterm").with(csrf()).with(as(manager))
                        .param("courseId", String.valueOf(c)).param("afterChapter", "Chương 1"))
                .andExpect(flash().attributeExists("lessonSuccess"));
        String midTitle = jdbc.queryForObject(
                "select exam_title from exams where course_id = ? and exam_type = 'MIDTERM'", String.class, c);

        mockMvc.perform(post("/manager/courses/{id}/status", c).with(csrf()).with(as(manager)).param("status", "PUBLISHED"))
                .andExpect(redirectedUrl("/manager/courses/" + c + "/view"))
                .andExpect(flash().attribute("courseError", "Không thể xuất bản khóa học: Bài thi giữa kỳ: đề “" + midTitle
                        + "” chưa xuất bản (gắn đủ câu hỏi rồi chuyển đề sang PUBLISHED)."));
        assertThat(jdbc.queryForObject("select status from courses where course_id = ?", String.class, c)).isEqualTo("DRAFT");
    }

    @Test
    @DisplayName("ITC_MCO_09 Verify course creation rejects empty required fields")
    void ITC_MCO_09() throws Exception {
        long courses = count("select count(*) from courses");
        long exams = count("select count(*) from exams");

        MvcResult r = mockMvc.perform(post("/manager/courses").with(csrf()).with(as(manager))
                        .param("name", "").param("level", "N4").param("price", "")
                        .param("shortDescription", "").param("objectives", "")
                        .param("imageMode", "url").param("thumbnailUrl", "https://example.com/it52.png"))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/manager/course/manager-courses"))
                .andExpect(model().attribute("courseError", "Vui lòng kiểm tra các trường được đánh dấu."))
                .andReturn();

        @SuppressWarnings("unchecked")
        Map<String, String> errors = (Map<String, String>) r.getModelAndView().getModel().get("courseErrors");
        assertThat(errors).containsEntry("name", "Vui lòng nhập tên khóa học.")
                .containsEntry("price", "Vui lòng nhập giá khóa học.")
                .containsEntry("shortDescription", "Vui lòng nhập mô tả ngắn.")
                .containsEntry("objectives", "Vui lòng nhập mục tiêu khóa học.");
        assertThat(count("select count(*) from courses")).isEqualTo(courses);
        assertThat(count("select count(*) from exams")).isEqualTo(exams);
    }
}
