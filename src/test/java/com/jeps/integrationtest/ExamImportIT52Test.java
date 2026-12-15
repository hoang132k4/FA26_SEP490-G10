package com.jeps.integrationtest;

import com.jeps.modules.user.entity.User;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Report 5.2 - sheet ExamManagement, ZIP import (ITC_EXM_12, ITC_EXM_13). The import runs in its own committed
 * transaction, so the rollback of ITC_EXM_13 is checked for real; every row is removed in {@link #removeImport()}.
 */
class ExamImportIT52Test extends CommittedIntegrationTestBase {

    private static final List<String> COLUMNS = List.of("group", "question_type", "content", "jlpt_level", "skill_type",
            "option_a", "option_b", "option_c", "option_d", "answer", "explanation", "audio_url", "status", "section");

    private User manager;
    private String tag;
    private Long examId;

    @BeforeEach
    void setUp() {
        manager = newManager();
        tag = "IT52 import " + uniq();
        examId = jdbc.queryForObject("""
                insert into exams (exam_title, exam_type, jlpt_level, total_questions, passing_score, status,
                    duration_minutes, total_points, language_questions, reading_questions, listening_questions,
                    created_at, updated_at)
                values (?, 'JLPT_MOCK', 'N5', 2, 80, 'DRAFT', 90, 180, 0, 0, 2, now(), now()) returning exam_id
                """, Long.class, tag);
    }

    @AfterEach
    void removeImport() {
        List<String> audioIds = jdbc.queryForList(
                "select substring(audio_url from '/audio/questions/(.*)$') from questions where content like ? and audio_url is not null",
                String.class, tag + "%");
        jdbc.update("delete from exam_questions where exam_id = ?", examId);
        jdbc.update("delete from question_options where question_id in (select id from questions where content like ?)", tag + "%");
        jdbc.update("delete from questions where content like ?", tag + "%");
        for (String id : audioIds) jdbc.update("delete from question_audio_files where id = ?", id);
        jdbc.update("delete from exams where exam_id = ?", examId);
    }

    private static byte[] mp3(String marker) {
        byte[] body = ("ID3" + "\u0003\u0000\u0000\u0000\u0000\u0000" + marker).getBytes(StandardCharsets.ISO_8859_1);
        return body;
    }

    private Map<String, String> listeningRow(String content, String audio) {
        Map<String, String> row = new LinkedHashMap<>();
        row.put("group", "");
        row.put("question_type", "MULTI_CHOICE");
        row.put("content", content);
        row.put("jlpt_level", "N5");
        row.put("skill_type", "LISTENING");
        row.put("option_a", "いち");
        row.put("option_b", "に");
        row.put("option_c", "さん");
        row.put("option_d", "よん");
        row.put("answer", "A");
        row.put("explanation", "");
        row.put("audio_url", audio);
        row.put("status", "ACTIVE");
        row.put("section", "LISTENING");
        return row;
    }

    private static byte[] zip(List<Map<String, String>> rows, Map<String, byte[]> audio) throws Exception {
        ByteArrayOutputStream xlsx = new ByteArrayOutputStream();
        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            Sheet sheet = wb.createSheet("Questions");
            Row header = sheet.createRow(0);
            for (int c = 0; c < COLUMNS.size(); c++) header.createCell(c).setCellValue(COLUMNS.get(c));
            for (int r = 0; r < rows.size(); r++) {
                Row row = sheet.createRow(r + 1);
                for (int c = 0; c < COLUMNS.size(); c++) {
                    String value = rows.get(r).get(COLUMNS.get(c));
                    if (value != null && !value.isEmpty()) row.createCell(c).setCellValue(value);
                }
            }
            wb.write(xlsx);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("questions.xlsx"));
            zip.write(xlsx.toByteArray());
            zip.closeEntry();
            for (Map.Entry<String, byte[]> a : audio.entrySet()) {
                zip.putNextEntry(new ZipEntry("audio/" + a.getKey()));
                zip.write(a.getValue());
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }

    private MvcResult importZip(byte[] zip) throws Exception {
        return mockMvc.perform(multipart("/manager/exams/{id}/import", examId)
                        .file(new MockMultipartFile("file", "exam-import.zip", "application/zip", zip))
                        .with(csrf()).with(as(manager)))
                .andExpect(redirectedUrl("/manager/exams/" + examId + "/questions"))
                .andReturn();
    }

    @Test
    @DisplayName("ITC_EXM_12 Verify a ZIP import stores listening audio in the database and links it to the question")
    void ITC_EXM_12() throws Exception {
        byte[] audio1 = mp3("first-it52");
        byte[] audio2 = mp3("second-it52");
        Map<String, byte[]> audio = new LinkedHashMap<>();
        audio.put("audio01.mp3", audio1);
        audio.put("audio02.mp3", audio2);

        MvcResult r = importZip(zip(List.of(listeningRow(tag + " câu nghe 1", "audio01.mp3"),
                listeningRow(tag + " câu nghe 2", "audio02.mp3")), audio));
        assertThat(r.getFlashMap().get("examSuccess")).isEqualTo("Đã import và gắn 2 câu hỏi vào đề thi.");

        List<Map<String, Object>> rows = jdbc.queryForList("""
                select q.id, q.content, q.audio_url, q.skill_type, q.status, eq.section from questions q
                join exam_questions eq on eq.question_id = q.id and eq.exam_id = ?
                where q.content like ? order by q.content
                """, examId, tag + "%");
        assertThat(rows).hasSize(2);
        List<byte[]> expected = List.of(audio1, audio2);
        List<String> urls = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            Map<String, Object> row = rows.get(i);
            assertThat(row.get("skill_type")).isEqualTo("LISTENING");
            assertThat(row.get("status")).isEqualTo("ACTIVE");
            assertThat(row.get("section")).isEqualTo("LISTENING");
            String url = (String) row.get("audio_url");
            assertThat(url).startsWith("/audio/questions/");
            urls.add(url);
            String audioId = url.substring("/audio/questions/".length());
            assertThat(count("select count(*) from question_audio_files where id = ?", audioId)).isEqualTo(1);

            MvcResult served = mockMvc.perform(get(url).with(as(manager))).andExpect(status().isOk()).andReturn();
            assertThat(served.getResponse().getContentType()).isEqualTo("audio/mpeg");
            assertThat(served.getResponse().getContentAsByteArray()).isEqualTo(expected.get(i));
        }
        assertThat(urls.get(0)).isNotEqualTo(urls.get(1));
    }

    @Test
    @DisplayName("ITC_EXM_13 Verify a ZIP import fails when an audio file named in the sheet is missing")
    void ITC_EXM_13() throws Exception {
        long audioBefore = count("select count(*) from question_audio_files");
        Map<String, byte[]> audio = Map.of("audio02.mp3", mp3("only-it52"));

        MvcResult r = importZip(zip(List.of(listeningRow(tag + " câu nghe 2", "audio02.mp3"),
                listeningRow(tag + " câu nghe 1", "audio01.mp3")), audio));

        assertThat(r.getFlashMap().get("examError"))
                .isEqualTo("Import thất bại, chưa có dữ liệu nào được lưu. Sửa các lỗi sau rồi thử lại:");
        @SuppressWarnings("unchecked")
        List<String> errors = (List<String>) r.getFlashMap().get("importErrors");
        assertThat(errors).contains("Dòng 3: Thiếu file audio 'audio01.mp3' trong danh sách upload.");
        assertThat(count("select count(*) from questions where content like ?", tag + "%")).isZero();
        assertThat(count("select count(*) from exam_questions where exam_id = ?", examId)).isZero();
        assertThat(count("select count(*) from question_audio_files")).isEqualTo(audioBefore);
    }
}
