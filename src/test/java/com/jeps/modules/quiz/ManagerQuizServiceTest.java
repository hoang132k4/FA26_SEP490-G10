package com.jeps.modules.quiz;

import com.jeps.modules.quiz.dto.QuizQuestionForm;
import com.jeps.modules.quiz.dto.QuizQuestionRow;
import com.jeps.modules.quiz.dto.ManagerQuizForm;
import com.jeps.modules.quiz.dto.QuizGenerateForm;
import com.jeps.modules.quiz.dto.QuizOption;
import com.jeps.modules.quiz.repository.ManagerQuizRepository;
import com.jeps.modules.quiz.repository.ManagerQuizRepository.StatusCheck;
import com.jeps.modules.quiz.repository.ManagerQuizRepository.QuestionCheck;
import com.jeps.modules.quiz.service.ManagerQuizService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ManagerQuizServiceTest {

    private static final long QUIZ_ID = 5L;
    private static final long LESSON_ID = 12L;

    @Mock private ManagerQuizRepository repository;

    @InjectMocks
    private ManagerQuizService service;

    // ── search / lookup ──

    @Test
    void searchTrimsTextAndReplacesNullWithEmpty() {
        service.search("  Quiz 1 ", " N5 ", null, null, 0);

        verify(repository).search("Quiz 1", "N5", "", "", ManagerQuizService.PAGE_SIZE, 0);
        verify(repository).countSearch("Quiz 1", "N5", "", "");
    }

    @Test
    void findByIdThrowsWhenMissing() {
        when(repository.findById(999L)).thenReturn(Optional.empty());

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> service.findById(999L));
        assertEquals("Không tìm thấy quiz.", ex.getMessage());
    }

    @Test
    void statusesListAllQuizStatuses() {
        assertEquals(List.of("DRAFT", "PUBLISHED"), service.statuses());
    }

    @Test
    void toFormCopiesQuizFields() {
        ManagerQuizForm form = service.toForm(quiz("DRAFT"));

        assertEquals(QUIZ_ID, form.getId());
        assertEquals(LESSON_ID, form.getLessonId());
        assertEquals("Quiz bài 1", form.getTitle());
        assertEquals(70, form.getPassingScore());
        assertEquals("DRAFT", form.getStatus());
    }

    // ── create ──

    @Test
    void createDraftInsertsTrimmedTitle() {
        when(repository.lessonExists(LESSON_ID)).thenReturn(true);
        ManagerQuizForm form = quizForm("DRAFT");
        form.setTitle("  Quiz bài 1  ");

        service.create(form);

        verify(repository).insert(LESSON_ID, "Quiz bài 1", 70, "DRAFT");
    }

    @Test
    void createPublishedIsRejectedBecauseNewQuizHasNoQuestions() {
        when(repository.lessonExists(LESSON_ID)).thenReturn(true);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.create(quizForm("PUBLISHED")));

        assertTrue(ex.getMessage().startsWith("Không thể tạo quiz với trạng thái PUBLISHED"));
        verifyNoInsert();
    }

    @Test
    void createRejectsMissingLessonId() {
        ManagerQuizForm form = quizForm("DRAFT");
        form.setLessonId(null);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> service.create(form));

        assertEquals("Bài học được chọn không tồn tại.", ex.getMessage());
        verifyNoInsert();
    }

    @Test
    void createRejectsUnknownLesson() {
        when(repository.lessonExists(LESSON_ID)).thenReturn(false);

        assertThrows(IllegalArgumentException.class, () -> service.create(quizForm("DRAFT")));
        verifyNoInsert();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"ACTIVE", "draft", "ARCHIVED"})
    void createRejectsInvalidStatus(String status) {
        when(repository.lessonExists(LESSON_ID)).thenReturn(true);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.create(quizForm(status)));

        assertEquals("Trạng thái quiz không hợp lệ.", ex.getMessage());
        verifyNoInsert();
    }

    // ── update ──

    @Test
    void updateDraftWritesChanges() {
        when(repository.lessonExists(LESSON_ID)).thenReturn(true);
        when(repository.update(QUIZ_ID, LESSON_ID, "Quiz bài 1", 70, "DRAFT")).thenReturn(1);

        service.update(QUIZ_ID, quizForm("DRAFT"));

        verify(repository).update(QUIZ_ID, LESSON_ID, "Quiz bài 1", 70, "DRAFT");
        verify(repository).lessonHasOtherQuiz(LESSON_ID, QUIZ_ID);
    }

    @Test
    void createRejectsLessonThatAlreadyHasQuiz() {
        when(repository.lessonExists(LESSON_ID)).thenReturn(true);
        when(repository.lessonHasOtherQuiz(LESSON_ID, null)).thenReturn(true);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.create(quizForm("DRAFT")));

        assertEquals("Bài học này đã có quiz. Mỗi bài học chỉ được gắn một quiz.", ex.getMessage());
        verifyNoInsert();
    }

    @Test
    void updateRejectsMovingToLessonThatAlreadyHasQuiz() {
        when(repository.lessonExists(LESSON_ID)).thenReturn(true);
        when(repository.lessonHasOtherQuiz(LESSON_ID, QUIZ_ID)).thenReturn(true);

        assertThrows(IllegalArgumentException.class, () -> service.update(QUIZ_ID, quizForm("DRAFT")));
        verify(repository, never()).update(anyLong(), anyLong(), any(), anyInt(), any());
    }

    @Test
    void updateToPublishedSucceedsWhenQuizHasQuestions() {
        when(repository.lessonExists(LESSON_ID)).thenReturn(true);
        when(repository.countQuizQuestions(QUIZ_ID)).thenReturn(1L);
        when(repository.update(QUIZ_ID, LESSON_ID, "Quiz bài 1", 70, "PUBLISHED")).thenReturn(1);

        service.update(QUIZ_ID, quizForm("PUBLISHED"));

        verify(repository).update(QUIZ_ID, LESSON_ID, "Quiz bài 1", 70, "PUBLISHED");
    }

    @Test
    void updateToPublishedFailsWhenQuizHasQuestionsNoLongerActive() {
        when(repository.lessonExists(LESSON_ID)).thenReturn(true);
        when(repository.countQuizQuestions(QUIZ_ID)).thenReturn(2L);
        when(repository.findInactiveQuestionIds(QUIZ_ID)).thenReturn(List.of(7L));

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.update(QUIZ_ID, quizForm("PUBLISHED")));

        assertEquals("Không thể chuyển sang PUBLISHED: quiz còn câu hỏi không ở trạng thái ACTIVE (#7). "
                + "Hãy gỡ các câu này khỏi quiz hoặc kích hoạt lại trước.", ex.getMessage());
        verify(repository, never()).update(anyLong(), anyLong(), any(), anyInt(), any());
    }

    @Test
    void updateToPublishedFailsWhenQuizHasNoQuestions() {
        when(repository.lessonExists(LESSON_ID)).thenReturn(true);
        when(repository.countQuizQuestions(QUIZ_ID)).thenReturn(0L);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.update(QUIZ_ID, quizForm("PUBLISHED")));

        assertTrue(ex.getMessage().contains("quiz chưa có câu hỏi nào"));
        verify(repository, never()).update(anyLong(), anyLong(), anyString(), anyInt(), anyString());
    }

    @Test
    void updateThrowsWhenNoRowWasChanged() {
        when(repository.lessonExists(LESSON_ID)).thenReturn(true);
        when(repository.update(999L, LESSON_ID, "Quiz bài 1", 70, "DRAFT")).thenReturn(0);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.update(999L, quizForm("DRAFT")));

        assertEquals("Không tìm thấy quiz cần sửa.", ex.getMessage());
    }

    // ── quiz questions ──

    @Test
    void getQuizQuestionsThrowsWhenQuizMissing() {
        when(repository.findById(999L)).thenReturn(Optional.empty());

        assertThrows(IllegalArgumentException.class, () -> service.getQuizQuestions(999L));
        verify(repository, never()).findQuizQuestions(anyLong());
    }

    @Test
    void findAvailableQuestionsNormalizesFilters() {
        service.findAvailableQuestions(QUIZ_ID, " N5 ", null, 0);

        verify(repository).findAvailableQuestions(QUIZ_ID, "N5", "", ManagerQuizService.PAGE_SIZE, 0);
        verify(repository).countAvailableQuestions(QUIZ_ID, "N5", "");
    }

    @Test
    void findAvailableQuestionsReturnsRequestedPageWithTotal() {
        var row = new QuizQuestionRow(21L, "Câu 21", "MULTI_CHOICE", "N5", "VOCABULARY", null, null, null, null);
        when(repository.findAvailableQuestions(QUIZ_ID, "", "", ManagerQuizService.PAGE_SIZE, ManagerQuizService.PAGE_SIZE))
                .thenReturn(List.of(row));
        when(repository.countAvailableQuestions(QUIZ_ID, "", "")).thenReturn(21L);

        var page = service.findAvailableQuestions(QUIZ_ID, "", "", 1);

        assertEquals(1, page.getNumber());
        assertEquals(21, page.getTotalElements());
        assertEquals(List.of(row), page.getContent());
    }

    @Test
    void addQuestionsInsertsEachNewActiveQuestion() {
        stubQuizExists();
        stubActiveQuestions(1L, 2L);

        service.addQuestionsToQuiz(QUIZ_ID, questionForm(List.of(1L, 2L)));

        verify(repository).insertQuizQuestions(QUIZ_ID, List.of(1L, 2L));
    }

    @Test
    void addQuestionsChecksAllQuestionsInOneLookupAndDropsDuplicates() {
        stubQuizExists();
        stubActiveQuestions(1L, 2L);

        service.addQuestionsToQuiz(QUIZ_ID, questionForm(List.of(1L, 2L, 1L)));

        verify(repository).findQuestionChecks(List.of(1L, 2L));
        verify(repository).insertQuizQuestions(QUIZ_ID, List.of(1L, 2L));
    }

    @Test
    void addQuestionsSkipsQuestionsAlreadyInQuiz() {
        stubQuizExists();
        stubActiveQuestions(1L);
        when(repository.findLinkedQuestionIds(eq(QUIZ_ID), any())).thenReturn(Set.of(1L));

        service.addQuestionsToQuiz(QUIZ_ID, questionForm(List.of(1L)));

        verify(repository, never()).insertQuizQuestions(anyLong(), any());
    }

    @ParameterizedTest
    @NullAndEmptySource
    void addQuestionsRejectsEmptySelection(List<Long> ids) {
        stubQuizExists();

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.addQuestionsToQuiz(QUIZ_ID, questionForm(ids)));

        assertEquals("Vui lòng chọn ít nhất một câu hỏi.", ex.getMessage());
    }

    @Test
    void addQuestionsRejectsMissingQuestion() {
        stubQuizExists();
        when(repository.findQuestionChecks(any())).thenReturn(Map.of());

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.addQuestionsToQuiz(QUIZ_ID, questionForm(List.of(99L))));

        assertEquals("Câu hỏi #99 không tồn tại.", ex.getMessage());
        verify(repository, never()).insertQuizQuestions(anyLong(), any());
    }

    @Test
    void addQuestionsRejectsInactiveQuestion() {
        stubQuizExists();
        stubQuestions(new QuestionCheck(1L, "ARCHIVED", "MULTI_CHOICE", null));

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.addQuestionsToQuiz(QUIZ_ID, questionForm(List.of(1L))));

        assertEquals("Câu hỏi #1 chưa được kích hoạt (ACTIVE).", ex.getMessage());
        verify(repository, never()).insertQuizQuestions(anyLong(), any());
    }

    @Test
    void passageExpandsActiveChildren() {
        stubQuizExists();
        stubQuestions(new QuestionCheck(1L, "ACTIVE", "PASSAGE", null));
        when(repository.findActiveChildIds(List.of(1L))).thenReturn(List.of(2L, 3L));
        when(repository.findLinkedQuestionIds(eq(QUIZ_ID), any())).thenReturn(Set.of());

        service.addQuestionsToQuiz(QUIZ_ID, questionForm(List.of(1L)));

        verify(repository).insertQuizQuestions(eq(QUIZ_ID), eq(List.of(1L, 2L, 3L)));
    }

    @Test
    void passageWithNoActiveChildrenIsRejected() {
        stubQuizExists();
        stubQuestions(new QuestionCheck(1L, "ACTIVE", "PASSAGE", null));
        when(repository.findActiveChildIds(List.of(1L))).thenReturn(List.of());

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.addQuestionsToQuiz(QUIZ_ID, questionForm(List.of(1L))));

        assertEquals("Bài đọc/nghe #1 chưa có câu con ACTIVE nào.", ex.getMessage());
        verify(repository, never()).insertQuizQuestions(anyLong(), any());
    }

    @Test
    void childQuestionIsRejected() {
        stubQuizExists();
        stubQuestions(new QuestionCheck(5L, "ACTIVE", "MULTI_CHOICE", 1L));

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.addQuestionsToQuiz(QUIZ_ID, questionForm(List.of(5L))));

        assertEquals("Câu hỏi #5 là câu con. Hãy chọn câu cha (PASSAGE) để gắn cả nhóm.", ex.getMessage());
        verify(repository, never()).insertQuizQuestions(anyLong(), any());
    }

    @Test
    void toFormLeavesLessonEmptyWhenQuizHasNoLesson() {
        ManagerQuizForm form = service.toForm(new QuizOption(QUIZ_ID, 0L, null, "Quiz cũ", 5, 60, "PUBLISHED", 5));

        assertEquals(null, form.getLessonId());
    }

    @Test
    void addQuestionsThrowsWhenQuizMissing() {
        when(repository.findById(999L)).thenReturn(Optional.empty());

        assertThrows(IllegalArgumentException.class,
                () -> service.addQuestionsToQuiz(999L, questionForm(List.of(1L))));
    }

    @Test
    void removeQuestionDeletesLinkAndSyncsCount() {
        stubQuizExists();
        when(repository.findQuestionChecks(List.of(1L))).thenReturn(Map.of());
        when(repository.deleteQuizQuestion(QUIZ_ID, 1L)).thenReturn(1);

        service.removeQuestionFromQuiz(QUIZ_ID, 1L);

        verify(repository).deleteQuizQuestion(QUIZ_ID, 1L);
        verify(repository).syncTotalQuestions(QUIZ_ID);
    }

    @Test
    void removeQuestionFromPublishedQuizIsRejected() {
        when(repository.findById(QUIZ_ID)).thenReturn(Optional.of(quiz("PUBLISHED")));

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.removeQuestionFromQuiz(QUIZ_ID, 1L));

        assertTrue(ex.getMessage().contains("PUBLISHED"));
        verify(repository, never()).deleteQuizQuestion(anyLong(), anyLong());
    }

    @Test
    void addQuestionToPublishedQuizIsRejected() {
        when(repository.findById(QUIZ_ID)).thenReturn(Optional.of(quiz("PUBLISHED")));

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.addQuestionsToQuiz(QUIZ_ID, questionForm(List.of(1L))));

        assertTrue(ex.getMessage().contains("PUBLISHED"));
        verify(repository, never()).insertQuizQuestions(anyLong(), any());
    }

    @Test
    void removeQuestionThrowsWhenNotInQuiz() {
        stubQuizExists();
        when(repository.findQuestionChecks(List.of(1L))).thenReturn(Map.of());
        when(repository.deleteQuizQuestion(QUIZ_ID, 1L)).thenReturn(0);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.removeQuestionFromQuiz(QUIZ_ID, 1L));

        assertEquals("Câu hỏi này không nằm trong quiz.", ex.getMessage());
    }

    // ── generate ──

    @Test
    void generateRejectsInvalidLevel() {
        stubQuizExists();
        QuizGenerateForm form = new QuizGenerateForm();
        form.setJlptLevel("X9");
        form.setCounts(Map.of("VOCABULARY", 5));

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.generateQuestions(QUIZ_ID, form));
        assertEquals("Vui lòng chọn cấp độ JLPT.", ex.getMessage());
    }

    @Test
    void generateRejectsNullLevel() {
        stubQuizExists();
        QuizGenerateForm form = new QuizGenerateForm();
        form.setCounts(Map.of("VOCABULARY", 5));

        assertThrows(IllegalArgumentException.class, () -> service.generateQuestions(QUIZ_ID, form));
    }

    @Test
    void generateRejectsNegativeCount() {
        stubQuizExists();
        QuizGenerateForm form = new QuizGenerateForm();
        form.setJlptLevel("N5");
        form.setCounts(Map.of("VOCABULARY", -3));

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.generateQuestions(QUIZ_ID, form));
        assertTrue(ex.getMessage().contains("không được âm"));
    }

    @Test
    void generateRejectsAllCountsZero() {
        stubQuizExists();
        QuizGenerateForm form = new QuizGenerateForm();
        form.setJlptLevel("N5");
        form.setCounts(Map.of("VOCABULARY", 0, "GRAMMAR", 0));

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.generateQuestions(QUIZ_ID, form));
        assertEquals("Hãy nhập số câu cho ít nhất một kỹ năng.", ex.getMessage());
    }

    @Test
    void generateWithInsufficientPoolThrowsWithSkillLabel() {
        stubQuizExists();
        when(repository.findGeneratableQuestionIds(QUIZ_ID, "N5", "VOCABULARY"))
                .thenReturn(List.of(1L, 2L));

        QuizGenerateForm form = new QuizGenerateForm();
        form.setJlptLevel("N5");
        form.setCounts(Map.of("VOCABULARY", 5));

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.generateQuestions(QUIZ_ID, form));
        assertTrue(ex.getMessage().contains("Từ vựng"));
        assertTrue(ex.getMessage().contains("chỉ còn 2 câu"));
    }

    @Test
    void generatePicksCorrectCountAndLinksToQuiz() {
        stubQuizExists();
        when(repository.findGeneratableQuestionIds(QUIZ_ID, "N5", "VOCABULARY"))
                .thenReturn(List.of(1L, 2L, 3L, 4L, 5L));
        stubAllQuestionsActive();

        QuizGenerateForm form = new QuizGenerateForm();
        form.setJlptLevel("N5");
        form.setCounts(Map.of("VOCABULARY", 3));

        int count = service.generateQuestions(QUIZ_ID, form);

        assertEquals(3, count);
    }

    // ── remove edge case ──

    @Test
    void removingOnlyQuestionFromDraftQuizIsAllowed() {
        when(repository.findById(QUIZ_ID)).thenReturn(Optional.of(quiz("DRAFT")));
        when(repository.deleteQuizQuestion(QUIZ_ID, 1L)).thenReturn(1);

        service.removeQuestionFromQuiz(QUIZ_ID, 1L);

        verify(repository).deleteQuizQuestion(QUIZ_ID, 1L);
        verify(repository).syncTotalQuestions(QUIZ_ID);
    }

    // ── questionFilterOptions ──

    @Test
    void countQuizQuestionsDelegatesToRepository() {
        when(repository.countQuizQuestions(QUIZ_ID)).thenReturn(7L);

        assertEquals(7L, service.countQuizQuestions(QUIZ_ID));
    }

    @Test
    void questionFilterOptionsContainsAllLevelsAndSkills() {
        ManagerQuizService.QuizQuestionOptions opts = service.questionFilterOptions();

        assertEquals(List.of("VOCABULARY", "GRAMMAR", "LISTENING", "READING"), opts.skillTypes());
        assertEquals(List.of("N5", "N4", "N3", "N2", "N1"), opts.jlptLevels());
    }

    // ── additional search tests ──

    @Test
    void searchPassesAllNonNullValuesThrough() {
        service.search("keyword", "N3", "READING", "DRAFT", 0);

        verify(repository).search("keyword", "N3", "READING", "DRAFT", ManagerQuizService.PAGE_SIZE, 0);
    }

    @Test
    void searchAllNulls_sendsEmptyStrings() {
        service.search(null, null, null, null, 0);

        verify(repository).search("", "", "", "", ManagerQuizService.PAGE_SIZE, 0);
    }

    // ── lessonGroups ──

    @Test
    void lessonGroupsGroupsByGroupField() {
        when(repository.findLessons()).thenReturn(List.of(
                new com.jeps.modules.quiz.dto.LessonOption(1L, "Bài 1", "N5"),
                new com.jeps.modules.quiz.dto.LessonOption(2L, "Bài 2", "N5"),
                new com.jeps.modules.quiz.dto.LessonOption(3L, "Bài 3", "N4")));

        var groups = service.lessonGroups();

        assertEquals(2, groups.size());
        assertEquals(2, groups.get("N5").size());
        assertEquals(1, groups.get("N4").size());
    }

    @Test
    void lessonGroupsEmptyList_returnsEmptyMap() {
        when(repository.findLessons()).thenReturn(List.of());

        var groups = service.lessonGroups();

        assertTrue(groups.isEmpty());
    }

    // ── findById additional ──

    @Test
    void findByIdReturnsQuizWhenPresent() {
        when(repository.findById(QUIZ_ID)).thenReturn(Optional.of(quiz("DRAFT")));

        QuizOption result = service.findById(QUIZ_ID);

        assertEquals(QUIZ_ID, result.id());
        assertEquals("Quiz bài 1", result.title());
    }

    // ── create additional ──

    @Test
    void createWithNullTitle_insertsEmptyString() {
        when(repository.lessonExists(LESSON_ID)).thenReturn(true);
        ManagerQuizForm form = quizForm("DRAFT");
        form.setTitle(null);

        service.create(form);

        verify(repository).insert(LESSON_ID, "", 70, "DRAFT");
    }

    // ── update additional ──

    @Test
    void updateRejectsMissingLessonId() {
        ManagerQuizForm form = quizForm("DRAFT");
        form.setLessonId(null);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.update(QUIZ_ID, form));
        assertEquals("Bài học được chọn không tồn tại.", ex.getMessage());
    }

    @Test
    void updateRejectsInvalidStatus() {
        when(repository.lessonExists(LESSON_ID)).thenReturn(true);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.update(QUIZ_ID, quizForm("ACTIVE")));
        assertEquals("Trạng thái quiz không hợp lệ.", ex.getMessage());
    }

    @Test
    void updateToDraftFromPublishedSucceeds() {
        when(repository.lessonExists(LESSON_ID)).thenReturn(true);
        when(repository.update(QUIZ_ID, LESSON_ID, "Quiz bài 1", 70, "DRAFT")).thenReturn(1);

        service.update(QUIZ_ID, quizForm("DRAFT"));

        verify(repository).update(QUIZ_ID, LESSON_ID, "Quiz bài 1", 70, "DRAFT");
    }

    // ── quiz questions additional ──

    @Test
    void getQuizQuestionsReturnsListFromRepository() {
        stubQuizExists();
        var expected = List.of(new QuizQuestionRow(10L, "Q1", "MULTI_CHOICE", "N5", "VOCABULARY", null, null, null, null));
        when(repository.findQuizQuestions(QUIZ_ID)).thenReturn(expected);

        var result = service.getQuizQuestions(QUIZ_ID);

        assertEquals(expected, result);
    }

    @Test
    void findAvailableQuestionsPassesBothFiltersNonNull() {
        service.findAvailableQuestions(QUIZ_ID, "N4", "GRAMMAR", 0);

        verify(repository).findAvailableQuestions(QUIZ_ID, "N4", "GRAMMAR", ManagerQuizService.PAGE_SIZE, 0);
    }

    // ── addQuestions additional ──

    @Test
    void addQuestionsSyncsTotalQuestionsAfterInsert() {
        stubQuizExists();
        stubActiveQuestions(1L);

        service.addQuestionsToQuiz(QUIZ_ID, questionForm(List.of(1L)));

        verify(repository).syncTotalQuestions(QUIZ_ID);
    }

    @Test
    void addQuestionsPartiallyExisting_onlyInsertsNew() {
        stubQuizExists();
        stubActiveQuestions(1L, 2L);
        when(repository.findLinkedQuestionIds(eq(QUIZ_ID), any())).thenReturn(Set.of(1L));

        service.addQuestionsToQuiz(QUIZ_ID, questionForm(List.of(1L, 2L)));

        verify(repository).insertQuizQuestions(QUIZ_ID, List.of(2L));
    }

    // ── generate additional ──

    @Test
    void generateWithNullCounts_throwsNoSkillSelected() {
        stubQuizExists();
        QuizGenerateForm form = new QuizGenerateForm();
        form.setJlptLevel("N5");
        form.setCounts(null);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.generateQuestions(QUIZ_ID, form));
        assertEquals("Hãy nhập số câu cho ít nhất một kỹ năng.", ex.getMessage());
    }

    @Test
    void generateMultipleSkills_picksCorrectCountPerSkill() {
        stubQuizExists();
        when(repository.findGeneratableQuestionIds(QUIZ_ID, "N5", "VOCABULARY"))
                .thenReturn(List.of(1L, 2L, 3L, 4L, 5L));
        when(repository.findGeneratableQuestionIds(QUIZ_ID, "N5", "GRAMMAR"))
                .thenReturn(List.of(10L, 11L, 12L, 13L, 14L));
        stubAllQuestionsActive();

        QuizGenerateForm form = new QuizGenerateForm();
        form.setJlptLevel("N5");
        form.setCounts(Map.of("VOCABULARY", 2, "GRAMMAR", 3));

        int count = service.generateQuestions(QUIZ_ID, form);

        assertEquals(5, count);
    }

    @Test
    void generateWithZeroForOneSkill_skipsZeroSkill() {
        stubQuizExists();
        when(repository.findGeneratableQuestionIds(QUIZ_ID, "N5", "VOCABULARY"))
                .thenReturn(List.of(1L, 2L, 3L));
        stubAllQuestionsActive();

        QuizGenerateForm form = new QuizGenerateForm();
        form.setJlptLevel("N5");
        form.setCounts(Map.of("VOCABULARY", 2, "GRAMMAR", 0));

        int count = service.generateQuestions(QUIZ_ID, form);

        assertEquals(2, count);
        verify(repository, never()).findGeneratableQuestionIds(QUIZ_ID, "N5", "GRAMMAR");
    }

    @Test
    void generateMissingQuiz_throws() {
        when(repository.findById(999L)).thenReturn(Optional.empty());

        QuizGenerateForm form = new QuizGenerateForm();
        form.setJlptLevel("N5");
        form.setCounts(Map.of("VOCABULARY", 1));

        assertThrows(IllegalArgumentException.class, () -> service.generateQuestions(999L, form));
    }

    // ── remove additional ──

    @Test
    void removesLinkedChildrenInOneBatchAfterCheckingParent() {
        when(repository.findById(QUIZ_ID)).thenReturn(Optional.of(quiz("DRAFT")));
        stubQuestions(new QuestionCheck(1L, "ACTIVE", "PASSAGE", null));
        when(repository.findLinkedChildIds(QUIZ_ID, 1L)).thenReturn(List.of(2L, 3L));
        when(repository.deleteQuizQuestion(QUIZ_ID, 1L)).thenReturn(1);

        service.removeQuestionFromQuiz(QUIZ_ID, 1L);

        verify(repository).deleteQuizQuestions(QUIZ_ID, List.of(2L, 3L));
        verify(repository).deleteQuizQuestion(anyLong(), anyLong());
        verify(repository).syncTotalQuestions(QUIZ_ID);
    }

    @Test
    void removeQuestionFromArchivedQuiz_succeeds() {
        when(repository.findById(QUIZ_ID)).thenReturn(Optional.of(quiz("ARCHIVED")));
        when(repository.findQuestionChecks(List.of(1L))).thenReturn(Map.of());
        when(repository.deleteQuizQuestion(QUIZ_ID, 1L)).thenReturn(1);

        service.removeQuestionFromQuiz(QUIZ_ID, 1L);

        verify(repository).deleteQuizQuestion(QUIZ_ID, 1L);
        verify(repository).syncTotalQuestions(QUIZ_ID);
    }

    @Test
    void removePublished_isAlwaysRejected() {
        when(repository.findById(QUIZ_ID)).thenReturn(Optional.of(quiz("PUBLISHED")));

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.removeQuestionFromQuiz(QUIZ_ID, 1L));

        assertTrue(ex.getMessage().contains("PUBLISHED"));
        verify(repository, never()).deleteQuizQuestion(anyLong(), anyLong());
    }

    // ── NEW: additional edge cases ──

    @Test
    void search_emptyStrings_sendsEmpty() {
        service.search("", "", "", "", 0);
        verify(repository).search("", "", "", "", ManagerQuizService.PAGE_SIZE, 0);
    }

    @Test
    void searchReturnsRequestedPageWithTotal() {
        when(repository.search("", "", "", "", ManagerQuizService.PAGE_SIZE, ManagerQuizService.PAGE_SIZE))
                .thenReturn(List.of(quiz("DRAFT")));
        when(repository.countSearch("", "", "", "")).thenReturn(21L);

        var page = service.search(null, null, null, null, 1);

        assertEquals(1, page.getNumber());
        assertEquals(21, page.getTotalElements());
        assertEquals(1, page.getContent().size());
    }

    @Test
    void findById_found_returnsQuiz() {
        when(repository.findById(QUIZ_ID)).thenReturn(Optional.of(quiz("PUBLISHED")));

        QuizOption result = service.findById(QUIZ_ID);

        assertEquals(QUIZ_ID, result.id());
        assertEquals("PUBLISHED", result.status());
    }

    @Test
    void create_nullPassingScore_throwsNpe() {
        when(repository.lessonExists(LESSON_ID)).thenReturn(true);
        ManagerQuizForm form = quizForm("DRAFT");
        form.setPassingScore(null);

        assertThrows(NullPointerException.class, () -> service.create(form));
    }

    @Test
    void update_lessonIdFromForm() {
        when(repository.lessonExists(LESSON_ID)).thenReturn(true);
        when(repository.update(QUIZ_ID, LESSON_ID, "Quiz bài 1", 70, "DRAFT")).thenReturn(1);

        service.update(QUIZ_ID, quizForm("DRAFT"));

        verify(repository).update(QUIZ_ID, LESSON_ID, "Quiz bài 1", 70, "DRAFT");
    }

    @Test
    void addQuestions_emptyIds_throwsIllegalArgument() {
        stubQuizExists();
        assertThrows(IllegalArgumentException.class,
                () -> service.addQuestionsToQuiz(QUIZ_ID, questionForm(List.of())));
    }

    // ── helpers ──

    // ── bulk status ──

    @ParameterizedTest
    @NullAndEmptySource
    void bulkUpdateStatusRequiresAtLeastOneQuiz(List<Long> ids) {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.bulkUpdateStatus(ids, "DRAFT"));

        assertEquals("Vui lòng chọn ít nhất một quiz.", ex.getMessage());
        verify(repository, never()).updateStatus(anyLong(), anyString());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"ARCHIVED", "draft"})
    void bulkUpdateStatusRejectsUnknownStatus(String status) {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.bulkUpdateStatus(List.of(QUIZ_ID), status));

        assertEquals("Trạng thái không hợp lệ.", ex.getMessage());
        verify(repository, never()).findById(anyLong());
    }

    @Test
    void bulkUpdateStatusSkipsQuizzesAlreadyInTargetStatus() {
        when(repository.findStatusChecks(Set.of(1L, 2L), false)).thenReturn(Map.of(
                1L, new StatusCheck("DRAFT", 0, false), 2L, new StatusCheck("PUBLISHED", 3, false)));
        when(repository.updateStatuses(List.of(2L), "DRAFT")).thenReturn(1);

        int updated = service.bulkUpdateStatus(List.of(1L, 2L, 2L), "DRAFT");

        assertEquals(1, updated);
        verify(repository).updateStatuses(List.of(2L), "DRAFT");
        verify(repository, never()).findById(anyLong());
        verify(repository, never()).countQuizQuestions(anyLong());
    }

    @Test
    void bulkPublishUpdatesQuizzesWithOnlyActiveQuestions() {
        when(repository.findStatusChecks(Set.of(QUIZ_ID), true))
                .thenReturn(Map.of(QUIZ_ID, new StatusCheck("DRAFT", 3, false)));
        when(repository.updateStatuses(List.of(QUIZ_ID), "PUBLISHED")).thenReturn(1);

        assertEquals(1, service.bulkUpdateStatus(List.of(QUIZ_ID), "PUBLISHED"));
        verify(repository).updateStatuses(List.of(QUIZ_ID), "PUBLISHED");
    }

    @Test
    void bulkPublishRejectsQuizWithoutQuestions() {
        when(repository.findStatusChecks(Set.of(QUIZ_ID), true))
                .thenReturn(Map.of(QUIZ_ID, new StatusCheck("DRAFT", 0, false)));

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.bulkUpdateStatus(List.of(QUIZ_ID), "PUBLISHED"));

        assertEquals("Quiz #" + QUIZ_ID + " chưa có câu hỏi. Không thể chuyển sang PUBLISHED.", ex.getMessage());
        verify(repository, never()).updateStatuses(any(), anyString());
    }

    @Test
    void bulkPublishRejectsQuizWithInactiveQuestions() {
        when(repository.findStatusChecks(Set.of(QUIZ_ID), true))
                .thenReturn(Map.of(QUIZ_ID, new StatusCheck("DRAFT", 2, true)));

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.bulkUpdateStatus(List.of(QUIZ_ID), "PUBLISHED"));

        assertEquals("Quiz #" + QUIZ_ID + " còn câu hỏi không ACTIVE. Không thể chuyển sang PUBLISHED.", ex.getMessage());
        verify(repository, never()).updateStatuses(any(), anyString());
    }

    @Test
    void bulkUpdateStatusFailsWhenAQuizIsMissing() {
        when(repository.findStatusChecks(Set.of(999L), false)).thenReturn(Map.of());

        assertThrows(IllegalArgumentException.class, () -> service.bulkUpdateStatus(List.of(999L), "DRAFT"));
        verify(repository, never()).updateStatuses(any(), anyString());
    }

    private static QuizOption quiz(long id, String status) {
        return new QuizOption(id, LESSON_ID, "Bài 1", "Quiz " + id, 3, 70, status, 0);
    }

    private void stubQuizExists() {
        when(repository.findById(QUIZ_ID)).thenReturn(Optional.of(quiz("DRAFT")));
    }

    private void stubActiveQuestions(Long... ids) {
        stubQuestions(Arrays.stream(ids).map(id -> new QuestionCheck(id, "ACTIVE", "MULTI_CHOICE", null))
                .toArray(QuestionCheck[]::new));
    }

    private void stubQuestions(QuestionCheck... checks) {
        when(repository.findQuestionChecks(any())).thenReturn(
                Arrays.stream(checks).collect(Collectors.toMap(QuestionCheck::id, c -> c)));
    }

    /** Generate picks ids at random, so answer every lookup with ACTIVE choice questions. */
    private void stubAllQuestionsActive() {
        when(repository.findQuestionChecks(any())).thenAnswer(inv -> {
            Collection<Long> ids = inv.getArgument(0);
            return ids.stream().collect(Collectors.toMap(id -> id, id -> new QuestionCheck(id, "ACTIVE", "MULTI_CHOICE", null)));
        });
    }

    private void verifyNoInsert() {
        verify(repository, never()).insert(anyLong(), anyString(), anyInt(), anyString());
    }

    private static ManagerQuizForm quizForm(String status) {
        ManagerQuizForm form = new ManagerQuizForm();
        form.setLessonId(LESSON_ID);
        form.setTitle("Quiz bài 1");
        form.setPassingScore(70);
        form.setStatus(status);
        return form;
    }

    private static QuizQuestionForm questionForm(List<Long> ids) {
        QuizQuestionForm form = new QuizQuestionForm();
        form.setQuestionIds(ids);
        return form;
    }

    private static QuizOption quiz(String status) {
        return new QuizOption(QUIZ_ID, LESSON_ID, "Bài 1", "Quiz bài 1", 10, 70, status, 0);
    }
}
