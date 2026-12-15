package com.jeps.integrationtest;

import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.Lesson;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import com.jeps.modules.user.entity.User;
import org.springframework.test.web.servlet.MvcResult;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/** Report 5.2 - sheet Public (guest pages). */
class PublicIT52Test extends IntegrationTestBase {

    @SuppressWarnings("unchecked")
    private static <T> T attr(MvcResult r, String name) {
        return (T) r.getModelAndView().getModel().get(name);
    }

    private static Set<Long> ids(List<Course> courses) {
        return courses.stream().map(Course::getId).collect(Collectors.toSet());
    }

    @Test
    @DisplayName("ITC_PUB_01 Verify the home page shows featured PUBLISHED courses ordered by enrollment")
    void ITC_PUB_01() throws Exception {
        // The seed has no N1 course, so the N1 featured section holds only the courses of this test.
        long a = insertCourse("IT52 Featured N1 A " + uniq(), "N1", "PUBLISHED", 300000);
        long b = insertCourse("IT52 Featured N1 B " + uniq(), "N1", "PUBLISHED", 300000);
        long c = insertCourse("IT52 Featured N1 C " + uniq(), "N1", "PUBLISHED", 300000);
        long draft = insertCourse("IT52 Draft N1 " + uniq(), "N1", "DRAFT", 300000);
        for (int i = 0; i < 2; i++) {
            insertRegistration(newLearner().getId(), b, "ACTIVE", "SEPAY", 300000);
        }
        for (int i = 0; i < 3; i++) {
            insertRegistration(newLearner().getId(), draft, "ACTIVE", "SEPAY", 300000);
        }

        MvcResult r = mockMvc.perform(get("/").param("featuredLevel", "N1"))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/public/public-home"))
                .andReturn();

        // SRS: up to 6 PUBLISHED courses of the level, enrollment count descending, then course id ascending.
        List<Course> featured = attr(r, "featuredCourses");
        assertThat(featured).extracting(Course::getId).containsExactly(b, a, c);
        assertThat(featured).extracting(Course::getRegisteredLearnerCount).containsExactly(2L, 0L, 0L);
    }

    @Test
    @DisplayName("ITC_PUB_02 Verify the public course list contains only PUBLISHED courses")
    void ITC_PUB_02() throws Exception {
        long published = insertCourse("IT52 Pub " + uniq(), "N3", "PUBLISHED", 100000);
        long draft = insertCourse("IT52 Draft " + uniq(), "N3", "DRAFT", 100000);
        long archived = insertCourse("IT52 Archived " + uniq(), "N3", "ARCHIVED", 100000);

        MvcResult r = mockMvc.perform(get("/courses")).andExpect(status().isOk()).andReturn();

        Set<Long> listed = ids(attr(r, "courses"));
        Set<Long> expected = Set.copyOf(jdbc.queryForList(
                "select course_id from courses where status = 'PUBLISHED'", Long.class));
        assertThat(listed).isEqualTo(expected);
        assertThat(listed).contains(published).doesNotContain(draft, archived);
    }

    @Test
    @DisplayName("ITC_PUB_04 Verify the course search matches a word in the title or description")
    void ITC_PUB_04() throws Exception {
        long withHan = insertCourse("IT52 Luyện HÁN tự " + uniq(), "N3", "PUBLISHED", 100000);
        long without = insertCourse("IT52 Ngữ pháp " + uniq(), "N3", "PUBLISHED", 100000);

        MvcResult r = mockMvc.perform(get("/courses").param("q", "hán")).andExpect(status().isOk()).andReturn();

        List<Map<String, Object>> rows = jdbc.queryForList(
                "select course_id, title, short_description, full_description, level from courses where status = 'PUBLISHED'");
        Set<Long> expected = rows.stream().filter(row -> {
            String shortDesc = (String) row.get("short_description");
            String desc = shortDesc != null && !shortDesc.isBlank() ? shortDesc : (String) row.get("full_description");
            return containsIgnoreCase((String) row.get("title"), "hán") || containsIgnoreCase(desc, "hán")
                    || containsIgnoreCase((String) row.get("level"), "hán");
        }).map(row -> ((Number) row.get("course_id")).longValue()).collect(Collectors.toSet());

        Set<Long> listed = ids(attr(r, "courses"));
        assertThat(listed).isEqualTo(expected).contains(withHan).doesNotContain(without);
    }

    private static boolean containsIgnoreCase(String text, String word) {
        return text != null && text.toLowerCase(Locale.ROOT).contains(word);
    }

    @Test
    @DisplayName("ITC_PUB_08 Verify a guest cannot open the detail page of a DRAFT course")
    void ITC_PUB_08() throws Exception {
        long draft = insertCourse("IT52 Draft detail " + uniq(), "N4", "DRAFT", 100000);

        MvcResult r = mockMvc.perform(get("/courses/{id}", draft))
                .andExpect(status().isNotFound())
                .andReturn();
        assertThat(r.getModelAndView() == null || r.getModelAndView().getModel().get("course") == null).isTrue();
    }

    @Test
    @DisplayName("ITC_PUB_09 Verify the course detail shows chapters and lessons grouped by section")
    void ITC_PUB_09() throws Exception {
        long c = insertCourse("IT52 Chapters " + uniq(), "N4", "PUBLISHED", 100000);
        long l1 = insertLesson(c, 1, "Chương 1", "Bài 1");
        long l2 = insertLesson(c, 2, "Chương 1", "Bài 2");
        long hidden = insertLesson(c, 3, "Chương 1", "Bài ẩn", "INACTIVE", "VOCABULARY", null);
        long l4 = insertLesson(c, 4, "Chương 2", "Bài 4");
        long l5 = insertLesson(c, 5, "Chương 2", "Bài 5");

        MvcResult r = mockMvc.perform(get("/courses/{id}", c)).andExpect(status().isOk()).andReturn();

        Map<String, List<Lesson>> grouped = attr(r, "groupedLessons");
        assertThat(new ArrayList<>(grouped.keySet())).containsExactly("Chương 1", "Chương 2");
        assertThat(grouped.get("Chương 1")).extracting(Lesson::getId).containsExactly(l1, l2);
        assertThat(grouped.get("Chương 2")).extracting(Lesson::getId).containsExactly(l4, l5);
        List<Lesson> lessons = attr(r, "lessons");
        assertThat(lessons).extracting(Lesson::getId).doesNotContain(hidden);
    }

    @Test
    @Tag("known-defect")
    @DisplayName("ITC_PUB_10 Verify an archived course is no longer shown to guests")
    void ITC_PUB_10() throws Exception {
        User manager = newManager();
        String title = "IT52 Archive " + uniq();
        long c = insertCourse(title, "N4", "PUBLISHED", 100000);
        mockMvc.perform(get("/courses/{id}", c)).andExpect(status().isOk());

        mockMvc.perform(post("/manager/courses/{id}/status", c).with(csrf()).with(as(manager)).param("status", "ARCHIVED"))
                .andExpect(status().is3xxRedirection());
        assertThat(jdbc.queryForObject("select status from courses where course_id = ?", String.class, c)).isEqualTo("ARCHIVED");

        // SRS: guests see published courses only, so the detail page of the archived course is not found.
        mockMvc.perform(get("/courses/{id}", c)).andExpect(status().isNotFound());
    }
}
