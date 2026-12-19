package com.jeps.unittest;

import com.jeps.common.constants.LessonStatusEnum;
import com.jeps.common.constants.SkillTypeEnum;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.flashcard.entity.Flashcard;
import com.jeps.modules.flashcard.repository.FlashcardRepository;
import com.jeps.modules.manager.courses.dto.CourseOption;
import com.jeps.modules.manager.courses.service.CourseService;
import com.jeps.modules.manager.flashcards.dto.ManagerFlashcardSetForm;
import com.jeps.modules.manager.flashcards.service.ManagerFlashcardService;
import com.jeps.modules.manager.lessons.controller.ManagerLessonController;
import com.jeps.modules.manager.lessons.dto.LessonDtos.ChapterGroup;
import com.jeps.modules.manager.lessons.dto.LessonDtos.LessonRow;
import com.jeps.modules.manager.lessons.dto.LessonDtos.LessonStudyView;
import com.jeps.modules.manager.lessons.dto.LessonDtos.SkillColumn;
import com.jeps.modules.manager.lessons.service.LessonAudioStorageService;
import com.jeps.modules.manager.lessons.service.LessonDetailService;
import com.jeps.modules.manager.lessons.service.LessonService;
import com.jeps.modules.manager.lessons.service.LessonService.ChapterMoveResult;
import com.jeps.modules.quiz.dto.ManagerQuizForm;
import com.jeps.modules.quiz.entity.Quiz;
import com.jeps.modules.quiz.repository.QuizRepository;
import com.jeps.modules.quiz.service.ManagerQuizService;
import com.jeps.modules.quiz.service.QuizService;
import com.jeps.unittest.support.Fx;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/** Report 5.1 – sheet ManagerLessonController. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ManagerLessonControllerTest {

    private static final String VIEW = "pages/manager/lesson/manager-lessons";
    private static final String FRAGMENT = "pages/manager/lesson/manager-lessons :: lessonDetailContainer";
    private static final String WS = "/manager/lessons?courseId=1";
    private static final String WS_VOCAB = "/manager/lessons?courseId=1&skill=VOCABULARY";

    @Mock LessonService lessonService;
    @Mock CourseService courseService;
    @Mock LessonDetailService detailService;
    @Mock LessonAudioStorageService audioService;
    @Mock FlashcardRepository flashcards;
    @Mock QuizRepository quizzes;
    @Mock QuizService quizService;
    @Mock ManagerFlashcardService managerFlashcardService;
    @Mock ManagerQuizService managerQuizService;
    MockMvc mvc;
    final List<LessonRow> rows = new ArrayList<>();

    @BeforeEach
    void setUp() {
        mvc = Mvc.of(new ManagerLessonController(lessonService, courseService, detailService, audioService, flashcards, quizzes,
                quizService, managerFlashcardService, managerQuizService));
        when(courseService.findCourses()).thenReturn(List.of(course(1, 5)));
        when(courseService.findCourse(anyLong())).thenReturn(Optional.empty());
        when(courseService.findCourse(1L)).thenReturn(Optional.of(course(1, 5)));
        when(lessonService.findLessons(anyLong())).thenReturn(List.of());
        when(lessonService.findLessons(1L)).thenAnswer(i -> List.copyOf(rows));
        when(lessonService.findLesson(anyLong())).thenAnswer(i -> rows.stream().filter(r -> r.id() == i.<Long>getArgument(0)).findFirst());
        when(lessonService.create(anyLong(), any())).thenReturn(100L);
        when(lessonService.changeStatus(anyLong(), any(), eq(false))).thenAnswer(i -> i.getArgument(1));
        when(lessonService.moveSection(anyLong(), anyString(), anyInt())).thenReturn(new ChapterMoveResult(true, false));
        when(detailService.buildLessonStudyView(any(LessonRow.class))).thenReturn(mock(LessonStudyView.class));
        when(detailService.buildForm(any(), any(), any(), any())).thenReturn(new java.util.LinkedHashMap<>());
    }

    private static CourseOption course(long id, int lessons) {
        return new CourseOption(id, "N5 Course", "JEPS-N5-0001", "N5", "PUBLISHED", lessons, null, null, null, 0.0, null, 90, null,
                false);
    }

    private LessonRow row(long id, String title, String section, String skill) {
        LessonRow r = new LessonRow(id, 1L, rows.size() + 1, title, null, null, section, 30, false, LessonStatusEnum.INACTIVE, skill);
        rows.add(r);
        return r;
    }

    private void fiveLessons() {
        row(10, "Lesson 10", "Chapter 1", "VOCABULARY");
        row(11, "Lesson 11", "Chapter 1", "VOCABULARY");
        row(12, "Lesson 12", "Chapter 1", "KANJI");
        row(13, "Lesson 13", "Chapter 2", "GRAMMAR");
        row(14, "Lesson 14", "Chapter 2", "READING");
    }

    private static MockHttpServletRequestBuilder lessonForm(MockHttpServletRequestBuilder b, String title, String skill, String duration) {
        return b.param("courseId", "1").param("title", title).param("sectionName", "Chapter 1").param("skillType", skill)
                .param("durationMinutes", duration);
    }

    private static MockHttpServletRequestBuilder ajax(MockHttpServletRequestBuilder b) {
        return b.header("X-Requested-With", "XMLHttpRequest");
    }

    // ---------- workspace ----------

    @Test
    @DisplayName("UTC_MLC_001 workspace")
    void UTC_MLC_001() throws Exception {
        fiveLessons();
        mvc.perform(get("/manager/lessons").param("courseId", "1")).andExpect(status().isOk()).andExpect(view().name(VIEW))
                .andExpect(model().attribute("selectedCourseId", 1L)).andExpect(model().attribute("courseLessonCount", 5));
    }

    private void skillTab(String skill, int expected) throws Exception {
        mvc.perform(get("/manager/lessons").param("courseId", "1").param("skill", skill)).andExpect(view().name(VIEW))
                .andExpect(model().attribute("selectedSkill", SkillTypeEnum.valueOf(skill)))
                .andExpect(model().attribute("lessons", hasSize(expected))).andExpect(model().attribute("visibleCount", expected));
    }

    @Test
    @DisplayName("UTC_MLC_002 invalid skill")
    void UTC_MLC_002() throws Exception {
        fiveLessons();
        mvc.perform(get("/manager/lessons").param("courseId", "1").param("skill", "INVALID_SKILL")).andExpect(view().name(VIEW))
                .andExpect(model().attribute("selectedSkill", SkillTypeEnum.VOCABULARY));
    }

    // ---------- draft sections ----------

    @SuppressWarnings("unchecked")
    private static List<String> drafts(MvcResult r, long courseId) {
        Map<Long, List<String>> map = (Map<Long, List<String>>) r.getRequest().getSession().getAttribute("draftChapterNames");
        return map == null ? List.of() : map.getOrDefault(courseId, List.of());
    }

    private static final String DRAFT_OK = "Đã tạo chương trong phiên làm việc. Chương được lưu cùng bài học đầu tiên.";
    private static final String NAME_ERR = "Tên chương phải từ 1 đến 150 ký tự.";

    @Test
    @DisplayName("UTC_MLC_019 create draft chapter")
    void UTC_MLC_019() throws Exception {
        MvcResult r = mvc.perform(post("/manager/lessons/sections").param("courseId", "1").param("sectionName", "New Chapter"))
                .andExpect(redirectedUrl(WS)).andExpect(flash().attribute("lessonSuccess", DRAFT_OK)).andReturn();
        assertThat(drafts(r, 1)).containsExactly("New Chapter");
    }

    @Test
    @DisplayName("UTC_MLC_020 blank")
    void UTC_MLC_020() throws Exception {
        mvc.perform(post("/manager/lessons/sections").param("courseId", "1").param("sectionName", " "))
                .andExpect(redirectedUrl(WS)).andExpect(flash().attribute("lessonError", NAME_ERR));
    }

    @Test
    void duplicateChapterIgnoresCaseForStoredAndDraftNames() throws Exception {
        row(10, "Lesson", "Chapter 1", "KANJI");
        for (String name : List.of(" chapter 1 ", "CHAPTER 2")) {
            MvcResult result = mvc.perform(post("/manager/lessons/sections").param("courseId", "1")
                            .param("sectionName", name).sessionAttr("draftChapterNames",
                                    new java.util.HashMap<>(Map.of(1L, List.of("Chapter 2"))))).andReturn();
            assertThat(drafts(result, 1)).containsExactly("Chapter 2");
        }
    }

    @Test
    void cannotCreateUnassignedChapter() throws Exception {
        MvcResult result = mvc.perform(post("/manager/lessons/sections").param("courseId", "1")
                        .param("sectionName", " CHƯA phân chương "))
                .andExpect(flash().attributeExists("lessonError")).andReturn();
        assertThat(drafts(result, 1)).isEmpty();
    }

    @Test
    void cannotRenameToUnassignedChapter() throws Exception {
        mvc.perform(rename("Chapter 1", " Chưa phân chương ")).andExpect(flash().attributeExists("lessonError"));
        verify(lessonService, never()).renameSection(anyLong(), anyString(), anyString());
    }

    // ---------- rename / delete sections ----------

    private MockHttpServletRequestBuilder rename(String oldName, String newName) {
        return post("/manager/lessons/sections/rename").param("courseId", "1").param("oldName", oldName).param("newName", newName);
    }

    @Test
    @DisplayName("UTC_MLC_022 rename")
    void UTC_MLC_022() throws Exception {
        row(10, "Lesson 10", "Old Chapter", "VOCABULARY");
        mvc.perform(rename("Old Chapter", "Renamed Chapter")).andExpect(redirectedUrl(WS))
                .andExpect(flash().attribute("lessonSuccess", "Đã cập nhật tên chương."));
        verify(lessonService).renameSection(1L, "Old Chapter", "Renamed Chapter");
    }

    @Test
    @DisplayName("UTC_MLC_023 blank")
    void UTC_MLC_023() throws Exception {
        mvc.perform(rename("Old Chapter", "   ")).andExpect(flash().attribute("lessonError", NAME_ERR));
        verify(lessonService, never()).renameSection(anyLong(), anyString(), anyString());
    }

    private static final String DELETE_OK = "Đã xóa chương. Bài học trong chương được giữ lại và chuyển sang “Chưa phân chương”.";

    @Test
    @DisplayName("UTC_MLC_027 delete empty chapter")
    void UTC_MLC_027() throws Exception {
        mvc.perform(post("/manager/lessons/sections/delete").param("courseId", "1").param("sectionName", "Draft Chapter"))
                .andExpect(redirectedUrl(WS)).andExpect(flash().attribute("lessonSuccess", DELETE_OK));
        verify(lessonService).deleteSection(1L, "Draft Chapter");
    }

    @Test
    @DisplayName("UTC_MLC_028 delete in missing course")
    void UTC_MLC_028() throws Exception {
        org.mockito.Mockito.doThrow(new IllegalArgumentException("Khóa học đã chọn không còn tồn tại."))
                .when(lessonService).deleteSection(eq(999999L), anyString());
        mvc.perform(post("/manager/lessons/sections/delete").param("courseId", "999999").param("sectionName", "Chapter 1"))
                .andExpect(redirectedUrl("/manager/lessons?courseId=999999"))
                .andExpect(flash().attribute("lessonError", "Khóa học đã chọn không còn tồn tại."));
    }

    // ---------- create ----------

    @Test
    @DisplayName("UTC_MLC_030 create")
    void UTC_MLC_030() throws Exception {
        mvc.perform(lessonForm(post("/manager/lessons"), "New Lesson", "VOCABULARY", "30")).andExpect(redirectedUrl(WS_VOCAB))
                .andExpect(flash().attribute("lessonSuccess", "Đã lưu bài học “New Lesson” vào kỹ năng Từ vựng."));
    }

    private void createFails(String message) {
        when(lessonService.create(anyLong(), any())).thenThrow(new IllegalArgumentException(message));
    }

    private static final String NEW_MODAL = "/manager/lessons?modal=new&courseId=1&skill=VOCABULARY";

    @Test
    @DisplayName("UTC_MLC_031 blank title")
    void UTC_MLC_031() throws Exception {
        createFails("Vui lòng nhập tên bài học.");
        mvc.perform(lessonForm(post("/manager/lessons"), "   ", "VOCABULARY", "30")).andExpect(redirectedUrl(NEW_MODAL))
                .andExpect(flash().attribute("lessonError", "Vui lòng nhập tên bài học."))
                .andExpect(flash().attributeExists("retainedForm"));
    }

    // ---------- update ----------

    @Test
    @DisplayName("UTC_MLC_050 update")
    void UTC_MLC_050() throws Exception {
        row(10, "Lesson 10", "Chapter 1", "VOCABULARY");
        mvc.perform(lessonForm(post("/manager/lessons/10"), "Updated Title", "VOCABULARY", "45")).andExpect(redirectedUrl(WS_VOCAB))
                .andExpect(flash().attribute("lessonSuccess", "Đã lưu bài học “Updated Title”."));
        verify(lessonService).update(eq(10L), any());
    }

    private void updateFails(String message) {
        org.mockito.Mockito.doThrow(new IllegalArgumentException(message)).when(lessonService).update(eq(10L), any());
    }

    private static final String EDIT_MODAL = "/manager/lessons?edit=10&courseId=1&skill=VOCABULARY";

    @Test
    @DisplayName("UTC_MLC_051 blank title")
    void UTC_MLC_051() throws Exception {
        row(10, "Lesson 10", "Chapter 1", "VOCABULARY");
        updateFails("Vui lòng nhập tên bài học.");
        mvc.perform(lessonForm(post("/manager/lessons/10"), "   ", "VOCABULARY", "45")).andExpect(redirectedUrl(EDIT_MODAL))
                .andExpect(flash().attribute("lessonError", "Vui lòng nhập tên bài học."));
    }

    // ---------- delete / status ----------

    private MockHttpServletRequestBuilder ws(MockHttpServletRequestBuilder b) {
        return b.param("courseId", "1").param("skill", "VOCABULARY");
    }

    @Test
    @DisplayName("UTC_MLC_059 delete")
    void UTC_MLC_059() throws Exception {
        row(10, "Lesson 10", "Chapter 1", "VOCABULARY");
        mvc.perform(ws(post("/manager/lessons/10/delete"))).andExpect(redirectedUrl(WS_VOCAB))
                .andExpect(flash().attribute("lessonSuccess", "Đã xoá bài học “Lesson 10”."));
        verify(lessonService).delete(10L);
    }

    @Test
    @DisplayName("UTC_MLC_060 delete missing")
    void UTC_MLC_060() throws Exception {
        org.mockito.Mockito.doThrow(new IllegalArgumentException("Không tìm thấy bài học cần thao tác.")).when(lessonService).delete(999999L);
        mvc.perform(ws(post("/manager/lessons/999999/delete"))).andExpect(redirectedUrl(WS_VOCAB))
                .andExpect(flash().attribute("lessonError", "Không tìm thấy bài học cần thao tác."));
    }

    @Test
    @DisplayName("UTC_MLC_063 show")
    void UTC_MLC_063() throws Exception {
        row(10, "Lesson 10", "Chapter 1", "VOCABULARY");
        mvc.perform(ws(post("/manager/lessons/10/status")).param("status", "ACTIVE")).andExpect(redirectedUrl(WS_VOCAB))
                .andExpect(flash().attribute("lessonSuccess", "Đã hiển thị bài học “Lesson 10”."));
    }

    @Test
    @DisplayName("UTC_MLC_064 invalid status")
    void UTC_MLC_064() throws Exception {
        row(10, "Lesson 10", "Chapter 1", "VOCABULARY");
        mvc.perform(ws(post("/manager/lessons/10/status")).param("status", "INVALID_STATUS")).andExpect(redirectedUrl(WS_VOCAB))
                .andExpect(flash().attribute("lessonSuccess", "Đã hiển thị bài học “Lesson 10”."));
        verify(lessonService).changeStatus(10L, LessonStatusEnum.ACTIVE, false);
    }

    // ---------- detail modal ----------

    @Test
    void publicExamDetailCarriesMaintenanceContext() throws Exception {
        row(10, "Thi", "Kiểm tra giữa kỳ", "EXAM");
        when(lessonService.findExamChapters(1L)).thenReturn(java.util.Map.of("Kiểm tra giữa kỳ",
                new LessonService.ExamChapterView("Kiểm tra giữa kỳ", 10L, 1L, false, "A", "PUBLISHED", 10, true)));
        mvc.perform(get("/manager/lessons/10/detail-modal"))
                .andExpect(model().attribute("maintenanceTitle", "N5 Course"))
                .andExpect(model().attribute("examLessonIds", List.of(10L)));
    }

    @Test
    void orphanExamCanBeReleasedFromLessonPage() throws Exception {
        when(courseService.hasExam(1L, "MIDTERM")).thenReturn(true);
        mvc.perform(get("/manager/lessons").param("courseId", "1"))
                .andExpect(model().attribute("orphanExamTypes", List.of("MIDTERM")));
    }

    @Test
    @DisplayName("UTC_MLC_066 detail modal")
    void UTC_MLC_066() throws Exception {
        row(10, "Lesson 10", "Chapter 1", "VOCABULARY");
        mvc.perform(get("/manager/lessons/10/detail-modal")).andExpect(status().isOk()).andExpect(view().name(FRAGMENT))
                .andExpect(model().attribute("lessonStudyViews", hasSize(1))).andExpect(model().attribute("openDetailId", 10L));
    }

    @Test
    @DisplayName("UTC_MLC_067 detail modal missing")
    void UTC_MLC_067() throws Exception {
        mvc.perform(get("/manager/lessons/999999/detail-modal")).andExpect(status().isOk()).andExpect(view().name(FRAGMENT))
                .andExpect(model().attribute("lessonStudyViews", hasSize(0)));
    }

    // ---------- move / reorder ----------

    private MockHttpServletRequestBuilder columnParams(MockHttpServletRequestBuilder b) {
        return b.param("courseId", "1").param("chapter", "Chapter 1").param("column", "VOCABULARY,KANJI");
    }

    @Test
    @DisplayName("UTC_MLC_069 ajax move")
    void UTC_MLC_069() throws Exception {
        when(lessonService.moveInColumn(10L, 1, "Chapter 1", "VOCABULARY,KANJI")).thenReturn(true);
        mvc.perform(ajax(columnParams(post("/manager/lessons/10/move")).param("direction", "down"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true)).andExpect(jsonPath("$.message").value("Đã thay đổi thứ tự bài học thành công."));
    }

    @Test
    @DisplayName("UTC_MLC_070 move missing lesson")
    void UTC_MLC_070() throws Exception {
        when(lessonService.moveInColumn(eq(999999L), anyInt(), any(), any()))
                .thenThrow(new IllegalArgumentException("Không tìm thấy bài học cần thao tác."));
        mvc.perform(ws(post("/manager/lessons/999999/move")).param("direction", "down")).andExpect(redirectedUrl(WS_VOCAB))
                .andExpect(flash().attribute("lessonError", "Không tìm thấy bài học cần thao tác."));
    }

    @Test
    @DisplayName("UTC_MLC_074 ajax reorder")
    void UTC_MLC_074() throws Exception {
        mvc.perform(ajax(columnParams(post("/manager/lessons/reorder")).param("ids", "12,10,11"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true)).andExpect(jsonPath("$.message").value("Đã lưu thứ tự bài học thành công."));
        verify(lessonService).reorderInColumn(1L, "Chapter 1", "VOCABULARY,KANJI", List.of(12L, 10L, 11L));
    }

    @Test
    @DisplayName("UTC_MLC_075 blank ids")
    void UTC_MLC_075() throws Exception {
        mvc.perform(ajax(post("/manager/lessons/reorder").param("courseId", "1").param("ids", "   "))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false)).andExpect(jsonPath("$.message").value("Không nhận được thứ tự mới của bài học."));
    }

    // ---------- moveSection / midterm ----------

    private MockHttpServletRequestBuilder moveSection(String name, String direction) {
        return post("/manager/lessons/sections/move").param("courseId", "1").param("sectionName", name).param("direction", direction);
    }

    @Test
    @DisplayName("UTC_MLC_082 move chapter")
    void UTC_MLC_082() throws Exception {
        mvc.perform(moveSection("Chương 2", "up")).andExpect(redirectedUrl(WS)).andExpect(flash().attribute("lessonSuccess", "Đã di chuyển chương."));
        verify(lessonService).moveSection(1L, "Chương 2", -1);
    }

    @Test
    @DisplayName("UTC_MLC_083 unknown direction")
    void UTC_MLC_083() throws Exception {
        when(lessonService.moveSection(1L, "Chương 2", 0)).thenReturn(new ChapterMoveResult(false, false));
        mvc.perform(moveSection("Chương 2", "sideways")).andExpect(flash().attribute("lessonError",
                "Chương này không thể di chuyển thêm theo hướng đó."));
        verify(lessonService).moveSection(1L, "Chương 2", 0);
    }

    // ---------- library cards ----------

    @Test
    @DisplayName("UTC_MLC_087 kanji card")
    void UTC_MLC_087() throws Exception {
        when(detailService.findKanjiLibraryCard(5L)).thenReturn(Optional.of(Map.of("character", "水", "hanviet", "THỦY")));
        MvcResult r = mvc.perform(get("/manager/lessons/library/kanji/5")).andExpect(status().isOk())
                .andExpect(jsonPath("$.hanviet").value("THỦY")).andReturn();
        assertThat(r.getResponse().getContentAsString(StandardCharsets.UTF_8)).contains("水");
    }

    @Test
    @DisplayName("UTC_MLC_088 kanji missing")
    void UTC_MLC_088() throws Exception {
        when(detailService.findKanjiLibraryCard(999L)).thenReturn(Optional.empty());
        mvc.perform(get("/manager/lessons/library/kanji/999")).andExpect(status().isNotFound());
    }

    // ---------- flashcard / quiz from lesson ----------

    @Test
    @DisplayName("UTC_MLC_090 flashcard form from lesson")
    void UTC_MLC_090() throws Exception {
        row(12, "Từ vựng bài 1", "Chapter 1", "VOCABULARY");
        Map<String, Object> form = new java.util.LinkedHashMap<>();
        form.put("words", List.of(Map.of("word", "学生", "wordReading", "がくせい", "wordMeaning", "học sinh"),
                Map.of("word", "先生", "wordReading", "せんせい", "wordMeaning", "giáo viên")));
        when(detailService.buildForm(eq(SkillTypeEnum.VOCABULARY), any(), any(), any())).thenReturn(form);
        when(managerFlashcardService.findLessons()).thenReturn(List.of(Fx.lesson(12, "Từ vựng bài 1")));
        MvcResult r = mvc.perform(get("/manager/lessons/flashcard/new").param("lessonId", "12"))
                .andExpect(view().name("pages/manager/flashcard/manager-flashcard-create")).andReturn();
        ManagerFlashcardSetForm f = (ManagerFlashcardSetForm) r.getModelAndView().getModel().get("flashcardSetForm");
        assertThat(f.getDeckName()).isEqualTo("Flashcard: Từ vựng bài 1");
        assertThat(f.getJlptLevel()).isEqualTo("N5");
        assertThat(f.getLessonId()).isEqualTo(12L);
        assertThat(f.getCards()).extracting("vocabulary").containsExactly("学生", "先生");
    }

    @Test
    @DisplayName("UTC_MLC_091 lesson list error")
    void UTC_MLC_091() throws Exception {
        row(12, "Từ vựng bài 1", "Chapter 1", "VOCABULARY");
        when(managerFlashcardService.findLessons()).thenThrow(new DataAccessResourceFailureException("db"));
        mvc.perform(get("/manager/lessons/flashcard/new").param("lessonId", "12"))
                .andExpect(view().name("pages/manager/flashcard/manager-flashcard-create")).andExpect(model().attribute("lessons", hasSize(0)))
                .andExpect(model().attribute("lessonsError", "Không tải được danh sách bài học."));
    }

    @Test
    @DisplayName("UTC_MLC_105 edit flashcards of lesson")
    void UTC_MLC_105() throws Exception {
        Flashcard fc = new Flashcard();
        fc.setFlashcardId(300L);
        when(flashcards.findByLessonId(12L)).thenReturn(List.of(fc));
        mvc.perform(get("/manager/lessons/12/flashcard/edit")).andExpect(redirectedUrl("/manager/flashcards/300/edit"));
    }

    @Test
    @DisplayName("UTC_MLC_106 lesson without flashcards")
    void UTC_MLC_106() throws Exception {
        when(flashcards.findByLessonId(13L)).thenReturn(List.of());
        mvc.perform(get("/manager/lessons/13/flashcard/edit")).andExpect(redirectedUrl("/manager/flashcards"));
    }
}
