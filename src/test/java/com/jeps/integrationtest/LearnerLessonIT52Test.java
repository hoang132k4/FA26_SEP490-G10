package com.jeps.integrationtest;

import com.jeps.modules.aisupplementary.service.LessonProgressService;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.user.entity.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/** Report 5.2 - sheet LearnerLesson. */
class LearnerLessonIT52Test extends IntegrationTestBase {

    @Autowired
    private LessonProgressService lessonProgressService;

    @Test
    @DisplayName("ITC_LLS_01 Verify a registered learner can open a lesson of the course")
    void ITC_LLS_01() throws Exception {
        User l = newLearner();
        long c = insertCourse("IT52 N5 " + uniq(), "N5", "PUBLISHED", 200000);
        long l1 = insertLesson(c, 1, "Chương 1", "Bài 1");
        long l2 = insertLesson(c, 2, "Chương 1", "Bài 2");
        long l3 = insertLesson(c, 3, "Chương 2", "Bài 3");
        insertRegistration(l.getId(), c, "ACTIVE", "SEPAY", 200000);

        MvcResult r = mockMvc.perform(get("/learning/courses/{c}/lessons/{l}", c, l2).with(as(l)))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/learning/lesson-study"))
                .andReturn();

        Map<String, Object> m = r.getModelAndView().getModel();
        assertThat(((Lesson) m.get("lesson")).getId()).isEqualTo(l2);
        assertThat(((Lesson) m.get("lesson")).getContent()).contains("Nội dung Bài 2");
        @SuppressWarnings("unchecked")
        Map<String, List<Lesson>> grouped = (Map<String, List<Lesson>>) m.get("groupedLessons");
        assertThat(grouped).containsOnlyKeys("Chương 1", "Chương 2");
        assertThat(((Lesson) m.get("prevLesson")).getId()).isEqualTo(l1);
        assertThat(((Lesson) m.get("nextLesson")).getId()).isEqualTo(l3);
    }

    @Test
    @DisplayName("ITC_LLS_02 Verify a learner without registration of a paid course is redirected")
    void ITC_LLS_02() throws Exception {
        User l = newLearner();
        long c = insertCourse("IT52 Paid " + uniq(), "N5", "PUBLISHED", 200000);
        long l1 = insertLesson(c, 1, "Chương 1", "Bài 1");

        mockMvc.perform(get("/learning/courses/{c}/lessons/{l}", c, l1).with(as(l)))
                .andExpect(redirectedUrl("/courses/" + c))
                .andExpect(flash().attribute("errorMessage",
                        "Bạn chưa đăng ký khóa học này. Vui lòng đăng ký khóa học để truy cập bài học!"));
    }

    /** Course: chapter 1 (2 lessons), chapter 2 (1 lesson), then the Midterm lesson. Returns {course, midtermLesson, examId, l1, l2, l3}. */
    private long[] courseWithMidterm(User learner) {
        long c = insertCourse("IT52 Midterm " + uniq(), "N5", "PUBLISHED", 200000);
        long l1 = insertLesson(c, 1, "Chương 1", "Bài 1");
        long l2 = insertLesson(c, 2, "Chương 1", "Bài 2");
        long l3 = insertLesson(c, 3, "Chương 2", "Bài 3");
        long exam = insertExam(c, "MIDTERM", "N5", "PUBLISHED", 60, 30, 3);
        long mid = insertLesson(c, 4, "Kiểm tra giữa kỳ", "Bài thi giữa kỳ", "ACTIVE", "EXAM", exam);
        insertRegistration(learner.getId(), c, "ACTIVE", "SEPAY", 200000);
        return new long[] {c, mid, exam, l1, l2, l3};
    }

    @Test
    @DisplayName("ITC_LLS_07 Verify the Midterm lesson is locked until the lessons before it are completed")
    void ITC_LLS_07() throws Exception {
        User l = newLearner();
        long[] d = courseWithMidterm(l);
        assertThat(lessonProgressService.markLessonCompleted(l.getId(), d[0], d[3])).isTrue();
        flush();
        String learningRoom = "/learning/courses/" + d[0] + "/lessons/" + d[4];

        mockMvc.perform(get("/learning/courses/{c}/lessons/{l}", d[0], d[1]).with(as(l))
                        .header("Referer", "http://localhost:8081" + learningRoom))
                .andExpect(redirectedUrl(learningRoom))
                .andExpect(flash().attribute("errorMessage",
                        "Cần hoàn thành 2 bài học trước đó để mở khóa bài thi này (1/3 bài)."));
        flush();
        assertThat(count("select count(*) from attempts where user_id = ? and exam_id = ?", l.getId(), d[2])).isZero();
    }

    @Test
    @DisplayName("ITC_LLS_08 Verify the Midterm opens after all prior lessons are completed")
    void ITC_LLS_08() throws Exception {
        User l = newLearner();
        long[] d = courseWithMidterm(l);
        for (int i = 3; i <= 5; i++) {
            assertThat(lessonProgressService.markLessonCompleted(l.getId(), d[0], d[i])).isTrue();
        }
        flush();

        mockMvc.perform(get("/learning/courses/{c}/lessons/{l}", d[0], d[1]).with(as(l)))
                .andExpect(redirectedUrl("/exams/" + d[2] + "/start"));
        mockMvc.perform(get("/exams/{id}/start", d[2]).with(as(l)))
                .andExpect(status().isOk());
    }
}
