package com.jeps.unittest;

import com.jeps.modules.exam.dto.AiParaphraseDtos.AiParaphraseBatchPreview;
import com.jeps.modules.exam.dto.AiParaphraseDtos.AiParaphrasePreview;
import com.jeps.modules.exam.dto.AiParaphraseDtos.AiParaphraseResult;
import com.jeps.modules.exam.dto.AiParaphraseDtos.GeneratedVariant;
import com.jeps.modules.exam.dto.ExamQuestionForm;
import com.jeps.modules.exam.dto.ExamQuestionRow;
import com.jeps.modules.exam.dto.GeneratePreview;
import com.jeps.modules.exam.dto.ManagerExamForm;
import com.jeps.modules.exam.dto.SectionProgress;
import com.jeps.modules.exam.entity.Exam;
import com.jeps.modules.exam.entity.ExamQuestion;
import com.jeps.modules.exam.entity.ExamQuestionId;
import com.jeps.modules.exam.repository.ExamQuestionRepository;
import com.jeps.modules.exam.repository.ExamRepository;
import com.jeps.modules.exam.service.AiQuestionGeneratorClient;
import com.jeps.modules.exam.service.JlptExamStructure;
import com.jeps.modules.exam.service.ManagerExamService;
import com.jeps.modules.question.dto.QuestionImportException;
import com.jeps.modules.question.entity.Question;
import com.jeps.modules.question.repository.QuestionRepository;
import com.jeps.modules.question.service.QuestionAudioDatabaseService;
import com.jeps.modules.question.service.QuestionImportService;
import com.jeps.modules.question.service.QuestionImportService.ImportedRow;
import com.jeps.modules.question.service.QuestionPicker;
import com.jeps.unittest.support.Fx;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.hibernate.Session;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.PageRequest;
import org.springframework.mock.web.MockMultipartFile;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Report 5.1 – sheet ManagerExamService (includes JlptExamStructure and QuestionPicker). */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ManagerExamServiceTest {

    private static final String LANG = "Kiến thức ngôn ngữ (Từ vựng · Ngữ pháp)";
    private static final String STALE = "Kết quả xem trước đã cũ vì câu hỏi trong đề hoặc ngân hàng vừa thay đổi. "
            + "Hãy bấm Tự động chọn câu để chọn lại.";
    private static final String NOT_DRAFT = "Chỉ tự động chọn câu cho đề thi ở trạng thái DRAFT.";

    @Mock ExamRepository exams;
    @Mock ExamQuestionRepository links;
    @Mock QuestionRepository questions;
    @Mock EntityManager em;
    @Mock QuestionImportService importer;
    @Mock QuestionAudioDatabaseService audio;
    @Mock AiQuestionGeneratorClient ai;
    @Mock Session session;
    @Mock Query query;

    ManagerExamService service;
    final Map<Long, Exam> examById = new HashMap<>();
    final Map<String, Long> linked = new HashMap<>();
    final Map<String, Integer> maxOrder = new HashMap<>();
    final Map<Long, Question> bank = new LinkedHashMap<>();
    final List<Question> available = new ArrayList<>();
    final Set<Long> alreadyLinked = new HashSet<>();
    final List<ExamQuestionRepository.PublicationCheck> publicationChecks = new ArrayList<>();
    final List<List<ExamQuestion>> saveAllCalls = new ArrayList<>();

    @BeforeEach
    void setUp() {
        service = new ManagerExamService(exams, links, questions, em, importer, audio, ai);
        examById.put(7L, exam(7, "DRAFT", "N5", 38, 5, 24));
        when(exams.findById(anyLong())).thenAnswer(i -> Optional.ofNullable(examById.get(i.<Long>getArgument(0))));
        when(exams.save(any(Exam.class))).thenAnswer(i -> i.getArgument(0));
        when(exams.findAllById(any())).thenAnswer(i -> {
            List<Exam> found = new ArrayList<>();
            for (Long id : i.<Iterable<Long>>getArgument(0)) if (examById.containsKey(id)) found.add(examById.get(id));
            return found;
        });
        when(links.countPerSection(anyLong())).thenAnswer(i -> {
            List<Object[]> rows = new ArrayList<>();
            linked.forEach((section, count) -> rows.add(new Object[]{section, count}));
            return rows;
        });
        when(links.maxOrderIndex(anyLong(), anyString())).thenAnswer(i -> maxOrder.getOrDefault(i.<String>getArgument(1), 0));
        when(links.findLinkedQuestionIds(anyLong(), any())).thenAnswer(i ->
                i.<Collection<Long>>getArgument(1).stream().filter(alreadyLinked::contains).toList());
        when(links.countByExamId(anyLong())).thenAnswer(i -> linked.values().stream().mapToLong(Long::longValue).sum());
        when(links.countByExamIdAndSection(anyLong(), anyString())).thenAnswer(i -> linked.getOrDefault(i.<String>getArgument(1), 0L));
        when(links.findPublicationChecks(anyLong())).thenAnswer(i -> publicationChecks);
        when(links.saveAll(anyList())).thenAnswer(i -> {
            saveAllCalls.add(new ArrayList<>(i.<List<ExamQuestion>>getArgument(0)));
            return i.getArgument(0);
        });
        when(questions.findAllById(any())).thenAnswer(i -> {
            List<Question> found = new ArrayList<>();
            for (Long id : i.<Iterable<Long>>getArgument(0)) if (bank.containsKey(id)) found.add(bank.get(id));
            return found;
        });
        when(questions.findAvailableForExam(anyLong(), anyString(), anyString())).thenAnswer(i -> new ArrayList<>(available));
        when(em.unwrap(Session.class)).thenReturn(session);
        when(em.createNativeQuery(anyString())).thenReturn(query);
    }

    // ---------- fixtures ----------

    private static Exam exam(long id, String status, String level, Integer lang, Integer read, Integer listen) {
        JlptExamStructure s = JlptExamStructure.of(level);
        Exam e = new Exam(id, "Đề", "JLPT_MOCK", level, s.durationMinutes(), s.totalQuestions(), s.passingScore(), status, null);
        e.setLanguageQuestions(lang);
        e.setReadingQuestions(read);
        e.setListeningQuestions(listen);
        return e;
    }

    private static ManagerExamForm form(String type, String level, String status, Integer lang, Integer read, Integer listen) {
        ManagerExamForm f = new ManagerExamForm();
        f.setExamTitle("Đề thi thử");
        f.setExamType(type);
        f.setJlptLevel(level);
        f.setStatus(status);
        f.setLanguageQuestions(lang);
        f.setReadingQuestions(read);
        f.setListeningQuestions(listen);
        return f;
    }

    private static ManagerExamForm defaults(String type, String level, String status) {
        JlptExamStructure s = JlptExamStructure.of(level);
        return form(type, level, status, s.languageQuestions(), s.readingQuestions(), s.listeningQuestions());
    }

    private Question q(long id, String skill) {
        Question q = Fx.mcq(id, "N5", skill);
        bank.put(id, q);
        return q;
    }

    private Question child(long id, long parent, String skill) {
        Question q = q(id, skill);
        q.setParentId(parent);
        return q;
    }

    private void availableRange(long from, long to, String skill) {
        LongStream.rangeClosed(from, to).forEach(id -> available.add(q(id, skill)));
    }

    private static ExamQuestionForm add(String section, Long... ids) {
        ExamQuestionForm f = new ExamQuestionForm();
        f.setQuestionIds(ids == null ? null : List.of(ids));
        f.setSection(section);
        return f;
    }

    private List<ExamQuestion> savedLinks() {
        return saveAllCalls.stream().flatMap(List::stream).toList();
    }

    private Exam savedExam() {
        org.mockito.ArgumentCaptor<Exam> c = org.mockito.ArgumentCaptor.forClass(Exam.class);
        verify(exams).save(c.capture());
        return c.getValue();
    }

    private static void fails(Runnable call, String message) {
        assertThatThrownBy(call::run).isInstanceOf(IllegalArgumentException.class).hasMessage(message);
    }

    // ---------- search / findById / newForm ----------

    @Test
    @DisplayName("UTC_MES_001 search normalises filters")
    void UTC_MES_001() {
        service.search(" đề N5 ", null, " N5 ", null, -1);
        verify(exams).searchForManager("đề N5", "", "N5", "", PageRequest.of(0, 20));
    }

    @Test @DisplayName("UTC_MES_002 findById missing") void UTC_MES_002() { fails(() -> service.findById(999), "Không tìm thấy đề thi."); }

    @Test
    @DisplayName("UTC_MES_003 newForm")
    void UTC_MES_003() {
        ManagerExamForm f = service.newForm();
        assertThat(f.getJlptLevel()).isEqualTo("N5");
        assertThat(f.getStatus()).isEqualTo("DRAFT");
        assertThat(List.of(f.getLanguageQuestions(), f.getReadingQuestions(), f.getListeningQuestions())).containsExactly(38, 5, 24);
    }

    // ---------- create ----------

    private void createLevel(String level, int duration, int passing) {
        service.create(defaults("JLPT_MOCK", level, "DRAFT"));
        Exam e = savedExam();
        assertThat(e.getDurationMinutes()).isEqualTo(duration);
        assertThat(e.getPassingScore()).isEqualTo(passing);
    }

    @Test @DisplayName("UTC_MES_004 N5") void UTC_MES_004() { createLevel("N5", 90, 80); }

    private void createFails(ManagerExamForm f, String message) {
        fails(() -> service.create(f), message);
        verify(exams, never()).save(any());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void bothPublishPathsRejectUnresolvedListeningAudioInOneQuery(boolean bulk) {
        link(38, 5, 24);
        var check = org.mockito.Mockito.mock(ExamQuestionRepository.PublicationCheck.class);
        when(check.getId()).thenReturn(77L);
        when(check.getStatus()).thenReturn("ACTIVE");
        when(check.getAudioUrl()).thenReturn("listening-01.mp3");
        publicationChecks.add(check);
        assertThatThrownBy(() -> {
            if (bulk) service.bulkUpdateStatus(List.of(7L), "PUBLISHED", false);
            else service.update(7L, form("JLPT_MOCK", "N5", "PUBLISHED", 38, 5, 24));
        }).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("audio").hasMessageContaining("77");
        assertThat(examById.get(7L).getStatus()).isEqualTo("DRAFT");
        verify(links).findPublicationChecks(7L);
        verify(links).countPerSection(7L);
        verify(exams, never()).save(any());
        verify(exams, never()).saveAll(any());
    }

    @Test
    @DisplayName("UTC_MES_005 negative reading")
    void UTC_MES_005() {
        createFails(form("JLPT_MOCK", "N5", "DRAFT", 38, -1, 24), "Số câu phần Đọc hiểu không hợp lệ.");
    }

    // ---------- update ----------

    @Test
    @DisplayName("UTC_MES_006 update level and counts")
    void UTC_MES_006() {
        ManagerExamForm f = defaults("JLPT_MOCK", "N1", "DRAFT");
        f.setDescription(" Mô tả ");
        Exam e = service.update(7, f);
        assertThat(e.getJlptLevel()).isEqualTo("N1");
        assertThat(e.getDurationMinutes()).isEqualTo(165);
        assertThat(e.getPassingScore()).isEqualTo(100);
        assertThat(e.getTotalQuestions()).isEqualTo(107);
        assertThat(e.getTotalPoints()).isEqualTo(180);
        assertThat(e.getLanguageQuestions()).isEqualTo(45);
        assertThat(e.getDescription()).isEqualTo("Mô tả");
    }

    private void link(long lang, long read, long listen) {
        linked.put("LANGUAGE", lang);
        linked.put("READING", read);
        linked.put("LISTENING", listen);
    }

    @Test
    @DisplayName("UTC_MES_007 publish missing reading")
    void UTC_MES_007() {
        link(38, 0, 24);
        fails(() -> service.update(7, defaults("JLPT_MOCK", "N5", "PUBLISHED")), "Không thể chuyển sang PUBLISHED: số câu đã gán "
                + "chưa khớp cấu trúc đề (Đọc hiểu 0/5). Hãy gắn đủ câu hoặc chỉnh lại số câu từng phần.");
        verify(exams, never()).save(any());
    }

    // ---------- toForm / sectionProgress ----------

    @Test
    @DisplayName("UTC_MES_008 toForm")
    void UTC_MES_008() {
        Exam e = exam(7, "DRAFT", "N3", 20, 10, 10);
        e.setDescription("desc");
        ManagerExamForm f = service.toForm(e);
        assertThat(f.getExamId()).isEqualTo(7L);
        assertThat(f.getExamTitle()).isEqualTo("Đề");
        assertThat(f.getExamType()).isEqualTo("JLPT_MOCK");
        assertThat(f.getJlptLevel()).isEqualTo("N3");
        assertThat(List.of(f.getLanguageQuestions(), f.getReadingQuestions(), f.getListeningQuestions())).containsExactly(20, 10, 10);
        assertThat(f.getStatus()).isEqualTo("DRAFT");
        assertThat(f.getDescription()).isEqualTo("desc");
    }

    @Test
    @DisplayName("UTC_MES_009 section progress")
    void UTC_MES_009() {
        examById.put(7L, exam(7, "DRAFT", "N5", 3, 2, 1));
        link(3, 1, 0);
        List<SectionProgress> p = service.sectionProgress(7);
        assertThat(p).extracting(SectionProgress::section).containsExactly("LANGUAGE", "READING", "LISTENING");
        assertThat(p).extracting(SectionProgress::linked).containsExactly(3L, 1L, 0L);
        assertThat(p).extracting(SectionProgress::required).containsExactly(3, 2, 1);
        verify(links, times(1)).countPerSection(7L);
        verify(links, never()).countByExamIdAndSection(anyLong(), anyString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"PUBLISHED", "ACTIVE"})
    void publishedContentIsLockedBeforeReadingQuestionsOrUploads(String status) {
        examById.get(7L).setStatus(status);
        String message = "Đề thi đang PUBLISHED nên không thể thay đổi câu hỏi. Hãy chuyển đề về DRAFT trước.";
        var upload = org.mockito.Mockito.mock(org.springframework.web.multipart.MultipartFile.class);
        fails(() -> service.addQuestionsToExam(7, add("LANGUAGE", 10L)), message);
        fails(() -> service.reorderSection(7, "LANGUAGE", List.of(10L)), message);
        fails(() -> service.importQuestions(7, upload), message);
        fails(() -> service.importQuestions(7, upload, List.of(upload)), message);
        org.mockito.Mockito.verifyNoInteractions(links, questions, importer, audio, upload, em, query);
        verify(exams, never()).save(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"SCHEDULED", "ARCHIVED"})
    void otherExistingStatusesStillAllowContentChanges(String status) {
        examById.put(7L, exam(7, status, "N5", 1, 0, 0));
        var question = q(10, "VOCABULARY");
        service.addQuestionsToExam(7, add("LANGUAGE", 10L));
        section(10, 1);
        service.reorderSection(7, "LANGUAGE", List.of(10L));
        rows(row(2, question, "LANGUAGE"));
        assertThat(service.importQuestions(7, file)).isOne();
        assertThat(savedLinks()).hasSize(2);
        verify(query, times(2)).executeUpdate();
    }

    @Test
    void bulkPublishSkipsIncompleteLegacyExam() {
        examById.put(1L, exam(1, "ACTIVE", "N5", 38, 5, 24));
        examById.put(2L, exam(2, "DRAFT", "N5", 2, 1, 1));
        link(2, 1, 1);
        assertThat(service.bulkUpdateStatus(List.of(1L, 2L), "PUBLISHED", false)).isOne();
        assertThat(examById.get(1L).getStatus()).isEqualTo("ACTIVE");
        assertThat(examById.get(2L).getStatus()).isEqualTo("PUBLISHED");
        verify(links, never()).countPerSection(1L);
        verify(links, never()).findPublicationChecks(1L);
        verify(links).countPerSection(2L);
        verify(links).findPublicationChecks(2L);
        verify(exams).saveAll(List.of(examById.get(2L)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"ACTIVE", "SCHEDULED"})
    void rejectsHiddenStatusesOnEveryWrite(String status) {
        var form = defaults("JLPT_MOCK", "N5", status);
        fails(() -> service.create(form), "Trạng thái đề thi không hợp lệ.");
        fails(() -> service.update(7, form), "Trạng thái đề thi không hợp lệ.");
        fails(() -> service.bulkUpdateStatus(List.of(7L), status, false), "Trạng thái không hợp lệ.");
        verify(exams, never()).save(any());
        verify(exams, never()).saveAll(any());
    }

    @ParameterizedTest
    @CsvSource({"DRAFT,DRAFT", "PUBLISHED,PUBLISHED", "ACTIVE,PUBLISHED", "ARCHIVED,ARCHIVED",
            "SCHEDULED,SCHEDULED", ",''"})
    void examStatusLabels(String status, String label) {
        var option = new com.jeps.modules.manager.courses.repository.CourseExamRepository.CourseExam(
                7L, "MIDTERM", "Đề", status, 10);
        var chapter = new com.jeps.modules.manager.lessons.service.LessonService.ExamChapterView(
                "Chương", 1L, 7L, false, "Đề", status, 10, option.isPublished());
        assertThat(service.options().statusLabel(status)).isEqualTo(label);
        assertThat(option.statusLabel()).isEqualTo(label);
        assertThat(chapter.statusLabel()).isEqualTo(label);
    }

    // ---------- addQuestionsToExam ----------

    @Test
    @DisplayName("UTC_MES_010 add to reading")
    void UTC_MES_010() {
        q(10, "READING");
        q(11, "READING");
        linked.put("READING", 3L);
        maxOrder.put("READING", 3);
        service.addQuestionsToExam(7, add("READING", 10L, 11L));
        List<ExamQuestion> saved = savedLinks();
        assertThat(saved).extracting(l -> l.getId().getQuestionId()).containsExactly(10L, 11L);
        assertThat(saved).extracting(ExamQuestion::getOrderIndex).containsExactly(4, 5);
        assertThat(saved).extracting(ExamQuestion::getSection).containsOnly("READING");
        assertThat(saved).extracting(ExamQuestion::getPoints).containsOnly(1);
    }

    @Test @DisplayName("UTC_MES_011 null ids") void UTC_MES_011() { fails(() -> service.addQuestionsToExam(7, add("LANGUAGE", (Long[]) null)), "Vui lòng chọn ít nhất một câu hỏi."); }

    // ---------- remove ----------

    @Test
    @DisplayName("UTC_MES_012 remove")
    void UTC_MES_012() {
        when(links.existsById(new ExamQuestionId(7L, 10L))).thenReturn(true);
        service.removeQuestionFromExam(7, 10);
        verify(links).deleteById(new ExamQuestionId(7L, 10L));
    }

    @Test
    @DisplayName("UTC_MES_013 remove not linked")
    void UTC_MES_013() {
        fails(() -> service.removeQuestionFromExam(7, 10), "Câu hỏi này không nằm trong đề thi.");
        verify(links, never()).deleteById(any());
    }

    // ---------- reorder ----------

    private void section(long... idsAndOrders) {
        List<ExamQuestion> rows = new ArrayList<>();
        for (int i = 0; i < idsAndOrders.length; i += 2) {
            rows.add(ExamQuestion.builder().id(new ExamQuestionId(7L, idsAndOrders[i])).section("LANGUAGE")
                    .orderIndex((int) idsAndOrders[i + 1]).build());
        }
        when(links.findByExamIdAndSectionOrdered(7L, "LANGUAGE")).thenReturn(rows);
    }

    @Test
    @DisplayName("UTC_MES_014 reorder in two passes")
    void UTC_MES_014() {
        section(10, 1, 20, 2, 30, 5);
        service.reorderSection(7, "LANGUAGE", List.of(30L, 10L, 20L));
        String sql = "UPDATE exam_questions SET order_index = CASE question_id WHEN ? THEN CAST(? AS INTEGER) "
                + "WHEN ? THEN CAST(? AS INTEGER) WHEN ? THEN CAST(? AS INTEGER) END WHERE exam_id = ? AND section = ?";
        verify(em, times(2)).createNativeQuery(sql);
        verify(query).setParameter(2, 6);
        verify(query).setParameter(4, 7);
        verify(query).setParameter(6, 8);
        verify(query).setParameter(2, 1);
        verify(query).setParameter(4, 2);
        verify(query).setParameter(6, 3);
        verify(query, times(2)).setParameter(1, 30L);
        verify(query, times(2)).executeUpdate();
    }

    private static final String REORDER_STALE = "Danh sách câu hỏi của phần này đã thay đổi. Hãy tải lại trang rồi kéo thả lại.";

    private void reorderFails(List<Long> ids) {
        section(10, 1, 20, 2);
        fails(() -> service.reorderSection(7, "LANGUAGE", ids), REORDER_STALE);
        verify(em, never()).createNativeQuery(anyString());
    }

    @Test @DisplayName("UTC_MES_015 missing question") void UTC_MES_015() { reorderFails(List.of(10L)); }

    @Test
    void draftZipImportReadsWorkbookAndAudio() throws Exception {
        examById.put(7L, exam(7, "DRAFT", "N5", 0, 0, 1));
        var bytes = new java.io.ByteArrayOutputStream();
        try (var zip = new java.util.zip.ZipOutputStream(bytes)) {
            for (String name : List.of("questions.xlsx", "audio/sample.mp3")) {
                zip.putNextEntry(new java.util.zip.ZipEntry(name));
                zip.write(1);
                zip.closeEntry();
            }
        }
        var archive = new MockMultipartFile("file", "exam.zip", "application/zip", bytes.toByteArray());
        when(audio.store(any())).thenReturn("/audio/sample.mp3");
        when(importer.importExamFile(any(), eq("N5"), any())).thenAnswer(call -> {
            var workbook = call.<org.springframework.web.multipart.MultipartFile>getArgument(0);
            assertThat(workbook.getOriginalFilename()).isEqualTo("questions.xlsx");
            var resolve = call.<java.util.function.UnaryOperator<String>>getArgument(2);
            assertThat(resolve.apply("sample.mp3")).isEqualTo("/audio/sample.mp3");
            return List.of(row(2, q(10, "LISTENING"), "LISTENING"));
        });
        assertThat(service.importQuestions(7, archive)).isOne();
        verify(audio).store(any());
        assertThat(savedLinks()).hasSize(1);
    }

    // ---------- importQuestions ----------

    private final MockMultipartFile file = new MockMultipartFile("file", "de-thi.xlsx", "application/octet-stream", new byte[]{1});

    private ImportedRow row(int number, Question q, String section) {
        Map<String, String> values = new HashMap<>();
        if (section != null) values.put("section", section);
        return new ImportedRow(number, q, values);
    }

    private void rows(ImportedRow... rows) {
        when(importer.importExamFile(eq(file), eq("N5"), any())).thenReturn(List.of(rows));
    }

    private Question passage(long id) {
        Question p = q(id, "READING");
        p.setQuestionType("PASSAGE");
        return p;
    }

    @Test
    @DisplayName("UTC_MES_016 import mixed rows")
    void UTC_MES_016() {
        examById.put(7L, exam(7, "DRAFT", "N5", 0, 1, 1));
        rows(row(2, passage(300), ""), row(3, child(301, 300, "READING"), " "), row(4, q(302, "VOCABULARY"), " listening "));
        assertThat(service.importQuestions(7, file)).isEqualTo(2);
        Map<Long, String> sections = new HashMap<>();
        savedLinks().forEach(l -> sections.put(l.getId().getQuestionId(), l.getSection()));
        assertThat(sections).containsOnly(Map.entry(301L, "READING"), Map.entry(302L, "LISTENING"));
    }

    private void importSkill(String skill, String expectedSection) {
        int lang = "LANGUAGE".equals(expectedSection) ? 1 : 0;
        int listen = "LISTENING".equals(expectedSection) ? 1 : 0;
        examById.put(7L, exam(7, "DRAFT", "N5", lang, 0, listen));
        rows(row(2, q(400, skill), " "));
        service.importQuestions(7, file);
        assertThat(savedLinks().get(0).getSection()).isEqualTo(expectedSection);
    }

    @Test
    @DisplayName("UTC_MES_017 import invalid section")
    void UTC_MES_017() {
        rows(row(9, q(403, "VOCABULARY"), "writing"));
        assertThatThrownBy(() -> service.importQuestions(7, file)).isInstanceOf(QuestionImportException.class)
                .satisfies(e -> assertThat(((QuestionImportException) e).getErrors())
                        .containsExactly("Dòng 9: section 'WRITING' không hợp lệ (LANGUAGE, READING, LISTENING)."));
    }

    @Test
    @DisplayName("UTC_MES_018 template")
    void UTC_MES_018() {
        byte[] bytes = {9};
        when(importer.buildTemplate(true)).thenReturn(bytes);
        assertThat(service.importTemplate()).isSameAs(bytes);
    }

    // ---------- getExamQuestions ----------

    @Test
    @DisplayName("UTC_MES_019 exam question rows")
    void UTC_MES_019() {
        Question q = q(10, "VOCABULARY");
        q.setContent("あ".repeat(120));
        when(links.findByExamIdWithQuestion(7L)).thenReturn(List.of(ExamQuestion.builder()
                .id(new ExamQuestionId(7L, 10L)).question(q).section("LANGUAGE").orderIndex(1).build()));
        List<ExamQuestionRow> rows = service.getExamQuestions(7);
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).content()).hasSize(120);
        assertThat(rows.get(0).section()).isEqualTo("LANGUAGE");
    }

    // ---------- previewQuestions ----------

    private void fullN5Bank() {
        availableRange(1, 30, "VOCABULARY");
        availableRange(101, 130, "GRAMMAR");
        availableRange(201, 205, "READING");
        availableRange(301, 324, "LISTENING");
    }

    private static List<Long> ids(GeneratePreview p, String section) {
        return p.sections().get(section).stream().map(GeneratePreview.PreviewQuestion::questionId).toList();
    }

    @Test
    @DisplayName("UTC_MES_020 full preview")
    void UTC_MES_020() {
        fullN5Bank();
        GeneratePreview p = service.previewQuestions(7);
        assertThat(p.totalAdded()).isEqualTo(67);
        List<Long> lang = ids(p, "LANGUAGE");
        assertThat(lang).hasSize(38);
        assertThat(lang.subList(0, 19)).allMatch(id -> id <= 30);
        assertThat(lang.subList(19, 38)).allMatch(id -> id >= 101 && id <= 130);
        verify(links, never()).saveAll(anyList());
    }

    @Test
    @DisplayName("UTC_MES_021 preview published")
    void UTC_MES_021() {
        examById.get(7L).setStatus("PUBLISHED");
        fails(() -> service.previewQuestions(7), NOT_DRAFT);
        verify(questions, never()).findAvailableForExam(anyLong(), anyString(), anyString());
    }

    // ---------- confirmGenerate ----------

    private GeneratePreview preview(List<Long> lang, List<Long> read, List<Long> listen) {
        Map<String, List<GeneratePreview.PreviewQuestion>> sections = new LinkedHashMap<>();
        sections.put("LANGUAGE", lang.stream().map(id -> new GeneratePreview.PreviewQuestion(id, "", "MULTI_CHOICE", "N5", "")).toList());
        sections.put("READING", read.stream().map(id -> new GeneratePreview.PreviewQuestion(id, "", "MULTI_CHOICE", "N5", "")).toList());
        sections.put("LISTENING", listen.stream().map(id -> new GeneratePreview.PreviewQuestion(id, "", "MULTI_CHOICE", "N5", "")).toList());
        return new GeneratePreview(7L, "N5", sections);
    }

    /** First n language ids of fullN5Bank: vocabulary 1..30, then grammar 101... */
    private static List<Long> lang(int n) {
        List<Long> ids = new ArrayList<>(range(1, Math.min(n, 30)));
        if (n > 30) ids.addAll(range(101, 100 + n - 30));
        return ids;
    }

    private static List<Long> range(long from, long to) {
        return LongStream.rangeClosed(from, to).boxed().toList();
    }

    @Test
    @DisplayName("UTC_MES_022 confirm full preview")
    void UTC_MES_022() {
        fullN5Bank();
        int count = service.confirmGenerate(7, preview(lang(38), range(201, 205), range(301, 324)));
        assertThat(count).isEqualTo(67);
        assertThat(saveAllCalls).hasSize(3);
        assertThat(saveAllCalls.get(0)).hasSize(38);
        assertThat(saveAllCalls.get(0).get(0).getOrderIndex()).isEqualTo(1);
    }

    @Test
    @DisplayName("UTC_MES_023 confirm published")
    void UTC_MES_023() {
        examById.get(7L).setStatus("PUBLISHED");
        fails(() -> service.confirmGenerate(7, preview(lang(38), range(201, 205), range(301, 324))), NOT_DRAFT);
        assertThat(saveAllCalls).isEmpty();
    }

    // ---------- regenerateSection ----------

    @Test @DisplayName("UTC_MES_024 invalid section") void UTC_MES_024() { fails(() -> service.regenerateSection(7, "WRITING", preview(List.of(), List.of(), List.of())), "Section không hợp lệ."); }

    @Test
    @DisplayName("UTC_MES_025 regenerate listening")
    void UTC_MES_025() {
        availableRange(301, 324, "LISTENING");
        GeneratePreview current = preview(range(901, 938), range(951, 955), range(961, 984));
        GeneratePreview p = service.regenerateSection(7, "LISTENING", current);
        assertThat(ids(p, "LANGUAGE")).isEqualTo(range(901, 938));
        assertThat(ids(p, "READING")).isEqualTo(range(951, 955));
        assertThat(ids(p, "LISTENING")).containsExactlyInAnyOrderElementsOf(range(301, 324));
    }

    // ---------- misc queries ----------

    @Test
    @DisplayName("UTC_MES_026 available questions")
    void UTC_MES_026() {
        service.findAvailableQuestions(7, " N5 ", null, -1);
        verify(questions).findAvailableForExam(7L, "N5", "", PageRequest.of(0, 20));
    }

    @Test
    @DisplayName("UTC_MES_027 counts by type")
    void UTC_MES_027() {
        when(exams.countPerType()).thenReturn(List.of(new Object[]{"JLPT_MOCK", 4L}, new Object[]{"MIDTERM", 2L}));
        Map<String, Long> counts = service.countsByType();
        assertThat(counts).containsOnly(Map.entry("JLPT_MOCK", 4L), Map.entry("MIDTERM", 2L));
        assertThat(counts.getOrDefault("PLACEMENT_TEST", 0L)).isZero();
        verify(exams, times(1)).countPerType();
        verify(exams, never()).countByExamTypeIgnoreCase(anyString());
    }

    @Test
    @DisplayName("UTC_MES_028 count exam questions")
    void UTC_MES_028() {
        linked.put("LANGUAGE", 12L);
        assertThat(service.countExamQuestions(7)).isEqualTo(12);
    }

    private void removeFromOpen(String status) {
        examById.get(7L).setStatus(status);
        when(links.existsById(new ExamQuestionId(7L, 10L))).thenReturn(true);
        fails(() -> service.removeQuestionFromExam(7, 10),
                "Không thể gỡ câu hỏi khỏi đề thi đang " + status + ". Hãy chuyển đề về DRAFT trước.");
        verify(links, never()).deleteById(any());
    }

    @Test @DisplayName("UTC_MES_029 remove from published") void UTC_MES_029() { removeFromOpen("PUBLISHED"); }

    @Test
    @DisplayName("UTC_MES_030 level mismatch")
    void UTC_MES_030() {
        q(10, "VOCABULARY").setJlptLevel("N1");
        fails(() -> service.addQuestionsToExam(7, add("LANGUAGE", 10L)), "Câu hỏi #10 thuộc cấp N1, không khớp cấp độ đề thi (N5).");
        assertThat(saveAllCalls).isEmpty();
    }

    @Test
    @DisplayName("UTC_MES_031 level locked")
    void UTC_MES_031() {
        linked.put("LANGUAGE", 3L);
        fails(() -> service.update(7, defaults("JLPT_MOCK", "N4", "DRAFT")),
                "Không thể đổi cấp độ khi đề thi đã có câu hỏi. Hãy gỡ hết câu hỏi trước.");
        verify(exams, never()).save(any());
    }

    @Test
    @DisplayName("UTC_MES_032 options")
    void UTC_MES_032() {
        assertThat(service.options().statuses()).containsExactly("DRAFT", "PUBLISHED", "ARCHIVED");
        assertThat(service.options().examTypes()).containsExactlyInAnyOrder("PLACEMENT_TEST", "JLPT_MOCK", "MIDTERM", "FINAL");
    }

    @Test
    @DisplayName("UTC_MES_033 preview configured counts")
    void UTC_MES_033() {
        examById.put(7L, exam(7, "DRAFT", "N5", 2, 1, 1));
        fullN5Bank();
        GeneratePreview p = service.previewQuestions(7);
        assertThat(ids(p, "LANGUAGE")).hasSize(2);
        assertThat(ids(p, "READING")).hasSize(1);
        assertThat(ids(p, "LISTENING")).hasSize(1);
    }

    // ---------- course exams / scale ----------

    private Exam stored(String type, Integer duration, Integer total, Integer passing) {
        Exam e = exam(7, "DRAFT", "N5", 38, 5, 24);
        e.setExamType(type);
        e.setDurationMinutes(duration);
        e.setTotalPoints(total);
        e.setPassingScore(passing);
        examById.put(7L, e);
        return e;
    }

    @Test
    @DisplayName("UTC_MES_034 update midterm keeps duration")
    void UTC_MES_034() {
        stored("MIDTERM", 35, 100, 50);
        Exam e = service.update(7, defaults("MIDTERM", "N5", "DRAFT"));
        assertThat(e.getDurationMinutes()).isEqualTo(35);
        assertThat(e.getPassingScore()).isEqualTo(50);
        assertThat(e.getTotalPoints()).isEqualTo(180);
        assertThat(e.getTotalQuestions()).isEqualTo(67);
    }

    private static final String COURSE_EXAM = "Đề giữa kỳ/cuối kỳ được tạo tự động theo khóa học "
            + "(trang Bài học → “Thêm bài giữa kỳ”; đề cuối kỳ có sẵn khi tạo khóa học).";

    private void updated(String type, Integer duration, Integer total, Integer passing, int expDuration, int expTotal, int expPassing) {
        stored(type, duration, total, passing);
        Exam e = service.update(7, defaults(type, "N5", "DRAFT"));
        assertThat(e.getDurationMinutes()).isEqualTo(expDuration);
        assertThat(e.getTotalPoints()).isEqualTo(expTotal);
        assertThat(e.getPassingScore()).isEqualTo(expPassing);
    }

    // ---------- JlptExamStructure ----------

    private static void structure(String level, int total, int duration, int passing, boolean combined) {
        JlptExamStructure s = JlptExamStructure.of(level);
        assertThat(s.totalQuestions()).isEqualTo(total);
        assertThat(s.durationMinutes()).isEqualTo(duration);
        assertThat(s.passingScore()).isEqualTo(passing);
        assertThat(s.languageReadingCombined()).isEqualTo(combined);
    }

    @Test @DisplayName("UTC_MES_035 N5") void UTC_MES_035() { structure("N5", 67, 90, 80, true); }
    @Test @DisplayName("UTC_MES_036 unknown level") void UTC_MES_036() { assertThat(JlptExamStructure.of("N9").level()).isEqualTo("N5"); }

    @Test @DisplayName("UTC_MES_037 N5 language") void UTC_MES_037() { assertThat(JlptExamStructure.of("N5").questions("LANGUAGE")).isEqualTo(38); }

    @Test
    @DisplayName("UTC_MES_038 unknown section")
    void UTC_MES_038() {
        JlptExamStructure n3 = JlptExamStructure.of("N3");
        assertThat(n3.questions("UNKNOWN_SECTION")).isEqualTo(n3.languageQuestions());
    }

    @Test
    @DisplayName("UTC_MES_039 total")
    void UTC_MES_039() {
        JlptExamStructure n5 = JlptExamStructure.of("N5");
        assertThat(n5.totalQuestions()).isEqualTo(n5.languageQuestions() + n5.readingQuestions() + n5.listeningQuestions()).isEqualTo(67);
    }

    @Test
    @DisplayName("UTC_MES_040 all levels")
    void UTC_MES_040() {
        assertThat(JlptExamStructure.all().keySet()).containsExactlyInAnyOrder("N5", "N4", "N3", "N2", "N1");
    }

    // ---------- QuestionPicker.pick ----------

    private static List<List<Long>> singles(long from, long to) {
        return LongStream.rangeClosed(from, to).mapToObj(id -> List.of(id)).toList();
    }

    private static void threeOfFive() {
        List<Long> picked = QuestionPicker.pick(singles(1, 5), 3, new Random()).orElseThrow();
        assertThat(picked).hasSize(3).doesNotHaveDuplicates();
    }

    @Test @DisplayName("UTC_MES_041") void UTC_MES_041() { threeOfFive(); }

    private static void passageAdjacent() {
        List<List<Long>> units = List.of(List.of(10L, 11L, 12L), List.of(20L), List.of(21L));
        List<Long> picked = QuestionPicker.pick(units, 5, new Random()).orElseThrow();
        assertThat(picked).hasSize(5);
        int at = picked.indexOf(10L);
        assertThat(picked.subList(at, at + 3)).containsExactly(10L, 11L, 12L);
    }

    @Test
    @DisplayName("UTC_MES_042 no combination")
    void UTC_MES_042() {
        assertThat(QuestionPicker.pick(List.of(List.of(1L, 2L, 3L), List.of(4L, 5L, 6L)), 4, new Random(1))).isEmpty();
    }

    private static void onlyCombination() {
        List<List<Long>> units = new ArrayList<>();
        for (int u = 0; u < 40; u++) units.add(range(10_000L + u * 10, 10_000L + u * 10 + 5));
        units.add(range(1001, 1004));
        units.add(range(2001, 2004));
        assertThat(QuestionPicker.pick(units, 8, new Random()).orElseThrow())
                .containsExactlyInAnyOrder(1001L, 1002L, 1003L, 1004L, 2001L, 2002L, 2003L, 2004L);
    }

    // ---------- QuestionPicker.pickBalanced ----------

    private static Map<String, List<List<Long>>> groups(Object... keyAndUnits) {
        Map<String, List<List<Long>>> map = new LinkedHashMap<>();
        for (int i = 0; i < keyAndUnits.length; i += 2) {
            @SuppressWarnings("unchecked")
            List<List<Long>> units = (List<List<Long>>) keyAndUnits[i + 1];
            map.put((String) keyAndUnits[i], units);
        }
        return map;
    }

    @Test
    @DisplayName("UTC_MES_043 even split")
    void UTC_MES_043() {
        List<Long> picked = QuestionPicker.pickBalanced(groups("VOCABULARY", singles(1, 10), "GRAMMAR", singles(101, 110)), 6, new Random())
                .orElseThrow();
        assertThat(picked).hasSize(6);
        assertThat(picked.stream().filter(id -> id <= 10).count()).isEqualTo(3);
        assertThat(picked.stream().filter(id -> id >= 101).count()).isEqualTo(3);
    }

    @Test
    @DisplayName("UTC_MES_044 not enough in single group")
    void UTC_MES_044() {
        assertThat(QuestionPicker.pickBalanced(groups("GRAMMAR", singles(1, 2)), 3, new Random())).isEmpty();
    }

    // ---------- bulkUpdateStatus ----------

    private void badStatus(String status) {
        fails(() -> service.bulkUpdateStatus(List.of(1L), status, false), "Trạng thái không hợp lệ.");
        verify(exams, never()).findAllById(any());
    }
    @Test @DisplayName("UTC_MES_045 unknown status") void UTC_MES_045() { badStatus("PENDING"); }

    @Test
    @DisplayName("UTC_MES_046 back to draft")
    void UTC_MES_046() {
        examById.put(1L, exam(1, "DRAFT", "N5", 2, 1, 1));
        examById.put(2L, exam(2, "PUBLISHED", "N5", 2, 1, 1));
        assertThat(service.bulkUpdateStatus(List.of(1L, 2L), "DRAFT", false)).isEqualTo(1);
        assertThat(examById.get(2L).getStatus()).isEqualTo("DRAFT");
        verify(links, never()).countPerSection(anyLong());
    }

    private void publishable(String status) {
        examById.put(1L, exam(1, "DRAFT", "N5", 2, 1, 1));
        link(2, 1, 1);
        assertThat(service.bulkUpdateStatus(List.of(1L), status, false)).isEqualTo(1);
        assertThat(examById.get(1L).getStatus()).isEqualTo(status);
    }

    // ---------- AI paraphrase ----------

    private static GeneratedVariant variant(String content) {
        return new GeneratedVariant(content, List.of("a", "b", "c", "d"), "a", null, 0.9, null);
    }

    private Question aiSource(String type) {
        examById.put(8L, exam(8, "DRAFT", "N5", 38, 5, 24));
        Question source = q(101, "GRAMMAR");
        source.setQuestionType(type);
        when(questions.findById(101L)).thenReturn(Optional.of(source));
        return source;
    }

    @Test
    @DisplayName("UTC_MES_047 ai preview")
    void UTC_MES_047() {
        Question source = aiSource("MULTI_CHOICE");
        GeneratedVariant v = variant("Biến thể 1");
        when(ai.paraphraseQuestion(eq(source), eq(2), anyList())).thenReturn(new AiParaphraseResult(true, null, List.of(v), List.of()));
        AiParaphrasePreview p = service.previewAiParaphrase(8, 101, 2);
        assertThat(p.acceptedVariants()).containsExactly(v);
        assertThat(p.sourceQuestionId()).isEqualTo(101L);
    }

    @Test
    @DisplayName("UTC_MES_048 ai not configured")
    void UTC_MES_048() {
        ManagerExamService noAi = new ManagerExamService(exams, links, questions, em, importer, audio);
        fails(() -> noAi.previewAiParaphrase(8, 101, 2), "AI Question Generator chưa được cấu hình.");
    }

    // ---------- update quota / exact import ----------

    @Test
    @DisplayName("UTC_MES_054 publish skips quota check")
    void UTC_MES_054() {
        linked.put("LANGUAGE", 40L);
        assertThatThrownBy(() -> service.update(7, form("JLPT_MOCK", "N5", "PUBLISHED", 35, 5, 24)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageStartingWith("Không thể chuyển sang PUBLISHED")
                .hasMessageNotContaining("Hãy gỡ bớt");
    }

    @Test
    @DisplayName("UTC_MES_055 import does not fill section")
    void UTC_MES_055() {
        examById.put(7L, exam(7, "DRAFT", "N5", 20, 0, 0));
        linked.put("LANGUAGE", 5L);
        List<ImportedRow> rows = new ArrayList<>();
        for (int i = 0; i < 10; i++) rows.add(row(i + 2, q(700 + i, "VOCABULARY"), ""));
        when(importer.importExamFile(eq(file), eq("N5"), any())).thenReturn(rows);
        assertThatThrownBy(() -> service.importQuestions(7, file)).isInstanceOf(QuestionImportException.class)
                .satisfies(e -> assertThat(((QuestionImportException) e).getErrors()).contains("Phần " + LANG
                        + " cần 20 câu, đã gắn 5, file có 10 câu. Hãy bổ sung 5 câu."));
        assertThat(saveAllCalls).isEmpty();
    }

    @Test
    @DisplayName("UTC_MES_056 import fills exactly")
    void UTC_MES_056() {
        examById.put(7L, exam(7, "DRAFT", "N5", 20, 10, 10));
        linked.put("LANGUAGE", 5L);
        List<ImportedRow> rows = new ArrayList<>();
        Supplier<Integer> n = new Supplier<>() {
            int next = 2;
            public Integer get() { return next++; }
        };
        for (int i = 0; i < 15; i++) rows.add(row(n.get(), q(800 + i, "VOCABULARY"), ""));
        for (int i = 0; i < 10; i++) rows.add(row(n.get(), q(850 + i, "READING"), ""));
        for (int i = 0; i < 10; i++) rows.add(row(n.get(), q(900 + i, "LISTENING"), ""));
        when(importer.importExamFile(eq(file), eq("N5"), any())).thenReturn(rows);
        assertThat(service.importQuestions(7, file)).isEqualTo(35);
        assertThat(savedLinks()).hasSize(35);
        verify(importer).importExamFile(eq(file), eq("N5"), any());
    }

    private void existingMockExam() {
        Exam other = exam(8, "DRAFT", "N5", 38, 5, 24);
        other.setExamTitle("  ĐỀ THI THỬ ");
        when(exams.findByExamTypeIgnoreCaseAndJlptLevelIgnoreCase("JLPT_MOCK", "N5"))
                .thenReturn(List.of(examById.get(7L), other));
    }

    @Test
    void createRejectsDuplicateTitleWithinLevelAndType() {
        existingMockExam();
        var form = defaults("JLPT_MOCK", "N5", "DRAFT");
        form.setExamTitle(" Đề thi thử  ");
        assertThatThrownBy(() -> service.create(form)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("trùng");
        verify(exams, never()).save(any());
    }

    @Test
    void updateRejectsAnotherExamTitleBeforeMutation() {
        existingMockExam();
        assertThatThrownBy(() -> service.update(7, defaults("JLPT_MOCK", "N5", "DRAFT")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("trùng");
        assertThat(examById.get(7L).getExamTitle()).isEqualTo("Đề");
    }

    @Test
    void titleCanRepeatInDifferentLevelOrType() {
        existingMockExam();
        assertThat(service.create(defaults("JLPT_MOCK", "N4", "DRAFT")).getJlptLevel()).isEqualTo("N4");
        assertThat(service.create(defaults("MIDTERM", "N5", "DRAFT")).getExamType()).isEqualTo("MIDTERM");
    }

    @Test
    void unchangedLegacyTitleAllowsEditingDescription() {
        existingMockExam();
        examById.get(7L).setExamTitle("ĐỀ THI THỬ");
        var form = defaults("JLPT_MOCK", "N5", "DRAFT");
        form.setDescription("Mới");
        assertThat(service.update(7, form).getDescription()).isEqualTo("Mới");
        verify(exams, never()).findByExamTypeIgnoreCaseAndJlptLevelIgnoreCase(anyString(), anyString());
    }

    private void courseLinks(List<Long> ids) {
        var courses = org.mockito.Mockito.mock(com.jeps.modules.manager.courses.service.CourseService.class);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "courseService", courses);
        when(courses.linkedCourseIds(7L)).thenReturn(ids);
    }

    @ParameterizedTest
    @CsvSource({"MIDTERM,FINAL,DRAFT", "FINAL,MIDTERM,DRAFT", "MIDTERM,FINAL,PUBLISHED"})
    void switchesUnlinkedCourseExam(String from, String to, String status) {
        examById.get(7L).setExamType(from);
        courseLinks(List.of());
        link(38, 5, 24);
        Exam updated = service.update(7L, defaults(to, "N5", status));
        assertThat(updated.getExamType()).isEqualTo(to);
        assertThat(updated.getStatus()).isEqualTo(status);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void linkedCourseLocksTypeAndLevel(boolean direct) {
        Exam exam = examById.get(7L);
        exam.setExamType("MIDTERM");
        if (direct) org.springframework.test.util.ReflectionTestUtils.setField(exam, "courseId", 319L);
        else courseLinks(List.of(319L));
        String error = "Đề đang được gắn vào khóa học. Hãy gỡ đề khỏi khóa học trước khi đổi loại đề hoặc cấp độ.";
        fails(() -> service.update(7L, defaults("FINAL", "N5", "DRAFT")), error);
        fails(() -> service.update(7L, defaults("MIDTERM", "N4", "DRAFT")), error);
        verify(exams, never()).save(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"JLPT_MOCK", "PLACEMENT_TEST"})
    void regularExamCannotBecomeFinal(String type) {
        examById.get(7L).setExamType(type);
        fails(() -> service.update(7L, defaults("FINAL", "N5", "DRAFT")),
                "Hãy tạo đề mới để sử dụng cho kỳ thi giữa kỳ hoặc cuối kỳ.");
    }

    @ParameterizedTest
    @ValueSource(strings = {"PUBLISHED", "ACTIVE"})
    void publishedCourseExamCannotSwitchType(String status) {
        examById.get(7L).setStatus(status);
        examById.get(7L).setExamType("FINAL");
        fails(() -> service.update(7L, defaults("MIDTERM", "N5", "DRAFT")), ManagerExamService.lockedEditMessage(status));
    }
}
