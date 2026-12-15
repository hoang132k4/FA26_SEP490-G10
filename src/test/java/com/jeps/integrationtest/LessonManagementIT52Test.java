package com.jeps.integrationtest;

import com.jeps.modules.manager.courses.dto.CourseOption;
import com.jeps.modules.user.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Report 5.2 - sheet LessonManagement (manager side). */
class LessonManagementIT52Test extends IntegrationTestBase {

    private User manager;

    @BeforeEach
    void loginManager() {
        manager = newManager();
    }

    /** DRAFT course with {@code chapters} lesson chapters (2 lessons each) and the PUBLISHED Final lesson at the end. */
    private long courseWithChapters(int chapters) {
        long c = insertCourse("IT52 Lessons " + uniq(), "N5", "DRAFT", 100000);
        int order = 1;
        for (int ch = 1; ch <= chapters; ch++) {
            insertLesson(c, order++, "Chương " + ch, "Bài " + ch + ".1");
            insertLesson(c, order++, "Chương " + ch, "Bài " + ch + ".2");
        }
        long fin = insertExam(c, "FINAL", "N5", "PUBLISHED", 60, 30, 2);
        insertLesson(c, 100, "Kiểm tra cuối kỳ", "Bài thi cuối kỳ", "ACTIVE", "EXAM", fin);
        return c;
    }

    private MockHttpServletRequestBuilder vocabularyLesson(long courseId, String title, String[][] words) {
        MockHttpServletRequestBuilder req = post("/manager/lessons").with(csrf()).with(as(manager))
                .param("courseId", String.valueOf(courseId))
                .param("skillType", "VOCABULARY")
                .param("sectionName", "Chương 1")
                .param("title", title)
                .param("durationMinutes", "20");
        for (String[] w : words) {
            req.param("word", w[0]).param("wordReading", w[1]).param("partOfSpeech", "Động từ")
                    .param("wordMeaning", w[2]).param("wordExample", w[3]).param("wordExampleVi", w[4]);
        }
        return req;
    }

    @Test
    @DisplayName("ITC_MLS_01 Verify the lesson workspace opens the first course that has lessons when no course is chosen")
    void ITC_MLS_01() throws Exception {
        MvcResult r = mockMvc.perform(get("/manager/lessons").with(as(manager))).andExpect(status().isOk()).andReturn();
        Map<String, Object> m = r.getModelAndView().getModel();
        @SuppressWarnings("unchecked")
        List<CourseOption> courses = (List<CourseOption>) m.get("courses");
        // The course list is ordered by JLPT level descending (N5 first), then course id ascending.
        assertThat(courses).extracting(CourseOption::id).containsExactlyElementsOf(
                jdbc.queryForList("select course_id from courses order by level desc, course_id", Long.class));
        long expected = jdbc.queryForObject("""
                select c.course_id from courses c
                where exists (select 1 from lessons l where l.course_id = c.course_id)
                order by c.level desc, c.course_id limit 1
                """, Long.class);

        CourseOption selected = (CourseOption) m.get("selectedCourse");
        assertThat(selected.id()).isEqualTo(expected);
        assertThat(m.get("selectedCourseId")).isEqualTo(expected);
        assertThat((List<?>) m.get("lessons")).isNotEmpty();
    }

    @Test
    @DisplayName("ITC_MLS_02 Verify the lesson detail modal shows the saved content")
    void ITC_MLS_02() throws Exception {
        long c = courseWithChapters(1);
        String[][] words = {
                {"会う", "あう", "gặp", "友だちに会う。", "Gặp bạn."},
                {"青い", "あおい", "màu xanh", "空が青い。", "Trời xanh."},
                {"赤い", "あかい", "màu đỏ", "花が赤い。", "Hoa màu đỏ."}};
        String title = "IT52 Từ vựng " + uniq();
        mockMvc.perform(vocabularyLesson(c, title, words)).andExpect(flash().attributeExists("lessonSuccess"));
        long lessonId = jdbc.queryForObject("select lesson_id from lessons where course_id = ? and title = ?", Long.class, c, title);

        String html = mockMvc.perform(get("/manager/lessons/{id}/detail-modal", lessonId).with(as(manager)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        for (String[] w : words) {
            assertThat(html).contains(w[0], w[1], w[2], w[3]);
        }
    }

    @Test
    @DisplayName("ITC_MLS_04 Verify the Final exam lesson cannot be deleted")
    void ITC_MLS_04() throws Exception {
        long c = courseWithChapters(2);
        long finalLesson = jdbc.queryForObject("select lesson_id from lessons where course_id = ? and lesson_type = 'EXAM'",
                Long.class, c);

        mockMvc.perform(post("/manager/lessons/{id}/delete", finalLesson).with(csrf()).with(as(manager))
                        .param("courseId", String.valueOf(c)))
                .andExpect(flash().attribute("lessonError",
                        "Không thể xóa bài thi cuối kỳ: mỗi khóa học luôn có một bài thi cuối kỳ."));
        assertThat(count("select count(*) from lessons where lesson_id = ?", finalLesson)).isEqualTo(1);
    }

    @Test
    @DisplayName("ITC_MLS_08 Verify the Midterm needs at least 2 lesson chapters")
    void ITC_MLS_08() throws Exception {
        long c = courseWithChapters(1);
        long examsBefore = count("select count(*) from exams where course_id = ?", c);

        mockMvc.perform(post("/manager/lessons/midterm").with(csrf()).with(as(manager)).param("courseId", String.valueOf(c)))
                .andExpect(flash().attribute("lessonError", "Cần có ít nhất 2 chương bài học trước khi thêm bài thi giữa kỳ."));
        assertThat(count("select count(*) from exams where course_id = ?", c)).isEqualTo(examsBefore);
    }

    @Test
    @DisplayName("ITC_MLS_13 Verify a vocabulary row without reading is rejected")
    void ITC_MLS_13() throws Exception {
        long c = courseWithChapters(1);
        long lessonsBefore = count("select count(*) from lessons where course_id = ?", c);

        mockMvc.perform(vocabularyLesson(c, "IT52 Thiếu cách đọc", new String[][] {{"会う", "", "gặp", "", ""}}))
                .andExpect(flash().attribute("lessonError", "Vui lòng nhập cách đọc cho từ: “会う”."));
        assertThat(count("select count(*) from lessons where course_id = ?", c)).isEqualTo(lessonsBefore);
    }

    @Test
    @DisplayName("ITC_MLS_20 Verify a lesson without a title is rejected")
    void ITC_MLS_20() throws Exception {
        long c = courseWithChapters(1);
        long lessonsBefore = count("select count(*) from lessons where course_id = ?", c);

        MvcResult r = mockMvc.perform(vocabularyLesson(c, "", new String[][] {{"会う", "あう", "gặp", "", ""}}))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("lessonError", "Vui lòng nhập tên bài học."))
                .andExpect(flash().attributeExists("retainedForm"))
                .andReturn();

        assertThat(r.getResponse().getRedirectedUrl()).contains("modal=new").contains("courseId=" + c);
        @SuppressWarnings("unchecked")
        Map<String, Object> retained = (Map<String, Object>) r.getFlashMap().get("retainedForm");
        assertThat(retained.toString()).contains("会う");
        assertThat(count("select count(*) from lessons where course_id = ?", c)).isEqualTo(lessonsBefore);
    }

    @Test
    @DisplayName("ITC_MLS_21 Verify a lesson that learners have studied cannot be deleted, from the lesson board or by a direct request")
    void ITC_MLS_21() throws Exception {
        long courseId = jdbc.queryForObject("select course_id from courses where title = 'Trọn bộ kiến thức N5'", Long.class);
        long lessonId = jdbc.queryForObject("select lesson_id from lessons where course_id = ? and title = 'Từ vựng 1: 会う ～ 暑い'",
                Long.class, courseId);
        assertThat(count("select count(*) from learning_paths where course_id = ? and lesson_progress -> 'lessons' ?? ?",
                courseId, String.valueOf(lessonId))).isPositive();
        List<Map<String, Object>> orderBefore = jdbc.queryForList(
                "select lesson_id, order_index from lessons where course_id = ? order by lesson_id", courseId);

        // Step 1: the lesson board marks the lesson as studied, so its trash icon only shows the alert.
        MvcResult board = mockMvc.perform(get("/manager/lessons").param("courseId", String.valueOf(courseId)).with(as(manager)))
                .andExpect(status().isOk()).andReturn();
        @SuppressWarnings("unchecked")
        Set<Long> studied = (Set<Long>) board.getModelAndView().getModel().get("studiedLessonIds");
        assertThat(studied).contains(lessonId);

        // Step 2: the request the button would send.
        mockMvc.perform(post("/manager/lessons/{id}/delete", lessonId).with(csrf()).with(as(manager))
                        .param("courseId", String.valueOf(courseId)))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("lessonError", "Bài học này đã có học viên học, không thể xóa!"));

        // Step 3
        assertThat(count("select count(*) from lessons where lesson_id = ?", lessonId)).isEqualTo(1);
        assertThat(jdbc.queryForList("select lesson_id, order_index from lessons where course_id = ? order by lesson_id", courseId))
                .isEqualTo(orderBefore);
    }

    @Test
    @DisplayName("ITC_MLS_22 Verify moving a chapter up changes the lesson order")
    void ITC_MLS_22() throws Exception {
        long c = courseWithChapters(3);

        mockMvc.perform(post("/manager/lessons/sections/move").with(csrf()).with(as(manager))
                        .param("courseId", String.valueOf(c)).param("sectionName", "Chương 2").param("direction", "up"))
                .andExpect(flash().attribute("lessonSuccess", "Đã di chuyển chương."));

        List<String> sections = jdbc.queryForList(
                "select section_name from lessons where course_id = ? order by order_index, lesson_id", String.class, c);
        assertThat(sections).containsExactly("Chương 2", "Chương 2", "Chương 1", "Chương 1", "Chương 3", "Chương 3",
                "Kiểm tra cuối kỳ");
    }

    @Test
    @DisplayName("ITC_MLS_25 Verify adding a Midterm creates a draft Midterm exam")
    void ITC_MLS_25() throws Exception {
        long c = courseWithChapters(3);

        mockMvc.perform(post("/manager/lessons/midterm").with(csrf()).with(as(manager))
                        .param("courseId", String.valueOf(c)).param("afterChapter", "Chương 1"))
                .andExpect(flash().attribute("lessonSuccess",
                        "Đã thêm bài thi giữa kỳ. Hãy gắn câu hỏi cho đề giữa kỳ rồi xuất bản đề."));

        Map<String, Object> exam = jdbc.queryForMap(
                "select exam_id, status from exams where course_id = ? and exam_type = 'MIDTERM'", c);
        assertThat(exam.get("status")).isEqualTo("DRAFT");
        assertThat(count("select count(*) from lessons where course_id = ? and exam_id = ? and section_name = 'Kiểm tra giữa kỳ'",
                c, exam.get("exam_id"))).isEqualTo(1);
        List<String> sections = jdbc.queryForList(
                "select distinct on (order_index) section_name from lessons where course_id = ? order by order_index", String.class, c);
        assertThat(sections.indexOf("Kiểm tra giữa kỳ")).isEqualTo(sections.lastIndexOf("Chương 1") + 1);
    }
}
