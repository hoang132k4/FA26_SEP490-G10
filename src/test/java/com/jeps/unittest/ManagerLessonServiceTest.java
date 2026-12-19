package com.jeps.unittest;

import com.jeps.common.constants.LessonStatusEnum;
import com.jeps.modules.manager.courses.dto.CourseOption;
import com.jeps.modules.manager.courses.repository.CourseExamRepository;
import com.jeps.modules.manager.courses.service.CourseService;
import com.jeps.modules.manager.lessons.dto.LessonDtos.LessonInput;
import com.jeps.modules.manager.lessons.dto.LessonDtos.LessonRow;
import com.jeps.modules.manager.lessons.repository.LessonRepository;
import com.jeps.modules.manager.lessons.repository.LessonRepository.ExamLessonLink;
import com.jeps.modules.manager.lessons.service.LessonService;
import com.jeps.modules.manager.lessons.service.LessonService.ChapterMoveResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Report 5.1 – sheet ManagerLessonService (manager LessonService). */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ManagerLessonServiceTest {

    @Mock LessonRepository repo;
    @Mock CourseService courseService;
    @Mock CourseExamRepository examRepo;
    LessonService service;

    /** In-memory lessons of course 1, in course order. */
    final List<LessonRow> rows = new ArrayList<>();
    final List<ExamLessonLink> links = new ArrayList<>();

    @BeforeEach
    void setUp() {
        service = new LessonService(repo, courseService);
        service.setCourseExamRepository(examRepo);
        when(courseService.findCourse(anyLong())).thenReturn(Optional.empty());
        when(courseService.findCourse(1L)).thenReturn(Optional.of(course()));
        when(repo.findByCourse(1L)).thenAnswer(i -> List.copyOf(rows));
        when(repo.findExamLessons(1L)).thenAnswer(i -> List.copyOf(links));
        when(repo.findById(anyLong())).thenAnswer(i -> rows.stream().filter(r -> r.id() == i.<Long>getArgument(0)).findFirst());
        when(repo.nextOrderIndex(1L)).thenReturn(3);
        when(repo.insert(eq(1L), any(), anyInt())).thenReturn(100L);
    }

    private static CourseOption course() {
        return new CourseOption(1L, "N5 Online Course", "JEPS-N5-0001", "N5", "DRAFT", 0, null, null, null, 500000.0, null, 90,
                null, false);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"MIDTERM", "FINAL"})
    void examLessonsCanOnlyBeRemovedByUnassigning(String type) {
        row(10, "Thi", "EXAM", 60);
        links.add(new ExamLessonLink(10L, 77L, type));
        assertThatThrownBy(() -> service.delete(10L)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Hãy dùng nút Gỡ đề để bỏ bài thi khỏi khóa học.");
        verify(repo, never()).delete(anyLong());
    }

    private LessonRow row(long id, String section, String skill, Integer minutes) {
        LessonRow r = new LessonRow(id, 1L, rows.size() + 1, "Lesson " + id, null, null, section, minutes, false,
                LessonStatusEnum.INACTIVE, skill);
        rows.add(r);
        return r;
    }

    private static LessonInput input(String title, String section, String skill, Integer duration) {
        return new LessonInput(title, section, null, null, skill, null, null, duration, false);
    }

    private LessonInput inserted() {
        ArgumentCaptor<LessonInput> c = ArgumentCaptor.forClass(LessonInput.class);
        verify(repo).insert(eq(1L), c.capture(), anyInt());
        return c.getValue();
    }

    @SuppressWarnings("unchecked")
    private List<Long> lastOrder() {
        ArgumentCaptor<List<Long>> c = ArgumentCaptor.forClass(List.class);
        verify(repo, org.mockito.Mockito.atLeastOnce()).batchUpdateOrders(c.capture());
        return c.getValue();
    }

    /** Chapters C1..Cn, each with one 30-minute vocabulary lesson (ids 11, 12, ...). */
    private void chapters(String... names) {
        long id = 11;
        for (String n : names) row(id++, n, "VOCABULARY", 30);
    }

    // ---------- create ----------

    @Test
    @DisplayName("UTC_MLS_001 create")
    void UTC_MLS_001() {
        assertThat(service.create(1L, input("  Lesson 1  ", "Chapter 1", "VOCABULARY", 30))).isEqualTo(100L);
        LessonInput in = inserted();
        assertThat(in.title()).isEqualTo("Lesson 1");
        assertThat(in.status()).isEqualTo("INACTIVE");
        verify(repo).insert(eq(1L), any(), eq(3));
    }

    @Test
    @DisplayName("UTC_MLS_002 blank title")
    void UTC_MLS_002() {
        assertThatThrownBy(() -> service.create(1L, input("   ", "Chapter 1", "VOCABULARY", 30)))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Vui lòng nhập tên bài học.");
    }

    // ---------- update ----------

    @Test
    @DisplayName("UTC_MLS_003 update")
    void UTC_MLS_003() {
        rows.add(new LessonRow(10, 1L, 1, "Old Title", null, null, "Chapter 1", 30, false, LessonStatusEnum.ACTIVE, "VOCABULARY"));
        service.update(10L, input("Updated Title", "Chapter 2", "KANJI", 45));
        ArgumentCaptor<LessonInput> c = ArgumentCaptor.forClass(LessonInput.class);
        verify(repo).update(eq(10L), c.capture(), eq(1));
        assertThat(c.getValue().title()).isEqualTo("Updated Title");
        assertThat(c.getValue().sectionName()).isEqualTo("Chapter 2");
        assertThat(c.getValue().skill()).isEqualTo("KANJI");
    }

    @Test
    @DisplayName("UTC_MLS_004 update missing")
    void UTC_MLS_004() {
        assertThatThrownBy(() -> service.update(999999L, input("Updated Title", "Chapter 1", "VOCABULARY", 30)))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Không tìm thấy bài học cần thao tác.");
    }

    // ---------- delete ----------

    @Test
    @DisplayName("UTC_MLS_005 delete")
    void UTC_MLS_005() {
        row(10, "Chapter 1", "VOCABULARY", 30);
        when(repo.hasLearnersStudied(10L)).thenReturn(false);
        service.delete(10L);
        verify(repo).delete(10L);
    }

    @Test
    @DisplayName("UTC_MLS_006 delete studied lesson")
    void UTC_MLS_006() {
        row(10, "Chapter 1", "VOCABULARY", 30);
        when(repo.hasLearnersStudied(10L)).thenReturn(true);
        assertThatThrownBy(() -> service.delete(10L)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Bài học này đã có học viên học, không thể xóa!");
        verify(repo, never()).delete(anyLong());
    }

    // ---------- changeStatus ----------

    @Test
    @DisplayName("UTC_MLS_007 activate")
    void UTC_MLS_007() {
        row(10, "Chapter 1", "VOCABULARY", 30);
        assertThat(service.changeStatus(10L, LessonStatusEnum.ACTIVE, false)).isEqualTo(LessonStatusEnum.ACTIVE);
        verify(repo).updateStatus(10L, LessonStatusEnum.ACTIVE);
    }

    @Test
    @DisplayName("UTC_MLS_008 status of missing lesson")
    void UTC_MLS_008() {
        assertThatThrownBy(() -> service.changeStatus(999999L, LessonStatusEnum.ACTIVE, false)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Không tìm thấy bài học cần thao tác.");
    }

    // ---------- saveOrder ----------

    private void vocabLessons() {
        row(10, "Chapter 1", "VOCABULARY", 30);
        row(11, "Chapter 1", "VOCABULARY", 30);
        row(12, "Chapter 1", "VOCABULARY", 30);
        when(repo.findIdsInOrder(1L, "VOCABULARY")).thenReturn(List.of(10L, 11L, 12L));
    }

    @Test
    @DisplayName("UTC_MLS_009 save order")
    void UTC_MLS_009() {
        vocabLessons();
        service.saveOrder(1L, "VOCABULARY", List.of(12L, 10L, 11L));
        verify(repo).batchUpdateOrders(List.of(12L, 10L, 11L));
    }

    @Test
    @DisplayName("UTC_MLS_010 missing lesson in order")
    void UTC_MLS_010() {
        vocabLessons();
        assertThatThrownBy(() -> service.saveOrder(1L, "VOCABULARY", List.of(10L, 11L))).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Danh sách bài học đã thay đổi trong lúc sắp xếp. Vui lòng tải lại trang rồi thử lại.");
        verify(repo, never()).batchUpdateOrders(anyList());
    }

    // ---------- reads ----------

    @Test
    @DisplayName("UTC_MLS_011 find lessons")
    void UTC_MLS_011() {
        chapters("C1", "C2", "C3");
        assertThat(service.findLessons(1L)).hasSize(3);
    }

    @Test
    @DisplayName("UTC_MLS_012 find lesson")
    void UTC_MLS_012() {
        LessonRow r = row(10, "Chapter 1", "VOCABULARY", 30);
        assertThat(service.findLesson(10L)).contains(r);
        assertThat(service.findLesson(999999L)).isEmpty();
    }

    @Test
    @DisplayName("UTC_MLS_013 lessons with flashcards")
    void UTC_MLS_013() {
        when(repo.findLessonIdsWithFlashcards(List.of(10L, 11L))).thenReturn(Set.of(10L));
        assertThat(service.findLessonIdsWithFlashcards(List.of(10L, 11L))).containsExactly(10L);
    }

    @Test
    @DisplayName("UTC_MLS_014 lessons with exercises")
    void UTC_MLS_014() {
        when(repo.findLessonIdsWithExercises(List.of(10L, 11L))).thenReturn(Set.of(11L));
        assertThat(service.findLessonIdsWithExercises(List.of(10L, 11L))).containsExactly(11L);
    }

    @Test
    @DisplayName("UTC_MLS_015 has learners studied")
    void UTC_MLS_015() {
        when(repo.hasLearnersStudied(10L)).thenReturn(true);
        when(repo.hasLearnersStudied(11L)).thenReturn(false);
        assertThat(service.hasLearnersStudied(10L)).isTrue();
        assertThat(service.hasLearnersStudied(11L)).isFalse();
    }

    @Test
    @DisplayName("UTC_MLS_016 studied lesson ids")
    void UTC_MLS_016() {
        when(repo.findStudiedLessonIds(1L, List.of(10L, 11L))).thenReturn(Set.of(10L));
        assertThat(service.findStudiedLessonIds(1L, List.of(10L, 11L))).containsExactly(10L);
    }

    // ---------- createOther / updateOther ----------

    @Test
    @DisplayName("UTC_MLS_017 create other")
    void UTC_MLS_017() {
        when(repo.insert(eq(1L), any(), anyInt())).thenReturn(101L);
        assertThat(service.createOther(1L, input("Midterm Exam", "Chapter 1", null, 45))).isEqualTo(101L);
        LessonInput in = inserted();
        assertThat(in.skill()).isNull();
        assertThat(in.status()).isEqualTo("INACTIVE");
    }

    @Test
    @DisplayName("UTC_MLS_018 create other duplicate")
    void UTC_MLS_018() {
        rows.add(new LessonRow(10, 1L, 1, "Midterm Exam", null, null, "Chapter 1", 45, false, LessonStatusEnum.ACTIVE, null));
        assertThatThrownBy(() -> service.createOther(1L, input("Midterm Exam", "Chapter 1", null, 45)))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Tên bài học “Midterm Exam” đã tồn tại trong chương này.");
    }

    @Test
    @DisplayName("UTC_MLS_019 update other")
    void UTC_MLS_019() {
        row(10, "Chapter 1", null, 30);
        service.updateOther(10L, input("Updated Other", "Chapter 1", null, 60));
        ArgumentCaptor<LessonInput> c = ArgumentCaptor.forClass(LessonInput.class);
        verify(repo).update(eq(10L), c.capture(), eq(1));
        assertThat(c.getValue().title()).isEqualTo("Updated Other");
        assertThat(c.getValue().durationMinutes()).isEqualTo(60);
    }

    @Test
    @DisplayName("UTC_MLS_020 update other on skill lesson")
    void UTC_MLS_020() {
        row(10, "Chapter 1", "VOCABULARY", 30);
        assertThatThrownBy(() -> service.updateOther(10L, input("Updated", "Chapter 1", null, 30)))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Bài học này không thuộc cột Khác.");
    }

    // ---------- sections ----------

    @Test
    @DisplayName("UTC_MLS_021 rename section")
    void UTC_MLS_021() {
        row(10, "Chapter 1", "VOCABULARY", 30);
        service.renameSection(1L, "Chapter 1", "Chapter 1: Intro");
        verify(repo).renameSection(1L, "Chapter 1", "Chapter 1: Intro");
    }

    @Test
    @DisplayName("UTC_MLS_022 rename in missing course")
    void UTC_MLS_022() {
        assertThatThrownBy(() -> service.renameSection(999999L, "Chapter 1", "New")).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Khóa học đã chọn không còn tồn tại.");
        verify(repo, never()).renameSection(anyLong(), anyString(), anyString());
    }

    @Test
    @DisplayName("UTC_MLS_023 delete section")
    void UTC_MLS_023() {
        row(10, "Chapter 1", "VOCABULARY", 30);
        service.deleteSection(1L, "Chapter 1");
        verify(repo).clearSection(1L, "Chapter 1");
    }

    @Test
    @DisplayName("UTC_MLS_024 delete section in missing course")
    void UTC_MLS_024() {
        assertThatThrownBy(() -> service.deleteSection(999999L, "Chapter 1")).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Khóa học đã chọn không còn tồn tại.");
    }

    // ---------- column moves ----------

    @Test
    @DisplayName("UTC_MLS_025 move down in column")
    void UTC_MLS_025() {
        row(10, "Chapter 1", "VOCABULARY", 30);
        row(11, "Chapter 1", "KANJI", 30);
        assertThat(service.moveInColumn(10L, 1, "Chapter 1", "VOCABULARY,KANJI")).isTrue();
        verify(repo).batchUpdateOrders(List.of(11L, 10L));
    }

    @Test
    @DisplayName("UTC_MLS_026 move missing lesson")
    void UTC_MLS_026() {
        assertThatThrownBy(() -> service.moveInColumn(999999L, 1, "Chapter 1", "VOCABULARY"))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Không tìm thấy bài học cần thao tác.");
    }

    @Test
    @DisplayName("UTC_MLS_027 reorder column")
    void UTC_MLS_027() {
        row(10, "Chapter 1", "VOCABULARY", 30);
        row(11, "Chapter 1", "KANJI", 30);
        service.reorderInColumn(1L, "Chapter 1", "VOCABULARY,KANJI", List.of(11L, 10L));
        verify(repo).batchUpdateOrders(List.of(11L, 10L));
    }

    @Test
    @DisplayName("UTC_MLS_028 reorder with foreign id")
    void UTC_MLS_028() {
        row(10, "Chapter 1", "VOCABULARY", 30);
        row(11, "Chapter 1", "KANJI", 30);
        assertThatThrownBy(() -> service.reorderInColumn(1L, "Chapter 1", "VOCABULARY,KANJI", List.of(10L, 999L)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Danh sách bài học đã thay đổi trong lúc sắp xếp. Vui lòng tải lại trang rồi thử lại.");
    }

    @Test
    @DisplayName("UTC_MLS_029 move")
    void UTC_MLS_029() {
        row(10, "Chapter 1", "VOCABULARY", 30);
        row(11, "Chapter 1", "VOCABULARY", 30);
        assertThat(service.move(10L, 1)).isTrue();
    }

    // ---------- moveSection ----------

    @Test
    @DisplayName("UTC_MLS_030 move chapter up")
    void UTC_MLS_030() {
        chapters("C1", "C2", "C3");
        ChapterMoveResult r = service.moveSection(1L, "C2", -1);
        assertThat(r.moved()).isTrue();
        assertThat(r.midtermScopeChanged()).isFalse();
        verify(repo).batchUpdateOrders(List.of(12L, 11L, 13L));
    }

    @Test
    @DisplayName("UTC_MLS_031 final chapter fixed")
    void UTC_MLS_031() {
        chapters("C1", "C2");
        row(30, "Bài thi cuối kỳ", null, 60);
        links.add(new ExamLessonLink(30L, 502L, "FINAL"));
        assertThatThrownBy(() -> service.moveSection(1L, "Bài thi cuối kỳ", -1)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Chương bài thi cuối kỳ luôn nằm cuối khóa học, không thể di chuyển.");
    }

    // ---------- addMidtermExam ----------

    private void midtermInsertable() {
        when(repo.insertExamLesson(eq(1L), any(), anyInt(), anyLong())).thenAnswer(i -> {
            LessonInput in = i.getArgument(1);
            rows.add(new LessonRow(900, 1L, rows.size() + 1, in.title(), null, null, in.sectionName(), 30, false,
                    LessonStatusEnum.INACTIVE, null));
            links.add(new ExamLessonLink(900L, i.getArgument(3), "MIDTERM"));
            return 900L;
        });
        when(examRepo.findExamId(1L, CourseExamRepository.MIDTERM)).thenReturn(Optional.of(501L));
    }

    @Test
    @DisplayName("UTC_MLS_032 add midterm")
    void UTC_MLS_032() {
        chapters("C1", "C2", "C3");
        midtermInsertable();
        assertThat(service.addMidtermExam(1L, "C1")).isEqualTo(900L);
        verify(repo).insertExamLesson(eq(1L), any(), anyInt(), eq(501L));
        assertThat(lastOrder()).containsExactly(11L, 900L, 12L, 13L);
    }

    @Test
    @DisplayName("UTC_MLS_033 already has midterm")
    void UTC_MLS_033() {
        chapters("C1", "C2", "C3");
        row(20, CourseService.MIDTERM_CHAPTER, null, 30);
        links.add(new ExamLessonLink(20L, 501L, "MIDTERM"));
        assertThatThrownBy(() -> service.addMidtermExam(1L, "C1")).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Khóa học đã có bài thi giữa kỳ.");
    }
}
