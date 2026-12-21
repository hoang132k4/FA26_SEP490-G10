package com.jeps.unittest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.modules.question.dto.QuestionImportException;
import com.jeps.modules.question.entity.Question;
import com.jeps.modules.question.repository.QuestionRepository;
import com.jeps.modules.question.repository.QuestionRepository.ImportedKey;
import com.jeps.modules.question.service.ManagerQuestionService;
import com.jeps.modules.question.service.QuestionImportService;
import com.jeps.modules.question.service.QuestionImportService.ImportedRow;
import com.jeps.modules.quiz.repository.QuestionOptionRepository;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Answers;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedConstruction;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ParameterizedPreparedStatementSetter;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/**
 * Report 5.1 – sheet QuestionImportService.
 * The real ManagerQuestionService is used with mocked repositories (in-memory question store).
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class QuestionImportServiceTest {

    private static final List<String> BASE = QuestionImportService.BASE_COLUMNS;

    @Mock QuestionRepository questions;
    @Mock QuestionOptionRepository options;
    @Mock JdbcTemplate jdbc;
    QuestionImportService service;
    final Map<Long, Question> store = new LinkedHashMap<>();

    @BeforeEach
    void setUp() {
        ManagerQuestionService questionService = new ManagerQuestionService(questions, options, new ObjectMapper());
        service = new QuestionImportService(questionService, questions, jdbc);
        when(questions.save(any(Question.class))).thenAnswer(i -> {
            Question q = i.getArgument(0);
            if (q.getId() == null) q.setId((long) store.size() + 1);
            store.put(q.getId(), q);
            return q;
        });
        when(questions.findById(anyLong())).thenAnswer(i -> Optional.ofNullable(store.get(i.<Long>getArgument(0))));
        when(questions.findByParentIdOrderById(anyLong())).thenAnswer(i -> store.values().stream()
                .filter(q -> i.<Long>getArgument(0).equals(q.getParentId())).toList());
    }

    /** One row of the import sheet: column name -> value; unspecified columns stay empty. */
    private static Map<String, String> row(String... pairs) {
        Map<String, String> row = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) row.put(pairs[i], pairs[i + 1]);
        return row;
    }

    private static MockMultipartFile xlsx(String sheetName, List<String> columns, List<Map<String, String>> rows) throws IOException {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet(sheetName);
            Row header = sheet.createRow(0);
            for (int c = 0; c < columns.size(); c++) header.createCell(c).setCellValue(columns.get(c));
            for (int r = 0; r < rows.size(); r++) {
                Row row = sheet.createRow(r + 1);
                for (int c = 0; c < columns.size(); c++) {
                    row.createCell(c).setCellValue(rows.get(r).getOrDefault(columns.get(c), ""));
                }
            }
            wb.write(out);
            return new MockMultipartFile("file", "questions.xlsx",
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", out.toByteArray());
        }
    }

    private static MockMultipartFile xlsx(List<Map<String, String>> rows) throws IOException {
        return xlsx("Questions", BASE, rows);
    }

    private static Map<String, String> mc(String content) {
        return row("content", content, "jlpt_level", "N5", "skill_type", "VOCABULARY",
                "option_a", "A", "option_b", "B", "answer", "A");
    }

    private static List<String> errorsOf(Runnable call) {
        try {
            call.run();
        } catch (QuestionImportException e) {
            return e.getErrors();
        }
        throw new AssertionError("QuestionImportException expected");
    }

    @Test
    @DisplayName("UTC_QIS_001 csv file rejected")
    void UTC_QIS_001() {
        MockMultipartFile csv = new MockMultipartFile("file", "questions.csv", "text/csv", "content\nabc".getBytes());
        assertThat(errorsOf(() -> service.importFile(csv, null)))
                .containsExactly("Chỉ hỗ trợ file .xlsx hoặc .zip. Hãy tải file mẫu và điền dữ liệu.");
        verify(questions, never()).save(any());
    }

    @Test
    @DisplayName("UTC_QIS_002 lower-case question type")
    void UTC_QIS_002() throws IOException {
        Map<String, String> r = mc("Câu hỏi");
        r.put("question_type", "multi_choice");
        List<ImportedRow> imported = service.importFile(xlsx(List.of(r)), null);
        assertThat(imported).hasSize(1);
        assertThat(imported.get(0).question().getQuestionType()).isEqualTo("MULTI_CHOICE");
    }

    @Test
    @DisplayName("UTC_QIS_003 blank content")
    void UTC_QIS_003() throws IOException {
        MockMultipartFile file = xlsx(List.of(mc(" ")));
        assertThat(errorsOf(() -> service.importFile(file, null))).containsExactly("Dòng 2: Cột content không được để trống.");
        verify(jdbc, never()).batchUpdate(anyString(), any(Collection.class), eq(500), any());
    }

    @Test
    @DisplayName("UTC_QIS_004 standalone row")
    void UTC_QIS_004() throws IOException {
        Map<String, String> r = mc("Câu đơn");
        r.put("group", "");
        List<ImportedRow> imported = service.importFile(xlsx(List.of(r)), null);
        assertThat(imported).hasSize(1);
        assertThat(imported.get(0).question().getParentId()).isNull();
        assertThat(imported.get(0).question().getContent()).isEqualTo("Câu đơn");
    }

    @Test
    @DisplayName("UTC_QIS_005 two passages in one group")
    void UTC_QIS_005() throws IOException {
        Map<String, String> p1 = row("group", "1", "question_type", "PASSAGE", "content", "Đoạn 1", "jlpt_level", "N5", "skill_type", "READING");
        Map<String, String> p2 = row("group", "1", "question_type", "PASSAGE", "content", "Đoạn 2", "jlpt_level", "N5", "skill_type", "READING");
        MockMultipartFile file = xlsx(List.of(p1, p2));
        assertThat(errorsOf(() -> service.importFile(file, null))).containsExactly("Dòng 3: Nhóm '1' chỉ được có 1 dòng PASSAGE.");
        verify(jdbc, never()).batchUpdate(anyString(), any(Collection.class), eq(500), any());
    }

    @Test
    @DisplayName("UTC_QIS_006 template")
    void UTC_QIS_006() throws IOException {
        byte[] template = service.buildTemplate(false);
        assertThat(template).isNotEmpty();
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(template))) {
            assertThat(wb.getSheetAt(0).getSheetName()).isEqualTo("Questions");
            assertThat(wb.getSheetAt(0).getRow(0).getLastCellNum()).isEqualTo((short) BASE.size());
        }
    }

    @Test
    @DisplayName("UTC_QIS_007 template write fails")
    void UTC_QIS_007() {
        try (MockedConstruction<XSSFWorkbook> ignored = mockConstruction(XSSFWorkbook.class,
                withSettings().defaultAnswer(Answers.RETURNS_DEEP_STUBS),
                (wb, ctx) -> doThrow(new IOException("disk full")).when(wb).write(any()))) {
            assertThatThrownBy(() -> service.buildTemplate(false))
                    .isInstanceOf(IllegalStateException.class).hasMessage("Không tạo được file mẫu.")
                    .hasCauseInstanceOf(IOException.class);
        }
    }

    @Test
    void rejectsBareListeningFilenameButAcceptsResolvedZipAudio() throws IOException {
        var row = examChoice("", "LISTENING", "Nghe", "a");
        row.put("audio_url", "listening-01.mp3");
        var file = xlsx("Questions", examColumns(), List.of(examChoice("", "READING", "Đọc", "r"), row));
        assertThat(errorsOf(() -> service.importExamFile(file, "N5", UnaryOperator.identity())))
                .anySatisfy(error -> assertThat(error).contains("Dòng 3", "audio", "ZIP"));
        verify(questions, never()).save(any(Question.class));
        String url = "/audio/questions/12345678-1234-1234-1234-123456789abc";
        assertThat(service.importExamFile(file, "N5", name -> url).get(1).question().getAudioUrl()).isEqualTo(url);
    }

    private static List<String> examColumns() {
        List<String> cols = new ArrayList<>(BASE);
        cols.addAll(QuestionImportService.EXAM_COLUMNS);
        return cols;
    }

    @Test
    @DisplayName("UTC_QIS_008 exam file with wrong first sheet")
    void UTC_QIS_008() throws IOException {
        MockMultipartFile file = xlsx("Sheet1", examColumns(), List.of(mc("Câu hỏi")));
        assertThat(errorsOf(() -> service.importExamFile(file, "N5", UnaryOperator.identity())))
                .containsExactly("Sheet đầu tiên phải là Questions, tiêu đề nằm ở dòng 1.");
    }

    private static Map<String, String> examChoice(String group, String skill, String content, String prefix) {
        return row("group", group, "question_type", "MULTI_CHOICE", "content", content, "jlpt_level", "N5", "skill_type", skill,
                "option_a", prefix + "1", "option_b", prefix + "2", "option_c", prefix + "3", "option_d", prefix + "4", "answer", "B");
    }

    @Test
    @DisplayName("UTC_QIS_009 valid exam file")
    @SuppressWarnings({"unchecked", "rawtypes"})
    void UTC_QIS_009() throws IOException {
        List<Map<String, String>> rows = List.of(
                row("group", "1", "question_type", "PASSAGE", "content", "次の文章を読んでください。", "jlpt_level", "N5", "skill_type", "READING"),
                examChoice("1", "READING", "質問1", "r1-"),
                examChoice("1", "READING", "質問2", "r2-"),
                examChoice("", "VOCABULARY", "語彙", "v-"),
                examChoice("", "GRAMMAR", "文法", "g-"),
                examChoice("", "READING", "読解", "d-"));
        List<ImportedRow> imported = service.importExamFile(xlsx("Questions", examColumns(), rows), "N5", UnaryOperator.identity());
        assertThat(imported).hasSize(6);
        assertThat(imported).allSatisfy(r -> assertThat(r.question().getStatus()).isEqualTo("ACTIVE"));
        assertThat(imported.get(1).question().getParentId()).isEqualTo(imported.get(0).question().getId());
        ArgumentCaptor<Collection> batch = ArgumentCaptor.forClass(Collection.class);
        verify(jdbc, times(1)).batchUpdate(anyString(), batch.capture(), eq(500), any(ParameterizedPreparedStatementSetter.class));
        assertThat(batch.getValue()).hasSize(20);
        verify(options, never()).saveAll(any());
    }

    @Test
    @DisplayName("UTC_QIS_010 duplicate of a bank question")
    void UTC_QIS_010() throws IOException {
        ImportedKey key = mock(ImportedKey.class);
        when(key.getContent()).thenReturn("私は学生です");
        when(key.getQuestionType()).thenReturn("MULTI_CHOICE");
        when(key.getJlptLevel()).thenReturn("N5");
        when(key.getSkillType()).thenReturn("GRAMMAR");
        when(key.getParentId()).thenReturn(null);
        when(questions.findImportedKeys(any())).thenReturn(List.of(key));
        Map<String, String> r = mc("私は学生です");
        r.put("skill_type", "GRAMMAR");
        MockMultipartFile file = xlsx(List.of(r));
        assertThat(errorsOf(() -> service.importFile(file, null)))
                .containsExactly("Dòng 2: Câu hỏi trùng với câu hỏi trong file hoặc ngân hàng.");
        verify(questions, times(1)).findImportedKeys(any());
        verify(questions, never()).save(any());
    }

    @Test
    void duplicateChoiceReportsSpreadsheetRow() throws IOException {
        var bad = mc("Hai");
        bad.put("option_d", " b ");
        var file = xlsx(List.of(mc("Một"), bad));
        assertThat(errorsOf(() -> service.importFile(file, null))).singleElement()
                .asString().contains("Dòng 3", "B và D");
    }
}
