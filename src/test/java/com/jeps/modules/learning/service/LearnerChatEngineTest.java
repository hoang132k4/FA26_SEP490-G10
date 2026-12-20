package com.jeps.modules.learning.service;

import com.jeps.modules.exam.service.JavaAiEngineService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class LearnerChatEngineTest {
    private final JavaAiEngineService engine = new JavaAiEngineService("test", "gemini-3.5-flash-lite", 20000, false);
    private final MockRestServiceServer server;

    LearnerChatEngineTest() {
        var builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        ReflectionTestUtils.setField(engine, "restClient", builder.build());
    }

    @Test
    void switchesModelsImmediatelyOnRateLimit() {
        server.expect(requestTo(org.hamcrest.Matchers.containsString("3.5-flash-lite")))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        server.expect(requestTo(org.hamcrest.Matchers.containsString("2.5-flash-lite")))
                .andRespond(withSuccess("""
                        {"candidates":[{"content":{"parts":[{"text":"猫"}]}}]}
                        """, MediaType.APPLICATION_JSON));
        assertEquals("猫", engine.generateText("cat", 0.3, 1000));
        server.verify();
    }

    @Test
    void dropsUnfinishedSentenceAtTokenLimit() {
        server.expect(requestTo(org.hamcrest.Matchers.containsString("generateContent")))
                .andRespond(withSuccess("""
                        {"candidates":[{"finishReason":"MAX_TOKENS","content":{"parts":[{"text":"猫です。Ví dụ bị cắt"}]}}]}
                        """, MediaType.APPLICATION_JSON));
        String answer = engine.generateText("cat", 0.3, 1000);
        assertTrue(answer.startsWith("猫です。"));
        assertFalse(answer.contains("bị cắt"));
        assertTrue(answer.contains("tiếp"));
    }
}
