package com.jeps.modules.exam;

import com.jeps.modules.exam.entity.Exam;
import com.jeps.modules.exam.repository.ExamRepository;
import com.jeps.support.QuestionExcel;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;

import java.util.List;
import java.io.ByteArrayOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
@WithMockUser(username = "manager@jeps.edu.vn", roles = "MANAGER")
class ManagerExamAudioImportIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ExamRepository examRepository;
    @Autowired private JdbcTemplate jdbc;

    @Test
    void importsAudioWithListeningPassageAndChildren() throws Exception {
        Exam exam = examRepository.save(new Exam(null, "Đề import audio", "JLPT_MOCK", "N4",
                115, 1, 90, "DRAFT", null));
        exam.setLanguageQuestions(0);
        exam.setReadingQuestions(0);
        exam.setListeningQuestions(1);

        var workbook = QuestionExcel.xlsx(
                List.of("group", "question_type", "content", "jlpt_level", "skill_type",
                        "option_a", "option_b", "answer", "audio_url", "section"),
                List.of(
                        List.of("listen_01", "PASSAGE", "音声を聞いてください。", "N4", "LISTENING",
                                "", "", "", "clip.mp3", ""),
                        List.of("listen_01", "MULTI_CHOICE", "何時ですか。", "N4", "LISTENING",
                                "十時", "九時", "A", "clip.mp3", "LISTENING")));
        byte[] audioBytes = com.jeps.support.AudioFixtures.header("mp3");
        var audio = new MockMultipartFile("audioFiles", "clip.mp3", "audio/mpeg", audioBytes);

        mockMvc.perform(multipart("/manager/exams/{id}/import", exam.getExamId())
                        .file(workbook).file(audio).with(csrf()))
                .andExpect(flash().attribute("examSuccess", "Đã import và gắn 1 câu hỏi vào đề thi."));

        List<String> urls = jdbc.queryForList("""
                SELECT q.audio_url FROM questions q
                WHERE q.content IN ('音声を聞いてください。', '何時ですか。')
                ORDER BY q.id
                """, String.class);
        assertEquals(2, urls.size());
        assertEquals(urls.get(0), urls.get(1));
        assertTrue(urls.get(0).startsWith("/audio/questions/"));
        assertArrayEquals(audioBytes, audioFromDatabase(urls.get(0)));
        mockMvc.perform(get(urls.get(0)))
                .andExpect(status().isOk())
                .andExpect(content().bytes(audioBytes));
        mockMvc.perform(get(urls.get(0)).with(anonymous()))
                .andExpect(status().isOk());
        mockMvc.perform(get(urls.get(0)).header("Range", "bytes=1-2"))
                .andExpect(status().isPartialContent())
                .andExpect(content().bytes(java.util.Arrays.copyOfRange(audioBytes, 1, 3)));
    }

    @Test
    void importsExcelAndAudioFromSingleZip() throws Exception {
        Exam exam = new Exam(null, "Đề ZIP có audio", "JLPT_MOCK", "N4",
                115, 1, 90, "DRAFT", null);
        exam.setLanguageQuestions(0);
        exam.setReadingQuestions(0);
        exam.setListeningQuestions(1);
        exam = examRepository.save(exam);
        var workbook = QuestionExcel.xlsx(
                List.of("group", "question_type", "content", "jlpt_level", "skill_type",
                        "option_a", "option_b", "answer", "audio_url", "section"),
                List.of(
                        List.of("zip_01", "PASSAGE", "Bài nghe trong ZIP", "N4", "LISTENING",
                                "", "", "", "clip.mp3", ""),
                        List.of("zip_01", "MULTI_CHOICE", "Câu nghe trong ZIP", "N4", "LISTENING",
                                "十時", "九時", "A", "clip.mp3", "LISTENING")));
        byte[] audioBytes = com.jeps.support.AudioFixtures.header("mp3");
        var archive = zip(workbook.getBytes(), audioBytes);

        mockMvc.perform(multipart("/manager/exams/{id}/import", exam.getExamId())
                        .file(archive).with(csrf()))
                .andExpect(flash().attribute("examSuccess", "Đã import và gắn 1 câu hỏi vào đề thi."));
        String url = jdbc.queryForObject(
                "SELECT audio_url FROM questions WHERE content = 'Câu nghe trong ZIP'", String.class);
        assertTrue(url.startsWith("/audio/questions/"));
        assertArrayEquals(audioBytes, audioFromDatabase(url));
        mockMvc.perform(get(url)).andExpect(status().isOk()).andExpect(content().bytes(audioBytes));
    }

    @Test
    void rejectsExcelAudioNameThatWasNotUploaded() throws Exception {
        Exam exam = examRepository.save(new Exam(null, "Đề thiếu audio", "JLPT_MOCK", "N4",
                115, 1, 90, "DRAFT", null));
        exam.setLanguageQuestions(0);
        exam.setReadingQuestions(0);
        exam.setListeningQuestions(1);
        var workbook = QuestionExcel.xlsx(
                List.of("group", "question_type", "content", "jlpt_level", "skill_type",
                        "option_a", "option_b", "answer", "audio_url", "section"),
                List.of(
                        List.of("missing_01", "PASSAGE", "Bài nghe thiếu file", "N4", "LISTENING",
                                "", "", "", "missing.mp3", ""),
                        List.of("missing_01", "MULTI_CHOICE", "Câu nghe thiếu file", "N4", "LISTENING",
                                "A", "B", "A", "missing.mp3", "LISTENING")));
        var otherAudio = new MockMultipartFile("audioFiles", "other.mp3", "audio/mpeg", new byte[]{1});

        mockMvc.perform(multipart("/manager/exams/{id}/import", exam.getExamId())
                        .file(workbook).file(otherAudio).with(csrf()))
                .andExpect(flash().attribute("importErrors", org.hamcrest.Matchers.hasItem(
                        org.hamcrest.Matchers.containsString("Thiếu file audio 'missing.mp3'"))));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM questions WHERE content = 'Bài nghe thiếu file'", Integer.class));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void removesUploadedAudioWhenExamQuotaRejectsImport() throws Exception {
        Exam exam = new Exam(null, "Đề thử rollback audio", "JLPT_MOCK", "N4",
                115, 1, 90, "DRAFT", null);
        exam.setLanguageQuestions(0);
        exam.setReadingQuestions(0);
        exam.setListeningQuestions(1);
        exam = examRepository.save(exam);
        long filesBefore = jdbc.queryForObject("SELECT COUNT(*) FROM question_audio_files", Long.class);
        try {
            var workbook = QuestionExcel.xlsx(
                    List.of("group", "question_type", "content", "jlpt_level", "skill_type",
                            "option_a", "option_b", "answer", "audio_url", "section"),
                    List.of(
                            List.of("rollback_01", "PASSAGE", "Bài nghe rollback", "N4", "LISTENING",
                                    "", "", "", "rollback.mp3", ""),
                            List.of("rollback_01", "MULTI_CHOICE", "Câu nghe rollback 1", "N4", "LISTENING",
                                    "A", "B", "A", "rollback.mp3", "LISTENING"),
                            List.of("rollback_01", "MULTI_CHOICE", "Câu nghe rollback 2", "N4", "LISTENING",
                                    "A", "B", "A", "rollback.mp3", "LISTENING")));
            var audio = new MockMultipartFile("audioFiles", "rollback.mp3", "audio/mpeg", com.jeps.support.AudioFixtures.header("mp3"));

            mockMvc.perform(multipart("/manager/exams/{id}/import", exam.getExamId())
                            .file(workbook).file(audio).with(csrf()))
                    .andExpect(flash().attributeExists("importErrors"));
            assertEquals(filesBefore, jdbc.queryForObject("SELECT COUNT(*) FROM question_audio_files", Long.class));
            assertEquals(0, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM questions WHERE content = 'Bài nghe rollback'", Integer.class));
        } finally {
            examRepository.deleteById(exam.getExamId());
        }
    }

    private byte[] audioFromDatabase(String url) {
        String id = url.substring(url.lastIndexOf('/') + 1);
        return jdbc.queryForObject("SELECT audio_data FROM question_audio_files WHERE id = ?",
                (rs, row) -> rs.getBytes(1), id);
    }

    private static MockMultipartFile zip(byte[] workbook, byte[] audio) throws Exception {
        try (var output = new ByteArrayOutputStream(); var zip = new ZipOutputStream(output)) {
            zip.putNextEntry(new ZipEntry("questions.xlsx"));
            zip.write(workbook);
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("audio/clip.mp3"));
            zip.write(audio);
            zip.closeEntry();
            zip.finish();
            return new MockMultipartFile("file", "exam.zip", "application/zip", output.toByteArray());
        }
    }
}
