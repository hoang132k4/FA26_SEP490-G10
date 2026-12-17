package com.jeps.unittest;

import com.jeps.modules.exam.dto.AiParaphraseDtos.AiParaphraseBatchPreview;
import com.jeps.modules.exam.dto.AiParaphraseDtos.AiParaphrasePreview;
import com.jeps.modules.exam.dto.AiParaphraseDtos.AiParaphraseResult;
import com.jeps.modules.exam.dto.AiParaphraseDtos.BatchParaphraseItem;
import com.jeps.modules.exam.dto.AiParaphraseDtos.GeneratedVariant;
import com.jeps.modules.exam.entity.Exam;
import com.jeps.modules.exam.entity.ExamQuestion;
import com.jeps.modules.exam.entity.ExamQuestionId;
import com.jeps.modules.exam.repository.ExamQuestionRepository;
import com.jeps.modules.exam.repository.ExamRepository;
import com.jeps.modules.exam.service.AiQuestionGeneratorClient;
import com.jeps.modules.exam.service.JlptExamStructure;
import com.jeps.modules.exam.service.ManagerExamService;
import com.jeps.modules.question.entity.Question;
import com.jeps.modules.question.repository.QuestionRepository;
import com.jeps.modules.question.service.QuestionAudioDatabaseService;
import com.jeps.modules.question.service.QuestionImportService;
import com.jeps.unittest.support.Fx;
import jakarta.persistence.EntityManager;
import org.hibernate.Session;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.ArrayList;
import java.util.Arrays;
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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Report 5.1 – sheet ManagerExamService: AI paraphrase of exam questions (single and batch, confirm into the exam or a
 * cloned exam). Each test carries its report row in the "// @" lines above it.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ManagerExamServiceAiTest {

    private static final String LANG = JlptExamStructure.LANGUAGE;
    private static final String NOT_DRAFT = "Chỉ tự động chọn câu cho đề thi ở trạng thái DRAFT.";

    @Mock ExamRepository exams;
    @Mock ExamQuestionRepository links;
    @Mock QuestionRepository questions;
    @Mock EntityManager em;
    @Mock QuestionImportService importer;
    @Mock QuestionAudioDatabaseService audio;
    @Mock AiQuestionGeneratorClient ai;
    @Mock Session session;
    ManagerExamService service;
    final Map<Long, Exam> examById = new HashMap<>();
    final Map<String, Long> linked = new HashMap<>();
    final List<List<ExamQuestion>> saved = new ArrayList<>();
    final List<Question> savedQuestions = new ArrayList<>();

    @BeforeEach
    void setUp() {
        service = new ManagerExamService(exams, links, questions, em, importer, audio, ai);
        examById.put(7L, exam(7, "DRAFT"));
        examById.put(9L, exam(9, "PUBLISHED"));
        when(exams.findById(anyLong())).thenAnswer(i -> Optional.ofNullable(examById.get(i.<Long>getArgument(0))));
        when(links.countByExamIdAndSection(anyLong(), anyString())).thenAnswer(i -> linked.getOrDefault(i.<String>getArgument(1), 0L));
        when(links.maxOrderIndex(anyLong(), anyString())).thenReturn(10);
        when(links.saveAll(anyList())).thenAnswer(i -> {
            saved.add(new ArrayList<>(i.<List<ExamQuestion>>getArgument(0)));
            return i.getArgument(0);
        });
        when(questions.save(any(Question.class))).thenAnswer(i -> {
            Question q = i.getArgument(0);
            q.setId(500L + savedQuestions.size());
            savedQuestions.add(q);
            return q;
        });
        when(em.unwrap(Session.class)).thenReturn(session);
    }

    // ---------- fixtures ----------

    private static Exam exam(long id, String status) {
        JlptExamStructure s = JlptExamStructure.of("N5");
        Exam e = new Exam(id, "Đề N5", "JLPT_MOCK", "N5", s.durationMinutes(), s.totalQuestions(), s.passingScore(), status, "Mô tả");
        e.setLanguageQuestions(38);
        e.setReadingQuestions(5);
        e.setListeningQuestions(24);
        return e;
    }

    private static GeneratedVariant variant(String content, Double similarity, String... options) {
        return new GeneratedVariant(content, List.of(options), options.length > 1 ? options[1] : null, null, similarity, null);
    }

    private static AiParaphrasePreview preview(String section, GeneratedVariant... variants) {
        return new AiParaphrasePreview(7L, 101L, "Câu gốc", "N5", "GRAMMAR", section, List.of(variants), List.of());
    }

    private static ExamQuestion link(long examId, Question q, String section, int order) {
        return ExamQuestion.builder().id(new ExamQuestionId(examId, q.getId())).question(q).section(section).orderIndex(order).points(1).build();
    }

    private static void fails(Runnable call, String message) {
        assertThatThrownBy(call::run).isInstanceOf(IllegalArgumentException.class).hasMessage(message);
    }

    private static BatchParaphraseItem item(long qid, GeneratedVariant best) {
        return new BatchParaphraseItem(qid, "Câu " + qid, LANG, "N5", "GRAMMAR", best, best == null ? "lỗi" : null);
    }

    // ---------- confirmAiParaphrase ----------

    // @G confirmAiParaphrase(long examId, AiParaphrasePreview preview, List<Integer> selectedIndices, boolean replaceSource)
    // @T Normal
    // @P DRAFT exam #7 (N5, 38 language questions) has 10 language questions linked, max order 10; preview of source #101 has variants v0 (4 options, answer "b"), v1 (2 options) and v2 (1 option)
    // @I selectedIndices=[0, 2, 7, null, 1], replaceSource=false
    // @E Return: 2 (v0 and v1 saved; v2 has too few options, 7 and null are skipped); new questions are ACTIVE MULTI_CHOICE N5 GRAMMAR, v0 answer key "B", explanation "Sinh từ câu #101 (Độ tương đồng AI=0.9)"; links in LANGUAGE with order 11, 12
    @Test
    @DisplayName("UTC_MES_049 confirm selected paraphrase variants")
    void UTC_MES_049() {
        linked.put(LANG, 10L);
        AiParaphrasePreview p = preview(LANG, variant("Biến thể 0", 0.9, "a", "b", "c", "d"), variant("Biến thể 1", 0.8, "x", "y"),
                variant("Biến thể 2", 0.7, "z"));
        int count = service.confirmAiParaphrase(7, p, Arrays.asList(0, 2, 7, null, 1), false);
        assertThat(count).isEqualTo(2);
        Question q0 = savedQuestions.get(0);
        assertThat(q0.getContent()).isEqualTo("Biến thể 0");
        assertThat(q0.getQuestionType()).isEqualTo("MULTI_CHOICE");
        assertThat(q0.getStatus()).isEqualTo("ACTIVE");
        assertThat(q0.getJlptLevel()).isEqualTo("N5");
        assertThat(q0.getSkillType()).isEqualTo("GRAMMAR");
        assertThat(q0.getAnswerKey()).contains("B");
        assertThat(q0.getExplanation()).isEqualTo("Sinh từ câu #101 (Độ tương đồng AI=0.9)");
        assertThat(saved).hasSize(1);
        assertThat(saved.get(0)).extracting(ExamQuestion::getOrderIndex).containsExactly(11, 12);
        assertThat(saved.get(0)).extracting(ExamQuestion::getSection).containsOnly(LANG);
    }

    // @G confirmAiParaphrase(long examId, AiParaphrasePreview preview, List<Integer> selectedIndices, boolean replaceSource)
    // @T Normal
    // @P DRAFT exam #7 has 38 language questions (full); source #101 is linked at order 4
    // @I preview with one variant (explanation "Giải thích"), selectedIndices=[0], replaceSource=true
    // @E Return: 1; old link #101 is deleted and flushed; the new question takes order 4 in the same section; explanation "Giải thích" kept
    @Test
    @DisplayName("UTC_MES_050 paraphrase replaces source question")
    void UTC_MES_050() {
        linked.put(LANG, 38L);
        ExamQuestionId old = new ExamQuestionId(7L, 101L);
        when(links.existsById(old)).thenReturn(true);
        when(links.findById(old)).thenReturn(Optional.of(ExamQuestion.builder().id(old).orderIndex(4).build()));
        GeneratedVariant v = new GeneratedVariant("Biến thể", List.of("a", "b"), "a", " Giải thích ", 0.9, null);
        assertThat(service.confirmAiParaphrase(7, preview(LANG, v), List.of(0), true)).isEqualTo(1);
        verify(links).deleteById(old);
        verify(em).flush();
        assertThat(saved.get(0).get(0).getOrderIndex()).isEqualTo(4);
        assertThat(savedQuestions.get(0).getExplanation()).isEqualTo("Giải thích");
        assertThat(savedQuestions.get(0).getAnswerKey()).contains("A");
    }

    // @G confirmAiParaphrase(long examId, AiParaphrasePreview preview, List<Integer> selectedIndices, boolean replaceSource)
    // @T Boundary
    // @P DRAFT exam #7 already has 38/38 language questions
    // @I preview with targetSection=null (defaults to LANGUAGE) and one variant, selectedIndices=[0], replaceSource=false
    // @E Exception: IllegalArgumentException("Số câu được chọn vượt quá giới hạn phần Kiến thức ngôn ngữ (Từ vựng · Ngữ pháp) (38/38)."); nothing saved
    @Test
    @DisplayName("UTC_MES_051 paraphrase over section quota")
    void UTC_MES_051() {
        linked.put(LANG, 38L);
        fails(() -> service.confirmAiParaphrase(7, preview(null, variant("Biến thể", 0.9, "a", "b")), List.of(0), false),
                "Số câu được chọn vượt quá giới hạn phần " + JlptExamStructure.SECTION_LABELS.get(LANG) + " (38/38).");
        verify(questions, never()).save(any());
    }

    // @G confirmAiParaphrase(long examId, AiParaphrasePreview preview, List<Integer> selectedIndices, boolean replaceSource)
    // @T Abnormal
    // @P Exam #9 is PUBLISHED
    // @I examId=9, preview with one variant, selectedIndices=[0]
    // @E Exception: IllegalArgumentException("Chỉ tự động chọn câu cho đề thi ở trạng thái DRAFT.")
    @Test
    @DisplayName("UTC_MES_052 paraphrase into published exam")
    void UTC_MES_052() {
        fails(() -> service.confirmAiParaphrase(9, preview(LANG, variant("Biến thể", 0.9, "a", "b")), List.of(0)), NOT_DRAFT);
    }

    // @G confirmAiParaphrase(long examId, AiParaphrasePreview preview, List<Integer> selectedIndices, boolean replaceSource)
    // @T Boundary
    // @P DRAFT exam #7 has 0 language questions
    // @I preview whose only variant has blank content, selectedIndices=[0]
    // @E Return: 0; no question and no link is saved
    @Test
    @DisplayName("UTC_MES_053 blank paraphrase variant skipped")
    void UTC_MES_053() {
        assertThat(service.confirmAiParaphrase(7, preview(LANG, variant(" ", 0.9, "a", "b")), List.of(0))).isZero();
        assertThat(saved).isEmpty();
        verify(questions, never()).save(any());
    }

    // ---------- previewBatchAiParaphrase ----------

    // @G previewBatchAiParaphrase(long examId, List<Long> sourceQuestionIds, String newExamTitle, boolean cloneToNewExam)
    // @T Abnormal
    // @P The service is built without the AI client
    // @I examId=7, sourceQuestionIds=[101]
    // @E Exception: IllegalArgumentException("AI Question Generator chưa được cấu hình.")
    @Test
    @DisplayName("UTC_MES_057 batch paraphrase without AI")
    void UTC_MES_057() {
        ManagerExamService noAi = new ManagerExamService(exams, links, questions, em, importer, audio);
        fails(() -> noAi.previewBatchAiParaphrase(7, List.of(101L), null, false), "AI Question Generator chưa được cấu hình.");
    }

    // @G previewBatchAiParaphrase(long examId, List<Long> sourceQuestionIds, String newExamTitle, boolean cloneToNewExam)
    // @T Abnormal
    // @P Exam #7 links passage #102 and question #103 without options; #104 is not in the exam
    // @I sourceQuestionIds=[null, 102, 103, 104]
    // @E Exception: IllegalArgumentException("Không có câu trắc nghiệm (MULTI_CHOICE) hợp lệ được chọn."); AI is not called
    @Test
    @DisplayName("UTC_MES_058 batch paraphrase without valid source")
    void UTC_MES_058() {
        Question passage = Fx.mcq(102, "N5", "READING");
        passage.setQuestionType("PASSAGE");
        Question noOptions = Fx.mcq(103, "N5", "GRAMMAR");
        noOptions.setOptions("[]");
        when(links.findByExamIdWithQuestion(7L)).thenReturn(List.of(link(7, passage, "READING", 1), link(7, noOptions, LANG, 2)));
        fails(() -> service.previewBatchAiParaphrase(7, Arrays.asList(null, 102L, 103L, 104L), null, false),
                "Không có câu trắc nghiệm (MULTI_CHOICE) hợp lệ được chọn.");
        verify(ai, never()).paraphraseQuestionBatch(anyList(), anyInt(), anyBoolean(), anyInt());
    }

    // @G previewBatchAiParaphrase(long examId, List<Long> sourceQuestionIds, String newExamTitle, boolean cloneToNewExam)
    // @T Normal
    // @P DRAFT exam #7 "Đề N5" links questions #111-#114 (LANGUAGE); AI results: #111 unreachable "Quota", #112 no result, #113 two variants (similarity 0.75 and 0.93), #114 no accepted variant
    // @I sourceQuestionIds=[111, 112, 113, 114], newExamTitle=null, cloneToNewExam=false
    // @E Return: 4 items; errors "Quota", "Không kết nối được Gemini API.", none, "Không có biến thể nào đạt ngưỡng kiểm định ngữ nghĩa (0.72 – 0.98)."; #113 best variant = the 0.93 one; newExamTitle="Đề N5 (Phiên bản mới)"
    @Test
    @DisplayName("UTC_MES_059 batch paraphrase preview")
    void UTC_MES_059() {
        List<ExamQuestion> examLinks = new ArrayList<>();
        for (long id = 111; id <= 114; id++) examLinks.add(link(7, Fx.mcq(id, "N5", "GRAMMAR"), LANG, (int) id));
        when(links.findByExamIdWithQuestion(7L)).thenReturn(examLinks);
        GeneratedVariant low = variant("Thấp", 0.75, "a", "b");
        GeneratedVariant high = variant("Cao", 0.93, "a", "b");
        when(ai.paraphraseQuestionBatch(anyList(), anyInt(), anyBoolean(), anyInt())).thenReturn(Map.of(
                111L, new AiParaphraseResult(false, "Quota", List.of(), List.of()),
                113L, new AiParaphraseResult(true, null, List.of(low, high), List.of()),
                114L, new AiParaphraseResult(true, null, List.of(), List.of(low))));
        AiParaphraseBatchPreview p = service.previewBatchAiParaphrase(7, List.of(111L, 112L, 113L, 114L), null, false);
        assertThat(p.items()).extracting(BatchParaphraseItem::errorReason).containsExactly("Quota", "Không kết nối được Gemini API.", null,
                "Không có biến thể nào đạt ngưỡng kiểm định ngữ nghĩa (0.72 – 0.98).");
        assertThat(p.items().get(2).bestVariant()).isEqualTo(high);
        assertThat(p.items().get(0).section()).isEqualTo(LANG);
        assertThat(p.newExamTitle()).isEqualTo("Đề N5 (Phiên bản mới)");
        assertThat(p.cloneToNewExam()).isFalse();
    }

    // @G previewBatchAiParaphrase(long examId, List<Long> sourceQuestionIds, String newExamTitle, boolean cloneToNewExam)
    // @T Normal
    // @P PUBLISHED exam #9 links question #121; AI returns one accepted variant
    // @I sourceQuestionIds=[121], newExamTitle="  Đề N5 bản AI  ", cloneToNewExam=true
    // @E Return: preview allowed for a published exam when cloning; newExamTitle="Đề N5 bản AI"; 1 item with the variant
    @Test
    @DisplayName("UTC_MES_060 batch paraphrase to a new exam")
    void UTC_MES_060() {
        when(links.findByExamIdWithQuestion(9L)).thenReturn(List.of(link(9, Fx.mcq(121, "N5", "GRAMMAR"), LANG, 1)));
        GeneratedVariant v = variant("Biến thể", 0.8, "a", "b");
        when(ai.paraphraseQuestionBatch(anyList(), anyInt(), anyBoolean(), anyInt()))
                .thenReturn(Map.of(121L, new AiParaphraseResult(true, null, List.of(v), List.of())));
        AiParaphraseBatchPreview p = service.previewBatchAiParaphrase(9, List.of(121L), "  Đề N5 bản AI  ", true);
        assertThat(p.newExamTitle()).isEqualTo("Đề N5 bản AI");
        assertThat(p.items()).extracting(BatchParaphraseItem::bestVariant).containsExactly(v);
    }

    // ---------- confirmBatchAiParaphrase ----------

    // @G confirmBatchAiParaphrase(long examId, AiParaphraseBatchPreview preview, List<Long> approvedSourceIds)
    // @T Abnormal
    // @P Batch preview of exam #7 has item #111 without a best variant and item #112 with one
    // @I approvedSourceIds=[111, 999]
    // @E Exception: IllegalArgumentException("Không có biến thể hợp lệ nào được chọn.")
    @Test
    @DisplayName("UTC_MES_061 batch confirm without valid variant")
    void UTC_MES_061() {
        AiParaphraseBatchPreview p = new AiParaphraseBatchPreview(7L, "Đề N5", "Đề mới", false,
                List.of(item(111, null), item(112, variant("V", 0.9, "a", "b"))));
        fails(() -> service.confirmBatchAiParaphrase(7, p, List.of(111L, 999L)), "Không có biến thể hợp lệ nào được chọn.");
    }

    // @G confirmBatchAiParaphrase(long examId, AiParaphraseBatchPreview preview, List<Long> approvedSourceIds)
    // @T Normal
    // @P PUBLISHED exam #9 (38/5/24 questions) links #131 (LANGUAGE, order 1) and #132 (READING, order 2); the new exam is saved as #77
    // @I preview cloneToNewExam=true, newExamTitle="Đề N5 bản AI", item #131 with a valid variant; approvedSourceIds=[131]
    // @E Return: 77; new DRAFT exam "Đề N5 bản AI" copies type, level and section counts; its links are the new question (replacing #131, LANGUAGE, order 1) and #132 (READING, order 2)
    @Test
    @DisplayName("UTC_MES_062 batch confirm clones the exam")
    void UTC_MES_062() {
        Question q131 = Fx.mcq(131, "N5", "GRAMMAR");
        Question q132 = Fx.mcq(132, "N5", "READING");
        when(links.findByExamIdWithQuestion(9L)).thenReturn(List.of(link(9, q131, LANG, 1), link(9, q132, "READING", 2)));
        List<Exam> savedExams = new ArrayList<>();
        when(exams.save(any(Exam.class))).thenAnswer(i -> {
            Exam e = i.getArgument(0);
            e.setExamId(77L);
            savedExams.add(e);
            return e;
        });
        AiParaphraseBatchPreview p = new AiParaphraseBatchPreview(9L, "Đề N5", "Đề N5 bản AI", true,
                List.of(item(131, variant("Câu mới", 0.9, "a", "b"))));
        assertThat(service.confirmBatchAiParaphrase(9, p, List.of(131L))).isEqualTo(77L);
        Exam clone = savedExams.get(0);
        assertThat(clone.getExamTitle()).isEqualTo("Đề N5 bản AI");
        assertThat(clone.getStatus()).isEqualTo("DRAFT");
        assertThat(clone.getExamType()).isEqualTo("JLPT_MOCK");
        assertThat(clone.getLanguageQuestions()).isEqualTo(38);
        assertThat(clone.getListeningQuestions()).isEqualTo(24);
        List<ExamQuestion> newLinks = saved.get(0);
        assertThat(newLinks).extracting(l -> l.getId().getQuestionId()).containsExactly(500L, 132L);
        assertThat(newLinks).extracting(l -> l.getId().getExamId()).containsOnly(77L);
        assertThat(newLinks).extracting(ExamQuestion::getSection).containsExactly(LANG, "READING");
    }

    // @G confirmBatchAiParaphrase(long examId, AiParaphraseBatchPreview preview, List<Long> approvedSourceIds)
    // @T Normal
    // @P DRAFT exam #7 links #141 (order 3), #142 (order 4) and #143 (order 5)
    // @I preview cloneToNewExam=false: #141 valid variant, #142 variant with one option; approvedSourceIds=[141, 142]
    // @E Return: 7; link #141 is deleted and replaced by the new question at order 3; #142 stays (its variant cannot be saved); changes flushed
    @Test
    @DisplayName("UTC_MES_063 batch confirm replaces in the same exam")
    void UTC_MES_063() {
        Question q141 = Fx.mcq(141, "N5", "GRAMMAR");
        Question q142 = Fx.mcq(142, "N5", "GRAMMAR");
        Question q143 = Fx.mcq(143, "N5", "GRAMMAR");
        when(links.findByExamIdWithQuestion(7L)).thenReturn(List.of(link(7, q141, LANG, 3), link(7, q142, LANG, 4), link(7, q143, LANG, 5)));
        AiParaphraseBatchPreview p = new AiParaphraseBatchPreview(7L, "Đề N5", "Đề mới", false,
                List.of(item(141, variant("Câu mới", 0.9, "a", "b")), item(142, variant("Thiếu", 0.9, "a"))));
        assertThat(service.confirmBatchAiParaphrase(7, p, List.of(141L, 142L))).isEqualTo(7L);
        verify(links).deleteById(new ExamQuestionId(7L, 141L));
        verify(links, never()).deleteById(new ExamQuestionId(7L, 142L));
        verify(em).flush();
        assertThat(saved.get(0)).extracting(l -> l.getId().getQuestionId()).containsExactly(500L);
        assertThat(saved.get(0).get(0).getOrderIndex()).isEqualTo(3);
    }

    // @G confirmBatchAiParaphrase(long examId, AiParaphraseBatchPreview preview, List<Long> approvedSourceIds)
    // @T Abnormal
    // @P Exam #9 is PUBLISHED
    // @I preview cloneToNewExam=false with a valid item #151; approvedSourceIds=[151]
    // @E Exception: IllegalArgumentException("Chỉ tự động chọn câu cho đề thi ở trạng thái DRAFT.")
    @Test
    @DisplayName("UTC_MES_064 batch confirm into published exam")
    void UTC_MES_064() {
        AiParaphraseBatchPreview p = new AiParaphraseBatchPreview(9L, "Đề N5", "Đề mới", false,
                List.of(item(151, variant("V", 0.9, "a", "b"))));
        fails(() -> service.confirmBatchAiParaphrase(9, p, List.of(151L)), NOT_DRAFT);
    }
}
