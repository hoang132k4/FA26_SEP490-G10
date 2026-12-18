package com.jeps.unittest;

import com.jeps.modules.quiz.dto.LessonOption;
import com.jeps.modules.quiz.dto.ManagerQuizForm;
import com.jeps.modules.quiz.dto.QuizGenerateForm;
import com.jeps.modules.quiz.dto.QuizOption;
import com.jeps.modules.quiz.dto.QuizQuestionForm;
import com.jeps.modules.quiz.dto.QuizQuestionRow;
import com.jeps.modules.quiz.repository.ManagerQuizRepository;
import com.jeps.modules.quiz.repository.ManagerQuizRepository.QuestionCheck;
import com.jeps.modules.quiz.repository.ManagerQuizRepository.StatusCheck;
import com.jeps.modules.quiz.service.ManagerQuizService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.Page;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.sql.ResultSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Report 5.1 – sheet ManagerQuizService. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ManagerQuizServiceTest {

    @Mock ManagerQuizRepository repository;
    ManagerQuizService service;

    @BeforeEach
    void setUp() {
        service = new ManagerQuizService(repository);
        when(repository.findById(anyLong())).thenReturn(Optional.empty());
        when(repository.findById(5L)).thenReturn(Optional.of(quiz(5, 12L, "DRAFT")));
        when(repository.lessonExists(12L)).thenReturn(true);
    }

    private static QuizOption quiz(long id, Long lessonId, String status) {
        return new QuizOption(id, lessonId, "Bài 1", "Quiz bài 1", 3, 70, status, 3);
    }

    private static ManagerQuizForm form(Long lessonId, String title, Integer passing, String status) {
        ManagerQuizForm f = new ManagerQuizForm();
        f.setLessonId(lessonId);
        f.setTitle(title);
        f.setPassingScore(passing);
        f.setStatus(status);
        return f;
    }

    private static QuizQuestionForm ids(Long... ids) {
        QuizQuestionForm f = new QuizQuestionForm();
        f.setQuestionIds(ids == null ? null : List.of(ids));
        return f;
    }

    private static Map<Long, QuestionCheck> checks(QuestionCheck... rows) {
        Map<Long, QuestionCheck> map = new LinkedHashMap<>();
        for (QuestionCheck row : rows) map.put(row.id(), row);
        return map;
    }

    @Test
    @DisplayName("UTC_MZS_001 search trims filters")
    void UTC_MZS_001() {
        when(repository.search("Quiz 1", "N5", "", "", 20, 0L)).thenReturn(List.of(quiz(5, 12L, "DRAFT")));
        when(repository.countSearch("Quiz 1", "N5", "", "")).thenReturn(1L);
        Page<QuizOption> page = service.search(" Quiz 1 ", " N5 ", null, null, 0);
        assertThat(page.getContent()).hasSize(1);
        assertThat(page.getTotalElements()).isEqualTo(1);
        verify(repository).search("Quiz 1", "N5", "", "", 20, 0L);
        verify(repository).countSearch("Quiz 1", "N5", "", "");
    }

    @Test
    @DisplayName("UTC_MZS_002 findById missing")
    void UTC_MZS_002() {
        assertThatThrownBy(() -> service.findById(999)).isInstanceOf(IllegalArgumentException.class).hasMessage("Không tìm thấy quiz.");
    }

    @Test
    @DisplayName("UTC_MZS_003 findById")
    void UTC_MZS_003() {
        QuizOption q = service.findById(5);
        assertThat(q.id()).isEqualTo(5);
        assertThat(q.title()).isEqualTo("Quiz bài 1");
    }

    @Test
    @DisplayName("UTC_MZS_004 statuses")
    void UTC_MZS_004() {
        assertThat(service.statuses()).containsExactly("DRAFT", "PUBLISHED");
    }

    @Test
    @DisplayName("UTC_MZS_005 toForm")
    void UTC_MZS_005() {
        ManagerQuizForm f = service.toForm(quiz(5, 12L, "DRAFT"));
        assertThat(f.getId()).isEqualTo(5L);
        assertThat(f.getLessonId()).isEqualTo(12L);
        assertThat(f.getTitle()).isEqualTo("Quiz bài 1");
        assertThat(f.getPassingScore()).isEqualTo(70);
        assertThat(f.getStatus()).isEqualTo("DRAFT");
    }

    @Test
    @DisplayName("UTC_MZS_006 create")
    void UTC_MZS_006() {
        service.create(form(12L, " Quiz bài 1 ", 70, "DRAFT"));
        verify(repository).insert(12L, "Quiz bài 1", 70, "DRAFT");
    }

    @Test
    @DisplayName("UTC_MZS_007 create published")
    void UTC_MZS_007() {
        assertThatThrownBy(() -> service.create(form(12L, "Quiz bài 1", 70, "PUBLISHED")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Không thể tạo quiz với trạng thái PUBLISHED. Hãy tạo ở trạng thái DRAFT trước, gắn câu hỏi, rồi chuyển trạng thái.");
        verify(repository, never()).insert(anyLong(), anyString(), anyInt(), anyString());
    }

    @Test
    @DisplayName("UTC_MZS_008 update")
    void UTC_MZS_008() {
        when(repository.update(5L, 12L, "Quiz bài 1", 70, "DRAFT")).thenReturn(1);
        service.update(5, form(12L, "Quiz bài 1", 70, "DRAFT"));
        verify(repository).lessonHasOtherQuiz(12L, 5L);
        verify(repository).update(5L, 12L, "Quiz bài 1", 70, "DRAFT");
    }

    @Test
    @DisplayName("UTC_MZS_009 lesson already has a quiz")
    void UTC_MZS_009() {
        when(repository.lessonHasOtherQuiz(12L, 5L)).thenReturn(true);
        assertThatThrownBy(() -> service.update(5, form(12L, "Quiz bài 1", 70, "DRAFT")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Bài học này đã có quiz. Mỗi bài học chỉ được gắn một quiz.");
        verify(repository, never()).update(anyLong(), anyLong(), anyString(), anyInt(), anyString());
    }

    @Test
    @DisplayName("UTC_MZS_010 questions of missing quiz")
    void UTC_MZS_010() {
        assertThatThrownBy(() -> service.getQuizQuestions(999)).isInstanceOf(IllegalArgumentException.class).hasMessage("Không tìm thấy quiz.");
        verify(repository, never()).findQuizQuestions(anyLong());
    }

    @Test
    @DisplayName("UTC_MZS_011 quiz questions")
    void UTC_MZS_011() {
        QuizQuestionRow row = new QuizQuestionRow(10, "Q1", "MULTI_CHOICE", "N5", "VOCABULARY", null, null, null, null);
        when(repository.findQuizQuestions(5L)).thenReturn(List.of(row));
        assertThat(service.getQuizQuestions(5)).containsExactly(row);
    }

    @Test
    @DisplayName("UTC_MZS_012 available questions")
    void UTC_MZS_012() {
        when(repository.countAvailableQuestions(5L, "N5", "")).thenReturn(0L);
        service.findAvailableQuestions(5, " N5 ", null, 0);
        verify(repository).findAvailableQuestions(5L, "N5", "", 20, 0L);
        verify(repository).countAvailableQuestions(5L, "N5", "");
    }

    @Test
    @DisplayName("UTC_MZS_013 add questions in one batch")
    void UTC_MZS_013() {
        when(repository.findQuestionChecks(List.of(1L, 2L)))
                .thenReturn(checks(new QuestionCheck(1, "ACTIVE", "MULTI_CHOICE", null), new QuestionCheck(2, "ACTIVE", "MULTI_CHOICE", null)));
        when(repository.findLinkedQuestionIds(5L, List.of(1L, 2L))).thenReturn(Set.of());
        service.addQuestionsToQuiz(5, ids(1L, 2L));
        verify(repository, times(1)).findQuestionChecks(anyList());
        verify(repository, times(1)).insertQuizQuestions(5L, List.of(1L, 2L));
        verify(repository).syncTotalQuestions(5L);
    }

    @Test
    @DisplayName("UTC_MZS_014 no question selected")
    void UTC_MZS_014() {
        assertThatThrownBy(() -> service.addQuestionsToQuiz(5, ids((Long[]) null)))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Vui lòng chọn ít nhất một câu hỏi.");
        verify(repository, never()).insertQuizQuestions(anyLong(), anyList());
    }

    @Test
    @DisplayName("UTC_MZS_015 remove question")
    void UTC_MZS_015() {
        when(repository.findQuestionChecks(List.of(1L))).thenReturn(checks(new QuestionCheck(1, "ACTIVE", "MULTI_CHOICE", null)));
        when(repository.deleteQuizQuestion(5L, 1L)).thenReturn(1);
        service.removeQuestionFromQuiz(5, 1);
        verify(repository).deleteQuizQuestion(5L, 1L);
        verify(repository).syncTotalQuestions(5L);
    }

    @Test
    @DisplayName("UTC_MZS_016 remove question not in quiz")
    void UTC_MZS_016() {
        when(repository.findQuestionChecks(List.of(1L))).thenReturn(checks(new QuestionCheck(1, "ACTIVE", "MULTI_CHOICE", null)));
        when(repository.deleteQuizQuestion(5L, 1L)).thenReturn(0);
        assertThatThrownBy(() -> service.removeQuestionFromQuiz(5, 1))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Câu hỏi này không nằm trong quiz.");
        verify(repository, never()).syncTotalQuestions(anyLong());
    }

    private static QuizGenerateForm generate(String level, String skill, Integer count) {
        QuizGenerateForm f = new QuizGenerateForm();
        f.setJlptLevel(level);
        f.getCounts().put(skill, count);
        return f;
    }

    @Test
    @DisplayName("UTC_MZS_017 invalid level")
    void UTC_MZS_017() {
        assertThatThrownBy(() -> service.generateQuestions(5, generate("X9", "VOCABULARY", 5)))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Vui lòng chọn cấp độ JLPT.");
        verify(repository, never()).insertQuizQuestions(anyLong(), anyList());
    }

    @Test
    @DisplayName("UTC_MZS_018 generate 3 of 5")
    void UTC_MZS_018() {
        when(repository.findGeneratableQuestionIds(5L, "N5", "VOCABULARY")).thenReturn(List.of(1L, 2L, 3L, 4L, 5L));
        when(repository.findQuestionChecks(anyList())).thenAnswer(i -> {
            Map<Long, QuestionCheck> map = new LinkedHashMap<>();
            for (Long id : i.<List<Long>>getArgument(0)) map.put(id, new QuestionCheck(id, "ACTIVE", "MULTI_CHOICE", null));
            return map;
        });
        when(repository.findLinkedQuestionIds(eq(5L), anyList())).thenReturn(Set.of());
        assertThat(service.generateQuestions(5, generate("N5", "VOCABULARY", 3))).isEqualTo(3);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Long>> linked = ArgumentCaptor.forClass(List.class);
        verify(repository).insertQuizQuestions(eq(5L), linked.capture());
        assertThat(linked.getValue()).hasSize(3).doesNotHaveDuplicates().allMatch(id -> id >= 1 && id <= 5);
    }

    @Test
    @DisplayName("UTC_MZS_019 question filter options")
    void UTC_MZS_019() {
        ManagerQuizService.QuizQuestionOptions o = service.questionFilterOptions();
        assertThat(o.skillTypes()).containsExactly("VOCABULARY", "GRAMMAR", "LISTENING", "READING");
        assertThat(o.jlptLevels()).containsExactly("N5", "N4", "N3", "N2", "N1");
    }

    @Test
    @DisplayName("UTC_MZS_020 lesson groups")
    void UTC_MZS_020() {
        when(repository.findLessons()).thenReturn(List.of(new LessonOption(1, "Bài 1", "N5"),
                new LessonOption(2, "Bài 2", "N5"), new LessonOption(3, "Bài 3", "N4")));
        Map<String, List<LessonOption>> groups = service.lessonGroups();
        assertThat(groups.keySet()).containsExactly("N5", "N4");
        assertThat(groups.get("N5")).hasSize(2);
        assertThat(groups.get("N4")).hasSize(1);
    }

    @Test
    @DisplayName("UTC_MZS_021 lesson row mapping")
    @SuppressWarnings("unchecked")
    void UTC_MZS_021() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        ManagerQuizRepository repo = new ManagerQuizRepository(jdbc);
        repo.findLessons();
        ArgumentCaptor<RowMapper<LessonOption>> mapper = ArgumentCaptor.forClass(RowMapper.class);
        verify(jdbc).query(anyString(), mapper.capture());
        ResultSet rs = mock(ResultSet.class);
        when(rs.getLong("lesson_id")).thenReturn(7L);
        when(rs.getString("lesson_title")).thenReturn("Bài 7");
        when(rs.getString("section_name")).thenReturn("Chương 1");
        when(rs.getString("course_title")).thenReturn("Khoá A");
        when(rs.getString("jlpt_level")).thenReturn("N5");
        assertThat(mapper.getValue().mapRow(rs, 0)).isEqualTo(new LessonOption(7, "Bài 7", "N5 · Chương 1"));
    }

    @Test
    @DisplayName("UTC_MZS_022 count quiz questions")
    void UTC_MZS_022() {
        when(repository.countQuizQuestions(5L)).thenReturn(7L);
        assertThat(service.countQuizQuestions(5)).isEqualTo(7);
    }

    @Test
    @DisplayName("UTC_MZS_023 passage without active children cannot be added")
    void UTC_MZS_023() {
        when(repository.findQuestionChecks(List.of(1L))).thenReturn(checks(new QuestionCheck(1, "ACTIVE", "PASSAGE", null)));
        when(repository.findActiveChildIds(List.of(1L))).thenReturn(List.of());
        assertThatThrownBy(() -> service.addQuestionsToQuiz(5, ids(1L)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Bài đọc/nghe #1 chưa có câu con ACTIVE nào.");
        verify(repository, never()).insertQuizQuestions(anyLong(), anyList());
    }

    @Test
    @DisplayName("UTC_MZS_024 quiz without lesson")
    void UTC_MZS_024() {
        assertThat(service.toForm(quiz(5, 0L, "DRAFT")).getLessonId()).isNull();
    }

    @Test
    @DisplayName("UTC_MZS_025 archived status rejected")
    void UTC_MZS_025() {
        assertThatThrownBy(() -> service.bulkUpdateStatus(List.of(1L), "ARCHIVED"))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Trạng thái không hợp lệ.");
        verify(repository, never()).findStatusChecks(any(), anyBoolean());
    }

    @Test
    @DisplayName("UTC_MZS_026 back to draft skips draft quizzes")
    void UTC_MZS_026() {
        Map<Long, StatusCheck> rows = new LinkedHashMap<>();
        rows.put(1L, new StatusCheck("DRAFT", 0, false));
        rows.put(2L, new StatusCheck("PUBLISHED", 3, false));
        when(repository.findStatusChecks(new LinkedHashSet<>(List.of(1L, 2L)), false)).thenReturn(rows);
        when(repository.updateStatuses(List.of(2L), "DRAFT")).thenReturn(1);
        assertThat(service.bulkUpdateStatus(List.of(1L, 2L), "DRAFT")).isEqualTo(1);
        verify(repository).updateStatuses(List.of(2L), "DRAFT");
        verify(repository).findStatusChecks(any(), eq(false));
    }

    @Test
    @DisplayName("UTC_MZS_027 de-duplicated batch publish")
    void UTC_MZS_027() {
        Map<Long, StatusCheck> rows = new LinkedHashMap<>();
        rows.put(1L, new StatusCheck("DRAFT", 3, false));
        rows.put(2L, new StatusCheck("DRAFT", 2, false));
        when(repository.findStatusChecks(new LinkedHashSet<>(List.of(1L, 2L)), true)).thenReturn(rows);
        when(repository.updateStatuses(List.of(1L, 2L), "PUBLISHED")).thenReturn(2);
        assertThat(service.bulkUpdateStatus(List.of(1L, 1L, 2L), "PUBLISHED")).isEqualTo(2);
        verify(repository, times(1)).updateStatuses(List.of(1L, 2L), "PUBLISHED");
    }

    @Test
    @DisplayName("UTC_MZS_028 unknown quiz in batch")
    void UTC_MZS_028() {
        when(repository.findStatusChecks(any(), anyBoolean())).thenReturn(Map.of());
        assertThatThrownBy(() -> service.bulkUpdateStatus(List.of(9L), "DRAFT"))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Không tìm thấy quiz.");
        verify(repository, never()).updateStatuses(anyList(), anyString());
    }

    @Test
    @DisplayName("UTC_MZS_029 removing a passage removes its children")
    void UTC_MZS_029() {
        when(repository.findQuestionChecks(List.of(10L))).thenReturn(checks(new QuestionCheck(10, "ACTIVE", "PASSAGE", null)));
        when(repository.findLinkedChildIds(5L, 10L)).thenReturn(List.of(11L, 12L));
        when(repository.deleteQuizQuestion(5L, 10L)).thenReturn(1);
        service.removeQuestionFromQuiz(5, 10);
        InOrder order = inOrder(repository);
        order.verify(repository).deleteQuizQuestion(5L, 10L);
        order.verify(repository, times(1)).deleteQuizQuestions(5L, List.of(11L, 12L));
        order.verify(repository).syncTotalQuestions(5L);
    }
}
