package com.jeps.unittest;

import com.jeps.common.constants.LessonStatusEnum;
import com.jeps.common.constants.SkillTypeEnum;
import com.jeps.modules.flashcard.entity.Flashcard;
import com.jeps.modules.flashcard.repository.FlashcardRepository;
import com.jeps.modules.manager.courses.dto.CourseOption;
import com.jeps.modules.manager.courses.service.CourseService;
import com.jeps.modules.manager.flashcards.dto.ManagerFlashcardSetCardForm;
import com.jeps.modules.manager.flashcards.dto.ManagerFlashcardSetForm;
import com.jeps.modules.manager.flashcards.service.ManagerFlashcardService;
import com.jeps.modules.manager.lessons.controller.ManagerLessonController;
import com.jeps.modules.manager.lessons.dto.LessonDtos.LessonDetail;
import com.jeps.modules.manager.lessons.dto.LessonDtos.LessonInput;
import com.jeps.modules.manager.lessons.dto.LessonDtos.LessonRow;
import com.jeps.modules.manager.lessons.dto.LessonDtos.LessonStats;
import com.jeps.modules.manager.lessons.dto.LessonDtos.LessonStudyView;
import com.jeps.modules.manager.lessons.dto.LessonDtos.LibraryItem;
import com.jeps.modules.manager.lessons.service.LessonAudioStorageService;
import com.jeps.modules.manager.lessons.service.LessonDetailService;
import com.jeps.modules.manager.lessons.service.LessonService;
import com.jeps.modules.manager.lessons.service.LessonService.ExamChapterView;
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
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * Report 5.1 – sheet ManagerLessonController: create/update per skill, error handling, ordering, workspace
 * and flashcard/quiz forms built from a lesson. Each test carries its report row in the "// @" lines above it.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ManagerLessonControllerFlowTest {

    private static final String VIEW = "pages/manager/lesson/manager-lessons";
    private static final String FRAGMENT = "pages/manager/lesson/manager-lessons :: lessonDetailContainer";
    private static final String FLASHCARD_VIEW = "pages/manager/flashcard/manager-flashcard-create";

    @Mock LessonService lessonService;
    @Mock CourseService courseService;
    @Mock LessonDetailService detailService;
    @Mock LessonAudioStorageService audioService;
    @Mock FlashcardRepository flashcards;
    @Mock QuizRepository quizzes;
    @Mock QuizService quizService;
    @Mock ManagerFlashcardService managerFlashcardService;
    @Mock ManagerQuizService managerQuizService;
    ManagerLessonController controller;
    MockMvc mvc;
    final List<LessonRow> rows = new ArrayList<>();

    @BeforeEach
    void setUp() {
        controller = new ManagerLessonController(lessonService, courseService, detailService, audioService, flashcards, quizzes,
                quizService, managerFlashcardService, managerQuizService);
        mvc = Mvc.of(controller);
        when(courseService.findCourses()).thenReturn(List.of(course(1, 5)));
        when(courseService.findCourse(anyLong())).thenReturn(Optional.empty());
        when(courseService.findCourse(1L)).thenReturn(Optional.of(course(1, 5)));
        when(lessonService.findLessons(anyLong())).thenReturn(List.of());
        when(lessonService.findLessons(1L)).thenAnswer(i -> List.copyOf(rows));
        when(lessonService.findLesson(anyLong())).thenAnswer(i -> rows.stream().filter(r -> r.id() == i.<Long>getArgument(0)).findFirst());
        when(lessonService.create(anyLong(), any())).thenReturn(100L);
        when(lessonService.createOther(anyLong(), any())).thenReturn(101L);
        when(detailService.buildLessonStudyView(any(LessonRow.class))).thenReturn(mock(LessonStudyView.class));
        when(detailService.buildForm(any(), any(), any(), any())).thenAnswer(i -> new LinkedHashMap<String, Object>());
    }

    @Test
    void updateRejectsDuplicateInStoredCourseDespiteSubmittedCourse() throws Exception {
        row(12, "Hán tự", "Chapter 1", "KANJI");
        doThrow(new IllegalArgumentException("Trùng nội dung")).when(detailService)
                .validateUniqueContent(eq(1L), eq(12L), eq(SkillTypeEnum.KANJI), any());
        mvc.perform(post("/manager/lessons/12").param("durationMinutes", "30").param("courseId", "2").param("title", "Hán tự"))
                .andExpect(flash().attribute("lessonError", "Trùng nội dung"))
                .andExpect(redirectedUrl("/manager/lessons?edit=12&courseId=1&skill=KANJI"));
        verify(lessonService, never()).update(anyLong(), any());
    }

    @Test
    void updateUsesStoredCourseLevelAndRedirect() throws Exception {
        row(12, "Hán tự", "Chapter 1", "KANJI");
        when(courseService.findCourse(2L)).thenReturn(Optional.of(new CourseOption(
                2L, "N2 Course", "N2", "N2", "PUBLISHED", 1, null, null, null, 0.0, null, 90, null, false)));
        mvc.perform(post("/manager/lessons/12").param("durationMinutes", "30").param("courseId", "2").param("title", "Hán tự")
                        .param("saveToLibrary", "true"))
                .andExpect(redirectedUrl("/manager/lessons?courseId=1&skill=KANJI"));
        verify(detailService).save(eq(12L), eq(SkillTypeEnum.KANJI), any(), any(), eq(true), eq("N5"));
    }

    @Test
    void invalidListeningOptionsPreventAudioStorageOnCreateAndUpdate() throws Exception {
        row(15, "Nghe", "Chapter 1", "LISTENING");
        String message = "Mỗi câu hỏi nghe phải có ít nhất 2 đáp án.";
        doThrow(new IllegalArgumentException(message)).when(detailService).validateDetail(eq(SkillTypeEnum.LISTENING), any());
        for (String path : List.of("/manager/lessons", "/manager/lessons/15")) {
            mvc.perform(lessonForm(path, "Nghe", "LISTENING").param("questionText", "Q1", "Q2")
                            .param("optionA", "a", "a").param("optionB", "b", ""))
                    .andExpect(flash().attribute("lessonError", message));
        }
        verify(audioService, never()).applyQuestionAudioFiles(any(), any());
    }

    private static CourseOption course(long id, int lessons) {
        return new CourseOption(id, "N5 Course", "JEPS-N5-000" + id, "N5", "PUBLISHED", lessons, null, null, null, 0.0, null, 90, null,
                false);
    }

    private LessonRow add(long id, String title, String description, String content, String section, String skill) {
        LessonRow r = new LessonRow(id, 1L, rows.size() + 1, title, description, content, section, 30, false, LessonStatusEnum.INACTIVE, skill);
        rows.add(r);
        return r;
    }

    private LessonRow row(long id, String title, String section, String skill) {
        return add(id, title, null, null, section, skill);
    }

    /** LinkedHashMap from key/value pairs (null values allowed). */
    static Map<String, Object> m(Object... kv) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) map.put((String) kv[i], kv[i + 1]);
        return map;
    }

    private static MockHttpServletRequestBuilder lessonForm(String url, String title, String skill) {
        return post(url).param("courseId", "1").param("title", title).param("sectionName", "Chapter 1").param("skillType", skill)
                .param("durationMinutes", "30");
    }

    private static MockHttpServletRequestBuilder ajax(MockHttpServletRequestBuilder b) {
        return b.header("X-Requested-With", "XMLHttpRequest");
    }

    private static Map<String, Object> model(MvcResult r) {
        return r.getModelAndView().getModel();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> retained(MvcResult r) {
        return (Map<String, Object>) r.getFlashMap().get("retainedForm");
    }

    private LessonInput createdInput() {
        ArgumentCaptor<LessonInput> captor = ArgumentCaptor.forClass(LessonInput.class);
        verify(lessonService).create(eq(1L), captor.capture());
        return captor.getValue();
    }

    private static DataAccessResourceFailureException dbDown() {
        return new DataAccessResourceFailureException("db down");
    }

    private ManagerFlashcardSetForm flashcardForm(long lessonId) throws Exception {
        MvcResult r = mvc.perform(get("/manager/lessons/flashcard/new").param("lessonId", String.valueOf(lessonId)))
                .andExpect(view().name(FLASHCARD_VIEW)).andReturn();
        return (ManagerFlashcardSetForm) model(r).get("flashcardSetForm");
    }

    // ───────────── create ─────────────

    // @G create(MultiValueMap params, List<MultipartFile> questionAudioFile, RedirectAttributes)
    // @T Abnormal
    // @P N/A
    // @I POST /manager/lessons, title="Bài 1", skillType=VOCABULARY, no courseId
    // @E Return: redirect:/manager/lessons; flash lessonError="Vui lòng chọn khóa học trước khi thêm bài học."; no lesson is created
    @Test
    @DisplayName("UTC_MLC_032 create without course")
    void UTC_MLC_032() throws Exception {
        mvc.perform(post("/manager/lessons").param("title", "Bài 1").param("skillType", "VOCABULARY"))
                .andExpect(redirectedUrl("/manager/lessons"))
                .andExpect(flash().attribute("lessonError", "Vui lòng chọn khóa học trước khi thêm bài học."));
        verify(lessonService, never()).create(anyLong(), any());
    }

    // @G create(MultiValueMap params, List<MultipartFile> questionAudioFile, RedirectAttributes)
    // @T Normal
    // @P Course #1 has lessons in sections "Chưa phân chương" and "Chapter 2"
    // @I courseId=1, skillType=OTHER, title="Ôn tập", sectionName="", content="<p>Ôn</p><script>alert(1)</script>", durationMinutes=20, freePreview=on
    // @E Return: redirect:/manager/lessons?courseId=1&skill=OTHER; createOther called with section "Chapter 2", script removed from content, freePreview=true, status INACTIVE; flash lessonSuccess="Đã lưu bài học “Ôn tập” vào cột Khác."
    @Test
    @DisplayName("UTC_MLC_033 create lesson in Other column")
    void UTC_MLC_033() throws Exception {
        row(10, "Bài 1", "Chưa phân chương", "VOCABULARY");
        row(11, "Bài 2", "Chapter 2", "GRAMMAR");
        mvc.perform(post("/manager/lessons").param("courseId", "1").param("skillType", "OTHER").param("title", "Ôn tập")
                        .param("sectionName", "").param("content", "<p>Ôn</p><script>alert(1)</script>").param("durationMinutes", "20")
                        .param("freePreview", "on"))
                .andExpect(redirectedUrl("/manager/lessons?courseId=1&skill=OTHER"))
                .andExpect(flash().attribute("lessonSuccess", "Đã lưu bài học “Ôn tập” vào cột Khác."));
        ArgumentCaptor<LessonInput> captor = ArgumentCaptor.forClass(LessonInput.class);
        verify(lessonService).createOther(eq(1L), captor.capture());
        LessonInput input = captor.getValue();
        assertThat(input.sectionName()).isEqualTo("Chapter 2");
        assertThat(input.content()).contains("Ôn").doesNotContain("script");
        assertThat(input.durationMinutes()).isEqualTo(20);
        assertThat(input.freePreview()).isTrue();
        assertThat(input.status()).isEqualTo("INACTIVE");
    }

    // @G create(MultiValueMap params, List<MultipartFile> questionAudioFile, RedirectAttributes)
    // @T Abnormal
    // @P lessonService.createOther throws IllegalArgumentException("Tiêu đề bài học không hợp lệ.")
    // @I courseId=1, skillType=OTHER, title=" ", sectionName="Chapter 1"
    // @E Return: redirect:/manager/lessons?modal=new&courseId=1&skill=OTHER; flash lessonError="Tiêu đề bài học không hợp lệ."; retainedForm keeps sectionName "Chapter 1"
    @Test
    @DisplayName("UTC_MLC_034 Other lesson rejected")
    void UTC_MLC_034() throws Exception {
        when(lessonService.createOther(anyLong(), any())).thenThrow(new IllegalArgumentException("Tiêu đề bài học không hợp lệ."));
        MvcResult r = mvc.perform(post("/manager/lessons").param("durationMinutes", "30").param("courseId", "1").param("skillType", "OTHER").param("title", " ")
                        .param("sectionName", "Chapter 1"))
                .andExpect(redirectedUrl("/manager/lessons?modal=new&courseId=1&skill=OTHER"))
                .andExpect(flash().attribute("lessonError", "Tiêu đề bài học không hợp lệ.")).andReturn();
        assertThat(retained(r)).containsEntry("sectionName", "Chapter 1").containsEntry("title", " ");
        verify(lessonService, never()).delete(anyLong());
    }

    // @G create(MultiValueMap params, List<MultipartFile> questionAudioFile, RedirectAttributes)
    // @T Abnormal
    // @P lessonService.createOther throws DataAccessException with no message
    // @I courseId=1, skillType=OTHER, title="Ôn tập"
    // @E Return: redirect:/manager/lessons?modal=new&courseId=1&skill=OTHER; flash lessonError="Không lưu được bài học: database từ chối dữ liệu."
    // @E Log Message: "Lesson database operation failed: null"
    @Test
    @DisplayName("UTC_MLC_035 Other lesson database error without message")
    void UTC_MLC_035() throws Exception {
        when(lessonService.createOther(anyLong(), any())).thenThrow(new DataAccessResourceFailureException(null));
        mvc.perform(post("/manager/lessons").param("durationMinutes", "30").param("courseId", "1").param("skillType", "OTHER").param("title", "Ôn tập"))
                .andExpect(redirectedUrl("/manager/lessons?modal=new&courseId=1&skill=OTHER"))
                .andExpect(flash().attribute("lessonError", "Không lưu được bài học: database từ chối dữ liệu."));
    }

    // @G create(MultiValueMap params, List<MultipartFile> questionAudioFile, RedirectAttributes)
    // @T Normal
    // @P Course #1 (level N5) exists
    // @I VOCABULARY lesson "Từ vựng 1": word=[学生, " ", 先生], wordReading=[がくせい], partOfSpeech=[(N)], wordMeaning=[học sinh], wordExample=[私は学生です], wordExampleVi=[Tôi là học sinh], entryId=7, saveToLibrary=on
    // @E Return: redirect:/manager/lessons?courseId=1&skill=VOCABULARY; lesson content is a Markdown table with rows "| **学生** | がくせい | (N) | - | học sinh | 私は学生です (Tôi là học sinh) |" and "| **先生** | - | - | - | - | - |"; details saved with entryId 7, saveToLibrary=true, level N5; flash lessonSuccess="Đã lưu bài học “Từ vựng 1” vào kỹ năng Từ vựng."
    @Test
    @DisplayName("UTC_MLC_036 create vocabulary lesson content")
    void UTC_MLC_036() throws Exception {
        mvc.perform(lessonForm("/manager/lessons", "Từ vựng 1", "VOCABULARY").param("word", "学生", " ", "先生")
                        .param("wordReading", "がくせい").param("partOfSpeech", "(N)").param("wordMeaning", "học sinh")
                        .param("wordExample", "私は学生です").param("wordExampleVi", "Tôi là học sinh").param("entryId", "7")
                        .param("saveToLibrary", "on"))
                .andExpect(redirectedUrl("/manager/lessons?courseId=1&skill=VOCABULARY"))
                .andExpect(flash().attribute("lessonSuccess", "Đã lưu bài học “Từ vựng 1” vào kỹ năng Từ vựng."));
        assertThat(createdInput().content()).isEqualTo(
                "| Từ vựng | Cách đọc | Từ loại | Hán Việt | Ý nghĩa | Ví dụ |\n"
                        + "| :--- | :--- | :--- | :--- | :--- | :--- |\n"
                        + "| **学生** | がくせい | (N) | - | học sinh | 私は学生です (Tôi là học sinh) |\n"
                        + "| **先生** | - | - | - | - | - |\n");
        verify(detailService).save(eq(100L), eq(SkillTypeEnum.VOCABULARY), eq(7L), any(), eq(true), eq("N5"));
    }

    // @G create(MultiValueMap params, List<MultipartFile> questionAudioFile, RedirectAttributes)
    // @T Normal
    // @P lessonDetailService.kanjiRowsFromParams returns kanji 日 (with compounds 日本, 毎日), a blank card and kanji 本
    // @I KANJI lesson "Hán tự 1" with the kanji cards above
    // @E Return: redirect:/manager/lessons?courseId=1&skill=KANJI; content has "# 日 (Nhật) : mặt trời", On/Kun readings, "- **Số nét**: 4 nét", "- **Bộ thủ**: 日", a compound table with "| **日本** | `にほん` | Nhật Bản |" and "| **毎日** | - | - |", then "---" and "# 本"; the blank card is skipped
    @Test
    @DisplayName("UTC_MLC_037 create kanji lesson content")
    void UTC_MLC_037() throws Exception {
        when(detailService.kanjiRowsFromParams(any())).thenReturn(List.of(
                m("character", "日", "hanviet", "Nhật", "kanjiMeaning", "mặt trời", "onReading", "ニチ", "kunReading", "ひ",
                        "strokeCount", "4", "radical", "日", "compounds", List.of(
                                m("compoundWord", "日本", "compoundReading", "にほん", "compoundMeaning", "Nhật Bản"),
                                m("compoundWord", "毎日", "compoundReading", "", "compoundMeaning", ""),
                                m("compoundWord", ""), "junk")),
                m("character", " "),
                m("character", "本")));
        mvc.perform(lessonForm("/manager/lessons", "Hán tự 1", "KANJI")).andExpect(redirectedUrl("/manager/lessons?courseId=1&skill=KANJI"));
        assertThat(createdInput().content()).isEqualTo(
                "# 日 (Nhật) : mặt trời\n\n### Thông tin Hán tự\n\n"
                        + "- **Âm On (Onyomi)**: `ニチ`\n- **Âm Kun (Kunyomi)**: `ひ`\n- **Số nét**: 4 nét\n- **Bộ thủ**: 日\n"
                        + "\n### Từ ghép thường gặp\n\n| Từ ghép | Cách đọc | Ý nghĩa |\n| :--- | :--- | :--- |\n"
                        + "| **日本** | `にほん` | Nhật Bản |\n| **毎日** | - | - |\n"
                        + "\n---\n\n# 本\n\n### Thông tin Hán tự\n\n");
    }

    // @G create(MultiValueMap params, List<MultipartFile> questionAudioFile, RedirectAttributes)
    // @T Normal
    // @P lessonDetailService.grammarRowsFromParams returns 〜たい (formation, description, examples 食べたい/Muốn ăn, blank, 行きたい), a blank card and 〜ので
    // @I GRAMMAR lesson "Ngữ pháp 1" with the grammar cards above
    // @E Return: redirect:/manager/lessons?courseId=1&skill=GRAMMAR; content has "# 〜たい : muốn", a "### Cấu trúc kết hợp" code block, "### Cách dùng & Giải thích", "### Ví dụ" with "- **食べたい** (Muốn ăn)" and "- **行きたい**", then "---" and "# 〜ので"
    @Test
    @DisplayName("UTC_MLC_038 create grammar lesson content")
    void UTC_MLC_038() throws Exception {
        when(detailService.grammarRowsFromParams(any())).thenReturn(List.of(
                m("pattern", "〜たい", "meaning", "muốn", "formation", "Vます+たい", "description", "Mong muốn", "examples", List.of(
                        m("exampleJp", "食べたい", "exampleVi", "Muốn ăn"), m("exampleJp", "", "exampleVi", "x"),
                        m("exampleJp", "行きたい", "exampleVi", ""), "junk")),
                m("pattern", ""),
                m("pattern", "〜ので", "meaning", "", "formation", "", "description", "", "examples", List.of())));
        mvc.perform(lessonForm("/manager/lessons", "Ngữ pháp 1", "GRAMMAR")).andExpect(redirectedUrl("/manager/lessons?courseId=1&skill=GRAMMAR"));
        assertThat(createdInput().content()).isEqualTo(
                "# 〜たい : muốn\n\n### Cấu trúc kết hợp\n\n```\nVます+たい\n```\n\n### Cách dùng & Giải thích\n\nMong muốn\n\n"
                        + "### Ví dụ\n\n- **食べたい** (Muốn ăn)\n- **行きたい**\n"
                        + "\n---\n\n# 〜ので\n\n");
    }

    // @G create(MultiValueMap params, List<MultipartFile> questionAudioFile, RedirectAttributes)
    // @T Normal
    // @P Course #1 exists
    // @I READING lesson "Đọc 1", passage="日本には四季があります。"
    // @E Return: redirect:/manager/lessons?courseId=1&skill=READING; lesson content = the passage; audio files are not processed
    @Test
    @DisplayName("UTC_MLC_039 create reading lesson")
    void UTC_MLC_039() throws Exception {
        mvc.perform(lessonForm("/manager/lessons", "Đọc 1", "READING").param("passage", "日本には四季があります。"))
                .andExpect(redirectedUrl("/manager/lessons?courseId=1&skill=READING"));
        assertThat(createdInput().content()).isEqualTo("日本には四季があります。");
        verify(audioService, never()).applyQuestionAudioFiles(any(), any());
    }

    // @G create(MultiValueMap params, List<MultipartFile> questionAudioFile, RedirectAttributes)
    // @T Normal
    // @P Course #1 exists
    // @I LISTENING lesson "Nghe 1", transcript="Script bài nghe"
    // @E Return: redirect:/manager/lessons?courseId=1&skill=LISTENING; question audio files are processed first; lesson content = the transcript
    @Test
    @DisplayName("UTC_MLC_040 create listening lesson")
    void UTC_MLC_040() throws Exception {
        mvc.perform(lessonForm("/manager/lessons", "Nghe 1", "LISTENING").param("transcript", "Script bài nghe"))
                .andExpect(redirectedUrl("/manager/lessons?courseId=1&skill=LISTENING"));
        verify(audioService).applyQuestionAudioFiles(any(), any());
        assertThat(createdInput().content()).isEqualTo("Script bài nghe");
    }

    // @G create(MultiValueMap params, List<MultipartFile> questionAudioFile, RedirectAttributes)
    // @T Normal
    // @P Course #1 has lessons in "Chưa phân chương" and "Chapter 2"
    // @I VOCABULARY lesson "Từ vựng 2" with sectionName=" "
    // @E Return: lesson is created in the first named chapter "Chapter 2"
    @Test
    @DisplayName("UTC_MLC_041 create lesson without chapter")
    void UTC_MLC_041() throws Exception {
        row(10, "Bài 1", "Chưa phân chương", "VOCABULARY");
        row(11, "Bài 2", "Chapter 2", "GRAMMAR");
        mvc.perform(post("/manager/lessons").param("durationMinutes", "30").param("courseId", "1").param("title", "Từ vựng 2").param("sectionName", " ")
                .param("skillType", "VOCABULARY")).andExpect(redirectedUrl("/manager/lessons?courseId=1&skill=VOCABULARY"));
        assertThat(createdInput().sectionName()).isEqualTo("Chapter 2");
    }

    // @G create(MultiValueMap params, List<MultipartFile> questionAudioFile, RedirectAttributes)
    // @T Abnormal
    // @P Saving the question audio files throws IOException
    // @I LISTENING lesson "Nghe 1" with questionAudioUrl=/a1.mp3, questionText=Q1
    // @E Return: redirect:/manager/lessons?modal=new&courseId=1&skill=LISTENING; flash lessonError="Không thể lưu file nghe đã chọn. Vui lòng thử lại."; no lesson is created
    @Test
    @DisplayName("UTC_MLC_042 listening audio cannot be saved")
    void UTC_MLC_042() throws Exception {
        doThrow(new IOException("disk full")).when(audioService).applyQuestionAudioFiles(any(), any());
        mvc.perform(lessonForm("/manager/lessons", "Nghe 1", "LISTENING").param("questionAudioUrl", "/a1.mp3").param("questionText", "Q1"))
                .andExpect(redirectedUrl("/manager/lessons?modal=new&courseId=1&skill=LISTENING"))
                .andExpect(flash().attribute("lessonError", "Không thể lưu file nghe đã chọn. Vui lòng thử lại."));
        verify(lessonService, never()).create(anyLong(), any());
    }

    // @G create(MultiValueMap params, List<MultipartFile> questionAudioFile, RedirectAttributes)
    // @T Abnormal
    // @P Lesson #100 is created, then saving its details throws DataAccessException("db down")
    // @I VOCABULARY lesson "Từ vựng 1", word=学生
    // @E Return: redirect:/manager/lessons?modal=new&courseId=1&skill=VOCABULARY; lesson #100 is deleted again; flash lessonError="Không lưu được bài học: db down"
    @Test
    @DisplayName("UTC_MLC_043 details fail after lesson created")
    void UTC_MLC_043() throws Exception {
        doThrow(dbDown()).when(detailService).save(anyLong(), any(), any(), any(), anyBoolean(), any());
        mvc.perform(lessonForm("/manager/lessons", "Từ vựng 1", "VOCABULARY").param("word", "学生"))
                .andExpect(redirectedUrl("/manager/lessons?modal=new&courseId=1&skill=VOCABULARY"))
                .andExpect(flash().attribute("lessonError", "Không lưu được bài học: db down"));
        verify(lessonService).delete(100L);
    }

    // @G create(MultiValueMap params, List<MultipartFile> questionAudioFile, RedirectAttributes)
    // @T Abnormal
    // @P Lesson #100 is created; saving details throws IllegalArgumentException("Từ đã có trong thư viện."); deleting #100 also fails
    // @I VOCABULARY lesson "Từ vựng 1", word=学生
    // @E Return: redirect:/manager/lessons?modal=new&courseId=1&skill=VOCABULARY; flash lessonError="Từ đã có trong thư viện."
    // @E Log Message: "Could not roll back lesson 100"
    @Test
    @DisplayName("UTC_MLC_044 roll back of created lesson fails")
    void UTC_MLC_044() throws Exception {
        doThrow(new IllegalArgumentException("Từ đã có trong thư viện.")).when(detailService)
                .save(anyLong(), any(), any(), any(), anyBoolean(), any());
        doThrow(new IllegalStateException("locked")).when(lessonService).delete(100L);
        mvc.perform(lessonForm("/manager/lessons", "Từ vựng 1", "VOCABULARY").param("word", "学生"))
                .andExpect(redirectedUrl("/manager/lessons?modal=new&courseId=1&skill=VOCABULARY"))
                .andExpect(flash().attribute("lessonError", "Từ đã có trong thư viện."));
    }

    // ───────────── form kept after an error ─────────────

    // @G create(MultiValueMap params, List<MultipartFile> questionAudioFile, RedirectAttributes)
    // @T Abnormal
    // @P validateDetail throws IllegalArgumentException("Vui lòng nhập cách đọc cho từ: “先生”.")
    // @I VOCABULARY: word=[学生, 先生], wordReading=[がくせい], partOfSpeech=[" "], old field meaning=[học sinh], description="Mô tả", status=ACTIVE, freePreview=true, content="x"
    // @E Return: retainedForm keeps title, sectionName, description, durationMinutes, status, content, freePreview=true and 2 words: 学生/がくせい/(N)/học sinh and 先生/""/(N)/""
    @Test
    @DisplayName("UTC_MLC_045 vocabulary form kept after error")
    @SuppressWarnings("unchecked")
    void UTC_MLC_045() throws Exception {
        doThrow(new IllegalArgumentException("Vui lòng nhập cách đọc cho từ: “先生”.")).when(detailService).validateDetail(any(), any());
        MvcResult r = mvc.perform(lessonForm("/manager/lessons", "Từ vựng 1", "VOCABULARY").param("word", "学生", "先生")
                        .param("wordReading", "がくせい").param("partOfSpeech", " ").param("meaning", "học sinh")
                        .param("description", "Mô tả").param("status", "ACTIVE").param("freePreview", "true").param("content", "x"))
                .andExpect(flash().attribute("lessonError", "Vui lòng nhập cách đọc cho từ: “先生”.")).andReturn();
        Map<String, Object> form = retained(r);
        assertThat(form).containsEntry("title", "Từ vựng 1").containsEntry("sectionName", "Chapter 1").containsEntry("description", "Mô tả")
                .containsEntry("durationMinutes", "30").containsEntry("status", "ACTIVE").containsEntry("content", "x")
                .containsEntry("freePreview", true);
        List<Map<String, String>> words = (List<Map<String, String>>) form.get("words");
        assertThat(words).hasSize(2);
        assertThat(words.get(0)).containsEntry("word", "学生").containsEntry("wordReading", "がくせい").containsEntry("partOfSpeech", "(N)")
                .containsEntry("wordMeaning", "học sinh").containsEntry("meaning", "học sinh");
        assertThat(words.get(1)).containsEntry("word", "先生").containsEntry("wordReading", "").containsEntry("partOfSpeech", "(N)")
                .containsEntry("wordMeaning", "");
        verify(lessonService, never()).create(anyLong(), any());
    }

    // @G create(MultiValueMap params, List<MultipartFile> questionAudioFile, RedirectAttributes)
    // @T Abnormal
    // @P validateDetail throws IllegalArgumentException("Mỗi câu hỏi phải có ít nhất 2 đáp án.")
    // @I READING: sectionName=" ", passage="本文", questionText=[Q1, Q2], optionA=[a], optionB=[b], correct=[2]
    // @E Return: retainedForm has no sectionName, keeps passage and 2 questions: Q1 (a, b, correct 2) and Q2 (empty options, correct 0)
    @Test
    @DisplayName("UTC_MLC_046 reading form kept after error")
    @SuppressWarnings("unchecked")
    void UTC_MLC_046() throws Exception {
        doThrow(new IllegalArgumentException("Mỗi câu hỏi phải có ít nhất 2 đáp án.")).when(detailService).validateDetail(any(), any());
        MvcResult r = mvc.perform(post("/manager/lessons").param("courseId", "1").param("title", "Đọc 1").param("sectionName", " ")
                        .param("skillType", "READING").param("passage", "本文").param("questionText", "Q1", "Q2").param("optionA", "a")
                        .param("optionB", "b").param("correct", "2"))
                .andExpect(redirectedUrl("/manager/lessons?modal=new&courseId=1&skill=READING")).andReturn();
        Map<String, Object> form = retained(r);
        assertThat(form).doesNotContainKey("sectionName").containsEntry("passage", "本文");
        List<Map<String, String>> questions = (List<Map<String, String>>) form.get("questions");
        assertThat(questions).containsExactly(
                Map.of("questionText", "Q1", "optionA", "a", "optionB", "b", "optionC", "", "optionD", "", "correct", "2"),
                Map.of("questionText", "Q2", "optionA", "", "optionB", "", "optionC", "", "optionD", "", "correct", "0"));
    }

    // @G create(MultiValueMap params, List<MultipartFile> questionAudioFile, RedirectAttributes)
    // @T Abnormal
    // @P validateDetail throws IllegalArgumentException("Bài Nghe hiểu phải có ít nhất 1 câu hỏi.")
    // @I LISTENING: questionAudioUrl=[/a1.mp3, /a2.mp3], no questionText
    // @E Return: retainedForm keeps 2 listening questions with audio /a1.mp3 and /a2.mp3, empty text and correct "0"
    @Test
    @DisplayName("UTC_MLC_047 listening form kept after error")
    @SuppressWarnings("unchecked")
    void UTC_MLC_047() throws Exception {
        doThrow(new IllegalArgumentException("Bài Nghe hiểu phải có ít nhất 1 câu hỏi.")).when(detailService).validateDetail(any(), any());
        MvcResult r = mvc.perform(lessonForm("/manager/lessons", "Nghe 1", "LISTENING").param("questionAudioUrl", "/a1.mp3", "/a2.mp3"))
                .andExpect(flash().attribute("lessonError", "Bài Nghe hiểu phải có ít nhất 1 câu hỏi.")).andReturn();
        List<Map<String, String>> questions = (List<Map<String, String>>) retained(r).get("questions");
        assertThat(questions).extracting(q -> q.get("questionAudioUrl")).containsExactly("/a1.mp3", "/a2.mp3");
        assertThat(questions).allSatisfy(q -> assertThat(q).containsEntry("questionText", "").containsEntry("correct", "0"));
    }

    // @G create(MultiValueMap params, List<MultipartFile> questionAudioFile, RedirectAttributes)
    // @T Abnormal
    // @P validateUniqueContent throws IllegalArgumentException("Mẫu ngữ pháp “〜たい” đã tồn tại..."); grammarRowsFromParams returns one card 〜たい
    // @I GRAMMAR lesson "Ngữ pháp 1", pattern=〜たい
    // @E Return: redirect:/manager/lessons?modal=new&courseId=1&skill=GRAMMAR; retainedForm.grammars = [{pattern: 〜たい}]
    @Test
    @DisplayName("UTC_MLC_048 grammar form kept after error")
    void UTC_MLC_048() throws Exception {
        doThrow(new IllegalArgumentException("Mẫu ngữ pháp “〜たい” đã tồn tại...")).when(detailService)
                .validateUniqueContent(anyLong(), any(), any(), any());
        when(detailService.grammarRowsFromParams(any())).thenReturn(List.of(m("pattern", "〜たい")));
        MvcResult r = mvc.perform(lessonForm("/manager/lessons", "Ngữ pháp 1", "GRAMMAR").param("pattern", "〜たい"))
                .andExpect(redirectedUrl("/manager/lessons?modal=new&courseId=1&skill=GRAMMAR")).andReturn();
        assertThat(retained(r).get("grammars")).isEqualTo(List.of(m("pattern", "〜たい")));
    }

    // @G create(MultiValueMap params, List<MultipartFile> questionAudioFile, RedirectAttributes)
    // @T Abnormal
    // @P validateDetail throws IllegalArgumentException("Vui lòng nhập chữ Hán (Kanji)."); kanjiRowsFromParams returns [] (nothing typed)
    // @I KANJI lesson "Hán tự 1" without kanji
    // @E Return: redirect:/manager/lessons?modal=new&courseId=1&skill=KANJI; retainedForm has no "kanjis" key
    @Test
    @DisplayName("UTC_MLC_049 empty kanji form kept after error")
    void UTC_MLC_049() throws Exception {
        doThrow(new IllegalArgumentException("Vui lòng nhập chữ Hán (Kanji).")).when(detailService).validateDetail(any(), any());
        MvcResult r = mvc.perform(lessonForm("/manager/lessons", "Hán tự 1", "KANJI"))
                .andExpect(redirectedUrl("/manager/lessons?modal=new&courseId=1&skill=KANJI"))
                .andExpect(flash().attribute("lessonError", "Vui lòng nhập chữ Hán (Kanji).")).andReturn();
        assertThat(retained(r)).doesNotContainKey("kanjis").containsEntry("title", "Hán tự 1");
    }

    // ───────────── update ─────────────

    // @G update(long lessonId, MultiValueMap params, List<MultipartFile> questionAudioFile, RedirectAttributes)
    // @T Normal
    // @P Lesson #13 "Ôn tập" has no skill (Other column), section "Chapter 2", status INACTIVE
    // @I POST /manager/lessons/13: courseId=1, title="Ôn tập mới", sectionName="", content="<p>x</p><script>bad()</script>", durationMinutes=15
    // @E Return: redirect:/manager/lessons?courseId=1&skill=OTHER; updateOther(13, …) keeps section "Chapter 2" and status INACTIVE and drops the script; flash lessonSuccess="Đã lưu bài học “Ôn tập mới”."
    @Test
    @DisplayName("UTC_MLC_052 update Other lesson")
    void UTC_MLC_052() throws Exception {
        row(13, "Ôn tập", "Chapter 2", null);
        mvc.perform(post("/manager/lessons/13").param("courseId", "1").param("title", "Ôn tập mới").param("sectionName", "")
                        .param("content", "<p>x</p><script>bad()</script>").param("durationMinutes", "15"))
                .andExpect(redirectedUrl("/manager/lessons?courseId=1&skill=OTHER"))
                .andExpect(flash().attribute("lessonSuccess", "Đã lưu bài học “Ôn tập mới”."));
        ArgumentCaptor<LessonInput> captor = ArgumentCaptor.forClass(LessonInput.class);
        verify(lessonService).updateOther(eq(13L), captor.capture());
        assertThat(captor.getValue().sectionName()).isEqualTo("Chapter 2");
        assertThat(captor.getValue().status()).isEqualTo("INACTIVE");
        assertThat(captor.getValue().content()).doesNotContain("script");
        assertThat(captor.getValue().durationMinutes()).isEqualTo(15);
    }

    // @G update(long lessonId, MultiValueMap params, List<MultipartFile> questionAudioFile, RedirectAttributes)
    // @T Normal
    // @P Lesson #12 is a KANJI lesson of course #1 in "Chapter 1", status INACTIVE
    // @I POST /manager/lessons/12: title="Hán tự sửa", no courseId, no skillType, no sectionName, no status
    // @E Return: redirect:/manager/lessons?courseId=1&skill=KANJI; skill is taken from the lesson; uniqueness is checked in course #1 excluding lesson #12; update keeps section "Chapter 1" and status INACTIVE
    @Test
    @DisplayName("UTC_MLC_053 update keeps stored skill and course")
    void UTC_MLC_053() throws Exception {
        row(12, "Hán tự", "Chapter 1", "KANJI");
        mvc.perform(post("/manager/lessons/12").param("durationMinutes", "30").param("title", "Hán tự sửa"))
                .andExpect(redirectedUrl("/manager/lessons?courseId=1&skill=KANJI"))
                .andExpect(flash().attribute("lessonSuccess", "Đã lưu bài học “Hán tự sửa”."));
        verify(detailService).validateUniqueContent(eq(1L), eq(12L), eq(SkillTypeEnum.KANJI), any());
        ArgumentCaptor<LessonInput> captor = ArgumentCaptor.forClass(LessonInput.class);
        verify(lessonService).update(eq(12L), captor.capture());
        assertThat(captor.getValue().sectionName()).isEqualTo("Chapter 1");
        assertThat(captor.getValue().status()).isEqualTo("INACTIVE");
        assertThat(captor.getValue().skill()).isEqualTo("KANJI");
    }

    // @G update(long lessonId, MultiValueMap params, List<MultipartFile> questionAudioFile, RedirectAttributes)
    // @T Boundary
    // @P Lesson #14 has an unknown stored skill "WRITING"
    // @I POST /manager/lessons/14: courseId=1, title="Bài cũ", status=ACTIVE
    // @E Return: redirect:/manager/lessons?courseId=1&skill=VOCABULARY; lesson is saved as VOCABULARY with status ACTIVE
    @Test
    @DisplayName("UTC_MLC_054 update lesson with unknown stored skill")
    void UTC_MLC_054() throws Exception {
        row(14, "Bài cũ", "Chapter 1", "WRITING");
        mvc.perform(post("/manager/lessons/14").param("durationMinutes", "30").param("courseId", "1").param("title", "Bài cũ").param("status", "ACTIVE"))
                .andExpect(redirectedUrl("/manager/lessons?courseId=1&skill=VOCABULARY"));
        ArgumentCaptor<LessonInput> captor = ArgumentCaptor.forClass(LessonInput.class);
        verify(lessonService).update(eq(14L), captor.capture());
        assertThat(captor.getValue().skill()).isEqualTo("VOCABULARY");
        assertThat(captor.getValue().status()).isEqualTo("ACTIVE");
    }

    // @G update(long lessonId, MultiValueMap params, List<MultipartFile> questionAudioFile, RedirectAttributes)
    // @T Abnormal
    // @P Lesson #10 (VOCABULARY) exists; lessonService.update throws DataAccessException("db down")
    // @I POST /manager/lessons/10: courseId=1, title="Từ vựng", skillType=VOCABULARY
    // @E Return: redirect:/manager/lessons?edit=10&courseId=1&skill=VOCABULARY; flash lessonError="Không lưu được bài học: db down"; retainedForm keeps title
    @Test
    @DisplayName("UTC_MLC_055 update database error")
    void UTC_MLC_055() throws Exception {
        row(10, "Từ vựng", "Chapter 1", "VOCABULARY");
        doThrow(dbDown()).when(lessonService).update(anyLong(), any());
        MvcResult r = mvc.perform(lessonForm("/manager/lessons/10", "Từ vựng", "VOCABULARY"))
                .andExpect(redirectedUrl("/manager/lessons?edit=10&courseId=1&skill=VOCABULARY"))
                .andExpect(flash().attribute("lessonError", "Không lưu được bài học: db down")).andReturn();
        assertThat(retained(r)).containsEntry("title", "Từ vựng");
    }

    // @G update(long lessonId, MultiValueMap params, List<MultipartFile> questionAudioFile, RedirectAttributes)
    // @T Abnormal
    // @P Lesson #15 (LISTENING) exists; saving the question audio throws IOException
    // @I POST /manager/lessons/15: courseId=1, title="Nghe", skillType=LISTENING
    // @E Return: redirect:/manager/lessons?edit=15&courseId=1&skill=LISTENING; flash lessonError="Không thể lưu file nghe đã chọn. Vui lòng thử lại."; lesson is not updated
    @Test
    @DisplayName("UTC_MLC_056 update listening audio error")
    void UTC_MLC_056() throws Exception {
        row(15, "Nghe", "Chapter 1", "LISTENING");
        doThrow(new IOException("disk full")).when(audioService).applyQuestionAudioFiles(any(), any());
        mvc.perform(lessonForm("/manager/lessons/15", "Nghe", "LISTENING"))
                .andExpect(redirectedUrl("/manager/lessons?edit=15&courseId=1&skill=LISTENING"))
                .andExpect(flash().attribute("lessonError", "Không thể lưu file nghe đã chọn. Vui lòng thử lại."));
        verify(lessonService, never()).update(anyLong(), any());
    }

    // @G update(long lessonId, MultiValueMap params, List<MultipartFile> questionAudioFile, RedirectAttributes)
    // @T Normal
    // @P A transaction manager is set on the controller; lesson #10 (VOCABULARY) exists
    // @I POST /manager/lessons/10: courseId=1, title="Từ vựng", skillType=VOCABULARY
    // @E Return: redirect:/manager/lessons?courseId=1&skill=VOCABULARY; lesson and details are saved inside one transaction that is committed
    @Test
    @DisplayName("UTC_MLC_057 update runs in a transaction")
    void UTC_MLC_057() throws Exception {
        row(10, "Từ vựng", "Chapter 1", "VOCABULARY");
        PlatformTransactionManager tx = mock(PlatformTransactionManager.class);
        controller.setTransactionManager(tx);
        mvc.perform(lessonForm("/manager/lessons/10", "Từ vựng", "VOCABULARY"))
                .andExpect(redirectedUrl("/manager/lessons?courseId=1&skill=VOCABULARY"));
        verify(tx).getTransaction(any());
        verify(tx).commit(any());
        verify(lessonService).update(eq(10L), any());
        verify(detailService).save(eq(10L), eq(SkillTypeEnum.VOCABULARY), any(), any(), eq(false), eq("N5"));
    }

    // @G update(long lessonId, MultiValueMap params, List<MultipartFile> questionAudioFile, RedirectAttributes)
    // @T Boundary
    // @P setTransactionManager(null) is called; lesson #10 (VOCABULARY) exists
    // @I POST /manager/lessons/10: courseId=1, title="Từ vựng", skillType=VOCABULARY
    // @E Return: redirect:/manager/lessons?courseId=1&skill=VOCABULARY; lesson is saved without a transaction
    @Test
    @DisplayName("UTC_MLC_058 update without transaction manager")
    void UTC_MLC_058() throws Exception {
        row(10, "Từ vựng", "Chapter 1", "VOCABULARY");
        controller.setTransactionManager(null);
        mvc.perform(lessonForm("/manager/lessons/10", "Từ vựng", "VOCABULARY"))
                .andExpect(redirectedUrl("/manager/lessons?courseId=1&skill=VOCABULARY"));
        verify(lessonService).update(eq(10L), any());
    }

    // ───────────── delete / status ─────────────

    // @G delete(long lessonId, Long courseId, String skill, RedirectAttributes)
    // @T Boundary
    // @P Lesson #50 cannot be read before deleting (not found), delete succeeds
    // @I POST /manager/lessons/50/delete, courseId=1, skill=GRAMMAR
    // @E Return: redirect:/manager/lessons?courseId=1&skill=GRAMMAR; flash lessonSuccess="Đã xoá bài học “đã chọn”."
    @Test
    @DisplayName("UTC_MLC_061 delete lesson without title")
    void UTC_MLC_061() throws Exception {
        mvc.perform(post("/manager/lessons/50/delete").param("courseId", "1").param("skill", "GRAMMAR"))
                .andExpect(redirectedUrl("/manager/lessons?courseId=1&skill=GRAMMAR"))
                .andExpect(flash().attribute("lessonSuccess", "Đã xoá bài học “đã chọn”."));
        verify(lessonService).delete(50L);
    }

    // @G delete(long lessonId, Long courseId, String skill, RedirectAttributes)
    // @T Abnormal
    // @P lessonService.delete throws DataAccessException("db down")
    // @I POST /manager/lessons/10/delete, courseId=1
    // @E Return: redirect:/manager/lessons?courseId=1; flash lessonError="Không xoá được bài học: db down"
    @Test
    @DisplayName("UTC_MLC_062 delete database error")
    void UTC_MLC_062() throws Exception {
        doThrow(dbDown()).when(lessonService).delete(10L);
        mvc.perform(post("/manager/lessons/10/delete").param("courseId", "1"))
                .andExpect(redirectedUrl("/manager/lessons?courseId=1"))
                .andExpect(flash().attribute("lessonError", "Không xoá được bài học: db down"));
    }

    // @G changeStatus(long lessonId, String status, Long courseId, String skill, Long detailId, RedirectAttributes)
    // @T Abnormal
    // @P lessonService.changeStatus throws DataAccessException("db down")
    // @I POST /manager/lessons/10/status, status=ACTIVE, courseId=1, skill=VOCABULARY, detailId=10
    // @E Return: redirect:/manager/lessons?courseId=1&skill=VOCABULARY&detailId=10; flash lessonError="Không đổi được trạng thái bài học: db down"
    @Test
    @DisplayName("UTC_MLC_065 status database error keeps detail open")
    void UTC_MLC_065() throws Exception {
        when(lessonService.changeStatus(anyLong(), any(), eq(false))).thenThrow(dbDown());
        mvc.perform(post("/manager/lessons/10/status").param("status", "ACTIVE").param("courseId", "1").param("skill", "VOCABULARY")
                        .param("detailId", "10"))
                .andExpect(redirectedUrl("/manager/lessons?courseId=1&skill=VOCABULARY&detailId=10"))
                .andExpect(flash().attribute("lessonError", "Không đổi được trạng thái bài học: db down"));
    }

    // ───────────── move / reorder ─────────────

    // @G move(long lessonId, String direction, Long courseId, String skill, String chapter, String column, HttpServletRequest, RedirectAttributes)
    // @T Abnormal
    // @P Lesson #10 is already last in its column (moveInColumn returns false)
    // @I AJAX POST /manager/lessons/10/move, direction=down, chapter="Chapter 1", column=VOCABULARY,KANJI
    // @E Return: HTTP 400 JSON {success:false, message:"Bài học đã ở vị trí đầu hoặc cuối của cột kỹ năng nên không thể di chuyển thêm."}
    @Test
    @DisplayName("UTC_MLC_071 ajax move at column edge")
    void UTC_MLC_071() throws Exception {
        mvc.perform(ajax(post("/manager/lessons/10/move")).param("direction", "down").param("chapter", "Chapter 1")
                        .param("column", "VOCABULARY,KANJI"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("Bài học đã ở vị trí đầu hoặc cuối của cột kỹ năng nên không thể di chuyển thêm."));
        verify(lessonService).moveInColumn(10L, 1, "Chapter 1", "VOCABULARY,KANJI");
    }

    // @G move(long lessonId, String direction, Long courseId, String skill, String chapter, String column, HttpServletRequest, RedirectAttributes)
    // @T Abnormal
    // @P moveInColumn throws IllegalArgumentException("Không tìm thấy bài học.")
    // @I AJAX POST /manager/lessons/99/move, direction=up
    // @E Return: HTTP 400 JSON {success:false, message:"Không tìm thấy bài học."}
    @Test
    @DisplayName("UTC_MLC_072 ajax move missing lesson")
    void UTC_MLC_072() throws Exception {
        when(lessonService.moveInColumn(anyLong(), anyInt(), any(), any())).thenThrow(new IllegalArgumentException("Không tìm thấy bài học."));
        mvc.perform(ajax(post("/manager/lessons/99/move")).param("direction", "up"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Không tìm thấy bài học."));
    }

    // @G move(long lessonId, String direction, Long courseId, String skill, String chapter, String column, HttpServletRequest, RedirectAttributes)
    // @T Abnormal
    // @P moveInColumn throws DataAccessException("db down")
    // @I (1) AJAX POST /manager/lessons/10/move; (2) normal POST with courseId=1
    // @E Return: (1) HTTP 500 JSON message "Không đổi được thứ tự: db down"; (2) redirect:/manager/lessons?courseId=1 with flash lessonError "Không đổi được thứ tự: db down"
    @Test
    @DisplayName("UTC_MLC_073 move database error")
    void UTC_MLC_073() throws Exception {
        when(lessonService.moveInColumn(anyLong(), anyInt(), any(), any())).thenThrow(dbDown());
        mvc.perform(ajax(post("/manager/lessons/10/move")))
                .andExpect(status().isInternalServerError()).andExpect(jsonPath("$.message").value("Không đổi được thứ tự: db down"));
        mvc.perform(post("/manager/lessons/10/move").param("courseId", "1"))
                .andExpect(redirectedUrl("/manager/lessons?courseId=1"))
                .andExpect(flash().attribute("lessonError", "Không đổi được thứ tự: db down"));
    }

    // @G reorder(Long courseId, String skill, String chapter, String column, String ids, HttpServletRequest, RedirectAttributes)
    // @T Abnormal
    // @P N/A
    // @I AJAX POST /manager/lessons/reorder, courseId=1, ids=""
    // @E Return: HTTP 400 JSON {success:false, message:"Không nhận được thứ tự mới của bài học."}
    @Test
    @DisplayName("UTC_MLC_076 ajax reorder without ids")
    void UTC_MLC_076() throws Exception {
        mvc.perform(ajax(post("/manager/lessons/reorder")).param("courseId", "1").param("ids", ""))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Không nhận được thứ tự mới của bài học."));
    }

    // @G reorder(Long courseId, String skill, String chapter, String column, String ids, HttpServletRequest, RedirectAttributes)
    // @T Normal
    // @P Course #1 has lessons #10 and #12 in "Chapter 1"
    // @I POST /manager/lessons/reorder, courseId=1, skill=VOCABULARY, chapter="Chapter 1", column=VOCABULARY,KANJI, ids=" 12, ,10"
    // @E Return: redirect:/manager/lessons?courseId=1&skill=VOCABULARY; reorderInColumn(1, "Chapter 1", "VOCABULARY,KANJI", [12, 10]); flash lessonSuccess="Đã lưu thứ tự bài học trong kỹ năng Từ vựng."
    @Test
    @DisplayName("UTC_MLC_077 reorder inside chapter column")
    void UTC_MLC_077() throws Exception {
        mvc.perform(post("/manager/lessons/reorder").param("courseId", "1").param("skill", "VOCABULARY").param("chapter", "Chapter 1")
                        .param("column", "VOCABULARY,KANJI").param("ids", " 12, ,10"))
                .andExpect(redirectedUrl("/manager/lessons?courseId=1&skill=VOCABULARY"))
                .andExpect(flash().attribute("lessonSuccess", "Đã lưu thứ tự bài học trong kỹ năng Từ vựng."));
        verify(lessonService).reorderInColumn(1L, "Chapter 1", "VOCABULARY,KANJI", List.of(12L, 10L));
        verify(lessonService, never()).saveOrder(anyLong(), any(), any());
    }

    // @G reorder(Long courseId, String skill, String chapter, String column, String ids, HttpServletRequest, RedirectAttributes)
    // @T Boundary
    // @P N/A
    // @I POST /manager/lessons/reorder, courseId=1, no skill, ids="10,11"
    // @E Return: redirect:/manager/lessons?courseId=1; saveOrder(1, null, [10, 11]); flash lessonSuccess="Đã lưu thứ tự bài học trong kỹ năng đã chọn."
    @Test
    @DisplayName("UTC_MLC_078 reorder without skill")
    void UTC_MLC_078() throws Exception {
        mvc.perform(post("/manager/lessons/reorder").param("courseId", "1").param("ids", "10,11"))
                .andExpect(redirectedUrl("/manager/lessons?courseId=1"))
                .andExpect(flash().attribute("lessonSuccess", "Đã lưu thứ tự bài học trong kỹ năng đã chọn."));
        verify(lessonService).saveOrder(1L, null, List.of(10L, 11L));
    }

    // @G reorder(Long courseId, String skill, String chapter, String column, String ids, HttpServletRequest, RedirectAttributes)
    // @T Abnormal
    // @P N/A
    // @I POST /manager/lessons/reorder with header Accept: application/json, courseId=1, ids="10,abc"
    // @E Return: HTTP 400 JSON {success:false, message:"Thứ tự bài học gửi lên không hợp lệ."}
    @Test
    @DisplayName("UTC_MLC_079 json reorder with invalid ids")
    void UTC_MLC_079() throws Exception {
        mvc.perform(post("/manager/lessons/reorder").accept(MediaType.APPLICATION_JSON).param("courseId", "1").param("ids", "10,abc"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Thứ tự bài học gửi lên không hợp lệ."));
    }

    // @G reorder(Long courseId, String skill, String chapter, String column, String ids, HttpServletRequest, RedirectAttributes)
    // @T Abnormal
    // @P saveOrder throws IllegalArgumentException("Danh sách bài học không khớp với khóa học.")
    // @I (1) AJAX POST /manager/lessons/reorder, courseId=1, skill=GRAMMAR, ids=10; (2) the same as a normal POST
    // @E Return: (1) HTTP 400 JSON message "Danh sách bài học không khớp với khóa học."; (2) redirect:/manager/lessons?courseId=1&skill=GRAMMAR with that flash lessonError
    @Test
    @DisplayName("UTC_MLC_080 reorder rejected by service")
    void UTC_MLC_080() throws Exception {
        doThrow(new IllegalArgumentException("Danh sách bài học không khớp với khóa học.")).when(lessonService).saveOrder(anyLong(), any(), any());
        mvc.perform(ajax(post("/manager/lessons/reorder")).param("courseId", "1").param("skill", "GRAMMAR").param("ids", "10"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Danh sách bài học không khớp với khóa học."));
        mvc.perform(post("/manager/lessons/reorder").param("courseId", "1").param("skill", "GRAMMAR").param("ids", "10"))
                .andExpect(redirectedUrl("/manager/lessons?courseId=1&skill=GRAMMAR"))
                .andExpect(flash().attribute("lessonError", "Danh sách bài học không khớp với khóa học."));
    }

    // @G reorder(Long courseId, String skill, String chapter, String column, String ids, HttpServletRequest, RedirectAttributes)
    // @T Abnormal
    // @P saveOrder throws DataAccessException("db down")
    // @I (1) AJAX POST /manager/lessons/reorder, courseId=1, ids=10; (2) the same as a normal POST
    // @E Return: (1) HTTP 500 JSON message "Không lưu được thứ tự: db down"; (2) redirect:/manager/lessons?courseId=1 with that flash lessonError
    @Test
    @DisplayName("UTC_MLC_081 reorder database error")
    void UTC_MLC_081() throws Exception {
        doThrow(dbDown()).when(lessonService).saveOrder(anyLong(), any(), any());
        mvc.perform(ajax(post("/manager/lessons/reorder")).param("courseId", "1").param("ids", "10"))
                .andExpect(status().isInternalServerError()).andExpect(jsonPath("$.message").value("Không lưu được thứ tự: db down"));
        mvc.perform(post("/manager/lessons/reorder").param("courseId", "1").param("ids", "10"))
                .andExpect(redirectedUrl("/manager/lessons?courseId=1"))
                .andExpect(flash().attribute("lessonError", "Không lưu được thứ tự: db down"));
    }

    // ───────────── chapters ─────────────

    // @G createDraftSection(Long courseId, String sectionName, Map draftChapterNames, RedirectAttributes)
    // @T Abnormal
    // @P N/A
    // @I POST /manager/lessons/sections, courseId=1, sectionName="Kiểm tra giữa kỳ"
    // @E Return: redirect:/manager/lessons?courseId=1; flash lessonError="Tên chương “Kiểm tra giữa kỳ” dành cho bài thi, hãy chọn tên khác."
    @Test
    @DisplayName("UTC_MLC_021 chapter name reserved for exams")
    void UTC_MLC_021() throws Exception {
        mvc.perform(post("/manager/lessons/sections").param("courseId", "1").param("sectionName", "Kiểm tra giữa kỳ"))
                .andExpect(redirectedUrl("/manager/lessons?courseId=1"))
                .andExpect(flash().attribute("lessonError", "Tên chương “Kiểm tra giữa kỳ” dành cho bài thi, hãy chọn tên khác."));
    }

    // @G renameSection(Long courseId, String oldName, String newName, Map draftChapterNames, RedirectAttributes)
    // @T Abnormal
    // @P Session has draft chapter "Chapter 9" for course #1
    // @I POST /manager/lessons/sections/rename, courseId=1, oldName="Chapter 1", newName="chapter 9"
    // @E Return: redirect:/manager/lessons?courseId=1; flash lessonError="Tên chương mới đã được sử dụng trong khóa học."; renameSection is not called
    @Test
    @DisplayName("UTC_MLC_024 rename to a draft chapter name")
    void UTC_MLC_024() throws Exception {
        mvc.perform(post("/manager/lessons/sections/rename").param("courseId", "1").param("oldName", "Chapter 1").param("newName", "chapter 9")
                        .sessionAttr("draftChapterNames", new LinkedHashMap<>(Map.of(1L, List.of("Chapter 9")))))
                .andExpect(redirectedUrl("/manager/lessons?courseId=1"))
                .andExpect(flash().attribute("lessonError", "Tên chương mới đã được sử dụng trong khóa học."));
        verify(lessonService, never()).renameSection(anyLong(), anyString(), anyString());
    }

    // @G renameSection(Long courseId, String oldName, String newName, Map draftChapterNames, RedirectAttributes)
    // @T Abnormal
    // @P lessonService.renameSection throws IllegalArgumentException("Không tìm thấy chương cần đổi tên.")
    // @I POST /manager/lessons/sections/rename, courseId=1, oldName="Chapter X", newName="Chapter Y"
    // @E Return: redirect:/manager/lessons?courseId=1; flash lessonError="Không tìm thấy chương cần đổi tên."
    @Test
    @DisplayName("UTC_MLC_025 rename rejected by service")
    void UTC_MLC_025() throws Exception {
        doThrow(new IllegalArgumentException("Không tìm thấy chương cần đổi tên.")).when(lessonService)
                .renameSection(anyLong(), anyString(), anyString());
        mvc.perform(post("/manager/lessons/sections/rename").param("courseId", "1").param("oldName", "Chapter X").param("newName", "Chapter Y"))
                .andExpect(redirectedUrl("/manager/lessons?courseId=1"))
                .andExpect(flash().attribute("lessonError", "Không tìm thấy chương cần đổi tên."));
    }

    // @G renameSection(Long courseId, String oldName, String newName, Map draftChapterNames, RedirectAttributes)
    // @T Normal
    // @P Session has draft chapter "Draft A" for course #1 (no lesson yet)
    // @I POST /manager/lessons/sections/rename, courseId=1, oldName="Draft A", newName="Draft B"
    // @E Return: redirect:/manager/lessons?courseId=1; session draft list becomes ["Draft B"]; flash lessonSuccess="Đã cập nhật tên chương."
    @Test
    @DisplayName("UTC_MLC_026 rename draft chapter")
    @SuppressWarnings("unchecked")
    void UTC_MLC_026() throws Exception {
        MvcResult r = mvc.perform(post("/manager/lessons/sections/rename").param("courseId", "1").param("oldName", "Draft A")
                        .param("newName", "Draft B").sessionAttr("draftChapterNames", new LinkedHashMap<>(Map.of(1L, List.of("Draft A")))))
                .andExpect(flash().attribute("lessonSuccess", "Đã cập nhật tên chương.")).andReturn();
        Map<Long, List<String>> drafts = (Map<Long, List<String>>) r.getRequest().getSession().getAttribute("draftChapterNames");
        assertThat(drafts.get(1L)).containsExactly("Draft B");
    }

    // @G deleteSection(Long courseId, String sectionName, Map draftChapterNames, RedirectAttributes)
    // @T Abnormal
    // @P lessonService.deleteSection throws DataAccessException("db down")
    // @I POST /manager/lessons/sections/delete, courseId=1, sectionName="Chapter 1"
    // @E Return: redirect:/manager/lessons?courseId=1; flash lessonError="Không xóa được chương: db down"
    @Test
    @DisplayName("UTC_MLC_029 delete chapter database error")
    void UTC_MLC_029() throws Exception {
        doThrow(dbDown()).when(lessonService).deleteSection(anyLong(), anyString());
        mvc.perform(post("/manager/lessons/sections/delete").param("courseId", "1").param("sectionName", "Chapter 1"))
                .andExpect(redirectedUrl("/manager/lessons?courseId=1"))
                .andExpect(flash().attribute("lessonError", "Không xóa được chương: db down"));
    }

    // @G moveSection(Long courseId, String sectionName, String direction, RedirectAttributes)
    // @T Abnormal
    // @P (1) moveSection throws IllegalArgumentException("Không tìm thấy chương."); (2) moveSection throws DataAccessException("db down")
    // @I POST /manager/lessons/sections/move, courseId=1, sectionName="Chapter 1", direction=down
    // @E Return: redirect:/manager/lessons?courseId=1; flash lessonError (1) "Không tìm thấy chương." (2) "Không di chuyển được chương: db down"
    @Test
    @DisplayName("UTC_MLC_084 move chapter errors")
    void UTC_MLC_084() throws Exception {
        when(lessonService.moveSection(anyLong(), anyString(), anyInt()))
                .thenThrow(new IllegalArgumentException("Không tìm thấy chương.")).thenThrow(dbDown());
        mvc.perform(post("/manager/lessons/sections/move").param("courseId", "1").param("sectionName", "Chapter 1").param("direction", "down"))
                .andExpect(redirectedUrl("/manager/lessons?courseId=1")).andExpect(flash().attribute("lessonError", "Không tìm thấy chương."));
        mvc.perform(post("/manager/lessons/sections/move").param("courseId", "1").param("sectionName", "Chapter 1").param("direction", "down"))
                .andExpect(flash().attribute("lessonError", "Không di chuyển được chương: db down"));
        verify(lessonService, org.mockito.Mockito.times(2)).moveSection(1L, "Chapter 1", 1);
    }

    // ───────────── workspace ─────────────

    // @G workspace(courseId, skill, search, filters, edit, modal, tab, entryId, q, level, sectionName, detailId, sort, Model, HttpServletRequest, draftChapterNames)
    // @T Abnormal
    // @P Reading the courses table throws DataAccessException
    // @I GET /manager/lessons
    // @E Return: view manager-lessons; courses=[], selectedCourse=null, courseLessonCount=0, loadError="Không kết nối được Supabase. Kiểm tra host, port, username và password trong cấu hình kết nối rồi tải lại."
    @Test
    @DisplayName("UTC_MLC_003 workspace when courses cannot be read")
    void UTC_MLC_003() throws Exception {
        when(courseService.findCourses()).thenThrow(dbDown());
        MvcResult r = mvc.perform(get("/manager/lessons")).andExpect(view().name(VIEW)).andReturn();
        assertThat(model(r)).containsEntry("courses", List.of()).containsEntry("selectedCourse", null).containsEntry("courseLessonCount", 0)
                .containsEntry("loadError", "Không kết nối được Supabase. Kiểm tra host, port, username và password trong cấu hình kết nối rồi tải lại.");
        verify(lessonService, never()).findLessons(anyLong());
    }

    // @G workspace(courseId, skill, search, filters, edit, modal, tab, entryId, q, level, sectionName, detailId, sort, Model, HttpServletRequest, draftChapterNames)
    // @T Normal
    // @P Courses #1 (0 lessons) and #2 (3 lessons) exist
    // @I GET /manager/lessons (no courseId), search="  kanji ", filterSkill=" KANJI "
    // @E Return: course #2 (first course with lessons) is selected; searchQuery="kanji", filterSkill="KANJI", filterChapter=""
    @Test
    @DisplayName("UTC_MLC_004 workspace picks first course with lessons")
    void UTC_MLC_004() throws Exception {
        when(courseService.findCourses()).thenReturn(List.of(course(1, 0), course(2, 3)));
        MvcResult r = mvc.perform(get("/manager/lessons").param("search", "  kanji ").param("filterSkill", " KANJI "))
                .andExpect(view().name(VIEW)).andReturn();
        assertThat(model(r)).containsEntry("selectedCourseId", 2L).containsEntry("searchQuery", "kanji")
                .containsEntry("filterSkill", "KANJI").containsEntry("filterChapter", "");
        verify(lessonService).findLessons(2L);
    }

    // @G workspace(courseId, skill, search, filters, edit, modal, tab, entryId, q, level, sectionName, detailId, sort, Model, HttpServletRequest, draftChapterNames)
    // @T Abnormal
    // @P Reading lessons of course #1 throws DataAccessException
    // @I GET /manager/lessons?courseId=1
    // @E Return: view manager-lessons; loadError="Không đọc được danh sách bài học từ database."; courseLessonCount=0
    @Test
    @DisplayName("UTC_MLC_005 workspace when lessons cannot be read")
    void UTC_MLC_005() throws Exception {
        when(lessonService.findLessons(1L)).thenThrow(dbDown());
        MvcResult r = mvc.perform(get("/manager/lessons").param("courseId", "1")).andExpect(view().name(VIEW)).andReturn();
        assertThat(model(r)).containsEntry("loadError", "Không đọc được danh sách bài học từ database.").containsEntry("courseLessonCount", 0);
    }

    // @G workspace(courseId, skill, search, filters, edit, modal, tab, entryId, q, level, sectionName, detailId, sort, Model, HttpServletRequest, draftChapterNames)
    // @T Normal
    // @P Course #1: #10 "Từ vựng 1" (VOCABULARY, ACTIVE, free), #11 "Flashcard bài 1" (VOCABULARY), #12 "Luyện tập 1" (GRAMMAR), #13 "Quiz nhanh" (no skill), #14 "Kanji 1" (KANJI, has flashcards and exercises); all 30 minutes in "Chapter 1"
    // @I GET /manager/lessons?courseId=1&sort=true
    // @E Return: lessonTags 10=[VOCABULARY], 11=[FLASHCARD], 12=[PRACTICE], 13=[PRACTICE], 14=[FLASHCARD, PRACTICE]; lessonStats = (5 total, 1 active, 4 inactive, 1 free, 150 min = 2h30, vocab 2, kanji 1, grammar 1, reading 0, listening 0, other 1, flashcard 2, practice 3, 1 chapter); sortMode=true; skillOrderCsv="10,11"
    @Test
    @DisplayName("UTC_MLC_006 workspace tags and statistics")
    void UTC_MLC_006() throws Exception {
        rows.add(new LessonRow(10, 1L, 1, "Từ vựng 1", null, null, "Chapter 1", 30, true, LessonStatusEnum.ACTIVE, "VOCABULARY"));
        row(11, "Flashcard bài 1", "Chapter 1", "VOCABULARY");
        row(12, "Luyện tập 1", "Chapter 1", "GRAMMAR");
        row(13, "Quiz nhanh", "Chapter 1", null);
        row(14, "Kanji 1", "Chapter 1", "KANJI");
        when(lessonService.findLessonIdsWithFlashcards(any())).thenReturn(Set.of(14L));
        when(lessonService.findLessonIdsWithExercises(any())).thenReturn(Set.of(14L));
        MvcResult r = mvc.perform(get("/manager/lessons").param("courseId", "1").param("sort", "true")).andReturn();
        assertThat(model(r).get("lessonTags")).isEqualTo(Map.of(10L, List.of("VOCABULARY"), 11L, List.of("FLASHCARD"),
                12L, List.of("PRACTICE"), 13L, List.of("PRACTICE"), 14L, List.of("FLASHCARD", "PRACTICE")));
        assertThat(model(r).get("lessonStats")).isEqualTo(new LessonStats(5, 1, 4, 1, 150, 2, 30, 2, 1, 1, 0, 0, 1, 2, 3, 1));
        assertThat(model(r)).containsEntry("sortMode", true).containsEntry("skillOrderCsv", "10,11");
    }

    // @G workspace(courseId, skill, search, filters, edit, modal, tab, entryId, q, level, sectionName, detailId, sort, Model, HttpServletRequest, draftChapterNames)
    // @T Normal
    // @P Lesson #99 belongs to another course and is not in course #1
    // @I AJAX GET /manager/lessons?courseId=1&detailId=99
    // @E Return: fragment "manager-lessons :: lessonDetailContainer"; lessonStudyViews has the study view of lesson #99; openDetailId=99
    @Test
    @DisplayName("UTC_MLC_007 workspace detail fragment for lesson of another course")
    void UTC_MLC_007() throws Exception {
        LessonRow other = new LessonRow(99, 2L, 1, "Bài khác", null, null, "Chapter 1", 30, false, LessonStatusEnum.ACTIVE, "READING");
        when(lessonService.findLesson(99L)).thenReturn(Optional.of(other));
        MvcResult r = mvc.perform(ajax(get("/manager/lessons")).param("courseId", "1").param("detailId", "99"))
                .andExpect(view().name(FRAGMENT)).andReturn();
        assertThat((List<?>) model(r).get("lessonStudyViews")).hasSize(1);
        assertThat(model(r)).containsEntry("openDetailId", 99L);
        verify(detailService).buildLessonStudyView(other);
    }

    // @G workspace(courseId, skill, search, filters, edit, modal, tab, entryId, q, level, sectionName, detailId, sort, Model, HttpServletRequest, draftChapterNames)
    // @T Normal
    // @P Course #1 lessons: "Chapter 1", "Kiểm tra cuối kỳ" (final exam), "Chapter 2", "Chapter 3"; session draft chapter "Chapter 9"; exam problems ["Đề cuối kỳ chưa xuất bản"]; suggested midterm "Chapter 2"; balance warning "Giữa kỳ lệch"
    // @I GET /manager/lessons?courseId=1
    // @E Return: chapterNames=[Chapter 1, Chapter 2, Chapter 3, Chapter 9, Kiểm tra cuối kỳ] (final exam last); hasMidterm=false; contentChapterCount=3; midtermChapterOptions=[Chapter 1, Chapter 2]; first/last movable chapter = Chapter 1 / Chapter 3; examProblems, suggestedMidtermChapter and midtermWarning as given
    @Test
    @DisplayName("UTC_MLC_008 workspace chapters with final exam")
    @SuppressWarnings("unchecked")
    void UTC_MLC_008() throws Exception {
        row(10, "Bài 1", "Chapter 1", "VOCABULARY");
        row(20, "Bài thi cuối kỳ", "Kiểm tra cuối kỳ", null);
        row(11, "Bài 2", "Chapter 2", "GRAMMAR");
        row(12, "Bài 3", "Chapter 3", "READING");
        when(lessonService.findExamChapters(1L)).thenReturn(Map.of("Kiểm tra cuối kỳ",
                new ExamChapterView("Kiểm tra cuối kỳ", 20L, 5L, true, "Cuối kỳ", "DRAFT", 10, false)));
        when(lessonService.midtermBalanceWarning(1L)).thenReturn(Optional.of("Giữa kỳ lệch"));
        MvcResult r = mvc.perform(get("/manager/lessons").param("courseId", "1")
                .sessionAttr("draftChapterNames", new LinkedHashMap<>(Map.of(1L, List.of("Chapter 9"))))).andReturn();
        Map<String, Object> model = model(r);
        assertThat((Collection<Object>) model.get("chapterNames")).containsExactly("Chapter 1", "Chapter 2", "Chapter 3", "Chapter 9", "Kiểm tra cuối kỳ");
        assertThat(model)
                .containsEntry("firstMovableChapter", "Chapter 1").containsEntry("lastMovableChapter", "Chapter 3")
                .containsEntry("midtermWarning", "Giữa kỳ lệch");
    }

    @Test
    @DisplayName("UTC_MLC_009 workspace when exam checks fail")
    void UTC_MLC_009() throws Exception {
        row(10, "Bài 1", "Chapter 1", "VOCABULARY");
        row(21, "Bài thi giữa kỳ", "Kiểm tra giữa kỳ", null);
        when(lessonService.findExamChapters(1L)).thenReturn(Map.of("Kiểm tra giữa kỳ",
                new ExamChapterView("Kiểm tra giữa kỳ", 21L, 6L, false, "Giữa kỳ", "PUBLISHED", 20, true)));
        when(lessonService.midtermBalanceWarning(1L)).thenThrow(dbDown());
        MvcResult r = mvc.perform(get("/manager/lessons").param("courseId", "1")).andExpect(view().name(VIEW)).andReturn();
        assertThat(model(r)).containsEntry("midtermWarning", null);
    }

    @Test
    @DisplayName("UTC_MLC_010 workspace when exam chapters cannot be read")
    void UTC_MLC_010() throws Exception {
        row(10, "Bài 1", "Chapter 1", "VOCABULARY");
        when(lessonService.findExamChapters(1L)).thenThrow(dbDown());
        MvcResult r = mvc.perform(get("/manager/lessons").param("courseId", "1")).andExpect(view().name(VIEW)).andReturn();
        assertThat(model(r)).containsEntry("examChapters", Map.of());
    }

    // @G workspace(courseId, skill, search, filters, edit, modal, tab, entryId, q, level, sectionName, detailId, sort, Model, HttpServletRequest, draftChapterNames)
    // @T Normal
    // @P Lesson #10 "Từ vựng 1" has flashcard set #55; lesson #11 "Flashcard ôn tập" has no flashcard set
    // @I (1) GET /manager/lessons?courseId=1&edit=10; (2) GET /manager/lessons?courseId=1&edit=11
    // @E Return: (1) redirect:/manager/flashcards/55/edit; (2) redirect:/manager/flashcards
    @Test
    @DisplayName("UTC_MLC_011 edit flashcard lesson opens flashcard editor")
    void UTC_MLC_011() throws Exception {
        row(10, "Từ vựng 1", "Chapter 1", "VOCABULARY");
        row(11, "Flashcard ôn tập", "Chapter 1", "VOCABULARY");
        when(lessonService.findLessonIdsWithFlashcards(any())).thenReturn(Set.of(10L));
        when(flashcards.findByLessonId(10L)).thenReturn(List.of(Flashcard.builder().flashcardId(55L).build()));
        when(flashcards.findByLessonId(11L)).thenReturn(List.of());
        mvc.perform(get("/manager/lessons").param("courseId", "1").param("edit", "10")).andExpect(redirectedUrl("/manager/flashcards/55/edit"));
        mvc.perform(get("/manager/lessons").param("courseId", "1").param("edit", "11")).andExpect(redirectedUrl("/manager/flashcards"));
    }

    // @G workspace(courseId, skill, search, filters, edit, modal, tab, entryId, q, level, sectionName, detailId, sort, Model, HttpServletRequest, draftChapterNames)
    // @T Normal
    // @P Lesson #12 "Luyện tập 1" has quiz #77; lesson #13 "Ngữ pháp 2" is marked as having exercises but no quiz is found
    // @I (1) GET /manager/lessons?courseId=1&edit=12; (2) GET /manager/lessons?courseId=1&edit=13
    // @E Return: (1) redirect:/manager/quizzes/77/edit; (2) redirect:/manager/quizzes?lessonId=13
    @Test
    @DisplayName("UTC_MLC_012 edit practice lesson opens quiz editor")
    void UTC_MLC_012() throws Exception {
        row(12, "Luyện tập 1", "Chapter 1", "GRAMMAR");
        row(13, "Ngữ pháp 2", "Chapter 1", "GRAMMAR");
        when(lessonService.findLessonIdsWithExercises(any())).thenReturn(Set.of(13L));
        Quiz quiz = mock(Quiz.class);
        when(quiz.getQuizId()).thenReturn(77L);
        when(quizzes.findByLessonId(12L)).thenReturn(Optional.of(quiz));
        mvc.perform(get("/manager/lessons").param("courseId", "1").param("edit", "12")).andExpect(redirectedUrl("/manager/quizzes/77/edit"));
        mvc.perform(get("/manager/lessons").param("courseId", "1").param("edit", "13")).andExpect(redirectedUrl("/manager/quizzes?lessonId=13"));
    }

    // @G workspace(courseId, skill, search, filters, edit, modal, tab, entryId, q, level, sectionName, detailId, sort, Model, HttpServletRequest, draftChapterNames)
    // @T Normal
    // @P Lesson #10 "Từ vựng 1" (VOCABULARY) has stored details and learners who studied it; the vocabulary library has 1 item at level N5
    // @I GET /manager/lessons?courseId=1&skill=VOCABULARY&edit=10
    // @E Return: modalOpen=true, modalEditing=true, editingLessonStudied=true, modalTitle="Sửa bài học Từ vựng", librarySupported=true, libraryItems size 1, libraryLevel="N5", libraryTab="library"; form built from the stored details
    @Test
    @DisplayName("UTC_MLC_013 edit modal of a vocabulary lesson")
    void UTC_MLC_013() throws Exception {
        LessonRow lesson = row(10, "Từ vựng 1", "Chapter 1", "VOCABULARY");
        LessonDetail detail = new LessonDetail(10, "VOCABULARY", null, null, null, "{}");
        when(detailService.findDetail(10L)).thenReturn(Optional.of(detail));
        when(detailService.supportsLibrary(SkillTypeEnum.VOCABULARY)).thenReturn(true);
        when(detailService.findLibrary(SkillTypeEnum.VOCABULARY, "N5", null))
                .thenReturn(List.of(new LibraryItem(1, "学生", "がくせい", "N5", "", "がくせい", "học sinh", "", "")));
        when(lessonService.hasLearnersStudied(10L)).thenReturn(true);
        MvcResult r = mvc.perform(get("/manager/lessons").param("courseId", "1").param("skill", "VOCABULARY").param("edit", "10"))
                .andExpect(view().name(VIEW)).andReturn();
        assertThat(model(r)).containsEntry("modalOpen", true).containsEntry("modalEditing", true).containsEntry("editingLessonStudied", true)
                .containsEntry("modalTitle", "Sửa bài học Từ vựng").containsEntry("librarySupported", true)
                .containsEntry("libraryLevel", "N5").containsEntry("libraryTab", "library");
        assertThat((List<?>) model(r).get("libraryItems")).hasSize(1);
        verify(detailService).buildForm(SkillTypeEnum.VOCABULARY, null, lesson, detail);
    }

    // @G workspace(courseId, skill, search, filters, edit, modal, tab, entryId, q, level, sectionName, detailId, sort, Model, HttpServletRequest, draftChapterNames)
    // @T Normal
    // @P Lesson #13 "Ôn tập" has no skill, content "Nội dung ôn", section "Chapter 2"
    // @I GET /manager/lessons?courseId=1&edit=13
    // @E Return: otherMode=true, librarySupported=false; form = {title: "Ôn tập", content: "Nội dung ôn", durationMinutes: 30, freePreview: false, sectionName: "Chapter 2"}; lesson details are not read
    @Test
    @DisplayName("UTC_MLC_014 edit modal of an Other lesson")
    void UTC_MLC_014() throws Exception {
        add(13, "Ôn tập", null, "Nội dung ôn", "Chapter 2", null);
        MvcResult r = mvc.perform(get("/manager/lessons").param("courseId", "1").param("edit", "13")).andExpect(view().name(VIEW)).andReturn();
        assertThat(model(r)).containsEntry("otherMode", true).containsEntry("librarySupported", false);
        assertThat(model(r).get("form")).isEqualTo(m("title", "Ôn tập", "content", "Nội dung ôn", "durationMinutes", 30,
                "freePreview", false, "sectionName", "Chapter 2"));
        verify(detailService, never()).findDetail(anyLong());
    }

    // @G workspace(courseId, skill, search, filters, edit, modal, tab, entryId, q, level, sectionName, detailId, sort, Model, HttpServletRequest, draftChapterNames)
    // @T Abnormal
    // @P The kanji library is supported but reading it throws DataAccessException
    // @I GET /manager/lessons?courseId=1&skill=KANJI&modal=new&sectionName="  Chapter 5 "
    // @E Return: modalOpen=true, modalEditing=false, modalTitle="Thêm bài học Hán tự", libraryError="Không đọc được thư viện Hán tự.", libraryTab="create", form.sectionName="Chapter 5"
    @Test
    @DisplayName("UTC_MLC_015 new lesson modal when library fails")
    @SuppressWarnings("unchecked")
    void UTC_MLC_015() throws Exception {
        when(detailService.supportsLibrary(SkillTypeEnum.KANJI)).thenReturn(true);
        when(detailService.findLibrary(any(), any(), any())).thenThrow(dbDown());
        MvcResult r = mvc.perform(get("/manager/lessons").param("courseId", "1").param("skill", "KANJI").param("modal", "new")
                .param("sectionName", "  Chapter 5 ")).andExpect(view().name(VIEW)).andReturn();
        assertThat(model(r)).containsEntry("modalOpen", true).containsEntry("modalEditing", false)
                .containsEntry("modalTitle", "Thêm bài học Hán tự").containsEntry("libraryError", "Không đọc được thư viện Hán tự.")
                .containsEntry("libraryTab", "create").containsEntry("requestedSectionName", "Chapter 5");
        assertThat((Map<String, Object>) model(r).get("form")).containsEntry("sectionName", "Chapter 5");
    }

    // @G workspace(courseId, skill, search, filters, edit, modal, tab, entryId, q, level, sectionName, detailId, sort, Model, HttpServletRequest, draftChapterNames)
    // @T Normal
    // @P Course #1 lessons are in "Chưa phân chương" and "Chapter 2"
    // @I GET /manager/lessons?courseId=1&skill=VOCABULARY&modal=new (no sectionName)
    // @E Return: form.sectionName = "Chapter 2" (first named chapter)
    @Test
    @DisplayName("UTC_MLC_016 new lesson modal defaults to first chapter")
    @SuppressWarnings("unchecked")
    void UTC_MLC_016() throws Exception {
        row(10, "Bài 1", null, "VOCABULARY");
        row(11, "Bài 2", "Chapter 2", "VOCABULARY");
        MvcResult r = mvc.perform(get("/manager/lessons").param("courseId", "1").param("skill", "VOCABULARY").param("modal", "new"))
                .andReturn();
        assertThat((Map<String, Object>) model(r).get("form")).containsEntry("sectionName", "Chapter 2");
    }

    // @G workspace(courseId, skill, search, filters, edit, modal, tab, entryId, q, level, sectionName, detailId, sort, Model, HttpServletRequest, draftChapterNames)
    // @T Normal
    // @P A previous save failed and left flash retainedForm={title: "Bài lỗi"}; the grammar library has 1 item
    // @I GET /manager/lessons?courseId=1&skill=GRAMMAR&modal=new&tab=create&level=N4&q=たい with the flash
    // @E Return: form.title="Bài lỗi" (merged from retainedForm); library searched with level N4 and query "たい"; libraryLevel="N4", libraryQuery="たい", libraryTab="create"
    @Test
    @DisplayName("UTC_MLC_017 new lesson modal keeps failed input")
    @SuppressWarnings("unchecked")
    void UTC_MLC_017() throws Exception {
        when(detailService.supportsLibrary(SkillTypeEnum.GRAMMAR)).thenReturn(true);
        when(detailService.findLibrary(SkillTypeEnum.GRAMMAR, "N4", "たい"))
                .thenReturn(List.of(new LibraryItem(3, "〜たい", "", "N4", "", "", "muốn", "", "")));
        MvcResult r = mvc.perform(get("/manager/lessons").param("courseId", "1").param("skill", "GRAMMAR").param("modal", "new")
                .param("tab", "create").param("level", "N4").param("q", "たい").flashAttr("retainedForm", Map.of("title", "Bài lỗi")))
                .andReturn();
        assertThat((Map<String, Object>) model(r).get("form")).containsEntry("title", "Bài lỗi");
        assertThat(model(r)).containsEntry("libraryLevel", "N4").containsEntry("libraryQuery", "たい").containsEntry("libraryTab", "create");
    }

    // @G workspace(courseId, skill, search, filters, edit, modal, tab, entryId, q, level, sectionName, detailId, sort, Model, HttpServletRequest, draftChapterNames)
    // @T Abnormal
    // @P Lesson #10 is in the course list but reading it by id throws DataAccessException
    // @I GET /manager/lessons?courseId=1&edit=10
    // @E Return: view manager-lessons; modalOpen=false, editingLesson=null, form={}
    // @E Log Message: "Could not read lesson 10"
    @Test
    @DisplayName("UTC_MLC_018 edit lesson that cannot be read")
    void UTC_MLC_018() throws Exception {
        row(10, "Từ vựng 1", "Chapter 1", "VOCABULARY");
        when(lessonService.findLesson(10L)).thenThrow(dbDown());
        MvcResult r = mvc.perform(get("/manager/lessons").param("courseId", "1").param("edit", "10")).andExpect(view().name(VIEW)).andReturn();
        assertThat(model(r)).containsEntry("modalOpen", false).containsEntry("editingLesson", null).containsEntry("form", Map.of());
    }

    // ───────────── detail modal / library cards ─────────────

    // @G detailModalFragment(Long lessonId, Long id, Long courseId, Model)
    // @T Boundary
    // @P N/A
    // @I (1) GET /manager/lessons/detail-modal (no id); (2) GET /manager/lessons/detail-modal?id=10 (no courseId) for lesson #10 of course #1
    // @E Return: fragment lessonDetailContainer; (1) lessonStudyViews=[]; (2) one study view, selectedCourseId=1 (from the lesson), courseLevel="N5", openDetailId=10
    @Test
    @DisplayName("UTC_MLC_068 detail modal by query id")
    void UTC_MLC_068() throws Exception {
        row(10, "Từ vựng 1", "Chapter 1", "VOCABULARY");
        mvc.perform(get("/manager/lessons/detail-modal")).andExpect(view().name(FRAGMENT))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.model().attribute("lessonStudyViews", List.of()));
        MvcResult r = mvc.perform(get("/manager/lessons/detail-modal").param("id", "10")).andExpect(view().name(FRAGMENT)).andReturn();
        assertThat((List<?>) model(r).get("lessonStudyViews")).hasSize(1);
        assertThat(model(r)).containsEntry("selectedCourseId", 1L).containsEntry("courseLevel", "N5").containsEntry("openDetailId", 10L);
    }

    // @G kanjiLibraryCard(long entryId) / grammarLibraryCard(long entryId)
    // @T Abnormal
    // @P (1) Reading kanji entry #5 throws DataAccessException; (2) grammar entry #6 does not exist
    // @I (1) GET /manager/lessons/library/kanji/5; (2) GET /manager/lessons/library/grammar/6
    // @E Return: (1) HTTP 500; (2) HTTP 404
    // @E Log Message: "Could not read kanji library entry 5"
    @Test
    @DisplayName("UTC_MLC_089 library card errors")
    void UTC_MLC_089() throws Exception {
        when(detailService.findKanjiLibraryCard(5L)).thenThrow(dbDown());
        when(detailService.findGrammarLibraryCard(6L)).thenReturn(Optional.empty());
        mvc.perform(get("/manager/lessons/library/kanji/5")).andExpect(status().isInternalServerError());
        mvc.perform(get("/manager/lessons/library/grammar/6")).andExpect(status().isNotFound());
    }

    // ───────────── flashcard form from a lesson ─────────────

    // @G newFlashcardFromLesson(Long lessonId, Model)
    // @T Normal
    // @P Lesson #12 (VOCABULARY); its detail form uses the old list fields: word=[学生, "", 先生], wordReading=[がくせい], wordMeaning=[học sinh, x, ""]
    // @I GET /manager/lessons/flashcard/new?lessonId=12
    // @E Return: cards 学生/がくせい/học sinh and 先生/""/先生 (meaning falls back to the word)
    @Test
    @DisplayName("UTC_MLC_092 flashcards from vocabulary word lists")
    void UTC_MLC_092() throws Exception {
        row(12, "Từ vựng 1", "Chapter 1", "VOCABULARY");
        when(detailService.buildForm(eq(SkillTypeEnum.VOCABULARY), any(), any(), any())).thenReturn(m(
                "word", List.of("学生", "", "先生"), "wordReading", List.of("がくせい"), "wordMeaning", List.of("học sinh", "x", "")));
        List<ManagerFlashcardSetCardForm> cards = flashcardForm(12).getCards();
        assertThat(cards).extracting("vocabulary", "reading", "meaning")
                .containsExactly(org.assertj.core.groups.Tuple.tuple("学生", "がくせい", "học sinh"),
                        org.assertj.core.groups.Tuple.tuple("先生", "", "先生"));
    }

    // @G newFlashcardFromLesson(Long lessonId, Model)
    // @T Normal
    // @P Lesson #12 (VOCABULARY); its detail form has single fields word="水", wordReading="みず", wordMeaning="", wordExample="水を飲む"
    // @I GET /manager/lessons/flashcard/new?lessonId=12
    // @E Return: one card 水 / みず / meaning 水 / example 水を飲む
    @Test
    @DisplayName("UTC_MLC_093 flashcard from single vocabulary fields")
    void UTC_MLC_093() throws Exception {
        row(12, "Từ vựng 1", "Chapter 1", "VOCABULARY");
        when(detailService.buildForm(eq(SkillTypeEnum.VOCABULARY), any(), any(), any())).thenReturn(m(
                "word", "水", "wordReading", "みず", "wordMeaning", "", "wordExample", "水を飲む"));
        List<ManagerFlashcardSetCardForm> cards = flashcardForm(12).getCards();
        assertThat(cards).extracting("vocabulary", "reading", "meaning", "exampleSentence")
                .containsExactly(org.assertj.core.groups.Tuple.tuple("水", "みず", "水", "水を飲む"));
    }

    // @G newFlashcardFromLesson(Long lessonId, Model)
    // @T Normal
    // @P Lesson #12 "Từ vựng cũ" (VOCABULARY) has no detail form; content lines "学生（がくせい）: học sinh", "先生(せんせい): giáo viên", "本: sách", "水 — nước", "火 - lửa", "", "木"
    // @I GET /manager/lessons/flashcard/new?lessonId=12
    // @E Return: 6 cards: 学生/がくせい/học sinh, 先生/せんせい/giáo viên, 本//sách, 水//nước, 火//lửa, 木//Từ vựng cũ (lesson title)
    @Test
    @DisplayName("UTC_MLC_094 flashcards parsed from legacy vocabulary content")
    void UTC_MLC_094() throws Exception {
        add(12, "Từ vựng cũ", null, "学生（がくせい）: học sinh\n先生(せんせい): giáo viên\n本: sách\n水 — nước\n火 - lửa\n\n木", "Chapter 1", "VOCABULARY");
        List<ManagerFlashcardSetCardForm> cards = flashcardForm(12).getCards();
        assertThat(cards).extracting("vocabulary").containsExactly("学生", "先生", "本", "水", "火", "木");
        assertThat(cards).extracting("reading").containsExactly("がくせい", "せんせい", "", "", "", "");
        assertThat(cards).extracting("meaning").containsExactly("học sinh", "giáo viên", "sách", "nước", "lửa", "Từ vựng cũ");
    }

    // @G newFlashcardFromLesson(Long lessonId, Model)
    // @T Normal
    // @P Lesson #12 (KANJI); detail form kanjis=[日 (On ニチ, Kun ひ, mặt trời, 4 nét, bộ 日), blank], compounds=[日本/にほん/Nhật Bản, old keys 毎日/まいにち/""]
    // @I GET /manager/lessons/flashcard/new?lessonId=12
    // @E Return: cards 日 (reading "Âm On: ニチ | Âm Kun: ひ", meaning mặt trời, example "Số nét: 4 · Bộ: 日"), 日本/にほん/Nhật Bản, 毎日/まいにち/毎日
    @Test
    @DisplayName("UTC_MLC_095 flashcards from kanji cards and compounds")
    void UTC_MLC_095() throws Exception {
        row(12, "Hán tự 1", "Chapter 1", "KANJI");
        when(detailService.buildForm(eq(SkillTypeEnum.KANJI), any(), any(), any())).thenReturn(m(
                "kanjis", List.of(m("character", "日", "onReading", "ニチ", "kunReading", "ひ", "kanjiMeaning", "mặt trời",
                        "strokeCount", 4, "radical", "日"), m("character", ""), "junk"),
                "compounds", List.of(m("compoundWord", "日本", "compoundReading", "にほん", "compoundMeaning", "Nhật Bản"),
                        m("word", "毎日", "reading", "まいにち", "meaning", ""), m("word", ""))));
        List<ManagerFlashcardSetCardForm> cards = flashcardForm(12).getCards();
        assertThat(cards).extracting("vocabulary", "reading", "meaning", "exampleSentence").containsExactly(
                org.assertj.core.groups.Tuple.tuple("日", "Âm On: ニチ | Âm Kun: ひ", "mặt trời", "Số nét: 4 · Bộ: 日"),
                org.assertj.core.groups.Tuple.tuple("日本", "にほん", "Nhật Bản", null),
                org.assertj.core.groups.Tuple.tuple("毎日", "まいにち", "毎日", null));
    }

    // @G newFlashcardFromLesson(Long lessonId, Model)
    // @T Normal
    // @P Lesson #12 "Hán tự 水" (KANJI); detail form uses old keys: character=水, on_reading=スイ, kun_reading="", meaning="", stroke_count=4
    // @I GET /manager/lessons/flashcard/new?lessonId=12
    // @E Return: one card 水, reading "Âm On: スイ", meaning "Hán tự 水" (lesson title), example "Số nét: 4"
    @Test
    @DisplayName("UTC_MLC_096 flashcard from legacy kanji fields")
    void UTC_MLC_096() throws Exception {
        row(12, "Hán tự 水", "Chapter 1", "KANJI");
        when(detailService.buildForm(eq(SkillTypeEnum.KANJI), any(), any(), any())).thenReturn(m(
                "character", "水", "on_reading", "スイ", "kun_reading", "", "meaning", "", "stroke_count", 4));
        List<ManagerFlashcardSetCardForm> cards = flashcardForm(12).getCards();
        assertThat(cards).extracting("vocabulary", "reading", "meaning", "exampleSentence")
                .containsExactly(org.assertj.core.groups.Tuple.tuple("水", "Âm On: スイ", "Hán tự 水", "Số nét: 4"));
    }

    // @G newFlashcardFromLesson(Long lessonId, Model)
    // @T Normal
    // @P Lesson #12 "Hán tự cũ" (KANJI) has an empty detail form and content "火 — lửa"; lesson #13 "Hán tự cũ 2" has content "木 - cây"
    // @I GET /manager/lessons/flashcard/new?lessonId=12, then lessonId=13
    // @E Return: lesson #12 → one card 火/lửa; lesson #13 → one card 木/cây
    @Test
    @DisplayName("UTC_MLC_097 flashcard parsed from legacy kanji content")
    void UTC_MLC_097() throws Exception {
        add(12, "Hán tự cũ", null, "火 — lửa", "Chapter 1", "KANJI");
        add(13, "Hán tự cũ 2", null, "木 - cây", "Chapter 1", "KANJI");
        assertThat(flashcardForm(12).getCards()).extracting("vocabulary", "meaning")
                .containsExactly(org.assertj.core.groups.Tuple.tuple("火", "lửa"));
        assertThat(flashcardForm(13).getCards()).extracting("vocabulary", "meaning")
                .containsExactly(org.assertj.core.groups.Tuple.tuple("木", "cây"));
    }

    // @G newFlashcardFromLesson(Long lessonId, Model)
    // @T Normal
    // @P Lesson #12 (GRAMMAR); detail form grammars=[〜たい (muốn, description "Mong muốn", examples 食べたい/Muốn ăn and old keys 行きたい), blank pattern]
    // @I GET /manager/lessons/flashcard/new?lessonId=12
    // @E Return: one card 〜たい, reading "Mong muốn", meaning "muốn", example "食べたい (Muốn ăn)\n行きたい"; the blank pattern is skipped
    @Test
    @DisplayName("UTC_MLC_098 flashcards from grammar cards")
    void UTC_MLC_098() throws Exception {
        row(12, "Ngữ pháp 1", "Chapter 1", "GRAMMAR");
        when(detailService.buildForm(eq(SkillTypeEnum.GRAMMAR), any(), any(), any())).thenReturn(m(
                "grammars", List.of(m("pattern", "〜たい", "meaning", "muốn", "description", "Mong muốn", "examples", List.of(
                        m("exampleJp", "食べたい", "exampleVi", "Muốn ăn"), m("example_jp", "行きたい", "example_vi", ""),
                        m("exampleJp", ""), "junk")), m("pattern", "", "meaning", ""))));
        List<ManagerFlashcardSetCardForm> cards = flashcardForm(12).getCards();
        assertThat(cards).extracting("vocabulary", "reading", "meaning", "exampleSentence")
                .containsExactly(org.assertj.core.groups.Tuple.tuple("〜たい", "Mong muốn", "muốn", "食べたい (Muốn ăn)\n行きたい"));
    }

    // @G newFlashcardFromLesson(Long lessonId, Model)
    // @T Boundary
    // @P Lesson #12 "Ngữ pháp 〜ので" (GRAMMAR, description "Diễn tả lý do"); detail form has one old-style grammar with blank pattern and meaning, usage_note "Dùng sau thể thường"
    // @I GET /manager/lessons/flashcard/new?lessonId=12
    // @E Return: one card titled with the lesson name "Ngữ pháp 〜ので", reading "Dùng sau thể thường", meaning "Diễn tả lý do" (lesson description)
    @Test
    @DisplayName("UTC_MLC_099 flashcard from single grammar without pattern")
    void UTC_MLC_099() throws Exception {
        add(12, "Ngữ pháp 〜ので", "Diễn tả lý do", null, "Chapter 1", "GRAMMAR");
        when(detailService.buildForm(eq(SkillTypeEnum.GRAMMAR), any(), any(), any())).thenReturn(m(
                "pattern", "", "meaning", "", "usage_note", "Dùng sau thể thường"));
        assertThat(flashcardForm(12).getCards()).extracting("vocabulary", "reading", "meaning")
                .containsExactly(org.assertj.core.groups.Tuple.tuple("Ngữ pháp 〜ので", "Dùng sau thể thường", "Diễn tả lý do"));
    }

    // @G newFlashcardFromLesson(Long lessonId, Model)
    // @T Boundary
    // @P Lesson #12 has a blank title, skill GRAMMAR, empty detail form and content "〜ので — vì"
    // @I GET /manager/lessons/flashcard/new?lessonId=12
    // @E Return: deck name is not set; one card 〜ので / vì taken from the content
    @Test
    @DisplayName("UTC_MLC_100 flashcard parsed from legacy grammar content")
    void UTC_MLC_100() throws Exception {
        add(12, " ", null, "〜ので — vì", "Chapter 1", "GRAMMAR");
        ManagerFlashcardSetForm form = flashcardForm(12);
        assertThat(form.getDeckName()).isNull();
        assertThat(form.getCards()).extracting("vocabulary", "meaning").containsExactly(org.assertj.core.groups.Tuple.tuple("〜ので", "vì"));
    }

    // @G newFlashcardFromLesson(Long lessonId, Model)
    // @T Normal
    // @P Lesson #14 (READING) already has flashcards " 読む " (no reading, blank meaning) and " " (blank word)
    // @I GET /manager/lessons/flashcard/new?lessonId=14
    // @E Return: one card 読む / "" / 読む / "" copied from the stored flashcards; the blank one is skipped
    @Test
    @DisplayName("UTC_MLC_101 flashcards copied from stored lesson flashcards")
    void UTC_MLC_101() throws Exception {
        row(14, "Đọc 1", "Chapter 1", "READING");
        when(flashcards.findByLessonId(14L)).thenReturn(List.of(Flashcard.builder().vocabulary(" 読む ").meaning(" ").build(),
                Flashcard.builder().vocabulary(" ").build()));
        assertThat(flashcardForm(14).getCards()).extracting("vocabulary", "reading", "meaning", "exampleSentence")
                .containsExactly(org.assertj.core.groups.Tuple.tuple("読む", "", "読む", ""));
    }

    // @G newFlashcardFromLesson(Long lessonId, Model)
    // @T Boundary
    // @P Lesson #14 "Đọc 1" (READING) has no description, content "Nội dung bài", no stored flashcards
    // @I GET /manager/lessons/flashcard/new?lessonId=14
    // @E Return: one fallback card with vocabulary "Đọc 1" and meaning "Nội dung bài"
    @Test
    @DisplayName("UTC_MLC_102 fallback flashcard from lesson content")
    void UTC_MLC_102() throws Exception {
        add(14, "Đọc 1", null, "Nội dung bài", "Chapter 1", "READING");
        assertThat(flashcardForm(14).getCards()).extracting("vocabulary", "meaning")
                .containsExactly(org.assertj.core.groups.Tuple.tuple("Đọc 1", "Nội dung bài"));
    }

    // @G newFlashcardFromLesson(Long lessonId, Model)
    // @T Abnormal
    // @P Lesson #12 "Bài 5" (VOCABULARY, description "Mô tả"); reading its details, building its form and reading stored flashcards all throw
    // @I GET /manager/lessons/flashcard/new?lessonId=12
    // @E Return: view manager-flashcard-create; one fallback card "Bài 5" / "Mô tả"
    // @E Log Message: "Could not read lesson detail for flashcard prefill (lessonId=12)"
    @Test
    @DisplayName("UTC_MLC_103 flashcard form when lesson data fails")
    void UTC_MLC_103() throws Exception {
        add(12, "Bài 5", "Mô tả", null, "Chapter 1", "VOCABULARY");
        when(detailService.findDetail(12L)).thenThrow(new IllegalStateException("broken"));
        when(detailService.buildForm(any(), any(), any(), any())).thenThrow(new IllegalStateException("broken"));
        when(flashcards.findByLessonId(12L)).thenThrow(new IllegalStateException("broken"));
        assertThat(flashcardForm(12).getCards()).extracting("vocabulary", "meaning")
                .containsExactly(org.assertj.core.groups.Tuple.tuple("Bài 5", "Mô tả"));
    }

    // @G newFlashcardFromLesson(Long lessonId, Model)
    // @T Abnormal
    // @P Reading lesson #12 throws DataAccessException; the lesson list has lesson #12 without a title
    // @I GET /manager/lessons/flashcard/new?lessonId=12
    // @E Return: view manager-flashcard-create; form lessonId=12 with no deck name; lessonTitles={12: "Bài học #12"}
    @Test
    @DisplayName("UTC_MLC_104 flashcard form when lesson cannot be read")
    void UTC_MLC_104() throws Exception {
        when(lessonService.findLesson(12L)).thenThrow(dbDown());
        when(managerFlashcardService.findLessons()).thenReturn(List.of(Fx.lesson(12, null)));
        MvcResult r = mvc.perform(get("/manager/lessons/flashcard/new").param("lessonId", "12")).andExpect(view().name(FLASHCARD_VIEW))
                .andReturn();
        ManagerFlashcardSetForm form = (ManagerFlashcardSetForm) model(r).get("flashcardSetForm");
        assertThat(form.getLessonId()).isEqualTo(12L);
        assertThat(form.getDeckName()).isNull();
        assertThat(model(r).get("lessonTitles")).isEqualTo(Map.of(12L, "Bài học #12"));
    }

    // @G newQuizFromLesson(Long lessonId, Model)
    // @T Abnormal
    // @P Reading lesson #12 throws DataAccessException; reading lesson groups throws DataAccessException
    // @I GET /manager/lessons/quiz/new?lessonId=12
    // @E Return: view pages/manager/quiz/form; quizForm lessonId=12, no title, status PUBLISHED, passingScore 80; lessonGroups={}, statuses=[DRAFT, PUBLISHED, ARCHIVED], isEdit=false
    // @E Log Message: "Could not load options for quiz prefill form"
    @Test
    @DisplayName("UTC_MLC_107 quiz form when data cannot be read")
    void UTC_MLC_107() throws Exception {
        when(lessonService.findLesson(12L)).thenThrow(dbDown());
        when(managerQuizService.lessonGroups()).thenThrow(dbDown());
        MvcResult r = mvc.perform(get("/manager/lessons/quiz/new").param("lessonId", "12")).andExpect(view().name("pages/manager/quiz/form"))
                .andReturn();
        ManagerQuizForm form = (ManagerQuizForm) model(r).get("quizForm");
        assertThat(form.getLessonId()).isEqualTo(12L);
        assertThat(form.getTitle()).isNull();
        assertThat(form.getStatus()).isEqualTo("PUBLISHED");
        assertThat(form.getPassingScore()).isEqualTo(80);
        assertThat(model(r)).containsEntry("lessonGroups", Map.of()).containsEntry("statuses", List.of("DRAFT", "PUBLISHED", "ARCHIVED"))
                .containsEntry("isEdit", false);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"", "0", "-5", "1.5", "1e2", "abc", "361", "1", "360"})
    void durationOnCreateAndEditForBothForms(String raw) throws Exception {
        row(10, "Từ", "Chapter 1", "VOCABULARY");
        row(13, "Ôn tập", "Chapter 1", null);
        boolean valid = raw.equals("1") || raw.equals("360");
        for (String skill : List.of("VOCABULARY", "OTHER")) {
            String path = skill.equals("OTHER") ? "/13" : "/10";
            for (String suffix : List.of("", path)) {
                MvcResult result = mvc.perform(post("/manager/lessons" + suffix)
                        .param("courseId", "1").param("skillType", skill).param("title", "Ôn bài")
                        .param("sectionName", "Chapter 1").param("word", "学生").param("durationMinutes", raw))
                        .andReturn();
                if (valid) {
                    assertThat((Map<String, Object>) result.getFlashMap()).containsKey("lessonSuccess");
                } else {
                    assertThat((Map<String, Object>) result.getFlashMap()).containsEntry("lessonError", "Thời lượng phải là số nguyên từ 1 đến 360 phút.");
                    assertThat(retained(result)).containsEntry("durationMinutes", raw).containsEntry("title", "Ôn bài");
                }
            }
        }
        var mode = org.mockito.Mockito.times(valid ? 1 : 0);
        verify(lessonService, mode).create(anyLong(), any());
        verify(lessonService, mode).update(anyLong(), any());
        verify(lessonService, mode).createOther(anyLong(), any());
        verify(lessonService, mode).updateOther(anyLong(), any());
    }
}
