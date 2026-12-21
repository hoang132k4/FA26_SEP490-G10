package com.jeps.unittest;

import com.jeps.modules.course.service.CoursePriceCalculator;
import com.jeps.modules.manager.courses.controller.ManagerCourseController;
import com.jeps.modules.manager.courses.dto.CourseOption;
import com.jeps.modules.manager.courses.service.CourseImageStorageService;
import com.jeps.modules.manager.courses.service.CourseService;
import com.jeps.unittest.support.Mvc;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.web.multipart.MultipartFile;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasEntry;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/** Report 5.1 – sheet ManagerCourseController. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ManagerCourseControllerTest {

    private static final String LIST = "pages/manager/course/manager-courses";
    private static final String CHECK = "Vui lòng kiểm tra các trường được đánh dấu.";

    @Mock CourseService courseService;
    @Mock CourseImageStorageService images;
    MockMvc mvc;

    @BeforeEach
    void setUp() throws Exception {
        mvc = Mvc.of(new ManagerCourseController(courseService, images, new CoursePriceCalculator()));
        when(images.hasFile(any())).thenAnswer(i -> {
            MultipartFile f = i.getArgument(0);
            return f != null && !f.isEmpty();
        });
        when(images.store(any())).thenReturn("/uploads/courses/abc.png");
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("course_id", 1L);
        details.put("title", "N5 Course");
        details.put("code", "JEPS-N5-0001");
        details.put("level", "N5");
        details.put("status", "DRAFT");
        details.put("price", 500000.0);
        details.put("thumbnail_url", "https://example.com/img.png");
        when(courseService.findCourseDetails(1L)).thenReturn(Optional.of(details));
        when(courseService.findCourseDetails(999999L)).thenReturn(Optional.empty());
    }

    private static CourseOption option(long id) {
        return new CourseOption(id, "Course " + id, "JEPS-N5-000" + id, "N5", "DRAFT", 3, "d", "d", null, 500000.0, null,
                90, "VOCABULARY", false);
    }

    private static String rep(char c, int n) {
        return String.valueOf(c).repeat(n);
    }

    /** Base create/update form; extra key/value pairs override or add fields. */
    private static MockHttpServletRequestBuilder base(MockHttpServletRequestBuilder b, String... overrides) {
        Map<String, String> f = new LinkedHashMap<>();
        f.put("name", "N5 Course");
        f.put("code", "N5_ONLINE");
        f.put("level", "N5");
        f.put("price", "500000");
        f.put("shortDescription", "Desc");
        f.put("objectives", "Obj");
        f.put("imageMode", "url");
        for (int i = 0; i < overrides.length; i += 2) {
            if (overrides[i + 1] == null) f.remove(overrides[i]);
            else f.put(overrides[i], overrides[i + 1]);
        }
        b.contentType(MediaType.APPLICATION_FORM_URLENCODED);
        f.forEach(b::param);
        return b;
    }

    private ResultActions create(String... overrides) throws Exception {
        return mvc.perform(base(post("/manager/courses"), overrides));
    }

    private ResultActions update(long id, String... overrides) throws Exception {
        return mvc.perform(base(post("/manager/courses/" + id), overrides));
    }

    private void createdOk(ResultActions r) throws Exception {
        r.andExpect(redirectedUrl("/manager/courses")).andExpect(flash().attribute("courseSuccess", "Đã thêm khóa học."));
    }

    private void createRejected(ResultActions r, String field, String message) throws Exception {
        r.andExpect(status().isOk()).andExpect(view().name(LIST))
                .andExpect(model().attribute("courseErrors", hasEntry(field, message)))
                .andExpect(model().attribute("courseError", CHECK));
        verify(courseService, never()).createCourse(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), isNull(), isNull());
    }

    private void updateRejected(ResultActions r, String field, String message) throws Exception {
        r.andExpect(view().name(LIST))
                .andExpect(model().attribute("courseErrors", hasEntry(field, message)))
                .andExpect(model().attribute("courseForm", hasEntry("id", (Object) "1")));
        verify(courseService, never()).updateCourse(anyLong(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), isNull(), isNull(), eq(false));
    }

    // ---------- list / forms ----------

    @Test
    @DisplayName("UTC_MCC_001 list 5 courses")
    void UTC_MCC_001() throws Exception {
        when(courseService.findCourses()).thenReturn(List.of(option(1), option(2), option(3), option(4), option(5)));
        mvc.perform(get("/manager/courses")).andExpect(view().name(LIST)).andExpect(model().attribute("courseCount", 5));
    }

    @Test
    @DisplayName("UTC_MCC_002 database down")
    void UTC_MCC_002() throws Exception {
        when(courseService.findCourses()).thenThrow(new DataAccessResourceFailureException("down"));
        mvc.perform(get("/manager/courses")).andExpect(view().name(LIST))
                .andExpect(model().attribute("courses", empty()))
                .andExpect(model().attribute("courseError",
                        "Không kết nối được Supabase. Kiểm tra file .env và thông tin Session Pooler rồi tải lại."));
    }

    @Test
    @DisplayName("UTC_MCC_003 new course form")
    void UTC_MCC_003() throws Exception {
        mvc.perform(get("/manager/courses/new")).andExpect(view().name(LIST))
                .andExpect(model().attribute("courseForm", allOf(hasEntry("level", (Object) "N5"), hasEntry("price", (Object) "0"),
                        hasEntry("imageMode", (Object) "file"))));
    }

    @Test
    @DisplayName("UTC_MCC_004 edit form")
    void UTC_MCC_004() throws Exception {
        mvc.perform(get("/manager/courses/1/edit")).andExpect(view().name(LIST))
                .andExpect(model().attribute("courseForm", allOf(hasEntry("id", (Object) 1L), hasEntry("imageMode", (Object) "url"))));
    }

    @Test
    @DisplayName("UTC_MCC_005 edit missing")
    void UTC_MCC_005() throws Exception {
        mvc.perform(get("/manager/courses/999999/edit")).andExpect(redirectedUrl("/manager/courses"))
                .andExpect(flash().attribute("courseError", "Không tìm thấy khóa học cần sửa."));
    }

    @Test
    @DisplayName("UTC_MCC_006 view draft course")
    void UTC_MCC_006() throws Exception {
        mvc.perform(get("/manager/courses/1/view")).andExpect(view().name("pages/manager/course/course-detail"))
                .andExpect(model().attribute("courseId", 1L)).andExpect(model().attribute("courseNextStatus", "PUBLISHED"));
    }

    @Test
    @DisplayName("UTC_MCC_007 view missing")
    void UTC_MCC_007() throws Exception {
        mvc.perform(get("/manager/courses/999999/view")).andExpect(redirectedUrl("/manager/courses"))
                .andExpect(flash().attribute("courseError", "Không tìm thấy khóa học."));
    }

    // ---------- create ----------

    @Test
    @DisplayName("UTC_MCC_008 create")
    void UTC_MCC_008() throws Exception {
        createdOk(create());
        verify(courseService, times(1)).createCourse(eq("N5 Course"), eq("N5"), eq(500000.0), isNull(), eq("Desc"), isNull(),
                isNull(), eq("Obj"), isNull(), isNull(), isNull(), isNull());
    }

    @Test
    @DisplayName("UTC_MCC_009 blank name")
    void UTC_MCC_009() throws Exception {
        createRejected(create("name", "   "), "name", "Vui lòng nhập tên khóa học.");
    }

    private MockMultipartHttpServletRequestBuilder multipartForm(MockMultipartFile file) {
        MockMultipartHttpServletRequestBuilder b = multipart("/manager/courses").file(file);
        b.param("name", "N5 Course").param("level", "N5").param("price", "500000").param("shortDescription", "Desc")
                .param("objectives", "Obj").param("imageMode", "file");
        return b;
    }

    // ---------- update ----------

    @Test
    @DisplayName("UTC_MCC_010 update")
    void UTC_MCC_010() throws Exception {
        update(1, "name", "Updated Course", "price", "600000").andExpect(redirectedUrl("/manager/courses"))
                .andExpect(flash().attribute("courseSuccess", "Đã cập nhật khóa học."));
        verify(courseService, times(1)).updateCourse(eq(1L), eq("Updated Course"), eq("N5"), eq(600000.0), any(), any(), any(),
                any(), any(), any(), any(), isNull(), isNull(), eq(false));
    }

    @Test
    @DisplayName("UTC_MCC_011 update missing course")
    void UTC_MCC_011() throws Exception {
        doThrow(new IllegalArgumentException("Không tìm thấy khóa học cần sửa.")).when(courseService)
                .updateCourse(eq(999999L), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), isNull(), isNull(), eq(false));
        update(999999).andExpect(view().name(LIST))
                .andExpect(model().attribute("courseErrors", hasEntry("imageFile", "Không tìm thấy khóa học cần sửa.")));
    }

    // ---------- status ----------

    private ResultActions transition(long id, String status) throws Exception {
        MockHttpServletRequestBuilder b = post("/manager/courses/" + id + "/status");
        if (status != null) b.param("status", status);
        return mvc.perform(b);
    }

    @Test @DisplayName("UTC_MCC_012 publish") void UTC_MCC_012() throws Exception {
        transition(1, "PUBLISHED").andExpect(redirectedUrl("/manager/courses/1/view"))
                .andExpect(flash().attribute("courseSuccess", "Đã chuyển trạng thái khóa học."));
        verify(courseService).transitionCourseStatus(1L, "PUBLISHED");
    }

    @Test
    @DisplayName("UTC_MCC_013 invalid status")
    void UTC_MCC_013() throws Exception {
        doThrow(new IllegalArgumentException("Vui lòng chọn trạng thái khóa học hợp lệ.")).when(courseService)
                .transitionCourseStatus(1L, "INVALID_STATUS");
        transition(1, "INVALID_STATUS").andExpect(redirectedUrl("/manager/courses/1/view"))
                .andExpect(flash().attribute("courseError", "Vui lòng chọn trạng thái khóa học hợp lệ."));
    }


    @Test
    @SuppressWarnings("unchecked")
    void courseListShowsNewestFirst() throws Exception {
        when(courseService.findCourses()).thenReturn(List.of(option(2), option(5), option(1)));
        var courses = (List<java.util.Map<String, Object>>) mvc.perform(get("/manager/courses")).andReturn().getModelAndView().getModel().get("courses");
        org.assertj.core.api.Assertions.assertThat(courses.stream().map(c -> c.get("id")).toList()).isEqualTo(List.of(5L, 2L, 1L));
    }
}
