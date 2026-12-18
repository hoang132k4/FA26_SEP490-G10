package com.jeps.unittest;

import com.jeps.modules.exam.dto.ExamCardDto;
import com.jeps.modules.exam.dto.ExamHistoryDto;
import com.jeps.modules.exam.dto.ExamResultResponse;
import com.jeps.modules.exam.dto.ExamTakeResponse;
import com.jeps.modules.exam.dto.OptionDto;
import com.jeps.modules.exam.dto.QuestionDto;
import com.jeps.modules.exam.dto.ScoringEvaluationResult;
import com.jeps.modules.exam.dto.SingleQuestionScoreResult;
import com.jeps.modules.exam.entity.Exam;
import com.jeps.modules.exam.reader.LearnerExamResultReader;
import com.jeps.modules.exam.reader.LearnerQuestionReader;
import com.jeps.modules.exam.repository.ExamRepository;
import com.jeps.modules.exam.service.impl.AssessmentScoringServiceImpl;
import com.jeps.modules.exam.service.impl.ExamServiceImpl;
import com.jeps.modules.exam.writer.LearnerExamResultWriter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Report 5.1 – sheet ExamService (ExamServiceImpl + AssessmentScoringServiceImpl). */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@org.springframework.test.context.ActiveProfiles("test")
class ExamServiceTest {

    @Mock ExamRepository exams;
    @Mock LearnerQuestionReader questionReader;
    @Mock LearnerExamResultWriter writer;
    @Mock LearnerExamResultReader resultReader;
    ExamServiceImpl service;
    final AssessmentScoringServiceImpl scoring = new AssessmentScoringServiceImpl();

    final List<QuestionDto> qs = new ArrayList<>();
    final Map<String, String> answers = new HashMap<>();
    long nextId = 1;

    @BeforeEach
    void setUp() {
        service = new ExamServiceImpl(exams, questionReader, writer, resultReader, scoring);
        when(exams.findById(anyLong())).thenReturn(Optional.empty());
    }

    // ---------- fixtures ----------

    private static QuestionDto q(long id, String group, Integer points) {
        return QuestionDto.builder().id(id).skillGroup(group).points(points).content("Q" + id)
                .options(new ArrayList<>(List.of(OptionDto.builder().id(id * 10 + 1).correct(true).build(),
                        OptionDto.builder().id(id * 10 + 2).correct(false).build())))
                .build();
    }

    /** Adds {@code total} questions of a skill group; the first {@code correct} are answered right, the rest wrong. */
    private void section(String group, int total, int correct, Integer points) {
        for (int i = 0; i < total; i++) {
            long id = nextId++;
            qs.add(q(id, group, points));
            answers.put("q_" + id, String.valueOf(i < correct ? id * 10 + 1 : id * 10 + 2));
        }
    }

    private void section(String group, int total, int correct) {
        section(group, total, correct, 2);
    }

    private Exam exam(long id, String type, String level) {
        Exam e = new Exam(id, "Exam " + id, type, level, 105, 0, null, "PUBLISHED", null);
        when(exams.findById(id)).thenReturn(Optional.of(e));
        when(questionReader.findQuestionsForEvaluation(id)).thenReturn(qs);
        when(questionReader.findQuestionsForTaking(id)).thenReturn(qs);
        when(questionReader.countQuestionsByExamId(id)).thenAnswer(i -> (long) qs.size());
        return e;
    }

    private ExamResultResponse evaluate(long examId) {
        return service.evaluateSubmission(examId, answers, 1800);
    }

    // ---------- placement exam for taking ----------

    @Test
    @DisplayName("UTC_EXAM_001 placement N3")
    void UTC_EXAM_001() {
        Exam n5 = new Exam(4L, "Đề đánh giá trình độ N5", "PLACEMENT_TEST", "N5", 60, 10, null, "PUBLISHED", null);
        Exam n3 = new Exam(5L, "Đề đánh giá trình độ N3", "PLACEMENT_TEST", "N3", 60, 10, null, "PUBLISHED", null);
        when(exams.findByExamTypeIgnoreCase("PLACEMENT_TEST")).thenReturn(List.of(n5, n3));
        when(exams.findById(5L)).thenReturn(Optional.of(n3));
        section("VOCAB_GRAMMAR", 10, 0);
        when(questionReader.countQuestionsByExamId(5L)).thenReturn(10L);
        when(questionReader.findQuestionsForTaking(5L)).thenReturn(qs);
        ExamTakeResponse r = service.getPlacementExamForTaking("N3");
        assertThat(r.getExamId()).isEqualTo(5L);
        assertThat(r.getExamTitle()).isEqualTo("Đề đánh giá trình độ N3");
        assertThat(r.getJlptLevel()).isEqualTo("N3");
        assertThat(r.getTotalQuestions()).isEqualTo(10);
    }

    @Test
    @DisplayName("UTC_EXAM_002 no placement exam")
    void UTC_EXAM_002() {
        when(exams.findByExamTypeIgnoreCase("PLACEMENT_TEST")).thenReturn(List.of());
        assertThatThrownBy(() -> service.getPlacementExamForTaking("N1")).isInstanceOfSatisfying(ResponseStatusException.class, e -> {
            assertThat(e.getStatusCode().value()).isEqualTo(404);
            assertThat(e.getReason()).isEqualTo("Hiện chưa có bài đánh giá đầu vào nào trong hệ thống.");
        });
    }

    @Test
    void randomMockUsesReadyExamsAtRequestedLevel() {
        var pool = java.util.stream.LongStream.rangeClosed(1, 4)
                .mapToObj(id -> new Exam(id, "JLPT", "JLPT_MOCK", "N3", 60, 10, null, "PUBLISHED", null)).toList();
        when(exams.findByExamTypeIgnoreCaseAndJlptLevelIgnoreCase("JLPT_MOCK", "N3")).thenReturn(pool);
        for (long id = 1; id <= 3; id++) {
            when(questionReader.countQuestionsByExamId(id)).thenReturn(10L);
        }
        var ids = new java.util.HashSet<Long>();
        for (int i = 0; i < 20; i++) ids.add(service.getRandomMockExam("N3"));
        assertThat(ids).hasSizeGreaterThanOrEqualTo(2).isSubsetOf(1L, 2L, 3L);
    }

    @Test
    void placementRejectsEmptyExamAndOtherLevels() {
        when(exams.findByExamTypeIgnoreCase("PLACEMENT_TEST")).thenReturn(List.of(
                new Exam(1L, "A", "PLACEMENT_TEST", "N5", 60, 10, null, "PUBLISHED", null),
                new Exam(2L, "B", "PLACEMENT_TEST", "N3", 60, 10, null, "PUBLISHED", null)));
        assertThatThrownBy(() -> service.getPlacementExamForTaking("N3"))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> assertThat(ex.getStatusCode().value()).isEqualTo(404));
    }

    // ---------- placement evaluation ----------

    @Test
    @DisplayName("UTC_EXAM_003 low raw placement score passes")
    void UTC_EXAM_003() {
        exam(15, "PLACEMENT_TEST", null);
        section("VOCAB_GRAMMAR", 60, 9, 3);
        ExamResultResponse r = evaluate(15);
        assertThat(r.getPassed()).isTrue();
        assertThat(r.getScore()).isEqualTo(27);
        assertThat(r.getTotalPossibleScore()).isEqualTo(180);
    }

    // ---------- evaluate and save ----------

    @Test
    @DisplayName("UTC_EXAM_004 details save fails")
    void UTC_EXAM_004() {
        exam(8, "JLPT_MOCK", "N3");
        section("VOCAB_GRAMMAR", 5, 3);
        when(writer.saveExamResultSummary(any(), any(), any(), any(), anyBoolean(), any(), any())).thenReturn(301L);
        doThrow(new DataAccessResourceFailureException("details")).when(writer).saveExamResultDetails(anyLong(), anyList());
        ExamResultResponse r = service.evaluateAndSaveSubmission(8L, 10L, answers, 600);
        assertThat(r.isPersistentSaved()).isFalse();
        assertThat(r.getResultId()).isNull();
    }

    // ---------- scoring service ----------

    @Test
    @DisplayName("UTC_EXAM_020 skill display names")
    void UTC_EXAM_020() {
        assertThat(scoring.getSkillDisplayName("VOCAB_GRAMMAR")).isEqualTo("Từ vựng • Ngữ pháp");
        assertThat(scoring.getSkillDisplayName("READING")).isEqualTo("Đọc hiểu");
        assertThat(scoring.getSkillDisplayName("LISTENING")).isEqualTo("Nghe hiểu");
        assertThat(scoring.getSkillDisplayName("UNKNOWN")).isEqualTo("UNKNOWN");
    }

    @Test @DisplayName("UTC_EXAM_021") void UTC_EXAM_021() { assertThat(scoring.resolveMilestonePassingThreshold(150, 90)).isEqualTo(90); }

    @Test
    @DisplayName("UTC_EXAM_022 JLPT pass marks")
    void UTC_EXAM_022() {
        assertThat(scoring.resolvePassingScore("JLPT_MOCK", "N1", null)).isEqualTo(100);
        assertThat(scoring.resolvePassingScore("JLPT_MOCK", "N2", null)).isEqualTo(90);
        assertThat(scoring.resolvePassingScore("JLPT_MOCK", "N3", null)).isEqualTo(95);
        assertThat(scoring.resolvePassingScore("JLPT_MOCK", "N4", null)).isEqualTo(90);
        assertThat(scoring.resolvePassingScore("JLPT_MOCK", "N5", null)).isEqualTo(80);
    }

    private static QuestionDto option10() {
        return QuestionDto.builder().id(1L).points(2).options(new ArrayList<>(List.of(
                OptionDto.builder().id(10L).correct(true).build(), OptionDto.builder().id(11L).correct(false).build()))).build();
    }

    @Test
    @DisplayName("UTC_EXAM_023 correct answer")
    void UTC_EXAM_023() {
        SingleQuestionScoreResult r = scoring.scoreSingleQuestion(option10(), "10");
        assertThat(r.isCorrect()).isTrue();
        assertThat(r.getEarnedScore()).isEqualTo(2);
    }

    @Test
    @DisplayName("UTC_EXAM_024 non-numeric answer")
    void UTC_EXAM_024() {
        SingleQuestionScoreResult r = scoring.scoreSingleQuestion(option10(), "invalid_non_numeric_option_id");
        assertThat(r.isCorrect()).isFalse();
        assertThat(r.getEarnedScore()).isZero();
    }

    @Test
    @DisplayName("UTC_EXAM_025 category beats content")
    void UTC_EXAM_025() {
        QuestionDto q = QuestionDto.builder().category("GRAMMAR").content("Nghe đoạn hội thoại sau và chọn ngữ pháp đúng").build();
        assertThat(scoring.resolveCanonicalSkill(q)).isEqualTo("GRAMMAR");
    }

    private Map<String, String> answersById() {
        Map<String, String> m = new HashMap<>();
        answers.forEach((k, v) -> m.put("answer_" + k.substring(2), v));
        return m;
    }

    @Test
    @DisplayName("UTC_EXAM_026 mixed answers")
    void UTC_EXAM_026() {
        section("VOCABULARY", 2, 1);
        section("READING", 2, 1);
        section("LISTENING", 1, 1);
        ScoringEvaluationResult r = scoring.scoreQuestions(qs, answersById(), "JLPT_MOCK", "N4", null);
        assertThat(r.getCorrectCount()).isEqualTo(3);
        assertThat(r.getIncorrectCount()).isEqualTo(2);
        assertThat(r.getEarnedScore()).isEqualTo(6);
        assertThat(r.getTotalPossibleScore()).isEqualTo(10);
        assertThat(r.getPercentage()).isEqualByComparingTo("60.0");
        assertThat(r.getSkillBreakdown()).hasSize(3);
    }

    @Test
    @DisplayName("UTC_EXAM_027 exam context")
    void UTC_EXAM_027() {
        section("VOCABULARY", 5, 5);
        Exam ctx = new Exam(2L, "N2 Mock", "JLPT_MOCK", "N2", 105, 5, 90, "PUBLISHED", null);
        ScoringEvaluationResult r = scoring.scoreQuestions(qs, answersById(), ctx);
        assertThat(r.getPassingScore()).isEqualTo(90);
        assertThat(r.isPassed()).isTrue();
    }

    @Test
    @DisplayName("UTC_EXAM_028 untested listening")
    void UTC_EXAM_028() {
        QuestionDto lang = q(1, "VOCABULARY", 2);
        QuestionDto read = q(2, "READING", 2);
        var breakdown = scoring.calculateSkillBreakdown(List.of(lang, read), true);
        var listening = breakdown.stream().filter(s -> "LISTENING".equals(s.getSkillGroup())).findFirst().orElseThrow();
        assertThat(listening.getStatus()).isEqualTo("NOT_ASSESSED");
        assertThat(listening.getPercentage()).isNull();
    }

    // ---------- exam for taking ----------

    @Test
    @DisplayName("UTC_EXAM_029 sections partitioned")
    void UTC_EXAM_029() {
        exam(8, "JLPT_MOCK", "N3");
        section("VOCAB_GRAMMAR", 3, 0);
        section("READING", 2, 0);
        section("LISTENING", 1, 0);
        ExamTakeResponse r = service.getExamForTaking(8L);
        assertThat(r.getVocabGrammarQuestions()).hasSize(3);
        assertThat(r.getReadingQuestions()).hasSize(2);
        assertThat(r.getListeningQuestions()).hasSize(1);
        assertThat(r.getTotalPoints()).isEqualTo(180);
    }

    @Test
    @DisplayName("UTC_EXAM_030 exam missing")
    void UTC_EXAM_030() {
        assertThatThrownBy(() -> service.getExamForTaking(999L)).isInstanceOfSatisfying(ResponseStatusException.class, e -> {
            assertThat(e.getStatusCode().value()).isEqualTo(404);
            assertThat(e.getReason()).isEqualTo("Không tìm thấy đề thi JLPT");
        });
    }

    // ---------- evaluateSubmission ----------

    @Test
    @DisplayName("UTC_EXAM_031 weakest listening")
    void UTC_EXAM_031() {
        exam(8, "JLPT_MOCK", "N3");
        section("VOCAB_GRAMMAR", 10, 8);
        section("READING", 10, 7);
        section("LISTENING", 10, 3);
        ExamResultResponse r = evaluate(8);
        assertThat(r.getWeakestSkill()).isEqualTo("Nghe hiểu");
        assertThat(r.getRecommendation()).isEqualTo("Tập trung ôn luyện thêm kỹ năng Nghe hiểu trước khi thi lại.");
    }

    @Test
    @DisplayName("UTC_EXAM_032 foreign option id")
    void UTC_EXAM_032() {
        exam(8, "JLPT_MOCK", "N3");
        qs.add(q(10, "VOCAB_GRAMMAR", 2));
        ExamResultResponse r = service.evaluateSubmission(8L, Map.of("q_10", "99999"), 60);
        assertThat(r.getUnansweredCount()).isEqualTo(1);
        assertThat(r.getCorrectCount()).isZero();
    }

    @Test
    @DisplayName("UTC_EXAM_033 milestone exams of a course")
    void UTC_EXAM_033() {
        when(exams.findMilestoneAndCourseExams(3L)).thenReturn(List.of(
                new Exam(21L, "Midterm", "MIDTERM", "N4", 45, 20, null, "PUBLISHED", null, 3L),
                new Exam(22L, "Final", "FINAL", "N4", 60, 30, null, "PUBLISHED", null, 3L)));
        List<ExamCardDto> list = service.getMilestoneExams(3L);
        assertThat(list).extracting(ExamCardDto::getExamId).containsExactly(21L, 22L);
    }

    @Test
    @DisplayName("UTC_EXAM_034 status notices")
    void UTC_EXAM_034() {
        exam(15, "PLACEMENT_TEST", "N4");
        section("VOCAB_GRAMMAR", 4, 1);
        assertThat(evaluate(15).getStatusNotice())
                .isEqualTo("Đánh giá năng lực đầu vào hoàn tất. Hệ thống ghi nhận điểm số thực tế để làm cơ sở tư vấn học tập.");
        Exam milestone = exam(16, "MILESTONE", "N4");
        milestone.setPassingScore(60);
        assertThat(service.evaluateSubmission(16L, Map.of(), 60).getStatusNotice())
                .isEqualTo("Bạn chưa đạt điểm yêu cầu cho bài kiểm tra cột mốc này. Hãy xem lại kiến thức và ôn tập thêm.");
        exam(17, "JLPT_MOCK", "N4");
        assertThat(evaluate(17).getStatusNotice()).isEqualTo("Kết quả bài thi thử JLPT đã được tính toán từ dữ liệu đề thi Supabase.");
    }

    // ---------- history ----------

    @Test
    @DisplayName("UTC_EXAM_035 history")
    void UTC_EXAM_035() {
        List<ExamHistoryDto> history = List.of(ExamHistoryDto.builder().resultId(3L).build(),
                ExamHistoryDto.builder().resultId(2L).build(), ExamHistoryDto.builder().resultId(1L).build());
        when(resultReader.findExamHistoryByUserId(10L)).thenReturn(history);
        assertThat(service.getLearnerExamHistory(10L)).extracting(ExamHistoryDto::getResultId).containsExactly(3L, 2L, 1L);
    }

    @Test
    @DisplayName("UTC_EXAM_036 someone else's result")
    void UTC_EXAM_036() {
        when(resultReader.findExamResultByIdAndUserId(301L, 10L)).thenReturn(Optional.empty());
        when(resultReader.existsById(301L)).thenReturn(true);
        assertThatThrownBy(() -> service.getHistoricalResult(301L, 10L)).isInstanceOfSatisfying(ResponseStatusException.class, e -> {
            assertThat(e.getStatusCode().value()).isEqualTo(403);
            assertThat(e.getReason()).isEqualTo("Bạn không có quyền truy cập kết quả bài thi này.");
        });
    }

    private ExamResultResponse stored() {
        ExamResultResponse res = ExamResultResponse.builder().resultId(301L).examId(8L).examType("JLPT_MOCK").jlptLevel("N3")
                .score(150).percentage(BigDecimal.valueOf(83.3)).passed(true).build();
        when(resultReader.findExamResultByIdAndUserId(301L, 10L)).thenReturn(Optional.of(res));
        when(questionReader.findQuestionsForEvaluation(8L)).thenReturn(qs);
        return res;
    }

    @Test
    @DisplayName("UTC_EXAM_037 own result")
    void UTC_EXAM_037() {
        stored();
        section("VOCAB_GRAMMAR", 4, 3);
        Map<Long, String> selected = new HashMap<>();
        answers.forEach((k, v) -> selected.put(Long.valueOf(k.substring(2)), v));
        when(resultReader.findSelectedOptionsByResultId(301L)).thenReturn(selected);
        ExamResultResponse r = service.getHistoricalResult(301L, 10L);
        assertThat(r.getResultId()).isEqualTo(301L);
        assertThat(r.getScore()).isEqualTo(150);
        assertThat(r.getPassed()).isTrue();
        assertThat(r.getQuestions()).hasSize(4);
        assertThat(r.getCorrectCount()).isEqualTo(3);
    }

    @Test
    @DisplayName("UTC_EXAM_038 all mock exams")
    void UTC_EXAM_038() {
        when(exams.findByExamTypeIgnoreCase("JLPT_MOCK")).thenReturn(List.of(
                new Exam(1L, "N1 Mock", "JLPT_MOCK", "N1", 165, 0, null, "PUBLISHED", null),
                new Exam(5L, "N5 Mock", "JLPT_MOCK", "N5", 90, 0, null, "PUBLISHED", null)));
        when(questionReader.countQuestionsByExamId(1L)).thenReturn(107L);
        when(questionReader.countQuestionsByExamId(5L)).thenReturn(67L);
        List<ExamCardDto> list = service.getLearnerExams("ALL");
        assertThat(list).extracting(ExamCardDto::getTotalQuestions).containsExactly(107, 67);
    }

    @Test
    @DisplayName("UTC_EXAM_039 not a milestone exam")
    void UTC_EXAM_039() {
        exam(8, "JLPT_MOCK", "N3");
        assertThatThrownBy(() -> service.getMilestoneExamForTaking(8L)).isInstanceOfSatisfying(ResponseStatusException.class, e -> {
            assertThat(e.getStatusCode().value()).isEqualTo(400);
            assertThat(e.getReason()).isEqualTo("Đề thi này không phải là bài kiểm tra cột mốc hoặc kỳ thi khóa học.");
        });
    }

    @Test
    @DisplayName("UTC_EXAM_040 milestone exam")
    void UTC_EXAM_040() {
        exam(10, "MILESTONE", "N4");
        section("VOCAB_GRAMMAR", 2, 0);
        section("READING", 1, 0);
        ExamTakeResponse r = service.getMilestoneExamForTaking(10L);
        assertThat(r.getExamId()).isEqualTo(10L);
        assertThat(r.getExamType()).isEqualTo("MILESTONE");
        assertThat(r.getVocabGrammarQuestions()).hasSize(2);
        assertThat(r.getReadingQuestions()).hasSize(1);
    }
}
