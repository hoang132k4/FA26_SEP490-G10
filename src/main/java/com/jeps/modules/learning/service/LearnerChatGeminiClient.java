package com.jeps.modules.learning.service;

import com.jeps.modules.exam.service.JavaAiEngineService;
import org.springframework.stereotype.Component;

@Component
public class LearnerChatGeminiClient {
    private final JavaAiEngineService engine = new JavaAiEngineService("", "gemini-2.5-flash-lite", 20_000);

    public String generateText(String prompt, int maxTokens) {
        return engine.generateText(prompt, 0.3, maxTokens);
    }
}
