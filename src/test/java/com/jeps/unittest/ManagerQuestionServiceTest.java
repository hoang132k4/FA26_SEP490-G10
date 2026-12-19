package com.jeps.unittest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.modules.question.dto.ManagerQuestionForm;
import com.jeps.modules.question.dto.QuestionListRow;
import com.jeps.modules.question.dto.QuestionUsageStats;
import com.jeps.modules.question.entity.Question;
import com.jeps.modules.question.repository.QuestionRepository;
import com.jeps.modules.question.service.ManagerQuestionService;
import com.jeps.modules.question.service.ManagerQuestionService.BulkUpdateResult;
import com.jeps.modules.question.service.ManagerQuestionService.ManagerQuestionOptions;
import com.jeps.modules.quiz.entity.QuestionOption;
import com.jeps.modules.quiz.repository.QuestionOptionRepository;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Report 5.1 – sheet ManagerQuestionService. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ManagerQuestionServiceTest {

    @Mock QuestionRepository questions;
    @Mock QuestionOptionRepository options;
    ManagerQuestionService service;

    @BeforeEach
    void setUp() {
        service = new ManagerQuestionService(questions, options, new ObjectMapper());
        when(questions.findById(anyLong())).thenReturn(Optional.empty());
        when(questions.save(any(Question.class))).thenAnswer(i -> {
            Question q = i.getArgument(0);
            if (q.getId() == null) q.setId(100L);
            return q;
        });
        when(questions.findByParentIdOrderById(anyLong())).thenReturn(List.of());
    }

    private static Question question(long id, String type, String status) {
        Question q = Question.builder().questionType(type).status(status).content("Câu hỏi")
                .jlptLevel("N5").skillType("VOCABULARY").build();
        q.setId(id);
        return q;
    }

    private Question stored(long id, String type, String status) {
        Question q = question(id, type, status);
        when(questions.findById(id)).thenReturn(Optional.of(q));
        return q;
    }

    private static ManagerQuestionForm mc(String status) {
        ManagerQuestionForm f = new ManagerQuestionForm();
        f.setQuestionType("MULTI_CHOICE");
        f.setContent("Câu hỏi");
        f.setStatus(status);
        f.setOptionA("A");
        f.setOptionB("B");
        f.setAnswerKeys(List.of("A"));
        return f;
    }

    private static ManagerQuestionForm passage(String status, String skill) {
        ManagerQuestionForm f = new ManagerQuestionForm();
        f.setQuestionType("PASSAGE");
        f.setContent("Đoạn văn");
        f.setStatus(status);
        f.setJlptLevel("N5");
        f.setSkillType(skill);
        return f;
    }

    @SuppressWarnings("unchecked")
    private List<QuestionOption> savedOptions() {
        ArgumentCaptor<List<QuestionOption>> captor = ArgumentCaptor.forClass(List.class);
        verify(options).saveAll(captor.capture());
        return captor.getValue();
    }

    @Test
    @DisplayName("UTC_MQS_001 search with usage counts")
    void UTC_MQS_001() {
        Question q1 = question(1, "MULTI_CHOICE", "ACTIVE");
        Question q2 = question(2, "MULTI_CHOICE", "ACTIVE");
        when(questions.searchForManager("kanji", "", "N5", "", "", PageRequest.of(0, 20)))
                .thenReturn(new PageImpl<>(List.of(q1, q2), PageRequest.of(0, 20), 2));
        when(questions.batchCountExamUsages(List.of(1L, 2L))).thenReturn(List.<Object[]>of(new Object[]{1L, 3L}));
        when(questions.batchCountQuizUsages(List.of(1L, 2L))).thenReturn(List.<Object[]>of(new Object[]{2L, 5L}));
        when(questions.batchCountChildren(List.of(1L, 2L))).thenReturn(List.of());
        Page<QuestionListRow> page = service.search(" kanji ", null, "N5", null, null, 0);
        assertThat(page.getContent()).extracting(QuestionListRow::id, QuestionListRow::examCount, QuestionListRow::quizCount)
                .containsExactly(tuple(1L, 3L, 0L), tuple(2L, 0L, 5L));
        assertThat(page.getContent().get(1).totalUsages()).isEqualTo(5);
    }

    @Test
    @DisplayName("UTC_MQS_002 findById missing")
    void UTC_MQS_002() {
        assertThatThrownBy(() -> service.findById(999)).isInstanceOf(IllegalArgumentException.class).hasMessage("Không tìm thấy câu hỏi.");
    }

    @Test
    @DisplayName("UTC_MQS_003 create trims content and options")
    void UTC_MQS_003() {
        ManagerQuestionForm f = mc("DRAFT");
        f.setContent(" 今日は何曜日ですか。 ");
        f.setOptionA(" 月曜日 ");
        f.setOptionB("火曜日");
        f.setOptionC(" ");
        f.setJlptLevel("N5");
        f.setAnswerKeys(List.of("B"));
        Question saved = service.create(f);
        assertThat(saved.getContent()).isEqualTo("今日は何曜日ですか。");
        assertThat(saved.getJlptLevel()).isEqualTo("N5");
        assertThat(service.toForm(saved)).satisfies(form -> {
            assertThat(form.getOptionA()).isEqualTo("月曜日");
            assertThat(form.getOptionB()).isEqualTo("火曜日");
            assertThat(form.getOptionC()).isNull();
        });
        assertThat(saved.getAnswerKey()).isEqualTo("[\"B\"]");
    }

    @Test
    @DisplayName("UTC_MQS_004 invalid question type")
    void UTC_MQS_004() {
        ManagerQuestionForm f = mc("DRAFT");
        f.setQuestionType("INVALID");
        assertThatThrownBy(() -> service.create(f)).isInstanceOf(IllegalArgumentException.class).hasMessage("Loại câu hỏi không hợp lệ.");
        verify(questions, never()).save(any());
    }

    @Test
    @DisplayName("UTC_MQS_005 update to ACTIVE")
    void UTC_MQS_005() {
        Question q = stored(1, "MULTI_CHOICE", "DRAFT");
        ManagerQuestionForm f = mc("ACTIVE");
        f.setContent("Nội dung mới");
        f.setJlptLevel("N5");
        f.setSkillType("VOCABULARY");
        Question saved = service.update(1, f);
        assertThat(saved).isSameAs(q);
        assertThat(saved.getStatus()).isEqualTo("ACTIVE");
        assertThat(saved.getContent()).isEqualTo("Nội dung mới");
        assertThat(saved.getJlptLevel()).isEqualTo("N5");
        assertThat(saved.getSkillType()).isEqualTo("VOCABULARY");
    }

    @Test
    @DisplayName("UTC_MQS_006 update missing question")
    void UTC_MQS_006() {
        assertThatThrownBy(() -> service.update(999, mc("DRAFT")))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Không tìm thấy câu hỏi.");
        verify(questions, never()).save(any());
    }

    @Test
    @DisplayName("UTC_MQS_007 delete unused question")
    void UTC_MQS_007() {
        Question q = stored(1, "MULTI_CHOICE", "DRAFT");
        service.delete(1);
        verify(questions).delete(q);
        verify(questions, never()).deleteAll(anyList());
    }

    @Test
    @DisplayName("UTC_MQS_008 delete used question")
    void UTC_MQS_008() {
        stored(1, "MULTI_CHOICE", "ACTIVE");
        when(questions.isUsedAnywhere(1L)).thenReturn(true);
        assertThatThrownBy(() -> service.delete(1)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Không thể xóa câu hỏi đang được sử dụng trong đề thi hoặc quiz. Hãy gỡ câu hỏi khỏi tất cả đề thi/quiz trước.");
        verify(questions, never()).delete(any());
    }

    @Test
    @DisplayName("UTC_MQS_009 toForm")
    void UTC_MQS_009() {
        Question q = question(1, "MULTI_CHOICE", "ACTIVE");
        q.setOptions("[{\"key\":\"A\",\"text\":\"一\"},{\"key\":\"B\",\"text\":\"二\"},{\"key\":\"D\",\"text\":\"四\"}]");
        q.setAnswerKey("[\"A\",\"D\"]");
        q.setParentId(9L);
        ManagerQuestionForm f = service.toForm(q);
        assertThat(f.getId()).isEqualTo(1L);
        assertThat(f.getOptionA()).isEqualTo("一");
        assertThat(f.getOptionB()).isEqualTo("二");
        assertThat(f.getOptionC()).isNull();
        assertThat(f.getOptionD()).isEqualTo("四");
        assertThat(f.getAnswerKeys()).containsExactly("A", "D");
        assertThat(f.getParentId()).isEqualTo(9L);
    }

    @Test
    @DisplayName("UTC_MQS_010 toForm with broken JSON")
    void UTC_MQS_010() {
        Question q = question(1, "MULTI_CHOICE", "DRAFT");
        q.setOptions("not json");
        q.setAnswerKey("{broken");
        ManagerQuestionForm f = service.toForm(q);
        assertThat(f.getOptionA()).isNull();
        assertThat(f.getAnswerKeys()).isEmpty();
    }

    @Test
    @DisplayName("UTC_MQS_011 usage stats")
    void UTC_MQS_011() {
        when(questions.countExamUsages(1L)).thenReturn(4L);
        when(questions.countQuizUsages(1L)).thenReturn(2L);
        when(questions.countActiveExamUsages(1L)).thenReturn(1L);
        when(questions.countActiveQuizUsages(1L)).thenReturn(0L);
        QuestionUsageStats stats = service.getUsageStats(1);
        assertThat(stats).isEqualTo(new QuestionUsageStats(4, 2, 1, 0));
        assertThat(stats.totalUsages()).isEqualTo(6);
    }

    @Test
    @DisplayName("UTC_MQS_012 usage stats record")
    void UTC_MQS_012() {
        QuestionUsageStats stats = new QuestionUsageStats(3, 4, 1, 0);
        assertThat(stats.isUsedInActiveExamOrQuiz()).isTrue();
        assertThat(stats.totalUsages()).isEqualTo(7);
    }

    @Test
    @DisplayName("UTC_MQS_013 options")
    void UTC_MQS_013() {
        ManagerQuestionOptions o = service.options();
        assertThat(o.questionTypes()).containsExactly("MULTI_CHOICE", "PASSAGE");
        assertThat(o.statuses()).containsExactly("DRAFT", "ACTIVE", "ARCHIVED");
        assertThat(o.jlptLevels()).containsExactly("N5", "N4", "N3", "N2", "N1");
        assertThat(o.skillTypes()).containsExactly("VOCABULARY", "GRAMMAR", "LISTENING", "READING");
    }

    @Test
    @DisplayName("UTC_MQS_014 children")
    void UTC_MQS_014() {
        List<Question> children = List.of(question(11, "MULTI_CHOICE", "DRAFT"), question(12, "MULTI_CHOICE", "DRAFT"));
        when(questions.findByParentIdOrderById(10L)).thenReturn(children);
        assertThat(service.findChildren(10)).extracting(Question::getId).containsExactly(11L, 12L);
    }

    @Test
    @DisplayName("UTC_MQS_015 child inherits passage audio")
    void UTC_MQS_015() {
        Question parent = stored(10, "PASSAGE", "DRAFT");
        parent.setAudioUrl("https://example.com/audio.mp3");
        ManagerQuestionForm f = mc("DRAFT");
        f.setParentId(10L);
        f.setAudioUrl(null);
        Question saved = service.create(f);
        assertThat(saved.getParentId()).isEqualTo(10L);
        assertThat(saved.getAudioUrl()).isEqualTo("https://example.com/audio.mp3");
    }

    @Test
    @DisplayName("UTC_MQS_016 create saves question_options")
    void UTC_MQS_016() {
        ManagerQuestionForm f = mc("DRAFT");
        f.setOptionC("C");
        service.create(f);
        assertThat(savedOptions()).extracting(QuestionOption::getLabel, QuestionOption::getIsCorrect, QuestionOption::getQuestionId)
                .containsExactly(tuple("A", true, 100L), tuple("B", false, 100L), tuple("C", false, 100L));
    }

    private static QuestionOption option(String label, String text, boolean correct) {
        return QuestionOption.builder().questionId(1L).label(label).optionText(text).isCorrect(correct).build();
    }

    @Test
    @DisplayName("UTC_MQS_017 update syncs question_options")
    void UTC_MQS_017() {
        stored(1, "MULTI_CHOICE", "DRAFT");
        QuestionOption a = option("A", "Old A", true);
        QuestionOption b = option("B", "Old B", false);
        when(options.findByQuestionIdOrderByLabelAsc(1L)).thenReturn(List.of(a, b));
        ManagerQuestionForm f = mc("DRAFT");
        f.setJlptLevel("N5");
        f.setSkillType("VOCABULARY");
        f.setOptionA("New A");
        f.setOptionB("New B");
        f.setAnswerKeys(List.of("B"));
        service.update(1, f);
        List<QuestionOption> saved = savedOptions();
        assertThat(saved).containsExactly(a, b);
        assertThat(saved).extracting(QuestionOption::getOptionText, QuestionOption::getIsCorrect)
                .containsExactly(tuple("New A", false), tuple("New B", true));
        verify(options, never()).deleteAll(anyList());
    }

    @Test
    @DisplayName("UTC_MQS_018 update removes dropped option")
    void UTC_MQS_018() {
        stored(1, "MULTI_CHOICE", "DRAFT");
        QuestionOption c = option("C", "C", false);
        when(options.findByQuestionIdOrderByLabelAsc(1L)).thenReturn(List.of(option("A", "A", true), option("B", "B", false), c));
        ManagerQuestionForm f = mc("DRAFT");
        f.setJlptLevel("N5");
        f.setSkillType("VOCABULARY");
        service.update(1, f);
        verify(options).deleteAll(List.of(c));
        assertThat(savedOptions()).extracting(QuestionOption::getLabel).containsExactly("A", "B");
    }

    @Test
    @DisplayName("UTC_MQS_019 delete cleans question_options first")
    void UTC_MQS_019() {
        Question q = stored(1, "MULTI_CHOICE", "DRAFT");
        service.delete(1);
        InOrder order = inOrder(options, questions);
        order.verify(options).deleteByQuestionId(1L);
        order.verify(questions).delete(q);
    }

    @Test
    @DisplayName("UTC_MQS_020 ACTIVE without level")
    void UTC_MQS_020() {
        ManagerQuestionForm f = mc("ACTIVE");
        f.setSkillType("VOCABULARY");
        f.setJlptLevel(null);
        assertThatThrownBy(() -> service.create(f)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Câu hỏi ACTIVE phải có cấp độ JLPT.");
        verify(questions, never()).save(any());
    }

    @Test
    @DisplayName("UTC_MQS_021 blank content")
    void UTC_MQS_021() {
        ManagerQuestionForm f = mc("DRAFT");
        f.setContent(null);
        assertThatThrownBy(() -> service.create(f)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Nội dung câu hỏi không được để trống.");
        verify(questions, never()).save(any());
    }

    @Test
    @DisplayName("UTC_MQS_022 bulk ACTIVE skips ineligible")
    void UTC_MQS_022() {
        List<Long> ids = List.of(1L, 2L, 3L);
        when(questions.findIdsWithIncompleteInfo(ids)).thenReturn(List.of(2L));
        when(questions.findIdsWithMissingAnswers(ids)).thenReturn(List.of(3L));
        when(questions.findChildIdsByParentIds(ids)).thenReturn(List.of());
        when(questions.bulkSetStatus(List.of(1L), "ACTIVE")).thenReturn(1);
        BulkUpdateResult r = service.bulkUpdateStatus(ids, "ACTIVE");
        assertThat(r).isEqualTo(new BulkUpdateResult(1, 2));
        verify(questions).bulkSetStatusByParentIds(List.of(1L), "ACTIVE");
    }

    @Test
    @DisplayName("UTC_MQS_023 bulk ACTIVE none eligible")
    void UTC_MQS_023() {
        List<Long> ids = List.of(1L, 2L);
        when(questions.findIdsWithIncompleteInfo(ids)).thenReturn(List.of(1L));
        when(questions.findIdsWithMissingAnswers(ids)).thenReturn(List.of(2L));
        assertThatThrownBy(() -> service.bulkUpdateStatus(ids, "ACTIVE")).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Không có câu hỏi nào đủ điều kiện để chuyển sang ACTIVE (thiếu cấp độ JLPT, kỹ năng, đáp án, audio hoặc câu hỏi con).");
        verify(questions, never()).bulkSetStatus(anyList(), anyString());
    }

    @Test
    @DisplayName("UTC_MQS_024 all ids without paging")
    void UTC_MQS_024() {
        when(questions.searchIdsForManager("kanji", "", "N5", "", "ACTIVE")).thenReturn(List.of(1L, 2L));
        assertThat(service.searchAllIds(" kanji ", null, "N5 ", null, "ACTIVE")).containsExactly(1L, 2L);
    }

    @Test
    @DisplayName("UTC_MQS_025 cannot move used question to DRAFT")
    void UTC_MQS_025() {
        stored(1, "MULTI_CHOICE", "ACTIVE");
        when(questions.countActiveExamUsages(1L)).thenReturn(1L);
        ManagerQuestionForm f = mc("DRAFT");
        f.setJlptLevel("N5");
        f.setSkillType("VOCABULARY");
        assertThatThrownBy(() -> service.update(1, f)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Không thể chuyển sang DRAFT: câu hỏi đang được sử dụng trong 1 đề thi đang hoạt động. "
                        + "Hãy gỡ câu hỏi hoặc chuyển đề thi/quiz sang trạng thái khác trước.");
        verify(questions, never()).save(any());
    }

    @Test
    @DisplayName("UTC_MQS_026 archive passage cascades to child")
    @SuppressWarnings("unchecked")
    void UTC_MQS_026() {
        stored(1, "PASSAGE", "ACTIVE");
        Question child = question(2, "MULTI_CHOICE", "ACTIVE");
        when(questions.findByParentIdOrderById(1L)).thenReturn(List.of(child));
        service.update(1, passage("ARCHIVED", "VOCABULARY"));
        assertThat(child.getStatus()).isEqualTo("ARCHIVED");
        ArgumentCaptor<Collection<Question>> saved = ArgumentCaptor.forClass(Collection.class);
        verify(questions).saveAll(saved.capture());
        assertThat(saved.getValue()).containsExactly(child);
    }

    @Test
    @DisplayName("UTC_MQS_027 ACTIVE listening passage without audio")
    void UTC_MQS_027() {
        ManagerQuestionForm f = passage("ACTIVE", "LISTENING");
        f.setAudioUrl(null);
        assertThatThrownBy(() -> service.create(f)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Bài nghe ACTIVE phải có file audio.");
        verify(questions, never()).save(any());
    }

    @Test
    @DisplayName("UTC_MQS_028 bulk DRAFT skips question used by published quiz")
    void UTC_MQS_028() {
        when(questions.findChildIdsByParentIds(List.of(1L, 2L))).thenReturn(List.of());
        when(questions.findIdsUsedInActiveExams(List.of(1L, 2L))).thenReturn(List.of());
        when(questions.findIdsUsedInActiveQuizzes(List.of(1L, 2L))).thenReturn(List.of(2L));
        when(questions.bulkSetStatus(List.of(1L), "DRAFT")).thenReturn(1);

        var result = service.bulkUpdateStatus(List.of(1L, 2L), "DRAFT");

        assertThat(result.updated()).isEqualTo(1);
        assertThat(result.skipped()).isEqualTo(1);
        verify(questions).bulkSetStatus(List.of(1L), "DRAFT");
        verify(questions).bulkSetStatusByParentIds(List.of(1L), "DRAFT");
    }

    @Test
    @DisplayName("UTC_MQS_029 invalid bulk status")
    void UTC_MQS_029() {
        assertThatThrownBy(() -> service.bulkUpdateStatus(List.of(1L), "PUBLISHED"))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Trạng thái không hợp lệ.");
        verify(questions, never()).bulkSetStatus(anyList(), anyString());
    }

    @Test
    @DisplayName("UTC_MQS_030 bulk ACTIVE passage with complete child")
    void UTC_MQS_030() {
        List<Long> ids = List.of(1L);
        when(questions.findIdsWithIncompleteInfo(anyList())).thenReturn(List.of());
        when(questions.findIdsWithMissingAnswers(anyList())).thenReturn(List.of());
        when(questions.findPassageIdsWithoutChildren(ids)).thenReturn(List.of());
        when(questions.findChildIdsByParentIds(ids)).thenReturn(List.of(10L));
        when(questions.bulkSetStatus(ids, "ACTIVE")).thenReturn(1);
        assertThat(service.bulkUpdateStatus(ids, "ACTIVE")).isEqualTo(new BulkUpdateResult(1, 0));
        verify(questions).bulkSetStatus(ids, "ACTIVE");
        verify(questions).bulkSetStatusByParentIds(ids, "ACTIVE");
        verify(questions, never()).findParentIdsOfChildren(anyList());
    }

    @Test
    @DisplayName("UTC_MQS_031 question type cannot change")
    void UTC_MQS_031() {
        stored(1, "MULTI_CHOICE", "DRAFT");
        assertThatThrownBy(() -> service.update(1, passage("DRAFT", "READING"))).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Không thể đổi loại câu hỏi sau khi đã tạo.");
        verify(questions, never()).save(any());
    }

    @Test
    @DisplayName("UTC_MQS_032 new passage audio copied to children")
    void UTC_MQS_032() {
        Question q = stored(1, "PASSAGE", "DRAFT");
        q.setSkillType("LISTENING");
        q.setAudioUrl("/uploads/old.mp3");
        ManagerQuestionForm f = passage("DRAFT", "LISTENING");
        f.setAudioUrl("/uploads/new.mp3");
        Question saved = service.update(1, f);
        assertThat(saved.getAudioUrl()).isEqualTo("/uploads/new.mp3");
        verify(questions).copyAudioToChildren(1L, "/uploads/new.mp3", "/uploads/old.mp3");
    }

    @Test
    @DisplayName("UTC_MQS_033 ACTIVE passage cascades to complete child")
    @SuppressWarnings("unchecked")
    void UTC_MQS_033() {
        stored(1, "PASSAGE", "DRAFT");
        Question child = question(2, "MULTI_CHOICE", "DRAFT");
        when(questions.findByParentIdOrderById(1L)).thenReturn(List.of(child));
        when(questions.findIdsWithIncompleteInfo(List.of(2L))).thenReturn(List.of());
        when(questions.findIdsWithMissingAnswers(List.of(2L))).thenReturn(List.of());
        service.update(1, passage("ACTIVE", "READING"));
        assertThat(child.getStatus()).isEqualTo("ACTIVE");
        ArgumentCaptor<Collection<Question>> saved = ArgumentCaptor.forClass(Collection.class);
        verify(questions).saveAll(saved.capture());
        assertThat(saved.getValue()).containsExactly(child);
    }

    @Test
    @DisplayName("UTC_MQS_034 learner results block delete")
    void UTC_MQS_034() {
        stored(1, "MULTI_CHOICE", "ARCHIVED");
        doThrow(new DataIntegrityViolationException("fk_exam_result_details")).when(questions).flush();
        assertThatThrownBy(() -> service.delete(1)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Câu hỏi đã có kết quả làm bài của học viên nên không thể xóa. Hãy chuyển câu hỏi sang ARCHIVED thay vì xóa.");
    }

    @Test
    @DisplayName("UTC_MQS_035 imported child keeps options pending")
    void UTC_MQS_035() {
        Question parent = question(10, "PASSAGE", "DRAFT");
        ManagerQuestionForm f = mc("DRAFT");
        f.setParentId(10L);
        f.setOptionC("C");
        f.setOptionD("D");
        f.setAnswerKeys(List.of("B"));
        List<QuestionOption> pending = new ArrayList<>();
        Question saved = service.createImported(f, parent, pending);
        assertThat(saved.getParentId()).isEqualTo(10L);
        assertThat(pending).extracting(QuestionOption::getLabel).containsExactly("A", "B", "C", "D");
        assertThat(pending).filteredOn(QuestionOption::getIsCorrect).extracting(QuestionOption::getLabel).containsExactly("B");
        verify(options, never()).saveAll(anyList());
        verify(questions, never()).findById(10L);
    }

    @Test
    @DisplayName("UTC_MQS_036 imported child with mismatched parent")
    void UTC_MQS_036() {
        Question parent = question(11, "PASSAGE", "DRAFT");
        ManagerQuestionForm f = mc("DRAFT");
        f.setParentId(10L);
        assertThatThrownBy(() -> service.createImported(f, parent, new ArrayList<>()))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Câu hỏi cha phải là loại PASSAGE.");
        verify(questions, never()).save(any());
    }

    @Test
    @DisplayName("UTC_MQS_037 create saves options in one call")
    void UTC_MQS_037() {
        ManagerQuestionForm f = mc("DRAFT");
        f.setOptionC("C");
        f.setOptionD("D");
        Question saved = service.create(f);
        assertThat(saved.getId()).isEqualTo(100L);
        verify(options, times(1)).saveAll(anyList());
        assertThat(savedOptions()).hasSize(4);
        verify(options, never()).save(any());
    }

    @SuppressWarnings("unused")
    private static Set<Long> none() { return Set.of(); }

    private Question storedChoice() {
        Question question = stored(1, "MULTI_CHOICE", "ACTIVE");
        question.setOptions("""
                [{"key":"A","text":" A "},{"key":"B","text":"B"},{"key":"C","text":"C"},{"key":"D","text":"D"}]
                """);
        question.setAnswerKey("[\"A\"]");
        return question;
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"A", "B", "C", "D", "key", "remove", "add", "removeA", "removeKey"})
    void publishedUsageLocksChoices(String change) {
        Question question = storedChoice();
        if ("add".equals(change)) question.setOptions("""
                [{"key":"A","text":"A"},{"key":"B","text":"B"}]
                """);
        String original = question.getOptions();
        if ("key".equals(change) || "C".equals(change)) when(questions.countActiveQuizUsages(1L)).thenReturn(1L);
        else when(questions.countActiveExamUsages(1L)).thenReturn(1L);
        ManagerQuestionForm form = service.toForm(question);
        switch (change) {
            case "A" -> form.setOptionA("X");
            case "B" -> form.setOptionB("X");
            case "C", "add" -> form.setOptionC("X");
            case "D" -> form.setOptionD("X");
            case "remove" -> form.setOptionD("");
            case "removeA" -> form.setOptionA("");
            case "removeKey" -> form.setAnswerKeys(List.of());
            case "key" -> form.setAnswerKeys(List.of("B"));
        }
        assertThatThrownBy(() -> service.update(1, form)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("DRAFT");
        assertThat(question.getOptions()).isEqualTo(original);
        assertThat(question.getAnswerKey()).isEqualTo("[\"A\"]");
        verify(questions, never()).save(any());
    }

    @Test
    void publishedUsageAllowsTextAndAudioEdits() {
        Question question = storedChoice();
        when(questions.countActiveQuizUsages(1L)).thenReturn(1L);
        ManagerQuestionForm form = service.toForm(question);
        form.setOptionA("A");
        form.setOptionB(" B ");
        form.setAnswerKeys(List.of(" A "));
        form.setContent("Mới");
        form.setExplanation("Giải thích");
        form.setAudioUrl("/new.mp3");
        service.update(1, form);
        assertThat(question.getContent()).isEqualTo("Mới");
        assertThat(question.getExplanation()).isEqualTo("Giải thích");
        assertThat(question.getAudioUrl()).isEqualTo("/new.mp3");
    }

    @Test
    void draftExamAllowsAnswerChanges() {
        Question question = storedChoice();
        when(questions.countExamUsages(1L)).thenReturn(1L);
        ManagerQuestionForm form = service.toForm(question);
        form.setOptionB("Mới");
        form.setAnswerKeys(List.of("B"));
        service.update(1, form);
        assertThat(question.getOptions()).contains("Mới");
        assertThat(question.getAnswerKey()).contains("B");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"A,B", "B,D"})
    void duplicateChoicesUseExamNormalization(String first, String second) {
        var form = mc("DRAFT");
        form.setOptionB("  Ab   c  ");
        if ("A".equals(first)) form.setOptionA("ＡＢ c");
        else form.setOptionD("ab c");
        assertThatThrownBy(() -> service.create(form)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(first + " và " + second);
        verify(questions, never()).save(any());
    }

    @Test
    void distinctChoicesIgnoreOptionalBlanks() {
        var form = mc("DRAFT");
        form.setOptionC(" ");
        form.setOptionD("");
        assertThat(service.create(form).getOptions()).contains("A", "B");
    }

    @Test
    void unchangedLegacyDuplicateDoesNotBlockExplanation() {
        Question question = storedChoice();
        question.setOptions("""
                [{"key":"A","text":"x"},{"key":"B","text":"x"}]
                """);
        var form = service.toForm(question);
        form.setExplanation("Mới");
        assertThat(service.update(1, form).getExplanation()).isEqualTo("Mới");
    }

    private void bankQuestion(Long parent) {
        var key = org.mockito.Mockito.mock(QuestionRepository.ImportedKey.class);
        when(key.getContent()).thenReturn("câu hỏi");
        when(key.getQuestionType()).thenReturn("MULTI_CHOICE");
        when(key.getJlptLevel()).thenReturn("N5");
        when(key.getSkillType()).thenReturn("VOCABULARY");
        when(key.getParentId()).thenReturn(parent);
        when(questions.findImportedKeys(Set.of("câu hỏi"))).thenReturn(List.of(key));
    }

    @Test
    void manualDuplicateUsesImportKey() {
        bankQuestion(null);
        var form = mc("ACTIVE");
        form.setContent("  CÂU HỎI ");
        form.setJlptLevel("N5");
        form.setSkillType("VOCABULARY");
        assertThatThrownBy(() -> service.create(form)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("trùng");
        verify(questions, never()).save(any());
    }

    @Test
    void changedContentCannotMatchBank() {
        bankQuestion(null);
        Question question = storedChoice();
        question.setContent("Khác");
        var form = service.toForm(question);
        form.setContent("Câu hỏi");
        assertThatThrownBy(() -> service.update(1, form)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("trùng");
        assertThat(question.getContent()).isEqualTo("Khác");
    }

    @Test
    void differentParentOrLevelAllowsSameQuestion() {
        bankQuestion(8L);
        stored(8, "PASSAGE", "DRAFT");
        stored(9, "PASSAGE", "DRAFT");
        var form = mc("DRAFT");
        form.setSkillType("VOCABULARY");
        form.setJlptLevel("N5");
        form.setParentId(9L);
        assertThat(service.create(form).getParentId()).isEqualTo(9L);
        form.setParentId(8L);
        form.setJlptLevel("N4");
        assertThat(service.create(form).getJlptLevel()).isEqualTo("N4");
    }

    @Test
    void unchangedBankKeyAndBlankListeningSkipLookup() {
        bankQuestion(null);
        var form = service.toForm(storedChoice());
        form.setExplanation("Mới");
        assertThat(service.update(1, form).getExplanation()).isEqualTo("Mới");
        var listening = passage("DRAFT", "LISTENING");
        listening.setContent(" ");
        service.create(listening);
        verify(questions, never()).findImportedKeys(any());
    }
}
