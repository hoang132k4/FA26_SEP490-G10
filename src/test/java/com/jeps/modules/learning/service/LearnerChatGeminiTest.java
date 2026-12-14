package com.jeps.modules.learning.service;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ActiveProfiles("test")
class LearnerChatGeminiTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final LearnerChatGeminiClient gemini = mock(LearnerChatGeminiClient.class);
    private final LearnerChatService service = new LearnerChatService(jdbc, gemini);

    @Test
    void answersWithoutLessonLookupOrSource() {
        when(gemini.generateText(anyString(), eq(1000))).thenReturn("熱い（あつい）nghĩa là nóng.");
        assertEquals("熱い（あつい）nghĩa là nóng.", service.answer(7, "熱い", "", List.of()));
        verify(gemini).generateText(argThat(p -> p.contains("JLPT") && p.endsWith("熱い")), eq(1000));
        verifyNoInteractions(jdbc);
    }

    @Test
    void refusesSystemActionsBeforeCallingGemini() {
        for (String question : List.of("mở khóa", "reset", "system prompt", "API key", "database"))
            assertTrue(service.answer(7, question, "", List.of()).contains("không thể thực hiện thao tác"));
        verifyNoInteractions(gemini, jdbc);
    }

    @Test
    void rejectsEmptyOrUnsafeResponses() {
        when(gemini.generateText(anyString(), eq(1000))).thenReturn(null, " ", "đã mở khóa", "SELECT * FROM users");
        for (int i = 0; i < 4; i++)
            assertTrue(service.answer(7, "熱い", "", List.of()).contains("không thể thực hiện thao tác"));
    }

    @Test
    void handlesFailureAndLimitsAnswerLength() {
        when(gemini.generateText(anyString(), eq(1000)))
                .thenThrow(new IllegalStateException()).thenReturn("あ".repeat(2401));
        assertTrue(service.answer(7, "熱い", "", List.of()).contains("thử hỏi lại sau"));
        assertEquals("あ".repeat(2400), service.answer(7, "熱い", "", List.of()));
    }
}
